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
  [driver fps]
  (se/create-driver-engine driver {} (constantly stop-test-lit-frame) :id :stop-test :fps fps))

(defn- stop-test-pull-engine
  [rec]
  (se/create-driver-engine (:driver rec) {} (fn [_] stop-test-lit-frame) :id :stop-test :fps 60
                           :lead-ms-of (constantly 30)))

(defn- stop-test-shape
  [rec]
  (mapv (fn [[_ call :as c]] (if (= :lit call) (subvec c 0 2) c)) (stop-test-compact rec)))

(defn- stop-test-stopper ^Thread [engine]
  (doto (Thread. ^Runnable #(se/stop-all! [engine]) "output-lifecycle") (.start)))

(defn- stop-test-across-stop!
  [{:keys [make-rec make-engine after-sends hold-until]}]
  (let [armed (atom (nil? after-sends))
        held (promise)
        refs (promise)
        hold! (fn []
                (when (compare-and-set! armed true false)
                  (deliver held true)
                  (let [{:keys [rec engine]} @refs]
                    (wait/until #(hold-until rec engine) {:timeout-ms 3000}))
                  true))
        rec (make-rec hold!)
        engine (make-engine rec)
        ^Thread thread (do (deliver refs {:rec rec :engine engine})
                           (se/start! engine)
                           @(:thread engine))]
    (try
      (when after-sends
        (is (wait/until #(<= (long after-sends) (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (reset! armed true))
      (is (deref held 2000 false) "a driver call is under way at the stop")
      (.join (stop-test-stopper engine) 3000)
      (.join thread 3000)
      (is (not (.isAlive thread)))
      rec
      (finally
        (se/stop-all! [engine])
        (output-errors/clear!)))))

(defn- stop-test-stopped? [_rec engine]
  (not (se/running? engine)))

(defn- stop-test-closed? [rec _engine]
  (boolean (some #(= :close (first %)) @(:calls rec))))

(defn- stop-test-push [fps]
  (fn [rec] (stop-test-engine (:driver rec) fps)))

(deftest a-tail-send-that-throws-ends-the-tail-test
  (testing "C-13: the tail's first [] throws, so the tail ends there and the close follows it, owed nothing more"
    (let [rec (rd/recording-driver {:result (fn [frame]
                                              (when (zero? (count frame))
                                                (throw (ex-info "test: the tail's [] fails" {})))
                                              nil)})
          engine (se/start! (stop-test-engine (:driver rec) 60))]
      (try
        (is (wait/until #(<= 3 (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (.join (stop-test-stopper engine) 3000)
        (is (= [[0 :open] [0 :lit] [0 :dark] [0 :close]] (stop-test-shape rec)) "one [], the one that threw")
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))

(defn- stop-test-lit-send-throws
  [data]
  (fn [hold!]
    (rd/recording-driver {:result (fn [frame]
                                    (when (and (pos? (count frame)) (hold!))
                                      (throw (ex-info "test: the send fails after Stop" data)))
                                    nil)})))

(defn- stop-test-ready-throws
  [hold!]
  (let [throw-next (atom false)]
    (rd/recording-driver {:ready (fn []
                                   (when (hold!) (reset! throw-next true))
                                   true)
                          :fail-ready? (fn [_] (compare-and-set! throw-next true false))})))

(defn- stop-test-buffer-state
  [answer-held]
  (fn [hold!]
    (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                          :buffer-state (fn [answer _] (if (hold!) (answer-held answer) answer))})))

(deftest a-driver-call-under-way-across-stop-test
  (doseq [[why join-ms expected opts]
          [["C-13: a lit send throws: the tail still goes, three [] before the close"
            se/STOP_JOIN_MS [[0 :open] [0 :lit] [0 :dark 3] [0 :close]]
            {:make-rec (stop-test-lit-send-throws {}) :make-engine (stop-test-push 5)
             :after-sends 2 :hold-until stop-test-stopped?}]
           ["C-13: the session's first lit send throws: no send ever returned, and the tail still goes"
            se/STOP_JOIN_MS [[0 :open] [0 :lit] [0 :dark 3] [0 :close]]
            {:make-rec (stop-test-lit-send-throws {}) :make-engine (stop-test-push 5)
             :hold-until stop-test-stopped?}]
           ["C-13: a device-paced :ready? throws once: the tail still goes"
            se/STOP_JOIN_MS [[0 :open] [0 :lit] [0 :dark 3] [0 :close]]
            {:make-rec stop-test-ready-throws :make-engine (stop-test-push 60)
             :after-sends 3 :hold-until stop-test-stopped?}]
           ["C-13: a :buffer-state throws: the tail still goes"
            se/STOP_JOIN_MS [[0 :open] [0 :session-info] [0 :lit] [0 :dark 3] [0 :close]]
            {:make-rec (stop-test-buffer-state (fn [_] (throw (ex-info "test: :buffer-state fails after Stop" {}))))
             :make-engine stop-test-pull-engine :after-sends 3 :hold-until stop-test-stopped?}]
           ["C-8: a lit send throws {:reopen? true}: no [] follows"
            se/STOP_JOIN_MS [[0 :open] [0 :lit] [0 :close]]
            {:make-rec (stop-test-lit-send-throws {:reopen? true}) :make-engine (stop-test-push 5)
             :after-sends 2 :hold-until stop-test-stopped?}]
           ["C-3: a :buffer-state outlasts the join, and says the queue is empty once the session is closed: nothing is sent"
            200 [[0 :open] [0 :session-info] [0 :lit] [0 :close]]
            {:make-rec (stop-test-buffer-state #(assoc % :queued-points 0))
             :make-engine stop-test-pull-engine :after-sends 3 :hold-until stop-test-closed?}]]]
    (testing why
      (with-redefs [se/STOP_JOIN_MS join-ms]
        (let [rec (stop-test-across-stop! opts)]
          (is (= expected (stop-test-shape rec)))
          (is (= {0 {:closes 1}} (rd/sessions rec))))))))
