;; The loads the frame-copying probes measure (plans/2026-12-04-frame-copying):
;; a realistic one and the stress one, each as app state that show-clock/tick!
;; renders, and a played snapshot. Loaded by the other probes; needs the
;; :dev alias (test/ on the classpath).
(ns perf.scenarios
  (:require [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.input.store :as input-store]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.rig-shows :as legacy]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.rigs :as rigs])
  (:import [java.lang.management ManagementFactory]))

(defn machine []
  (let [os (ManagementFactory/getOperatingSystemMXBean)
        args (.getInputArguments (ManagementFactory/getRuntimeMXBean))]
    (format "%s %s, %d cores, load average %.2f, Java %s, EA %s, GC %s"
            (System/getProperty "os.name") (System/getProperty "os.arch")
            (.availableProcessors (Runtime/getRuntime)) (.getSystemLoadAverage os) (System/getProperty "java.version")
            (if (some #{"-XX:-DoEscapeAnalysis"} args) "off" "on")
            (or (some #(second (re-find #"-XX:\+Use(\w+GC)" %)) args) "default"))))

(defn- uuid [hi lo] (java.util.UUID. hi lo))

(defn- fx [n effect-id params]
  {:id (uuid 7 n) :effect-id effect-id :enabled? true :params params})

(defn- preset [n preset-id params target effects]
  (cond-> {:id (uuid 1 n) :type :preset :preset-id preset-id :enabled? true :params params :effects effects}
    target (assoc :target target)))

(def ^:private spin {:type :sine :min 0.0 :max 360.0 :period 4.0})

(defn realistic-state
  "test-support.rig-shows's rig (Lasers 1-3 in All, Laser 2 the split middle with
   a smaller safety zone, Laser 4 off, Crowd out of All) under Left / Right,
   three cues playing of a few hundred points each, an FX cell of two
   effects, and Lasers 1 and 3 calibrated (RGB curves and a corner pin):
   [0 0] a 128-point circle turning, on All; [1 0] a 256-point wave in zone A
   and a star of 10 × 24 points in zone B, the star hue-shifted; [2 0] a beam
   fan of 8 beams, 3 points each, on All."
  []
  (-> (legacy/rig-state)
      (assoc-in [:chains :cue-chains]
                {[0 0] {:items [(preset 0 :circle {:num-points 128} :all [(fx 0 :rotation {:angle spin})])]}
                 [1 0] {:items [(preset 1 :wave {:num-points 256} :zone/a [])
                                (preset 2 :star {:num-points 24} :zone/b [(fx 1 :hue-shift {:degrees 40.0})])]}
                 [2 0] {:items [(preset 3 :beam-fan {:num-points 8 :repeats-per-beam 3} :all [])]}})
      (assoc-in [:chains :effect-chains] {[0 3] {:name "FX" :active? true
                                                 :items [(fx 2 :intensity {:amount 0.8})
                                                         (fx 3 :scale {:x-scale 0.9 :y-scale 0.9})]}})
      (assoc-in [:chains :projector-effects]
                {:p1 {:items [(fx 4 :rgb-curves {:r-curve-points [[0.0 0.0] [0.5 0.4] [1.0 1.0]]})
                              (fx 5 :corner-pin {:tl-x -0.9 :tr-x 0.9})]}
                 :p3 {:items [(fx 6 :corner-pin {:bl-x -0.95 :br-x 0.95})]}})
      (assoc-in [:zone-map :active] :map/left-right)
      (assoc-in [:timing :bpm] 120.0)))

(def realistic-cells [[0 0] [1 0] [2 0]])

(defn stress-state
  "The handoff's stress load, rendered: the shared rig's 100 lasers
   (rigs/shared-rig, Front / Mid / Back), 10 cues each with three 999-point
   circles (1,000 with the dark first point) turning, on All, zone c mod 3
   and the union of zones c and c + 1 (scale-timing-test's keys), under an
   FX cell of four effects (the scorecard's tick)."
  []
  (let [zone-of #(targets/zone-ref (mod % 3))
        circle (fn [n target] (preset n :circle {:num-points 999 :radius (+ 0.3 (* 0.01 (mod n 20)))} target
                                      [(fx (+ 100 n) :rotation {:angle spin})]))]
    (-> (merge (domains/build-initial-state) (rigs/shared-rig))
        (assoc-in [:zone-map :active] rigs/shared-map-id)
        (assoc-in [:chains :cue-chains]
                  (into {} (for [c (range 10)]
                             [[c 0] {:items [(circle (* 3 c) :all)
                                             (circle (+ 1 (* 3 c)) (zone-of c))
                                             (circle (+ 2 (* 3 c)) (targets/normalize-target [(zone-of c) (zone-of (inc c))]))]}])))
        (assoc-in [:chains :effect-chains] {[0 3] {:name "FX" :active? true
                                                   :items [(fx 2 :intensity {:amount 0.8})
                                                           (fx 3 :scale {:x-scale 0.9 :y-scale 0.9})
                                                           (fx 7 :rotation {:angle 10.0})
                                                           (fx 8 :hue-shift {:degrees 20.0})]}})
        (assoc-in [:timing :bpm] 120.0))))

(def stress-cells (vec (for [c (range 10)] [c 0])))

(def ^:const tick-ns 16666667)

(defn play!
  "state with cells playing, its show time reset: app state and show time
   for show-clock/tick!, which then renders them. Events are left out, as
   the scorecard's tick does."
  [s cells]
  (state/init-state! s)
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (input-store/clear-continuous-values!)
  (with-redefs [events/dispatch! (fn [_])]
    (doseq [[col row] cells]
      (events/event-handler {:event/type :grid/trigger-cell :col col :row row})))
  s)

(defn tick!
  "One show-clock/tick! at tick i, events left out: the snapshot."
  [i]
  (with-redefs [events/dispatch! (fn [_])]
    (show-clock/tick! (* (long i) tick-ns))))

(defn pids
  "The routing's lasers in their order."
  [snapshot]
  (let [r (:routing snapshot)]
    (vec (sort-by (fn [p] [(or (get-in r [:outputs p :index]) Long/MAX_VALUE) (str p)]) (keys (:outputs r))))))
