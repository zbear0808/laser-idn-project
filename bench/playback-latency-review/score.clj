(ns playback-latency-review.score
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :refer [print-table]])
  (:import [java.util.zip GZIPInputStream]))

(defn- read-runs [f]
  (with-open [r (io/reader (GZIPInputStream. (io/input-stream f)))]
    (mapv edn/read-string (line-seq r))))

(defn- ranks [xs]
  (let [v (vec (sort xs))]
    (mapv #(format "%.2f" (double (nth v (dec (int (Math/ceil (* (count v) (double %))))))))
          [0.50 0.95 0.99])))

(defn- distribution [samples missed k]
  (ranks (concat (map k samples) (repeat missed ##Inf))))

(defn- row [hz lead cases device]
  (let [d (map #(get-in % [:data device]) cases)
        samples (mapcat :samples d)
        missed (reduce + (map :missed d))
        gaps (mapcat :fifo-gaps d)]
    (assert (= (+ (count samples) missed) (reduce + (map :count cases))))
    (assert (every? (comp zero? :rate-errors) d))
    {:device device :hz hz :lead lead :hits (count samples) :missed missed
     :rx (distribution samples missed :wire-ms) :fifo (distribution samples missed :play-ms)
     :post-rx-p50 (first (ranks (map #(- (:play-ms %) (:wire-ms %)) samples)))
     :engine-dry (reduce + (map :engine-underruns d))
     :fb3-mock-dry (when (= device :fb3) (reduce + (map :usb-underruns cases)))
     :ideal-dry (count gaps) :longest-dry-ms (format "%.2f" (reduce max 0.0 gaps))}))

(let [runs (read-runs (first *command-line-args*))
      arms (juxt :hz :lead)
      trials (filter #(= 96 (:count %)) runs)
      clean (filter (comp empty? :other-busy-jvms) trials)
      valid? #(and (= 4 (count %)) (= #{[60 8] [120 8] [60 30] [120 30]} (set (map arms %))))
      blocks (filter valid? (vals (group-by :seed clean)))
      accepted (mapcat identity blocks)]
  (assert (seq blocks))
  (println "Retained complete seeds:" (sort (map (comp :seed first) blocks))
           "JVM-overlap trials:" (- (count trials) (count clean)))
  (print-table [:device :hz :lead :hits :missed :rx :fifo :post-rx-p50 :engine-dry :fb3-mock-dry :ideal-dry :longest-dry-ms]
               (for [[[hz lead] cases] (sort-by key (group-by arms accepted)) device [:fb3 :fb4]]
                 (row hz lead cases device))))
