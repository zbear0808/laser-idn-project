(ns laser-show.ui-test.app-lifecycle-test
  "The app's events and writes while it runs: one event thread per instance, tests write
   with events/write-state!, Link comes in by event, stop! writes nothing and closes
   each device once, and a direct write from another thread throws. A stopped instance's
   late work changes nothing in the next."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.events.handlers.dev :as dev]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.events.helpers :as h]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.input.devices :as devices]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.learn :as learn]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.link :as link]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.output.discovery :as discovery]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.state.core :as state]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [taoensso.timbre :as timbre])
  (:import [javafx.application Platform]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- current-handler
  []
  (:handler @@#'app/*app))

(defn- slowed
  [slow-type ms threads f]
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (swap! threads assoc (:event/type event) (.getName (Thread/currentThread)))
                                  (when (= slow-type (:event/type event))
                                    (Thread/sleep (long ms)))
                                  (handle event))]
      (f))))

(deftest old-and-new-app-share-the-event-thread-test
  (let [old-handler (current-handler)
        threads (atom {})]
    (app/start-test!)
    (slowed :timing/set-bpm 200 threads
            (fn []
              (events/dispatch! {:event/type :timing/set-bpm :bpm 99.0})
              (Thread/sleep 50)
              (old-handler {:event/type :timing/link-peers-changed :peers 3})
              (let [p (promise)]
                (old-handler {:event/type :dev/flush :promise p})
                (is (deref p 2000 false) "the old app's queue is still handled")
                (is (= 99.0 (get-in (state/get-raw-state) [:timing :bpm]))
                    "after the new app's event, not alongside it"))))
    (is (= {:timing/set-bpm events/event-thread-name} @threads)
        "the new app's event ran on the event thread; the old app's never reached its handler")
    (is (not= 3 (get-in (state/get-raw-state) [:backend :link :link-peers])) "a stopped app's event changes nothing")))

(deftest write-state-lands-after-the-event-in-flight-test
  (let [threads (atom {})]
    (slowed :timing/set-bpm 200 threads
            (fn []
              (events/dispatch! {:event/type :timing/set-bpm :bpm 128.0})
              (Thread/sleep 50)
              (events/write-state! tg/assoc-cue-in [0 0] [:name] "Written meanwhile")
              (is (= "Written meanwhile" (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :name)))
                  "written when write-state! returns")))
    (is (events/flush!))
    (is (= "Written meanwhile" (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :name)))
        "the event's write-back didn't undo it")
    (is (= 128.0 (get-in (state/get-raw-state) [:timing :bpm])) "and the event's own change landed")))

(deftest a-direct-write-while-the-app-runs-throws-test
  (let [e (try (state/swap-state! assoc-in [:timing :bpm] 99.0)
               nil
               (catch clojure.lang.ExceptionInfo e e))]
    (is (some? e) "the write from the test thread is refused")
    (is (re-find #"outside the event pipeline" (ex-message e)))
    (is (= (.getName (Thread/currentThread)) (:thread (ex-data e)))))
  (is (not= 99.0 (get-in (state/get-raw-state) [:timing :bpm])) "and not written")
  (events/write-state! assoc-in [:timing :bpm] 99.0)
  (is (= 99.0 (get-in (state/get-raw-state) [:timing :bpm])) "write-state! writes on the event thread"))

(deftest link-connection-survives-an-event-in-flight-test
  (input-fixtures/with-carabiner
    (fn [carabiner]
      (let [threads (atom {})]
        (slowed :show-clock/status 200 threads
                (fn []
                  (events/dispatch! {:event/type :show-clock/status :status {:timecode {:state :running :fps 25 :text "00:00:01:00"}}})
                  (Thread/sleep 50)
                  (events/dispatch! {:event/type :timing/carabiner-auto-connect})
                  (ui/wait-for! #(true? (get-in (state/get-raw-state) [:backend :link :carabiner-connected?])))
                  (is (events/flush!)))))
      (let [link-state (get-in (state/get-raw-state) [:backend :link])]
        (is (true? (:carabiner-connected? link-state)) "the event's write-back didn't take the connection away")
        (is (true? (:auto-connect? link-state)) "the other link keys are kept")
        (is (not (contains? link-state :listener)) "the status listener is the Link owner's, not app state")
        (is (link/holds-connection?))
        (is (= {:connect 1 :add-closed-listener 1 :add-listener 1} (frequencies (:calls @carabiner))))))))

(deftest stop-writes-nothing-and-closes-each-device-once-test
  (input-fixtures/with-carabiner
    (fn [carabiner]
      (let [calls (atom {})
            count! #(swap! calls update % (fnil inc 0))
            pad-calls (atom [])
            pad (input-fixtures/midi-source "Pad" pad-calls)
            handler (current-handler)
            threads (atom {})]
        (with-redefs [midi/list-devices (constantly [pad])
                      osc/open-server! (fn [port _handler] {::server port})
                      osc/close-server! (fn [server] (count! [:osc (::server server)]) server)]
          (events/dispatch! {:event/type :input/midi-connect-device :device-name "Pad"})
          (events/dispatch! {:event/type :input/osc-start-server})
          (events/dispatch! {:event/type :timing/carabiner-auto-connect})
          (ui/wait-for! #(let [{:keys [midi osc]} (get-in (state/get-raw-state) [:backend :input])]
                           (and (= #{"Pad"} (:connected-devices midi)) (:server-running? osc)
                                (empty? (:requests midi)) (empty? (:requests osc))
                                (true? (get-in (state/get-raw-state) [:backend :link :carabiner-connected?])))))
          (let [before (state/get-raw-state)]
            (slowed :timing/set-bpm 200 threads
                    (fn []
                      (events/dispatch! {:event/type :timing/set-bpm :bpm 128.0})
                      (Thread/sleep 50)
                      (app/stop!)
                      (let [p (promise)]
                        (handler {:event/type :dev/flush :promise p})
                        (is (deref p 2000 false)))
                      (app/stop!)))
            (let [after (state/get-raw-state)]
              (is (= 1 (count (filter #{:close-device} @pad-calls))) "the MIDI input closed once")
              (is (= {[:osc 9000] 1} @calls) "the server once")
              (is (= {:connect 1 :add-closed-listener 1 :add-listener 1
                      :remove-closed-listener 1 :remove-listener 1 :disconnect 1}
                     (frequencies (:calls @carabiner)))
                  "and the Carabiner connection, its listeners removed first (no close reported): whatever state says, by its owner")
              (is (not (link/holds-connection?)))
              (is (= {:midi #{} :osc nil} (devices/open-ports)) "nothing left open")
              (is (identical? (get-in before [:backend :input]) (get-in after [:backend :input])) "nothing written")
              (is (identical? (get-in before [:backend :link]) (get-in after [:backend :link])) "nothing written"))
            (testing "a request after stop opens nothing, till the next app"
              (is (false? (devices/submit! {:op :midi/connect :request-id (random-uuid) :device-name "Pad"} (fn [_]))))
              (is (= 1 (count (filter #{:get-transmitter} @pad-calls))))
              (is (false? (link/connect! {} (fn [_]))) "nor connects to Carabiner")
              (is (= 1 (input-fixtures/carabiner-calls carabiner :connect))))))))))

(deftest stop-on-the-event-thread-does-not-wait-test
  (let [flushes (atom [])
        markers (atom 0)
        stopped (promise)
        flush events/flush!
        dev-handle dev/handle]
    (with-redefs [events/flush! (fn [& args]
                                  (let [result (apply flush args)]
                                    (swap! flushes conj [(.getName (Thread/currentThread)) result])
                                    result))
                  dev/handle (fn [event]
                               (when (= :dev/flush (:event/type event)) (swap! markers inc))
                               (dev-handle event))]
      (events/set-exit-fn! #(do (app/stop!) (deliver stopped true)))
      (events/dispatch! {:event/type :file/exit})
      (is (deref stopped 3000 false) "Quit stopped the app"))
    (is (= [[events/event-thread-name false]] @flushes) "flush! returned false at once on the event thread")
    (is (zero? @markers) "and queued no :dev/flush")
    (is (nil? @@#'app/*app))))

(deftest flush-does-not-wait-on-the-fx-thread-or-forever-test
  (testing "on the FX thread: false at once"
    (let [result (promise)]
      (Platform/runLater #(deliver result (events/flush!)))
      (is (false? (deref result 1000 ::timeout)))))
  (testing "an event in flight longer than the timeout: false after the timeout"
    (let [threads (atom {})]
      (slowed :timing/set-bpm 1000 threads
              (fn []
                (events/dispatch! {:event/type :timing/set-bpm :bpm 128.0})
                (let [t0 (System/currentTimeMillis)
                      result (events/flush! 100)
                      ms (- (System/currentTimeMillis) t0)]
                  (is (false? result))
                  (is (< ms 900) (str ms " ms")))
                (is (events/flush!) "then the queue empties"))))))

(deftest test-mode-from-start-test-until-start-or-stop-test
  (is (true? (app/test-mode?)) "start-test! mounted this app")
  (app/stop!)
  (is (false? (app/test-mode?)) "stop! ends it")
  (app/start-test!)
  (is (true? (app/test-mode?)) "start-test! again")
  (testing "start! ends it before its first step"
    (let [stop-here (fn [& _] (throw (ex-info "start! stops here" {})))]
      (with-redefs [timbre/merge-config! stop-here
                    persistent/default-rig-file stop-here]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"start! stops here" (app/start!)))))
    (is (false? (app/test-mode?)))
    (is (empty? (ui/query-all "#main-layout")) "it stopped the app that was mounted")))

(defn- started-for-midi
  [os list-midi f]
  (app/stop!)
  (settings-file/write! (settings-file/default-path) {:midi {:devices #{"Pad"}}})
  (let [threads (atom [])
        pad (input-fixtures/midi-source "Pad")
        platform app-dirs/platform]
    (try
      (with-redefs [app-dirs/platform (fn
                                        ([] (assoc (platform) :os os))
                                        ([os-name os-arch] (platform os-name os-arch)))
                    app/first-midi-list-ms 200
                    midi/list-devices (fn []
                                        (swap! threads conj (.getName (Thread/currentThread)))
                                        (list-midi)
                                        [pad])
                    output-runtime/install-shutdown-hook! (fn [])
                    rig-store/install-shutdown-hook! (fn [])
                    discovery/scan (constantly {:devices []})
                    show-clock/start! (fn [])
                    link/connect! (fn [_ _] true)
                    gamepad/start! (fn [& _])]
        (app/start!)
        (f #(vec (dedupe @threads))))
      (finally
        (app/stop!)))))

(defn- pad-connected?
  []
  (= #{"Pad"} (get-in (state/get-raw-state) [:backend :input :midi :connected-devices])))

(deftest the-first-midi-list-of-a-start-is-on-the-fx-thread-test
  (testing "macOS tells Java of a pulled input through the thread that listed first, which needs a run loop"
    (started-for-midi :macos (fn [])
                      (fn [threads]
                        (ui/wait-for! pad-connected?)
                        (is (= ["JavaFX Application Thread" "input-devices"] (threads))))))
  (testing "elsewhere the worker lists alone"
    (doseq [os [:windows :linux]]
      (started-for-midi os (fn [])
                        (fn [threads]
                          (ui/wait-for! pad-connected?)
                          (is (= ["input-devices"] (threads)) (str os))))))
  (testing "a test-mode app lists nothing"
    (let [listed (atom 0)]
      (with-redefs [midi/list-devices #(do (swap! listed inc) [])]
        (app/start-test!)
        (is (events/flush!))
        (ui/sync-fx!)
        (is (zero? @listed))))))

(deftest a-second-start-stops-the-first-app-test
  (started-for-midi :linux (fn [])
                    (fn [_]
                      (let [first-app (current-handler)]
                        (app/start!)
                        (ui/sync-fx!)
                        (is (not (identical? first-app (current-handler))))
                        (is (= 1 (count (ui/query-all "#main-layout"))) "one window, the second app's")
                        (ui/wait-for! pad-connected?)))))

(deftest a-midi-system-that-hangs-or-throws-does-not-stop-the-start-test
  (testing "throws"
    (started-for-midi :macos #(when (Platform/isFxApplicationThread) (throw (ex-info "no MIDI" {})))
                      (fn [_] (ui/wait-for! pad-connected?))))
  (testing "hangs: start! waits first-midi-list-ms, then the worker carries on"
    (let [gate (promise)]
      (try
        (started-for-midi :macos #(when (Platform/isFxApplicationThread) (deref gate 20000 nil))
                          (fn [threads]
                            (is (nil? (deref gate 0 nil)) "start! returned while it hangs")
                            (is (loop [n 0]
                                  (cond (pad-connected?) true
                                        (< n 100) (do (Thread/sleep 50) (recur (inc n)))
                                        :else false)))
                            (is (= ["JavaFX Application Thread" "input-devices"] (threads)))
                            (deliver gate true)))
        (finally (deliver gate true))))))

(defn- starter
  []
  (#'app/starter-state))

(defn- holding
  [f]
  (let [entered (promise)
        gate (promise)
        handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (when (= :timing/set-bpm (:event/type event))
                                    (deliver entered true)
                                    (deref gate 5000 nil))
                                  (handle event))]
      (try
        (f entered gate)
        (finally (deliver gate true))))))

(defn- handled!
  [handler]
  (let [p (promise)]
    (handler {:event/type :dev/flush :promise p})
    (is (deref p 5000 false) "the stopped app's queue is still handled")))

(defn- dropped?
  [type]
  (let [pattern (re-pattern (java.util.regex.Pattern/quote (str "dropped " type)))]
    (try
      (ui/wait-for! #(log-test/logged? 'laser-show.events.core :info pattern))
      (catch clojure.lang.ExceptionInfo _ false))))

(deftest retired-app-cannot-commit-after-restart-test
  (events/write-state! tg/assoc-cue-in [0 0] [:name] "Old show")
  (let [old-show (h/document-id (state/get-raw-state))
        old-handler (current-handler)]
    (holding
     (fn [entered gate]
       (events/dispatch! {:event/type :timing/set-bpm :bpm 99.0})
       (is (deref entered 2000 false))
       (app/start-test!)
       (let [started (state/get-raw-state)]
         (is (not= old-show (h/document-id started)) "a new show")
         (deliver gate true)
         (handled! old-handler)
         (is (events/flush!))
         (let [s (state/get-raw-state)]
           (is (= (h/document-id started) (h/document-id s)) "the new show is still the one open")
           (is (not= "Old show" (get-in s (tg/cue-path s [0 0] :name))) "the old one didn't come back")
           (is (not= 99.0 (get-in s [:timing :bpm])) "nor did the old event's own change")))))))

(def ^:private unit "0A 1B 2C 3D")

(defn- laser-at
  [host]
  (assoc-in (starter) [:projectors :projector-10-0-0-5-1]
            {:name "Laser L" :host host :port 7255 :service-id 1 :unit-id unit :stable-id [:unit unit 1]
             :enabled? false :zone-groups [] :exclude-from-all? false :tags #{}
             :output-config {:color-bit-depth 8 :xy-bit-depth 16}}))

(deftest retired-scan-completion-is-ignored-test
  (log-test/with-log
    (let [scanning (promise)
          gate (promise)
          found {:devices [{:address "10.0.0.5" :host-name "DAC" :unit-id unit :port 7255 :status {}
                            :protocol-version {:major 1 :minor 0} :services [{:service-id 1 :name "Head 1"}]
                            :relays [] :driver :idn}]
                 :warnings []}]
      (app/start-test! (laser-at "10.0.0.5"))
      (with-redefs [discovery/scan (fn [_] (deliver scanning true) (deref gate 5000 nil) found)]
        (let [old-handler (current-handler)]
          (events/dispatch! {:event/type :projectors/scan-network})
          (is (deref scanning 2000 false))
          (let [old-scan (get-in (state/get-raw-state) [:projector-ui :scan-id])]
            (app/start-test! (laser-at "10.0.0.6"))
            (let [started (state/get-raw-state)
                  unchanged! (fn [why]
                               (let [s (state/get-raw-state)]
                                 (is (= "10.0.0.6" (get-in s [:projectors :projector-10-0-0-5-1 :host]))
                                     (str why ": the new rig's laser stays where it is"))
                                 (is (= (:projector-ui started) (:projector-ui s)) "no devices, Scan as it was")
                                 (is (= (:history started) (:history s)) "nothing put into undo history")
                                 (is (nil? (get-in s [:ui :notice])) "and no notice")))]
              (deliver gate true)
              (is (dropped? :projectors/scan-complete) "the old app's scan comes back to it")
              (handled! old-handler)
              (is (events/flush!))
              (unchanged! "the stopped app's scan")
              (testing "its result is the old scan's for the new app too"
                (events/dispatch! (assoc found :event/type :projectors/scan-complete :scan-id old-scan))
                (is (events/flush!))
                (unchanged! "an old scan's result")))))))))

(defn- wait-until
  [f]
  (try
    (ui/wait-for! f)
    true
    (catch clojure.lang.ExceptionInfo _ false)))

(defn- start-learn!
  [target]
  (events/dispatch! {:event/type :input/start-learn :target-action target
                     :document-id (h/document-id (state/get-raw-state))}))

(defn- attempt [] (learn-attempt/active-learn (state/get-raw-state)))

(defn- note-on [n]
  {:type :note-on :source :midi :channel 0 :note n :velocity 1.0 :timestamp (System/currentTimeMillis)})

(defn- first-call?
  [calls]
  (= 1 (swap! calls inc)))

(deftest retired-app-learn-capture-commits-nothing-test
  (log-test/with-log
    (let [target {:type :trigger-cue :target (tg/ck 0 0)}
          release (promise)
          held (promise)
          waits (atom 0)
          wait learn/wait-for-capture]
      (with-redefs [learn/wait-for-capture (fn [gate ms]
                                             (let [result (wait gate ms)]
                                               (when (first-call? waits)
                                                 (deliver held true)
                                                 (deref release 5000 nil))
                                               result))]
        (try
          (start-learn! target)
          (is (events/flush!))
          (let [old-handler (current-handler)
                old (:learn-id (attempt))]
            (is (= old (router/learn-listener-id)))
            (router/dispatch! (note-on 60))
            (is (deref held 2000 false) "the old learn caught the input, and holds it")
            (app/start-test!)
            (start-learn! target)
            (is (events/flush!))
            (let [started (state/get-raw-state)
                  own (:learn-id (attempt))]
              (is (= own (router/learn-listener-id)) "the new app's own learn listens")
              (deliver release true)
              (is (dropped? :input/learn-captured) "the old learn's input comes back to the old app")
              (handled! old-handler)
              (is (events/flush!))
              (let [s (state/get-raw-state)]
                (is (= (get-in started [:config :input :trigger-map]) (get-in s [:config :input :trigger-map]))
                    "nothing bound in the new show")
                (is (= own (:learn-id (attempt))) "whose own learn still waits")
                (is (= own (router/learn-listener-id)) "with its listener")
                (is (false? (get-in s [:project :dirty?])))
                (is (= (:history started) (:history s)) "no undo step"))
              (is (wait-until #(not (contains? (learn/waiting) old))) "the old waiter is gone")))
          (finally
            (deliver release true)
            (when-let [{:keys [learn-id document-id]} (attempt)]
              (events/dispatch! {:event/type :input/cancel-learn :learn-id learn-id :document-id document-id}))
            (events/flush!)))))))

(deftest stop-retires-an-outstanding-learn-test
  (log-test/with-log
    (let [target {:type :trigger-cue :target (tg/ck 0 0)}]
      (testing "stopped while a learn waits: its listener and its waiter go"
        (start-learn! target)
        (is (events/flush!))
        (let [old (:learn-id (attempt))]
          (is (some? old))
          (is (= old (router/learn-listener-id)))
          (is (contains? (learn/waiting) old))
          (app/stop!)
          (is (nil? (router/learn-listener-id)) "no retired slot")
          (is (wait-until #(not (contains? (learn/waiting) old))) "no retired waiter")
          (testing "and stopped again: nothing to do"
            (app/stop!)
            (is (nil? (router/learn-listener-id))))))
      (testing "a capture held across stop and start: no old-app result, no write through dispatch!'s fallback"
        (app/start-test!)
        (let [release (promise)
              held (promise)
              waits (atom 0)
              wait learn/wait-for-capture]
          (with-redefs [learn/wait-for-capture (fn [gate ms]
                                                 (let [result (wait gate ms)]
                                                   (when (first-call? waits)
                                                     (deliver held true)
                                                     (deref release 5000 nil))
                                                   result))]
            (try
              (start-learn! target)
              (is (events/flush!))
              (let [old (:learn-id (attempt))
                    old-handler (current-handler)]
                (router/dispatch! (note-on 60))
                (is (deref held 2000 false))
                (app/stop!)
                (is (nil? (router/learn-listener-id)))
                (app/start-test!)
                (let [started (state/get-raw-state)]
                  (deliver release true)
                  (is (dropped? :input/learn-captured) "sent through the stopped app's own dispatcher, which drops it")
                  (handled! old-handler)
                  (is (events/flush!))
                  (is (wait-until #(not (contains? (learn/waiting) old))))
                  (let [s (state/get-raw-state)]
                    (is (= (:config started) (:config s)) "nothing bound in the next app's show")
                    (is (= (:history started) (:history s)))
                    (is (nil? (attempt))))
                  (testing "the next app learns the same cell"
                    (start-learn! target)
                    (is (events/flush!))
                    (is (= (:learn-id (attempt)) (router/learn-listener-id)))
                    (router/dispatch! (note-on 61))
                    (is (wait-until #(= target (get-in (state/get-raw-state)
                                                       [:config :input :trigger-map {:source :midi :channel 0 :note 61}]))))
                    (is (wait-until #(nil? (router/learn-listener-id))) "its listener retired by its capture")
                    (is (nil? (get-in (state/get-raw-state) [:config :input :trigger-map {:source :midi :channel 0 :note 60}]))))))
              (finally
                (deliver release true)))))))))

(deftest new-show-learn-survives-the-old-callback-test
  (let [target {:type :trigger-cue :target (tg/ck 0 0)}
        entered (promise)
        resume (promise)
        waited (promise)
        release (promise)
        deliveries (atom 0)
        waits (atom 0)
        deliver-capture learn/deliver-capture!
        wait learn/wait-for-capture]
    (with-redefs [learn/deliver-capture! (fn [gate event]
                                           (deliver-capture gate event)
                                           (when (first-call? deliveries)
                                             (deliver entered true)
                                             (deref resume 5000 nil)))
                  learn/wait-for-capture (fn [gate ms]
                                           (let [result (wait gate ms)]
                                             (when (first-call? waits)
                                               (deliver waited true)
                                               (deref release 5000 nil))
                                             result))]
      (try
        (start-learn! target)
        (is (events/flush!))
        (let [old (:learn-id (attempt))
              old-show (h/document-id (state/get-raw-state))
              input-thread (future (router/dispatch! (note-on 60)))]
          (is (deref entered 2000 false) "the old callback delivered, and hasn't returned")
          (is (deref waited 2000 false) "its waiter has the capture")
          (events/dispatch! {:event/type :file/new-project :force? true})
          (is (events/flush!))
          (is (not= old-show (h/document-id (state/get-raw-state))) "another show")
          (is (nil? (router/learn-listener-id)) "the old show's listener went with it")
          (start-learn! target)
          (is (events/flush!))
          (let [fresh (:learn-id (attempt))]
            (is (= fresh (router/learn-listener-id)))
            (deliver resume true)
            (is (deref input-thread 2000 false) "the old callback returned")
            (deliver release true)
            (is (wait-until #(not (contains? (learn/waiting) old))) "the old waiter sent its capture and went")
            (is (events/flush!))
            (let [s (state/get-raw-state)]
              (is (= fresh (router/learn-listener-id)) "the new listener survives the old callback and its capture")
              (is (= fresh (:learn-id (attempt))))
              (is (empty? (get-in s [:config :input :trigger-map])) "the old capture bound nothing")
              (is (false? (get-in s [:project :dirty?])))
              (is (empty? (get-in s [:history :undo-stack]))))
            (router/dispatch! (note-on 61))
            (is (wait-until #(= {{:source :midi :channel 0 :note 61} target}
                                (get-in (state/get-raw-state) [:config :input :trigger-map])))
                "the new binding")
            (is (= ["Learn Control"] (map :description (get-in (state/get-raw-state) [:history :undo-stack]))))))
        (finally
          (deliver resume true)
          (deliver release true)
          (when-let [{:keys [learn-id document-id]} (attempt)]
            (events/dispatch! {:event/type :input/cancel-learn :learn-id learn-id :document-id document-id}))
          (events/flush!))))))

(defn- with-temp-rig
  [f]
  (let [dir (test-files/temp-dir! "app-lifecycle-test")]
    (try
      (f (str (io/file dir "rig.edn")))
      (finally
        (app/start-test!)
        (test-files/delete-tree! dir)))))

(deftest ^:os-specific retired-app-rig-results-and-exit-do-nothing-test
  (with-temp-rig
    (fn [path]
      (let [exits (atom 0)
            on-rig #(assoc-in (starter) [:rig-file :path] path)]
        (app/start-test! (on-rig))
        (let [old-handler (current-handler)]
          (events/set-exit-fn! #(swap! exits inc))
          (events/dispatch! {:event/type :projectors/add-manual :name "Laser L" :host "10.0.0.5"})
          (is (events/flush!))
          (holding
           (fn [entered gate]
             (events/dispatch! {:event/type :timing/set-bpm :bpm 99.0})
             (is (deref entered 2000 false))
             (app/start-test! (on-rig))
             (events/set-exit-fn! #(swap! exits inc))
             (let [started (state/get-raw-state)]
               (is (= ["Laser L"] (map :name (vals (:projectors started)))) "the new app reads the rig as written")
               (deliver gate true)
               (old-handler {:event/type :file/exit :force? true :rig-waited? true})
               (handled! old-handler)
               (is (events/flush!))
               (let [s (state/get-raw-state)]
                 (is (= (:rig-file started) (:rig-file s)) "the new app's rig file status is its own")
                 (is (nil? (get-in s [:ui :notice])) "no notice")
                 (is (zero? @exits) "and the old app's Exit didn't end the new one"))))))))))

(deftest stop-clears-live-edits-test
  (live-edits/put! [:canvas :gone] [{:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 0)
                                     :effect-path [0] :param-key :angle :value 1.0}])
  (is (seq (live-edits/entries)))
  (app/stop!)
  (is (empty? (live-edits/entries)) "a drag in flight when the app stops leaves nothing for the next one"))

(deftest stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test
  (with-temp-rig
    (fn [path]
      (app/start-test! (assoc-in (starter) [:rig-file :path] path))
      (is (nil? (rig-store/try-lock path)) "the app holds the rig's lock")
      (is (= :stopped (deref (future
                               (.interrupt (Thread/currentThread))
                               (app/stop!)
                               (Thread/interrupted)
                               :stopped)
                             10000 :timeout)))
      (is (nil? @@#'events/*dispatch-fn) "stop! ran to its end")
      (let [k (rig-store/try-lock path)]
        (is (some? k) "and let go of the rig's lock")
        (some-> k rig-store/release!)))))
