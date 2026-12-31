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
            [laser-show.input.status :as status]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.walk :as walk]
            [overtone.midi])
  (:import [java.net BindException]
           [java.util.concurrent CountDownLatch]
           [javax.sound.midi MidiDevice ShortMessage]))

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
          (is (eventually? #(= #{"Pad"} (status/missing-midi-inputs (state/get-raw-state)))))
          (is (nil? (get-in (state/get-raw-state) [:ui :notice])) "no notice: its row says it")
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

(defn- name-devices!
  [config]
  (events/write-state! update :config (partial merge-with merge) config))

(defn- checking-every-10-ms
  [listed f]
  (let [listings (atom 0)
        results (atom [])]
    (with-redefs [devices/plug-check-ms 10
                  midi/list-devices #(do (swap! listings inc)
                                         (or @listed (throw (ex-info "no MIDI system (a test's fake)" {}))))]
      (f {:submit! (fn [request] (devices/submit! request #(swap! results conj %)))
          :results results
          :listings listings
          :reports #(filterv (comp #{:input/devices-checked} :event/type) @results)
          :checked-again? #(let [n @listings] (eventually? (fn [] (<= (+ n 3) @listings))))}))))

(deftest a-pulled-input-is-closed-and-one-back-connects-again-test
  (let [calls (atom [])
        pad (input-fixtures/midi-source "Pad" calls)
        keyboard (input-fixtures/midi-source "Keys")
        listed (atom [keyboard])
        report (fn [gone connected available]
                 {:event/type :input/devices-checked
                  :midi {:gone gone :connected-devices connected :available-devices available}})
        open #(:midi (devices/open-ports))]
    (checking-every-10-ms
     listed
     (fn [{:keys [submit! results listings reports checked-again?]}]
       (testing "nothing named and nothing open: nothing is listed"
         (submit! {:op :check})
         (Thread/sleep 60)
         (is (zero? @listings))
         (is (= [] @results)))
       (testing "a saved input that is absent at the first check: said once, then nothing"
         (name-devices! {:midi {:devices #{"Pad" "Keys"}}})
         (is (eventually? #(seq (reports))))
         (is (checked-again?))
         (is (= [(report [] #{"Keys"} ["Keys"])] (reports))))
       (testing "listed: connected"
         (reset! listed [pad keyboard])
         (is (eventually? #(= 2 (count (reports)))))
         (is (= (report [] #{"Pad" "Keys"} ["Pad" "Keys"]) (last (reports)))))
       (testing "listings that fail say nothing about them"
         (reset! listed nil)
         (is (checked-again?))
         (is (= #{"Pad" "Keys"} (open)))
         (is (= 2 (count (reports)))))
       (testing "Pad pulled: closed, and said once"
         (reset! listed [keyboard])
         (is (eventually? #(= 3 (count (reports)))))
         (is (checked-again?))
         (is (= (report ["Pad"] #{"Keys"} ["Keys"]) (last (reports))))
         (is (= 3 (count (reports))))
         (is (= 1 (calls-of calls :close-device))))
       (testing "plugged in again: connected again"
         (reset! listed [pad keyboard])
         (is (eventually? #(= 4 (count (reports)))))
         (is (= #{"Pad" "Keys"} (open))))
       (testing "the operator disconnects it, in or out: it stays out"
         (name-devices! {:midi {:devices #{"Keys"}}})
         (submit! {:op :midi/disconnect :request-id 3 :device-name "Pad"})
         (is (eventually? #(some (comp #{3} :request-id) @results)))
         (is (checked-again?))
         (reset! listed [keyboard])
         (is (checked-again?))
         (reset! listed [pad keyboard])
         (is (checked-again?))
         (is (= #{"Keys"} (open)))
         (is (= 4 (count (reports)))))
       (testing "an input connected but not named stays open"
         (submit! {:op :midi/connect :request-id 4 :device-name "Pad"})
         (is (eventually? #(= #{"Pad" "Keys"} (open))))
         (is (checked-again?))
         (is (= #{"Pad" "Keys"} (open))))
       (testing "after release! nothing is checked"
         (devices/release! 2000)
         (let [n (count @results)]
           (reset! listed [])
           (Thread/sleep 60)
           (is (= n (count @results)))))))))

(defn- warnings-of
  [re]
  (count (filter (fn [{:keys [level message]}] (and (= :warn level) (re-find re message))) (log-test/the-log))))

(deftest a-midi-list-that-fails-is-logged-once-and-requests-are-answered-test
  (let [listed (atom nil)
        listings (atom 0)
        results (atom [])
        submit! (fn [request] (devices/submit! request #(swap! results conj %)))
        checked-again? #(let [n @listings] (eventually? (fn [] (<= (+ n 3) @listings))))
        failures #(count (filter (comp #{:warn :error} :level) (log-test/the-log)))]
    (log-test/with-log
      (with-redefs [devices/plug-check-ms 10
                    overtone.midi/midi-sources #(do (swap! listings inc)
                                                    (or @listed (throw (ex-info "no MIDI system (a test's fake)" {}))))]
        (name-devices! {:midi {:devices #{"Pad"}}})
        (submit! {:op :check})
        (is (checked-again?))
        (is (= 1 (failures)))
        (testing "Refresh and Connect get their answer, and say why in the log"
          (submit! {:op :midi/list :request-id 1})
          (submit! {:op :midi/connect :request-id 2 :device-name "Pad"})
          (is (eventually? #(= 2 (count @results))))
          (is (= [{:event/type :input/midi-listed :request-id 1 :available-devices []}
                  {:event/type :input/midi-connected :request-id 2 :connected-devices #{} :error "MIDI input Pad not found"}]
                 @results))
          (is (= 3 (failures))))
        (testing "once it works again, the next failure is news"
          (reset! listed [(input-fixtures/midi-source "Pad")])
          (is (eventually? #(= #{"Pad"} (:midi (devices/open-ports)))))
          (is (checked-again?))
          (reset! listed nil)
          (is (checked-again?))
          (is (= 4 (failures))))))))

(deftest an-input-that-wont-open-is-logged-once-test
  (let [pad (input-fixtures/midi-source "Pad")
        opens (atom 0)
        busy? (atom true)
        open! midi/open-input!]
    (log-test/with-log
      (with-redefs [midi/open-input! (fn [& args]
                                       (swap! opens inc)
                                       (if @busy? (throw (ex-info "in use" {})) (apply open! args)))]
        (checking-every-10-ms
         (atom [pad])
         (fn [{:keys [submit! reports checked-again?]}]
           (name-devices! {:midi {:devices #{"Pad"}}})
           (submit! {:op :check})
           (is (checked-again?))
           (is (< 2 @opens) "it keeps trying")
           (is (= 1 (warnings-of #"Could not connect")) "and says so once")
           (is (= [{:event/type :input/devices-checked
                    :midi {:gone [] :connected-devices #{} :available-devices ["Pad"]}}]
                  (reports)))
           (reset! busy? false)
           (is (eventually? #(= #{"Pad"} (:midi (devices/open-ports)))))
           (is (eventually? #(= 2 (count (reports)))))))))))

(defn- with-fake-server
  ([f] (with-fake-server (atom #{}) f))
  ([refused f]
   (let [opened (atom [])
         closed (atom [])]
     (with-redefs [osc/open-server! (fn [port _handler]
                                      (when (contains? @refused port)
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
                   (select-keys (status/osc-state (state/get-raw-state)) [:server-running? :enabled? :port])))
            (testing "Start twice: one server"
              (handle! {:event/type :input/osc-start-server})
              (is (= [9000] @opened))
              (is (= [] @closed)))
            (testing "Stop twice: closed once"
              (handle! {:event/type :input/osc-stop-server} {:event/type :input/osc-stop-server})
              (is (= [9000] @closed))
              (is (false? (input-state :osc :server-running?)))
              (is (false? (:enabled? (status/osc-state (state/get-raw-state))))))
            (testing "the port set when Start is handled, not the one the button was drawn with"
              (handle! {:event/type :input/osc-set-port :port 9100}
                       {:event/type :input/osc-start-server :port 9000})
              (is (= [9000 9100] @opened))
              (is (= 9100 (:port (status/osc-state (state/get-raw-state)))))
              (handle! {:event/type :input/osc-set-port :port 9200} {:event/type :input/sync})
              (with-redefs [midi/list-devices (constantly [])]
                (handle! {:event/type :input/midi-refresh-devices}))
              (is (= {:midi #{} :osc 9100} (devices/open-ports)) "a check leaves a server that runs where it listens"))
            (testing "a server on another port is stopped first"
              (handle! {:event/type :input/osc-set-port :port 9200}
                       {:event/type :input/osc-start-server})
              (is (= [9000 9100] @closed))
              (is (= [9000 9100 9200] @opened))
              (is (= {:midi #{} :osc 9200} (devices/open-ports))))))))))

(deftest osc-start-failure-shows-a-notice-test
  (with-app
    (fn [dispatch]
      (let [refused (atom #{9000 9100})
            notice #(get-in (state/get-raw-state) [:ui :notice])
            status #(select-keys (status/osc-state (state/get-raw-state)) [:server-running? :enabled? :listening-port])
            kept #(mapv :id (get-in (state/get-raw-state) [:ui :problems :stored]))
            start-failures #(warnings-of #"Could not start the OSC server")]
        (log-test/with-log
          (with-redefs [devices/plug-check-ms 10]
            (with-fake-server refused
              (fn [opened _closed]
                (dispatch {:event/type :input/osc-start-server})
                (is (eventually? #(some? (notice))))
                (is (answered?))
                (is (= {:text (str "Could not listen for OSC on port 9000: another program is using it."
                                   " Close it or pick another port in Settings: the app keeps trying")
                        :level :error}
                       (dissoc (notice) :id)))
                (is (= {:server-running? false :enabled? true :listening-port nil} (status)) "it stays on")
                (is (= {:midi #{} :osc nil} (devices/open-ports)))
                (let [told (notice)]
                  (Thread/sleep 100)
                  (is (= [] @opened))
                  (is (= [1 told] [(start-failures) (notice)]) "tried again and again, logged and told once"))
                (testing "another port that is busy too is a new failure"
                  (dispatch {:event/type :input/osc-set-port :port 9100})
                  (is (eventually? #(re-find #"9100" (:text (notice)))))
                  (is (= 2 (start-failures))))
                (testing "the port comes free: it listens"
                  (reset! refused #{})
                  (is (eventually? #(= {:server-running? true :enabled? true :listening-port 9100} (status))))
                  (is (= [9100] @opened))
                  (is (= [] (kept)) "and the problem is gone")
                  (is (= 2 (start-failures))))
                (testing "Stop Server: it stays stopped"
                  (dispatch {:event/type :input/osc-stop-server})
                  (is (eventually? #(nil? (:osc (devices/open-ports)))))
                  (Thread/sleep 60)
                  (is (= [9100] @opened))
                  (is (= {:server-running? false :enabled? false :listening-port nil} (status))))))))))))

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
          (is (= [{:event/type :input/midi-connected :request-id 1 :connected-devices #{"Pad"}}
                  {:event/type :input/osc-started :request-id 2 :server-running? true :port 9000}]
                 @results))
          (devices/release! 1000)
          (is (= 1 (calls-of calls :close-device)))
          (is (= [9000] @closed))
          (is (= {:midi #{} :osc nil} (devices/open-ports))))))))

(defn- fake-lines
  [f & {:keys [failing]}]
  (let [log (atom {:opened [] :closed [] :chunks 0 :threads #{}})
        latches (atom {})
        unplugged (atom {})]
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
                                   (when-let [more-chunks (get @unplugged line)]
                                     (dotimes [_ more-chunks] (on-chunk (short-array 512) 256 (System/nanoTime)))
                                     (throw (ex-info "unplugged" {:device (:device l)}))))
                  ltc/close-line! (fn [{:keys [line device]}]
                                    (swap! log update :closed conj device)
                                    (some-> ^CountDownLatch (get @latches line) .countDown))]
      (f log (fn unplug!
               ([] (unplug! 0))
               ([more-chunks] (swap! unplugged #(merge (zipmap (keys @latches) (repeat more-chunks)) %))))))))

(def ^:private half-a-minute-of-chunks 5700)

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
       (is (nil? (devices/open-ltc)))))))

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
         (devices/submit! {:op :ltc/open :request-id 1 :device "Built-in" :channel 0} (submitted results))
         (devices/submit! {:op :ltc/open :request-id 2 :device "Gone" :channel 0} (submitted results))
         (devices/submit! {:op :ltc/open :request-id 3 :device "USB Audio" :channel 2} (submitted results))
         (is (eventually? #(= 3 (count @results)))))
       (is (= [{:event/type :timecode/ltc-opened :request-id 1 :device nil :channel 0
                :error "Could not open the audio input Built-in: trying again"}
               {:event/type :timecode/ltc-opened :request-id 2 :device nil :channel 0
                :error "The audio input Gone isn't there: it opens when it is back"}
               {:event/type :timecode/ltc-opened :request-id 3 :device nil :channel 2
                :error "The audio input USB Audio has no channel 3"}]
              @results))
       (is (empty? (:opened @log)))
       (is (nil? (devices/open-ltc)))))
   :failing #{"Built-in"}))

(deftest an-unplugged-ltc-input-reads-lost-and-reopens-test
  (fake-lines
   (fn [log unplug!]
     (let [results (atom [])
           usb {:device "USB Audio" :channel 0}
           list-inputs ltc/list-inputs
           there? (atom true)
           listings (atom 0)
           level #(:level (ltc/decoder))]
       (log-test/with-log
         (with-redefs [devices/plug-check-ms 10
                       ltc/list-inputs #(do (swap! listings inc) (if @there? (list-inputs) []))]
           (name-devices! {:timecode {:source :ltc :ltc usb}})
           (devices/submit! {:op :check} (submitted results))
           (is (eventually? #(= 1 (ltc-threads-alive))) "the saved line opens")
           (is (= [{:event/type :input/devices-checked :ltc usb}] @results))
           (reset! there? false)
           (unplug!)
           (is (eventually? #(= 2 (count @results))))
           (is (= {:event/type :input/devices-checked :ltc {:device nil :channel 0 :error "The audio input USB Audio isn't there: it opens when it is back"}}
                  (last @results)))
           (let [n @listings] (is (eventually? #(<= (+ n 3) @listings))))
           (is (= :lost (level)) "the reader's own end says the input is lost, and looking for it doesn't change that")
           (is (= 2 (count @results)) "said once")
           (is (= 1 (warnings-of #"isn't there")))
           (is (= ["USB Audio"] (:closed @log)) "the dead line is closed")
           (reset! there? true)
           (is (eventually? #(= 1 (ltc-threads-alive))))
           (is (eventually? #(= 3 (count @results))))
           (is (= {:event/type :input/devices-checked :ltc usb} (last @results)))
           (is (= ["USB Audio" "USB Audio"] (:opened @log)) "back: opened again, with no request")
           (testing "another source: closed, and it stays closed"
             (name-devices! {:timecode {:source :mtc}})
             (devices/submit! {:op :ltc/close :request-id 1} (submitted results))
             (is (eventually? #(zero? (ltc-threads-alive))))
             (Thread/sleep 60)
             (is (nil? (devices/open-ltc)))
             (is (= :none (level)) "a line closed on purpose isn't lost"))))))))

(deftest an-ltc-input-that-keeps-stopping-waits-for-refresh-test
  (doseq [[why more-chunks] [["at once" 0] ["after a second and a half" 300]]]
    (testing (str "its reader dies " why)
      (fake-lines
       (fn [log unplug!]
         (let [results (atom [])
               usb {:device "USB Audio" :channel 0}
               given-up {:device nil :channel 0 :error "The audio input USB Audio keeps stopping: press Refresh"}
               heard {:synced? true :heard-ns 5 :anchor-ns 5 :anchor-seconds 61.5 :fps 25}
               refresh! #(devices/submit! (merge usb {:op :ltc/open :request-id %}) (submitted results))
               told #(mapv (fn [report] (or (:ltc report) (select-keys report [:device :channel :error]))) @results)
               opens #(count (:opened @log))
               told-warnings #(warnings-of #"keeps stopping")
               dies! (fn [more-chunks n]
                       (is (eventually? #(= 1 (ltc-threads-alive))))
                       (unplug! more-chunks)
                       (is (eventually? #(= n (count @results)))))]
           (log-test/with-log
             (with-redefs [devices/plug-check-ms 10
                           ltc/on-chunk! (fn [& _])]
               (name-devices! {:timecode {:source :ltc :ltc usb}})
               (devices/submit! {:op :check} (submitted results))
               (is (eventually? #(= 1 (count @results))))
               (swap! @#'ltc/!state merge heard)
               (dies! more-chunks 2)
               (dies! more-chunks 3)
               (is (= [usb usb given-up] (told)) "tried once more by itself, then not")
               (Thread/sleep 100)
               (is (= [2 3 1] [(opens) (count @results) (told-warnings)]) "no more tries, and said once")
               (is (= heard (select-keys (ltc/decoder) (keys heard))) "the position a show freewheels on is kept")
               (testing "Refresh tries at once, and what it comes to is told"
                 (refresh! 1)
                 (is (eventually? #(= 4 (count @results))))
                 (is (= [usb 3] [(last (told)) (opens)]))
                 (dies! more-chunks 5)
                 (dies! more-chunks 6)
                 (is (= [given-up 4 2] [(last (told)) (opens) (told-warnings)])))
               (testing "Refresh while a reader that will die is alive: its deaths are told too"
                 (refresh! 2)
                 (is (eventually? #(= 7 (count @results))))
                 (dies! more-chunks 8)
                 (is (eventually? #(= 1 (ltc-threads-alive))))
                 (refresh! 3)
                 (is (eventually? #(= 9 (count @results))))
                 (dies! more-chunks 10)
                 (dies! more-chunks 11)
                 (is (= [given-up 7 3] [(last (told)) (opens) (told-warnings)])))
               (testing "good running between: it comes back by itself, time after time"
                 (refresh! 4)
                 (is (eventually? #(= 12 (count @results))))
                 (dotimes [i 4]
                   (dies! half-a-minute-of-chunks (+ 13 i))
                   (is (= usb (last (told)))))
                 (dies! more-chunks 17)
                 (is (= [usb 13] [(last (told)) (opens)]) "one short run after them is not two in a row"))))
           (devices/release! 1000)
           (devices/open!)
           (ltc/reset-decoder!)))))))

(deftest one-devices-failure-leaves-the-others-open-test
  (with-fake-server
    (fn [opened _]
      (with-redefs [midi/list-devices (constantly [(input-fixtures/midi-source "Pad")])]
        (events/write-state! update :config
                             #(-> %
                                  (assoc-in [:midi :devices] #{"Pad"})
                                  (update :osc assoc :enabled? true :port 9000)
                                  (assoc :timecode {:source :ltc :ltc '("USB" 0 1)})))
        (log-test/with-log
          (devices/submit! {:op :check} (constantly nil))
          (is (eventually? #(= {:midi #{"Pad"} :osc 9000} (devices/open-ports))))
          (is (= [9000] @opened))
          (is (eventually? #(= 1 (warnings-of #"Checking the ltc input failed")))))))))

(def ^:private walk-inputs {"USB Audio" 2 "Built-in" 1})

(defn- opens?
  [[device channel]]
  (< channel (get walk-inputs device 0)))

(defn- walk-check
  [{:keys [live? line shorts died] :as model} wanted]
  (if live?
    model
    (let [shorts (case died :short (inc shorts) :long 0 shorts)
          model (assoc model :died nil :shorts shorts)]
      (cond
        (not (and wanted (opens? wanted))) model
        (not= wanted line) {:live? true :line wanted :shorts 0 :died nil}
        :else (assoc model :live? (< shorts 2))))))

(defn- walk-request
  [{:keys [line]} wanted]
  (if (opens? wanted)
    {:live? true :line wanted :shorts 0 :died nil}
    {:live? false :line line :shorts 0 :died nil}))

(defn- walk-died
  [model how]
  (cond-> model (:live? model) (assoc :live? false :died how)))

(def ^:private walk-start {:live? false :line nil :shorts 0 :died nil})

(defn- line-walk-failure
  [steps]
  (fake-lines
   (fn [log unplug!]
     (with-redefs [devices/plug-check-ms 600000
                   ltc/on-chunk! (fn [& _])]
       (let [results (atom [])
             submitted-n (atom 0)
             submit! (fn [request] (when (devices/submit! request (submitted results)) (swap! submitted-n inc)))
             settled? #(eventually? (fn [] (= @submitted-n (count @results))))
             last-open (atom nil)
             check! (fn [i [device channel]]
                      (name-devices! {:timecode {:source (if device :ltc :mtc) :ltc {:device device :channel channel}}})
                      (devices/submit! {:op :check} (constantly nil))
                      (submit! {:op :ltc/list :request-id i}))
             dies! (fn [more-chunks]
                     (unplug! more-chunks)
                     (eventually? #(zero? (ltc-threads-alive))))
             step (fn [model [i [kind device channel]]]
                    (let [wanted (when device [device channel])
                          model (case kind
                                  :list (do (submit! {:op :ltc/list :request-id i}) model)
                                  :open (do (reset! last-open wanted)
                                            (submit! {:op :ltc/open :request-id i :device device :channel channel})
                                            (walk-request model wanted))
                                  :refresh (if-let [[device channel :as wanted] @last-open]
                                             (do (submit! {:op :ltc/open :request-id i :device device :channel channel})
                                                 (walk-request model wanted))
                                             model)
                                  :unplug (do (dies! 0) (walk-died model :short))
                                  :dies-short (do (dies! 300)
                                                  (check! i (:line model))
                                                  (walk-check (walk-died model :short) (:line model)))
                                  :dies-long (do (dies! half-a-minute-of-chunks)
                                                 (check! i (:line model))
                                                 (walk-check (walk-died model :long) (:line model)))
                                  :check (do (check! i wanted) (walk-check model wanted))
                                  :close (do (submit! {:op :ltc/close :request-id i}) walk-start)
                                  :release (do (devices/release! 1000)
                                               (reset! submitted-n (count @results))
                                               (devices/open!)
                                               walk-start))]
                      (settled?)
                      (let [{:keys [opened closed]} @log
                            open (- (count opened) (count closed))]
                        (cond
                          (not (<= 0 open 1)) (reduced {:step i :why "more than one line open"})
                          (not (eventually? #(= (if (:live? model) 1 0) (ltc-threads-alive))))
                          (reduced {:step i :why (str "expected " (if (:live? model) "a" "no") " live reader")})
                          :else model))))
             failure (reduce step walk-start (map-indexed vector steps))]
         (devices/release! 1000)
         (devices/open!)
         (let [{:keys [opened closed]} @log]
           (cond
             (:why failure) failure
             (not= (frequencies opened) (frequencies closed)) {:why "a line not closed once"}
             (not (eventually? #(zero? (ltc-threads-alive)))) {:why "a reader thread not joined"})))))
   :failing #{"Gone"}))

(deftest ltc-lifecycle-walk-test
  (doseq [seed (walk/seeds "LTC_LINE_FUZZ" (range 1 6))]
    (let [rng (java.util.SplittableRandom. (long seed))
          steps (vec (repeatedly 25 #(case (.nextInt rng 11)
                                       0 [:list]
                                       1 [:open (["USB Audio" "Built-in" "Gone"] (.nextInt rng 3)) (.nextInt rng 2)]
                                       2 [:open "USB Audio" 0]
                                       3 [:unplug]
                                       4 [:refresh]
                                       5 [:close]
                                       6 [:release]
                                       (7 8) [:dies-short]
                                       9 [:dies-long]
                                       10 [:check (["USB Audio" "Built-in" "Gone" nil] (.nextInt rng 4)) (.nextInt rng 2)])))
          failure (line-walk-failure steps)]
      (is (nil? failure)
          (when failure
            (let [{shrunk :steps f :failure} (walk/shrink steps line-walk-failure)]
              (str "LTC_LINE_FUZZ_SEED=" seed ": " (:why f) " " (pr-str shrunk))))))))
