(ns laser-show.profiling.jfr-profiler
  "Java Flight Recorder: the show clock's FrameGenerationEvent for each
   tick's render (compile it once with clj -T:build compile-java). Record
   with the :jfr alias or jcmd, and open .jfr files in JDK Mission Control.")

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
