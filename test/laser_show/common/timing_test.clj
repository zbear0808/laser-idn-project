(ns laser-show.common.timing-test
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.common.timing :as timing]))

(deftest nanotime-test
  (testing "nanotime returns increasing values"
    (let [t1 (timing/nanotime)
          _ (Thread/sleep 1)
          t2 (timing/nanotime)]
      (is (< t1 t2) "Time should increase"))))

(deftest park-until-never-returns-early-test
  (testing "park-until returns at or after the target time"
    (dotimes [_ 5]
      (let [target (+ (timing/nanotime) 2000000)]
        (timing/park-until target (constantly true))
        (is (>= (timing/nanotime) target))))))

(deftest park-until-returns-when-told-to-stop-test
  (testing "park-until returns soon after keep-waiting? turns false, not at the target"
    (let [keep-waiting? (atom true)
          start (timing/nanotime)
          parked (future
                   (timing/park-until (+ start 5000000000) #(deref keep-waiting?))
                   (timing/nanotime))]
      (Thread/sleep 20)
      (reset! keep-waiting? false)
      (let [returned (deref parked 2000 nil)]
        (is (some? returned) "returned within 2 s of a 5 s target")
        (is (< (- (long returned) start) 1000000000))))))

(defn- ms->ns [ms] (long (* ms 1000000)))

(deftest next-deadline-examples-test
  (let [interval 16666666]
    (testing "on time: one interval after the deadline the frame was due at"
      (is (= interval (timing/next-deadline 0 (ms->ns 2) interval))))
    (testing "less than one interval late: the deadline stays, so the next frame starts at once"
      (is (= interval (timing/next-deadline 0 (ms->ns 25) interval)))
      (is (= interval (timing/next-deadline 0 (* 2 interval) interval)) "exactly one interval late"))
    (testing "more than one interval late: the missed frames are skipped"
      (is (= (+ (ms->ns 50) interval) (timing/next-deadline 0 (ms->ns 50) interval))))
    (testing "deadlines keep their own grid, whatever the clock's origin"
      (is (= (+ -5000 interval) (timing/next-deadline -5000 (ms->ns 2) interval))))))

(deftest fps-interval-nanos-test
  (testing "FPS to nanosecond interval conversion"
    (is (= 33333333 (timing/fps->interval-nanos 30)))
    (is (= 16666666 (timing/fps->interval-nanos 60)))))

(deftest ms-and-nanos-convert-test
  (is (= 5000000 (timing/ms->nanos 5)))
  (is (= 5 (timing/nanos->ms 5999999)))
  (is (= 0 (timing/nanos->ms 999999))))

(deftest event-time-test
  (is (= 5 (timing/event-time {:input-time 5 :time 9})))
  (is (= 9 (timing/event-time {:time 9})))
  (is (int? (timing/event-time {}))))
