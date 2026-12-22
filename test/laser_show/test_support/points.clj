(ns laser-show.test-support.points
  "LaserPoints ([x y r g b]) and frames for tests: checks on them, renders
   compared and scaled, a lit circle, and an effect run over a frame."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.animation.frame :as frame])
  (:import [laser_show.animation.kernel PointKernel]))

(defn frame-bits
  "The points of f, a Frame or a vector of [x y r g b], each a vector of its
   channels' Double/doubleToLongBits: what two runs that should agree bit
   for bit are compared by."
  [f]
  (mapv (fn [p] (mapv #(Double/doubleToLongBits (double %)) p)) (if (frame/frame? f) (frame/->vectors f) f)))

(def ^:private doubles-class (class (double-array 0)))

(defn holdable-points
  "The points of frame (a seqable, an array or nil) a Frame can hold: each a
   sequential or double array whose first five values are numbers, as five
   doubles; the rest left out. Feed them to frame/from-vectors."
  [frame]
  (into []
        (keep (fn [p]
                (let [p (if (instance? doubles-class p) (vec p) p)]
                  (when (and (sequential? p) (<= 5 (count p)) (every? number? (take 5 p)))
                    (mapv double (take 5 p))))))
        (if (nil? frame) [] frame)))

(defn finite-point?
  "Whether every value of pt is a finite number."
  [pt]
  (every? #(and (number? %) (Double/isFinite (double %))) pt))

(defn numbers-within?
  "Are actual's numbers each within tolerance of expected's, as many of
   each (a point's [x y], or a whole point)?"
  [tolerance expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [e a] (< (Math/abs (- (double e) (double a))) (double tolerance))) expected actual))))

(defn max-diff
  "The largest difference between a value of a point in a and the same
   value of the same point in b, over renders shaped {pos {zone frame}}:
   0.0 when a has no point."
  [a b]
  (apply max 0.0 (for [[pos zones] a
                       [zone frame] zones
                       [p q] (map vector (frame/->vectors frame) (frame/->vectors (get-in b [pos zone])))
                       i (range 5)]
                   (Math/abs (- (double (p i)) (double (q i)))))))

(defn scaled
  "A render shaped {pos {zone frame}} with every point's x and y times k,
   kept in -1..1, or with :rgb? its colours times k instead."
  [r k & {:keys [rgb?]}]
  (let [clamp #(max -1.0 (min 1.0 (double %)))]
    (update-vals r (fn [zones]
                     (update-vals zones (fn [f]
                                          (frame/from-vectors
                                           (mapv (fn [[x y cr cg cb]]
                                                   (if rgb?
                                                     [x y (* k cr) (* k cg) (* k cb)]
                                                     [(clamp (* k x)) (clamp (* k y)) cr cg cb]))
                                                 (frame/->vectors f)))))))))

(defn snapshot-brightness
  "The sum of every point's r, g and b over the zone frames of a show-clock
   snapshot's cues."
  [snapshot]
  (reduce + 0.0 (for [{:keys [zone-frames]} (:cues snapshot)
                      [_ frame] zone-frames
                      [_ _ r g b] (frame/->vectors frame)]
                  (+ r g b))))

(defn run-chain
  "points, [x y r g b] vectors, through effects/apply-effect-chain as a Frame
   (frame/from-vectors), the output read back as points (frame/->vectors)."
  ([points chain] (run-chain points chain nil))
  ([points chain ctx]
   (frame/->vectors (effects/apply-effect-chain (frame/from-vectors points) chain ctx))))

(defn run-factory
  "Frame frame through what effect-def's factory makes of params (as they are)
   at ctx's :time-ms and :bpm in frame context frame-ctx: frame itself for
   nothing, its kernel run over it, or its frame-op applied."
  [effect-def params frame ctx frame-ctx]
  (let [factory (if-let [k (:point-kernel effect-def)] k (:frame-op effect-def))
        made (factory (:time-ms ctx) (:bpm ctx) params frame-ctx)]
    (cond
      (nil? made) frame
      (instance? PointKernel made) (kr/run-kernel frame made (:touches effect-def))
      :else (made frame))))

(defn run-effect
  "The points effect-id makes of points, [x y r g b] vectors run as a Frame
   (frame/from-vectors), with params (its defaults merged in), at ctx's
   :time-ms and :bpm, read back as points (frame/->vectors)."
  [effect-id params points ctx]
  (frame/->vectors (run-factory (effects/get-effect effect-id) (effects/merge-with-defaults effect-id params)
                                (frame/from-vectors points) ctx
                                {:point-count (count points) :timing-ctx ctx})))

(defn lit-circle
  "n white points on a circle of radius 0.5 about the middle."
  [n]
  (mapv (fn [i] (let [a (/ (* 2.0 Math/PI i) n)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 1.0 1.0]))
        (range n)))
