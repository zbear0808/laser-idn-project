(ns render-cadence.compare
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.util Locale]
           [java.util.zip GZIPInputStream]))

(defn- trials [file]
  (with-open [r (io/reader (if (str/ends-with? file ".gz") (GZIPInputStream. (io/input-stream file)) (io/input-stream file)))]
    (mapv edn/read-string (line-seq r))))

(defn- clean [runs] (filter (comp empty? :other-busy-jvms) runs))

(defn- cells [legacy sweep]
  (let [pairs (vals (group-by (juxt :n :seed) (filter #(= 120 (:count %)) legacy)))
        paired (mapcat identity (filter #(and (= #{60 120} (set (map :hz %))) (= 2 (count %) (count (clean %)))) pairs))
        rate-grid (clean (filter #(= 64 (:count %)) sweep))]
    (assert (apply distinct? (map (juxt :rate :n :lead :hz :seed) rate-grid)))
    (group-by (juxt :experiment :rate :n :hz :lead)
              (concat (map #(assoc % :experiment "cadence" :rate 30000) paired)
                      (map #(assoc % :experiment "sweep") rate-grid)))))

(defn- fmt [x] (String/format Locale/ROOT "%.2f" (object-array [(double x)])))

(defn- stats [xs missed]
  (let [a (vec (sort xs)) n (+ (count a) missed)
        q (fn [p] (get a (dec (int (Math/ceil (* n (double p))))) :miss))]
    (mapv #(if (number? %) (fmt %) "MISS") [(first a) (q 0.50) (q 0.95) (q 0.99) (last a)])))

(defn- row [[exp rate n hz lead] runs path]
  (let [r (map #(get-in % [:data path]) runs)
        missed (reduce + (map :missed r)) samples (mapcat :samples r) gaps (mapcat :fifo-gaps r)
        dur (reduce + (map :elapsed r))]
    (assert (every? #(zero? (get % :rate-errors 0)) r))
    (assert (= (+ missed (count samples)) (reduce + (map :count runs))))
    (concat [exp (name path) rate (inc n) hz lead (count runs) (count samples) missed]
            (stats (map :wire-ms samples) missed) (stats (map :play-ms samples) missed)
            [(fmt (/ (reduce + (map :chunks r)) dur)) (fmt dur)
             (apply min (map #(get-in % [:chunk-size :p50]) r)) (apply max (map #(get-in % [:chunk-size :p50]) r))
             (reduce + (map :engine-underruns r)) (if (= path :fb3) (reduce + (map :usb-underruns runs)) "NA")
             (count gaps) (fmt (reduce max 0 gaps))])))

(defn- csv! [file header rows]
  (with-open [w (io/writer file)]
    (.write w (str header "\n"))
    (doseq [r rows] (.write w (str (str/join "," r) "\n")))))

(defn- timing-model [rate n]
  (let [t (/ (* 1000.0 n) rate) s (+ t 0.5)]
    (concat [rate n (fmt t) (fmt s)]
            (map fmt [25 (+ 25 (* 0.5 s)) (+ 25 s)])
            (if (< n 128) ["NA" "NA" "NA" "NA" "NA"] (map fmt [(* 2 t) (* 2.5 t) (* 3 t) (* 1.5 t) (* 3.5 t)])))))

(defn- comparison-md! [out groups]
  (with-open [w (io/writer (io/file out "comparison-table.md"))]
    (.write w "# Steady live cue changes: Laser Show loopback vs BEYOND scheduling models\n\nAll times are ms. Our columns are p50 / p95 of cue → estimated first changed point, using measured arrivals. BEYOND columns are calculated for *emitted* points, not measured on a projector. The conditional FB3 column assumes C = Q = one scan. Lead is 30 ms on our side unless noted; BEYOND FB4 looks ahead 25 ms. See [scope and source evidence](native-comparison.md), [uncut app statistics](app-timings.csv) and [native assumptions and sensitivity](beyond-model.csv).\n\n")
    (.write w "| kpps | Points¹ | Our lead | Clean runs | Our FB3 p50 / p95 | BEYOND FB3 scenario mean | Our FB4 p50 / p95 | BEYOND FB4 mean / worst phase |\n|---:|---:|---:|---:|---:|---:|---:|---:|\n")
    (doseq [rate [20000 30000 60000] points [100 250 383 500 1000 1500]
            lead (if (and (= rate 30000) (#{500 1500} points)) [30 25] [30])]
      (let [runs (get groups ["sweep" rate (dec points) 60 lead])
            play (fn [p] (if (seq runs)
                           (let [r (map #(get-in % [:data p]) runs)
                                 q (stats (map :play-ms (mapcat :samples r)) (reduce + (map :missed r)))]
                             (str (nth q 1) " / " (nth q 2))) "—"))
            m (vec (timing-model rate points))]
        (.write w (str "| " (str/join " | " [(quot rate 1000) points lead (count runs) (play :fb3) (m 8)
                                           (play :fb4) (str (m 5) " / " (m 6))]) " |\n"))))
    (.write w "\n¹ Requested circle length for our app; emitted length for the BEYOND calculation. At 20 kpps our 1,500-point source is fitted to 1,000. At short lengths, app repeats/FB3 padding and BEYOND minimum/transition settings can give different actual counts. Do not subtract these columns as a measured application advantage.\n")))

(let [[legacy sweep out] *command-line-args*
      groups (cells (trials legacy) (trials sweep))]
  (comparison-md! out groups)
  (csv! (io/file out "app-timings.csv")
        "experiment,device,pps,source_points,render_hz,lead_ms,runs,seen,missed,rx_min_hit,rx_p50,rx_p95,rx_p99,rx_max_hit,fifo_min_hit,fifo_p50,fifo_p95,fifo_p99,fifo_max_hit,arrivals_per_s,observed_s,smallest_run_median_chunk_pts,largest_run_median_chunk_pts,engine_underruns,fb3_mock_underruns,model_gaps,longest_model_gap_ms"
        (for [[k cases] (sort-by key groups) path [:fb3 :fb4]] (row k cases path)))
  (csv! (io/file out "beyond-model.csv")
        "pps,emitted_points,scan_ms,fb4_start_spacing_ms,fb4_best,fb4_mean,fb4_worst,fb3_if_QeqT_best,fb3_if_QeqT_mean,fb3_if_QeqT_worst,fb3_if_Qeq0_mean,fb3_if_Qeq2T_mean"
        (for [rate [20000 30000 60000] n [100 250 383 500 1000 1500]] (timing-model rate n))))
