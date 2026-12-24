(ns laser-show.input.devices-test
  "The device worker (laser-show.input.devices) that owns the MIDI inputs
   and the OSC server. No device or socket is real:
   the MIDI inputs are fakes shaped like javax.sound.midi's
   (input.fixtures/midi-source), and the OSC server is stood in for at
   osc/open-server!."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging.test :as log-test]
            [clojure.walk :as cwalk]
            [laser-show.events.core :as events]
            [laser-show.input.devices :as devices]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.devices-kit :as devices-kit]
            [laser-show.test-support.walk :as walk])
  (:import [java.net BindException]
           [java.util.concurrent CountDownLatch]
           [javax.sound.midi MidiDevice ShortMessage Transmitter]))

(use-fixtures :each
  (fn [t]
    (state/init-state! (domains/build-initial-state))
    (router/clear-handlers!)
    (devices/open!)
    (try (t)
         (finally
           (devices/release! 2000)
           (devices/open!)
           (router/clear-handlers!)))))

(defn- with-app
  [f]
  (try
    (f (input-fixtures/app-dispatcher))
    (finally (events/retire!))))

(defn- eventually?
  [pred]
  (loop [n 0]
    (cond
      (pred) true
      (< n 250) (do (Thread/sleep 20) (recur (inc n)))
      :else false)))

(defn- input-state [device k] (get-in (state/get-raw-state) [:backend :input device k]))

(defn- answered?
  []
  (eventually? #(and (empty? (input-state :midi :requests)) (empty? (input-state :osc :requests)))))

(defn- note-on [n] (input-fixtures/short-message ShortMessage/NOTE_ON 0 n 100))

(defn- counting-notes!
  []
  (let [notes (atom [])]
    (router/register-global-handler! ::notes #(when (and (= :midi (:source %)) (= :note-on (:type %)))
                                               (swap! notes conj (:note %))))
    notes))

(defn- transmitters [source] (count (.getTransmitters ^MidiDevice (:device source))))

(defn- calls-of [calls k] (count (filter #{k} @calls)))

(deftest device-io-does-not-block-the-event-thread-test
  (doseq [[what request done? bpm] [["Refresh" {:event/type :input/midi-refresh-devices}
                                     #(= ["Pad"] (input-state :midi :available-devices)) 97.0]
                                    ["Connect" {:event/type :input/midi-connect-device :device-name "Pad"}
                                     #(= #{"Pad"} (input-state :midi :connected-devices)) 98.0]
                                    ["Start Server" {:event/type :input/osc-start-server}
                                     #(true? (input-state :osc :server-running?)) 99.0]]]
    (testing what
      (with-app
        (fn [dispatch]
          (let [entered (promise)
                gate (promise)
                held (fn [v] (deliver entered true) (deref gate 5000 nil) v)
                pad (input-fixtures/midi-source "Pad")]
            (with-redefs [midi/list-devices #(held [pad])
                          osc/open-server! (fn [port _] (held {:port port}))
                          osc/close-server! identity]
              (try
                (dispatch request)
                (is (deref entered 2000 false) "the request is in the device layer, held there")
                (dispatch {:event/type :timing/set-bpm :bpm bpm})
                (is (input-fixtures/handled? dispatch 1000) "the next event is handled while it waits")
                (is (= bpm (get-in (state/get-raw-state) [:timing :bpm])))
                (is (not (done?)) "the request's result isn't in yet")
                (finally (deliver gate true)))
              (is (answered?) "then its result comes in")
              (is (done?))
              (devices/release! 2000)
              (devices/open!))))))))

(deftest second-auto-connect-adds-no-receiver-test
  (with-app
    (fn [dispatch]
      (let [calls (atom [])
            pad (input-fixtures/midi-source "Pad" calls)
            notes (counting-notes!)]
        (with-redefs [midi/list-devices (constantly [pad])]
          (dispatch {:event/type :input/midi-auto-connect})
          (is (eventually? #(= #{"Pad"} (input-state :midi :connected-devices))))
          (is (answered?))
          (dispatch {:event/type :input/midi-auto-connect})
          (is (input-fixtures/handled? dispatch 2000))
          (is (answered?))
          (is (= 1 (transmitters pad)) "one transmitter, one receiver")
          (is (= 1 (calls-of calls :get-transmitter)))
          (input-fixtures/send-midi! pad (note-on 60))
          (is (= [60] @notes) "one note, one delivery")
          (testing "connecting it by its name is the same input"
            (dispatch {:event/type :input/midi-connect-device :device-name "Pad"})
            (is (input-fixtures/handled? dispatch 2000))
            (is (answered?))
            (input-fixtures/send-midi! pad (note-on 61))
            (is (= [60 61] @notes))
            (is (= 1 (calls-of calls :get-transmitter)))
            (is (= #{"Pad"} (input-state :midi :connected-devices)))
            (is (= {:midi #{"Pad"} :osc nil} (devices/open-ports)))))))))

(deftest a-saved-input-opens-by-its-own-name-only-test
  (with-app
    (fn [dispatch]
      (let [saved #(get-in (state/get-raw-state) [:config :midi :devices])
            connected #(input-state :midi :connected-devices)
            handled! (fn [event]
                       (dispatch event)
                       (is (input-fixtures/handled? dispatch 2000))
                       (is (answered?)))]
        (with-redefs [midi/list-devices (constantly [(input-fixtures/midi-source "Pad Pro")])]
          (events/write-state! assoc-in [:config :midi :devices] #{"Pad"})
          (handled! {:event/type :input/sync})
          (is (= #{} (connected)) "Pad Pro isn't Pad")
          (is (= "Saved MIDI input Pad not found. To forget it, click Disconnect on its row in Settings → MIDI Configuration"
                 (get-in (state/get-raw-state) [:ui :notice :text])))
          (handled! {:event/type :input/midi-connect-device :device-name "Pad Pro"})
          (is (= #{"Pad" "Pad Pro"} (saved)))
          (handled! {:event/type :input/midi-disconnect-device :device-name "Pad Pro"})
          (is (= #{"Pad"} (saved)))
          (handled! {:event/type :input/sync})
          (is (= #{} (connected)) "the next start leaves it disconnected"))))))

(deftest disconnect-closes-the-port-test
  (with-app
    (fn [dispatch]
      (let [pad-calls (atom [])
            keys-calls (atom [])
            pad (input-fixtures/midi-source "Pad" pad-calls)
            keyboard (input-fixtures/midi-source "Keys" keys-calls)
            notes (counting-notes!)
            connected #(input-state :midi :connected-devices)]
        (with-redefs [midi/list-devices (constantly [pad keyboard])]
          (dispatch {:event/type :input/midi-connect-device :device-name "Pad"})
          (dispatch {:event/type :input/midi-connect-device :device-name "Keys"})
          (is (eventually? #(= #{"Pad" "Keys"} (connected))))
          (dispatch {:event/type :input/midi-disconnect-device :device-name "Pad"})
          (is (eventually? #(= #{"Keys"} (connected))))
          (is (answered?))
          (testing "its receiver detached, its transmitter and device closed, in that order"
            (is (= [:open :get-transmitter :set-receiver :set-receiver :close-transmitter :close-device]
                   (map #(if (vector? %) (first %) %) @pad-calls)))
            (is (nil? (second (nth @pad-calls 3))) "the second setReceiver detaches"))
          (input-fixtures/send-midi! pad (note-on 60))
          (input-fixtures/send-midi! keyboard (note-on 70))
          (is (= [70] @notes) "the other input still plays")
          (testing "disconnecting it again closes nothing"
            (dispatch {:event/type :input/midi-disconnect-device :device-name "Pad"})
            (is (input-fixtures/handled? dispatch 2000))
            (is (answered?))
            (is (= 1 (calls-of pad-calls :close-device))))
          (testing "Disconnect All"
            (dispatch {:event/type :input/midi-disconnect-all})
            (is (eventually? #(empty? (connected))))
            (is (answered?))
            (is (= 1 (calls-of keys-calls :close-device)))
            (is (= {:midi #{} :osc nil} (devices/open-ports))))
          (testing "connected again: a receiver of its own, and each note once"
            (dispatch {:event/type :input/midi-connect-device :device-name "Pad"})
            (is (eventually? #(= #{"Pad"} (connected))))
            (is (= 1 (transmitters pad)))
            (input-fixtures/send-midi! pad (note-on 62))
            (is (= [70 62] @notes))))))))

(deftest a-pulled-input-is-closed-and-one-back-connects-again-test
  (let [calls (atom [])
        pad (input-fixtures/midi-source "Pad" calls)
        keyboard (input-fixtures/midi-source "Keys")
        listed (atom [pad keyboard])
        listings (atom 0)
        checked-again? #(let [n @listings] (eventually? (fn [] (<= (+ n 2) @listings))))
        results (atom [])
        plugged #(filterv (comp #{:input/midi-plugged} :event/type) @results)]
    (with-redefs [devices/plug-check-ms 10
                  midi/list-devices #(do (swap! listings inc) (deref listed))]
      (doseq [[id device-name] [[1 "Pad"] [2 "Keys"]]]
        (is (devices/submit! {:op :midi/connect :request-id id :device-name device-name} #(swap! results conj %))))
      (is (eventually? #(= #{"Pad" "Keys"} (:midi (devices/open-ports)))))
      (is (checked-again?))
      (is (= [] (plugged)) "both listed: nothing to say")
      (testing "a listing that failed says nothing about them"
        (reset! listed nil)
        (is (checked-again?))
        (is (= #{"Pad" "Keys"} (:midi (devices/open-ports)))))
      (testing "Pad pulled: closed, and said once"
        (reset! listed [keyboard])
        (is (eventually? #(seq (plugged))))
        (is (checked-again?))
        (is (= [{:event/type :input/midi-plugged :gone ["Pad"] :connected-devices #{"Keys"} :pulled-devices #{"Pad"}
                  :available-devices ["Keys"]}]
               (plugged)))
        (is (= 1 (calls-of calls :close-device))))
      (testing "plugged in again: connected again"
        (reset! listed [pad keyboard])
        (is (eventually? #(= 2 (count (plugged)))))
        (is (= {:event/type :input/midi-plugged :gone [] :connected-devices #{"Pad" "Keys"} :pulled-devices #{}
                :available-devices ["Pad" "Keys"]}
               (last (plugged)))))
      (testing "the operator disconnects it while it is out: it stays out"
        (reset! listed [keyboard])
        (is (eventually? #(= 3 (count (plugged)))))
        (is (devices/submit! {:op :midi/disconnect :request-id 3 :device-name "Pad"} #(swap! results conj %)))
        (is (eventually? #(some (comp #{3} :request-id) @results)))
        (reset! listed [pad keyboard])
        (is (checked-again?))
        (is (= #{"Keys"} (:midi (devices/open-ports)))))
      (testing "after release! nothing is checked"
        (devices/release! 2000)
        (let [n (count @results)]
          (reset! listed [])
          (Thread/sleep 60)
          (is (= n (count @results))))))))

(deftest an-input-back-that-wont-open-is-logged-once-test
  (let [pad (input-fixtures/midi-source "Pad")
        listed (atom [pad])
        listings (atom 0)
        checked-again? #(let [n @listings] (eventually? (fn [] (<= (+ n 3) @listings))))
        opens (atom 0)
        busy? (atom false)
        open! midi/open-input!
        results (atom [])
        warnings #(count (filter (fn [{:keys [level message]}] (and (= :warn level) (re-find #"Could not connect" message))) (log-test/the-log)))]
    (log-test/with-log
      (with-redefs [devices/plug-check-ms 10
                    midi/list-devices #(do (swap! listings inc) (deref listed))
                    midi/open-input! (fn [& args]
                                       (swap! opens inc)
                                       (if @busy? (throw (ex-info "in use" {})) (apply open! args)))]
        (devices/submit! {:op :midi/connect :request-id 1 :device-name "Pad"} #(swap! results conj %))
        (is (eventually? #(= #{"Pad"} (:midi (devices/open-ports)))))
        (reset! listed [])
        (is (eventually? #(= 2 (count @results))))
        (reset! busy? true)
        (reset! listed [pad])
        (is (eventually? #(= 3 (count @results))))
        (is (checked-again?))
        (is (< 2 @opens) "it keeps trying")
        (is (= 1 (warnings)) "and says so once")
        (is (= {:event/type :input/midi-plugged :gone [] :connected-devices #{} :pulled-devices #{"Pad"} :available-devices ["Pad"]}
               (last @results)))
        (is (= 3 (count @results)) "each change is reported once")
        (reset! busy? false)
        (is (eventually? #(= #{"Pad"} (:midi (devices/open-ports)))))))))

(deftest a-port-that-outlives-its-disconnect-delivers-nothing-test
  (let [receiver (atom nil)
        stuck (reify Transmitter
                (setReceiver [_ r] (if r (reset! receiver r) (throw (IllegalStateException. "stuck"))))
                (getReceiver [_] @receiver)
                (close [_] (throw (IllegalStateException. "stuck"))))
        source (assoc (input-fixtures/midi-source "Stuck")
                      :device (reify MidiDevice
                                (isOpen [_] true)
                                (getTransmitter [_] stuck)
                                (close [_] (throw (IllegalStateException. "stuck")))))
        notes (counting-notes!)]
    (with-app
      (fn [dispatch]
        (with-redefs [midi/list-devices (constantly [source])]
          (dispatch {:event/type :input/midi-connect-device :device-name "Stuck"})
          (is (eventually? #(= #{"Stuck"} (input-state :midi :connected-devices))))
          (.send ^javax.sound.midi.Receiver @receiver (note-on 60) -1)
          (is (= [60] @notes))
          (dispatch {:event/type :input/midi-disconnect-device :device-name "Stuck"})
          (is (eventually? #(empty? (input-state :midi :connected-devices))))
          (.send ^javax.sound.midi.Receiver @receiver (note-on 61) -1)
          (is (= [60] @notes) "its connection isn't the registered one any more"))))))

(defn- with-fake-server
  ([f] (with-fake-server #{} f))
  ([refused f]
   (let [opened (atom [])
         closed (atom [])]
     (with-redefs [osc/open-server! (fn [port _handler]
                                      (when (contains? refused port)
                                        (throw (BindException. "Address already in use (a test's fake)")))
                                      (swap! opened conj port)
                                      {::server port})
                   osc/close-server! (fn [server] (swap! closed conj (::server server)) server)]
       (try
         (f opened closed)
         (finally
           (devices/release! 2000)
           (devices/open!)))))))

(deftest osc-start-and-stop-are-idempotent-test
  (with-app
    (fn [dispatch]
      (with-fake-server
        (fn [opened closed]
          (let [handle! (fn [& events]
                          (run! dispatch events)
                          (is (input-fixtures/handled? dispatch 2000))
                          (is (answered?)))]
            (handle! {:event/type :input/osc-start-server})
            (is (= {:server-running? true :enabled? true :port 9000}
                   (select-keys (get-in (state/get-raw-state) [:backend :input :osc]) [:server-running? :enabled? :port])))
            (testing "Start twice: one server"
              (handle! {:event/type :input/osc-start-server})
              (is (= [9000] @opened))
              (is (= [] @closed)))
            (testing "Stop twice: closed once"
              (handle! {:event/type :input/osc-stop-server} {:event/type :input/osc-stop-server})
              (is (= [9000] @closed))
              (is (false? (input-state :osc :server-running?)))
              (is (false? (input-state :osc :enabled?))))
            (testing "the port set when Start is handled, not the one the button was drawn with"
              (handle! {:event/type :input/osc-set-port :port 9100}
                       {:event/type :input/osc-start-server :port 9000})
              (is (= [9000 9100] @opened))
              (is (= 9100 (input-state :osc :port))))
            (testing "a server on another port is stopped first"
              (handle! {:event/type :input/osc-set-port :port 9200}
                       {:event/type :input/osc-start-server})
              (is (= [9000 9100] @closed))
              (is (= [9000 9100 9200] @opened))
              (is (= {:midi #{} :osc 9200} (devices/open-ports))))))))))

(deftest osc-start-failure-shows-a-notice-test
  (with-app
    (fn [dispatch]
      (with-fake-server #{9000}
        (fn [opened _closed]
          (dispatch {:event/type :input/osc-start-server})
          (is (eventually? #(some? (get-in (state/get-raw-state) [:ui :notice]))))
          (is (answered?))
          (is (= {:text "Could not listen for OSC on port 9000" :level :error}
                 (dissoc (get-in (state/get-raw-state) [:ui :notice]) :id)))
          (is (= {:server-running? false :enabled? false}
                 (select-keys (get-in (state/get-raw-state) [:backend :input :osc]) [:server-running? :enabled?])))
          (is (= [] @opened))
          (is (= {:midi #{} :osc nil} (devices/open-ports))))))))

(deftest app-state-holds-no-device-objects-test
  (with-app
    (fn [dispatch]
      (with-fake-server
        (fn [_ _]
          (with-redefs [midi/list-devices (constantly [(input-fixtures/midi-source "Pad")])]
            (run! dispatch [{:event/type :input/midi-refresh-devices}
                            {:event/type :input/midi-auto-connect}
                            {:event/type :input/osc-start-server}])
            (is (eventually? #(and (= #{"Pad"} (input-state :midi :connected-devices))
                                   (input-state :osc :server-running?))))
            (is (answered?))
            (let [plain? #(or (nil? %) (string? %) (keyword? %) (number? %) (boolean? %) (uuid? %) (coll? %))
                  leaves (atom [])]
              (cwalk/postwalk #(do (when-not (coll? %) (swap! leaves conj %)) %)
                              (-> (get-in (state/get-raw-state) [:backend :input])
                                  (select-keys [:midi :osc])))
              (is (seq @leaves))
              (is (every? plain? @leaves) (str "no device, server or fn in app state: " (remove plain? @leaves))))))))))

(deftest a-stopped-apps-device-result-is-dropped-test
  (log-test/with-log
    (let [entered (promise)
          gate (promise)
          pad (input-fixtures/midi-source "Pad")
          old (input-fixtures/app-dispatcher)]
      (with-redefs [midi/list-devices (fn [] (deliver entered true) (deref gate 5000 nil) [pad])]
        (try
          (old {:event/type :input/midi-connect-device :device-name "Pad"})
          (is (deref entered 2000 false))
          (let [successor (input-fixtures/app-dispatcher)
                before (get-in (state/get-raw-state) [:backend :input :midi])]
            (deliver gate true)
            (is (eventually? #(log-test/logged? 'laser-show.events.core :info #"dropped :input/midi-connected"))
                "its result came back to the stopped app")
            (is (= #{"Pad"} (:midi (devices/open-ports))) "the worker connected it (stop! releases it)")
            (is (input-fixtures/handled? successor 2000))
            (is (= before (get-in (state/get-raw-state) [:backend :input :midi]))
                "and changed nothing"))
          (finally
            (deliver gate true)
            (events/retire!)))))))

(defn- submitted
  [results]
  #(swap! results conj %))

(deftest release-closes-each-port-once-test
  (with-fake-server
    (fn [_ closed]
      (let [calls (atom [])
            pad (input-fixtures/midi-source "Pad" calls)
            results (atom [])]
        (with-redefs [midi/list-devices (constantly [pad])]
          (is (devices/submit! {:op :midi/connect :request-id 1 :auto? true} (submitted results)))
          (is (devices/submit! {:op :osc/start :request-id 2 :port 9000} (submitted results)))
          (is (eventually? #(= 2 (count @results))))
          (is (= [{:event/type :input/midi-connected :request-id 1 :connected-devices #{"Pad"} :pulled-devices #{}}
                  {:event/type :input/osc-started :request-id 2 :server-running? true :port 9000}]
                 @results))
          (devices/release! 1000)
          (is (= 1 (calls-of calls :close-device)))
          (is (= [9000] @closed))
          (is (= {:midi #{} :osc nil} (devices/open-ports)))
          (testing "again: nothing more to close"
            (devices/release! 1000)
            (is (= 1 (calls-of calls :close-device)))
            (is (= [9000] @closed)))
          (testing "a request after it is dropped, until open!"
            (is (false? (devices/submit! {:op :midi/connect :request-id 3 :auto? true} (submitted results))))
            (Thread/sleep 50)
            (is (= 2 (count @results)))
            (is (= 1 (calls-of calls :get-transmitter)))
            (devices/open!)
            (is (devices/submit! {:op :midi/connect :request-id 4 :auto? true} (submitted results)))
            (is (eventually? #(= 3 (count @results))))
            (is (= #{"Pad"} (:connected-devices (last @results))))))))))

(deftest a-shows-inputs-connect-and-the-others-stay-test
  (let [calls (atom [])
        pad (input-fixtures/midi-source "Pad" calls)
        keys-in (input-fixtures/midi-source "Keys" calls)
        apc (input-fixtures/midi-source "APC40" calls)
        results (atom [])
        doc #uuid "00000000-0000-4000-8000-00000000d0c1"]
    (with-redefs [midi/list-devices (constantly [pad keys-in apc])]
      (is (devices/submit! {:op :midi/connect :request-id 1 :device-name "Pad" :save? true :document-id doc}
                           (submitted results)))
      (is (devices/submit! {:op :midi/connect :request-id 2 :device-name "Keys"} (submitted results)))
      (is (devices/submit! {:op :midi/connect :request-id 3 :device-names ["APC40" "Keys" "Gone"]} (submitted results)))
      (is (eventually? #(= 3 (count @results))))
      (is (= [{:event/type :input/midi-connected :request-id 1 :connected-devices #{"Pad"} :pulled-devices #{} :save? true :document-id doc}
              {:event/type :input/midi-connected :request-id 2 :connected-devices #{"Pad" "Keys"} :pulled-devices #{}}
              {:event/type :input/midi-connected :request-id 3 :connected-devices #{"Pad" "Keys" "APC40"} :pulled-devices #{}
               :error "Saved MIDI input Gone not found. To forget it, click Disconnect on its row in Settings → MIDI Configuration"}]
             @results)
          "a request's :save? and :document-id come back with its result")
      (is (zero? (calls-of calls :close-device)) "Pad, which the show doesn't name, stays")
      (is (= 3 (calls-of calls :get-transmitter)) "Keys, already connected, isn't opened again"))))

(deftest a-port-opened-during-release-is-closed-test
  (let [calls (atom [])
        pad (input-fixtures/midi-source "Pad" calls)
        entered (promise)
        gate (promise)
        results (atom [])]
    (with-redefs [midi/list-devices (fn [] (deliver entered true) (deref gate 5000 nil) [pad])]
      (devices/submit! {:op :midi/connect :request-id 1 :device-name "Pad"} (submitted results))
      (is (deref entered 2000 false))
      (let [released (future (devices/release! 3000))]
        (is (eventually? #(= :closed (:state @@#'devices/!runtime))))
        (deliver gate true)
        (is (nil? (deref released 5000 ::timeout)))
        (is (= 1 (calls-of calls :get-transmitter)) "it was opened")
        (is (= 1 (calls-of calls :close-device)) "and closed at once, once")
        (is (= {:midi #{} :osc nil} (devices/open-ports)))
        (is (= [#{}] (map :connected-devices @results)) "its result says it isn't connected")))))

(deftest release-on-an-interrupted-thread-still-closes-everything-test
  (with-fake-server
    (fn [_ closed]
      (let [calls (atom [])
            pad (input-fixtures/midi-source "Pad" calls)
            results (atom [])
            entered (promise)
            interrupted (promise)]
        (with-redefs [midi/list-devices (constantly [pad])
                      midi/list-device-names (fn []
                                               (deliver entered true)
                                               (try (.await (CountDownLatch. 1))
                                                    (catch InterruptedException _ (deliver interrupted true)))
                                               [])]
          (is (devices/submit! {:op :midi/connect :request-id 1 :auto? true} (submitted results)))
          (is (devices/submit! {:op :osc/start :request-id 2 :port 9000} (submitted results)))
          (is (eventually? #(= 2 (count @results))))
          (testing "with a request still running, the thread that releases is interrupted"
            (is (devices/submit! {:op :midi/list :request-id 3} (submitted results)))
            (is (deref entered 2000 false))
            (let [r (devices-kit/on-interrupted-thread #(devices/release! 10000) :before 5000)]
              (is (not= :timed-out r))
              (is (nil? (:thrown r)) "release! doesn't throw")
              (is (true? (:interrupted? r)) "and leaves the interrupt for its caller"))
            (is (= 1 (calls-of calls :close-device)) "the MIDI input is closed")
            (is (= [9000] @closed) "the OSC server is closed")
            (is (= {:midi #{} :osc nil} (devices/open-ports)))
            (is (true? (deref interrupted 2000 false)) "the running request is interrupted")))))))

(defn- fake-lines
  [f & {:keys [failing]}]
  (let [log (atom {:opened [] :closed [] :chunks 0 :threads #{}})
        latches (atom {})
        unplugged (atom #{})]
    (with-redefs [ltc/list-inputs (constantly [{:name "USB Audio" :channels 2} {:name "Built-in" :channels 1}])
                  ltc/open-line! (fn [device]
                                   (when (contains? (set failing) device)
                                     (throw (ex-info "Line unavailable" {})))
                                   (let [line {:line (Object.) :device device :sample-rate 48000 :channels 2}]
                                     (swap! latches assoc (:line line) (CountDownLatch. 1))
                                     (swap! log update :opened conj device)
                                     line))
                  ltc/read-loop! (fn [{:keys [line] :as l} on-chunk running?]
                                   (swap! log update :threads conj (.getName (Thread/currentThread)))
                                   (on-chunk (short-array 512) 256 (System/nanoTime))
                                   (swap! log update :chunks inc)
                                   (let [^CountDownLatch latch (get @latches line)]
                                     (loop []
                                       (when (and @running? (not (contains? @unplugged line))
                                                  (not (.await latch 10 java.util.concurrent.TimeUnit/MILLISECONDS)))
                                         (recur))))
                                   (when (contains? @unplugged line) (throw (ex-info "unplugged" {:device (:device l)}))))
                  ltc/close-line! (fn [{:keys [line device]}]
                                    (swap! log update :closed conj device)
                                    (some-> ^CountDownLatch (get @latches line) .countDown))]
      (f log #(swap! unplugged into (keys @latches))))))

(defn- ltc-threads-alive
  []
  (count (filter #(and (= "ltc-capture" (.getName ^Thread %)) (.isAlive ^Thread %)) (keys (Thread/getAllStackTraces)))))

(deftest ltc-line-opens-once-and-closes-on-release-test
  (fake-lines
   (fn [log _]
     (let [results (atom [])]
       (is (devices/submit! {:op :ltc/list :request-id 1} (submitted results)))
       (is (devices/submit! {:op :ltc/open :request-id 2 :device "USB Audio" :channel 1} (submitted results)))
       (is (devices/submit! {:op :ltc/open :request-id 3 :device "USB Audio" :channel 1} (submitted results)))
       (is (eventually? #(= 3 (count @results))))
       (is (= [{:event/type :timecode/ltc-listed :request-id 1 :devices [{:name "USB Audio" :channels 2} {:name "Built-in" :channels 1}]}
               {:event/type :timecode/ltc-opened :request-id 2 :device "USB Audio" :channel 1}
               {:event/type :timecode/ltc-opened :request-id 3 :device "USB Audio" :channel 1}]
              @results))
       (is (= ["USB Audio"] (:opened @log)) "the same input and channel again opens nothing")
       (is (eventually? #(= 1 (:chunks @log))) "its reader thread reads")
       (is (= #{"ltc-capture"} (:threads @log)))
       (is (= {:device "USB Audio" :channel 1} (devices/open-ltc)))
       (devices/release! 1000)
       (is (= ["USB Audio"] (:closed @log)) "release closes it, once")
       (is (zero? (ltc-threads-alive)) "and its reader thread is gone")
       (is (nil? (devices/open-ltc)))
       (devices/release! 1000)
       (is (= ["USB Audio"] (:closed @log)))))))

(deftest ltc-reopen-closes-the-old-line-test
  (fake-lines
   (fn [log _]
     (let [results (atom [])]
       (devices/submit! {:op :ltc/open :request-id 1 :device "USB Audio" :channel 0} (submitted results))
       (devices/submit! {:op :ltc/open :request-id 2 :device "USB Audio" :channel 1} (submitted results))
       (devices/submit! {:op :ltc/open :request-id 3 :device "Built-in" :channel 0} (submitted results))
       (is (eventually? #(= 3 (count @results))))
       (is (= ["USB Audio" "USB Audio" "Built-in"] (:opened @log)) "another channel is another open")
       (is (= ["USB Audio" "USB Audio"] (:closed @log)) "each old line closed before the next opens")
       (is (eventually? #(= 1 (ltc-threads-alive))))
       (devices/submit! {:op :ltc/close :request-id 4} (submitted results))
       (is (eventually? #(= 4 (count @results))))
       (is (= {:event/type :timecode/ltc-closed :request-id 4} (last @results)))
       (is (= ["USB Audio" "USB Audio" "Built-in"] (:closed @log)))
       (is (eventually? #(zero? (ltc-threads-alive))))))))

(deftest ltc-open-error-is-reported-test
  (fake-lines
   (fn [log _]
     (let [results (atom [])]
       (log-test/with-log
         (devices/submit! {:op :ltc/open :request-id 1 :device "Gone" :channel 0} (submitted results))
         (is (eventually? #(= 1 (count @results)))))
       (is (= [{:event/type :timecode/ltc-opened :request-id 1 :device nil :channel 0
                :error "Could not open the audio input Gone"}]
              @results))
       (is (empty? (:opened @log)))
       (is (nil? (devices/open-ltc)))))
   :failing #{"Gone"}))

(deftest an-unplugged-ltc-input-reads-lost-and-reopens-test
  (fake-lines
   (fn [log unplug!]
     (let [results (atom [])]
       (devices/submit! {:op :ltc/open :request-id 1 :device "USB Audio" :channel 0} (submitted results))
       (is (eventually? #(= 1 (ltc-threads-alive))))
       (unplug!)
       (is (eventually? #(zero? (ltc-threads-alive))))
       (is (= :lost (:level (ltc/decoder))) "the reader's own end says the input is lost")
       (devices/submit! {:op :ltc/open :request-id 2 :device "USB Audio" :channel 0} (submitted results))
       (is (eventually? #(= 2 (count @results))))
       (is (= ["USB Audio" "USB Audio"] (:opened @log)) "the same input again reopens a dead line")
       (is (= ["USB Audio"] (:closed @log)) "the dead one closed first")
       (is (eventually? #(= 1 (ltc-threads-alive))))
       (devices/release! 1000)
       (is (= :none (:level (ltc/decoder))) "a line closed on purpose isn't lost")))))

(defn- line-walk-failure
  [steps]
  (fake-lines
   (fn [log unplug!]
     (let [results (atom [])
           submitted-n (atom 0)
           submit! (fn [request] (when (devices/submit! request (submitted results)) (swap! submitted-n inc)))
           settled? #(eventually? (fn [] (= @submitted-n (count @results))))
           last-open (atom nil)
           failure (reduce
                    (fn [_ [i [kind device channel]]]
                      (case kind
                        :list (submit! {:op :ltc/list :request-id i})
                        :open (do (reset! last-open [device channel])
                                  (submit! {:op :ltc/open :request-id i :device device :channel channel}))
                        :unplug (do (unplug!) (eventually? #(zero? (ltc-threads-alive))))
                        :refresh (when-let [[device channel] @last-open]
                                   (submit! {:op :ltc/open :request-id i :device device :channel channel}))
                        :close (submit! {:op :ltc/close :request-id i})
                        :release (do (devices/release! 1000) (reset! submitted-n (count @results)) (devices/open!)))
                      (settled?)
                      (let [{:keys [opened closed]} @log
                            open (- (count opened) (count closed))]
                        (cond
                          (not (<= 0 open 1)) (reduced {:step i :why "more than one line open"})
                          (and (= :refresh kind) (some? (devices/open-ltc)) (not (eventually? #(= 1 (ltc-threads-alive)))))
                          (reduced {:step i :why "a refresh after an unplug left no live reader"}))))
                    nil
                    (map-indexed vector steps))]
       (devices/release! 1000)
       (devices/open!)
       (let [{:keys [opened closed]} @log]
         (or failure
             (when (not= (frequencies opened) (frequencies closed)) {:why "a line not closed once"})
             (when-not (eventually? #(zero? (ltc-threads-alive))) {:why "a reader thread not joined"})))))
   :failing #{"Gone"}))

(deftest ltc-lifecycle-walk-test
  (doseq [seed (walk/seeds "LTC_LINE_FUZZ" (range 1 6))]
    (let [rng (java.util.SplittableRandom. (long seed))
          steps (vec (repeatedly 25 #(case (.nextInt rng 7)
                                       0 [:list]
                                       1 [:open (["USB Audio" "Built-in" "Gone"] (.nextInt rng 3)) (.nextInt rng 2)]
                                       2 [:open "USB Audio" 0]
                                       3 [:unplug]
                                       4 [:refresh]
                                       5 [:close]
                                       6 [:release])))
          failure (line-walk-failure steps)]
      (is (nil? failure)
          (when failure
            (let [{shrunk :steps f :failure} (walk/shrink steps line-walk-failure)]
              (str "LTC_LINE_FUZZ_SEED=" seed ": " (:why f) " " (pr-str shrunk))))))))
