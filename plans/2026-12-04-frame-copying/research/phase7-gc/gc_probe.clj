;; The frame path under one GC (plans/2026-12-04-frame-copying §1.3, Q6; a
;; scratch probe for phase 7's design). One JVM per GC configuration; run
;; from the worktree's root:
;;   clj -J-XX:+UseZGC -M:mac-arm:dev -i scratch/gc/gc_probe.clj
;; scratch/gc/run_matrix.sh runs the configurations, interleaved, under the
;; shared timing lock. One thread, as copy_map.clj: the app runs each
;; laser's part on its own engine thread.
;;
;; Parts:
;;   footprint   bytes a point [x y r g b] takes (5 fresh Doubles)
;;   realistic   copy_map's realistic tick: the clock's render, then each
;;               laser's engine frame (compose, guard, effects, safety),
;;               sanitize and encode, the preview and the cue warnings; the
;;               engines alone on each fresh tick (the render untimed) and
;;               on one tick over and over
;;   stress      one laser of the stress load (21,040 points composed):
;;               walks that only load (walk-x, walk-5), a copy through one
;;               transient, then the guard, sanitize and encode as the
;;               engine runs them, on frames built once ("built", as
;;               guard_probe.clj times them); again after System/gc (the
;;               frame compacted); then the laser's engine path on each
;;               fresh tick (the render untimed), as the app runs it
;;   small       the same walks, copy and guard on a 2,000-point circle
;; Each line: median, p10, p90, p99, max µs a call; thread CPU and user µs
;; a call (CPU − user is system time); bytes a call (ThreadMXBean); wall
;; over CPU; the GC collections (count, ms) during the timed calls, and for
;; frames built once, since the frame was built.
(ns perf.gc-probe
  (:require [clojure.string :as str]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.routing.compose :as compose])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management GarbageCollectorMXBean ManagementFactory]
           [java.util Arrays Iterator List]))

(load-file "plans/2026-12-04-frame-copying/probes/scenarios.clj")
(alias 'sc 'perf.scenarios)

(set! *warn-on-reflection* true)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(def ^:private ^"[Ljava.lang.Object;" sink (object-array 1))
(def ^:private profile? (set (some-> (System/getProperty "probe.profile") (str/split #","))))
(def ^:private only (some-> (System/getProperty "probe.only") keyword))
(def ^:private scale (Double/parseDouble (System/getProperty "probe.scale" "1")))
(def ^:private ^:dynamic *built* nil)

(defn- scaled ^long [n] (long (Math/ceil (* scale (long n)))))

(defn- gc-state []
  (into (sorted-map)
        (for [^GarbageCollectorMXBean b (ManagementFactory/getGarbageCollectorMXBeans)]
          [(.getName b) [(.getCollectionCount b) (.getCollectionTime b)]])))

(defn- gc-delta [a b]
  (let [d (into (sorted-map)
                (keep (fn [[k [c t]]]
                        (let [[c0 t0] (get a k [0 0])
                              dc (- (long c) (long c0))]
                          (when (pos? dc) [k [dc (- (long t) (long t0))]]))))
                b)]
    (if (seq d) d "-")))

(defn- at ^long [^longs sorted p]
  (aget sorted (min (dec (alength sorted)) (long (Math/floor (* (double p) (alength sorted)))))))

(defn- report [label ^longs ts cpu user bytes wall gcs since]
  (let [runs (alength ts)]
    (Arrays/sort ts)
    (println (format "  %-26s med %9.1f p10 %9.1f p90 %9.1f p99 %9.1f max %9.1f | cpu %9.1f user %9.1f | %,12.0f B | wall/cpu %.2f | gc %s%s"
                     label (/ (at ts 0.5) 1e3) (/ (at ts 0.1) 1e3) (/ (at ts 0.9) 1e3) (/ (at ts 0.99) 1e3)
                     (/ (aget ts (dec runs)) 1e3) (/ (double cpu) 1e3 runs) (/ (double user) 1e3 runs)
                     (/ (double bytes) runs) (/ (double wall) (max 1 (long cpu))) gcs
                     (if since (str " | since built " since) "")))
    (flush)))

(defn- measure
  "Time (f) runs times after warm calls; print one line under label."
  [label f warm runs]
  (dotimes [_ (scaled warm)] (aset sink 0 (f)))
  (let [runs (scaled runs)
        ts (long-array runs)
        since (some-> *built* (gc-delta (gc-state)))
        g0 (gc-state)
        b0 (.getCurrentThreadAllocatedBytes mx)
        c0 (.getCurrentThreadCpuTime mx)
        u0 (.getCurrentThreadUserTime mx)
        w0 (System/nanoTime)]
    (dotimes [i runs]
      (let [t0 (System/nanoTime)]
        (aset sink 0 (f))
        (aset ts i (- (System/nanoTime) t0))))
    (let [wall (- (System/nanoTime) w0)]
      (report label ts (- (.getCurrentThreadCpuTime mx) c0) (- (.getCurrentThreadUserTime mx) u0)
              (- (.getCurrentThreadAllocatedBytes mx) b0) wall (gc-delta g0 (gc-state)) since))))

(defn- measure-fresh
  "Time (f (setup)) runs times after warm calls, (setup) untimed before
   each; bytes and CPU are the timed part's, the GCs the whole batch's."
  [label setup f warm runs]
  (dotimes [_ (scaled warm)] (aset sink 0 (f (setup))))
  (let [runs (scaled runs)
        ts (long-array runs)
        acc (long-array 3)
        g0 (gc-state)]
    (dotimes [i runs]
      (let [x (setup)
            b0 (.getCurrentThreadAllocatedBytes mx)
            c0 (.getCurrentThreadCpuTime mx)
            u0 (.getCurrentThreadUserTime mx)
            t0 (System/nanoTime)]
        (aset sink 0 (f x))
        (aset ts i (- (System/nanoTime) t0))
        (aset acc 0 (+ (aget acc 0) (- (.getCurrentThreadAllocatedBytes mx) b0)))
        (aset acc 1 (+ (aget acc 1) (- (.getCurrentThreadCpuTime mx) c0)))
        (aset acc 2 (+ (aget acc 2) (- (.getCurrentThreadUserTime mx) u0)))))
    (report label ts (aget acc 1) (aget acc 2) (aget acc 0) (areduce ts j s 0 (+ s (aget ts j)))
            (gc-delta g0 (gc-state)) nil)))

(defmacro ^:private profiled
  "body, inside an itimer CPU profile when probe.profile names this part."
  [part & body]
  `(if (contains? profile? ~part)
     (let [start# (requiring-resolve 'clj-async-profiler.core/start)
           stop# (requiring-resolve 'clj-async-profiler.core/stop)]
       (start# {:event :itimer :interval 200000})
       (try ~@body
            (finally (println "  profile:" (str (stop# {:title (str "gc-probe " ~part " " (sc/machine))}))))))
     (do ~@body)))


;; What the stages read and do

(defn- walk-x ^double [^List frame]
  (let [it (.iterator frame)]
    (loop [acc 0.0]
      (if (.hasNext it)
        (recur (+ acc (double (nth (.next it) 0))))
        acc))))

(defn- walk-5 ^double [^List frame]
  (let [^Iterator it (.iterator frame)]
    (loop [acc 0.0]
      (if (.hasNext it)
        (let [p (.next it)]
          (recur (+ acc (double (nth p 0)) (double (nth p 1)) (double (nth p 2)) (double (nth p 3)) (double (nth p 4)))))
        acc))))

(defn- copy [frame] (persistent! (reduce conj! (transient []) frame)))

(def ^:private packet-buf (stream/create-packet-buffer))

(defn- encode [points]
  (when (seq points)
    (hello/wrap-channel-message
     (stream/frame->packet packet-buf points 0 1000 40040 :output-config output-config/standard-config)
     {:sequence 1})))

(defn- engine-path
  "What laser p's engine thread does with snapshot s: its frame (compose, the
   guard, projector effects, the safety zone), sanitize, encode."
  [p s]
  (some-> (#'multi-engine/projector-frame p s) frame-rules/sanitize-frame encode))


;; The parts

(defn- uptime-s [] (/ (.getUptime (ManagementFactory/getRuntimeMXBean)) 1000.0))

(defn- footprint []
  (let [n 20000
        out (object-array n)
        b0 (.getCurrentThreadAllocatedBytes mx)]
    (dotimes [i n]
      (let [d (double i)]
        (aset out i [(Double/valueOf d) (Double/valueOf (+ d 0.5)) (Double/valueOf (+ d 0.25))
                     (Double/valueOf (+ d 0.125)) (Double/valueOf (+ d 0.0625))])))
    (let [b (- (.getCurrentThreadAllocatedBytes mx) b0)]
      (aset sink 0 out)
      (println (format "  a point [x y r g b], 5 fresh Doubles: %.1f bytes" (/ (double b) n))))))

(defn- realistic []
  (sc/play! (sc/realistic-state) sc/realistic-cells)
  (let [lasers (sc/pids (sc/tick! 0))
        i (volatile! 0)
        engines (fn [s] (doseq [p lasers] (engine-path p s)) s)
        tick (fn []
               (let [s (engines (sc/tick! (vswap! i inc)))]
                 (some-> (:preview s) deref)
                 (compose/cue-warnings (:cues s) (:routing s))
                 s))
        s (tick)]
    (println (str "== realistic: legacy rig, " (count lasers) " lasers, 3 cues (" (sc/machine) ") at " (uptime-s) " s"))
    (profiled "realistic"
      (measure "tick (render+engines)" tick 600 1500)
      (measure-fresh "engines, fresh tick" #(sc/tick! (vswap! i inc)) engines 600 1500)
      (measure "engines, one tick" #(engines s) 600 1500)
      (measure "render only" #(sc/tick! (vswap! i inc)) 600 1500))))

(defn- stress []
  (sc/play! (sc/stress-state) sc/stress-cells)
  (let [s (sc/tick! 3)
        r (:routing s)
        p (first (sc/pids s))
        frame (:frame (compose/projector-frame (:cues s) r p))
        {:keys [scan-rate fit]} (get-in r [:outputs p])
        guarded (:frame (fit-guard/guard frame scan-rate fit))
        sanitized (frame-rules/sanitize-frame guarded)
        built (gc-state)
        i (volatile! 3)
        stages (fn [tag]
                 (measure (str "walk-x " tag) #(walk-x frame) 200 300)
                 (measure (str "walk-5 " tag) #(walk-5 frame) 200 300)
                 (measure (str "copy " tag) #(copy frame) 150 250)
                 (measure (str "guard " tag) #(fit-guard/guard frame scan-rate fit) 150 250)
                 (measure (str "sanitize " tag) #(frame-rules/sanitize-frame guarded) 150 250)
                 (measure (str "encode " tag) #(encode sanitized) 150 250))]
    (println (format "== stress: laser %s of %d, %,d points composed, %,d guarded (%s) at %.1f s"
                     p (count (sc/pids s)) (count frame) (count guarded) (sc/machine) (uptime-s)))
    (binding [*built* built]
      (profiled "built" (stages "built"))
      (System/gc) (System/gc)
      (stages "after gc"))
    (profiled "fresh"
      (measure-fresh "engine path, fresh tick" #(sc/tick! (vswap! i inc)) #(engine-path p %) 40 150))
    (measure-fresh "compose, fresh tick" #(sc/tick! (vswap! i inc)) #(compose/projector-frame (:cues %) (:routing %) p) 20 60)))

(defn- small []
  (sc/play! (sc/stress-state) sc/stress-cells)
  (let [s (sc/tick! 3)
        {:keys [scan-rate fit]} (get-in (:routing s) [:outputs (first (sc/pids s))])
        circle (into [[0.5 0.0 0.0 0.0 0.0]]
                     (map (fn [i] (let [a (/ (* 2.0 Math/PI i) 1999)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 1.0 1.0])))
                     (range 1999))]
    (println (str "== small: a 2,000-point circle (" (sc/machine) ") at " (uptime-s) " s"))
    (measure "walk-x" #(walk-x circle) 2000 2000)
    (measure "walk-5" #(walk-5 circle) 2000 2000)
    (measure "copy" #(copy circle) 2000 2000)
    (measure "guard" #(fit-guard/guard circle scan-rate fit) 2000 2000)))

(defn -main []
  (println "args:" (vec (.getInputArguments (ManagementFactory/getRuntimeMXBean))))
  (println "heap max" (quot (.maxMemory (Runtime/getRuntime)) (* 1024 1024)) "MB")
  (when (or (nil? only) (= only :footprint)) (footprint))
  (when (or (nil? only) (= only :realistic)) (realistic))
  (when (or (nil? only) (= only :stress)) (stress))
  (when (or (nil? only) (= only :small)) (small))
  (println "gc over the run:" (gc-state) "at" (uptime-s) "s"))

(when-not (System/getProperty "probe.repl")
  (-main)
  (flush)
  (shutdown-agents)
  (System/exit 0))
