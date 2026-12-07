;; Compare two p2_probe outputs: every frame digest and error count, and the
;; whole frames with = and bit for bit.
;;   clj -M:mac-arm:dev -i scratch/p2_compare.clj scratch/before.edn scratch/after.edn
(ns p2-compare
  (:require [clojure.edn :as edn]))

(defn- read-out [f] (edn/read-string {:readers {}} (slurp f)))

(defn- bits [frame]
  (mapv (fn [pt] (mapv #(if (instance? Double %) (Double/doubleToRawLongBits %) [(class %) %]) pt)) frame))

(let [[a b] *command-line-args*
      x (read-out a)
      y (read-out b)
      fx (:frames x) fy (:frames y)
      wx (:whole x) wy (:whole y)
      digest-diffs (remove #(= (get fx %) (get fy %)) (distinct (concat (keys fx) (keys fy))))
      whole-keys (distinct (concat (keys wx) (keys wy)))
      not= (remove #(= (get wx %) (get wy %)) whole-keys)
      bit-diffs (remove #(= (bits (get wx %)) (bits (get wy %))) whole-keys)]
  (println "frame cases" (count fx) "/" (count fy) ", digests or errors differing:" (count digest-diffs))
  (doseq [k (take 10 digest-diffs)] (println "  " (pr-str k) (get fx k) (get fy k)))
  (println "whole frames" (count wx) "/" (count wy) ", points" (reduce + (map count (vals wx)))
           ", not = :" (count not=) ", bits differing:" (count bit-diffs))
  (doseq [k (take 10 (distinct (concat not= bit-diffs)))] (println "  " (pr-str k)))
  (println "bytes:")
  (doseq [k (sort (distinct (concat (keys (:bytes x)) (keys (:bytes y)))))]
    (let [p (get (:bytes x) k) q (get (:bytes y) k)]
      (println (format "  %-18s %,12d -> %,12d  %+6.1f %%" (name k) p q (* 100.0 (/ (- q p) (double p)))))))
  (shutdown-agents)
  (System/exit 0))
