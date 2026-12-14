(ns laser-show.events.safety-guard-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.safety :as safety]
            [laser-show.events.safety-guard :as guard]))

(def ^:private guard-lane-zone
  (safety/normalize {:limit [-0.9 -0.9 0.9 0.9]}))

(deftest a-coordinate-reads-the-same-for-bad-values-test
  (let [coordinate? #'guard/coordinate-value?
        drag (fn [v] (guard/zone-with-coordinates guard-lane-zone [:limit] {2 v}))
        typed (fn [v] (guard/zone-edit-proposal {:projectors {:p {:safety guard-lane-zone}}}
                                                {:event/type :projectors/set-safety-coordinate
                                                 :projector-id :p :path [:limit 2] :value v}))]
    (testing "a number that isn't finite, text or nil is no coordinate, and moves nothing"
      (doseq [v [##NaN ##Inf ##-Inf "0.5" nil :x]]
        (is (false? (coordinate? v)) (pr-str v))
        (is (nil? (drag v)) (pr-str v))
        (is (nil? (typed v)) (pr-str v))))
    (testing "a number past -1..1 is no coordinate"
      (doseq [v [1.0000001 -1.0000001 2 -3/2 1e300]]
        (is (false? (coordinate? v)) (pr-str v))))
    (testing "a finite number in -1..1, of any type, is one, set as a double"
      (doseq [v [0.5 1 -1 1/2 0 -0.0]]
        (is (true? (coordinate? v)) (pr-str v)))
      (is (= [-0.9 -0.9 0.5 0.9] (:limit (drag 0.5))))
      (is (= [-0.9 -0.9 1.0 0.9] (:limit (drag 1))))
      (is (= [-0.9 -0.9 0.5 0.9] (:limit (drag 1/2))))
      (is (= [-0.9 -0.9 0.5 0.9] (:limit (:after (typed 1/2)))))
      (is (= [-0.9 -0.9 1.0 0.9] (:limit (:after (typed 1))))))))

(deftest ask-marks-a-safety-question-test
  (let [asked (guard/ask {} {:message "Fake 1 is on." :event {:event/type :projectors/identify :projector-id :p}})]
    (is (true? (get-in asked [:ui :dialogs :confirm :safety?])))
    (is (= "Allow" (get-in asked [:ui :dialogs :confirm :confirm-label]))))
  (let [reviewed (guard/ask-review {:projectors {:p {:safety guard-lane-zone}}}
                                   {:message "Grows." :intent {:event/type :projectors/reset-safety :projector-id :p}})]
    (is (true? (get-in reviewed [:ui :dialogs :confirm :safety?])) "ask-review asks through ask")))
