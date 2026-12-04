(ns laser-show.animation.effects-pin-test
  "What phase 2 of plans/2026-12-04-frame-copying (effects that box nothing
   but a new point's numbers) must leave as it was.

   - effects-as-recorded-test: every registered point effect under its
     defaults, each numeric parameter at a static value, a global
     modulator, a sine and four per-point modulators, and its spatial
     keyframes, on a lit circle and two odd frames, at two times, with the
     deferred clamp on and off; and every preset's frame. Each frame's
     numbers in steps of 1/65536 (legacy-shows-test's rule: the last bits of
     Math/sin differ from machine to machine), NaN and infinities kept
     apart, hashed by effect and parameter against effects_pin.edn,
     recorded before the rewrite (p2-record-golden!).
   - odd-points-pass-colour-effects-test: a point whose x or y isn't a
     number passes a colour effect with static parameters, as it did.
   - the point makers, the colour conversions and the per-point compilers
     against copies of them as they were (p2-…-as-before), and
     util/mod-double against clojure.core/mod, bit for bit, on seeded
     values."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.colors :as colors]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.common :as common]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.interpolation :as interp]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-evaluators :as me]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t]
            [laser-show.backend.output-errors :as oe]
            [laser-show.common.util :as u])
  (:import [java.util SplittableRandom]))


(def ^:private p2-input-values {[:midi 0 7] 0.7})

(defn- p2-drive [lo hi] {:type :midi :channel 1 :cc 7 :min lo :max hi})

(def ^:private p2-contexts
  [(assoc (cue-timing/get-global-timing-context {} 120.0) :input-values p2-input-values)
   (assoc (cue-timing/get-global-timing-context {} 128.0) :accumulated-beats 1.3 :effective-beats 1.31
          :accumulated-ms 609.0 :time-ms 609.0 :input-values {[:midi 0 7] 0.2})])

(defn- p2-circle [n]
  (vec (for [i (range n)]
         (let [a (* 2.0 Math/PI (/ i (double n)))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) (/ (double (mod i 7)) 6.0) 0.6 (if (even? i) 1.0 0.2)]))))

(defn- p2-odd-frame
  "Points as effects can meet them: blanked, at the ends, NaN in a channel
   (when nan?), -0.0, past the ranges (a deferred clamp), colours past 0-1."
  [^SplittableRandom rng n nan?]
  (vec (for [_ (range n)]
         (let [xy #(case (.nextInt rng 12) 0 -1.0 1 1.0 2 -0.0 3 1.7 4 -2.5 (- (* 2.0 (.nextDouble rng)) 1.0))
               c #(case (.nextInt rng 10) 0 0.0 1 1.0 2 -0.0 3 (if nan? ##NaN 1e-7) 4 1.4 5 -0.2 (.nextDouble rng))]
           (if (zero? (.nextInt rng 4))
             [(xy) (xy) 0.0 0.0 0.0]
             [(xy) (xy) (c) (c) (c)])))))

(def ^:private p2-frames
  (let [rng (SplittableRandom. 20261205)]
    [(p2-circle 120) (p2-odd-frame rng 120 true) (p2-odd-frame rng 120 false)]))

(defn- p2-numeric-params [effect-def]
  (filter #(#{:float :int} (:type %)) (:parameters effect-def)))

(defn- p2-variants
  "[parameter-key params] for an effect: its defaults (nil), then each
   numeric parameter at a static value, a global modulator, a sine, and
   per-point pos-x, radial, point-index and angle modulators, some past its
   range (the effect keeps them in it)."
  [effect-def]
  (cons [nil {}]
        (for [{:keys [key min max]} (p2-numeric-params effect-def)
              :let [lo (double (or min -1.0)) hi (double (or max 1.0))]
              v [(+ lo (* 0.37 (- hi lo)))
                 (p2-drive lo hi)
                 {:type :sine :min lo :max hi :period 1.0}
                 {:type :pos-x :min lo :max hi}
                 {:type :radial :min lo :max (+ hi 1.0)}
                 {:type :point-index :min (- lo 1.0) :max hi}
                 {:type :angle :min lo :max hi}]]
          [key {key v}])))

(defn- p2-spatial-keyframes [effect-def]
  (when-let [{:keys [key min max]} (first (p2-numeric-params effect-def))]
    (let [lo (double (or min -1.0)) hi (double (or max 1.0))]
      (for [driver [:point-index :pos-x :radial]]
        {:enabled? true :driver driver :period 4.0 :time-unit :beats
         :keyframes [{:position 0.0 :params {key lo}}
                     {:position 0.6 :params {key (+ lo (* 0.8 (- hi lo)))} :interpolation :exp-decay}
                     {:position 1.0 :params {key hi}}]}))))

(defn- p2-step
  "A frame's number in steps of 1/65536; NaN, the infinities, -0.0 and
   anything not a Double apart. Changes smaller than a step don't show: the
   bit-for-bit check is research/phase2-effects/p2_probe.clj's, run before
   and after each change of phase 2."
  [v]
  (cond
    (not (instance? Double v)) [(.getName (class v)) v]
    (Double/isNaN v) :nan
    (Double/isInfinite v) (if (pos? (double v)) :inf :-inf)
    (and (zero? (double v)) (neg? (Math/copySign 1.0 (double v)))) :-0
    :else (Math/round (* 65536.0 (double v)))))

(defn- p2-frame-digest [frame]
  [(count frame) (hash (mapv #(mapv p2-step %) frame))])

(defn- p2-apply
  "[frame' failures]: effect-instance applied to frame as a chain of one,
   and how many failures the chain reported (output-errors/report!,
   counted here, not logged)."
  [effect-instance frame ctx]
  (let [failures (volatile! 0)
        out (with-redefs [oe/report! (fn [_ _] (vswap! failures inc))]
              (effects/apply-effect-chain frame {:effects [effect-instance]} ctx))]
    [out @failures]))

(defn- p2-run [effect-instance frame ctx]
  (let [[out failures] (p2-apply effect-instance frame ctx)]
    (conj (p2-frame-digest out) failures)))

(defn p2-case-digests
  "{[group case] digest} of every case effects-as-recorded-test hashes: a
   group is [effect-id parameter-key] (nil for its defaults, :keyframes for
   its spatial keyframes) or [:preset id]. Compare two runs of it (before
   and after a change, at the REPL) to find the case a group's hash moved
   for."
  []
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
        (concat
         (for [effect-def (sort-by :id (effects/list-effects))
               :when (not (effects/zone-stage-effect? effect-def))
               [k params] (p2-variants effect-def)
               [fi frame] (map-indexed vector p2-frames)
               [ci ctx] (map-indexed vector p2-contexts)
               clamp-after [nil false]
               :when (or (nil? clamp-after) (:transforms-xy? effect-def))]
           [[[(:id effect-def) k] [params fi ci clamp-after]]
            (p2-run (cond-> {:id (java.util.UUID. 9 9) :effect-id (:id effect-def) :enabled? true :params params}
                      (some? clamp-after) (assoc :clamp-after? clamp-after))
                    frame ctx)])
         (for [effect-def (sort-by :id (effects/list-effects))
               :when (not (effects/zone-stage-effect? effect-def))
               km (p2-spatial-keyframes effect-def)]
           [[[(:id effect-def) :keyframes] (:driver km)]
            (p2-run {:id (java.util.UUID. 9 8) :effect-id (:id effect-def) :enabled? true :params {} :keyframe-modulator km}
                    (first p2-frames) (first p2-contexts))])
         (for [{:keys [id]} presets/all-presets
               params [{} {:red 1.5 :green -0.2 :blue 0.3} {:red 0.0 :green 0.0 :blue 0.0} {:num-points 7}]]
           [[[:preset id] params] (p2-frame-digest (presets/generate-frame-with-params id params))]))))

(defn- p2-group-hashes
  "{group [cases hash]}: p2-case-digests by group."
  []
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
        (map (fn [[group cases]] [group [(count cases) (hash (mapv second cases))]]))
        (group-by ffirst (p2-case-digests))))

(def ^:private p2-golden-file "test/laser_show/animation/effects_pin.edn")

(defn p2-record-golden!
  "Write effects_pin.edn from today's effects. Run once, before phase 2
   changed anything; never again unless an effect is meant to draw
   otherwise."
  []
  (with-open [w (io/writer p2-golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; Every point effect's and preset's frames before frame-copying phase 2,")
      (println ";; {[effect-id parameter-key] [cases hash]} (laser-show.animation.effects-pin-test).")
      (pprint/pprint (p2-group-hashes)))))

(deftest effects-as-recorded-test
  (let [golden (edn/read-string (slurp (io/resource "laser_show/animation/effects_pin.edn")))
        now (p2-group-hashes)]
    (is (= (set (keys golden)) (set (keys now))) "the same effects, parameters and presets")
    (doseq [[group v] golden]
      (is (= v (get now group)) (str (pr-str group) " draws otherwise than recorded")))))


(deftest odd-points-pass-colour-effects-test
  (let [frame [[:x nil 0.5 0.4 0.3] [0.1 0.2 0.5 0.4 0.3]]]
    (doseq [[id params] [[:intensity {:amount 0.5}]
                         [:threshold {:threshold 0.45}]
                         [:trace-fade {}]
                         [:blackout {:enabled true}]
                         [:hue-shift {:degrees 30.0}]
                         [:saturation {:amount 0.5}]
                         [:color-filter {:r-mult 0.5 :g-mult 1.5 :b-mult 1.0}]
                         [:set-hue {:hue 90.0}]
                         [:set-color {:red 0.2 :green 0.4 :blue 0.6}]
                         [:oklab-hue-shift {:degrees 30.0}]]]
      (testing id
        (let [[out failures] (p2-apply {:id (java.util.UUID. 9 7) :effect-id id :enabled? true :params params} frame nil)]
          (is (= [:x nil] (subvec (first out) 0 2)))
          (is (zero? failures) "the effect ran, not skipped"))))))


(deftest infinite-colours-fail-as-they-did-test
  ;; Two infinite channels make an HSV effect's hue NaN, and clojure.core/mod
  ;; of NaN throws, so the chain skips the effect for the frame
  (let [frame [[0.1 0.2 ##Inf ##Inf 0.5] [0.1 0.2 0.5 0.4 0.3]]]
    (doseq [id [:hue-shift :saturation :set-hue]]
      (testing id
        (let [[out failures] (p2-apply {:id (java.util.UUID. 9 6) :effect-id id :enabled? true :params {}} frame nil)]
          (is (= 1 failures))
          (is (= frame out)))))))


(deftest a-number-resolver-gives-the-number-test
  (doseq [v [5 0.25 1/2 -0.0 ##NaN]]
    (let [r (effects/make-param-resolver :a {:a v} 0 120 {})]
      (is (identical? v (r 0.0 0.0 0)))
      (is (identical? v (r :x nil 999))))))


(defn- p2-make-point-as-before
  ([x y] (p2-make-point-as-before x y 1.0 1.0 1.0))
  ([x y r g b]
   [(u/clamp (double x) -1.0 1.0)
    (u/clamp (double y) -1.0 1.0)
    (u/clamp (double r) 0.0 1.0)
    (u/clamp (double g) 0.0 1.0)
    (u/clamp (double b) 0.0 1.0)]))

(defn- p2-blanked-point-as-before [x y]
  [(u/clamp (double x) -1.0 1.0)
   (u/clamp (double y) -1.0 1.0)
   0.0 0.0 0.0])

(defn- p2-unit-as-before ^double [^double v]
  (cond (< v 0.0) 0.0
        (> v 1.0) 1.0
        :else v))

(defn- p2-update-point-rgb-as-before [pt ^double new-r ^double new-g ^double new-b]
  [(pt t/X) (pt t/Y) (p2-unit-as-before new-r) (p2-unit-as-before new-g) (p2-unit-as-before new-b)])

(defn- p2-clamp-normalized-as-before [v]
  (u/clamp (double v) 0.0 1.0))

(defn- p2-hsv->normalized-as-before [h s v]
  (let [h' (double (mod (double h) 360.0))
        s' (double s)
        v' (double v)
        c (* v' s')
        x (* c (- 1.0 (Math/abs (- (double (mod (/ h' 60.0) 2.0)) 1.0))))
        m (- v' c)
        [r' g' b'] (cond
                     (< h' 60.0)  [c x 0.0]
                     (< h' 120.0) [x c 0.0]
                     (< h' 180.0) [0.0 c x]
                     (< h' 240.0) [0.0 x c]
                     (< h' 300.0) [x 0.0 c]
                     :else        [c 0.0 x])]
    [(+ (double r') m) (+ (double g') m) (+ (double b') m)]))

(defn- p2-normalized->hsv-as-before [r g b]
  (let [r' (double r)
        g' (double g)
        b' (double b)
        cmax (max r' g' b')
        cmin (min r' g' b')
        delta (- cmax cmin)
        h (double (cond
                    (zero? delta) 0.0
                    (= cmax r') (* 60.0 (double (mod (/ (- g' b') delta) 6.0)))
                    (= cmax g') (* 60.0 (+ (/ (- b' r') delta) 2.0))
                    :else (* 60.0 (+ (/ (- r' g') delta) 4.0))))
        s (if (zero? cmax) 0.0 (/ delta cmax))
        v cmax]
    [(if (neg? h) (+ h 360.0) h) s v]))

(defn- p2-rgb->oklab-as-before [r g b]
  (let [r' (colors/srgb->linear r)
        g' (colors/srgb->linear g)
        b' (colors/srgb->linear b)
        l (+ (* 0.4122214708 r') (* 0.5363325363 g') (* 0.0514459929 b'))
        m (+ (* 0.2119034982 r') (* 0.6806995451 g') (* 0.1073969566 b'))
        s (+ (* 0.0883024619 r') (* 0.2817188376 g') (* 0.6299787005 b'))
        l_ (Math/cbrt l)
        m_ (Math/cbrt m)
        s_ (Math/cbrt s)]
    [(+ (* 0.2104542553 l_) (* 0.7936177850 m_) (* -0.0040720468 s_))
     (+ (* 1.9779984951 l_) (* -2.4285922050 m_) (* 0.4505937099 s_))
     (+ (* 0.0259040371 l_) (* 0.7827717662 m_) (* -0.8086757660 s_))]))

(defn- p2-oklab->rgb-as-before [L a b]
  (let [l_ (+ (double L) (* 0.3963377774 (double a)) (* 0.2158037573 (double b)))
        m_ (- (double L) (* 0.1055613458 (double a)) (* 0.0638541728 (double b)))
        s_ (- (double L) (* 0.0894841775 (double a)) (* 1.2914855480 (double b)))
        l (* l_ l_ l_)
        m (* m_ m_ m_)
        s (* s_ s_ s_)
        r (+ (* 4.0767416621 l) (* -3.3077115913 m) (* 0.2309699292 s))
        g (+ (* -1.2684380046 l) (* 2.6097574011 m) (* -0.3413193965 s))
        b (+ (* -0.0041960863 l) (* -0.7034186147 m) (* 1.7076147010 s))]
    [(colors/linear->srgb r) (colors/linear->srgb g) (colors/linear->srgb b)]))

(defn- p2-oklab->oklch-as-before [L a b]
  (let [C (Math/sqrt (+ (* (double a) (double a)) (* (double b) (double b))))
        h (Math/toDegrees (Math/atan2 (double b) (double a)))]
    [L C (if (neg? h) (+ h 360.0) h)]))

(defn- p2-oklch->oklab-as-before [L C h]
  (let [h-rad (Math/toRadians (double h))]
    [L (* (double C) (Math/cos h-rad)) (* (double C) (Math/sin h-rad))]))

(defn- p2-interpolate-value-as-before ^double [v1 v2 ^double t]
  (+ (* (- 1.0 t) (double v1)) (* t (double v2))))

(defn- p2-compile-point-index-as-before [config point-count]
  (let [min-v (double (get config :min 0.0))
        max-v (double (get config :max 1.0))
        range-v (- max-v min-v)
        wrap? (boolean (get config :wrap? false))
        denom (max 1.0 (double (dec (long point-count))))]
    (if (pos? (long point-count))
      (fn ^double [^double _x ^double _y ^long idx]
        (let [t (/ (double idx) denom)
              t' (if wrap? (u/fmod t 1.0) t)]
          (+ min-v (* t' range-v))))
      (constantly min-v))))

(defn- p2-compile-unified-keyframe-param-as-before [config point-count]
  (let [{:keys [keyframe-mod param-key]} config
        {:keys [keyframes driver normalize?]
         :or {driver :point-index normalize? true}} keyframe-mod
        point-count' (long point-count)]
    (if (seq keyframes)
      (let [sorted-keyframes (vec (sort-by :position keyframes))
            n (count sorted-keyframes)
            pos-fn (case driver
                     :point-index
                     (let [pc (double point-count')
                           denom (max 1.0 (- pc 1.0))]
                       (fn ^double [^double _x ^double _y ^long idx ^long _pc]
                         (if (<= pc 1.0) 0.0 (/ (double idx) denom))))
                     :pos-x (fn ^double [^double x ^double _y ^long _idx ^long _pc] (/ (+ x 1.0) 2.0))
                     :pos-y (fn ^double [^double _x ^double y ^long _idx ^long _pc] (/ (+ y 1.0) 2.0))
                     :radial
                     (let [max-dist (double (if normalize? (Math/sqrt 2.0) 1.0))]
                       (fn ^double [^double x ^double y ^long _idx ^long _pc]
                         (min 1.0 (/ (Math/sqrt (+ (* x x) (* y y))) max-dist))))
                     (constantly 0.0))
            positions (double-array (map :position sorted-keyframes))
            param-values (double-array (map #(double (get-in % [:params param-key] 0.0)) sorted-keyframes))
            interp-modes (mapv #(or (:interpolation %) :linear) sorted-keyframes)]
        (fn ^double [^double x ^double y ^long idx]
          (let [position (double (pos-fn x y idx point-count'))
                first-pos (aget positions 0)
                last-pos (aget positions (dec n))]
            (cond
              (<= position first-pos) (aget param-values 0)
              (>= position last-pos) (aget param-values (dec n))
              :else
              (let [after-idx (loop [i (int 0)]
                                (if (>= i n) nil (if (> (aget positions i) position) i (recur (inc i)))))
                    before-idx (long (if after-idx (dec (long after-idx)) (dec n)))
                    p1 (aget positions before-idx)
                    p2 (aget positions (long (or after-idx 0)))
                    range-val (- p2 p1)
                    t (if (zero? range-val) 0.0 (/ (- position p1) range-val))
                    curved-t (interp/apply-interpolation t (nth interp-modes before-idx))]
                (p2-interpolate-value-as-before (aget param-values before-idx)
                                                (aget param-values (long (or after-idx 0)))
                                                curved-t))))))
      (constantly 0.0))))

(def ^:private p2-edges
  [0.0 -0.0 1.0 -1.0 0.5 1e-7 -1e-7 1.0000001 0.9999999 1.4 -0.2 5.0 -5.0 60.0 120.0 180.0 240.0 300.0 360.0
   359.99999 -30.0 720.5 ##NaN ##Inf ##-Inf Double/MIN_VALUE Double/MAX_VALUE])

(defn- p2-values
  "The edge values, then n seeded ones of each kind: in -1..1, in 0..1, in
   -400..400."
  [n]
  (let [rng (SplittableRandom. 20261206)]
    (into p2-edges
          (mapcat (fn [_] [(- (* 2.0 (.nextDouble rng)) 1.0) (.nextDouble rng) (- (* 800.0 (.nextDouble rng)) 400.0)]))
          (range n))))

(defn- p2-bits
  "v as its exact bits and class: NaN's bits, -0.0 apart from 0.0, a
   shared Double alike with a new one."
  [v]
  (cond
    (sequential? v) (mapv p2-bits v)
    (instance? Double v) [:d (Double/doubleToRawLongBits v)]
    :else [(.getName (class v)) v]))

(defn- p2-outcome [f]
  (try (p2-bits (f)) (catch Throwable e [:threw (.getName (class e))])))

(defn- p2-same? [old new]
  (= (p2-outcome old) (p2-outcome new)))

(defn- p2-triples
  "[a b c] from vs: every combination of the edges, and seeded triples."
  [vs]
  (let [rng (SplittableRandom. 20261207)
        n (count vs)]
    (concat (for [a p2-edges b [0.0 0.5 1.0 ##NaN 1.4] c [0.0 0.3 1.0 -0.2]] [a b c])
            (repeatedly 3000 (fn [] [(nth vs (.nextInt rng n)) (nth vs (.nextInt rng n)) (nth vs (.nextInt rng n))])))))

(deftest point-makers-as-before-test
  (let [vs (p2-values 300)
        bad (atom [])]
    (doseq [[a b c] (p2-triples vs)
            :let [d (nth vs (mod (hash [a b c]) (count vs)))]]
      (doseq [[what old new] [[:make-point-2 #(p2-make-point-as-before a b) #(t/make-point a b)]
                              [:make-point-5 #(p2-make-point-as-before a b c d a) #(t/make-point a b c d a)]
                              [:make-point-5-long #(p2-make-point-as-before 0 1 1 0 2) #(t/make-point 0 1 1 0 2)]
                              [:blanked-point #(p2-blanked-point-as-before a b) #(t/blanked-point a b)]
                              [:update-point-rgb #(p2-update-point-rgb-as-before [a b 0.1 0.2 0.3] a b c)
                               #(t/update-point-rgb [a b 0.1 0.2 0.3] a b c)]
                              [:clamp-normalized #(p2-clamp-normalized-as-before a) #(common/clamp-normalized a)]]
              :when (not (p2-same? old new))]
        (swap! bad conj [what a b c d])))
    (is (empty? @bad) (pr-str (take 5 @bad)))))

(deftest colours-as-before-test
  (let [vs (p2-values 300)
        bad (atom [])]
    (doseq [[a b c] (p2-triples vs)]
      (doseq [[what old new] [[:hsv->normalized #(p2-hsv->normalized-as-before a b c) #(colors/hsv->normalized a b c)]
                              [:normalized->hsv #(p2-normalized->hsv-as-before a b c) #(colors/normalized->hsv a b c)]
                              [:rgb->oklab #(p2-rgb->oklab-as-before a b c) #(colors/rgb->oklab a b c)]
                              [:oklab->rgb #(p2-oklab->rgb-as-before a b c) #(colors/oklab->rgb a b c)]
                              [:oklab->oklch #(p2-oklab->oklch-as-before a b c) #(colors/oklab->oklch a b c)]
                              [:oklch->oklab #(p2-oklch->oklab-as-before a b c) #(colors/oklch->oklab a b c)]
                              [:interpolate-value #(p2-interpolate-value-as-before a b c) #(interp/interpolate-value a b c)]
                              [:mod-double #(double (mod a b)) #(u/mod-double a b)]]
              :when (not (p2-same? old new))]
        (swap! bad conj [what a b c])))
    (is (empty? @bad) (pr-str (take 5 @bad)))))

(defn- p2-call [f x y idx]
  (p2-outcome #(f x y idx)))

(deftest compiled-modulators-as-before-test
  (let [vs (p2-values 100)
        points (for [i (range 0 (count vs) 3)] [(nth vs i) (nth vs (mod (* 7 i) (count vs))) (long (mod (* 13 i) 140))])
        keyframes [{:position 0.0 :params {:a -1.0}}
                   {:position 0.6 :params {:a 0.8} :interpolation :exp-decay}
                   {:position 0.6 :params {:a 0.2} :interpolation :step}
                   {:position 1.0 :params {:a 2.0} :interpolation :exp-grow}]
        bad (atom [])]
    (doseq [pc [0 1 2 120]
            [what old new]
            (concat
             (for [cfg [{:min 0.0 :max 1.0} {:min -1.0 :max 3.0 :wrap? true}]]
               [[:point-index cfg] (p2-compile-point-index-as-before cfg pc) (me/compile-point-index cfg pc)])
             (for [driver [:point-index :pos-x :pos-y :radial :nonesuch]
                   normalize? [true false]
                   kfs [keyframes [] (take 1 keyframes)]
                   :let [cfg {:param-key :a :keyframe-mod {:driver driver :normalize? normalize? :keyframes kfs}}]]
               [[:keyframes driver normalize? (count kfs)]
                (p2-compile-unified-keyframe-param-as-before cfg pc)
                (me/compile-unified-keyframe-param cfg pc)]))
            [x y idx] points
            :when (not= (p2-call old x y idx) (p2-call new x y idx))]
      (swap! bad conj [what pc x y idx]))
    (testing "a bounded one, as within bounds it"
      (doseq [pc [1 120]
              cfg [{:type :pos-x :min -3.0 :max 3.0} {:type :radial :min 0.0 :max 4.0} {:type :point-index :min -2.0 :max 2.0}]
              [lo hi] [[-1.0 1.0] [nil 0.5] [0.0 nil] [nil nil]]
              :let [free (mod/compile-per-point-modulator cfg pc)
                    old (fn [x y idx] (mod/within (free x y idx) lo hi))
                    new (mod/compile-per-point-modulator (mod/bounded cfg lo hi) pc)]
              [x y idx] points
              :when (not= (p2-call old x y idx) (p2-call new x y idx))]
        (swap! bad conj [cfg lo hi x y idx])))
    (is (empty? @bad) (pr-str (take 5 @bad)))))
