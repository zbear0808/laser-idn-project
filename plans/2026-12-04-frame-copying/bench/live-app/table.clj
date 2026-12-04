;; A compact before -> after table of probe-framegen.clj's rounds.
;; From fcb3-after/scratch: clojure -J-Drounds=3,4,5,6 -M table.clj
(require '[clojure.edn :as edn]
         '[clojure.java.io :as io]
         '[clojure.string :as str])

(def root "/Users/zubair/.paseo/worktrees/10kfsslo/")

(defn result [side round]
  (edn/read-string (slurp (io/file (str root "fcb3-" side "/debug-output/framegen-" side "-r" round ".edn")))))

(defn windows [res]
  (into {} (for [{:keys [show windows]} (:results res) w windows]
             [[show (or (:projector-id w) :render)] w])))

(defn n0 [x] (if (nil? x) "-" (format "%.0f" (double x))))
(defn d3 [m] (str (n0 (:avg m)) "/" (n0 (:p95 m)) "/" (n0 (:max m))))
(defn gc-ms [w] (+ (get-in w [:gc "ZGC Minor Cycles" :ms] 0) (get-in w [:gc "ZGC Major Cycles" :ms] 0)))
(defn gc-p [w] (+ (get-in w [:gc "ZGC Minor Pauses" :count] 0) (get-in w [:gc "ZGC Major Pauses" :count] 0)))
(defn ba [f b a] (str (f b) " → " (f a)))

(def rs (map parse-long (str/split (System/getProperty "rounds" "3,4,5,6") #",")))

(println "| r | show, laser | render µs avg/p95/max | IDN µs avg/p95/max | fps | MB/s all (no FX) | GC cycle ms (pauses) |")
(println "|---|---|---|---|---|---|---|")
(doseq [r rs
        :let [b (windows (result "before" r)) a (windows (result "after" r))]
        show ["zones" "starter"]
        k [:render :p1 :p2]
        :let [wb (b [show k]) wa (a [show k])]]
  (println (str "| " r " | " show " " (name k)
                " | " (ba #(d3 (:render-us %)) wb wa)
                " | " (if (= k :render) "-" (ba #(d3 (:idn-us %)) wb wa))
                " | " (if (= k :render) "-" (ba #(get-in % [:watch :fps]) wb wa))
                " | " (ba #(str (n0 (:alloc-mb-s %)) " (" (:alloc-mb-s-without-fx %) ")") wb wa)
                " | " (ba #(str (gc-ms %) " (" (gc-p %) ")") wb wa) " |")))
