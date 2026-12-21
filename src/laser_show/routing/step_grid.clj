(ns laser-show.routing.step-grid
  "The step grid: a cue's target steps (routing.target-steps), its :rows the
   rows and its :steps the refs lit on each step ([] a rest). Pure: each edit
   takes and returns the steps in normal form (a step names only rows, each
   once, in row order), unchanged when it can't apply."
  (:require [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.targets :as targets]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def new-length "A new grid's length, at 2 steps a beat a bar of eighths." 8)

(defn rows
  "A grid's rows, top to bottom: its :rows, each once (targets/steps-rows)."
  [params]
  (targets/steps-rows params))

(defn- steps
  [params]
  (mapv #(if (sequential? %) (vec %) []) (target-steps/grid-steps params)))

(defn length
  "How many steps a grid has."
  [params]
  (count (target-steps/grid-steps params)))

(defn fit-cursor
  "The cursor [row step] moved inside the grid params is, as longs; a nil
   row or step is 0."
  [params [r s]]
  (let [last-row (max 0 (dec (count (rows params))))
        last-step (max 0 (dec (long (length params))))]
    [(max 0 (min last-row (long (or r 0))))
     (max 0 (min last-step (long (or s 0))))]))

(defn normalize
  "params with its rows once each and each step only rows, once each, in
   row order."
  [params]
  (let [rs (rows params)]
    (assoc params
           :rows rs
           :steps (mapv #(target-steps/in-row-order rs %) (steps params)))))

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
   each cell it crosses."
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
  "The grid n steps long, from 1 to 64: longer adds rests at the
   end, shorter cuts the end."
  [params n]
  (if (number? n)
    (let [n (max (long target-steps/min-length) (min (long target-steps/max-length) (long n)))
          ss (steps params)
          l (count ss)]
      (normalize (assoc params :steps (if (<= n l) (subvec ss 0 n) (into ss (repeat (- n l) []))))))
    params))

(defn next-row
  "The row + Row adds: the first of Left, Right, then each of lasers' own
   group (E's ids, in rig order) that isn't a row yet; nil when every one
   is."
  [params lasers]
  (let [used (set (rows params))]
    (first (remove used (into [:auto/left :auto/right] (map rig/laser-ref) lasers)))))

(defn add-row
  "ref as a new row at the bottom, unlit; refused for a row already there
   and for a ref that isn't a keyword."
  [params ref]
  (if (and (keyword? ref) (not (some #{ref} (rows params))))
    (normalize (assoc params :rows (conj (rows params) ref)))
    params))

(defn remove-row
  "ref's row gone, and out of every step."
  [params ref]
  (if (some #{ref} (rows params))
    (normalize (assoc params :rows (filterv #(not= ref %) (rows params))))
    params))

(defn replace-row
  "Row old as new, in its place, every step that lit old lighting new;
   refused when old is no row, or new is a row already or isn't a keyword."
  [params old new]
  (let [rs (rows params)]
    (if (and (some #{old} rs) (keyword? new) (not (some #{new} rs)))
      (let [swap #(if (= old %) new %)]
        (normalize (assoc params
                          :rows (mapv swap rs)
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
          (normalize (assoc params :rows (u/insert-at (u/remove-at rs i) j ref))))))))

(defn fill-row
  "ref's row lit on every every-th step from the first (every 1, 2 or 4:
   Fill every step, Every 2nd, Every 4th), and unlit on the others."
  [params ref every]
  (if (and (some #{ref} (rows params)) (pos-int? every))
    (normalize (assoc params :steps (vec (map-indexed (fn [k s]
                                                         (let [s (filterv #(not= ref %) s)]
                                                           (if (zero? (long (mod k every))) (conj s ref) s)))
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

(defn from-style
  "params with n steps of style over its rows (target-steps/fill)."
  [params style n]
  (normalize (assoc params :steps (:steps (target-steps/fill (assoc params :rows (rows params)) style n)))))

(defn from-target
  "A cue's new steps, from its own target t: t's refs as the rows when it
   names 2 or more, else target-steps/defaults' rows; new-length steps of
   Alternate at 2 steps a beat."
  [t]
  (let [t (targets/normalize-target t)]
    (from-style (assoc target-steps/defaults
                       :rows (if (vector? t) t (:rows target-steps/defaults))
                       :rate 2.0)
                :alternate new-length)))

(defn copy
  "What Copy keeps of a grid: {:rows :steps}."
  [params]
  (let [p (normalize params)]
    {:rows (:rows p) :steps (:steps p)}))

(defn paste
  "clip pasted into params: its missing rows added at the bottom, its steps
   lighting each ref where it did, its length; the other rows go dark."
  [params {clip-rows :rows clip-steps :steps}]
  (if (and (sequential? clip-steps) (seq clip-steps))
    (let [rs (rows params)
          added (into rs (comp (filter keyword?) (remove (set rs))) clip-rows)]
      (normalize (assoc params :rows added :steps (vec (take target-steps/max-length clip-steps)))))
    params))

(defn cell-at
  "The [row step] at (x, y) of a grid of rows × len cells, each cell-w ×
   cell-h, (0, 0) its top-left corner; nil outside."
  [x y cell-w cell-h rows len]
  (when (and (number? x) (number? y) (number? cell-w) (number? cell-h)
             (pos? (double cell-w)) (pos? (double cell-h)) (>= (double x) 0.0) (>= (double y) 0.0))
    (let [step (long (Math/floor (/ (double x) (double cell-w))))
          row (long (Math/floor (/ (double y) (double cell-h))))]
      (when (and (< row (long rows)) (< step (long len)))
        [row step]))))

(defn line-cells
  "The cells from cell from to cell to, both included, one step at a time
   (so a quick drag paints every cell it crosses); just to without from."
  [from [r1 s1 :as to]]
  (if-let [[r0 s0] from]
    (let [r0 (long r0) s0 (long s0) r1 (long r1) s1 (long s1)
          n (max (Math/abs (- r1 r0)) (Math/abs (- s1 s0)))]
      (if (zero? n)
        [to]
        (vec (distinct (for [i (range (inc n))]
                         [(Math/round (+ r0 (/ (double (* (- r1 r0) (long i))) n)))
                          (Math/round (+ s0 (/ (double (* (- s1 s0) (long i))) n)))])))))
    [to]))
