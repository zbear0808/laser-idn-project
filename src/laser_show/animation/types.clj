(ns laser-show.animation.types
  "Core types for laser animation system.
   Defines LaserPoint (5-element vector) and LaserFrame (vector of points).
   
   Internal Data Format
   ====================
   
   LaserPoint is a 5-element vector [x y r g b] using NORMALIZED VALUES:
   - Coordinates (x, y): -1.0 to 1.0 (normalized); a geometric transform
     may temporarily exceed that range inside an effect chain
   - Colors (r, g, b): 0.0 to 1.0 (normalized)
   
   LaserFrame is simply a vector of points - no wrapper needed!
   
   This allows effects and calculations to work with full floating-point
   precision. Conversion to hardware-specific formats (8-bit or 16-bit)
   happens at the output driver (IDN's is idn/driver.clj).
   
   IDN-Stream Specification Compliance (Revision 002, July 2025)
   =============================================================
   
   For an IDN projector, LaserPoint values are converted to IDN-Stream format:
   
   | LaserPoint Index | IDN-Stream Range    | Configurable |
   |------------------|---------------------|--------------|
   | X (0)            | 8-bit or 16-bit     | Yes          |
   | Y (1)            | 8-bit or 16-bit     | Yes          |
   | R (2)            | 8-bit or 16-bit     | Yes          |
   | G (3)            | 8-bit or 16-bit     | Yes          |
   | B (4)            | 8-bit or 16-bit     | Yes          |
   
   Coordinate System (Section 3.4.7):
   - X: Positive = right, Negative = left (front projection)
   - Y: Positive = up, Negative = down
   - Origin (0,0) is at center of projection area
   
   Blanking (Section 3.4.11):
   - Blanking is indicated by r=g=b=0.0 (all color intensities zero)
   - There is no separate 'intensity' or 'blanking' field
   - Use `blanked-point` to create invisible points for beam repositioning
   
   Color Wavelengths (Section 3.4.10):
   - Red: 638nm (TAG_COLOR_RED = 0x527E)
   - Green: 532nm (TAG_COLOR_GREEN = 0x5214)
   - Blue: 460nm (TAG_COLOR_BLUE = 0x51CC)
   
   LaserFrame -> IDN-Stream Frame Samples Chunk (Section 6.2)
   ----------------------------------------------------------
   LaserFrame (vector of points) maps to IDN-Stream frame samples data chunk.
   
   Frame Structure Notes:
   - First point is the start position (should be blanked for repositioning)
   - Last point is the end position
   - Consumer handles movement between frames
   - Empty frame (no points) voids the frame buffer")

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const X 0)
(def ^:const Y 1)
(def ^:const R 2)
(def ^:const G 3)
(def ^:const B 4)

(defn clamp-coord
  "v in -1..1 as u/clamp has a double there: -1.0 below, 1.0 above, else
   v itself (NaN and -0.0 too). Public because make-point's inline
   expansion calls it."
  ^double [^double v]
  (if (< v -1.0) -1.0 (if (> v 1.0) 1.0 v)))

(defn clamp-unit
  "v in 0-1 as u/clamp has a double there: 0.0 below, 1.0 above, else v
   itself (NaN and -0.0 too), without boxing it on the way. Nested ifs, not
   cond: cond's last clause is (if :else v nil), an Object, which boxes v
   in a ^double fn. Math/clamp differs only on -0.0, which it makes 0.0."
  ^double [^double v]
  (if (< v 0.0) 0.0 (if (> v 1.0) 1.0 v)))

(def ^:private zero (Double/valueOf 0.0))
(def ^:private one (Double/valueOf 1.0))

(defn unit-box
  "v in 0-1 (clamp-unit) as a Double: a dark or a full channel, exactly 0.0 or
   1.0, as one shared Double each (-0.0 and NaN as they are), any other
   value boxed. A point's colour channels are compared by value only, so
   which Double holds 0.0 doesn't matter. Public because make-point's
   inline expansion calls it."
  [^double v]
  (let [c (clamp-unit v)]
    (if (== c 1.0) one (if (== (Double/doubleToRawLongBits c) 0) zero c))))

(defn make-point
  "Create a LaserPoint vector with normalized coordinates and colors.
   
   All values must be normalized:
   - x, y: range [-1.0, 1.0], clamped if outside
   - r, g, b: range [0.0, 1.0], clamped if outside
   
   Per IDN-Stream spec, blanking is indicated by r=g=b=0.0.

   A call is expanded inline, so a generator's primitive doubles are
   clamped as they are and boxed once, into the point. with-redefs never
   reaches an expanded call, and a REPL defn reaches only calls compiled
   after it. Each argument is clamped as it is evaluated, so of two bad
   arguments the first one's exception wins."
  {:inline (fn
             ([x y] `(make-point ~x ~y 1.0 1.0 1.0))
             ([x y r g b]
              `[(clamp-coord ~x) (clamp-coord ~y) (unit-box ~r) (unit-box ~g) (unit-box ~b)]))
   :inline-arities #{2 5}}
  ([x y]
   (make-point x y 1.0 1.0 1.0))
  ([x y r g b]
   [(clamp-coord x) (clamp-coord y) (unit-box r) (unit-box g) (unit-box b)]))

(defn blanked-point
  "Create a blanked (invisible) point for beam repositioning.
   Per IDN-Stream spec Section 3.4.11, blanking is done by setting all color intensities to 0."
  [^double x ^double y]
  [(clamp-coord x) (clamp-coord y) 0.0 0.0 0.0])

(defn blanked?
  "Check if a point is blanked (invisible).
   A point is blanked when all color channels are zero (or very close to zero).
   A NaN channel counts as dark."
  [point]
  (let [epsilon 1e-6]
    (not (or (>= (double (point R)) epsilon)
             (>= (double (point G)) epsilon)
             (>= (double (point B)) epsilon)))))

(defn channel
  "Value i of point p (X…B) as a double, read as a drawing reads a point
   that may be bad: NaN where p has no number (nil, text, a short point)."
  ^double [p ^long i]
  (let [v (nth p i nil)]
    (if (number? v) (double v) Double/NaN)))

(defn drawn?
  "Whether the preview and services.rasterizer draw point p: its x, y and
   colour are finite numbers (channel), and a channel is at least 1e-6.
   A segment is drawn only between two drawn points. A point past -1..1
   is drawn, clipped at the canvas's edge; a colour past 0..1 is clamped
   when drawn. Stricter than (not (blanked? p)), which takes a NaN channel
   for dark beside a lit one."
  [p]
  (let [r (channel p R) g (channel p G) b (channel p B)]
    (and (Double/isFinite (channel p X)) (Double/isFinite (channel p Y))
         (Double/isFinite r) (Double/isFinite g) (Double/isFinite b)
         (or (>= r 1e-6) (>= g 1e-6) (>= b 1e-6)))))

(defn update-point-xy
  "Replace XY without losing the point's colour. Finite coordinates are
   clamped by default. An unchecked transform leaves them for later stages;
   non-finite coordinates must stay invalid so the output sanitiser drops them.
   The coordinates are primitive doubles, so an effect's call boxes nothing
   but the point's two new numbers."
  ([pt ^double new-x ^double new-y] (update-point-xy pt new-x new-y true))
  ([pt ^double new-x ^double new-y clamp?]
   [(if (and clamp? (Double/isFinite new-x)) (Math/clamp new-x -1.0 1.0) new-x)
    (if (and clamp? (Double/isFinite new-y)) (Math/clamp new-y -1.0 1.0) new-y)
    (pt R) (pt G) (pt B)]))

(defn clamp-point-xy
  "Final XY bounds for an effect chain with deferred transforms. Keep
   in-range points as-is, including blank travel, and leave NaN/Inf invalid."
  [pt]
  (let [x (double (pt X)) y (double (pt Y))]
    (if (and (<= -1.0 x 1.0) (<= -1.0 y 1.0)) pt (update-point-xy pt x y))))

(defn update-point-rgb
 "Update r, g, b of a point, preserving position.
  Clamps colors to [0.0, 1.0]. The colours are primitive doubles, so an
  effect's call boxes nothing but the point's new numbers, and not a dark
  or full channel (unit-box)."
 [pt ^double new-r ^double new-g ^double new-b]
 [(pt X) (pt Y) (unit-box new-r) (unit-box new-g) (unit-box new-b)])

(defn make-frame
  "Create a LaserFrame (vector of points) from a sequence of points."
  [points]
  (vec points))

(defn empty-frame
  []
  [])

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
