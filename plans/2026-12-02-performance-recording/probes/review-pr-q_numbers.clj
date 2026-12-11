;; Review probe for plans/2026-12-02-performance-recording/01-quantize.md@e842569c (2026-12-03).
;; Run: clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/review-pr-q_numbers.clj
;; At 426648c2. Recomputes 01 §7's tables with the plan's rules written out here, and the
;; real model/move-clip and model/trim-end, and checks four float facts the plan leans on:
;;  A. Start only: writing the duration back as end' - start' changes it (so quantize-items
;;     must leave :timeline/duration alone when End is off, or when the end doesn't move).
;;  B. amount 0 with End on: (start + L) - start isn't always L.
;;  C. invariant 6 (starts keep their order) breaks with :pass at amount < 1.
;;  D. a pass end a hair past its grid line: without a tolerance the start lands on the end.
(require '[laser-show.timeline.model :as model])

(defn grid-line [b g] (* (Math/round (/ (double b) (double g))) (double g)))

(defn quantize-beat [b {:keys [grid amount]}]
  (let [q (grid-line b grid)]
    (if (== 1.0 amount) q (+ b (* amount (- q b))))))

(def eps 1e-9)

(defn next-line-after [s g]
  (* (inc (Math/floor (/ (+ s eps) g))) g))

(defn pass-start [b {:keys [grid amount pass] :as o}]
  (let [[ps pe] (:span pass)
        len (- pe ps)
        t (quantize-beat b o)
        inside? #(and (>= % (- ps eps)) (< % (- pe eps)))]
    (cond
      (inside? t) t
      (and (:loop? pass) (>= t (- pe eps)) (inside? (- t len))) (- t len)
      :else b)))

(defn quantize-span [[s e] {:keys [grid amount starts? ends? pass] :as o}]
  (let [s' (cond (not starts?) s pass (pass-start s o) :else (quantize-beat s o))
        e' (if ends?
             (let [q (grid-line e grid)
                   t (if (<= q (+ s' eps)) (next-line-after s' grid) q)]
               (if (== 1.0 amount) t (+ e (* amount (- t e)))))
             (+ s' (- e s)))]
    [s' e']))

(defn near? [a b] (< (Math/abs (- (double a) (double b))) 1e-9))

(println "quantize-beat rows (beat grid amount -> want):")
(doseq [[b g a want] [[12.10 0.25 1.0 12.0] [12.13 0.25 1.0 12.25] [12.10 0.25 0.5 12.05]
                      [0.05 1.0 1.0 0.0] [3.9 4.0 1.0 4.0] [12.125 0.25 1.0 12.25]
                      [0.4 (/ 1.0 3) 1.0 (/ 1.0 3)] [12.10 0.25 0.0 12.1]]]
  (let [got (quantize-beat b {:grid g :amount a})]
    (println " " b g a "->" got (if (near? got want) "ok" (str "WANT " want)))))

(println "quantize-span rows:")
(doseq [[span o want] [[[12.10 13.04] {:grid 0.25 :amount 1.0 :starts? true} [12.0 12.94]]
                       [[12.10 13.04] {:grid 0.25 :amount 1.0 :ends? true} [12.1 13.0]]
                       [[12.10 13.04] {:grid 0.25 :amount 1.0 :starts? true :ends? true} [12.0 13.0]]
                       [[12.00 12.10] {:grid 0.25 :amount 1.0 :ends? true} [12.0 12.25]]
                       [[12.05 12.10] {:grid 1.0 :amount 1.0 :starts? true :ends? true} [12.0 13.0]]
                       [[12.00 12.10] {:grid 0.25 :amount 0.5 :ends? true} [12.0 12.175]]
                       [[3.90 7.90] {:grid 1.0 :amount 0.5 :starts? true :ends? true} [3.95 7.95]]
                       [[0.05 0.30] {:grid 1.0 :amount 1.0 :starts? true} [0.0 0.25]]]]
  (let [got (quantize-span span o)]
    (println " " span (dissoc o :grid) "->" got (if (every? true? (map near? got want)) "ok" (str "WANT " want)))))

(println "pass rows (grid 0.25 unless given):")
(doseq [[pass g b want] [[{:span [0 16] :loop? true} 0.25 12.10 12.0]
                         [{:span [0 16] :loop? true} 0.25 15.85 15.75]
                         [{:span [0 16] :loop? true} 0.25 15.90 0.0]
                         [{:span [8 16] :loop? true} 0.25 15.95 8.0]
                         [{:span [0 17.9] :loop? false} 1.0 17.60 17.60]
                         [{:span [0.1 8] :loop? false} 0.25 0.11 0.11]
                         [{:span [18 24] :loop? false} 0.25 23.90 23.90]]]
  (let [got (pass-start b {:grid g :amount 1.0 :pass pass})]
    (println " " pass g b "->" got (if (near? got want) "ok" (str "WANT " want)))))

(println "the pass EDN: 3.92 ->" (pass-start 3.92 {:grid 0.25 :amount 1.0 :pass {:span [0.0 16.0] :loop? true}})
         "| 15.90 ->" (pass-start 15.90 {:grid 0.25 :amount 1.0 :pass {:span [0.0 16.0] :loop? true}}))
(println "02 §7.2's Record Quantization: 10.2 ->" (pass-start 10.2 {:grid 0.25 :amount 1.0 :pass {:span [8.0 16.0] :loop? false}})
         "| 8.5 ->" (pass-start 8.5 {:grid 0.25 :amount 1.0 :pass {:span [8.0 16.0] :loop? false}}))

(println "the op table with model/move-clip and model/trim-end (no snap):")
(let [v7c {:id :v7c :type :group :timeline/start 12.1 :timeline/duration 0.94
           :items [{:id :n1c :type :preset :timeline/start 12.1 :timeline/duration 0.5}]}
      p7c {:id :p7c :type :press :timeline/start 12.1 :timeline/duration 0.39}
      m1 {:id :m1 :type :preset :timeline/start 3.9 :timeline/duration 4.0}
      bk {:id :bk :type :blackout :timeline/start 12.1 :timeline/duration 2.0}
      start-only (fn [item o]
                   (let [s (:timeline/start item)
                         [s'] (quantize-span [s (model/clip-end item)] (assoc o :starts? true))]
                     (model/move-clip item (- s' s) nil)))
      both (fn [item o]
             (let [s (:timeline/start item)
                   [s' e'] (quantize-span [s (model/clip-end item)] (assoc o :starts? true :ends? true))]
               (model/trim-end (model/move-clip item (- s' s) nil) e' nil)))
      end-only (fn [item o]
                 (let [s (:timeline/start item)
                       [_ e'] (quantize-span [s (model/clip-end item)] (assoc o :ends? true))]
                   (model/trim-end item e' nil)))
      show (fn [label i] (println " " label (:id i) [(:timeline/start i) (model/clip-end i)]
                                  "dur" (:timeline/duration i)
                                  (if-let [c (first (:items i))] (str "child start " (:timeline/start c)) "")))]
  (show "start 0.25" (start-only v7c {:grid 0.25 :amount 1.0}))
  (show "start 0.25" (start-only p7c {:grid 0.25 :amount 1.0}))
  (show "start 4.0 " (start-only m1 {:grid 4.0 :amount 1.0}))
  (show "both 1.0 a0.5" (both m1 {:grid 1.0 :amount 0.5}))
  (show "end 0.25  " (end-only p7c {:grid 0.25 :amount 1.0}))
  (show "end 0.25  " (end-only v7c {:grid 0.25 :amount 1.0}))
  (show "both 0.25 " (both bk {:grid 0.25 :amount 1.0}))
  (show "handler: start 0.5" (start-only v7c {:grid 0.5 :amount 1.0}))
  (show "handler: start 0.5" (start-only p7c {:grid 0.5 :amount 1.0})))

(println "A. Start only, duration written back as end'-start':")
(let [moved (model/move-clip {:timeline/start 12.1 :timeline/duration 0.94} (- 12.0 12.1) nil)
      e' (+ 12.0 (- 13.04 12.1))
      back (model/trim-end moved (+ (:timeline/start moved) 0.94) nil)]
  (println "  move-clip keeps" (:timeline/duration moved) "; trim-end to start'+L gives" (:timeline/duration back)
           "; span-formula end" e')
  (let [rnd (java.util.Random. 7)
        n (count (for [_ (range 100000)
                       :let [s (* 64.0 (.nextDouble rnd)) l (+ 0.0625 (* 8.0 (.nextDouble rnd)))
                             s' (grid-line s 0.25)]
                       :when (not= l (- (+ s' l) s'))]
                   1))]
    (println "  (s'+L)-s' != L for" n "of 100000 random clips (grid 0.25)")))

(println "B. amount 0, End on: (s+L)-s != L for"
         (let [rnd (java.util.Random. 8)]
           (count (for [_ (range 100000)
                        :let [s (* 64.0 (.nextDouble rnd)) l (+ 0.0625 (* 8.0 (.nextDouble rnd)))]
                        :when (not= l (- (+ s l) s))]
                    1)))
         "of 100000 random clips")

(println "C. :pass at amount 0.5, span [0 17.79], grid 1: 17.55 ->"
         (pass-start 17.55 {:grid 1.0 :amount 0.5 :pass {:span [0 17.79] :loop? false}})
         "and 17.6 ->"
         (pass-start 17.6 {:grid 1.0 :amount 0.5 :pass {:span [0 17.79] :loop? false}}))

;; This pass-start has no max(s, ...): D's second number, 15.999999999, is why 01 §7's rule clamps the wrap to s.
(println "D. loop pass [16 24.000000001), 23.9 without the tolerance ->"
         (let [ps 16.0 pe 24.000000001 q (grid-line 23.9 0.25)] (if (and (>= q ps) (< q pe)) q :other))
         "; with it ->" (pass-start 23.9 {:grid 0.25 :amount 1.0 :pass {:span [16.0 24.000000001] :loop? true}}))

(shutdown-agents)
(System/exit 0)
