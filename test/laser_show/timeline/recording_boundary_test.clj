(ns laser-show.timeline.recording-boundary-test
  "laser-show.timeline.recording/boundary-kind: what one tick makes of a
   recording's passes, as data, for each kind of boundary."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.recording :as recording]))

(def ^:private r (/ 1.0 512.0))

(def ^:private plain {:name "S" :editor-type :timeline})

(def ^:private looped (assoc plain :loop {:enabled? true :start 8.0 :duration 8.0}))

(def ^:private state {:playback {:requests {:restart {:id 1}}}})

(defn- open-rec
  [last]
  {:passes {1 {:start 0.0 :start-ms 0.0 :anchors [[0.0 0.0 r]]}} :current 1 :next 2
   :last last :closed-ms []})

(defn- kind
  ([rec sess obs show now] (kind rec sess obs show now nil))
  ([rec sess obs show now wall-ms]
   (recording/boundary-kind rec state sess obs show r now wall-ms)))

(deftest a-quiet-tick-is-no-boundary-test
  (is (nil? (kind (open-rec {:pos 1.0 :ms 500.0 :run :a :restart-id 1}) {} {:pos 1.2 :ms 600.0 :run :a :restart-id 1} plain 600.0)))
  (is (nil? (kind {:passes {} :next 1} {} nil plain 600.0)) "no pass and no show playing"))

(deftest a-stop-closes-the-open-pass-test
  (testing "at the stop's beat, dated by its wall time"
    (is (= {:kind :stop :stopped? true :close [1.0 512.0 :stop]}
           (kind (open-rec {:pos 1.0 :ms 500.0 :run :a}) {:stop {:t 512.0}} {:pos 1.2 :ms 600.0 :run :a} plain 600.0 600.0))))
  (testing "a stop past the loop's end closes it at the end, as a :stop"
    (is (= {:kind :stop :stopped? true :close [16.0 8192.0 :stop]}
           (kind (open-rec {:pos 15.0 :ms 500.0 :run :a}) {:stop {:t 9216.0}} {:pos 15.2 :ms 9216.0 :run :a} looped 9216.0 9216.0))))
  (testing "and past Punch's end as a :punch-out"
    (is (= :punch-out (get-in (kind (open-rec {:pos 3.0 :ms 500.0 :run :a}) {:stop {:t 2048.0} :punch [0.0 3.0]}
                                    {:pos 4.0 :ms 2048.0 :run :a} plain 2048.0 2048.0)
                              [:close 2]))))
  (testing "with no pass open, only the stop"
    (is (= {:kind :stopped :stopped? true} (kind {:passes {} :next 1} {:stop {:t 0.0}} {:pos 1.0} plain 600.0)))))

(deftest an-open-pass-closes-test
  (let [last {:pos 1.0 :ms 500.0 :run :a :seek-id 1 :restart-id 1}]
    (is (= {:kind :paused :close [1.0 500.0 :paused]} (kind (open-rec last) {} nil plain 600.0)) "the show stopped playing")
    (is (= {:kind :jump :close [1.0 600.0 :jump] :open {:start 4.0 :start-ms 600.0}}
           (kind (open-rec last) {} (assoc last :pos 4.0 :seek-id 2) plain 600.0))
        "a seek: closed now, a new pass where it landed")
    (is (= :jump (:kind (kind (open-rec last) {} (assoc last :pos 1.2 :run :b) plain 600.0))) "a new run")
    (is (= :jump (:kind (recording/boundary-kind (open-rec last) {:playback {:requests {:restart {:id 2}}}} {}
                                                 (assoc last :pos 1.2) plain r 600.0 nil)))
        "a global restart")
    (is (nil? (recording/boundary-kind (open-rec last) {:playback {:requests {:restart {:id 2 :keep :all}}}} {}
                                       (assoc last :pos 1.2) plain r 600.0 nil))
        "not one that keeps every run")
    (is (= {:kind :jump :close [1.0 600.0 :jump] :open {:start 0.5 :start-ms 600.0}}
           (kind (open-rec last) {} (assoc last :pos 0.5) plain 600.0))
        "back in time with no loop")
    (is (= {:kind :wrap :close [16.0 1012.0 :wrap] :open {:start 8.0 :start-ms 1012.0 :at-loop-start? true}}
           (kind (open-rec (assoc last :pos 15.0)) {} (assoc last :pos 8.1) looped 1100.0))
        "the loop wrapped: closed at its end, when the show got there")
    (is (= {:kind :punch-out :close [3.0 1012.0 :punch-out]}
           (kind (open-rec (assoc last :pos 2.0)) {:punch [0.0 3.0]} (assoc last :pos 3.5) plain 1200.0))
        "Punch's end")
    (is (= {:kind :jump :close [1.0 600.0 :jump] :open nil}
           (kind (open-rec last) {:punch [0.0 3.0]} (assoc last :pos 4.0 :seek-id 2) plain 600.0))
        "a jump out of Punch's range opens nothing")))

(deftest a-chased-show-jumps-test
  (is (= {:kind :chase-jump :close [1.0 500.0 :jump] :open {:start 40.0 :start-ms 600.0}}
         (kind (open-rec {:pos 1.0 :ms 500.0 :restart-id 1}) {:chased? true} {:pos 40.0 :ms 600.0 :restart-id 1} plain 600.0)))
  (is (nil? (kind (open-rec {:pos 1.0 :ms 500.0 :restart-id 1}) {:chased? true} {:pos 1.2 :ms 600.0 :restart-id 1} plain 600.0)) "a deck playing on"))

(deftest the-first-pass-opens-test
  (let [rec {:passes {} :next 1 :closed-ms []}]
    (is (= {:kind :open :open {:start 0.8046875 :start-ms 500.0}}
           (kind rec {:start {:t 500.0}} {:pos 1.0} plain 600.0 600.0))
        "dated back to Record's press")
    (is (= {:kind :open :open {:start 1.0 :start-ms 600.0}} (kind rec {:chased? true :start {:t 500.0}} {:pos 1.0} plain 600.0 600.0))
        "a chased show's at the deck's beat")
    (is (= {:kind :open :open {:start 4.0 :start-ms 536.0 :at-loop-start? false}}
           (kind rec {:start {:punch-in 4.0}} {:pos 4.125} plain 600.0))
        "at the punch-in beat, dated back to when the show crossed it")
    (is (= {:kind :open :open {:start 22.0 :start-ms 600.0}} (kind rec {:start {:punch-in 8.0}} {:pos 22.0} plain 600.0))
        "a seek past it before the first tick: where the show is")
    (is (nil? (kind rec {:start {:punch-in 4.0}} {:pos 3.0} plain 600.0)) "not yet at it")
    (is (= {:kind :open :open {:start 1.0 :start-ms 536.0 :at-loop-start? true}}
           (kind rec {:punch [1.0 3.0]} {:pos 1.125} (assoc plain :loop {:enabled? true :start 1.0 :duration 2.0}) 600.0))
        "inside Punch, at its start")
    (is (nil? (kind rec {:punch [1.0 3.0]} {:pos 3.5} plain 600.0)) "past Punch")
    (is (= {:kind :open :open {:start 4.0 :start-ms 600.0}} (kind (assoc rec :closed-ms [[0.0 100.0]]) {} {:pos 4.0} plain 600.0))
        "a later pass where the show is")))
