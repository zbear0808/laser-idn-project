(ns laser-show.views.components.visual-editors.timeline-editor
  "The timeline editor: toolbar, header column, lane canvas with its playhead, scroll
   bars, inspector and preset drawer, header and lanes on one layout. Its viewport lives
   in view-local state (fx/ext-state), changed on the FX thread, never through app
   events. Gestures preview locally and commit one :timeline/apply-op on release."
  (:require [cljfx.api :as fx]
            [laser-show.animation.show-time :as show-time]
            [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.timeline.browser :as browser]
            [laser-show.views.components.visual-editors.timeline.canvas-input :as input]
            [laser-show.views.components.visual-editors.timeline.device-chain :as device-chain]
            [laser-show.views.components.visual-editors.timeline.draw :as draw]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]
            [laser-show.views.components.visual-editors.timeline.header :as header]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector]
            [laser-show.views.components.visual-editors.timeline.recording :as rec-view]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar]
            [laser-show.views.components.visual-editors.timeline.viewport :as viewport])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input DragEvent KeyCode MouseEvent]
           [javafx.scene.layout Region]
           [javafx.scene.text TextAlignment]))

(def ^:private m layout/metrics)

(def ^:private initial-view
  {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 0.0 :height 0.0})

(defn- draw-lanes! [^GraphicsContext gc {:keys [rows view selected-track-id insert-track-id cue]} width height]
  (let [ruler-h (:ruler-h m)
        lp (model/loop-of cue)
        alt (layout/alt-stripe-ids rows)]
    (.setFill gc cc/tl-bg)
    (.fillRect gc 0 ruler-h width (- height ruler-h))
    (doseq [r rows
            :let [y (layout/row-y view r)]
            :when (and (< y height) (> (+ y (:h r)) ruler-h))]
      (.setFill gc (cond
                     (= :folder (:kind r)) cc/tl-lane-folder
                     (= :take (:kind r)) cc/tl-take-lane
                     (contains? alt (:id r)) cc/tl-lane-alt
                     :else cc/tl-lane))
      (.fillRect gc 0 y width (:h r))
      (when (:curve r)
        (.setFill gc cc/tl-auto-lit)
        (.fillRect gc 0 y width (:h r))
        (when (:off? r)
          (.setFill gc cc/tl-auto-off)
          (.fillRect gc 0 y width (:h r))))
      (when (= selected-track-id (:id r))
        (.setFill gc cc/tl-lane-selected)
        (.fillRect gc 0 y width (:h r)))
      (when (= insert-track-id (:id r))
        (.setFill gc (cc/color (or (:color r) "#5BA5F5")))
        (.fillRect gc 0 y 3 (:h r))))
    (when-let [[ls le] lp]
      (let [x0 (max 0.0 (layout/beat->x view ls))
            x1 (min (double width) (layout/beat->x view le))]
        (when (> x1 x0)
          (.setFill gc cc/tl-loop-tint)
          (.fillRect gc x0 ruler-h (- x1 x0) (- height ruler-h)))))))

(defn- draw-grid! [^GraphicsContext gc ticks width height]
  (let [ruler-h (:ruler-h m)
        sub-wide? (let [subs (filter #(= :sub (:kind %)) ticks)]
                    (or (< (count subs) 2)
                        (>= (- (double (:x (second subs))) (double (:x (first subs)))) 12.0)))]
    (.setLineWidth gc 1.0)
    (doseq [{:keys [x kind]} ticks
            :when (and (<= 0 x width) (or (not= kind :sub) sub-wide?))]
      (.setStroke gc (case kind :bar cc/tl-grid-bar :beat cc/tl-grid-beat cc/tl-grid-sub))
      (.strokeLine gc (draw/crisp x) ruler-h (draw/crisp x) height))))

(defn- range-row?
  [sel r]
  (and sel
       (= (:track-id sel) (if (= :take (:kind r)) (:track-id r) (:id r)))
       (case (:kind r)
         :track (nil? (:take-id sel))
         :take (= (:take-id sel) (:take-id r))
         false)))

(defn- draw-range!
  [^GraphicsContext gc view r {:keys [start end]}]
  (let [x0 (layout/beat->x view start)
        x1 (layout/beat->x view end)
        y (layout/row-y view r)]
    (.setFill gc cc/tl-range)
    (.fillRect gc x0 y (- x1 x0) (:h r))
    (.setStroke gc cc/tl-marquee-stroke)
    (.setLineWidth gc 1.0)
    (.strokeLine gc (draw/crisp x0) y (draw/crisp x0) (+ y (:h r)))
    (.strokeLine gc (draw/crisp x1) y (draw/crisp x1) (+ y (:h r)))))

(defonce ^:private comp-regions-cache
  (atom nil))

(defn- comp-regions-of
  [items track-ids]
  (let [[i ts r] @comp-regions-cache]
    (if (and (identical? i items) (= ts track-ids))
      r
      (let [r (into {} (map (fn [t] [t (takes/comp-regions items t)])) track-ids)]
        (reset! comp-regions-cache [items track-ids r])
        r))))

(defn- time-selection-row?
  [ts r]
  (and ts
       (< (double (:from ts)) (double (:to ts)))
       (let [lane (case (:kind r)
                    :track {:track (:id r)}
                    :take {:track (:track-id r) :take (:take-id r)}
                    nil)]
         (and lane (some #(= lane %) (:lanes ts))))))

(defn- draw-time-selection!
  [^GraphicsContext gc view r {:keys [from to]}]
  (let [x0 (layout/beat->x view from)
        x1 (layout/beat->x view to)
        y (layout/row-y view r)]
    (.setFill gc cc/tl-range)
    (.fillRect gc x0 y (- x1 x0) (:h r))
    (.setStroke gc cc/tl-marquee-stroke)
    (.setLineWidth gc 1.0)
    (.strokeLine gc (draw/crisp x0) y (draw/crisp x0) (+ y (:h r)))
    (.strokeLine gc (draw/crisp x1) y (draw/crisp x1) (+ y (:h r)))))

(defn- draw-clips! [^GraphicsContext gc {:keys [rows view selection muted-track-ids colors hover-id audience-ids
                                                audition cue auto-selection time-selection] sel-range :range} width height]
  (let [[b0 b1] (layout/visible-beat-range view)
        half-mark (/ (/ (double (:mark-px m)) 2.0) (double (:zoom view)))
        visible? (fn [c] (and (< (- (double (model/clip-start c)) half-mark) b1)
                              (> (+ (double (model/clip-end c)) half-mark) b0)))
        regions (comp-regions-of (:items cue) (into #{} (keep #(when (= :take (:kind %)) (:track-id %))) rows))]
    (.save gc)
    (.beginPath gc)
    (.rect gc 0 (:ruler-h m) width (- height (:ruler-h m)))
    (.clip gc)
    (doseq [r rows
            :let [y (layout/row-y view r)]
            :when (and (< y height) (> (+ y (:h r)) (:ruler-h m)))]
      (case (:kind r)
        :envelope (draw/draw-envelope-row! gc view r width (layout/selection-band view r auto-selection))
        :folder
        (doseq [c (:summary-clips r) :when (visible? c)]
          (draw/draw-summary-bar! gc view r c (draw/summary-color (get colors (:track-id c)))))
        (let [lane? (= :take (:kind r))
              track-id (if lane? (:track-id r) (:id r))
              auditioned (get audition track-id)
              lane-dim? (if lane? (not= auditioned (:take-id r)) (some? auditioned))
              lane-regions (when lane? (get-in regions [track-id (:take-id r)]))
              clips (layout/clip-draw-order r selection)]
          (when-let [band (layout/selection-band view r auto-selection)]
            (draw/draw-selection-band! gc view r band))
          (doseq [c clips :when (visible? c)
                  :let [opts {:selected? (contains? selection (:id c))
                              :hover? (= hover-id (:id c))
                              :dimmed? (or lane-dim?
                                           (true? (:muted? c))
                                           (false? (:enabled? c))
                                           (contains? muted-track-ids (:track-id c)))
                              :color (:color r)
                              :audience? (contains? audience-ids (:id c))
                              :regions lane-regions}]]
            (case (:type c)
              :press (draw/draw-mark! gc view r c opts)
              :blackout (draw/draw-blackout! gc view r c opts)
              (draw/draw-clip! gc view r c opts)))
          (draw/draw-overlaps! gc view r (filter visible? (:clips r)))
          (when (:curve r)
            (draw/draw-curve-lane! gc view r selection width))
          (when (range-row? sel-range r)
            (draw-range! gc view r sel-range))
          (when (time-selection-row? time-selection r)
            (draw-time-selection! gc view r time-selection)))))
    (.restore gc)))

(defn- draw-ruler! [^GraphicsContext gc {:keys [view cue]} ticks width]
  (let [ruler-h (:ruler-h m)
        [band-y band-h] (layout/loop-band-y)]
    (.setFill gc cc/tl-ruler-bg)
    (.fillRect gc 0 0 width ruler-h)
    (.setLineWidth gc 1.0)
    (doseq [{:keys [x kind label]} ticks :when (<= -40 x width)]
      (.setStroke gc (case kind :bar cc/tl-grid-bar :beat cc/tl-grid-beat cc/tl-grid-sub))
      (let [tick (case kind :bar (- ruler-h 4) :beat 8 4)]
        (.strokeLine gc (draw/crisp x) (- band-y tick) (draw/crisp x) band-y))
      (when label
        (.setTextAlign gc TextAlignment/LEFT)
        (if (= kind :bar)
          (do (.setFont gc cc/tl-font-ruler) (.setFill gc cc/tl-ruler-text) (.fillText gc label (+ x 3) 13))
          (do (.setFont gc cc/tl-font-small) (.setFill gc cc/tl-ruler-text-dim) (.fillText gc label (+ x 3) 25)))))
    (when-let [[ls le] (model/loop-brace cue)]
      (let [enabled? (:enabled? (:loop cue))
            x (layout/beat->x view ls)
            w (* (- (double le) (double ls)) (double (:zoom view)))]
        (.setFill gc (if enabled? cc/tl-loop-on cc/tl-loop-off))
        (.fillRect gc x band-y w band-h)
        (.setFill gc (if enabled? cc/tl-selection cc/tl-ruler-text-dim))
        (.fillRect gc x band-y 2 band-h)
        (.fillRect gc (- (+ x w) 2) band-y 2 band-h)))
    (.setStroke gc cc/tl-grid-beat)
    (.strokeLine gc 0 (- ruler-h 0.5) width (- ruler-h 0.5))))

(defn- draw-past-end!
  [^GraphicsContext gc {:keys [view cue]} width height]
  (when-let [end (layout/end-beat cue)]
    (let [x (layout/beat->x view end)]
      (when (< x width)
        (.setFill gc cc/tl-past-end)
        (.fillRect gc (max 0.0 x) 0 (- width (max 0.0 x)) height)
        (when (>= x 0)
          (.setStroke gc cc/tl-end-marker)
          (.setLineWidth gc 1.0)
          (.strokeLine gc (draw/crisp x) 0 (draw/crisp x) height)
          (.setFill gc cc/tl-end-marker)
          (.fillRect gc (- (draw/crisp x) 3) 4 6 14))))))

(defn- draw-empty-state! [^GraphicsContext gc {:keys [rows view cue cursor-beat]} width height]
  (.setFont gc cc/tl-font-hint)
  (.setFill gc cc/tl-ghost-text)
  (cond
    (empty? rows)
    (do (.setTextAlign gc TextAlignment/CENTER)
        (.fillText gc "Add a track to get started" (/ width 2.0) (/ (+ height (:ruler-h m)) 2.0)))

    (empty? (:items cue))
    (let [r (or (u/seek #(= :track (:kind %)) rows) (first rows))]
      (.setTextAlign gc TextAlignment/LEFT)
      (.fillText gc (str "Click or drag a preset from the browser to add it (cursor at bar "
                         (toolbar/bar-beat-sub cursor-beat) ")")
                 12 (+ (layout/row-y view r) (/ (:h r) 2.0) 4)))))

(defn- draw-drop-preview!
  [^GraphicsContext gc {:keys [rows view]} preview width height]
  (when preview
    (let [ruler-h (:ruler-h m)
          row-by-id (fn [id] (u/seek #(= id (:id %)) rows))]
      (.save gc)
      (.beginPath gc)
      (.rect gc 0 ruler-h width (- height ruler-h))
      (.clip gc)
      (when-let [r (row-by-id (:highlight-row preview))]
        (.setFill gc cc/tl-drop-lane)
        (.fillRect gc 0 (layout/row-y view r) width (:h r)))
      (when-let [id (:highlight-clip preview)]
        (doseq [r rows
                c (:clips r)
                :when (= id (:id c))
                :let [[x y w h] (layout/clip-rect view r c)]]
          (.setStroke gc cc/tl-drop-target)
          (.setLineWidth gc 2.0)
          (.strokeRect gc (+ x 1) (+ y 1) (- w 2) (- h 2))))
      (when-let [{:keys [row-id start length]} (:ghost preview)]
        (let [x (draw/crisp (layout/beat->x view start))]
          (.setStroke gc cc/tl-snap-guide)
          (.setLineWidth gc 1.0)
          (.strokeLine gc x ruler-h x height)
          (when-let [r (row-by-id row-id)]
            (let [[cx cy cw ch] (layout/clip-rect view r {:timeline/start start :timeline/duration length})
                  hex (or (:color r) "#808080")]
              (.setFill gc (cc/color hex 0.35))
              (.fillRect gc cx cy cw ch)
              (.setStroke gc (cc/color hex))
              (.setLineDashes gc (double-array [4.0 3.0]))
              (.strokeRect gc (draw/crisp cx) (draw/crisp cy) (dec cw) (dec ch))))))
      (.restore gc))))

(defn- render-lanes!
  [^Canvas canvas value drag-info]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        height (.getHeight canvas)
        value (assoc value :hover-id (:hover-id drag-info))
        ticks (layout/ruler-ticks (:view value) (:ruler-opts value))
        grid-ticks (layout/grid-ticks (:view value) (:snap value) (:ruler-opts value))]
    (draw-lanes! gc value width height)
    (draw-grid! gc grid-ticks width height)
    (draw-clips! gc value width height)
    (draw-drop-preview! gc value (:drop-preview drag-info) width height)
    (draw-past-end! gc value width height)
    (draw-empty-state! gc value width height)
    (draw-ruler! gc value ticks width)
    (when-let [b (:scrub-beat value)]
      (let [x (draw/crisp (layout/beat->x (:view value) b))]
        (.setStroke gc cc/tl-cursor)
        (.setLineWidth gc 1.0)
        (.strokeLine gc x 0 x height)))
    (when-let [b (:guide-beat value)]
      (draw/draw-guide! gc (:view value) b (:ruler-h m) height))
    (when-let [line (when-not (:dragging? drag-info) (get-in drag-info [:hover-draw :segment]))]
      (draw/draw-segment-highlight! gc line))
    (when-let [{:keys [x y text]} (or (:readout value)
                                      (when-not (:dragging? drag-info) (get-in drag-info [:hover-draw :readout])))]
      (draw/draw-readout! gc x y text (:ruler-h m) width height))
    (when-let [[x y w h] (:marquee value)]
      (.setFill gc cc/tl-marquee-fill)
      (.fillRect gc x y w h)
      (.setStroke gc cc/tl-marquee-stroke)
      (.setLineWidth gc 1.0)
      (.strokeRect gc (draw/crisp x) (draw/crisp y) w h))))

(defn- drop-at
  [^DragEvent e value x y]
  (when-let [payload (dd/read-payload e :bank-item drop/valid-payload?)]
    (drop/drop-target payload
                      (assoc (input/hit value x y) :beat (layout/x->beat (:view value) x))
                      {:show-id (:show-id value)
                       :tracks (get-in value [:cue :tracks] [])
                       :snap (:snap value)})))

(defn- on-drop-over [x y e value _]
  (let [t (drop-at e value x y)]
    {:accept? (some? t)
     :drag-updates {:drop-preview (:preview t) :hover-id nil}}))

(defn- on-drop-exit [_ _]
  {:drag-updates {:drop-preview nil :hover-id nil}})

(defn- on-drop [x y e value _]
  {:dispatch (:event (drop-at e value x y))
   :drag-updates {:drop-preview nil :hover-id nil}})

(defn- draw-overlay! [^Canvas canvas {:keys [view cursor-beat playhead]}]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        height (.getHeight canvas)
        ruler-h (:ruler-h m)]
    (.clearRect gc 0 0 width height)
    (let [x (draw/crisp (layout/beat->x view cursor-beat))]
      (when (<= 0 x width)
        (.save gc)
        (.setStroke gc cc/tl-cursor)
        (.setLineWidth gc 1.0)
        (.setLineDashes gc (double-array [4.0 3.0]))
        (.strokeLine gc x ruler-h x height)
        (.restore gc)
        (.setStroke gc cc/tl-cursor)
        (.strokePolygon gc (double-array [(- x 4) x (+ x 4)]) (double-array [20 28 20]) 3)))
    (when playhead
      (let [x (layout/beat->x view playhead)]
        (when (<= 0 x width)
          (.setStroke gc cc/tl-playhead)
          (.setLineWidth gc 2.0)
          (.strokeLine gc x (- ruler-h 10) x height)
          (.setFill gc cc/tl-playhead)
          (.fillPolygon gc (double-array [(- x 5) (+ x 5) x])
                        (double-array [(- ruler-h 10) (- ruler-h 10) ruler-h]) 3))))))

(defn- follow!
  [^Canvas canvas {:keys [view follow? swap-state]} playhead]
  (let [vis (layout/visible-beats view)]
    (when (and follow? playhead (pos? vis))
      (let [page (long (Math/floor (/ (- playhead (:scroll-beat view)) vis)))]
        (when-not (zero? page)
          (let [scroll (max 0.0 (double (- (+ (:scroll-beat view) (* page vis)) (* 0.1 vis))))
                asked [(:scroll-beat view) scroll]
                props (.getProperties canvas)]
            (when (not= asked (.get props ::asked-scroll))
              (.put props ::asked-scroll asked)
              (swap-state assoc-in [:view :scroll-beat] scroll))))))))

(defn- redraw-overlay!
  [^Canvas canvas snapshot {:keys [show-id view cursor-beat] :as data} pulse-ns prev]
  (let [playhead (clock-view/position-at prev snapshot (shows/play-key show-id) pulse-ns)
        drawn [playhead view cursor-beat]
        props (.getProperties canvas)]
    (when (not= drawn (.get props ::drawn))
      (.put props ::drawn drawn)
      (draw-overlay! canvas {:view view :cursor-beat cursor-beat :playhead playhead}))
    (follow! canvas data playhead)))

(defn- overlay-canvas
  [{:keys [show-id view cursor-beat follow? swap-state]}]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-overlay!
   :every-pulse? true
   :desc {:fx/type :canvas
          :id "timeline-overlay"
          :managed false
          :mouse-transparent true
          :width (:width view)
          :height (:height view)
          :user-data {:show-id show-id :view view :cursor-beat cursor-beat
                      :follow? follow? :swap-state swap-state}}})

(defonce ^:private detail-drag
  (atom nil))

(defn- detail-panel
  [{:keys [height lanes-height swap-state inspector-props target show-id]}]
  (let [drag detail-drag
        drag-height (fn [^MouseEvent e]
                      (when-let [[y0 h0 lanes-h] @drag]
                        (layout/detail-drag-height h0 y0 (.getScreenY e) lanes-h)))]
    {:fx/type :v-box
     :id "timeline-detail"
     :style-class "tl-detail"
     :min-height height :pref-height height :max-height height
     :children
     [{:fx/type :region
       :id "timeline-detail-resize"
       :style-class "tl-detail-resize"
       :cursor :n-resize
       :on-mouse-pressed (fn [^MouseEvent e]
                           (reset! drag [(.getScreenY e) (double height) (double (or lanes-height 0.0))]))
       :on-mouse-dragged (fn [e]
                           (when-let [h (drag-height e)]
                             (swap-state assoc :detail-h h)))
       :on-mouse-released (fn [e]
                            (when-let [h (drag-height e)]
                              (swap-state assoc :detail-h h)
                              (events/dispatch! {:event/type :timeline/set-detail-height :height h}))
                            (reset! drag nil))}
      {:fx/type :h-box
       :v-box/vgrow :always
       :children [(assoc inspector-props :fx/type inspector/inspector :target target)
                  {:fx/type device-chain/device-chain :h-box/hgrow :always
                   :show-id show-id :target target}]}]}))

(defn- selection-span-of
  [value]
  (region/span-of (:cue value) (:time-selection value) (:selection value)))

(defn- make-on-key
  [viewport]
  (fn [^KeyCode key-code shift? value {:keys [modifiers] :as info}]
    (let [shortcut? (:shortcut? modifiers)
          alt? (:alt? modifiers)
          bare? (not (or shortcut? shift? alt?))
          no-cmd-alt? (not (or shortcut? alt?))]
      (cond
        (and no-cmd-alt? (or (= key-code KeyCode/EQUALS) (= key-code KeyCode/PLUS) (= key-code KeyCode/ADD)))
        (do (viewport/zoom-by! viewport 1.25) {:consumed? true})

        (and bare? (or (= key-code KeyCode/MINUS) (= key-code KeyCode/SUBTRACT)))
        (do (viewport/zoom-by! viewport (/ 1.0 1.25)) {:consumed? true})

        (and bare? (= key-code KeyCode/Z))
        (do (when-let [[s e] (selection-span-of value)]
              (viewport/zoom-to-span! viewport s e))
            {:consumed? true})

        (and bare? (= key-code KeyCode/X))
        (do (viewport/zoom-back! viewport) {:consumed? true})

        (and bare? (= key-code KeyCode/H))
        (do (viewport/fit-height! viewport) {:consumed? true})

        (and bare? (= key-code KeyCode/W))
        (do (viewport/fit! viewport) {:consumed? true})

        (and alt? shift? (not shortcut?) (= key-code KeyCode/F))
        (do (viewport/toggle-follow! viewport) {:consumed? true})

        (and shortcut? alt? (= key-code KeyCode/B))
        {:dispatch {:event/type :timeline/toggle-add-panel} :consumed? true}

        (and shortcut? (not shift?) (not alt?) (= key-code KeyCode/F))
        {:dispatch {:event/type :timeline/open-browser-search} :consumed? true}

        (and shortcut? shift? (= key-code KeyCode/SPACE))
        (if-let [beat (show-time/cue-beats @show-time/!runtime (shows/play-key (:show-id value)))]
          {:dispatch {:event/type :timeline/set-cursor-beat :show-id (:show-id value) :beat beat}
           :consumed? true}
          {:consumed? true})

        :else
        (let [res (input/on-key key-code shift? value info)]
          (when (contains? #{:timeline/play-from-cursor :timeline/continue-play :timeline/play}
                           (get-in res [:dispatch :event/type]))
            (viewport/resume-follow! viewport))
          res)))))

(defn- editor-body
  [{:keys [fx/context state swap-state show-id cue timeline-ui timeline-prefs title]}]
  (let [{:keys [selection cursor-beat]} timeline-ui
        snap (:snap timeline-prefs)
        {drawer-open? :open? browser-cat :category browser-search :search
         browser-width :width browser-selected :selected
         search-focus-n :search-focus-n} (:add-panel timeline-prefs)
        inspector-open? (:inspector-open? timeline-prefs)
        tracks (:tracks cue [])
        explain (fx/sub-ctx context routing-subs/target-explain (shows/play-key show-id))
        global-bpm (fx/sub-ctx context subs/bpm)
        transport (fx/sub-ctx context timeline-subs/timeline-transport show-id)
        ruler-opts {:mode (:ruler-mode timeline-prefs)
                    :bpm (playback/cue-bpm cue global-bpm)
                    :tc-start (tc/tc-start cue)
                    :fps (tc/cue-fps cue)}
        automation-edit (:automation-edit timeline-ui)
        rows (-> (layout/rows tracks (:items cue) (assoc layout/metrics :track-heights (:track-heights timeline-ui)))
                 (layout/with-envelope-row cue automation-edit)
                 (layout/with-track-automation-rows cue timeline-ui))
        soloed (:soloed timeline-ui)
        content-beats (layout/content-beats cue)
        content-height (layout/content-height rows)
        view (layout/clamp-view (:view state) content-beats content-height)
        follow? (:follow? state true)
        viewport {:swap-state swap-state :content-beats content-beats :content-height content-height}
        tracks-ui (fx/sub-ctx context subs/list-ui-state [:timeline-tracks show-id])
        selected-track-id (let [id (first (:selected-ids tracks-ui))]
                            (when (and id (model/find-track tracks id)) id))
        insert-track-id (model/insert-track tracks selected-track-id)
        lanes-h (layout/lanes-height view)
        visible (layout/visible-beats view)
        target (inspector/selection-target cue selection selected-track-id)
        audition (takes/audible (model/takes-by-track tracks) (:audition timeline-ui))
        sel-range (:range timeline-ui)]
    (cond->
     {:fx/type :border-pane
     :style-class "tl-root"
     :top {:fx/type toolbar/toolbar
           :show-id show-id :title title :viewport viewport :zoom (:zoom view) :snap snap
           :loop-enabled? (boolean (get-in cue [:loop :enabled?]))
           :follow? follow? :inspector-open? inspector-open? :drawer-open? drawer-open?
           :draw-mode? (boolean (:draw-mode? timeline-ui))
           :automation-mode? (boolean (:automation-mode? timeline-ui))
           :cursor-beat cursor-beat :swap-state swap-state
           :cue cue :global-bpm global-bpm :transport transport :ruler-opts ruler-opts
           :selection-count (count selection)
           :record-quantize (get-in timeline-prefs [:quantize :record])}
     :center
     {:fx/type :border-pane
      :center
      {:fx/type :h-box
       :children
       [{:fx/type header/header-column
         :rows rows :scroll-y (:scroll-y view) :viewport viewport :show-id show-id
         :selected-track-id selected-track-id
         :explain explain
         :renaming-id (or (:renaming-id state) (:renaming-id timeline-ui)) :swap-state swap-state
         :audition audition
         :soloed soloed
         :automation-mode? (boolean (:automation-mode? timeline-ui))
         :folded-lanes (:folded-lanes timeline-ui)}
        {:fx/type fx/ext-on-instance-lifecycle
         :h-box/hgrow :always
         :on-created (fn [^Region pane]
                       (let [sync! (fn [] (swap-state update :view assoc
                                                      :width (.getWidth pane) :height (.getHeight pane)))]
                         (.addListener (.widthProperty pane) (reify javafx.beans.value.ChangeListener
                                                               (changed [_ _ _ _] (sync!))))
                         (.addListener (.heightProperty pane) (reify javafx.beans.value.ChangeListener
                                                                (changed [_ _ _ _] (sync!))))))
         :desc
         {:fx/type :pane
          :id "timeline-lanes"
          :min-width 0 :min-height 0 :pref-width 400 :pref-height 200
          :on-scroll #(viewport/on-wheel! viewport %)
          :children
          [{:fx/type fx/ext-on-instance-lifecycle
            :on-created (fn [^javafx.scene.Node c]
                          (javafx.application.Platform/runLater #(.requestFocus c)))
            :desc
            {:fx/type ci/interactive-canvas
             :id "timeline-canvas"
             :style-class ["timeline-canvas"]
             :managed false
             :width (:width view)
             :height (:height view)
             :cursor "default"
             :history-transaction? false
             :value {:show-id show-id
                     :cue cue
                     :rows rows
                     :view view
                     :colors (layout/track-colors tracks)
                     :selection selection
                     :selected-track-id selected-track-id
                     :insert-track-id insert-track-id
                     :muted-track-ids (model/effective-muted-track-ids tracks soloed)
                     :cursor-beat cursor-beat
                     :ruler-opts ruler-opts
                     :snap snap
                     :audition audition
                     :range sel-range
                     :time-selection (:time-selection timeline-ui)
                     :automation-edit automation-edit
                     :auto-selection (:auto-selection timeline-ui)
                     :draw-mode? (boolean (:draw-mode? timeline-ui))
                     :automation-mode? (boolean (:automation-mode? timeline-ui))
                     :shown-lanes (:shown-lanes timeline-ui)
                     :folded-lanes (:folded-lanes timeline-ui)
                     :track-heights (:track-heights timeline-ui)
                     :audience-ids (fx/sub-ctx context timeline-subs/recorded-audience-clips show-id)}
             :render! render-lanes!
             :on-press input/on-press
             :on-drag input/on-drag
             :on-release input/on-release
             :on-hover input/on-hover
             :on-context-menu input/on-context-menu
             :claimed-keys #{:space :escape :delete :back_space :left :right :enter :b :a :digit0 :numpad0
                             :digit1 :digit2 :digit3 :digit4 :digit5
                             :s :u :c :d :e :f :g :h :i :j :l :r :t :v :w :x :z
                             :home :equals :plus :add :minus :subtract}
             :on-key (make-on-key viewport)
             :on-drag-over on-drop-over
             :on-drag-exited on-drop-exit
             :on-drag-dropped on-drop}}
           {:fx/type rec-view/recording-overlay :show-id show-id :view view :rows rows}
           {:fx/type overlay-canvas
            :show-id show-id :view view :cursor-beat cursor-beat
            :follow? follow? :swap-state swap-state}]}}
        {:fx/type :scroll-bar
         :id "timeline-vscroll"
         :style-class ["scroll-bar" "tl-scroll-bar"]
         :orientation :vertical
         :min 0.0
         :max (max 0.0 (- content-height lanes-h))
         :visible-amount (max 1.0 lanes-h)
         :unit-increment 36.0
         :block-increment (max 1.0 lanes-h)
         :value (:scroll-y view)
         :on-value-changed (fn [v]
                             (when (> (Math/abs (- (double v) (double (:scroll-y view)))) 1e-6)
                               (viewport/scroll-view! viewport assoc :scroll-y (double v))))}]}
      :bottom
      {:fx/type :h-box
       :children [{:fx/type :region :min-width (:header-w m) :pref-width (:header-w m)}
                  {:fx/type :scroll-bar
                   :id "timeline-hscroll"
                   :style-class ["scroll-bar" "tl-scroll-bar"]
                   :h-box/hgrow :always
                   :max-width Double/MAX_VALUE
                   :orientation :horizontal
                   :min 0.0
                   :max (max 0.0 (- content-beats visible))
                   :visible-amount (max 0.01 visible)
                   :unit-increment 1.0
                   :block-increment (max 1.0 visible)
                   :value (:scroll-beat view)
                   :on-value-changed (fn [v]
                                       (when (> (Math/abs (- (double v) (double (:scroll-beat view)))) 1e-6)
                                         (viewport/scroll-view! viewport assoc :scroll-beat (double v))))}]}}
     }
      drawer-open?
      (assoc :left {:fx/type browser/browser
                    :show-id show-id
                    :category browser-cat
                    :search browser-search
                    :search-focus-n search-focus-n
                    :width (or (:browser-w state) browser-width)
                    :selected browser-selected
                    :resize-drag (:browser-resize state)
                    :swap-state swap-state
                    :cursor-label (toolbar/bar-beat-sub cursor-beat)
                    :insert-track-id insert-track-id
                    :insert-track-name (:name (model/find-track tracks insert-track-id))
                    :target target})
      inspector-open?
      (assoc :bottom {:fx/type detail-panel
                      :show-id show-id :target target
                      :height (or (:detail-h state) (:detail-height timeline-prefs))
                      :lanes-height (:height view)
                      :swap-state swap-state
                      :inspector-props {:show-id show-id :cue cue :tracks tracks
                                        :explain explain :global-bpm global-bpm}}))))

(defn timeline-editor
  "The timeline editor of :show-id; its local state (viewport, follow, renaming) resets
   when :show-id changes. The body gets its own context."
  [{:keys [show-id] :as props}]
  {:fx/type fx/ext-state
   :initial-state {:show-id show-id :view initial-view :follow? true :renaming-id nil}
   :reset (fn [old new]
            (update new :view merge (select-keys (:view old) [:width :height])))
   :desc (assoc (dissoc props :fx/context) :fx/type editor-body)})
