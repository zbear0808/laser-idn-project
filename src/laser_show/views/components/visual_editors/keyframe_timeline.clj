(ns laser-show.views.components.visual-editors.keyframe-timeline
  "The keyframe lane: an automation lane over one period, drawing one parameter's curve
   as it plays, the others faint, or a colour as the gradient it plays. A keyframe is a
   point, or a swatch of its colour, and a stem since it holds every parameter: across
   moves it in time, up and down sets the shown value. Several can be selected, for their
   shape or to delete them."
  (:require
   [laser-show.animation.interpolation :as interpolation]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.param-curves :as curves]
   [laser-show.css.canvas :as cc]
   [laser-show.timeline.keyframe-curves :as keyframe-curves]
   [laser-show.timeline.layout :as layout]
   [laser-show.timeline.model :as model]
   [laser-show.timeline.takes :as takes]
   [laser-show.views.components.clock-view :as clock-view]
   [laser-show.views.components.measured :as measured]
   [laser-show.views.components.visual-editors.canvas-interaction :as ci]
   [laser-show.views.components.visual-editors.timeline.draw :as draw]
   [laser-show.views.components.visual-editors.timeline.gesture :as lane-gesture])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input KeyCode MouseButton]))

(def lane-height
  "The canvas's height, px: the timeline's ruler and a lane under it."
  108.0)

(def ^:private margin-px 10.0)

(def ^:private stem-px 6.0)

(def ^:private line-px 5)

(def ^:private bend-px 8.0)

(defn position-text
  "A keyframe's :position, 0 to 1, as a percent, \"25%\": any number, as a saved
   show's 0 and 1 read as longs."
  [position]
  (format "%.0f%%" (* 100.0 (double position))))

(defn varies?
  "Do keyframes hold different values for parameter k, or for one of a colour's
   channels: does it move?"
  [keyframes k]
  (let [ks (if (= :color k) interpolation/colour-keys [k])]
    (< 1 (count (into #{} (map #(select-keys (:params %) ks)) keyframes)))))

(defn- period-of
  ^double [config]
  (if (kf/spatial-driver? (:driver config)) 1.0 (double (kf/setting config :period))))

(defn- snap-beats
  ^double [config]
  (if (kf/spatial-driver? (:driver config))
    0.05
    (loop [s 0.25]
      (if (> s (/ (period-of config) 4.0)) (recur (/ s 2.0)) s))))

(defn- lane-view
  [config width]
  (let [zoom (/ (max 1.0 (- (double width) (* 2.0 margin-px))) (period-of config))
        view {:zoom zoom :scroll-beat (- (/ margin-px zoom)) :scroll-y 0.0 :width width}]
    (assoc view :snap {:enabled? true :value (layout/grid-step view (snap-beats config))})))

(defn- points-in-beats
  [config k spec]
  (let [period (period-of config)]
    (mapv #(update % 0 (fn [p] (* period (double p)))) (keyframe-curves/shown-curve config k spec))))

(defn lane
  "What the lane of config, a keyframe animation, shows of parameter param-key at width: its
   layout view and row (beats of the period, 0 to 1 for a spatial driver), :points the curve
   (none without a spec), :others the other moving ones', or :colours, a colour's :channels."
  [config specs param-key width]
  (let [shown (get specs param-key)
        colours (:channels shown)
        spec (when-not colours shown)
        keyframes (:keyframes config)
        row {:kind :envelope :y 0.0 :h (- lane-height (double (:ruler-h layout/metrics)))
             :origin 0.0 :lit [0.0 (period-of config)]}]
    {:config config
     :view (lane-view config width)
     :row row
     :spec spec
     :colours colours
     :param-key param-key
     :points (when spec (points-in-beats config param-key spec))
     :others (into [] (comp (filter (fn [[k spec]] (and (not= k param-key) (not (:channels spec)) (varies? keyframes k))))
                            (map (fn [[k spec]] {:spec spec :points (points-in-beats config k spec)})))
                   specs)}))

(defn lane-value
  "Keyframe kf's height on the lane, 0 to 1: its value of the shown
   parameter, half way up when the lane shows none."
  ^double [{:keys [spec param-key]} kf]
  (if spec
    (curves/unscaled (keyframe-curves/shown-value kf param-key spec) spec)
    0.5))

(defn point-xy
  "Where keyframe kf's point is on the canvas, [x y]."
  [{:keys [view row config] :as lane} kf]
  [(layout/beat->x view (* (period-of config) (double (:position kf))))
   (layout/value-y view row (lane-value lane kf))])

(defn- position-at
  ^double [{:keys [view config]} x]
  (Math/clamp (/ (double (layout/x->beat view x)) (period-of config)) 0.0 1.0))

(defn- line-distance
  [{:keys [view row points]} x y]
  (when (seq points)
    (let [y (double y)
          y-at (fn [dx] (layout/value-y view row (curves/value-at points (double (layout/x->beat view (+ (double x) (double dx)))))))]
      (reduce (fn [best dx]
                (let [a (y-at dx)
                      b (y-at (inc (long dx)))
                      off (max 0.0 (- (min a b) y) (- y (max a b)))]
                  (min (double best) (Math/hypot (double dx) off))))
              Double/POSITIVE_INFINITY
              (range (- (long line-px)) (long line-px))))))

(defn hit
  "What is at canvas x, y: {:idx :on} of a keyframe, :on its :point or its :stem, or
   {:on :line} on the curve, or {:on :lane}; nil on the ruler."
  [{:keys [config] :as lane} x y]
  (let [xys (mapv #(point-xy lane %) (:keyframes config))
        nearest (fn [threshold dist] (ci/nearest-within threshold dist (range (count xys))))
        point (nearest (inc (double (:point-px layout/metrics)))
                       (fn [i] (let [[px py] (nth xys i)] (Math/hypot (- (double x) (double px)) (- (double y) (double py))))))
        stem (when-not point (nearest stem-px (fn [i] (Math/abs (- (double x) (double (first (nth xys i))))))))]
    (cond
      (< (double y) (double (:ruler-h layout/metrics))) nil
      point {:idx point :on :point}
      stem {:idx stem :on :stem}
      (<= (double (or (line-distance lane x y) Double/POSITIVE_INFINITY)) (double line-px)) {:on :line}
      :else {:on :lane})))

(defn- colour-text
  [rgb]
  (apply format "#%02X%02X%02X" (map #(Math/round (* 255.0 (double %))) rgb)))

(defn- readout
  [{:keys [spec colours] :as lane} kf]
  (str (when colours (str (colour-text (kf/shown-colour (:params kf) colours)) " · "))
       (when spec (str (draw/readout-text spec (lane-value lane kf)) " · "))
       (position-text (:position kf))))

(defn- line-readout
  [{:keys [spec points view] :as lane} x]
  (str (draw/readout-text spec (curves/value-at points (double (layout/x->beat view x)))) " · " (position-text (position-at lane x))))

(defn- free-position
  [{:keys [view config] :as lane} x shortcut?]
  (let [period (period-of config)
        raw (position-at lane x)
        snapped (if shortcut? raw (Math/clamp (/ (model/snap (* raw period) (:snap view)) period) 0.0 1.0))]
    (if (some #(== snapped (double (:position %))) (:keyframes config)) raw snapped)))

(defn- drag-of
  [{:keys [view row config] :as lane} keyframes idx on x y]
  (let [period (period-of config)
        kf (nth keyframes idx)
        inset (double (:clip-inset-y layout/metrics))]
    {:origin {:x x :y y}
     :zoom (:zoom view)
     :axis (- (double (:h row)) (* 2.0 inset))
     :others (into [] (comp (keep-indexed (fn [i k] (when (not= i idx) (* period (double (:position k)))))) (distinct)) keyframes)
     :beat (* period (double (:position kf)))
     :value (lane-value lane kf)
     :stated (get-in kf [:params (:param-key lane)])
     :across? (= :stem on)}))

(defn- pressed
  [lane keyframes idx on x y]
  {:drag-start true
   :transaction-label "Move Keyframe"
   :drag-id idx
   :drag-updates {:held (nth keyframes idx) :bend nil :sweep nil :toggle nil :past-click? false
                  :lane-drag (drag-of lane keyframes idx on x y)}})

(defn- add
  [{:keys [config specs lane]} {:keys [on-add]} position values x y]
  (let [{:keys [keyframes idx]} (kf/added config specs position values)
        [k v] (first values)]
    (assoc (pressed (assoc lane :config (assoc config :keyframes keyframes)) keyframes idx :point x y)
           :transaction-label "Add Keyframe"
           :preview-value keyframes
           :dispatch (cond-> (assoc on-add :position position)
                       values (assoc :param-key k :value v)))))

(defn- shape-event
  [on-shape idx mode]
  (assoc on-shape :keyframe-idx idx :interpolation mode))

(defn on-press
  "A press at x, y on shown, {:config :specs :lane :selected-idx :marked}: selects a
   keyframe and starts its drag, or with Shift waits to add it to :marked, adds one on
   the line or on a double-click, sweeps over others, or with Alt bends the segment there."
  [{:keys [config lane selected-idx marked] :as shown} {:keys [on-select on-shape] :as events} x y button {:keys [alt? shift? shortcut? click-count]}]
  (let [keyframes (:keyframes config)
        {:keys [idx on] :as at} (hit lane x y)
        segment (when (and at alt?) (kf/segment-index config (position-at lane x)))
        double? (<= 2 (long (or click-count 1)))
        {:keys [spec param-key view row]} lane]
    (when (= button MouseButton/PRIMARY)
      (cond
        (nil? at) nil

        (and alt? (nil? segment)) nil

        (and alt? double?) {:dispatch (shape-event on-shape segment :linear)}

        alt? {:drag-start true
              :transaction-label "Bend Keyframes"
              :drag-id segment
              :drag-updates {:lane-drag nil :sweep nil :toggle nil :bend {:y y :from (:interpolation (nth keyframes segment) :linear)}}}

        (and idx shift?) (assoc-in (pressed lane keyframes idx on x y) [:drag-updates :toggle] idx)

        idx (assoc (pressed lane keyframes idx on x y) :dispatch (assoc on-select :keyframe-idx idx))

        (= :line on) (add shown events (free-position lane x shortcut?) nil x y)

        double? (add shown events (free-position lane x shortcut?)
                     (when spec {param-key (curves/scaled (layout/y-value view row y) spec)}) x y)

        :else {:drag-start true
               :transaction-label "Select Keyframes"
               :drag-id nil
               :drag-updates {:lane-drag nil :bend nil :toggle nil :sweep {:from x :to x}}
               :dispatch (when (next marked) (assoc on-select :keyframe-idx selected-idx))}))))

(defn- swept
  [{:keys [config lane]} {:keys [on-select-many]} x {:keys [sweep]}]
  (let [from (double (:from sweep))
        x (double x)
        inside (into #{} (comp (filter #(<= (min from x) (double (first (point-xy lane %))) (max from x))) (map :position)) (:keyframes config))]
    (cond-> {:drag-updates {:sweep (assoc sweep :to x)}}
      (seq inside) (assoc :dispatch (assoc on-select-many :positions inside)))))

(defn- bent
  [keyframes {:keys [on-shape]} y {:keys [drag-id bend]}]
  (let [up (- (double (:y bend)) (double y))
        mode (cond (>= up bend-px) :exp-decay (<= up (- bend-px)) :exp-grow :else (:from bend))]
    (when (not= mode (get-in keyframes [drag-id :interpolation]))
      {:dispatch (shape-event on-shape drag-id mode)
       :preview-value (assoc-in keyframes [drag-id :interpolation] mode)})))

(defn- dragged-to
  [{:keys [view config spec param-key]} {:keys [lane-drag held]} pointer]
  (let [period (period-of config)
        [db dv] (lane-gesture/lane-delta lane-drag pointer)
        across? (not (zero? (double db)))
        beat (if across?
               (lane-gesture/moved-beat lane-drag view (+ (double (:beat lane-drag)) (double db)) (:shortcut? pointer))
               (:beat lane-drag))
        v (when (and spec (not (:across? lane-drag)))
            (if (zero? (double dv))
              (:stated lane-drag)
              (curves/scaled (Math/clamp (+ (double (:value lane-drag)) (double dv)) 0.0 1.0) spec)))]
    {:position (Math/clamp (/ (double beat) period) 0.0 1.0)
     :values (when (and (some? v) (not= v (get-in held [:params param-key]))) {param-key v})}))

(defn- past-click?
  [{:keys [lane-drag past-click?]} x y]
  (or past-click?
      (let [{ox :x oy :y} (:origin lane-drag)]
        (>= (Math/hypot (- (double x) (double ox)) (- (double y) (double oy))) lane-gesture/drag-threshold-px))))

(defn on-drag
  "The drag at x, y of the press drag-info holds: the keyframe moved and its shown value
   set, one of them with Shift, off the grid with the shortcut key; or a segment bent; or
   the keyframes swept over selected."
  [{:keys [config lane] :as shown} {:keys [on-move] :as events} x y {:keys [drag-id held modifiers bend sweep lane-drag] :as drag-info}]
  (let [keyframes (:keyframes config)]
    (cond
      bend (bent keyframes events y drag-info)

      sweep (swept shown events x drag-info)

      (and lane-drag (past-click? drag-info x y) (< -1 (long drag-id) (count keyframes)))
      (let [{:keys [position values]} (dragged-to lane drag-info (assoc modifiers :x x :y y))
            {moved :keyframes idx :idx} (kf/moved (assoc keyframes drag-id held) drag-id position values)
            [k v] (first values)]
        {:dispatch (cond-> (assoc on-move :keyframe held :new-position position)
                     values (assoc :param-key k :value v))
         :held-after (nth moved idx)
         :preview-value moved
         :drag-updates {:past-click? true}
         :drag-id idx}))))

(defn on-release
  "The release of a Shift-click: its keyframe added to those selected, or taken out."
  [{:keys [on-select]} {:keys [toggle past-click?]}]
  (when (and toggle (not past-click?))
    {:dispatch (assoc on-select :keyframe-idx toggle :toggle? true)}))

(defn on-hover
  "The cursor, the keyframe under the pointer and the readout by it."
  [{:keys [config lane]} x y]
  (let [{:keys [idx on]} (hit lane x y)]
    {:hover-id idx
     :hover-draw (cond
                   idx (let [kf (nth (:keyframes config) idx)
                             [px py] (point-xy lane kf)]
                         {:x px :y py :text (readout lane kf)})
                   (= :line on) {:x x :y y :text (line-readout lane x)})
     :cursor (case on :point "hand" :stem "h-resize" :line "crosshair" "default")}))

(defn- next-line
  [{:keys [view config]} position direction]
  (let [period (period-of config)
        step (double (get-in view [:snap :value]))
        lines (/ (* period (double position)) step)
        line (if (pos? (long direction)) (inc (Math/floor (+ lines 1e-6))) (dec (Math/ceil (- lines 1e-6))))]
    (Math/clamp (/ (* line step) period) 0.0 1.0)))

(defn on-key
  "Delete and Backspace delete the selected keyframes, never the last one; Left and Right
   move the one edited a grid line; the shortcut key with A selects them all."
  [{:keys [config lane marked]} {:keys [on-delete on-move on-select-many]} selected-idx key-code {:keys [modifiers dragging?]}]
  (let [keyframes (:keyframes config)
        kf (get keyframes selected-idx)
        plain? (not (or (:shortcut? modifiers) (:alt? modifiers)))
        delete (fn [] {:dispatch (when (next keyframes)
                                   (cond-> (assoc on-delete :keyframe-idx selected-idx) (next marked) (assoc :marked? true)))
                       :consumed? true})
        moved (fn [direction]
                {:dispatch (assoc on-move :keyframe kf :new-position (next-line lane (:position kf) direction)) :consumed? true})]
    (cond
      (or (nil? kf) dragging?) nil

      (and (= key-code KeyCode/A) (:shortcut? modifiers) (not (:alt? modifiers)))
      {:dispatch (assoc on-select-many :positions (into #{} (map :position) keyframes)) :consumed? true}

      plain?
      (condp = key-code
        KeyCode/LEFT (moved -1)
        KeyCode/RIGHT (moved 1)
        KeyCode/DELETE (delete)
        KeyCode/BACK_SPACE (delete)
        nil))))

(defn on-context-menu
  "The lane's menu at x, y: delete the keyframe there, shape its segment (or the one
   under the pointer), both of every one selected when it is one of them; add one."
  [{:keys [config lane marked]} {:keys [on-select on-delete on-shape on-add]} shapes x y]
  (let [keyframes (:keyframes config)
        {:keys [idx] :as at} (hit lane x y)
        position (position-at lane x)
        segment (or idx (kf/segment-index config position))
        many? (boolean (and (next marked) (contains? marked segment)))
        modes (when segment (into #{} (map #(:interpolation (nth keyframes %) :linear)) (if many? marked [segment])))
        of-all (fn [event] (cond-> event many? (assoc :marked? true)))]
    (when at
      {:dispatch (when (and idx (not many?)) [(assoc on-select :keyframe-idx idx)])
       :menu-id :keyframe-lane-menu
       :menu (-> []
                 (into (when idx [{:id :keyframe-menu-delete :text (if many? (str "Delete " (count marked) " Keyframes") "Delete Keyframe")
                                   :disable? (nil? (next keyframes))
                                   :event (of-all (assoc on-delete :keyframe-idx idx))}
                                  :separator]))
                 (into (when segment
                         (conj (mapv (fn [[id label]]
                                       {:id (keyword (str "keyframe-menu-" (name id)))
                                        :text (str (when (= #{id} modes) "● ") label)
                                        :event (of-all (shape-event on-shape segment id))})
                                     shapes)
                               :separator)))
                 (conj {:id :keyframe-menu-add :text "Add Keyframe Here"
                        :event (assoc on-add :position (free-position lane x false))}))})))

(defn playhead-position
  "Where in its period, 0 to 1, config is at beats of its cue or clip; nil where that
   isn't known: a spatial driver, seconds, or a restart on a press."
  [config beats]
  (when (and beats (<= 0.0 (double beats))
             (not (kf/spatial-driver? (:driver config)))
             (= :beats (kf/setting config :time-unit))
             (contains? #{nil :own} (:restart-on config)))
    (kf/calculate-time-position config {:effective-beats beats :accumulated-beats beats :accumulated-ms 0.0})))

(defn effect-beats
  "The beats an effect's keyframes count at beats of show or cue cue: clip's own while
   it plays (nil outside it), else the cue's."
  [cue clip beats]
  (if-not clip
    beats
    (let [beat (model/window-beat beats cue)]
      (when (and (<= (takes/start-of clip) beat) (< beat (takes/end-of clip)))
        (- beat (takes/origin clip))))))

(defn- redraw-playhead!
  [^Canvas canvas snapshot {:keys [play-key cue clip config]} pulse-ns prev]
  (let [width (.getWidth canvas)
        beats (when (and play-key (clock-view/fresh-tick snapshot)) (clock-view/position-at prev snapshot play-key pulse-ns))
        position (when beats (playhead-position config (effect-beats cue clip beats)))
        drawn [position width config]
        props (.getProperties canvas)]
    (when (not= drawn (.get props ::drawn))
      (.put props ::drawn drawn)
      (let [gc (.getGraphicsContext2D canvas)]
        (.clearRect gc 0 0 width (.getHeight canvas))
        (when position
          (draw/draw-playhead! gc (lane-view config width) (* (double position) (period-of config)) width (.getHeight canvas)))))))

(defn- percent-ticks
  [view]
  (for [i (range 21)
        :let [quarter? (zero? (mod i 5))
              p (/ i 20.0)]]
    {:x (layout/beat->x view p) :kind (if quarter? :beat :sub)
     :label (when quarter? (position-text p)) :right? (= 20 i)}))

(defn- too-dense?
  [view]
  (< (* 16.0 (double (:zoom view))) 4.0))

(defn- ticks-of
  [{:keys [view config]}]
  (let [period (period-of config)
        inside? (fn [{:keys [beat]}] (<= -1e-6 (double beat) (+ period 1e-6)))
        labels (fn [ticks] (if (some #(and (:label %) (pos? (double (:beat %)))) ticks) ticks (mapv #(dissoc % :label) ticks)))]
    (cond
      (kf/spatial-driver? (:driver config)) {:ruler (percent-ticks view) :grid (percent-ticks view)}
      (too-dense? view) nil
      :else
      {:ruler (labels (filterv inside? (layout/ruler-ticks view (when (= :seconds (kf/setting config :time-unit))
                                                                  {:mode :time :bpm 60.0 :fps 30.0}))))
       :grid (filterv inside? (layout/grid-ticks view (:snap view) nil))})))

(defn- draw-stem!
  [^GraphicsContext gc {:keys [row]} [x _] selected? width-px]
  (let [top (double (:ruler-h layout/metrics))]
    (.setStroke gc (if selected? cc/tl-auto-point cc/tl-grid-bar))
    (.setLineWidth gc width-px)
    (.strokeLine gc (draw/crisp x) top (draw/crisp x) (+ top (double (:h row))))))

(defn- draw-swatches!
  [gc {:keys [colours]} keyframes xys selected-idx marked]
  (doseq [i (concat (remove #{selected-idx} (range (count xys))) (when (get xys selected-idx) [selected-idx]))
          :let [[x y] (nth xys i)
                selected? (= i selected-idx)]]
    (draw/draw-swatch! gc x y (kf/shown-colour (:params (nth keyframes i)) colours)
                       {:selected? selected? :large? (or selected? (contains? marked i))})))

(defn- draw-points!
  [gc lane keyframes xys selected-idx marked]
  (let [plain (remove #(or (= % selected-idx) (contains? marked %)) (range (count xys)))]
    (draw/draw-point-handles! gc (map xys plain) (:spec lane) (map #(lane-value lane (nth keyframes %)) plain))
    (doseq [i marked :let [xy (get xys i)] :when (and xy (not= i selected-idx))]
      (draw/draw-selected-point! gc xy))
    (when-let [selected (get xys selected-idx)] (draw/draw-selected-point! gc selected))))

(defn draw-keyframes!
  "Every keyframe's stem and point, or its colour's swatch, the selected one's brighter and
   larger, those marked with it larger, a hovered one's stem wider."
  [^GraphicsContext gc lane keyframes selected-idx marked hover-idx]
  (let [xys (mapv #(point-xy lane %) keyframes)
        selected (get xys selected-idx)]
    (doseq [[i xy] (map-indexed vector xys) :when (not= i selected-idx)]
      (draw-stem! gc lane xy false (if (= i hover-idx) 2.0 1.0)))
    (when selected (draw-stem! gc lane selected true 1.0))
    (if (:colours lane)
      (draw-swatches! gc lane keyframes xys selected-idx marked)
      (draw-points! gc lane keyframes xys selected-idx marked))))

(defn- render-lane!
  [^Canvas canvas {:keys [view row points others config colours] :as lane} selected-idx marked {:keys [dragging? drag-id lane-drag sweep hover-id hover-draw]}]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        height (.getHeight canvas)
        ruler-h (double (:ruler-h layout/metrics))
        keyframes (:keyframes config)
        moving (when (and dragging? lane-drag) (get keyframes drag-id))
        {:keys [ruler grid]} (ticks-of lane)]
    (draw/draw-lane-back! gc view row width)
    (draw/draw-grid! gc grid width height)
    (when (and colours (seq keyframes))
      (draw/draw-colours! gc view row config colours (layout/beat->x view 0.0) (* (period-of config) (double (:zoom view)))))
    (doseq [{:keys [spec points]} others :when (seq points)]
      (draw/draw-lane-curve! gc view (assoc row :faint? true :spec spec) points width))
    (when (seq points)
      (draw/draw-lane-curve! gc view (assoc row :spec (:spec lane)) points width))
    (draw/draw-lane-edges! gc view row width)
    (when-let [{:keys [from to]} (when dragging? sweep)]
      (draw/draw-selection-band! gc view row [(min (double from) (double to)) (max (double from) (double to))]))
    (draw-keyframes! gc lane keyframes (if moving drag-id selected-idx) (when-not moving marked) hover-id)
    (draw/draw-ruler! gc view ruler width
                      (when-not (kf/spatial-driver? (:driver config))
                        {:span (:lit row) :on? (= :loop (kf/setting config :loop-mode))}))
    (when-let [{:keys [x y text]} (if moving
                                    (let [[x y] (point-xy lane moving)] {:x x :y y :text (readout lane moving)})
                                    (when-not dragging? hover-draw))]
      (draw/draw-readout! gc x y text ruler-h width height))))

(defn- lane-canvas
  [{:keys [width config specs all-specs param-key selected-idx marked events shapes]}]
  (let [shown (fn [keyframes]
                (let [config (assoc config :keyframes keyframes)]
                  {:config config :specs all-specs :lane (lane config specs param-key width)
                   :selected-idx selected-idx :marked marked}))]
    (ci/interactive-canvas
     {:id "keyframe-lane"
      :managed false
      :width width
      :height lane-height
      :value (:keyframes config)
      :pump? true
      :draw-key [width param-key selected-idx marked (dissoc config :keyframes)]
      :cursor "default"
      :render! (fn [canvas keyframes drag-info] (render-lane! canvas (:lane (shown keyframes)) selected-idx marked drag-info))
      :on-press (fn [x y button keyframes drag-info] (on-press (shown keyframes) events x y button (:modifiers drag-info)))
      :on-drag (fn [x y keyframes drag-info] (on-drag (shown keyframes) events x y drag-info))
      :on-release (fn [_ drag-info] (on-release events drag-info))
      :on-hover (fn [x y keyframes _] (on-hover (shown keyframes) x y))
      :on-key (fn [key-code _shift? keyframes drag-info] (on-key (shown keyframes) events selected-idx key-code drag-info))
      :on-context-menu (fn [x y keyframes _] (on-context-menu (shown keyframes) events shapes x y))})))

(defn- lane-pane
  [{:keys [width playing] :as props}]
  (let [width (double (max 60.0 (double (or width 0.0))))]
    {:fx/type :pane
     :min-width 60
     :min-height lane-height
     :pref-height lane-height
     :max-height lane-height
     :children [(assoc (dissoc props :fx/context :height :playing) :fx/type lane-canvas :width width)
                {:fx/type clock-view/ext-clock-redraw
                 :redraw! #'redraw-playhead!
                 :every-pulse? true
                 :desc {:fx/type :canvas
                        :id "keyframe-playhead"
                        :managed false
                        :mouse-transparent true
                        :width width
                        :height lane-height
                        :user-data (assoc playing :config (:config props))}}]}))

(defn keyframe-lane
  "The lane of :config, keyframes :marked selected beside :selected-idx, for :param-key of :specs ({key spec} a curve can draw), as wide as
   its parent. :events hold the maps :on-select, :on-select-many, :on-add, :on-move, :on-delete, :on-shape
   fill in; :shapes [[mode name] …]; :playing {:play-key :cue :clip} is its playhead's."
  [props]
  {:fx/type measured/measured
   :desc (assoc (dissoc props :fx/context) :fx/type lane-pane)})
