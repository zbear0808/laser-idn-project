;; Tables of scratch/frames_on_shows.clj's runs, before against after.
;;   clj -M -i scratch/fos_report.clj <out.md> before-eaoff=<file> after-eaoff=<file> \
;;       before-zgcb=<file> after-zgcb=<file> before-zgc=<f1,f2,f3> after-zgc=<…> before-g1=<…> after-g1=<…>
;; Bytes from one run each (eaoff: escape analysis off, SerialGC; zgcb: the
;; app's flags); µs the median over rounds of each run's per-tick median.
(ns scratch.fos-report
  (:require [clojure.edn :as edn]
            [clojure.string :as str]))

(defn- load-run [path]
  (let [{:keys [meta results]} (edn/read-string (slurp path))]
    {:meta meta :by-key (into {} (map (fn [r] [[(:show r) (:map r) (:case r)] r])) results)
     :keys (mapv (fn [r] [(:show r) (:map r) (:case r)]) results)}))

(def ^:private args
  (into {} (for [a *command-line-args* :let [[k v] (str/split a #"=" 2)] :when v]
             [k (mapv load-run (str/split v #","))])))

(def ^:private out-file (first *command-line-args*))

(def ^:private shows ["destination" "item-zones" "selectors" "timeline" "preview" "starter" "zones"])

(defn- case-keys [run show alone?]
  (filterv (fn [[s _ c]] (and (= s show) (= alone? (not= c :all)))) (:keys run)))

(defn- mean [xs] (when (seq xs) (/ (reduce + xs) (double (count xs)))))

(defn- median [xs]
  (let [s (vec (sort xs)) n (count s)]
    (when (pos? n)
      (if (even? n) (/ (+ (s (dec (quot n 2))) (s (quot n 2))) 2.0) (double (s (quot n 2)))))))

(defn- value
  "The mean over ks of (f result) in run."
  [run ks f]
  (mean (map #(f (get-in run [:by-key %])) ks)))

(defn- pct [b a] (when (and b a (pos? b)) (* 100.0 (/ (- a b) b))))

(defn- fmt-pct [p] (if p (format "%+.1f %%" p) "?"))

(defn- kb [b] (format "%.1f" (/ b 1000.0)))

(defn- bytes-cell [before after ks part]
  (let [f #(get-in % [:bytes part])
        b (value (first before) ks f) a (value (first after) ks f)]
    (format "%s → %s (%s)" (kb b) (kb a) (fmt-pct (pct b a)))))

(defn- rounds
  "Per round: the mean over ks of each run's per-tick median µs of part."
  [runs ks part]
  (mapv (fn [run] (value run ks #(get-in % [:time part :median-us]))) runs))

(defn- us-cell [before after ks part]
  (let [b (rounds before ks part) a (rounds after ks part)
        mb (median b) ma (median a)]
    (format "%.0f → %.0f (%s)" mb ma (fmt-pct (pct mb ma)))))

(defn- us-spread [before after ks part]
  (let [b (rounds before ks part) a (rounds after ks part)]
    (format "%.0f–%.0f → %.0f–%.0f" (reduce min b) (reduce max b) (reduce min a) (reduce max a))))

(defn- groups
  "[label ks] for each show: a cue alone (the mean of its cues), then all at once."
  [run]
  (for [show shows
        alone? [true false]
        :let [ks (case-keys run show alone?)]
        :when (seq ks)]
    [(str show " · " (if alone?
                      (str "a cue alone (" (count ks) ")")
                      (if (= show "zones") "all 4 at once (5 maps)" (str "all " (count (:cells (get-in run [:by-key (first ks)]))) " at once"))))
     ks]))

(defn- points-cell [run ks]
  (format "%.0f / %.0f" (value run ks #(get-in % [:points :rendered])) (value run ks #(get-in % [:points :sent]))))

(defn- table [title header rows]
  (str "\n" title "\n\n| " (str/join " | " header) " |\n|" (str/join "|" (repeat (count header) "---")) "|\n"
       (str/join "\n" (map #(str "| " (str/join " | " %) " |") rows)) "\n"))

(defn- meta-line [label runs]
  (str "- " label ": " (str/join "; " (for [r runs :let [m (:meta r)]]
                                        (format "%s load %.1f→%.1f, %.0f s" (:tag m) (:load-start m) (:load-end m) (:wall-s m))))))

(defn- check-points
  "Do before and after render and send the same points in every case?"
  [b a]
  (let [diff (for [k (:keys (first b))
                   :let [pb (get-in (first b) [:by-key k :points]) pa (get-in (first a) [:by-key k :points])]
                   :when (not= pb pa)]
               k)]
    (if (seq diff) (str "points differ in " (vec diff)) (str "points identical in all " (count (:keys (first b))) " cases"))))

(defn -main []
  (let [be (args "before-eaoff") ae (args "after-eaoff")
        bz (args "before-zgcb") az (args "after-zgcb")
        bt {:zgc (args "before-zgc") :g1 (args "before-g1")}
        at {:zgc (args "after-zgc") :g1 (args "after-g1")}
        run0 (first be)
        gs (groups run0)
        parts [:render :engines :encode]
        sb (StringBuilder.)]
    (.append sb (str "# frames_on_shows: before (6e4c7854) → after (b3a22dc8)\n\n" (check-points be ae) "\n\n"
                     (meta-line "bytes, EA off + SerialGC" (concat be ae)) "\n"
                     (when bz (str (meta-line "bytes, app flags (ZGC)" (concat bz az)) "\n"))
                     (when (:zgc bt) (str (meta-line "times, ZGC" (interleave (:zgc bt) (:zgc at))) "\n"))
                     (when (:g1 bt) (str (meta-line "times, G1" (interleave (:g1 bt) (:g1 at))) "\n"))))
    (.append sb (table "## Bytes a tick, EA off + SerialGC (kB = 1,000 B), before → after"
                       ["show · case" "pts rendered / sent" "render" "engines" "encode" "all three"]
                       (for [[label ks] gs]
                         (concat [label (points-cell run0 ks)] (map #(bytes-cell be ae ks %) (conj parts :total))))))
    (when bz
      (.append sb (table "## Bytes a tick, app flags (ZGC, EA on), before → after"
                         ["show · case" "render" "engines" "encode" "all three"]
                         (for [[label ks] gs]
                           (concat [label] (map #(bytes-cell bz az ks %) (conj parts :total)))))))
    (doseq [gc [:zgc :g1] :when (gc bt)]
      (.append sb (table (str "## Bytes a tick, " (name gc) " timed rounds (EA on): each round's, before → after")
                         ["show · case" "render" "engines" "encode" "all three"]
                         (for [[label ks] gs]
                           (concat [label]
                                   (for [part (conj parts :total)
                                         :let [f #(get-in % [:bytes part])
                                               b (map #(value % ks f) (gc bt)) a (map #(value % ks f) (gc at))]]
                                     (str (str/join "/" (map kb b)) " → " (str/join "/" (map kb a))
                                          " (" (fmt-pct (pct (median b) (median a))) ")")))))))
    (doseq [gc [:zgc :g1] :when (gc bt)]
      (.append sb (table (str "## µs a tick, " (name gc) ", median of " (count (gc bt)) " rounds' medians, before → after")
                         ["show · case" "render" "engines" "encode" "all three"]
                         (for [[label ks] gs]
                           (concat [label] (map #(us-cell (gc bt) (gc at) ks %) (conj parts :total))))))
      (.append sb (table (str "## µs a tick, " (name gc) ": the rounds' range, before → after")
                         ["show · case" "render" "engines" "encode" "all three"]
                         (for [[label ks] gs]
                           (concat [label] (map #(us-spread (gc bt) (gc at) ks %) (conj parts :total)))))))
    (.append sb (table "## Every case: EA-off bytes, and µs (median of rounds) under ZGC and G1, before → after"
                       ["show" "map" "case" "pts rendered / sent" "render kB" "engines kB" "encode kB"
                        "render µs ZGC" "engines µs ZGC" "encode µs ZGC" "render µs G1" "engines µs G1" "encode µs G1"]
                       (for [k (:keys run0)
                             :let [ks [k]]]
                         (concat (map #(if (keyword? %) (name %) (str %)) k) [(points-cell run0 ks)]
                                 (map #(bytes-cell be ae ks %) parts)
                                 (if (:zgc bt) (map #(us-cell (:zgc bt) (:zgc at) ks %) parts) ["" "" ""])
                                 (if (:g1 bt) (map #(us-cell (:g1 bt) (:g1 at) ks %) parts) ["" "" ""])))))
    (spit out-file (str sb))
    (println (str sb))))

(-main)
