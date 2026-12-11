;; fx_probe.clj's cases, each called once, their output as
;; test-support.rig-shows/digest makes it: scratch/fx-digests.edn, which must be
;; the same file before and after. From the worktree's root:
;;   clj -M:mac-arm:dev -i scratch/fx_digests.clj
(ns perf.fx-digests
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.presets :as presets]
            [laser-show.test-support.rig-shows :as legacy]))

(def circle
  (mapv (fn [i] (let [a (/ (* 2.0 Math/PI i) 1000)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 0.6 0.2]))
        (range 1000)))

(def timing-ctx
  {:time-ms 1234.0 :bpm 120.0 :accumulated-ms 1234.0 :accumulated-beats 2.468 :effective-beats 2.468 :phase-offset 0.0})

(def ^:private ranges
  {:scale [:x-scale 0.7 1.3] :smart-size [:x-scale 0.7 1.3] :translate [:x -0.3 0.3] :rotation [:angle -45.0 45.0]
   :corner-pin [:tl-x -1.0 -0.8] :lens-distortion [:k1 -0.2 0.2] :hue-shift [:degrees -90.0 90.0]
   :oklab-hue-shift [:degrees -90.0 90.0] :saturation [:amount 0.0 1.0] :color-filter [:r-mult 0.5 1.5]
   :set-hue [:hue 0.0 360.0] :set-color [:red 0.0 1.0] :intensity [:amount 0.0 1.0] :threshold [:threshold 0.0 0.5]
   :trace-fade [:period 0.5 2.0] :decimate [:kpps 10 40]})

(def ^:private statics
  {:rgb-curves {:r-curve-points [[0.0 0.0] [0.5 0.4] [1.0 1.0]]}
   :blackout {:enabled true}
   :axis-transform {:mirror-x? true :swap-axes? true}})

(def ^:private resolved-once #{:decimate :blackout :rgb-curves :axis-transform})

(defn- chain [effect-id params]
  {:effects [{:id (java.util.UUID. 7 (hash effect-id)) :effect-id effect-id :enabled? true :params params}]})

(def cases
  (concat
   (for [e (sort-by (comp name :id) (effects/list-effects))
         :when (not (effects/zone-stage-effect? e))
         :let [id (:id e)
               [k lo hi] (get ranges id)]
         [way params] (cond-> [["defaults" {}]]
                        k (conj [(str "sine " (name k)) {k {:type :sine :min lo :max hi :period 1.0}}])
                        (get statics id) (conj ["static" (get statics id)])
                        (and k (not (resolved-once id))) (conj [(str "pos-x " (name k)) {k {:type :pos-x :min lo :max hi}}]))]
     [(str (name id) ", " way) #(effects/apply-effect-chain circle (chain id params) timing-ctx)])
   (for [n ["rainbow-by-points" "rainbow-time-oscillation" "desaturated-oscillator" "strobe" "trace-fade"
            "x-position-oscillator" "y-position-oscillator" "shrink-grow-oscillator"]
         :let [c {:effects (:effects (edn/read-string (slurp (io/resource (str "effect-presets/" n ".edn")))))}]]
     [(str "preset " n) #(effects/apply-effect-chain circle c timing-ctx)])
   (for [p presets/all-presets
         :let [id (:id p)
               {:keys [default max]} (some #(when (= :num-points (:key %)) %) (:parameters p))]
         n [default max]]
     [(format "%s, num-points %d" (name id) n) #(presets/generate-frame-with-params id {:num-points n})])
   [["star, num-points 32 spikes 12" #(presets/generate-frame-with-params :star {:num-points 32 :spikes 12})]
    ["beam-fan, num-points 32 repeats 10" #(presets/generate-frame-with-params :beam-fan {:num-points 32 :repeats-per-beam 10})]]))

(let [d (into (sorted-map) (for [[n f] cases] [n (legacy/digest (f))]))]
  (spit "scratch/fx-digests.edn" (with-out-str (pprint/pprint d)))
  (println "wrote scratch/fx-digests.edn," (count d) "cases;" (count (filter #(= circle %) (map (comp (fn [f] (f)) second) cases))) "outputs equal to the input"))
(shutdown-agents)
(System/exit 0)
