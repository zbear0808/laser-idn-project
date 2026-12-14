(ns laser-show.backend.dark-latch
  "The kill latch: while it is engaged every engine sends dark, whatever the
   event thread is doing. A BLACKOUT press or Stop streaming engages it on the
   thread that dispatches it (events.latching); the event that brings the
   light back releases it, with the generation it was stamped with when it
   was dispatched, so a press made after that is never undone. One
   AtomicLong: the generation times two, plus one while engaged."
  (:import [java.util.concurrent.atomic AtomicLong]))

(defonce ^:private ^AtomicLong cell (AtomicLong. 0))

(defn engaged?
  "Is the latch engaged?"
  []
  (odd? (.get cell)))

(defn generation
  "The generation: how many times engage! was called."
  ^long []
  (bit-shift-right (.get cell) 1))

(defn engage!
  "Engage the latch, a generation on; returns the new generation."
  ^long []
  (loop []
    (let [v (.get cell)
          g (inc (bit-shift-right v 1))]
      (if (.compareAndSet cell v (inc (* 2 g)))
        g
        (recur)))))

(defn release!
  "Release the latch if gen is still its generation: true when it did. nil,
   or an older generation, releases nothing."
  [gen]
  (boolean
   (when (int? gen)
     (let [g (long gen)]
       (loop []
         (let [v (.get cell)]
           (cond
             (not= g (bit-shift-right v 1)) false
             (.compareAndSet cell v (* 2 g)) true
             :else (recur))))))))
