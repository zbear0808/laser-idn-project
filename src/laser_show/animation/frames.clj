(ns laser-show.animation.frames
  "Joining frames (pure). A join puts a blanking jump between two frames, so
   the galvos travel dark from the end of one to the start of the next.
   frame-service/concatenate-frames is this one; it lives here so the routing
   (routing/compose.clj) can join frames without requiring the frame service."
  (:require [laser-show.animation.frame :as frame]))

(defn- blank-at
  [f ^long i]
  (let [p (frame/point f i)]
    [(nth p 0 nil) (nth p 1 nil) 0.0 0.0 0.0]))

(defn concatenate-frames
  "The frames joined into one, with a blanking jump into each after the
   first, or nil; the only non-empty frame is returned as it is."
  [frames]
  (let [out (reduce (fn [acc frame]
                      (cond
                        (empty? frame) acc
                        (nil? acc) frame
                        :else (let [acc (if (instance? clojure.lang.ITransientVector acc) acc (transient (vec acc)))
                                    from (blank-at acc (dec (frame/n acc)))]
                                (reduce conj! (-> acc (conj! from) (conj! (blank-at frame 0))) frame))))
                    nil
                    frames)]
    (cond
      (nil? out) nil
      (instance? clojure.lang.ITransientVector out) (persistent! out)
      :else (vec out))))
