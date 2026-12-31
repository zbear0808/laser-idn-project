(ns laser-show.animation.effects.shape
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.clip]
            [laser-show.animation.effects.reveal]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.animation.warp :as warp])
  (:import [laser_show.animation.effects ConstantNumber]
           [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)


(defn- packed-center
  [^Frame f]
  (let [^doubles a (.-a f)
        n (.-n f)
        lit-only? (loop [i 0] (and (< i n) (or (not (frame/dark-at? a (* 5 i))) (recur (inc i)))))
        first-at (long (loop [i 0] (if (and lit-only? (frame/dark-at? a (* 5 i))) (recur (inc i)) (* 5 i))))]
    (loop [at (+ first-at 5)
           min-x (aget a first-at) max-x min-x
           min-y (aget a (inc first-at)) max-y min-y]
      (cond
        (>= at (* 5 n)) [(* 0.5 (+ min-x max-x)) (* 0.5 (+ min-y max-y))]
        (and lit-only? (frame/dark-at? a at)) (recur (+ at 5) min-x max-x min-y max-y)
        :else (let [x (aget a at)
                    y (aget a (inc at))]
                (recur (+ at 5)
                       (Math/min min-x x) (Math/max max-x x)
                       (Math/min min-y y) (Math/max max-y y)))))))

(defn content-center
  "[cx cy], the centre of the bounding box of frame's lit points, or of all
   its points when none is lit; [0.0 0.0] for an empty frame."
  [frame]
  (if (frame/any-points? frame)
    (packed-center frame)
    [0.0 0.0]))

(defn- scale-around
  [x-scale y-scale [cx cy] clamp?]
  (let [cx (double cx)
        cy (double cy)]
    (effects/xy-kernel [px py] {:at [x-scale y-scale] :clamp? clamp?}
      [(+ cx (* (- px cx) x-scale)) (+ cy (* (- py cy) y-scale))])))

(defn- scale-around-content
  [x-scale y-scale clamp?]
  (fn [frame]
    (kr/run-kernel frame (scale-around x-scale y-scale (content-center frame) clamp?) :xy)))

(defn- scale-op [params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        x-scale (effects/make-param-resolver :x-scale params ctx)
        y-scale (if (true? (:uniform? params))
                  x-scale
                  (effects/make-param-resolver :y-scale params ctx))]
    (cond
      (true? (:smart? params)) (scale-around-content x-scale y-scale clamp?)
      (and (effects/constant-one? x-scale) (effects/constant-one? y-scale)) (effects/xy-at-rest clamp?)
      :else
      (effects/xy-kernel [px py] {:at [x-scale y-scale] :clamp? clamp?}
        [(* px x-scale) (* py y-scale)]))))

(effects/register-effect!
 {:id :scale
  :reads-time? false
  :transforms-xy? true
  :name "Scale"
  :category :shape
  :parameters [{:key :x-scale :label "X Scale" :type :float :default 1.0 :min -5.0 :max 5.0}
               {:key :y-scale :label "Y Scale" :type :float :default 1.0 :min -5.0 :max 5.0 :hidden-when :uniform?}
               {:key :uniform? :label "Uniform Scale" :type :boolean :default false}
               {:key :smart? :label "Smart Scale" :type :boolean :default false}]
  :ui-hints {:renderer :scale-2d}
  :touches :xy
  :frame-op scale-op})

(defn- translate-kernel [params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        x (effects/make-param-resolver :x params ctx)
        y (effects/make-param-resolver :y params ctx)]
    (if (and (effects/constant-zero? x) (effects/constant-zero? y))
      (effects/xy-at-rest clamp?)
      (effects/xy-kernel [px py] {:at [x y] :clamp? clamp?}
        [(+ px x) (+ py y)]))))

(effects/register-effect!
 {:id :translate
  :reads-time? false
  :transforms-xy? true
  :name "Translate"
  :category :shape
  :parameters [{:key :x :label "X" :type :float :default 0.0 :min -2.0 :max 2.0}
               {:key :y :label "Y" :type :float :default 0.0 :min -2.0 :max 2.0}]
  :ui-hints {:renderer :spatial-2d}
  :touches :xy
  :point-kernel translate-kernel})

(defn- rotation-kernel [params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        angle (effects/make-param-resolver :angle params ctx)]
    (cond
      (effects/constant-zero? angle) (effects/xy-at-rest clamp?)
      (instance? ConstantNumber angle)
      (let [radians (Math/toRadians (.-d ^ConstantNumber angle))
            cos-a (Math/cos radians)
            sin-a (Math/sin radians)]
        (effects/xy-kernel [x y] {:clamp? clamp?}
          [(- (* x cos-a) (* y sin-a)) (+ (* x sin-a) (* y cos-a))]))
      :else
      (effects/xy-kernel [x y] {:at [angle] :clamp? clamp?}
        (let [radians (Math/toRadians angle)
              cos-a (Math/cos radians)
              sin-a (Math/sin radians)]
          [(- (* x cos-a) (* y sin-a)) (+ (* x sin-a) (* y cos-a))])))))

(effects/register-effect!
 {:id :rotation
  :reads-time? false
  :transforms-xy? true
  :name "Rotation"
  :category :shape
  :parameters [{:key :angle :label "Angle (degrees)" :type :float :default 0.0 :min -360.0 :max 360.0}]
  :ui-hints {:renderer :rotation-dial}
  :touches :xy
  :point-kernel rotation-kernel})

(def corner-pin-identity
  "The corner pin's corners when it moves nothing: each at its corner of
   -1..1, the defaults of its parameters."
  {:tl-x -1.0 :tl-y 1.0
   :tr-x 1.0 :tr-y 1.0
   :bl-x -1.0 :bl-y -1.0
   :br-x 1.0 :br-y -1.0})

(def ^:private ^:const corner-limit
  2.0)

(def ^:private identity-corners
  (warp/corner-array corner-pin-identity))

(defn- held-corners
  ^doubles [resolvers]
  (let [c (double-array 8)]
    (dotimes [k 8]
      (aset c k (cue-timing/finite-in (.-d ^ConstantNumber (nth resolvers k)) (- corner-limit) corner-limit
                                      (aget ^doubles identity-corners k))))
    c))

(defn- constant-pin-kernel
  [^doubles c clamp?]
  (cond
    (java.util.Arrays/equals c ^doubles identity-corners) (effects/xy-at-rest clamp?)
    (warp/convex-corners? c) (let [h (warp/solve-homography! c (double-array 8))]
                               (warp/point-kernel (fn [io ^long _] (warp/apply-homography! c h io)) clamp?))
    :else (warp/point-kernel (fn [io ^long _] (warp/apply-bilinear! c io)) clamp?)))

(defn- per-point-pin-kernel
  [resolvers clamp?]
  (let [c (double-array 8)
        h (double-array 8)
        homography? (boolean-array 1)]
    (warp/point-kernel (fn [^doubles io ^long idx]
                     (let [x (aget io 0) y (aget io 1)]
                       (dotimes [k 8] (aset c k (effects/at (nth resolvers k) x y idx))))
                     (when (zero? idx)
                       (aset homography? 0 (boolean (warp/convex-corners? c))))
                     (if (aget homography? 0)
                       (warp/apply-homography! c (warp/solve-homography! c h) io)
                       (warp/apply-bilinear! c io)))
                   clamp?)))

(defn- corner-pin-kernel
  [params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolvers (mapv #(effects/make-param-resolver % params ctx) warp/corner-keys)]
    (if (every? #(instance? ConstantNumber %) resolvers)
      (constant-pin-kernel (held-corners resolvers) clamp?)
      (per-point-pin-kernel resolvers clamp?))))

(effects/register-effect!
 {:id :corner-pin
  :reads-time? false
  :transforms-xy? true
  :name "Corner Pin"
  :category #{:shape :calibration}
  :parameters [{:key :tl-x :label "Top-Left X" :type :float :default (:tl-x corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :tl-y :label "Top-Left Y" :type :float :default (:tl-y corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :tr-x :label "Top-Right X" :type :float :default (:tr-x corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :tr-y :label "Top-Right Y" :type :float :default (:tr-y corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :bl-x :label "Bottom-Left X" :type :float :default (:bl-x corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :bl-y :label "Bottom-Left Y" :type :float :default (:bl-y corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :br-x :label "Bottom-Right X" :type :float :default (:br-x corner-pin-identity) :min (- corner-limit) :max corner-limit}
               {:key :br-y :label "Bottom-Right Y" :type :float :default (:br-y corner-pin-identity) :min (- corner-limit) :max corner-limit}]
  :ui-hints {:renderer :corner-pin-2d}
  :touches :xy
  :point-kernel corner-pin-kernel})

(def ^:private ^:const handle-limit
  2.0)

(def ^:private identity-handles
  (warp/handle-array warp/handle-identity))

(defn- held-handles
  ^doubles [resolvers]
  (let [h (double-array (count resolvers))]
    (dotimes [k (alength h)]
      (aset h k (cue-timing/finite-in (.-v ^ConstantNumber (nth resolvers k)) (- handle-limit) handle-limit
                                      (aget ^doubles identity-handles k))))
    h))

(defn- handle-resolvers
  [params ctx]
  (mapv (fn [k] (effects/make-param-resolver k params ctx)) warp/handle-keys))

(defn- per-point-warp
  [frame params ctx clamp?]
  (let [^Frame dense (warp/subdivide-moving frame warp/max-step (fn [io ^long _] io) false)
        resolvers (object-array (handle-resolvers params (assoc ctx :point-count (.-n dense))))
        h (double-array (alength resolvers))]
    (kr/run-kernel dense
                   (warp/point-kernel (fn [^doubles io ^long idx]
                                        (let [x (aget io 0) y (aget io 1)]
                                          (dotimes [k (alength h)]
                                            (aset h k (effects/at (aget resolvers k) x y idx))))
                                        (warp/handles! h io))
                                      clamp?)
                   :xy)))

(defn- warp-op
  [params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolvers (handle-resolvers params ctx)]
    (if (every? #(instance? ConstantNumber %) resolvers)
      (let [h (held-handles resolvers)]
        (if (java.util.Arrays/equals h ^doubles identity-handles)
          (effects/xy-at-rest clamp?)
          (effects/on-points #(warp/subdivide-moving % warp/max-step (fn [io ^long _] (warp/handles! h io)) clamp?))))
      (effects/on-points #(per-point-warp % params ctx clamp?)))))

(effects/register-effect!
 {:id :warp
  :reads-time? false
  :transforms-xy? true
  :name "Warp"
  :category :shape
  :parameters (vec (for [j (range warp/handle-size) i (range warp/handle-size) axis [:x :y]
                         :let [k (warp/handle-key axis i j)]]
                     {:key k
                      :label (str "C" (inc (long i)) " R" (inc (long j)) " " ({:x "X" :y "Y"} axis))
                      :type :float :default (warp/handle-identity k) :min (- handle-limit) :max handle-limit}))
  :ui-hints {:renderer :warp-2d}
  :touches :xy
  :frame-op warp-op})
