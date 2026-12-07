(ns laser-show.common.worker-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.common.worker :as worker])
  (:import [java.util.concurrent CountDownLatch ExecutorService Executors TimeUnit]))

(def ^:private ^:dynamic *worker-dedupe-binding* :root)

(defn- worker-dedupe-executor
  "A single-thread executor named thread-name, as the input owners make."
  [thread-name]
  #(Executors/newSingleThreadExecutor (worker/daemon-factory thread-name)))

(defn- worker-dedupe-run!
  "Run (f generation executor) on the worker under lock, refused as the
   owners refuse a closed runtime: f's result (from a promise), or
   ::refused."
  [!runtime lock make-executor f]
  (let [p (promise)]
    (if (locking lock
          (when-not (worker/closed? !runtime)
            (worker/execute! !runtime make-executor (fn [g e] (deliver p (f g e))))))
      (deref p 5000 ::timed-out)
      ::refused)))

(defn- worker-dedupe-release! [!runtime lock]
  (let [{:keys [executor]} (locking lock (worker/close! !runtime))]
    (worker/stop! executor 1000 (fn []))))

(deftest daemon-factory-names-a-daemon-thread-test
  (let [t (.newThread (worker/daemon-factory "worker-test") ^Runnable (fn []))]
    (is (= "worker-test" (.getName t)))
    (is (.isDaemon t))))

(deftest the-first-request-starts-the-executor-test
  (let [!runtime (atom worker/idle)
        lock (Object.)
        made (atom 0)
        make #(do (swap! made inc) ((worker-dedupe-executor "worker-test")))]
    (testing "the request runs on the named thread, with the asker's bindings"
      (is (= ["worker-test" :asked 0]
             (binding [*worker-dedupe-binding* :asked]
               (worker-dedupe-run! !runtime lock make
                                   (fn [g _] [(.getName (Thread/currentThread)) *worker-dedupe-binding* g]))))))
    (is (= :open (:state @!runtime)))
    (testing "later requests reuse the executor"
      (is (identical? (:executor @!runtime) (worker-dedupe-run! !runtime lock make (fn [_ e] e))))
      (is (= 1 @made)))
    (worker-dedupe-release! !runtime lock)))

(deftest close-refuses-until-open-test
  (let [!runtime (atom worker/idle)
        lock (Object.)
        make (worker-dedupe-executor "worker-test")]
    (worker-dedupe-run! !runtime lock make (fn [_ _]))
    (let [^ExecutorService first-executor (:executor @!runtime)]
      (worker-dedupe-release! !runtime lock)
      (is (.isTerminated first-executor))
      (is (worker/closed? !runtime))
      (is (= ::refused (worker-dedupe-run! !runtime lock make (fn [_ _] :ran))))
      (testing "open! makes it idle again, and the next request starts a new executor"
        (is (= {:state :idle :generation 1} (worker/open! !runtime)))
        (is (= :ran (worker-dedupe-run! !runtime lock make (fn [_ _] :ran))))
        (is (not (identical? first-executor (:executor @!runtime)))))
      (testing "open! on a runtime that isn't closed changes nothing"
        (is (nil? (worker/open! !runtime)))
        (is (= :open (:state @!runtime)))))
    (worker-dedupe-release! !runtime lock)))

(deftest close-makes-an-older-request-stale-test
  (let [!runtime (atom worker/idle)
        lock (Object.)
        started (CountDownLatch. 1)
        go-on (CountDownLatch. 1)
        seen (promise)]
    (locking lock
      (worker/execute! !runtime (worker-dedupe-executor "worker-test")
                       (fn [g _]
                         (.countDown started)
                         (.await go-on 5 TimeUnit/SECONDS)
                         (deliver seen [(worker/current? !runtime g) g]))))
    (is (.await started 5 TimeUnit/SECONDS))
    (is (worker/current? !runtime 0))
    (let [{:keys [executor]} (locking lock (worker/close! !runtime))]
      (.countDown go-on)
      (worker/stop! executor 1000 (fn [])))
    (is (= [false 0] (deref seen 5000 ::timed-out)))
    (is (= {:state :closed :generation 1} @!runtime))
    (testing "an open! doesn't make it current again"
      (locking lock (worker/open! !runtime))
      (is (not (worker/current? !runtime 0)))
      (is (worker/current? !runtime 1)))))

(deftest close-and-stop-are-idempotent-test
  (let [!runtime (atom worker/idle)
        lock (Object.)]
    (testing "before anything ran there is no executor to stop"
      (is (nil? (:executor (locking lock (worker/close! !runtime)))))
      (is (nil? (worker/stop! nil 1000 #(throw (ex-info "no timeout without an executor" {}))))))
    (testing "a second close! leaves it closed, with nothing to stop"
      (is (= {:state :closed :generation 1} (locking lock (worker/close! !runtime))))
      (is (= {:state :closed :generation 2} @!runtime)))))

(deftest stop-past-the-timeout-warns-and-interrupts-test
  (let [!runtime (atom worker/idle)
        lock (Object.)
        started (CountDownLatch. 1)
        interrupted (promise)
        warned (atom 0)]
    (locking lock
      (worker/execute! !runtime (worker-dedupe-executor "worker-test")
                       (fn [_ _]
                         (.countDown started)
                         (try (.await (CountDownLatch. 1))
                              (catch InterruptedException _ (deliver interrupted true))))))
    (is (.await started 5 TimeUnit/SECONDS))
    (let [{:keys [executor]} (locking lock (worker/close! !runtime))]
      (worker/stop! executor 50 #(swap! warned inc)))
    (is (= 1 @warned))
    (is (true? (deref interrupted 5000 false)))))

(defn- worker-interrupt-on-thread
  "(f) on a new thread, so interrupting it leaves the runner's thread alone:
   {:value (f) or :thrown, and :interrupted? whether its interrupt flag was
   set when f returned}, or ::timed-out. before runs first on that thread,
   handed the thread."
  [before f]
  (let [p (promise)
        t (Thread. ^Runnable
                   (fn []
                     (before (Thread/currentThread))
                     (let [r (try {:value (f)} (catch Throwable e {:thrown e}))]
                       (deliver p (assoc r :interrupted? (Thread/interrupted))))))]
    (.start t)
    {:thread t :result p}))

(defn- worker-interrupt-blocked-task!
  "Start a task on a new worker that waits until interrupted: the
   executor, and a promise delivered true when the task is interrupted."
  []
  (let [!runtime (atom worker/idle)
        started (CountDownLatch. 1)
        interrupted (promise)]
    (worker/execute! !runtime (worker-dedupe-executor "worker-test")
                     (fn [_ _]
                       (.countDown started)
                       (try (.await (CountDownLatch. 1))
                            (catch InterruptedException _ (deliver interrupted true)))))
    (is (.await started 5 TimeUnit/SECONDS))
    {:executor (:executor (worker/close! !runtime)) :interrupted interrupted}))

(deftest stop-on-an-interrupted-thread-stops-and-keeps-the-interrupt-test
  (doseq [[what before?] [["interrupted before stop!" true]
                          ["interrupted while stop! waits" false]]]
    (testing what
      (let [{:keys [^ExecutorService executor interrupted]} (worker-interrupt-blocked-task!)
            warned (atom 0)
            waiting (CountDownLatch. 1)
            {:keys [^Thread thread result]}
            (worker-interrupt-on-thread
             (fn [^Thread t] (when before? (.interrupt t)))
             (fn []
               (.countDown waiting)
               (worker/stop! executor 10000 #(swap! warned inc))))]
        (when-not before?
          (is (.await waiting 5 TimeUnit/SECONDS))
          (Thread/sleep 50)
          (.interrupt thread))
        (let [r (deref result 5000 ::timed-out)]
          (is (not= ::timed-out r) "stop! stops waiting at the interrupt")
          (is (nil? (:thrown r)) "and doesn't throw")
          (is (true? (:interrupted? r)) "the interrupt flag is set again when it returns"))
        (is (.isShutdown executor))
        (is (true? (deref interrupted 5000 false)) "the running task is interrupted")
        (is (zero? @warned) "an interrupt isn't a timeout: no warning")))))

(deftest daemon-thread-test
  (let [ran (promise)
        t (worker/daemon-thread "helper-reuse-daemon" #(deliver ran true))]
    (is (.isDaemon t))
    (is (= "helper-reuse-daemon" (.getName t)))
    (.start t)
    (is (true? (deref ran 1000 false)))))
