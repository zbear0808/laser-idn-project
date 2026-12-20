(ns laser-show.animation.effects.color
  "Colour effects: kernels over a point's r g b, which keep a dark point as
   it is (but Color Filter) and clamp the new colour to 0..1."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.colors :as colors]
            [laser-show.animation.types :as t])
  (:import [laser_show.animation.effects PointKernel]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- hue-shift-kernel [time-ms bpm params ctx]
  (let [get-degrees (effects/make-param-resolver :degrees params time-ms bpm ctx)]
    (reify PointKernel
      (run [_ a base idx]
        (let [r (aget a (+ base 2)) g (aget a (+ base 3)) b (aget a (+ base 4))]
          (when-not (effects/blanked-rgb? r g b)
            (let [degrees (effects/at get-degrees (aget a base) (aget a (inc base)) idx)
                  s (colors/hsv-saturation r g b)
                  v (colors/hsv-value r g b)
                  new-h (rem (+ (colors/hsv-hue r g b) degrees) 360.0)]
              (effects/set-rgb! a base
                                (t/clamp-unit (colors/hsv-channel new-h s v 0))
                                (t/clamp-unit (colors/hsv-channel new-h s v 1))
                                (t/clamp-unit (colors/hsv-channel new-h s v 2))))))))))

(effects/register-effect!
 {:id :hue-shift
  :reads-time? false
  :name "Hue Shift"
  :category :color
  :ui-hints {:renderer :hue-shift-strip}
  :parameters [{:key :degrees :label "Degrees" :type :float :default 0.0 :min -180.0 :max 180.0}]
  :touches :rgb
  :point-kernel hue-shift-kernel})

(defn- saturation-kernel [time-ms bpm params ctx]
  (let [get-amount (effects/make-param-resolver :amount params time-ms bpm ctx)]
    (reify PointKernel
      (run [_ a base idx]
        (let [r (aget a (+ base 2)) g (aget a (+ base 3)) b (aget a (+ base 4))]
          (when-not (effects/blanked-rgb? r g b)
            (let [amount (effects/at get-amount (aget a base) (aget a (inc base)) idx)
                  h (colors/hsv-hue r g b)
                  v (colors/hsv-value r g b)
                  new-s (t/clamp-unit (* (colors/hsv-saturation r g b) amount))]
              (effects/set-rgb! a base
                                (t/clamp-unit (colors/hsv-channel h new-s v 0))
                                (t/clamp-unit (colors/hsv-channel h new-s v 1))
                                (t/clamp-unit (colors/hsv-channel h new-s v 2))))))))))

(effects/register-effect!
 {:id :saturation
  :reads-time? false
  :name "Saturation"
  :category :color
  :parameters [{:key :amount :label "Amount" :type :float :default 1.0 :min 0.0 :max 2.0}]
  :touches :rgb
  :point-kernel saturation-kernel})

(defn- color-filter-kernel [time-ms bpm params ctx]
  (let [get-r-mult (effects/make-param-resolver :r-mult params time-ms bpm ctx)
        get-g-mult (effects/make-param-resolver :g-mult params time-ms bpm ctx)
        get-b-mult (effects/make-param-resolver :b-mult params time-ms bpm ctx)]
    (if (and (effects/constant-one? get-r-mult) (effects/constant-one? get-g-mult) (effects/constant-one? get-b-mult))
      effects/clamp-rgb-kernel
      (reify PointKernel
        (run [_ a base idx]
          (let [x (aget a base) y (aget a (inc base))
                r (aget a (+ base 2)) g (aget a (+ base 3)) b (aget a (+ base 4))
                r-mult (effects/at get-r-mult x y idx)
                g-mult (effects/at get-g-mult x y idx)
                b-mult (effects/at get-b-mult x y idx)]
            (effects/set-rgb! a base
                              (t/clamp-unit (* r r-mult))
                              (t/clamp-unit (* g g-mult))
                              (t/clamp-unit (* b b-mult)))))))))

(effects/register-effect!
 {:id :color-filter
  :reads-time? false
  :name "Color Filter"
  :category :color
  :parameters [{:key :r-mult :label "Red Multiplier" :type :float :default 1.0 :min 0.0 :max 2.0}
               {:key :g-mult :label "Green Multiplier" :type :float :default 1.0 :min 0.0 :max 2.0}
               {:key :b-mult :label "Blue Multiplier" :type :float :default 1.0 :min 0.0 :max 2.0}]
  :touches :rgb
  :point-kernel color-filter-kernel})

(defn- set-hue-kernel [time-ms bpm params ctx]
  (let [get-hue (effects/make-param-resolver :hue params time-ms bpm ctx)]
    (reify PointKernel
      (run [_ a base idx]
        (let [r (aget a (+ base 2)) g (aget a (+ base 3)) b (aget a (+ base 4))
              _h (colors/hsv-hue r g b)
              s (colors/hsv-saturation r g b)
              v (colors/hsv-value r g b)]
          (when (and (pos? v) (not (effects/blanked-rgb? r g b)))
            (let [hue (effects/at get-hue (aget a base) (aget a (inc base)) idx)]
              (effects/set-rgb! a base
                                (t/clamp-unit (colors/hsv-channel hue s v 0))
                                (t/clamp-unit (colors/hsv-channel hue s v 1))
                                (t/clamp-unit (colors/hsv-channel hue s v 2))))))))))

(effects/register-effect!
 {:id :set-hue
  :reads-time? false
  :name "Set Hue"
  :category :color
  :ui-hints {:renderer :hue-slider}
  :parameters [{:key :hue :label "Hue" :type :float :default 0.0 :min 0.0 :max 360.0}]
  :touches :rgb
  :point-kernel set-hue-kernel})

(defn- set-color-kernel [time-ms bpm params ctx]
  (let [get-red (effects/make-param-resolver :red params time-ms bpm ctx)
        get-green (effects/make-param-resolver :green params time-ms bpm ctx)
        get-blue (effects/make-param-resolver :blue params time-ms bpm ctx)]
    (reify PointKernel
      (run [_ a base idx]
        (when-not (effects/blanked-rgb? (aget a (+ base 2)) (aget a (+ base 3)) (aget a (+ base 4)))
          (let [x (aget a base) y (aget a (inc base))
                red (effects/at get-red x y idx)
                green (effects/at get-green x y idx)
                blue (effects/at get-blue x y idx)]
            (effects/set-rgb! a base (t/clamp-unit red) (t/clamp-unit green) (t/clamp-unit blue))))))))

(effects/register-effect!
 {:id :set-color
  :reads-time? false
  :name "Set Color"
  :category :color
  :ui-hints {:renderer :set-color-picker}
  :parameters [{:key :red :label "Red" :type :float :default 1.0 :min 0.0 :max 1.0}
               {:key :green :label "Green" :type :float :default 1.0 :min 0.0 :max 1.0}
               {:key :blue :label "Blue" :type :float :default 1.0 :min 0.0 :max 1.0}]
  :touches :rgb
  :point-kernel set-color-kernel})

(defn- oklab-hue-shift-kernel [time-ms bpm params ctx]
  (let [get-degrees (effects/make-param-resolver :degrees params time-ms bpm ctx)]
    (reify PointKernel
      (run [_ a base idx]
        (let [r (aget a (+ base 2)) g (aget a (+ base 3)) b (aget a (+ base 4))]
          (when-not (effects/blanked-rgb? r g b)
            (let [degrees (effects/at get-degrees (aget a base) (aget a (inc base)) idx)]
              (colors/let-oklab [[L la lb] [r g b]]
                (colors/let-oklch [[C h] [la lb]]
                  (colors/let-oklab-of-oklch [[la' lb'] [C (rem (+ h degrees) 360.0)]]
                    (colors/let-rgb-of-oklab [[nr ng nb] [L la' lb']]
                      (effects/set-rgb! a base (t/clamp-unit nr) (t/clamp-unit ng) (t/clamp-unit nb)))))))))))))

(effects/register-effect!
 {:id :oklab-hue-shift
  :reads-time? false
  :name "Oklab Hue Shift"
  :category :color
  :ui-hints {:renderer :oklab-hue-shift-strip}
  :parameters [{:key :degrees :label "Degrees" :type :float :default 0.0 :min -180.0 :max 180.0}]
  :touches :rgb
  :point-kernel oklab-hue-shift-kernel})
