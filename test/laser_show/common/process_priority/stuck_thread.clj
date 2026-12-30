(ns laser-show.common.process-priority.stuck-thread
  "A JVM of its own for what may kill it or fill the computer: a real-time thread that runs on without a
   wait, SIGXCPU while Java code is compiled, collected and run, and more real-time work than there are cores.
   Prints an EDN map last."
  (:require [clojure.string :as str]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.process-priority.ffi :as ffi]
            [laser-show.common.process-priority.linux-api :as linux-api]
            [laser-show.common.timing :as timing])
  (:import [java.lang.foreign Arena Linker ValueLayout]
           [java.lang.management ManagementFactory]
           [java.nio.file Files Path]
           [java.util.concurrent.locks LockSupport]))

(def ^:private ^:const RLIMIT_RTTIME 15)
(def ^:private ^:const SIGXCPU 24)
(def ^:private ^:const RUSAGE_THREAD 1)
(def ^:private ^:const RUSAGE_BYTES 144)
(def ^:private ^:const RU_NVCSW_AT 128)
(def ^:private ^:const RAISED_WITHIN_MS 8000)
(def ^:private ^:const ASKED_AGAIN_WITHIN_MS 30000)
(def ^:private ^:const BUSY_SENDERS 12)
(def ^:private ^:const MOST_CORES 8)

(defn- libc-call
  [fn-name result args]
  (ffi/native-call (.defaultLookup (Linker/nativeLinker)) fn-name result args))

(defn- limits-now
  []
  (->> (str/split-lines (Files/readString (Path/of "/proc/self/limits" (make-array String 0))))
       (some #(second (re-find #"^Max realtime timeout\s+(\d+\s+\d+)" %)))
       (re-seq #"\d+")
       (mapv parse-long)))

(defn- signalled
  []
  (let [{:keys [guard! guard-acted]} (linux-api/api)
        kill (libc-call "kill" ffi/int32 [ffi/int32 ffi/int32])
        guarded? (guard! :rtkit)
        going? (atom true)
        sums (doall (for [_ (range 4)]
                      (future (loop [n 0]
                                (if @going? (recur (+ n (count (vec (range 1000))))) n)))))]
    (when guarded?
      (dotimes [_ 2000]
        (kill (int (.pid (java.lang.ProcessHandle/current))) (int SIGXCPU))
        (LockSupport/parkNanos 200000)))
    (reset! going? false)
    {:guarded? guarded? :acted (guard-acted) :sums-ok? (every? #(zero? (mod @% 1000)) sums) :limits (limits-now)}))

(defn- limit-alone!
  []
  (with-open [arena (Arena/ofConfined)]
    (zero? (int ((libc-call "setrlimit" ffi/int32 [ffi/int32 ffi/pointer])
                 (int RLIMIT_RTTIME) (.allocateFrom arena ValueLayout/JAVA_LONG (long-array [200000 200000])))))))

(def ^:private guards
  {"both" {}
   "handler" {:waits (let [!looks (atom 0)] (fn [_] (swap! !looks inc)))}
   "watchdog" {:guard! (fn [_] (limit-alone!)) :guard-acted (constantly 0)}})

(defn- work!
  [{:keys [cpu-ns]} ms]
  (let [thread (Thread/currentThread)
        until (+ (cpu-ns thread) (timing/ms->nanos ms))]
    (while (< (cpu-ns thread) until))))

(defn- ticking!
  [role {:keys [this-thread]} !stuck]
  (let [tid (promise)]
    (doto (Thread. ^Runnable (fn []
                               (process-priority/real-time! role)
                               (deliver tid (this-thread))
                               (loop []
                                 (LockSupport/parkNanos 16000000)
                                 (when-let [run-on! (get @!stuck @tid)]
                                   (swap! !stuck dissoc @tid)
                                   (run-on!))
                                 (recur)))
                             (name role))
      (.setDaemon true)
      (.start))
    @tid))

(defn- raised-within?
  [real-time? tids ms]
  (let [deadline (+ (System/nanoTime) (timing/ms->nanos ms))
        all? #(every? real-time? tids)]
    (timing/park-until deadline (complement all?))
    (all?)))

(defn- own-waits
  []
  (let [getrusage (libc-call "getrusage" ffi/int32 [ffi/int32 ffi/pointer])
        usage (.allocate (Arena/ofAuto) RUSAGE_BYTES 8)]
    (fn []
      (getrusage (int RUSAGE_THREAD) usage)
      (.get usage ValueLayout/JAVA_LONG RU_NVCSW_AT))))

(defn- run-on-until-lowered
  [{:keys [real-time? cpu-ns this-thread]}]
  (let [me (this-thread)
        waits (own-waits)
        cpu-ms #(timing/nanos->ms (cpu-ns (Thread/currentThread)))
        began (cpu-ms)]
    (loop [waited (waits)
           since began]
      (let [now (cpu-ms)
            waits-now (waits)]
        (cond
          (not (real-time? me)) (do (while (< (- (cpu-ms) now) 500))
                                    {:since-a-wait-ms (- now since) :cpu-ms (- now began)})
          (< 3000 (- now began)) :never
          (= waited waits-now) (recur waited since)
          :else (recur waits-now now))))))

(defn- raw-answer
  [{:keys [this-thread direct! with-rtkit lower! guard!]}]
  (let [tid (this-thread)
        answer {:kernel (direct! tid 10)
                :rtkit (when (guard! :rtkit)
                         (try (with-rtkit #(% tid 10))
                              (catch IllegalArgumentException _ :no-rtkit)))}]
    (lower! tid)
    answer))

(defn- start!
  [api]
  (with-redefs [linux-api/api (constantly api)]
    (process-priority/raise!))
  (process-priority/real-time-after! (doto (promise) (deliver :done))))

(defn- raised?
  [{:keys [real-time?] :as api} tids]
  (or (raised-within? real-time? tids RAISED_WITHIN_MS)
      (and (some #{:granted} (vals (raw-answer api)))
           (raised-within? real-time? tids ASKED_AGAIN_WITHIN_MS))))

(defn- longest-gap-of-an-ordinary-thread
  [!going]
  (let [!longest (atom 0)]
    (doto (Thread. ^Runnable (fn []
                               (loop [before (System/nanoTime)]
                                 (LockSupport/parkNanos 5000000)
                                 (let [now (System/nanoTime)]
                                   (swap! !longest max (timing/nanos->ms (- now before)))
                                   (when @!going (recur now))))))
      (.setDaemon true)
      (.start))
    !longest))

(defn- overload
  []
  (let [{:keys [real-time? cores] :as api} (update (linux-api/api) :cores (fn [cores] #(min MOST_CORES (cores))))
        !busy (atom {})
        _ (start! api)
        tids (vec (repeatedly BUSY_SENDERS #(ticking! :sender api !busy)))]
    (if-not (raised? api tids)
      {:outcome :refused :raw (raw-answer api)}
      (let [!going (atom true)
            !longest (longest-gap-of-an-ordinary-thread !going)
            began (System/nanoTime)
            busy (fn [] (while @!going (work! api 12) (LockSupport/parkNanos 4000000)))]
        (reset! !busy (zipmap tids (repeat busy)))
        (timing/park-until (+ began 10000000000) #(some real-time? tids))
        (let [ms (timing/nanos->ms (- (System/nanoTime) began))
              left (count (filterv real-time? tids))]
          (reset! !going false)
          {:outcome (if (zero? left) :lowered :never) :ms ms :left left :cores (cores)
           :ordinary-gap-ms @!longest})))))

(defn- runs-on-whenever-raised
  [seconds inherited]
  (let [{:keys [real-time? guard-acted] :as api} (linux-api/api)
        _ (when (= "inherited" inherited) (limit-alone!))
        _ (start! api)
        !stuck (atom {})
        clock (ticking! :clock api !stuck)
        tids (into [clock] (repeatedly 4 #(ticking! :sender api !stuck)))]
    (if-not (raised? api tids)
      {:outcome :refused :raw (raw-answer api)}
      (let [!raises (atom 1)
            until (+ (System/nanoTime) (timing/ms->nanos (* 1000 (parse-long seconds))))]
        (swap! !stuck assoc clock (fn []
                                    (loop [was? true]
                                      (let [now? (real-time? clock)]
                                        (when (and was? (not now?)) (LockSupport/parkNanos 1000000))
                                        (when (and now? (not was?)) (swap! !raises inc))
                                        (recur now?)))))
        (timing/park-until until (constantly true))
        {:outcome :lived :raises @!raises :handler-ran (guard-acted) :left (count (filterv real-time? tids))}))))

(defn- ran-on
  [role guard]
  (let [{:keys [real-time?] :as api} (linux-api/api)
        used (merge api (guards guard))
        !stuck (atom {})]
    (when (= "handler" guard)
      (limit-alone!))
    (start! used)
    (let [clock (ticking! :clock api !stuck)
          senders (vec (repeatedly 4 #(ticking! :sender api !stuck)))
          tids (into [clock] senders)
          stuck (if (= "clock" role) clock (first senders))
          ended (promise)]
      (if-not (raised? api tids)
        {:outcome :refused :raw (raw-answer api)}
        (do
          (swap! !stuck assoc stuck #(deliver ended (run-on-until-lowered api)))
          (let [ran (deref ended 20000 :no-answer)
                left (filterv real-time? tids)
                again? (raised-within? real-time? tids 25000)]
            {:outcome (if (map? ran) :lowered ran) :ran ran :left (count left) :again? again?}))))))

(defn -main
  [& [what role guard]]
  (let [answer (case what
                 "signal" (signalled)
                 "overload" (overload)
                 "forever" (runs-on-whenever-raised role guard)
                 "stuck" (ran-on role guard))]
    (println (pr-str (assoc answer :uptime-ms (.getUptime (ManagementFactory/getRuntimeMXBean)))))
    (flush)
    (.halt (Runtime/getRuntime) 0)))
