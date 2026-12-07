(ns laser-show.views.components.visual-editors.canvas-interaction
  "Shared canvas interaction infrastructure for visual editor canvases.

   Provides `interactive-canvas` — wraps common mouse/keyboard handling,
   drag state management, and render orchestration.

   1. Canvas node is reused across renders, using :draw prop for declarative redraws.
   2. Does NOT maintain internal value state — renders whatever :value is in props
      (or the :preview-value of a drag in progress).
   3. Interaction state (drag, hover, preview, the press of the drag) is
      view-local: an atom in the Canvas userData, read and written
      synchronously on the FX thread. It never goes through the event queue,
      so the next mouse event always sees the previous one's state.
   4. Mouse handlers dispatch the callbacks' events and call render!
      immediately with the new interaction state.
   5. A drag with an undo transaction is one press (reactivity plan 16,
      gesture/capture!): its id goes on the begin, on every event its press,
      moves and release send, and on its commit, so they are one undo step
      and nothing else joins it. Escape aborts that press only; the canvas's
      blur, its window's, or the canvas going commit what was already sent and
      drop the preview, sending nothing more."
  (:require [cljfx.api :as fx]
            [laser-show.events.core :as events]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.keys :as keys])
  (:import [javafx.event EventHandler]
           [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.paint Paint]
           [javafx.scene.control ContextMenu MenuItem SeparatorMenuItem]
           [javafx.scene.input ContextMenuEvent DragEvent KeyEvent KeyCode MouseEvent ScrollEvent TransferMode]))

(defn draw-background!
  "The whole canvas, width × height, filled with fill."
  [^GraphicsContext gc width height ^Paint fill]
  (.setFill gc fill)
  (.fillRect gc 0 0 width height))

(defn draw-handle!
  "A round handle at x, y: a glow 3 px past radius (none while glow is nil),
   the disc in fill, and its ring, ring-width wide, in ring."
  [^GraphicsContext gc x y radius glow ^Paint fill ^Paint ring ring-width]
  (when glow
    (.setFill gc ^Paint glow)
    (.fillOval gc (- x radius 3) (- y radius 3) (* 2 (+ radius 3)) (* 2 (+ radius 3))))
  (.setFill gc fill)
  (.fillOval gc (- x radius) (- y radius) (* 2 radius) (* 2 radius))
  (.setStroke gc ring)
  (.setLineWidth gc ring-width)
  (.strokeOval gc (- x radius) (- y radius) (* 2 radius) (* 2 radius)))

(defn nearest-within
  "The x in xs whose (dist x) is least and under threshold, the first of
   equal ones (as sort-by then first); nil for none. dist may return nil
   for an x it can't place."
  [threshold dist xs]
  (first (reduce (fn [[_ best :as acc] x]
                   (let [d (dist x)]
                     (if (and d (< d threshold) (or (nil? best) (< d best))) [x d] acc)))
                 nil xs)))

(defn- dispatch-result!
  "Dispatch event maps from a callback result.
   Supports single map or vector of maps.
   Tags each event with :interaction/type when provided, and with the
   drag's press (:history/gesture-id) when it has one."
  ([dispatch-value] (dispatch-result! dispatch-value nil nil))
  ([dispatch-value interaction-type] (dispatch-result! dispatch-value interaction-type nil))
  ([dispatch-value interaction-type gesture-id]
   (when dispatch-value
     (let [tag-fn (cond-> identity
                    interaction-type (comp #(assoc % :interaction/type interaction-type))
                    gesture-id (comp #(assoc % :history/gesture-id gesture-id)))]
       (if (sequential? dispatch-value)
         (run! (comp events/dispatch! tag-fn) dispatch-value)
         (events/dispatch! (tag-fn dispatch-value)))))))

(defn- interaction-atom
  "The canvas's interaction atom (set up in :on-created), or nil."
  [^Canvas canvas]
  (:interaction (.getUserData canvas)))

(defn- get-drag-state
  "Current interaction state of a canvas."
  [^Canvas canvas]
  (some-> (interaction-atom canvas) deref))

(defn- extract-event-info
  "Extracts common information from a JavaFX canvas interaction event into a hashmap."
  [^javafx.event.Event e]
  (let [canvas ^Canvas (.getSource e)
        canvas-id (:canvas-id (.getUserData canvas))
        drag-state (or (get-drag-state canvas) {})]
    (cond-> {:e e
             :canvas canvas
             :canvas-id canvas-id
             :drag-state drag-state}
      (instance? MouseEvent e)
      (assoc :x (.getX ^MouseEvent e)
             :y (.getY ^MouseEvent e)
             :button (.getButton ^MouseEvent e)
             :modifiers {:shift? (.isShiftDown ^MouseEvent e)
                         :shortcut? (.isShortcutDown ^MouseEvent e)
                         :alt? (.isAltDown ^MouseEvent e)})

      (instance? KeyEvent e)
      (assoc :key-code (.getCode ^KeyEvent e)
             :shift? (.isShiftDown ^KeyEvent e)
             :modifiers {:shift? (.isShiftDown ^KeyEvent e)
                         :shortcut? (.isShortcutDown ^KeyEvent e)
                         :alt? (.isAltDown ^KeyEvent e)})

      (instance? ScrollEvent e)
      (assoc :x (.getX ^ScrollEvent e)
             :y (.getY ^ScrollEvent e)
             :delta-x (.getDeltaX ^ScrollEvent e)
             :delta-y (.getDeltaY ^ScrollEvent e)
             :alt? (.isAltDown ^ScrollEvent e)
             :control? (or (.isControlDown ^ScrollEvent e)
                           (.isShortcutDown ^ScrollEvent e))
             :shift? (.isShiftDown ^ScrollEvent e))

      (instance? DragEvent e)
      (assoc :x (.getX ^DragEvent e)
             :y (.getY ^DragEvent e)))))

(defn- update-drag-state!
  "Merge updates into the canvas's interaction state (FX thread, synchronous)."
  [^Canvas canvas updates]
  (when-let [a (interaction-atom canvas)]
    (swap! a merge updates)))

(defn- merge-and-render!
  "Merge updates into the interaction state; redraw only when that changed it."
  [^Canvas canvas render! value drag-state updates]
  (let [new-drag (merge drag-state updates)]
    (when (not= new-drag drag-state)
      (update-drag-state! canvas new-drag)
      (render! canvas (or (:preview-value new-drag) value) new-drag))))

(def ^:private edit-key-codes
  {:left KeyCode/LEFT :right KeyCode/RIGHT :up KeyCode/UP :down KeyCode/DOWN
   :tab KeyCode/TAB :escape KeyCode/ESCAPE})

(defn- set-key-claims! [^Canvas canvas {:keys [on-key claimed-keys value]}]
  (keys/set-key-claim-predicate!
   canvas
   (when on-key
     (or claimed-keys
         ;; on-key describes the edit; only the actual key handler applies it.
         ;; Ask it with the current selection/drag state: a read-only hue
         ;; takes no arrows; the safety canvas takes Escape only in a drag.
         (fn [id]
           (when-let [code (get edit-key-codes id)]
             (:consumed? (on-key code false value (get-drag-state canvas)))))))))

(defn- draw-interactive-canvas!
  "Called on every render cycle via cljfx Canvas :draw prop. Triggers render! callback."
  [^Canvas canvas props]
  (.put (.getProperties canvas) ::props props)
  (let [{:keys [render! value]} props
        drag-state (get-drag-state canvas)]
    (when render!
      (let [render-value (or (:preview-value drag-state) value)]
        (render! canvas render-value drag-state)))))

(def ^:private no-drag
  {:dragging? false :drag-id nil :preview-value nil :gesture-id nil})

(defn- press-ended!
  "The canvas's press ended (gesture/finish!): released, it commits (after
   the release's edits); aborted (Escape), it aborts; interrupted (the
   canvas's blur, its window's, its leaving or going), it commits what was
   sent, drops the drag and its preview, and draws the canvas again from
   its last props, sending nothing more."
  [^Canvas canvas {:keys [gesture-id address]} reason]
  (let [{:keys [source-id]} address]
    (if (= :abort reason)
      (events/dispatch! {:event/type :history/abort-transaction :source-id source-id :history/gesture-id gesture-id})
      (do
        (when-not (= :release reason)
          (update-drag-state! canvas no-drag)
          (when-let [props (.get (.getProperties canvas) ::props)]
            (draw-interactive-canvas! canvas props)))
        (events/dispatch! {:event/type :history/commit-transaction :source-id source-id :history/gesture-id gesture-id})))))

(defn- end-press-for-menu!
  "The press the canvas began ends before its menu shows: a captured press
   as an interruption ends it (press-ended!), one with no undo transaction
   by dropping its drag, so a release that does come sends nothing."
  [^Canvas canvas]
  (if (gesture/capture canvas)
    (gesture/finish! canvas nil :menu)
    (when (:dragging? (get-drag-state canvas))
      (update-drag-state! canvas no-drag)
      (when-let [props (.get (.getProperties canvas) ::props)]
        (draw-interactive-canvas! canvas props)))))

(defn- menu-item
  "A MenuItem for one of :on-context-menu's entries: :separator, or
   {:id :text :event :disable?}, which dispatches its event map."
  ^MenuItem [entry]
  (if (= :separator entry)
    (SeparatorMenuItem.)
    (let [{:keys [id text event disable?]} entry
          item (MenuItem. (str text))]
      (when id (.setId item (name id)))
      (.setDisable item (boolean disable?))
      (.setOnAction item (reify EventHandler
                           (handle [_ _e] (events/dispatch! event))))
      item)))

(defn- show-menu!
  "Show menu's entries at the request's screen point, in place of the
   canvas's last menu."
  [^Canvas canvas ^ContextMenuEvent e menu-id entries]
  (let [props (.getProperties canvas)]
    (when-let [^ContextMenu old (.get props ::menu)]
      (.hide old))
    (let [menu (ContextMenu.)]
      (when menu-id (.setId menu (name menu-id)))
      (.addAll (.getItems menu) ^java.util.Collection (mapv menu-item entries))
      (.put props ::menu menu)
      (.show menu canvas (.getScreenX e) (.getScreenY e)))))

(defn interactive-canvas
  "Creates an interactive canvas with standardized mouse/keyboard handling.
   Interaction state lives in a view-local atom (see the ns docstring).

   Required opts:
     :width            - canvas width in pixels
     :height           - canvas height in pixels
     :value            - CURRENT value to render (passed from props)
     :render!          - (fn [^Canvas canvas value drag-info]) draws the canvas

   Mouse interaction opts (all receive 'value' from props). The drag-info
   passed to on-press, on-drag, on-release and on-key also carries
   :modifiers {:shift? :shortcut? :alt?} for the current event.
     :on-press         - (fn [mx my button value drag-info])
                         Returns map with keys:
                           :drag-start  - truthy to begin drag behavior
                           :drag-id     - id of what is being dragged
                           :dispatch    - event map or vector of event maps
                           :drag-updates - map of extra keys to merge into drag-info
                           :preview-value - immediate local value to render
                           :transaction-label - undo label for the drag
     :on-drag          - (fn [mx my value drag-info])
                         Returns map with keys:
                           :drag-id     - updated drag id
                           :dispatch    - event map or vector of event maps
                           :drag-updates - extra keys to merge into drag-info
                           :preview-value - immediate local value to render during drag
     :on-release       - (fn [value drag-info])
                         Returns map with :dispatch
     :on-hover         - (fn [mx my value drag-info])
                         Returns map with keys:
                           :hover-id    - id of hovered element
                           :cursor      - cursor CSS string
     :on-exit          - (fn [value drag-info])
     :on-context-menu  - (fn [mx my value drag-info]) for a menu asked for
                         (right-click, Control-click on macOS)
                         Returns nil for no menu, or a map with keys:
                           :dispatch    - event map or vector, sent first
                           :menu        - entries: {:id :text :event :disable?}
                                          or :separator; each item dispatches
                                          its :event
                           :menu-id     - the ContextMenu's id
                         The press the canvas began ends first (ns docstring, 6).

   Keyboard interaction opts:
     :claimed-keys     - full set of bare keys to keep (e.g. the timeline). Without a set,
                         :on-key's :consumed? decides for arrows, Tab and Escape; it must be pure.
     :on-key           - (fn [^KeyCode key-code shift? value drag-info])
                         Returns map with keys:
                           :dispatch    - event map
                           :consumed?   - whether to consume event
                           :drag-updates - extra keys merge
                           :cancel-drag? - end the drag without committing:
                                           clears the preview and aborts the
                                           drag's press (its undo transaction)

   Drag-and-drop target opts (drops from other nodes, not mouse drags on the
   canvas; attached only when given). Each receives the DragEvent: read its
   payload with drag-drop-cell/read-payload during the call, and keep only
   plain data. The canvas accepts COPY only, and redraws only when
   :drag-updates change the interaction state:
     :on-drag-over     - (fn [mx my ^DragEvent e value drag-info])
                         Returns {:accept? bool :drag-updates map}
     :on-drag-exited   - (fn [value drag-info]) Returns {:drag-updates map}
     :on-drag-dropped  - (fn [mx my ^DragEvent e value drag-info])
                         Returns {:dispatch event(s) :drag-updates map}; the
                         drop completes when :dispatch is non-nil

   Optional:
     :on-scroll              - (fn [{:keys [delta-x delta-y x y alt? control? shift? value drag-state]}])
                               Returns map with :dispatch, optional :consumed? boolean
     :initial-drag-state     - extra keys for initial drag state map
     :cursor                 - default cursor CSS value (default \"crosshair\")
     :focus-traversable?     - enable focus traversal
     :managed                - JavaFX managed flag (default true); false keeps
                               the canvas out of its parent's layout
     :history-transaction?   - make each drag one press, one undo step
                               (:history/begin-transaction on press, every
                               event of the drag tagged with the press's
                               :history/gesture-id, commit on release).
                               Default true. Pass false when the canvas
                               commits one edit on release itself."
  [{:keys [width height value render!
           on-press on-drag on-release on-hover on-key on-exit on-scroll on-context-menu
           on-drag-over on-drag-exited on-drag-dropped
           initial-drag-state history-transaction? claimed-keys
           cursor focus-traversable? id style-class managed]
    :or {cursor "crosshair"
         value nil
         history-transaction? true}}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [^Canvas canvas]
                 (let [canvas-id (keyword (gensym "canvas-"))]
                   (.setUserData canvas {:canvas-id canvas-id
                                         :interaction (atom (merge {:dragging?     false
                                                                    :hover-id      nil
                                                                    :mouse-over?   false
                                                                    :drag-id       nil
                                                                    :preview-value nil
                                                                    :gesture-id    nil}
                                                                   initial-drag-state))})
                   (draw-interactive-canvas! canvas {:render! render! :value value})))
   ;; The canvas going ends its press: what it sent is committed
   :on-deleted (fn [canvas] (gesture/finish! canvas nil :dispose))
   :desc (cond->
          {:fx/type :canvas
          :managed (if (some? managed) managed true)
          :width width
          :height height
          :style (str "-fx-cursor: " cursor ";")
          :focus-traversable (let [has-keyboard? (some? on-key)]
                               (if (some? focus-traversable?)
                                 focus-traversable?
                                 has-keyboard?))
          :draw (fn [^Canvas canvas]
                  ;; :draw receives this render's props even when the node is
                  ;; reused: the ones it draws and claims keys with, never the
                  ;; whole map, which has the context cljfx gave this
                  ;; component (reactivity plan 33)
                  (set-key-claims! canvas {:on-key on-key :claimed-keys claimed-keys :value value})
                  (draw-interactive-canvas! canvas {:render! render! :value value}))

          :on-mouse-pressed
          (fn [e]
            (let [{:keys [canvas canvas-id drag-state x y button modifiers]} (extract-event-info e)]
              (when (.isFocusTraversable canvas)
                (.requestFocus canvas)
                ;; Don't let the press bubble to an enclosing ScrollPane,
                ;; which would take the keyboard focus back from the canvas
                (.consume ^MouseEvent e))
              (when-let [result (and on-press (on-press x y button value (assoc drag-state :modifiers modifiers)))]
                (let [press-id (when (and (:drag-start result) history-transaction?)
                                 ;; A new press: one undo step, its own id (an
                                 ;; earlier press still held ends first)
                                 (:gesture-id (gesture/capture! canvas {:source-id [:canvas canvas-id]}
                                                                #(press-ended! canvas %1 %2))))
                      drag-state (or (get-drag-state canvas) drag-state)
                      new-drag (cond-> drag-state
                                 (:drag-start result) (assoc :dragging? true :drag-id (:drag-id result))
                                 (contains? result :preview-value) (assoc :preview-value (:preview-value result))
                                 (:drag-updates result) (merge (:drag-updates result))
                                 press-id (assoc :gesture-id press-id))]
                  (when press-id
                    (events/dispatch! {:event/type :history/begin-transaction
                                       :label (or (:transaction-label result) "Canvas Edit")
                                       :source-id [:canvas canvas-id]
                                       :history/gesture-id press-id}))
                  (update-drag-state! canvas new-drag)
                  (dispatch-result! (:dispatch result) :start (:gesture-id new-drag))
                  (render! canvas (or (:preview-value new-drag) value) new-drag)))))

          :on-mouse-dragged
          (fn [e]
            (let [{:keys [canvas drag-state x y modifiers]} (extract-event-info e)]
              (when-let [result (and on-drag
                                     (:dragging? drag-state)
                                     (on-drag x y value (assoc drag-state :modifiers modifiers)))]
                (let [new-drag (cond-> drag-state
                                 (contains? result :drag-id) (assoc :drag-id (:drag-id result))
                                 (:preview-value result) (assoc :preview-value (:preview-value result))
                                 (:drag-updates result) (merge (:drag-updates result)))]
                  (update-drag-state! canvas new-drag)
                  (dispatch-result! (:dispatch result) :drag (:gesture-id drag-state))
                  (render! canvas (or (:preview-value new-drag) value) new-drag)))))

          :on-mouse-released
          (fn [e]
            (let [{:keys [canvas drag-state modifiers]} (extract-event-info e)
                  result (when (and on-release (:dragging? drag-state))
                           (on-release value (assoc drag-state :modifiers modifiers)))
                  new-drag (merge drag-state no-drag)]
              ;; Release always ends the press this canvas began, even after
              ;; a click with no drag (TL-13): its edits first, then its commit
              (update-drag-state! canvas new-drag)
              (dispatch-result! (:dispatch result) :stop (:gesture-id drag-state))
              (when-let [press-id (:gesture-id drag-state)]
                (gesture/finish! canvas press-id :release))
              (render! canvas value new-drag)))

          :on-mouse-moved
          (fn [e]
            (let [{:keys [canvas drag-state x y]} (extract-event-info e)]
              (when-let [result (and on-hover (on-hover x y value drag-state))]
                (let [new-hover (:hover-id result)
                      old-hover (:hover-id drag-state)]
                  (when (not= new-hover old-hover)
                    (let [new-drag (assoc drag-state :hover-id new-hover)]
                      (update-drag-state! canvas new-drag)
                      (render! canvas (or (:preview-value new-drag) value) new-drag)))
                  (when-let [c (:cursor result)]
                    (.setStyle canvas (str "-fx-cursor: " c ";")))))))

          :on-mouse-entered
          (fn [e]
            (let [{:keys [canvas drag-state]} (extract-event-info e)
                  new-drag (assoc drag-state :mouse-over? true)]
              (update-drag-state! canvas new-drag)))

          :on-mouse-exited
          (fn [e]
            (let [{:keys [canvas drag-state]} (extract-event-info e)
                  ;; Keep a drag's preview: the mouse may leave mid-drag
                  new-drag (cond-> (assoc drag-state :hover-id nil :mouse-over? false)
                             (not (:dragging? drag-state)) (assoc :preview-value nil))]
              (update-drag-state! canvas new-drag)
              (when on-exit (on-exit value new-drag))
              (render! canvas value new-drag)))

          :on-key-pressed
          (fn [e]
            (let [{:keys [canvas drag-state key-code shift? modifiers]} (extract-event-info e)]
              (when-let [result (and on-key (on-key key-code shift? value (assoc drag-state :modifiers modifiers)))]
                (let [cancel? (:cancel-drag? result)
                      new-drag (cond-> drag-state
                                 (:drag-updates result) (merge (:drag-updates result))
                                 cancel? (merge no-drag))]
                  (when (or (:drag-updates result) cancel?)
                    (update-drag-state! canvas new-drag))
                  ;; Escape aborts this drag's press, and no other
                  (when-let [press-id (and cancel? (:gesture-id drag-state))]
                    (gesture/finish! canvas press-id :abort))
                  (dispatch-result! (:dispatch result))
                  (render! canvas (or (:preview-value new-drag) value) new-drag)
                  (when (:consumed? result)
                    (.consume e))))))

          :on-scroll
          (fn [e]
            (let [info (extract-event-info e)
                  scroll-params (assoc info :value value)]
              (when-let [result (and on-scroll
                                     (try
                                       (on-scroll scroll-params)
                                       (catch clojure.lang.ArityException _
                                         (let [{:keys [delta-x delta-y drag-state]} info]
                                           (on-scroll delta-x delta-y value drag-state)))))]
                (dispatch-result! (:dispatch result))
                (when (:consumed? result)
                  (.consume e)))))}
          ;; cljfx can't set a nil style-class list, and cljfx.dev (the :dev
          ;; alias) rejects a nil :id
          id (assoc :id id)
          style-class (assoc :style-class style-class)

          on-context-menu
          (assoc :on-context-menu-requested
                 (fn [^ContextMenuEvent e]
                   (let [canvas ^Canvas (.getSource e)
                         drag-state (or (get-drag-state canvas) {})
                         result (on-context-menu (.getX e) (.getY e) value drag-state)]
                     (end-press-for-menu! canvas)
                     (when result
                       (dispatch-result! (:dispatch result))
                       (when (seq (:menu result))
                         (show-menu! canvas e (:menu-id result) (:menu result))))
                     (.consume e))))

          on-drag-over
          (assoc :on-drag-over
                 (fn [^DragEvent e]
                   (let [{:keys [canvas drag-state x y]} (extract-event-info e)
                         {:keys [accept? drag-updates]} (on-drag-over x y e value drag-state)]
                     (when accept?
                       (.acceptTransferModes e (into-array TransferMode [TransferMode/COPY])))
                     (merge-and-render! canvas render! value drag-state drag-updates)
                     (.consume e))))

          on-drag-exited
          (assoc :on-drag-exited
                 (fn [^DragEvent e]
                   (let [{:keys [canvas drag-state]} (extract-event-info e)
                         {:keys [drag-updates]} (on-drag-exited value drag-state)]
                     (merge-and-render! canvas render! value drag-state drag-updates)
                     (.consume e))))

          on-drag-dropped
          (assoc :on-drag-dropped
                 (fn [^DragEvent e]
                   (let [{:keys [canvas drag-state x y]} (extract-event-info e)
                         {:keys [dispatch drag-updates]} (on-drag-dropped x y e value drag-state)]
                     (dispatch-result! dispatch)
                     (.setDropCompleted e (some? dispatch))
                     (merge-and-render! canvas render! value drag-state drag-updates)
                     (.consume e)))))})
