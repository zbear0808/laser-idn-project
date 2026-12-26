(ns laser-show.backend.dark-latch
  "The kill latch: while it is engaged every engine sends dark, whatever the
   event thread does. events.latching engages it on the dispatching thread;
   it is released by a gen stamped at a release's dispatch, and only while
   that is still the generation, so no later press is undone. One AtomicLong:
   the generation times two, plus one while engaged."
  (:import [java.util.concurrent.atomic AtomicLong]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defonce ^:private ^AtomicLong cell (AtomicLong. 0))

(defn engaged?
  "Is the latch engaged? One volatile read, no allocation: every frame
   provider asks it before each frame."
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

(defn carry-stamp
  "event with from's :dark-latch/gen, the stamp of its dispatch, when it has
   one: what a stamped event dispatches in its turn carries it. Pure."
  [event from]
  (cond-> event
    (contains? from :dark-latch/gen) (assoc :dark-latch/gen (:dark-latch/gen from))))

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
