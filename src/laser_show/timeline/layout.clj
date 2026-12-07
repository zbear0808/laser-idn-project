(ns laser-show.timeline.layout
  "Pure layout for the timeline editor: one source of row positions for the
   header column, the lanes and hit-testing, plus the viewport maths.
   
   Coordinates:
   - content y: 0 = top of the first row (rows stack with :row-gap between)
   - canvas y:  0 = top of the lane canvas; the ruler is the first
                (:ruler-h metrics) px, lanes start below it
   - beats map to canvas x through the viewport:
       view = {:zoom px-per-beat :scroll-beat b :scroll-y px :width px :height px}
     where :width/:height are the lane canvas size (ruler included)."
  (:require [laser-show.routing.targets :as targets]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]))


(def metrics
  {:ruler-h 36
   :track-h 36
   :folder-h 26
   :row-gap 1
   :header-w 220
   :edge-grab-px 6
   :min-clip-px 6
   :loop-band-h 6
   :summary-h 8
   :clip-inset-y 3
   :indent-px 14
   :take-h 30
   :mark-px 6})

(def zoom-bounds {:min 2.0 :max 400.0})


;; ============================================================
;; Rows
;; ============================================================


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
  (vec (sort-by #(double (or (model/clip-start %) 0.0)) clips)))

(defn- take-rows
  "The lane rows under leaf track row r, from y: one per take, top to
   bottom, while its lanes are shown."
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

(defn rows
  "Display rows for the tracks tree, top to bottom:
   [{:id :kind (:track | :folder | :take) :index :depth :y :h :track :color
     :muted? :target :target-inherited? :clips :summary-clips}]
   :index is a track or folder row's place among the track and folder rows,
   so header ids don't shift when lanes show. :clips are a track row's
   main-lane clips (by start). Under a leaf track whose :takes-shown? is
   set comes a row per take, {:id [t k] :kind :take :track-id t :take-id k
   :take take :lane j :index (the track's) :depth :y :h :color :muted?
   :clips (that take's items)}. Folder rows carry every descendant main-lane
   clip as :summary-clips; a collapsed folder hides its children. :target
   is the effective target (its own, else its folder's; nil = the cue's),
   :target-inherited? whether it isn't the row's own (zones plan Z4)."
  ([tracks clips] (rows tracks clips metrics))
  ([tracks clips {:keys [track-h folder-h row-gap] :as mx}]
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
               h (if folder? folder-h track-h)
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
   lanes' items are on no row. What Select All selects (PR-T P-12)."
  [rows]
  (into #{} (comp (mapcat #(concat (:clips %) (:summary-clips %))) (map :id)) rows))

(defn content-height
  "Height of all rows (content px)."
  [rows]
  (if-let [r (peek rows)] (+ (:y r) (:h r)) 0))

(defn content-beats
  "Scrollable length in beats: the last clip, take span or loop end (at
   least 16), plus 16."
  [cue]
  (let [{:keys [enabled? start duration]} (:loop cue)
        loop-end (if enabled? (+ (double (or start 0.0)) (double (or duration 0.0))) 0.0)]
    (+ 16.0 (max 16.0 (model/content-end cue) loop-end))))


;; ============================================================
;; Viewport
;; ============================================================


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
  (max 0.0 (- (double (or height 0)) (:ruler-h metrics))))

(defn row-y
  "Canvas y of a row's top edge."
  [view row]
  (+ (:ruler-h metrics) (- (double (:y row)) (double (:scroll-y view 0)))))

(defn row-at
  "The row at canvas y (lanes only), with its index: [idx row] or nil.
   The 1 px gaps between rows belong to the row above."
  [rows view y]
  (let [cy (+ (- (double y) (:ruler-h metrics)) (double (:scroll-y view 0)))]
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
        (update :scroll-y #(clamp (or % 0.0) 0.0 max-y)))))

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
      (update :scroll-y #(clojure.core/max 0.0 (+ (double (or % 0.0)) (double dy))))))

(defn fit
  "Zoom so the whole content fits the width, scrolled to the start."
  [view content-beats]
  (assoc view
         :zoom (clamp (/ (double (max 1 (:width view))) (double content-beats))
                      (:min zoom-bounds) (:max zoom-bounds))
         :scroll-beat 0.0))


;; ============================================================
;; Detail panel
;; ============================================================


(def detail-height-bounds
  "[min max] height of the editor's bottom detail panel, px."
  [160.0 600.0])

(def default-detail-height 300.0)

(def min-lanes-height
  "Lane canvas height (ruler included) a detail-panel drag always leaves:
   the ruler and about two tracks."
  120.0)

(defn clamp-detail-height
  "h kept inside detail-height-bounds. Anything that isn't a number (or is
   NaN) gives default-detail-height."
  ^double [h]
  (let [[lo hi] detail-height-bounds]
    (if (and (number? h) (not (Double/isNaN (double h))))
      (clamp h lo hi)
      default-detail-height)))

(defn detail-drag-height
  "Detail panel height while its top edge is dragged: the height at the press
   (h0) plus how far the pointer has moved up since (screen y0 - y). Kept
   inside detail-height-bounds, and low enough that the lane canvas (lanes-h
   at the press) keeps min-lanes-height. A panel that already leaves less
   than that can shrink but not grow."
  ^double [h0 y0 y lanes-h]
  (let [[lo hi] detail-height-bounds
        h0 (double h0)
        cap (max h0 (min (double hi) (+ h0 (- (double lanes-h) min-lanes-height))))]
    (clamp (+ h0 (- (double y0) (double y))) lo cap)))


;; ============================================================
;; Ruler and grid
;; ============================================================


(def beats-per-bar 4)

(defn- tick-levels
  "Spacing (beats) of each tick kind at this zoom, plus which kinds get labels."
  [zoom]
  (let [zoom (double zoom)]
    (cond
      (< zoom 6.0)  {:bar 16 :label #{:bar}}
      (< zoom 24.0) {:bar 4 :beat 1 :label #{:bar}}
      (< zoom 96.0) {:bar 4 :beat 1 :label #{:bar :beat}}
      :else         {:bar 4 :beat 1 :sub 0.25 :label #{:bar :beat}})))

(defn- bar-beat-label [beat]
  (let [b (long (Math/round (double beat)))
        bar (inc (quot b beats-per-bar))
        in-bar (inc (mod b beats-per-bar))]
    (if (= 1 in-bar) (str bar) (str bar "." in-bar))))

(def ^:private time-steps
  "Candidate label spacings in seconds for the time ruler."
  [1 2 5 10 15 30 60 120 300 600 1800 3600])

(defn- time-ticks
  "Time-mode ticks: labelled every `major` seconds (at least ~70 px apart),
   minor ticks between, frame ticks at >= 400 px per second.
   opts: {:bpm :tc-start :fps}. Labels are mm:ss (h:mm:ss past an hour)."
  [view {:keys [bpm tc-start fps]}]
  (let [bpm (double (or bpm 120.0))
        tc-start (double (or tc-start 0.0))
        px-per-s (* (double (:zoom view)) (/ bpm 60.0))
        major (or (some #(when (>= (* px-per-s %) 70.0) %) time-steps) (peek time-steps))
        minor (cond
                (>= px-per-s 400.0) (/ 1.0 (double (or fps 30)))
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
  "Ticks in the visible range: [{:beat :x :kind (:bar | :beat | :sub) :label}].
   One table drives both the ruler and the grid. Bars are 1-based (4/4);
   beat labels read bar.beat (\"5.3\").
   With opts {:mode :time :bpm :tc-start :fps} the ticks follow show time
   instead (see time-ticks); :bar is then a labelled time tick."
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
                                  (str (inc (quot (long b) beats-per-bar)))
                                  (bar-beat-label b)))}))))
          (range first-i (inc last-i)))))


;; ============================================================
;; Hit testing
;; ============================================================


(defn clip-rect
  "[x y w h] of a clip in a row on the canvas (inset so neighbours show a gap)."
  [view row clip]
  (let [{:keys [min-clip-px clip-inset-y summary-h]} metrics
        x (beat->x view (or (model/clip-start clip) 0.0))
        w (max min-clip-px (- (* (double (or (model/clip-length clip) 0.0)) (double (:zoom view))) 2.0))
        top (row-y view row)]
    (if (= :folder (:kind row))
      [(+ x 1.0) (+ top (/ (- (:h row) summary-h) 2.0)) w summary-h]
      [(+ x 1.0) (+ top clip-inset-y) w (- (:h row) (* 2 clip-inset-y))])))

(defn mark?
  "Is item a mark (an instant, drawn as a tick: takes/mark-types)?"
  [item]
  (contains? takes/mark-types (:type item)))

(defn mark-rect
  "[x y w h] of a mark (a press) in a row: a tick :mark-px wide centred on
   its start, as tall as a clip."
  [view row item]
  (let [{:keys [mark-px clip-inset-y]} metrics
        x (beat->x view (or (model/clip-start item) 0.0))
        top (row-y view row)]
    [(- x (/ (double mark-px) 2.0)) (+ top clip-inset-y) (double mark-px) (- (:h row) (* 2 clip-inset-y))]))

(defn item-rect
  "Where item is drawn and hit in row: mark-rect for a mark, else
   clip-rect."
  [view row item]
  (if (and (mark? item) (not= :folder (:kind row)))
    (mark-rect view row item)
    (clip-rect view row item)))

(defn automation-points
  "An :automation item's curve in canvas coordinates [[x y] …]: its
   [own-beat value] :points placed at origin + beat (origin = start −
   offset), value 0 at the clip's bottom and 1 at its top, cut to the
   item's window (the value at each edge interpolated)."
  [view row item]
  (let [[_ cy _ ch] (clip-rect view row item)
        s (double (or (model/clip-start item) 0.0))
        e (double (or (model/clip-end item) s))
        origin (- s (double (or (:timeline/offset item) 0.0)))
        pts (vec (keep (fn [[b v]] (when (and (number? b) (number? v)) [(+ origin (double b)) (double v)]))
                       (:points item)))
        value-at (fn [beat]
                   (let [beat (double beat)]
                     (cond
                       (empty? pts) nil
                       (<= beat (double (first (first pts)))) (second (first pts))
                       (>= beat (double (first (peek pts)))) (second (peek pts))
                       :else (some (fn [[[b0 v0] [b1 v1]]]
                                     (when (<= (double b0) beat (double b1))
                                       (if (== (double b0) (double b1))
                                         (double v1)
                                         (+ (double v0) (* (- (double v1) (double v0))
                                                           (/ (- beat (double b0)) (- (double b1) (double b0))))))))
                                   (partition 2 1 pts)))))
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
    (when (and (not (get-in cue [:loop :enabled?])) (pos? (double end)))
      end)))

(defn hit-test
  "What's at canvas (x, y), topmost first:
   {:type :loop :edge e}           the loop band (only its drawn strip)
   {:type :end :beat b}            the end marker, within 4 px, in the ruler
   {:type :ruler :beat b}          the rest of the ruler
   {:type :clip :clip c :row-idx i :row r :edge e}
                                   e is :left/:right/:center; summary bars
                                   on folder rows are always :center, and
                                   so is a mark (a press), hit before the
                                   row's other clips
   {:type :lane :row-idx i :row r :beat b}
   {:type :empty :beat b}          below the last row"
  [rows cue view x y selection]
  (let [{:keys [ruler-h]} metrics
        [band-y band-h] (loop-band-y)
        beat (x->beat view x)]
    (if (< y ruler-h)
      (let [{:keys [start duration] :or {start 0.0 duration 0.0}} (:loop cue)
            lx (beat->x view start)
            lw (* (double duration) (double (:zoom view)))]
        (cond
          (and (:loop cue) (>= y band-y) (< y (+ band-y band-h)) (>= x lx) (<= x (+ lx lw)))
          {:type :loop :edge (edge-of x lx lw)}

          (when-let [e (end-beat cue)] (<= (Math/abs (- (double x) (beat->x view e))) 4.0))
          {:type :end :beat (end-beat cue)}

          :else
          {:type :ruler :beat beat}))
      (if-let [[idx row] (row-at rows view y)]
        (let [inside? (fn [[cx cy cw ch]] (and (>= x cx) (<= x (+ cx cw)) (>= y cy) (<= y (+ cy ch))))
              folder? (= :folder (:kind row))
              order (rseq (clip-draw-order row (or selection #{})))
              {marks true clips false} (group-by #(boolean (and (not folder?) (mark? %))) order)]
          (or (some (fn [m] (when (inside? (mark-rect view row m))
                              {:type :clip :clip m :row-idx idx :row row :edge :center}))
                    marks)
              (some (fn [clip]
                      (let [[cx _ cw _ :as rect] (clip-rect view row clip)]
                        (when (inside? rect)
                          {:type :clip :clip clip :row-idx idx :row row
                           :edge (if folder? :center (edge-of x cx cw))})))
                    clips)
              {:type :lane :row-idx idx :row row :beat beat}))
        {:type :empty :beat beat}))))
