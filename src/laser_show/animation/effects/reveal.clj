(ns laser-show.animation.effects.reveal
  "Reveal: a window along the drawn path, the rest of it dark. The path's
   length is measured point by point, each point a window reaches is shown,
   and a line the window reaches part of is cut to that part."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private parameters
  [{:key :start :label "Start" :type :float :default 0.0 :min 0.0 :max 1.0}
   {:key :end :label "End" :type :float :default 1.0 :min 0.0 :max 1.0}
   {:key :offset :label "Offset" :type :float :default 0.0 :min -1.0 :max 1.0}
   {:key :along :label "Along" :type :choice :choices [:frame :stroke]
    :labels {:frame "Whole frame" :stroke "Each stroke"} :default :frame}])

(def ^:private ^:const eps 1e-9)

(deftype Path [^doubles in ^doubles out ^booleans lit ^booleans shown ^doubles length-to])

(defn- line-length
  ^double [^doubles a ^long at]
  (let [h (Math/hypot (- (aget a at) (aget a (- at 5))) (- (aget a (+ at 1)) (aget a (- at 4))))]
    (if (Double/isFinite h) h 0.0)))

(defn- measured
  ^Path [f]
  (let [n (frame/n f)
        in (frame/array f)
        lit (boolean-array n)
        length-to (double-array n)]
    (frame/do-points [i at 0 n]
      (let [lit? (not (frame/dark-at? in at))]
        (aset lit i lit?)
        (when (pos? i)
          (aset length-to i (+ (aget length-to (dec i)) (if lit? (line-length in at) 0.0))))))
    (Path. in (java.util.Arrays/copyOf in (int (* 5 n))) lit (boolean-array n) length-to)))

(defn- window
  ^doubles [^double start ^double end ^double offset]
  (let [from (u/fmod (+ start offset) 1.0)
        to (+ from (- end start))]
    (if (<= to 1.0)
      (double-array [from to])
      (double-array [from 1.0 0.0 (- to 1.0)]))))

(defn- along-path
  ^doubles [^doubles window ^double start ^double length]
  (amap window i _ (+ start (* length (aget window i)))))

(defn- in-window?
  [^doubles window ^double at]
  (loop [j 0]
    (and (< j (alength window))
         (or (and (<= (- (aget window j) eps) at) (< at (- (aget window (inc j)) eps)))
             (recur (+ j 2))))))

(defn- at-window-end?
  [^doubles window ^double at]
  (loop [j 0]
    (and (< j (alength window))
         (or (<= (Math/abs (- at (aget window (inc j)))) eps)
             (recur (+ j 2))))))

(defn- piece-over
  ^long [^doubles window ^double a ^double b ^long from]
  (loop [j from]
    (if (< j (alength window))
      (if (> (- (Math/min b (aget window (inc j))) (Math/max a (aget window j))) eps)
        j
        (recur (+ j 2)))
      -1)))

(defn- place-on-line!
  [^Path p ^long i ^long end ^double t]
  (let [^doubles in (.-in p)
        ^doubles out (.-out p)
        from (* 5 (dec end))
        to (* 5 end)
        at (* 5 i)]
    (dotimes [axis 2]
      (let [v (aget in (+ from axis))]
        (aset out (+ at axis) (+ v (* t (- (aget in (+ to axis)) v))))))))

(defn- cut-line!
  [^Path p ^long i ^double lo ^double hi]
  (let [^doubles length-to (.-length-to p)
        a (aget length-to (dec i))
        b (aget length-to i)
        length (- b a)]
    (when (< hi (- b eps))
      (place-on-line! p i i (/ (- hi a) length)))
    (when (> lo (+ a eps))
      (if (aget ^booleans (.-shown p) (dec i))
        (System/arraycopy (.-in p) (* 5 (dec i)) (.-out p) (* 5 (dec i)) 5)
        (do (place-on-line! p (dec i) i (/ (- lo a) length))
            (k/zero-rgb! (.-out p) (* 5 (dec i))))))))

(defn- show-line!
  [^Path p ^long i ^doubles window]
  (let [^doubles length-to (.-length-to p)
        a (aget length-to (dec i))
        b (aget length-to i)
        piece (piece-over window a b 0)]
    (when-not (neg? piece)
      (aset ^booleans (.-shown p) i true)
      (let [lo (Math/max a (aget window piece))
            hi (Math/min b (aget window (inc piece)))]
        (when (and (< (- hi lo) (- (- b a) eps))
                   (neg? (piece-over window a b (+ piece 2))))
          (cut-line! p i lo hi))))))

(defn- show-dot!
  [^Path p ^long i ^doubles window]
  (let [^booleans shown (.-shown p)
        at (aget ^doubles (.-length-to p) i)]
    (aset shown i (boolean (or (in-window? window at)
                               (and (pos? i) (aget shown (dec i)) (at-window-end? window at)))))))

(defn- line-to?
  [^Path p ^long i]
  (let [^doubles length-to (.-length-to p)]
    (and (pos? i) (> (- (aget length-to i) (aget length-to (dec i))) eps))))

(defn- lit-count
  ^long [^booleans lit ^long from ^long to]
  (loop [i from n 0]
    (if (< i to) (recur (inc i) (if (aget lit i) (inc n) n)) n)))

(defn- show-dots-by-count!
  [^Path p ^long from ^long to ^doubles window]
  (let [^booleans lit (.-lit p)
        total (double (lit-count lit from to))]
    (loop [i from nth-lit 0]
      (when (< i to)
        (if (aget lit i)
          (do (aset ^booleans (.-shown p) i (boolean (in-window? window (/ (+ (double nth-lit) 0.5) total))))
              (recur (inc i) (inc nth-lit)))
          (recur (inc i) nth-lit))))))

(defn- show-range!
  [^Path p ^long from ^long to ^doubles window]
  (let [^doubles length-to (.-length-to p)
        start (if (zero? from) 0.0 (aget length-to (dec from)))
        length (- (aget length-to (dec to)) start)]
    (if (<= length eps)
      (show-dots-by-count! p from to window)
      (let [window (along-path window start length)]
        (frame/do-points [i _ from to]
          (when (aget ^booleans (.-lit p) i)
            (if (line-to? p i)
              (show-line! p i window)
              (show-dot! p i window))))))))

(defn- show-strokes!
  [^Path p ^doubles window]
  (let [^booleans lit (.-lit p)
        n (alength lit)]
    (loop [from 0 i 1]
      (cond
        (>= i n) (show-range! p from n window)
        (and (aget lit i) (not (aget lit (dec i)))) (do (show-range! p from i window)
                                                        (recur i (inc i)))
        :else (recur from (inc i))))))

(defn- revealed
  [f window along]
  (let [p (measured f)
        ^doubles out (.-out p)
        n (frame/n f)]
    (if (= :stroke along)
      (show-strokes! p window)
      (show-range! p 0 n window))
    (frame/do-points [i at 0 n]
      (when (and (aget ^booleans (.-lit p) i) (not (aget ^booleans (.-shown p) i)))
        (k/zero-rgb! out at)))
    (frame/of-doubles out n)))

(defn- reveal-op
  [params ctx]
  (let [params (effects/resolve-params-global params ctx)
        start (effects/declared-number parameters params :start)
        end (effects/declared-number parameters params :end)
        offset (effects/declared-number parameters params :offset)]
    (cond
      (and (<= start 0.0) (>= end 1.0)) nil
      (<= end start) effects/blank-lit-kernel
      :else (let [window (window start end offset)]
              (effects/on-points #(revealed % window (:along params)))))))

(effects/register-effect!
 {:id :reveal
  :reads-time? false
  :name "Reveal"
  :category :shape
  :parameters parameters
  :touches :rgb-write
  :frame-op reveal-op})
