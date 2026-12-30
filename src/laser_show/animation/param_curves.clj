(ns laser-show.animation.param-curves
  "An automation curve's points, [beat v] or [beat v shape], v from 0 to 1
   of the declared range: what they are worth at a beat, the values they
   stand for, and thinning them. Pure, and value-at allocates nothing: a
   show reads it every frame."
  (:require [laser-show.animation.colors :as colors]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.interpolation :as interpolation]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn finite-point?
  "Is p a [beat value] point (or a recorded sample) of two finite numbers? A ##NaN would skip the dimmer
   (NaN < 1.0 is false) and reach the show's content."
  [p]
  (and (sequential? p)
       (let [[b v] p]
         (boolean (and (cue-timing/finite b) (cue-timing/finite v))))))

(defn index-after
  "The index of the first of pts (in normal form) whose beat is after
   beat, (count pts) for none: where a point at beat goes after any at its
   beat. A binary search; nothing is allocated."
  ^long [pts ^double beat]
  (loop [lo 0 hi (count pts)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (double (nth (nth pts mid) 0)) beat) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn apply-curve
  "Bend normalized segment progress t (0..1) by shape: :step holds 0.0, a
   keyframe's curve (interpolation-fns) bends as it does there, a finite
   tension in -1..1 bends via power curve, nil or 0 returns t. Allocates nothing."
  ^double [^double t shape]
  (cond
    (nil? shape) t
    (identical? :step shape) 0.0
    (keyword? shape) (interpolation/apply-interpolation t shape)
    :else (if-let [f (cue-timing/finite shape)]
            (let [c (Math/clamp (double f) -1.0 1.0)]
              (if (zero? c)
                t
                (Math/pow t (Math/exp (* -2.0 c)))))
            t)))

(defn value-at
  "What pts (normal form, at least one point) are worth at beat: linear
   between points (or stepped or bent by a point's shape: apply-curve),
   held past the ends, the later point at a jump (C-4.3). Allocates nothing."
  ^double [pts ^double beat]
  (let [n (count pts)
        k (index-after pts beat)]
    (cond
      (zero? k) (double (nth (nth pts 0) 1))
      (>= k n) (double (nth (nth pts (dec n)) 1))
      :else (let [p0 (nth pts (dec k))
                  p1 (nth pts k)
                  x0 (double (nth p0 0))
                  x1 (double (nth p1 0))
                  v0 (double (nth p0 1))
                  v1 (double (nth p1 1))
                  t (/ (- beat x0) (- x1 x0))
                  u (if (>= (count p0) 3)
                      (apply-curve t (nth p0 2))
                      t)]
              (+ v0 (* (- v1 v0) u))))))

(defn value-before
  "What pts (normal form, at least one point) come to at beat from before
   it: value-at, but the first of the points at a jump there."
  ^double [pts ^double beat]
  (let [n (count pts)]
    (loop [i (dec (index-after pts beat)) at nil]
      (if (and (< -1 i n) (== beat (double (nth (nth pts i) 0))))
        (recur (dec i) (nth pts i))
        (if at (double (nth at 1)) (value-at pts beat))))))

(defn- choice-val [o]
  (if (map? o) (:value o) o))

(defn scaled
  "v, from 0 to 1, as a value of the parameter spec describes: mapped onto
   its [:min :max], rounded to a long for an :int one; stepped for :boolean
   and :choice."
  [v spec]
  (case (:type spec)
    :boolean (>= (double v) 0.5)
    :choice (let [opts (:choices spec)
                  n (count opts)]
              (when (pos? n)
                (let [idx (int (Math/clamp (Math/floor (* (double v) (double n))) 0.0 (double (dec n))))]
                  (choice-val (nth opts idx)))))
    (let [lo (double (:min spec))
          x (+ lo (* (double v) (- (double (:max spec)) lo)))]
      (if (= :int (:type spec)) (Math/round x) x))))

(defn unscaled
  "x, a value of the parameter spec describes, as 0 to 1 (scaled's inverse),
   clamped: continuous [:min :max] for :float/:int, 0.0/1.0 for :boolean,
   bin-center for :choice."
  ^double [x spec]
  (case (:type spec)
    :boolean (if x 1.0 0.0)
    :choice (let [opts (:choices spec)
                  n (count opts)]
              (if (pos? n)
                (loop [i 0]
                  (if (< i n)
                    (if (= (choice-val (nth opts i)) x)
                      (/ (+ 0.5 (double i)) (double n))
                      (recur (inc i)))
                    0.0))
                0.0))
    (let [lo (double (:min spec))
          span (- (double (:max spec)) lo)]
      (if (pos? span) (Math/clamp (/ (- (double x) lo) span) 0.0 1.0) 0.0))))

(defn tint
  "The colour, [r g b], a curve of the parameter spec describes is drawn in at v, 0 to 1:
   its :tint (:hue, what red turns into; :saturation; :red :green :blue, that light from
   grey up), for a parameter that sets a colour. nil for one with none."
  [spec v]
  (let [v (double v)
        grey 0.5
        channel (fn [k] (assoc [(- grey (* 0.2 v)) (- grey (* 0.2 v)) (- grey (* 0.2 v))] k (+ grey (* 0.5 v))))]
    (case (:tint spec)
      :hue (colors/hsv->normalized (scaled v spec) 0.9 1.0)
      :saturation (colors/hsv->normalized 36.0 (Math/clamp (double (scaled v spec)) 0.0 1.0) 1.0)
      :red (channel 0)
      :green (channel 1)
      :blue (channel 2)
      nil)))

(defn param-specs
  "{key spec} of effect-def's parameters a curve can drive (C-4.2): :float or
   :int with a number :min and :max."
  [effect-def]
  (into {}
        (keep (fn [{:keys [key type min max] :as spec}]
                (when (and (#{:float :int} type) (number? min) (number? max))
                  [key spec])))
        (:parameters effect-def)))

(defn automatable-specs
  "{key spec} of effect-def's parameters supporting continuous or stepped
   automation: :float/:int with bounds, plus :boolean and :choice."
  [effect-def]
  (into {}
        (keep (fn [{:keys [key type min max choices] :as spec}]
                (cond
                  (and (#{:float :int} type) (number? min) (number? max)) [key spec]
                  (= :boolean type) [key (assoc spec :step? true)]
                  (and (= :choice type) (seq choices)) [key (assoc spec :step? true)])))
        (:parameters effect-def)))

(def ^:private ^:const thin-chunk
  1024)

(defn- thin-run
  [pts epsilon]
  (let [pts (vec pts)
        n (count pts)
        eps (double epsilon)]
    (if (<= n 2)
      pts
      (let [keep? (boolean-array n)]
        (aset keep? 0 true)
        (aset keep? (dec n) true)
        (loop [stack (list [0 (dec n)])]
          (when-let [[i j] (first stack)]
            (let [i (long i) j (long j)
                  [xi vi] (nth pts i) [xj vj] (nth pts j)
                  xi (double xi) vi (double vi) dx (- (double xj) xi) dv (- (double vj) vi)
                  [far d] (loop [k (inc i) far -1 d 0.0]
                            (if (< k j)
                              (let [[xk vk] (nth pts k)
                                    line (if (pos? dx) (+ vi (* dv (/ (- (double xk) xi) dx))) vi)
                                    dk (Math/abs (- (double vk) line))]
                                (if (> dk d) (recur (inc k) k dk) (recur (inc k) far d)))
                              [far d]))
                  far (long far)]
              (if (and (>= far 0) (> (double d) eps))
                (do (aset keep? far true)
                    (recur (conj (rest stack) [i far] [far j])))
                (recur (rest stack))))))
        (into [] (keep-indexed (fn [i p] (when (aget keep? (long i)) p))) pts)))))

(defn thin
  "samples ([beat value], ascending) thinned to the points a line needs within
   epsilon (Ramer–Douglas–Peucker on value, in chunks with their ends kept)."
  [samples epsilon]
  (let [pts (vec samples)
        n (count pts)]
    (if (<= n thin-chunk)
      (thin-run pts epsilon)
      (loop [i 0 out []]
        (let [j (min (dec n) (+ i (dec thin-chunk)))
              part (thin-run (subvec pts i (inc j)) epsilon)
              out (into out (if (seq out) (rest part) part))]
          (if (>= j (dec n)) out (recur j out)))))))

(def thin-epsilon
  "How far, in value (0 to 1), a thinned point may sit off the line
   between the points thin keeps: a recorded fader's, and a drawn curve's."
  0.004)

(def ^:private ^:const bend-samples 64)

(defn- rest-of-bend
  [p0 p1 ^double beat]
  (let [x0 (double (nth p0 0))
        x1 (double (nth p1 0))
        t0 (/ (- beat x0) (- x1 x0))
        n (double bend-samples)
        steps (range 1 bend-samples)
        ts (into (sorted-set)
                 (concat (map #(+ t0 (* (- 1.0 t0) (/ (double %) n))) steps)
                         (map #(Math/pow t0 (- 1.0 (/ (double %) n))) steps)))
        at (fn [t] (let [b (+ x0 (* (double t) (- x1 x0)))]
                     (when (< beat b x1) [b (value-at [p0 p1] b)])))]
    (pop (thin (-> [[beat (value-at [p0 p1] beat)]]
                   (into (keep at) ts)
                   (conj [x1 (double (nth p1 1))]))
               thin-epsilon))))

(defn onward
  "pts (normal form, at least one point) from beat on, the first at beat:
   what plays after beat is unchanged, but the rest of a bent segment
   becomes straight pieces within thin-epsilon of it."
  [pts ^double beat]
  (let [pts (vec pts)
        k (index-after pts beat)
        p0 (when (< 0 k (count pts)) (nth pts (dec k)))
        shape (when p0 (nth p0 2 nil))
        v (value-at pts beat)]
    (into (cond
            (nil? shape) [[beat v]]
            (or (= :step shape) (== beat (double (nth p0 0)))) [[beat v shape]]
            :else (rest-of-bend p0 (nth pts k) beat))
          (subvec pts k))))

