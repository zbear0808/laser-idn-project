(ns laser-show.timeline.hits
  "What a point of the timeline's lane canvas is on (hit-test): a clip and its edge or ▸, an
   automation lane's point or line, a pose, the ruler, the loop. Pure, over layout's rows."
  (:require [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]))

(defn- edge-of [x left w]
  (let [grab (min (:edge-grab-px layout/metrics) (/ w 3.0))]
    (cond
      (< x (+ left grab)) :left
      (> x (- (+ left w) grab)) :right
      :else :center)))

(defn- near-point
  [view row origin pts x y]
  (let [r (double (:point-px layout/metrics))]
    (first (reduce (fn [[best d] [i [px py]]]
                     (let [d' (Math/hypot (- (double x) (double px)) (- (double y) (double py)))]
                       (if (and (<= d' r) (< d' (double d))) [i d'] [best d])))
                   [nil Double/POSITIVE_INFINITY]
                   (map-indexed vector (layout/envelope-points view row origin pts))))))

(defn- segment-distance
  ^double [x y [x0 y0] [x1 y1]]
  (let [x (double x) y (double y) x0 (double x0) y0 (double y0) x1 (double x1) y1 (double y1)
        dx (- x1 x0)
        dy (- y1 y0)
        len2 (+ (* dx dx) (* dy dy))
        t (if (pos? len2) (Math/clamp (/ (+ (* (- x x0) dx) (* (- y y0) dy)) len2) 0.0 1.0) 0.0)]
    (Math/hypot (- x (+ x0 (* t dx))) (- y (+ y0 (* t dy))))))

(def ^:private held-px
  1.0e9)

(defn- drawn-distance
  [x y p a b]
  (let [through (into [a] (layout/drawn-segment p a b))]
    (transduce (map (fn [[a b]] (segment-distance x y a b))) min Double/POSITIVE_INFINITY (partition 2 1 through))))

(defn- nearest-segment
  [pts xys x y]
  (let [n (count xys)
        [fx fy] (first xys)
        [lx ly] (peek xys)
        corner (fn [i] (cond
                         (neg? (long i)) [(- (double fx) held-px) fy]
                         (>= (long i) n) [(+ (double lx) held-px) ly]
                         :else (nth xys i)))]
    (reduce (fn [[_ d :as best] i]
              (let [d' (double (drawn-distance x y (when (< -1 (long i) (dec n)) (nth pts i)) (corner i) (corner (inc (long i)))))]
                (if (< d' (double d)) [i d'] best)))
            [nil Double/POSITIVE_INFINITY]
            (range -1 n))))

(defn- with-segment
  [hit view row origin pts static x y]
  (let [xys (if (seq pts)
              (layout/envelope-points view row origin pts)
              [[(double x) (layout/value-y view row static)]])
        [i d] (nearest-segment pts xys x y)
        i (if (seq pts) i -1)
        d (double d)]
    (cond
      (<= d (double (:point-px layout/metrics))) (assoc hit :segment i)
      (<= d (double (:near-px layout/metrics))) (assoc hit :segment i :near? true)
      :else hit)))

(defn- envelope-hit
  [view x y idx row]
  (let [beat (layout/x->beat view x)
        [ls le] (:lit row)
        lit? (<= (double ls) beat (double le))
        origin (double (:origin row))
        shown (keep-indexed (fn [i p] (when (layout/shown-point? row p) [i p])) (:points row))
        point (when lit?
                (when-let [j (near-point view row origin (mapv second shown) x y)]
                  (first (nth shown j))))]
    (cond-> {:type :envelope :row-idx idx :row row :lit? lit? :editable? lit? :beat beat :value (layout/y-value view row y)}
      (some? point) (assoc :point point)
      (and lit? (nil? point)) (with-segment view row origin (:points row) (:static row) x y))))

(defn- on-disclosure?
  [view row clip x y]
  (when-let [x0 (layout/disclosure-x view row clip)]
    (let [[_ cy] (layout/clip-rect view row clip)]
      (and (<= (double x0) (double x) (+ (double x0) (double (:disclosure-px layout/metrics))))
           (<= (- (double y) (double cy)) (double (:title-h layout/metrics)))))))

(defn- pose-hit
  [view x y idx row]
  (let [beat (layout/x->beat view x)
        [ls le] (:lit row)
        lit? (<= (double ls) beat (double le))
        reach (double (:mark-px layout/metrics))
        away (fn [mark] (Math/abs (- (double x) (double (first (layout/pose-xy view row mark))))))
        within (when lit? (filter #(<= (double (away %)) reach) (:marks row)))
        near (first (sort-by (juxt :again? away) within))]
    (cond-> {:type :pose :row-idx idx :row row :beat beat :lit? lit?}
      near
      (assoc :pose (:pose near)
             :own-beat (:beat near)
             :on-point? (<= (Math/abs (- (double y) (double (second (layout/pose-xy view row near))))) reach)))))

(defn- clip-part
  [folder? clip y cy ch]
  (if (or folder? (contains? takes/no-own-light-types (:type clip))
          (<= (double ch) (+ 2.0 (double (:title-h layout/metrics)))))
    :title
    (if (<= (- (double y) (double cy)) (double (:title-h layout/metrics)))
      :title
      :body)))

(defn- mark?
  [item]
  (contains? takes/mark-types (:type item)))

(defn- clip-hit
  [view x y idx row selection beat]
  (let [inside? (fn [[cx cy cw ch]] (and (>= x cx) (<= x (+ cx cw)) (>= y cy) (<= y (+ cy ch))))
        folder? (= :folder (:kind row))
        order (rseq (layout/clip-draw-order row selection))
        {marks true clips false} (group-by #(boolean (and (not folder?) (mark? %))) order)]
    (or (some (fn [m] (when (inside? (layout/mark-rect view row m))
                        {:type :clip :clip m :row-idx idx :row row :edge :center :part :title}))
              marks)
        (some (fn [clip]
                (let [[cx cy cw ch :as rect] (layout/clip-rect view row clip)]
                  (when (inside? rect)
                    {:type :clip :clip clip :row-idx idx :row row
                     :edge (if folder? :center (edge-of x cx cw))
                     :part (if (on-disclosure? view row clip x y) :disclosure (clip-part folder? clip y cy ch))})))
              clips)
        {:type :lane :row-idx idx :row row :beat beat})))

(defn hit-test
  "What's at canvas (x, y), topmost first: {:type :loop|:end|:ruler|:clip
   |:lane|:envelope|:effect|:pose|:wave|:empty …}, an editable automation hit marked :editable?
   with :point, :segment or :near? as the pointer is near a point or line."
  [rows cue view x y selection]
  (let [{:keys [ruler-h]} layout/metrics
        [band-y band-h] (layout/loop-band-y)
        beat (layout/x->beat view x)]
    (if (< y ruler-h)
      (let [[ls le :as brace] (model/loop-brace cue)
            lx (when brace (layout/beat->x view ls))
            lw (when brace (* (- (double le) (double ls)) (double (:zoom view))))]
        (cond
          (and brace (>= y band-y) (< y (+ band-y band-h)) (>= x lx) (<= x (+ lx lw)))
          {:type :loop :edge (edge-of x lx lw)}

          (when-let [e (layout/end-beat cue)] (<= (Math/abs (- (double x) (layout/beat->x view e))) 4.0))
          {:type :end :beat (layout/end-beat cue)}

          :else
          {:type :ruler :beat beat}))
      (if-let [[idx row] (layout/row-at rows view y)]
        (case (:kind row)
          :envelope (envelope-hit view x y idx row)
          (:effect :wave) {:type (:kind row) :row-idx idx :row row :beat beat}
          :pose (pose-hit view x y idx row)
          (clip-hit view x y idx row selection beat))
        {:type :empty :beat beat}))))
