(ns laser-show.animation.frames
  "Joining frames (pure). A join puts a blanking jump between two frames, so
   the galvos travel dark from the end of one to the start of the next.
   frame-service/concatenate-frames is this one; it lives here so the routing
   (routing/compose.clj) can join frames without requiring the frame service."
  (:require [laser-show.animation.types :as t]))

(defn- blank-at
  "A blanked point where point is. A jump is two: one where a frame ends,
   so the laser turns off there, and one where the next starts, so it moves
   there dark. This keeps visible lines off the travel between shapes."
  [point]
  [(point t/X) (point t/Y) 0.0 0.0 0.0])

(defn concatenate-frames
  "Concatenate multiple frames with blanking points between them.
   Returns a frame (vector of points) or nil. One pass: the first non-empty
   frame starts it as it is (no copy when it is the only one), and the rest
   go onto one transient, each after the jump into it."
  [frames]
  (let [out (reduce (fn [acc frame]
                      (cond
                        (empty? frame) acc
                        (nil? acc) frame
                        :else (let [acc (if (instance? clojure.lang.ITransientVector acc) acc (transient (vec acc)))
                                    from (nth acc (dec (count acc)))]
                                (reduce conj! (-> acc (conj! (blank-at from)) (conj! (blank-at (first frame)))) frame))))
                    nil
                    frames)]
    (cond
      (nil? out) nil
      (instance? clojure.lang.ITransientVector out) (persistent! out)
      :else (vec out))))
