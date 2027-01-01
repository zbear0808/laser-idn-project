(ns laser-show.animation.test-pattern
  "The test pattern a projector shows while calibrated or identified. Pure.
   A content layer (5×5 grid and circle, or a cols×rows warp grid) goes
   through calibration and hold-to-ceiling; a safety layer is drawn after."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp])
  (:import [java.util Arrays]
           [laser_show.animation.frame Builder]))

(set! *warn-on-reflection* true)

(def ^:const identify-ms
  "How long Identify flashes the test pattern."
  3000)

(def ^:private ^:const flash-ms
  250)

(def ^:const min-brightness
  "The dimmest the test pattern can be set to."
  0.05)

(def ^:const max-brightness
  "The brightest the test pattern can be set to, and the brightest its grid
   is after calibration (hold-to-ceiling): half power."
  0.5)

(defn clamp-brightness
  "brightness, a number, held to min-brightness-max-brightness. The handler
   that sets it and the engines that draw the pattern both clamp, so a
   brightness written around the handler can't make the pattern brighter."
  [brightness]
  (max min-brightness (min max-brightness (double brightness))))

(defn- line!
  [^Builder b ax ay bx by n c]
  (let [ax (double ax) ay (double ay) bx (double bx) by (double by) n (long n) c (double c)]
    (.add b ax ay 0.0 0.0 0.0)
    (dotimes [i (inc n)]
      (let [f (/ (double i) n)]
        (.add b (+ ax (* f (- bx ax))) (+ ay (* f (- by ay))) c c c)))))

(def ^:private ^:const line-segments 32)

(defn content-layer
  "A 5 × 5 grid of lines across -0.9..0.9 and a small circle in the middle,
   white at brightness: about 400 points, a Frame."
  [brightness]
  (let [c (double brightness)
        ticks [-0.9 -0.45 0.0 0.45 0.9]
        r 0.1
        n 48
        b (frame/builder 420)]
    (doseq [x ticks] (line! b x -0.9 x 0.9 line-segments c))
    (doseq [y ticks] (line! b -0.9 y 0.9 y line-segments c))
    (.add b r 0.0 0.0 0.0 0.0)
    (dotimes [i (inc n)]
      (let [a (* 2.0 Math/PI (/ (double i) n))]
        (.add b (* r (Math/cos a)) (* r (Math/sin a)) c c c)))
    (.build b)))

(defn warp-grid-layer
  "A grid of cols vertical and rows horizontal lines evenly across -1.0..1.0,
   matching a Grid Warp identity mesh, white at brightness, a Frame."
  [brightness grid]
  (let [pair (when (and (sequential? grid) (= 2 (bounded-count 3 grid))) grid)
        [cols rows] pair
        _ (when-not (and pair (warp/mesh-size? cols) (warp/mesh-size? rows))
            (throw (ex-info "Invalid warp grid size" {:grid grid})))
        cols (long cols)
        rows (long rows)
        c (double brightness)
        b (frame/builder (* (+ cols rows) (+ line-segments 2)))]
    (dotimes [i cols]
      (let [x (warp/mesh-coord i cols)]
        (line! b x -1.0 x 1.0 line-segments c)))
    (dotimes [j rows]
      (let [y (warp/mesh-coord j rows)]
        (line! b -1.0 y 1.0 y line-segments c)))
    (.build b)))

(defn- above-ceiling-at?
  [^doubles a ^long i]
  (let [v (aget a i)]
    (and (>= (rem i 5) t/R) (> v max-brightness) (Double/isFinite v))))

(defn- first-above
  ^long [^doubles a ^long len]
  (loop [i 0]
    (cond
      (>= i len) -1
      (above-ceiling-at? a i) i
      :else (recur (inc i)))))

(defn hold-to-ceiling
  "The calibrated content layer f with each finite colour channel above
   max-brightness lowered to it, f itself with none. A channel that isn't
   finite stays: the sanitizer drops its point, which 0.5 would light."
  [f]
  (let [n (frame/n f)
        len (* 5 n)
        a (frame/array f)
        from (first-above a len)]
    (if (neg? from)
      f
      (let [held (Arrays/copyOf a (int len))]
        (loop [i from]
          (when (< i len)
            (when (above-ceiling-at? a i) (aset held i max-brightness))
            (recur (inc i))))
        (frame/of-doubles held n)))))

(defn- outline!
  [^Builder b [x0 y0 x1 y1] steps c dashes?]
  (let [steps (long steps)
        c (double c)
        corners [[x0 y0] [x1 y0] [x1 y1] [x0 y1] [x0 y0]]]
    (.add b (double x0) (double y0) 0.0 0.0 0.0)
    (doseq [[[ax ay] [bx by]] (partition 2 1 corners)
            i (range 1 (inc steps))]
      (let [ax (double ax) ay (double ay) bx (double bx) by (double by)
            f (/ (double i) steps)
            v (if (and dashes? (odd? (quot (dec (long i)) 2))) 0.0 c)]
        (.add b (+ ax (* f (- bx ax))) (+ ay (* f (- by ay))) v v v)))))

(defn safety-layer
  "The zone's limit outlined, and each blocked area outlined in dashes 0.01
   outside it (so the stage doesn't blank it), white at brightness, about
   150 points per rectangle, a Frame."
  [s brightness]
  (let [{:keys [limit blocked]} (safety/normalize s)
        c (double brightness)
        grow (fn [[x0 y0 x1 y1]] [(- x0 0.01) (- y0 0.01) (+ x1 0.01) (+ y1 0.01)])
        b (frame/builder (* 145 (inc (count blocked))))]
    (outline! b limit 36 c false)
    (doseq [r blocked] (outline! b (grow r) 36 c true))
    (.build b)))

(defn identify-on?
  "Is Identify's flash lit at now-ms, for a flash that ends at until-ms? Lit
   for 250 ms, dark for 250 ms, from until-ms minus identify-ms to until-ms."
  [now-ms until-ms]
  (boolean
   (when until-ms
     (let [elapsed (- (long now-ms) (- (long until-ms) identify-ms))]
       (and (<= 0 elapsed) (< (long now-ms) (long until-ms))
            (< (mod elapsed (* 2 flash-ms)) flash-ms))))))
