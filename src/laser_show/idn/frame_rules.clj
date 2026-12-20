(ns laser-show.idn.frame-rules
  "The last check before a frame goes to its output driver.

   sanitize-frame drops points the encoder can't send safely and enforces the
   frame rules of IDN-Stream §6.2: a non-empty frame starts with an invisible
   sample and has at least 2 samples. With a limit it then cuts the frame to
   it (cut-frame), so a frame too long for its
   driver still ends dark. Range clamping stays in the encoder."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t])
  (:import [clojure.lang PersistentVector]))

(set! *warn-on-reflection* true)

(defn- finite-value? [v]
  (if (instance? Double v)
    (Double/isFinite (.doubleValue ^Double v))
    (some? (cue-timing/finite v))))

(defn- good-point? [pt]
  (if (and (instance? PersistentVector pt) (<= 5 (.count ^PersistentVector pt)))
    (let [^PersistentVector p pt]
      (and (finite-value? (.nth p t/X))
           (finite-value? (.nth p t/Y))
           (finite-value? (.nth p t/R))
           (finite-value? (.nth p t/G))
           (finite-value? (.nth p t/B))))
    (and (cue-timing/finite (get pt t/X))
         (cue-timing/finite (get pt t/Y))
         (cue-timing/finite (get pt t/R))
         (cue-timing/finite (get pt t/G))
         (cue-timing/finite (get pt t/B)))))

(defn- all-good?
  [frame]
  (reduce (fn [_ pt] (if (good-point? pt) true (reduced false))) true frame))

(defn cut-frame
  "frame cut to at most n points (C-12): the same vector when it has n or
   fewer; else its first n points when the last of them is dark, or else its
   first n - edge-dwell points and edge-dwell dark copies of the last of
   those, so the beam is held still, dark, before the jump back to the
   frame's start (safety/edge-dwell). An n below edge-dwell + 1 counts as
   edge-dwell + 1."
  [frame n]
  (let [n (max (long n) (inc safety/edge-dwell))]
    (if (<= (count frame) n)
      frame
      (let [kept (subvec (vec frame) 0 n)]
        (if (t/blanked? (peek kept))
          kept
          (let [lit (subvec kept 0 (- n safety/edge-dwell))
                last-pt (peek lit)]
            (into lit (repeat safety/edge-dwell [(get last-pt t/X) (get last-pt t/Y) 0.0 0.0 0.0]))))))))

(defn sanitize-frame
  "Drop every point with a nil or non-finite x, y, r, g or b. If the first
   remaining point is lit, put a dark copy of it in front; if only one point
   remains, send it twice. An empty frame stays empty. With max-points (nil:
   no limit), the result is then cut to it (cut-frame)."
  ([frame]
   (let [points (if (all-good? frame) (vec frame) (filterv good-point? frame))
         first-pt (first points)
         points (if (and first-pt (not (t/blanked? first-pt)))
                  (into [[(get first-pt t/X) (get first-pt t/Y) 0.0 0.0 0.0]] points)
                  points)]
     (if (= 1 (count points))
       (conj points (first points))
       points)))
  ([frame max-points]
   (cond-> (sanitize-frame frame)
     max-points (cut-frame max-points))))
