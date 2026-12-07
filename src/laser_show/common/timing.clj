(ns laser-show.common.timing
  "Timing utilities for precise time measurement and delays.
   Provides high-resolution timing functions for real-time applications."
  (:import [java.util.concurrent.locks LockSupport]))

(set! *unchecked-math* :warn-on-boxed)

(defn nanotime
  "Get current time in nanoseconds from an arbitrary starting point.
   This is a monotonic clock that is not affected by system clock changes.
   Suitable for measuring elapsed time with nanosecond precision.
   
   Note: The returned value is only meaningful when compared to other
   nanotime values. It does not represent wall-clock time."
  ^long []
  (System/nanoTime))

(def ^:const ^long max-park-nanos
  "Longest single park in park-until (5 ms), so it notices keep-waiting?
   turning false within that time."
  5000000)

(defn park-until
  "Park the calling thread until System/nanoTime reaches target-time-nanos.
   Returns early once (keep-waiting?) is false.

   It never busy-waits: it parks with LockSupport/parkNanos, at most
   max-park-nanos at a time. It can return a little after the target (the
   OS's wake-up latency), never before it."
  [^long target-time-nanos keep-waiting?]
  (loop []
    (let [wait (unchecked-subtract target-time-nanos (System/nanoTime))]
      (when (and (pos? wait) (keep-waiting?))
        (LockSupport/parkNanos (min wait max-park-nanos))
        (recur)))))

(defn next-deadline
  "When the frame (or tick) after the one due at deadline should start: one
   interval later. If now is already more than one interval past that, the
   missed ones are skipped and the next starts an interval from now. Used by
   the show clock and by engines pacing themselves."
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
  "Convert FPS to frame interval in nanoseconds.
   
   Example:
   ```clojure
   (fps->interval-nanos 30)
   ;; => 33333333  ; 33.33ms in nanoseconds
   ```"
  ^long [^long fps]
  (quot 1000000000 fps))

(set! *unchecked-math* false)
