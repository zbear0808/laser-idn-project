(ns laser-show.animation.effects.intensity
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.animation.time :as time]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- intensity-kernel [params ctx]
  (let [amount (effects/make-param-resolver :amount params ctx)]
    (if (effects/constant-one? amount)
      kr/clamp-rgb-kernel
      (effects/kernel [a base idx] {:at [amount]}
        (k/scale-rgb! a base amount)))))

(effects/register-effect!
 {:id :intensity
  :reads-time? false
  :name "Intensity"
  :category :intensity
  :parameters [{:key :amount :label "Amount" :type :float :default 1.0 :min 0.0 :max 3.0}]
  :touches :rgb
  :point-kernel intensity-kernel})

(def ^:private blackout
  (effects/kernel [a base _] {}
    (k/zero-rgb! a base)))

(defn- blackout-kernel [params ctx]
  (when (:enabled (effects/resolve-params-global params ctx))
    blackout))

(effects/register-effect!
 {:id :blackout
  :reads-time? false
  :name "Blackout"
  :category :intensity
  :parameters [{:key :enabled :label "Enabled" :type :boolean :default false}]
  :touches :rgb-write
  :point-kernel blackout-kernel})

(defn- threshold-kernel [params ctx]
  (let [threshold (effects/make-param-resolver :threshold params ctx)]
    (effects/kernel [a base idx] {:rgb [r g b] :at [threshold]}
      (when (< (Math/max (Math/max r g) b) threshold)
        (k/zero-rgb! a base)))))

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
  [params ctx]
  (let [timing-ctx (:timing-ctx ctx)
        time-unit (get params :time-unit :beats)
        wave-shape (get params :wave-shape :exp)
        direction (get params :direction :forward)
        point-count (long (:point-count ctx))
        time-value (if timing-ctx
                     (if (= time-unit :seconds)
                       (time/get-seconds-from-context timing-ctx)
                       (time/get-beats-from-context timing-ctx))
                     0.0)
        period (effects/make-param-resolver :period params ctx)
        tail-length (effects/make-param-resolver :tail-length params ctx)
        min-brightness (effects/make-param-resolver :min-brightness params ctx)]
    (effects/kernel [a base idx] {:at [period tail-length min-brightness]}
      (let [cycle-length (+ 1.0 tail-length)
            head-pos (u/mod-double (/ (* time-value cycle-length) (max 0.001 period)) cycle-length)
            pos (/ (double idx) (max 1.0 (dec (double point-count))))
            effective-pos (double (if (= direction :reverse) (- 1.0 pos) pos))
            distance (- head-pos effective-pos)
            intensity (if (and (>= distance 0.0) (<= distance tail-length))
                        (let [t (if (pos? tail-length) (/ distance tail-length) 0.0)]
                          (+ min-brightness (* (- 1.0 min-brightness) (calculate-fade wave-shape t))))
                        min-brightness)]
        (k/scale-rgb! a base intensity)))))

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
