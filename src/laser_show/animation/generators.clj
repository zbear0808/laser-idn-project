(ns laser-show.animation.generators
  "Shape generators for laser animations.
   Each generator produces a sequence of LaserPoints that form a shape.
   
   Per IDN-Stream spec Section 6.2: All generators produce a blanked first point
   for beam positioning before the visible shape points.
   
   All colors use NORMALIZED VALUES (0.0 to 1.0) for maximum precision."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [clojure.lang IFn$DDO IFn$LO]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const TWO-PI (* 2 Math/PI))

(defn- lerp
  ^double [^double a ^double b ^double t]
  (+ a (* (- b a) t)))

(defn- into-points
  [out ^long n f]
  (loop [i 0 out (transient out)]
    (if (< i n)
      (recur (inc i) (conj! out (.invokePrim ^IFn$LO f i)))
      (persistent! out))))

(defn- points-along-segment-xf
  [num-points make-point-fn]
  (let [num-pts (long num-points)
        num-segments (double (dec num-pts))]
    (mapcat (fn [[[x1 y1] [x2 y2]]]
              (let [x1' (double x1) y1' (double y1)
                    x2' (double x2) y2' (double y2)]
                (into-points []
                             num-pts
                             (fn [^long i]
                               (let [t (/ (double i) num-segments)
                                     x (lerp x1' x2' t)
                                     y (lerp y1' y2' t)]
                                 (.invokePrim ^IFn$DDO make-point-fn x y)))))))))

(defn- generate-circle
  [{:keys [num-points radius center red green blue]}]
  (let [[cx cy] center
        r (double red)
        g (double green)
        b (double blue)
        cx' (double cx)
        cy' (double cy)
        radius' (double radius)
        num-pts (long num-points)
        first-x (+ cx' radius')
        num-segments (double (dec num-pts))]
    (into-points [(t/blanked-point first-x cy')]
                 num-pts
                 (fn [^long i]
                   (let [angle (* TWO-PI (/ (double i) num-segments))
                         x (+ cx' (* radius' (Math/cos angle)))
                         y (+ cy' (* radius' (Math/sin angle)))]
                     (t/make-point x y r g b))))))

(defn- generate-line
  [{:keys [num-points start end red green blue]}]
  (let [[x1 y1] start
        [x2 y2] end
        r (double red)
        g (double green)
        b (double blue)
        x1' (double x1) y1' (double y1)
        x2' (double x2) y2' (double y2)
        num-pts (long num-points)
        num-segments (double (dec num-pts))]
    (into-points [(t/blanked-point x1' y1')]
                 num-pts
                 (fn [^long i]
                   (let [t (/ (double i) num-segments)
                         x (lerp x1' x2' t)
                         y (lerp y1' y2' t)]
                     (t/make-point x y r g b))))))

(defn- generate-square
  [{:keys [num-points size center red green blue]}]
  (let [[cx cy] center
        r (double red)
        g (double green)
        b (double blue)
        cx' (double cx)
        cy' (double cy)
        half (/ (double size) 2.0)
        corners [[(- cx' half) (- cy' half)]
                 [(+ cx' half) (- cy' half)]
                 [(+ cx' half) (+ cy' half)]
                 [(- cx' half) (+ cy' half)]
                 [(- cx' half) (- cy' half)]]
        [first-x first-y] (nth corners 0)]
    (into [(t/blanked-point first-x first-y)]
          (comp
           (u/sliding 2 1)
           (points-along-segment-xf num-points (fn [^double x ^double y] (t/make-point x y r g b))))
          corners)))

(defn- generate-triangle
  [{:keys [num-points size center red green blue]}]
  (let [[cx cy] center
        r (double red)
        g (double green)
        b (double blue)
        cx' (double cx)
        cy' (double cy)
        size' (double size)
        top [cx' (+ cy' (* size' 0.577))]
        left [(- cx' (/ size' 2.0)) (- cy' (* size' 0.289))]
        right [(+ cx' (/ size' 2.0)) (- cy' (* size' 0.289))]
        corners [top right left top]
        [first-x first-y] (nth corners 0)]
    (into [(t/blanked-point first-x first-y)]
          (comp
           (u/sliding 2 1)
           (points-along-segment-xf num-points (fn [^double x ^double y] (t/make-point x y r g b))))
          corners)))

(defn- generate-spiral
  [{:keys [num-points turns start-radius end-radius center red green blue]}]
  (let [[cx cy] center
        r (double red)
        g (double green)
        b (double blue)
        cx' (double cx)
        cy' (double cy)
        start-radius' (double start-radius)
        end-radius' (double end-radius)
        turns' (double turns)
        num-pts (long num-points)
        first-x (+ cx' start-radius')
        num-segments (double (dec num-pts))]
    (into-points [(t/blanked-point first-x cy')]
                 num-pts
                 (fn [^long i]
                   (let [t (/ (double i) num-segments)
                         angle (* TWO-PI turns' t)
                         radius (lerp start-radius' end-radius' t)
                         x (+ cx' (* radius (Math/cos angle)))
                         y (+ cy' (* radius (Math/sin angle)))]
                     (t/make-point x y r g b))))))

(defn- generate-star
  [{:keys [num-points spikes outer-radius inner-radius center red green blue]}]
  (let [[cx cy] center
        r (double red)
        g (double green)
        b (double blue)
        cx' (double cx)
        cy' (double cy)
        outer-radius' (double outer-radius)
        inner-radius' (double inner-radius)
        spikes' (long spikes)
        half-step (/ Math/PI (double spikes'))
        vertex-count (* 2 spikes')
        first-x (+ cx' outer-radius')]
    (into [(t/blanked-point first-x cy')]
          (comp
           (map (fn [i]
                  (let [idx (mod (long i) vertex-count)
                        angle (* (double idx) half-step)
                        radius (if (even? idx) outer-radius' inner-radius')]
                    [(+ cx' (* radius (Math/cos angle)))
                     (+ cy' (* radius (Math/sin angle)))])))
           (u/sliding 2 1)
           (points-along-segment-xf num-points (fn [^double x ^double y] (t/make-point x y r g b))))
          (range (inc vertex-count)))))

(defn- generate-horizontal-line
  [{:keys [length] :as params}]
  (let [half-length (/ (double length) 2.0)]
    (generate-line (assoc params :start [(- half-length) 0] :end [half-length 0]))))

(defn- generate-wave
  [{:keys [amplitude frequency num-points red green blue]}]
  (let [r (double red)
        g (double green)
        b (double blue)
        amplitude' (double amplitude)
        frequency' (double frequency)
        num-pts (max 2 (long num-points))
        divisor (double (dec num-pts))]
    (->> (fn [^long i]
           (let [t (/ (double i) divisor)
                 x (- t 0.5)
                 y (* amplitude' (Math/sin (* TWO-PI frequency' t)))]
             (t/make-point x y r g b)))
         (into-points [(t/blanked-point -0.5 0.0)] num-pts))))

(defn- generate-beam-fan
  [{:keys [num-points repeats-per-beam red green blue]}]
  (let [r (double red)
        g (double green)
        b (double blue)
        x-min -0.99
        x-max 0.99
        y 0.0
        num-pts (long num-points)
        repeats (long repeats-per-beam)
        visible-count (* 2 repeats)
        forward-positions (if (= num-pts 1)
                            [0.0]
                            (->> (range num-pts)
                                 (into [] (map #(lerp x-min x-max (/ (double %) (double (dec num-pts))))))))
        backward-positions (when (> num-pts 2)
                             (rseq (subvec forward-positions 1 (dec num-pts))))
        all-positions (into forward-positions backward-positions)]
    (->> all-positions
         (u/mapcatv (fn [x]
                      (into [(t/blanked-point x y)]
                            (conj (vec (repeat visible-count (t/make-point x y r g b)))
                                  (t/blanked-point x y))))))))

(def ^:private white
  {:red 1.0 :green 1.0 :blue 1.0})

(def ^:private shape-defaults
  {:circle (merge white {:num-points 64 :radius 0.5 :center [0 0]})
   :square (merge white {:num-points 16 :size 0.5 :center [0 0]})
   :triangle (merge white {:num-points 21 :size 0.5 :center [0 0]})
   :spiral (merge white {:num-points 128 :turns 3 :start-radius 0.1 :end-radius 0.5 :center [0 0]})
   :star (merge white {:num-points 8 :spikes 5 :outer-radius 0.5 :inner-radius 0.25 :center [0 0]})
   :wave (merge white {:num-points 64 :amplitude 0.3 :frequency 2})
   :beam-fan (merge white {:num-points 8 :repeats-per-beam 1})
   :horizontal-line (merge white {:num-points 64 :length 1.0})})

(defn- frame-generator
  [shape generate]
  (let [defaults (shape-defaults shape)]
    (fn [params]
      (t/make-frame (generate (merge defaults params))))))

(def circle-frame
  "A circle frame of params :radius, :center, :num-points and :red :green :blue."
  (frame-generator :circle generate-circle))

(def square-frame
  "A square frame of params :size, :center, :num-points and :red :green :blue."
  (frame-generator :square generate-square))

(def triangle-frame
  "A triangle frame of params :size, :center, :num-points and :red :green :blue."
  (frame-generator :triangle generate-triangle))

(def spiral-frame
  "A spiral frame of params :turns, :start-radius, :end-radius, :center, :num-points and :red :green :blue."
  (frame-generator :spiral generate-spiral))

(def star-frame
  "A star frame of params :spikes, :outer-radius, :inner-radius, :center, :num-points and :red :green :blue."
  (frame-generator :star generate-star))

(def wave-frame
  "A sine wave frame, starting with a blanked point where the wave starts, of
   params :amplitude, :frequency, :num-points (at least 2) and :red :green :blue."
  (frame-generator :wave generate-wave))

(def beam-fan-frame
  "A horizontal fan of :num-points beams, snaking left to right and back, each
   repeated :repeats-per-beam times (brighter), blanked between."
  (frame-generator :beam-fan generate-beam-fan))

(def horizontal-line-frame
  "A horizontal line across the projection area, of params :length,
   :num-points and :red :green :blue."
  (frame-generator :horizontal-line generate-horizontal-line))

(defn- abstract-spec [k label type default lo hi]
  {:key k :label label :type type :default default :min lo :max hi})

(def abstract-parameters
  "The Abstract preset's number params, as preset :parameters specs: the one
   table of their ranges. Frequencies and :num-points are whole; phases are
   turns, speeds turns per beat."
  [(abstract-spec :x-freq "X Frequency" :int 3 1 12)
   (abstract-spec :y-freq "Y Frequency" :int 2 1 12)
   (abstract-spec :phase "Phase" :float 0.25 0.0 1.0)
   (abstract-spec :phase-speed "Phase Speed" :float 0.0625 -1.0 1.0)
   (abstract-spec :x2-freq "X2 Frequency" :int 0 -12 12)
   (abstract-spec :y2-freq "Y2 Frequency" :int 0 -12 12)
   (abstract-spec :mix "Mix" :float 0.0 0.0 1.0)
   (abstract-spec :phase-2 "Phase 2" :float 0.0 0.0 1.0)
   (abstract-spec :phase-2-speed "Phase 2 Speed" :float 0.0 -1.0 1.0)
   (abstract-spec :decay "Decay" :float 0.0 0.0 4.0)
   (abstract-spec :size "Size" :float 0.5 0.1 1.0)
   (abstract-spec :num-points "Point Count" :int 256 16 512)])

(def ^:private abstract-specs
  (u/map-into :key abstract-parameters))

(defn- abstract-number
  ^double [params k]
  (let [{:keys [min max default]} (abstract-specs k)]
    (cue-timing/finite-in (get params k) (double min) (double max) (double default))))

(defn- abstract-whole
  ^double [params k]
  (Math/rint (abstract-number params k)))

(defn- abstract-colour
  ^double [params k]
  (cue-timing/finite-in (get params k) 0.0 1.0 1.0))

(defn abstract-frame
  "The Abstract preset's frame at :effective-beats: a blanked point, then
   :num-points lit ones, each axis two sines mixed by :mix and scaled by
   :size·e^(−:decay·s), phases drifting per beat; bad numbers read as defaults."
  [params timing-ctx]
  (let [n (long (abstract-whole params :num-points))
        fx (abstract-whole params :x-freq)
        fy (abstract-whole params :y-freq)
        fx2 (abstract-whole params :x2-freq)
        fy2 (abstract-whole params :y2-freq)
        mix (abstract-number params :mix)
        one-mix (- 1.0 mix)
        decay (abstract-number params :decay)
        size (abstract-number params :size)
        beats (cue-timing/finite-or (:effective-beats timing-ctx) 0.0)
        p (u/mod-double (+ (abstract-number params :phase) (* (abstract-number params :phase-speed) beats)) 1.0)
        q (u/mod-double (+ (abstract-number params :phase-2) (* (abstract-number params :phase-2-speed) beats)) 1.0)
        r (abstract-colour params :red)
        g (abstract-colour params :green)
        b (abstract-colour params :blue)
        segments (double (dec n))
        point (fn [^long i]
                (let [s (/ (double i) segments)
                      k (* size (Math/exp (- (* decay s))))
                      x (* k (+ (* one-mix (Math/sin (* TWO-PI fx s)))
                                (* mix (Math/sin (* TWO-PI (+ (* fx2 s) q))))))
                      y (* k (+ (* one-mix (Math/sin (* TWO-PI (+ (* fy s) p))))
                                (* mix (Math/sin (* TWO-PI (+ (* fy2 s) q p))))))]
                  (t/make-point x y r g b)))
        [x0 y0] (.invokePrim ^IFn$LO point 0)]
    (into-points [(t/blanked-point x0 y0)] n point)))
