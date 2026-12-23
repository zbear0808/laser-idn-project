(ns laser-show.backend.streaming-engine-stop-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.frame :as frame]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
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

(defn- stop-test-stopped!
  [engine-ref]
  (wait/until #(not (se/running? @engine-ref)) {:timeout-ms 2000}))

(defn- stop-test-shape
  [rec]
  (mapv (fn [[_ call :as c]] (if (= :lit call) (subvec c 0 2) c)) (stop-test-compact rec)))

(defn- stop-test-park!
  [ms]
  (timing/park-until (+ (System/nanoTime) (timing/ms->nanos ms)) (constantly true)))

(defn- stop-test-stopper ^Thread [engine]
  (doto (Thread. ^Runnable #(se/stop-all! [engine]) "output-lifecycle") (.start)))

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
          engine (se/start! (stop-test-engine (:driver rec) 5))]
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

(deftest a-send-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: a lit send under way across Stop's CAS throws: the tail still goes, three [] before the close"
    (let [armed (atom false)
          held (promise)
          engine-ref (promise)
          rec (rd/recording-driver {:result (fn [frame]
                                              (when (and (pos? (count frame)) (compare-and-set! armed true false))
                                                (deliver held true)
                                                (stop-test-stopped! engine-ref)
                                                (throw (ex-info "test: the send fails after Stop" {})))
                                              nil)})
          engine (se/start! (stop-test-engine (:driver rec) 5))]
      (deliver engine-ref engine)
      (try
        (is (wait/until #(<= 2 (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (reset! armed true)
        (is (deref held 2000 false) "a lit send is under way")
        (.join (stop-test-stopper engine) 3000)
        (is (= [[0 :open] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec)))
        (is (= [] (rd/violations rec)))
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))

(deftest a-first-send-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: the session's first lit send, under way across Stop's CAS, throws: no send ever returned, and the tail still goes"
    (let [held (promise)
          engine-ref (promise)
          rec (rd/recording-driver {:result (fn [_]
                                              (when-not (realized? held)
                                                (deliver held true)
                                                (stop-test-stopped! engine-ref)
                                                (throw (ex-info "test: the first send fails after Stop" {})))
                                              nil)})
          engine (se/start! (stop-test-engine (:driver rec) 5))]
      (deliver engine-ref engine)
      (try
        (is (deref held 2000 false) "the first lit send is under way")
        (.join (stop-test-stopper engine) 3000)
        (is (= [[0 :open] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec)))
        (is (= [] (rd/violations rec)))
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))

(deftest a-ready-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: a device-paced :ready? under way across Stop's CAS throws once: the tail still goes"
    (let [armed (atom false)
          throw-next (atom false)
          held (promise)
          engine-ref (promise)
          rec (rd/recording-driver {:ready (fn []
                                             (when (compare-and-set! armed true false)
                                               (deliver held true)
                                               (stop-test-stopped! engine-ref)
                                               (reset! throw-next true))
                                             true)
                                    :fail-ready? (fn [_] (compare-and-set! throw-next true false))})
          engine (se/start! (stop-test-engine (:driver rec) 60))]
      (deliver engine-ref engine)
      (try
        (is (wait/until #(<= 3 (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (reset! armed true)
        (is (deref held 2000 false) "a :ready? is under way")
        (.join (stop-test-stopper engine) 3000)
        (is (= [[0 :open] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec)))
        (is (= [] (rd/violations rec)))
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))

(deftest a-buffer-state-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: a buffered driver's :buffer-state under way across Stop's CAS throws: the tail still goes"
    (let [armed (atom false)
          held (promise)
          engine-ref (promise)
          rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                    :buffer-state (fn [answer _]
                                                    (when (compare-and-set! armed true false)
                                                      (deliver held true)
                                                      (stop-test-stopped! engine-ref)
                                                      (throw (ex-info "test: :buffer-state fails after Stop" {})))
                                                    answer)})
          engine (se/start! (stop-test-pull-engine rec))]
      (deliver engine-ref engine)
      (try
        (is (wait/until #(<= 3 (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (reset! armed true)
        (is (deref held 2000 false) "a :buffer-state is under way")
        (.join (stop-test-stopper engine) 3000)
        (is (= [[0 :open] [0 :session-info] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec)))
        (is (= [] (rd/violations rec)))
        (finally
          (se/stop-all! [engine])
          (output-errors/clear!))))))

(deftest a-slow-on-error-past-the-close-sends-no-recovery-test
  (testing "C-3: a :ready? throws while running, and its :on-error outlasts Stop's join: no recovery [] goes to the closed session"
    (with-redefs [se/STOP_JOIN_MS 300]
      (let [armed (atom false)
            in-on-error (promise)
            rec (rd/recording-driver {:ready (constantly true) :fail-ready? (fn [_] @armed)})
            on-error (:on-error (:driver rec))
            driver (assoc (:driver rec) :on-error (fn [session ex]
                                                    (on-error session ex)
                                                    (when (compare-and-set! armed true false)
                                                      (deliver in-on-error true)
                                                      (stop-test-park! 800))))
            engine (se/start! (stop-test-engine driver 60))]
        (try
          (is (wait/until #(<= 3 (count (stop-test-sends rec))) {:timeout-ms 2000}))
          (let [thread ^Thread @(:thread engine)]
            (reset! armed true)
            (is (deref in-on-error 2000 false) "a slow :on-error is under way")
            (.join (stop-test-stopper engine) 3000)
            (is (= [0 :close] (peek (stop-test-compact rec))) "the stop gave up and closed under it")
            (.join thread 3000)
            (is (not (.isAlive thread))))
          (is (= [[0 :open] [0 :lit] [0 :on-error] [0 :close]] (stop-test-shape rec)))
          (is (= [] (rd/violations rec)))
          (finally
            (se/stop-all! [engine])
            (output-errors/clear!)))))))

(deftest a-reopen-throw-takes-the-session-at-once-test
  (testing "C-8: a {:reopen? true} send takes the session off the engine at the throw, before drop-session! closes it"
    (with-redefs [se/REOPEN_MS 5000]
      (let [armed (atom false)
            at-drop (promise)
            go-on (promise)
            rec (rd/recording-driver {:fail-send? (fn [_] (when (compare-and-set! armed true false) {:reopen? true}))})
            engine (stop-test-engine (:driver rec) 5)
            drop-session! @#'se/drop-session!]
        (with-redefs-fn {#'se/drop-session! (fn [& args]
                                              (deliver at-drop @(:session engine))
                                              (deref go-on 3000 nil)
                                              (apply drop-session! args))}
          (fn []
            (se/start! engine)
            (try
              (is (wait/until #(<= 2 (count (stop-test-sends rec))) {:timeout-ms 2000}))
              (reset! armed true)
              (is (= nil (deref at-drop 2000 ::never)) "the session was off the engine before drop-session!")
              (deliver go-on true)
              (is (wait/until #(= {0 {:closes 1}} (rd/sessions rec)) {:timeout-ms 2000}))
              (finally
                (deliver go-on true)
                (se/stop-all! [engine])
                (output-errors/clear!)))))
        (is (= [[0 :open] [0 :lit] [0 :close]] (stop-test-shape rec)))
        (is (= [] (rd/violations rec)))))))
