(ns laser-show.views.components.preview
  "The preview panel: a grid of square cells drawing the show clock's newest tick
   (clock-view), each for one target: a group's cell what is sent to it, a laser's
   (:auto.laser/<id>) what it draws before calibration, none everything. Also the rig
   cards' thumbnails (output-thumbnail). Points are [x y r g b], x y in -1..1, r g b in
   0..1."
  (:require [cljfx.api :as fx]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.common.timing :as timing]
            [laser-show.css.core :as css]
            [laser-show.routing.rig :as rig]
            [laser-show.subs :as subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.common.util :as u]
            [laser-show.profiling.latency :as latency]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.zone-chips :as zone-chips]
            [laser-show.views.components.measured :as measured]
            [laser-show.views.components.text :as text])
  (:import [javafx.geometry VPos]
           [javafx.scene Node]
           [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.control Labeled]
           [javafx.scene.layout Pane]
           [javafx.scene.paint Color]
           [javafx.scene.text Font Text TextAlignment]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private grid-color (Color/rgb 40 40 40))

(def ^:private message-color (Color/rgb 80 80 80))

(def ^:private ^:const message-px 14.0)

(def ^:private ^:const smallest-message-px 9.0)

(defn- message-font
  ^Font [^String text ^double width]
  (let [font (Font. "System" message-px)
        wide (.getWidth (.getLayoutBounds (doto (Text. text) (.setFont font))))]
    (if (<= wide width)
      font
      (Font. "System" (max smallest-message-px (Math/floor (/ (* message-px width) wide)))))))

(defn- draw-background
  [^GraphicsContext gc ^double width ^double height]
  (.setFill gc Color/BLACK)
  (.fillRect gc 0 0 width height)
  (.setStroke gc grid-color)
  (.setLineWidth gc 0.5)
  (.strokeLine gc 0 (/ height 2) width (/ height 2))
  (.strokeLine gc (/ width 2) 0 (/ width 2) height))

(defn- draw-lines!
  [^GraphicsContext gc points ^double w ^double h]
  (.setLineWidth gc 2.0)
  (let [n (frame/n points)
        a (frame/array points)]
    (loop [i 0
           before? false
           x0 0.0 y0 0.0
           r0 0.0 g0 0.0 b0 0.0
           sr -1.0 sg -1.0 sb -1.0]
      (when (< i n)
        (let [at (* 5 i)
              x (aget a at) y (aget a (+ at 1))
              r (aget a (+ at 2)) g (aget a (+ at 3)) b (aget a (+ at 4))
              drawn? (frame/drawn? x y r g b)
              cx (* (+ x 1.0) 0.5 w)
              cy (* (- 1.0 y) 0.5 h)]
          (if (and drawn? before?)
            (if (and (== r0 sr) (== g0 sg) (== b0 sb))
              (do (.strokeLine gc x0 y0 cx cy)
                  (recur (inc i) drawn? cx cy r g b sr sg sb))
              (do (.setStroke gc (Color/color (Math/clamp r0 0.0 1.0) (Math/clamp g0 0.0 1.0) (Math/clamp b0 0.0 1.0)))
                  (.strokeLine gc x0 y0 cx cy)
                  (recur (inc i) drawn? cx cy r g b r0 g0 b0)))
            (recur (inc i) drawn? cx cy r g b sr sg sb)))))))

(defn- draw-dots!
  [^GraphicsContext gc points ^double w ^double h]
  (let [n (frame/n points)
        a (frame/array points)]
    (loop [i 0
           fr -1.0 fg -1.0 fb -1.0]
      (when (< i n)
        (let [at (* 5 i)
              x (aget a at) y (aget a (+ at 1))
              r (aget a (+ at 2)) g (aget a (+ at 3)) b (aget a (+ at 4))]
          (if (frame/drawn? x y r g b)
            (let [same? (and (== r fr) (== g fg) (== b fb))]
              (when-not same?
                (.setFill gc (Color/color (Math/clamp r 0.0 1.0) (Math/clamp g 0.0 1.0) (Math/clamp b 0.0 1.0))))
              (.fillOval gc (- (* (+ x 1.0) 0.5 w) 2.0) (- (* (- 1.0 y) 0.5 h) 2.0) 4.0 4.0)
              (if same?
                (recur (inc i) fr fg fb)
                (recur (inc i) r g b)))
            (recur (inc i) fr fg fb)))))))

(defn- draw-message
  [^GraphicsContext gc ^double width ^double height ^String text]
  (let [room (max 1.0 (- width 8.0))]
    (.setFill gc message-color)
    (.setFont gc (message-font text room))
    (.setTextAlign gc TextAlignment/CENTER)
    (.setTextBaseline gc VPos/CENTER)
    (.fillText gc text (/ width 2.0) (/ height 2.0) room)))

(defn- draw-preview
  [^Canvas canvas points message]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        height (.getHeight canvas)]
    (draw-background gc width height)
    (if message
      (draw-message gc width height message)
      (do (draw-lines! gc points width height)
          (draw-dots! gc points width height)))))

(defn cell-points
  "The points a cell with config {:target ref} shows of a tick's preview: everything
   with no target, a laser's ref what it draws before its calibration, any other ref
   what is sent to it ([] for none)."
  [preview cell]
  (let [target (:target cell)]
    (cond
      (nil? target) (:points preview)
      (rig/laser-of target) (or (some-> (get-in preview [:projector-frames (rig/laser-of target)]) deref :frame) [])
      :else (get-in preview [:ref-frames target] []))))

(def ^:private ^:const level-seen
  0.005)

(defn- some-lit?
  [points]
  (let [n (frame/n points)
        a (frame/array points)]
    (loop [i 0]
      (if (< i n)
        (let [at (* 5 i)]
          (if (or (>= (aget a (+ at 2)) level-seen) (>= (aget a (+ at 3)) level-seen) (>= (aget a (+ at 4)) level-seen))
            true
            (recur (inc i))))
        false))))

(defn master-dark?
  "Are points all black while the Master Intensity curve of a show in cues, a tick's
   :cues, plays below 0.005, which rounds to 0 %?"
  [cues points]
  (boolean (and (some (fn [cue]
                        (when-some [level (get-in cue [:automation :slider-1])]
                          (< (double level) level-seen)))
                      cues)
                (not (some-lit? points)))))

(def ^:const MASTER_DARK_MS
  "How long a pane is black under a Master at 0 before it says so: a strobe drawn on
   the Master never does."
  500)

(defn empty-message
  "What a pane says instead of a picture: \"Show clock stalled\", \"Nothing playing\"
   while no cue plays, \"Nothing here\" while what plays isn't :drawn?, \"Nothing aimed at …\"
   without :points?, \"Master is at 0 %\" once master-dark? for :dark-ms; nil: draw its points."
  [{:keys [stale? playing? drawn? target-name points? dark-ms]}]
  (cond
    stale? "Show clock stalled"
    (not playing?) "Nothing playing"
    (not drawn?) "Nothing here"
    (not points?) (str "Nothing aimed at " target-name)
    (>= (long dark-ms) MASTER_DARK_MS) "Master is at 0 %"
    :else nil))

(defn- dark-ms!
  ^long [^Canvas canvas dark?]
  (let [props (.getProperties canvas)
        now (timing/nanotime)]
    (if dark?
      (do (.putIfAbsent props ::dark-since now)
          (quot (- now (long (.get props ::dark-since))) 1000000))
      (do (.remove props ::dark-since)
          0))))

(defn stale?
  "Whether snapshot, the show clock's newest tick, is too old to draw; nil isn't."
  [snapshot]
  (boolean (and snapshot (nil? (clock-view/fresh-tick snapshot)))))

(defn draw-pane!
  "Draws on canvas what a pane, :target called :target-name, shows of a picture: a tick's
   :preview (frame-service/preview-data) and the :cues it is of, its :message instead, or with
   :stale? that there is none. Draws nothing when that is what canvas shows."
  [^Canvas canvas {:keys [stale? preview cues] said :message} {:keys [target target-name width height]}]
  (let [points (when-not said (cell-points preview {:target target}))
        points? (frame/any-points? points)
        dark-ms (dark-ms! canvas (and points? (master-dark? cues points)))
        message (or said
                    (empty-message {:stale? stale? :playing? (seq cues) :drawn? (frame/any-points? (:points preview))
                                    :target-name target-name :points? points? :dark-ms dark-ms}))
        drawn [(when-not message points) message width height]
        props (.getProperties canvas)]
    (when (not= drawn (.get props ::drawn))
      (.put props ::drawn drawn)
      (draw-preview canvas points message)
      (clock-view/set-accessible-text! canvas (or message "Laser preview")))))

(defn- redraw-cell!
  [canvas snapshot pane]
  (let [stale? (stale? snapshot)]
    (draw-pane! canvas
                {:stale? stale? :preview (when-not stale? (some-> snapshot :preview deref)) :cues (:cues snapshot)}
                pane)))

(def ^:private limit-color
  (Color/rgb 70 70 70))

(defn- stroke-area!
  [^GraphicsContext gc w h [x0 y0 x1 y1]]
  (let [w (double w)
        h (double h)]
    (.strokeRect gc (* (+ (double x0) 1.0) 0.5 w) (* (- 1.0 (double y1)) 0.5 h)
                 (* (- (double x1) (double x0)) 0.5 w) (* (- (double y1) (double y0)) 0.5 h))))

(defn draw-thumbnail!
  "Draw points' lit lines on black, over the safety outline limit and the blocked
   areas ([x0 y0 x1 y1] each; nil for none)."
  [^Canvas canvas points limit blocked]
  (let [gc (.getGraphicsContext2D canvas)
        w (.getWidth canvas)
        h (.getHeight canvas)]
    (.setFill gc Color/BLACK)
    (.fillRect gc 0 0 w h)
    (when limit
      (.setStroke gc limit-color)
      (.setLineWidth gc 1.0)
      (stroke-area! gc w h limit)
      (doseq [area blocked]
        (stroke-area! gc w h area)))
    (when (frame/any-points? points)
      (draw-lines! gc points w h))))

(def ^:const RETURN_FRESH_MS
  "How long a driver call's normal return keeps a thumbnail fresh: from this
   age on it is Stale."
  250)

(def ^:private thumbnail-looks
  {:frame {:caption "Driver frame" :text "Last successful driver call: frame"}
   :empty {:caption "Empty frame" :text "Last successful driver call: empty frame"}
   :empty-retry {:caption "Empty (retry)" :text "Last successful driver call: empty recovery frame"}
   :unknown {:caption "Unknown" :text "Output unknown: no current driver result"}
   :stale {:caption "Stale" :text "No recent successful driver return"}
   :off {:caption "Not streaming" :text "Not streaming"}})

(def ^:private thumbnail-tooltip
  "Frame passed to the last driver call that returned normally. Device delivery is not reported.")

(defn thumbnail-presentation
  "{:kind :caption :text :points :owner} of a thumbnail observation at now-ns: :kind
   :frame (fresh, nonempty), :empty or :empty-retry, :stale (≥ RETURN_FRESH_MS old),
   :unknown or :off; :points only for :frame. Pure."
  [observation now-ns]
  (let [{:keys [knowledge last-ok run-token session-token]} (when (map? observation) observation)
        {:keys [frame at-ns source]} last-ok
        age (when (and (int? at-ns) (int? now-ns)) (- (long now-ns) (long at-ns)))
        kind (cond
               (= :off observation) :off
               (or (not= :returned knowledge) (nil? age) (neg? (long age))) :unknown
               (>= (long age) (* RETURN_FRESH_MS 1000000)) :stale
               (frame/any-points? frame) :frame
               (= :recovery source) :empty-retry
               :else :empty)]
    (assoc (thumbnail-looks kind)
           :kind kind
           :points (when (= :frame kind) frame)
           :owner (when (map? observation) [run-token session-token]))))

(defn- thumbnail-parts
  [^Pane row]
  (let [children (.getChildren row)
        info (.getChildren ^Pane (.get children 1))]
    [(.get children 0) (.get info 0) (.get info 1)]))

(defn- redraw-thumbnail!
  [^Pane row _snapshot {:keys [projector-id limit blocked]}]
  (let [observation (output-runtime/thumbnail-observation projector-id)
        {:keys [kind caption text points owner]} (thumbnail-presentation observation (timing/nanotime))
        [^Canvas canvas ^Labeled label ^Node slot] (thumbnail-parts row)
        props (.getProperties canvas)
        k [projector-id owner kind limit blocked (.getWidth canvas) (.getHeight canvas)]
        {drawn-key :key drawn-points :points} (.get props ::drawn)]
    (when-not (and (= k drawn-key) (identical? points drawn-points))
      (.put props ::drawn {:key k :points points})
      (draw-thumbnail! canvas points limit blocked))
    (clock-view/set-accessible-text! canvas text)
    (clock-view/set-text! label caption)
    (let [meter? (not= :off kind)]
      (when (not= meter? (.isVisible slot))
        (.setVisible slot meter?)
        (.setManaged slot meter?)))))

(defn output-thumbnail
  "A rig card's thumbnail: the frame its driver was last passed in a call that returned
   normally (after calibration and safety, C-10) in its safety outline and blocked
   areas, a caption and meter, sampled at most 10 times a second."
  [{:keys [projector-id limit blocked size meter]}]
  (let [id (name projector-id)]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-thumbnail!
     :every-ms 100
     :sample-every-interval? true
     :desc {:fx/type :h-box
            :id (str "rig-card-output-" id)
            :spacing 6
            :alignment :top-left
            :user-data {:projector-id projector-id :limit limit :blocked blocked}
            :children [{:fx/type :canvas
                        :id (str "rig-card-thumbnail-" id)
                        :width size
                        :height size}
                       {:fx/type :v-box
                        :spacing 3
                        :children [{:fx/type :label
                                    :id (str "rig-card-return-" id)
                                    :style-class ["text-small" "hint"]
                                    :tooltip {:fx/type :tooltip :text thumbnail-tooltip}}
                                   {:fx/type :v-box
                                    :id (str "rig-card-meter-" id)
                                    :children (if meter [meter] [])}]}]}}))

(defn- zone-id-text
  [zone-id]
  (if zone-id (text/ref-text zone-id) "master"))

(defn- zone-selector-popup-item
  [{:keys [cell-index zone-id zone-name zone-color selected? locked?]}]
  {:fx/type :h-box
   :id (str "preview-zone-option-" cell-index "-" (zone-id-text zone-id))
   :spacing 6
   :alignment :center-left
   :style-class (cond-> ["row" "plain"] selected? (conj "selected"))
   :on-mouse-clicked {:event/type :preview/set-cell-zone
                      :cell-index cell-index
                      :target zone-id}
   :children (filterv some?
                      [{:fx/type :circle
                        :radius 5
                        :fill zone-color}
                       {:fx/type :label
                        :text zone-name
                        :style-class ["label" "label-small"]}
                       (when locked?
                         (zone-chips/lock-graphic {:kind :auto}))
                       (when selected?
                         {:fx/type :label
                          :text "✓"
                          :style-class ["label" "text-info"]})])})

(defn- popup-header [text]
  {:fx/type :label
   :text text
   :style-class ["label" "section-title"]
   :padding {:top 4 :right 8 :bottom 2 :left 8}})

(defn- zone-selector-popup
  [{:keys [fx/context cell-index]}]
  (let [groups (fx/sub-ctx context routing-subs/target-groups-by-id)
        ctx (target-control/menu-context context)
        cell-config (fx/sub-ctx context subs/preview-cell-config cell-index)
        current (:target cell-config)
        rows (target-control/menu-model (assoc ctx :scope :preview :own current))
        item (fn [target text color locked?]
               {:fx/type zone-selector-popup-item
                :cell-index cell-index
                :zone-id target
                :zone-name text
                :zone-color color
                :selected? (= target current)
                :locked? locked?})]
    {:fx/type :v-box
     :style-class ["popup-panel"]
     :translate-y 22
     :on-mouse-exited {:event/type :preview/close-zone-selector}
     :children (into []
                     (keep (fn [{:keys [kind text target]}]
                             (case kind
                               :master (item nil text (css/text-muted) false)
                               :header (popup-header text)
                               (:ref :group) (let [g (get groups target)]
                                               (item target (or (:name g) text) (or (:color g) (css/text-muted)) (zone-chips/locked? g)))
                               nil)))
                     rows)}))

(defn pane-label
  "The name :text of what a pane shows, on :color. One with :on-mouse-clicked is marked as a menu."
  [{:keys [id text color on-mouse-clicked]}]
  (let [name-of [{:fx/type :circle
                  :radius 4
                  :fill color}
                 {:fx/type :label
                  :text text
                  :style-class ["label" "label-small"]}]
        label {:fx/type :h-box
               :alignment :center-left
               :spacing 4
               :padding {:left 4 :right 4 :top 2 :bottom 2}
               :style (str "-fx-background-color: " color "40;")
               :children name-of}]
    (if on-mouse-clicked
      (assoc label
             :id id
             :style (str (:style label) " -fx-cursor: hand;")
             :on-mouse-clicked on-mouse-clicked
             :children (conj name-of {:fx/type :label
                                      :text "▼"
                                      :style-class ["label" "hint"]}))
      label)))

(def ^:private zone-label-height 20)

(def ^:private cell-spacing 2)

(def ^:private grid-padding 8)

(def ^:private cell-border 2)

(defn canvas-side
  "The px side of each square preview canvas for a cols × rows layout in width × height,
   label-height above each; as if 400×400 before layout."
  [cols rows width height label-height]
  (let [cols (long cols)
        rows (long rows)
        inner-w (if width (- (double width) (* 2 (long grid-padding))) 400.0)
        inner-h (if height (- (double height) (* 2 (long grid-padding))) 400.0)
        cell-w (/ (- inner-w (* (long cell-spacing) (dec cols))) cols)
        cell-h (/ (- inner-h (* (long cell-spacing) (dec rows))) rows)]
    (max 0 (long (Math/floor (min (- cell-w (* 2 (long cell-border)))
                                  (- cell-h (long label-height) (* 2 (long cell-border)))))))))

(defn pane-layout
  "How the preview's panes lie in width x height px: its :cols and :rows, the :side of each
   square canvas and the :label-height over it, 0 for no names."
  [context width height]
  (let [[cols rows] (fx/sub-ctx context subs/preview-grid-layout)
        label-height (if (fx/sub-ctx context subs/preview-show-labels?) zone-label-height 0)]
    {:cols cols :rows rows :label-height label-height
     :side (canvas-side cols rows width height label-height)}))

(defn pane
  "What pane i of the preview shows: its :target, nil for everything, the :target-name and :color."
  [context i]
  (let [{:keys [target]} (fx/sub-ctx context subs/preview-cell-config i)
        zone-group (u/seek #(= (:id %) target) (fx/sub-ctx context routing-subs/target-groups))]
    {:target target
     :target-name (cond
                    (:name zone-group) (:name zone-group)
                    target (name target)
                    :else "Master")
     :color (or (:color zone-group) (css/text-muted))}))

(defn framed-pane
  "canvas in a pane's border of color, under label when the layout has names."
  [{:keys [label-height]} color label canvas]
  {:fx/type :v-box
   :style (str "-fx-border-color: " color "; -fx-border-width: 2; -fx-background-color: #121212;")
   :children (if (pos? (long label-height)) [label canvas] [canvas])})

(defn pane-grid
  "The panes of a pane-layout in rows, (describe i) each."
  [{:keys [cols rows]} describe]
  {:fx/type :v-box
   :min-width 0
   :min-height 0
   :padding grid-padding
   :spacing cell-spacing
   :alignment :top-center
   :children (vec
              (for [row (range rows)]
                {:fx/type :h-box
                 :spacing cell-spacing
                 :alignment :center
                 :children (mapv #(describe (+ (long %) (* (long row) (long cols)))) (range cols))}))})

(defn- preview-cell
  [{:keys [fx/context cell-index layout]}]
  (let [{:keys [side]} layout
        {:keys [target-name color] :as shown} (pane context cell-index)
        popup-open? (= cell-index (fx/sub-ctx context subs/preview-zone-selector-open))]
    (framed-pane layout color
                 {:fx/type :stack-pane
                  :alignment :top-left
                  :children (cond-> [{:fx/type pane-label
                                      :id (str "preview-zone-label-" cell-index)
                                      :text target-name
                                      :color color
                                      :on-mouse-clicked {:event/type :preview/open-zone-selector
                                                         :cell-index cell-index}}]
                              popup-open? (conj {:fx/type zone-selector-popup :cell-index cell-index}))}
                 {:fx/type clock-view/ext-clock-redraw
                  :redraw! #'redraw-cell!
                  :desc {:fx/type :canvas
                         :id (str "preview-canvas-" cell-index)
                         :width side
                         :height side
                         :user-data (assoc (select-keys shown [:target :target-name]) :width side :height side)}})))

(defn- preview-grid
  [{:keys [fx/context width height]}]
  (let [layout (pane-layout context width height)]
    (pane-grid layout (fn [i] {:fx/type preview-cell :fx/key i :cell-index i :layout layout}))))

(defn frame-stats-label
  "Header text for the preview's frame time: the slowest output driver's
   total a frame (\"3.6 ms/frame · FB3\"), else the render's while nothing
   sends; blank without stats."
  [{:keys [render outputs]}]
  (if-let [{:keys [label total]} (when (seq outputs) (apply max-key (comp :avg-us :total) outputs))]
    (str (latency/ms-text (:avg-us total)) " ms/frame · " label)
    (if render
      (str (latency/ms-text (:avg-us render)) " ms/frame")
      "")))

(defn- redraw-frame-stats-label!
  [^Labeled label snapshot _]
  (clock-view/set-text! label (frame-stats-label (:frame-stats snapshot))))

(defn preview-grid-header
  "Header for the preview grid panel with layout selector and the frame
   time, drawn from the show clock's newest tick (its :frame-stats) at most
   every show-time/frame-stats-interval-ms."
  [{:keys [fx/context]}]
  (let [[cols rows] (fx/sub-ctx context subs/preview-grid-layout)]
    {:fx/type :h-box
     :alignment :center-left
     :spacing 8
     :padding {:left 8 :right 8 :top 4 :bottom 4}
     :children [{:fx/type :label
                 :text "Preview Grid"
                 :style-class ["label" "label-bold"]}
                {:fx/type :region :h-box/hgrow :always}
                (text/combo {:fx/type :combo-box
                             :id "preview-layout-selector"
                             :value (str cols "x" rows)
                             :items ["1x1" "2x1" "1x2" "2x2" "3x2"]
                             :on-value-changed {:event/type :preview/set-grid-layout}
                             :pref-width 80}
                            identity)
                {:fx/type clock-view/ext-clock-redraw
                 :redraw! #'redraw-frame-stats-label!
                 :every-ms show-time/frame-stats-interval-ms
                 :desc {:fx/type :label
                        :id "preview-frame-stats"
                        :text ""
                        :style-class ["label" "hint"]}}]}))

(defn preview-grid-panel
  "Complete preview panel with grid header and cells, which fill the space
   under the header."
  [{:keys [fx/context]}]
  {:fx/type :v-box
   :id "preview-panel"
   :style-class ["container-primary"]
   :children [{:fx/type preview-grid-header}
              {:fx/type measured/measured
               :v-box/vgrow :always
               :desc {:fx/type preview-grid}}]})
