(ns laser-show.animation.frames
  "Joining frames (pure). A join puts a blanking jump between two frames, so
   the galvos travel dark from the end of one to the start of the next.
   frame-service/concatenate-frames is this one; it lives here so the routing
   (routing/compose.clj) can join frames without requiring the frame service."
  (:require [laser-show.animation.frame :as frame])
  (:import [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- blank-at
  [f ^long i]
  (let [p (frame/point f i)]
    [(nth p 0 nil) (nth p 1 nil) 0.0 0.0 0.0]))

(defn- lit-frame? [f]
  (and (instance? Frame f) (pos? (.-n ^Frame f))))

(defn- packed? [frames]
  (reduce (fn [_ f] (if (or (instance? Frame f) (zero? (frame/n f))) true (reduced false)))
          true
          frames))

(defn- join-packed
  [frames]
  (let [lit (into [] (filter lit-frame?) frames)
        k (count lit)]
    (case k
      0 nil
      1 (let [f (nth lit 0)] (if (meta f) (with-meta f nil) f))
      (let [total (+ (long (reduce (fn [^long s f] (+ s (.-n ^Frame f))) 0 lit)) (* 2 (dec k)))
            out (double-array (* 5 total))]
        (loop [i 0 at 0]
          (when (< i k)
            (let [^Frame f (nth lit i)
                  ^doubles a (.-a f)
                  at (if (zero? i)
                       at
                       (let [^Frame prev (nth lit (dec i))
                             ^doubles pa (.-a prev)
                             end (* 5 (dec (.-n prev)))]
                         (aset out at (aget pa end))
                         (aset out (+ at 1) (aget pa (+ end 1)))
                         (aset out (+ at 5) (aget a 0))
                         (aset out (+ at 6) (aget a 1))
                         (+ at 10)))
                  len (* 5 (.-n f))]
              (System/arraycopy a 0 out at len)
              (recur (inc i) (+ at len)))))
        (frame/of-doubles out total)))))

(defn- points-of [f]
  (if (instance? Frame f) (frame/->vectors f) f))

(defn- join-vectors
  [frames]
  (let [out (reduce (fn [acc f]
                      (cond
                        (zero? (frame/n f)) acc
                        (nil? acc) f
                        :else (let [acc (if (instance? clojure.lang.ITransientVector acc) acc (transient (vec (points-of acc))))
                                    from (blank-at acc (dec (frame/n acc)))]
                                (reduce conj! (-> acc (conj! from) (conj! (blank-at f 0))) (points-of f)))))
                    nil
                    frames)]
    (cond
      (nil? out) nil
      (instance? clojure.lang.ITransientVector out) (persistent! out)
      :else (vec out))))

(defn concatenate-frames
  "The frames joined into one, with a blanking jump into each after the
   first, or nil; the only non-empty frame is returned as it is, without its
   metadata. Frames (and empty ones) join into a Frame; any other non-empty
   frame among them makes the join a vector."
  [frames]
  (if (packed? frames)
    (join-packed frames)
    (join-vectors frames)))
