(ns laser-show.common.process-priority.macos
  "macOS: each ordinary thread above other programs', the ones that tick or send in the real-time class."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.process-priority.ffi :as ffi]
            [laser-show.common.worker :as worker])
  (:import [java.lang.foreign Arena Linker MemorySegment ValueLayout]
           [java.util.concurrent.locks LockSupport]))

(def ^:private ^:const THREAD_TIME_CONSTRAINT_POLICY 2)
(def ^:private ^:const THREAD_PRECEDENCE_POLICY 3)
(def ^:private ^:const THREAD_QOS_POLICY 9)
(def ^:private ^:const THREAD_QOS_POLICY_COUNT 2)
(def ^:private ^:const THREAD_QOS_LEGACY 4)
(def ^:private ^:const THREAD_EXTENDED_INFO 5)
(def ^:private ^:const THREAD_EXTENDED_INFO_COUNT 28)
(def ^:private ^:const PTH_PRIORITY 10)
(def ^:private ^:const BASEPRI_DEFAULT 31)
(def ^:private ^:const BASEPRI_RTQUEUES 97)

(def ^:private ^:const ABOVE_ORDINARY 15)
(def ^:private ^:const BELOW_ORDINARY -1)
(def ^:private ^:const PERIOD_US 16667)
(def ^:private ^:const COMPUTATION_US 10000)
(def ^:private ^:const CONSTRAINT_US 15000)
(def ^:private ^:const RAISE_EVERY_NS 1000000000)

(defn- ints-at
  ^MemorySegment [^MemorySegment address n]
  (.reinterpret address (* 4 (long n))))

(defn- int-at
  [^MemorySegment ints i]
  (.getAtIndex ints ffi/int32 (long i)))

(defn- mac-api
  []
  (let [library (.defaultLookup (Linker/nativeLinker))
        int64 ValueLayout/JAVA_LONG
        ok? #(zero? (int %))
        task (int-at (ints-at (.get (.find library "mach_task_self_")) 1) 0)
        pthread-self (ffi/native-call library "pthread_self" ffi/pointer [])
        port-of (ffi/native-call library "pthread_mach_thread_np" ffi/int32 [ffi/pointer])
        thread-info (ffi/native-call library "thread_info" ffi/int32 [ffi/int32 ffi/int32 ffi/pointer ffi/pointer])
        policy-set (ffi/native-call library "thread_policy_set" ffi/int32 [ffi/int32 ffi/int32 ffi/pointer ffi/int32])
        policy-get (ffi/native-call library "thread_policy_get" ffi/int32 [ffi/int32 ffi/int32 ffi/pointer ffi/pointer ffi/pointer])
        task-threads (ffi/native-call library "task_threads" ffi/int32 [ffi/int32 ffi/pointer ffi/pointer])
        release-port (ffi/native-call library "mach_port_deallocate" ffi/int32 [ffi/int32 ffi/int32])
        release-memory (ffi/native-call library "vm_deallocate" ffi/int32 [ffi/int32 int64 int64])
        timebase-info (ffi/native-call library "mach_timebase_info" ffi/int32 [ffi/pointer])
        ticks (with-open [arena (Arena/ofConfined)]
                (let [timebase (.allocate arena 8 4)]
                  (timebase-info timebase)
                  (let [[numer denom] (map #(int-at timebase %) [0 1])]
                    (fn [us] (int (quot (* 1000 (long us) (long denom)) (long numer)))))))
        set-policy! (fn [port policy ints]
                      (with-open [arena (Arena/ofConfined)]
                        (ok? (policy-set port (int policy) (.allocateFrom arena ffi/int32 (int-array ints)) (int (count ints))))))]
    {:this-thread #(port-of (pthread-self))
     :base-priority (fn [port]
                      (with-open [arena (Arena/ofConfined)]
                        (let [info (.allocate arena (* 4 THREAD_EXTENDED_INFO_COUNT) 8)
                              size (.allocateFrom arena ffi/int32 (int THREAD_EXTENDED_INFO_COUNT))]
                          (when (ok? (thread-info port (int THREAD_EXTENDED_INFO) info size))
                            (int-at info PTH_PRIORITY)))))
     :qos-tier (fn [port]
                 (with-open [arena (Arena/ofConfined)]
                   (let [qos (.allocate arena (* 4 THREAD_QOS_POLICY_COUNT) 4)
                         size (.allocateFrom arena ffi/int32 (int THREAD_QOS_POLICY_COUNT))
                         get-default (.allocateFrom arena ffi/int32 (int 0))]
                     (when (ok? (policy-get port (int THREAD_QOS_POLICY) qos size get-default))
                       (int-at qos 0)))))
     :make-real-time! #(set-policy! % THREAD_TIME_CONSTRAINT_POLICY
                                    [(ticks PERIOD_US) (ticks COMPUTATION_US) (ticks CONSTRAINT_US) 1])
     :lift! #(set-policy! % THREAD_PRECEDENCE_POLICY [ABOVE_ORDINARY])
     :lower! #(set-policy! % THREAD_PRECEDENCE_POLICY [BELOW_ORDINARY])
     :each-thread! (fn [f]
                     (with-open [arena (Arena/ofConfined)]
                       (let [address (.allocate arena 8 8)
                             size (.allocate arena 4 4)
                             listed? (ok? (task-threads task address size))]
                         (when listed?
                           (let [n (int-at size 0)
                                 ports (ints-at (.get address ValueLayout/ADDRESS 0) n)]
                             (try
                               (dotimes [i n]
                                 (f (int-at ports i)))
                               (finally
                                 (dotimes [i n]
                                   (release-port task (int-at ports i)))
                                 (release-memory task (.address ports) (.byteSize ports))))))
                         listed?)))}))

(defn- lift-ordinary-threads!
  [{:keys [each-thread! qos-tier lift! warn-once!]}]
  (let [lifted (volatile! 0)]
    (try
      (when-not (each-thread! (fn [port]
                                (when (and (= THREAD_QOS_LEGACY (qos-tier port)) (lift! port))
                                  (vswap! lifted inc))))
        (warn-once! nil "the app's threads couldn't be listed; other programs can hold them up"))
      (catch Throwable t
        (warn-once! t "the app's threads couldn't all be raised; other programs can hold them up")))
    @lifted))

(defn- keep-lifting!
  [{:keys [current?] :as mac}]
  (loop []
    (LockSupport/parkNanos RAISE_EVERY_NS)
    (when (current?)
      (lift-ordinary-threads! mac)
      (recur))))

(defn- raise!
  [{:keys [this-thread base-priority warn-once!] :as mac}]
  (.start (worker/daemon-thread "process-priority" #(keep-lifting! mac)))
  (let [lifted (lift-ordinary-threads! mac)
        priority (base-priority (this-thread))
        raised? (< BASEPRI_DEFAULT (long (or priority 0)))]
    (if raised?
      (log/info "macOS priority:" lifted "threads above ordinary programs, later ones as they start")
      (warn-once! nil (str "the app's threads stay at " (or priority "an unknown priority")
                           ", not above other programs, which can hold up all but the real-time ones")))
    {:raised? raised?}))

(defn- real-time!
  [{:keys [this-thread make-real-time! base-priority warn-once!]}]
  (try
    (let [port (this-thread)]
      (if (and (make-real-time! port) (<= BASEPRI_RTQUEUES (long (or (base-priority port) 0))))
        (log/info "macOS priority:" (.getName (Thread/currentThread)) "is real-time")
        (warn-once! nil "a thread was refused the real-time class; other programs can hold up the lasers")))
    (catch Throwable t
      (warn-once! t "a thread couldn't be made real-time; other programs can hold up the lasers"))))

(defn- give-way!
  [{:keys [this-thread lower! warn-once!]}]
  (try
    (when-not (lower! (this-thread))
      (warn-once! nil "a thread was refused a lower priority; the first seconds of output may be slow"))
    (catch Throwable t
      (warn-once! t "a thread couldn't be lowered; the first seconds of output may be slow"))))

(defn system
  "What process-priority runs on macOS, given its :warn-once! and :current?."
  [context]
  (let [mac (merge (mac-api) context)]
    {:raise! #(raise! mac)
     :real-time! #(real-time! mac)
     :give-way! #(give-way! mac)}))
