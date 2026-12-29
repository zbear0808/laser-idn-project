(ns laser-show.timeline.layout
  "Layout for the timeline editor, pure: one source of row positions for
   headers, lanes and hit-testing, and the viewport maths. Content y 0 is the
   first row's top; canvas y 0 the lane canvas's top, the ruler first; beats
   map to canvas x by view {:zoom :scroll-beat :scroll-y :width :height}."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.param-curves :as curves]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]))

(def metrics
  {:ruler-h 36
   :track-h 44
   :folder-h 26
   :row-gap 1
   :header-w 220
   :edge-grab-px 6
   :min-clip-px 6
   :loop-band-h 6
   :summary-h 8
   :clip-inset-y 3
   :title-h 14
   :indent-px 14
   :take-h 38
   :mark-px 6
   :automation-h 96
   :effect-h 22
   :pose-h 40
   :disclosure-px 12
   :point-px 5
   :near-px 12})

(def zoom-bounds {:min 2.0 :max 400.0})

(defn track-colors
  "{track-id -> hex}: each leaf track's :color, else the palette colour for
   its position among the leaf tracks (depth-first)."
  [tracks]
  (let [leaves (filter model/leaf-track?
                       (tree-seq model/track-group? #(:items % []) {:type :group :items tracks}))]
    (into {}
          (map-indexed (fn [i t] [(:id t) (or (:color t) (model/palette-color i))]))
          leaves)))

(defn- sort-clips [clips]
  (vec (sort-by #(double (model/clip-start %)) clips)))

(defn- take-rows
  [r takes by-lane y {:keys [take-h row-gap]}]
  (let [t (:id r)]
    (loop [[take & more] takes
           j 0
           y y
           out []]
      (if-not take
        out
        (recur more (inc j) (+ y take-h row-gap)
               (conj out {:id [t (:id take)]
                          :kind :take
                          :track-id t
                          :take-id (:id take)
                          :take take
                          :lane j
                          :index (:index r)
                          :depth (inc (long (:depth r)))
                          :y y
                          :h take-h
                          :color (:color r)
                          :muted? (:muted? r)
                          :clips (sort-clips (get by-lane [t (:id take)]))
                          :summary-clips []}))))))

(defn- off-label
  [label off?]
  (if off? (str label " · off") label))

(def track-height-bounds
  "[min max] height of a resized track row, px."
  [28.0 240.0])

(defn clamp-track-height
  "h kept inside track-height-bounds."
  ^double [h]
  (let [[lo hi] track-height-bounds]
    (cue-timing/finite-in h (double lo) (double hi) (double (:track-h metrics)))))

(defn track-effects
  "Every effect of a track or folder, in order, those in effect groups too:
   what its automation lanes can drive."
  [track]
  (letfn [(leaves [fxs] (mapcat #(if (chains/group? %) (leaves (:items %)) [%]) fxs))]
    (leaves (:effects track))))

(defn rows
  "The display rows of the tracks tree, top to bottom: [{:id :kind (:track,
   :folder, :take) :index :depth :y :h :color :muted? :target :clips
   :summary-clips} …], take rows under shown takes."
  ([tracks clips] (rows tracks clips metrics))
  ([tracks clips {:keys [track-h folder-h row-gap track-heights] :as mx}]
   (let [{lane-items true main-items false} (group-by #(some? (:take-id %)) clips)
         by-track (group-by :track-id main-items)
         by-lane (group-by (juxt :track-id :take-id) lane-items)
         colors (track-colors tracks)
         muted (model/muted-track-ids tracks)
         mx (merge metrics mx)
         descendant-clips (fn [folder]
                            (sort-clips
                             (mapcat #(get by-track (:id %))
                                     (tree-seq model/track-group? #(:items % []) folder))))]
     (loop [todo (map (fn [t] [t 0 nil]) tracks)
            y 0
            index 0
            out []]
       (if-let [[track depth parent-target] (first todo)]
         (let [folder? (model/track-group? track)
               custom-h (when-let [ch (get track-heights (:id track))] (clamp-track-height ch))
               h (cond folder? folder-h custom-h custom-h :else track-h)
               own (targets/normalize-target (:target track))
               target (or own parent-target)
               row {:id (:id track)
                    :kind (if folder? :folder :track)
                    :index index
                    :depth depth
                    :y y
                    :h h
                    :track track
                    :color (get colors (:id track))
                    :muted? (contains? muted (:id track))
                    :has-automation? (boolean (some #(seq (:automation %)) (track-effects track)))
                    :target target
                    :target-inherited? (nil? own)
                    :clips (if folder? [] (sort-clips (get by-track (:id track))))
                    :summary-clips (if folder? (descendant-clips track) [])}
               lanes (when (and (not folder?) (:takes-shown? track) (seq (:takes track)))
                       (take-rows row (:takes track) by-lane (+ y h row-gap) mx))
               children (when (and folder? (not (:collapsed? track)))
                          (map (fn [c] [c (inc depth) target]) (:items track [])))
               out (into (conj out row) lanes)]
           (recur (concat children (rest todo))
                  (let [r (peek out)] (+ (:y r) (:h r) row-gap))
                  (inc index)
                  out))
         out)))))

(defn visible-item-ids
  "The ids of the items rows show: each track and lane row's clips and
   each folder row's summary clips (a collapsed folder's tracks'). Hidden
   lanes' items are on no row. What Select All selects."
  [rows]
  (into #{} (comp (mapcat #(concat (:clips %) (:summary-clips %))) (map :id)) rows))

(defn- holding-row-index
  [rows clip]
  (if-let [k (:take-id clip)]
    (u/index-where #(= [(:track-id clip) k] (:id %)) rows)
    (when-let [i (u/index-where #(and (= :track (:kind %)) (= (:track-id clip) (:id %))) rows)]
      (loop [j (inc i)]
        (if (= :take (:kind (nth rows j nil))) (recur (inc j)) (dec j))))))

(defn clip-shown?
  "Does a row show clip, a top-level item of a show with tracks: no folder
   above its track is collapsed, and a take lane's item has its lanes
   shown? Its effects open only under a clip that is shown."
  [tracks clip]
  (some? (holding-row-index (rows tracks [clip]) clip)))

(defn- stacked
  [rows]
  (loop [[r & more] rows y 0 out []]
    (if-not r
      out
      (recur more (+ y (:h r) (:row-gap metrics)) (conj out (assoc r :y y))))))

(defn- envelope-row
  [under {:keys [label off?] :as lane}]
  (merge {:kind :envelope
          :index (:index under)
          :depth (:depth under)
          :color (:color under)
          :h (:automation-h metrics)
          :clips []
          :summary-clips []}
         lane
         {:label (off-label label off?)}))

(defn- effect-lane
  [label fx k spec]
  {:effect-id (:id fx)
   :key k
   :label label
   :points (get-in fx [:automation k] [])
   :spec spec
   :static (curves/unscaled (automation/static-value fx k spec) spec)})

(def ^:private show-beats
  {:lit [0.0 1.0e9]
   :origin 0.0
   :window [0.0 Double/POSITIVE_INFINITY]})

(defn- lanes-in-view
  [automated owner {:keys [shown-lanes hidden-lanes]}]
  (remove (set (get hidden-lanes owner)) (distinct (concat automated (get shown-lanes owner)))))

(defn- clip-lane-row
  [under clip fx [k spec]]
  (envelope-row under (assoc (effect-lane (:label spec) fx k spec)
                             :id (automation/envelope-lane (:id clip) (:id fx) k)
                             :track-id (:track-id clip)
                             :clip-id (:id clip)
                             :off? (contains? (:automation-off fx) k)
                             :lit [(double (model/clip-start clip)) (double (model/clip-end clip))]
                             :origin (takes/origin clip)
                             :window (automation/envelope-window clip))))

(defn- effect-row
  [under clip node more]
  (merge {:kind :effect
          :id [:clip-effect (:id clip) (:id node)]
          :node-id (:id node)
          :index (:index under)
          :track-id (:track-id clip)
          :clip-id (:id clip)
          :color (:color under)
          :h (:effect-h metrics)
          :lit [(double (model/clip-start clip)) (double (model/clip-end clip))]
          :origin (takes/origin clip)
          :clips []
          :summary-clips []}
         more))

(defn pose-lane
  "The id of the pose lane of effect effect-id of clip clip-id: its row's, and the editor's
   :auto-point's :lane while poses are picked there."
  [clip-id effect-id]
  [:poses clip-id effect-id])

(defn- cycle-points
  [km k spec p n]
  (mapv #(update % 0 (fn [pos] (* (double p) (+ (double n) (double pos))))) (keyframe-curves/shown-curve km k spec)))

(defn- pose-row
  [under clip fx param-key]
  (let [km (:keyframe-modulator fx)
        [w0 w1 :as window] (automation/envelope-window clip)
        posed? (poses/posed? fx)
        spec (when posed? (get (effects/automatable-specs (:effect-id fx)) param-key))
        p (when posed? (poses/period fx))
        curve (fn [k spec]
                (into [] (mapcat #(cycle-points km k spec p %))
                      (if (and (poses/loops? fx) (< (/ (- (double w1) (double w0)) (double p)) 256.0))
                        (range (long (Math/floor (/ (double w0) (double p)))) (long (Math/ceil (/ (double w1) (double p)))))
                        [0])))]
    (merge (effect-row under clip fx {:depth (:depth under)})
           {:kind :pose
            :id (pose-lane (:id clip) (:id fx))
            :effect-id (:id fx)
            :param-of (:effect-id fx)
            :h (if spec (:automation-h metrics) (:pose-h metrics))
            :window window
            :beats (if posed? (poses/beats fx) [])
            :again (poses/drawn-beats fx w0 w1)
            :loop-end (when (and posed? (poses/loops? fx)) p)
            :spec spec
            :points (when spec (curve param-key spec))
            :values (when spec (mapv #(curves/unscaled (keyframe-curves/shown-value % param-key spec) spec) (:keyframes km)))})))

(defn clip-effects?
  "Does item clip have effects, its own or a group clip's children's: what its ▸ opens?"
  [clip]
  (boolean (seq (automation/effects-in clip))))

(defn- clip-effect-rows
  [under clip {:keys [open-effects folded-groups lane-styles pose-params] :as view}]
  (let [clip-lanes (lanes-in-view (for [fx (automation/effects-in clip) k (keys (:automation fx))] [(:id fx) k]) (:id clip) view)
        leaf (fn [fx depth on?]
               (let [specs (effects/automatable-specs (:effect-id fx))
                     on? (and on? (:enabled? fx true))
                     open? (contains? open-effects (:id fx))
                     poses? (= :poses (poses/style fx (get lane-styles (:id fx))))
                     row (effect-row under clip fx
                                     {:depth depth :on? on? :open? open?
                                      :name (or (:name (effects/get-effect (:effect-id fx))) (some-> (:effect-id fx) name))
                                      :curves (into [] (comp (filter (fn [[k pts]] (and (seq pts) (contains? specs k) (not (contains? (:automation-off fx) k)))))
                                                             (map val))
                                                    (:automation fx))
                                      :pose-beats (when (poses/posed? fx) (into (poses/beats fx) (apply poses/drawn-beats fx (automation/envelope-window clip))))
                                      :lanes? (boolean (seq specs))})]
                 (cons row (when open?
                             (concat
                             (when poses? [(pose-row row clip fx (get pose-params (:id fx)))])
                             (for [[e k] clip-lanes
                                   :let [spec (when (= e (:id fx)) (get specs k))]
                                   :when spec]
                               (clip-lane-row row clip fx [k spec])))))))
        group (fn [node node-name depth on? rows-inside]
                (let [open? (not (contains? folded-groups (:id node)))
                      on? (and on? (:enabled? node true))]
                  (cons (effect-row under clip node {:depth depth :on? on? :open? open? :name node-name :group? true :curves [] :lanes? true})
                        (when open? (rows-inside (inc (long depth)) on?)))))]
    (letfn [(of-effects [fxs depth on?]
              (mapcat (fn [fx]
                        (cond
                          (not (map? fx)) nil
                          (chains/group? fx) (group fx (:name fx) depth on? #(of-effects (:items fx) %1 %2))
                          :else (leaf fx depth on?)))
                      fxs))
            (of-item [item depth on?]
              (concat (of-effects (:effects item) depth on?)
                      (mapcat (fn [child]
                                (when (clip-effects? child)
                                  (group child (or (:name child) (presets/item-name child)) depth on? #(of-item child %1 %2))))
                              (:items item))))]
      (vec (of-item clip (inc (long (:depth under))) (:enabled? clip true))))))

(defn with-clip-effect-rows
  "rows with the effects of each clip in view's :open-clips ({track-id clip-id}) after its
   row: a row an effect, over its lanes while it is in :open-effects, and one a group,
   over what it holds unless it is in :folded-groups. None for a clip with no row."
  [rows cue {:keys [open-clips] :as view}]
  (reduce (fn [rows clip-id]
            (let [clip (u/seek #(= clip-id (:id %)) (:items cue))
                  i (when clip (holding-row-index rows clip))
                  added (when i (clip-effect-rows (nth rows i) clip view))]
              (if (seq added)
                (stacked (concat (subvec rows 0 (inc i)) added (subvec rows (inc i))))
                rows)))
          rows
          (vals open-clips)))

(defn- track-lane-rows
  [cue {:keys [id kind track] :as row} off view]
  (let [automated (for [fx (track-effects track)
                        k (keys (:automation fx))]
                    [(:id fx) k])]
    (for [[e k] (lanes-in-view automated id view)
          :let [{fx :effect :keys [spec]} (automation/track-envelope-of cue id e k)]
          :when fx]
      (envelope-row row (merge (effect-lane (automation/lane-label kind (:name (effects/get-effect (:effect-id fx))) (:label spec)) fx k spec)
                               show-beats
                               {:id (automation/track-envelope-lane id e k)
                                :track-envelope? true
                                :track-id id
                                :off? (contains? off [e k])})))))

(defn- master-lane-rows
  [cue view]
  (for [slot (lanes-in-view (keys (get-in cue [:master :automation])) :master view)
        :let [{:keys [points spec]} (automation/master-envelope-of cue slot)]
        :when spec]
    (envelope-row {:depth 0}
                  (merge show-beats
                         {:id (automation/master-envelope-lane slot)
                          :master-envelope? true
                          :slot slot
                          :off? false
                          :label (str "Master · " (:label spec))
                          :points points
                          :spec spec
                          :static (automation/fader-start slot)}))))

(def row-view-keys
  "What shown-rows reads of a show's editor view (editor-defaults/view)."
  [:track-heights :open-clips :open-effects :folded-groups :lane-styles :pose-params
   :automation-mode? :shown-lanes :hidden-lanes :folded-lanes])

(defn with-track-automation-rows
  "rows with each track's and folder's automation lanes under it and the Master's
   last, in view's :automation-mode?: those with points or in :shown-lanes, less
   :hidden-lanes and the owners in :folded-lanes (view has row-view-keys)."
  [rows cue {:keys [automation-mode? folded-lanes] :as view}]
  (if-not automation-mode?
    rows
    (let [off (automation/tracks-off-keys (:tracks cue []))
          lanes-of-row (fn [{:keys [id kind] :as row}]
                         (when (and (contains? #{:track :folder} kind) (not (contains? folded-lanes id)))
                           (track-lane-rows cue row off view)))]
      (stacked (concat (mapcat #(cons % (lanes-of-row %)) rows)
                       (master-lane-rows cue view))))))

(defn shown-rows
  "The rows the editor shows of cue in view (row-view-keys): its tracks at their
   heights, the open clips' effects and the automation lanes."
  [cue view]
  (-> (rows (:tracks cue []) (:items cue []) (assoc metrics :track-heights (:track-heights view)))
      (with-clip-effect-rows cue view)
      (with-track-automation-rows cue view)))

(defn alt-stripe-ids
  "Ids of the rows the lanes stripe in the alternate shade: every other
   row, counting only the rows of tracks, folders and takes, so a clip's
   effect rows and lanes never swap the stripes below them."
  [rows]
  (into #{}
        (comp (remove #(contains? #{:envelope :effect :pose} (:kind %))) (keep-indexed (fn [i r] (when (odd? i) (:id r)))))
        rows))

(defn content-height
  "Height of all rows (content px)."
  [rows]
  (if-let [r (peek rows)] (+ (:y r) (:h r)) 0))

(defn scroll-height
  "Height the lanes scroll over (content px): all rows, and room under the
   last for a clip dropped there to start a new track."
  [rows]
  (+ (content-height rows) (:row-gap metrics) (:track-h metrics)))

(defn new-track-row
  "The row a new track at the end of tracks gets under rows."
  [rows tracks]
  {:kind :track
   :y (if (seq rows) (+ (content-height rows) (:row-gap metrics)) 0)
   :h (:track-h metrics)
   :color (model/palette-color (count (model/leaf-track-ids tracks)))})

(defn content-beats
  "Scrollable length in beats: the last clip, take span or loop end (at
   least 16), plus 16."
  [cue]
  (let [lp (model/loop-of cue)]
    (+ 16.0 (cond-> (max 16.0 (model/content-end cue)) lp (max (second lp))))))

(defn beat->x [{:keys [zoom scroll-beat]} beat]
  (* (- (double beat) (double scroll-beat)) (double zoom)))

(defn x->beat [{:keys [zoom scroll-beat]} x]
  (+ (/ (double x) (double zoom)) (double scroll-beat)))

(defn visible-beats [{:keys [zoom width]}]
  (/ (double (max 0 width)) (double zoom)))

(defn visible-beat-range [view]
  (let [b (double (:scroll-beat view))]
    [b (+ b (visible-beats view))]))

(defn lanes-height
  "Height of the lane area (canvas height minus the ruler)."
  [{:keys [height]}]
  (max 0.0 (- (double height) (:ruler-h metrics))))

(defn row-y
  "Canvas y of a row's top edge."
  [view row]
  (+ (:ruler-h metrics) (- (double (:y row)) (double (:scroll-y view)))))

(defn row-at
  "The row at canvas y (lanes only), with its index: [idx row] or nil.
   The 1 px gaps between rows belong to the row above."
  [rows view y]
  (let [cy (+ (- (double y) (:ruler-h metrics)) (double (:scroll-y view)))]
    (when (and (>= (double y) (:ruler-h metrics)) (>= cy 0.0))
      (first (keep-indexed (fn [i r]
                             (when (< cy (+ (:y r) (:h r) (:row-gap metrics)))
                               [i r]))
                           rows)))))

(defn below-rows?
  "Is canvas y in the open lane area under the last row?"
  [rows view y]
  (and (>= (double y) (:ruler-h metrics))
       (< (double y) (double (:height view)))
       (nil? (row-at rows view y))))

(defn- clamp [x lo hi] (-> (double x) (max (double lo)) (min (double hi))))

(defn clamp-view
  "Keep zoom inside zoom-bounds and the scroll inside the content."
  [view content-beats content-height]
  (let [view (update view :zoom clamp (:min zoom-bounds) (:max zoom-bounds))
        max-beat (max 0.0 (- (double content-beats) (visible-beats view)))
        max-y (max 0.0 (- (double content-height) (lanes-height view)))]
    (-> view
        (update :scroll-beat clamp 0.0 max-beat)
        (update :scroll-y clamp 0.0 max-y))))

(defn zoom-at
  "Zoom by factor keeping the beat under focal-x where it is (scroll >= 0)."
  ([view focal-x factor] (zoom-at view focal-x factor zoom-bounds))
  ([view focal-x factor {:keys [min max]}]
   (let [focal-beat (x->beat view focal-x)
         zoom (clamp (* (double (:zoom view)) (double factor)) min max)]
     (assoc view
            :zoom zoom
            :scroll-beat (clojure.core/max 0.0 (- focal-beat (/ (double focal-x) zoom)))))))

(defn scroll-by
  "Scroll by dx px (horizontal) and dy px (vertical); never before 0."
  [view dx dy]
  (-> view
      (update :scroll-beat #(clojure.core/max 0.0 (+ (double %) (/ (double dx) (double (:zoom view))))))
      (update :scroll-y #(clojure.core/max 0.0 (+ (double %) (double dy))))))

(defn fit
  "Zoom so the whole content fits the width, scrolled to the start."
  [view content-beats]
  (assoc view
         :zoom (clamp (/ (double (max 1 (:width view))) (double content-beats))
                      (:min zoom-bounds) (:max zoom-bounds))
         :scroll-beat 0.0))

(defn zoom-to-span
  "Zoom and scroll so [from to] fills the lane width."
  [view from to]
  (let [s (max 0.0 (double from))
        e (max (+ s 0.25) (double to))
        span (- e s)
        z (clamp (/ (double (max 1 (:width view))) span) (:min zoom-bounds) (:max zoom-bounds))]
    (assoc view :zoom z :scroll-beat s)))

(declare ruler-ticks)

(def ^:private ^:const beat-eps 1e-9)

(defn grid-step
  "The spacing in beats of the grid lines grid-ticks draws for a fixed grid
   of value beats: value, doubled until its lines are 8 px apart."
  ^double [view value]
  (let [zoom (double (:zoom view))]
    (loop [s (double value)]
      (if (or (>= (* s zoom) 8.0) (>= s 16.0))
        s
        (recur (* s 2.0))))))

(defn grid-ticks
  "Vertical grid lines matching snap-opts {:value :adaptive?} when fixed
   grid is active, or falling back to zoom-based ruler-ticks when adaptive."
  [view {:keys [value adaptive?]} ruler-opts]
  (let [step-val (when-not adaptive? (cue-timing/finite value))]
    (if (and step-val (pos? (double step-val)))
      (let [step (grid-step view step-val)
            [b0 b1] (visible-beat-range view)
            first-i (long (Math/floor (/ b0 step)))
            last-i (long (Math/ceil (/ b1 step)))]
        (into []
              (keep (fn [i]
                      (let [beat (* i step)
                            bar? (< (Math/abs (- beat (* (Math/rint (/ beat 4.0)) 4.0))) beat-eps)
                            whole? (< (Math/abs (- beat (Math/rint beat))) beat-eps)]
                        (when (>= beat 0.0)
                          {:beat beat
                           :x (beat->x view beat)
                           :kind (cond bar? :bar whole? :beat :else :sub)}))))
              (range first-i (inc last-i))))
      (ruler-ticks view ruler-opts))))

(defn- tick-levels
  [zoom]
  (let [zoom (double zoom)]
    (cond
      (< zoom 6.0)  {:bar 16 :label #{:bar}}
      (< zoom 24.0) {:bar 4 :beat 1 :label #{:bar}}
      (< zoom 96.0) {:bar 4 :beat 1 :label #{:bar :beat}}
      :else         {:bar 4 :beat 1 :sub 0.25 :label #{:bar :beat}})))

(defn bar-beat-label
  "The bar.beat name of the beat beat is in, from 1: \"3\" on a bar's first
   beat, \"2.4\" on its fourth. A fractional beat names the one it is in
   (7.5 is \"2.4\"), with 1e-9 added so that 7.9999999999 is \"3\"."
  [beat]
  (let [b (long (Math/floor (+ (double beat) 1e-9)))
        bar (inc (quot b cue-timing/beats-per-bar))
        in-bar (inc (mod b cue-timing/beats-per-bar))]
    (if (= 1 in-bar) (str bar) (str bar "." in-bar))))

(def ^:private time-steps
  [1 2 5 10 15 30 60 120 300 600 1800 3600])

(defn- time-ticks
  [view {:keys [bpm tc-start fps]}]
  (let [bpm (double bpm)
        tc-start (double (or tc-start 0.0))
        px-per-s (* (double (:zoom view)) (/ bpm 60.0))
        major (or (u/seek #(>= (* px-per-s %) 70.0) time-steps) (peek time-steps))
        minor (cond
                (>= px-per-s 400.0) (/ 1.0 (double fps))
                (>= (* px-per-s major) 280.0) (/ major 10.0)
                :else (/ major 5.0))
        [b0 b1] (visible-beat-range view)
        s0 (+ tc-start (* b0 (/ 60.0 bpm)))
        s1 (+ tc-start (* b1 (/ 60.0 bpm)))
        first-i (long (Math/floor (/ s0 minor)))
        last-i (long (Math/ceil (/ s1 minor)))
        per-major (Math/round (/ (double major) minor))]
    (into []
          (keep (fn [i]
                  (let [secs (* i minor)
                        beat (* (- secs tc-start) (/ bpm 60.0))
                        on-major? (and (pos? per-major) (zero? (mod i per-major)))
                        on-second? (< (Math/abs (- secs (Math/rint secs))) 1e-6)]
                    (when (>= beat -1e-9)
                      {:beat beat
                       :x (beat->x view beat)
                       :kind (cond on-major? :bar on-second? :beat :else :sub)
                       :label (when on-major? (tc/format-clock (Math/rint secs)))}))))
          (range first-i (inc last-i)))))

(declare bar-ticks)

(defn ruler-ticks
  "[{:beat :x :kind (:bar :beat :sub) :label} …] in the visible range, for the
   ruler and the grid: bars from 1 (4/4), beats \"5.3\"; opts {:mode :time} for
   show time (time-ticks)."
  ([view] (ruler-ticks view nil))
  ([view {:keys [mode] :as opts}]
   (if (= mode :time)
     (time-ticks view opts)
     (bar-ticks view))))

(defn- bar-ticks
  [view]
  (let [{:keys [label] :as levels} (tick-levels (:zoom view))
        step (double (or (:sub levels) (:beat levels) (:bar levels)))
        [b0 b1] (visible-beat-range view)
        first-i (long (Math/floor (/ b0 step)))
        last-i (long (Math/ceil (/ b1 step)))]
    (into []
          (keep (fn [i]
                  (let [beat (* i step)
                        whole? (< (Math/abs (- beat (Math/rint beat))) 1e-9)
                        b (Math/rint beat)
                        kind (cond
                               (and whole? (zero? (mod (long b) (long (:bar levels))))) :bar
                               (and whole? (:beat levels)) :beat
                               (:sub levels) :sub)]
                    (when (and kind (>= beat 0.0))
                      {:beat beat
                       :x (beat->x view beat)
                       :kind kind
                       :label (when (contains? label kind)
                                (if (= kind :bar)
                                  (str (inc (quot (long b) cue-timing/beats-per-bar)))
                                  (bar-beat-label b)))}))))
          (range first-i (inc last-i)))))

(defn clip-rect
  "[x y w h] of a clip in a row on the canvas (inset so neighbours show a gap)."
  [view row clip]
  (let [{:keys [min-clip-px clip-inset-y summary-h]} metrics
        x (beat->x view (model/clip-start clip))
        w (max min-clip-px (- (* (double (model/clip-length clip)) (double (:zoom view))) 2.0))
        top (row-y view row)]
    (if (= :folder (:kind row))
      [(+ x 1.0) (+ top (/ (- (:h row) summary-h) 2.0)) w summary-h]
      [(+ x 1.0) (+ top clip-inset-y) w (- (:h row) (* 2 clip-inset-y))])))

(defn- mark?
  [item]
  (contains? takes/mark-types (:type item)))

(defn mark-rect
  "[x y w h] of a mark (a press) in a row: a tick :mark-px wide centred on
   its start, as tall as a clip."
  [view row item]
  (let [{:keys [mark-px clip-inset-y]} metrics
        x (beat->x view (model/clip-start item))
        top (row-y view row)]
    [(- x (/ (double mark-px) 2.0)) (+ top clip-inset-y) (double mark-px) (- (:h row) (* 2 clip-inset-y))]))

(defn lane-id
  "The id an automation lane has in a time selection's :lanes: an envelope
   row's id (clip, track or Master); nil for any other row."
  [row]
  (when (= :envelope (:kind row))
    (:id row)))

(defn row-param
  "[effect-id key] of the parameter an automation row edits (a clip or
   track envelope row); nil for any other row (including Master fader lanes)."
  [row]
  (when (and (= :envelope (:kind row)) (not (:master-envelope? row)))
    [(:effect-id row) (:key row)]))

(defn- selection-span
  [row sel]
  (when (and sel (some #{(lane-id row)} (:lanes sel)))
    (let [[ls le] (if (= :envelope (:kind row)) (:lit row) [(:start sel) (:end sel)])
          a (max (double (:start sel)) (double ls))
          b (min (double (:end sel)) (double le))]
      (when (< a b) [a b]))))

(defn in-selection?
  "Is show beat beat inside time selection sel on row, one of its lanes,
   where selection-band draws it?"
  [row sel beat]
  (boolean (when-let [[a b] (selection-span row sel)]
             (<= (double a) (double beat) (double b)))))

(defn lanes-of
  "#{lane-id} of the automation lanes among rows."
  [rows]
  (into #{} (keep lane-id) rows))

(defn shown-lanes
  "The lane ids (lane-id) of the automation lanes shown for cue in view (row-view-keys)."
  [cue view]
  (lanes-of (shown-rows cue view)))

(defn selection-band
  "[x0 x1], the canvas xs of time selection sel on row, on an envelope row
   only over its lit span; nil when row isn't one of sel's lanes."
  [view row sel]
  (when-let [[a b] (selection-span row sel)]
    [(beat->x view a) (beat->x view b)]))

(defn lit-edges
  "The canvas xs of an envelope row's lit span's edges (its clip's start
   and end, :lit) that are on a canvas width wide: an edge scrolled off it
   isn't one."
  [view row width]
  (into [] (comp (map #(beat->x view %)) (filter #(<= 0.0 (double %) (double width)))) (:lit row)))

(defn value-y
  "Canvas y of value v (0 to 1) on an automation row's value axis: its
   height less :clip-inset-y top and bottom, 1 at the top."
  ^double [view row v]
  (let [inset (double (:clip-inset-y metrics))]
    (+ (row-y view row) inset (* (- (double (:h row)) (* 2.0 inset)) (- 1.0 (Math/clamp (double v) 0.0 1.0))))))

(defn y-value
  "The value (0 to 1) at canvas y on an automation row's value axis
   (value-y's inverse), clamped."
  ^double [view row y]
  (let [inset (double (:clip-inset-y metrics))
        top (+ (row-y view row) inset)]
    (Math/clamp (- 1.0 (/ (- (double y) top) (- (double (:h row)) (* 2.0 inset)))) 0.0 1.0)))

(defn envelope-points
  "pts, [own-beat v] points whose own beat 0 is at show beat origin, as
   canvas [[x y] …] on automation row row."
  [view row origin pts]
  (let [origin (double origin)]
    (mapv (fn [p] [(beat->x view (+ origin (double (nth p 0)))) (value-y view row (nth p 1))]) pts)))

(def ^:private ^:const curve-samples 12)

(defn drawn-segment
  "The canvas points the segment from envelope point p at [x0 y0] to [x1 y1]
   is drawn through after its first: a step's corner, a bend's samples."
  [p [x0 y0] [x1 y1]]
  (let [shape (nth p 2 nil)
        x0 (double x0) y0 (double y0) x1 (double x1) y1 (double y1)]
    (cond
      (nil? shape) [[x1 y1]]
      (= :step shape) [[x1 y0] [x1 y1]]
      :else (mapv (fn [k]
                    (let [t (/ (double k) (double curve-samples))]
                      [(+ x0 (* t (- x1 x0))) (+ y0 (* (curves/apply-curve t shape) (- y1 y0)))]))
                  (range 1 (inc curve-samples))))))

(defn curve-line
  "pts (own beat 0 at origin) on automation row row as the canvas points
   [[x y] …] of the line through them, each segment as drawn-segment has it."
  [view row origin pts]
  (let [xys (envelope-points view row origin pts)]
    (into (vec (take 1 xys))
          (mapcat (fn [[p a b]] (drawn-segment p a b)))
          (map vector pts xys (rest xys)))))

(defn points-across
  "[from to), the indices of the points of pts (in normal form, own beat 0 at origin)
   the line from canvas x0 to x1 runs through: those between, and the next on each side."
  [view origin pts x0 x1]
  (let [own-beat (fn [x] (- (double (x->beat view x)) (double origin)))]
    [(max 0 (dec (curves/index-after pts (own-beat x0))))
     (min (count pts) (inc (curves/index-after pts (own-beat x1))))]))

(defn segment-line
  "The canvas points [[x y] …] of segment i of pts (own beat 0 at origin) on
   automation row row, as curve-line has it; a held end runs to lo or hi, and with
   no pts the line is at static."
  [view row origin pts i [lo hi] static]
  (let [n (count pts)
        i (long i)
        xy (fn [j] (let [[b v] (nth pts j)] [(beat->x view (+ (double origin) (double b))) (value-y view row v)]))]
    (cond
      (zero? n) [[(beat->x view lo) (value-y view row static)] [(beat->x view hi) (value-y view row static)]]
      (neg? i) (let [[x y] (xy 0)] [[(min (double x) (beat->x view lo)) y] [x y]])
      (>= (inc i) n) (let [[x y] (xy (dec n))] [[x y] [(max (double x) (beat->x view hi)) y]])
      :else (curve-line view row origin (subvec pts i (+ i 2))))))

(defn automation-points
  "The curve of a fader's span as it records (recording-takes/fader-spans) as
   canvas points [[x y] …], value 0 at its rect's bottom and 1 at its top,
   cut to its window."
  [view row item]
  (let [[_ cy _ ch] (clip-rect view row item)
        s (double (model/clip-start item))
        e (double (model/clip-end item))
        origin (- s (takes/clip-offset item))
        pts (into [] (comp (filter curves/finite-point?) (map (fn [[b v]] [(+ origin (double b)) (double v)])))
                  (:points item))
        value-at #(curves/value-at pts (double %))
        ->xy (fn [[b v]] [(beat->x view b)
                          (+ (double cy) (* (double ch) (- 1.0 (-> (double v) (max 0.0) (min 1.0)))))])]
    (if (or (empty? pts) (<= e s))
      []
      (mapv ->xy (concat [[s (value-at s)]]
                         (filter (fn [[b]] (< s (double b) e)) pts)
                         [[e (value-at e)]])))))

(defn clip-draw-order
  "A row's clips in draw order: by start, selected clips last (on top)."
  [row selection]
  (let [clips (if (= :folder (:kind row)) (:summary-clips row) (:clips row))
        {sel true other false} (group-by #(contains? selection (:id %)) clips)]
    (into (vec other) sel)))

(defn loop-band-y
  "[y h] of the loop band (the bottom strip of the ruler)."
  []
  (let [{:keys [ruler-h loop-band-h]} metrics]
    [(- ruler-h loop-band-h) loop-band-h]))

(defn- edge-of [x left w]
  (let [grab (min (:edge-grab-px metrics) (/ w 3.0))]
    (cond
      (< x (+ left grab)) :left
      (> x (- (+ left w) grab)) :right
      :else :center)))

(defn end-beat
  "Where the end marker is drawn, or nil: the timeline's end when it doesn't
   loop (it stops there) and has one."
  [cue]
  (let [end (model/effective-length cue)]
    (when (and (nil? (model/loop-of cue)) (pos? (double end)))
      end)))

(defn- near-point
  [view row origin pts x y]
  (let [r (double (:point-px metrics))]
    (first (reduce (fn [[best d] [i [px py]]]
                     (let [d' (Math/hypot (- (double x) (double px)) (- (double y) (double py)))]
                       (if (and (<= d' r) (< d' (double d))) [i d'] [best d])))
                   [nil Double/POSITIVE_INFINITY]
                   (map-indexed vector (envelope-points view row origin pts))))))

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
  (let [through (into [a] (drawn-segment p a b))]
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
              (envelope-points view row origin pts)
              [[(double x) (value-y view row static)]])
        [i d] (nearest-segment pts xys x y)
        i (if (seq pts) i -1)
        d (double d)]
    (cond
      (<= d (double (:point-px metrics))) (assoc hit :segment i)
      (<= d (double (:near-px metrics))) (assoc hit :segment i :near? true)
      :else hit)))

(defn segment-point
  "The index of the point of segment i of pts (own beat 0 at origin) nearest
   beat; nil for no points."
  [origin pts i beat]
  (let [n (count pts)
        i (long i)]
    (when (pos? n)
      (apply min-key
             #(Math/abs (- (+ (double origin) (double (nth (nth pts %) 0))) (double beat)))
             (distinct [(max 0 i) (min (inc i) (dec n))])))))

(defn shown-point?
  "Is point p of envelope row row inside its clip's window
   (:window), where it can be edited? One outside is hidden, and kept."
  [row p]
  (let [[w0 w1] (:window row)]
    (<= (double w0) (double (nth p 0)) (double w1))))

(defn- envelope-hit
  [view x y idx row]
  (let [beat (x->beat view x)
        [ls le] (:lit row)
        lit? (<= (double ls) beat (double le))
        origin (double (:origin row))
        shown (keep-indexed (fn [i p] (when (shown-point? row p) [i p])) (:points row))
        point (when lit?
                (when-let [j (near-point view row origin (mapv second shown) x y)]
                  (first (nth shown j))))]
    (cond-> {:type :envelope :row-idx idx :row row :lit? lit? :editable? lit? :beat beat :value (y-value view row y)}
      (some? point) (assoc :point point)
      (and lit? (nil? point)) (with-segment view row origin (:points row) (:static row) x y))))

(defn disclosure-x
  "The canvas x of the ▸ on clip's title strip in row, that opens its effects; nil when it
   has none or is too narrow."
  [view row clip]
  (let [[x _ w h] (clip-rect view row clip)]
    (when (and (not= :folder (:kind row)) (>= (double w) 36.0) (> (double h) (+ 2.0 (double (:title-h metrics)))) (clip-effects? clip))
      (+ (double x) (double (:edge-grab-px metrics))))))

(defn- on-disclosure?
  [view row clip x y]
  (when-let [x0 (disclosure-x view row clip)]
    (let [[_ cy] (clip-rect view row clip)]
      (and (<= (double x0) (double x) (+ (double x0) (double (:disclosure-px metrics))))
           (<= (- (double y) (double cy)) (double (:title-h metrics)))))))

(defn pose-xy
  "Where pose i of pose row row is on the canvas, [x y]: at its value of the parameter drawn,
   half way up with none."
  [view row i]
  [(beat->x view (+ (double (:origin row)) (double (nth (:beats row) i))))
   (if (:spec row) (value-y view row (nth (:values row) i)) (+ (double (row-y view row)) (/ (double (:h row)) 2.0)))])

(defn- pose-hit
  [view x y idx row]
  (let [beat (x->beat view x)
        [ls le] (:lit row)
        [w0 w1] (:window row)
        lit? (<= (double ls) beat (double le))
        reach (double (:mark-px metrics))
        near (when lit?
               (first (reduce (fn [[_ d :as best] i]
                                (let [d' (Math/abs (- (double x) (double (first (pose-xy view row i)))))]
                                  (if (and (<= d' reach) (< d' (double d))) [i d'] best)))
                              [nil Double/POSITIVE_INFINITY]
                              (filter #(<= (- (double w0) 1.0e-6) (double (nth (:beats row) %)) (+ (double w1) 1.0e-6)) (range (count (:beats row)))))))]
    (cond-> {:type :pose :row-idx idx :row row :beat beat :lit? lit?}
      near (assoc :pose near
                  :on-point? (<= (Math/abs (- (double y) (double (second (pose-xy view row near))))) reach)))))

(defn- clip-part
  [folder? clip y cy ch]
  (if (or folder? (contains? takes/no-own-light-types (:type clip))
          (<= (double ch) (+ 2.0 (double (:title-h metrics)))))
    :title
    (if (<= (- (double y) (double cy)) (double (:title-h metrics)))
      :title
      :body)))

(defn- clip-hit
  [view x y idx row selection beat]
  (let [inside? (fn [[cx cy cw ch]] (and (>= x cx) (<= x (+ cx cw)) (>= y cy) (<= y (+ cy ch))))
        folder? (= :folder (:kind row))
        order (rseq (clip-draw-order row selection))
        {marks true clips false} (group-by #(boolean (and (not folder?) (mark? %))) order)]
    (or (some (fn [m] (when (inside? (mark-rect view row m))
                        {:type :clip :clip m :row-idx idx :row row :edge :center :part :title}))
              marks)
        (some (fn [clip]
                (let [[cx cy cw ch :as rect] (clip-rect view row clip)]
                  (when (inside? rect)
                    {:type :clip :clip clip :row-idx idx :row row
                     :edge (if folder? :center (edge-of x cx cw))
                     :part (if (on-disclosure? view row clip x y) :disclosure (clip-part folder? clip y cy ch))})))
              clips)
        {:type :lane :row-idx idx :row row :beat beat})))

(defn hit-test
  "What's at canvas (x, y), topmost first: {:type :loop|:end|:ruler|:clip
   |:lane|:envelope|:effect|:pose|:empty …}, an editable automation hit marked :editable?
   with :point, :segment or :near? as the pointer is near a point or line."
  [rows cue view x y selection]
  (let [{:keys [ruler-h]} metrics
        [band-y band-h] (loop-band-y)
        beat (x->beat view x)]
    (if (< y ruler-h)
      (let [[ls le :as brace] (model/loop-brace cue)
            lx (when brace (beat->x view ls))
            lw (when brace (* (- (double le) (double ls)) (double (:zoom view))))]
        (cond
          (and brace (>= y band-y) (< y (+ band-y band-h)) (>= x lx) (<= x (+ lx lw)))
          {:type :loop :edge (edge-of x lx lw)}

          (when-let [e (end-beat cue)] (<= (Math/abs (- (double x) (beat->x view e))) 4.0))
          {:type :end :beat (end-beat cue)}

          :else
          {:type :ruler :beat beat}))
      (if-let [[idx row] (row-at rows view y)]
        (case (:kind row)
          :envelope (envelope-hit view x y idx row)
          :effect {:type :effect :row-idx idx :row row :beat beat}
          :pose (pose-hit view x y idx row)
          (clip-hit view x y idx row selection beat))
        {:type :empty :beat beat}))))
