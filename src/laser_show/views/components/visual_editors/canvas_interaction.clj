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
   4. Mouse handlers call render! at once with the new interaction state.
      Without :pump? they dispatch the callbacks' events at once too; with
      it a drag's events wait for the next pulse, and a live edit
      (events.live-edits) goes to the live store instead of the pipeline
      until the press ends (the :pump? option). The callbacks get the shown
      value: the drag's preview while there is one, else :value.
   5. A drag with an undo transaction is one press (reactivity plan 16,
      gesture/capture!): its id goes on the begin, on every event its press,
      moves and release send, and on its commit, so they are one undo step
      and nothing else joins it. Every end of a press goes through
      press-end's table: release, the canvas's blur, its window's, a menu
      and the canvas going send the last value, then commit, then settle
      (keep showing that value until app state brings it, or settle-ns; a
      canvas without a running pump drops it at once); Escape aborts
      that press only; a press history has closed (:sealed) just ends.
   6. A context menu asked for during a press ends the press first (5)."
  (:require [cljfx.api :as fx]
            [clojure.tools.logging :as log]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.keys :as keys])
  (:import [javafx.animation AnimationTimer]
           [javafx.event EventHandler]
           [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.control Labeled]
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

(defn- tagged
  [dispatch-value interaction-type gesture-id]
  (let [tag-fn (cond-> identity
                 interaction-type (comp #(assoc % :interaction/type interaction-type))
                 gesture-id (comp #(assoc % :history/gesture-id gesture-id)))]
    (cond
      (nil? dispatch-value) []
      (sequential? dispatch-value) (mapv tag-fn dispatch-value)
      :else [(tag-fn dispatch-value)])))

(defn- dispatch-result!
  ([dispatch-value] (dispatch-result! dispatch-value nil nil))
  ([dispatch-value interaction-type] (dispatch-result! dispatch-value interaction-type nil))
  ([dispatch-value interaction-type gesture-id]
   (run! events/dispatch! (tagged dispatch-value interaction-type gesture-id))))

(defn- interaction-atom
  [^Canvas canvas]
  (:interaction (.getUserData canvas)))

(defn- get-drag-state
  [^Canvas canvas]
  (some-> (interaction-atom canvas) deref))

(defn- extract-event-info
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
  [^Canvas canvas updates]
  (when-let [a (interaction-atom canvas)]
    (swap! a merge updates)))

(def ^:private unpainted-keys
  [:mouse-over? :modifiers :pump :held])

(defn- settling?
  [drag-state]
  (some? (get-in drag-state [:pump :settle-until])))

(defonce ^:private !previews
  (atom {}))

(defn- publish-preview!
  [readout-key drag-state render-value]
  (when readout-key
    (if (or (:dragging? drag-state) (settling? drag-state))
      (when-not (= render-value (get @!previews readout-key))
        (swap! !previews assoc readout-key render-value))
      (when (contains? @!previews readout-key)
        (swap! !previews dissoc readout-key)))))

(defn- redraw-readout!
  [^Labeled label _snapshot {:keys [readout-key value text-fn]}]
  (let [shown (get @!previews readout-key value)
        props (.getProperties label)]
    (when-not (identical? shown (.get props ::shown))
      (.put props ::shown shown)
      (clock-view/set-text! label (text-fn shown)))))

(defn live-readout
  "A label of (text-fn value), which while the canvas given readout-key
   as its :readout-key is dragged, or settles after a drag, shows
   (text-fn its preview) instead: the value the drag sets before app state
   has it. It looks each pulse and formats only when what it shows
   changed. text-fn is a var, so equal props compare equal. Other props go
   to the label."
  [{:keys [readout-key value text-fn] :as props}]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-readout!
   :every-ms 16
   :sample-every-interval? true
   :desc (merge {:fx/type :label
                 :text (text-fn value)
                 :user-data {:readout-key readout-key :value value :text-fn text-fn}}
                (dissoc props :readout-key :value :text-fn :fx/context))})

(defn- paint!
  [^Canvas canvas {:keys [render! value draw-key readout-key] :as paint-props} drag-state]
  (when render!
    (let [render-value (or (:preview-value drag-state) value)
          props (.getProperties canvas)
          k [render-value (apply dissoc drag-state unpainted-keys) draw-key]]
      (publish-preview! readout-key drag-state render-value)
      (when-not (and (contains? paint-props :draw-key) (= k (.get props ::drawn)))
        (.put props ::drawn k)
        (render! canvas render-value drag-state)))))

(defn- merge-and-render!
  [^Canvas canvas paint-props drag-state updates]
  (let [new-drag (merge drag-state updates)]
    (when (not= new-drag drag-state)
      (update-drag-state! canvas new-drag)
      (paint! canvas paint-props new-drag))))

(def ^:private edit-key-codes
  {:left KeyCode/LEFT :right KeyCode/RIGHT :up KeyCode/UP :down KeyCode/DOWN
   :tab KeyCode/TAB :escape KeyCode/ESCAPE})

(defn- set-key-claims! [^Canvas canvas {:keys [on-key claimed-keys value]}]
  (keys/set-key-claim-predicate!
   canvas
   (when on-key
     (or claimed-keys
         (fn [id]
           (when-let [code (get edit-key-codes id)]
             (:consumed? (on-key code false value (get-drag-state canvas)))))))))

(def ^:private no-drag
  {:dragging? false :drag-id nil :preview-value nil :gesture-id nil :held nil :pump nil})

(defn- caught-up?
  [{:keys [value]} drag-state]
  (let [{:keys [settle-from]} (:pump drag-state)
        preview (:preview-value drag-state)]
    (or (nil? preview) (= value preview) (not= value settle-from))))

(defn- source-id
  [^Canvas canvas]
  [:canvas (:canvas-id (.getUserData canvas))])

(declare stop-pump!)

(defn- settle-ended!
  [^Canvas canvas]
  (stop-pump! canvas)
  (live-edits/release! (source-id canvas))
  (update-drag-state! canvas no-drag))

(defn- draw-interactive-canvas!
  [^Canvas canvas props]
  (.put (.getProperties canvas) ::props props)
  (when-let [drag-state (get-drag-state canvas)]
    (if (and (settling? drag-state) (caught-up? props drag-state)
             (not (live-edits/live-entry? (source-id canvas))))
      (do (settle-ended! canvas)
          (paint! canvas props (get-drag-state canvas)))
      (paint! canvas props drag-state))))

(defn- redraw-stored!
  [^Canvas canvas]
  (when-let [props (.get (.getProperties canvas) ::props)]
    (draw-interactive-canvas! canvas props)))

(def ^:private keep-open-ns
  (* 5000 1000000))

(def ^:private settle-ns
  (* 2000 1000000))

(defonce ^:private !pumps
  (atom 0))

(defn running-pumps
  "How many canvases have a drag pump running (for tests: it stops when
   the press ends and its value has settled, whatever ends it)."
  []
  @!pumps)

(defn- pump-of [^Canvas canvas] (:pump (get-drag-state canvas)))

(defn- update-pump!
  [^Canvas canvas f & args]
  (when-let [a (interaction-atom canvas)]
    (swap! a #(apply update % :pump f args))))

(defn- send-pending!
  [^Canvas canvas]
  (let [{:keys [pump gesture-id]} (get-drag-state canvas)
        pending (:pending pump)]
    (when pending
      (let [evs (tagged (:dispatch pending) :drag gesture-id)
            live (filterv live-edits/live-event? evs)]
        (update-pump! canvas #(cond-> (dissoc % :pending) (seq live) (assoc :live live)))
        (when (and (empty? live) (contains? pending :held-after))
          (update-drag-state! canvas {:held (:held-after pending)}))
        (when (seq live)
          (live-edits/put! (source-id canvas) live))
        (run! events/dispatch! (remove live-edits/live-event? evs))))))

(defn- send-final!
  [^Canvas canvas]
  (let [{:keys [pump gesture-id]} (get-drag-state canvas)
        {:keys [pending live]} pump
        evs (if pending (tagged (:dispatch pending) :drag gesture-id) live)
        newer-live (when pending (filterv live-edits/live-event? evs))]
    (when (seq newer-live)
      (live-edits/put! (source-id canvas) newer-live))
    (update-pump! canvas dissoc :pending :live)
    (run! events/dispatch! evs)))

(defn- stop-pump!
  [^Canvas canvas]
  (when-let [^AnimationTimer timer (.remove (.getProperties canvas) ::pump)]
    (.stop timer)
    (swap! !pumps dec)))

(defn- press-end
  [reason]
  (case reason
    (:release :blur :window-blur :detach :dispose :menu :replaced) {:send-final? true :commit? true :settle? true}
    :abort {:abort? true}
    :sealed {}))

(defn- finish-press!
  [^Canvas canvas reason gesture-id]
  (let [{:keys [send-final? commit? abort? settle?]} (press-end reason)
        tx {:source-id (source-id canvas) :history/gesture-id gesture-id}]
    (when send-final?
      (send-final! canvas))
    (when (and commit? gesture-id)
      (events/dispatch! (assoc tx :event/type :history/commit-transaction)))
    (when (and abort? gesture-id)
      (events/dispatch! (assoc tx :event/type :history/abort-transaction)))
    (if (and settle? (.containsKey (.getProperties canvas) ::pump))
      (let [value (:value (.get (.getProperties canvas) ::props))]
        (update-drag-state! canvas {:dragging? false :drag-id nil :gesture-id nil :held nil
                                    :pump {:settle-from value :settle-until (+ (System/nanoTime) (long settle-ns))}}))
      (do (stop-pump! canvas)
          (live-edits/release! (source-id canvas))
          (update-drag-state! canvas no-drag)))
    (redraw-stored! canvas)))

(defn- press-ended!
  [^Canvas canvas {:keys [gesture-id]} reason]
  (finish-press! canvas reason gesture-id))

(defn- end-press!
  [^Canvas canvas reason]
  (if-let [id (:gesture-id (gesture/capture canvas))]
    (gesture/finish! canvas id reason)
    (when (:dragging? (get-drag-state canvas))
      (finish-press! canvas reason nil))))

(defn- gesture-open?
  [gesture-id]
  (and (some? gesture-id) (= gesture-id (history/gesture-id (:history (state/get-raw-state))))))

(defn- pump-pulse!
  [^Canvas canvas now]
  (let [{:keys [settle-until] :as pump} (pump-of canvas)
        src (source-id canvas)]
    (if settle-until
      (when (or (> (long now) (long settle-until))
                (and (not (live-edits/live-entry? src))
                     (caught-up? (.get (.getProperties canvas) ::props) (get-drag-state canvas))))
        (settle-ended! canvas)
        (redraw-stored! canvas))
      (do
        (send-pending! canvas)
        (let [{:keys [pump gesture-id]} (get-drag-state canvas)
              {:keys [live seen-open? moved? kept-open-at]} pump
              entry? (contains? (live-edits/entries) src)
              open? (live-edits/live-entry? src)]
          (cond
            (and (seq live) open?) (when-not seen-open? (update-pump! canvas assoc :seen-open? true))
            (and (seq live) seen-open? (not entry?) (gesture-open? gesture-id)) (end-press! canvas :abort)
            (and (seq live) seen-open?) (end-press! canvas :sealed)
            (and (empty? live) entry? (not open?)) (live-edits/release! src))
          (when (and moved? gesture-id (>= (- (long now) (long kept-open-at)) (long keep-open-ns)))
            (update-pump! canvas assoc :moved? false :kept-open-at now)
            (events/dispatch! {:event/type :history/keep-gesture-open :history/gesture-id gesture-id})))))))

(defn- start-pump!
  [^Canvas canvas]
  (stop-pump! canvas)
  (let [timer (proxy [AnimationTimer] []
                (handle [now]
                  (try
                    (pump-pulse! canvas now)
                    (catch Throwable t
                      (log/warn t "A canvas's drag pump failed; it stops, and the drag sends at its end")
                      (stop-pump! canvas)
                      (live-edits/release! (source-id canvas))))))]
    (update-pump! canvas (constantly {:kept-open-at (System/nanoTime) :moved? false}))
    (.put (.getProperties canvas) ::pump timer)
    (swap! !pumps inc)
    (.start timer)))

(defn- menu-item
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

   Mouse interaction opts (all receive the shown value: a drag's preview
   while there is one, else :value, the props'). The drag-info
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
                         The press the canvas began ends first (ns docstring, 5 and 6).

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
   payload with dd/read-payload during the call, and keep only
   plain data. The canvas accepts COPY only, and redraws only when
   :drag-updates change the interaction state:
     :on-drag-over     - (fn [mx my ^DragEvent e value drag-info])
                         Returns {:accept? bool :drag-updates map}
     :on-drag-exited   - (fn [value drag-info]) Returns {:drag-updates map}
     :on-drag-dropped  - (fn [mx my ^DragEvent e value drag-info])
                         Returns {:dispatch event(s) :drag-updates map}; the
                         drop completes when :dispatch is non-nil

   Optional:
     :readout-key            - while dragged, publish the shown value under
                               this key for a live-readout with the same
                               :readout-key
     :pump?                  - send a drag's :dispatch at most once per pulse:
                               each drag's result replaces the pending one
                               (a result without :dispatch keeps it), an
                               AnimationTimer sends it, and release, an
                               arrow key's edit, blur, detach and dispose
                               send it first; Esc drops it. A moving drag
                               renews its press (:history/keep-gesture-open)
                               every keep-open-ns, and an Escape on-key
                               doesn't consume cancels the drag. A live
                               edit (events.live-edits/live-event?) goes to
                               the live store instead of the pipeline until
                               the press ends, and the store keeps it until
                               the commit lands; it is live only with
                               :history-transaction? (a gesture id). A
                               press whose entry the render dropped is
                               aborted. After the press the canvas and its
                               live-readout keep showing the last value
                               until new props bring it, or settle-ns.
                               Without it every drag event dispatches at
                               once. An on-drag result's
                               :held-after becomes drag-info's :held once
                               the pump has sent that result: the item's
                               value as app state then holds it, for events
                               that name an item by its value.
     :draw-key               - data: everything render! reads but :value and
                               the interaction state (sizes, flags, colours
                               given as props). With it the canvas draws only
                               when [shown value, interaction state, draw-key]
                               changed since its last draw; without it, on
                               every render as well as on each input.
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
  [{:keys [width height value render! draw-key
           on-press on-drag on-release on-hover on-key on-exit on-scroll on-context-menu
           on-drag-over on-drag-exited on-drag-dropped
           initial-drag-state history-transaction? claimed-keys
           cursor focus-traversable? id style-class managed pump? readout-key]
    :or {cursor "crosshair"
         history-transaction? true}
    :as opts}]
  (let [paint-props (cond-> {:render! render! :value value :readout-key readout-key}
                      (contains? opts :draw-key) (assoc :draw-key draw-key))
        shown (fn [drag-state] (or (:preview-value drag-state) value))]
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
                     (draw-interactive-canvas! canvas paint-props)))
     :on-deleted (fn [^Canvas canvas] (end-press! canvas :dispose))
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
                    (set-key-claims! canvas {:on-key on-key :claimed-keys claimed-keys :value value})
                    (draw-interactive-canvas! canvas paint-props))

            :on-mouse-pressed
            (fn [e]
              (let [{:keys [canvas drag-state x y button modifiers]} (extract-event-info e)]
                (when (.isFocusTraversable canvas)
                  (.requestFocus canvas)
                  (.consume ^MouseEvent e))
                (when-let [result (and on-press (on-press x y button (shown drag-state) (assoc drag-state :modifiers modifiers)))]
                  (let [press-id (when (and (:drag-start result) history-transaction?)
                                   (:gesture-id (gesture/capture! canvas {:source-id (source-id canvas)}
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
                                         :source-id (source-id canvas)
                                         :history/gesture-id press-id}))
                    (update-drag-state! canvas new-drag)
                    (when (and pump? (:drag-start result))
                      (start-pump! canvas))
                    (dispatch-result! (:dispatch result) :start (:gesture-id new-drag))
                    (paint! canvas paint-props new-drag)))))

            :on-mouse-dragged
            (fn [e]
              (let [{:keys [canvas drag-state x y modifiers]} (extract-event-info e)]
                (when-let [result (and on-drag
                                       (:dragging? drag-state)
                                       (on-drag x y (shown drag-state) (assoc drag-state :modifiers modifiers)))]
                  (let [new-drag (cond-> drag-state
                                   (contains? result :drag-id) (assoc :drag-id (:drag-id result))
                                   (:preview-value result) (assoc :preview-value (:preview-value result))
                                   (:drag-updates result) (merge (:drag-updates result))
                                   pump? (assoc-in [:pump :moved?] true)
                                   (and pump? (:dispatch result)) (assoc-in [:pump :pending] (select-keys result [:dispatch :held-after])))]
                    (update-drag-state! canvas new-drag)
                    (when-not pump?
                      (dispatch-result! (:dispatch result) :drag (:gesture-id drag-state)))
                    (paint! canvas paint-props new-drag)))))

            :on-mouse-released
            (fn [^MouseEvent e]
              (send-final! (.getSource e))
              (let [{:keys [canvas drag-state modifiers]} (extract-event-info e)
                    result (when (and on-release (:dragging? drag-state))
                             (on-release (shown drag-state) (assoc drag-state :modifiers modifiers)))]
                (dispatch-result! (:dispatch result) :stop (:gesture-id drag-state))
                (end-press! canvas :release)))

            :on-mouse-moved
            (fn [e]
              (let [{:keys [canvas drag-state x y]} (extract-event-info e)]
                (when-let [result (and on-hover (on-hover x y (shown drag-state) drag-state))]
                  (let [new-hover (:hover-id result)
                        old-hover (:hover-id drag-state)]
                    (when (not= new-hover old-hover)
                      (let [new-drag (assoc drag-state :hover-id new-hover)]
                        (update-drag-state! canvas new-drag)
                        (paint! canvas paint-props new-drag)))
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
                    new-drag (cond-> (assoc drag-state :hover-id nil :mouse-over? false)
                               (not (:dragging? drag-state)) (assoc :preview-value nil))]
                (update-drag-state! canvas new-drag)
                (when on-exit (on-exit value new-drag))
                (paint! canvas paint-props new-drag)))

            :on-key-pressed
            (fn [e]
              (let [{:keys [canvas drag-state key-code shift? modifiers]} (extract-event-info e)]
                (when-let [result (let [r (and on-key (on-key key-code shift? (shown drag-state) (assoc drag-state :modifiers modifiers)))]
                                    (if (and pump? (:dragging? drag-state) (= KeyCode/ESCAPE key-code) (not (:consumed? r)))
                                      (assoc r :cancel-drag? true :consumed? true)
                                      r))]
                  (when (and (:dispatch result) (not (:cancel-drag? result)))
                    (send-final! canvas))
                  (when (:drag-updates result)
                    (update-drag-state! canvas (:drag-updates result)))
                  (when (:cancel-drag? result)
                    (end-press! canvas :abort))
                  (dispatch-result! (:dispatch result))
                  (paint! canvas paint-props (get-drag-state canvas))
                  (when (:consumed? result)
                    (.consume e)))))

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
            id (assoc :id id)
            style-class (assoc :style-class style-class)

            on-context-menu
            (assoc :on-context-menu-requested
                   (fn [^ContextMenuEvent e]
                     (let [canvas ^Canvas (.getSource e)
                           drag-state (or (get-drag-state canvas) {})
                           result (on-context-menu (.getX e) (.getY e) value drag-state)]
                       (end-press! canvas :menu)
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
                       (merge-and-render! canvas paint-props drag-state drag-updates)
                       (.consume e))))

            on-drag-exited
            (assoc :on-drag-exited
                   (fn [^DragEvent e]
                     (let [{:keys [canvas drag-state]} (extract-event-info e)
                           {:keys [drag-updates]} (on-drag-exited value drag-state)]
                       (merge-and-render! canvas paint-props drag-state drag-updates)
                       (.consume e))))

            on-drag-dropped
            (assoc :on-drag-dropped
                   (fn [^DragEvent e]
                     (let [{:keys [canvas drag-state x y]} (extract-event-info e)
                           {:keys [dispatch drag-updates]} (on-drag-dropped x y e value drag-state)]
                       (dispatch-result! dispatch)
                       (.setDropCompleted e (some? dispatch))
                       (merge-and-render! canvas paint-props drag-state drag-updates)
                       (.consume e)))))}))
