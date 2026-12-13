(ns laser-show.views.components.list-dnd
  "Drag and drop for the list. Each setup takes address, a fn giving the list's command
   address (or nil), called when an event comes, since a later render can give the node
   to another list. A drag carries its list and item in the app's private format and
   only its own list takes it; a drop that moves nothing says so (setDropCompleted
   false)."
  (:require
   [laser-show.common.util :as u]
   [laser-show.events.core :as events]
   [laser-show.state.core :as state]
   [laser-show.views.components.drag-drop-cell :as dd])
  (:import
   [javafx.scene Node]
   [javafx.scene.input ClipboardContent DragEvent MouseEvent TransferMode]))

(def ^:private drag-type
  :list-item)

(defn- payload
  [component-id item-id]
  {:component-id component-id :item-id item-id})

(defn drag-content
  "What a list drag of item-id in list component-id puts on its dragboard,
   under the app's private format, not text another app could take."
  ^ClipboardContent [component-id item-id]
  (dd/drag-content drag-type (payload component-id item-id)))

(defn- list-drag?
  [^DragEvent e]
  (dd/has-payload? (.getDragboard e) drag-type))

(defn- own-dragging
  [^DragEvent e component-id ui-state]
  (let [{from :component-id} (dd/read-payload e drag-type #(contains? % :component-id))
        dragging-ids (:dragging-ids ui-state)]
    (when (and (some? from) (= component-id from) (seq dragging-ids))
      dragging-ids)))

(defn- get-ui-state
  [component-id]
  (get-in (state/get-raw-state) [:list-ui component-id]))

(defn- start-drag!
  [component-id item-id items-path]
  (events/dispatch! (u/->map& component-id item-id items-path
                              :event/type :list/start-drag)))

(defn- update-drop-target!
  [component-id target-id drop-position]
  (events/dispatch! (u/->map& component-id target-id drop-position
                              :event/type :list/update-drop-target)))

(defn- handle-drop!
  [{:keys [component-id on-change-event on-change-params items-path]} dragging-ids target-id drop-position]
  (when-let [dragging-ids (seq dragging-ids)]
    (events/dispatch!
     (u/->map& component-id dragging-ids target-id drop-position
               on-change-event on-change-params items-path
               :event/type :list/perform-drop))
    true))

(defn- clear-drag-state!
  [component-id]
  (events/dispatch! {:event/type :list/clear-drag
                     :component-id component-id}))

(defn- on-fx-event
  [f]
  (reify javafx.event.EventHandler
    (handle [_ event] (f event))))

(defonce ^:private current-drop-target-node (atom nil))

(def ^:private ^java.util.Collection drop-indicator-classes
  ["chain-item-drop-before" "chain-item-drop-after"
   "group-header-drop-before" "group-header-drop-into"
   "group-header-drop-after"])

(defn- clear-drop-indicator-classes!
  [^Node node]
  (when node
    (.removeAll (.getStyleClass node) drop-indicator-classes)))

(defn- set-drop-indicator-class!
  [^Node node position group?]
  (let [style-class (.getStyleClass node)]
    (.removeAll style-class drop-indicator-classes)
    (let [class-to-add (cond
                         (and group? (= position :before)) "group-header-drop-before"
                         (and group? (= position :into)) "group-header-drop-into"
                         (and group? (= position :after)) "group-header-drop-after"
                         (= position :before) "chain-item-drop-before"
                         (= position :after) "chain-item-drop-after")]
      (when class-to-add
        (.add style-class class-to-add)))))

(defn setup-drag-source!
  "The drag source handlers on node: a drag starts in the app's format (dd/start-drag!)
   and :list/start-drag; its end clears the styling and sends :list/clear-drag to the
   list it started in."
  [^Node node item-id address]
  (let [dragging-in (atom nil)]
    (.setOnDragDetected node
                        (on-fx-event
                         (fn [^MouseEvent event]
                           (when-let [{:keys [component-id items-path]} (address)]
                             (when (dd/start-drag! node drag-type (payload component-id item-id)
                                                   [TransferMode/MOVE])
                               (reset! dragging-in component-id)
                               (start-drag! component-id item-id items-path)
                               (.add (.getStyleClass node) "chain-item-dragging"))
                             (.consume event)))))
    (.setOnDragDone node
                    (on-fx-event
                     (fn [^DragEvent event]
                       (dd/end-drag! node)
                       (.remove (.getStyleClass node) "chain-item-dragging")
                       (when-let [old-target @current-drop-target-node]
                         (clear-drop-indicator-classes! old-target))
                       (reset! current-drop-target-node nil)
                       (when-let [component-id @dragging-in]
                         (reset! dragging-in nil)
                         (clear-drag-state! component-id))
                       (.consume event))))))

(defn- item-drop-target
  [event address target-id]
  (when (list-drag? event)
    (when-let [{:keys [component-id]} (address)]
      (when-let [dragging-ids (own-dragging event component-id (get-ui-state component-id))]
        (when-not (contains? dragging-ids target-id)
          component-id)))))

(defn- drop-position
  [y height group?]
  (if group?
    (cond
      (< y (* height 0.25)) :before
      (> y (* height 0.75)) :after
      :else :into)
    (if (< y (* height 0.5)) :before :after)))

(defn setup-drag-target!
  "The drag target handlers on node (target-id) for its own list's drags: a group takes
   top 25 % :before, middle 50 % :into, bottom 25 % :after; an item top half :before,
   bottom half :after."
  [^Node node target-id group? address]
  (let [drop-position-atom (atom :before)]
    (.setOnDragOver node
                    (on-fx-event
                     (fn [^DragEvent event]
                       (when-let [component-id (item-drop-target event address target-id)]
                         (.acceptTransferModes event (into-array TransferMode [TransferMode/MOVE]))
                         (let [new-pos (drop-position (.getY event) (.getHeight (.getBoundsInLocal node)) group?)]
                           (when (not= @drop-position-atom new-pos)
                             (reset! drop-position-atom new-pos)
                             (set-drop-indicator-class! node new-pos group?)
                             (update-drop-target! component-id target-id new-pos))))
                       (.consume event))))
    (.setOnDragEntered node
                       (on-fx-event
                        (fn [^DragEvent event]
                          (when-let [component-id (item-drop-target event address target-id)]
                            (when-let [old-target @current-drop-target-node]
                              (when (not= old-target node)
                                (clear-drop-indicator-classes! old-target)))
                            (reset! current-drop-target-node node)
                            (let [initial-pos (if group? :into :before)]
                              (reset! drop-position-atom initial-pos)
                              (set-drop-indicator-class! node initial-pos group?)
                              (update-drop-target! component-id target-id initial-pos)))
                          (.consume event))))
    (.setOnDragExited node
                      (on-fx-event
                       (fn [^DragEvent event]
                         (clear-drop-indicator-classes! node)
                         (.consume event))))
    (.setOnDragDropped node
                       (on-fx-event
                        (fn [^DragEvent event]
                          (when (list-drag? event)
                            (when-let [{:keys [component-id] :as addr} (address)]
                              (let [dragging-ids (own-dragging event component-id (get-ui-state component-id))]
                                (if (or (nil? dragging-ids) (contains? dragging-ids target-id))
                                  (do
                                    (clear-drop-indicator-classes! node)
                                    (reset! current-drop-target-node nil)
                                    (.setDropCompleted event false)
                                    (.consume event))
                                  (let [drop-pos @drop-position-atom]
                                    (clear-drop-indicator-classes! node)
                                    (reset! current-drop-target-node nil)
                                    (let [moved? (handle-drop! addr dragging-ids target-id drop-pos)]
                                      (clear-drag-state! component-id)
                                      (.setDropCompleted event (boolean moved?)))
                                    (.consume event)))))))))))

(defn setup-container-drop-target!
  "The drop target on a list's container: a drop on empty space appends the dragged
   items to its top level, in the list at (address) then."
  [^Node node address]
  (.setOnDragOver node
                  (on-fx-event
                   (fn [^DragEvent event]
                     (when (list-drag? event)
                       (when-let [{:keys [component-id]} (address)]
                         (when (own-dragging event component-id (get-ui-state component-id))
                           (.acceptTransferModes event (into-array TransferMode [TransferMode/MOVE]))
                           (when-let [old-target @current-drop-target-node]
                             (clear-drop-indicator-classes! old-target)
                             (reset! current-drop-target-node nil))
                           (update-drop-target! component-id :root-end :append))))
                     (.consume event))))
  (.setOnDragDropped node
                     (on-fx-event
                      (fn [^DragEvent event]
                        (when (list-drag? event)
                          (when-let [{:keys [component-id] :as addr} (address)]
                            (when-let [old-target @current-drop-target-node]
                              (clear-drop-indicator-classes! old-target)
                              (reset! current-drop-target-node nil))
                            (let [dragging-ids (own-dragging event component-id (get-ui-state component-id))
                                  moved? (handle-drop! addr dragging-ids :root-end :append)]
                              (clear-drag-state! component-id)
                              (.setDropCompleted event (boolean moved?)))
                            (.consume event))))))
  (.setOnDragDone node
                  (on-fx-event
                   (fn [^DragEvent event]
                     (when-let [old-target @current-drop-target-node]
                       (clear-drop-indicator-classes! old-target)
                       (reset! current-drop-target-node nil))
                     (when-let [{:keys [component-id]} (address)]
                       (clear-drag-state! component-id))
                     (.consume event)))))
