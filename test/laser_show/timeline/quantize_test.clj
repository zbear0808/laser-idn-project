(ns laser-show.timeline.quantize-test
  "laser-show.timeline.quantize: the tables of
   plans/2026-12-02-performance-recording/01-quantize.md@e842569c §7, then its invariants on seeded spans."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.quantize :as quantize])
  (:import [java.util Random]))

(defn- spans-close? [[a b] [c d]] (and (close? a c) (close? b d)))

(deftest same-beats-test
  (doseq [[a b want] [[0.25 0.25 true]
                      [(/ 1.0 3) 0.3333333333333333 true]
                      [1.0 (+ 1.0 1e-10) true]
                      [1.0 (+ 1.0 1e-8) false]
                      [4 4.0 true]
                      [0.25 0.125 false]
                      [nil 0.25 false]
                      [0.25 nil false]
                      [##NaN ##NaN false]]]
    (is (= want (quantize/same-beats? a b)) (pr-str [a b]))))

(deftest quantize-beat-examples-test
  (doseq [[beat grid amount want] [[12.10 0.25 1.0 12.0]
                                   [12.13 0.25 1.0 12.25]
                                   [12.10 0.25 0.5 12.05]
                                   [0.05 1.0 1.0 0.0]
                                   [3.9 4.0 1.0 4.0]
                                   [12.125 0.25 1.0 12.25]
                                   [0.4 (/ 1.0 3) 1.0 0.3333333333333333]
                                   [12.10 0.25 0.0 12.1]]]
    (let [got (quantize/quantize-beat beat {:grid grid :amount amount})]
      (if (== 1.0 amount)
        (is (= want got) (pr-str beat grid amount))
        (is (close? want got) (pr-str beat grid amount got))))))

(deftest quantize-span-examples-test
  (doseq [[span opts want] [[[12.10 13.04] {:starts? true} [12.00 12.94]]
                            [[12.10 13.04] {:ends? true} [12.10 13.00]]
                            [[12.10 13.04] {:starts? true :ends? true} [12.00 13.00]]
                            [[12.00 12.10] {:ends? true} [12.00 12.25]]
                            [[12.05 12.10] {:grid 1.0 :starts? true :ends? true} [12.00 13.00]]
                            [[12.00 12.10] {:amount 0.5 :ends? true} [12.00 12.175]]
                            [[3.90 7.90] {:grid 1.0 :amount 0.5 :starts? true :ends? true} [3.95 7.95]]
                            [[0.05 0.30] {:grid 1.0 :starts? true} [0.00 0.25]]]]
    (let [got (quantize/quantize-span span (merge {:grid 0.25 :amount 1.0} opts))]
      (is (spans-close? want got) (pr-str span opts got)))))

(deftest pass-rule-examples-test
  (doseq [[pass start want grid] [[{:span [0 16] :loop? true} 12.10 12.00]
                                  [{:span [0 16] :loop? true} 15.85 15.75]
                                  [{:span [0 16] :loop? true} 15.90 0.00]
                                  [{:span [8 16] :loop? true} 15.95 8.00]
                                  [{:span [16 24.0000000001] :loop? true} 23.90 16.00]
                                  [{:span [0 17.9] :loop? false} 17.60 17.60 1.0]
                                  [{:span [0.1 8] :loop? false} 0.11 0.11]
                                  [{:span [18 24] :loop? false} 23.90 23.90]]]
    (let [[s'] (quantize/quantize-span [start (+ start 0.3)]
                                       {:grid (or grid 0.25) :amount 0.5 :starts? false :ends? true :pass pass})]
      (is (close? want s') (pr-str pass start s'))))
  (testing "a pass moves the start only, whatever :amount, :starts? and :ends? say"
    (let [[s' e'] (quantize/quantize-span [12.1 13.04] {:grid 0.25 :amount 0.5 :ends? true :pass {:span [0 16]}})]
      (is (= 12.0 s'))
      (is (close? 12.94 e')))))

(deftest grid-line-is-snap-test
  (let [rnd (Random. 7)
        grids (concat (map :beats quantize/grid-choices) [0.0625 0.03125 (/ 1.0 3) 0.7 1.5])]
    (dotimes [_ 10000]
      (let [b (* 64.0 (.nextDouble rnd))
            g (double (nth grids (.nextInt rnd (count grids))))
            oracle (* (Math/round (/ b g)) g)]
        (is (= oracle (quantize/grid-line b g)) (pr-str b g))
        (is (= (quantize/grid-line b g) (model/snap b {:enabled? true :value g})) (pr-str b g))))))

(deftest settings-test
  (is (= quantize/default-settings (quantize/normalize-settings nil)))
  (is (= 1.0 (:amount (quantize/normalize-settings {:amount 1.7}))))
  (is (= 0.0 (:amount (quantize/normalize-settings {:amount -0.2}))))
  (is (= 0.5 (:grid (quantize/normalize-settings {:grid 0.5}))))
  (is (= :current (:grid (quantize/normalize-settings {:grid :current}))))
  (is (= :current (:grid (quantize/normalize-settings {:grid 0}))))
  (is (= 0.25 (:record (quantize/normalize-settings {:record 0.25}))))
  (is (nil? (:record (quantize/normalize-settings {:record 0}))))
  (is (= 0.5 (quantize/resolve-grid :current 0.5)))
  (is (= 1.0 (quantize/resolve-grid 1.0 0.5)))
  (is (= "1/8T" (quantize/grid-label (/ 1.0 3))))
  (is (= "1/16" (quantize/grid-label 0.25)))
  (is (= "0.700" (quantize/grid-label 0.7))))

(defn- random-case [^Random rnd]
  (let [grids (mapv :beats quantize/grid-choices)
        grid (double (nth grids (.nextInt rnd (count grids))))
        start (* 32.0 (.nextDouble rnd))
        length (+ 0.0625 (* 8.0 (.nextDouble rnd)))
        amount (case (.nextInt rnd 4) 0 1.0 1 0.0 (.nextDouble rnd))
        pass (when (zero? (.nextInt rnd 4))
               (let [s (* 4.0 (.nextInt rnd 6))
                     e (+ s (* 4.0 (inc (.nextInt rnd 4))))]
                 {:span [s e] :loop? (.nextBoolean rnd)}))
        [starts? ends?] (case (.nextInt rnd 3) 0 [true false] 1 [false true] [true true])]
    {:span [start (+ start length)]
     :opts (cond-> {:grid grid :amount amount :starts? starts? :ends? ends?} pass (assoc :pass pass))}))

(defn- span-problems
  [{[start :as span] :span opts :opts} other-start]
  (let [{:keys [grid amount starts? pass]} opts
        [s' e' :as got] (quantize/quantize-span span opts)
        [o'] (quantize/quantize-span [other-start (+ other-start 1.0)] opts)
        again (quantize/quantize-span got opts)]
    (cond-> []
      (not (and (>= s' 0.0) (> e' s'))) (conj "3: start′ ≥ 0, end′ > start′")
      (and (not pass) starts?
           (> (Math/abs (- s' start)) (+ (* amount grid 0.5) 1e-9))) (conj "4: a start moves at most amount × grid ÷ 2")
      (and (not pass) starts? (== 1.0 amount) (not= s' (quantize/grid-line start grid))) (conj "5: on a line at amount 1")
      (and (not pass) (== 1.0 amount) (not (spans-close? again got))) (conj "5: a second run changes nothing")
      (and (not pass) (zero? amount) (not (spans-close? got span))) (conj "5: amount 0 changes nothing")
      (and (not pass) (<= start other-start) (> s' o')) (conj "6: starts keep their order")
      (and pass (let [[ps pe] (:span pass)]
                  (not (or (== s' start) (and (>= s' (- ps 1e-9)) (< s' pe))))))
      (conj "10: a pass start lands in [s, e) or stays"))))

(deftest quantize-span-properties-test
  (doseq [seed (walk/seeds "QUANTIZE_FUZZ" [1 2 3])]
    (let [rnd (Random. (long seed))]
      (dotimes [_ 1000]
        (let [c (random-case rnd)
              other (+ (first (:span c)) (* 2.0 (.nextDouble rnd)))
              problems (span-problems c other)]
          (is (empty? problems)
              (str "QUANTIZE_FUZZ_SEED=" seed " " (pr-str c) " other start " other ": " problems)))))))
