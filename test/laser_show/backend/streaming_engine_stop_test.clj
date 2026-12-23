(ns laser-show.backend.streaming-engine-stop-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.frame :as frame]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [laser-show.test-support.wait :as wait]))

(use-fixtures :each rd/keeps-the-contract)

(def ^:private stop-test-lit-frame (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]))

(defn- stop-test-sends [rec]
  (filterv #(= :send (first %)) @(:calls rec)))

(defn- stop-test-compact
  [rec]
  (->> @(:calls rec)
       (remove #(#{:status :ready?} (first %)))
       (map (fn [c] (let [s (:session (meta c))]
                      (if (= :send (first c)) [s (if (zero? (long (second c))) :dark :lit)] [s (first c)]))))
       (partition-by identity)
       (mapv (fn [run] (if (next run) (conj (first run) (count run)) (first run))))))

(defn- stop-test-engine
  [rec fps]
  (se/create-driver-engine (:driver rec) {} (constantly stop-test-lit-frame) :id :stop-test :fps fps))

(defn- stop-test-stopper ^Thread [engine]
  (doto (Thread. ^Runnable #(se/stop-all! [engine]) "output-lifecycle") (.start)))

(deftest a-tail-send-that-throws-ends-the-tail-test
  (testing "C-13: the tail's first [] throws, so the tail ends there and the close follows it, owed nothing more"
    (let [rec (rd/recording-driver {:result (fn [frame]
                                              (when (zero? (count frame))
                                                (throw (ex-info "test: the tail's [] fails" {})))
                                              nil)})
          engine (se/start! (stop-test-engine rec 60))]
      (try
        (is (wait/until #(<= 3 (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (.join (stop-test-stopper engine) 3000)
        (let [[open lit dark close :as calls] (stop-test-compact rec)]
          (is (= 4 (count calls)) (pr-str calls))
          (is (= [0 :open] open))
          (is (= [0 :lit] (subvec lit 0 2)))
          (is (= [0 :dark] dark) "one [], the one that threw")
          (is (= [0 :close] close)))
        (is (= [] (rd/violations rec)))
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))

(deftest a-reopen-throw-after-stop-gets-no-tail-test
  (testing "C-8: a lit send under way across Stop's CAS throws {:reopen? true}: no [] follows, and the session is closed once"
    (let [armed (atom false)
          held (promise)
          engine-ref (promise)
          rec (rd/recording-driver {:result (fn [frame]
                                              (when (and (pos? (count frame)) (compare-and-set! armed true false))
                                                (deliver held true)
                                                (wait/until #(not (se/running? @engine-ref)) {:timeout-ms 2000})
                                                (throw (ex-info "test: the send asks to reopen after Stop" {:reopen? true})))
                                              nil)})
          engine (se/start! (stop-test-engine rec 5))]
      (deliver engine-ref engine)
      (try
        (is (wait/until #(<= 2 (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (reset! armed true)
        (is (deref held 2000 false) "a lit send is under way")
        (.join (stop-test-stopper engine) 3000)
        (let [[open lit close :as calls] (stop-test-compact rec)]
          (is (= 3 (count calls)) (pr-str calls))
          (is (= [0 :open] open))
          (is (= [0 :lit] (subvec lit 0 2)))
          (is (= [0 :close] close)))
        (is (= {0 {:closes 1}} (rd/sessions rec)))
        (is (= [] (rd/violations rec)))
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))
