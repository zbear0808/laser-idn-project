(ns laser-show.test-support.pipeline-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]))

(defn- traced
  [state {:keys [event/type time clock]}]
  (update-in state [:ui ::trace] (fnil conj []) (cond-> [type time] clock (conj clock))))

(defn- trace [state] (get-in state [:ui ::trace]))

(defn- with-timing-events
  [handlers f]
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [{:keys [event/type] :as event}]
                                  (if-let [h (get handlers type)]
                                    (h event)
                                    (handle event)))]
      (f))))

(deftest run-event-runs-follow-ups-as-the-agent-does-test
  (with-timing-events
    {:timing/a (fn [{:keys [state] :as e}]
                 {:state (traced state e)
                  :dispatch {:event/type :timing/b}
                  :dispatch-n [{:event/type :timing/c :time 7} {:event/type :timing/d}]})
     :timing/b (fn [{:keys [state] :as e}] {:state (traced state e) :dispatch-n [{:event/type :timing/e}]})
     :timing/c (fn [{:keys [state] :as e}] {:state (traced state e)})
     :timing/d (fn [{:keys [state] :as e}] {:state (traced state e)})
     :timing/e (fn [{:keys [state] :as e}] {:state (traced state e)})
     :timing/written (fn [{:keys [state] :as e}] {:state (traced state e) :rig/write {:path "/no/such/rig.edn" :doc {}}})
     :timing/nil-follow-up (fn [_] {:dispatch-n [{:event/type :timing/e} nil]})
     :timing/empty (fn [_] {})
     :timing/nothing (fn [_] nil)}
    (fn []
      (let [s (domains/build-initial-state)]
        (testing ":dispatch, then :dispatch-n in order, each on what the one before left, all at :time 1000, a follow-up's own :time overwritten"
          (is (= [[:timing/a 1000] [:timing/b 1000] [:timing/e 1000] [:timing/c 1000] [:timing/d 1000]]
                 (trace (pipeline/run-event s {:event/type :timing/a})))))
        (testing "at the :time opts give, or the event's own"
          (is (= [[:timing/a 5] [:timing/b 5] [:timing/e 5] [:timing/c 5] [:timing/d 5]]
                 (trace (pipeline/run-event s {:event/type :timing/a} {:time 5}))))
          (is (= [[:timing/a 9] [:timing/b 9] [:timing/e 9] [:timing/c 9] [:timing/d 9]]
                 (trace (pipeline/run-event s {:event/type :timing/a :time 9})))))
        (testing "a nil follow-up throws, as the app fails on one"
          (is (thrown-with-msg? clojure.lang.ExceptionInfo #"dispatched nil"
                                (pipeline/run-event s {:event/type :timing/nil-follow-up}))))
        (testing "a registered effect is allowed, and its state kept"
          (is (= [[:timing/written 1000]] (trace (pipeline/run-event s {:event/type :timing/written})))))
        (testing "nil or {}: the state as it was"
          (is (identical? s (pipeline/run-event s {:event/type :timing/empty})))
          (is (identical? s (pipeline/run-event s {:event/type :timing/nothing}))))
        (testing "event-effects: one turn, nothing followed"
          (let [effects (pipeline/event-effects s {:event/type :timing/a})]
            (is (= [[:timing/a 1000]] (trace (:state effects))))
            (is (= {:event/type :timing/b} (:dispatch effects)))))))))

(deftest run-event-answers-a-show-clock-read-with-its-clock-test
  (with-timing-events
    {:timing/read (fn [{:keys [state] :as e}]
                    {:state (traced state e) :show-clock/read {:capture? true :on-read {:event/type :timing/got}}})
     :timing/got (fn [{:keys [state] :as e}] {:state (traced state e)})}
    (fn []
      (let [s (domains/build-initial-state)
            requests (atom [])
            clock (fn [request] (swap! requests conj request) {:beats 4.0 :running? true :now-ms 2000})]
        (is (= [[:timing/read 1000] [:timing/got 1000 {:beats 4.0 :running? true :now-ms 2000}]]
               (trace (pipeline/run-event s {:event/type :timing/read} {:clock clock}))))
        (is (= [{:capture? true :on-read {:event/type :timing/got}}] @requests) "the clock sees the read")
        (is (= [[:timing/read 1000]] (trace (pipeline/run-event s {:event/type :timing/read})))
            "no clock: the read isn't followed")
        (is (= [[:timing/read 1000]] (trace (pipeline/run-event s {:event/type :timing/read} {:clock (constantly nil)})))
            "a clock that answers nil leaves it unanswered")))))

(deftest run-event-refuses-an-unregistered-effect-test
  (with-timing-events
    {:timing/odd (fn [{:keys [state]}] {:state state :no/such 1})
     :timing/then-odd (fn [{:keys [state]}] {:state state :dispatch-n [{:event/type :timing/odd}]})}
    (fn []
      (let [s (domains/build-initial-state)]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #":timing/odd returned :no/such"
                              (pipeline/run-event s {:event/type :timing/odd})))
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #":timing/odd returned :no/such"
                              (pipeline/run-event s {:event/type :timing/then-odd}))
            "in a follow-up too")
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #":timing/odd returned :no/such"
                              (pipeline/event-effects s {:event/type :timing/odd})))))))

(deftest undo-depth-and-labels-read-the-undo-stack-test
  (let [s0 (tg/with-cue (domains/build-initial-state) [0 0] {:items []})
        s1 (pipeline/run-event s0 {:event/type :cue-chain/set-name :cue-key (tg/ck 0 0) :name "One"})
        s2 (pipeline/run-event s1 {:event/type :grid/clear-cell :col 0 :row 0})]
    (is (= [0 1 2] (mapv pipeline/undo-depth [s0 s1 s2])))
    (is (= [] (pipeline/undo-labels s0)))
    (is (= ["Rename Cue" "Clear Cell"] (pipeline/undo-labels s2)) "oldest first")
    (is (= ["Rename Cue"] (pipeline/undo-labels (pipeline/run-event s2 {:event/type :edit/undo}))) "an undo takes the newest")))
