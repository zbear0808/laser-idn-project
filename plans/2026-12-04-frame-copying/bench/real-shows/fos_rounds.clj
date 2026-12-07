;; Per round, for each show group: each part's bytes (kB) and median µs, so a
;; JVM's bytes (its JIT's escape analysis) can be set against its times.
;;   clj -M scratch/fos_rounds.clj <gc> <before files,…> <after files,…>
(ns scratch.fos-rounds
  (:require [clojure.edn :as edn]
            [clojure.string :as str]))

(defn- load-run [path]
  (let [{:keys [meta results]} (edn/read-string (slurp path))]
    {:meta meta :results results}))

(defn- mean [xs] (/ (reduce + xs) (double (count xs))))

(defn- group-of [r] (str (:show r) (if (= :all (:case r)) " all" " alone")))

(let [[gc bs as] *command-line-args*
      runs (concat (map #(vector "B" %) (str/split bs #",")) (map #(vector "A" %) (str/split as #",")))]
  (println gc "per round: kB / µs (median) for render, engines, encode")
  (doseq [g ["destination alone" "destination all" "starter alone" "starter all" "zones alone" "zones all" "preview all"]]
    (println g)
    (doseq [[side path] runs
            :let [{:keys [meta results]} (load-run path)
                  rs (filter #(= g (group-of %)) results)]]
      (println (format "  %s %-16s load %.1f  %s" side (:tag meta) (:load-start meta)
                       (str/join "  " (for [p [:render :engines :encode]]
                                        (format "%s %6.1f kB %6.1f µs" (name p)
                                                (/ (mean (map #(get-in % [:bytes p]) rs)) 1000.0)
                                                (mean (map #(get-in % [:time p :median-us]) rs))))))))))
