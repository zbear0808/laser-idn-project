(ns laser-show.animation.colors
  "Color utilities and point color manipulation functions.
   
   This module uses NORMALIZED COLOR VALUES (0.0 to 1.0) internally.
   All color operations work with normalized floats for maximum precision.
   
   Provides:
   - Normalized color constants (0.0-1.0 per channel)
   - Conversion functions between normalized, 8-bit, and 16-bit formats (for IDN output)
   - HSV color space conversions (using normalized values)
   - Color manipulation functions for laser points
   - Rainbow and gradient generators

   An effect reads a point's colour with nothing boxed through the
   per-channel HSV fns (hsv-channel, hsv-hue, hsv-saturation, hsv-value)
   and the Oklab binding macros (let-oklab, let-oklch, let-oklab-of-oklch,
   let-rgb-of-oklab); the vector fns are built on them, so both give the
   same bits."
  (:require [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)



(def ^:const max-8bit 255)
(def ^:const max-16bit 65535)

(defn normalized->8bit
  "Convert normalized [r g b] (0.0-1.0) to 8-bit [r g b] (0-255)."
  [[r g b]]
  [(int (* (double r) max-8bit))
   (int (* (double g) max-8bit))
   (int (* (double b) max-8bit))])

(defn color-8bit->normalized
  "Convert 8-bit [r g b] (0-255) to normalized [r g b] (0.0-1.0)."
  [[r g b]]
  [(/ (double r) max-8bit)
   (/ (double g) max-8bit)
   (/ (double b) max-8bit)])


;; Normalized <-> 16-bit conversions

(defn normalized->16bit
  "Convert normalized [r g b] (0.0-1.0) to 16-bit [r g b] (0-65535)."
  [[r g b]]
  [(int (* (double r) max-16bit))
   (int (* (double g) max-16bit))
   (int (* (double b) max-16bit))])

(defn color-16bit->normalized
  "Convert 16-bit [r g b] (0-65535) to normalized [r g b] (0.0-1.0)."
  [[r g b]]
  [(/ (double r) max-16bit)
   (/ (double g) max-16bit)
   (/ (double b) max-16bit)])


;;; HSV Color Conversion (Normalized Output)



(defn- pick
  "a, b or c, as k is 0, 1 or 2."
  ^double [^long k ^double a ^double b ^double c]
  (if (== k 0) a (if (== k 1) b c)))

(defn hsv-channel
  "Channel k (0 red, 1 green, 2 blue) of HSV h s v in normalized RGB:
   hsv->normalized's, with no vector and nothing boxed. A hue that isn't
   finite throws, as clojure.core/mod does."
  ^double [^double h ^double s ^double v ^long k]
  (let [h' (u/mod-double h 360.0)
        c (* v s)
        x (* c (- 1.0 (Math/abs (- (u/mod-double (/ h' 60.0) 2.0) 1.0))))
        m (- v c)
        base (if (< h' 60.0) (pick k c x 0.0)
                 (if (< h' 120.0) (pick k x c 0.0)
                     (if (< h' 180.0) (pick k 0.0 c x)
                         (if (< h' 240.0) (pick k 0.0 x c)
                             (if (< h' 300.0) (pick k x 0.0 c)
                                 (pick k c 0.0 x))))))]
    (+ base m)))

(defn hsv-hue
  "The hue, in degrees [0, 360], of normalized RGB r g b: normalized->hsv's
   h, with no vector and nothing boxed."
  ^double [^double r ^double g ^double b]
  (let [cmax (max r g b)
        delta (- cmax (min r g b))
        h (if (zero? delta)
            0.0
            (if (= cmax r)
              (* 60.0 (u/mod-double (/ (- g b) delta) 6.0))
              (if (= cmax g)
                (* 60.0 (+ (/ (- b r) delta) 2.0))
                (* 60.0 (+ (/ (- r g) delta) 4.0)))))]
    (if (neg? h) (+ h 360.0) h)))

(defn hsv-saturation
  "normalized->hsv's s of r g b."
  ^double [^double r ^double g ^double b]
  (let [cmax (max r g b)]
    (if (zero? cmax) 0.0 (/ (- cmax (min r g b)) cmax))))

(defn hsv-value
  "normalized->hsv's v of r g b: the largest channel."
  ^double [^double r ^double g ^double b]
  (max r g b))

(defn hsv->normalized
  "Convert HSV to normalized RGB (0.0-1.0).
   h: hue in degrees [0, 360]
   s: saturation [0, 1]
   v: value/brightness [0, 1]
   Returns: [r g b] with values in [0.0, 1.0]"
  [h s v]
  (let [h (double h) s (double s) v (double v)]
    [(hsv-channel h s v 0) (hsv-channel h s v 1) (hsv-channel h s v 2)]))

(defn normalized->hsv
  "Convert normalized RGB to HSV.
   r, g, b: color values in [0.0, 1.0]
   Returns: [h s v] with h in [0, 360], s and v in [0, 1]"
  [r g b]
  (let [r (double r) g (double g) b (double b)]
    [(hsv-hue r g b) (hsv-saturation r g b) (hsv-value r g b)]))




;;; Rainbow Color Generation (Normalized)



(defn rainbow-normalized
  "Get a rainbow color based on position (0.0 to 1.0).
   Returns normalized [r g b] vector (0.0-1.0)."
  [position]
  (hsv->normalized (* (double position) 360.0) 1.0 1.0))


;;; Color Interpolation (Normalized)



(defn lerp-color-normalized
  "Linear interpolation between two normalized colors.
   t should be in [0, 1]."
  [[r1 g1 b1] [r2 g2 b2] t]
  (let [r1' (double r1) g1' (double g1) b1' (double b1)
        r2' (double r2) g2' (double g2) b2' (double b2)
        t' (double t)]
    [(+ r1' (* (- r2' r1') t'))
     (+ g1' (* (- g2' g1') t'))
     (+ b1' (* (- b2' b1') t'))]))



;;; Oklab Color Space Conversions
;;; Perceptually uniform color space by Björn Ottosson



(defn srgb->linear
  "Convert sRGB component to linear RGB."
  ^double [^double c]
  (if (<= c 0.04045)
    (/ c 12.92)
    (Math/pow (/ (+ c 0.055) 1.055) 2.4)))

(defn linear->srgb
  "Convert linear RGB component to sRGB."
  ^double [^double c]
  (if (<= c 0.0031308)
    (* c 12.92)
    (- (* 1.055 (Math/pow c (/ 1.0 2.4))) 0.055)))

(defmacro let-oklab
  "(let-oklab [[L a b] [r g b]] body): body with L, a and b bound to
   normalized sRGB r g b's Oklab coordinates, as doubles; nothing boxed.
   rgb->oklab is built on it."
  [[[L a b] [red green blue]] & body]
  (let [[r' g' b' l m s l_ m_ s_] (repeatedly gensym)]
    `(let [~r' (srgb->linear ~red)
           ~g' (srgb->linear ~green)
           ~b' (srgb->linear ~blue)
           ~l (+ (* 0.4122214708 ~r') (* 0.5363325363 ~g') (* 0.0514459929 ~b'))
           ~m (+ (* 0.2119034982 ~r') (* 0.6806995451 ~g') (* 0.1073969566 ~b'))
           ~s (+ (* 0.0883024619 ~r') (* 0.2817188376 ~g') (* 0.6299787005 ~b'))
           ~l_ (Math/cbrt ~l)
           ~m_ (Math/cbrt ~m)
           ~s_ (Math/cbrt ~s)
           ~L (+ (* 0.2104542553 ~l_) (* 0.7936177850 ~m_) (* -0.0040720468 ~s_))
           ~a (+ (* 1.9779984951 ~l_) (* -2.4285922050 ~m_) (* 0.4505937099 ~s_))
           ~b (+ (* 0.0259040371 ~l_) (* 0.7827717662 ~m_) (* -0.8086757660 ~s_))]
       ~@body)))

(defmacro let-rgb-of-oklab
  "(let-rgb-of-oklab [[r g b] [L a b]] body): body with r, g and b bound to
   Oklab L a b's normalized sRGB, as doubles; nothing boxed. oklab->rgb is
   built on it."
  [[[r g b] [lightness ok-a ok-b]] & body]
  (let [[L' a' b' l_ m_ s_ l m s r' g' b''] (repeatedly gensym)]
    `(let [~L' (double ~lightness)
           ~a' (double ~ok-a)
           ~b' (double ~ok-b)
           ~l_ (+ ~L' (* 0.3963377774 ~a') (* 0.2158037573 ~b'))
           ~m_ (- ~L' (* 0.1055613458 ~a') (* 0.0638541728 ~b'))
           ~s_ (- ~L' (* 0.0894841775 ~a') (* 1.2914855480 ~b'))
           ~l (* ~l_ ~l_ ~l_)
           ~m (* ~m_ ~m_ ~m_)
           ~s (* ~s_ ~s_ ~s_)
           ~r' (+ (* 4.0767416621 ~l) (* -3.3077115913 ~m) (* 0.2309699292 ~s))
           ~g' (+ (* -1.2684380046 ~l) (* 2.6097574011 ~m) (* -0.3413193965 ~s))
           ~b'' (+ (* -0.0041960863 ~l) (* -0.7034186147 ~m) (* 1.7076147010 ~s))
           ~r (linear->srgb ~r')
           ~g (linear->srgb ~g')
           ~b (linear->srgb ~b'')]
       ~@body)))

(defmacro let-oklch
  "(let-oklch [[C h] [a b]] body): body with C and h bound to Oklab a b's
   chroma and hue in degrees [0, 360], as doubles. oklab->oklch is built on
   it."
  [[[C h] [a b]] & body]
  (let [[a' b' h'] (repeatedly gensym)]
    `(let [~a' (double ~a)
           ~b' (double ~b)
           ~C (Math/sqrt (+ (* ~a' ~a') (* ~b' ~b')))
           ~h' (Math/toDegrees (Math/atan2 ~b' ~a'))
           ~h (if (neg? ~h') (+ ~h' 360.0) ~h')]
       ~@body)))

(defmacro let-oklab-of-oklch
  "(let-oklab-of-oklch [[a b] [C h]] body): body with a and b bound to
   Oklch C h's Oklab coordinates (h in degrees), as doubles. oklch->oklab
   is built on it."
  [[[a b] [C h]] & body]
  (let [[C' h-rad] (repeatedly gensym)]
    `(let [~C' (double ~C)
           ~h-rad (Math/toRadians (double ~h))
           ~a (* ~C' (Math/cos ~h-rad))
           ~b (* ~C' (Math/sin ~h-rad))]
       ~@body)))

(defn rgb->oklab
  "Convert normalized RGB to Oklab.
   r, g, b: normalized sRGB values in [0.0, 1.0]
   Returns: [L a b]"
  [r g b]
  (let-oklab [[L a b'] [r g b]] [L a b']))

(defn oklab->rgb
  "Convert Oklab to normalized RGB.
   L, a, b: Oklab coordinates
   Returns: [r g b] normalized sRGB values in [0.0, 1.0]"
  [L a b]
  (let-rgb-of-oklab [[r g b'] [L a b]] [r g b']))

(defn oklab->oklch
  "Convert Oklab to Oklch (Lightness, Chroma, Hue).
   L, a, b: Oklab coordinates
   Returns: [L C h] where h is in degrees [0, 360]"
  [L a b]
  (let-oklch [[C h] [a b]] [L C h]))

(defn oklch->oklab
  "Convert Oklch to Oklab.
   L, C: Lightness and Chroma
   h: Hue in degrees [0, 360]
   Returns: [L a b]"
  [L C h]
  (let-oklab-of-oklch [[a b] [C h]] [L a b]))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
