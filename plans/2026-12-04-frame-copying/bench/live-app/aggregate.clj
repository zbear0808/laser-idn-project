;; Summarise scratch/probe-framegen.clj's results: every round, before -> after.
;; From fcb3-after/scratch: clojure -M aggregate.clj
(require '[clojure.edn :as edn]
         '[clojure.java.io :as io]
         '[clojure.string :as str])

(def root "/Users/zubair/.paseo/worktrees/10kfsslo/")

(defn result [side round]
  (let [f (io/file (str root "fcb3-" side "/debug-output/framegen-" side "-r" round ".edn"))]
    (when (.exists f) (edn/read-string (slurp f)))))

(defn rounds []
  (->> (file-seq (io/file (str root "fcb3-after/debug-output")))
       (keep #(second (re-matches #"framegen-after-r(\d+)\.edn" (.getName ^java.io.File %))))
       (map parse-long) sort))

(defn windows [res]
  (into {} (for [{:keys [show windows]} (:results res)
                 w windows]
             [[show (or (:projector-id w) :render)] w])))

(defn gc-of [w]
  (let [g (:gc w)
        minor (get g "ZGC Minor Cycles") major (get g "ZGC Major Cycles")
        mp (get g "ZGC Minor Pauses") Mp (get g "ZGC Major Pauses")]
    (format "cyc %d/%dms p %d/%dms"
            (+ (:count minor 0) (:count major 0)) (+ (:ms minor 0) (:ms major 0))
            (+ (:count mp 0) (:count Mp 0)) (+ (:ms mp 0) (:ms Mp 0)))))

(defn d3 [m] (when m (format "%.0f/%.0f/%.0f" (double (:avg m)) (double (:p95 m)) (double (:max m)))))

(defn row [w]
  {:render (d3 (:render-us w))
   :idn (d3 (:idn-us w))
   :fps (get-in w [:watch :fps])
   :draw-fps (get-in w [:watch :status :fps])
   :viol (get-in w [:watch :violations])
   :pts (get-in w [:watch :points])
   :mb-s (:alloc-mb-s w)
   :mb-s-nofx (:alloc-mb-s-without-fx w)
   :clock-kb (:clock-kb-per-tick w)
   :clock-cpu (:clock-cpu-us-per-tick w)
   :eng-kb (:engine-kb-per-frame w)
   :eng-cpu (:engine-cpu-us-per-frame w)
   :fx (get-in w [:threads :fx])
   :cores (:cpu-cores w)
   :gc (gc-of w)})

(defn median [xs]
  (let [v (vec (sort (remove nil? xs)))]
    (when (seq v) (let [n (count v)] (if (odd? n) (v (quot n 2)) (/ (+ (v (dec (quot n 2))) (v (quot n 2))) 2.0))))))

(defn spread [xs]
  (let [v (sort (remove nil? xs))] (when (seq v) [(first v) (last v)])))

(def rs (let [only (some-> (System/getProperty "rounds") (str/split #",") (->> (map parse-long) set))]
          (cond->> (rounds) only (filter only))))

(doseq [r rs
        :let [b (windows (result "before" r)) a (windows (result "after" r))]]
  (println "\n=== round" r)
  (doseq [k (sort-by str (keys a))]
    (let [rb (row (b k)) ra (row (a k))]
      (println (pr-str k))
      (doseq [f [:render :idn :fps :draw-fps :viol :pts :mb-s :mb-s-nofx :clock-kb :clock-cpu :eng-kb :eng-cpu :fx :cores :gc]
              :when (or (some? (f rb)) (some? (f ra)))]
        (println (format "  %-10s %s -> %s" (name f) (pr-str (f rb)) (pr-str (f ra))))))))

(println "\n=== medians [min max] over rounds" (vec rs))
(let [all (for [r rs] [(windows (result "before" r)) (windows (result "after" r))])
      ks (sort-by str (keys (second (first all))))]
  (doseq [k ks]
    (println (pr-str k))
    (doseq [[label f] [["render avg" #(get-in % [:render-us :avg])] ["render p95" #(get-in % [:render-us :p95])]
                       ["render max" #(get-in % [:render-us :max])]
                       ["idn avg" #(get-in % [:idn-us :avg])] ["idn p95" #(get-in % [:idn-us :p95])]
                       ["idn max" #(get-in % [:idn-us :max])]
                       ["fps" #(get-in % [:watch :fps])]
                       ["MB/s" :alloc-mb-s] ["MB/s no FX" :alloc-mb-s-without-fx]
                       ["clock KB/tick" :clock-kb-per-tick] ["clock cpu us/tick" :clock-cpu-us-per-tick]
                       ["engine KB/frame" :engine-kb-per-frame] ["engine cpu us/frame" :engine-cpu-us-per-frame]
                       ["gc cycle ms" #(+ (get-in % [:gc "ZGC Minor Cycles" :ms] 0) (get-in % [:gc "ZGC Major Cycles" :ms] 0))]
                       ["gc cycles" #(+ (get-in % [:gc "ZGC Minor Cycles" :count] 0) (get-in % [:gc "ZGC Major Cycles" :count] 0))]
                       ["gc pause ms" #(+ (get-in % [:gc "ZGC Minor Pauses" :ms] 0) (get-in % [:gc "ZGC Major Pauses" :ms] 0))]]
            :let [bs (map #(some-> (get (first %) k) f) all)
                  as (map #(some-> (get (second %) k) f) all)]
            :when (some some? (concat bs as))]
      (println (format "  %-20s %s %s -> %s %s" label (median bs) (pr-str (spread bs)) (median as) (pr-str (spread as)))))))
