(ns laser-show.animation.generators
  "Shape generators for laser animations: each makes a frame of LaserPoints,
   a blanked first point for beam positioning (IDN-Stream §6.2), then the
   shape, colours normalized 0..1. A shape takes every param its preset
   declares: presets merges in the defaults."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [clojure.lang IFn$LOO]
           [laser_show.animation.frame Builder]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const TWO-PI (* 2 Math/PI))

(defn- lerp
  ^double [^double a ^double b ^double t]
  (+ a (* (- b a) t)))

(defmacro ^:private lit!
  [bld x y r g b]
  `(.add ~(with-meta bld {:tag `Builder}) (t/clamp-coord ~x) (t/clamp-coord ~y) ~r ~g ~b))

(defmacro ^:private dark!
  [bld x y]
  `(.add ~(with-meta bld {:tag `Builder}) (t/clamp-coord ~x) (t/clamp-coord ~y) 0.0 0.0 0.0))

(defn- add-segments!
  [^Builder bld corners num-points red green blue]
  (let [num-pts (long num-points)
        num-segments (double (dec num-pts))
        r (double red) g (double green) b (double blue)
        corners (vec corners)]
    (dotimes [c (dec (count corners))]
      (let [[x1 y1] (corners c)
            [x2 y2] (corners (inc c))
            x1' (double x1) y1' (double y1)
            x2' (double x2) y2' (double y2)]
        (dotimes [i num-pts]
          (let [t (/ (double i) num-segments)]
            (lit! bld (lerp x1' x2' t) (lerp y1' y2' t) r g b)))))))

(defn- colour
  ^double [v]
  (t/clamp-unit (double v)))

(defn circle-frame
  "A circle frame of params :radius, :num-points and :red :green :blue."
  [{:keys [num-points radius red green blue]}]
  (let [r (colour red) g (colour green) b (colour blue)
        radius' (double radius)
        num-pts (long num-points)
        num-segments (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (dark! bld (+ 0.0 radius') 0.0)
    (dotimes [i num-pts]
      (let [angle (* TWO-PI (/ (double i) num-segments))]
        (lit! bld (+ 0.0 (* radius' (Math/cos angle))) (+ 0.0 (* radius' (Math/sin angle))) r g b)))
    (.build bld)))

(defn- line-frame
  [{:keys [num-points start end red green blue]}]
  (let [[x1 y1] start
        [x2 y2] end
        r (colour red) g (colour green) b (colour blue)
        x1' (double x1) y1' (double y1)
        x2' (double x2) y2' (double y2)
        num-pts (long num-points)
        num-segments (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (dark! bld x1' y1')
    (dotimes [i num-pts]
      (let [t (/ (double i) num-segments)]
        (lit! bld (lerp x1' x2' t) (lerp y1' y2' t) r g b)))
    (.build bld)))

(defn- corners-frame
  [corners num-points red green blue]
  (let [[first-x first-y] (first corners)
        bld (frame/builder (inc (* (dec (count corners)) (max 0 (long num-points)))))]
    (dark! bld (double first-x) (double first-y))
    (add-segments! bld corners num-points (colour red) (colour green) (colour blue))
    (.build bld)))

(defn square-frame
  "A square frame of params :size, :num-points and :red :green :blue."
  [{:keys [num-points size red green blue]}]
  (let [half (/ (double size) 2.0)]
    (corners-frame [[(- 0.0 half) (- 0.0 half)]
                    [(+ 0.0 half) (- 0.0 half)]
                    [(+ 0.0 half) (+ 0.0 half)]
                    [(- 0.0 half) (+ 0.0 half)]
                    [(- 0.0 half) (- 0.0 half)]]
                   num-points red green blue)))

(defn triangle-frame
  "A triangle frame of params :size, :num-points and :red :green :blue."
  [{:keys [num-points size red green blue]}]
  (let [size' (double size)
        top [0.0 (+ 0.0 (* size' 0.577))]
        left [(- 0.0 (/ size' 2.0)) (- 0.0 (* size' 0.289))]
        right [(+ 0.0 (/ size' 2.0)) (- 0.0 (* size' 0.289))]]
    (corners-frame [top right left top] num-points red green blue)))

(defn spiral-frame
  "A spiral frame of params :turns, :start-radius, :end-radius, :num-points and :red :green :blue."
  [{:keys [num-points turns start-radius end-radius red green blue]}]
  (let [r (colour red) g (colour green) b (colour blue)
        start-radius' (double start-radius)
        end-radius' (double end-radius)
        turns' (double turns)
        num-pts (long num-points)
        num-segments (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (dark! bld (+ 0.0 start-radius') 0.0)
    (dotimes [i num-pts]
      (let [t (/ (double i) num-segments)
            angle (* TWO-PI turns' t)
            radius (lerp start-radius' end-radius' t)]
        (lit! bld (+ 0.0 (* radius (Math/cos angle))) (+ 0.0 (* radius (Math/sin angle))) r g b)))
    (.build bld)))

(defn star-frame
  "A star frame of params :spikes, :outer-radius, :inner-radius, :num-points and :red :green :blue."
  [{:keys [num-points spikes outer-radius inner-radius red green blue]}]
  (let [outer-radius' (double outer-radius)
        inner-radius' (double inner-radius)
        spikes' (long spikes)
        half-step (/ Math/PI (double spikes'))
        vertex-count (* 2 spikes')]
    (corners-frame (mapv (fn [i]
                           (let [idx (mod (long i) vertex-count)
                                 angle (* (double idx) half-step)
                                 radius (if (even? idx) outer-radius' inner-radius')]
                             [(+ 0.0 (* radius (Math/cos angle)))
                              (+ 0.0 (* radius (Math/sin angle)))]))
                         (range (inc vertex-count)))
                   num-points red green blue)))

(defn horizontal-line-frame
  "A horizontal line across the projection area, of params :length,
   :num-points and :red :green :blue."
  [{:keys [length] :as params}]
  (let [half-length (/ (double length) 2.0)]
    (line-frame (assoc params :start [(- half-length) 0] :end [half-length 0]))))

(defn wave-frame
  "A sine wave frame, starting with a blanked point where the wave starts, of
   params :amplitude, :frequency, :num-points (at least 2) and :red :green :blue."
  [{:keys [amplitude frequency num-points red green blue]}]
  (let [r (colour red) g (colour green) b (colour blue)
        amplitude' (double amplitude)
        frequency' (double frequency)
        num-pts (max 2 (long num-points))
        divisor (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (dark! bld -0.5 0.0)
    (dotimes [i num-pts]
      (let [t (/ (double i) divisor)]
        (lit! bld (- t 0.5) (* amplitude' (Math/sin (* TWO-PI frequency' t))) r g b)))
    (.build bld)))

(defn beam-fan-frame
  "A horizontal fan of :num-points beams, snaking left to right and back, each
   repeated :repeats-per-beam times (brighter), blanked between."
  [{:keys [num-points repeats-per-beam red green blue]}]
  (let [r (colour red) g (colour green) b (colour blue)
        x-min -0.99
        x-max 0.99
        y 0.0
        num-pts (long num-points)
        visible-count (* 2 (long repeats-per-beam))
        forward-positions (if (= num-pts 1)
                            [0.0]
                            (->> (range num-pts)
                                 (into [] (map #(lerp x-min x-max (/ (double %) (double (dec num-pts))))))))
        backward-positions (when (> num-pts 2)
                             (rseq (subvec forward-positions 1 (dec num-pts))))
        all-positions (into forward-positions backward-positions)
        bld (frame/builder (* (count all-positions) (+ 2 (max 0 visible-count))))]
    (doseq [x all-positions]
      (let [x (double x)]
        (dark! bld x y)
        (dotimes [_ visible-count]
          (lit! bld x y r g b))
        (dark! bld x y)))
    (.build bld)))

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
  (cue-timing/finite-in-spec (get params k) (abstract-specs k)))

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
        xy (double-array 2)
        xy! (fn [^long i ^doubles out]
              (let [s (/ (double i) segments)
                    k (* size (Math/exp (- (* decay s))))]
                (aset out 0 (* k (+ (* one-mix (Math/sin (* TWO-PI fx s)))
                                    (* mix (Math/sin (* TWO-PI (+ (* fx2 s) q)))))))
                (aset out 1 (* k (+ (* one-mix (Math/sin (* TWO-PI (+ (* fy s) p))))
                                    (* mix (Math/sin (* TWO-PI (+ (* fy2 s) q p)))))))
                nil))
        bld (frame/builder (inc (max 0 n)))]
    (.invokePrim ^IFn$LOO xy! 0 xy)
    (dark! bld (aget xy 0) (aget xy 1))
    (dotimes [i n]
      (.invokePrim ^IFn$LOO xy! i xy)
      (lit! bld (aget xy 0) (aget xy 1) r g b))
    (.build bld)))
