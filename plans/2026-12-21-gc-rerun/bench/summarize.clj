(ns jvm-flags-bench.summarize
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def ^:private arm-order ["base" "fixed4g" "pretouch" "tuned" "pause10" "zgc" "zgc1" "zgcsoft"])

(def ^:private pause-re
  #"^\[([\d.]+)s\]\[info\s*\]\[gc\s*\] GC\(\d+\) Pause (\w+)(?: \(([^)]*)\))?.* ([\d.]+)ms$")

(def ^:private safepoint-re
  #"^\[([\d.]+)s\]\[info\s*\]\[safepoint\s*\] Safepoint \"([^\"]+)\".*Total: (\d+) ns")

(defn- pause-kind
  [kind sub]
  (case kind
    "Young" (if (= "Mixed" sub) :mixed :young)
    "Full" :full
    :remark-cleanup))

(defn- in-window?
  [[t0 t1] t]
  (<= t0 t t1))

(defn- gc-log-metrics
  [file window]
  (let [lines (if (.exists (io/file file)) (str/split-lines (slurp file)) [])
        pauses (for [l lines
                     :let [[_ t kind sub ms] (re-find pause-re l)]
                     :when (and t (in-window? window (parse-double t)))]
                 {:kind (pause-kind kind sub) :ms (parse-double ms)})
        safepoints (for [l lines
                         :let [[_ t _ ns] (re-find safepoint-re l)]
                         :when (and t (in-window? window (parse-double t)))]
                     (/ (parse-long ns) 1e6))
        ms (map :ms pauses)
        by-kind (frequencies (map :kind pauses))]
    {:young (by-kind :young 0)
     :mixed (by-kind :mixed 0)
     :full (by-kind :full 0)
     :remark-cleanup (by-kind :remark-cleanup 0)
     :pause-total-ms (reduce + 0.0 ms)
     :pause-max-ms (reduce max 0.0 ms)
     :pauses-over-5ms (count (filter #(> % 5.0) ms))
     :pauses-over-10ms (count (filter #(> % 10.0) ms))
     :safepoint-max-ms (reduce max 0.0 safepoints)
     :safepoints-over-5ms (count (filter #(> % 5.0) safepoints))}))

(defn- load-run
  [machine-dir f]
  (let [doc (edn/read-string {:default tagged-literal} (slurp f))
        gc-file (io/file machine-dir "gc" (str (:tag doc) ".log"))]
    (assoc doc :gc-log (gc-log-metrics gc-file (:window-uptime-s doc)))))

(def ^:private rows
  [["ticks/s" :higher #(get-in % [:metrics :ticks-per-s])]
   ["tick p50 ms" :lower #(get-in % [:metrics :tick-ms :p50])]
   ["tick p99 ms" :lower #(get-in % [:metrics :tick-ms :p99])]
   ["tick p99.9 ms" :lower #(get-in % [:metrics :tick-ms :p999])]
   ["tick max ms" :lower #(get-in % [:metrics :tick-ms :max])]
   ["gap p50 ms" :none #(get-in % [:metrics :gap-ms :p50])]
   ["gap p99 ms" :lower #(get-in % [:metrics :gap-ms :p99])]
   ["gap p99.9 ms" :lower #(get-in % [:metrics :gap-ms :p999])]
   ["gap max ms" :lower #(get-in % [:metrics :gap-ms :max])]
   ["late >20 ms" :lower #(get-in % [:metrics :late-20ms])]
   ["late >33.3 ms" :lower #(get-in % [:metrics :late-33ms])]
   ["send fps min" :higher #(get-in % [:metrics :send-fps :min])]
   ["send fps median" :higher #(get-in % [:metrics :send-fps :median])]
   ["engine p95 µs" :lower #(get-in % [:metrics :engine-us :p95])]
   ["engine max µs" :lower #(get-in % [:metrics :engine-us :max])]
   ["GC young" :lower #(get-in % [:gc-log :young])]
   ["GC mixed" :lower #(get-in % [:gc-log :mixed])]
   ["GC full" :lower #(get-in % [:gc-log :full])]
   ["GC remark+cleanup" :lower #(get-in % [:gc-log :remark-cleanup])]
   ["GC pause total ms" :lower #(get-in % [:gc-log :pause-total-ms])]
   ["GC pause max ms" :lower #(get-in % [:gc-log :pause-max-ms])]
   ["GC pauses >5 ms" :lower #(get-in % [:gc-log :pauses-over-5ms])]
   ["GC pauses >10 ms" :lower #(get-in % [:gc-log :pauses-over-10ms])]
   ["safepoint max ms" :lower #(get-in % [:gc-log :safepoint-max-ms])]
   ["safepoints >5 ms" :lower #(get-in % [:gc-log :safepoints-over-5ms])]
   ["MXBean GC count" :lower #(reduce + (map :count (vals (get-in % [:metrics :gc-mxbean]))))]
   ["MXBean GC ms" :lower #(reduce + (map :time-ms (vals (get-in % [:metrics :gc-mxbean]))))]
   ["CPU process cores" :lower #(get-in % [:metrics :cpu-cores :process])]
   ["CPU GC+JIT cores" :lower #(get-in % [:metrics :cpu-cores :jvm-own])]
   ["RSS MB" :none :rss-mb]
   ["heap committed MB" :none #(get-in % [:heap :committed-mb])]])

(defn- median
  [xs]
  (let [v (vec (sort xs))
        n (count v)]
    (when (pos? n)
      (if (odd? n)
        (nth v (quot n 2))
        (/ (+ (nth v (dec (quot n 2))) (nth v (quot n 2))) 2.0)))))

(defn- fmt
  [x]
  (cond
    (nil? x) "-"
    (integer? x) (str x)
    (< (abs (double x)) 10) (format "%.2f" (double x))
    (< (abs (double x)) 1000) (format "%.1f" (double x))
    :else (format "%.0f" (double x))))

(defn- cell
  [xs]
  (if (seq xs)
    (str (fmt (median xs)) " (" (fmt (apply min xs)) "–" (fmt (apply max xs)) ")")
    "-"))

(defn- better?
  [dir x ref]
  (case dir
    :lower (< x ref)
    :higher (> x ref)
    false))

(defn- delta-cell
  [dir base-xs xs]
  (if (and (seq base-xs) (seq xs))
    (let [bm (double (median base-xs))
          m (double (median xs))
          d (- m bm)
          pct (when-not (zero? bm) (* 100.0 (/ d bm)))
          k (count (filter #(better? dir (double %) bm) xs))
          lo (apply min base-xs)
          hi (apply max base-xs)
          tag (case dir
                :lower (cond (and (>= k (- (count xs) 1)) (< m lo)) " **better**"
                             (and (<= k 1) (> m hi)) " **worse**"
                             :else "")
                :higher (cond (and (>= k (- (count xs) 1)) (> m hi)) " **better**"
                              (and (<= k 1) (< m lo)) " **worse**"
                              :else "")
                "")]
      (str (if (neg? d) "" "+") (fmt d)
           (when pct (format " (%+.0f%%)" pct))
           (when-not (= :none dir) (str " " k "/" (count xs)))
           tag))
    "-"))

(defn- table
  [runs]
  (let [by-arm (group-by :arm runs)
        arms (filter by-arm (concat arm-order (sort (remove (set arm-order) (keys by-arm)))))
        values (fn [arm f] (vec (keep f (get by-arm arm))))]
    (str/join
     "\n"
     (concat
      [(str "| metric | " (str/join " | " (map #(str % " (" (count (by-arm %)) ")") arms)) " |")
       (str "|---|" (str/join "|" (repeat (count arms) "---")) "|")]
      (for [[label _ f] rows]
        (str "| " label " | " (str/join " | " (map #(cell (values % f)) arms)) " |"))
      [""
       (str "Δ vs base median, and how many reps beat base's median (**better**/**worse**: all or all but one rep on that side, and the arm's median outside base's whole range)")
       ""
       (str "| metric | " (str/join " | " (rest arms)) " |")
       (str "|---|" (str/join "|" (repeat (dec (count arms)) "---")) "|")]
      (for [[label dir f] rows]
        (str "| " label " | "
             (str/join " | " (map #(delta-cell dir (values "base" f) (values % f)) (rest arms)))
             " |"))))))

(defn- summarize-machine
  [^java.io.File machine-dir]
  (let [files (sort (filter #(str/ends-with? (.getName ^java.io.File %) ".edn")
                            (.listFiles (io/file machine-dir "raw"))))
        runs (mapv #(load-run machine-dir %) files)
        not-ok (filter (complement :ok?) runs)
        busy (filter #(or (seq (:busy-start %)) (seq (:busy-end %))) runs)]
    (str "## " (.getName machine-dir) "\n\n"
         (count runs) " runs; not ok: " (if (seq not-ok) (str/join ", " (map :tag not-ok)) "none")
         "; a busy JVM in the probe's own ps check at start or end: "
         (if (seq busy) (str/join ", " (map #(str (:tag %) " " (pr-str (:busy-start %)) "/" (pr-str (:busy-end %))) busy)) "none")
         "\n\n"
         (str/join "\n\n"
                   (for [[n rs] (sort-by key (group-by :n runs))]
                     (str "### n" n " (" (:measure-s (first rs)) " s measured, " (:warm-s (first rs)) " s warm)\n\n" (table rs)))))))

(defn -main
  [& dirs]
  (println (str/join "\n\n" (map #(summarize-machine (io/file %)) dirs))))

(apply -main *command-line-args*)
