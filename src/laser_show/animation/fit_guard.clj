(ns laser-show.animation.fit-guard
  "The fit guard: below its minimum fps a laser draws fewer points, then dims
   if it may. Pure. It runs on each laser's composed frame before its
   projector effects, with the settings the routing puts under its :outputs.
   A frame of N points at scan rate r draws r/N times a second; smooth
   averages the record for the laser's card and LOW flag."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame])
  (:import [java.util Arrays]
           [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def defaults
  "A laser's fit settings when it has none: a minimum of 20 fps, fewer
   points below it but never under 60% of them, and no dimming unless it is
   turned on, then never under half the brightness."
  {:min-fps 20 :reduce-points? true :point-floor 0.6 :dim? false :dim-floor 0.5})

(defn whole
  "x rounded to a whole number, for a status that should change only when
   the load does (fps, percent); nil when x isn't a finite number."
  [x]
  (when-let [d (cue-timing/finite x)]
    (Math/round (double d))))

(defn tens
  "x rounded to the nearest 10 (point counts), as whole does."
  [x]
  (when-let [d (cue-timing/finite x)]
    (* 10 (Math/round (/ (double d) 10.0)))))

(defn settings
  "A laser's :fit over the defaults, each clamped to its range: :min-fps
   5-60, :point-floor 0.3-1.0, :dim-floor 0.2-1.0. A value of the wrong type
   takes its default, so a bad :fit can't stop the routing."
  [fit]
  (let [fit (if (map? fit) fit {})
        flag (fn [k] (let [v (get fit k)] (if (boolean? v) v (get defaults k))))
        min-fps (cue-timing/finite-in (:min-fps fit) 5.0 60.0 (:min-fps defaults))]
    {:min-fps (if (== min-fps (Math/rint min-fps)) (long min-fps) min-fps)
     :reduce-points? (flag :reduce-points?)
     :point-floor (cue-timing/finite-in (:point-floor fit) 0.3 1.0 (:point-floor defaults))
     :dim? (flag :dim?)
     :dim-floor (cue-timing/finite-in (:dim-floor fit) 0.2 1.0 (:dim-floor defaults))}))

(defn budget
  "The most points a frame can have and still draw at min-fps at scan-rate:
   ⌊scan-rate / min-fps⌋, the floor, so a frame thinned to it reaches the
   minimum."
  ^long [scan-rate min-fps]
  (long (Math/floor (/ (double scan-rate) (double min-fps)))))

(defn target-points
  "How many of n points thinning leaves: the budget, but never fewer than
   ⌈point-floor · n⌉."
  [n budget settings]
  (max (long budget)
       (long (Math/ceil (- (* (double (:point-floor settings)) (double n)) 1e-9)))))

(defn- lit-at? [frame ^long i] (not (frame/blanked-at? frame i)))

(defn- any-lit? [frame]
  (let [n (frame/n frame)]
    (loop [i 0]
      (cond
        (== i n) false
        (lit-at? frame i) true
        :else (recur (inc i))))))

(def ^:const same-place
  "How near two points' x and y are, each, to count as one place: a dwell."
  1e-6)

(def ^:const corner-cos
  "A turn whose cosine is under this (sharper than 45°) is a corner."
  0.7071)

(defn- same-place? [frame ^long i ^long j]
  (and (< (Math/abs (- (frame/x frame i) (frame/x frame j))) same-place)
       (< (Math/abs (- (frame/y frame i) (frame/y frame j))) same-place)))

(defn- corner? [frame ^long h ^long i ^long j]
  (let [ax (- (frame/x frame i) (frame/x frame h))
        ay (- (frame/y frame i) (frame/y frame h))
        bx (- (frame/x frame j) (frame/x frame i))
        by (- (frame/y frame j) (frame/y frame i))]
    (< (+ (* ax bx) (* ay by))
       (* corner-cos (Math/sqrt (+ (* ax ax) (* ay ay))) (Math/sqrt (+ (* bx bx) (* by by)))))))

(defn- scan
  [frame]
  (let [n (frame/n frame)
        lit (boolean-array n)
        kept (boolean-array n)
        last-i (dec n)]
    (dotimes [i n]
      (when (lit-at? frame i) (aset lit i true)))
    (dotimes [i n]
      (aset kept i (boolean
                    (or (not (aget lit i))
                        (zero? i)
                        (== i last-i)
                        (not (aget lit (dec i)))
                        (not (aget lit (inc i)))
                        (same-place? frame i (dec i))
                        (same-place? frame i (inc i))
                        (corner? frame (dec i) i (inc i))))))
    [lit kept]))

(defn keep-mask
  "A boolean array of the points thinning must keep: blanked points, each lit
   run's ends, dwell points (a neighbour's x and y to 1e-6) and corners that
   turn by more than 45°."
  ^booleans [frame]
  (second (scan (if (instance? Frame frame) frame (vec frame)))))

(defn- removable-runs
  [^booleans lit ^booleans kept]
  (let [n (alength lit)
        idx (int-array n)
        ends (int-array n)]
    (loop [i 0 m 0 runs 0 start 0]
      (if (= i n)
        [idx (java.util.Arrays/copyOf ends (int (if (> m start) (do (aset ends runs (int m)) (inc runs)) runs)))]
        (if (aget lit i)
          (if (aget kept i)
            (recur (inc i) m runs start)
            (do (aset idx m (int i))
                (recur (inc i) (inc m) runs start)))
          (if (> m start)
            (do (aset ends runs (int m))
                (recur (inc i) m (inc runs) m))
            (recur (inc i) m runs start)))))))

(defn shares
  "k split over counts in proportion to each (their total above 0), by
   largest remainder, a tie to the earlier: a vector of longs adding to k."
  [k counts]
  (let [k (long k)
        total (long (reduce + counts))
        base (mapv #(quot (* k (long %)) total) counts)
        rems (mapv #(rem (* k (long %)) total) counts)
        extra (set (take (- k (long (reduce + base)))
                         (sort-by (fn [i] [(- (long (rems i))) i]) (range (count counts)))))]
    (into [] (map-indexed (fn [i b] (if (extra i) (inc (long b)) b))) base)))

(defn- gone-points
  [frame ^long n k]
  (let [[lit kept] (scan frame)
        [^ints idx ^ints ends] (removable-runs lit kept)
        runs (alength ends)
        total (if (pos? runs) (long (aget ends (dec runs))) 0)
        k (min (long k) total)]
    (when (pos? k)
      (let [gone (boolean-array n)
            qs (shares k (mapv (fn [r] (let [r (long r)] (- (aget ends r) (if (zero? r) 0 (long (aget ends (dec r)))))))
                               (range runs)))]
        (loop [r 0 start 0]
          (when (< r runs)
            (let [end (long (aget ends r))
                  c (- end start)
                  q (long (nth qs r))]
              (dotimes [j c]
                (when (> (quot (* (inc j) q) c) (quot (* j q) c))
                  (aset gone (aget idx (+ start j)) true)))
              (recur (inc r) end))))
        [gone k]))))

(defn- thin-packed
  [^Frame frame k]
  (let [n (.-n frame)]
    (if-let [[^booleans gone k] (gone-points frame n k)]
      (let [out (frame/builder (- n (long k)))]
        (loop [i 0 start 0]
          (if (< i n)
            (if (aget gone i)
              (do (.addPoints out frame start i)
                  (recur (inc i) (inc i)))
              (recur (inc i) start))
            (.addPoints out frame start n)))
        (.build out))
      frame)))

(defn- thin-vector
  [frame k]
  (let [frame (vec frame)
        n (count frame)]
    (if-let [[^booleans gone] (gone-points frame n k)]
      (let [it (.iterator ^java.util.List frame)]
        (loop [i 0 out (transient [])]
          (if (< i n)
            (let [p (.next it)]
              (recur (inc i) (if (aget gone i) out (conj! out p))))
            (persistent! out))))
      frame)))

(defn thin
  "frame with up to k of the points keep-mask doesn't keep taken out, spread
   evenly along each lit run in proportion to its removable points: always a
   subsequence of frame, a Frame's a Frame."
  [frame k]
  (if (instance? Frame frame)
    (thin-packed frame k)
    (thin-vector frame k)))

(defn- dim-packed
  [^Frame frame ^double f]
  (let [n (.-n frame)
        len (* 5 n)
        a (Arrays/copyOf ^doubles (.-a frame) (int len))]
    (loop [at 2]
      (when (< at len)
        (aset a at (* f (aget a at)))
        (aset a (+ at 1) (* f (aget a (+ at 1))))
        (aset a (+ at 2) (* f (aget a (+ at 2))))
        (recur (+ at 5))))
    (frame/of-doubles a n)))

(defn- dim
  [frame factor]
  (let [f (double factor)]
    (if (instance? Frame frame)
      (dim-packed frame f)
      (mapv (fn [p]
            (let [r (* f (double (nth p 2))) g (* f (double (nth p 3))) b (* f (double (nth p 4)))]
              (if (== 5 (count p))
                [(nth p 0) (nth p 1) r g b]
                (assoc p 2 r 3 g 4 b))))
          frame))))

(defn guard
  "{:frame :fit} of frame at scan-rate (pts/s): thinned to the budget (:reduce-points?), dimmed
   (:dim?) under :min-fps; a :dark? frame (no lit point) stays. :fit is {:points-in :points
   :budget :min-fps :scan-rate :est-fps :guard-fps :reduced-pct :dim-pct}, fps nil if no points."
  [frame scan-rate settings]
  (let [{:keys [min-fps reduce-points? dim? dim-floor]} settings
        r (double scan-rate)
        n (frame/n frame)
        b (budget r min-fps)
        fps (fn [^long k] (when (pos? k) (/ r k)))
        record (fn [points dim-pct]
                 {:points-in n :points points :budget b :min-fps min-fps :scan-rate scan-rate
                  :est-fps (fps n) :guard-fps (fps points)
                  :reduced-pct (if (pos? n) (* 100.0 (/ (- n (long points)) (double n))) 0.0)
                  :dim-pct dim-pct})
        dark? (not (any-lit? frame))]
    (cond
      dark? {:frame frame :fit (assoc (record n 0.0) :dark? true)}
      (<= n b) {:frame frame :fit (record n 0.0)}
      :else
      (let [thinned (if reduce-points?
                      (let [k (- n (long (target-points n b settings)))]
                        (if (pos? k) (thin frame k) frame))
                      frame)
            points (frame/n thinned)
            guard-fps (/ r points)
            factor (when (and dim? (< guard-fps (double min-fps)))
                     (max (double dim-floor) (/ guard-fps (double min-fps))))]
        {:frame (if factor (dim thinned factor) thinned)
         :fit (record points (if factor (* 100.0 (- 1.0 (double factor))) 0.0))}))))

(defn recount
  "guard's record recounted for a frame something after the guard left with
   points (Decimate): :points, :guard-fps, :reduced-pct and :effect-points,
   which the load meter counts. The same record when the count is the same."
  [record points]
  (if (= points (:points record))
    record
    (let [n (long (:points-in record))
          points (long points)]
      (cond-> (assoc record
                     :points points
                     :effect-points points
                     :guard-fps (when (pos? points) (/ (double (:scan-rate record)) points))
                     :reduced-pct (if (pos? n) (* 100.0 (/ (- n points) (double n))) 0.0))
        (zero? points) (assoc :dark? true)))))

(defn drawn
  "record with :effect-points its :points, so the load meter counts what a
   laser with an enabled Decimate draws; a recounted record as it was."
  [record]
  (assoc record :effect-points (:points record)))

(def ^:private ^:const alpha
  0.1)

(def ^:private ^:const low-margin
  1.0)

(defn smooth
  "The newest record with :est-fps and :guard-fps averaged over about 10 frames after prev
   (:samples counts them), and :low? with 1 fps of hysteresis; a :dark? record leaves them
   as they were. nil for no record."
  [prev record]
  (when record
    (let [samples (long (or (:samples prev) 0))
          averaged? (pos? samples)]
      (if (:dark? record)
        (let [record (cond-> (dissoc record :effect-points)
                       (some? (:effect-points prev)) (assoc :effect-points (:effect-points prev)))]
          (if averaged?
            (assoc record :est-fps (:est-fps prev) :guard-fps (:guard-fps prev) :low? (boolean (:low? prev)) :samples samples)
            (assoc record :low? false :samples 0)))
        (let [avg (fn [k] (let [v (double (get record k))]
                            (if averaged? (+ (* (- 1.0 alpha) (double (get prev k))) (* alpha v)) v)))
              guard-fps (double (avg :guard-fps))
              min-fps (double (:min-fps record))]
          (assoc record
                 :est-fps (avg :est-fps)
                 :guard-fps guard-fps
                 :low? (if (and averaged? (:low? prev))
                         (< guard-fps (+ min-fps low-margin))
                         (< guard-fps min-fps))
                 :samples (inc samples)))))))
