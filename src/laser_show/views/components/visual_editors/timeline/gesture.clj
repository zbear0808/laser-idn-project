(ns laser-show.views.components.visual-editors.timeline.gesture
  "The timeline canvas's gestures as a pure state machine: a press over a clip, an edge,
   the loop brace or a lane starts one, the pointer moves it, and its release yields at
   most one edit op (timeline.model/apply-op) or a selection change, nothing sent while
   dragging. Automation lanes, take lanes and draw mode have rules of their own."
  (:refer-clojure :exclude [update])
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.param-curves :as curves]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.region :as region]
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

(defn- lane-target
  [cue row]
  (automation/lane-target cue (layout/lane-id row)))

(defn- snapped
  [view beat no-snap?]
  (if no-snap? (double beat) (model/snap beat (:snap view))))

(defn- selection-targets
  [cue view]
  (let [{:keys [lanes start end]} (:auto-selection view)
        shown (layout/lanes-of (:rows view))]
    (into [] (comp (filter shown) (mapcat #(automation/lane-targets cue % start end))) lanes)))

(defn- axis-px
  [row]
  (- (double (:h row)) (* 2.0 (double (:clip-inset-y layout/metrics)))))

(defn- lane-common
  [base row target view]
  (assoc base :spec (:spec row) :target (:op target) :curve-origin (double (:origin target))
         :axis (axis-px row) :zoom (double (:zoom view)) :row row))

(defn- show-beats
  [origin pts]
  (mapv #(+ (double origin) (double (nth % 0))) pts))

(defn- split-beats
  [origin pts lo hi]
  (let [beats (show-beats origin pts)]
    [(filterv #(<= (double lo) (double %) (double hi)) beats)
     (filterv #(not (<= (double lo) (double %) (double hi))) beats)]))

(defn- draw-start
  [base hit cue row {:keys [y shortcut?]} view]
  (let [{:keys [op origin] :as target} (lane-target cue row)
        i (:point hit)
        b0 (- (layout/x->beat view (:x (:origin base))) origin)
        common (assoc (lane-common base row target view)
                      :last-beat b0 :samples (sorted-map b0 (layout/y-value view row y)))]
    (if (some? i)
      (assoc common :kind :point :op (assoc op :edit :remove :index i))
      (assoc common :kind :add-point
             :op (assoc op :edit :add :point [(- (snapped view (:beat hit) shortcut?) origin) (layout/y-value view row y)])))))

(defn- point-press
  [base hit cue row view]
  (let [{:keys [origin points] :as target} (lane-target cue row)
        i (long (:point hit))
        [b v] (nth points i)
        beat (+ (double origin) (double b))
        sel (:auto-selection view)
        g (assoc (lane-common base row target view)
                 :kind :point :index i :point [beat (double v)] :value (double v)
                 :lane (layout/lane-id row))]
    (if (layout/in-selection? row sel beat)
      (let [[inside outside] (split-beats origin points (:start sel) (:end sel))]
        (assoc g :span-targets (selection-targets cue view) :anchor beat :edges? false :carries-selection? true
               :ends [(apply min inside) (apply max inside)] :others outside))
      (assoc g :others (show-beats origin (into (subvec (vec points) 0 i) (subvec (vec points) (inc i))))))))

(defn- point-delete
  [base hit cue row view]
  (let [{:keys [op] :as target} (lane-target cue row)]
    (assoc (lane-common base row target view)
           :kind :delete-point :click-op (assoc op :edit :remove :index (:point hit)))))

(defn- add-press
  [base cue row beat v view]
  (let [{:keys [op origin points] :as target} (lane-target cue row)]
    (assoc (lane-common base row target view)
           :kind :add-point :point [(double beat) (double v)] :value (double v)
           :lane (layout/lane-id row)
           :others (show-beats origin points)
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
  [base hit cue row {:keys [x alt? click-count]} view]
  (let [{:keys [origin points] :as target} (lane-target cue row)
        i (long (:segment hit))
        n (count points)
        beat (layout/x->beat view x)
        [s0 s1] (segment-span target i)
        sel (:auto-selection view)
        own (when (pos? n) (mapv #(double (nth (nth points %) 0)) [(max 0 i) (min (inc i) (dec n))]))
        nearest (layout/segment-point origin points i beat)
        common (cond-> (assoc (lane-common base row target view)
                              :kind :segment
                              :selects {:lanes [(layout/lane-id row)] :start (max 0.0 (double s0)) :end (double s1)})
                 nearest (assoc :value (double (nth (nth points nearest) 1))
                                :value-beat (+ (double origin) (double (nth (nth points nearest) 0)))))]
    (cond
      (and alt? (>= i 0) (< (inc i) n))
      (let [double? (and (some? click-count) (>= (long click-count) 2))
            base-tension (if-let [s (when (>= (count (nth points i)) 3) (nth (nth points i) 2))]
                           (double (or (cue-timing/finite s) 0.0))
                           0.0)]
        (cond-> (assoc common :kind :curve-segment :curve-index i :base-tension base-tension)
          double? (assoc :click-op (assoc (:target common) :edit :curve :segment i :tension 0.0))))

      (layout/in-selection? row sel beat)
      (let [{:keys [start end]} sel]
        (assoc common :span-targets (selection-targets cue view) :anchor (double start) :edges? true
               :carries-selection? true :ends [(double start) (double end)]
               :others (second (split-beats origin points start end))))

      own
      (let [[lo hi] (mapv #(+ (double origin) (double %)) own)]
        (assoc common :span-targets [(assoc target :span own)] :anchor lo :edges? false
               :ends [lo hi] :others (second (split-beats origin points lo hi))))

      :else common)))

(defn- pose-start
  [base {:keys [row pose own-beat on-point? beat lit?]} {:keys [shift? click-count shortcut?]} view]
  (let [double? (and (some? click-count) (>= (long click-count) 2))
        op {:op :edit-poses :clip-id (:clip-id row) :effect-instance-id (:effect-id row)}
        picked (get-in view [:pose-picks (:effect-id row)])
        origin (double (:origin row))
        common (assoc base :lane (:id row) :target op :row row :zoom (double (:zoom view)))]
    (cond
      (not lit?) nil
      (and pose double?) (assoc common :kind :pose-click :click-op (assoc op :edit :delete :idxs #{pose}))
      pose (let [idxs (if (contains? picked pose) (set picked) #{pose})
                 at (+ origin (double own-beat))]
             (assoc common :kind :pose :pose pose :idxs idxs :shift? shift? :point [at 0.0]
                    :value? (boolean (and on-point? (:spec row) (= 1 (count idxs))))
                    :axis (axis-px row)
                    :others (into [] (comp (remove #(contains? idxs (:pose %))) (map #(+ origin (double (:beat %))))) (:marks row))))
      double? (assoc common :kind :pose-click :click-op (assoc op :edit :add :beat (- (snapped view beat shortcut?) origin)))
      :else (assoc common :kind :pose-sweep :anchor (double beat)))))

(defn- time-select-start
  [base hit row view clear-selection?]
  (assoc base :kind :time-select
         :anchor (max 0.0 (double (layout/x->beat view (:x (:origin base)))))
         :origin-row (:row-idx hit)
         :lane (layout/lane-id row)
         :clear-selection? clear-selection?))

(defn- lane-start
  [base hit cue row {:keys [shift? alt? click-count] :as pointer} view]
  (let [double? (and (some? click-count) (>= (long click-count) 2))
        beat (layout/x->beat view (:x pointer))
        on-line? (and (some? (:segment hit)) (not (:near? hit)) (not shift?) (not alt?))]
    (cond
      (:draw-mode? view) (draw-start base hit cue row pointer view)
      (some? (:point hit)) ((if double? point-delete point-press) base hit cue row view)
      (and alt? (some? (:segment hit))) (segment-press base hit cue row pointer view)
      on-line?
      (when-not double?
        (let [{:keys [origin points]} (lane-target cue row)
              b (snapped view beat (:shortcut? pointer))
              v (if (seq points) (curves/value-at points (- b (double origin))) (:static row))]
          (add-press base cue row b v view)))
      double? (add-press base cue row (snapped view beat (:shortcut? pointer)) (layout/y-value view row (:y pointer)) view)
      (some? (:segment hit)) (segment-press base hit cue row pointer view)
      :else (time-select-start base hit row view false))))

(defn- clip-lane-ref
  [row]
  (case (:kind row)
    :track {:track (:id row)}
    :take {:track (:track-id row) :take (:take-id row)}
    nil))

(defn- clip-time-select-start
  [base hit row {:keys [shift? shortcut?]} view]
  (assoc base :kind :clip-time-select
         :anchor (max 0.0 (double (layout/x->beat view (:x (:origin base)))))
         :origin-row (:row-idx hit)
         :lane (clip-lane-ref row)
         :track-id (if (= :take (:kind row)) (:track-id row) (:id row))
         :extend? (boolean shift?)
         :snap? (not shortcut?)))

(defn- click-mode
  [{:keys [shift? shortcut?]}]
  (cond shortcut? :toggle shift? :add :else :replace))

(defn- trimmed-ids
  [cue ids]
  (into #{} (comp (filter #(and (contains? ids (:id %)) (not= :press (:type %)))) (map :id)) (:items cue)))

(defn start
  "The gesture a press on hit starts, or nil. A clip's title bar moves it (Alt copies;
   under the last row, to a new track); its edges trim it; its body or a lane sets the
   insert marker or selects time across tracks. Cmd/Ctrl bypasses snap."
  [hit {:keys [shift? shortcut? alt?] :as pointer} cue view]
  (let [base {:origin (select-keys pointer [:x :y]) :pointer pointer}
        selection (:selection view)
        row (:row hit)
        row-kind (:kind row)]
    (cond
      (:editable? hit)
      (lane-start base hit cue row pointer view)

      (= :envelope (:type hit))
      nil

      (= :pose (:type hit))
      (pose-start base hit pointer view)

      (and (= :lane (:type hit)) (= :take row-kind))
      (if (or alt? (:range view))
        (range-start base hit pointer view)
        (clip-time-select-start base hit row pointer view))

      (and alt? (#{:lane} (:type hit)) (= :track row-kind))
      (range-start base hit pointer view)

      :else
      (case (:type hit)
        :clip
        (let [{:keys [clip edge row-idx part]} hit
              item clip
              id (:id item)
              selected? (contains? selection id)
              body? (and (= :center edge) (= :body part) (not= :folder row-kind))]
          (if body?
            (merge base
                   (clip-time-select-start base hit row pointer view)
                   {:body-clip-id id
                    :stretches-time? (boolean (and shift? (region/active-time-selection? (:time-selection view))))})
            (merge base
                   {:new-track-id (random-uuid)}
                   (when (= :take row-kind)
                     {:lane {:track-id (:track-id row) :take-id (:take-id row)}})
                   {:clip-id id
                    :origin-row row-idx
                    :press-select (when (or shift? shortcut? (not selected?))
                                    {:ids [id] :mode (click-mode pointer)})
                    :collapse-on-click? (and selected? (not shift?) (not shortcut?))}
                   (let [ids (if (or selected? shift? shortcut?) (conj selection id) #{id})]
                     (case edge
                       :left {:kind :trim-start :original (model/clip-start item) :clip-ids (trimmed-ids cue ids)}
                       :right {:kind :trim-end :original (model/clip-end item) :clip-ids (trimmed-ids cue ids)}
                       {:kind (if alt? :copy-move :move) :clip-ids ids})))))

        :loop
        (let [[ls le] (model/loop-brace cue)]
          (merge base
                 (case (:edge hit)
                   :left {:kind :loop-trim-start :original ls}
                   :right {:kind :loop-trim-end :original le}
                   {:kind :loop-move :original ls})))

        :lane
        (if (clip-lane-ref row)
          (clip-time-select-start base hit row pointer view)
          (assoc base :kind :marquee :additive? (boolean (or shift? shortcut?))))

        :empty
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

(defn lane-delta
  "[beats value] gesture g's pointer has moved from its :origin, by g's :zoom
   (px a beat) and :axis (px of its value range). Shift keeps the larger of
   the two, and moves the value a quarter as far."
  [g {:keys [x y shift?]}]
  (let [dx (- (double x) (double (get-in g [:origin :x])))
        dy (- (double (get-in g [:origin :y])) (double y))
        [dx dy] (if shift? (if (> (Math/abs dx) (Math/abs dy)) [dx 0.0] [0.0 dy]) [dx dy])]
    [(/ dx (double (:zoom g))) (cond-> (/ dy (double (:axis g))) shift? (* 0.25))]))

(defn moved-beat
  "Where gesture g's point lands at beat: on the nearest of g's :others
   (beats) within reach, else on view's :snap grid; just there with shortcut?."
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

(defn- span-db
  [g view raw shortcut?]
  (let [raw (double raw)
        reach (/ (double (:point-px layout/metrics)) (double (:zoom g)))
        near (for [e (:ends g) o (:others g)
                   :let [d (- (double o) (+ (double e) raw))]
                   :when (<= (Math/abs d) reach)]
               d)
        a (double (:anchor g))]
    (if (seq near)
      (+ raw (double (apply min-key #(Math/abs (double %)) near)))
      (- (snapped view (+ a raw) shortcut?) a))))

(defn- span-step
  [g pointer view db dv]
  (let [db (span-db g view db (:shortcut? pointer))]
    [db (span-op (:span-targets g) [db dv] (:edges? g))]))

(defn- point-step
  [g pointer view]
  (let [[db dv] (lane-delta g pointer)
        [b v] (:point g)
        v' (Math/clamp (+ (double v) (double dv)) 0.0 1.0)]
    (if (:span-targets g)
      (let [[db op] (span-step g pointer view db dv)]
        (assoc g :value v' :db db :guide-beat (+ (double b) (double db)) :op op))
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
      (let [[db op] (span-step g pointer view db dv)]
        (cond-> (assoc g :op op :db db)
          (:value g) (assoc :shown-value (Math/clamp (+ (double (:value g)) (double dv)) 0.0 1.0)
                            :shown-beat (+ (double (:value-beat g)) (double db)))))
      (assoc g :op nil))))

(defn- pose-step
  [g pointer view]
  (let [[db dv] (lane-delta g pointer)
        at (double (first (:point g)))
        beat (if (zero? (double db)) at (moved-beat g view (+ at (double db)) (:shortcut? pointer)))
        by [(- (double beat) at) (if (:value? g) dv 0.0)]]
    (assoc g :guide-beat beat
           :op (cond-> (assoc (:target g) :edit :move :idxs (:idxs g) :by by)
                 (:value? g) (assoc :param-key (get-in g [:row :spec :key]))))))

(defn- pose-sweep-step
  [g {:keys [x]} view]
  (let [a (double (:anchor g))
        b (double (layout/x->beat view x))
        origin (double (get-in g [:row :origin]))]
    (assoc g :swept {:lane (:lane g) :start (min a b) :end (max a b)
                     :idxs (into [] (comp (filter #(<= (min a b) (+ origin (double (:beat %))) (max a b))) (map :pose) (distinct))
                                 (get-in g [:row :marks]))})))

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
           :op (assoc (:target g) :edit :draw :points (curves/thin (mapv vec samples) curves/thin-epsilon)))))

(defn- several-land-on
  [{:keys [kind clip-ids clip-id]} cue row]
  (when (and (= :move kind) (#{:track :take} (:kind row))
             (not-any? #(and (contains? clip-ids (:id %)) (:take-id %)) (:items cue)))
    (let [from (:track-id (first (filter #(= clip-id (:id %)) (:items cue))))
          to (model/landing-track cue clip-ids clip-id (if (= :take (:kind row)) (:track-id row) (:id row)))]
      (when (not= from to)
        {:to-track to}))))

(defn- clip-time-select-step
  [g {:keys [x y shortcut?]} view]
  (let [rows (:rows view)
        snap? (not shortcut?)
        b (max 0.0 (double (snapped view (layout/x->beat view x) shortcut?)))
        a (max 0.0 (double (snapped view (:anchor g) shortcut?)))
        i0 (long (:origin-row g))
        i1 (long (or (first (row-at view y)) (if (< (double y) (double (:ruler-h layout/metrics))) 0 (dec (count rows)))))
        lanes (into [] (keep clip-lane-ref) (subvec (vec rows) (min i0 i1) (inc (max i0 i1))))]
    (assoc g :selecting-time {:from (min a b) :to (max a b) :lanes lanes :snap? snap?})))

(defn update
  "Follow the pointer. Sets :moved? once past the drag threshold and :op to
   the edit releasing now would commit. Cmd/Ctrl held bypasses snapping on
   clips and automation lanes alike. A scrub stays on the beats in view."
  [gesture {:keys [x shortcut?] :as pointer} cue view]
  (when gesture
    (if (= :scrub (:kind gesture))
      (assoc gesture :pointer pointer :moved? true
             :beat (layout/x->beat view (Math/clamp (double x) 0.0 (max 0.0 (dec (double (:width view)))))))
    (let [moved (or (:moved? gesture) (moved? gesture pointer))
          delta (/ (- (double x) (double (get-in gesture [:origin :x]))) (double (:zoom view)))
          snap? (not shortcut?)
          g (assoc gesture :pointer pointer :moved? moved)]
      (if-not moved
        g
        (case (:kind g)
          (:move :copy-move)
          (let [[row-idx row] (row-at view (:y pointer))
                land (cond
                       (= row-idx (:origin-row g)) nil
                       (< 1 (count (:clip-ids g))) (several-land-on g cue row)
                       :else (case (:kind row)
                               :track {:to-track (:id row)}
                               :take {:to-track (:track-id row) :to-take (:take-id row)}
                               (when (layout/below-rows? (:rows view) view (:y pointer))
                                 {:to-track (:new-track-id g) :new-track? true})))]
            (if (= :copy-move (:kind g))
              (assoc g :copy-move (merge {:clip-ids (:clip-ids g) :delta delta :snap? snap?} land))
              (assoc g :op (merge {:op :move-clips :clip-ids (:clip-ids g) :anchor-id (:clip-id g)
                                   :delta delta :snap? snap?}
                                  land))))
          :trim-start (assoc g :op {:op :trim-start :clip-ids (:clip-ids g) :anchor-id (:clip-id g) :to (+ (:original g) delta) :snap? snap?})
          :trim-end (assoc g :op {:op :trim-end :clip-ids (:clip-ids g) :anchor-id (:clip-id g) :to (+ (:original g) delta) :snap? snap?})
          :loop-move (assoc g :op {:op :move-loop :delta delta :snap? snap?})
          :loop-trim-start (assoc g :op {:op :trim-loop-start :to (+ (:original g) delta) :snap? snap?})
          :loop-trim-end (assoc g :op {:op :trim-loop-end :to (+ (:original g) delta) :snap? snap?})
          :end (assoc g :op {:op :set-length :beats (max takes/min-clip-length (+ (:original g) delta)) :snap? snap?})
          (:point :add-point) (if (:samples g) (draw-step g pointer view) (point-step g pointer view))
          :segment (segment-step g pointer view)
          :curve-segment (let [dy (- (double (get-in g [:origin :y])) (double (:y pointer)))
                               tension (Math/clamp (+ (double (:base-tension g)) (/ dy (double (:axis g)))) -1.0 1.0)]
                           (assoc g :op (assoc (:target g) :edit :curve :segment (:curve-index g) :tension tension)))
          :time-select (time-select-step g pointer view)
          :pose (pose-step g pointer view)
          :pose-sweep (pose-sweep-step g pointer view)
          :clip-time-select (clip-time-select-step g pointer view)
          :marquee (assoc g :marquee-ids (marquee-ids g pointer view))
          :range (let [b (max 0.0 (layout/x->beat view x))
                       a (double (:anchor g))]
                   (assoc g :range {:track-id (:track-id g) :take-id (:take-id g)
                                    :start (min a b) :end (max a b)}))
          g))))))

(defn- pose-result
  [{:keys [kind moved? op lane pose point shift? swept anchor click-op]}]
  (case kind
    :pose (cond
            (and moved? op) {:edit-poses op}
            moved? nil
            :else {:select-poses {:lane lane :idxs #{pose} :edited pose :beat (first point) :toggle? (boolean shift?)}})
    :pose-click {:edit-poses click-op}
    :pose-sweep (if moved?
                  (when-let [idxs (seq (:idxs swept))] {:select-poses {:lane lane :idxs (set idxs) :edited (first idxs)}})
                  {:focus-poses {:lane lane :beat anchor}})))

(defn- picked-point
  [{:keys [kind samples span-targets lane point guide-beat index moved?]}]
  (when (and (#{:point :add-point} kind) (nil? samples) (not (and moved? span-targets)))
    (cond-> {:lane lane :beat (if moved? guide-beat (first point))}
      (and (= :point kind) (not moved?)) (assoc :index index))))

(defn finish
  "The gesture's result on release, nil for nothing: one or more of :op, :select, :seek, :select-range,
   :lane-click, :clip-lane-click, :select-automation, :auto-click, :select-time, :set-cursor and
   :copy-move, with :move-selection and :select-point beside an :op."
  [gesture]
  (when gesture
    (cond
      (= :scrub (:kind gesture))
      {:seek (:beat gesture)}

      (and (= :end (:kind gesture)) (not (:moved? gesture)))
      {:seek (:original gesture)}

      (= :range (:kind gesture))
      (cond
        (and (:moved? gesture) (:range gesture))
        {:select-range (assoc (:range gesture) :snap? (not (get-in gesture [:pointer :shortcut?])))}

        (:take-id gesture)
        {:lane-click {:track-id (:track-id gesture) :take-id (:take-id gesture) :beat (:anchor gesture)}}

        :else nil)

      (and (#{:point :add-point :segment :curve-segment} (:kind gesture)) (:moved? gesture) (:op gesture))
      (cond-> {:op (:op gesture)}
        (picked-point gesture) (assoc :select-point (picked-point gesture))
        (and (:carries-selection? gesture) (not (zero? (double (:db gesture)))))
        (assoc :move-selection (:db gesture)))

      (#{:point :add-point} (:kind gesture))
      (not-empty (cond-> {}
                   (:op gesture) (assoc :op (:op gesture))
                   (picked-point gesture) (assoc :select-point (picked-point gesture))))

      (#{:pose :pose-click :pose-sweep} (:kind gesture))
      (pose-result gesture)

      (= :segment (:kind gesture))
      (when-not (:moved? gesture)
        {:select-automation (assoc (:selects gesture) :snap? false)})

      (= :time-select (:kind gesture))
      (let [{:keys [shift? shortcut?]} (:pointer gesture)
            a (:anchor gesture)]
        (cond
          (:moved? gesture) (when-let [sel (:selecting gesture)] {:select-automation (assoc sel :snap? (not shortcut?))})
          shift? {:select-automation {:lanes [(:lane gesture)] :start a :end a :snap? (not shortcut?) :extend? true}}
          :else {:auto-click {:beat a :clear-selection? (:clear-selection? gesture)}}))

      (= :clip-time-select (:kind gesture))
      (let [{:keys [shift? shortcut?]} (:pointer gesture)
            a (:anchor gesture)
            lane (:lane gesture)]
        (cond
          (:moved? gesture)
          (when-let [ts (:selecting-time gesture)]
            (when (seq (:lanes ts))
              {:select-time (assoc ts :extend? (boolean shift?))}))

          (and (:body-clip-id gesture) (or shortcut? shift?) (not (:stretches-time? gesture)))
          (cond-> {:select {:ids [(:body-clip-id gesture)] :mode (click-mode (:pointer gesture))}}
            (:take lane) (assoc :clip-lane-click {:track-id (:track lane) :take-id (:take lane)}))

          (and lane (not shift?))
          (cond-> {:set-cursor {:beat a :snap? (not shortcut?) :track-id (:track-id gesture)}}
            (:take lane) (assoc :lane-click {:track-id (:track lane) :take-id (:take lane) :beat a})
            (:body-clip-id gesture) (assoc :select {:ids [(:body-clip-id gesture)] :mode :replace})
            (not (or (:take lane) (:body-clip-id gesture))) (assoc :clear-selection? true))

          shift?
          (when lane {:select-time {:from a :to a :lanes [lane] :extend? true :snap? (not shortcut?)}})

          :else nil))

      (and (= :copy-move (:kind gesture)) (:moved? gesture) (:copy-move gesture))
      {:copy-move (:copy-move gesture)}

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
