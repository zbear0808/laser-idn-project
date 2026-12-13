(ns laser-show.events.effects.async-test
  "events.effects.async/submit!: what each task dispatches and logs, on the
   pool and through the FX hand-off."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.events.effects.async :as async])
  (:import [java.util.concurrent ExecutionException Future TimeUnit]))

(def ^:dynamic *async-probe* :unbound)

(defn- pool-task
  [overrides]
  (merge {:task ::probe :on :pool :work (constantly 7) :done #(hash-map :event/type ::done :v %)
          :failed #(hash-map :event/type ::failed :error (ex-message %)) :level :warn :message "The probe failed"}
         overrides))

(defn- submitted
  [task]
  (let [sent (atom [])
        ^Future f (async/submit! #(swap! sent conj %) task)]
    {:value (try (.get f 2 TimeUnit/SECONDS) (catch ExecutionException e [:thrown (ex-cause e)]))
     :sent @sent}))

(deftest done-s-event-is-dispatched-test
  (is (= {:value {:event/type ::done :v 7} :sent [{:event/type ::done :v 7}]} (submitted (pool-task {}))))
  (testing "a nil event, or no :done, dispatches nothing"
    (is (= {:value nil :sent []} (submitted (pool-task {:done (constantly nil)}))))
    (is (= {:value nil :sent []} (submitted (pool-task {:done nil}))))))

(deftest a-throw-in-work-dispatches-failed-s-event-test
  (log-test/with-log
    (let [boom (StackOverflowError. "too deep")]
      (is (= {:value {:event/type ::failed :error "too deep"} :sent [{:event/type ::failed :error "too deep"}]}
             (submitted (pool-task {:work #(throw boom)}))))
      (is (log-test/logged? 'laser-show.events.effects.async :warn [StackOverflowError #"too deep"] #"The probe failed")
          "at the task's level, with its message and the throwable")
      (is (= {:value nil :sent []} (submitted (pool-task {:work #(throw boom) :failed nil})))
          "no :failed: only the log line"))))

(deftest a-dispatch-that-throws-is-logged-and-kept-in-the-future-test
  (log-test/with-log
    (let [boom (IllegalStateException. "no dispatcher")
          ^Future f (async/submit! (fn [_] (throw boom)) (pool-task {}))]
      (is (= [:thrown boom] (try (.get f 2 TimeUnit/SECONDS) (catch ExecutionException e [:thrown (ex-cause e)]))))
      (is (log-test/logged? 'laser-show.events.effects.async :error [IllegalStateException #"no dispatcher"]
                            #"Effect :laser-show.events.effects.async-test/probe couldn't dispatch :laser-show.events.effects.async-test/done"))))
  (testing "and so is a :done that throws"
    (log-test/with-log
      (let [boom (ex-info "bad result" {})]
        (is (= {:value [:thrown boom] :sent []} (submitted (pool-task {:done (fn [_] (throw boom))}))))
        (is (log-test/logged? 'laser-show.events.effects.async :error [clojure.lang.ExceptionInfo #"bad result"]
                              #"probe couldn't make its event"))))))

(deftest pool-threads-are-named-daemons-with-the-callers-bindings-test
  (let [{:keys [value]} (binding [*async-probe* :the-callers]
                          (submitted (pool-task {:work #(let [t (Thread/currentThread)]
                                                          [(.getName t) (.isDaemon t) *async-probe*])
                                                 :done #(hash-map :event/type ::done :v %)})))]
    (is (= ["laser-show-effects" true :the-callers] (:v value)))))

(deftest a-refused-fx-hand-off-goes-to-failed-test
  (log-test/with-log
    (let [sent (atom [])
          refused (IllegalStateException. "Toolkit not initialized")
          ran (atom false)]
      (with-redefs [async/hand-off! (fn [_] (throw refused))]
        (is (nil? (async/submit! #(swap! sent conj %)
                                 (pool-task {:on :fx :work #(reset! ran true)})))))
      (is (= [{:event/type ::failed :error "Toolkit not initialized"}] @sent) "at once, on the calling thread")
      (is (false? @ran))
      (is (log-test/logged? 'laser-show.events.effects.async :warn [IllegalStateException #"Toolkit"] #"The probe failed"))))
  (testing "taken: the work runs on what hand-off! is given, then its event is dispatched"
    (let [sent (atom [])
          handed (atom nil)]
      (with-redefs [async/hand-off! #(reset! handed %)]
        (is (nil? (async/submit! #(swap! sent conj %) (pool-task {:on :fx}))))
        (is (= [] @sent) "not before the FX thread runs it")
        (@handed)
        (is (= [{:event/type ::done :v 7}] @sent)))))
  (testing "a refused hand-off and a throwing dispatch: logged, nothing thrown to the effect"
    (log-test/with-log
      (with-redefs [async/hand-off! (fn [_] (throw (IllegalStateException. "no toolkit")))]
        (is (nil? (async/submit! (fn [_] (throw (AssertionError. "gone"))) (pool-task {:on :fx}))))
        (is (log-test/logged? 'laser-show.events.effects.async :error [AssertionError #"gone"] #"couldn't dispatch"))))))
