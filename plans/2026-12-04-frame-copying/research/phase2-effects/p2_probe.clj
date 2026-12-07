;; Phase 2 probe (frame-copying): bytes per call of effect chains and
;; generators, and the frames they make, so before and after compare.
;; Run from fcr3's root, escape analysis off as the scorecard counts:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -J-Dp2.out=scratch/before.edn -M:mac-arm:dev -i scratch/p2_probe.clj
(ns p2-probe
  (:require [clojure.edn :as edn]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.presets :as presets]
            [laser-show.backend.output-errors :as oe])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]
           [java.nio ByteBuffer]
           [java.security MessageDigest]
           [java.util SplittableRandom]))

(defn- allocated ^long []
  (.getCurrentThreadAllocatedBytes ^ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defn- bytes-per-call ^double [f]
  (dotimes [i 3000] (f i))
  (let [before (allocated)]
    (dotimes [i 500] (f (+ 3000 i)))
    (/ (- (allocated) before) 500.0)))

(defn- circle-frame [n]
  (vec (for [i (range n)]
         (let [a (* 2.0 Math/PI (/ i (double n)))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(defn- drive [lo hi] {:type :midi :channel 1 :cc 7 :min lo :max hi})
(def input-values {[:midi 0 7] 0.7})
(defn- effect [n effect-id params]
  {:id (java.util.UUID. 0 n) :effect-id effect-id :enabled? true :params params})

(def four-effects
  [(effect 1 :intensity {:amount (drive 1.0 2.0)})
   (effect 2 :scale {:x-scale (drive 1.0 1.3) :y-scale (drive 1.0 1.3)})
   (effect 3 :rotation {:angle (drive 0.0 25.0)})
   (effect 4 :hue-shift {:degrees (drive 0.0 40.0)})])

(def ctx (assoc (cue-timing/get-global-timing-context {} 120.0) :input-values input-values))

(def circle (circle-frame 1000))

(def byte-cases
  "[name chain] each counted on the 1,000-point circle."
  [[:chain-1fx (subvec four-effects 0 1)]
   [:chain-4fx four-effects]
   [:intensity-static [(effect 1 :intensity {:amount 1.7})]]
   [:intensity-pos-x [(effect 1 :intensity {:amount {:type :pos-x :min 0.5 :max 1.5}})]]
   [:scale-static [(effect 2 :scale {:x-scale 1.1 :y-scale 0.9})]]
   [:scale-global [(effect 2 :scale {:x-scale (drive 1.0 1.3) :y-scale (drive 1.0 1.3)})]]
   [:scale-radial [(effect 2 :scale {:x-scale {:type :radial :min 0.8 :max 1.2} :y-scale 1.0})]]
   [:rotation-global [(effect 3 :rotation {:angle (drive 0.0 25.0)})]]
   [:hue-static [(effect 4 :hue-shift {:degrees 40.0})]]
   [:hue-global [(effect 4 :hue-shift {:degrees (drive 0.0 40.0)})]]
   [:hue-point-index [(effect 4 :hue-shift {:degrees {:type :point-index :min 0.0 :max 90.0}})]]])

(defn- count-bytes []
  (into (sorted-map)
        (concat
         (for [[k chain] byte-cases]
           (do (oe/clear!)
               [k (Math/round (bytes-per-call (fn [_] (effects/apply-effect-chain circle {:effects chain} ctx))))]))
         [[:gen-circle-999 (Math/round (bytes-per-call (fn [_] (presets/generate-frame-with-params :circle {:num-points 999}))))]
          [:gen-wave-256 (Math/round (bytes-per-call (fn [_] (presets/generate-frame-with-params :wave {:num-points 256}))))]
          [:gen-star-32 (Math/round (bytes-per-call (fn [_] (presets/generate-frame-with-params :star {:num-points 32}))))]])))

;; Frames for the before/after comparison

(defn- mixed-frame
  "Points as effects can meet them: blanked, at the ends, NaN in a channel
   (when nan?), -0.0, past the ranges (a deferred clamp), colours past 0-1."
  [^SplittableRandom rng n nan?]
  (vec (for [_ (range n)]
         (let [xy #(case (.nextInt rng 12) 0 -1.0 1 1.0 2 -0.0 3 1.7 4 -2.5 (- (* 2.0 (.nextDouble rng)) 1.0))
               c #(case (.nextInt rng 10) 0 0.0 1 1.0 2 -0.0 3 (if nan? ##NaN 1e-7) 4 1.4 5 -0.2 (.nextDouble rng))]
           (if (zero? (.nextInt rng 4))
             [(xy) (xy) 0.0 0.0 0.0]
             [(xy) (xy) (c) (c) (c)])))))

(defn- numeric-params [effect-def]
  (filter #(#{:float :int} (:type %)) (:parameters effect-def)))

(defn- variants
  "Param maps for an effect: its defaults, then each numeric parameter at
   a static value, a global modulator, and per-point pos-x, radial,
   point-index and angle modulators."
  [effect-def]
  (cons {}
        (for [{:keys [key min max]} (numeric-params effect-def)
              :let [lo (double (or min -1.0)) hi (double (or max 1.0))
                    mid (+ lo (* 0.37 (- hi lo)))]
              v [mid
                 (drive lo hi)
                 {:type :sine :min lo :max hi :period 1.0}
                 {:type :pos-x :min lo :max hi}
                 {:type :radial :min lo :max (+ hi 1.0)}
                 {:type :point-index :min (- lo 1.0) :max hi}
                 {:type :angle :min lo :max hi}]]
          {key v})))

(defn- spatial-keyframes [effect-def]
  (when-let [{:keys [key min max]} (first (numeric-params effect-def))]
    (let [lo (double (or min -1.0)) hi (double (or max 1.0))]
      (for [driver [:point-index :pos-x :radial]]
        {:enabled? true :driver driver :period 4.0 :time-unit :beats
         :keyframes [{:position 0.0 :params {key lo}}
                     {:position 0.6 :params {key (+ lo (* 0.8 (- hi lo)))} :interpolation :ease-in}
                     {:position 1.0 :params {key hi}}]}))))

(defn- digest [frame]
  (let [md (MessageDigest/getInstance "SHA-256")
        bb (ByteBuffer/allocate 8)]
    (doseq [pt frame v pt]
      (.clear bb)
      (if (instance? Double v)
        (.putLong bb (Double/doubleToRawLongBits v))
        (.putLong bb (long (hash [(str (class v)) (str v)]))))
      (.update md (.array bb)))
    (apply str (map #(format "%02x" (bit-and 0xff (long %))) (.digest md)))))

(def contexts
  [ctx
   (assoc (cue-timing/get-global-timing-context {} 128.0) :accumulated-beats 1.3 :effective-beats 1.31
          :accumulated-ms 609.0 :time-ms 609.0 :input-values {[:midi 0 7] 0.2})])

(defn- frame-cases []
  (let [rng (SplittableRandom. 20261205)
        frames [circle (mixed-frame rng 300 true) (mixed-frame rng 300 false)]]
    (for [effect-def (sort-by :id (effects/list-effects))
          :when (not (effects/zone-stage-effect? effect-def))
          params (variants effect-def)
          [fi frame] (map-indexed vector frames)
          [ci c] (map-indexed vector contexts)
          clamp-after [nil false]
          :when (or (nil? clamp-after) (:transforms-xy? effect-def))]
      [[(:id effect-def) params fi ci clamp-after]
       (cond-> {:id (java.util.UUID. 9 9) :effect-id (:id effect-def) :enabled? true :params params}
         (some? clamp-after) (assoc :clamp-after? clamp-after))
       frame c])))

(defn- keyframe-cases []
  (for [effect-def (sort-by :id (effects/list-effects))
        :when (not (effects/zone-stage-effect? effect-def))
        km (spatial-keyframes effect-def)]
    [[(:id effect-def) :keyframes (:driver km)]
     {:id (java.util.UUID. 9 8) :effect-id (:id effect-def) :enabled? true :params {} :keyframe-modulator km}
     circle ctx]))

(defn- run-frames []
  (into (sorted-map-by (fn [a b] (compare (pr-str a) (pr-str b))))
        (for [[k instance frame c] (concat (frame-cases) (keyframe-cases))]
          (do (oe/clear!)
              (let [out (effects/apply-effect-chain frame {:effects [instance]} c)]
                [k {:n (count out) :sha (digest out) :errors (count (oe/snapshot))}])))))

(defn- prototyped-frames
  "The prototyped effects' frames whole, for =, and every preset's."
  []
  (let [mixed (mixed-frame (SplittableRandom. 77) 300 false)]
    (into (sorted-map-by (fn [a b] (compare (pr-str a) (pr-str b))))
          (concat
           (for [[k chain] byte-cases
                 [fi frame] [[0 circle] [2 mixed]]
                 [ci c] (map-indexed vector contexts)]
             [[k fi ci] (effects/apply-effect-chain frame {:effects chain} c)])
           (for [{:keys [id]} presets/all-presets
                 params [{} {:red 1.5 :green -0.2 :blue 0.3} {:red 0.0 :green 0.0 :blue 0.0} {:num-points 7}]]
             [[:preset id params] (presets/generate-frame-with-params id params)])))))

(let [out (System/getProperty "p2.out" "scratch/out.edn")
      frames (run-frames)
      whole (prototyped-frames)
      bytes (count-bytes)]
  (spit out (pr-str {:bytes bytes :frames frames :whole whole
                     :jvm (System/getProperty "java.vm.version")
                     :ea (str (some #(when (.contains ^String % "EscapeAnalysis") %)
                                    (.getInputArguments (ManagementFactory/getRuntimeMXBean))))}))
  (println "frame cases:" (count frames) "errors in" (count (filter (comp pos? :errors val) frames)))
  (doseq [[k v] bytes] (println (format "  %-18s %,12d" (name k) v)))
  (shutdown-agents)
  (System/exit 0))
