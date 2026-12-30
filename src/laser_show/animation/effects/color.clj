(ns laser-show.animation.effects.color
  "Colour effects: kernels over a point's r g b, which keep a dark point as
   it is (but Color Filter) and clamp the new colour to 0..1. A point with
   no finite colour, or no finite hue for its place, goes NaN: the sanitizer
   drops it, and no later effect lights it."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.animation.colors :as colors]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- drop-colour!
  [^doubles a ^long base]
  (k/set-rgb! a base Double/NaN Double/NaN Double/NaN))

(defn- finite-colour?
  [^double r ^double g ^double b]
  (and (Double/isFinite r) (Double/isFinite g) (Double/isFinite b)))

(defn- hue-or-point?
  [^double h ^doubles a ^long base]
  (or (Double/isFinite h) (frame/finite-at? a base)))

(defn- hue-shift-kernel [params ctx]
  (let [degrees (effects/make-param-resolver :degrees params ctx)]
    (effects/kernel [a base idx] {:rgb [r g b] :at [degrees] :lit-only? true}
      (if (and (finite-colour? r g b) (hue-or-point? degrees a base))
        (k/set-hsv! a base
                    (rem (+ (colors/hsv-hue r g b) degrees) 360.0)
                    (colors/hsv-saturation r g b)
                    (colors/hsv-value r g b))
        (drop-colour! a base)))))

(effects/register-effect!
 {:id :hue-shift
  :reads-time? false
  :name "Hue Shift"
  :category :color
  :ui-hints {:renderer :hue-shift-strip}
  :parameters [{:key :degrees :label "Degrees" :tint :hue :type :float :default 0.0 :min -180.0 :max 180.0}]
  :touches :rgb
  :point-kernel hue-shift-kernel})

(defn- saturation-kernel [params ctx]
  (let [amount (effects/make-param-resolver :amount params ctx)]
    (effects/kernel [a base idx] {:rgb [r g b] :at [amount] :lit-only? true}
      (if (finite-colour? r g b)
        (k/set-hsv! a base
                    (colors/hsv-hue r g b)
                    (t/clamp-unit (* (colors/hsv-saturation r g b) amount))
                    (colors/hsv-value r g b))
        (drop-colour! a base)))))

(effects/register-effect!
 {:id :saturation
  :reads-time? false
  :name "Saturation"
  :category :color
  :parameters [{:key :amount :label "Amount" :tint :saturation :type :float :default 1.0 :min 0.0 :max 2.0}]
  :touches :rgb
  :point-kernel saturation-kernel})

(defn- color-filter-kernel [params ctx]
  (let [r-mult (effects/make-param-resolver :r-mult params ctx)
        g-mult (effects/make-param-resolver :g-mult params ctx)
        b-mult (effects/make-param-resolver :b-mult params ctx)]
    (if (and (effects/constant-one? r-mult) (effects/constant-one? g-mult) (effects/constant-one? b-mult))
      kr/clamp-rgb-kernel
      (effects/kernel [a base idx] {:rgb [r g b] :at [r-mult g-mult b-mult]}
        (k/set-rgb! a base (* r r-mult) (* g g-mult) (* b b-mult))))))

(effects/register-effect!
 {:id :color-filter
  :reads-time? false
  :name "Color Filter"
  :category :color
  :parameters [{:key :r-mult :label "Red Multiplier" :tint :red :type :float :default 1.0 :min 0.0 :max 2.0}
               {:key :g-mult :label "Green Multiplier" :tint :green :type :float :default 1.0 :min 0.0 :max 2.0}
               {:key :b-mult :label "Blue Multiplier" :tint :blue :type :float :default 1.0 :min 0.0 :max 2.0}]
  :touches :rgb
  :point-kernel color-filter-kernel})

(defn- set-hue-kernel [params ctx]
  (let [hue (effects/make-param-resolver :hue params ctx)]
    (effects/kernel [a base idx] {:rgb [r g b] :at [hue] :lit-only? true}
      (if (and (finite-colour? r g b) (hue-or-point? hue a base))
        (k/set-hsv! a base hue (colors/hsv-saturation r g b) (colors/hsv-value r g b))
        (drop-colour! a base)))))

(effects/register-effect!
 {:id :set-hue
  :reads-time? false
  :name "Set Hue"
  :category :color
  :ui-hints {:renderer :hue-slider}
  :parameters [{:key :hue :label "Hue" :tint :hue :type :float :default 0.0 :min 0.0 :max 360.0}]
  :touches :rgb
  :point-kernel set-hue-kernel})

(defn- set-color-kernel [params ctx]
  (let [red (effects/make-param-resolver :red params ctx)
        green (effects/make-param-resolver :green params ctx)
        blue (effects/make-param-resolver :blue params ctx)]
    (effects/kernel [a base idx] {:at [red green blue] :lit-only? true}
      (k/set-rgb! a base red green blue))))

(effects/register-effect!
 {:id :set-color
  :reads-time? false
  :name "Set Color"
  :category :color
  :ui-hints {:renderer :set-color-picker}
  :parameters [{:key :red :label "Red" :tint :red :type :float :default 1.0 :min 0.0 :max 1.0}
               {:key :green :label "Green" :tint :green :type :float :default 1.0 :min 0.0 :max 1.0}
               {:key :blue :label "Blue" :tint :blue :type :float :default 1.0 :min 0.0 :max 1.0}]
  :touches :rgb-write
  :point-kernel set-color-kernel})

(defn- oklab-hue-shift-kernel [params ctx]
  (let [degrees (effects/make-param-resolver :degrees params ctx)]
    (effects/kernel [a base idx] {:rgb [r g b] :at [degrees] :lit-only? true}
      (colors/let-oklab [[L la lb] [r g b]]
        (colors/let-oklch [[C h] [la lb]]
          (if (and (finite-colour? r g b) (Double/isFinite h) (hue-or-point? degrees a base))
            (colors/let-oklab-of-oklch [[la' lb'] [C (rem (+ h degrees) 360.0)]]
              (colors/let-rgb-of-oklab [[nr ng nb] [L la' lb']]
                (k/set-rgb! a base nr ng nb)))
            (drop-colour! a base)))))))

(effects/register-effect!
 {:id :oklab-hue-shift
  :reads-time? false
  :name "Oklab Hue Shift"
  :category :color
  :ui-hints {:renderer :oklab-hue-shift-strip}
  :parameters [{:key :degrees :label "Degrees" :tint :hue :type :float :default 0.0 :min -180.0 :max 180.0}]
  :touches :rgb
  :point-kernel oklab-hue-shift-kernel})
