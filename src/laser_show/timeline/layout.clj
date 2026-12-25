(ns laser-show.timeline.layout
  "Layout for the timeline editor, pure: one source of row positions for
   headers, lanes and hit-testing, and the viewport maths. Content y 0 is the
   first row's top; canvas y 0 the lane canvas's top, the ruler first; beats
   map to canvas x by view {:zoom :scroll-beat :scroll-y :width :height}."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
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

(defn- fader-row-keys
  [{s :slot :as curve}]
  (let [name (automation/fader-slots s)]
    {:curve curve
     :fader? true
     :spec {:key s :type :float :min 0.0 :max 1.0 :label name}
     :off? false
     :label (str "Fader · " name)}))

(defn- curve-row-keys
  [owners off {e :effect k :key :as curve}]
  (let [{:keys [effect-id folder?]} (get owners e)
        spec (model/curve-param-spec owners curve)
        effect-name (:name (effects/get-effect effect-id))
        off? (contains? off [e k])]
    {:curve curve
     :spec spec
     :off? off?
     :label (if (and spec effect-name)
              (off-label (automation/lane-label (if folder? :folder :track) effect-name (:label spec)) off?)
              "Track · (effect removed)")}))

(def track-height-bounds
  "[min max] height of a resized track row, px."
  [28.0 240.0])

(defn clamp-track-height
  "h kept inside track-height-bounds."
  ^double [h]
  (let [[lo hi] track-height-bounds]
    (cue-timing/finite-in h (double lo) (double hi) (double (:track-h metrics)))))

(defn rows
  "The display rows of the tracks tree, top to bottom: [{:id :kind (:track,
   :folder, :take) :index :depth :y :h :color :muted? :target :clips
   :summary-clips} …], take rows under shown takes, curve tracks' with :curve."
  ([tracks clips] (rows tracks clips metrics))
  ([tracks clips {:keys [track-h folder-h row-gap automation-h track-heights] :as mx}]
   (let [{lane-items true main-items false} (group-by #(some? (:take-id %)) clips)
         by-track (group-by :track-id main-items)
         by-lane (group-by (juxt :track-id :take-id) lane-items)
         colors (track-colors tracks)
         owners (delay (model/track-effect-owners tracks))
         off (delay (automation/tracks-off-keys tracks))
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
               curve (when-not folder? (:curve-of track))
               custom-h (when-let [ch (get track-heights (:id track))] (clamp-track-height ch))
               h (cond folder? folder-h curve automation-h custom-h custom-h :else track-h)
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
                    :has-automation? (boolean (some #(seq (:automation %)) (:effects track)))
                    :target target
                    :target-inherited? (nil? own)
                    :clips (if folder? [] (sort-clips (get by-track (:id track))))
                    :summary-clips (if folder? (descendant-clips track) [])}
               row (if curve (merge row (if (:slot curve) (fader-row-keys curve) (curve-row-keys @owners @off curve))) row)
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
   shown? An envelope opens only under a clip that is shown."
  [tracks clip]
  (some? (holding-row-index (rows tracks [clip]) clip)))

(defn with-envelope-row
  "rows with edit's envelope row ({:clip-id :effect-id :key}) just after its
   clip's row and the rows below moved down; rows as they are without an
   edit or when its clip, effect, spec or row is missing."
  [rows cue {:keys [clip-id effect-id key] :as edit}]
  (let [{:keys [clip spec] fx :effect} (when edit (automation/envelope-of cue clip-id effect-id key))
        i (when spec (holding-row-index rows clip))]
    (if-not i
      rows
      (let [{:keys [row-gap automation-h]} metrics
            holding (nth rows i)
            y (+ (:y holding) (:h holding) row-gap)
            shift (+ automation-h row-gap)
            start (double (model/clip-start clip))
            off? (contains? (:automation-off fx) key)
            row {:id (automation/envelope-lane clip-id effect-id key)
                 :kind :envelope
                 :track-id (:track-id clip)
                 :clip-id clip-id
                 :effect-id effect-id
                 :key key
                 :lit [start (double (model/clip-end clip))]
                 :index (:index holding)
                 :depth (:depth holding)
                 :color (:color holding)
                 :y y
                 :h automation-h
                 :clips []
                 :summary-clips []
                 :off? off?
                 :label (off-label (automation/lane-label :clip (:name (effects/get-effect (:effect-id fx))) (:label spec)) off?)
                 :points (get-in fx [:automation key] [])
                 :origin (takes/origin clip)
                 :window (automation/envelope-window clip)
                 :spec spec
                 :static (curves/unscaled (automation/static-value fx key spec) spec)}]
        (-> (subvec rows 0 (inc i))
            (conj row)
            (into (map #(update % :y + shift)) (subvec rows (inc i))))))))

(defn with-track-automation-rows
  "rows with inline track-effect automation lanes inserted beneath each
   track when :automation-mode? is on (unless folded). Shows every lane
   listed in :shown-lanes plus any track effect parameter with points."
  [rows cue {:keys [automation-mode? shown-lanes folded-lanes]}]
  (if-not automation-mode?
    rows
    (let [{:keys [row-gap automation-h]} metrics
          off (automation/tracks-off-keys (:tracks cue []))]
      (loop [[r & more] rows
             y 0
             out []]
        (if-not r
          out
          (let [r' (assoc r :y y)
                out (conj out r')
                y (+ y (:h r') row-gap)
                tid (:id r)
                track (when (and (= :track (:kind r)) (not (:curve r)) (not (contains? folded-lanes tid)))
                        (:track r))
                auto-pairs (when track
                             (for [fx (:effects track)
                                   k (keys (:automation fx))]
                               [(:id fx) k]))
                extra-pairs (when track (get shown-lanes tid))
                pairs (distinct (concat auto-pairs extra-pairs))
                lane-rows (when (seq pairs)
                            (loop [[[eid k] & ps] pairs
                                   ly y
                                   acc []]
                              (if-not eid
                                acc
                                (if-let [{fx :effect :keys [spec]} (automation/track-envelope-of cue tid eid k)]
                                  (let [off? (contains? off [eid k])
                                        fx-name (:name (effects/get-effect (:effect-id fx)))
                                        lr {:id (automation/track-envelope-lane tid eid k)
                                            :kind :envelope
                                            :track-envelope? true
                                            :track-id tid
                                            :effect-id eid
                                            :key k
                                            :lit [0.0 1.0e9]
                                            :index (:index r)
                                            :depth (:depth r)
                                            :color (:color r)
                                            :y ly
                                            :h automation-h
                                            :clips []
                                            :summary-clips []
                                            :off? off?
                                            :label (off-label (automation/lane-label :track fx-name (:label spec)) off?)
                                            :points (get-in fx [:automation k] [])
                                            :origin 0.0
                                            :window [0.0 Double/POSITIVE_INFINITY]
                                            :spec spec
                                            :static (curves/unscaled (automation/static-value fx k spec) spec)}]
                                    (recur ps (+ ly automation-h row-gap) (conj acc lr)))
                                  (recur ps ly acc)))))
                y (if (seq lane-rows)
                    (+ (:y (peek lane-rows)) (:h (peek lane-rows)) row-gap)
                    y)]
            (recur more y (into out lane-rows))))))))

(defn alt-stripe-ids
  "Ids of the rows the lanes stripe in the alternate shade: every other
   row, counting only the rows of tracks, folders and takes, so an open
   envelope row (with-envelope-row) never swaps the stripes below it."
  [rows]
  (into #{}
        (comp (remove #(= :envelope (:kind %))) (keep-indexed (fn [i r] (when (odd? i) (:id r)))))
        rows))

(defn content-height
  "Height of all rows (content px)."
  [rows]
  (if-let [r (peek rows)] (+ (:y r) (:h r)) 0))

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

(defn grid-ticks
  "Vertical grid lines matching snap-opts {:value :adaptive?} when fixed
   grid is active, or falling back to zoom-based ruler-ticks when adaptive."
  [view {:keys [value adaptive?] :as snap-opts} ruler-opts]
  (if (and (not adaptive?) (number? value) (pos? (double value)))
    (let [step (double value)
          zoom (double (:zoom view))
          step (loop [s step]
                 (if (or (>= (* s zoom) 8.0) (>= s 16.0))
                   s
                   (recur (* s 2.0))))
          [b0 b1] (visible-beat-range view)
          first-i (long (Math/floor (/ b0 step)))
          last-i (long (Math/ceil (/ b1 step)))]
      (into []
            (keep (fn [i]
                    (let [beat (* i step)
                          bar? (< (Math/abs (- beat (* (Math/rint (/ beat 4.0)) 4.0))) 1e-9)
                          whole? (< (Math/abs (- beat (Math/rint beat))) 1e-9)]
                      (when (>= beat 0.0)
                        {:beat beat
                         :x (beat->x view beat)
                         :kind (cond bar? :bar whole? :beat :else :sub)}))))
            (range first-i (inc last-i))))
    (ruler-ticks view ruler-opts)))

(def detail-height-bounds
  "[min max] height of the editor's bottom detail panel, px."
  [160.0 600.0])

(def default-detail-height 300.0)

(def min-lanes-height
  "Lane canvas height (ruler included) a detail-panel drag always leaves:
   the ruler and about two tracks."
  120.0)

(defn clamp-detail-height
  "h kept inside detail-height-bounds. Anything that isn't a finite number
   gives default-detail-height."
  ^double [h]
  (let [[lo hi] detail-height-bounds]
    (cue-timing/finite-in h (double lo) (double hi) default-detail-height)))

(defn detail-drag-height
  "The detail panel's height while its top edge is dragged from screen y0 to
   y, h0 at the press, inside detail-height-bounds and leaving the lanes
   min-lanes-height."
  ^double [h0 y0 y lanes-h]
  (let [[lo hi] detail-height-bounds
        h0 (double h0)
        cap (max h0 (min (double hi) (+ h0 (- (double lanes-h) min-lanes-height))))]
    (clamp (+ h0 (- (double y0) (double y))) lo cap)))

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
  "The id an automation lane has in a time selection's :lanes: an
   envelope row's [:envelope c e k], a curve track's row's track id; nil
   for any other row."
  [row]
  (when (or (= :envelope (:kind row)) (:curve row))
    (:id row)))

(defn row-param
  "[effect-id key] of the parameter an automation row edits: a :param
   curve track's row's, or an envelope row's; nil for any other row (a
   fader's curve track's too)."
  [row]
  (cond
    (= :envelope (:kind row)) [(:effect-id row) (:key row)]
    (get-in row [:curve :effect]) [(get-in row [:curve :effect]) (get-in row [:curve :key])]))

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
  "The lane ids (lane-id) of the automation lanes the editor shows for show
   cue with envelope edit edit open (the editor's :automation-edit): its
   rows', so a lane in a collapsed folder or a hidden take lane isn't one."
  [cue edit]
  (lanes-of (with-envelope-row (rows (:tracks cue) (:items cue)) cue edit)))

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

(defn segment-line
  "[[x0 y0] [x1 y1]], the canvas ends of segment i of pts (own beat 0 at
   origin) on automation row row; a held end runs to lo or hi, and with no
   pts the line is at static."
  [view row origin pts i [lo hi] static]
  (let [n (count pts)
        i (long i)
        xy (fn [j] (let [[b v] (nth pts j)] [(beat->x view (+ (double origin) (double b))) (value-y view row v)]))]
    (cond
      (zero? n) [[(beat->x view lo) (value-y view row static)] [(beat->x view hi) (value-y view row static)]]
      (neg? i) (let [[x y] (xy 0)] [[(min (double x) (beat->x view lo)) y] [x y]])
      (>= (inc i) n) (let [[x y] (xy (dec n))] [[x y] [(max (double x) (beat->x view hi)) y]])
      :else [(xy i) (xy (inc i))])))

(defn automation-points
  "An :automation item's curve as canvas points [[x y] …], value 0 at the
   clip's bottom and 1 at its top, cut to the item's window."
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

(defn- nearest-segment
  [xys x y]
  (let [n (count xys)
        [fx fy] (first xys)
        [lx ly] (peek xys)
        corner (fn [i] (cond
                         (neg? (long i)) [(- (double fx) held-px) fy]
                         (>= (long i) n) [(+ (double lx) held-px) ly]
                         :else (nth xys i)))]
    (reduce (fn [[_ d :as best] i]
              (let [d' (segment-distance x y (corner i) (corner (inc (long i))))]
                (if (< d' (double d)) [i d'] best)))
            [nil Double/POSITIVE_INFINITY]
            (range -1 n))))

(defn- with-segment
  [hit view row origin pts static x y]
  (let [xys (if (seq pts)
              (envelope-points view row origin pts)
              [[(double x) (value-y view row static)]])
        [i d] (nearest-segment xys x y)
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

(defn- clip-part
  [folder? curve? clip y cy ch]
  (if (or folder? curve? (contains? takes/no-own-light-types (:type clip))
          (<= (double ch) (+ 2.0 (double (:title-h metrics)))))
    :title
    (if (<= (- (double y) (double cy)) (double (:title-h metrics)))
      :title
      :body)))

(defn- clip-hit
  [view x y idx row selection beat]
  (let [inside? (fn [[cx cy cw ch]] (and (>= x cx) (<= x (+ cx cw)) (>= y cy) (<= y (+ cy ch))))
        folder? (= :folder (:kind row))
        curve? (some? (:curve row))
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
                     :part (clip-part folder? curve? clip y cy ch)})))
              clips)
        {:type :lane :row-idx idx :row row :beat beat})))

(defn hit-test
  "What's at canvas (x, y), topmost first: {:type :loop|:end|:ruler|:clip
   |:lane|:envelope|:empty …}, an editable automation hit marked :editable?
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
        (if (= :envelope (:kind row))
          (envelope-hit view x y idx row)
          (let [sole (when (and (:curve row) (= 1 (count selection)))
                       (u/seek #(contains? selection (:id %)) (:clips row)))
                point (when sole (near-point view row (takes/origin sole) (:points sole) x y))]
            (if point
              {:type :clip :clip sole :row-idx idx :row row :edge :center :point point
               :editable? true :item-id (:id sole)}
              (let [h (clip-hit view x y idx row selection beat)
                    item (cond
                           (nil? sole) nil
                           (= :lane (:type h)) (automation/governing (:clips row) beat)
                           (and (= (:id sole) (:id (:clip h))) (= :center (:edge h))) sole)]
                (if (seq (:points item))
                  (-> (with-segment h view row (takes/origin item) (:points item) nil x y)
                      (assoc :editable? true :item-id (:id item)))
                  h)))))
        {:type :empty :beat beat}))))
