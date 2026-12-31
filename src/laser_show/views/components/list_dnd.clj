(ns laser-show.views.components.list-dnd
  "Drag and drop for the list. Each setup takes address, a fn giving the list's address
   (chain.helpers/list-items-path) or nil, called when an event comes, since a later
   render can give the node to another list. A drag carries its list and item in the
   app's private format and only its own list takes it; a drop that moves nothing says
   so (setDropCompleted false)."
  (:require
   [laser-show.events.core :as events]
   [laser-show.state.core :as state]
   [laser-show.views.components.drag-drop-cell :as dd])
  (:import
   [javafx.scene Node]
   [javafx.scene.input ClipboardContent DragEvent MouseEvent TransferMode]))

(def ^:private drag-type
  :list-item)

(defn- payload
  [list-address item-id]
  {:list list-address :item-id item-id})

(defn drag-content
  "What a drag of item-id in the list list-address names puts on its dragboard,
   under the app's private format, not text another app could take."
  ^ClipboardContent [list-address item-id]
  (dd/drag-content drag-type (payload list-address item-id)))

(defn- list-drag?
  [^DragEvent e]
  (dd/has-payload? (.getDragboard e) drag-type))

(defn- own-dragging
  [^DragEvent e list-address]
  (let [{from :list} (dd/read-payload e drag-type #(contains? % :list))]
    (when (and (some? from) (= list-address from))
      (not-empty (get-in (state/get-raw-state) [:list-ui list-address :dragging-ids])))))

(defn- update-drop-target!
  [list-address target-id drop-position]
  (events/dispatch! {:event/type :list/update-drop-target
                     :list list-address
                     :target-id target-id
                     :drop-position drop-position}))

(defn- drop!
  [list-address dragging-ids target-id drop-position]
  (events/dispatch! {:event/type :list/perform-drop
                     :list list-address
                     :dragging-ids dragging-ids
                     :target-id target-id
                     :drop-position drop-position}))

(defn- clear-drag-state!
  [list-address]
  (events/dispatch! {:event/type :list/clear-drag :list list-address}))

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
                           (when-let [list-address (address)]
                             (when (dd/start-drag! node drag-type (payload list-address item-id)
                                                   [TransferMode/MOVE])
                               (reset! dragging-in list-address)
                               (events/dispatch! {:event/type :list/start-drag :list list-address :item-id item-id})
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
                       (when-let [list-address @dragging-in]
                         (reset! dragging-in nil)
                         (clear-drag-state! list-address))
                       (.consume event))))))

(defn- item-drop-target
  [event address target-id]
  (when (list-drag? event)
    (when-let [list-address (address)]
      (when-let [dragging-ids (own-dragging event list-address)]
        (when-not (contains? dragging-ids target-id)
          list-address)))))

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
                       (when-let [list-address (item-drop-target event address target-id)]
                         (.acceptTransferModes event (into-array TransferMode [TransferMode/MOVE]))
                         (let [new-pos (drop-position (.getY event) (.getHeight (.getBoundsInLocal node)) group?)]
                           (when (not= @drop-position-atom new-pos)
                             (reset! drop-position-atom new-pos)
                             (set-drop-indicator-class! node new-pos group?)
                             (update-drop-target! list-address target-id new-pos))))
                       (.consume event))))
    (.setOnDragEntered node
                       (on-fx-event
                        (fn [^DragEvent event]
                          (when-let [list-address (item-drop-target event address target-id)]
                            (when-let [old-target @current-drop-target-node]
                              (when (not= old-target node)
                                (clear-drop-indicator-classes! old-target)))
                            (reset! current-drop-target-node node)
                            (let [initial-pos (if group? :into :before)]
                              (reset! drop-position-atom initial-pos)
                              (set-drop-indicator-class! node initial-pos group?)
                              (update-drop-target! list-address target-id initial-pos)))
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
                            (when-let [list-address (address)]
                              (let [dragging-ids (own-dragging event list-address)]
                                (if (or (nil? dragging-ids) (contains? dragging-ids target-id))
                                  (do
                                    (clear-drop-indicator-classes! node)
                                    (reset! current-drop-target-node nil)
                                    (.setDropCompleted event false)
                                    (.consume event))
                                  (let [drop-pos @drop-position-atom]
                                    (clear-drop-indicator-classes! node)
                                    (reset! current-drop-target-node nil)
                                    (drop! list-address dragging-ids target-id drop-pos)
                                    (clear-drag-state! list-address)
                                    (.setDropCompleted event true)
                                    (.consume event)))))))))))

(defn setup-container-drop-target!
  "The drop target on a list's container: a drop on empty space appends the dragged
   items to its top level, in the list at (address) then."
  [^Node node address]
  (.setOnDragOver node
                  (on-fx-event
                   (fn [^DragEvent event]
                     (when (list-drag? event)
                       (when-let [list-address (address)]
                         (when (own-dragging event list-address)
                           (.acceptTransferModes event (into-array TransferMode [TransferMode/MOVE]))
                           (when-let [old-target @current-drop-target-node]
                             (clear-drop-indicator-classes! old-target)
                             (reset! current-drop-target-node nil))
                           (update-drop-target! list-address :root-end :append))))
                     (.consume event))))
  (.setOnDragDropped node
                     (on-fx-event
                      (fn [^DragEvent event]
                        (when (list-drag? event)
                          (when-let [list-address (address)]
                            (when-let [old-target @current-drop-target-node]
                              (clear-drop-indicator-classes! old-target)
                              (reset! current-drop-target-node nil))
                            (let [dragging-ids (own-dragging event list-address)]
                              (when dragging-ids (drop! list-address dragging-ids :root-end :append))
                              (clear-drag-state! list-address)
                              (.setDropCompleted event (some? dragging-ids)))
                            (.consume event))))))
  (.setOnDragDone node
                  (on-fx-event
                   (fn [^DragEvent event]
                     (when-let [old-target @current-drop-target-node]
                       (clear-drop-indicator-classes! old-target)
                       (reset! current-drop-target-node nil))
                     (when-let [list-address (address)]
                       (clear-drag-state! list-address))
                     (.consume event)))))
