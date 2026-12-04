(require '[clojure.edn :as edn])
(def root "/Users/zubair/.paseo/worktrees/10kfsslo/")
(defn res [side r] (edn/read-string (slurp (str root "fcb3-" side "/debug-output/framegen-" side "-r" r ".edn"))))
(defn ws [x] (into {} (for [{:keys [show windows]} (:results x) w windows] [[show (or (:projector-id w) :render)] w])))
(doseq [k [["zones" :render] ["zones" :p1] ["zones" :p2] ["starter" :render] ["starter" :p1] ["starter" :p2]]]
  (println k)
  (doseq [side ["before" "after"]]
    (let [rows (for [r (range 1 7) :let [w ((ws (res side r)) k)]]
                 [(:clock-kb-per-tick w) (:engine-kb-per-frame w)
                  (get-in w [:watch :violations]) (get-in w [:watch :status :fps]) (get-in w [:watch :status :load :reduced-pct])
                  (get-in w [:watch :status :load :points-in]) (:streaming-at-b? w) (:engines-at-b w)
                  (get-in w [:watch :points]) (get-in w [:watch :dropped])])]
      (println " " side "clockKB" (mapv first rows) "engKB" (mapv second rows))
      (println "    viol" (distinct (map #(nth % 2) rows)) "drawfps" (distinct (map #(nth % 3) rows)) "reduced%" (distinct (map #(nth % 4) rows))
               "pts-in" (distinct (map #(nth % 5) rows)) "streaming@b" (distinct (map #(nth % 6) rows)) "engines@b" (distinct (map #(nth % 7) rows))
               "points" (distinct (map #(nth % 8) rows)) "dropped" (distinct (map #(nth % 9) rows))))))
