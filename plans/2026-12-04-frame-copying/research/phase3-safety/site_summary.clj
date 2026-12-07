;; Attribute an allocation profile's samples (clj-async-profiler collapsed
;; stacks) to the innermost frame of laser-show.animation.safety (or the
;; scratch prototype) in each stack, with the class allocated: which
;; safety.clj function allocates what. Load, then (site-summary "<f>.txt" 30).
(ns perf.site-summary
  (:require [clojure.string :as str]))

(defn- norm [frame]
  (-> frame
      (str/replace #"\$fn__\d+" "\\$fn")
      (str/replace #"__\d+" "")
      (str/replace #"\.(invoke|invokeStatic|invokePrim|doInvoke|applyTo|applyToHelper)$" "")))

(defn site-summary [txt n]
  (let [parsed (keep (fn [^String l]
                       (let [i (.lastIndexOf l " ")]
                         (when (pos? i) [(str/split (subs l 0 i) #";") (Long/parseLong (str/trim (subs l (inc i))))])))
                     (str/split-lines (slurp txt)))
        total (double (reduce + (map second parsed)))
        safety? #(re-find #"animation/safety\$|safety_new\$" %)
        site (fn [stack]
               (let [cls (peek stack)
                     frames (pop stack)
                     inner (last (filter safety? frames))
                     ;; the frame just under the safety frame: what it called
                     callee (when inner
                              (let [i (.lastIndexOf ^java.util.List frames inner)]
                                (when (< (inc i) (count frames)) (norm (nth frames (inc i))))))]
                 [(if inner (norm inner) "(outside safety)") callee (str/replace cls #"_\[[ik]\]$" "")]))
        by-fn (reduce (fn [m [stack c]] (update m (first (site stack)) (fnil + 0) c)) {} parsed)
        by-site (reduce (fn [m [stack c]] (update m (site stack) (fnil + 0) c)) {} parsed)
        pct (fn [v] (* 100.0 (/ v total)))]
    (println "samples" (long total) "in" txt)
    (println "-- by the innermost safety function (self):")
    (doseq [[k v] (take n (sort-by (comp - val) by-fn))]
      (println (format "%5.1f%%  %s" (pct v) k)))
    (println "-- by safety function → what it called → class:")
    (doseq [[[f callee cls] v] (take n (sort-by (comp - val) by-site))]
      (println (format "%5.1f%%  %s → %s → %s" (pct v) f callee cls)))))
