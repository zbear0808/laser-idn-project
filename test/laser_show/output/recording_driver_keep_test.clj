(ns laser-show.output.recording-driver-keep-test
  "The recording driver's :keep cap (agent practices 10 §5.3): with
   {:keep n} :frames holds only the last n frames sent, while :calls still
   records every send; without it, :frames holds them all."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.output.recording-driver :as rd]))

(defn- frame
  "A one-point frame numbered i."
  [i]
  [[(double i) 0.0 0.0 0.0 0.0]])

(defn- send-frames!
  "Open the driver and send it frames 0..n-1, as an engine would."
  [{:keys [driver]} n]
  (let [session ((:open driver) {} {})]
    (doseq [i (range n)]
      ((:send-frame! driver) session (frame i)))))

(defn- sends [{:keys [calls]}]
  (count (filter #(= :send (first %)) @calls)))

(deftest keeps-every-frame-by-default-test
  (let [rec (rd/recording-driver)]
    (send-frames! rec 5)
    (is (= (mapv frame (range 5)) @(:frames rec)))
    (is (= 5 (sends rec)))))

(deftest keep-holds-only-the-last-n-frames-test
  (let [rec (rd/recording-driver {:keep 2})]
    (send-frames! rec 5)
    (is (= [(frame 3) (frame 4)] @(:frames rec)) "the last 2, oldest first")
    (is (= 5 (sends rec)) "every send is still in :calls")))
