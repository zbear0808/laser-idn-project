(ns laser-show.animation.safety
  "Safety zones: where a projector's light may go. Pure frame-to-frame
   functions, no state.

   A zone is {:limit [x0 y0 x1 y1] :blocked [[x0 y0 x1 y1] …]} in the
   projector's output coordinates (-1..1, after its calibration effects):
   light stays inside the limit and out of every blocked area. The limit's
   edges count as inside; a blocked area's edges count as blocked.

   apply-safety runs last on every frame a projector sends: a lit move that
   leaves the limit or enters a blocked area is cut at the edge, and the part
   outside stays dark; every point, dark or lit, is moved into the limit; and
   with blocked areas, around each dark jump that crosses anything not
   allowed the light switches only while the beam stands still (edge-dwell).
   The default zone changes nothing: the frame comes back identical?."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t])
  (:import [clojure.lang RT]
           [java.util Arrays Iterator]
           [laser_show.animation.frame Builder Frame]))

(def default-safety
  "The zone that changes nothing: the whole range, nothing blocked."
  {:limit [-1.0 -1.0 1.0 1.0] :blocked []})

(def ^:const edge-dwell
  "How many dark samples hold the beam still at each end of a dark jump that
   crosses something not allowed. 1 in v1; the hardware check sets the real
   value."
  1)

(def ^:private ^:const eps 1e-12)

(def ^:private ^:const min-allowed
  1e-6)

(def ^:private ^:const min-blocked
  1e-9)

(defn- bad [message data]
  (throw (ex-info message (assoc data ::unreadable true))))

(def ^:private zone-keys #{:limit :blocked})

(defn- unknown-key-step [_ k _]
  (if (contains? zone-keys k) false (reduced true)))

(defn- clamp1 ^double [^double v]
  (Math/max -1.0 (Math/min 1.0 v)))

(defn- rect
  [r what]
  (when-not (and (sequential? r) (= 4 (count r)) (every? cue-timing/finite r))
    (bad (str "A safety " what " needs four numbers: " (pr-str r)) {:rect r}))
  (let [[a b c d] r
        a (double a) b (double b) c (double c) d (double d)]
    [(clamp1 (Math/min a c)) (clamp1 (Math/min b d)) (clamp1 (Math/max a c)) (clamp1 (Math/max b d))]))

(defn normalize
  "A zone in its stored form: the defaults filled in, every number a double,
   each rectangle's corners ordered and clamped to -1..1. It never makes the
   allowed area larger: nothing is grown, moved or dropped. Malformed data
   (a missing corner, a non-number, a NaN, a limit with no width or height,
   a key other than :limit and :blocked) throws, so the safety stage fails
   closed. nil and default-safety itself give default-safety itself."
  [s]
  (cond
    (nil? s) default-safety
    (identical? s default-safety) s
    (not (map? s)) (bad "A safety zone must be a map" {:zone s})
    (reduce-kv unknown-key-step false s)
    (let [unknown (sort (map pr-str (remove zone-keys (keys s))))]
      (bad (str "A safety zone has keys this version doesn't know: " (apply str (interpose ", " unknown)))
           {:keys unknown}))
    :else
    (let [limit (if (contains? s :limit) (rect (:limit s) "limit") (:limit default-safety))
          [x0 y0 x1 y1] limit
          blocked (:blocked s [])]
      (when-not (and (> x1 x0) (> y1 y0))
        (bad "A safety limit needs a width and a height" {:limit limit}))
      (when-not (sequential? blocked)
        (bad "Blocked areas must be a list of rectangles" {:blocked blocked}))
      {:limit limit
       :blocked (mapv #(rect % "blocked area") blocked)})))

(defn identity?
  "The whole range and nothing blocked: apply-safety changes nothing."
  [s]
  (let [{:keys [limit blocked]} (normalize s)]
    (and (= (:limit default-safety) limit) (empty? blocked))))

(def ^:private ^:const a-at 6)

(defn- zone-doubles
  ^doubles [{:keys [limit blocked]}]
  (let [limit (or limit (:limit default-safety))
        bs (vec blocked)
        z (double-array (* 4 (inc (count bs))))
        put! (fn [^long at r]
               (aset z at (double (nth r 0 nil)))
               (aset z (+ at 1) (double (nth r 1 nil)))
               (aset z (+ at 2) (double (nth r 2 nil)))
               (aset z (+ at 3) (double (nth r 3 nil))))]
    (put! 0 limit)
    (dotimes [i (count bs)] (put! (* 4 (inc i)) (bs i)))
    z))

(defn- scratch
  ^doubles [^doubles z]
  (double-array (+ a-at (alength z))))

(defn- in-rect?
  [^doubles z ^long r ^double x ^double y]
  (and (<= (aget z r) x) (<= x (aget z (+ r 2)))
       (<= (aget z (+ r 1)) y) (<= y (aget z (+ r 3)))))

(defn- z-inside?
  [^doubles z ^double x ^double y]
  (and (in-rect? z 0 x y)
       (loop [r 4]
         (cond (>= r (alength z)) true
               (in-rect? z r x y) false
               :else (recur (+ r 4))))))

(defn inside?
  "Is (x, y) allowed: inside the limit (edges count) and in no blocked area
   (edges count as blocked)? A zone with no limit has the whole range."
  [s x y]
  (z-inside? (zone-doubles s) (double x) (double y)))

(defn- clip!
  ^long [^doubles z ^long r ^doubles w]
  (let [px (aget w 0) py (aget w 1) dx (aget w 2) dy (aget w 3)]
    (loop [e 0 t0 0.0 t1 1.0]
      (if (== e 4)
        (if (<= t0 t1) (do (aset w 4 t0) (aset w 5 t1) 1) 0)
        (let [p (if (== e 0) (- dx) (if (== e 1) dx (if (== e 2) (- dy) dy)))
              q (if (== e 0) (- px (aget z r))
                    (if (== e 1) (- (aget z (+ r 2)) px)
                        (if (== e 2) (- py (aget z (+ r 1))) (- (aget z (+ r 3)) py))))]
          (cond
            (zero? p) (if (< q (- eps)) 0 (recur (inc e) t0 t1))
            (neg? p) (recur (inc e) (Math/max t0 (/ q p)) t1)
            :else (recur (inc e) t0 (Math/min t1 (/ q p)))))))))

(defn- subtract!
  ^long [^doubles w ^long n ^double b0 ^double b1]
  (let [b-at (+ a-at (quot (- (alength w) a-at) 2))]
    (loop [i 0 o 0]
      (if (< i n)
        (let [a (aget w (+ a-at (* 2 i)))
              b (aget w (+ a-at (* 2 i) 1))]
          (if (or (<= b b0) (>= a b1))
            (do (aset w (+ b-at (* 2 o)) a) (aset w (+ b-at (* 2 o) 1) b) (recur (inc i) (inc o)))
            (let [o (if (< a b0)
                      (do (aset w (+ b-at (* 2 o)) a) (aset w (+ b-at (* 2 o) 1) b0) (inc o))
                      o)
                  o (if (< b1 b)
                      (do (aset w (+ b-at (* 2 o)) b1) (aset w (+ b-at (* 2 o) 1) b) (inc o))
                      o)]
              (recur (inc i) o))))
        (do (System/arraycopy w b-at w a-at (* 2 o))
            o)))))

(defn- cut-blocked!
  ^long [^doubles z ^doubles w]
  (loop [r 4 n 1]
    (if (< r (alength z))
      (recur (+ r 4)
             (if (and (== 1 (clip! z r w))
                      (not (< (- (aget w 5) (aget w 4)) min-blocked)))
               (subtract! w n (aget w 4) (aget w 5))
               n))
      n)))

(defn- drop-short!
  ^long [^doubles w ^long n]
  (loop [i 0 o 0]
    (if (< i n)
      (let [a (aget w (+ a-at (* 2 i)))
            b (aget w (+ a-at (* 2 i) 1))]
        (if (>= (- b a) min-allowed)
          (do (aset w (+ a-at (* 2 o)) a) (aset w (+ a-at (* 2 o) 1) b) (recur (inc i) (inc o)))
          (recur (inc i) o)))
      o)))

(defmacro ^:private parts-of
  [z w px py qx qy]
  `(let [px# (double ~px) py# (double ~py)
         qx# (double ~qx) qy# (double ~qy)
         dx# (- qx# px#) dy# (- qy# py#)]
     (if (and (< (Math/abs dx#) eps) (< (Math/abs dy#) eps))
       (if (z-inside? ~z qx# qy#)
         (do (aset ~w a-at 0.0) (aset ~w (inc a-at) 1.0) 1)
         0)
       (do (aset ~w 0 px#) (aset ~w 1 py#) (aset ~w 2 dx#) (aset ~w 3 dy#)
           (if (zero? (clip! ~z 0 ~w))
             0
             (do (aset ~w a-at (aget ~w 4))
                 (aset ~w (inc a-at) (aget ~w 5))
                 (drop-short! ~w (cut-blocked! ~z ~w))))))))

(defn- parts!
  ^long [^doubles z ^doubles w p q]
  (parts-of z w (p t/X) (p t/Y) (q t/X) (q t/Y)))

(defn intervals
  "The parts [[t0 t1] …] of the move p→q (t from 0 to 1) that are allowed:
   the limit clipped with Liang–Barsky, then each blocked area's part taken
   out. Sorted, not overlapping. Allowed parts shorter than 1e-6 are dropped,
   and a blocked part shorter than 1e-9 (a touch at a corner) is ignored. A
   zero-length move (a dwell) is [[0 1]] where it is allowed, else []. The
   zone's rectangles must be a list of four numbers each, or it throws. A
   zone with no limit has the whole range."
  [s p q]
  (let [z (zone-doubles s)
        w (scratch z)
        n (parts! z w p q)]
    (loop [i 0 out (transient [])]
      (if (< i n)
        (recur (inc i) (conj! out [(aget w (+ a-at (* 2 i))) (aget w (+ a-at (* 2 i) 1))]))
        (persistent! out)))))

(defn- full?
  [^doubles w ^long n]
  (and (== n 1) (== 0.0 (aget w a-at)) (== 1.0 (aget w (inc a-at)))))

(defn- finite-point? [pt]
  (and (vector? pt) (<= 5 (count pt))
       (cue-timing/finite (pt t/X)) (cue-timing/finite (pt t/Y))
       (cue-timing/finite (pt t/R)) (cue-timing/finite (pt t/G)) (cue-timing/finite (pt t/B))))

(defn- dark-at
  [^doubles z ^double x ^double y]
  [(Math/max (aget z 0) (Math/min (aget z 2) x))
   (Math/max (aget z 1) (Math/min (aget z 3) y))
   0.0 0.0 0.0])

(defn- dark-copy [pt]
  [(pt t/X) (pt t/Y) 0.0 0.0 0.0])

(defn- cut!
  [^doubles z ^doubles w out p q n]
  (let [n (long n)
        px (double (p t/X)) py (double (p t/Y))
        qx (double (q t/X)) qy (double (q t/Y))]
    (loop [i 0 out out]
      (if (< i n)
        (let [a (aget w (+ a-at (* 2 i)))
              b (aget w (+ a-at (* 2 i) 1))
              out (if (> a 0.0)
                    (conj! out (dark-at z (+ px (* a (- qx px))) (+ py (* a (- qy py)))))
                    out)]
          (recur (inc i)
                 (conj! out (if (== 1.0 b)
                              q
                              [(Math/max (aget z 0) (Math/min (aget z 2) (+ px (* b (- qx px)))))
                               (Math/max (aget z 1) (Math/min (aget z 3) (+ py (* b (- qy py)))))
                               (q t/R) (q t/G) (q t/B)]))))
        (if (or (zero? n) (< (aget w (+ a-at (* 2 (dec n)) 1)) 1.0))
          (conj! out (dark-at z qx qy))
          out)))))

(defn- clip-frame
  [^doubles z ^doubles w frame]
  (let [^Iterator it (RT/iter frame)]
    (loop [p nil out (transient [])]
      (if-let [q (when (.hasNext it) (.next it))]
        (cond
          (not (finite-point? q)) (recur p out)

          (t/blanked? q)
          (let [qx (double (q t/X)) qy (double (q t/Y))]
            (recur q (conj! out (if (in-rect? z 0 qx qy) q (dark-at z qx qy)))))

          :else
          (let [from (or p q)
                n (parts! z w from q)]
            (recur q (if (full? w n) (conj! out q) (cut! z w out from q n)))))
        (persistent! out)))))

(defn- allowed-move? [^doubles z ^doubles w a b]
  (full? w (parts! z w a b)))

(defn- conj-n!
  [out ^long k pt]
  (loop [i 0 out out] (if (< i k) (recur (inc i) (conj! out pt)) out)))

(defn- conj-range!
  [out points ^long s0 ^long e]
  (loop [j s0 out out] (if (< j e) (recur (inc j) (conj! out (nth points j))) out)))

(defn- held?
  [^doubles z ^doubles w points before s0 e]
  (let [s0 (long s0) e (long e)]
    (or (not (allowed-move? z w before (nth points s0)))
        (loop [j (inc s0)]
          (cond (>= j e) false
                (allowed-move? z w (nth points (dec j)) (nth points j)) (recur (inc j))
                :else true)))))

(defn- hold-stretch!
  [z w out points before s0 e boundary?]
  (let [s0 (long s0) e (long e)]
    (if (or boundary? (held? z w points before s0 e))
      (conj-n! (conj-range! (if before (conj-n! out edge-dwell (dark-copy before)) out) points s0 e)
               edge-dwell (dark-copy (nth points (dec e))))
      (conj-range! out points s0 e))))

(defn- hold-dark-jumps
  [z w points]
  (if-not (reduce (fn [_ pt] (if (t/blanked? pt) false (reduced true))) false points)
    points
    (let [n (count points)]
      (loop [i 0 before nil s0 -1 out (transient [])]
        (if (< i n)
          (let [pt (nth points i)]
            (if (t/blanked? pt)
              (recur (inc i) before (if (neg? s0) i s0) out)
              (let [out (cond
                          (>= s0 0) (hold-stretch! z w out points before s0 i (nil? before))
                          (nil? before) (conj-n! out (inc edge-dwell) (dark-copy pt))
                          :else out)]
                (recur (inc i) pt -1 (conj! out pt)))))
          (persistent!
           (if (>= s0 0)
             (hold-stretch! z w out points before s0 n true)
             (conj-n! out edge-dwell (dark-copy before)))))))))

(defn- wholly-inside?
  [^doubles z frame]
  (let [^Iterator it (RT/iter frame)]
    (loop []
      (if (.hasNext it)
        (let [pt (.next it)]
          (if (and (finite-point? pt) (in-rect? z 0 (double (pt t/X)) (double (pt t/Y))))
            (recur)
            false))
        true))))

(defn- finite-at?
  [^doubles a ^long at]
  (and (Double/isFinite (aget a at))
       (Double/isFinite (aget a (+ at 1)))
       (Double/isFinite (aget a (+ at 2)))
       (Double/isFinite (aget a (+ at 3)))
       (Double/isFinite (aget a (+ at 4)))))

(defn- dark-at?
  [^doubles a ^long at]
  (t/blanked-rgb? (aget a (+ at 2)) (aget a (+ at 3)) (aget a (+ at 4))))

(defn- add-dark!
  [^Builder b ^doubles z ^double x ^double y]
  (.add b (Math/max (aget z 0) (Math/min (aget z 2) x))
        (Math/max (aget z 1) (Math/min (aget z 3) y))
        0.0 0.0 0.0))

(defn- packed-inside?
  [^doubles z ^Frame f]
  (let [^doubles a (.-a f)
        cnt (.-n f)]
    (loop [i 0]
      (if (< i cnt)
        (let [at (* 5 i)]
          (if (and (finite-at? a at) (in-rect? z 0 (aget a at) (aget a (+ at 1))))
            (recur (inc i))
            false))
        true))))

(defmacro ^:private cut-packed!
  [z w b a from qa n]
  `(let [z# ~z w# ~w b# ~b a# ~a from# (long ~from) qa# (long ~qa) n# (long ~n)
         px# (aget a# from#) py# (aget a# (+ from# 1))
         qx# (aget a# qa#) qy# (aget a# (+ qa# 1))
         r# (aget a# (+ qa# 2)) g# (aget a# (+ qa# 3)) bl# (aget a# (+ qa# 4))]
     (dotimes [k# n#]
       (let [t0# (aget w# (+ a-at (* 2 k#)))
             t1# (aget w# (+ a-at (* 2 k#) 1))]
         (when (> t0# 0.0)
           (add-dark! b# z# (+ px# (* t0# (- qx# px#))) (+ py# (* t0# (- qy# py#)))))
         (if (== 1.0 t1#)
           (.add b# qx# qy# r# g# bl#)
           (.add b# (Math/max (aget z# 0) (Math/min (aget z# 2) (+ px# (* t1# (- qx# px#)))))
                 (Math/max (aget z# 1) (Math/min (aget z# 3) (+ py# (* t1# (- qy# py#)))))
                 r# g# bl#))))
     (when (or (zero? n#) (< (aget w# (+ a-at (* 2 (dec n#)) 1)) 1.0))
       (add-dark! b# z# qx# qy#))))

(defn- clip-packed
  [^doubles z ^doubles w ^Frame f ^Builder b]
  (let [^doubles a (.-a f)
        cnt (.-n f)]
    (loop [i 0 pa -1]
      (if (< i cnt)
        (let [qa (* 5 i)
              qx (aget a qa)
              qy (aget a (+ qa 1))]
          (cond
            (not (finite-at? a qa)) (recur (inc i) pa)

            (dark-at? a qa)
            (do (if (in-rect? z 0 qx qy) (.addPoints b f i (inc i)) (add-dark! b z qx qy))
                (recur (inc i) qa))

            :else
            (let [from (if (neg? pa) qa pa)
                  n (parts-of z w (aget a from) (aget a (+ from 1)) qx qy)]
              (if (full? w n) (.addPoints b f i (inc i)) (cut-packed! z w b a from qa n))
              (recur (inc i) qa))))
        (.build b)))))

(definterface HeldOut
  (^void room [^long k])
  (^void put [^double x ^double y ^double r ^double g ^double b])
  (^void putDark [^double x ^double y ^long k])
  (^void endStretch [boundary]))

(deftype HoldSink [^doubles z ^doubles w
                   ^:unsynchronized-mutable ^doubles a
                   ^:unsynchronized-mutable ^long at
                   ^:unsynchronized-mutable lit
                   ^:unsynchronized-mutable stretch
                   ^:unsynchronized-mutable held
                   ^:unsynchronized-mutable ^long sp
                   ^:unsynchronized-mutable ^double bx
                   ^:unsynchronized-mutable ^double by
                   ^:unsynchronized-mutable ^double px
                   ^:unsynchronized-mutable ^double py]
  HeldOut
  (room [_ k]
    (let [need (+ at (* 5 k))]
      (when (> need (alength a))
        (set! a (Arrays/copyOf a (int (max need (* 2 (alength a)))))))
      nil))
  (put [this x y r g b]
    (.room this 1)
    (aset a at x)
    (aset a (+ at 1) y)
    (aset a (+ at 2) r)
    (aset a (+ at 3) g)
    (aset a (+ at 4) b)
    (set! at (+ at 5))
    nil)
  (putDark [this x y k]
    (dotimes [_ k]
      (.put this x y 0.0 0.0 0.0)))
  (endStretch [this boundary]
    (when (or boundary held)
      (when lit
        (let [k (* 5 edge-dwell)]
          (.room this edge-dwell)
          (System/arraycopy a sp a (+ sp k) (- at sp))
          (set! at (+ at k))
          (dotimes [j edge-dwell]
            (let [d (+ sp (* 5 j))]
              (aset a d bx)
              (aset a (+ d 1) by)
              (aset a (+ d 2) 0.0)
              (aset a (+ d 3) 0.0)
              (aset a (+ d 4) 0.0)))))
      (.putDark this px py edge-dwell))
    (set! stretch false)
    nil)
  Builder
  (add [this x y r g b]
    (if (t/blanked-rgb? r g b)
      (do (cond
            (not stretch) (do (set! stretch true)
                              (set! sp at)
                              (set! held (and lit (not (full? w (parts-of z w bx by x y))))))
            (not held) (set! held (not (full? w (parts-of z w px py x y)))))
          (.put this x y r g b)
          (set! px x)
          (set! py y))
      (do (cond
            stretch (.endStretch this (not lit))
            (not lit) (.putDark this x y (inc edge-dwell)))
          (.put this x y r g b)
          (set! lit true)
          (set! bx x)
          (set! by y)))
    nil)
  (addPoints [this f from to]
    (let [^doubles fa (.-a ^Frame f)]
      (loop [i from]
        (when (< i to)
          (let [k (* 5 i)]
            (.add this (aget fa k) (aget fa (+ k 1)) (aget fa (+ k 2)) (aget fa (+ k 3)) (aget fa (+ k 4))))
          (recur (inc i))))))
  (build [this]
    (when lit
      (if stretch
        (.endStretch this true)
        (.putDark this bx by edge-dwell)))
    (frame/of-doubles a (quot at 5))))

(defn- clip-and-hold
  [^doubles z ^Frame f]
  (clip-packed z (scratch z) f
               (HoldSink. z (scratch z) (double-array (* 5 (+ (.-n f) 16))) 0 false false false 0 0.0 0.0 0.0 0.0)))

(defn apply-safety
  "frame inside zone s: lit moves cut to their allowed parts, every
   point moved into the limit, non-finite points dropped, and with blocked
   areas the light switched only where the beam stands still. The default
   zone, or a frame that is already wholly inside a zone with no blocked
   areas, comes back as it is (identical?). A Frame gives a Frame, or []
   for no point."
  [s frame]
  (let [{:keys [limit blocked] :as zone} (normalize s)]
    (if (and (= (:limit default-safety) limit) (empty? blocked))
      frame
      (let [z (zone-doubles zone)]
        (if (frame/frame? frame)
          (cond
            (and (empty? blocked) (packed-inside? z frame)) frame
            (empty? blocked) (clip-packed z (scratch z) frame (frame/builder (+ (frame/n frame) 8)))
            :else (clip-and-hold z frame))
          (cond
            (and (empty? blocked) (wholly-inside? z frame)) frame
            (empty? blocked) (clip-frame z (scratch z) frame)
            :else (let [w (scratch z)] (hold-dark-jumps z w (clip-frame z w frame)))))))))

(defn- contains-rect? [[ox0 oy0 ox1 oy1] [ix0 iy0 ix1 iy1]]
  (let [e 1e-9]
    (and (<= (- ox0 e) ix0) (<= (- oy0 e) iy0) (<= ix1 (+ ox1 e)) (<= iy1 (+ oy1 e)))))

(defn- intersection [[ax0 ay0 ax1 ay1] [bx0 by0 bx1 by1]]
  (let [x0 (max ax0 bx0) y0 (max ay0 by0) x1 (min ax1 bx1) y1 (min ay1 by1)]
    (when (and (> (- x1 x0) 1e-9) (> (- y1 y0) 1e-9))
      [x0 y0 x1 y1])))

(defn readable
  "s normalized, or nil when it is malformed (normalize throws)."
  [s]
  (try (normalize s) (catch clojure.lang.ExceptionInfo _ nil)))

(defn widens?
  "May new let light somewhere old doesn't? True when new's limit pokes out
   of old's, or the part of an old blocked area that lies inside new's limit
   isn't inside one of new's blocked areas. Both are normalized first, with
   1e-9 for rounding; a zone that can't be read allows nothing. Sound (it
   never says no to a change that lets light somewhere new) and conservative
   (one blocked area split in two counts as widening)."
  [old new]
  (let [o (readable old)
        n (readable new)]
    (cond
      (nil? n) false
      (nil? o) true
      :else (boolean
             (or (not (contains-rect? (:limit o) (:limit n)))
                 (some (fn [b]
                         (when-let [part (intersection b (:limit n))]
                           (not-any? #(contains-rect? % part) (:blocked n))))
                       (:blocked o)))))))

(defn mirror-x
  "The zone mirrored left to right: each rectangle [x0 y0 x1 y1] becomes
   [-x1 y0 -x0 y1]."
  [s]
  (let [flip (fn [[x0 y0 x1 y1]] [(- x1) y0 (- x0) y1])]
    (-> (normalize s)
        (update :limit flip)
        (update :blocked #(mapv flip %)))))
