(ns laser-show.animation.effects.shape
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]
            [laser-show.common.util :as u])
  (:import [laser_show.animation.effects ConstantNumber]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- scale-xf [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-x-scale (effects/make-param-resolver :x-scale params time-ms bpm ctx)
        get-y-scale (effects/make-param-resolver :y-scale params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (let [px (double (pt t/X))
             py (double (pt t/Y))
             x-scale (effects/at get-x-scale px py idx)
             y-scale (effects/at get-y-scale px py idx)]
         (t/update-point-xy pt
                            (* px x-scale)
                             (* py y-scale) clamp?))))))

(def ^:private scale-params
  [{:key :x-scale :label "X Scale" :type :float :default 1.0 :min -5.0 :max 5.0}
   {:key :y-scale :label "Y Scale" :type :float :default 1.0 :min -5.0 :max 5.0}
   {:key :uniform? :label "Uniform Scale" :type :boolean :default false}])

(effects/register-effect!
 {:id :scale
  :transforms-xy? true
  :name "Scale"
  :category :shape
  :parameters scale-params
  :ui-hints {:renderer :scale-2d}
  :apply-transducer scale-xf})

(defn content-center
  "[cx cy], the centre of the bounding box of frame's lit points, or of all
   its points when none is lit; [0.0 0.0] for an empty frame."
  [frame]
  (let [lit (u/removev t/blanked? frame)
        pts (if (seq lit) lit frame)]
    (if (empty? pts)
      [0.0 0.0]
      (loop [i 1
             min-x (double ((nth pts 0) t/X)) max-x min-x
             min-y (double ((nth pts 0) t/Y)) max-y min-y]
        (if (< i (count pts))
          (let [pt (nth pts i)
                x (double (pt t/X))
                y (double (pt t/Y))]
            (recur (inc i)
                   (Math/min min-x x) (Math/max max-x x)
                   (Math/min min-y y) (Math/max max-y y)))
          [(* 0.5 (+ min-x max-x)) (* 0.5 (+ min-y max-y))])))))

(defn- smart-size-xf
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-x-scale (effects/make-param-resolver :x-scale params time-ms bpm ctx)
        get-y-scale (effects/make-param-resolver :y-scale params time-ms bpm ctx)]
    (fn [rf]
      (let [points (volatile! (transient []))]
        (fn
          ([] (rf))
          ([result]
           (let [frame (persistent! @points)
                 [cx cy] (content-center frame)
                 cx (double cx)
                 cy (double cy)]
             (vreset! points (transient []))
             (rf (let [n (count frame)]
                   (loop [idx 0 acc result]
                     (if (< idx n)
                       (let [pt (nth frame idx)
                             px (double (pt t/X))
                             py (double (pt t/Y))
                             x-scale (effects/at get-x-scale px py idx)
                             y-scale (effects/at get-y-scale px py idx)
                             acc (rf acc (t/update-point-xy pt
                                                            (+ cx (* (- px cx) x-scale))
                                                            (+ cy (* (- py cy) y-scale))
                                                            clamp?))]
                         (if (reduced? acc) @acc (recur (inc idx) acc)))
                       acc))))))
          ([result point]
           (vswap! points conj! point)
           result))))))

(effects/register-effect!
 {:id :smart-size
  :transforms-xy? true
  :name "Smart Size"
  :category :shape
  :parameters scale-params
  :ui-hints {:renderer :scale-2d}
  :apply-transducer smart-size-xf})

(defn- translate-xf [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-x (effects/make-param-resolver :x params time-ms bpm ctx)
        get-y (effects/make-param-resolver :y params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (let [px (double (pt t/X))
             py (double (pt t/Y))
             dx (effects/at get-x px py idx)
             dy (effects/at get-y px py idx)]
         (t/update-point-xy pt
                            (+ px dx)
                             (+ py dy) clamp?))))))

(effects/register-effect!
 {:id :translate
  :transforms-xy? true
  :name "Translate"
  :category :shape
  :parameters [{:key :x :label "X" :type :float :default 0.0 :min -2.0 :max 2.0}
               {:key :y :label "Y" :type :float :default 0.0 :min -2.0 :max 2.0}]
  :ui-hints {:renderer :spatial-2d}
  :apply-transducer translate-xf})

(defn- rotation-xf [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-angle (effects/make-param-resolver :angle params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (let [x (double (pt t/X))
             y (double (pt t/Y))
             angle (effects/at get-angle x y idx)
             radians (Math/toRadians angle)
             cos-a (Math/cos radians)
             sin-a (Math/sin radians)]
         (t/update-point-xy pt
                            (- (* x cos-a) (* y sin-a))
                             (+ (* x sin-a) (* y cos-a)) clamp?))))))

(effects/register-effect!
 {:id :rotation
  :transforms-xy? true
  :name "Rotation"
  :category :shape
  :parameters [{:key :angle :label "Angle (degrees)" :type :float :default 0.0 :min -360.0 :max 360.0}]
  :ui-hints {:renderer :rotation-dial}
  :apply-transducer rotation-xf})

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

(defn- constant-pin-xf
  [^doubles c clamp?]
  (cond
    (java.util.Arrays/equals c ^doubles identity-corners) (if clamp? (map t/clamp-point-xy) identity)
    (warp/convex-corners? c) (let [h (warp/solve-homography! c (double-array 8))]
                               (warp/point-xf (fn [io ^long _] (warp/apply-homography! c h io)) clamp?))
    :else (warp/point-xf (fn [io ^long _] (warp/apply-bilinear! c io)) clamp?)))

(defn- per-point-pin-xf
  [resolvers clamp?]
  (let [c (double-array 8)
        h (double-array 8)
        homography? (boolean-array 1)]
    (warp/point-xf (fn [^doubles io ^long idx]
                     (let [x (aget io 0) y (aget io 1)]
                       (dotimes [k 8] (aset c k (effects/at (nth resolvers k) x y idx))))
                     (when (zero? idx)
                       (aset homography? 0 (boolean (warp/convex-corners? c))))
                     (if (aget homography? 0)
                       (warp/apply-homography! c (warp/solve-homography! c h) io)
                       (warp/apply-bilinear! c io)))
                   clamp?)))

(defn- corner-pin-xf
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolvers (mapv #(effects/make-param-resolver % params time-ms bpm ctx) warp/corner-keys)]
    (if (every? #(instance? ConstantNumber %) resolvers)
      (constant-pin-xf (held-corners resolvers) clamp?)
      (per-point-pin-xf resolvers clamp?))))

(effects/register-effect!
 {:id :corner-pin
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
  :apply-transducer corner-pin-xf})

(defn- bend-xf
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-amount (effects/make-param-resolver :amount params time-ms bpm ctx)
        get-squareness (effects/make-param-resolver :squareness params time-ms bpm ctx)]
    (if (and (effects/constant-zero? get-amount) (effects/constant-zero? get-squareness))
      (if clamp? (map t/clamp-point-xy) identity)
      (effects/map-points
       (fn [^long idx pt]
         (let [x (double (pt t/X))
               y (double (pt t/Y))
               w (- 1.0 (* x x))
               amount (effects/at get-amount x y idx)
               spread (* 0.5 (effects/at get-squareness x y idx))]
           (t/update-point-xy pt (+ x (* spread x w)) (+ y (* amount w)) clamp?)))))))

(effects/register-effect!
 {:id :bend
  :transforms-xy? true
  :name "Bend"
  :category :shape
  :parameters [{:key :amount :label "Amount" :type :float :default 0.0 :min -2.0 :max 2.0}
               {:key :squareness :label "Squareness" :type :float :default 0.0 :min -1.0 :max 1.0}]
  :apply-transducer bend-xf})
