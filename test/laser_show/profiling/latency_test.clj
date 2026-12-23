(ns laser-show.profiling.latency-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.profiling.latency :as latency]
            [laser-show.test-support.walk :as walk])
  (:import [java.util Random]))

(def ^:private ms 1000000)

(def ^:private now (* 10000 ms))

(def ^:private window (* 1000 ms))

(defn- tick [n at-ms render-ms]
  {:tick n :at-ns (long (* at-ms ms)) :render-ns (long (* render-ms ms))})

(defn- send-at [n sent-ms frame-ms send-ms]
  {:tick n :taken-ns (long (* (- sent-ms frame-ms send-ms) ms))
   :frame-ns (long (* frame-ms ms)) :send-ns (long (* send-ms ms)) :sent-ns (long (* sent-ms ms))
   :queued-us nil})

(defn- taken-at [sample taken-ms]
  (assoc sample :taken-ns (long (* taken-ms ms))))

(defn- queued [sample queued-us]
  (assoc sample :queued-us queued-us))

(defn- ring [driver-id label projector-id & samples]
  {:driver-id driver-id :label label :projector-id projector-id :samples (vec samples)})

(defn- close? [a b]
  (< (Math/abs (- (double a) (double b))) 1e-6))

(deftest ms-text-test
  (is (= ["0.0" "0.4" "1.2" "15.0"] (map latency/ms-text [0 350 1200 15000]))))

(deftest summarize-examples-test
  (testing "no ticks, no sends: nothing to show"
    (is (nil? (latency/summarize [] [] now window))))
  (testing "ticks but nothing streaming: the render, and no output"
    (is (= {:render {:avg-us 2000.0 :p95-us 2000.0 :max-us 2000.0} :outputs []}
           (latency/summarize [(tick 7 9500 2.0)] [] now window))))
  (testing "one IDN send of tick 7: render 2.0 + frame 0.5 + send 0.3"
    (let [{[row] :outputs} (latency/summarize [(tick 7 9500 2.0)]
                                              [(ring :idn "IDN" :a (taken-at (send-at 7 9501 0.5 0.3) 9500.2))]
                                              now window)]
      (is (= [:idn "IDN" 1 1.0] ((juxt :driver-id :label :projectors :sends-per-s) row)))
      (is (close? 2800.0 (get-in row [:total :avg-us])))
      (is (close? 500.0 (:frame-us row)))
      (is (close? 300.0 (:send-us row)))
      (is (close? 2000.0 (:render-us row)))
      (is (close? 200.0 (:wait-us row)) "the tick waited 0.2 ms before its engine took it, not in the total")
      (is (nil? (:queued-us row)) "a push driver has no device queue")))
  (testing "two FB3 projectors, totals 3 and 5 ms: one FB3 row"
    (let [{[row] :outputs} (latency/summarize [(tick 1 9500 1.0)]
                                              [(ring :pangolin/fb3 "FB3" :a (queued (send-at 1 9600 1.0 1.0) 29000))
                                               (ring :pangolin/fb3 "FB3" :b (queued (send-at 1 9601 2.0 2.0) 31000))]
                                              now window)]
      (is (= 2 (:projectors row)))
      (is (close? 4000.0 (get-in row [:total :avg-us])))
      (is (close? 5000.0 (get-in row [:total :max-us])))
      (is (close? 30000.0 (:queued-us row)) "the device queues' average")))
  (testing "a send whose tick isn't kept, or that drew none, counts for nothing"
    (is (= [] (:outputs (latency/summarize [(tick 7 9500 2.0)]
                                           [(ring :idn "IDN" :a (send-at 6 9501 0.5 0.3) (send-at nil 9502 0.5 0.3))]
                                           now window)))))
  (testing "a send older than the window is left out; a driver with none left has no row"
    (is (= ["IDN"] (map :label (:outputs (latency/summarize [(tick 7 8990 2.0) (tick 8 9500 2.0)]
                                                            [(ring :pangolin/fb4 "FB4" :a (send-at 7 8995 0.5 0.3))
                                                             (ring :idn "IDN" :b (send-at 8 9501 0.5 0.3))]
                                                            now window))))))
  (testing "rows by label"
    (is (= ["FB3" "FB4" "IDN"]
           (map :label (:outputs (latency/summarize [(tick 1 9500 1.0)]
                                                    [(ring :idn "IDN" :a (send-at 1 9501 1 1))
                                                     (ring :pangolin/fb4 "FB4" :b (send-at 1 9501 1 1))
                                                     (ring :pangolin/fb3 "FB3" :c (send-at 1 9501 1 1))]
                                                    now window)))))))

(def ^:private drivers
  [[:idn "IDN"] [:pangolin/fb3 "FB3"] [:pangolin/fb4 "FB4"] [:lsps "LSPS"]])

(defn- rand-nth-of [^Random r xs]
  (nth xs (.nextInt r (count xs))))

(defn- random-steps
  [seed]
  (let [r (Random. seed)
        n (+ 1 (.nextInt r 60))]
    (vec (for [_ (range n)]
           (if (< (.nextDouble r) 0.3)
             [:tick (.nextInt r 20) (+ 8500.0 (* 1600.0 (.nextDouble r))) (* 10.0 (.nextDouble r))]
             [:send (rand-nth-of r (conj (vec (range 20)) nil)) (+ 8500.0 (* 1600.0 (.nextDouble r)))
              (* 5.0 (.nextDouble r)) (* 5.0 (.nextDouble r))
              (.nextInt r (count drivers)) (.nextInt r 3)
              (when (.nextBoolean r) (.nextInt r 60000))])))))

(defn- inputs
  [steps]
  (let [ticks (into [] (comp (filter #(= :tick (first %)))
                             (map (fn [[_ n at render]] (tick n at render)))
                             (map (fn [t] [(:tick t) t])))
                    steps)
        ticks (vals (into (sorted-map) ticks))
        rings (->> (filter #(= :send (first %)) steps)
                   (group-by (fn [[_ _ _ _ _ d p]] [d p]))
                   (map (fn [[[d p] sends]]
                          (let [[driver-id label] (nth drivers d)]
                            (apply ring driver-id label p
                                   (for [[_ n sent frame send _ _ q] sends]
                                     (queued (send-at n sent frame send) q)))))))]
    [(vec ticks) (vec rings)]))

(defn- violation
  [steps]
  (let [[ticks rings] (inputs steps)
        from (- now window)
        out (try (latency/summarize ticks rings now window)
                 (catch Throwable e {:threw (ex-message e)}))
        by-tick (into {} (map (juxt :tick identity)) ticks)
        counted (fn [driver-id]
                  (for [{d :driver-id :keys [samples]} rings :when (= d driver-id)
                        s samples :when (and (:tick s) (>= (:sent-ns s) from) (by-tick (:tick s)))]
                    s))]
    (cond
      (:threw out) {:threw (:threw out)}
      (and (nil? out) (some #(>= (:at-ns %) from) ticks)) {:nil-with-a-recent-tick true}
      out
      (some identity
            (concat
             [(when-not (= (map :label (:outputs out)) (sort (map :label (:outputs out)))) {:unsorted (map :label (:outputs out))})
              (when-not (apply distinct? nil (map :driver-id (:outputs out))) {:shared-driver (map :driver-id (:outputs out))})]
             (for [{:keys [driver-id total render-us frame-us send-us sends-per-s]} (:outputs out)]
               (let [n (count (counted driver-id))]
                 (cond
                   (zero? n) {:row-without-sends driver-id}
                   (not (close? sends-per-s (/ n (/ window 1e9)))) {:counted driver-id :sends-per-s sends-per-s :expected n}
                   (some #(< (:avg-us total) (- (double %) 1e-6)) [render-us frame-us send-us]) {:total-below-a-part driver-id}
                   (< (:max-us total) (- (:p95-us total) 1e-6)) {:max-below-p95 driver-id})))
             (for [[driver-id] drivers
                   :when (and (seq (counted driver-id)) (not (some #(= driver-id (:driver-id %)) (:outputs out))))]
               {:missing-row driver-id}))))))

(deftest summarize-invariants-test
  (doseq [seed (walk/seeds "LATENCY_FUZZ" (range 1 51))]
    (let [steps (random-steps seed)]
      (when (violation steps)
        (let [{:keys [steps failure]} (walk/shrink steps violation)]
          (is false (str "seed " seed ": " (pr-str failure) " from " (pr-str steps))))))))
