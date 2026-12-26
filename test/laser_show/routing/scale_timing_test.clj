(ns laser-show.routing.scale-timing-test
  "How long the routing's work takes at 100 lasers with 10 cues of 1,000-point
   frames: every laser's projector-frame for a tick, the cue warnings, and
   building the routing. It prints the times and asserts only that they
   finish. ^:performance: clj -M:<platform>:test-timing scale, alone."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.frame :as frame]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.machine :as machine]
            [laser-show.test-support.rigs :as rigs]))

(defn- circle
  [n]
  (frame/from-vectors (map (fn [i] (let [a (/ (* 2.0 Math/PI i) n)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 1.0 1.0])) (range n))))

(defn- cues
  [zone-of]
  (vec (for [c (range 10)]
         {:cell [c 0]
          :zone-frames {:all (circle 1000)
                        (zone-of c) (circle 1000)
                        (targets/normalize-target [(zone-of c) (zone-of (inc c))]) (circle 1000)}})))

(defn- micros
  [f warm-up runs]
  (dotimes [_ warm-up] (f))
  (let [ns (vec (sort (for [_ (range runs)]
                        (let [t0 (System/nanoTime)]
                          (f)
                          (- (System/nanoTime) t0)))))]
    {:median (/ (nth ns (quot runs 2)) 1e3)
     :mean (/ (reduce + ns) (* 1e3 runs))}))

(defn- probe!
  [label state zone-of]
  (let [inputs (rig/routing-inputs state)
        r (rig/routing inputs)
        pids (vec (sort-by #(get-in r [:outputs % :index]) (keys (:outputs r))))
        cs (cues zone-of)
        tick (micros #(doseq [p pids] (compose/projector-frame cs r p)) 20 100)
        warnings (micros #(compose/cue-warnings cs (compose/cue-pictures cs r) r) 20 100)
        routing (micros #(rig/routing inputs) 20 100)]
    (println (format "scale probe, %s: %d lasers, 10 cues of 3 keys at 1,000 points (%s)" label (count pids) (machine/describe)))
    (println (format "  every laser's projector-frame, one tick: median %.0f µs, mean %.0f µs (%.1f µs a laser)"
                     (:median tick) (:mean tick) (/ (:median tick) (count pids))))
    (println (format "  one cue-warnings: median %.0f µs, mean %.0f µs" (:median warnings) (:mean warnings)))
    (println (format "  the routing, built: median %.0f µs, mean %.0f µs" (:median routing) (:mean routing)))
    {:tick tick :warnings warnings :routing routing}))

(deftest ^:performance compose-and-warnings-at-100-lasers-test
  (let [shared (probe! "the shared rig, Front / Mid / Back" (rigs/shared-rig)
                       #([:front :mid :back] (mod % 3)))
        each (probe! "100 lasers, each laser's own group" (rigs/rig-state 100)
                     #(rig/laser-ref (rigs/pid (inc (mod (* 11 %) 100)))))]
    (is (every? pos? (map (comp :median :tick) [shared each])) "they finish")))
