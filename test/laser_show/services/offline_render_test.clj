(ns laser-show.services.offline-render-test
  "A cue played alone, away from the clock (services.offline-render): the
   ticks the contact sheet draws are its, and the faders it renders with
   are the ones it is given, not the input store's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.backend.multi-engine :as me]
            [laser-show.input.store :as store]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.test-support.contact-sheet :as contact-sheet]
            [laser-show.test-support.rig-shows :as rig-shows]))

(defn- sent [state ticks]
  (update-vals ticks (fn [tick] (into {} (map (fn [pid] [pid (me/projector-frame pid tick)])) (keys (:projectors state))))))

(deftest matches-the-contact-sheet-test
  (let [state (rig-shows/open-show "item-zones")
        beats [0.0 0.5 1.5]
        ticks (offline-render/cue-ticks state [0 0] beats (offline-render/input-values state))]
    (is (= (map double beats) (keys ticks)))
    (is (= (sent state (contact-sheet/cue-ticks state [0 0] beats)) (sent state ticks))
        "every laser is sent the same frame at each beat")
    (is (some seq (mapcat vals (vals (sent state ticks)))) "and some laser draws")))

(deftest input-values-are-the-callers-test
  (let [state (rig-shows/open-show "item-zones")
        given {[:macro :slider-1] 0.25}]
    (with-redefs [store/get-all-continuous-values (constantly {[:midi 0 7] 1.0})]
      (let [ticks (offline-render/cue-ticks state [0 0] [0.0 1.0] given)]
        (is (every? #(= given (get-in % [:projector-ctx :input-values])) (vals ticks))
            "each tick renders with the values given, not the store's")))
    (testing "input-values reads the store once, each fader through the macro map"
      (with-redefs [store/get-all-continuous-values (constantly {[:midi 0 7] 0.5})]
        (is (= 0.5 (get (offline-render/input-values (assoc-in state [:config :input :macro-map] {[:midi 0 7] :slider-1}))
                        [:macro :slider-1])))))))

(deftest says-what-is-missing-test
  (let [state (rig-shows/open-show "item-zones")]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No cue at" (offline-render/cue-ticks state [9 9] [0.0] {})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"beats" (offline-render/cue-ticks state [0 0] [] {})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"beats" (offline-render/cue-ticks state [0 0] [-1.0] {})))))
