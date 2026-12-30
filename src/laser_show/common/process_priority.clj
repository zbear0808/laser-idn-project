(ns laser-show.common.process-priority
  "This process's standing with the system's scheduler, so another program's
   burst of work, or a hidden window, doesn't hold up the lasers' frames:
   raise! for the whole app, once, real-time! for each thread that ticks or sends,
   and give-way! for one that can wait. With no admin rights; Linux is left alone."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.worker :as worker])
  (:import [java.lang.foreign Arena FunctionDescriptor Linker Linker$Option MemoryLayout MemorySegment
            SymbolLookup ValueLayout ValueLayout$OfInt]
           [java.lang.invoke MethodHandle]
           [java.util.concurrent.locks LockSupport]))

(def ^:private ^:const ABOVE_NORMAL_PRIORITY_CLASS 0x8000)
(def ^:private ^:const ProcessPowerThrottling 4)
(def ^:private ^:const POWER_THROTTLING_VERSION 1)
(def ^:private ^:const THROTTLE_EXECUTION_SPEED 1)
(def ^:private ^:const THROTTLE_IGNORE_TIMER_RESOLUTION 4)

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

(def ^:private ^ValueLayout$OfInt int32 ValueLayout/JAVA_INT)
(def ^:private pointer ValueLayout/ADDRESS)

(defn- native-call
  [^SymbolLookup library fn-name result args]
  (let [^MethodHandle handle (.downcallHandle (Linker/nativeLinker)
                                              ^MemorySegment (.get (.find library fn-name))
                                              (FunctionDescriptor/of result (into-array MemoryLayout args))
                                              (make-array Linker$Option 0))]
    (fn [& xs]
      (.invokeWithArguments handle ^objects (object-array xs)))))

(defn- windows-api
  [^Arena arena]
  (let [kernel32 (SymbolLookup/libraryLookup "kernel32" arena)
        process ((native-call kernel32 "GetCurrentProcess" pointer []))
        set-class (native-call kernel32 "SetPriorityClass" int32 [pointer int32])
        get-class (native-call kernel32 "GetPriorityClass" int32 [pointer])
        set-information (native-call kernel32 "SetProcessInformation" int32 [pointer int32 pointer int32])]
    {:raise! #(not (zero? (int (set-class process (int ABOVE_NORMAL_PRIORITY_CLASS)))))
     :raised? #(= ABOVE_NORMAL_PRIORITY_CLASS (int (get-class process)))
     :refuse-throttling! (fn []
                           (let [state (.allocateFrom arena int32
                                                      (int-array [POWER_THROTTLING_VERSION
                                                                  (bit-or THROTTLE_EXECUTION_SPEED THROTTLE_IGNORE_TIMER_RESOLUTION)
                                                                  0]))]
                             (not (zero? (int (set-information process (int ProcessPowerThrottling)
                                                               state (int (.byteSize state))))))))}))

(defn- raise-windows!
  []
  (with-open [arena (Arena/ofConfined)]
    (let [{:keys [raise! raised? refuse-throttling!]} (windows-api arena)
          result {:raised? (and (raise!) (raised?))
                  :unthrottled? (refuse-throttling!)}]
      (if (every? true? (vals result))
        (log/info "Windows priority: above normal, power throttling refused")
        (log/warn "Windows priority: not all of it was granted" result))
      result)))

(defn- ints-at
  ^MemorySegment [^MemorySegment address n]
  (.reinterpret address (* 4 (long n))))

(defn- int-at
  [^MemorySegment ints i]
  (.getAtIndex ints int32 (long i)))

(defn- mac-api
  []
  (let [library (.defaultLookup (Linker/nativeLinker))
        int64 ValueLayout/JAVA_LONG
        ok? #(zero? (int %))
        task (int-at (ints-at (.get (.find library "mach_task_self_")) 1) 0)
        pthread-self (native-call library "pthread_self" pointer [])
        port-of (native-call library "pthread_mach_thread_np" int32 [pointer])
        thread-info (native-call library "thread_info" int32 [int32 int32 pointer pointer])
        policy-set (native-call library "thread_policy_set" int32 [int32 int32 pointer int32])
        policy-get (native-call library "thread_policy_get" int32 [int32 int32 pointer pointer pointer])
        task-threads (native-call library "task_threads" int32 [int32 pointer pointer])
        release-port (native-call library "mach_port_deallocate" int32 [int32 int32])
        release-memory (native-call library "vm_deallocate" int32 [int32 int64 int64])
        timebase-info (native-call library "mach_timebase_info" int32 [pointer])
        ticks (with-open [arena (Arena/ofConfined)]
                (let [timebase (.allocate arena 8 4)]
                  (timebase-info timebase)
                  (let [[numer denom] (map #(int-at timebase %) [0 1])]
                    (fn [us] (int (quot (* 1000 (long us) (long denom)) (long numer)))))))
        set-policy! (fn [port policy ints]
                      (with-open [arena (Arena/ofConfined)]
                        (ok? (policy-set port (int policy) (.allocateFrom arena int32 (int-array ints)) (int (count ints))))))]
    {:this-thread #(port-of (pthread-self))
     :base-priority (fn [port]
                      (with-open [arena (Arena/ofConfined)]
                        (let [info (.allocate arena (* 4 THREAD_EXTENDED_INFO_COUNT) 8)
                              size (.allocateFrom arena int32 (int THREAD_EXTENDED_INFO_COUNT))]
                          (when (ok? (thread-info port (int THREAD_EXTENDED_INFO) info size))
                            (int-at info PTH_PRIORITY)))))
     :qos-tier (fn [port]
                 (with-open [arena (Arena/ofConfined)]
                   (let [qos (.allocate arena (* 4 THREAD_QOS_POLICY_COUNT) 4)
                         size (.allocateFrom arena int32 (int THREAD_QOS_POLICY_COUNT))
                         get-default (.allocateFrom arena int32 (int 0))]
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

(defonce ^:private !mac (atom nil))

(defn- warn-once!
  [{:keys [warned]} t message]
  (let [[before _] (swap-vals! warned conj message)]
    (when-not (contains? before message)
      (log/log :warn t (str "macOS priority: " message)))))

(defn- lift-ordinary-threads!
  [{:keys [each-thread! qos-tier lift!] :as mac}]
  (let [lifted (volatile! 0)]
    (try
      (when-not (each-thread! (fn [port]
                                (when (and (= THREAD_QOS_LEGACY (qos-tier port)) (lift! port))
                                  (vswap! lifted inc))))
        (warn-once! mac nil "the app's threads couldn't be listed; other programs can hold them up"))
      (catch Throwable t
        (warn-once! mac t "the app's threads couldn't all be raised; other programs can hold them up")))
    @lifted))

(defn- keep-lifting!
  [mac]
  (loop []
    (LockSupport/parkNanos RAISE_EVERY_NS)
    (when (identical? mac @!mac)
      (lift-ordinary-threads! mac)
      (recur))))

(defn- raise-mac!
  []
  (let [{:keys [this-thread base-priority] :as mac} (assoc (mac-api) :warned (atom #{}))]
    (reset! !mac mac)
    (.start (worker/daemon-thread "process-priority" #(keep-lifting! mac)))
    (let [lifted (lift-ordinary-threads! mac)
          priority (base-priority (this-thread))
          raised? (< BASEPRI_DEFAULT (long (or priority 0)))]
      (if raised?
        (log/info "macOS priority:" lifted "threads above ordinary programs, later ones as they start")
        (warn-once! mac nil (str "the app's threads stay at " (or priority "an unknown priority")
                                 ", not above other programs, which can hold up all but the real-time ones")))
      {:raised? raised?})))

(defn raise!
  "Puts the whole app (E-STOP and the compiler too) above other programs: on Windows the process, its
   timers exact with the window hidden, {:raised? :unthrottled?}; on macOS each thread, later ones as they
   start, {:raised?}, and real-time! works from then on. nil elsewhere or when it can't. Logs which."
  []
  (let [os (:os (app-dirs/platform))]
    (try
      (case os
        :windows (raise-windows!)
        :macos (raise-mac!)
        nil)
      (catch Throwable t
        (log/warn t ({:windows "Windows" :macos "macOS"} os)
                  "priority: couldn't be set; other programs can hold up the lasers")
        nil))))

(defn real-time!
  "Puts the calling thread before every ordinary program's, on macOS once raise! has run; else does
   nothing. For a thread that works a few ms each frame and then waits: after about 1 s of work
   without a wait macOS drops it to the lowest priority for 2 s. Never throws; a refusal is logged once."
  []
  (when-let [{:keys [this-thread make-real-time! base-priority] :as mac} @!mac]
    (try
      (let [port (this-thread)]
        (if (and (make-real-time! port) (<= BASEPRI_RTQUEUES (long (or (base-priority port) 0))))
          (log/info "macOS priority:" (.getName (Thread/currentThread)) "is real-time")
          (warn-once! mac nil "a thread was refused the real-time class; other programs can hold up the lasers")))
      (catch Throwable t
        (warn-once! mac t "a thread couldn't be made real-time; other programs can hold up the lasers"))))
  nil)

(defn give-way!
  "Leaves the calling thread behind the app's other ones, on macOS once raise! has run; else does
   nothing. For work that can wait, such as the warm-up's senders. Never throws; a refusal is logged once."
  []
  (when-let [{:keys [this-thread lower!] :as mac} @!mac]
    (try
      (when-not (lower! (this-thread))
        (warn-once! mac nil "a thread was refused a lower priority; the first seconds of output may be slow"))
      (catch Throwable t
        (warn-once! mac t "a thread couldn't be lowered; the first seconds of output may be slow"))))
  nil)
