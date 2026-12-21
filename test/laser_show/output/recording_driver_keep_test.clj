(ns laser-show.output.recording-driver-keep-test
  "The recording driver's :keep cap:
   with {:keep n} :frames holds only the last n frames sent, while
   :calls still records every send; without it, :frames holds them all."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.frame :as frame]
            [laser-show.output.recording-driver :as rd]))

(defn- frame-of
  [i]
  (frame/from-vectors [[(double i) 0.0 0.0 0.0 0.0]]))

(defn- send-frames!
  [{:keys [driver]} n]
  (let [session ((:open driver) {} {})]
    (doseq [i (range n)]
      ((:send-frame! driver) session (frame-of i) nil))))

(defn- sends [{:keys [calls]}]
  (count (filter #(= :send (first %)) @calls)))

(deftest keeps-every-frame-by-default-test
  (let [rec (rd/recording-driver)]
    (send-frames! rec 5)
    (is (= (mapv frame-of (range 5)) @(:frames rec)))
    (is (= 5 (sends rec)))))

(deftest keep-holds-only-the-last-n-frames-test
  (let [rec (rd/recording-driver {:keep 2})]
    (send-frames! rec 5)
    (is (= [(frame-of 3) (frame-of 4)] @(:frames rec)) "the last 2, oldest first")
    (is (= 5 (sends rec)) "every send is still in :calls")))
