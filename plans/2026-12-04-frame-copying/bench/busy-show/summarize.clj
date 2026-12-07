;; Reads scratch/results/*.edn (counts.sh's and round.sh's) and prints the
;; tables: per effect and effect preset, the generators, the busy show's
;; stages. From fcb2-after's root:  clj -M -i scratch/summarize.clj
(ns perf.summarize
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def dir "scratch/results/")

(defn- read-edn [f] (edn/read-string (slurp f)))

(defn- files [re]
  (sort (filter #(re-matches re (.getName ^java.io.File %)) (.listFiles (io/file dir)))))

(defn- median [xs]
  (let [v (vec (sort xs)) n (count v)]
    (when (pos? n)
      (if (odd? n) (v (quot n 2)) (/ (+ (v (dec (quot n 2))) (v (quot n 2))) 2.0)))))

(defn- pct [b a] (if (and b a (pos? b)) (* 100.0 (/ (- b a) b)) 0.0))

(defn- fx-runs [kind side]
  (for [f (files (re-pattern (str "fx-" kind "-" side "-\\d+\\.edn")))]
    (into {} (map (juxt :name identity)) (:results (read-edn f)))))

(defn- fx-table []
  (let [eb (first (fx-runs "eaoff" "before")) ea (first (fx-runs "eaoff" "after"))
        abs (fx-runs "app" "before") aas (fx-runs "app" "after")
        names (map :name (sort-by :kind (vals eb)))
        row (fn [n]
              (let [b (get-in eb [n :bytes]) a (get-in ea [n :bytes])
                    us-b (keep #(get-in % [n :us]) abs) us-a (keep #(get-in % [n :us]) aas)]
                {:name n :kind (get-in eb [n :kind]) :points (get-in eb [n :points])
                 :b b :a a :gain (pct b a)
                 :app-b (median (keep #(get-in % [n :bytes]) abs)) :app-a (median (keep #(get-in % [n :bytes]) aas))
                 :us-b (median us-b) :us-a (median us-a)
                 :us-b-range [(when (seq us-b) (apply min us-b)) (when (seq us-b) (apply max us-b))]
                 :us-a-range [(when (seq us-a) (apply min us-a)) (when (seq us-a) (apply max us-a))]
                 :same-points (= (get-in eb [n :points]) (get-in ea [n :points]))
                 :errors (concat (get-in eb [n :errors]) (get-in ea [n :errors]))}))]
    {:rows (map row names) :rounds [(count abs) (count aas)]
     :machines (concat (map :machine (map read-edn (files #"fx-.*\.edn"))))}))

(defn- fmt-range [[lo hi]] (if lo (format "%.0f–%.0f" lo hi) "-"))

(defn- print-fx [{:keys [rows rounds]} kinds title sort-key]
  (println (str "\n== " title " (bytes: EA off + SerialGC; app: ZGC NewRatio=1, EA on, median of " rounds " rounds; µs: app flags, median [range of round medians])"))
  (println (format "%-44s %5s %21s %7s %21s %21s %7s" "case" "pts" "B/call EA-off b→a" "gain" "B/call app b→a" "µs b→a" "µs gain"))
  (doseq [r (sort-by sort-key > (filter #(kinds (:kind %)) rows))]
    (println (format "%-44s %5s %10.0f→%-10.0f %6.1f%% %10.0f→%-10.0f %6.1f→%-6.1f [%s | %s] %6.1f%%%s%s"
                     (:name r) (:points r) (:b r) (:a r) (:gain r) (or (:app-b r) 0.0) (or (:app-a r) 0.0)
                     (or (:us-b r) 0.0) (or (:us-a r) 0.0) (fmt-range (:us-b-range r)) (fmt-range (:us-a-range r))
                     (pct (:us-b r) (:us-a r))
                     (if (:same-points r) "" " POINTS DIFFER") (if (seq (:errors r)) (str " ERR " (pr-str (:errors r))) "")))))

(defn- busy-runs [kind side]
  (map read-edn (files (re-pattern (str "busy-" kind "-" side "-\\d+\\.edn")))))

(defn- print-busy []
  (let [eb (first (busy-runs "eaoff" "before")) ea (first (busy-runs "eaoff" "after"))
        abs (busy-runs "app" "before") aas (busy-runs "app" "after")
        stages (sort-by #(let [[_ n] (re-find #"^(\d+)" (name %))] [(if n (Long/parseLong n) 99) (name %)])
                        (filter #(and (map? (get eb %)) (not= :tick-other %)) (keys eb)))
        stage-val (fn [runs k f] (median (keep #(some-> (get % k) f) runs)))]
    (println (str "\n== busy show, per tick (bytes EA off + SerialGC; app bytes and µs: ZGC NewRatio=1 EA on, median of "
                  [(count abs) (count aas)] " rounds, [range])"))
    (println (format "%-22s %6s %23s %7s %23s %15s %7s" "stage" "calls" "B/tick EA-off b→a" "gain" "B/tick app b→a" "µs b→a" "gain"))
    (doseq [k (concat stages [:tick-other])]
      (let [b (get-in eb [k :bytes]) a (get-in ea [k :bytes])
            ub (stage-val abs k :us) ua (stage-val aas k :us)
            rng (fn [runs] (let [xs (keep #(get-in % [k :us]) runs)] (if (seq xs) (format "%.0f–%.0f" (apply min xs) (apply max xs)) "-")))]
        (println (format "%-22s %6s %11.0f→%-11.0f %6.1f%% %11.0f→%-11.0f %7.0f→%-7.0f %6.1f%% [%s | %s]"
                         (name k) (get-in eb [k :calls]) (or b 0.0) (or a 0.0) (pct b a)
                         (or (stage-val abs k :bytes) 0.0) (or (stage-val aas k :bytes) 0.0)
                         (or ub 0.0) (or ua 0.0) (pct ub ua) (rng abs) (rng aas)))))
    (let [tb (:total-bytes eb) ta (:total-bytes ea)
          utb (median (map :total-us abs)) uta (median (map :total-us aas))]
      (println (format "%-22s %6s %11.0f→%-11.0f %6.1f%% %11.0f→%-11.0f %7.0f→%-7.0f %6.1f%% [%s | %s]"
                       "whole tick" "" tb ta (pct tb ta)
                       (or (median (map :total-bytes abs)) 0.0) (or (median (map :total-bytes aas)) 0.0)
                       (or utb 0.0) (or uta 0.0) (pct utb uta)
                       (if (seq abs) (format "%.0f–%.0f" (apply min (map :total-us abs)) (apply max (map :total-us abs))) "-")
                       (if (seq aas) (format "%.0f–%.0f" (apply min (map :total-us aas)) (apply max (map :total-us aas))) "-"))))
    (doseq [[label runs] [["eaoff before" [eb]] ["eaoff after" [ea]] ["app before" abs] ["app after" aas]]
            r runs]
      (println "  " label (:machine r)))))

(let [fx (fx-table)]
  (print-fx fx #{:effect :effect-preset} "effects and effect presets, sorted by the bytes gain" :gain)
  (print-fx fx #{:effect :effect-preset} "effects and effect presets, sorted by the µs gain" #(pct (:us-b %) (:us-a %)))
  (print-fx fx #{:generator} "generators" :gain)
  (println "\nmachines:")
  (doseq [m (:machines fx)] (println "  " m)))
(print-busy)
