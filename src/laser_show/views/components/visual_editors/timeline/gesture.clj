(ns laser-show.views.components.visual-editors.timeline.gesture
  "Pure gesture state machine for the timeline canvas, so drag logic can be
   tested without JavaFX.
   
   A gesture starts on mouse press over a clip, a clip edge, the loop brace or
   an empty lane, follows the pointer, and on release yields at most one edit
   op (see laser-show.timeline.model/apply-op) and/or a selection change.
   Nothing is dispatched while dragging: the canvas renders (preview cue
   gesture) instead.
   
   Take lanes, ranges and comping follow
   plans/2026-12-02-performance-recording/03-takes-and-comping.md@e842569c §8.10.
   Automation lanes (C-4 of docs/RECORDED_SHOWS.md) follow Ableton's
   breakpoint editing, plans/2026-12-04-param-automation/00-overview.md
   §7.12, as start's docstring says; a press on an envelope row's
   grey part starts nothing. In draw mode (the view's :draw-mode?) a drag
   on a lane draws instead (§4 P2): the pointer's samples, a stroke going
   back over itself overwriting what it crosses, thinned
   (timeline.replay/thin) into one :draw edit.
   
   Pointer maps: {:x :y :shift? :shortcut? :alt? :click-count} in canvas
                 pixels.
   View maps:    a layout viewport ({:zoom :scroll-beat :scroll-y ...}) plus
                 :rows (layout/rows), :selection, :snap (the editor's
                 {:enabled? :value}), :draw-mode? and :auto-selection (the
                 time selection, {:lanes :start :end}).
   Hits:         layout/hit-test results."
  (:refer-clojure :exclude [update])
  (:require [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.takes :as takes]))

(def drag-threshold-px
  "Movement below this is a click, not a drag."
  3.0)

(defn- row-at
  [view y]
  (layout/row-at (:rows view) view y))

(defn- moved? [{:keys [origin]} {:keys [x y]}]
  (>= (Math/hypot (- (double x) (double (:x origin)))
                  (- (double y) (double (:y origin))))
      drag-threshold-px))

(defn- range-start
  [base hit pointer view]
  (let [row (:row hit)
        lane? (= :take (:kind row))]
    (assoc base
           :kind :range
           :track-id (if lane? (:track-id row) (:id row))
           :take-id (when lane? (:take-id row))
           :anchor (max 0.0 (layout/x->beat view (:x pointer))))))

(defn- point-target
  [row item]
  (if (= :envelope (:kind row))
    {:op {:op :set-envelope :clip-id (:clip-id row) :effect-instance-id (:effect-id row) :param-key (:key row)}
     :origin (double (:origin row)) :points (:points row) :lit (:lit row)}
    {:op {:op :set-automation-points :clip-id (:id item)}
     :origin (takes/origin item) :points (:points item)
     :lit [(double (model/clip-start item)) (double (model/clip-end item))]}))

(defn- lane-target
  [row beat]
  (if (= :envelope (:kind row))
    (point-target row nil)
    (when-let [item (automation/governing (:clips row) beat)]
      (point-target row item))))

(defn- snapped
  [view beat no-snap?]
  (if no-snap? (double beat) (model/snap beat (:snap view))))

(defn- in-selection?
  [view row beat]
  (let [{:keys [lanes start end]} (:auto-selection view)]
    (boolean (and (some #{(layout/lane-id row)} lanes) (<= (double start) (double beat) (double end))))))

(defn- selection-targets
  [view]
  (let [{:keys [lanes start end]} (:auto-selection view)]
    (into []
          (keep (fn [lane]
                  (when-let [row (u/seek #(= lane (layout/lane-id %)) (:rows view))]
                    (when-let [{:keys [origin] :as t} (lane-target row start)]
                      (assoc t :span [(- (double start) (double origin)) (- (double end) (double origin))])))))
          lanes)))

(defn- axis-px
  [row]
  (- (double (:h row)) (* 2.0 (double (:clip-inset-y layout/metrics)))))

(defn- lane-common
  [base row target view]
  (assoc base :spec (:spec row) :target (:op target) :curve-origin (double (:origin target))
         :axis (axis-px row) :zoom (double (:zoom view))))

(defn- draw-start
  [base hit row item {:keys [y shortcut?]} view]
  (let [{:keys [op origin] :as target} (point-target row item)
        i (:point hit)
        b0 (- (layout/x->beat view (:x (:origin base))) origin)
        common (assoc (lane-common base row target view)
                      :row row :last-beat b0 :samples (sorted-map b0 (layout/y-value view row y)))]
    (if (some? i)
      (assoc common :kind :point :op (assoc op :edit :remove :index i))
      (assoc common :kind :add-point
             :op (assoc op :edit :add :point [(- (snapped view (:beat hit) shortcut?) origin) (layout/y-value view row y)])))))

(defn- point-press
  [base hit row item view]
  (let [{:keys [op origin points] :as target} (point-target row item)
        i (:point hit)
        [b v] (nth points i)
        beat (+ (double origin) (double b))]
    (cond-> (assoc (lane-common base row target view)
                   :kind :point :index i :point [beat (double v)] :value (double v)
                   :others (into [] (comp (keep-indexed (fn [j p] (when (not= j i) p))) (map #(+ (double origin) (double (nth % 0))))) points)
                   :op (assoc op :edit :remove :index i))
      (in-selection? view row beat) (assoc :span-targets (selection-targets view) :anchor beat :edges? false))))

(defn- add-press
  [base row item beat v view]
  (let [{:keys [op origin points] :as target} (point-target row item)]
    (assoc (lane-common base row target view)
           :kind :add-point :point [(double beat) (double v)] :value (double v)
           :others (mapv #(+ (double origin) (double (nth % 0))) points)
           :op (assoc op :edit :add :point [(- (double beat) (double origin)) (double v)]))))

(defn- segment-span
  [target i]
  (let [{:keys [origin points lit]} target
        n (count points)
        at (fn [j] (+ (double origin) (double (nth (nth points j) 0))))
        i (long i)]
    [(if (neg? i) (double (first lit)) (at i))
     (if (>= (inc i) n) (double (second lit)) (at (inc i)))]))

(defn- segment-press
  [base hit row item {:keys [x]} view]
  (let [{:keys [origin points] :as target} (point-target row item)
        i (long (or (:segment hit) (:near-segment hit)))
        n (count points)
        beat (layout/x->beat view x)
        [s0 s1] (segment-span target i)
        ends (when (pos? n) [(max 0 i) (min (inc i) (dec n))])
        own (when ends (mapv #(double (nth (nth points %) 0)) ends))
        nearest (when ends (apply min-key #(Math/abs (- (+ (double origin) (double (nth (nth points %) 0))) (double beat))) ends))
        common (assoc (lane-common base row target view)
                      :kind :segment
                      :selects {:lanes [(layout/lane-id row)] :start (max 0.0 (double s0)) :end (double s1)}
                      :value (when nearest (double (nth (nth points nearest) 1))))]
    (cond
      (in-selection? view row beat)
      (assoc common :span-targets (selection-targets view) :anchor (double (:start (:auto-selection view))) :edges? true)

      own
      (assoc common :span-targets [(assoc target :span own)] :anchor (+ (double origin) (double (first own))) :edges? false)

      :else common)))

(defn- time-select-start
  [base hit row view clear-selection?]
  (assoc base :kind :time-select
         :anchor (max 0.0 (double (layout/x->beat view (:x (:origin base)))))
         :origin-row (:row-idx hit)
         :lane (layout/lane-id row)
         :clear-selection? clear-selection?))

(defn- lane-start
  [base hit row item {:keys [shift? click-count] :as pointer} view]
  (let [double? (and (some? click-count) (>= (long click-count) 2))
        beat (layout/x->beat view (:x pointer))]
    (cond
      (:draw-mode? view) (draw-start base hit row item pointer view)
      (some? (:point hit)) (when-not double? (point-press base hit row item view))
      (and (some? (:segment hit)) (not shift?))
      (when-not double?
        (let [{:keys [origin points]} (point-target row item)
              b (snapped view beat (:shortcut? pointer))
              v (if (seq points) (curves/value-at points (- b (double origin))) (:static row))]
          (add-press base row item b v view)))
      double? (add-press base row item (snapped view beat (:shortcut? pointer)) (layout/y-value view row (:y pointer)) view)
      (or (some? (:near-segment hit)) (some? (:segment hit))) (segment-press base hit row item pointer view)
      :else (time-select-start base hit row view false))))

(defn- curve-lane-item
  [hit selection]
  (let [row (:row hit)]
    (when (and (= :lane (:type hit)) (:curve row) (= 1 (count selection))
               (some #(contains? selection (:id %)) (:clips row)))
      (or (:curve-item hit) (automation/governing (:clips row) (:beat hit))))))

(defn start
  "Begin a gesture for a press. hit is the layout/hit-test result.
   Returns a gesture, or nil when the press doesn't start one.
   
   Pressing a clip that's already selected (no modifiers) keeps the selection
   so several clips can be dragged; the click collapses it on release.
   Otherwise :press-select is the selection to apply right away.
   
   A take row's background starts a range on that lane, and so does Alt on
   a track row's background (its main lane) or on a clip of a track or
   take row (that row's lane); a folder row or a curve track's row never
   does. A press on a take row's clip carries :lane {:track-id :take-id},
   for its click.

   On an automation lane (an envelope row's lit span, a curve track's row
   outside its items while one of them is the sole selection, and that
   item's body; plan §7.12) a press follows Ableton's breakpoint editing
   (pointer :click-count 2 is a double-click):
   - on a point, :point: a click removes it, a drag moves it, or every
     point of the time selection (the view's :auto-selection) when it is
     in it;
   - on the line, :add-point: a click adds a point there, a drag moves
     the point it adds; a double-click on a point or the line, nothing;
   - near the line, or Shift on it, :segment: a click selects its span in
     time, a drag moves it, or the time selection's block when the press
     is in it (a jump put at each edge);
   - elsewhere, a double-click adds a point at the pointer; a press
     starts :time-select, a drag selecting time on every lane it crosses
     and a click clearing it (with Shift, extending it to there).
   A curve track's row with no such item takes :time-select too.
   Dragging, Shift locks the axis the pointer went further on and moves
   the value a quarter as far; the shortcut skips the snap; a point snaps
   to a neighbour's beat within :point-px."
  [hit {:keys [shift? shortcut? alt?] :as pointer} cue view]
  (let [base {:origin (select-keys pointer [:x :y]) :pointer pointer}
        selection (:selection view)
        row (:row hit)
        row-kind (:kind row)]
    (cond
      (= :envelope (:type hit))
      (when (:lit? hit) (lane-start base hit row nil pointer view))

      (and (= :clip (:type hit)) (some? (:point hit)))
      (lane-start base hit row (:clip hit) pointer view)

      (curve-lane-item hit selection)
      (lane-start base hit row (curve-lane-item hit selection) pointer view)

      (and (= :clip (:type hit)) (= :center (:edge hit)) (:curve row) (= #{(:id (:clip hit))} selection))
      (lane-start base hit row (:clip hit) pointer view)

      (and (= :lane (:type hit)) (:curve row))
      (time-select-start base hit row view (not (or shift? shortcut?)))

      (and (= :lane (:type hit)) (= :take row-kind))
      (range-start base hit pointer view)

      (and alt? (#{:lane :clip} (:type hit)) (#{:track :take} row-kind) (not (:curve row)))
      (range-start base hit pointer view)

      :else
      (case (:type hit)
        :clip
        (let [{:keys [clip edge row-idx]} hit
              item clip
              id (:id item)
              selected? (contains? selection id)]
          (merge base
                 (when (= :take row-kind)
                   {:lane {:track-id (:track-id row) :take-id (:take-id row)}})
                 {:clip-id id
                  :origin-row row-idx
                  :press-select (cond
                                  shortcut? {:ids [id] :mode :toggle}
                                  shift? {:ids [id] :mode :add}
                                  selected? nil
                                  :else {:ids [id] :mode :replace})
                  :collapse-on-click? (and selected? (not shift?) (not shortcut?))}
                 (case edge
                   :left {:kind :trim-start :original (model/clip-start item)}
                   :right {:kind :trim-end :original (model/clip-end item)}
                   {:kind :move
                    :clip-ids (if (or selected? shift? shortcut?)
                                (conj selection id)
                                #{id})})))

        :loop
        (let [[ls le] (model/loop-brace cue)]
          (merge base
                 (case (:edge hit)
                   :left {:kind :loop-trim-start :original ls}
                   :right {:kind :loop-trim-end :original le}
                   {:kind :loop-move :original ls})))

        (:lane :empty)
        (assoc base :kind :marquee :additive? (boolean (or shift? shortcut?)))

        :ruler
        (assoc base :kind :scrub :beat (max 0.0 (double (:beat hit))))

        :end
        (assoc base :kind :end :original (:beat hit))

        nil))))

(defn- marquee-ids
  [{:keys [origin]} {:keys [x y]} view]
  (let [[b0 b1] (sort [(layout/x->beat view (:x origin)) (layout/x->beat view x)])
        [y0 y1] (sort [(double (:y origin)) (double y)])
        rows (:rows view)
        first-row (or (first (row-at view (max y0 (:ruler-h layout/metrics)))) 0)
        last-row (or (first (row-at view y1)) (dec (count rows)))]
    (into #{}
          (comp (mapcat #(:clips (nth rows % nil)))
                (filter (fn [c]
                          (let [s (double (model/clip-start c))
                                e (double (model/clip-end c))]
                            (and (< s b1) (> e b0)))))
                (map :id))
          (range first-row (inc last-row)))))

(defn- lane-delta
  [g {:keys [x y shift?]}]
  (let [dx (- (double x) (double (get-in g [:origin :x])))
        dy (- (double (get-in g [:origin :y])) (double y))
        [dx dy] (if shift? (if (> (Math/abs dx) (Math/abs dy)) [dx 0.0] [0.0 dy]) [dx dy])]
    [(/ dx (double (:zoom g))) (cond-> (/ dy (double (:axis g))) shift? (* 0.25))]))

(defn- moved-beat
  [g view beat shortcut?]
  (let [beat (double beat)
        near (when (seq (:others g)) (apply min-key #(Math/abs (- (double %) beat)) (:others g)))]
    (if (and near (<= (* (Math/abs (- (double near) beat)) (double (:zoom g))) (double (:point-px layout/metrics))))
      (double near)
      (snapped view beat shortcut?))))

(defn- span-op
  [targets by edges?]
  (let [edits (mapv (fn [{:keys [op span]}]
                      (cond-> (assoc op :edit :move-span :span span :by by) edges? (assoc :edges? true)))
                    targets)]
    (if (= 1 (count edits)) (first edits) {:op :edit-automation :edits edits})))

(defn- span-step
  [g pointer view db dv]
  (let [a (double (:anchor g))
        db (- (snapped view (+ a (double db)) (:shortcut? pointer)) a)]
    [db (span-op (:span-targets g) [db dv] (:edges? g))]))

(defn- point-step
  [g pointer view]
  (let [[db dv] (lane-delta g pointer)
        [b v] (:point g)
        v' (Math/clamp (+ (double v) (double dv)) 0.0 1.0)]
    (if (:span-targets g)
      (let [[db op] (span-step g pointer view db dv)]
        (assoc g :value v' :guide-beat (+ (double b) (double db)) :op op))
      (let [beat (moved-beat g view (+ (double b) (double db)) (:shortcut? pointer))
            p [(- beat (double (:curve-origin g))) v']]
        (assoc g :value v' :guide-beat beat
               :op (if (= :add-point (:kind g))
                     (assoc (:target g) :edit :add :point p)
                     (assoc (:target g) :edit :move :index (:index g) :point p)))))))

(defn- segment-step
  [g pointer view]
  (let [[db dv] (lane-delta g pointer)]
    (if (:span-targets g)
      (let [[_ op] (span-step g pointer view db dv)]
        (cond-> (assoc g :op op)
          (:value g) (assoc :shown-value (Math/clamp (+ (double (:value g)) (double dv)) 0.0 1.0))))
      (assoc g :op nil))))

(defn- time-select-step
  [g {:keys [x y]} view]
  (let [rows (:rows view)
        b (max 0.0 (layout/x->beat view x))
        a (double (:anchor g))
        i0 (long (:origin-row g))
        i1 (long (or (first (row-at view y)) (if (< (double y) (double (:ruler-h layout/metrics))) 0 (dec (count rows)))))
        lanes (into [] (keep layout/lane-id) (subvec (vec rows) (min i0 i1) (inc (max i0 i1))))]
    (assoc g :selecting {:lanes lanes :start (min a b) :end (max a b)})))

(defn- swept
  [samples a b v]
  (let [lo (min (double a) (double b))
        hi (max (double a) (double b))]
    (assoc (reduce dissoc samples (map key (subseq samples > lo < hi))) (double b) v)))

(defn- draw-step
  [g pointer view]
  (let [b (- (layout/x->beat view (:x pointer)) (double (:curve-origin g)))
        samples (swept (:samples g) (:last-beat g) b (layout/y-value view (:row g) (:y pointer)))]
    (assoc g :samples samples :last-beat b
           :op (assoc (:target g) :edit :draw :points (replay/thin (mapv vec samples) replay/thin-epsilon)))))

(defn update
  "Follow the pointer. Sets :moved? once past the drag threshold and :op to
   the edit releasing now would commit. Shift held = no snapping, but on
   an automation lane (start's docstring)."
  [gesture {:keys [x shift?] :as pointer} _cue view]
  (when gesture
    (if (= :scrub (:kind gesture))
      (assoc gesture :pointer pointer :moved? true
             :beat (max 0.0 (layout/x->beat view x)))
    (let [moved (or (:moved? gesture) (moved? gesture pointer))
          delta (/ (- (double x) (double (get-in gesture [:origin :x]))) (double (:zoom view)))
          snap? (not shift?)
          g (assoc gesture :pointer pointer :moved? moved)]
      (if-not moved
        g
        (case (:kind g)
          :move
          (let [[row-idx row] (row-at view (:y pointer))
                from (nth (:rows view) (:origin-row g) nil)
                land (when (and (= 1 (count (:clip-ids g)))
                                (some? row-idx)
                                (not= row-idx (:origin-row g))
                                (not (:curve row))
                                (not (:curve from)))
                       (case (:kind row)
                         :track {:to-track (:id row)}
                         :take {:to-track (:track-id row) :to-take (:take-id row)}
                         nil))]
            (assoc g :op (merge {:op :move-clips :clip-ids (:clip-ids g) :anchor-id (:clip-id g)
                                 :delta delta :snap? snap?}
                                land)))
          :trim-start (assoc g :op {:op :trim-start :clip-id (:clip-id g) :to (+ (:original g) delta) :snap? snap?})
          :trim-end (assoc g :op {:op :trim-end :clip-id (:clip-id g) :to (+ (:original g) delta) :snap? snap?})
          :loop-move (assoc g :op {:op :move-loop :delta delta :snap? snap?})
          :loop-trim-start (assoc g :op {:op :trim-loop-start :to (+ (:original g) delta) :snap? snap?})
          :loop-trim-end (assoc g :op {:op :trim-loop-end :to (+ (:original g) delta) :snap? snap?})
          :end (assoc g :op {:op :set-length :beats (max model/min-clip-length (+ (:original g) delta)) :snap? snap?})
          (:point :add-point) (if (:samples g) (draw-step g pointer view) (point-step g pointer view))
          :segment (segment-step g pointer view)
          :time-select (time-select-step g pointer view)
          :marquee (assoc g :marquee-ids (marquee-ids g pointer view))
          :range (let [b (max 0.0 (layout/x->beat view x))
                       a (double (:anchor g))]
                   (assoc g :range {:track-id (:track-id g) :take-id (:take-id g)
                                    :start (min a b) :end (max a b)}))
          g))))))

(defn finish
  "End the gesture on release. Returns {:op op} for an edit, {:select {...}}
   for a selection change, {:seek beat} for a scrub, {:select-range {:track-id
   :take-id :start :end :snap?}} for a range dragged, {:lane-click {:track-id
   :take-id :beat}} for a click on a take row's background,
   {:clip-lane-click {:track-id :take-id}} (with any :select) for one on
   its clip, {:select-automation {:lanes :start :end :snap? :extend?}} for
   a time selection made, a segment clicked or a Shift-click on a lane,
   {:auto-click {:beat :clear-selection?}} for a click on a lane's
   background, or nil for nothing to do."
  [gesture]
  (when gesture
    (cond
      (= :scrub (:kind gesture))
      {:seek (:beat gesture)}

      (= :range (:kind gesture))
      (cond
        (and (:moved? gesture) (:range gesture))
        {:select-range (assoc (:range gesture) :snap? (not (get-in gesture [:pointer :shift?])))}

        (:take-id gesture)
        {:lane-click {:track-id (:track-id gesture) :take-id (:take-id gesture) :beat (:anchor gesture)}}

        :else nil)

      (#{:point :add-point} (:kind gesture))
      (when-let [op (:op gesture)] {:op op})

      (= :segment (:kind gesture))
      (if (:moved? gesture)
        (when-let [op (:op gesture)] {:op op})
        {:select-automation (assoc (:selects gesture) :snap? false)})

      (= :time-select (:kind gesture))
      (let [{:keys [shift? shortcut?]} (:pointer gesture)
            a (:anchor gesture)]
        (cond
          (:moved? gesture) (when-let [sel (:selecting gesture)] {:select-automation (assoc sel :snap? (not shortcut?))})
          shift? {:select-automation {:lanes [(:lane gesture)] :start a :end a :snap? (not shortcut?) :extend? true}}
          :else {:auto-click {:beat a :clear-selection? (:clear-selection? gesture)}}))

      (and (not (:moved? gesture)) (:click-op gesture))
      {:op (:click-op gesture)}

      (and (:moved? gesture) (= :marquee (:kind gesture)))
      {:select {:ids (vec (:marquee-ids gesture))
                :mode (if (:additive? gesture) :add :replace)}}

      (and (:moved? gesture) (:op gesture))
      (cond-> {:op (:op gesture)}
        (:to-track (:op gesture)) (assoc :select-track (:to-track (:op gesture))))

      (and (not (:moved? gesture)) (:lane gesture))
      (cond-> {:clip-lane-click (:lane gesture)}
        (:collapse-on-click? gesture) (assoc :select {:ids [(:clip-id gesture)] :mode :replace}))

      (:collapse-on-click? gesture)
      {:select {:ids [(:clip-id gesture)] :mode :replace}}

      :else nil)))

(defn preview
  "The cue as it would be if the gesture were released now, its loop kept
   inside it as the commit keeps it (model/loop-inside)."
  [cue gesture opts]
  (if-let [op (and (:moved? gesture) (:op gesture))]
    (model/loop-inside cue (model/apply-op cue op opts))
    cue))

(defn marquee-rect
  "[x y w h] of the marquee being dragged, or nil."
  [gesture]
  (when (and (= :marquee (:kind gesture)) (:moved? gesture))
    (let [{x0 :x y0 :y} (:origin gesture)
          {x1 :x y1 :y} (:pointer gesture)]
      [(min x0 x1) (min y0 y1) (Math/abs (double (- x1 x0))) (Math/abs (double (- y1 y0)))])))
