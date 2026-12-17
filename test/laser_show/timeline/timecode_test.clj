(ns laser-show.timeline.timecode-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.timecode :as tc]))

(deftest timecode-examples-test
  (is (= 32.0 (tc/beats->seconds 64.0 120.0)))
  (is (= 64.0 (tc/seconds->beats 32.0 120.0)))
  (testing "seconds as timecode, with drop frames at 29.97"
    (is (= {:h 1 :m 0 :s 5 :f 12 :drop? false} (tc/seconds->tc 3605.5 25)))
    (is (= "01:00:05:12" (tc/format-tc (tc/seconds->tc 3605.5 25))))
    (is (= "00:01:00;02" (tc/format-tc (tc/seconds->tc (/ 1800 29.97) 29.97)))
        "frame 1800 at 29.97 DF: ;00 and ;01 are skipped")
    (is (= "00:10:00;00" (tc/format-tc (tc/seconds->tc (/ 17982 29.97) 29.97)))
        "every 10th minute keeps ;00")
    (is (= {:seconds 3605.0 :approx? false}
           (tc/show-seconds {:timeline/tc-start 3600.0 :timeline/tempo-bpm 120.0} 10.0 140.0)))
    (is (= {:seconds 15.0 :approx? true} (tc/show-seconds {} 32.0 128.0))))
  (testing "a locked tempo of ##Inf, 0 or text is no lock (cue-timing/tempo): the global BPM, approximate"
    (doseq [bad [##Inf 0.0 "120"]]
      (is (= {:seconds 15.0 :approx? true} (tc/show-seconds {:timeline/tempo-bpm bad} 32.0 128.0)) (pr-str bad))))
  (testing "a tc-start that isn't a finite number counts from 0"
    (doseq [bad [##NaN ##Inf "3600"]]
      (is (= {:seconds 5.0 :approx? false}
             (tc/show-seconds {:timeline/tc-start bad :timeline/tempo-bpm 120.0} 10.0 140.0))
          (pr-str bad)))))

(deftest drop-frame-roundtrip-test
  (doseq [frame (range 0 (* 11 60 30) 7)]
    (let [secs (/ frame 29.97)
          t (tc/seconds->tc secs 29.97)]
      (is (< (Math/abs (- secs (tc/tc->seconds t 29.97))) 1e-6) (pr-str frame t))
      (when (and (zero? (:s t)) (not (zero? (mod (:m t) 10))))
        (is (>= (:f t) 2) (str "frame numbers 0 and 1 don't exist at " (tc/format-tc t)))))))

(deftest non-drop-roundtrip-test
  (doseq [fps [24 25 30]
          frame (range 0 (* 2 3600 fps) 997)]
    (let [secs (/ frame (double fps))]
      (is (< (Math/abs (- secs (tc/tc->seconds (tc/seconds->tc secs fps) fps))) 1e-6)))))

(deftest seconds->tc-ceil-test
  (testing "the ceiling: the first frame at or after the time"
    (is (= "00:00:30:00" (tc/format-tc (tc/seconds->tc-ceil 30.0 30))) "a boundary is its own ceiling")
    (is (= "01:05:20:20" (tc/format-tc (tc/seconds->tc-ceil 3920.78 25))))
    (is (= "01:05:20:19" (tc/format-tc (tc/seconds->tc 3920.78 25))) "where the floor stops")
    (is (= "00:00:59;29" (tc/format-tc (tc/seconds->tc-ceil 60.0 29.97)))
        "60 s is 1798.2 frames at 29.97 DF: frame 1799")
    (is (= {:h 0 :m 0 :s 0 :f 0 :drop? false} (tc/seconds->tc-ceil 0.0 25)) "zero"))
  (testing "within 1 µs of a boundary, the boundary"
    (is (= "00:00:30:00" (tc/format-tc (tc/seconds->tc-ceil 30.0000005 30))))
    (is (= "00:00:30:01" (tc/format-tc (tc/seconds->tc-ceil 30.00001 30)))))
  (testing "every frame boundary is its own ceiling and reads back as itself"
    (doseq [fps [24 25 29.97 30]
            frame (range 0 (* 11 60 30) 113)]
      (let [secs (/ frame (double fps))
            t (tc/seconds->tc-ceil secs fps)]
        (is (= t (tc/seconds->tc secs fps)) (pr-str fps frame))
        (is (< (Math/abs (- secs (tc/tc->seconds t fps))) 1e-6))))))

(deftest parse-and-clock-test
  (is (= {:h 1 :m 2 :s 3 :f 4 :drop? false} (tc/parse-tc "01:02:03:04" 25)))
  (is (nil? (tc/parse-tc "01:02:03:30" 25)) "frame out of range")
  (is (nil? (tc/parse-tc "nope" 25)))
  (is (= "01:05" (tc/format-clock 65.9)))
  (is (= "1:00:05" (tc/format-clock 3605.0))))

(deftest cue-fps-bad-value-test
  (doseq [[stored read] [[25 25] [nil 30] [0 30] [##NaN 30] ["25" 30] [29.97 29.97] [24.0 24.0]]]
    (is (= read (tc/cue-fps (cond-> {} (some? stored) (assoc :timeline/tc-fps stored)))) (pr-str stored)))
  (testing "what it gives formats a time without throwing"
    (doseq [bad [0 ##NaN "25" -1]]
      (is (string? (tc/format-tc (tc/seconds->tc 3600.5 (tc/cue-fps {:timeline/tc-fps bad}))))))))

(deftest next-frame-counts-on-a-24-hour-clock-test
  (testing "ITU-R BR.780-2 §1.1: the time address counts 00:00:00:00 to 23:59:59:ff, then wraps"
    (doseq [[fps last-f] [[24 23] [25 24] [30 29] [29.97 29]]]
      (is (= {:h 0 :m 0 :s 0 :f 0 :drop? (tc/drop-frame? fps)}
             (tc/next-frame {:h 23 :m 59 :s 59 :f last-f :drop? (tc/drop-frame? fps)} fps))
          (str fps))))
  (testing "inside the day, one frame on, drop frames skipped"
    (is (= {:h 1 :m 2 :s 4 :f 0 :drop? false} (tc/next-frame {:h 1 :m 2 :s 3 :f 24 :drop? false} 25)))
    (is (= {:h 0 :m 1 :s 0 :f 2 :drop? true} (tc/next-frame {:h 0 :m 0 :s 59 :f 29 :drop? true} 29.97)))))

(deftest missing-drop-frame-test
  (testing "ITU-R BR.780-2 §1.3: frames 00 and 01 are omitted at the start of each minute except minutes 00, 10, 20, 30, 40 and 50"
    (is (true? (tc/missing-drop-frame? {:h 0 :m 1 :s 0 :f 0 :drop? true})))
    (is (true? (tc/missing-drop-frame? {:h 0 :m 9 :s 0 :f 1 :drop? true})))
    (is (false? (tc/missing-drop-frame? {:h 0 :m 10 :s 0 :f 0 :drop? true})))
    (is (false? (tc/missing-drop-frame? {:h 0 :m 1 :s 0 :f 2 :drop? true})))
    (is (false? (tc/missing-drop-frame? {:h 0 :m 1 :s 0 :f 0 :drop? false})))))
