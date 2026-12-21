(ns jvm-flags-bench.probe
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as sh]
            [clojure.pprint :as pp]
            [clojure.string :as str]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.input.store :as store]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.machine :as machine]
            [laser-show.test-support.rigs :as rigs])
  (:import [com.sun.management HotSpotDiagnosticMXBean OperatingSystemMXBean]
           [java.lang ProcessHandle]
           [java.lang.management GarbageCollectorMXBean ManagementFactory MemoryMXBean ThreadInfo ThreadMXBean]
           [java.net DatagramPacket DatagramSocket InetAddress InetSocketAddress SocketTimeoutException]
           [java.util.concurrent ConcurrentLinkedQueue]
           [java.util.concurrent.atomic AtomicLong]))

(set! *warn-on-reflection* true)

(def ^:private points 500)

(def ^:private vm-options
  ["UseG1GC" "UseCompactObjectHeaders" "CompileThresholdScaling" "InitialHeapSize" "MaxHeapSize"
   "MinHeapSize" "AlwaysPreTouch" "InitiatingHeapOccupancyPercent" "G1ReservePercent"
   "DisableExplicitGC" "MaxGCPauseMillis" "G1HeapRegionSize" "ParallelGCThreads" "ConcGCThreads"])

(defn- env [k] (System/getenv k))

(defn- env-long [k] (parse-long (env k)))

(defn- stress-state
  [n port]
  (let [rig (rigs/stress-rig n)]
    (-> (domains/build-initial-state)
        (assoc :projectors (update-vals (:projectors rig) #(assoc % :host "127.0.0.1" :port port))
               :rig (:rig rig)
               :zone-groups (:zone-groups rig))
        (tg/set-cues {[0 0] {:items (rigs/stress-items n points)}})
        (assoc-in [:timing :bpm] domains/default-bpm))))

(defn- play!
  [n port]
  (state/init-state! (stress-state n port))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (store/clear-continuous-values!)
  (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0}))

(defn- reset-all!
  []
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (state/init-state! (domains/build-initial-state)))

(defn- start-sink!
  []
  (let [sock (doto (DatagramSocket. nil)
               (.setReuseAddress true)
               (.setSoTimeout 50)
               (.setReceiveBufferSize (* 16 1024 1024))
               (.bind (InetSocketAddress. (InetAddress/getLoopbackAddress) 0)))
        running? (atom true)
        total (AtomicLong.)
        senders (atom #{})
        buf (byte-array 65536)
        thread (Thread. (fn []
                          (let [p (DatagramPacket. buf (alength buf))]
                            (while @running?
                              (try
                                (.receive sock p)
                                (.incrementAndGet total)
                                (let [port (.getPort p)]
                                  (when-not (contains? @senders port) (swap! senders conj port)))
                                (catch SocketTimeoutException _ nil)))))
                        "stress-sink")]
    (.setDaemon thread true)
    (.start thread)
    {:port (.getLocalPort sock) :sock sock :running? running? :total total :senders senders :thread thread}))

(defn- stop-sink!
  [{:keys [^DatagramSocket sock running? ^Thread thread]}]
  (reset! running? false)
  (.join thread 1000)
  (.close sock))

(defn- wait-ms!
  [ms]
  (timing/park-until (+ (System/nanoTime) (timing/ms->nanos ms)) (constantly true)))

(defn- quantiles-ms
  [nanos]
  (let [v (vec (sort nanos))
        n (count v)
        at (fn [q] (/ (double (nth v (min (dec n) (long (* q n))))) 1e6))]
    (if (zero? n)
      {}
      {:p50 (at 0.5) :p99 (at 0.99) :p999 (at 0.999) :max (at 1.0)
       :mean (/ (double (reduce + v)) (* 1e6 n))})))

(defn- spread
  [xs]
  (let [v (vec (sort xs))]
    (when (seq v)
      {:min (first v) :median (nth v (quot (count v) 2)) :max (peek v)})))

(defn- role
  [^String thread-name]
  (cond
    (= "show-clock" thread-name) :show-clock
    (str/starts-with? thread-name "idn-streaming-") :engines
    (= "stress-sink" thread-name) :sink
    :else :other-java))

(defn- cpu-by-role
  []
  (let [^ThreadMXBean mx (ManagementFactory/getThreadMXBean)]
    (reduce (fn [acc ^ThreadInfo info]
              (if info
                (let [ns (.getThreadCpuTime mx (.getThreadId info))]
                  (if (pos? ns) (update acc (role (.getThreadName info)) (fnil + 0) ns) acc))
                acc))
            {}
            (.getThreadInfo mx (.getAllThreadIds mx)))))

(defn- process-cpu-ns
  ^long []
  (.getProcessCpuTime ^OperatingSystemMXBean (ManagementFactory/getOperatingSystemMXBean)))

(defn- uptime-ms
  ^long []
  (.getUptime (ManagementFactory/getRuntimeMXBean)))

(defn- gc-snapshot
  []
  (into {}
        (for [^GarbageCollectorMXBean b (ManagementFactory/getGarbageCollectorMXBeans)]
          [(.getName b) {:count (.getCollectionCount b) :time-ms (.getCollectionTime b)}])))

(defn- gc-delta
  [before after]
  (into {}
        (for [[k {:keys [count time-ms]}] after
              :let [b (get before k {:count 0 :time-ms 0})]]
          [k {:count (- count (:count b)) :time-ms (- time-ms (:time-ms b))}])))

(defn- vm-flags
  []
  (let [^HotSpotDiagnosticMXBean hs (ManagementFactory/getPlatformMXBean HotSpotDiagnosticMXBean)]
    (into (sorted-map)
          (for [o vm-options
                :let [v (try (.getValue (.getVMOption hs ^String o)) (catch IllegalArgumentException _ nil))]]
            [o v]))))

(defn- heap
  []
  (let [u (.getHeapMemoryUsage ^MemoryMXBean (ManagementFactory/getMemoryMXBean))]
    {:committed-mb (/ (double (.getCommitted u)) 1048576.0)
     :used-mb (/ (double (.getUsed u)) 1048576.0)
     :max-mb (/ (double (.getMax u)) 1048576.0)}))

(defn- rss-mb
  []
  (let [{:keys [exit out]} (sh/sh "ps" "-o" "rss=" "-p" (str (.pid (ProcessHandle/current))))]
    (when (zero? exit)
      (some-> (str/trim out) parse-long (/ 1024.0)))))

(defn- measure!
  [engines sink ^ConcurrentLinkedQueue ticks ^ConcurrentLinkedQueue starts measure-ms]
  (let [arrived (.get ^AtomicLong (:total sink))
        sent (mapv (comp :frames-sent se/get-stats) engines)
        cpu (cpu-by-role)
        gc0 (gc-snapshot)
        process (process-cpu-ns)
        _ (.clear ticks)
        _ (.clear starts)
        u0 (uptime-ms)
        t0 (System/nanoTime)
        _ (wait-ms! measure-ms)
        secs (/ (- (System/nanoTime) t0) 1e9)
        u1 (uptime-ms)
        process-ns (- (process-cpu-ns) process)
        gc (gc-delta gc0 (gc-snapshot))
        cpu (merge-with - (cpu-by-role) cpu)
        stats (mapv se/get-stats engines)
        s (vec starts)
        tick-times (vec ticks)
        gaps (mapv - (rest s) s)]
    {:secs secs
     :window-uptime-s [(/ u0 1e3) (/ u1 1e3)]
     :tick-times-ns tick-times
     :gaps-ns gaps
     :fps (mapv (fn [st before] (/ (- (:frames-sent st) before) secs)) stats sent)
     :tick-to-send-us (vec (keep :tick-to-send-us stats))
     :arrived (- (.get ^AtomicLong (:total sink)) arrived)
     :senders (count @(:senders sink))
     :gc-mxbean gc
     :cpu-ns cpu
     :process-ns process-ns}))

(defn- metrics
  [n {:keys [secs tick-times-ns gaps-ns fps tick-to-send-us arrived senders gc-mxbean cpu-ns process-ns]}]
  (let [cores-of #(/ (double %) (* 1e9 secs))
        java-ns (reduce + (vals cpu-ns))
        {:keys [avg-idn-us p95-idn-us max-idn-us]} (profiler/get-recent-stats 1000)
        sends (spread fps)]
    {:ticks-per-s (/ (count tick-times-ns) secs)
     :tick-ms (quantiles-ms tick-times-ns)
     :gap-ms (quantiles-ms gaps-ns)
     :late-20ms (count (filter #(> % 20000000) gaps-ns))
     :late-33ms (count (filter #(> % 33333333) gaps-ns))
     :send-fps sends
     :tick-to-send-ms (some-> (spread tick-to-send-us) (update-vals #(/ (double %) 1e3)))
     :engine-us {:mean avg-idn-us :p95 p95-idn-us :max max-idn-us}
     :arrived-per-laser-s (/ arrived secs n)
     :senders senders
     :gc-mxbean gc-mxbean
     :cpu-cores {:process (cores-of process-ns)
                 :show-clock (cores-of (:show-clock cpu-ns 0))
                 :engines (cores-of (:engines cpu-ns 0))
                 :sink (cores-of (:sink cpu-ns 0))
                 :other-java (cores-of (:other-java cpu-ns 0))
                 :jvm-own (cores-of (- process-ns java-ns))}}))

(defn- run!*
  [n warm-ms measure-ms]
  (let [sink (start-sink!)
        ticks (ConcurrentLinkedQueue.)
        starts (ConcurrentLinkedQueue.)
        tick! show-clock/tick!]
    (try
      (play! n (:port sink))
      (with-redefs [events/dispatch! (fn [_])
                    show-clock/tick! (fn timed
                                       ([now-ns] (timed now-ns (System/currentTimeMillis)))
                                       ([now-ns wall-ms]
                                        (.add starts (System/nanoTime))
                                        (let [t0 (System/nanoTime)
                                              out (tick! now-ns wall-ms)]
                                          (.add ticks (- (System/nanoTime) t0))
                                          out)))]
        (let [engines (mapv (fn [[id p]] (me/create-engine-for-projector id p))
                            (sort-by key (:projectors (state/get-raw-state))))]
          (try
            (show-clock/start!)
            (run! se/start! engines)
            (wait-ms! warm-ms)
            (let [m (measure! engines sink ticks starts measure-ms)]
              (assoc m
                     :metrics (metrics n m)
                     :errors (output-errors/snapshot)
                     :heap (heap)
                     :rss-mb (rss-mb)))
            (finally
              (se/stop-all! engines)
              (show-clock/stop!)))))
      (finally
        (stop-sink! sink)
        (reset-all!)))))

(defn- summary-line
  [tag n {:keys [metrics heap rss-mb errors]}]
  (let [{:keys [ticks-per-s tick-ms gap-ms late-20ms late-33ms send-fps engine-us gc-mxbean cpu-cores senders]} metrics
        gc-count (reduce + (map :count (vals gc-mxbean)))
        gc-ms (reduce + (map :time-ms (vals gc-mxbean)))]
    (format "bench %s n=%d ticks/s %.2f tick p99 %.2f max %.2f gap p99 %.2f p99.9 %.2f max %.2f late>20 %d late>33 %d send min %.1f med %.1f engine p95 %.0fus max %.0fus gc %d/%dms cpu %.2f jvm-own %.2f rss %.0fMB heap %.0f/%.0fMB senders %d errors %d"
            tag n (double ticks-per-s) (:p99 tick-ms 0.0) (:max tick-ms 0.0) (:p99 gap-ms 0.0) (:p999 gap-ms 0.0) (:max gap-ms 0.0)
            late-20ms late-33ms (double (:min send-fps 0.0)) (double (:median send-fps 0.0))
            (double (or (:p95 engine-us) 0)) (double (or (:max engine-us) 0))
            gc-count gc-ms (:process cpu-cores) (:jvm-own cpu-cores)
            (double (or rss-mb 0)) (:used-mb heap) (:committed-mb heap) senders (count errors))))

(defn -main
  []
  (let [n (env-long "BENCH_N")
        warm-ms (* 1000 (env-long "BENCH_WARM_S"))
        measure-ms (* 1000 (env-long "BENCH_MEASURE_S"))
        tag (env "BENCH_TAG")
        out (env "BENCH_OUT")
        busy0 (machine/other-busy-jvms)
        machine0 (machine/describe busy0)
        r (run!* n warm-ms measure-ms)
        busy1 (machine/other-busy-jvms)
        machine1 (machine/describe busy1)
        doc (-> r
                (dissoc :tick-times-ns)
                (assoc :tag tag :n n :arm (env "BENCH_ARM") :rep (some-> (env "BENCH_REP") parse-long)
                       :warm-s (/ warm-ms 1000) :measure-s (/ measure-ms 1000)
                       :machine-start machine0 :machine-end machine1
                       :busy-start busy0 :busy-end busy1
                       :vm-flags (vm-flags)
                       :input-arguments (vec (.getInputArguments (ManagementFactory/getRuntimeMXBean)))
                       :ok? (and (= n (:senders (:metrics r))) (every? pos? (:fps r)) (empty? (:errors r)))))
        f (io/file out "raw" (str tag ".edn"))]
    (io/make-parents f)
    (spit f (with-out-str (pp/pprint doc)))
    (println "machine-start" machine0)
    (println "machine-end" machine1)
    (println "vm-flags" (pr-str (:vm-flags doc)))
    (println (summary-line tag n doc))
    (flush)
    (shutdown-agents)
    (System/exit (if (:ok? doc) 0 3))))
