(ns laser-show.animation.effects.color
  "Color effects for laser frames.
   
   Points are 5-element vectors [x y r g b]. Access via t/X, t/Y, t/R, t/G, t/B.
   Use t/update-point-rgb for color updates."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.common :as common]
            [laser-show.animation.colors :as colors]
            [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)



(defn- hue-shift-xf [time-ms bpm params ctx]
  (let [get-degrees (effects/make-param-resolver :degrees params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (if (t/blanked? pt)
         pt
         (let [degrees (effects/at get-degrees pt idx)
               r (double (pt t/R)) g (double (pt t/G)) b (double (pt t/B))
               s (colors/hsv-saturation r g b)
               v (colors/hsv-value r g b)
               new-h (rem (+ (colors/hsv-hue r g b) degrees) 360.0)]
           (t/update-point-rgb pt
                               (colors/hsv-channel new-h s v 0)
                               (colors/hsv-channel new-h s v 1)
                               (colors/hsv-channel new-h s v 2))))))))

(effects/register-effect!
 {:id :hue-shift
  :name "Hue Shift"
  :category :color
  :timing :static
  :ui-hints {:renderer :hue-shift-strip
             :default-mode :visual}
  :parameters [{:key :degrees
                :label "Degrees"
                :type :float
                :default 0.0
                :min -180.0
                :max 180.0}]
  :apply-transducer hue-shift-xf})



(defn- saturation-xf [time-ms bpm params ctx]
  (let [get-amount (effects/make-param-resolver :amount params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (if (t/blanked? pt)
         pt
         (let [amount (effects/at get-amount pt idx)
               r (double (pt t/R)) g (double (pt t/G)) b (double (pt t/B))
               h (colors/hsv-hue r g b)
               v (colors/hsv-value r g b)
               new-s (common/clamp-normalized (* (colors/hsv-saturation r g b) amount))]
           (t/update-point-rgb pt
                               (colors/hsv-channel h new-s v 0)
                               (colors/hsv-channel h new-s v 1)
                               (colors/hsv-channel h new-s v 2))))))))

(effects/register-effect!
 {:id :saturation
  :name "Saturation"
  :category :color
  :timing :static
  :parameters [{:key :amount
                :label "Amount"
                :type :float
                :default 1.0
                :min 0.0
                :max 2.0}]
  :apply-transducer saturation-xf})



(defn- color-filter-xf [time-ms bpm params ctx]
  (let [get-r-mult (effects/make-param-resolver :r-mult params time-ms bpm ctx)
        get-g-mult (effects/make-param-resolver :g-mult params time-ms bpm ctx)
        get-b-mult (effects/make-param-resolver :b-mult params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (let [r (double (pt t/R)) g (double (pt t/G)) b (double (pt t/B))
             r-mult (effects/at get-r-mult pt idx)
             g-mult (effects/at get-g-mult pt idx)
             b-mult (effects/at get-b-mult pt idx)]
         (t/update-point-rgb pt
                             (common/clamp-normalized (* r r-mult))
                             (common/clamp-normalized (* g g-mult))
                             (common/clamp-normalized (* b b-mult))))))))

(effects/register-effect!
 {:id :color-filter
  :name "Color Filter"
  :category :color
  :timing :static
  :parameters [{:key :r-mult
                :label "Red Multiplier"
                :type :float
                :default 1.0
                :min 0.0
                :max 2.0}
               {:key :g-mult
                :label "Green Multiplier"
                :type :float
                :default 1.0
                :min 0.0
                :max 2.0}
               {:key :b-mult
                :label "Blue Multiplier"
                :type :float
                :default 1.0
                :min 0.0
                :max 2.0}]
  :apply-transducer color-filter-xf})


(defn- set-hue-xf [time-ms bpm params ctx]
  (let [get-hue (effects/make-param-resolver :hue params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (let [r (double (pt t/R)) g (double (pt t/G)) b (double (pt t/B))
             ;; Unused but for its throw: two infinite channels made
             ;; normalized->hsv, and so Set Hue, throw, which skips the effect
             _h (colors/hsv-hue r g b)
             s (colors/hsv-saturation r g b)
             v (colors/hsv-value r g b)]
         ;; Only apply to non-black points with some saturation
         (if (and (pos? v) (not (t/blanked? pt)))
           (let [hue (effects/at get-hue pt idx)]
             (t/update-point-rgb pt
                                 (colors/hsv-channel hue s v 0)
                                 (colors/hsv-channel hue s v 1)
                                 (colors/hsv-channel hue s v 2)))
           pt))))))

(effects/register-effect!
 {:id :set-hue
  :name "Set Hue"
  :category :color
  :timing :static
  :ui-hints {:renderer :hue-slider
             :default-mode :visual}
  :parameters [{:key :hue
                :label "Hue"
                :type :float
                :default 0.0
                :min 0.0
                :max 360.0}]
  :apply-transducer set-hue-xf})

(defn- set-color-xf [time-ms bpm params ctx]
  (let [get-red (effects/make-param-resolver :red params time-ms bpm ctx)
        get-green (effects/make-param-resolver :green params time-ms bpm ctx)
        get-blue (effects/make-param-resolver :blue params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (if (t/blanked? pt)
         pt
         (let [red (effects/at get-red pt idx)
               green (effects/at get-green pt idx)
               blue (effects/at get-blue pt idx)]
           (t/update-point-rgb pt red green blue)))))))

(effects/register-effect!
 {:id :set-color
  :name "Set Color"
  :category :color
  :timing :static
  :ui-hints {:renderer :set-color-picker
             :default-mode :visual}
  :parameters [{:key :red
                :label "Red"
                :type :float
                :default 1.0
                :min 0.0
                :max 1.0}
               {:key :green
                :label "Green"
                :type :float
                :default 1.0
                :min 0.0
                :max 1.0}
               {:key :blue
                :label "Blue"
                :type :float
                :default 1.0
                :min 0.0
                :max 1.0}]
  :apply-transducer set-color-xf})

(defn- oklab-hue-shift-xf [time-ms bpm params ctx]
  (let [get-degrees (effects/make-param-resolver :degrees params time-ms bpm ctx)]
    (effects/map-points
     (fn [^long idx pt]
       (if (t/blanked? pt)
         pt
         (let [degrees (effects/at get-degrees pt idx)
               r (double (pt t/R)) g (double (pt t/G)) b (double (pt t/B))]
           (colors/let-oklab [[L la lb] [r g b]]
             (colors/let-oklch [[C h] [la lb]]
               (colors/let-oklab-of-oklch [[la' lb'] [C (rem (+ h degrees) 360.0)]]
                 (colors/let-rgb-of-oklab [[nr ng nb] [L la' lb']]
                   (t/update-point-rgb pt nr ng nb)))))))))))

(effects/register-effect!
 {:id :oklab-hue-shift
  :name "Oklab Hue Shift"
  :category :color
  :timing :static
  :ui-hints {:renderer :oklab-hue-shift-strip
             :default-mode :visual}
  :parameters [{:key :degrees
                :label "Degrees"
                :type :float
                :default 0.0
                :min -180.0
                :max 180.0}]
  :apply-transducer oklab-hue-shift-xf})
