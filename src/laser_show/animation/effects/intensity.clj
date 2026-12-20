(ns laser-show.animation.effects.intensity
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.time :as time]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [laser_show.animation.effects PointKernel]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- intensity-kernel [time-ms bpm params ctx]
  (let [get-amount (effects/make-param-resolver :amount params time-ms bpm ctx)]
    (if (effects/constant-one? get-amount)
      effects/clamp-rgb-kernel
      (reify PointKernel
        (run [_ a base idx]
          (let [amount (effects/at get-amount (aget a base) (aget a (inc base)) idx)]
            (effects/set-rgb! a base
                              (t/clamp-unit (* (aget a (+ base 2)) amount))
                              (t/clamp-unit (* (aget a (+ base 3)) amount))
                              (t/clamp-unit (* (aget a (+ base 4)) amount)))))))))

(effects/register-effect!
 {:id :intensity
  :reads-time? false
  :name "Intensity"
  :category :intensity
  :parameters [{:key :amount :label "Amount" :type :float :default 1.0 :min 0.0 :max 3.0}]
  :touches :rgb
  :point-kernel intensity-kernel})

(def ^:private blackout
  (reify PointKernel
    (run [_ a base _]
      (effects/set-rgb! a base 0.0 0.0 0.0))))

(defn- blackout-kernel [time-ms bpm params ctx]
  (when (:enabled (effects/resolve-params-global params time-ms bpm ctx))
    blackout))

(effects/register-effect!
 {:id :blackout
  :reads-time? false
  :name "Blackout"
  :category :intensity
  :parameters [{:key :enabled :label "Enabled" :type :bool :default false}]
  :touches :rgb-write
  :point-kernel blackout-kernel})

(defn- threshold-kernel [time-ms bpm params ctx]
  (let [get-threshold (effects/make-param-resolver :threshold params time-ms bpm ctx)]
    (reify PointKernel
      (run [_ a base idx]
        (let [threshold (effects/at get-threshold (aget a base) (aget a (inc base)) idx)
              max-val (Math/max (Math/max (aget a (+ base 2)) (aget a (+ base 3))) (aget a (+ base 4)))]
          (when (< max-val threshold)
            (effects/set-rgb! a base 0.0 0.0 0.0)))))))

(effects/register-effect!
 {:id :threshold
  :reads-time? false
  :name "Threshold"
  :category :intensity
  :parameters [{:key :threshold :label "Threshold" :type :float :default 0.04 :min 0.0 :max 1.0}]
  :touches :rgb
  :point-kernel threshold-kernel})

(defn- calculate-fade
  ^double [wave-shape ^double t]
  (case wave-shape
    :linear (- 1.0 t)
    :exp (Math/exp (* (- t) 3.0))
    :smooth (let [inv (- 1.0 t)] (* inv inv))
    (- 1.0 t)))

(defn- trace-fade-kernel
  [time-ms bpm params ctx]
  (let [get-period (effects/make-param-resolver :period params time-ms bpm ctx)
        get-tail-length (effects/make-param-resolver :tail-length params time-ms bpm ctx)
        get-min (effects/make-param-resolver :min-brightness params time-ms bpm ctx)

        timing-ctx (:timing-ctx ctx)

        time-unit (get params :time-unit :beats)
        wave-shape (get params :wave-shape :exp)
        direction (get params :direction :forward)
        point-count (long (:point-count ctx))

        time-value (if timing-ctx
                     (if (= time-unit :seconds)
                       (time/get-seconds-from-context timing-ctx)
                       (time/get-beats-from-context timing-ctx))
                     0.0)]

    (reify PointKernel
      (run [_ a base idx]
         (let [x (aget a base) y (aget a (inc base))
               period (effects/at get-period x y idx)
               tail-length (effects/at get-tail-length x y idx)
               min-val (effects/at get-min x y idx)

               cycle-length (+ 1.0 tail-length)

               head-pos (u/mod-double (/ (* time-value cycle-length) (max 0.001 period)) cycle-length)

               pos (/ (double idx) (max 1.0 (dec (double point-count))))

               effective-pos (double (if (= direction :reverse)
                                       (- 1.0 pos)
                                       pos))

               distance (- head-pos effective-pos)

               intensity (if (and (>= distance 0.0)
                                  (<= distance tail-length))
                           (let [t (if (pos? tail-length) (/ distance tail-length) 0.0)
                                 fade (calculate-fade wave-shape t)]
                             (+ min-val (* (- 1.0 min-val) fade)))
                           min-val)]
           (effects/set-rgb! a base
                             (t/clamp-unit (* (aget a (+ base 2)) intensity))
                             (t/clamp-unit (* (aget a (+ base 3)) intensity))
                             (t/clamp-unit (* (aget a (+ base 4)) intensity))))))))

(effects/register-effect!
 {:id :trace-fade
  :reads-time? true
  :name "Trace Fade (Comet)"
  :category :intensity
  :parameters [{:key :period :label "Period" :type :float :default 1.0 :min 0.1 :max 10.0}
               {:key :time-unit :label "Time Unit" :type :choice :default :beats :choices [:beats :seconds]}
               {:key :tail-length :label "Tail Length" :type :float :default 0.3 :min 0.05 :max 1.0}
               {:key :min-brightness :label "Min Brightness" :type :float :default 0.0 :min 0.0 :max 1.0}
               {:key :wave-shape :label "Fade Shape" :type :choice :default :exp :choices [:linear :exp :smooth]}
               {:key :direction :label "Direction" :type :choice :default :forward :choices [:forward :reverse]}]
  :touches :rgb
  :point-kernel trace-fade-kernel})
