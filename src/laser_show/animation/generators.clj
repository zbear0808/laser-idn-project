(ns laser-show.animation.generators
  "Shape generators for laser animations: each builds a Frame,
   a blanked first point for beam positioning (IDN-Stream §6.2), then the
   shape, colours normalized 0..1. A shape takes every param its preset
   declares: presets merges in the defaults."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [clojure.lang IFn$LOO]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const TWO-PI (* 2 Math/PI))

(def ^:const max-points
  "The most points but the leading dark one a shape draws, whatever its counts
   say: a saved count can be any number. Far more than the controls allow."
  4096)

(def ^:const max-spikes
  "The most spikes a star has."
  12)

(def ^:const max-repeats-per-beam
  "The most a fan's beam is repeated."
  10)

(defn- at-most
  ^long [n ^long limit]
  (long (Math/min (double n) (double limit))))

(defn- lerp
  ^double [^double a ^double b ^double t]
  (+ a (* (- b a) t)))

(defn- colour
  ^double [v]
  (t/clamp-unit (double v)))

(defn circle-frame
  "A circle frame of params :radius, :num-points and :red :green :blue."
  [{:keys [num-points radius red green blue]}]
  (let [r (colour red) g (colour green) b (colour blue)
        radius' (double radius)
        num-pts (at-most num-points max-points)
        num-segments (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (.addClamped bld (+ 0.0 radius') 0.0 0.0 0.0 0.0)
    (dotimes [i num-pts]
      (let [angle (* TWO-PI (/ (double i) num-segments))]
        (.addClamped bld (+ 0.0 (* radius' (Math/cos angle))) (+ 0.0 (* radius' (Math/sin angle))) r g b)))
    (.build bld)))

(defn- line-frame
  [{:keys [num-points start end red green blue]}]
  (let [[x1 y1] start
        [x2 y2] end
        r (colour red) g (colour green) b (colour blue)
        x1' (double x1) y1' (double y1)
        x2' (double x2) y2' (double y2)
        num-pts (at-most num-points max-points)
        num-segments (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (.addClamped bld x1' y1' 0.0 0.0 0.0)
    (dotimes [i num-pts]
      (let [t (/ (double i) num-segments)]
        (.addClamped bld (lerp x1' x2' t) (lerp y1' y2' t) r g b)))
    (.build bld)))

(defn- corners-frame
  [corners num-points red green blue]
  (let [corners (vec corners)
        num-pts (at-most num-points (quot max-points (dec (count corners))))
        num-segments (double (dec num-pts))
        r (colour red) g (colour green) b (colour blue)
        [first-x first-y] (first corners)
        bld (frame/builder (inc (* (dec (count corners)) (max 0 num-pts))))]
    (.addClamped bld (double first-x) (double first-y) 0.0 0.0 0.0)
    (dotimes [c (dec (count corners))]
      (let [[x1 y1] (corners c)
            [x2 y2] (corners (inc c))
            x1' (double x1) y1' (double y1)
            x2' (double x2) y2' (double y2)]
        (dotimes [i num-pts]
          (let [t (/ (double i) num-segments)]
            (.addClamped bld (lerp x1' x2' t) (lerp y1' y2' t) r g b)))))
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
        num-pts (at-most num-points max-points)
        num-segments (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (.addClamped bld (+ 0.0 start-radius') 0.0 0.0 0.0 0.0)
    (dotimes [i num-pts]
      (let [t (/ (double i) num-segments)
            angle (* TWO-PI turns' t)
            radius (lerp start-radius' end-radius' t)]
        (.addClamped bld (+ 0.0 (* radius (Math/cos angle))) (+ 0.0 (* radius (Math/sin angle))) r g b)))
    (.build bld)))

(defn star-frame
  "A star frame of params :spikes, :outer-radius, :inner-radius, :num-points and :red :green :blue."
  [{:keys [num-points spikes outer-radius inner-radius red green blue]}]
  (let [outer-radius' (double outer-radius)
        inner-radius' (double inner-radius)
        spikes' (at-most spikes max-spikes)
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
        num-pts (max 2 (at-most num-points max-points))
        divisor (double (dec num-pts))
        bld (frame/builder (inc num-pts))]
    (.addClamped bld -0.5 0.0 0.0 0.0 0.0)
    (dotimes [i num-pts]
      (let [t (/ (double i) divisor)]
        (.addClamped bld (- t 0.5) (* amplitude' (Math/sin (* TWO-PI frequency' t))) r g b)))
    (.build bld)))

(defn beam-fan-frame
  "A horizontal fan of :num-points beams, snaking left to right and back, each
   repeated :repeats-per-beam times (brighter), blanked between."
  [{:keys [num-points repeats-per-beam red green blue]}]
  (let [r (colour red) g (colour green) b (colour blue)
        x-min -0.99
        x-max 0.99
        y 0.0
        visible-count (* 2 (max 0 (at-most repeats-per-beam max-repeats-per-beam)))
        num-pts (at-most num-points (quot max-points (* 2 (+ 2 visible-count))))
        forward-positions (if (= num-pts 1)
                            [0.0]
                            (->> (range num-pts)
                                 (into [] (map #(lerp x-min x-max (/ (double %) (double (dec num-pts))))))))
        backward-positions (when (> num-pts 2)
                             (rseq (subvec forward-positions 1 (dec num-pts))))
        all-positions (into forward-positions backward-positions)
        bld (frame/builder (* (count all-positions) (+ 2 visible-count)))]
    (doseq [x all-positions]
      (let [x (double x)]
        (.addClamped bld x y 0.0 0.0 0.0)
        (dotimes [_ visible-count]
          (.addClamped bld x y r g b))
        (.addClamped bld x y 0.0 0.0 0.0)))
    (.build bld)))

(defn- abstract-spec [section k label hint type default lo hi]
  (cond-> {:key k :label label :section section :type type :default default :min lo :max hi}
    hint (assoc :hint hint)))

(def abstract-parameters
  "The Abstract preset's number params, as preset :parameters specs: the one
   table of their ranges. Frequencies and :num-points are whole; phases are
   turns, speeds turns per beat."
  [(abstract-spec :shape :x-freq "Swings across" "How many times the pen goes side to side in one loop" :int 3 1 12)
   (abstract-spec :shape :y-freq "Swings up" "How many times the pen goes up and down in one loop" :int 2 1 12)
   (abstract-spec :shape :phase "Twist" "Opens and flattens the shape" :float 0.25 0.0 1.0)
   (abstract-spec :shape :phase-speed "Twist speed (per beat)" "Twists it by itself. Below zero goes backwards" :float 0.0625 -1.0 1.0)
   (abstract-spec :second :mix "Second loop" "Blends in a second loop, for petals, stars and curls. 0 is off" :float 0.0 0.0 1.0)
   (abstract-spec :second :x2-freq "Second swings across" "Below zero it goes round the other way" :int 0 -12 12)
   (abstract-spec :second :y2-freq "Second swings up" "Below zero it goes round the other way" :int 0 -12 12)
   (abstract-spec :second :phase-2 "Second twist" "Where the second loop starts" :float 0.0 0.0 1.0)
   (abstract-spec :second :phase-2-speed "Second twist speed (per beat)" "Spins petals and stars" :float 0.0 -1.0 1.0)
   (abstract-spec :finish :decay "Spiral in" "Shrinks the line towards the middle as it is drawn" :float 0.0 0.0 4.0)
   (abstract-spec :finish :size "Size" nil :float 0.5 0.1 1.0)
   (abstract-spec :finish :num-points "Smoothness (points)" "More is smoother, but slower for the laser to draw" :int 256 16 512)])

(def abstract-sections
  "The groups the editors show abstract-parameters in: :open? starts open, and
   an :optional? one says whether it is in use."
  [{:id :shape :label "Shape" :open? true}
   {:id :second :label "Second loop" :open? true :optional? true}
   {:id :finish :label "Finish" :open? true}])

(def abstract-looks
  "Starting points for the Abstract preset, each its params over the defaults."
  [{:id :circle :name "Circle" :params {:x-freq 1 :y-freq 1 :phase-speed 0.0}}
   {:id :figure-eight :name "Figure eight" :params {:x-freq 1 :y-freq 2 :phase 0.0}}
   {:id :pretzel :name "Pretzel" :params {}}
   {:id :basket :name "Basket" :params {:x-freq 5 :y-freq 4}}
   {:id :clover :name "Clover"
    :params {:x-freq 4 :y-freq 4 :x2-freq -2 :y2-freq -2 :mix 0.5 :phase-speed 0.0 :phase-2-speed 0.125}}
   {:id :flower :name "Flower"
    :params {:x-freq 4 :y-freq 4 :x2-freq -1 :y2-freq -1 :mix 0.5 :phase-speed 0.0 :phase-2-speed 0.125}}
   {:id :star :name "Star"
    :params {:x-freq 2 :y-freq 2 :x2-freq -3 :y2-freq -3 :mix 0.4 :phase-speed 0.0 :phase-2-speed 0.125}}
   {:id :spiral :name "Spiral" :params {:x-freq 8 :y-freq 8 :decay 2.5 :phase-speed 0.0 :size 0.8}}])

(def ^:private abstract-specs
  (u/map-into :key abstract-parameters))

(defn- abstract-number
  ^double [params k]
  (cue-timing/finite-in-spec (get params k) (abstract-specs k)))

(defn- abstract-whole
  ^double [params k]
  (Math/rint (abstract-number params k)))

(defn abstract-idle-keys
  "The set of params that change nothing in params' frame, whatever their value:
   the second loop's while :mix is 0."
  [params]
  (if (zero? (abstract-number params :mix))
    #{:x2-freq :y2-freq :phase-2 :phase-2-speed}
    #{}))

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
    (.addClamped bld (aget xy 0) (aget xy 1) 0.0 0.0 0.0)
    (dotimes [i n]
      (.invokePrim ^IFn$LOO xy! i xy)
      (.addClamped bld (aget xy 0) (aget xy 1) r g b))
    (.build bld)))
