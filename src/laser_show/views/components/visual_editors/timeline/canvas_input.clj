(ns laser-show.views.components.visual-editors.timeline.canvas-input
  "What the timeline editor's lane canvas does with a press, a drag, a
   release, a hover, a context menu and a key (canvas-interaction's
   callbacks). Pure: the canvas's :value and the input in, the events to
   dispatch, the drag state, the preview and the menu out. Gestures come from
   timeline.gesture; this namespace turns their results into events."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.bars :as bars]
            [laser-show.timeline.hits :as hits]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.visual-editors.timeline.draw :as draw]
            [laser-show.views.components.visual-editors.timeline.gesture :as gesture]
            [laser-show.views.components.visual-editors.timeline.notes :as notes])
  (:import [javafx.scene.input KeyCode MouseButton]))

(defn- gesture-view [value]
  (assoc (:view value) :rows (:rows value) :selection (:selection value)
         :snap (:snap value) :draw-mode? (:draw-mode? value)
         :auto-selection (:auto-selection value)
         :pose-picks (:pose-picks value)
         :time-selection (:time-selection value)
         :range (:range value)))

(defn- readout
  [g view]
  (let [[b v] (case (:kind g)
                (:point :add-point) [(:guide-beat g) (:value g)]
                :segment [(:shown-beat g) (:shown-value g)]
                nil)]
    (when (and (some? b) (some? v) (:moved? g) (:spec g))
      {:x (layout/beat->x view b) :y (layout/value-y view (:row g) v) :text (draw/readout-text (:spec g) v)})))

(defn- loop-readout
  [g cue view]
  (when-let [[start end] (when (#{:loop-move :loop-trim-start :loop-trim-end} (:kind g)) (model/loop-brace cue))]
    {:x (layout/beat->x view (if (= :loop-trim-end (:kind g)) end start))
     :y (:ruler-h layout/metrics)
     :text (str "Loop " (bars/range-name start end))}))

(defn- picks-after
  [value {:keys [clip-id effect-instance-id] :as op}]
  (let [clip (u/seek #(= clip-id (:id %)) (:items (:cue value)))]
    (assoc (:pose-picks value) effect-instance-id
           (:idxs (poses/edited (automation/effect-in clip effect-instance-id) op (automation/envelope-window clip))))))

(defn preview-value
  "The canvas value while gesture g is under way: the marquee, the scrub beat, the time
   selection, or the show with its op applied, its rows and selection, a dragged
   point's :readout and :guide-beat, and a dragged loop's bars."
  [value g]
  (let [marquee (gesture/marquee-rect g)]
    (cond
      marquee (assoc value :marquee marquee
                     :selection (cond-> (set (:marquee-ids g))
                                  (:additive? g) (into (:selection value))))
      (= :scrub (:kind g)) (assoc value :scrub-beat (:beat g))
      (and (= :time-select (:kind g)) (:selecting g)) (assoc value :auto-selection (:selecting g))
      (and (= :clip-time-select (:kind g)) (:selecting-time g)) (assoc value :time-selection (:selecting-time g))
      (and (= :pose-sweep (:kind g)) (:swept g)) (assoc value :pose-swept (:swept g))
      (and (:moved? g) (:op g))
      (let [cue (gesture/preview (:cue value) g {:snap (:snap value)})
            read (or (readout g (:view value)) (loop-readout g cue (:view value)))]
        (cond-> (assoc value
                       :cue cue
                       :rows (layout/shown-rows cue value)
                       :selection (into (:selection value) (:clip-ids g)))
          read (assoc :readout read)
          (= :edit-poses (:op (:op g))) (assoc :pose-picks (picks-after value (:op g)))
          (:guide-beat g) (assoc :guide-beat (:guide-beat g))))
      :else value)))

(defn hit
  "What is under canvas point x, y (hits/hit-test)."
  [value x y]
  (hits/hit-test (:rows value) (:cue value) (:view value) x y (:selection value)))

(defn- row-track-id
  [r]
  (if (= :take (:kind r)) (:track-id r) (:id r)))

(defn- main-range-on
  [value track-id]
  (let [r (:range value)]
    (when (and r track-id (nil? (:take-id r)) (= (:track-id r) track-id)) r)))

(defn- second-click-of-an-edit?
  [{:keys [draw-mode?]} {:keys [modifiers last-press-kind]}]
  (and (some? (:click-count modifiers)) (>= (long (:click-count modifiers)) 2)
       (contains? (if draw-mode? #{:point :add-point :pose-click} #{:add-point :pose-click}) last-press-kind)))

(defn- effect-press
  [{:keys [show-id]} {:keys [type part clip row beat]}]
  (cond
    (= :disclosure part) [{:event/type :timeline/toggle-clip-effects :show-id show-id :clip-id (:id clip)}]
    (#{:effect :wave} type)
    (let [{:keys [clip-id node-id lit]} row]
      (if (<= (double (first lit)) (double beat) (double (second lit)))
        [{:event/type :timeline/reveal-effect :show-id show-id :clip-id clip-id :node-id node-id}]
        []))))

(defn on-press
  "A press at mx, my: the events it sends at once and the gesture it starts (primary
   button only), by the lane it lands in."
  [mx my button value {:keys [modifiers] :as drag-info}]
  (when (= button MouseButton/PRIMARY)
    (let [{:keys [show-id view]} value
          h (hit value mx my)
          at-once (or (effect-press value h) (when (second-click-of-an-edit? value drag-info) []))
          pointer (assoc modifiers :x mx :y my)
          g (when-not at-once (gesture/start h pointer (:cue value) (gesture-view value)))
          beat (max 0.0 (layout/x->beat view mx))
          select-track (when-let [r (when-not (#{:envelope :pose} (:type h)) (:row h))]
                         {:event/type :timeline/select-track :show-id show-id :track-id (row-track-id r)})
          events (cond
                   (#{:envelope :pose} (:type h)) []
                   (#{:point :add-point :delete-point :segment :time-select :clip-time-select} (:kind g)) (cond-> [] select-track (conj select-track))
                   (= :range (:kind g)) (cond-> [] select-track (conj select-track))
                   (main-range-on value (get-in g [:lane :track-id])) (cond-> [] select-track (conj select-track))
                   :else
                   (case (:type h)
                     :clip (cond-> []
                             (:press-select g) (conj (assoc (:press-select g) :event/type :timeline/select-items :show-id show-id))
                             select-track (conj select-track))
                     (:loop :end) []
                     :ruler [{:event/type :timeline/seek :show-id show-id :beat beat}]
                     (cond-> []
                       (not (or (:shift? modifiers) (:shortcut? modifiers)))
                       (conj {:event/type :timeline/clear-selection :show-id show-id})
                       true (conj {:event/type :timeline/set-cursor-beat :show-id show-id :beat beat})
                       select-track (conj select-track))))]
      (cond
        at-once {:dispatch at-once :drag-updates {:last-press-kind nil}}
        (and (#{:envelope :pose} (:type h)) (nil? g)) nil
        :else
        (cond-> {:dispatch events :drag-updates {:last-press-kind (:kind g)}}
          g (assoc :drag-start true
                   :drag-id (or (:clip-id g) (:kind g))
                   :drag-updates {:gesture g :press-value value :last-press-kind (:kind g)}))))))

(defn on-drag
  "A drag to mx, my: the gesture moved on, and the preview it draws, both
   from the value at the press (drag-info's :press-value), not the value
   shown, which is the last preview: its op would be applied again."
  [mx my _value {:keys [gesture modifiers press-value]}]
  (when gesture
    (let [g (gesture/update gesture (assoc modifiers :x mx :y my) (:cue press-value) (gesture-view press-value))]
      {:drag-updates {:gesture g}
       :preview-value (preview-value press-value g)})))

(defn on-release
  "The release that ends a gesture: the events gesture/finish asks for, a take lane's
   click comping (else moving the cursor), an automation lane's clearing its time
   selection."
  [value {:keys [gesture]}]
  (let [{:keys [show-id]} value
        {:keys [op select select-track seek select-range lane-click clip-lane-click
                select-automation auto-click move-selection select-time set-cursor
                clear-selection? copy-move select-point edit-poses select-poses focus-poses]}
        (gesture/finish gesture)
        main-range (main-range-on value (:track-id lane-click))
        clip-comp (when (main-range-on value (:track-id clip-lane-click)) clip-lane-click)]
    {:dispatch (cond-> []
                 seek (conj {:event/type :timeline/seek :show-id show-id :beat seek})
                 op (conj {:event/type :timeline/apply-op :show-id show-id :op op})
                 copy-move (conj (assoc copy-move :event/type :timeline/copy-move-clips :show-id show-id))
                 move-selection (conj {:event/type :timeline/move-automation-selection :show-id show-id :by move-selection})
                 edit-poses (conj {:event/type :timeline/edit-poses :show-id show-id :op edit-poses})
                 select-poses (conj (assoc select-poses :event/type :timeline/select-poses :show-id show-id))
                 focus-poses (conj (assoc focus-poses :event/type :timeline/focus-poses :show-id show-id))
                 select-point (conj (assoc select-point :event/type :timeline/select-point :show-id show-id))
                 (and select (not clip-comp) (not (and lane-click main-range))) (conj (assoc select :event/type :timeline/select-items :show-id show-id))
                 select-track (conj {:event/type :timeline/select-track :show-id show-id :track-id select-track})
                 select-range (conj (assoc select-range :event/type :timeline/select-range :show-id show-id))
                 select-time (conj (assoc select-time :event/type :timeline/select-time :show-id show-id))
                 clear-selection? (conj {:event/type :timeline/clear-selection :show-id show-id})
                 set-cursor (conj (cond-> {:event/type :timeline/set-cursor-beat
                                           :show-id show-id
                                           :beat (:beat set-cursor)}
                                    (contains? set-cursor :snap?) (assoc :snap? (:snap? set-cursor))
                                    (:track-id set-cursor) (assoc :track-id (:track-id set-cursor))))
                 (and lane-click main-range)
                 (conj {:event/type :timeline/comp-take-into-range :show-id show-id
                        :track-id (:track-id lane-click) :take-id (:take-id lane-click)})
                 clip-comp
                 (conj {:event/type :timeline/comp-take-into-range :show-id show-id
                        :track-id (:track-id clip-comp) :take-id (:take-id clip-comp)})
                 (and lane-click (not main-range) (nil? set-cursor))
                 (into [{:event/type :timeline/clear-selection :show-id show-id}
                        {:event/type :timeline/set-cursor-beat :show-id show-id :beat (:beat lane-click)}])
                 select-automation (conj (assoc select-automation :event/type :timeline/select-automation :show-id show-id))
                 auto-click (conj {:event/type :timeline/clear-automation-selection :show-id show-id})
                 (:clear-selection? auto-click) (conj {:event/type :timeline/clear-selection :show-id show-id})
                 auto-click (conj {:event/type :timeline/set-cursor-beat :show-id show-id :beat (:beat auto-click)}))}))

(defn- named-point
  [value h beat]
  (when (:editable? h)
    (let [view (:view value)
          row (:row h)
          {:keys [points origin lit]} (automation/lane-target (:cue value) (layout/lane-id row))
          j (cond
              (some? (:point h)) (:point h)
              (some? (:segment h)) (layout/segment-point origin points (:segment h) beat))
          [lo hi] (if (= :envelope (:kind row)) lit [(layout/x->beat view 0) (layout/x->beat view (:width view))])]
      (cond-> {}
        (some? j) (assoc :readout (let [[b v] (nth points j)]
                                    {:x (layout/beat->x view (+ (double origin) (double b)))
                                     :y (layout/value-y view row v)
                                     :text (draw/readout-text (:spec row) v)}))
        (some? (:segment h)) (assoc :segment (layout/segment-line view row origin points (:segment h) [lo hi] (:static row)))))))

(defn- lane-cursor
  [h]
  (cond
    (some? (:point h)) "hand"
    (and (some? (:segment h)) (not (:near? h))) "crosshair"
    (some? (:segment h)) "move"
    :else "default"))

(defn on-hover
  "The clip under mx, my, its cursor, and on an editable automation lane the :hover-draw
   of what a click acts on (the point's or nearest segment's :readout and :segment),
   unchanged while the pointer stays on it."
  [mx my value _]
  (let [h (hit value mx my)
        drawing? (and (:draw-mode? value) (= :envelope (:type h)) (:lit? h))
        hover (when-not (:draw-mode? value) (named-point value h (layout/x->beat (:view value) mx)))]
    (cond-> {:hover-id (when (= :clip (:type h)) (get-in h [:clip :id]))
             :cursor (cond
                       drawing? "crosshair"
                       (:editable? h) (lane-cursor h)
                       (= :envelope (:type h)) "default"
                       (= :pose (:type h)) (cond (:pose h) "hand" (:lit? h) "crosshair" :else "default")
                       :else (case (:type h)
                               :clip (case (:edge h)
                                       :left "w-resize"
                                       :right "e-resize"
                                       (case (:part h) :body "text" :disclosure "hand" "move"))
                               :loop (case (:edge h) :left "w-resize" :right "e-resize" "move")
                               :end "e-resize"
                               (:ruler :effect :wave) "hand"
                               "default"))}
      (seq hover) (assoc :hover-draw hover))))

(defn- content-menu-items
  [browser-selected id text submenu-text event-of]
  (let [ready? (notes/becomes-clip? browser-selected)]
    [{:id (keyword id)
      :text (str text " " (if ready? (:name browser-selected) "Browser Selection"))
      :disable? (not ready?)
      :event (event-of browser-selected)}
     {:id (keyword (str id "-to"))
      :text submenu-text
      :items (mapv (fn [item] {:id (str id "-" (name (:id item))) :text (:name item) :event (event-of item)})
                   notes/preset-items)}
     :separator]))

(defn- note-menu-items
  [{:keys [show-id browser-selected]} clip-id]
  (content-menu-items browser-selected "timeline-note-convert" "Convert to" "Convert to Preset"
                      #(assoc (notes/convert-event show-id %) :clip-id clip-id)))

(defn- replace-menu-items
  [{:keys [show-id browser-selected]} clip-id n]
  (let [text (if (= 1 n) "Replace with" (str "Replace " n " Clips with"))]
    (content-menu-items browser-selected "timeline-clip-replace" text text #(notes/replace-event show-id clip-id %))))

(defn- span-text
  [[from to]]
  (let [beats (- (double to) (double from))
        bars (/ beats cue-timing/beats-per-bar)
        whole-bars (when (pos? bars) (phrases/whole-long bars))
        beats-text (phrases/number-text beats)]
    (str "From bar " (layout/bar-beat-label from) " to " (layout/bar-beat-label to) " · "
         (if whole-bars
           (phrases/count-text whole-bars "bar" "bars")
           (str beats-text (if (= "1" beats-text) " beat" " beats"))))))

(defn- time-menu-items
  [{:keys [show-id cue cursor-beat snap]} span]
  (let [item (fn [id text shortcut event-type disable?]
               {:id id :text (str text " (" shortcut ")") :disable? disable?
                :event {:event/type event-type :show-id show-id}})
        shifted #(shortcuts/shortcut-text-with % {:shift? true})
        no-span? (nil? span)
        paste-at (max 0.0 (model/snap cursor-beat snap))]
    [{:id :timeline-time-span :disable? true
      :text (if span (span-text span) "Drag across a track to select time")}
     (item :timeline-time-insert "Insert Silence" (shortcuts/shortcut-text :i) :timeline/insert-silence no-span?)
     (item :timeline-time-duplicate "Duplicate Time" (shifted :d) :timeline/duplicate-time no-span?)
     (item :timeline-time-delete "Delete Time" (shifted :Delete) :timeline/delete-time no-span?)
     :separator
     (item :timeline-time-cut "Cut Time" (shifted :x) :timeline/cut-time no-span?)
     (item :timeline-time-copy "Copy Time" (shifted :c) :timeline/copy-time no-span?)
     (item :timeline-time-paste (str "Paste Time at Bar " (layout/bar-beat-label paste-at)) (shifted :v)
           :timeline/paste-time false)
     :separator
     (item :timeline-time-loop "Loop Selection" (shortcuts/shortcut-text :l) :timeline/loop-selection no-span?)
     (item :timeline-time-select-loop "Select Loop" (shifted :l) :timeline/select-loop (nil? (model/loop-brace cue)))]))

(defn clip-menu-items
  "The clip menu's items for the clip in hit, acting on ids or the time selected: Replace when
   a clip that makes light is among them, Convert when a MIDI note is, Copy to Main Lane on a
   take lane's clip, and the edits every item has."
  [{:keys [show-id cue] :as value} hit ids]
  (let [{:keys [clip row]} hit
        edited (region/clips-to-edit cue (:time-selection value) ids (:id clip))
        lit (count (filter #(and (contains? edited (:id %)) (takes/makes-light? %)) (:items cue)))]
    (cond-> []
      (pos? lit)
      (into (replace-menu-items value (:id clip) lit))
      (seq (notes/selected-notes cue edited))
      (into (note-menu-items value (:id clip)))
      true
      (into [{:id :timeline-clip-cut
              :text (str "Cut (" (shortcuts/shortcut-text :x) ")")
              :event {:event/type :timeline/cut-region :show-id show-id}}
             {:id :timeline-clip-copy
              :text (str "Copy (" (shortcuts/shortcut-text :c) ")")
              :event {:event/type :timeline/copy-region :show-id show-id}}
             {:id :timeline-clip-paste
              :text (str "Paste (" (shortcuts/shortcut-text :v) ")")
              :event {:event/type :timeline/paste-region :show-id show-id}}
             {:id :timeline-clip-duplicate
              :text (str "Duplicate (" (shortcuts/shortcut-text :d) ")")
              :event {:event/type :timeline/duplicate-region :show-id show-id}}
             :separator
             {:id :timeline-clip-quantize
              :text (str "Quantize (" (shortcuts/shortcut-text :u) ")")
              :event {:event/type :timeline/quantize-selection :show-id show-id}}
             {:id :timeline-clip-quantize-settings
              :text (str "Quantize Settings… (" (shortcuts/shortcut-text-with :u {:shift? true}) ")")
              :event {:event/type :timeline/open-quantize-settings}}
             :separator
             {:id :timeline-clip-split
              :text (str "Split at Cursor (" (shortcuts/shortcut-text :e) ")")
              :event {:event/type :timeline/split-region :show-id show-id}}
             {:id :timeline-clip-consolidate
              :text (str "Consolidate (" (shortcuts/shortcut-text :j) ")")
              :event {:event/type :timeline/consolidate :show-id show-id}}
             {:id :timeline-clip-effects
              :text (if (= (:id clip) (get-in value [:open-clips (:track-id clip)])) "Hide Effects" "Show Effects")
              :disable? (not (layout/clip-effects? clip))
              :event {:event/type :timeline/toggle-clip-effects :show-id show-id :clip-id (:id clip)}}
             {:id :timeline-clip-deactivate
              :text (if (:muted? clip) "Activate (0)" "Deactivate (0)")
              :event {:event/type :timeline/toggle-deactivate :show-id show-id}}])
      (and (= :take (:kind row)) (model/clip-end clip))
      (conj {:id :timeline-clip-copy-to-main
             :text "Copy to Main Lane"
             :event {:event/type :timeline/apply-op :show-id show-id
                     :op {:op :comp :track-id (:track-id row) :take-id (:take-id row)
                          :start (model/clip-start clip) :end (model/clip-end clip)}}})
      true
      (conj {:id :timeline-clip-time
             :text "Time"
             :items (time-menu-items value (region/span-of cue (:time-selection value) (set ids)))}
            :separator
            {:id :timeline-clip-delete
             :text "Delete"
             :event {:event/type :timeline/delete-selection :show-id show-id}}))))

(defn- envelope-menu-items
  [{:keys [show-id]} row beat]
  (let [lane (layout/lane-id row)
        shape-item (fn [id label shape]
                     {:id id :text label
                      :event {:event/type :timeline/insert-shape :show-id show-id :lane lane :shape shape :cycles 1}})]
    [{:id :timeline-auto-copy
      :text (str "Copy Automation (" (shortcuts/shortcut-text :c) ")")
      :event {:event/type :timeline/copy-automation :show-id show-id :lane lane}}
     {:id :timeline-auto-paste
      :text (str "Paste Automation (" (shortcuts/shortcut-text :v) ")")
      :event {:event/type :timeline/paste-automation :show-id show-id :lane lane}}
     :separator
     {:id :timeline-auto-segment-shape
      :text "Shape"
      :disable? (nil? (next (:points row)))
      :items (mapv (fn [[shape text]]
                     {:id (keyword (str "timeline-auto-segment-" (name shape))) :text text
                      :event {:event/type :timeline/shape-automation :show-id show-id :lane lane :beat beat :shape shape}})
                   interpolation/shape-names)}
     :separator
     (shape-item :timeline-auto-shape-sine "Insert Sine" :sine)
     (shape-item :timeline-auto-shape-triangle "Insert Triangle" :triangle)
     (shape-item :timeline-auto-shape-saw "Insert Saw" :saw)
     (shape-item :timeline-auto-shape-square "Insert Square" :square)
     (shape-item :timeline-auto-shape-ramp-up "Insert Ramp Up" :ramp-up)
     (shape-item :timeline-auto-shape-ramp-down "Insert Ramp Down" :ramp-down)
     (shape-item :timeline-auto-shape-adsr "Insert ADSR" :adsr)
     :separator
     {:id :timeline-auto-simplify
      :text "Simplify Automation"
      :event {:event/type :timeline/simplify-automation :show-id show-id :lane lane}}
     {:id :timeline-auto-clear
      :text "Clear Automation"
      :event {:event/type :timeline/clear-automation :show-id show-id :lane lane}}]))

(defn- wave-menu-items
  [{:keys [show-id]} {:keys [clip-id owner-id effect-id key wave]}]
  (cond-> [{:id :timeline-wave-card :text "Show on Card"
            :event {:event/type :timeline/reveal-effect :show-id show-id :clip-id clip-id :node-id effect-id}}]
    (:param wave) (conj {:id :timeline-wave-off :text "Turn Off"
                         :event {:event/type :timeline/set-wave :show-id show-id :clip-id clip-id :owner-id owner-id
                                 :effect-instance-id effect-id :param-key key :on? false}})))

(def ^:private loop-lengths [1 2 4 8 16])

(defn- pose-menu-items
  [{:keys [show-id cue pose-picks]} {:keys [row pose beat]}]
  (let [{:keys [clip-id effect-id marks origin loop-every]} row
        clip (u/seek #(= clip-id (:id %)) (:items cue))
        fx (automation/effect-in clip effect-id)
        own (- (double beat) (double origin))
        at (or pose (poses/segment-at fx own))
        picks (get pose-picks effect-id)
        idxs (cond (nil? at) nil (contains? picks at) (set picks) :else #{at})
        last-beat (double (if (poses/posed? fx) (reduce max (poses/beats fx)) 0.0))
        event (fn [op] {:event/type :timeline/edit-poses :show-id show-id
                        :op (merge {:op :edit-poses :clip-id clip-id :effect-instance-id effect-id} op)})
        ticked (fn [on? text] (str (when on? "● ") text))]
    [{:id :timeline-pose-add :text "Add Pose Here" :disable? (some? pose) :event (event {:edit :add :beat own})}
     {:id :timeline-pose-delete :text (if (next idxs) (str "Delete " (count idxs) " Poses") "Delete Pose")
      :disable? (nil? pose) :event (event {:edit :delete :idxs idxs})}
     :separator
     {:id :timeline-pose-copy :text (str "Copy (" (shortcuts/shortcut-text :c) ")") :disable? (nil? pose)
      :event {:event/type :timeline/copy-poses :show-id show-id :lane (:id row)}}
     {:id :timeline-pose-paste :text (str "Paste (" (shortcuts/shortcut-text :v) ")")
      :event {:event/type :timeline/paste-poses :show-id show-id :lane (:id row) :beat beat}}
     :separator
     {:id :timeline-pose-shape :text "Shape" :disable? (nil? idxs)
      :items (mapv (fn [[shape text]]
                     {:id (keyword (str "timeline-pose-shape-" (name shape))) :text text :event (event {:edit :shape :idxs idxs :shape shape})})
                   interpolation/shape-names)}
     {:id :timeline-pose-loop :text "Loop" :disable? (empty? marks)
      :items (into [{:id :timeline-pose-loop-off :text (ticked (nil? loop-every) "Off") :event (event {:edit :loop :every nil})}]
                   (map (fn [n]
                          {:id (keyword (str "timeline-pose-loop-" n))
                           :text (ticked (and loop-every (== (double loop-every) (double n))) (str "Every " n (if (= 1 n) " beat" " beats")))
                           :disable? (< (double n) (- last-beat 1.0e-6))
                           :event (event {:edit :loop :every n})}))
                   loop-lengths)}
     :separator
     {:id :timeline-pose-split :text "Split into Curves" :disable? (empty? marks)
      :event {:event/type :timeline/split-poses :show-id show-id :clip-id clip-id :effect-instance-id effect-id}}]))

(defn- active-time-selection?
  [value]
  (region/active-time-selection? (:time-selection value)))

(defn- in-selection?
  [{:keys [selection time-selection] :as value} {:keys [clip]} beat]
  (or (contains? selection (:id clip))
      (and (active-time-selection? value)
           (<= (double (:from time-selection)) (double beat) (double (:to time-selection)))
           (some #(= [(:track-id clip) (:take-id clip)] [(:track %) (:take %)]) (:lanes time-selection)))))

(defn on-context-menu
  "A menu asked for at mx, my: a clip's (the clip selected alone first, unless it is
   selected or in the time selected), an editable automation lane's, a wave's or a pose's;
   on the ruler, an empty lane or below the tracks, the time menu; else nothing."
  [mx my value _]
  (let [{:keys [show-id cue selection time-selection]} value
        h (hit value mx my)]
    (cond
      (= :clip (:type h))
      (if (in-selection? value h (layout/x->beat (:view value) mx))
        {:dispatch []
         :menu-id :timeline-clip-menu
         :menu (clip-menu-items value h selection)}
        (let [id (get-in h [:clip :id])]
          {:dispatch [{:event/type :timeline/select-items :show-id show-id :ids [id] :mode :replace}]
           :menu-id :timeline-clip-menu
           :menu (clip-menu-items (dissoc value :time-selection) h #{id})}))

      (:editable? h)
      {:dispatch []
       :menu-id :timeline-automation-menu
       :menu (envelope-menu-items value (:row h) (:beat h))}

      (and (= :wave (:type h)) (<= (double (first (:lit (:row h)))) (double (:beat h)) (double (second (:lit (:row h))))))
      {:dispatch [] :menu-id :timeline-wave-menu :menu (wave-menu-items value (:row h))}

      (and (= :pose (:type h)) (:lit? h))
      {:dispatch (when (and (:pose h) (not (contains? (get-in value [:pose-picks (:effect-id (:row h))]) (:pose h))))
                   [{:event/type :timeline/select-poses :show-id show-id :lane (:id (:row h)) :idxs #{(:pose h)} :edited (:pose h)}])
       :menu-id :timeline-pose-menu
       :menu (pose-menu-items value h)}

      (contains? #{:ruler :loop :end :lane :empty} (:type h))
      {:dispatch []
       :menu-id :timeline-time-menu
       :menu (time-menu-items value (region/span-of cue time-selection selection))}

      :else nil)))

(defn- shown-selection
  [value]
  (let [sel (:auto-selection value)]
    (when (some (layout/lanes-of (:rows value)) (:lanes sel)) sel)))

(defn- pose-lane?
  [value]
  (= :poses (first (:lane (:auto-point value)))))

(def ^:private selections
  [:auto-selection :selection :time-selection :range :auto-point])

(defn escape-event
  "What Escape sends in show-id's editor, showing value (its view, :cue and :rows): the event that
   clears what is selected, else BLACKOUT's press. asked is the view at the window's last Escape, or
   nil: while its selection is still there that clear hasn't run, and this Escape is BLACKOUT."
  [show-id {:keys [cue selection time-selection range auto-point] :as value} asked]
  (cond
    (and asked (every? #(identical? (get asked %) (get value %)) selections))
    {:event/type :vibe/press :role :blackout}

    (shown-selection value)
    {:event/type :timeline/clear-automation-selection :show-id show-id}

    (or (seq selection) time-selection range (:picked? auto-point) (automation/point-index cue auto-point))
    {:event/type :timeline/clear-selection :show-id show-id}

    :else {:event/type :vibe/press :role :blackout}))

(defn on-key
  "A key on the focused canvas: its dispatched event and whether consumed
   (transport, edit, grid, loop, track, and automation shortcuts). Escape is
   the canvas's only in a drag; else it is the window's (escape-event)."
  [^KeyCode key-code shift? value {:keys [dragging? modifiers]}]
  (let [{:keys [show-id selection cue rows] sel-range :range} value
        shortcut? (:shortcut? modifiers)
        alt? (:alt? modifiers)]
    (cond
      (= key-code KeyCode/SPACE)
      (when-not shortcut?
        {:dispatch {:event/type (if shift? :timeline/continue-play :timeline/play-from-cursor) :show-id show-id}
         :consumed? true})

      (= key-code KeyCode/HOME)
      {:dispatch {:event/type :timeline/set-cursor-beat :show-id show-id :beat 0.0} :consumed? true}

      (= key-code KeyCode/ESCAPE)
      (when dragging?
        {:cancel-drag? true :consumed? true})

      (and (= key-code KeyCode/B) (not (or shortcut? shift? alt?)))
      {:dispatch {:event/type :timeline/toggle-draw-mode :show-id show-id} :consumed? true}

      (and (= key-code KeyCode/A) (not (or shortcut? shift? alt?)))
      {:dispatch {:event/type :timeline/toggle-automation-mode :show-id show-id} :consumed? true}

      (and (= key-code KeyCode/S) (not (or shortcut? shift? alt?)))
      {:dispatch {:event/type :timeline/toggle-solo :show-id show-id} :consumed? true}

      (and (= key-code KeyCode/U) (not (or shortcut? shift? alt?)))
      {:dispatch {:event/type :timeline/toggle-fold-track :show-id show-id} :consumed? true}

      (and (= key-code KeyCode/C) (not (or shortcut? shift? alt?)))
      {:dispatch {:event/type :timeline/toggle-arm-track :show-id show-id} :consumed? true}

      (and shortcut? (not (or shift? alt?)) (= key-code KeyCode/DIGIT1))
      {:dispatch {:event/type :timeline/set-grid :action :narrow} :consumed? true}

      (and shortcut? (not (or shift? alt?)) (= key-code KeyCode/DIGIT2))
      {:dispatch {:event/type :timeline/set-grid :action :widen} :consumed? true}

      (and shortcut? (not (or shift? alt?)) (= key-code KeyCode/DIGIT3))
      {:dispatch {:event/type :timeline/set-grid :action :toggle-triplet} :consumed? true}

      (and shortcut? (not (or shift? alt?)) (= key-code KeyCode/DIGIT4))
      {:dispatch {:event/type :timeline/set-grid :action :toggle-snap} :consumed? true}

      (and shortcut? (not (or shift? alt?)) (= key-code KeyCode/DIGIT5))
      {:dispatch {:event/type :timeline/set-grid :action :toggle-adaptive} :consumed? true}

      (and shortcut? (= key-code KeyCode/L))
      {:dispatch {:event/type (if shift? :timeline/select-loop :timeline/loop-selection) :show-id show-id}
       :consumed? true}

      (and shortcut? (not shift?) (= key-code KeyCode/T))
      {:dispatch {:event/type :timeline/add-track :show-id show-id} :consumed? true}

      (and shortcut? (= key-code KeyCode/G))
      {:dispatch {:event/type (if shift? :timeline/ungroup-selected-track :timeline/group-selected-tracks)
                  :show-id show-id}
       :consumed? true}

      (and alt? (not shortcut?) (or (= key-code KeyCode/EQUALS) (= key-code KeyCode/PLUS) (= key-code KeyCode/ADD)))
      {:dispatch {:event/type :timeline/set-track-height :show-id show-id :delta 12.0} :consumed? true}

      (and alt? (not shortcut?) (or (= key-code KeyCode/MINUS) (= key-code KeyCode/SUBTRACT)))
      {:dispatch {:event/type :timeline/set-track-height :show-id show-id :delta -12.0} :consumed? true}

      (and (or (= key-code KeyCode/DIGIT0) (= key-code KeyCode/NUMPAD0))
           (not (or shortcut? shift? alt?)))
      {:dispatch {:event/type :timeline/toggle-deactivate :show-id show-id} :consumed? true}

      (and shortcut? (not shift?) (= key-code KeyCode/X))
      {:dispatch {:event/type :timeline/cut-region :show-id show-id} :consumed? true}

      (and shortcut? shift? (= key-code KeyCode/X))
      {:dispatch {:event/type :timeline/cut-time :show-id show-id} :consumed? true}

      (and shortcut? (not shift?) (= key-code KeyCode/C))
      {:dispatch {:event/type (cond (shown-selection value) :timeline/copy-automation (pose-lane? value) :timeline/copy-poses :else :timeline/copy-region) :show-id show-id} :consumed? true}

      (and shortcut? shift? (= key-code KeyCode/C))
      {:dispatch {:event/type :timeline/copy-time :show-id show-id} :consumed? true}

      (and shortcut? (not (or shift? alt?)) (= key-code KeyCode/V))
      {:dispatch {:event/type (cond (shown-selection value) :timeline/paste-automation (pose-lane? value) :timeline/paste-poses :else :timeline/paste-region) :show-id show-id} :consumed? true}

      (and shortcut? shift? (= key-code KeyCode/V))
      {:dispatch {:event/type :timeline/paste-time :show-id show-id} :consumed? true}

      (and shortcut? (not shift?) (= key-code KeyCode/D))
      (when (or (seq selection) (active-time-selection? value))
        {:dispatch {:event/type :timeline/duplicate-region :show-id show-id}
         :consumed? true})

      (and shortcut? shift? (= key-code KeyCode/D))
      {:dispatch {:event/type :timeline/duplicate-time :show-id show-id} :consumed? true}

      (and shortcut? (not shift?) (= key-code KeyCode/I))
      {:dispatch {:event/type :timeline/insert-silence :show-id show-id} :consumed? true}

      (and shortcut? (not shift?) (= key-code KeyCode/J))
      {:dispatch {:event/type :timeline/consolidate :show-id show-id} :consumed? true}

      (and shortcut? (= key-code KeyCode/U))
      (cond
        shift? {:dispatch {:event/type :timeline/open-quantize-settings} :consumed? true}
        dragging? {:consumed? true}
        :else {:dispatch {:event/type :timeline/quantize-selection :show-id show-id} :consumed? true})

      (and shortcut? (= key-code KeyCode/E))
      {:dispatch {:event/type :timeline/split-region :show-id show-id} :consumed? true}

      (and shortcut? (not shift?) (not alt?) (= key-code KeyCode/R))
      {:dispatch {:event/type :timeline/start-rename :show-id show-id} :consumed? true}

      (and shortcut? (or (= key-code KeyCode/DOWN) (= key-code KeyCode/UP)))
      (when sel-range
        {:dispatch {:event/type :timeline/swap-take :show-id show-id
                    :direction (if (= key-code KeyCode/DOWN) :next :prev)}
         :consumed? true})

      (= key-code KeyCode/ENTER)
      (let [ts (:time-selection value)
            ts-take? (and ts (= 1 (count (:lanes ts))) (some? (:take (first (:lanes ts)))))]
        (cond-> {:consumed? true}
          (or (:take-id sel-range) ts-take?) (assoc :dispatch {:event/type :timeline/comp-range :show-id show-id})))

      (and shortcut? (= key-code KeyCode/A))
      {:dispatch {:event/type :timeline/select-items :show-id show-id
                  :ids (let [shown (layout/visible-item-ids rows)]
                         (into [] (comp (map :id) (filter shown)) (:items cue)))
                  :mode :replace}
       :consumed? true}

      (or (= key-code KeyCode/DELETE) (= key-code KeyCode/BACK_SPACE))
      {:dispatch {:event/type (cond
                                (and shortcut? shift?) :timeline/delete-time
                                (shown-selection value) :timeline/delete-automation-selection
                                (and (pose-lane? value) (not (active-time-selection? value))) :timeline/delete-poses
                                (and (:auto-point value) (not (active-time-selection? value))) :timeline/delete-point
                                :else :timeline/delete-selection)
                  :show-id show-id}
       :consumed? true}

      (and (pose-lane? value) (not (or shift? shortcut? alt?)) (contains? #{KeyCode/LEFT KeyCode/RIGHT} key-code))
      {:dispatch {:event/type :timeline/nudge-poses :show-id show-id :direction (if (= key-code KeyCode/LEFT) :left :right)} :consumed? true}

      (= key-code KeyCode/LEFT)
      {:dispatch {:event/type :timeline/nudge-selection :show-id show-id
                  :direction :left :extend? shift?}
       :consumed? true}

      (= key-code KeyCode/RIGHT)
      {:dispatch {:event/type :timeline/nudge-selection :show-id show-id
                  :direction :right :extend? shift?}
       :consumed? true}

      :else nil)))
