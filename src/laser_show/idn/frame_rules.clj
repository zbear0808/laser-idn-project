(ns laser-show.idn.frame-rules
  "The last check before a frame goes to its output driver.

   sanitize-frame drops points the encoder can't send safely and enforces the
   frame rules of IDN-Stream §6.2: a non-empty frame starts with an invisible
   sample and has at least 2 samples. With a limit it then cuts the frame to
   it (cut-frame), so a frame too long for its
   driver still ends dark. Range clamping stays in the encoder."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety])
  (:import [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- cut-packed
  [^Frame f ^long n]
  (let [^doubles a (.-a f)]
    (cond
      (<= (.-n f) n) f
      (frame/dark-at? a (- (* 5 n) 5)) (frame/take f n)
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
                     (if (< i cnt) (recur (inc i) (if (frame/finite-at? a (* 5 i)) (inc k) k)) k)))]
    (if (zero? good)
      []
      (let [first-at (long (loop [i 0] (if (frame/finite-at? a (* 5 i)) (* 5 i) (recur (inc i)))))
            lead? (not (frame/dark-at? a first-at))
            total (if lead? (inc good) good)]
        (if (and (== good cnt) (not lead?) (<= 2 total))
          (if (meta f) (with-meta f nil) f)
          (let [b (frame/builder (max 2 total))]
            (when lead?
              (.add b (aget a first-at) (aget a (+ first-at 1)) 0.0 0.0 0.0))
            (loop [i 0 run -1]
              (if (< i cnt)
                (if (frame/finite-at? a (* 5 i))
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
   edge-dwell + 1. A Frame gives a Frame; anything else, [] or not a frame
   at all, gives []."
  [frame n]
  (if (frame/frame? frame)
    (cut-packed frame (max (long n) (inc safety/edge-dwell)))
    []))

(defn sanitize-frame
  "Drop every point with a non-finite x, y, r, g or b. If the first
   remaining point is lit, put a dark copy of it in front; if only one point
   remains, send it twice. An empty frame stays empty. With max-points (nil:
   no limit), the result is then cut to it (cut-frame). The result has no
   metadata. A Frame gives a Frame, itself when it needs none of this and
   has no metadata, or [] for no point; anything else, [] or not a frame at
   all (nil, a vector of points), gives []."
  ([frame]
   (if (frame/frame? frame)
     (sanitize-packed frame)
     []))
  ([frame max-points]
   (cond-> (sanitize-frame frame)
     max-points (cut-frame max-points))))
