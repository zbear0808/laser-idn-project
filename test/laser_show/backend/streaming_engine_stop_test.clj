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

(defn- stop-test-park!
  [ms]
  (timing/park-until (+ (System/nanoTime) (timing/ms->nanos ms)) (constantly true)))

(defn- stop-test-shape
  [rec]
  (mapv (fn [[_ call :as c]] (if (= :lit call) (subvec c 0 2) c)) (stop-test-compact rec)))

(defn- stop-test-closed? [rec]
  (boolean (some #(= :close (first %)) @(:calls rec))))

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
        thread (do (deliver refs {:rec rec :engine engine})
                   (se/start! engine)
                   @(:thread engine))]
    (try
      (when after-sends
        (is (wait/until #(<= (long after-sends) (count (stop-test-sends rec))) {:timeout-ms 2000}))
        (reset! armed true))
      (is (deref held 2000 false) "a driver call is under way at the stop")
      (.join (stop-test-stopper engine) 3000)
      {:rec rec :stopped-at (System/nanoTime) :thread thread}
      (finally
        (se/stop-all! [engine])
        (output-errors/clear!)))))

(defn- stop-test-stopped? [_rec engine]
  (not (se/running? engine)))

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

(deftest a-reopen-throw-after-stop-gets-no-tail-test
  (testing "C-8: a lit send under way across Stop's CAS throws {:reopen? true}: no [] follows, and the session is closed once"
    (let [{:keys [rec]} (stop-test-across-stop! {:make-rec (stop-test-lit-send-throws {:reopen? true})
                                                 :make-engine (stop-test-push 5) :after-sends 2 :hold-until stop-test-stopped?})]
      (is (= [[0 :open] [0 :lit] [0 :close]] (stop-test-shape rec)))
      (is (= {0 {:closes 1}} (rd/sessions rec))))))

(deftest a-reopen-throw-after-stop-leaves-the-close-to-the-stop-test
  (testing "C-4: a send stuck at Stop throws {:reopen? true}; its :close! outlasts what is left of the join, and stop-all! still returns only after it"
    (with-redefs [se/STOP_JOIN_MS 300
                  se/CLOSE_MS 3000]
      (let [closed (promise)
            {:keys [rec stopped-at]}
            (stop-test-across-stop!
             {:make-rec (fn [hold!]
                          (rd/recording-driver {:block-close-ms 600
                                                :result (fn [frame]
                                                          (when (and (pos? (count frame)) (hold!))
                                                            (stop-test-park! 150)
                                                            (throw (ex-info "test: the send asks to reopen after Stop" {:reopen? true})))
                                                          nil)}))
              :make-engine (fn [rec]
                             (let [close! (:close! (:driver rec))]
                               (stop-test-engine (assoc (:driver rec) :close! (fn [session]
                                                                                (close! session)
                                                                                (deliver closed (System/nanoTime))))
                                                 5)))
              :after-sends 2
              :hold-until stop-test-stopped?})]
        (is (realized? closed) "the :close! had returned when stop-all! did")
        (is (<= (long (deref closed 0 Long/MAX_VALUE)) (long stopped-at)))
        (is (= [[0 :open] [0 :lit] [0 :close]] (stop-test-shape rec)))
        (is (= {0 {:closes 1}} (rd/sessions rec)))))))

(deftest a-reopen-throw-after-the-stop-gave-up-is-closed-once-test
  (testing "C-4: a lit send outlasts Stop's join, the stop closes the session under it, and then the send throws {:reopen? true}: nobody closes it again"
    (with-redefs [se/STOP_JOIN_MS 200]
      (let [{:keys [rec ^Thread thread]} (stop-test-across-stop! {:make-rec (stop-test-lit-send-throws {:reopen? true})
                                                                  :make-engine (stop-test-push 5) :after-sends 2
                                                                  :hold-until (fn [rec _] (stop-test-closed? rec))})]
        (.join thread 3000)
        (is (not (.isAlive thread)))
        (is (= [[0 :open] [0 :lit] [0 :close]] (stop-test-shape rec)))
        (is (= {0 {:closes 1}} (rd/sessions rec)))))))

(deftest a-send-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: a lit send under way across Stop's CAS throws: the tail still goes, three [] before the close"
    (let [{:keys [rec]} (stop-test-across-stop! {:make-rec (stop-test-lit-send-throws {})
                                                 :make-engine (stop-test-push 5) :after-sends 2 :hold-until stop-test-stopped?})]
      (is (= [[0 :open] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec))))))

(deftest a-first-send-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: the session's first lit send, under way across Stop's CAS, throws: no send ever returned, and the tail still goes"
    (let [{:keys [rec]} (stop-test-across-stop! {:make-rec (stop-test-lit-send-throws {})
                                                 :make-engine (stop-test-push 5) :hold-until stop-test-stopped?})]
      (is (= [[0 :open] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec))))))

(deftest a-ready-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: a device-paced :ready? under way across Stop's CAS throws once: the tail still goes"
    (let [throw-next (atom false)
          {:keys [rec]} (stop-test-across-stop!
                         {:make-rec (fn [hold!]
                                      (rd/recording-driver {:ready (fn []
                                                                     (when (hold!) (reset! throw-next true))
                                                                     true)
                                                            :fail-ready? (fn [_] (compare-and-set! throw-next true false))}))
                          :make-engine (stop-test-push 60) :after-sends 3 :hold-until stop-test-stopped?})]
      (is (= [[0 :open] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec))))))

(deftest a-buffer-state-that-throws-after-stop-gets-the-tail-test
  (testing "C-13: a buffered driver's :buffer-state under way across Stop's CAS throws: the tail still goes"
    (let [{:keys [rec]} (stop-test-across-stop!
                         {:make-rec (fn [hold!]
                                      (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                                            :buffer-state (fn [answer _]
                                                                            (when (hold!)
                                                                              (throw (ex-info "test: :buffer-state fails after Stop" {})))
                                                                            answer)}))
                          :make-engine stop-test-pull-engine :after-sends 3 :hold-until stop-test-stopped?})]
      (is (= [[0 :open] [0 :session-info] [0 :lit] [0 :dark 3] [0 :close]] (stop-test-shape rec))))))

(deftest a-slow-on-error-past-the-close-sends-no-recovery-test
  (testing "C-3: a :ready? throws while running, and its :on-error lasts until Stop has closed the session: no recovery [] goes to it"
    (with-redefs [se/STOP_JOIN_MS 300]
      (let [armed (atom false)
            in-on-error (promise)
            rec (rd/recording-driver {:ready (constantly true) :fail-ready? (fn [_] @armed)})
            on-error (:on-error (:driver rec))
            driver (assoc (:driver rec) :on-error (fn [session ex]
                                                    (on-error session ex)
                                                    (when (compare-and-set! armed true false)
                                                      (deliver in-on-error true)
                                                      (wait/until #(stop-test-closed? rec) {:timeout-ms 3000}))))
            engine (se/start! (stop-test-engine driver 60))]
        (try
          (is (wait/until #(<= 3 (count (stop-test-sends rec))) {:timeout-ms 2000}))
          (let [thread ^Thread @(:thread engine)]
            (reset! armed true)
            (is (deref in-on-error 2000 false) "a slow :on-error is under way")
            (.join (stop-test-stopper engine) 3000)
            (.join thread 3000)
            (is (not (.isAlive thread))))
          (is (= [[0 :open] [0 :lit] [0 :on-error] [0 :close]] (stop-test-shape rec)))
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
        (is (= [[0 :open] [0 :lit] [0 :close]] (stop-test-shape rec)))))))
