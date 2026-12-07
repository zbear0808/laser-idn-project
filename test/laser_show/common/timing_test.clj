(ns laser-show.common.timing-test
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.common.timing :as timing]))


;; High-Resolution Time Tests


(deftest nanotime-test
  (testing "nanotime returns increasing values"
    (let [t1 (timing/nanotime)
          _ (Thread/sleep 1)
          t2 (timing/nanotime)]
      (is (< t1 t2) "Time should increase"))))

(deftest nanotime-us-test
  (testing "nanotime-us returns microseconds"
    (let [t1 (timing/nanotime-us)
          _ (Thread/sleep 1)
          t2 (timing/nanotime-us)]
      (is (< t1 t2) "Microsecond time should increase"))))

(deftest nanotime-ms-test
  (testing "nanotime-ms returns milliseconds"
    (let [t1 (timing/nanotime-ms)
          _ (Thread/sleep 10)
          t2 (timing/nanotime-ms)]
      (is (>= (- t2 t1) 10) "Should measure at least 10ms"))))


;; Precise Sleep Tests
;;
;; Tests tagged ^:timing assert sub-millisecond wall-clock precision. They
;; depend on OS timer resolution and machine load (e.g. Windows' ~15.6 ms
;; default timer tick makes the coarse Thread/sleep phase overshoot), so they
;; are excluded from :test and run via `clj -M:<platform>:test-timing`.
;; A failure there on Windows is a real pacing issue in
;; precise-sleep-until, tracked by the output-pipeline plan; don't loosen these
;; budgets to make it pass.


(deftest precise-sleep-until-never-early-test
  (testing "precise-sleep-until never returns before the target time"
    (dotimes [_ 5]
      (let [target (+ (timing/nanotime) 2000000)]
        (timing/precise-sleep-until target)
        (is (>= (timing/nanotime) target))))))

(deftest ^:timing precise-sleep-until-accuracy-test
  (testing "precise-sleep-until accuracy within 1ms"
    (let [start (timing/nanotime)
          target (+ start 10000000) ; 10ms from now
          _ (timing/precise-sleep-until target)
          actual (timing/nanotime)
          error-us (quot (- actual target) 1000)]
      (is (< (Math/abs error-us) 1000)
          (str "Sleep error: " error-us "μs, expected <1000μs")))))

(deftest ^:timing precise-sleep-nanos-test
  (testing "precise-sleep-nanos sleeps for correct duration"
    (let [start (timing/nanotime)
          duration 5000000 ; 5ms
          _ (timing/precise-sleep-nanos duration)
          elapsed (- (timing/nanotime) start)
          error (- elapsed duration)]
      (is (< (Math/abs error) 1000000)
          (str "Sleep error: " (quot error 1000) "μs")))))

(deftest precise-sleep-us-test
  (testing "precise-sleep-us sleeps for microseconds"
    (let [start (timing/nanotime)
          duration-us 1000 ; 1ms
          _ (timing/precise-sleep-us duration-us)
          elapsed-us (quot (- (timing/nanotime) start) 1000)]
      (is (>= elapsed-us duration-us)
          "Should sleep at least the requested duration"))))

(deftest precise-sleep-ms-test
  (testing "precise-sleep-ms sleeps for milliseconds"
    (let [start (timing/nanotime)
          duration-ms 5
          _ (timing/precise-sleep-ms duration-ms)
          elapsed-ms (quot (- (timing/nanotime) start) 1000000)]
      (is (>= elapsed-ms duration-ms)
          "Should sleep at least 5ms"))))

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


;; Measurement Tests


(deftest measure-nanos-test
  (testing "measure-nanos captures execution time"
    (let [{:keys [result nanos]} (timing/measure-nanos #(Thread/sleep 5))]
      (is (nil? result))
      (is (>= nanos 5000000) "Should measure at least 5ms"))))

(deftest measure-us-test
  (testing "measure-us returns microseconds"
    (let [{:keys [us]} (timing/measure-us #(Thread/sleep 5))]
      (is (>= us 5000) "Should measure at least 5000μs"))))

(deftest measure-ms-test
  (testing "measure-ms returns milliseconds"
    (let [{:keys [ms]} (timing/measure-ms #(Thread/sleep 5))]
      (is (>= ms 5) "Should measure at least 5ms"))))


;; FPS Conversion Tests


(deftest fps-interval-nanos-test
  (testing "FPS to nanosecond interval conversion"
    (is (= 33333333 (timing/fps->interval-nanos 30)))
    (is (= 16666666 (timing/fps->interval-nanos 60)))))

(deftest fps-interval-us-test
  (testing "FPS to microsecond interval conversion"
    (is (= 33333 (timing/fps->interval-us 30)))
    (is (= 16666 (timing/fps->interval-us 60)))))

(deftest fps-interval-ms-test
  (testing "FPS to millisecond interval conversion"
    (is (< (Math/abs (- (timing/fps->interval-ms 30) 33.333)) 0.01))
    (is (< (Math/abs (- (timing/fps->interval-ms 60) 16.666)) 0.01))))

(deftest interval-fps-roundtrip-test
  (testing "FPS conversions round-trip correctly"
    (is (< (Math/abs (- (timing/interval-nanos->fps (timing/fps->interval-nanos 30)) 30)) 0.01))
    (is (< (Math/abs (- (timing/interval-us->fps (timing/fps->interval-us 60)) 60)) 0.01))
    (is (< (Math/abs (- (timing/interval-ms->fps (timing/fps->interval-ms 120)) 120)) 0.01))))


;; Integration Tests


(deftest ^:timing precise-timing-loop-test
  (testing "precise-sleep-until maintains consistent intervals"
    (let [fps 30
          interval-nanos (timing/fps->interval-nanos fps)
          num-frames 10
          timestamps (atom [])]
      
      ;; Simulate streaming loop
      (loop [next-frame-time (+ (timing/nanotime) interval-nanos)
             frame-count 0]
        (when (< frame-count num-frames)
          (swap! timestamps conj (timing/nanotime))
          (timing/precise-sleep-until next-frame-time)
          (recur (+ next-frame-time interval-nanos) (inc frame-count))))
      
      ;; Calculate intervals between frames and compare to expected interval
      (let [intervals (mapv (fn [[t1 t2]] (- t2 t1))
                            (partition 2 1 @timestamps))
            ;; Calculate deviation from expected interval (not from mean)
            deviations (mapv #(Math/abs (double (- % interval-nanos))) intervals)
            max-deviation (apply max deviations)]
        
        ;; Max deviation from expected interval should be less than 1ms
        (is (< max-deviation 1000000)
            (str "Max deviation from expected interval: " 
                 (quot max-deviation 1000) "μs, expected <1000μs"))))))


;; Performance Comparison Test (for documentation)


(deftest ^:performance sleep-comparison-test
  (testing "Compare Thread/sleep vs precise-sleep"
    (println "\n=== Sleep Precision Comparison ===")
    
    ;; Test Thread/sleep precision
    (let [results (atom [])]
      (dotimes [_ 10]
        (let [start (timing/nanotime)
              _ (Thread/sleep 10)
              elapsed (- (timing/nanotime) start)
              error (- elapsed 10000000)]
          (swap! results conj error)))
      (let [avg-error-us (long (quot (/ (reduce + @results) (count @results)) 1000))]
        (println (format "Thread/sleep(10ms) average error: %dμs" avg-error-us))))
    
    ;; Test precise-sleep precision
    (let [results (atom [])]
      (dotimes [_ 10]
        (let [start (timing/nanotime)
              _ (timing/precise-sleep-ms 10)
              elapsed (- (timing/nanotime) start)
              error (- elapsed 10000000)]
          (swap! results conj error)))
      (let [avg-error-us (long (quot (/ (reduce + @results) (count @results)) 1000))]
        (println (format "precise-sleep-ms(10ms) average error: %dμs" avg-error-us))))
    
    (println "=================================\n")))

(deftest ms-and-nanos-convert-test
  (is (= 5000000 (timing/ms->nanos 5)))
  (is (= 5 (timing/nanos->ms 5999999)))
  (is (= 0 (timing/nanos->ms 999999))))
