(ns laser-show.events.djlink-handlers-test
  "The CDJ network's events (events/handlers/djlink.clj, rekordbox plan
   R4): the switch and its session, what an old session sends, the decks
   and the deck that drives."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.djlink :as djlink]
            [laser-show.input.djlink-fixtures :as fx]
            [laser-show.state.domains :as domains]))

(def ^:private base (domains/build-initial-state))

(defn- run [state event]
  (djlink/handle (assoc event :state state)))

(defn- backend [result] (get-in (:state result) [:backend :djlink]))

(defn- enabled
  "base with the connection switched on: [state session]."
  []
  (let [r (run base {:event/type :djlink/set-enabled :enabled? true})]
    [(:state r) (get-in r [:djlink/start :session])]))

(deftest set-enabled-starts-and-stops-test
  (let [r (run base {:event/type :djlink/set-enabled :fx/event true})
        session (get-in r [:djlink/start :session])]
    (is (some? session))
    (is (true? (get-in (:state r) [:config :djlink :enabled?])))
    (is (= :starting (:state (backend r))))
    (is (= session (:session (backend r))))
    (testing "on again: nothing new starts"
      (is (nil? (:djlink/start (run (:state r) {:event/type :djlink/set-enabled :enabled? true})))))
    (testing "off"
      (let [off (run (:state r) {:event/type :djlink/set-enabled :fx/event false})]
        (is (= {:session session} (:djlink/stop off)))
        (is (false? (get-in (:state off) [:config :djlink :enabled?])))
        (is (= (get-in base [:backend :djlink]) (backend off)))))))

(deftest stale-status-after-disable-ignored-test
  (let [[on session] (enabled)
        off (:state (run on {:event/type :djlink/set-enabled :enabled? false}))]
    (testing "what the connection turned off still sends changes nothing"
      (is (= {} (run off (fx/status-event session :connection :online :player-number 5))))
      (is (= {} (run off (fx/decks-event session [(fx/deck 1 :playing? true)])))))
    (testing "nor does an earlier connection's, once a new one runs"
      (let [r (run off {:event/type :djlink/set-enabled :enabled? true})
            again (:state r)]
        (is (not= session (get-in r [:djlink/start :session])))
        (is (= {} (run again (fx/status-event session :connection :error :error "late"))))))
    (testing "an event without a session changes nothing"
      (is (= {} (run on {:event/type :djlink/status :connection :online}))))
    (testing "the running connection's status goes in"
      (let [r (run on (fx/status-event session :connection :online :player-number 5 :error nil :warning "two interfaces"))]
        (is (= {:state :online :player-number 5 :warning "two interfaces" :error nil}
               (select-keys (backend r) [:state :player-number :warning :error])))))))

(deftest status-error-clears-decks-and-notices-test
  (let [[on session] (enabled)
        with-decks (:state (run on (fx/decks-event session [(fx/deck 1)])))
        r (run with-decks (fx/status-event session :connection :error :error "No CDJs found."))]
    (is (= :error (:state (backend r))))
    (is (= {} (:decks (backend r))))
    (is (= "No CDJs found." (get-in (:state r) [:ui :notice :text])))
    (testing "the same error again is no new notice"
      (is (nil? (:dispatch-later (run (:state r) (fx/status-event session :connection :error :error "No CDJs found."))))))
    (testing "devices alone keep the rest"
      (let [r (run with-decks (fx/status-event session :devices [{:number 1 :name "CDJ-3000"}]))]
        (is (= [{:number 1 :name "CDJ-3000"}] (:devices (backend r))))
        (is (= :starting (:state (backend r))))
        (is (seq (:decks (backend r))))))))

(deftest decks-event-sets-driving-test
  (let [[on session] (enabled)
        other {:title "Ghosts 'n' Stuff" :artist "deadmau5" :duration-ms 380000}]
    (with-redefs [djlink/deck-show (fn [_ track] (get {fx/strobe :show-a other :show-b} track))]
      (testing "the master with a show drives"
        (let [r (run on (fx/decks-event session [(fx/deck 1 :playing? true :master? true)
                                                 (fx/deck 2 :playing? true :track other :started-at 10)]))]
          (is (= :show-a (get-in (backend r) [:decks 1 :show-id])))
          (is (= :show-b (get-in (backend r) [:decks 2 :show-id])))
          (is (= 1 (:driving (backend r))))))
      (testing "with a mixer, the newest on-air deck"
        (let [r (run on (fx/decks-event session [(fx/deck 1 :playing? true :on-air? false :started-at 20)
                                                 (fx/deck 2 :playing? true :on-air? true :track other :started-at 10)]
                                        :mixer? true))]
          (is (= 2 (:driving (backend r))))
          (is (true? (:mixer? (backend r))))))
      (testing "a deck whose track wasn't identified never drives"
        (let [r (run on (fx/decks-event session [(fx/deck 1 :playing? true :master? true :track nil
                                                          :caps {:precise? true :metadata? false :beats? true})]))]
          (is (nil? (get-in (backend r) [:decks 1 :show-id])))
          (is (nil? (:driving (backend r)))))))
    (testing "with no show for any track (no timeline in the grid), nobody drives"
      (let [r (run on (fx/decks-event session [(fx/deck 1 :playing? true :master? true)]))]
        (is (nil? (:driving (backend r))))))))

(deftest deck-track-change-matches-show-test
  (let [[on session] (enabled)
        asked (atom [])]
    (with-redefs [djlink/deck-show (fn [_ track] (swap! asked conj track) :show-a)]
      (let [s1 (:state (run on (fx/decks-event session [(fx/deck 1)])))
            s2 (:state (run s1 (fx/decks-event session [(fx/deck 1 :playing? true)])))
            other {:title "Other" :artist "x" :duration-ms 1000}
            s3 (:state (run s2 (fx/decks-event session [(fx/deck 1 :playing? true :track other)])))]
        (is (= [fx/strobe other] @asked) "asked once per new track, not again while it plays")
        (is (= :show-a (get-in s2 [:backend :djlink :decks 1 :show-id])))
        (is (= :show-a (get-in s3 [:backend :djlink :decks 1 :show-id])))))))

(deftest set-latency-test
  (is (= 40 (get-in (:state (run base {:event/type :djlink/set-latency :ms 40})) [:config :djlink :latency-ms])))
  (is (= 500 (get-in (:state (run base {:event/type :djlink/set-latency :fx/event 900})) [:config :djlink :latency-ms])))
  (is (= -500 (get-in (:state (run base {:event/type :djlink/set-latency :ms -900.0})) [:config :djlink :latency-ms])))
  (is (= {} (run base {:event/type :djlink/set-latency :ms "x"}))))

(deftest sync-follows-the-switch-test
  (testing "off and nothing runs: nothing"
    (is (= {:state base} (run base {:event/type :djlink/sync}))))
  (testing "on (a show opened with it on): starts"
    (is (some? (:djlink/start (run (assoc-in base [:config :djlink :enabled?] true) {:event/type :djlink/sync})))))
  (testing "off with a connection (New): stops"
    (let [[on session] (enabled)]
      (is (= {:session session}
             (:djlink/stop (run (assoc-in on [:config :djlink :enabled?] false) {:event/type :djlink/sync})))))))

(deftest simulation-replaces-the-real-connection-test
  (let [[on session] (enabled)
        r (run on {:event/type :djlink/simulate :simulated? true :session :sim})]
    (is (= {:session session} (:djlink/stop r)) "the real one stops")
    (is (= {:state :online :simulated? true :session :sim}
           (select-keys (backend r) [:state :simulated? :session])))
    (testing "the switch doesn't start the real one while simulating"
      (let [r2 (run (:state r) {:event/type :djlink/set-enabled :enabled? true})]
        (is (nil? (:djlink/start r2)))
        (is (= {} (run (:state r2) (fx/status-event session :connection :online))) "the old real session is ignored")
        (is (= :sim (:session (backend r2))))))
    (testing "the simulated decks' events go in"
      (is (= 1 (count (:decks (backend (run (:state r) (fx/decks-event :sim [(fx/deck 1)]))))))))
    (testing "the simulation stops: the real one comes back, as the switch is on"
      (let [r3 (run (:state r) {:event/type :djlink/simulate :simulated? false})]
        (is (some? (:djlink/start r3)))
        (is (false? (:simulated? (backend r3))))))
    (testing "stopping a simulation that doesn't run changes nothing"
      (is (= {} (run base {:event/type :djlink/simulate :simulated? false}))))))

(deftest switch-is-a-pref-test
  (testing "through the pipeline: no undo step, but the show is unsaved"
    (let [result (events/handle-event-pipeline {:event/type :djlink/set-enabled :enabled? true :state base})]
      (is (= [] (get-in (:state result) [:history :undo-stack])))
      (is (true? (get-in (:state result) [:project :dirty?])))
      (is (some? (:djlink/start result))))))

(deftest deck-track-finds-its-grid-timeline-test
  ;; deck-show unstubbed: the rekordbox matcher over the grid's timeline
  ;; cues (rekordbox.shows/library), as a deck loading a track meets them
  (let [[on session] (enabled)
        timeline (fn [nm track] (cond-> {:name nm :editor-type :timeline :items [] :tracks []}
                                  track (assoc :show/track track)))
        with-cues (assoc-in on [:chains :cue-chains]
                            {[0 0] (timeline "Opener" {:title "Strobe" :artist "deadmau5" :duration-ms 637400})
                             [1 0] (timeline "Radio edit" {:title "Strobe (Radio Edit)" :artist "deadmau5"
                                                           :duration-ms 214000})
                             [2 0] {:items [{:preset-id :circle}] :editor-type :cue-chain}})
        r (run with-cues (fx/decks-event session [(fx/deck 1 :playing? true :master? true)]))]
    (testing "matched by title, artist and length: that cell's show drives"
      (is (= [0 0] (get-in (backend r) [:decks 1 :show-id])))
      (is (= 1 (:driving (backend r)))))
    (testing "only a suggestion (same name, another length) is no show"
      (let [only-radio (update-in with-cues [:chains :cue-chains] dissoc [0 0])
            r (run only-radio (fx/decks-event session [(fx/deck 1 :playing? true :master? true)]))]
        (is (nil? (get-in (backend r) [:decks 1 :show-id])))
        (is (nil? (:driving (backend r))))))))
