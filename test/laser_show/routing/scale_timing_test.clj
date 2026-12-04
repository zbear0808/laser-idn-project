(ns laser-show.routing.scale-timing-test
  "How long the routing's work takes at 100 lasers (zones revisions ZV4,
   plans/2026-12-03-zones-revisions.md §4, planning rule 9): every laser's
   routing.compose/projector-frame for one tick, which the engines run, one
   a laser on its own thread, and one routing.compose/cue-warnings, which
   the show clock runs four times a second; and building the routing,
   which happens only when the rig, the groups or the map change. 100
   lasers and 10 cues of 3 keys (All, a zone, a union of zones), each a
   1,000-point frame, on the shared rig (rigs/shared-rig) and under Each
   laser. It prints the times with the machine and its load, and asserts
   only that they finish. Tagged ^:performance, so only the timing alias
   runs it, alone on the machine: clj -M:<platform>:test-timing scale"
  (:require [clojure.test :refer [deftest is]]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.rigs :as rigs])
  (:import [java.lang.management ManagementFactory]))

(defn- frame
  "n lit points on a circle, a frame of its own."
  [n]
  (mapv (fn [i] (let [a (/ (* 2.0 Math/PI i) n)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 1.0 1.0])) (range n)))

(defn- cues
  "10 cues, each with All, zone (zone-of c) and the union of two zones,
   every frame 1,000 points and an object of its own."
  [zone-of]
  (vec (for [c (range 10)]
         {:cell [c 0]
          :zone-frames {:all (frame 1000)
                        (zone-of c) (frame 1000)
                        (targets/normalize-target [(zone-of c) (zone-of (inc c))]) (frame 1000)}})))

(defn- micros
  "The median and the mean, in µs, of runs of (f) after warm-up runs."
  [f warm-up runs]
  (dotimes [_ warm-up] (f))
  (let [ns (vec (sort (for [_ (range runs)]
                        (let [t0 (System/nanoTime)]
                          (f)
                          (- (System/nanoTime) t0)))))]
    {:median (/ (nth ns (quot runs 2)) 1e3)
     :mean (/ (reduce + ns) (* 1e3 runs))}))

(defn- machine []
  (let [os (ManagementFactory/getOperatingSystemMXBean)]
    (format "%s %s, %d cores, load average %.2f, Java %s"
            (System/getProperty "os.name") (System/getProperty "os.arch")
            (.availableProcessors (Runtime/getRuntime)) (.getSystemLoadAverage os) (System/getProperty "java.version"))))

(defn- probe!
  "Time state's routing under map-id with the cues zone-of makes; print it."
  [label state map-id zone-of]
  (let [inputs (rig/routing-inputs state map-id)
        r (rig/routing inputs)
        pids (vec (sort-by #(get-in r [:outputs % :index]) (keys (:outputs r))))
        cs (cues zone-of)
        tick (micros #(doseq [p pids] (compose/projector-frame cs r p)) 20 100)
        warnings (micros #(compose/cue-warnings cs r) 20 100)
        routing (micros #(rig/routing inputs) 20 100)]
    (println (format "scale probe, %s: %d lasers, 10 cues of 3 keys at 1,000 points (%s)" label (count pids) (machine)))
    (println (format "  every laser's projector-frame, one tick: median %.0f µs, mean %.0f µs (%.1f µs a laser)"
                     (:median tick) (:mean tick) (/ (:median tick) (count pids))))
    (println (format "  one cue-warnings: median %.0f µs, mean %.0f µs" (:median warnings) (:mean warnings)))
    (println (format "  the routing, built: median %.0f µs, mean %.0f µs" (:median routing) (:mean routing)))
    {:tick tick :warnings warnings :routing routing}))

(deftest ^:performance compose-and-warnings-at-100-lasers-test
  (let [shared (probe! "the shared rig, Front / Mid / Back" (rigs/shared-rig) rigs/shared-map-id
                       #(targets/zone-ref (mod % 3)))
        each (probe! "100 lasers, Each laser" (rigs/rig-state 100) :map/each-laser
                     #(targets/zone-ref (mod (* 11 %) 100)))]
    (is (every? pos? (map (comp :median :tick) [shared each])) "they finish")))
