(ns laser-show.animation.scanner-tuning
  "Scanner tuning, a laser's frame retimed for its galvos: lit holds at
   corners and line ends, dark holds at both ends of a jump, eased dark
   points along it, colours later than positions. Settings in µs, points at
   the laser's scan rate; at 0 the frame is the same. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def defaults
  "A laser's scanner tuning when it has none: every setting 0 µs, so it
   draws as it did before tuning."
  {:color-shift-us 0 :corner-us 0 :line-end-us 0 :jump-hold-us 0 :jump-us 0})

(def ^:private highs
  {:color-shift-us 2000.0 :corner-us 2000.0 :line-end-us 2000.0 :jump-hold-us 2000.0 :jump-us 10000.0})

(defn settings
  "A laser's :scanner over the defaults, each clamped to 0-2000 µs (:jump-us
   0-10000) and rounded to a whole µs; a value that isn't a finite number
   takes its default, and other keys are dropped. Always all five keys."
  [scanner]
  (let [scanner (if (map? scanner) scanner {})]
    (into {}
          (map (fn [[k hi]]
                 [k (Math/round (cue-timing/finite-in (get scanner k) 0.0 (double hi) (double (get defaults k))))]))
          highs)))

(def ^:private ^:const max-hold 64)

(def ^:private ^:const max-jump-points 128)

(def ^:private ^:const min-corner-leg 0.004)

(def ^:private ^:const still 1e-6)

(defn- points-of
  ^long [us scan-rate]
  (max 0 (Math/round (/ (* (double us) (double scan-rate)) 1e6))))

(defn counts
  "settings in points at scan-rate (pts/s): {:shift :corner :line-end
   :jump-hold :jump}, each µs × rate / 10⁶ rounded; the first four at most
   64, :jump uncapped (a jump's points are capped at 128)."
  [settings scan-rate]
  (let [hold (fn [k] (min max-hold (points-of (get settings k) scan-rate)))]
    {:shift (hold :color-shift-us)
     :corner (hold :corner-us)
     :line-end (hold :line-end-us)
     :jump-hold (hold :jump-hold-us)
     :jump (points-of (:jump-us settings) scan-rate)}))

(defn- px ^double [p] (double (nth p 0)))

(defn- py ^double [p] (double (nth p 1)))

(defn- lit? [p] (not (t/blanked? p)))

(defn- same-place? [p q]
  (and (< (Math/abs (- (px p) (px q))) fit-guard/same-place)
       (< (Math/abs (- (py p) (py q))) fit-guard/same-place)))

(defn- dist ^double [p q]
  (Math/hypot (- (px q) (px p)) (- (py q) (py p))))

(defn- dark-at [p]
  [(nth p 0) (nth p 1) 0.0 0.0 0.0])

(defn- good-point? [p]
  (and (vector? p)
       (== 5 (count p))
       (every? #(some? (cue-timing/finite %)) p)))

(defn- runs-of
  [f]
  (let [n (count f)]
    (loop [i 0 start -1 out []]
      (if (= i n)
        (if (neg? start) out (conj out [start (dec n)]))
        (let [l (lit? (nth f i))]
          (cond
            (and l (neg? start)) (recur (inc i) i out)
            (and (not l) (not (neg? start))) (recur (inc i) -1 (conj out [start (dec i)]))
            :else (recur (inc i) start out)))))))

(defn- stretch-moves
  [n runs q]
  (let [step (fn [k] [k (inc (long k))])
        e (long (second (nth runs q)))]
    (if (= q (dec (count runs)))
      (let [s0 (long (first (nth runs 0)))]
        (-> (into [] (map step) (range e (dec (long n))))
            (conj [(dec (long n)) 0])
            (into (map step) (range 0 (dec s0)))))
      (into [] (map step) (range e (dec (long (first (nth runs (inc (long q)))))))))))

(def ^:private stage-order
  {:lit-hold 0 :dark-hold 1 :origin-hold 2 :jump 3})

(defn- copies [at stage n p]
  {:at at :stage stage :n n :p p})

(defn- corner-ops
  [f s e corner]
  (let [s (long s) e (long e) corner (long corner)]
    (when (pos? corner)
      (loop [a s out []]
        (if (> a e)
          out
          (let [b (long (loop [b a] (if (and (< b e) (same-place? (nth f b) (nth f (inc b)))) (recur (inc b)) b)))
                pb (nth f b)
                out (if (< b e)
                      (let [p0 (nth f (dec a)) p1 (nth f (inc b))
                            ux (- (px pb) (px p0)) uy (- (py pb) (py p0))
                            vx (- (px p1) (px pb)) vy (- (py p1) (py pb))
                            lu (Math/hypot ux uy) lv (Math/hypot vx vy)]
                        (if (and (>= lu min-corner-leg) (>= lv min-corner-leg))
                          (let [cos (/ (+ (* ux vx) (* uy vy)) (* lu lv))]
                            (if (< cos fit-guard/corner-cos)
                              (let [theta (Math/toDegrees (Math/acos (max -1.0 (min 1.0 cos))))
                                    need (- (Math/round (/ (* (double corner) theta) 180.0)) (- b a))]
                                (cond-> out (pos? need) (conj (copies b :lit-hold need pb))))
                              out))
                          out))
                      out)]
            (recur (inc b) out)))))))

(defn- line-end-ops
  [f s e line-end]
  (let [s (long s) e (long e) line-end (long line-end)
        still-into? (fn [k] (same-place? (nth f (dec (long k))) (nth f k)))]
    (when (pos? line-end)
      (if (every? still-into? (range s (inc e)))
        (let [need (- line-end (inc (- e s)))]
          (when (pos? need) [(copies e :lit-hold need (nth f e))]))
        (let [at-origin (loop [k s c 0] (if (and (<= k e) (still-into? k)) (recur (inc k) (inc c)) c))
              at-end (loop [k e c 0] (if (and (>= k s) (still-into? k)) (recur (dec k) (inc c)) c))
              origin (nth f (dec s))
              first-lit (nth f s)
              need-o (- line-end (long at-origin))
              need-e (- line-end (long at-end))]
          (cond-> []
            (pos? need-o) (conj (copies (dec s) :origin-hold need-o
                                        [(nth origin 0) (nth origin 1) (nth first-lit 2) (nth first-lit 3) (nth first-lit 4)]))
            (pos? need-e) (conj (copies e :lit-hold need-e (nth f e)))))))))

(defn- dark-stay-after
  ^long [f ^long e]
  (let [n (count f)]
    (loop [k (inc e) c 0]
      (if (and (< k n) (not (lit? (nth f k))) (same-place? (nth f (dec k)) (nth f k)))
        (recur (inc k) (inc c))
        c))))

(defn- dark-stay-before
  ^long [f ^long s]
  (loop [k (dec s) c 0]
    (if (and (>= k 1) (same-place? (nth f (dec k)) (nth f k)))
      (recur (dec k) (inc c))
      c)))

(defn- jump-ops
  [f moves jump]
  (let [lengths (mapv (fn [[a b]] (dist (nth f a) (nth f b))) moves)
        total (double (reduce + 0.0 lengths))
        moving (filterv #(> (double (nth lengths %)) still) (range (count moves)))
        m (count moving)
        target (min max-jump-points (long (Math/ceil (- (/ (* (double jump) total) 2.0) 1e-9))))]
    (when (> target m)
      (let [ks (fit-guard/shares (- target m) (mapv #(max 1 (Math/round (/ (double (nth lengths %)) still))) moving))]
        (into []
              (keep (fn [[i k]]
                      (when (pos? (long k))
                        (let [[a b] (nth moves i)]
                          {:at a :stage :jump :n k :from (nth f a) :to (nth f b)}))))
              (map vector moving ks))))))

(defn- tunable?
  [frame {:keys [shift corner line-end jump-hold jump]}]
  (and (some pos? [shift corner line-end jump-hold jump])
       (seq frame)
       (every? good-point? frame)
       (some lit? frame)))

(defn- points-of-frame
  [frame]
  (if (frame/frame? frame) (frame/->vectors frame) frame))

(defn- plan
  [frame {:keys [shift corner line-end jump-hold jump] :as c}]
  (when (tunable? frame c)
    (let [frame (vec frame)
          front? (lit? (nth frame 0))
          f (if front? (into [(dark-at (nth frame 0))] frame) frame)
          n (count f)
          runs (runs-of f)
          r (count runs)
          moves (mapv #(stretch-moves n runs %) (range r))
          jump? (mapv (fn [ms] (boolean (some (fn [[a b]] (> (dist (nth f a) (nth f b)) still)) ms))) moves)
          shift (long shift) jump-hold (long jump-hold)
          ops (into []
                    (mapcat
                     (fn [^long q]
                       (let [[s e] (nth runs q)
                             s (long s) e (long e)
                             after? (nth jump? q)
                             before? (nth jump? (if (zero? q) (dec r) (dec q)))
                             end-target (long (cond after? (max jump-hold shift)
                                                    (= q (dec r)) shift
                                                    :else 0))
                             need-end (- end-target (dark-stay-after f e))
                             stay-o (dark-stay-before f s)
                             need-origin (long (if before? (- jump-hold stay-o) 0))]
                         (concat (corner-ops f s e corner)
                                 (line-end-ops f s e line-end)
                                 (when (pos? need-end) [(copies e :dark-hold need-end (dark-at (nth f e)))])
                                 (when (pos? need-origin) [(copies (- s 1 stay-o) :dark-hold need-origin (dark-at (nth f (dec s))))])
                                 (when (and after? (pos? (long jump))) (jump-ops f (nth moves q) jump))))))
                    (range r))]
      {:frame f :front? front? :ops (vec (sort-by (juxt :at (comp stage-order :stage)) ops))})))

(defn- jump-points
  [from to ^long k]
  (let [ax (px from) ay (py from) dx (- (px to) ax) dy (- (py to) ay)]
    (map (fn [j]
           (let [w (/ (- 1.0 (Math/cos (/ (* Math/PI (double j)) (double (inc k))))) 2.0)]
             [(+ ax (* w dx)) (+ ay (* w dy)) 0.0 0.0 0.0]))
         (range 1 (inc k)))))

(defn- op-points
  [{:keys [stage n p from to]}]
  (if (= :jump stage)
    (jump-points from to n)
    (repeat n p)))

(defn- build
  [{:keys [frame ops]}]
  (let [n (count frame)
        m (count ops)]
    (loop [i 0 j 0 out (transient [])]
      (if (and (< j m) (== (long (:at (nth ops j))) (dec i)))
        (recur i (inc j) (reduce conj! out (op-points (nth ops j))))
        (if (< i n)
          (recur (inc i) j (conj! out (nth frame i)))
          (persistent! out))))))

(defn- shifted
  [frame ^long shift]
  (let [n (count frame)]
    (into []
          (map (fn [^long i]
                 (let [p (nth frame i)]
                   (if (< i shift)
                     (dark-at p)
                     (let [q (nth frame (- i shift))]
                       [(nth p 0) (nth p 1) (nth q 2) (nth q 3) (nth q 4)])))))
          (range n))))

(defn added
  "How many points tune adds to frame with settings at scan-rate, without
   building the frame: 0 when tune gives the frame back."
  [frame settings scan-rate]
  (if-let [{:keys [front? ops]} (plan (points-of-frame frame) (counts settings scan-rate))]
    (+ (if front? 1 0) (long (reduce + 0 (map :n ops))))
    0))

(defn tune
  "frame retimed for a laser's galvos with settings at scan-rate (pts/s),
   the frame's last point to its first counted as a jump. The same frame
   (identical?) when no count is set, nothing is lit or a point is bad; a
   Frame for a Frame."
  [frame settings scan-rate]
  (let [c (counts settings scan-rate)
        p (plan (points-of-frame frame) c)
        shift (long (:shift c))]
    (cond
      (nil? p) frame
      (and (not (:front? p)) (empty? (:ops p)) (zero? shift)) frame
      :else (cond-> (build p)
              (pos? shift) (shifted shift)
              (frame/frame? frame) frame/from-vectors))))
