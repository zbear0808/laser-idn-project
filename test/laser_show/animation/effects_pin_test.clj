(ns laser-show.animation.effects-pin-test
  "Every point effect, modulator and preset draws as recorded in
   effects_pin.edn, to 1/65536 (effects-as-recorded-test); odd and
   infinite colours pass or fail as they did; util/mod-double is core mod,
   bit for bit."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.util :as u])
  (:import [java.util SplittableRandom]))

(def ^:private p2-input-values {[:midi 0 7] 0.7})

(defn- p2-drive [lo hi] {:type :midi :channel 1 :cc 7 :min lo :max hi})

(def ^:private p2-contexts
  [(assoc (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 120.0) :input-values p2-input-values)
   (assoc (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 128.0) :accumulated-beats 1.3 :effective-beats 1.31
          :accumulated-ms 609.0 :time-ms 609.0 :input-values {[:midi 0 7] 0.2})])

(defn- p2-circle [n]
  (vec (for [i (range n)]
         (let [a (* 2.0 Math/PI (/ i (double n)))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) (/ (double (mod i 7)) 6.0) 0.6 (if (even? i) 1.0 0.2)]))))

(defn- p2-odd-frame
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
        {:enabled? true :driver driver :period 4.0 :time-unit :beats :loop-mode :loop
         :edge-behavior :clamp :normalize? true
         :keyframes [{:position 0.0 :params {key lo}}
                     {:position 0.6 :params {key (+ lo (* 0.8 (- hi lo)))} :interpolation :exp-decay}
                     {:position 1.0 :params {key hi}}]}))))

(defn- p2-step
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
  [effect-instance frame ctx]
  (let [failures (volatile! 0)
        out (with-redefs [output-errors/report! (fn [_ _] (vswap! failures inc))]
              (effects/apply-effect-chain frame {:effects [effect-instance]} ctx))]
    [out @failures]))

(defn- p2-run [effect-instance frame ctx]
  (let [[out failures] (p2-apply effect-instance frame ctx)]
    (conj (p2-frame-digest out) failures)))

(defn p2-case-digests
  "{[group case] digest} of every case effects-as-recorded-test hashes, group
   [effect-id param-key] or [:preset id]: compare two runs at the REPL to find
   the case whose hash moved."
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
           [[[:preset id] params] (p2-frame-digest (frame/->vectors (presets/generate-frame-with-params id params {:time-ms 0.0 :effective-beats 0.0})))])
         (for [[params beats] [[{:text "HI"} 0.0] [{:text "café"} 0.0] [{:fit? false :text "HELLO WORLD"} 0.0]
                               [{:motion :scroll} 2.0] [{:motion :scroll :window 1.0 :text "HELLO"} 5.0]]]
           [[[:preset :text] [params beats]]
            (p2-frame-digest (frame/->vectors (presets/generate-frame-with-params :text params {:time-ms 0.0 :effective-beats beats})))]))))

(defn- p2-group-hashes
  []
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
        (map (fn [[group cases]] [group [(count cases) (hash (mapv second cases))]]))
        (group-by ffirst (p2-case-digests))))

(def ^:private p2-golden-file "test/laser_show/animation/effects_pin.edn")

(defn p2-record-golden!
  "Write effects_pin.edn from today's effects. Run once, before phase 2
   changed anything; again only when an effect is added or meant to draw
   otherwise, and then only its lines may change."
  []
  (with-open [w (io/writer p2-golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; Every point effect's and preset's frames before frame-copying phase 2, or when added,")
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

(def ^:private p2-edges
  [0.0 -0.0 1.0 -1.0 0.5 1e-7 -1e-7 1.0000001 0.9999999 1.4 -0.2 5.0 -5.0 60.0 120.0 180.0 240.0 300.0 360.0
   359.99999 -30.0 720.5 ##NaN ##Inf ##-Inf Double/MIN_VALUE Double/MAX_VALUE])

(defn- p2-values
  [n]
  (let [rng (SplittableRandom. 20261206)]
    (into p2-edges
          (mapcat (fn [_] [(- (* 2.0 (.nextDouble rng)) 1.0) (.nextDouble rng) (- (* 800.0 (.nextDouble rng)) 400.0)]))
          (range n))))

(defn- p2-bits
  [v]
  (cond
    (sequential? v) (mapv p2-bits v)
    (instance? Double v) [:d (Double/doubleToRawLongBits v)]
    :else [(.getName (class v)) v]))

(defn- p2-outcome [f]
  (try (p2-bits (f)) (catch Throwable e [:threw (.getName (class e))])))

(deftest mod-double-is-core-mod-test
  (let [vs (p2-values 300)
        rng (SplittableRandom. 20261207)
        n (count vs)
        bad (for [[a b] (concat (for [a p2-edges b [0.5 1.0 ##NaN 1.4 -0.2 360.0]] [a b])
                                (repeatedly 3000 (fn [] [(nth vs (.nextInt rng n)) (nth vs (.nextInt rng n))])))
                  :when (not= (p2-outcome #(double (mod a b))) (p2-outcome #(u/mod-double a b)))]
              [a b])]
    (is (empty? bad) (pr-str (take 5 bad)))))
