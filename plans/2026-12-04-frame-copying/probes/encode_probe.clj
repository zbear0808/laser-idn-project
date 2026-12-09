;; The encoder's steps alone (phase 4, plans/2026-12-02-encode-garbage.md@e842569c):
;; bytes per call of what an engine does to a frame before it sends it, on
;; the scorecard's 1,000-point circle in standard-config (16-bit XY, 8-bit
;; colour), in the modes of the encode-garbage plan's probe
;; (plans/2026-12-01-agent-practices-review/as-built/g5.md@40257272), and
;; LSPS's point encoder (sample-format/encode-points!) on the same points.
;; 3,000 calls to warm up, then the mean of 500, as the scorecard counts.
;; From the worktree's root:
;;   clj -J-Dprobe.modes=encode,packet -M:mac-arm -i plans/2026-12-04-frame-copying/probes/encode_probe.clj
;; (every mode when probe.modes is unset). Add -J-XX:-DoEscapeAnalysis
;; -J-XX:+UseSerialGC -J-Xmx1g before -M for the scorecard's counts, the
;; same in any order; with escape analysis on, what C2 removes depends on
;; what ran before, so count one mode a JVM.
(ns perf.encode-probe
  (:require [clojure.string :as str]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as oc]
            [laser-show.idn.stream :as stream]
            [laser-show.output.lsps :as lsps]
            [laser-show.output.sample-format :as sf])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]
           [java.nio ByteBuffer]))

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(defn- allocated ^long [] (.getCurrentThreadAllocatedBytes mx))
(def ^:private sink (volatile! 0))

(defn- bytes-per-call ^double [f]
  (dotimes [i 3000] (vreset! sink (f i)))
  (let [before (allocated)]
    (dotimes [i 500] (vreset! sink (f i)))
    (/ (- (allocated) before) 500.0)))

(defn- machine []
  (let [os (ManagementFactory/getOperatingSystemMXBean)
        args (.getInputArguments (ManagementFactory/getRuntimeMXBean))]
    (format "%s %s, %d cores, load average %.2f, Java %s, EA %s, GC %s"
            (System/getProperty "os.name") (System/getProperty "os.arch")
            (.availableProcessors (Runtime/getRuntime)) (.getSystemLoadAverage os) (System/getProperty "java.version")
            (if (some #{"-XX:-DoEscapeAnalysis"} args) "off" "on")
            (or (some #(second (re-find #"-XX:\+Use(\w+GC)" %)) args) "default"))))

(def ^:private frame
  (vec (for [i (range 1000)]
         (let [a (* 2.0 Math/PI (/ i 1000.0))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(def ^:private buf (stream/create-packet-buffer))
(def ^:private cfg oc/standard-config)
(def ^:private sanitized (frame-rules/sanitize-frame frame))
(def ^:private packet (stream/frame->packet buf sanitized 0 1000 40040 :output-config cfg))
(def ^:private lsps-layout (sf/compile-layout lsps/point-layout))
(def ^:private ^ByteBuffer lsps-buf (ByteBuffer/allocate (* 1000 (sf/bytes-per-point lsps-layout))))

(def ^:private modes
  (array-map
   "encode" (fn [_] (let [pts (frame-rules/sanitize-frame frame)
                          p (stream/frame->packet buf pts 0 1000 40040 :output-config cfg)]
                      (hello/wrap-channel-message p {:sequence 1})))
   "sanitize" (fn [_] (frame-rules/sanitize-frame frame))
   "packet" (fn [_] (stream/frame->packet buf sanitized 0 1000 40040 :output-config cfg))
   "wrap" (fn [_] (hello/wrap-channel-message packet {:sequence 1}))
   "points" (fn [_] (.clear ^ByteBuffer buf)
              (doseq [p sanitized] (stream/write-point! buf p cfg)) 0)
   "xy" (fn [_] (doseq [p sanitized]
                  (oc/normalized->output-xy (p 0) 16) (oc/normalized->output-xy (p 1) 16)) 0)
   "color" (fn [_] (doseq [p sanitized]
                     (oc/normalized->output-color (p 2) 8) (oc/normalized->output-color (p 3) 8)
                     (oc/normalized->output-color (p 4) 8)) 0)
   "loop" (fn [_] (doseq [p sanitized] (vreset! sink p)) 0)
   "lsps" (fn [_] (.clear lsps-buf) (sf/encode-points! lsps-layout lsps-buf frame 0 1000))))

(let [wanted (some-> (System/getProperty "probe.modes") (str/split #","))]
  (assert (= 8024 (alength ^bytes ((modes "encode") 0))))
  (println (machine))
  (doseq [mode (or wanted (keys modes))]
    (println (format "  %-9s %,10.0f bytes a call" mode (bytes-per-call (modes mode))))))
(shutdown-agents)
(System/exit 0)
