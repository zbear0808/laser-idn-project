(ns laser-show.views.components.visual-editors.timeline.param-readout-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.model :as model]
            [laser-show.views.components.visual-editors.timeline.param-readout :as readout]))

(def ^:private spec {:key :amount :type :float :min 0.0 :max 2.0 :label "Amount"})

(def ^:private looping
  (model/normalize-timeline-cue
   {:editor-type :timeline :timeline/length 16.0
    :loop {:enabled? true :start 8.0 :duration 8.0}
    :tracks [{:id :t1 :type :track :effects [{:id :e8 :effect-id :saturation :enabled? true :params {:amount 1.0}}]}
             {:id :tc :type :track :curve-of {:effect :e8 :key :amount}}]
    :items [{:id :a3 :type :automation :param {:effect :e8 :key :amount} :points [[0.0 0.0] [16.0 1.0]]
             :track-id :tc :timeline/start 0.0 :timeline/duration 16.0}]}))

(deftest readout-wraps-into-the-loop-as-the-frames-do-test
  (let [r {:cue looping :playing (model/playing-items looping {}) :play-key [:show :s]}
        at (fn [beats cursor] (readout/text-at r {:positions {[:show :s] beats}} cursor :e8 :amount spec))]
    (is (= "● 1.00" (at 8.0 0.0)) "beat 8: half way")
    (is (= "● 1.00" (at 16.0 0.0)) "past the first pass, beat 16 plays the loop's start, 8, as the frames do")
    (is (= "● 1.50" (at 20.0 0.0)) "beat 20 is 12 of the loop")
    (is (= (model/window-beat 20.0 looping) 12.0))
    (testing "stopped: the cursor, wrapped the same way"
      (is (= "● 1.50" (at nil 20.0))))
    (testing "nothing drives it at the beat"
      (is (= "●" (readout/text-at (assoc r :playing []) {} 4.0 :e8 :amount spec))))))
