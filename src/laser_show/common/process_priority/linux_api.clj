(ns laser-show.common.process-priority.linux-api
  "What Linux lets an app do to its own threads' scheduling: the kernel asked directly, RealtimeKit asked
   over D-Bus, and the handler that keeps RealtimeKit's limit from killing the app. Decides nothing."
  (:require [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority.ffi :as ffi])
  (:import [java.io IOException]
           [java.lang.foreign Arena Linker MemorySegment SymbolLookup ValueLayout]
           [java.lang.management ManagementFactory ThreadMXBean]
           [java.nio.file Files Path]))

(def ^:private ^:const SCHED_RR 2)
(def ^:private ^:const SCHED_OTHER 0)
(def ^:private ^:const SCHED_RESET_ON_FORK 0x40000000)
(def ^:private ^:const RLIMIT_RTTIME 15)
(def ^:private ^:const RLIM_INFINITY -1)
(def ^:private ^:const SIGXCPU 24)
(def ^:private ^:const SIG_DFL 0)
(def ^:private ^:const SA_RESTART 0x10000000)
(def ^:private ^:const SIGACTION_BYTES 152)
(def ^:private ^:const SA_FLAGS_AT 136)
(def ^:private ^:const PROT_READ 1)
(def ^:private ^:const PROT_WRITE 2)
(def ^:private ^:const PROT_EXEC 4)
(def ^:private ^:const MAP_PRIVATE_ANONYMOUS 0x22)
(def ^:private ^:const EPERM -1)
(def ^:private ^:const ENOMEM -12)
(def ^:private ^:const EACCES -13)
(def ^:private ^:const EBUSY -16)
(def ^:private ^:const ETIMEDOUT -110)

(def ^:private ^:const SOFT_LIMIT_US 50000)
(def ^:private ^:const HARD_LIMIT_US 200000)
(def ^:private ^:const LEAST_HARD_LIMIT_US 200000)
(def ^:private ^:const ANSWER_WITHIN_US 500000)

(def ^:private ^:const PAGE 4096)
(def ^:private ^:const ACTED_AT 4096)
(def ^:private ^:const LIMIT_AT 4104)
(def ^:private ^:const NAP_AT 4120)
(def ^:private ^:const NAP_NS 200000)

(def ^:private handler-code
  (into []
        (mapcat rest)
        [["endbr64" 0xf3 0x0f 0x1e 0xfa]
         ["lock inc dword [ACTED_AT]" 0xf0 0xff 0x05 0xf5 0x0f 0x00 0x00]
         ["mov eax, 35: nanosleep" 0xb8 0x23 0x00 0x00 0x00]
         ["lea rdi, [NAP_AT]" 0x48 0x8d 0x3d 0x01 0x10 0x00 0x00]
         ["xor esi, esi" 0x31 0xf6]
         ["syscall" 0x0f 0x05]
         ["mov eax, 144: sched_setscheduler" 0xb8 0x90 0x00 0x00 0x00]
         ["xor edi, edi: this thread" 0x31 0xff]
         ["mov esi, SCHED_OTHER | SCHED_RESET_ON_FORK" 0xbe 0x00 0x00 0x00 0x40]
         ["lea rdx, [ACTED_AT + 4]: priority 0" 0x48 0x8d 0x15 0xd6 0x0f 0x00 0x00]
         ["syscall" 0x0f 0x05]
         ["mov eax, 160: setrlimit" 0xb8 0xa0 0x00 0x00 0x00]
         ["mov edi, RLIMIT_RTTIME" 0xbf 0x0f 0x00 0x00 0x00]
         ["lea rsi, [LIMIT_AT]" 0x48 0x8d 0x35 0xc7 0x0f 0x00 0x00]
         ["syscall" 0x0f 0x05]
         ["ret" 0xc3]]))

(defn- libc
  []
  (.defaultLookup (Linker/nativeLinker)))

(defn- ok?
  [result]
  (zero? (int result)))

(defn- make-handler!
  []
  (let [mmap (ffi/native-call (libc) "mmap" ffi/pointer [ffi/pointer ffi/int64 ffi/int32 ffi/int32 ffi/int32 ffi/int64])
        mprotect (ffi/native-call (libc) "mprotect" ffi/int32 [ffi/pointer ffi/int64 ffi/int32])
        ^MemorySegment at (mmap MemorySegment/NULL (* 2 PAGE) (int (bit-or PROT_READ PROT_WRITE))
                                (int MAP_PRIVATE_ANONYMOUS) (int -1) 0)]
    (when-not (= -1 (.address at))
      (let [pages (.reinterpret at (* 2 PAGE))]
        (.copyFrom pages (MemorySegment/ofArray (byte-array (map unchecked-byte handler-code))))
        (.set pages ValueLayout/JAVA_LONG (+ NAP_AT 8) (long NAP_NS))
        (when (ok? (mprotect at PAGE (int (bit-or PROT_READ PROT_EXEC))))
          pages)))))

(defonce ^:private handler
  (delay (when (= :x86-64 (:arch (app-dirs/platform)))
           (make-handler!))))

(defn- min-limit
  [limit most]
  (if (= RLIM_INFINITY limit) most (min limit most)))

(defn- handler-guard
  []
  (let [sigaction (ffi/native-call (libc) "sigaction" ffi/int32 [ffi/int32 ffi/pointer ffi/pointer])
        getrlimit (ffi/native-call (libc) "getrlimit" ffi/int32 [ffi/int32 ffi/pointer])
        setrlimit (ffi/native-call (libc) "setrlimit" ffi/int32 [ffi/int32 ffi/pointer])
        action-now (fn [^Arena arena]
                     (let [action (.allocate arena SIGACTION_BYTES 8)]
                       (when (ok? (sigaction (int SIGXCPU) MemorySegment/NULL action))
                         (.get action ValueLayout/JAVA_LONG 0))))
        installed? (fn [^Arena arena ^MemorySegment code]
                     (let [now (action-now arena)]
                       (or (= now (.address code))
                           (and (= SIG_DFL now)
                                (let [action (.allocate arena SIGACTION_BYTES 8)]
                                  (.set action ValueLayout/JAVA_LONG 0 (.address code))
                                  (.set action ValueLayout/JAVA_INT SA_FLAGS_AT (int SA_RESTART))
                                  (ok? (sigaction (int SIGXCPU) action MemorySegment/NULL)))))))
        limit-now (fn [^Arena arena]
                    (let [limit (.allocate arena 16 8)]
                      (when (ok? (getrlimit (int RLIMIT_RTTIME) limit))
                        (mapv #(.get limit ValueLayout/JAVA_LONG (long %)) [0 8]))))
        unlimited? (fn [^Arena arena soft]
                     (or (= RLIM_INFINITY soft)
                         (ok? (setrlimit (int RLIMIT_RTTIME)
                                         (.allocateFrom arena ValueLayout/JAVA_LONG (long-array [RLIM_INFINITY RLIM_INFINITY]))))))
        limited? (fn [^MemorySegment code hard]
                   (.set code ValueLayout/JAVA_LONG LIMIT_AT (long SOFT_LIMIT_US))
                   (.set code ValueLayout/JAVA_LONG (+ LIMIT_AT 8) (long hard))
                   (ok? (setrlimit (int RLIMIT_RTTIME) (.asSlice code LIMIT_AT 16))))]
    {:guard! (fn [by]
               (with-open [arena (Arena/ofConfined)]
                 (let [[soft hard] (limit-now arena)
                       hard (if (and (= :rtkit by) hard) (min-limit hard HARD_LIMIT_US) hard)]
                   (boolean
                    (cond
                      (nil? hard) false
                      (= RLIM_INFINITY hard) (unlimited? arena soft)
                      (< (long hard) LEAST_HARD_LIMIT_US) false
                      :else (when-let [code @handler]
                              (and (installed? arena code) (limited? code hard))))))))
     :limited? (fn []
                 (with-open [arena (Arena/ofConfined)]
                   (not= RLIM_INFINITY (second (limit-now arena)))))
     :guard-acted (fn []
                    (if-let [^MemorySegment code (when (realized? handler) @handler)]
                      (.get code ValueLayout/JAVA_INT ACTED_AT)
                      0))}))

(defn- with-rtkit
  [f]
  (with-open [arena (Arena/ofConfined)]
    (let [library (SymbolLookup/libraryLookup "libsystemd.so.0" arena)
          open (ffi/native-call library "sd_bus_open_system" ffi/int32 [ffi/pointer])
          set-timeout (ffi/native-call library "sd_bus_set_method_call_timeout" ffi/int32 [ffi/pointer ffi/int64])
          close (ffi/native-call library "sd_bus_flush_close_unref" ffi/pointer [ffi/pointer])
          call (ffi/variadic-call library "sd_bus_call_method" ffi/int32
                                  (into (vec (repeat 8 ffi/pointer)) [ffi/int64 ffi/int32]) 8)
          at-bus (.allocate arena ValueLayout/ADDRESS)
          [service path method types] (map #(.allocateFrom arena ^String %)
                                           ["org.freedesktop.RealtimeKit1" "/org/freedesktop/RealtimeKit1"
                                            "MakeThreadRealtime" "tu"])]
      (if (neg? (int (open at-bus)))
        (f (constantly :unreachable))
        (let [bus (.get at-bus ValueLayout/ADDRESS 0)]
          (try
            (set-timeout bus ANSWER_WITHIN_US)
            (f (fn [tid priority]
                 (let [answer (int (call bus service path service method MemorySegment/NULL MemorySegment/NULL
                                         types (long tid) (int priority)))]
                   (cond
                     (= ETIMEDOUT answer) :no-answer
                     (contains? #{EPERM ENOMEM EACCES EBUSY} answer) :denied
                     (neg? answer) :unreachable
                     :else :granted))))
            (finally
              (close bus))))))))

(defn- waits-of
  [tid]
  (try
    (some->> (Files/readString (Path/of (str "/proc/self/task/" tid "/status") (make-array String 0)))
             (re-find #"(?m)^voluntary_ctxt_switches:\s+(\d+)")
             second
             parse-long)
    (catch IOException _)))

(defn api
  "The calls, by tid (:cpu-ns and :alive? by Thread). :direct! and what :with-rtkit gives its fn ask for a tid and a priority:
   :granted, :refused by the kernel, or :denied, :no-answer or :unreachable. :waits is nil once the thread has ended. :guard!,
   by :kernel or :rtkit: is the app safe from a limit's kill? :limited? whether there is one; :guard-acted counts its handler's runs. Throws off Linux."
  []
  (let [gettid (ffi/native-call (libc) "gettid" ffi/int32 [])
        set-scheduler (ffi/native-call (libc) "sched_setscheduler" ffi/int32 [ffi/int32 ffi/int32 ffi/pointer])
        get-scheduler (ffi/native-call (libc) "sched_getscheduler" ffi/int32 [ffi/int32])
        ^ThreadMXBean threads (ManagementFactory/getThreadMXBean)
        schedule! (fn [tid policy priority]
                    (with-open [arena (Arena/ofConfined)]
                      (ok? (set-scheduler (int tid) (int (bit-or policy SCHED_RESET_ON_FORK))
                                          (.allocateFrom arena ValueLayout/JAVA_INT (int priority))))))
        real-time? (fn [tid]
                     (= SCHED_RR (bit-and-not (int (get-scheduler (int tid))) SCHED_RESET_ON_FORK)))]
    (merge {:this-thread gettid
            :alive? (fn [^Thread thread] (.isAlive thread))
            :real-time? real-time?
            :direct! (fn [tid priority]
                       (if (schedule! tid SCHED_RR priority) :granted :refused))
            :with-rtkit with-rtkit
            :lower! #(schedule! % SCHED_OTHER 0)
            :cpu-ns (fn [^Thread thread] (.getThreadCpuTime threads (.threadId thread)))
            :waits waits-of
            :cores #(.availableProcessors (Runtime/getRuntime))}
           (handler-guard))))
