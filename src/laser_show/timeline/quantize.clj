(ns laser-show.timeline.quantize
  "Quantize's maths, grids and settings (plans/2026-12-02-performance-
   recording/01-quantize.md §4, §7). Beats in, beats out: nothing here
   touches an item, so model, the handlers and the views can all require it.
   model/quantize-items moves the items."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(def ^:private eps 1e-9)

(def grid-choices
  "The grids Quantize offers, triplets included (Live's Quantize has them;
   the snap combo doesn't)."
  [{:label "1 bar" :beats 4.0}
   {:label "1/2" :beats 2.0}
   {:label "1/4" :beats 1.0}
   {:label "1/8" :beats 0.5}
   {:label "1/8T" :beats (/ 1.0 3)}
   {:label "1/16" :beats 0.25}
   {:label "1/16T" :beats (/ 1.0 6)}
   {:label "1/32" :beats 0.125}])

(def default-settings
  "[:ui :timeline-prefs :quantize] before any change. :grid :current is the
   editor's snap value; :record nil is Record Quantization off."
  {:grid :current :amount 1.0 :starts? true :ends? false :record nil})

(defn- positive? [x]
  (let [x (cue-timing/finite x)]
    (boolean (and x (pos? (double x))))))

(defn clamp-amount
  "A saved or asked-for quantize :amount as it is used: clamped to [0, 1],
   or 1.0 when it isn't a finite number."
  ^double [x]
  (if-let [a (cue-timing/finite x)]
    (Math/clamp (double a) 0.0 1.0)
    1.0))

(defn normalize-settings
  "m over default-settings: a :grid that isn't a positive number is
   :current, :amount is clamped to [0, 1], :record that isn't a positive
   number is nil (Off), and :starts? and :ends? are booleans."
  [m]
  (let [{:keys [grid amount starts? ends? record]} (merge default-settings m)]
    {:grid (if (positive? grid) (double grid) :current)
     :amount (clamp-amount amount)
     :starts? (boolean starts?)
     :ends? (boolean ends?)
     :record (when (positive? record) (double record))}))

(defn resolve-grid
  "The grid in beats: :current is snap-value, whether or not snap is on."
  [grid snap-value]
  (if (= :current grid) (double snap-value) (double grid)))

(defn grid-label
  "A choice's label for beats, within 1e-9; else beats as the snap combo
   writes a value it has no name for."
  [beats]
  (let [b (double beats)]
    (or (some #(when (< (Math/abs (- b (double (:beats %)))) eps) (:label %)) grid-choices)
        (format "%.3g" b))))

(defn grid-line
  "The multiple of grid nearest beat; a half goes up, as a snapped drag's."
  ^double [beat grid]
  (let [g (double grid)]
    (* (double (Math/round (/ (double beat) g))) g)))

(defn quantize-beat
  "beat moved amount of the way to its grid line. At amount 1 it is the
   line itself, so a second run finds it there."
  ^double [beat {:keys [grid amount]}]
  (let [b (double beat)
        a (double (or amount 1.0))
        q (grid-line b grid)]
    (if (== 1.0 a) q (+ b (* a (- q b))))))

(defn- next-line
  "The first line of grid after beat, beat within 1e-9 of a line counting
   as on it."
  ^double [beat grid]
  (let [g (double grid)]
    (* (inc (Math/floor (/ (+ (double beat) eps) g))) g)))

(defn pass-start
  "Record Quantization's start for a start played in pass (01 §7): its line
   when that is inside the pass; one loop length back from a line on or
   past the end of a pass that covered the whole loop; else as played."
  ^double [start grid {[s e] :span loop? :loop?}]
  (let [b (double start)
        s (double s)
        e (double e)
        q (grid-line b grid)]
    (cond
      (and (>= q (- s eps)) (< q (- e eps))) (max s q)
      (and loop? (>= q (- e eps)))
      (let [w (max s (- q (- e s)))] (if (< w (- e eps)) w b))
      :else b)))

(defn quantize-span
  "[start′ end′] for the span [start end] by opts {:grid :amount :starts?
   :ends? :pass}. A start keeps the span's length unless :ends?; an end
   that would land on or before start′ goes toward the next line after it.
   With :pass only the start moves, at amount 1 (pass-start)."
  [[start end] {:keys [grid starts? ends? pass] :as opts}]
  (let [start (double start)
        end (double end)
        length (- end start)]
    (if pass
      (let [s' (pass-start start grid pass)] [s' (+ s' length)])
      (let [s' (if starts? (max 0.0 (quantize-beat start opts)) start)
            e' (if ends?
                 (let [a (double (or (:amount opts) 1.0))
                       q (grid-line end grid)
                       target (if (> q (+ s' eps)) q (next-line s' grid))]
                   (if (== 1.0 a) target (+ end (* a (- target end)))))
                 (if starts? (+ s' length) end))]
        [s' e']))))
