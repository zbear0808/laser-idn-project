(ns laser-show.timeline.automation
  "Parameter automation (C-4 of docs/RECORDED_SHOWS.md): the points of a
   clip effect's envelope and of a track or folder effect's :param curve,
   what they are worth at a beat, which parameters an effect lets them
   drive, and the point edits the editor makes.

   A point is [beat v] or [beat v shape]: beat an own beat, v from 0 to 1
   of the parameter's declared range, shape a key of
   animation.interpolation/interpolation-fns for the segment to the next
   point (every segment is read as linear). An envelope is {param-key points} on
   an effect instance's :automation.

   Pure. It requires no timeline.model: animation.effects reads value-at
   and scaled through it, and the model requires effects."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn finite-point?
  "Is p a [beat value] point of an :automation item's :points (or a
   recorded sample) of two finite numbers? A ##NaN would skip the dimmer
   (NaN < 1.0 is false) and reach the show's content."
  [p]
  (and (sequential? p)
       (let [[b v] p]
         (boolean (and (cue-timing/finite b) (cue-timing/finite v))))))

(defn- normal-point
  [p]
  (when (and (sequential? p) (<= 2 (count p) 3) (finite-point? p))
    (let [[b v shape] p
          v (Math/clamp (double v) 0.0 1.0)]
      (if (contains? interpolation/interpolation-fns shape)
        [(double b) v shape]
        [(double b) v]))))

(defn- ascending?
  [pts]
  (or (empty? pts) (apply <= (map #(double (nth % 0)) pts))))

(defn normal-points
  "pts in normal form (C-4.5): each point two finite numbers and an
   optional known shape, its value clamped to 0..1, sorted by beat (stably,
   so two points at one beat stay a jump); what isn't a point goes. pts
   itself when it is in normal form already, else a vector."
  [pts]
  (if-not (sequential? pts)
    []
    (let [out (into [] (keep normal-point) pts)
          out (if (ascending? out) out (vec (sort-by #(double (nth % 0)) out)))]
      (if (and (vector? pts) (every? vector? pts) (= out pts))
        pts
        out))))

(defn normal-envelope
  "env, an effect instance's :automation, in normal form: each keyword
   key's points normal-points, a key with none left gone; nil when no key
   is left or env isn't a map. env itself when nothing changes."
  [env]
  (when (map? env)
    (let [out (reduce-kv (fn [acc k pts]
                           (let [pts' (when (keyword? k) (normal-points pts))]
                             (cond
                               (empty? pts') (dissoc acc k)
                               (identical? pts' pts) acc
                               :else (assoc acc k pts'))))
                         env
                         env)]
      (when (seq out) out))))

(defn- mapv-same
  [f xs]
  (if (and (sequential? xs) (seq xs))
    (let [out (mapv f xs)]
      (if (and (vector? xs) (every? true? (map identical? xs out))) xs out))
    xs))

(defn- normal-effect
  [fx]
  (cond
    (not (map? fx)) fx
    (chains/group? fx) (let [items (mapv-same normal-effect (:items fx))]
                         (if (identical? items (:items fx)) fx (assoc fx :items items)))
    (contains? fx :automation) (let [env (normal-envelope (:automation fx))]
                                 (cond
                                   (nil? env) (dissoc fx :automation)
                                   (identical? env (:automation fx)) fx
                                   :else (assoc fx :automation env)))
    :else fx))

(defn normal-item
  "item with every envelope in normal form (normal-envelope): its
   effects', in effect groups too, and its children's; and a :param
   curve's :points (normal-points). item itself when nothing changes."
  [item]
  (let [fxs (:effects item)
        fxs' (mapv-same normal-effect fxs)
        children (:items item)
        children' (mapv-same normal-item children)
        pts (when (and (= :automation (:type item)) (contains? item :param)) (:points item))
        pts' (when (some? pts) (normal-points pts))]
    (cond-> item
      (not (identical? fxs fxs')) (assoc :effects fxs')
      (not (identical? children children')) (assoc :items children')
      (and (some? pts) (not (identical? pts pts'))) (assoc :points pts'))))

(defn- upper
  ^long [pts ^double beat]
  (loop [lo 0 hi (count pts)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (double (nth (nth pts mid) 0)) beat) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn value-at
  "What pts (in normal form, at least one point) are worth at beat:
   linear between points, the first value before the first point and the
   last after the last (C-4.3); at a jump (two points at one beat), the
   later one. Nothing is allocated."
  ^double [pts ^double beat]
  (let [n (count pts)
        k (upper pts beat)]
    (cond
      (zero? k) (double (nth (nth pts 0) 1))
      (>= k n) (double (nth (nth pts (dec n)) 1))
      :else (let [p0 (nth pts (dec k))
                  p1 (nth pts k)
                  x0 (double (nth p0 0))
                  x1 (double (nth p1 0))
                  v0 (double (nth p0 1))
                  v1 (double (nth p1 1))]
              (+ v0 (* (- v1 v0) (/ (- beat x0) (- x1 x0))))))))

(defn scaled
  "v, from 0 to 1, as a value of the parameter spec describes: mapped onto
   its [:min :max], rounded to a long for an :int one."
  [v spec]
  (let [lo (double (:min spec))
        x (+ lo (* (double v) (- (double (:max spec)) lo)))]
    (if (= :int (:type spec)) (Math/round x) x)))

(defn- zone-category?
  [effect-def]
  (let [c (:category effect-def)]
    (or (= :zone c) (and (set? c) (contains? c :zone)))))

(defn number-specs
  "{key spec} of the parameters of effect-def (a registered effect or its
   descriptor) that automation can drive (C-4.2): :float or :int with a
   number :min and :max. {} for a :zone effect, which runs in the zone
   stage."
  [effect-def]
  (if (zone-category? effect-def)
    {}
    (into {}
          (keep (fn [{:keys [key type min max] :as spec}]
                  (when (and (#{:float :int} type) (number? min) (number? max))
                    [key spec])))
          (:parameters effect-def))))

(defn automatable-params
  "[{:key :label}] of effect-def's number-specs, in its parameters' order:
   what its Automate menu offers; [] for a :zone effect."
  [effect-def]
  (let [specs (number-specs effect-def)]
    (into []
          (keep (fn [{:keys [key label]}]
                  (when (contains? specs key) {:key key :label label})))
          (:parameters effect-def))))

(defn envelope-window
  "[from to], the own beats a clip shows of its envelope: from its offset
   (at least 0, where its content starts) to offset + duration."
  [clip]
  (let [o (takes/clip-offset clip)]
    [(max 0.0 o) (+ o (double (:timeline/duration clip)))]))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
