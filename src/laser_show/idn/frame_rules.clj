(ns laser-show.idn.frame-rules
  "The last check before a frame goes to its output driver.

   sanitize-frame drops points the encoder can't send safely and enforces the
   frame rules of IDN-Stream §6.2: a non-empty frame starts with an invisible
   sample and has at least 2 samples. With a limit it then cuts the frame to
   it (cut-frame), so a frame too long for its
   driver still ends dark. Range clamping stays in the encoder."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t])
  (:import [clojure.lang PersistentVector]
           [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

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

(defn- good-at?
  [^doubles a ^long at]
  (and (Double/isFinite (aget a at))
       (Double/isFinite (aget a (+ at 1)))
       (Double/isFinite (aget a (+ at 2)))
       (Double/isFinite (aget a (+ at 3)))
       (Double/isFinite (aget a (+ at 4)))))

(defn- cut-packed
  [^Frame f ^long n]
  (let [^doubles a (.-a f)]
    (cond
      (<= (.-n f) n) f
      (t/blanked-rgb? (aget a (- (* 5 n) 3)) (aget a (- (* 5 n) 2)) (aget a (- (* 5 n) 1))) (frame/take f n)
      :else
      (let [kept (- n safety/edge-dwell)
            at (* 5 (dec kept))
            b (frame/builder n)]
        (.addPoints b f 0 kept)
        (dotimes [_ safety/edge-dwell]
          (.add b (aget a at) (aget a (+ at 1)) 0.0 0.0 0.0))
        (.build b)))))

(defn- sanitize-packed
  [^Frame f]
  (let [^doubles a (.-a f)
        cnt (.-n f)
        good (long (loop [i 0 k 0]
                     (if (< i cnt) (recur (inc i) (if (good-at? a (* 5 i)) (inc k) k)) k)))]
    (if (zero? good)
      []
      (let [first-at (long (loop [i 0] (if (good-at? a (* 5 i)) (* 5 i) (recur (inc i)))))
            lead? (not (t/blanked-rgb? (aget a (+ first-at 2)) (aget a (+ first-at 3)) (aget a (+ first-at 4))))
            total (if lead? (inc good) good)]
        (if (and (== good cnt) (not lead?) (<= 2 total))
          (if (meta f) (with-meta f nil) f)
          (let [b (frame/builder (max 2 total))]
            (when lead?
              (.add b (aget a first-at) (aget a (+ first-at 1)) 0.0 0.0 0.0))
            (loop [i 0 run -1]
              (if (< i cnt)
                (if (good-at? a (* 5 i))
                  (recur (inc i) (if (neg? run) i run))
                  (do (when-not (neg? run) (.addPoints b f run i))
                      (recur (inc i) -1)))
                (when-not (neg? run) (.addPoints b f run cnt))))
            (when (== 1 total)
              (.addPoints b f (quot first-at 5) (inc (quot first-at 5))))
            (.build b)))))))

(defn cut-frame
  "frame cut to at most n points (C-12): the same frame when it has n or
   fewer; else its first n points when the last of them is dark, or else its
   first n - edge-dwell points and edge-dwell dark copies of the last of
   those, so the beam is held still, dark, before the jump back to the
   frame's start (safety/edge-dwell). An n below edge-dwell + 1 counts as
   edge-dwell + 1. A Frame gives a Frame."
  [frame n]
  (let [n (max (long n) (inc safety/edge-dwell))]
    (cond
      (frame/frame? frame) (cut-packed frame n)
      (<= (count frame) n) frame
      :else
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
   no limit), the result is then cut to it (cut-frame). The result has no
   metadata. A Frame gives a Frame, itself when it needs none of this and
   has no metadata, or [] for no point."
  ([frame]
   (if (frame/frame? frame)
     (sanitize-packed frame)
     (let [points (if (all-good? frame) (vec frame) (filterv good-point? frame))
           first-pt (first points)
           points (if (and first-pt (not (t/blanked? first-pt)))
                    (into [[(get first-pt t/X) (get first-pt t/Y) 0.0 0.0 0.0]] points)
                    points)]
       (if (= 1 (count points))
         (conj points (first points))
         points))))
  ([frame max-points]
   (cond-> (sanitize-frame frame)
     max-points (cut-frame max-points))))
