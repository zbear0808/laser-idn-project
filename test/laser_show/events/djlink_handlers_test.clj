(ns laser-show.events.djlink-handlers-test
  "The CDJ network's events (events/handlers/djlink.clj, rekordbox plan
   R4): the switch and its session, what an old session sends, the decks
   and the deck that drives."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.djlink :as djlink]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.input.djlink-fixtures :as fx]
            [laser-show.state.domains :as domains]
            [laser-show.timeline.shows :as shows]))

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
    (testing "with no show for any track (an empty library), nobody drives"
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

(deftest deck-track-finds-its-show-test
  ;; deck-show unstubbed: the rekordbox matcher over the show library
  ;; ([:chains :shows]), as a deck loading a track meets it
  (let [[on session] (enabled)
        opener (random-uuid)
        radio (random-uuid)
        show (fn [nm track] (assoc (shows/new-show {:name nm}) :show/track track))
        with-shows (assoc-in on [:chains :shows]
                             {opener (show "Opener" {:title "Strobe" :artist "deadmau5" :duration-ms 637400})
                              radio (show "Radio edit" {:title "Strobe (Radio Edit)" :artist "deadmau5"
                                                        :duration-ms 214000})})
        r (run with-shows (fx/decks-event session [(fx/deck 1 :playing? true :master? true)]))]
    (testing "matched by title, artist and length: that show drives"
      (is (= opener (get-in (backend r) [:decks 1 :show-id])))
      (is (= 1 (:driving (backend r)))))
    (testing "only a suggestion (same name, another length) is no show"
      (let [only-radio (update-in with-shows [:chains :shows] dissoc opener)
            r (run only-radio (fx/decks-event session [(fx/deck 1 :playing? true :master? true)]))]
        (is (nil? (get-in (backend r) [:decks 1 :show-id])))
        (is (nil? (:driving (backend r))))))))

;; Re-matching when the library changes (rekordbox plan R5)

(defn- pipeline-run
  "Run event through the whole pipeline: [state' effects]."
  [state event]
  (let [effects (events/handle-event-pipeline (assoc event :state state))]
    [(or (:state effects) state) effects]))

(defn- loaded
  "The connection on with Strobe playing on deck 1 (the master), library
   shows: [state session]."
  [library]
  (let [[on session] (enabled)
        s (assoc-in on [:chains :shows] library)]
    [(:state (run s (fx/decks-event session [(fx/deck 1 :playing? true :master? true)]))) session]))

(deftest show-given-the-loaded-track-is-found-test
  (let [id (random-uuid)
        [s0] (loaded {id (shows/new-show {:name "Opener"})})]
    (is (nil? (get-in s0 [:backend :djlink :decks 1 :show-id])) "no identity yet: no show")
    (is (nil? (get-in s0 [:backend :djlink :driving])))
    (testing "an edit gives the show Strobe's identity while it is loaded: found at once, and it drives"
      (let [;; The identity arrives with the import, an edit of [:chains :shows];
            ;; written here directly, as the import's :state does
            [s1] (pipeline-run s0 {:event/type :shows/set-info :show-id id :field :artist :value "deadmau5"})
            [s2] (pipeline-run s1 {:event/type :shows/set-info :show-id id :field :album :value "x"})]
        (is (nil? (get-in s2 [:backend :djlink :decks 1 :show-id])) "a name alone is never a match")
        (let [with-track (fn [{:keys [state]}] {:state (assoc-in state [:chains :shows id :show/track] fx/strobe)})
              s3 (:state ((timeline-handlers/wrap-normalize-timelines with-track)
                          {:event/type :test/import :state s2}))]
          (is (= id (get-in s3 [:backend :djlink :decks 1 :show-id])))
          (is (= 1 (get-in s3 [:backend :djlink :driving])))
          (testing "; clearing it lets go"
            (let [clear (fn [{:keys [state]}] {:state (update-in state [:chains :shows id] dissoc :show/track)})
                  s4 (:state ((timeline-handlers/wrap-normalize-timelines clear)
                              {:event/type :test/clear :state s3}))]
              (is (nil? (get-in s4 [:backend :djlink :decks 1 :show-id])))
              (is (nil? (get-in s4 [:backend :djlink :driving]))))))))))

(deftest deleted-show-stops-driving-test
  (let [id (random-uuid)
        [s0] (loaded {id (assoc (shows/new-show {:name "Opener"}) :show/track fx/strobe)})]
    (is (= [id 1] [(get-in s0 [:backend :djlink :decks 1 :show-id]) (get-in s0 [:backend :djlink :driving])]))
    (let [[s1] (pipeline-run s0 {:event/type :shows/delete :show-ids [id]})]
      (is (nil? (get-in s1 [:chains :shows id])))
      (is (nil? (get-in s1 [:backend :djlink :decks 1 :show-id])))
      (is (nil? (get-in s1 [:backend :djlink :driving])))
      (testing "undo brings the show back, and the deck finds it again"
        (let [[s2] (pipeline-run s1 {:event/type :edit/undo})]
          (is (= id (get-in s2 [:backend :djlink :decks 1 :show-id])))
          (is (= 1 (get-in s2 [:backend :djlink :driving]))))))))

(deftest rematch-only-when-identities-change-test
  (let [id (random-uuid)
        show (assoc (shows/new-show {:name "Opener"}) :show/track fx/strobe)
        library {id show}]
    (testing "identities-changed?"
      (is (false? (djlink/identities-changed? library library)) "identical")
      (is (false? (djlink/identities-changed? library {id (assoc show :name "Renamed")})) "a rename")
      (is (false? (djlink/identities-changed? library {id (assoc show :show/track (into {} fx/strobe))}))
          "an equal identity")
      (is (true? (djlink/identities-changed? library {id (assoc show :show/track {:title "Other"})})))
      (is (true? (djlink/identities-changed? library {})) "deleted")
      (is (true? (djlink/identities-changed? library (assoc library (random-uuid) show))) "added")
      (is (true? (djlink/identities-changed? library {(random-uuid) show})) "replaced under another id"))
    (testing "no matching at all for an edit that leaves identities alone"
      (let [[s0] (loaded library)
            asked (atom 0)]
        (with-redefs [djlink/deck-show (fn [& _] (swap! asked inc) nil)]
          (let [[s1] (pipeline-run s0 {:event/type :shows/set-info :show-id id :field :artist :value "deadmau5"})]
            (is (= 0 @asked))
            (is (= id (get-in s1 [:backend :djlink :decks 1 :show-id])))))))
    (testing "no decks: nothing to do"
      (is (= base (djlink/rematch-decks base {}))))))
