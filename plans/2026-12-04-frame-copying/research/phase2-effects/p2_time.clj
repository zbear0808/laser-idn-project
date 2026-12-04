;; Phase 2 timing (frame-copying): µs per call, the median of 15 batches of
;; 200 calls after 5,000 to warm up. Run under the timing lock.
(ns p2-time
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.presets :as presets]
            [laser-show.backend.output-errors :as oe]))

(defn- drive [lo hi] {:type :midi :channel 1 :cc 7 :min lo :max hi})
(defn- effect [n effect-id params]
  {:id (java.util.UUID. 0 n) :effect-id effect-id :enabled? true :params params})

(def four-effects
  [(effect 1 :intensity {:amount (drive 1.0 2.0)})
   (effect 2 :scale {:x-scale (drive 1.0 1.3) :y-scale (drive 1.0 1.3)})
   (effect 3 :rotation {:angle (drive 0.0 25.0)})
   (effect 4 :hue-shift {:degrees (drive 0.0 40.0)})])

(def ctx (assoc (cue-timing/get-global-timing-context {} 120.0) :input-values {[:midi 0 7] 0.7}))

(def circle
  (vec (for [i (range 1000)]
         (let [a (* 2.0 Math/PI (/ i 1000.0))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(def ^:private sink (volatile! nil))

(defn- us-per-call [f]
  (dotimes [_ 5000] (vreset! sink (f)))
  (let [batches (sort (for [_ (range 15)]
                        (let [t0 (System/nanoTime)]
                          (dotimes [_ 200] (vreset! sink (f)))
                          (/ (- (System/nanoTime) t0) 200 1000.0))))]
    [(nth batches 7) (first batches)]))

(def cases
  [[:chain-1fx #(effects/apply-effect-chain circle {:effects (subvec four-effects 0 1)} ctx)]
   [:chain-4fx #(effects/apply-effect-chain circle {:effects four-effects} ctx)]
   [:hue-static #(effects/apply-effect-chain circle {:effects [(effect 4 :hue-shift {:degrees 40.0})]} ctx)]
   [:scale-radial #(effects/apply-effect-chain circle {:effects [(effect 2 :scale {:x-scale {:type :radial :min 0.8 :max 1.2} :y-scale 1.0})]} ctx)]
   [:gen-circle-999 #(presets/generate-frame-with-params :circle {:num-points 999})]])

(oe/clear!)
(doseq [[k f] cases]
  (let [[median best] (us-per-call f)]
    (println (format "%-16s median %8.1f µs   best %8.1f µs" (name k) median best))))
(shutdown-agents)
(System/exit 0)
