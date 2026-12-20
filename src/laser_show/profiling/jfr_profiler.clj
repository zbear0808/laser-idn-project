(ns laser-show.profiling.jfr-profiler
  "Java Flight Recorder: the show clock's FrameGenerationEvent for each
   tick's render (compile it once with clj -T:build compile-java). Record
   with the :jfr alias or jcmd, and open .jfr files in JDK Mission Control."
  (:import [jdk.jfr FlightRecorder Recording RecordingState]))

(defn recording?
  "Is a JFR recording running now? False when the flight recorder was never
   started, without starting it."
  []
  (and (FlightRecorder/isInitialized)
       (boolean (some #(= RecordingState/RUNNING (.getState ^Recording %))
                      (.getRecordings (FlightRecorder/getFlightRecorder))))))

(def ^:private frame-event-method
  (delay
    (try
      (let [cls (Class/forName "laser_show.profiling.FrameGenerationEvent")]
        (.getMethod cls "emit" (into-array Class [Long/TYPE Long/TYPE Integer/TYPE Integer/TYPE])))
      (catch Throwable _ nil))))

(defn emit-frame-event!
  "Emit a FrameGenerationEvent to JFR for a tick's render: :base-time-us,
   :effects-time-us, :effect-count, :point-count. Nothing when the event
   class isn't compiled."
  [{:keys [base-time-us effects-time-us effect-count point-count]}]
  (when-let [^java.lang.reflect.Method m @frame-event-method]
    (try
      (.invoke m nil (to-array [(long base-time-us)
                                (long effects-time-us)
                                (int effect-count)
                                (int point-count)]))
      (catch Exception _
        nil))))
