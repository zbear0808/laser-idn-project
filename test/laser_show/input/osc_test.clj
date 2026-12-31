(ns laser-show.input.osc-test
  (:require [clojure.test :refer [deftest testing is use-fixtures]]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.learn :as learn]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [overtone.osc.peer :as peer])
  (:import [java.net BindException DatagramSocket]
           [java.nio.channels DatagramChannel]))

(use-fixtures :each
  (fn [t]
    (router/clear-handlers!)
    (store/clear-continuous-values!)
    (try (t)
         (finally
           (router/clear-handlers!)
           (input-mapper/set-dispatch-fn! nil)
           (store/clear-continuous-values!)))))

(deftest fixture-shape-test
  (let [msg (input-fixtures/osc-msg "/1/push1" (float 1.0))]
    (is (= "/1/push1" (:path msg)))
    (is (= "f" (:type-tag msg)))
    (is (instance? Float (first (:args msg))))))

(deftest unmapped-float-button-test
  (testing "TouchOSC-style 1.0 / 0.0 floats become press / release triggers"
    (let [[press] (osc/osc-msg->events (input-fixtures/osc-msg "/1/push1" (float 1.0)) {})
          [release] (osc/osc-msg->events (input-fixtures/osc-msg "/1/push1" (float 0.0)) {})]
      (is (= :trigger (:type press)))
      (is (= "/1/push1" (:id press)))
      (is (= :pressed (:state press)))
      (is (= :trigger-release (:type release)))
      (is (= "/1/push1" (:id release))))))

(deftest unmapped-int-and-address-only-test
  (is (= [:trigger] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/btn" (int 1)) {}))))
  (is (= [:trigger-release] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/btn" (int 0)) {}))))
  (is (= [:trigger :trigger-release] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/go") {})))))

(deftest a-message-without-arguments-is-a-tap-test
  (testing "an unmapped address (QLab's default, and Companion's action without arguments): a press, then its release at the same time"
    (let [[press release :as evts] (osc/osc-msg->events (input-fixtures/osc-msg "/go") {})]
      (is (= [[:trigger "/go" :pressed] [:trigger-release "/go" :released]] (mapv (juxt :type :id :state) evts)))
      (is (= (:timestamp press) (:timestamp release)))
      (is (= 1.0 (:value press)))
      (is (not (contains? release :value)) "the release has no value to give")))
  (testing "a mapped trigger and a mapped note: the same"
    (let [[press release] (osc/osc-msg->events (input-fixtures/osc-msg "/play") osc/default-mappings)]
      (is (= [[:trigger :play :pressed] [:trigger-release :play :released]] (mapv (juxt :type :id :state) [press release])))
      (is (= (:timestamp press) (:timestamp release))))
    (let [[on off] (osc/osc-msg->events (input-fixtures/osc-msg "/grid/1/1") osc/default-mappings)]
      (is (= [[:note-on 0] [:note-off 0]] (mapv (juxt :type :note) [on off])))
      (is (= (:timestamp on) (:timestamp off)))))
  (testing "a mapped fader without arguments is one control change, as before"
    (is (= [:control-change] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/fader1") osc/default-mappings)))))
  (testing "with an argument, one event, as before"
    (is (= [:trigger] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/go" (float 1.0)) {}))))
    (is (= [:trigger-release] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/go" (float 0.0)) {})))))
  (testing "through the router and the mapper: the press, then the release; the store keeps the press's value"
    (let [dispatched (atom [])]
      (input-mapper/set-dispatch-fn! #(swap! dispatched conj %))
      (input-mapper/start-mapper!)
      (run! router/dispatch! (osc/osc-msg->events (input-fixtures/osc-msg "/go") {}))
      (is (= [[:trigger/input :trigger] [:trigger/input :trigger-release]]
             (mapv (juxt :event/type (comp :type :input-event)) @dispatched)))
      (is (= 1.0 (store/get-continuous-value [:osc "/go"] nil))))))

(deftest unmapped-faders-do-not-collide-test
  (testing "unmapped faders are stored by address, not under a shared CC 0"
    (input-mapper/set-dispatch-fn! (fn [_]))
    (input-mapper/start-mapper!)
    (doseq [e (concat (osc/osc-msg->events (input-fixtures/osc-msg "/fader/a" (float 0.25)) {})
                      (osc/osc-msg->events (input-fixtures/osc-msg "/fader/b" (float 0.75)) {}))]
      (router/dispatch! e))
    (is (= 0.25 (store/get-continuous-value [:osc "/fader/a"] nil)))
    (is (= 0.75 (store/get-continuous-value [:osc "/fader/b"] nil)))
    (is (nil? (store/get-continuous-value [:osc 0 0] nil)))))

(deftest unmapped-press-reaches-trigger-pipeline-test
  (let [dispatched (atom [])]
    (input-mapper/set-dispatch-fn! #(swap! dispatched conj %))
    (input-mapper/start-mapper!)
    (doseq [e (osc/osc-msg->events (input-fixtures/osc-msg "/1/push1" (float 1.0)) {})]
      (router/dispatch! e))
    (is (= [:trigger/input] (mapv :event/type @dispatched)))
    (is (= {:source :osc :id "/1/push1"}
           (select-keys (:input-event (first @dispatched)) [:source :id])))))

(deftest mapped-fader-test
  (let [evts (osc/osc-msg->events (input-fixtures/osc-msg "/fader1" (float 0.5)) osc/default-mappings)]
    (is (= [:control-change] (mapv :type evts)))
    (is (= 1 (:control (first evts))))
    (is (= 0.5 (:value (first evts))))))

(deftest a-message-with-a-number-that-is-not-finite-is-dropped-test
  (let [events-of (fn [path & args]
                    (osc/osc-msg->events (apply input-fixtures/osc-msg path args) osc/default-mappings))]
    (doseq [bad [Float/NaN Float/POSITIVE_INFINITY Float/NEGATIVE_INFINITY]]
      (is (instance? Float (first (:args (input-fixtures/osc-msg "/fader1" bad)))))
      (is (= [] (events-of "/fader1" bad)) (str "mapped " bad))
      (is (= [] (events-of "/push/x" bad)) (str "unmapped " bad))
      (is (= [] (events-of "/xy/1" (float 0.5) bad)) (str "an XY pad's y " bad)))
    (is (= [0.5] (mapv :value (events-of "/fader1" (float 0.5)))) "a finite float still reads")))

(defn- heard
  [msgs mappings]
  (let [sent (atom [])
        handler (osc/create-osc-handler #(swap! sent conj %) (constantly {:enabled? true :address-mappings mappings}))]
    (run! (fn [[path & args]] (handler (apply input-fixtures/osc-msg path args))) msgs)
    @sent))

(defn- presses-and-releases
  [events]
  (filterv #{:trigger :trigger-release} (map :type events)))

(deftest a-fader-presses-on-a-rise-from-0-and-a-button-on-every-1-test
  (doseq [[what values expected]
          [["a button that never sends 0" [1.0 1.0] [:trigger :trigger]]
           ["a button" [1.0 0.0 1.0] [:trigger :trigger-release :trigger]]
           ["a fader resting at the top" [0.3 0.7 1.0 1.0 0.0] [:trigger :trigger-release]]
           ["a fader first heard at the top" [1.0 0.6 1.0] [:trigger]]
           ["a fader back from 0, straight to the top" [0.3 0.0 1.0 1.0] [:trigger :trigger-release :trigger]]]]
    (is (= expected (presses-and-releases (heard (map #(vector "/x" (float %)) values) {}))) what))
  (is (= [:trigger :trigger] (presses-and-releases (heard [["/x" (int 1)] ["/x" (int 1)]] {}))) "Companion's /x 1")
  (testing "the press after a learn took the first"
    (let [presses (filter input-events/trigger? (heard [["/x" (int 1)] ["/x" (int 1)]] {}))]
      (is (= [true true] (mapv #(learn/takes? {:capture :press} %) presses))))))

(defn- learned
  [msgs]
  (mapv #(learn/takes? {:capture :press} %)
        (filter #(or (input-events/trigger? %) (input-events/note-on? %)) (heard msgs osc/default-mappings))))

(deftest an-address-presses-only-on-a-rise-from-0-test
  (testing "a fader's moves above 0 are one press; back at 0 it lets go, and the next rise presses again"
    (is (= [:trigger :trigger-release :trigger]
           (presses-and-releases (heard (map #(vector "/1/fader5" (float %)) [0.3 0.4 0.5 1.0 1.0 0.6 0.0 0.2 0.3]) {})))))
  (testing "each address has its own level"
    (is (= [:trigger :trigger :trigger-release]
           (presses-and-releases (heard [["/a" (float 0.3)] ["/b" (float 0.3)] ["/a" (float 0.5)] ["/b" (float 0.0)]] {})))))
  (testing "a message without arguments is a tap each time, and leaves the address at 0"
    (is (= [:trigger :trigger-release :trigger :trigger-release :trigger]
           (presses-and-releases (heard [["/go"] ["/go"] ["/go" (float 1.0)]] {})))))
  (testing "a number that isn't finite doesn't change the level"
    (is (= [:trigger] (presses-and-releases (heard [["/a" (float 0.3)] ["/a" Float/NaN] ["/a" (float 0.4)]] {})))))
  (testing "a new server's handler remembers nothing"
    (is (= [[:trigger] [:trigger]] (repeatedly 2 #(presses-and-releases (heard [["/a" (float 1.0)]] {})))))))

(deftest a-fader-between-presses-still-writes-its-value-test
  (input-mapper/set-dispatch-fn! (fn [_]))
  (input-mapper/start-mapper!)
  (let [values (mapv (fn [event]
                       (router/dispatch! event)
                       (store/get-continuous-value [:osc "/1/fader5"] nil))
                     (heard (map #(vector "/1/fader5" (float %)) [0.25 0.5 0.75 0.0]) {}))]
    (is (= [0.25 0.5 0.75 0.0] values))
    (is (= #{[:osc "/1/fader5"]} (set (keys (store/get-all-continuous-values)))) "under its address only")))

(deftest integers-0-and-1-are-off-and-on-test
  (let [value-of (fn [path arg] (mapv :value (osc/osc-msg->events (input-fixtures/osc-msg path arg) osc/default-mappings)))]
    (doseq [[arg expected] [[(int 0) 0.0] [(int 1) 1.0] [(int 127) 1.0] [(int 64) (/ 64 127.0)] [(float 0.37) (double (float 0.37))]]
            path ["/x" "/fader1"]]
      (is (= [expected] (value-of path arg)) (str path " " (pr-str arg)))))
  (testing "so a button that sends integers can be learned, and a fader can't"
    (doseq [path ["/x" "/grid/1/1" "/play"]]
      (is (= [[true] [false] [false] [false]]
             (mapv #(learned (map (fn [v] [path v]) %)) [[(int 1)] [(int 64)] [(float 0.37)] [(float 35)]]))
          path)
      (is (= [false false] (learned [[path (float 0.5)] [path (float 0.0)] [path (float 1.0)]]))
          (str path ": a known fader, straight from 0 to the top")))))

(deftest a-wide-fader-is-a-fader-test
  (doseq [[what values] [["0 to 100, floats" (map float [0 35 36 37 38])]
                         ["0 to 127, integers" (map int [0 35 36 127 126])]
                         ["wider, integers" (map int [0 200 199 198 130])]
                         ["wider, floats" (map float [0 1000 999.5 1001])]]]
    (is (= [:trigger] (filterv #{:trigger} (presses-and-releases (heard (map #(vector "/f" %) values) {})))) what)))

(defn- near?
  [expected got]
  (and (= (count expected) (count got))
       (every? #(< (Math/abs (double %)) 1e-9) (map - expected got))))

(deftest an-integer-faders-1-is-one-step-of-its-range-test
  (let [levels (fn [path values] (mapv #(* 127.0 (:value %)) (heard (map #(vector path (int %)) values) osc/default-mappings)))]
    (doseq [path ["/x" "/fader1"]]
      (is (near? [3.0 2.0 1.0 0.0] (levels path [3 2 1 0])) (str path ": a fade to 0 falls steadily"))
      (is (near? [3.0 0.0 1.0 2.0] (levels path [3 0 1 2])) (str path ": and rises again from 0"))
      (is (near? [127.0 0.0 127.0] (levels path [1 0 1])) (str path ": only ever 0 and 1: off and on"))))
  (testing "an XY pad's axes share its range"
    (is (near? [64.0 1.0] (mapv #(* 127.0 (:value %)) (heard [["/xy/1" (int 64) (int 1)]] osc/default-mappings))))))

(deftest a-mapping-removed-mid-fader-presses-nothing-test
  (let [sent (atom [])
        mappings (atom {"/f" {:type :control-change :control 1}})
        handler (osc/create-osc-handler #(swap! sent conj %) (fn [] {:enabled? true :address-mappings @mappings}))
        send! #(handler (input-fixtures/osc-msg "/f" (float %)))]
    (send! 0.5)
    (reset! mappings {})
    (run! send! [0.6 0.7])
    (is (= [:control-change :control-change :control-change] (mapv :type @sent)))
    (run! send! [0.0 0.2])
    (is (= [:trigger-release :trigger] (mapv :type (drop 3 @sent))))))

(deftest text-and-blobs-are-no-value-test
  (doseq [arg ["off" "on" (byte-array [1 2])]
          path ["/x" "/play" "/grid/1/1" "/fader1"]]
    (is (= [] (osc/osc-msg->events (input-fixtures/osc-msg path arg) osc/default-mappings)) (str path " " (pr-str arg))))
  (is (= [:trigger] (mapv :type (osc/osc-msg->events (input-fixtures/osc-msg "/x" (float 1.0) "label") {}))) "after a number, text is ignored")
  (is (= [20] (mapv :control (osc/osc-msg->events (input-fixtures/osc-msg "/xy/1" (float 0.5) "label") osc/default-mappings)))
      "an XY pad's y that is text moves only x"))

(defn- threads-now [] (set (keys (Thread/getAllStackTraces))))

(defn- listening?
  [^Thread thread]
  (some #(re-find #"listen_loop" (.getClassName ^StackTraceElement %)) (.getStackTrace thread)))

(deftest a-try-at-a-busy-port-leaves-nothing-behind-test
  (with-open [holder (DatagramSocket. 0)]
    (let [port (.getLocalPort holder)
          before (threads-now)
          started #(remove before (threads-now))
          fails? #(is (thrown? BindException (osc/open-server! port identity)))]
      (testing "a port another program holds: no thread is started"
        (dotimes [_ 30] (fails?))
        (is (empty? (started))))
      (testing "taken between the check and the bind: the listening thread is over when the try is, and the socket closed"
        (let [peers (atom [])
              make peer/peer]
          (with-redefs-fn {#'osc/check-free! (fn [_])
                           #'peer/peer (fn [& args] (let [p (apply make args)] (swap! peers conj p) p))}
            #(dotimes [_ 5] (fails?)))
          (is (= 5 (count @peers)))
          (is (not-any? #(.isOpen ^DatagramChannel (:chan %)) @peers))
          (is (not-any? #(.isAlive ^Thread (:listen-thread %)) @peers))
          (is (not-any? listening? (started)))
          (is (not-any? #(deref (:running? %)) @peers) "the sending thread ends at its next poll, within 10 s")))
      (testing "the port free again: it opens"
        (.close holder)
        (let [server (osc/open-server! port identity)]
          (is (= port (.getLocalPort (.socket ^DatagramChannel (:chan server)))))
          (osc/close-server! server))))))
