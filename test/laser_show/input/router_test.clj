(ns laser-show.input.router-test
  "Unit tests for the event router."
  (:require [clojure.test :refer [deftest testing is use-fixtures]]
            [clojure.tools.logging :as log]
            [laser-show.input.events :as input-events]
            [laser-show.input.router :as router]))

(defn reset-router-fixture
  "Resets router state before each test."
  [f]
  (router/clear-handlers!)
  (f)
  (router/clear-handlers!))

(use-fixtures :each reset-router-fixture)

(deftest unregistered-handler-hears-nothing-test
  (let [received (atom [])]
    (router/register-global-handler! :test #(swap! received conj %))
    (router/unregister-handler! :test)
    (router/dispatch! (input-events/note-on :midi 0 60 1.0))
    (is (empty? @received))))

(deftest dispatch-global-handler-test
  (testing "Global handler receives all events"
    (let [received (atom [])]
      (router/register-global-handler! :global #(swap! received conj %))
      (router/dispatch! (input-events/note-on :midi 0 60 1.0))
      (router/dispatch! (input-events/control-change :osc 0 1 0.5))
      (router/dispatch! (input-events/trigger :keyboard :play :pressed))
      (is (= 3 (count @received))))))

(deftest dispatch-multiple-handlers-test
  (testing "Multiple handlers can receive same event"
    (let [count1 (atom 0)
          count2 (atom 0)]
      (router/register-global-handler! :handler1 (fn [_] (swap! count1 inc)))
      (router/register-global-handler! :handler2 (fn [_] (swap! count2 inc)))
      (router/dispatch! (input-events/note-on :midi 0 60 1.0))
      (is (= 1 @count1))
      (is (= 1 @count2)))))

(deftest handler-error-test
  (testing "Handler errors don't stop dispatch to other handlers"
    (let [received (atom nil)]
      (router/register-global-handler! :error-handler (fn [_] (throw (Exception. "Test error"))))
      (router/register-global-handler! :good-handler #(reset! received %))
      (router/dispatch! (input-events/note-on :midi 0 60 1.0))
      (is (some? @received)))))

(deftest a-failing-handler-is-logged-by-name-and-not-on-every-event-test
  (let [logged (atom [])
        failure (Exception. "stuck")]
    (router/register-global-handler! ::fader-handler (fn [_] (throw failure)))
    (router/register-global-handler! ::other-handler (fn [_] (throw failure)))
    (with-redefs-fn {#'log/log* (fn [_ level throwable message] (swap! logged conj [level throwable message]))}
      #(dotimes [_ 100] (router/dispatch! (input-events/control-change :midi 0 1 0.5))))
    (is (= #{[:error failure (str "Input handler " ::fader-handler " failed")]
             [:error failure (str "Input handler " ::other-handler " failed")]}
           (set @logged)))
    (is (= 2 (count @logged)) "a moving fader logs each once in the interval")))
