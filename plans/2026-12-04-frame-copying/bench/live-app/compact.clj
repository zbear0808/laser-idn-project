;; The reply's compact table: per round and show, before -> after.
;; From fcb3-after/scratch: clojure -J-Drounds=3,4,5,6 -M compact.clj
(require '[clojure.edn :as edn]
         '[clojure.string :as str])

(def root "/Users/zubair/.paseo/worktrees/10kfsslo/")
(defn res [side r] (edn/read-string (slurp (str root "fcb3-" side "/debug-output/framegen-" side "-r" r ".edn"))))
(defn ws [x] (into {} (for [{:keys [show windows]} (:results x) w windows] [[show (or (:projector-id w) :render)] w])))
(defn n0 [x] (format "%.0f" (double x)))
(defn median [xs] (let [v (vec (sort xs)) n (count v)]
                    (if (odd? n) (v (quot n 2)) (/ (+ (v (dec (quot n 2))) (v (quot n 2))) 2.0))))
(defn gc-ms [w] (+ (get-in w [:gc "ZGC Minor Cycles" :ms] 0) (get-in w [:gc "ZGC Major Cycles" :ms] 0)))
(defn gc-p [w] (+ (get-in w [:gc "ZGC Minor Pauses" :count] 0) (get-in w [:gc "ZGC Major Pauses" :count] 0)))

(def cols
  [["render µs avg/p95/max" :render [[:render-us :avg] [:render-us :p95] [:render-us :max]] "/"]
   ["IDN L1" :p1 [[:idn-us :avg] [:idn-us :p95] [:idn-us :max]] "/"]
   ["IDN L2" :p2 [[:idn-us :avg] [:idn-us :p95] [:idn-us :max]] "/"]
   ["MB/s all (no FX), L1" :p1 [[:alloc-mb-s] [:alloc-mb-s-without-fx]] " / "]
   ["GC cycle ms (pauses), L1" :p1 [gc-ms gc-p] " / "]])

(defn cell [w paths sep]
  (str/join sep (map #(let [v (if (fn? %) (% w) (get-in w %))] (if (float? v) (if (< (double v) 100) (format "%.1f" (double v)) (n0 v)) (str v))) paths)))

(def rs (map parse-long (str/split (System/getProperty "rounds" "3,4,5,6") #",")))
(def data (into {} (for [r rs] [r [(ws (res "before" r)) (ws (res "after" r))]])))

(println (str "| r | show | " (str/join " | " (map first cols)) " |"))
(println (str "|" (str/join "|" (repeat (+ 2 (count cols)) "---")) "|"))
(doseq [show ["zones" "starter"] r rs
        :let [[b a] (data r)]]
  (println (str "| " r " | " show " | "
                (str/join " | " (for [[_ k paths sep] cols] (str (cell (b [show k]) paths sep) " → " (cell (a [show k]) paths sep))))
                " |")))
(doseq [show ["zones" "starter"]]
  (println (str "| med | " show " | "
                (str/join " | " (for [[_ k paths sep] cols]
                                  (let [m (fn [side] (str/join sep (for [p paths]
                                                                     (let [v (median (for [r rs] (let [w ((nth (data r) side) [show k])] (double (if (fn? p) (p w) (get-in w p))))))]
                                                                       (if (< v 100) (format "%.1f" v) (n0 v))))))]
                                    (str (m 0) " → " (m 1)))))
                " |")))
