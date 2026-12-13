(ns laser-show.input.ltc-property-test
  "LTC encoded by test-support.ltc and decoded by input.ltc, over random
   starts, rates, speeds, levels, DC, noise, polarity, sample rates and
   chunk sizes: the decoder always ends running at the frame after the
   last. LTC_FUZZ_SEED=<n> runs one seed, LTC_FUZZ_SEEDS=<n> seeds 1 to n;
   a failure prints its seed and its frames, shrunk."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.timecode-hub :as hub]
            [laser-show.test-support.ltc :as enc]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.timecode :as tc])
  (:import [java.util SplittableRandom]))

(def ^:private rates [24 25 29.97 30])

(defn- case-for
  [seed]
  (let [rng (SplittableRandom. (long seed))
        fps (nth rates (.nextInt rng 4))
        start (tc/seconds->tc (* (.nextDouble rng) 86000.0) fps)
        amplitude (+ 1000 (.nextInt rng 29000))]
    {:fps fps
     :frames (enc/frames start fps 30)
     :opts {:sample-rate (if (.nextBoolean rng) 48000 44100)
            :speed (+ 0.97 (* 0.06 (.nextDouble rng)))
            :polarity (if (.nextBoolean rng) 1 -1)
            :amplitude amplitude
            :dc (- (.nextInt rng 6000) 3000)
            :noise (long (* 0.1 amplitude (.nextDouble rng)))
            :seed seed
            :tail-ms 1}
     :chunk (+ 64 (.nextInt rng 960))}))

(defn- decode
  [{:keys [fps opts chunk]} frames]
  (let [sr (:sample-rate opts)
        ^shorts pcm (enc/pcm frames fps opts)
        n (alength pcm)
        end #(long (/ (* 1e9 (double %)) (double sr)))]
    (loop [d ltc/initial-decoder i 0]
      (if (>= i n)
        [d (end n)]
        (let [len (min (long chunk) (- n i))]
          (recur (ltc/step-samples d pcm i len 1 0 sr (end (+ i len))) (+ i len)))))))

(defn- problem
  [{:keys [fps] :as c} frames]
  (when (<= 4 (count frames))
    (let [[d end] (decode c frames)
          p (hub/position d end {:freewheel-ms 500.0})
          expected (tc/seconds->tc (+ (tc/tc->seconds (peek frames) fps) (/ 1.0 (double fps))) fps)]
      (cond
        (not= :running (:state p)) [:not-running (:state p) (:dropped d)]
        (not= fps (:fps p)) [:wrong-rate (:fps p)]
        (not= expected (:tc p)) [:wrong-frame (:tc p) expected]))))

(deftest encode-decode-round-trip-test
  (doseq [seed (walk/seeds "LTC_FUZZ" (range 1 13))]
    (let [c (case-for seed)
          failure (problem c (:frames c))]
      (is (nil? failure)
          (when failure
            (let [{:keys [steps]} (walk/shrink (:frames c) #(problem c %) {:same? #(= (first %1) (first %2))})]
              (str "LTC_FUZZ_SEED=" seed ": " (pr-str failure) " "
                   (pr-str (dissoc c :frames)) " frames " (pr-str [(first steps) (count steps)]))))))))
