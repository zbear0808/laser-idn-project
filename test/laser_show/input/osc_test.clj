(ns laser-show.input.osc-test
  (:require [clojure.test :refer [deftest testing is use-fixtures]]
            [laser-show.events.handlers.input-mapper :as input-mapper]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]))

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
