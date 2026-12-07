;; The two compact tables of the reply: EA-off bytes, and µs (median over
;; rounds of each JVM's per-tick median) under ZGC and G1.
;;   clj -M scratch/fos_brief.clj <before-eaoff> <after-eaoff> <before-zgc,…> <after-zgc,…> <before-g1,…> <after-g1,…>
(ns scratch.fos-brief
  (:require [clojure.edn :as edn]
            [clojure.string :as str]))

(defn- load-run [path]
  (into {} (map (fn [r] [[(:show r) (:map r) (:case r)] r])) (:results (edn/read-string (slurp path)))))

(defn- mean [xs] (/ (reduce + xs) (double (count xs))))

(defn- median [xs]
  (let [s (vec (sort xs)) n (count s)]
    (if (even? n) (/ (+ (s (dec (quot n 2))) (s (quot n 2))) 2.0) (double (s (quot n 2))))))

(def ^:private shows ["destination" "item-zones" "selectors" "timeline" "preview" "starter" "zones"])

(defn- groups [run]
  (for [show shows alone? [true false]
        :let [ks (filterv (fn [[s _ c]] (and (= s show) (= alone? (not= c :all)))) (sort-by str (keys run)))]]
    [(str show " " (if alone? (str "alone (" (count ks) ")") "all")) ks]))

(defn- pct [b a] (Math/round (* 100.0 (/ (- a b) b))))

(defn- cell [b a fmt]
  (let [p (pct b a)]
    (str (format fmt b) "→" (format fmt a) " " (cond (pos? p) (str "+" p) (zero? p) "0" :else (str "−" (- p))) "%")))

(let [[be ae bz az bg ag] *command-line-args*
      be (load-run be) ae (load-run ae)
      [bz az bg ag] (map #(mapv load-run (str/split % #",")) [bz az bg ag])
      v (fn [run ks f] (mean (map #(f (get run %)) ks)))
      us (fn [runs ks part] (median (map #(v % ks (fn [r] (get-in r [:time part :median-us]))) runs)))]
  (println "| show · case | pts rendered/sent | render | engines | encode |")
  (println "|---|---|---|---|---|")
  (doseq [[label ks] (groups be)]
    (println (str "| " label " | "
                  (format "%.0f/%.0f" (v be ks #(get-in % [:points :rendered])) (v be ks #(get-in % [:points :sent]))) " | "
                  (str/join " | " (for [p [:render :engines :encode]]
                                    (cell (/ (v be ks #(get-in % [:bytes p])) 1000.0) (/ (v ae ks #(get-in % [:bytes p])) 1000.0) "%.1f")))
                  " |")))
  (println)
  (println "| show · case | ZGC render | ZGC engines | ZGC encode | G1 render | G1 engines | G1 encode |")
  (println "|---|---|---|---|---|---|---|")
  (doseq [[label ks] (groups be)]
    (println (str "| " label " | "
                  (str/join " | " (for [[b a] [[bz az] [bg ag]] p [:render :engines :encode]]
                                    (cell (us b ks p) (us a ks p) "%.0f")))
                  " |"))))
