(ns laser-show.routing.step-grid
  "The step grid: a zone pattern of style Steps, its :zones the rows and its
   :steps the refs lit on each step ([] a rest). Pure: each edit takes and
   returns its params in normal form (a step names only rows, each once, in
   row order), unchanged when it can't apply. A grid is found by its
   pattern's id (locate-pattern)."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-remap :as zone-remap]))

(def min-length "The shortest grid." 1)
(def max-length "The longest grid (Z6-Q4 A)." 64)
(def new-length "A new grid's length, at 2 steps a beat a bar of eighths (Z6-Q1 A)." 8)

(def start-styles
  "What a grid can start from (08 §7): Z5's styles that light places, then
   Center-out and All on."
  [:alternate :chase :ping-pong :random :center-out :all-on])

(defn rows
  "A grid's rows, top to bottom: its :zones, each once."
  [params]
  (vec (distinct (filter keyword? (:zones params)))))

(defn- steps
  [params]
  (mapv #(if (sequential? %) (vec %) []) (zone-remap/grid-steps params)))

(defn length
  "How many steps a grid has."
  [params]
  (count (zone-remap/grid-steps params)))

(defn fit-cursor
  "The cursor [row step] moved inside the grid params is, as longs; a nil
   row or step is 0."
  [params [r s]]
  (let [last-row (max 0 (dec (count (rows params))))
        last-step (max 0 (dec (long (length params))))]
    [(max 0 (min last-row (long (or r 0))))
     (max 0 (min last-step (long (or s 0))))]))

(defn grid?
  "Is params a step grid with steps (a pattern of style Steps that has some)?"
  [params]
  (and (= :steps (:style params)) (pos? (length params))))

(defn locate-pattern
  "{:effect-path :instance} of the zone pattern with id instance-id in
   owner-items, groups searched too; nil unless it is one."
  [owner-items instance-id]
  (when (and (uuid? instance-id) (sequential? owner-items))
    (let [items (vec owner-items)]
      (when-let [path (chains/find-path-by-id items instance-id)]
        (let [fx (chains/get-item-at-path items path)]
          (when (= :zone-pattern (:effect-id fx))
            {:effect-path path :instance fx}))))))

(defn- in-row-order
  [rows refs]
  (let [lit (set refs)]
    (filterv lit rows)))

(defn normalize
  "params with its rows once each and each step only rows, once each, in
   row order (08 invariant 2)."
  [params]
  (let [rs (rows params)]
    (assoc params
           :zones rs
           :steps (mapv #(in-row-order rs %) (steps params)))))

(defn lit?
  "Does ref light on step of the grid?"
  [params ref step]
  (boolean (and (integer? step)
                (some #{ref} (get (steps params) step)))))

(defn- in-grid? [params ref step]
  (boolean (and (some #{ref} (rows params))
                (integer? step)
                (< -1 step (length params)))))

(defn paint
  "ref on step lit (on? true) or not, whatever it was: what a drag does to
   each cell it crosses (Z6-Q3 A)."
  [params ref step on?]
  (if (in-grid? params ref step)
    (normalize (update params :steps (fn [ss]
                                       (update (mapv #(if (sequential? %) (vec %) []) ss) step
                                               (fn [s] (if on? (conj s ref) (filterv #(not= ref %) s)))))))
    params))

(defn toggle
  "ref on step lit if it wasn't, else not: a click, or Space on the
   cursor."
  [params ref step]
  (paint params ref step (not (lit? params ref step))))

(defn set-length
  "The grid n steps long, from 1 to 64 (Z6-Q4 A): longer adds rests at the
   end, shorter cuts the end."
  [params n]
  (if (number? n)
    (let [n (max min-length (min max-length (long n)))
          ss (steps params)
          l (count ss)]
      (normalize (assoc params :steps (if (<= n l) (subvec ss 0 n) (into ss (repeat (- n l) []))))))
    params))

(defn- row-ref? [ref]
  (and (keyword? ref) (not= :lane/lasers ref)))

(defn next-row
  "The row + Row adds: the first of Left, Right, then each of lasers' own
   group (E's ids, in rig order) that isn't a row yet; nil when every one
   is."
  [params lasers]
  (let [used (set (rows params))]
    (first (remove used (into [:auto/left :auto/right] (map rig/laser-ref) lasers)))))

(defn add-row
  "ref as a new row at the bottom, unlit; refused for a row already there
   and for Every laser, which can't be a row (S-4)."
  [params ref]
  (if (and (row-ref? ref) (not (some #{ref} (rows params))))
    (normalize (assoc params :zones (conj (rows params) ref)))
    params))

(defn remove-row
  "ref's row gone, and out of every step."
  [params ref]
  (if (some #{ref} (rows params))
    (normalize (assoc params :zones (filterv #(not= ref %) (rows params))))
    params))

(defn replace-row
  "Row old as new, in its place, every step that lit old lighting new;
   refused when new is a row already (or Every laser)."
  [params old new]
  (let [rs (rows params)]
    (if (and (some #{old} rs) (row-ref? new) (not (some #{new} rs)))
      (let [swap #(if (= old %) new %)]
        (normalize (assoc params
                          :zones (mapv swap rs)
                          :steps (mapv #(mapv swap %) (steps params)))))
      params)))

(defn move-row
  "ref's row delta places down (up when negative), stopping at the top and
   the bottom; each step re-sorted into the new row order."
  [params ref delta]
  (let [rs (rows params)
        i (.indexOf ^java.util.List rs ref)]
    (if (or (neg? i) (not (integer? delta)))
      params
      (let [j (max 0 (min (dec (count rs)) (+ i (long delta))))]
        (if (= i j)
          params
          (normalize (assoc params :zones (u/insert-at (u/remove-at rs i) j ref))))))))

(defn fill-row
  "ref's row lit on every every-th step from the first (every 1, 2 or 4:
   Fill every step, Every 2nd, Every 4th), and unlit on the others."
  [params ref every]
  (if (and (some #{ref} (rows params)) (pos-int? every))
    (normalize (assoc params :steps (vec (map-indexed (fn [k s]
                                                         (let [s (filterv #(not= ref %) s)]
                                                           (if (zero? (mod k every)) (conj s ref) s)))
                                                       (steps params)))))
    params))

(defn clear-row
  "ref's row unlit on every step."
  [params ref]
  (if (some #{ref} (rows params))
    (normalize (assoc params :steps (mapv (fn [s] (filterv #(not= ref %) s)) (steps params))))
    params))

(defn clear
  "Every step a rest; the rows and the length stay."
  [params]
  (normalize (assoc params :steps (vec (repeat (length params) [])))))

(defn clear-step
  "step a rest, in every row."
  [params step]
  (if (and (integer? step) (< -1 step (length params)))
    (normalize (assoc params :steps (assoc (steps params) step [])))
    params))

(defn fill-step
  "Every row lit on step."
  [params step]
  (if (and (integer? step) (< -1 step (length params)))
    (normalize (assoc params :steps (assoc (steps params) step (rows params))))
    params))

(defn rotate
  "Every row by steps later (earlier when negative), wrapping: step k shows
   what step k − by showed."
  [params by]
  (let [ss (steps params)
        n (count ss)]
    (if (or (zero? n) (not (integer? by)))
      params
      (normalize (assoc params :steps (vec (take n (drop (mod (- (long by)) n) (cycle ss)))))))))

(defn center-out
  "n steps over rows from the middle out: the middle row (the middle two
   with an even count), then the pair one further out, and so on, then the
   middle again."
  [rows n]
  (let [c (count rows)]
    (if (zero? c)
      (vec (repeat n []))
      (let [lo (quot (dec c) 2)
            hi (quot c 2)
            rings (vec (for [i (range (inc lo))]
                         (in-row-order rows [(nth rows (- lo i)) (nth rows (+ hi i))])))]
        (mapv #(nth rings (mod % (count rings))) (range n))))))

(defn from-style
  "params with n steps of style over its rows, each in row order: the lit
   styles' lit-set, Center-out or All on; any other style gives rests."
  [params style n]
  (let [rs (rows params)
        n (max min-length (min max-length (long n)))]
    (normalize
     (assoc params :steps
            (case style
              :center-out (center-out rs n)
              :all-on (vec (repeat n rs))
              (mapv #(in-row-order rs (zone-remap/lit-set style params rs %)) (range n)))))))

(defn- every-laser-rows
  [lasers]
  (if (<= (count lasers) 1) [:auto/left :auto/right] (mapv rig/laser-ref lasers)))

(defn grid-rows
  "refs as a grid's rows, each once: Every laser becomes a row per laser of
   lasers (or Left and Right for one or none)."
  [refs lasers]
  (let [refs (vec (distinct (filter keyword? refs)))]
    (if-not (some #{:lane/lasers} refs)
      refs
      (vec (distinct (mapcat #(if (= :lane/lasers %) (every-laser-rows lasers) [%]) refs))))))

(defn became-rows
  "The rows Every laser became in grid-rows, for the window's note; nil
   when refs don't hold it."
  [refs lasers]
  (when (some #{:lane/lasers} refs)
    (let [own (set refs)]
      (filterv #(not (contains? own %)) (grid-rows refs lasers)))))

(defn as-grid
  "params as a step grid: a grid, or one that was, keeps its steps; another
   pattern gets rows from its zones and 8 steps of its style, so it plays the
   same; a style a grid can't copy starts as Alternate."
  [params lasers]
  (cond
    (grid? params) (normalize params)
    (pos? (length params)) (normalize (assoc params :style :steps))
    :else
    (let [style (:style params)
          from (if (contains? #{:alternate :chase :ping-pong :random} style) style :alternate)]
      (-> (assoc params :zones (grid-rows (:zones params) lasers))
          (from-style from new-length)
          (assoc :style :steps :follow-pads? false)))))

(defn copy
  "What Copy keeps of a grid: {:zones (its rows) :steps}."
  [params]
  (let [p (normalize params)]
    {:zones (:zones p) :steps (:steps p)}))

(defn paste
  "clip pasted into params: its missing rows added at the bottom, its steps
   lighting each ref where it did, its length; the other rows go dark."
  [params {clip-rows :zones clip-steps :steps}]
  (if (and (sequential? clip-steps) (seq clip-steps))
    (let [rs (rows params)
          added (into rs (comp (filter row-ref?) (remove (set rs))) clip-rows)]
      (normalize (assoc params :zones added :steps (vec (take max-length clip-steps)))))
    params))

(defn cell-at
  "The [row step] at (x, y) of a grid of rows × len cells, each cell-w ×
   cell-h, (0, 0) its top-left corner; nil outside."
  [x y cell-w cell-h rows len]
  (when (and (number? x) (number? y) (number? cell-w) (number? cell-h)
             (pos? cell-w) (pos? cell-h) (>= x 0) (>= y 0))
    (let [step (long (Math/floor (/ (double x) (double cell-w))))
          row (long (Math/floor (/ (double y) (double cell-h))))]
      (when (and (< row (long rows)) (< step (long len)))
        [row step]))))

(defn line-cells
  "The cells from cell from to cell to, both included, one step at a time
   (so a quick drag paints every cell it crosses); just to without from."
  [from [r1 s1 :as to]]
  (if-let [[r0 s0] from]
    (let [n (max (Math/abs (long (- r1 r0))) (Math/abs (long (- s1 s0))))]
      (if (zero? n)
        [to]
        (vec (distinct (for [i (range (inc n))]
                         [(Math/round (double (+ r0 (/ (* (- r1 r0) i) n))))
                          (Math/round (double (+ s0 (/ (* (- s1 s0) i) n))))])))))
    [to]))
