(ns laser-show.profiling.jfr-profiler
  "Java Flight Recorder: the show clock's frame event, a REPL recording and
   live spike detection.

   - emit-frame-event!: the show clock emits a FrameGenerationEvent for
     each tick's render (compile it once with clj -T:build compile-java).
   - start-recording! and dump-recording!: a recording of the last 5
     minutes, saved under ./profiling-results/jfr/. The :jfr alias's
     JVM-wide recording is a separate one, for jcmd and Mission Control.
   - start-spike-detection!: an alert when a frame takes longer than a
     threshold; spike-auto-dump! saves the recording the moment one does.

   Open .jfr files in JDK Mission Control."
  (:require [clojure.tools.logging :as log]
            [clojure.java.io :as io])
  (:import [jdk.jfr Configuration Recording]
           [jdk.jfr.consumer RecordingStream RecordedEvent]
           [java.time Duration]
           [java.nio.file Paths]
           [java.util.function Consumer]))

(declare stop-spike-detection!)

(def ^:private output-dir "./profiling-results/jfr")

(defn- ensure-output-dir!
  []
  (let [dir (io/file output-dir)]
    (when-not (.exists dir)
      (.mkdirs dir)
      (log/info "Created JFR output directory:" output-dir))))

(defonce ^:private !recording (atom nil))
(defonce ^:private !stream (atom nil))

(defn start-recording!
  "Start a JFR recording with the profile settings that keeps the last 5
   minutes, at most 100 MB, in place of the one started before. Returns the
   Recording, or nil when JFR refuses."
  []
  (when-let [^Recording old @!recording]
    (.close old)
    (reset! !recording nil))
  (ensure-output-dir!)
  (try
    (let [recording (doto (Recording. (Configuration/getConfiguration "profile"))
                      (.setMaxAge (Duration/ofMinutes 5))
                      (.setMaxSize (* 100 1024 1024))
                      (.setName "laser-show-continuous")
                      (.setToDisk true)
                      (.start))]
      (reset! !recording recording)
      (log/info "JFR recording started")
      (println "🔴 JFR recording started (the last 5 minutes, at most 100 MB)")
      recording)
    (catch Exception e
      (log/error "Failed to start JFR recording" e)
      (println "❌ Failed to start JFR recording:" (.getMessage e))
      nil)))

(defn dump-recording!
  "Save the recording start-recording! began as filename under
   ./profiling-results/jfr/; it keeps recording. Returns the file's path, or
   nil when there is no recording or the dump fails."
  [filename]
  (if-let [^Recording recording @!recording]
    (try
      (ensure-output-dir!)
      (let [full-path (str output-dir "/" filename)]
        (.dump recording (Paths/get full-path (into-array String [])))
        (log/info "JFR recording dumped" {:path full-path})
        (println (str "💾 Recording dumped to: " full-path))
        full-path)
      (catch Exception e
        (log/error "Failed to dump JFR recording" e)
        (println "❌ Failed to dump recording:" (.getMessage e))
        nil))
    (do
      (println "⚠️  No active recording. Call (start-recording!) first.")
      nil)))

(defn- print-spike [{:keys [total-time-us base-time-us effects-time-us effect-count point-count]}]
  (println (format "⚠️  SPIKE: %d µs total (base: %d µs, effects: %d µs) [effects: %d, points: %d]"
                   total-time-us base-time-us effects-time-us effect-count point-count)))

(defn start-spike-detection!
  "Watch the frame events live, in place of the watch started before, and
   call callback with {:total-time-us :base-time-us :effects-time-us
   :effect-count :point-count} for each frame longer than threshold-us
   microseconds. With no callback, print each one."
  ([threshold-us]
   (start-spike-detection! threshold-us print-spike))
  ([threshold-us callback]
   (stop-spike-detection!)
   (let [threshold-long (long threshold-us)
         event-consumer (reify Consumer
                          (accept [_ event]
                            (let [^RecordedEvent recorded-event event
                                  total (.getLong recorded-event "totalTimeUs")]
                              (when (> total threshold-long)
                                (callback {:total-time-us total
                                           :base-time-us (.getLong recorded-event "baseTimeUs")
                                           :effects-time-us (.getLong recorded-event "effectsTimeUs")
                                           :effect-count (.getInt recorded-event "effectCount")
                                           :point-count (.getInt recorded-event "pointCount")})))))
         stream (doto (RecordingStream.)
                  (.enable "laser_show.FrameGeneration")
                  (.onEvent "laser_show.FrameGeneration" event-consumer))]
     (future
       (try
         (.start stream)
         (catch Exception e
           (when-not (instance? InterruptedException e)
             (log/error "JFR stream error" e)))))
     (reset! !stream stream)
     (log/info "JFR spike detection started" {:threshold-us threshold-us})
     (println (format "👁️  Spike detection started (threshold: %d µs = %.2f ms)"
                      threshold-us (/ threshold-us 1000.0))))))

(defn stop-spike-detection!
  "Stop the watch start-spike-detection! began, if one runs."
  []
  (when-let [^RecordingStream stream @!stream]
    (try
      (.close stream)
      (catch Exception e
        (log/debug "Error closing JFR stream" e)))
    (reset! !stream nil)
    (log/info "JFR spike detection stopped")
    (println "👁️  Spike detection stopped")))

(defn spike-auto-dump!
  "Watch for frames longer than threshold-us microseconds, and save the
   recording start-recording! began the moment one comes, at most once
   each cooldown-sec seconds (30 with no cooldown-sec)."
  ([threshold-us]
   (spike-auto-dump! threshold-us 30))
  ([threshold-us cooldown-sec]
   (if-not @!recording
     (println "⚠️  No active recording. Call (start-recording!) first.")
     (let [last-dump (atom 0)
           cooldown-ms (* (long cooldown-sec) 1000)]
       (start-spike-detection! threshold-us
         (fn [{:keys [total-time-us]}]
           (let [now (System/currentTimeMillis)]
             (when (> (- now (long @last-dump)) cooldown-ms)
               (reset! last-dump now)
               (println (format "⚠️  SPIKE: %d µs - Auto-dumping recording..." total-time-us))
               (dump-recording! (format "spike-%dus-%d.jfr" total-time-us now))))))
       (println (format "🤖 Auto-dump enabled (threshold: %d µs, cooldown: %d sec)"
                        threshold-us cooldown-sec))))))

(def ^:private frame-event-method
  (delay
    (try
      (let [cls (Class/forName "laser_show.profiling.FrameGenerationEvent")]
        (.getMethod cls "emit" (into-array Class [Long/TYPE Long/TYPE Integer/TYPE Integer/TYPE])))
      (catch Throwable _ nil))))

(defn emit-frame-event!
  "Emit a FrameGenerationEvent to JFR: the show clock's call for each
   tick's render, with :base-time-us, :effects-time-us (microseconds),
   :effect-count and :point-count. Nothing happens when the event class
   isn't compiled."
  [{:keys [base-time-us effects-time-us effect-count point-count]}]
  (when-let [^java.lang.reflect.Method m @frame-event-method]
    (try
      (.invoke m nil (to-array [(long base-time-us)
                                (long effects-time-us)
                                (int effect-count)
                                (int point-count)]))
      (catch Exception _
        nil))))
