(ns laser-show.views.components.visual-editors.timeline.canvas-input
  "What the timeline editor's lane canvas does with a press, a drag, a
   release, a hover, a context menu and a key (canvas-interaction's
   callbacks). Pure: the canvas's :value and the input in, the events to
   dispatch, the drag state, the preview and the menu out. Gestures come from
   timeline.gesture; this namespace turns their results into events."
  (:require [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.visual-editors.timeline.draw :as draw]
            [laser-show.views.components.visual-editors.timeline.gesture :as gesture])
  (:import [javafx.scene.input KeyCode MouseButton]))

(defn- gesture-view [value]
  (assoc (:view value) :rows (:rows value) :selection (:selection value)
         :snap (:snap value) :automation-edit (:automation-edit value) :draw-mode? (:draw-mode? value)
         :auto-selection (:auto-selection value)))

(defn- shown-rows
  [value cue]
  (layout/with-envelope-row (layout/rows (:tracks cue) (:items cue)) cue (:automation-edit value)))

(defn- readout
  [g view]
  (let [[b v] (case (:kind g)
                (:point :add-point) [(:guide-beat g) (:value g)]
                :segment [(:shown-beat g) (:shown-value g)]
                nil)]
    (when (and (some? b) (some? v) (:moved? g) (:spec g))
      {:x (layout/beat->x view b) :y (layout/value-y view (:row g) v) :text (draw/readout-text (:spec g) v)})))

(defn preview-value
  "The canvas value to draw while gesture g is under way: the marquee and
   the ids it covers, the scrub beat, the time selection being dragged, or
   the show with the gesture's op
   applied, its rows (with the open envelope's, layout/with-envelope-row)
   and its clips selected, a dragged point's or segment's :readout {:x :y
   :text} at the point it names, and a dragged point's :guide-beat (where
   a line is drawn)."
  [value g]
  (let [marquee (gesture/marquee-rect g)]
    (cond
      marquee (assoc value :marquee marquee
                     :selection (cond-> (set (:marquee-ids g))
                                  (:additive? g) (into (:selection value))))
      (= :scrub (:kind g)) (assoc value :scrub-beat (:beat g))
      (and (= :time-select (:kind g)) (:selecting g)) (assoc value :auto-selection (:selecting g))
      (and (:moved? g) (:op g))
      (let [cue (gesture/preview (:cue value) g {:snap (:snap value)})]
        (cond-> (assoc value
                       :cue cue
                       :rows (shown-rows value cue)
                       :selection (into (:selection value) (:clip-ids g)))
          (readout g (:view value)) (assoc :readout (readout g (:view value)))
          (:guide-beat g) (assoc :guide-beat (:guide-beat g))))
      :else value)))

(defn hit
  "What is under canvas point x, y (layout/hit-test)."
  [value x y]
  (layout/hit-test (:rows value) (:cue value) (:view value) x y (:selection value)))

(defn- row-track-id
  [r]
  (if (= :take (:kind r)) (:track-id r) (:id r)))

(defn- main-range-on
  [value track-id]
  (let [r (:range value)]
    (when (and r track-id (nil? (:take-id r)) (= (:track-id r) track-id)) r)))

(defn- second-click-of-an-edit?
  [{:keys [modifiers last-press-kind]}]
  (and (some? (:click-count modifiers)) (>= (long (:click-count modifiers)) 2)
       (contains? #{:point :add-point} last-press-kind)))

(defn on-press
  "A press at mx, my: the events it dispatches at once and the gesture it
   starts. Only the primary button starts anything. A press on a take lane
   or in a main-lane range keeps the selection, so the release can comp.
   A press on an automation lane changes nothing until its release but the
   track selected (a curve track's); one in an envelope row's grey part
   does nothing at all, and no press on an envelope row selects a track.
   The second press of a double-click whose first press removed or added
   a point does nothing, whatever it lands on now (drag-info's
   :last-press-kind, which every press records)."
  [mx my button value {:keys [modifiers] :as drag-info}]
  (cond
    (not= button MouseButton/PRIMARY) nil
    (second-click-of-an-edit? drag-info) {:dispatch [] :drag-updates {:last-press-kind nil}}
    :else
    (let [{:keys [show-id view]} value
          h (hit value mx my)
          pointer (assoc modifiers :x mx :y my)
          g (gesture/start h pointer (:cue value) (gesture-view value))
          beat (max 0.0 (layout/x->beat view mx))
          select-track (when-let [r (when-not (= :envelope (:type h)) (:row h))]
                         {:event/type :timeline/select-track :show-id show-id :track-id (row-track-id r)})
          events (cond
                   (= :envelope (:type h)) []
                   (#{:point :add-point :segment :time-select} (:kind g)) (cond-> [] select-track (conj select-track))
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
      (when-not (and (= :envelope (:type h)) (nil? g))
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
  "The release that ends a gesture: the events gesture/finish asks for.
   A click on a take lane comps it into the main lane's range on that track,
   and with no such range moves the cursor instead. A click on an
   automation lane's background clears its time selection and moves the
   cursor; a drag there selects time."
  [value {:keys [gesture]}]
  (let [{:keys [show-id]} value
        {:keys [op select select-track seek select-range lane-click clip-lane-click select-automation auto-click move-selection]}
        (gesture/finish gesture)
        main-range (main-range-on value (:track-id lane-click))
        clip-comp (when (main-range-on value (:track-id clip-lane-click)) clip-lane-click)]
    {:dispatch (cond-> []
                 seek (conj {:event/type :timeline/seek :show-id show-id :beat seek})
                 op (conj {:event/type :timeline/apply-op :show-id show-id :op op})
                 move-selection (conj {:event/type :timeline/move-automation-selection :show-id show-id :by move-selection})
                 (and select (not clip-comp)) (conj (assoc select :event/type :timeline/select-items :show-id show-id))
                 select-track (conj {:event/type :timeline/select-track :show-id show-id :track-id select-track})
                 select-range (conj (assoc select-range :event/type :timeline/select-range :show-id show-id))
                 (and lane-click main-range)
                 (conj {:event/type :timeline/comp-take-into-range :show-id show-id
                        :track-id (:track-id lane-click) :take-id (:take-id lane-click)})
                 clip-comp
                 (conj {:event/type :timeline/comp-take-into-range :show-id show-id
                        :track-id (:track-id clip-comp) :take-id (:take-id clip-comp)})
                 (and lane-click (not main-range))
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
          {:keys [points origin lit]} (automation/lane-target (:cue value) (layout/lane-id row) (:item-id h))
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
  "The clip under mx, my, the cursor its edge or body shows (in draw mode
   a crosshair over any lane a stroke draws on), and on an editable
   automation lane the :hover-draw of what a click there acts on: the
   :readout {:x :y :text} of the point under the pointer, or on or near a
   segment the one of it nearest the pointer, at that point (Ableton's
   \"Editing Breakpoints\"), and the :segment [[x0 y0] [x1 y1]] under or
   near the pointer, which is highlighted. Both stay as they are while the
   pointer stays over one point or segment, so moving over it doesn't
   redraw the lanes."
  [mx my value _]
  (let [h (hit value mx my)
        drawing? (and (:draw-mode? value)
                      (if (= :envelope (:type h)) (:lit? h) (some? (:curve (:row h)))))
        hover (when-not (:draw-mode? value) (named-point value h (layout/x->beat (:view value) mx)))]
    (cond-> {:hover-id (when (= :clip (:type h)) (get-in h [:clip :id]))
             :cursor (cond
                       drawing? "crosshair"
                       (:editable? h) (lane-cursor h)
                       (= :envelope (:type h)) "default"
                       :else (case (:type h)
                               (:clip :loop) (case (:edge h) :left "w-resize" :right "e-resize" "move")
                               :end "e-resize"
                               :ruler "hand"
                               "default"))}
      (seq hover) (assoc :hover-draw hover))))

(defn clip-menu-items
  "The clip menu's items for the clip in hit, acting on ids: Quantize,
   its settings, Split at Cursor, Copy to Main Lane on a take lane's clip,
   and Delete."
  [{:keys [show-id cursor-beat]} hit ids]
  (let [{:keys [clip row]} hit]
    (cond-> [{:id :timeline-clip-quantize
              :text (str "Quantize (" (shortcuts/shortcut-text :u) ")")
              :event {:event/type :timeline/quantize-selection :show-id show-id}}
             {:id :timeline-clip-quantize-settings
              :text (str "Quantize Settings… (" (shortcuts/shortcut-text-with :u {:shift? true}) ")")
              :event {:event/type :timeline/open-quantize-settings}}
             :separator
             {:id :timeline-clip-split
              :text (str "Split at Cursor (" (shortcuts/shortcut-text :e) ")")
              :event {:event/type :timeline/apply-op :show-id show-id
                      :op {:op :split-clips :clip-ids (set ids) :at cursor-beat :snap? false}}}]
      (and (= :take (:kind row)) (model/clip-end clip))
      (conj {:id :timeline-clip-copy-to-main
             :text "Copy to Main Lane"
             :event {:event/type :timeline/apply-op :show-id show-id
                     :op {:op :comp :track-id (:track-id row) :take-id (:take-id row)
                          :start (model/clip-start clip) :end (model/clip-end clip)}}})
      true
      (conj :separator
            {:id :timeline-clip-delete
             :text "Delete"
             :event {:event/type :timeline/delete-selection :show-id show-id}}))))

(defn on-context-menu
  "A menu asked for at mx, my: on a clip, the clip menu, selecting the clip
   first unless it is in the selection already; off a clip, nothing."
  [mx my value _]
  (let [{:keys [show-id selection]} value
        h (hit value mx my)]
    (when (= :clip (:type h))
      (let [g (gesture/start h {:x mx :y my} (:cue value) (gesture-view value))
            ids (if-let [ps (:press-select g)] (set (:ids ps)) selection)]
        {:dispatch (cond-> []
                     (:press-select g)
                     (conj (assoc (:press-select g) :event/type :timeline/select-items :show-id show-id)))
         :menu-id :timeline-clip-menu
         :menu (clip-menu-items value h ids)}))))

(defn- shown-selection
  [value]
  (let [sel (:auto-selection value)]
    (when (some (layout/lanes-of (:rows value)) (:lanes sel)) sel)))

(defn on-key
  "A key on the focused canvas: the event it dispatches and whether the
   canvas takes the key. Space plays, Escape cancels a drag, else clears
   the time selection, else closes the open envelope, else clears the
   selection, the arrows nudge, Delete deletes the time selection's
   automation, else the selected clips, Enter comps a take's range, B
   (alone) switches draw mode; with the shortcut key, D duplicates, U
   quantizes (with Shift, its settings), E splits, Up and Down swap the
   take, A selects what's shown."
  [^KeyCode key-code shift? value {:keys [dragging? modifiers]}]
  (let [{:keys [show-id selection cue rows cursor-beat] sel-range :range} value
        shortcut? (:shortcut? modifiers)]
    (cond
      (= key-code KeyCode/SPACE)
      {:dispatch {:event/type :timeline/toggle-play :show-id show-id} :consumed? true}

      (= key-code KeyCode/ESCAPE)
      (cond
        dragging? {:cancel-drag? true :consumed? true}
        (shown-selection value) {:dispatch {:event/type :timeline/clear-automation-selection :show-id show-id} :consumed? true}
        (:automation-edit value) {:dispatch {:event/type :timeline/close-envelope :show-id show-id} :consumed? true}
        :else {:dispatch {:event/type :timeline/clear-selection :show-id show-id} :consumed? true})

      (and (= key-code KeyCode/B) (not (or shortcut? shift? (:alt? modifiers))))
      {:dispatch {:event/type :timeline/toggle-draw-mode :show-id show-id} :consumed? true}

      (and shortcut? (= key-code KeyCode/D))
      (when (seq selection)
        {:dispatch {:event/type :timeline/apply-op :show-id show-id
                    :op {:op :duplicate-clips :clip-ids selection}}
         :consumed? true})

      (and shortcut? (= key-code KeyCode/U))
      (cond
        shift? {:dispatch {:event/type :timeline/open-quantize-settings} :consumed? true}
        dragging? {:consumed? true}
        :else {:dispatch {:event/type :timeline/quantize-selection :show-id show-id} :consumed? true})

      (and shortcut? (= key-code KeyCode/E))
      (when (seq selection)
        {:dispatch {:event/type :timeline/apply-op :show-id show-id
                    :op {:op :split-clips :clip-ids selection :at cursor-beat :snap? false}}
         :consumed? true})

      (and shortcut? (or (= key-code KeyCode/DOWN) (= key-code KeyCode/UP)))
      (when sel-range
        {:dispatch {:event/type :timeline/swap-take :show-id show-id
                    :direction (if (= key-code KeyCode/DOWN) :next :prev)}
         :consumed? true})

      (= key-code KeyCode/ENTER)
      (cond-> {:consumed? true}
        (:take-id sel-range) (assoc :dispatch {:event/type :timeline/comp-range :show-id show-id}))

      (and shortcut? (= key-code KeyCode/A))
      {:dispatch {:event/type :timeline/select-items :show-id show-id
                  :ids (let [shown (layout/visible-item-ids rows)]
                         (into [] (comp (map :id) (filter shown)) (:items cue)))
                  :mode :replace}
       :consumed? true}

      (or (= key-code KeyCode/DELETE) (= key-code KeyCode/BACK_SPACE))
      {:dispatch {:event/type (if (shown-selection value) :timeline/delete-automation-selection :timeline/delete-selection)
                  :show-id show-id}
       :consumed? true}

      (= key-code KeyCode/LEFT)
      {:dispatch {:event/type :timeline/nudge-selection :show-id show-id
                  :delta-beats (if shift? -0.25 -1.0)}
       :consumed? true}

      (= key-code KeyCode/RIGHT)
      {:dispatch {:event/type :timeline/nudge-selection :show-id show-id
                  :delta-beats (if shift? 0.25 1.0)}
       :consumed? true}

      :else nil)))
