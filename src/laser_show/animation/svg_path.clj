(ns laser-show.animation.svg-path
  "SVG attribute text read into java.awt.geom: path data (SVG 1.1 §8.3,
   every command, absolute and relative) into a Path2D, a transform list
   (§7.6) into an AffineTransform, and a length with its unit into user
   units. Pure."
  (:import [java.awt.geom AffineTransform Path2D$Double]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- ws? [^long c]
  (or (== c 32) (== c 9) (== c 10) (== c 13) (== c 12)))

(defn- digit? [^long c]
  (and (>= c 48) (<= c 57)))

(defn- char-at ^long [^String s ^long i]
  (if (< i (.length s)) (long (int (.charAt s i))) -1))

(defn- skip-sep
  ^long [^String s ^long i]
  (loop [i i comma? false]
    (let [c (char-at s i)]
      (cond
        (ws? c) (recur (inc i) comma?)
        (and (== c 44) (not comma?)) (recur (inc i) true)
        :else i))))

(defn- skip-ws ^long [^String s ^long i]
  (loop [i i]
    (if (ws? (char-at s i)) (recur (inc i)) i)))

(defn- digits-end ^long [^String s ^long i]
  (loop [i i]
    (if (digit? (char-at s i)) (recur (inc i)) i)))

(defn- number-end
  ^long [^String s ^long start]
  (let [i (if (#{43 45} (char-at s start)) (inc start) start)
        int-end (digits-end s i)
        frac-end (if (== 46 (char-at s int-end)) (digits-end s (inc int-end)) int-end)
        mantissa? (or (> int-end i) (> frac-end (inc int-end)))]
    (cond
      (not mantissa?) -1
      (#{69 101} (char-at s frac-end))
      (let [j (if (#{43 45} (char-at s (inc frac-end))) (+ 2 frac-end) (inc frac-end))
            k (digits-end s j)]
        (if (> k j) k frac-end))
      :else frac-end)))

(defn- read-number
  [^String s ^long i]
  (let [start (skip-sep s i)
        end (number-end s start)]
    (when (pos? end)
      [(Double/parseDouble (subs s start end)) end])))

(defn- read-flag
  [^String s ^long i]
  (let [start (skip-sep s i)
        c (char-at s start)]
    (when (or (== c 48) (== c 49))
      [(== c 49) (inc start)])))

(defn- read-args
  [^String s ^long i kinds]
  (loop [kinds kinds i i out (transient [])]
    (if-let [k (first kinds)]
      (when-let [[v j] (if (= :flag k) (read-flag s i) (read-number s i))]
        (recur (next kinds) (long j) (conj! out v)))
      [(persistent! out) i])))

(def ^:private arg-kinds
  {\M [:n :n] \L [:n :n] \H [:n] \V [:n] \C [:n :n :n :n :n :n] \S [:n :n :n :n]
   \Q [:n :n :n :n] \T [:n :n] \A [:n :n :n :flag :flag :n :n] \Z []})

(defn- arc!
  [^Path2D$Double p x1 y1 rx ry phi-deg large? sweep? x2 y2]
  (let [x1 (double x1) y1 (double y1) x2 (double x2) y2 (double y2)
        rx (Math/abs (double rx)) ry (Math/abs (double ry))]
    (cond
      (and (== x1 x2) (== y1 y2)) nil
      (or (zero? rx) (zero? ry)) (.lineTo p x2 y2)
      :else
      (let [phi (Math/toRadians (double phi-deg))
            cos-phi (Math/cos phi) sin-phi (Math/sin phi)
            hx (/ (- x1 x2) 2.0) hy (/ (- y1 y2) 2.0)
            x1p (+ (* cos-phi hx) (* sin-phi hy))
            y1p (+ (- (* sin-phi hx)) (* cos-phi hy))
            lambda (+ (/ (* x1p x1p) (* rx rx)) (/ (* y1p y1p) (* ry ry)))
            grow (if (> lambda 1.0) (Math/sqrt lambda) 1.0)
            rx (* rx grow) ry (* ry grow)
            num (- (* rx rx ry ry) (* rx rx y1p y1p) (* ry ry x1p x1p))
            den (+ (* rx rx y1p y1p) (* ry ry x1p x1p))
            coef (* (if (= large? sweep?) -1.0 1.0) (Math/sqrt (Math/max 0.0 (/ num den))))
            cxp (* coef (/ (* rx y1p) ry))
            cyp (* coef (- (/ (* ry x1p) rx)))
            cx (+ (- (* cos-phi cxp) (* sin-phi cyp)) (/ (+ x1 x2) 2.0))
            cy (+ (* sin-phi cxp) (* cos-phi cyp) (/ (+ y1 y2) 2.0))
            ux (/ (- x1p cxp) rx) uy (/ (- y1p cyp) ry)
            vx (/ (- (- x1p) cxp) rx) vy (/ (- (- y1p) cyp) ry)
            theta1 (Math/atan2 uy ux)
            dtheta0 (- (Math/atan2 vy vx) theta1)
            dtheta (double (cond
                     (and (not sweep?) (> dtheta0 0.0)) (- dtheta0 (* 2.0 Math/PI))
                     (and sweep? (< dtheta0 0.0)) (+ dtheta0 (* 2.0 Math/PI))
                     :else dtheta0))
            segments (max 1 (long (Math/ceil (- (/ (Math/abs dtheta) (/ Math/PI 2.0)) 1e-9))))
            delta (/ dtheta (double segments))
            k (* (/ 4.0 3.0) (Math/tan (/ delta 4.0)))
            ex (fn ^double [^double th] (+ cx (- (* cos-phi rx (Math/cos th)) (* sin-phi ry (Math/sin th)))))
            ey (fn ^double [^double th] (+ cy (* sin-phi rx (Math/cos th)) (* cos-phi ry (Math/sin th))))
            dx (fn ^double [^double th] (- (- (* cos-phi rx (Math/sin th))) (* sin-phi ry (Math/cos th))))
            dy (fn ^double [^double th] (+ (- (* sin-phi rx (Math/sin th))) (* cos-phi ry (Math/cos th))))]
        (dotimes [n segments]
          (let [ta (+ theta1 (* (double n) delta))
                tb (+ ta delta)
                last? (== n (dec segments))]
            (.curveTo p
                      (+ (.invokePrim ^clojure.lang.IFn$DD ex ta) (* k (.invokePrim ^clojure.lang.IFn$DD dx ta)))
                      (+ (.invokePrim ^clojure.lang.IFn$DD ey ta) (* k (.invokePrim ^clojure.lang.IFn$DD dy ta)))
                      (- (.invokePrim ^clojure.lang.IFn$DD ex tb) (* k (.invokePrim ^clojure.lang.IFn$DD dx tb)))
                      (- (.invokePrim ^clojure.lang.IFn$DD ey tb) (* k (.invokePrim ^clojure.lang.IFn$DD dy tb)))
                      (if last? x2 (.invokePrim ^clojure.lang.IFn$DD ex tb))
                      (if last? y2 (.invokePrim ^clojure.lang.IFn$DD ey tb)))))))))

(defn- nth-d ^double [args ^long i]
  (double (nth args i)))

(defn- step!
  [^Path2D$Double p st cmd args]
  (let [rel? (Character/isLowerCase (char cmd))
        c (Character/toUpperCase (char cmd))
        {:keys [x y sx sy cx cy prev closed?]} st
        x (double x) y (double y)
        ox (if rel? x 0.0) oy (if rel? y 0.0)
        reopen! (fn [] (when closed? (.moveTo p x y)))]
    (case c
      \M (let [nx (+ ox (nth-d args 0)) ny (+ oy (nth-d args 1))]
           (.moveTo p nx ny)
           {:x nx :y ny :sx nx :sy ny :prev \M :closed? false})
      \L (let [nx (+ ox (nth-d args 0)) ny (+ oy (nth-d args 1))]
           (reopen!)
           (.lineTo p nx ny)
           (assoc st :x nx :y ny :prev \L :closed? false))
      \H (let [nx (+ ox (nth-d args 0))]
           (reopen!)
           (.lineTo p nx y)
           (assoc st :x nx :prev \L :closed? false))
      \V (let [ny (+ oy (nth-d args 0))]
           (reopen!)
           (.lineTo p x ny)
           (assoc st :y ny :prev \L :closed? false))
      \C (let [x1 (+ ox (nth-d args 0)) y1 (+ oy (nth-d args 1)) x2 (+ ox (nth-d args 2)) y2 (+ oy (nth-d args 3))
               nx (+ ox (nth-d args 4)) ny (+ oy (nth-d args 5))]
           (reopen!)
           (.curveTo p x1 y1 x2 y2 nx ny)
           (assoc st :x nx :y ny :cx x2 :cy y2 :prev \C :closed? false))
      \S (let [[x1 y1] (if (= \C prev) [(- (* 2.0 x) (double cx)) (- (* 2.0 y) (double cy))] [x y])
               x2 (+ ox (nth-d args 0)) y2 (+ oy (nth-d args 1)) nx (+ ox (nth-d args 2)) ny (+ oy (nth-d args 3))]
           (reopen!)
           (.curveTo p (double x1) (double y1) x2 y2 nx ny)
           (assoc st :x nx :y ny :cx x2 :cy y2 :prev \C :closed? false))
      \Q (let [x1 (+ ox (nth-d args 0)) y1 (+ oy (nth-d args 1)) nx (+ ox (nth-d args 2)) ny (+ oy (nth-d args 3))]
           (reopen!)
           (.quadTo p x1 y1 nx ny)
           (assoc st :x nx :y ny :cx x1 :cy y1 :prev \Q :closed? false))
      \T (let [[x1 y1] (if (= \Q prev) [(- (* 2.0 x) (double cx)) (- (* 2.0 y) (double cy))] [x y])
               nx (+ ox (nth-d args 0)) ny (+ oy (nth-d args 1))]
           (reopen!)
           (.quadTo p (double x1) (double y1) nx ny)
           (assoc st :x nx :y ny :cx x1 :cy y1 :prev \Q :closed? false))
      \A (let [nx (+ ox (nth-d args 5)) ny (+ oy (nth-d args 6))]
           (reopen!)
           (arc! p x y (nth args 0) (nth args 1) (nth-d args 2) (nth args 3) (nth args 4) nx ny)
           (assoc st :x nx :y ny :prev \A :closed? false))
      \Z (do (when-not closed? (.closePath p))
             (assoc st :x (:sx st) :y (:sy st) :prev \Z :closed? true)))))

(defn path
  "The path data d as {:path Path2D$Double :error? bool}: drawn up to the
   first data it can't read (SVG 1.1 F.2), and :error? true when there was
   some. A path not starting with a moveto draws nothing."
  [d]
  (let [p (Path2D$Double.)
        ^String s (if (string? d) d "")
        n (.length s)]
    (loop [i (skip-ws s 0) cmd nil st {:x 0.0 :y 0.0 :sx 0.0 :sy 0.0 :prev nil :closed? false} started? false]
      (let [i (skip-sep s i)]
        (if (>= i n)
          {:path p :error? false}
          (let [c (char (.charAt s i))
                letter? (contains? arg-kinds (Character/toUpperCase c))
                cmd* (if letter? c cmd)
                j (if letter? (inc i) i)]
            (cond
              (or (nil? cmd*) (and (not started?) (not= \M (Character/toUpperCase (char cmd*)))))
              {:path p :error? true}

              (and (not letter?) (= \Z (Character/toUpperCase (char cmd*))))
              {:path p :error? true}

              :else
              (if-let [[args k] (read-args s j (arg-kinds (Character/toUpperCase (char cmd*))))]
                (let [st' (step! p st cmd* args)
                      next-cmd (case cmd* \M \L \m \l cmd*)]
                  (recur (long k) next-cmd st' true))
                {:path p :error? true}))))))))

(defn length
  "The SVG length s in user units (px): a number, or one with px, pt, pc,
   mm, cm or in; 0.0 for nil or blank; nil for any other unit (%, em, ex,
   vw …) or text that isn't a length."
  [s]
  (if (or (nil? s) (and (string? s) (.isBlank ^String s)))
    0.0
    (when (string? s)
      (let [^String t (.trim ^String s)
            end (number-end t 0)]
        (when (pos? end)
          (let [v (Double/parseDouble (subs t 0 end))
                scale (case (.toLowerCase (subs t end))
                        ("" "px") 1.0
                        "pt" (/ 4.0 3.0)
                        "pc" 16.0
                        "mm" (/ 96.0 25.4)
                        "cm" (/ 96.0 2.54)
                        "in" 96.0
                        nil)]
            (when scale (* v (double scale)))))))))

(defn numbers
  "The numbers in s, separated by whitespace or commas, up to the first
   text that isn't one."
  [s]
  (let [^String t (if (string? s) s "")]
    (loop [i 0 out (transient [])]
      (if-let [[v j] (read-number t i)]
        (recur (long j) (conj! out v))
        (persistent! out)))))

(defn- whole-numbers
  [^String t]
  (loop [i 0 out (transient [])]
    (if-let [[v j] (read-number t i)]
      (recur (long j) (conj! out v))
      (when (== (skip-ws t (skip-sep t i)) (.length t))
        (persistent! out)))))

(defn- one-transform
  ^AffineTransform [^String fname args]
  (let [n (count args)]
    (case fname
      "matrix" (when (= 6 n) (AffineTransform. (nth-d args 0) (nth-d args 1) (nth-d args 2) (nth-d args 3) (nth-d args 4) (nth-d args 5)))
      "translate" (case n
                    1 (AffineTransform/getTranslateInstance (nth-d args 0) 0.0)
                    2 (AffineTransform/getTranslateInstance (nth-d args 0) (nth-d args 1))
                    nil)
      "scale" (case n
                1 (AffineTransform/getScaleInstance (nth-d args 0) (nth-d args 0))
                2 (AffineTransform/getScaleInstance (nth-d args 0) (nth-d args 1))
                nil)
      "rotate" (case n
                 1 (AffineTransform/getRotateInstance (Math/toRadians (nth-d args 0)))
                 3 (AffineTransform/getRotateInstance (Math/toRadians (nth-d args 0)) (nth-d args 1) (nth-d args 2))
                 nil)
      "skewX" (when (= 1 n) (AffineTransform. 1.0 0.0 (Math/tan (Math/toRadians (nth-d args 0))) 1.0 0.0 0.0))
      "skewY" (when (= 1 n) (AffineTransform. 1.0 (Math/tan (Math/toRadians (nth-d args 0))) 0.0 1.0 0.0 0.0))
      nil)))

(def ^:private transform-item
  #"\G[\s,]*([A-Za-z]+)\s*\(([^)]*)\)")

(defn transform
  "The transform list s (SVG 1.1 §7.6: matrix, translate, scale,
   rotate(a [cx cy]), skewX, skewY, applied left to right) as one
   AffineTransform: the identity for nil or blank, nil when s can't be
   read whole."
  ^AffineTransform [s]
  (if (or (nil? s) (and (string? s) (.isBlank ^String s)))
    (AffineTransform.)
    (when (string? s)
      (let [^String t s
            m (re-matcher transform-item t)
            at (AffineTransform.)]
        (loop [end 0]
          (if (.find m)
            (when-let [one (some->> (whole-numbers (.group m 2)) (one-transform (.group m 1)))]
              (.concatenate at one)
              (recur (.end m)))
            (when (== (skip-ws t (skip-sep t end)) (.length t))
              at)))))))
