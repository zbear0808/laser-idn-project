;; Ranges over rounds 3-6 of the FX thread's share, the GC beans and the fps, for the reply.
(require '[clojure.edn :as edn])
(def root "/Users/zubair/.paseo/worktrees/10kfsslo/")
(defn res [side r] (edn/read-string (slurp (str root "fcb3-" side "/debug-output/framegen-" side "-r" r ".edn"))))
(def ws (for [r [3 4 5 6] side ["before" "after"] {:keys [windows]} (:results (res side r)) w windows] w))
(defn rng [f] (let [v (keep f ws)] [(apply min v) (apply max v)]))
(println "fx MB/s" (rng #(get-in % [:threads :fx :alloc-mb-s])) "fx cpu%" (rng #(get-in % [:threads :fx :cpu-pct])))
(println "fx share %" (rng #(when-let [fx (get-in % [:threads :fx :alloc-mb-s])] (Math/round (* 100.0 (/ fx (:alloc-mb-s %)))))))
(println "clock cpu%" (rng #(get-in % [:threads :show-clock :cpu-pct])) "engine cpu%" (rng #(get-in % [:threads :engine :cpu-pct])))
(println "process cores" (rng :cpu-cores))
(doseq [b ["ZGC Minor Cycles" "ZGC Minor Pauses" "ZGC Major Cycles" "ZGC Major Pauses"]]
  (println b "count" (rng #(get-in % [:gc b :count])) "ms" (rng #(get-in % [:gc b :ms]))))
(println "fps" (rng #(get-in % [:watch :fps])) "draw fps" (rng #(get-in % [:watch :status :fps])))
(println "render n" (rng #(get-in % [:render-us :n])) "idn n" (rng #(get-in % [:idn-us :n])) "secs" (rng :secs))
