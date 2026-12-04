;; Every registered point effect, the shipped effect presets and the shape
;; presets' generators, one call at a time: bytes (ThreadMXBean) and median
;; µs per call, on a lit 1,000-point circle (plans/2026-12-04-frame-copying,
;; the phase 1 before/after). Each effect three ways: its defaults; its
;; first numeric parameter on a sine (period 1 beat); the same parameter on
;; a per-point :pos-x modulator. An effect without a numeric parameter gets
;; a static non-default value instead of the sine where its default skips
;; the work. Each preset chain as shipped (resources/effect-presets, read as
;; effect-presets-test reads them: nothing in src/ loads them). Each shape
;; preset at its default :num-points and at its maximum.
;; Every case is warmed in a first pass over all of them (so each call site
;; has seen them all, as in the app), then warmed again, then counted and
;; timed. From the worktree's root:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Dprobe.out=… -M:mac-arm:dev -i scratch/fx_probe.clj
;;   clj -J-XX:+UseZGC -J-XX:NewRatio=1 -J-Dprobe.out=… -M:mac-arm:dev -i scratch/fx_probe.clj
(ns perf.fx-probe
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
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
           [java.lang.management ManagementFactory]))

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))

(defn machine []
  (let [os (ManagementFactory/getOperatingSystemMXBean)
        args (.getInputArguments (ManagementFactory/getRuntimeMXBean))]
    (format "%s %s, %d cores, load average %.2f, Java %s, EA %s, GC %s"
            (System/getProperty "os.name") (System/getProperty "os.arch")
            (.availableProcessors (Runtime/getRuntime)) (.getSystemLoadAverage os) (System/getProperty "java.version")
            (if (some #{"-XX:-DoEscapeAnalysis"} args) "off" "on")
            (or (some #(second (re-find #"-XX:\+Use(\w+GC)" %)) args) "default"))))

(def circle
  "1,000 lit points on a circle of radius 0.5, one warm colour."
  (mapv (fn [i] (let [a (/ (* 2.0 Math/PI i) 1000)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 0.6 0.2]))
        (range 1000)))

(def timing-ctx
  "Beat 2.468 at 120 BPM, as effect-presets-test's contexts are made."
  {:time-ms 1234.0 :bpm 120.0 :accumulated-ms 1234.0 :accumulated-beats 2.468 :effective-beats 2.468 :phase-offset 0.0})

(def ^:private ranges
  "The numeric parameter each effect's sine and :pos-x cases move, and over
   what, inside its declared range."
  {:scale [:x-scale 0.7 1.3] :smart-size [:x-scale 0.7 1.3] :translate [:x -0.3 0.3] :rotation [:angle -45.0 45.0]
   :corner-pin [:tl-x -1.0 -0.8] :lens-distortion [:k1 -0.2 0.2] :hue-shift [:degrees -90.0 90.0]
   :oklab-hue-shift [:degrees -90.0 90.0] :saturation [:amount 0.0 1.0] :color-filter [:r-mult 0.5 1.5]
   :set-hue [:hue 0.0 360.0] :set-color [:red 0.0 1.0] :intensity [:amount 0.0 1.0] :threshold [:threshold 0.0 0.5]
   :trace-fade [:period 0.5 2.0] :decimate [:kpps 10 40]})

(def ^:private statics
  "A static value for the effects with no numeric parameter whose default
   does less than their use: the identity curve skips the effect."
  {:rgb-curves {:r-curve-points [[0.0 0.0] [0.5 0.4] [1.0 1.0]]}
   :blackout {:enabled true}
   :axis-transform {:mirror-x? true :swap-axes? true}})

(def ^:private resolved-once
  "Effects that resolve their parameters once a frame
   (effects/resolve-params-global): a per-point modulator means nothing there."
  #{:decimate :blackout :rgb-curves :axis-transform})

(defn- chain [effect-id params]
  {:effects [{:id (java.util.UUID. 7 (hash effect-id)) :effect-id effect-id :enabled? true :params params}]})

(defn- effect-cases []
  (for [e (sort-by (comp name :id) (effects/list-effects))
        :when (not (effects/zone-stage-effect? e))
        :let [id (:id e)
              [k lo hi] (get ranges id)]
        [way params] (cond-> [["defaults" {}]]
                       k (conj [(str "sine " (name k)) {k {:type :sine :min lo :max hi :period 1.0}}])
                       (get statics id) (conj ["static" (get statics id)])
                       (and k (not (resolved-once id))) (conj [(str "pos-x " (name k)) {k {:type :pos-x :min lo :max hi}}]))]
    {:kind :effect :name (str (name id) ", " way)
     :f (let [c (chain id params)] #(effects/apply-effect-chain circle c timing-ctx))}))

(defn- preset-cases []
  (for [n ["rainbow-by-points" "rainbow-time-oscillation" "desaturated-oscillator" "strobe" "trace-fade"
           "x-position-oscillator" "y-position-oscillator" "shrink-grow-oscillator"]
        :let [c {:effects (:effects (edn/read-string (slurp (io/resource (str "effect-presets/" n ".edn")))))}]]
    {:kind :effect-preset :name (str "preset " n) :f #(effects/apply-effect-chain circle c timing-ctx)}))

(defn- generator-cases []
  (concat
   (for [p presets/all-presets
         :let [id (:id p)
               {:keys [default max]} (some #(when (= :num-points (:key %)) %) (:parameters p))]
         [way n] [["default" default] ["max" max]]]
     {:kind :generator :name (format "%s, num-points %d (%s)" (name id) n way)
      :f #(presets/generate-frame-with-params id {:num-points n})})
   [{:kind :generator :name "star, num-points 32 spikes 12 (max)"
     :f #(presets/generate-frame-with-params :star {:num-points 32 :spikes 12})}
    {:kind :generator :name "beam-fan, num-points 32 repeats 10 (max)"
     :f #(presets/generate-frame-with-params :beam-fan {:num-points 32 :repeats-per-beam 10})}]))

(defn- measure
  "[bytes per call, median µs per call] of (f) after warm calls."
  [f warm runs]
  (dotimes [_ warm] (f))
  (let [b0 (.getCurrentThreadAllocatedBytes mx)
        _ (dotimes [_ runs] (f))
        bytes (/ (- (.getCurrentThreadAllocatedBytes mx) b0) (double runs))
        ns (let [a (long-array runs)]
             (dotimes [i runs] (let [t0 (System/nanoTime)] (f) (aset a i (- (System/nanoTime) t0))))
             (java.util.Arrays/sort a)
             a)]
    [bytes (/ (aget ns (quot runs 2)) 1e3)]))

(defn -main []
  (println (machine))
  (let [cases (vec (concat (effect-cases) (preset-cases) (generator-cases)))
        warm (Long/getLong "probe.warm" 1500)
        runs (Long/getLong "probe.runs" 600)]
    ;; Every call site sees every case before any is measured
    (dotimes [_ 2] (doseq [{:keys [f]} cases] (dotimes [_ 200] (f))))
    (let [results (vec (for [{:keys [name f kind]} cases]
                         (let [_ (oe/clear!)
                               [bytes us] (measure f warm runs)
                               out (f)
                               errors (keys (oe/snapshot))]
                           (println (format "%-48s %,12.0f B %9.1f µs  %5d pts%s" name bytes us (count out)
                                            (if (seq errors) (str "  ERRORS " (pr-str errors)) "")))
                           {:kind kind :name name :bytes bytes :us us :points (count out) :errors (vec errors)})))]
      (when-let [out (System/getProperty "probe.out")]
        (spit out (pr-str {:machine (machine) :results results}))))))

(-main)
(flush)
(shutdown-agents)
(System/exit 0)
