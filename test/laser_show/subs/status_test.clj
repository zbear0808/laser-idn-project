(ns laser-show.subs.status-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.state.domains :as domains]
   [laser-show.subs.status :as status-subs]
   [laser-show.test-support.grid :as tg]
   [laser-show.test-support.subs :refer [base-state context waiting-to-learn]]))

(defn- streaming
  [state projectors]
  (-> state
      (assoc-in [:backend :streaming :running?] true)
      (assoc-in [:backend :streaming :status]
                {:engines (count projectors) :wanted (count projectors) :pending? false :projectors projectors})))

(def ^:private rig-state
  (assoc base-state :projectors {:a {:name "Laser L" :host "10.0.0.5" :enabled? true}
                                 :b {:name "Laser R" :host "10.0.0.6" :enabled? true}}))

(defn- said [state]
  ((juxt :word :text) (fx/sub-ctx (context state) status-subs/status-band)))

(deftest status-band-follows-state-test
  (let [live (streaming rig-state {:a {:state :streaming :fps 60.0} :b {:state :streaming :fps 60.0}})
        failed {:state :error :error "java.net.UnknownHostException: 10.0.0.5"
                :cause {:class "java.net.UnknownHostException" :message "10.0.0.5"}}]
    (is (= ["LASERS OFF" "No laser yet: Scan finds one, or Add Manual…"] (said (domains/build-initial-state))))
    (is (= ["LASERS OFF" "Stream is off"] (said (assoc-in rig-state [:playback :active-cues] {}))) "nothing plays")
    (is (= ["NO OUTPUT" "A cue plays, but Stream is off"] (said (assoc-in rig-state [:playback :playing?] true))))
    (is (= ["LIVE" nil] (said (assoc-in live [:playback :playing?] true))))
    (is (= ["STOPPED" "1 cue held"] (said live)) "Stop holds the cue")
    (is (= ["DEGRADED" "Laser L: can't find 10.0.0.5 on the network"]
           (said (-> live (assoc-in [:playback :playing?] true)
                     (assoc-in [:backend :streaming :status :projectors :a] failed)))))
    (testing "a pulled controller, and a CDJ network that failed"
      (let [playing (assoc-in live [:playback :playing?] true)]
        (is (= ["DEGRADED" "MIDI input APC40 isn't connected: it connects when it is back"]
               (said (-> playing (assoc-in [:config :midi :devices] #{"APC40"})
                         (assoc-in [:backend :input :midi :available-devices] [])))))
        (is (= ["LIVE" nil] (said (assoc-in playing [:config :midi :devices] #{"APC40"}))) "not listed yet")
        (is (= ["DEGRADED" "CDJ network: No players found"]
               (said (update-in playing [:backend :djlink] assoc :state :error :error "No players found"))))))
    (is (= ["NO OUTPUT" "Laser L: can't find 10.0.0.5 on the network (+1)"]
           (said (streaming rig-state {:a failed :b failed}))))
    (is (= ["SHOW LOCK" "Edits are refused; playing isn't. Unlock it on Perform"]
           (said (-> live (assoc-in [:playback :playing?] true) (assoc-in [:ui :show-lock?] true)))))))

(deftest a-learn-is-named-by-its-cell-test
  (let [text #(get-in (fx/sub-ctx (context (waiting-to-learn rig-state %)) status-subs/status-band) [:learn :text])]
    (is (= "LEARNING · Cue A2 · press a key or pad" (text {:type :trigger-cue :target (tg/ck 1 0)})))
    (is (= "LEARNING · FLASH · press a key or pad" (text {:type :vibe :role :flash})))
    (testing "a show that isn't on the grid, by its title"
      (let [id #uuid "00000000-0000-0000-0000-00000000005a"
            state (assoc-in rig-state [:chains :shows id] {:name "One More Time"})]
        (is (= "LEARNING · One More Time · press a key or pad"
               (get-in (fx/sub-ctx (context (waiting-to-learn state {:type :trigger-cue :target [:show id]})) status-subs/status-band)
                       [:learn :text])))))))

(deftest status-band-ignores-fps-test
  (let [ctx (context (streaming rig-state {:a {:state :streaming :fps 60.0} :b {:state :streaming :fps 60.0}}))
        before (fx/sub-ctx ctx status-subs/status-band)]
    (is (= before (fx/sub-ctx (fx/swap-context ctx assoc-in [:backend :streaming :status :projectors :a :fps] 59.1)
                              status-subs/status-band)))))

(deftest problem-list-test
  (let [kept {:id [:osc] :group :input :level :error :text "OSC" :fix nil :raw nil :go nil :actions [] :at-ms 1 :count 1}
        shown #(fx/sub-ctx (context %) status-subs/problem-list)
        zoned (update rig-state :projectors update-vals #(assoc % :safety {:limit [-0.9 -0.9 0.9 0.9] :blocked []}))]
    (is (= {:text "No problems" :tone :off :rows []} (shown zoned)))
    (is (= {:text "2 problems" :tone :attention} (dissoc (shown rig-state) :rows)) "Check rig's: two zones never set")
    (is (= [[:rig-file] [:osc]]
           (mapv :id (:rows (shown (-> zoned
                                       (assoc-in [:rig-file :status] :write-failed)
                                       (assoc-in [:rig-file :error] "No space left on device")
                                       (assoc-in [:ui :problems :stored] [kept]))))))
        "what holds now, then what is kept")
    (is (= ["LASERS OFF" "Stream is off"] (said (-> zoned (assoc-in [:playback :active-cues] {})
                                                    (assoc-in [:rig-file :status] :write-failed)
                                                    (assoc-in [:ui :problems :stored] [kept]))))
        "neither moves the band")))
