(ns laser-show.views.components.list-dnd
  "Drag-and-drop functionality for the hierarchical list component.
   
   This namespace provides JavaFX drag source and target setup functions
   that work with the list component's event system.
   
   Each setup takes `address`, a function of no arguments giving the list's
   command address, {:component-id :items-path :on-change-event
   :on-change-params}, or nil once the node is in no list. The handlers are
   installed once, on a node a later render can give to another list (an
   editor showing another cell, the same effects at another path), so they
   call it when an event comes. A drag ends in the list it started in.
   
   Event Flow:
   1. User starts dragging -> setup-drag-source! dispatches :list/start-drag
   2. User drags over target -> setup-drag-target! dispatches :list/update-drop-target
   3. User drops -> setup-drag-target! dispatches handle-drop! which triggers :list/perform-drop
   4. Drag completes -> clears drag state via :list/clear-drag
   
   A list drag carries its list and item in the app's private format
   (drag-content), and the targets take only such drags: text dragged in
   from another app, or a timeline bank item, is left to the node's other
   handlers. Of those a list takes only its own (own-dragging): a drag
   from another list moves nothing, nor do this list's :dragging-ids left
   over from a drag whose drag-done never came. A drop that moves nothing
   says so (setDropCompleted false), so the source doesn't take it for a
   move.
   
   CSS Classes Applied:
   - chain-item-dragging - on item being dragged
   - chain-item-drop-before / chain-item-drop-after - drop position indicators
   - group-header-drop-before / group-header-drop-into - group drop indicators"
  (:require
   [laser-show.common.util :as u]
   [laser-show.events.core :as events]
   [laser-show.state.core :as state]
   [laser-show.views.components.drag-drop-cell :as drag-drop-cell])
  (:import
   [javafx.scene Node]
   [javafx.scene.input ClipboardContent DragEvent MouseEvent TransferMode]))


(def ^:private drag-type
  "A list drag's type (drag-drop-cell's private DataFormat per type), so a
   list takes no drag from another app, nor any other drag of this one."
  :list-item)

(defn- payload
  "A list drag's payload: the list it started in and the item dragged."
  [component-id item-id]
  {:component-id component-id :item-id item-id})

(defn drag-content
  "What a list drag of item-id in list component-id puts on its dragboard,
   under the app's private format, not text another app could take."
  ^ClipboardContent [component-id item-id]
  (drag-drop-cell/drag-content drag-type (payload component-id item-id)))

(defn- list-drag?
  "Is e a list's drag, in its format? Not which list's: own-dragging."
  [^DragEvent e]
  (drag-drop-cell/has-payload? (.getDragboard e) drag-type))

(defn- own-dragging
  "The :dragging-ids of ui-state, list component-id's, when the drag e
   started in that list (its payload names it) and it has ids to drag,
   else nil. Not the dragged item among the ids: a drag of a row in a
   selected group drags the group, and :list/start-drag keeps only the
   group's id. drag-drop-cell/read-payload reads the payload while a
   platform hides the content, from the drag the row started
   (setup-drag-source!)."
  [^DragEvent e component-id ui-state]
  (let [{from :component-id} (drag-drop-cell/read-payload e drag-type #(contains? % :component-id))
        dragging-ids (:dragging-ids ui-state)]
    (when (and (some? from) (= component-id from) (seq dragging-ids))
      dragging-ids)))


;; State Access

(defn- get-ui-state
  "The list-ui state of component-id in the app map as it is now
   (state/get-raw-state): for a drag handler, read when its event comes. A
   snapshot, no subscription."
  [component-id]
  (get-in (state/get-raw-state) [:list-ui component-id]))


;; Event Dispatch Functions

(defn- start-drag!
  "Start a drag operation. If dragged item is selected, drag all selected items.
   Otherwise, select only the dragged item and drag it."
  [component-id item-id items-path]
  (events/dispatch! (u/->map& component-id item-id items-path
                              :event/type :list/start-drag)))

(defn- update-drop-target!
  "Update drop target during drag over."
  [component-id target-id drop-position]
  (events/dispatch! (u/->map& component-id target-id drop-position
                              :event/type :list/update-drop-target)))

(defn- handle-drop!
  "Handle drop operation by dispatching to async handler, in the list whose
   command address this is, for dragging-ids: the drag's items from the
   drop's one read of app state, the read its other checks used too.
   Nothing for none. Handler reads items from state via items-path. Returns
   whether it dispatched the drop."
  [{:keys [component-id on-change-event on-change-params items-path]} dragging-ids target-id drop-position]
  (when-let [dragging-ids (seq dragging-ids)]
    (events/dispatch!
     (u/->map& component-id dragging-ids target-id drop-position
               on-change-event on-change-params items-path
               :event/type :list/perform-drop))
    true))

(defn- clear-drag-state!
  "Clear all drag-related state after drop or cancel."
  [component-id]
  (events/dispatch! {:event/type :list/clear-drag
                     :component-id component-id}))


;; JavaFX Event Handler Helper

(defn- on-fx-event
  "Create a JavaFX EventHandler from a Clojure function."
  [f]
  (reify javafx.event.EventHandler
    (handle [_ event] (f event))))


;; Drop Indicator CSS Management

(defonce ^:private current-drop-target-node (atom nil))

(def ^:private ^java.util.Collection drop-indicator-classes
  ["chain-item-drop-before" "chain-item-drop-after"
   "group-header-drop-before" "group-header-drop-into"
   "group-header-drop-after"])

(defn- clear-drop-indicator-classes!
  "Remove all drop indicator CSS classes from a node."
  [^Node node]
  (when node
    (.removeAll (.getStyleClass node) drop-indicator-classes)))

(defn- set-drop-indicator-class!
  "Set the appropriate drop indicator CSS class on a node."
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


;; Drag Source Setup

(defn setup-drag-source!
  "Setup drag source handlers on a node.
   
   When drag starts:
   1. Starts it with its list and item in the app's format
      (drag-drop-cell/start-drag!, which keeps it on the scene for a
      platform that hides the content until the drop)
   2. Dispatches :list/start-drag event, in the list at (address)
   3. Adds 'chain-item-dragging' CSS class
   
   When drag completes:
   1. Removes dragging CSS class
   2. Clears any lingering drop target styling
   3. Dispatches :list/clear-drag event, in the list the drag started in
      (a drop can take the node out of its list first)"
  [^Node node item-id address]
  (let [dragging-in (atom nil)]
    (.setOnDragDetected node
                        (on-fx-event
                         (fn [^MouseEvent event]
                           (when-let [{:keys [component-id items-path]} (address)]
                             (when (drag-drop-cell/start-drag! node drag-type (payload component-id item-id)
                                                               [TransferMode/MOVE])
                               (reset! dragging-in component-id)
                               (start-drag! component-id item-id items-path)
                               (.add (.getStyleClass node) "chain-item-dragging"))
                             (.consume event)))))
    (.setOnDragDone node
                    (on-fx-event
                     (fn [^DragEvent event]
                       (drag-drop-cell/end-drag! node)
                       (.remove (.getStyleClass node) "chain-item-dragging")
                       (when-let [old-target @current-drop-target-node]
                         (clear-drop-indicator-classes! old-target))
                       (reset! current-drop-target-node nil)
                       (when-let [component-id @dragging-in]
                         (reset! dragging-in nil)
                         (clear-drag-state! component-id))
                       (.consume event))))))


;; Drag Target Setup

(defn setup-drag-target!
  "Setup drag target handlers on a node, for its own list's drags only
   (own-dragging).
   
   Parameters:
   - node: JavaFX node to make a drop target
   - target-id: ID of the item this node represents
   - group?: true if this is a group header (enables :into drop position)
   - address: the list's command address when an event comes (ns doc): its
     :component-id has the drag state, and a drop changes its items
   
   Drop Position Calculation:
   - For groups: top 25% = :before, middle 50% = :into, bottom 25% = :after
   - For items: top 50% = :before, bottom 50% = :after"
  [^Node node target-id group? address]
  (let [drop-position-atom (atom :before)]
    (.setOnDragOver node
                    (on-fx-event
                     (fn [^DragEvent event]
                       (when (list-drag? event)
                         (when-let [{:keys [component-id]} (address)]
                           (when-let [dragging-ids (own-dragging event component-id (get-ui-state component-id))]
                             (when-not (contains? dragging-ids target-id)
                               (.acceptTransferModes event (into-array TransferMode [TransferMode/MOVE]))
                               (let [bounds (.getBoundsInLocal node)
                                     y (.getY event)
                                     height (.getHeight bounds)
                                     new-pos (if group?
                                               (cond
                                                 (< y (* height 0.25)) :before
                                                 (> y (* height 0.75)) :after
                                                 :else :into)
                                               (if (< y (* height 0.5)) :before :after))]
                                 (when (not= @drop-position-atom new-pos)
                                   (reset! drop-position-atom new-pos)
                                   (set-drop-indicator-class! node new-pos group?)
                                   (update-drop-target! component-id target-id new-pos)))))))
                       (.consume event))))
    (.setOnDragEntered node
                       (on-fx-event
                        (fn [^DragEvent event]
                          (when (list-drag? event)
                            (when-let [{:keys [component-id]} (address)]
                              (when-let [dragging-ids (own-dragging event component-id (get-ui-state component-id))]
                                (when-not (contains? dragging-ids target-id)
                                  (when-let [old-target @current-drop-target-node]
                                    (when (not= old-target node)
                                      (clear-drop-indicator-classes! old-target)))
                                  (reset! current-drop-target-node node)
                                  (let [initial-pos (if group? :into :before)]
                                    (reset! drop-position-atom initial-pos)
                                    (set-drop-indicator-class! node initial-pos group?)
                                    (update-drop-target! component-id target-id initial-pos))))))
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
  "Setup drag target handlers on a container node (e.g. ScrollPane or background VBox)
   so dropping on empty space appends dragged items to the top-level list:
   the one at (address) when the drop comes (ns doc). Its own drags only
   (own-dragging)."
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
