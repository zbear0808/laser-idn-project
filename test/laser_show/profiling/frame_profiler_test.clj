(ns laser-show.profiling.frame-profiler-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.test-support.alloc :as alloc]))

(deftest recording-a-send-allocates-only-the-sample-test
  (testing "every engine records one sample per send, so recording doesn't copy the 1000 kept"
    (when (alloc/counts-allocations?)
      (let [ring (profiler/send-ring :test/alloc :alloc "ALLOC")
            tick (Long/valueOf 1234567)]
        (dotimes [i 3000] (profiler/record-send! ring tick i 1 2 i nil))
        (let [before (alloc/allocated-bytes)
              _ (dotimes [i 1000] (profiler/record-send! ring tick i 1 2 i nil))
              per-call (/ (- (alloc/allocated-bytes) before) 1000.0)]
          (is (< per-call 512) (str per-call " bytes allocated per call")))))))

(deftest recording-a-tick-allocates-only-the-sample-test
  (when (alloc/counts-allocations?)
    (let [tick (Long/valueOf 1234567)]
      (dotimes [i 3000] (profiler/record-tick! tick i (+ i 10)))
      (let [before (alloc/allocated-bytes)
            _ (dotimes [i 1000] (profiler/record-tick! tick i (+ i 10)))
            per-call (/ (- (alloc/allocated-bytes) before) 1000.0)]
        (is (< per-call 512) (str per-call " bytes allocated per call"))))))

(defn- ring-samples [driver-id projector-id]
  (:samples (first (filter #(= [driver-id projector-id] [(:driver-id %) (:projector-id %)])
                           (profiler/send-samples)))))

(deftest send-rings-keep-the-last-1000-test
  (let [ring (profiler/send-ring :test/keep :keep "KEEP")]
    (dotimes [i 1500] (profiler/record-send! ring i i 1 2 i nil))
    (let [samples (ring-samples :test/keep :keep)]
      (is (vector? samples))
      (is (= (range 500 1500) (map :tick samples)) "the newest 1000, oldest first")))
  (testing "one ring a projector and driver, made once"
    (is (identical? (profiler/send-ring :test/keep :keep "KEEP") (profiler/send-ring :test/keep :keep "KEEP")))
    (is (not (identical? (profiler/send-ring :test/keep :keep "KEEP") (profiler/send-ring :test/keep :other "KEEP"))))
    (is (= "KEEP" (:label (first (filter #(= :test/keep (:driver-id %)) (profiler/send-samples)))))))
  (testing "from several threads at once, none is lost"
    (let [ring (profiler/send-ring :test/threads :threads "T")
          threads 4
          each 250]
      (->> (range threads)
           (mapv (fn [t] (future (dotimes [i each] (profiler/record-send! ring (+ (* t each) i) 0 1 2 0 nil)))))
           (run! deref))
      (is (= (set (range (* threads each))) (set (map :tick (ring-samples :test/threads :threads))))))))

(deftest tick-ring-keeps-the-last-1000-test
  (dotimes [i 1500] (profiler/record-tick! (+ 900000 i) (* 10 i) (+ 7 (* 10 i))))
  (let [samples (profiler/tick-samples)]
    (is (= 1000 (count samples)))
    (is (= (range 900500 901500) (map :tick samples)) "the newest 1000, oldest first")
    (is (every? #(= 7 (:render-ns %)) samples) "published less started")))

(deftest recent-stats-joins-each-send-to-its-tick-test
  (let [now (System/nanoTime)
        ring (profiler/send-ring :test/join :join "JOIN")]
    (profiler/record-tick! 777000001 (- now 3000000) (- now 1000000))
    (profiler/record-send! ring 777000001 (- now 900000) 400000 300000 (- now 200000) 25000)
    (let [row (first (filter #(= :test/join (:driver-id %)) (:outputs (profiler/recent-stats now))))]
      (is (= 2700.0 (get-in row [:total :avg-us])) "render 2.0 + frame 0.4 + send 0.3 ms")
      (is (= 100.0 (:wait-us row)))
      (is (= 25000.0 (:queued-us row))))))

(deftest recent-stats-reads-past-a-stale-head-test
  (testing "a slot whose new sample isn't written yet still holds the one from 1000 sends ago:
            the sends before it still count"
    (let [now (System/nanoTime)
          ring (profiler/send-ring :test/head :head "HEAD")]
      (profiler/record-tick! 778000001 (- now 3000000) (- now 1000000))
      (dotimes [_ 5] (profiler/record-send! ring 778000001 (- now 900000) 400000 300000 (- now 200000) nil))
      (profiler/record-send! ring 778000001 0 400000 300000 (- now 5000000000) nil)
      (is (= 5.0 (:sends-per-s (first (filter #(= :test/head (:driver-id %)) (:outputs (profiler/recent-stats now))))))))))
