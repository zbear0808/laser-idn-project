(ns render-cadence.summary
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :refer [print-table]]))

(defn- quantile [values fraction]
  (let [a (vec (sort values))]
    (when (seq a)
      (nth a (dec (int (Math/ceil (* (count a) (double fraction)))))))))

(defn- row [[n hz] runs path]
  (let [records (map #(get-in % [:data path]) runs)
        samples (mapcat :samples records)
        latencies (map :play-ms samples)
        gaps (mapcat :fifo-gaps records)
        fmt #(format "%.2f" (double %))
        sec (reduce + (map :elapsed records))]
    {:path path :points (inc (long n)) :hz hz :runs (count runs) :changes (count samples)
     :missed (reduce + (map :missed records)) :seconds (fmt sec)
     :wire-p99 (fmt (quantile (map :wire-ms samples) 0.99))
     :p50 (fmt (quantile latencies 0.50)) :p95 (fmt (quantile latencies 0.95))
     :p99 (fmt (quantile latencies 0.99)) :max (fmt (apply max latencies))
     :fifo-gaps (count gaps) :max-gap (fmt (reduce max 0 gaps))
     :mock-underruns (if (= path :fb3) (reduce + (map :usb-underruns runs)) "–")
     :engine-underruns (reduce + (map :engine-underruns records))
     :ticks/s (fmt (/ (reduce + (map #(get-in % [:tick-ms :n]) runs)) sec))
     :tick-ms/s (fmt (/ (reduce + (map #(* (get-in % [:tick-ms :n]) (get-in % [:tick-ms :mean])) runs)) sec))}))

(let [trials (with-open [r (io/reader (first *command-line-args*))] (mapv edn/read-string (line-seq r)))
      pairs (group-by (juxt :n :seed) (filter #(= 120 (:count %)) trials))
      clean? (fn [pair] (and (= 2 (count pair)) (= #{60 120} (set (map :hz pair)))
                             (every? (comp empty? :other-busy-jvms) pair)))
      runs (mapcat val (filter (comp clean? val) pairs))]
  (println "Excluded pairs (incomplete or competing JVM):" (keys (remove (comp clean? val) pairs)))
  (print-table (for [[k cases] (sort-by key (group-by (juxt :n :hz) runs)) path [:fb3 :fb4]] (row k cases path)))
  (println "Paired runs: cue-to-play p95 / p99 ms")
  (print-table (for [r (sort-by (juxt :n :seed :hz) runs)]
                 (merge (select-keys r [:n :hz :seed])
                        (into {} (for [path [:fb3 :fb4] :let [xs (map :play-ms (get-in r [:data path :samples]))]]
                                   [path (format "%.2f / %.2f" (quantile xs 0.95) (quantile xs 0.99))]))))))
