;; Contact sheets for the frame-copying prototypes (plans/2026-12-04-frame-copying,
;; AGENTS.md "Frames"): the cues each prototype touches, sheeted through
;; every stage, into debug-output/sheets/<name>-<tag>.png. Run it on the
;; code before a change with tag before and after it with tag after:
;;   clj -J-Dsheet.tag=before -M:mac-arm:dev -i plans/2026-12-04-frame-copying/probes/sheets.clj
;; It also writes <name>-<tag>.edn, every laser's frames at each beat as
;; digests (test-support.rig-shows/digest), so before and after compare by number
;; as well as by eye.
(ns perf.sheets
  (:require [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.routing.compose :as compose]
            [laser-show.test-support.rig-shows :as legacy]
            [laser-show.routing.zone-shows-test :as zone-shows]
            [laser-show.test-support.contact-sheet :as sheet]))

(load-file "plans/2026-12-04-frame-copying/probes/scenarios.clj")
(alias 'sc 'perf.scenarios)

(defn- heavy-state
  "The realistic state with [3 0], a cue too heavy for every laser at 25
   kpps: a 2,999-point spiral on All and a 1,999-point circle in zone A
   (Laser 2's left half), so the fit guard thins each laser's frame."
  []
  (assoc-in (sc/realistic-state) [:chains :cue-chains [3 0]]
            {:items [{:id (java.util.UUID. 9 1) :type :preset :preset-id :spiral :enabled? true
                      :params {:num-points 2999 :turns 5} :target :all :effects []}
                     {:id (java.util.UUID. 9 2) :type :preset :preset-id :circle :enabled? true
                      :params {:num-points 1999 :radius 0.6} :target :zone/a :effects []}]}))

(defn- many-keys-state
  "The realistic state with [4 0], one cue with five keys (All, zones A and
   B, their union, and Laser 1 alone), so a laser joins many pictures and
   Laser 2, the split middle, fills both halves and its whole."
  []
  (assoc-in (sc/realistic-state) [:chains :cue-chains [4 0]]
            {:items (vec (map-indexed (fn [i [preset target]]
                                        {:id (java.util.UUID. 9 (+ 10 i)) :type :preset :preset-id preset :enabled? true
                                         :params {} :target target :effects []})
                                      [[:circle :all] [:square :zone/a] [:triangle :zone/b]
                                       [:star [:zone/a :zone/b]] [:wave :auto.laser/p1]]))}))

(def ^:private sheets
  [["realistic-circle" sc/realistic-state [0 0]]
   ["realistic-wave-star" sc/realistic-state [1 0]]
   ["realistic-beams" sc/realistic-state [2 0]]
   ["heavy" heavy-state [3 0]]
   ["many-keys" many-keys-state [4 0]]
   ["zones-both-halves" #(zone-shows/open-on :legacy (zone-shows/fixture-files)) [1 0]]
   ["zones-steps" #(zone-shows/open-on :legacy (zone-shows/fixture-files)) [3 0]]])

(defn- digests
  "Every laser's frames of the cue at k in state, at each of beats, as
   digests: what compose draws and what the engine sends."
  [state k beats]
  (into (sorted-map)
        (for [[b snapshot] (sheet/cue-ticks state k beats)
              pid (sort (keys (get-in snapshot [:routing :outputs])))]
          [[b pid] {:composed (legacy/digest (:frame (compose/projector-frame (:cues snapshot) (:routing snapshot) pid)))
                    :sent (legacy/digest (#'multi-engine/projector-frame pid snapshot))}])))

(defn -main []
  (let [tag (System/getProperty "sheet.tag" "now")
        beats [0.0 0.5 1.0 1.5 2.0 3.0]]
    (io/make-parents (io/file "debug-output/sheets/x"))
    (doseq [[name state-fn k] sheets
            :let [state (state-fn)]]
      (println (sheet/cue-sheet! (str "debug-output/sheets/" name "-" tag ".png") k
                                 {:state state :beats beats :stages [:render :calibrated :sent]}))
      (spit (str "debug-output/sheets/" name "-" tag ".edn") (with-out-str (pprint/pprint (digests state k beats)))))))

(-main)
(shutdown-agents)
(System/exit 0)
