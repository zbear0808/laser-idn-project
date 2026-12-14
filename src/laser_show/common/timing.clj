(ns laser-show.common.timing
  "Timing utilities for precise time measurement and delays.
   Provides high-resolution timing functions for real-time applications."
  (:import [java.util.concurrent.locks LockSupport]))

(set! *unchecked-math* :warn-on-boxed)

(defn nanotime
  "A monotonic clock in nanoseconds (System/nanoTime): only differences
   mean anything, not wall-clock time."
  ^long []
  (System/nanoTime))

(def ^:private ^:const ^long max-park-nanos 5000000)

(defn park-until
  "Parks the calling thread until System/nanoTime reaches target-time-nanos,
   never before, in parks of at most 5 ms (never busy-waits), returning early
   once (keep-waiting?) is false."
  [^long target-time-nanos keep-waiting?]
  (loop []
    (let [wait (unchecked-subtract target-time-nanos (System/nanoTime))]
      (when (and (pos? wait) (keep-waiting?))
        (LockSupport/parkNanos (min wait max-park-nanos))
        (recur)))))

(defn next-deadline
  "When the frame or tick after the one due at deadline starts: an interval
   later, or, more than an interval late, an interval from now (missed ones
   skipped). The show clock's and the engines' pacing."
  ^long [^long deadline ^long now ^long interval]
  (let [next (+ deadline interval)]
    (if (> (- now next) interval)
      (+ now interval)
      next)))

(defn ms->nanos
  "Convert milliseconds to nanoseconds."
  ^long [^long ms]
  (* ms 1000000))

(defn nanos->ms
  "Convert nanoseconds to whole milliseconds, rounded toward zero."
  ^long [^long nanos]
  (quot nanos 1000000))

(defn nanos->micros
  "Convert nanoseconds to microseconds."
  ^long [^long nanos]
  (quot nanos 1000))

(defn fps->interval-nanos
  "The frame interval of fps, in nanoseconds: 33333333 at 30."
  ^long [^long fps]
  (quot 1000000000 fps))

(defn current-time-ms
  "The event's :time, else the system time in ms."
  [event]
  (or (:time event) (System/currentTimeMillis)))

(defn event-time
  "When an input happened: the event's :input-time, else its :time, else the
   system time in ms."
  [event]
  (or (:input-time event) (current-time-ms event)))
