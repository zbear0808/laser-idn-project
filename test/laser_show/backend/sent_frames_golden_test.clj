(ns laser-show.backend.sent-frames-golden-test
  "What one IDN laser at 30,000 pts/s is sent of each fixture cue, under
   four setups, at beats 0, 0.5, 1.25 and 12.75 (where GHOST.ild's biggest
   frame plays, which the fit guard thins) at 120 BPM: every frame as
   offline-render/sent-frame makes it, digested to 1/65536, beside the fit
   guard's count, against test-resources/sent-frames/golden.edn, recorded on
   the code before scanner tuning (plans/2026-12-15-scanner-tuning/01-contract.md
   §7) and never rewritten to pass."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.backend.multi-engine :as me]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.rig-shows :as rig-shows]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private golden-file "test-resources/sent-frames/golden.edn")

(def ^:private beats [0.0 0.5 1.25 12.75])

(def ^:private laser
  {:name "Laser" :host "10.0.0.1" :service-id 0 :enabled? true :zone-groups [] :scan-rate 30000})

(def ^:private setups
  {:plain {}
   :calibrated {:chain [{:id #uuid "5e7f0000-0000-4000-8000-000000000001" :effect-id :corner-pin :enabled? true
                         :params {:tl-x -0.9 :tl-y 0.9}}
                        {:id #uuid "5e7f0000-0000-4000-8000-000000000002" :effect-id :axis-transform :enabled? true
                         :params {:mirror-x? true}}]}
   :limit {:safety {:limit [-0.6 -0.6 0.6 0.6] :blocked []}}
   :blocked-bar {:safety {:limit [-1.0 -1.0 1.0 1.0] :blocked [[-0.2 -1.0 0.2 1.0]]}}})

(defn- preset [id & [opts]]
  (cue-chains/create-preset-instance id opts))

(defn- ilda-clip [file-name]
  (preset :ilda {:params {:file (ilda-support/load-fixture! file-name)}}))

(defn- cues []
  (into (sorted-map)
        (concat (for [id [:circle :square :triangle :star :spiral :wave :beam-fan :horizontal-line]]
                  [(name id) [(preset id)]])
                [["text-AB" [(preset :text {:params {:text "AB"}})]]
                 ["TEST_30K.ILD" [(ilda-clip "TEST_30K.ILD")]]
                 ["GHOST.ild" [(ilda-clip "GHOST.ild")]]
                 ["square+circle" [(preset :square) (preset :circle)]]])))

(defn- setup-state
  [{:keys [chain safety]} items]
  (cond-> (-> (domains/build-initial-state)
              (assoc :projectors {:p (cond-> laser safety (assoc :safety safety))}
                     :virtual-projectors {} :rig {:order [:p]})
              (assoc-in [:timing :bpm] 120.0)
              (assoc-in [:chains :cue-chains [0 0]] {:items items}))
    chain (assoc-in [:chains :projector-effects :p :items] chain)))

(defn- sent-digest
  [tick]
  (assoc (rig-shows/digest (offline-render/sent-frame :p tick))
         :fit (select-keys (:fit (meta (me/projector-frame :p tick))) [:points-in :points :dim-pct])))

(defn sent-frames
  "{setup {cue {beat {:points :hash :fit}}}} of today's code: each setup's
   laser sent each cue, played alone."
  []
  (let [cues (cues)]
    (into (sorted-map)
          (for [[setup-id setup] setups]
            [setup-id (into (sorted-map)
                            (for [[cue-name items] cues
                                  :let [ticks (offline-render/cue-ticks (setup-state setup items) [0 0] beats {})]]
                              [cue-name (into (sorted-map) (update-vals ticks sent-digest))]))]))))

(defn record-golden!
  "Write golden.edn from today's code, one cue per line, when a change means
   what the laser is sent to differ."
  []
  (io/make-parents golden-file)
  (ilda-support/with-empty-store
    (fn []
      (with-open [w (io/writer golden-file)]
        (binding [*out* w
                  *print-namespace-maps* false]
          (println ";; What one IDN laser at 30,000 pts/s was sent of each cue under each setup")
          (println ";; (laser-show.backend.sent-frames-golden-test/record-golden!): each frame")
          (println ";; hashed in steps of 1/65536, with the fit guard's count.")
          (println "{")
          (doseq [[setup-id by-cue] (sent-frames)]
            (println (pr-str setup-id))
            (println " {")
            (doseq [[cue-name by-beat] by-cue]
              (println (str "  " (pr-str cue-name) " " (pr-str by-beat))))
            (println " }"))
          (println "}"))))))

(deftest sent-frames-as-recorded-test
  (let [expected (edn/read-string (slurp golden-file))
        got (sent-frames)]
    (is (= (set (keys setups)) (set (keys expected))) "every setup was recorded")
    (doseq [[setup-id by-cue] got
            [cue-name by-beat] by-cue]
      (testing (str setup-id " " cue-name)
        (is (= (set beats) (set (keys by-beat))))
        (doseq [b beats]
          (is (= (get-in expected [setup-id cue-name b]) (get by-beat b)) (str "beat " b)))))))
