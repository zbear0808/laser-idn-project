(ns laser-show.routing.zone-effects-test
  "The zone routing debug logging. Since zones plan Z4 no routing reads a
   selector: where each item goes is routing.targets'
   (routing/targets_test.clj), and an old show's selectors become targets on
   load (state/migration_test.clj)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-effects :as ze]))

(deftest log-once-is-lazy-test
  (testing "log-once does not evaluate key or message when debug is off"
    (ze/disable-routing-debug!)
    (let [evaluated (atom 0)]
      (ze/log-once (do (swap! evaluated inc) :k)
                   (do (swap! evaluated inc) "msg"))
      (is (zero? @evaluated))))

  (testing "log-once builds the message once per key when debug is on"
    (ze/reset-zone-debug!)
    (ze/enable-routing-debug!)
    (try
      (let [evaluated (atom 0)]
        (dotimes [_ 3]
          (ze/log-once ::lazy-test (do (swap! evaluated inc) "msg")))
        (is (= 1 @evaluated)))
      (finally
        (ze/disable-routing-debug!)
        (ze/reset-zone-debug!)))))
