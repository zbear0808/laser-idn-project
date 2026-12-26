(ns laser-show.perf.stress-test
  "200 lasers, each in a zone group of its own and drawn by its own item of one
   cue: a 500-point circle turned by a rotation a sine of its own period and
   phase drives. stage-times times each stage of a tick on one thread; live
   streams every laser through its own engine to a loopback sink at 60 Hz.
   ^:performance, printing its numbers: clj -M:<platform>:test-timing stress"
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.input.store :as store]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.machine :as machine]
            [laser-show.test-support.rigs :as rigs])
  (:import [java.lang.management ManagementFactory ThreadMXBean]
           [java.net DatagramPacket DatagramSocket InetAddress InetSocketAddress SocketTimeoutException]
           [java.util.concurrent ConcurrentLinkedQueue]
           [java.util.concurrent.atomic AtomicLong]))

(def ^:private ^:const lasers 200)
(def ^:private ^:const points 500)
(def ^:private ^:const tick-ns 16666667)
(def ^:private budget-ms (/ tick-ns 1e6))
(def ^:private cores (.availableProcessors (Runtime/getRuntime)))

(defn- stress-state
  [n port items]
  (let [rig (rigs/stress-rig n)]
    (-> (domains/build-initial-state)
        (assoc :projectors (cond-> (:projectors rig)
                             port (update-vals #(assoc % :host "127.0.0.1" :port port)))
               :rig (:rig rig)
               :zone-groups (:zone-groups rig))
        (tg/set-cues {[0 0] {:items items}})
        (assoc-in [:timing :bpm] domains/default-bpm))))

(defn- pids [n] (mapv rigs/pid (range 1 (inc n))))

(defn- play!
  [n port items]
  (state/init-state! (stress-state n port items))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (store/clear-continuous-values!)
  (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0}))

(defn- reset-all!
  []
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (state/init-state! (domains/build-initial-state)))

(defn- ms-stats
  [nanos]
  (let [v (vec (sort nanos))
        n (count v)
        at (fn [q] (/ (double (nth v (min (dec n) (long (* q n))))) 1e6))]
    {:median (at 0.5) :p95 (at 0.95) :p99 (at 0.99) :max (at 1.0)
     :mean (/ (double (reduce + v)) (* 1e6 n))}))

(defn- line
  [label {:keys [median p95 p99 max mean]}]
  (println (format "  %-28s median %6.2f ms  p95 %6.2f  p99 %6.2f  max %6.2f  mean %6.2f"
                   label median p95 p99 max mean)))

(defn- lap
  [^ConcurrentLinkedQueue q f]
  (let [t0 (System/nanoTime)
        out (f)]
    (.add q (- (System/nanoTime) t0))
    out))

(defn- frames-of
  [snapshot ps]
  (mapv #(me/projector-frame % snapshot) ps))

(defn- stage-ticks
  [ps ticks]
  (let [qs (into {} (map (fn [k] [k (ConcurrentLinkedQueue.)])) [:tick :frames :sanitize :packet :total])
        enc (stream/encoder output-config/standard-config 0 stream/DEFAULT_SERVICE_ID stream/SERVICE_MODE_GRAPHIC_DISCRETE)
        buf (stream/create-packet-buffer hello/HEADER_SIZE)]
    (dotimes [i ticks]
      (lap (:total qs)
           (fn []
             (let [snapshot (lap (:tick qs) #(show-clock/tick! (* (long i) tick-ns)))
                   frames (lap (:frames qs) #(frames-of snapshot ps))
                   clean (lap (:sanitize qs) #(mapv (fn [f] (frame-rules/sanitize-frame f)) frames))]
               (lap (:packet qs)
                    #(run! (fn [f]
                             (stream/write-message! buf enc f hello/HEADER_SIZE 1000 40040 false false false)
                             (hello/put-packet-header! buf hello/CMD_RT_CHANNEL_MESSAGE 0 1))
                           clean))))))
    (update-vals qs (comp ms-stats vec))))

(defn- probe-stages!
  [n items]
  (try
    (play! n nil items)
    (with-redefs [events/dispatch! (fn [_])]
      (let [ps (pids n)
            first-frames (frames-of (show-clock/tick! 0) ps)
            later-frames (frames-of (show-clock/tick! (* 30 tick-ns)) ps)]
        (stage-ticks ps 300)
        (assoc (stage-ticks ps 600)
               :first-frames first-frames
               :later-frames later-frames
               :errors (output-errors/snapshot))))
    (finally
      (reset-all!))))

(deftest ^:performance stage-times-at-200-lasers-test
  (let [runs (into (sorted-map) (map (fn [n] [n (probe-stages! n (rigs/stress-items n points))])) [50 100 lasers])
        {:keys [tick frames sanitize packet total first-frames later-frames errors]} (get runs lasers)
        engine-side (+ (:median frames) (:median sanitize) (:median packet))]
    (println (format "stress, stage probe on one thread: %d lasers, each its own group and item, %d-point circles turned by a sine (%s)"
                     lasers points (machine/describe)))
    (line "the show clock's tick" tick)
    (line "every laser's frame" frames)
    (line "every laser's sanitize" sanitize)
    (line "every laser's IDN packet" packet)
    (line "all of it, one tick" total)
    (println (format "  the tick is %.0f%% of the %.2f ms budget; the engines' share is %.2f ms of CPU a tick (%.1f µs a laser), %.2f ms spread over %d cores"
                     (* 100.0 (/ (:median tick) budget-ms)) budget-ms engine-side
                     (/ (* 1e3 engine-side) lasers) (/ engine-side cores) cores))
    (println "  medians by laser count:")
    (doseq [[n r] runs]
      (println (format "    %3d lasers: tick %6.2f ms, frames %6.2f, sanitize %6.2f, packet %6.2f, all %6.2f"
                       n (:median (:tick r)) (:median (:frames r)) (:median (:sanitize r))
                       (:median (:packet r)) (:median (:total r)))))
    (testing "every laser draws its own picture, and it moves"
      (is (every? #(< points (count %)) first-frames))
      (is (= lasers (count (distinct first-frames))))
      (is (every? true? (map not= first-frames later-frames))))
    (is (empty? errors))))

(deftest ^:performance stage-times-static-rotation-at-200-lasers-test
  (let [{:keys [tick frames sanitize packet total first-frames later-frames errors]}
        (probe-stages! lasers (rigs/static-stress-items lasers points 30.0))]
    (println (format "stress, stage probe on one thread: %d lasers, each its own group and item, %d-point circles turned a still 30° (%s)"
                     lasers points (machine/describe)))
    (line "the show clock's tick" tick)
    (line "every laser's frame" frames)
    (line "every laser's sanitize" sanitize)
    (line "every laser's IDN packet" packet)
    (line "all of it, one tick" total)
    (testing "every laser draws its own picture, and it stays still"
      (is (every? #(< points (count %)) first-frames))
      (is (= lasers (count (distinct first-frames))))
      (is (= first-frames later-frames)))
    (is (empty? errors))))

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

(defn- spread
  [xs]
  (let [v (vec (sort xs))]
    {:min (first v) :median (nth v (quot (count v) 2)) :max (peek v)}))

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
    (reduce (fn [acc ^java.lang.management.ThreadInfo info]
              (if info
                (let [ns (.getThreadCpuTime mx (.getThreadId info))]
                  (if (pos? ns) (update acc (role (.getThreadName info)) (fnil + 0) ns) acc))
                acc))
            {}
            (.getThreadInfo mx (.getAllThreadIds mx)))))

(defn- process-cpu-ns
  ^long []
  (.getProcessCpuTime ^com.sun.management.OperatingSystemMXBean (ManagementFactory/getOperatingSystemMXBean)))

(def ^:private warm-up-ms 4000)
(def ^:private measured-ms 10000)

(defn- report-live!
  [{:keys [secs tick-times gaps fps stats arrived senders cpu process-ns]}]
  (let [{:keys [frame-us send-us total]} (first (:outputs (profiler/recent-stats (System/nanoTime))))
        sends (spread fps)
        latency (spread (keep :tick-to-send-us stats))
        cores-of #(/ (double %) (* 1e9 secs))
        java-ns (reduce + (vals cpu))]
    (println (format "stress, live: %d engines and the show clock for %.1f s, to one loopback sink (%s)"
                     lasers secs (machine/describe)))
    (println (format "  show clock: %.1f ticks a second of %d" (/ (count tick-times) secs) show-clock/TICK_HZ))
    (line "the show clock's tick" (ms-stats tick-times))
    (line "between ticks" (ms-stats gaps))
    (println (format "  engine send rate, frames a second: min %.1f, median %.1f, max %.1f"
                     (:min sends) (:median sends) (:max sends)))
    (println (format "  tick to send, smoothed per engine: min %.2f ms, median %.2f, max %.2f"
                     (/ (:min latency) 1e3) (/ (:median latency) 1e3) (/ (:max latency) 1e3)))
    (println (format "  a send's render, frame and send, last second: mean %.0f µs (frame %.0f, send %.0f), p95 %.0f, max %.0f"
                     (:avg-us total) frame-us send-us (:p95-us total) (:max-us total)))
    (println (format "  arrived: %.1f datagrams a laser a second, from %d senders" (/ arrived secs lasers) senders))
    (println (format "  CPU, in cores busy: the process %.2f of %d; show clock %.2f, engines %.2f, sink %.2f, other Java threads %.2f, the JVM's own (GC, JIT) %.2f"
                     (cores-of process-ns) cores (cores-of (:show-clock cpu 0)) (cores-of (:engines cpu 0))
                     (cores-of (:sink cpu 0)) (cores-of (:other-java cpu 0)) (cores-of (- process-ns java-ns))))))

(defn- measure-live!
  [engines sink ticks starts]
  (let [arrived (.get ^AtomicLong (:total sink))
        sent (mapv (comp :frames-sent se/get-stats) engines)
        cpu (cpu-by-role)
        process (process-cpu-ns)
        _ (.clear ^ConcurrentLinkedQueue ticks)
        _ (.clear ^ConcurrentLinkedQueue starts)
        t0 (System/nanoTime)
        _ (wait-ms! measured-ms)
        secs (/ (- (System/nanoTime) t0) 1e9)
        stats (mapv se/get-stats engines)
        s (vec starts)]
    {:secs secs
     :tick-times (vec ticks)
     :gaps (mapv - (rest s) s)
     :fps (mapv (fn [st before] (/ (- (:frames-sent st) before) secs)) stats sent)
     :stats stats
     :arrived (- (.get ^AtomicLong (:total sink)) arrived)
     :senders (count @(:senders sink))
     :cpu (merge-with - (cpu-by-role) cpu)
     :process-ns (- (process-cpu-ns) process)}))

(deftest ^:performance live-200-lasers-test
  (let [sink (start-sink!)
        ticks (ConcurrentLinkedQueue.)
        starts (ConcurrentLinkedQueue.)
        tick! show-clock/tick!]
    (try
      (play! lasers (:port sink) (rigs/stress-items lasers points))
      (with-redefs [events/dispatch! (fn [_])
                    show-clock/tick! (fn timed
                                       ([now-ns] (timed now-ns (System/currentTimeMillis)))
                                       ([now-ns wall-ms]
                                        (.add starts (System/nanoTime))
                                        (lap ticks #(tick! now-ns wall-ms))))]
        (let [engines (mapv (fn [[id p]] (me/create-engine-for-projector id p))
                            (sort-by key (:projectors (state/get-raw-state))))]
          (try
            (show-clock/start!)
            (run! se/start! engines)
            (wait-ms! warm-up-ms)
            (let [{:keys [fps senders] :as run} (measure-live! engines sink ticks starts)]
              (report-live! run)
              (is (= lasers senders) "every laser's engine reached the sink")
              (is (every? pos? fps) "every engine sent")
              (is (empty? (output-errors/snapshot))))
            (finally
              (se/stop-all! engines)
              (show-clock/stop!)))))
      (finally
        (stop-sink! sink)
        (reset-all!)))))
