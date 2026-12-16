(ns laser-show.output.recording-driver-keep-test
  "The recording driver's :keep cap
   (plans/2026-12-01-agent-practices-review/10-runtime-harness.md@74a2ebef
   §5.3): with {:keep n} :frames holds only the last n frames sent, while
   :calls still records every send; without it, :frames holds them all."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.output.recording-driver :as rd]))

(defn- frame
  [i]
  [[(double i) 0.0 0.0 0.0 0.0]])

(defn- send-frames!
  [{:keys [driver]} n]
  (let [session ((:open driver) {} {})]
    (doseq [i (range n)]
      ((:send-frame! driver) session (frame i) nil))))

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
