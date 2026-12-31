(ns laser-show.animation.effects.clip
  "Clip: a rectangle whose inside or outside is kept, each lit line cut where
   it crosses an edge (Liang–Barsky)."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k])
  (:import [laser_show.animation.frame Builder]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private parameters
  [{:key :x-min :label "X Min" :type :float :default -1.0 :min -2.0 :max 2.0}
   {:key :x-max :label "X Max" :type :float :default 1.0 :min -2.0 :max 2.0}
   {:key :y-min :label "Y Min" :type :float :default -1.0 :min -2.0 :max 2.0}
   {:key :y-max :label "Y Max" :type :float :default 1.0 :min -2.0 :max 2.0}
   {:key :mode :label "Mode" :type :choice :choices [:inside :outside]
    :labels {:inside "Keep inside" :outside "Keep outside"} :default :inside}])

(def ^:private ^:const eps 1e-9)

(defn- entering
  ^double [^double t ^double toward ^double room]
  (if (zero? toward)
    (if (neg? room) Double/POSITIVE_INFINITY t)
    (let [at (/ room toward)]
      (if (and (neg? toward) (> at t)) at t))))

(defn- leaving
  ^double [^double t ^double toward ^double room]
  (if (pos? toward)
    (let [at (/ room toward)]
      (if (< at t) at t))
    t))

(defn- add-point!
  [^Builder b ^doubles a ^long at lit?]
  (if lit?
    (.add b (aget a at) (aget a (+ at 1)) (aget a (+ at 2)) (aget a (+ at 3)) (aget a (+ at 4)))
    (.add b (aget a at) (aget a (+ at 1)) 0.0 0.0 0.0)))

(defn- add-cut-line!
  [^Builder b ^doubles a at enter leave outside?]
  (let [at (long at)
        enter (double enter)
        leave (double leave)
        px (aget a (- at 5)) py (aget a (- at 4))
        dx (- (aget a at) px) dy (- (aget a (+ at 1)) py)
        red (aget a (+ at 2)) green (aget a (+ at 3)) blue (aget a (+ at 4))
        cut! (fn [^double t lit?]
               (let [x (+ px (* t dx)) y (+ py (* t dy))]
                 (if lit? (.add b x y red green blue) (.add b x y 0.0 0.0 0.0))))
        leaves? (< leave (- 1.0 eps))]
    (when (> enter eps)
      (cut! enter outside?))
    (when leaves?
      (cut! leave (not outside?)))
    (add-point! b a at (if leaves? outside? (not outside?)))))

(defn- line-to?
  [^doubles a ^long at]
  (and (pos? at)
       (let [px (aget a (- at 5)) py (aget a (- at 4))]
         (and (Double/isFinite px) (Double/isFinite py)
              (not (and (== px (aget a at)) (== py (aget a (+ at 1)))))))))

(def ^:private ^:const room
  8)

(defn- clipped
  [^doubles box outside? f]
  (let [a (frame/array f)
        n (frame/n f)
        b (frame/builder (+ n room))]
    (k/with-doubles [[x-min x-max y-min y-max] box]
      (frame/do-points [_ at 0 n]
        (let [x (aget a at)
              y (aget a (+ at 1))]
          (cond
            (frame/dark-at? a at)
            (add-point! b a at true)

            (line-to? a at)
            (let [px (aget a (- at 5)) py (aget a (- at 4))
                  dx (- x px) dy (- y py)
                  enter (-> 0.0
                            (entering (- dx) (- px x-min))
                            (entering dx (- x-max px))
                            (entering (- dy) (- py y-min))
                            (entering dy (- y-max py)))
                  leave (-> 1.0
                            (leaving (- dx) (- px x-min))
                            (leaving dx (- x-max px))
                            (leaving (- dy) (- py y-min))
                            (leaving dy (- y-max py)))]
              (cond
                (<= (- leave enter) eps) (add-point! b a at outside?)
                (and (<= enter eps) (>= leave (- 1.0 eps))) (add-point! b a at (not outside?))
                :else (add-cut-line! b a at enter leave outside?)))

            :else
            (let [inside? (and (<= x-min x x-max) (<= y-min y y-max))]
              (add-point! b a at (not= outside? inside?)))))))
    (.build b)))

(defn- clip-op
  [params ctx]
  (let [params (effects/resolve-params-global params ctx)
        [x-min x-max y-min y-max :as box] (mapv #(effects/declared-number parameters params %) [:x-min :x-max :y-min :y-max])
        outside? (= :outside (:mode params))
        empty-box? (or (> (double x-min) (double x-max)) (> (double y-min) (double y-max)))]
    (cond
      (and empty-box? outside?) nil
      empty-box? effects/blank-lit-kernel
      :else (let [box (double-array box)]
              (effects/on-points #(clipped box outside? %))))))

(effects/register-effect!
 {:id :clip
  :reads-time? false
  :name "Clip"
  :category :shape
  :parameters parameters
  :ui-hints {:renderer :clip-2d}
  :touches :rgb-write
  :frame-op clip-op})
