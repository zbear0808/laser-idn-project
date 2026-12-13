(ns laser-show.views.components.safety-editor-test
  "A safety zone drag's step is decided against the zone stored, not the
   canvas's last preview (which the canvas shows, and passes on, while it
   drags)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.safety-editor :as se]))

(def ^:private stored {:limit [-0.5 -0.5 0.5 0.5] :blocked []})

(defn- step [zone at]
  (#'se/drag-step zone {:grabbed [:limit #{:x1}] :start [0.5 0.0] :from stored :rows 0} :p1 true at))

(deftest a-drag-step-is-judged-against-the-stored-zone-test
  (let [out (step stored [0.8 0.0])]
    (is (true? (get-in out [:drag-updates :widening?])) "out past the stored limit: widening")
    (is (nil? (:dispatch out)) "so nothing is sent until the release asks")
    (is (= [-0.5 -0.5 0.8 0.5] (:limit (:preview-value out)))))
  (testing "back a little, still wider than the zone stored"
    (let [out (step stored [0.7 0.0])]
      (is (true? (get-in out [:drag-updates :widening?])))
      (is (nil? (:dispatch out)))))
  (testing "inside it again: sent as it moves"
    (let [out (step stored [0.4 0.0])]
      (is (false? (get-in out [:drag-updates :widening?])))
      (is (= :projectors/drag-safety (get-in out [:dispatch :event/type]))))))
