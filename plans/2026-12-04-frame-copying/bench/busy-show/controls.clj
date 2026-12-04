;; Per round: the unchanged code's time (the generators in fx_probe, the
;; generate, safety, sanitize and encode stages in the busy copy map) before
;; and after, as a check of the load each run ran under.
;;   clj -M -i scratch/controls.clj
(ns perf.controls
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]))

(def dir "scratch/results/")

(defn- rd [f] (when (.exists (io/file f)) (edn/read-string (slurp f))))

(defn- rounds []
  (sort (distinct (keep #(second (re-matches #"(?:fx|busy)-app-(?:before|after)-(\d+)\.edn" (.getName ^java.io.File %)))
                        (.listFiles (io/file dir))))))

(doseq [n (sort-by #(Long/parseLong %) (rounds))]
  (let [fx (fn [side] (some->> (rd (str dir "fx-app-" side "-" n ".edn")) :results))
        sum (fn [rs kind] (reduce + 0.0 (keep #(when (= kind (:kind %)) (:us %)) rs)))
        busy (fn [side] (rd (str dir "busy-app-" side "-" n ".edn")))
        ctrl (fn [r] (when r (reduce + 0.0 (map #(get-in r [% :us] 0.0) [:1-generate :9-safety :10-sanitize :11-encode]))))
        fb (fx "before") fa (fx "after") bb (busy "before") ba (busy "after")]
    (println (format "round %s  fx: generators %.0f → %.0f µs (%+.0f%%), effects+presets %.0f → %.0f µs (%+.0f%%) | busy: controls %.0f → %.0f µs (%+.0f%%), tick %.0f → %.0f µs (%+.0f%%)"
                     n (sum fb :generator) (sum fa :generator) (* 100 (dec (/ (sum fa :generator) (max 1.0 (sum fb :generator)))))
                     (+ (sum fb :effect) (sum fb :effect-preset)) (+ (sum fa :effect) (sum fa :effect-preset))
                     (* 100 (dec (/ (+ (sum fa :effect) (sum fa :effect-preset)) (max 1.0 (+ (sum fb :effect) (sum fb :effect-preset))))))
                     (or (ctrl bb) 0.0) (or (ctrl ba) 0.0) (if (and bb ba) (* 100 (dec (/ (ctrl ba) (ctrl bb)))) 0.0)
                     (or (:total-us bb) 0.0) (or (:total-us ba) 0.0)
                     (if (and bb ba) (* 100 (dec (/ (:total-us ba) (:total-us bb)))) 0.0)))))
