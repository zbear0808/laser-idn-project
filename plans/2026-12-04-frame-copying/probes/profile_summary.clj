;; Summarise a clj-async-profiler collapsed-stacks file (the .txt next to a
;; flamegraph): the top frames by self weight and, among this app's frames,
;; by inclusive weight; for an allocation profile, the allocated classes too
;; (the frames that end in "_[i]" or "_[k]"). Load it, then
;;   (perf.profile-summary/summary "<file>.txt" 20)
(ns perf.profile-summary
  (:require [clojure.string :as str]))

(defn- norm [frame]
  (-> frame
      (str/replace #"\$fn__\d+" "")
      (str/replace #"__\d+" "")
      (str/replace #"\.(invoke|invokeStatic|invokePrim|doInvoke|applyTo|applyToHelper)$" "")))

(defn summary [txt n]
  (let [parsed (keep (fn [^String l]
                       (let [i (.lastIndexOf l " ")]
                         (when (pos? i) [(str/split (subs l 0 i) #";") (Long/parseLong (str/trim (subs l (inc i))))])))
                     (str/split-lines (slurp txt)))
        total (double (reduce + (map second parsed)))
        self (reduce (fn [m [stack c]] (update m (norm (peek stack)) (fnil + 0) c)) {} parsed)
        ;; the frame under the allocated class: who allocates it
        alloc-site (reduce (fn [m [stack c]]
                             (let [top (peek stack)]
                               (if (re-find #"_\[[ik]\]$" top)
                                 (update m (str (norm (peek (pop stack))) " → " top) (fnil + 0) c)
                                 m)))
                           {} parsed)
        incl (reduce (fn [m [stack c]] (reduce #(update %1 %2 (fnil + 0) c) m (distinct (map norm stack)))) {} parsed)
        pct (fn [[k v]] (format "%5.1f%%  %s" (* 100 (/ v total)) k))]
    {:samples (long total)
     :self-top (mapv pct (take n (sort-by (comp - val) self)))
     :alloc-sites (mapv pct (take n (sort-by (comp - val) alloc-site)))
     :inclusive-laser-show (mapv pct (take n (sort-by (comp - val) (filter #(re-find #"laser.show" (key %)) incl))))}))

(defn print-summary [txt n]
  (let [{:keys [samples self-top alloc-sites inclusive-laser-show]} (summary txt n)]
    (println "samples" samples "in" txt)
    (println "-- self:")
    (run! println self-top)
    (when (seq alloc-sites)
      (println "-- allocation sites (caller → class):")
      (run! println alloc-sites))
    (println "-- inclusive, this app's frames:")
    (run! println inclusive-laser-show)))
