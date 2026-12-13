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
   Automation points (C-4 of docs/RECORDED_SHOWS.md) follow
   plans/2026-12-04-param-automation/00-overview.md §7.8: a press on a
   point of a clip envelope's row, or of the curve item that is the sole
   selection, starts :point (a click removes it, a drag moves it); one on
   the lit span of an envelope row, or on a curve row outside its items
   while one of them is the sole selection, starts :add-point (a click
   adds one; a drag, nothing); a click on that item's body adds one too,
   while a drag moves it; one on an envelope row's grey part starts
   nothing. In draw mode (the view's :draw-mode?) a drag from any of
   those presses draws instead (§4 P2): the pointer's samples, a stroke
   going back over itself overwriting what it crosses, thinned
   (timeline.replay/thin) into one :draw edit.
   
   Pointer maps: {:x :y :shift? :shortcut? :alt?} in canvas pixels.
   View maps:    a layout viewport ({:zoom :scroll-beat :scroll-y ...}) plus
                 :rows (layout/rows), :selection, :snap (the editor's
                 {:enabled? :value}) and :draw-mode?.
   Hits:         layout/hit-test results."
  (:refer-clojure :exclude [update])
  (:require [laser-show.timeline.automation :as automation]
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
     :origin (double (:origin row)) :points (:points row)}
    {:op {:op :set-automation-points :clip-id (:id item)}
     :origin (takes/origin item) :points (:points item)}))

(defn- snapped
  [view beat shift?]
  (if shift? (double beat) (model/snap beat (:snap view))))

(defn- point-start
  [base hit row item {:keys [shift? y]} view]
  (let [{:keys [op origin points]} (point-target row item)
        i (:point hit)
        b0 (- (layout/x->beat view (:x (:origin base))) origin)
        common (cond-> (assoc base :spec (:spec row) :target op :curve-origin origin
                              :axis (- (double (:h row)) (* 2.0 (double (:clip-inset-y layout/metrics)))))
                 (:draw-mode? view) (assoc :row row :last-beat b0 :samples (sorted-map b0 (layout/y-value view row y))))]
    (if (some? i)
      (let [[b v] (nth points i)]
        (assoc common :kind :point :index i :point [(+ origin (double b)) (double v)]
               :op (assoc op :edit :remove :index i)))
      (let [beat (snapped view (:beat hit) shift?)]
        (assoc common :kind :add-point
               :op (assoc op :edit :add :point [(- beat origin) (layout/y-value view row y)]))))))

(defn- curve-add?
  [hit selection]
  (let [row (:row hit)]
    (and (= :lane (:type hit)) (:curve row) (= 1 (count selection))
         (some #(contains? selection (:id %)) (:clips row)))))

(defn start
  "Begin a gesture for a press. hit is the layout/hit-test result.
   Returns a gesture, or nil when the press doesn't start one.
   
   Pressing a clip that's already selected (no modifiers) keeps the selection
   so several clips can be dragged; the click collapses it on release.
   Otherwise :press-select is the selection to apply right away.
   
   A take row's background starts a range on that lane, and so does Alt on
   a track row's background (its main lane) or on a clip of a track or
   take row (that row's lane); a folder row never does. A press on a take
   row's clip carries :lane {:track-id :take-id}, for its click."
  [hit {:keys [shift? shortcut? alt?] :as pointer} cue view]
  (let [base {:origin (select-keys pointer [:x :y]) :pointer pointer}
        selection (:selection view)
        row-kind (:kind (:row hit))]
    (cond
      (= :envelope (:type hit))
      (when (:lit? hit) (point-start base hit (:row hit) nil pointer view))

      (and (= :clip (:type hit)) (some? (:point hit)))
      (point-start base hit (:row hit) (:clip hit) pointer view)

      (curve-add? hit selection)
      (when-let [item (automation/governing (:clips (:row hit)) (:beat hit))]
        (point-start base hit (:row hit) item pointer view))

      (and (= :clip (:type hit)) (= :center (:edge hit)) (:curve (:row hit)) (= #{(:id (:clip hit))} selection))
      (let [{:keys [clip row-idx row]} hit
            beat (layout/x->beat view (:x pointer))
            add (point-start base (assoc hit :beat beat) row clip pointer view)]
        (if (:draw-mode? view)
          add
          (assoc base :kind :move :clip-id (:id clip) :origin-row row-idx :clip-ids #{(:id clip)}
                 :click-op (:op add))))

      (and (= :lane (:type hit)) (= :take row-kind))
      (range-start base hit pointer view)

      (and alt? (#{:lane :clip} (:type hit)) (#{:track :take} row-kind))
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
                   {:lane {:track-id (:track-id (:row hit)) :take-id (:take-id (:row hit))}})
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

(defn- point-step
  [g pointer view delta shift?]
  (case (:kind g)
    :point (let [[b v] (:point g)
                 dy (- (double (get-in g [:origin :y])) (double (:y pointer)))
                 dv (cond-> (/ dy (double (:axis g))) shift? (* 0.25))
                 beat (snapped view (+ (double b) (double delta)) shift?)
                 v' (Math/clamp (+ (double v) dv) 0.0 1.0)]
             (assoc g :value v'
                    :op (assoc (:target g) :edit :move :index (:index g) :point [(- beat (double (:curve-origin g))) v'])))
    :add-point (assoc g :op nil)))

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
   the edit releasing now would commit. Shift held = no snapping."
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
          (:point :add-point) (if (:samples g) (draw-step g pointer view) (point-step g pointer view delta shift?))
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
   its clip, or nil for nothing to do."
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
