(ns laser-show.views.tabs.perform-test
  "The Perform tab's ● REC label: its texts for each recording state, and
   the count-in text while the show clock's tick counts the session in."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.tabs.perform :as perform]))

(deftest rec-texts-test
  (is (= {:text "● REC · Intro" :count-in-text "● COUNT-IN · Intro"}
         (perform/rec-texts {:state :recording :name "Intro"})))
  (is (= {:text "● FINISHING · Intro" :count-in-text nil}
         (perform/rec-texts {:state :stopping :name "Intro"})))
  (is (= {:text "" :count-in-text nil} (perform/rec-texts nil)) "no recording"))

(def ^:private recording
  {:session-id :s1 :count-in-at 68.0 :text "● REC · Intro" :count-in-text "● COUNT-IN · Intro"})

(deftest rec-text-test
  (testing "the tick names the session"
    (is (= "● COUNT-IN · Intro" (perform/rec-text {:recording {:session :s1 :state :count-in}} recording)))
    (is (= "● REC · Intro" (perform/rec-text {:recording {:session :s1 :state :recording}} recording))
        "its pass records, though the session keeps its count-in's beat"))
  (testing "before a tick names it: counting in while the session waits for its beat"
    (is (= "● COUNT-IN · Intro" (perform/rec-text {} recording)))
    (is (= "● COUNT-IN · Intro" (perform/rec-text {:recording {:session :s0 :state :recording}} recording)))
    (is (= "● REC · Intro" (perform/rec-text {} (assoc recording :count-in-at nil))) "no count-in"))
  (testing "finishing has no count-in text"
    (is (= "● FINISHING · Intro"
           (perform/rec-text {} (assoc recording :text "● FINISHING · Intro" :count-in-text nil))))))
