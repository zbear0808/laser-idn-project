;; The loads the frame-copying probes measure (plans/2026-12-04-frame-copying):
;; a realistic one and the stress one, each as app state that show-clock/tick!
;; renders, and a played snapshot. Loaded by the other probes; needs the
;; :dev alias (test/ on the classpath).
(ns perf.scenarios
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [laser-show.animation.show-time :as show-time]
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

(defn effect-preset
  "The shipped effect preset resources/effect-presets/<name>.edn, read as
   laser-show.animation.effect-presets-test reads them (nothing in src/
   loads them): {:name :description :category :effects}."
  [preset-name]
  (edn/read-string (slurp (io/resource (str "effect-presets/" preset-name ".edn")))))

(def effect-preset-names
  ["rainbow-by-points" "rainbow-time-oscillation" "desaturated-oscillator" "strobe" "trace-fade"
   "x-position-oscillator" "y-position-oscillator" "shrink-grow-oscillator"])

(defn- preset-effects
  "The shipped preset's chain as an item's :effects, each effect given an id."
  [preset-name n]
  (vec (map-indexed (fn [i fx] (assoc fx :id (uuid 8 (+ (* 10 n) i)))) (:effects (effect-preset preset-name)))))

(def busy-map-cycle
  "The busy show's Map cycle: Left / Right and Each laser, 2 beats each (60
   ticks at 120 BPM), from the show's beats."
  {:maps [:map/left-right :map/each-laser] :rate 0.5 :offset 0.0 :path :loop :step-on :clock})

(defn busy-state
  "A busy show from the app's own parts: rigs/rig-state's 12 lasers (all in
   All; Graphics p2 p5 p8 p11, Crowd p10-p12; safety limits on p4, legacy
   Laser 2's, and p10, cut at x = 0.25), 6 cues of every shape preset at a
   few hundred points, each item with a shipped effect preset, and a 7th,
   heavy one on Crowd (1,898 points) that takes p10-p12 over their budget
   (1,250 at 25 kpps and 20 fps), so the fit guard thins them; an FX cell of
   Intensity and Scale; a Map cycle of Left / Right and Each laser (2 beats
   each); calibration on the odd lasers (RGB curves, corner pin, axis
   transform), p1's ending in a Decimate to 625 points (25 kpps, 40 fps),
   which p1's 850 points are over under both maps. 3,509 points rendered.
   Composed per laser, p1 … p12, under Left / Right: 850 769 850 591 1,028
   794 1,184 900 981 2,622 3,059 2,622 (16,250); under Each laser: 850 900
   591 332 769 535 794 510 591 2,232 2,669 2,232 (13,005). The guard thins
   p10-p12 to 1,574 1,836 1,574 (Left / Right) and 1,340 1,602 1,340."
  []
  (-> (merge (domains/build-initial-state)
             (rigs/rig-state 12
                             :groups {2 [:graphics] 5 [:graphics] 8 [:graphics] 10 [:crowd] 11 [:graphics :crowd] 12 [:crowd]}
                             :limits {4 [-0.8 -0.6 0.8 0.9] 10 [-1.0 -1.0 0.25 1.0]}))
      (assoc-in [:chains :cue-chains]
                {[0 0] {:items [(preset 10 :circle {:num-points 128 :radius 0.45 :red 1.0 :green 0.4 :blue 0.1} :all
                                        (preset-effects "rainbow-time-oscillation" 0))
                                (preset 11 :spiral {:num-points 200 :turns 4 :end-radius 0.6 :red 0.2 :green 0.6 :blue 1.0} :all
                                        (preset-effects "shrink-grow-oscillator" 1))]}
                 [1 0] {:items [(preset 12 :square {:num-points 64 :size 0.6 :red 0.3 :green 1.0 :blue 0.2} :zone/a
                                        (preset-effects "x-position-oscillator" 2))]}
                 [2 0] {:items [(preset 13 :triangle {:num-points 48 :size 0.7 :red 1.0 :green 0.8 :blue 0.1} :zone/b
                                        (preset-effects "y-position-oscillator" 3))
                                (preset 14 :star {:spikes 6 :num-points 20 :red 1.0 :green 0.2 :blue 0.7} :zone/b
                                        (preset-effects "desaturated-oscillator" 4))]}
                 [3 0] {:items [(preset 15 :wave {:num-points 256 :amplitude 0.4 :frequency 3 :red 0.1 :green 0.9 :blue 1.0} :auto/odd
                                        (preset-effects "trace-fade" 5))]}
                 [4 0] {:items [(preset 16 :beam-fan {:num-points 12 :repeats-per-beam 3 :red 0.0 :green 0.3 :blue 1.0} :graphics
                                        (preset-effects "strobe" 6))]}
                 [5 0] {:items [(preset 17 :horizontal-line {:num-points 200 :length 1.6} :auto/center
                                        (preset-effects "rainbow-by-points" 7))]}
                 [6 0] {:items [(preset 18 :star {:spikes 12 :num-points 32 :outer-radius 0.8 :inner-radius 0.4 :red 1.0 :green 0.5 :blue 0.0} :crowd [])
                                (preset 19 :beam-fan {:num-points 32 :repeats-per-beam 6 :red 1.0 :green 0.0 :blue 0.4} :crowd [])
                                (preset 20 :spiral {:num-points 256 :turns 8 :end-radius 0.7} :crowd [])]}})
      (assoc-in [:chains :effect-chains]
                {[0 3] {:name "FX" :active? true
                        :items [(fx 30 :intensity {:amount 0.85})
                                (fx 31 :scale {:x-scale 0.9 :y-scale 0.9})]}
                 [1 3] {:name "Maps" :active? true
                        :items [(fx 32 :zone-map-cycle busy-map-cycle)]}})
      (assoc-in [:chains :projector-effects]
                {:p1 {:items [(fx 40 :rgb-curves {:r-curve-points [[0.0 0.0] [0.5 0.4] [1.0 1.0]]})
                              (fx 41 :corner-pin {:tl-x -0.9 :tr-x 0.9})
                              (fx 42 :decimate {:kpps 25 :fps 40})]}
                 :p3 {:items [(fx 43 :corner-pin {:bl-x -0.95 :br-x 0.95})]}
                 :p5 {:items [(fx 44 :axis-transform {:mirror-x? true})]}
                 :p7 {:items [(fx 45 :rgb-curves {:g-curve-points [[0.0 0.0] [0.5 0.6] [1.0 1.0]]})
                              (fx 46 :axis-transform {:swap-axes? true})]}
                 :p9 {:items [(fx 47 :corner-pin {:tl-y 0.9 :tr-y 0.9})
                              (fx 48 :rgb-curves {:b-curve-points [[0.0 0.0] [0.3 0.2] [1.0 1.0]]})]}
                 :p11 {:items [(fx 49 :axis-transform {:mirror-y? true})
                               (fx 50 :corner-pin {:tl-x -0.85 :tr-x 0.85 :bl-x -0.95 :br-x 0.95})]}})
      (assoc-in [:zone-map :active] :map/left-right)
      (assoc-in [:timing :bpm] 120.0)))

(def busy-cells (vec (for [c (range 7)] [c 0])))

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
