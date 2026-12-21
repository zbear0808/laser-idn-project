(ns laser-show.animation.effects.shape
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]
            [laser-show.common.util :as u])
  (:import [laser_show.animation.effects ConstantNumber]
           [laser_show.animation.frame Builder Frame]
           [laser_show.animation.kernel PointKernel]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- packed-dark?
  [^doubles a ^long at]
  (t/blanked-rgb? (aget a (+ at 2)) (aget a (+ at 3)) (aget a (+ at 4))))

(defn- packed-center
  [^Frame f]
  (let [^doubles a (.-a f)
        n (.-n f)
        lit-only? (loop [i 0] (and (< i n) (or (not (packed-dark? a (* 5 i))) (recur (inc i)))))
        first-at (long (loop [i 0] (if (and lit-only? (packed-dark? a (* 5 i))) (recur (inc i)) (* 5 i))))]
    (loop [at (+ first-at 5)
           min-x (aget a first-at) max-x min-x
           min-y (aget a (inc first-at)) max-y min-y]
      (cond
        (>= at (* 5 n)) [(* 0.5 (+ min-x max-x)) (* 0.5 (+ min-y max-y))]
        (and lit-only? (packed-dark? a at)) (recur (+ at 5) min-x max-x min-y max-y)
        :else (let [x (aget a at)
                    y (aget a (inc at))]
                (recur (+ at 5)
                       (Math/min min-x x) (Math/max max-x x)
                       (Math/min min-y y) (Math/max max-y y)))))))

(defn- vector-center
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

(defn content-center
  "[cx cy], the centre of the bounding box of frame's lit points, or of all
   its points when none is lit; [0.0 0.0] for an empty frame."
  [frame]
  (if (instance? Frame frame)
    (packed-center frame)
    (vector-center frame)))

(defn- scale-around
  [get-x-scale get-y-scale [cx cy] clamp?]
  (let [cx (double cx)
        cy (double cy)]
    (reify PointKernel
      (run [_ a base idx]
        (let [px (aget a base)
              py (aget a (inc base))
              x-scale (effects/at get-x-scale px py idx)
              y-scale (effects/at get-y-scale px py idx)]
          (k/set-xy! a base (+ cx (* (- px cx) x-scale)) (+ cy (* (- py cy) y-scale)) clamp?))))))

(defn- scale-around-content
  [get-x-scale get-y-scale clamp?]
  (fn [frame]
    (kr/run-kernel frame (scale-around get-x-scale get-y-scale (content-center frame) clamp?) :xy)))

(defn- scale-op [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-x-scale (effects/make-param-resolver :x-scale params time-ms bpm ctx)
        get-y-scale (if (true? (:uniform? params))
                      get-x-scale
                      (effects/make-param-resolver :y-scale params time-ms bpm ctx))]
    (cond
      (true? (:smart? params)) (scale-around-content get-x-scale get-y-scale clamp?)
      (and (effects/constant-one? get-x-scale) (effects/constant-one? get-y-scale)) (effects/xy-at-rest clamp?)
      :else
      (reify PointKernel
        (run [_ a base idx]
          (let [px (aget a base)
                py (aget a (inc base))
                x-scale (effects/at get-x-scale px py idx)
                y-scale (effects/at get-y-scale px py idx)]
            (k/set-xy! a base (* px x-scale) (* py y-scale) clamp?)))))))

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

(defn- translate-kernel [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-x (effects/make-param-resolver :x params time-ms bpm ctx)
        get-y (effects/make-param-resolver :y params time-ms bpm ctx)]
    (if (and (effects/constant-zero? get-x) (effects/constant-zero? get-y))
      (effects/xy-at-rest clamp?)
      (reify PointKernel
        (run [_ a base idx]
          (let [px (aget a base)
                py (aget a (inc base))
                dx (effects/at get-x px py idx)
                dy (effects/at get-y px py idx)]
            (k/set-xy! a base (+ px dx) (+ py dy) clamp?)))))))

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

(defn- rotation-kernel [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-angle (effects/make-param-resolver :angle params time-ms bpm ctx)]
    (cond
      (effects/constant-zero? get-angle) (effects/xy-at-rest clamp?)
      (instance? ConstantNumber get-angle)
      (let [radians (Math/toRadians (.-d ^ConstantNumber get-angle))
            cos-a (Math/cos radians)
            sin-a (Math/sin radians)]
        (reify PointKernel
          (run [_ a base _]
            (let [x (aget a base)
                  y (aget a (inc base))]
              (k/set-xy! a base (- (* x cos-a) (* y sin-a)) (+ (* x sin-a) (* y cos-a)) clamp?)))))
      :else
      (reify PointKernel
        (run [_ a base idx]
          (let [x (aget a base)
                y (aget a (inc base))
                angle (effects/at get-angle x y idx)
                radians (Math/toRadians angle)
                cos-a (Math/cos radians)
                sin-a (Math/sin radians)]
            (k/set-xy! a base (- (* x cos-a) (* y sin-a)) (+ (* x sin-a) (* y cos-a)) clamp?)))))))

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
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolvers (mapv #(effects/make-param-resolver % params time-ms bpm ctx) warp/corner-keys)]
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

(defn bent-x
  "Where Bend at squareness puts a point at x (field units): x + (squareness/2)·x·(1 - x²),
   x = ±1 kept."
  ^double [^double x ^double squareness]
  (+ x (* 0.5 squareness x (- 1.0 (* x x)))))

(defn bent-y
  "Where Bend at amount puts a point at x, y: y + amount·(1 - x²), the middle moved by
   amount, x = ±1 kept."
  ^double [^double x ^double y ^double amount]
  (+ y (* amount (- 1.0 (* x x)))))

(defn- bend-kernel
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        get-amount (effects/make-param-resolver :amount params time-ms bpm ctx)
        get-squareness (effects/make-param-resolver :squareness params time-ms bpm ctx)]
    (if (and (effects/constant-zero? get-amount) (effects/constant-zero? get-squareness))
      (effects/xy-at-rest clamp?)
      (reify PointKernel
        (run [_ a base idx]
          (let [x (aget a base)
                y (aget a (inc base))
                amount (effects/at get-amount x y idx)
                squareness (effects/at get-squareness x y idx)]
            (k/set-xy! a base (bent-x x squareness) (bent-y x y amount) clamp?)))))))

(effects/register-effect!
 {:id :bend
  :reads-time? false
  :transforms-xy? true
  :name "Bend"
  :category :shape
  :parameters [{:key :amount :label "Amount" :type :float :default 0.0 :min -2.0 :max 2.0}
               {:key :squareness :label "Squareness" :type :float :default 0.0 :min -1.0 :max 1.0}]
  :ui-hints {:renderer :bend-2d}
  :touches :xy
  :point-kernel bend-kernel})

(def ^:private reveal-params
  [{:key :start :label "Start" :type :float :default 0.0 :min 0.0 :max 1.0}
   {:key :end :label "End" :type :float :default 1.0 :min 0.0 :max 1.0}
   {:key :offset :label "Offset" :type :float :default 0.0 :min -1.0 :max 1.0}
   {:key :along :label "Along" :type :choice :choices [:frame :stroke]
    :labels {:frame "Whole frame" :stroke "Each stroke"} :default :frame}])

(def ^:private ^:const reveal-eps 1e-9)

(defn- param-in
  ^double [specs params k]
  (cue-timing/finite-in-spec (get params k) (u/seek #(= k (:key %)) specs)))

(defn- span-length
  ^double [^double px ^double py ^double qx ^double qy]
  (let [h (Math/hypot (- qx px) (- qy py))]
    (if (Double/isFinite h) h 0.0)))

(defn- segment-length
  ^double [p q]
  (span-length (double (p t/X)) (double (p t/Y)) (double (q t/X)) (double (q t/Y))))

(defn- along-segment
  [p q ^double f lit-pt]
  (let [px (double (p t/X))
        py (double (p t/Y))
        x (+ px (* f (- (double (q t/X)) px)))
        y (+ py (* f (- (double (q t/Y)) py)))]
    (if lit-pt
      [x y (lit-pt t/R) (lit-pt t/G) (lit-pt t/B)]
      [x y 0.0 0.0 0.0])))

(defn- window-pieces
  ^doubles [^double start ^double end ^double offset]
  (let [a (u/fmod (+ start offset) 1.0)
        b (+ a (- end start))]
    (if (<= b 1.0)
      (double-array [a b])
      (double-array [a 1.0 0.0 (- b 1.0)]))))

(defn- scaled-pieces
  ^doubles [^doubles w ^double base ^double len]
  (let [out (double-array (alength w))]
    (dotimes [j (alength w)]
      (aset out j (+ base (* len (aget w j)))))
    out))

(defn- in-pieces?
  [^doubles w ^double u]
  (loop [j 0]
    (and (< j (alength w))
         (or (and (<= (- (aget w j) reveal-eps) u) (< u (- (aget w (inc j)) reveal-eps)))
             (recur (+ j 2))))))

(defn- at-a-piece-end?
  [^doubles w ^double u]
  (loop [j 0]
    (and (< j (alength w))
         (or (<= (Math/abs (- u (aget w (inc j)))) reveal-eps)
             (recur (+ j 2))))))

(defn- overlap!
  ^long [^doubles w ^double a ^double b ^doubles cut]
  (loop [j 0 n 0 total 0.0]
    (if (< j (alength w))
      (let [lo (Math/max a (aget w j))
            hi (Math/min b (aget w (inc j)))]
        (if (> (- hi lo) reveal-eps)
          (do (aset cut 0 lo)
              (aset cut 1 hi)
              (recur (+ j 2) (inc n) (+ total (- hi lo))))
          (recur (+ j 2) n total)))
      (do (aset cut 2 total) n))))

(defn- reveal-by-count!
  [^booleans lit ^booleans shown from to ^doubles window]
  (let [from (long from)
        to (long to)
        m (loop [i from m 0] (if (< i to) (recur (inc i) (if (aget lit i) (inc m) m)) m))]
    (loop [i from k 0]
      (when (< i to)
        (if (aget lit i)
          (do (aset shown i (boolean (in-pieces? window (/ (+ (double k) 0.5) (double m)))))
              (recur (inc i) (inc k)))
          (recur (inc i) k))))))

(defn- cut-at!
  [frame out at i f lit?]
  (let [at (long at)
        i (long i)
        f (double f)]
    (if (instance? Frame frame)
      (let [^doubles in (.-a ^Frame frame)
            ^doubles out out
            pa (* 5 (dec i))
            qa (* 5 i)
            oa (* 5 at)
            px (aget in pa)
            py (aget in (inc pa))]
        (aset out oa (+ px (* f (- (aget in qa) px))))
        (aset out (inc oa) (+ py (* f (- (aget in (inc qa)) py))))
        (if lit?
          (System/arraycopy in (+ qa 2) out (+ oa 2) 3)
          (do (aset out (+ oa 2) 0.0) (aset out (+ oa 3) 0.0) (aset out (+ oa 4) 0.0))))
      (let [q (nth frame i)]
        (aset ^objects out at (along-segment (nth frame (dec i)) q f (when lit? q)))))))

(defn- keep-at!
  [frame out ^long at]
  (if (instance? Frame frame)
    (System/arraycopy (.-a ^Frame frame) (* 5 at) out (* 5 at) 5)
    (aset ^objects out at (nth frame at))))

(defn- cut-segment!
  [frame out ^booleans shown i ^doubles s ^doubles cut]
  (let [i (long i)
        a (aget s (dec i))
        b (aget s i)
        seg (- b a)
        cut-a (aget cut 0)
        cut-b (aget cut 1)]
    (when (< cut-b (- b reveal-eps))
      (cut-at! frame out i i (/ (- cut-b a) seg) true))
    (when (> cut-a (+ a reveal-eps))
      (if (aget shown (dec i))
        (keep-at! frame out (dec i))
        (cut-at! frame out (dec i) i (/ (- cut-a a) seg) false)))))

(defn- reveal-range!
  [frame out ^booleans lit ^booleans shown ^doubles s from to ^doubles window]
  (let [from (long from)
        to (long to)
        base (if (zero? from) 0.0 (aget s (dec from)))
        len (- (aget s (dec to)) base)]
    (if (<= len reveal-eps)
      (reveal-by-count! lit shown from to window)
      (let [w (scaled-pieces window base len)
            cut (double-array 3)]
        (loop [i from]
          (when (< i to)
            (when (aget lit i)
              (let [b (aget s i)]
                (if (or (zero? i) (<= (- b (aget s (dec i))) reveal-eps))
                  (aset shown i (boolean (or (in-pieces? w b)
                                             (and (pos? i) (aget shown (dec i)) (at-a-piece-end? w b)))))
                  (let [a (aget s (dec i))
                        n (overlap! w a b cut)]
                    (when (pos? n)
                      (aset shown i true)
                      (when (and (== n 1) (< (aget cut 2) (- (- b a) reveal-eps)))
                        (cut-segment! frame out shown i s cut)))))))
            (recur (inc i))))))))

(defn- reveal-ranges!
  [frame out ^booleans lit ^booleans shown ^doubles s ^doubles window along]
  (let [n (alength lit)]
    (if (= :stroke along)
      (loop [from 0 i 1]
        (cond
          (>= i n) (reveal-range! frame out lit shown s from n window)
          (and (aget lit i) (not (aget lit (dec i)))) (do (reveal-range! frame out lit shown s from i window)
                                                          (recur i (inc i)))
          :else (recur from (inc i))))
      (reveal-range! frame out lit shown s 0 n window))))

(defn- reveal-packed
  [^Frame f ^doubles window along]
  (let [n (.-n f)
        ^doubles in (.-a f)
        out (double-array (* 5 n))
        lit (boolean-array n)
        shown (boolean-array n)
        s (double-array n)]
    (System/arraycopy in 0 out 0 (* 5 n))
    (dotimes [i n]
      (let [at (* 5 i)
            on? (not (packed-dark? in at))]
        (aset lit i on?)
        (when (pos? i)
          (aset s i (+ (aget s (dec i))
                       (if on? (span-length (aget in (- at 5)) (aget in (- at 4)) (aget in at) (aget in (inc at))) 0.0))))))
    (reveal-ranges! f out lit shown s window along)
    (dotimes [i n]
      (when (and (aget lit i) (not (aget shown i)))
        (let [at (* 5 i)]
          (aset out (+ at 2) 0.0)
          (aset out (+ at 3) 0.0)
          (aset out (+ at 4) 0.0))))
    (frame/of-doubles out n)))

(defn- reveal
  [frame ^doubles window along]
  (let [n (count frame)
        out (object-array frame)
        lit (boolean-array n)
        shown (boolean-array n)
        s (double-array n)]
    (dotimes [i n]
      (let [pt (nth frame i)
            on? (not (t/blanked? pt))]
        (aset lit i on?)
        (when (pos? i)
          (aset s i (+ (aget s (dec i)) (if on? (segment-length (nth frame (dec i)) pt) 0.0))))))
    (reveal-ranges! frame out lit shown s window along)
    (into []
          (map-indexed (fn [i pt]
                         (if (and (aget lit i) (not (aget shown i)))
                           [(pt t/X) (pt t/Y) 0.0 0.0 0.0]
                           pt)))
          out)))

(defn- blank-lit
  [pt]
  (if (t/blanked? pt) pt [(pt t/X) (pt t/Y) 0.0 0.0 0.0]))

(def ^:private blank-lit-kernel
  (reify PointKernel
    (run [_ a base _]
      (when-not (k/dark? a base)
        (k/set-rgb! a base 0.0 0.0 0.0)))))

(defn- reveal-op
  [time-ms bpm params ctx]
  (let [params (effects/resolve-params-global params time-ms bpm ctx)
        start (param-in reveal-params params :start)
        end (param-in reveal-params params :end)
        offset (param-in reveal-params params :offset)
        along (if (= :stroke (:along params)) :stroke :frame)]
    (cond
      (and (<= start 0.0) (>= end 1.0)) nil
      (<= end start) blank-lit-kernel
      :else
      (let [window (window-pieces start end offset)]
        (fn [frame]
          (cond
            (instance? Frame frame) (reveal-packed frame window along)
            (pos? (count frame)) (reveal frame window along)
            :else frame))))))

(effects/register-effect!
 {:id :reveal
  :reads-time? false
  :name "Reveal"
  :category :shape
  :parameters reveal-params
  :touches :rgb-write
  :frame-op reveal-op})

(def ^:private clip-params
  [{:key :x-min :label "X Min" :type :float :default -1.0 :min -2.0 :max 2.0}
   {:key :x-max :label "X Max" :type :float :default 1.0 :min -2.0 :max 2.0}
   {:key :y-min :label "Y Min" :type :float :default -1.0 :min -2.0 :max 2.0}
   {:key :y-max :label "Y Max" :type :float :default 1.0 :min -2.0 :max 2.0}
   {:key :mode :label "Mode" :type :choice :choices [:inside :outside]
    :labels {:inside "Keep inside" :outside "Keep outside"} :default :inside}])

(def ^:private ^:const clip-eps 1e-9)

(defn- in-box?
  [^doubles box ^double x ^double y]
  (and (<= (aget box 0) x) (<= x (aget box 1)) (<= (aget box 2) y) (<= y (aget box 3))))

(defn- clip-edge!
  [^doubles seg ^double p ^double q]
  (if (zero? p)
    (>= q 0.0)
    (let [r (/ q p)]
      (if (neg? p)
        (if (> r (aget seg 5)) false (do (when (> r (aget seg 4)) (aset seg 4 r)) true))
        (if (< r (aget seg 4)) false (do (when (< r (aget seg 5)) (aset seg 5 r)) true))))))

(defn- box-span!
  [^doubles box ^doubles seg]
  (let [px (aget seg 0)
        py (aget seg 1)
        dx (- (aget seg 2) px)
        dy (- (aget seg 3) py)]
    (aset seg 4 0.0)
    (aset seg 5 1.0)
    (and (clip-edge! seg (- dx) (- px (aget box 0)))
         (clip-edge! seg dx (- (aget box 1) px))
         (clip-edge! seg (- dy) (- py (aget box 2)))
         (clip-edge! seg dy (- (aget box 3) py)))))

(defn- emit-cut
  [rf result ^doubles seg p q lit-from lit-to tail]
  (let [t0 (aget seg 4)
        t1 (aget seg 5)
        r (if (> t0 clip-eps) (rf result (along-segment p q t0 lit-from)) result)]
    (cond
      (reduced? r) r
      (< t1 (- 1.0 clip-eps)) (let [r (rf r (along-segment p q t1 lit-to))]
                                (if (reduced? r) r (rf r tail)))
      :else (rf r (if lit-to q (blank-lit q))))))

(defn- clip-lit
  [rf result ^doubles box ^doubles seg outside? p q]
  (let [qx (double (q t/X))
        qy (double (q t/Y))]
    (if (or (nil? p)
            (not (Double/isFinite (double (p t/X))))
            (not (Double/isFinite (double (p t/Y))))
            (and (== qx (double (p t/X))) (== qy (double (p t/Y)))))
      (rf result (if (= outside? (in-box? box qx qy)) (blank-lit q) q))
      (do (aset seg 0 (double (p t/X)))
          (aset seg 1 (double (p t/Y)))
          (aset seg 2 qx)
          (aset seg 3 qy)
          (cond
            (not (and (box-span! box seg) (> (- (aget seg 5) (aget seg 4)) clip-eps)))
            (rf result (if outside? q (blank-lit q)))
            outside? (emit-cut rf result seg p q q nil q)
            :else (emit-cut rf result seg p q nil q (blank-lit q)))))))

(defn- clip-points
  [^doubles box outside?]
  (fn [rf]
    (let [seg (double-array 6)
          prev (object-array 1)]
      (fn
        ([] (rf))
        ([result] (rf result))
        ([result q]
         (let [p (aget prev 0)]
           (aset prev 0 q)
           (if (t/blanked? q)
             (rf result q)
             (clip-lit rf result box seg outside? p q))))))))

(defn- add-clip-point!
  [^Builder b ^doubles seg ^double t lit?]
  (let [px (aget seg 0)
        py (aget seg 1)
        x (+ px (* t (- (aget seg 2) px)))
        y (+ py (* t (- (aget seg 3) py)))]
    (if lit?
      (.add b x y (aget seg 6) (aget seg 7) (aget seg 8))
      (.add b x y 0.0 0.0 0.0))))

(defn- add-clip-end!
  [^Builder b ^doubles seg lit?]
  (if lit?
    (.add b (aget seg 2) (aget seg 3) (aget seg 6) (aget seg 7) (aget seg 8))
    (.add b (aget seg 2) (aget seg 3) 0.0 0.0 0.0)))

(defn- emit-cut-packed!
  [^Builder b ^doubles seg outside?]
  (let [t0 (aget seg 4)
        t1 (aget seg 5)]
    (when (> t0 clip-eps)
      (add-clip-point! b seg t0 outside?))
    (if (< t1 (- 1.0 clip-eps))
      (do (add-clip-point! b seg t1 (not outside?))
          (add-clip-end! b seg outside?))
      (add-clip-end! b seg (not outside?)))))

(def ^:private ^:const clip-room
  8)

(defn- clip-packed
  [^doubles box outside? ^Frame f]
  (let [^doubles a (.-a f)
        n (.-n f)
        seg (double-array 9)
        b (frame/builder (+ n clip-room))]
    (dotimes [i n]
      (let [qa (* 5 i)
            qx (aget a qa)
            qy (aget a (inc qa))]
        (cond
          (packed-dark? a qa)
          (.addPoints b f i (inc i))

          (or (zero? i)
              (not (Double/isFinite (aget a (- qa 5))))
              (not (Double/isFinite (aget a (- qa 4))))
              (and (== qx (aget a (- qa 5))) (== qy (aget a (- qa 4)))))
          (if (= outside? (in-box? box qx qy))
            (.add b qx qy 0.0 0.0 0.0)
            (.addPoints b f i (inc i)))

          :else
          (do (System/arraycopy a (- qa 5) seg 0 2)
              (aset seg 2 qx)
              (aset seg 3 qy)
              (System/arraycopy a (+ qa 2) seg 6 3)
              (cond
                (not (and (box-span! box seg) (> (- (aget seg 5) (aget seg 4)) clip-eps)))
                (if outside? (.addPoints b f i (inc i)) (.add b qx qy 0.0 0.0 0.0))
                :else (emit-cut-packed! b seg outside?))))))
    (.build b)))

(defn- clip-op
  [time-ms bpm params ctx]
  (let [params (effects/resolve-params-global params time-ms bpm ctx)
        box (double-array (map #(param-in clip-params params %) [:x-min :x-max :y-min :y-max]))
        outside? (= :outside (:mode params))
        none? (or (> (aget box 0) (aget box 1)) (> (aget box 2) (aget box 3)))]
    (cond
      (and none? outside?) nil
      none? blank-lit-kernel
      :else (let [xf (clip-points box outside?)]
              (fn [frame]
                (if (instance? Frame frame)
                  (clip-packed box outside? frame)
                  (into [] xf frame)))))))

(effects/register-effect!
 {:id :clip
  :reads-time? false
  :name "Clip"
  :category :shape
  :parameters clip-params
  :ui-hints {:renderer :clip-2d}
  :touches :rgb-write
  :frame-op clip-op})
