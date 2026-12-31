(ns laser-show.events.handlers.list
  "Hierarchical list events. Each names its list by one address, :list
   (chain.helpers/list-items-path): where its items are and, in [:list-ui
   address], the key of its selection, drag and rename. An item operation
   writes the items, the selection and its undo label in one result; a list
   that is gone changes nothing ({})."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.helpers :as h]
            [laser-show.state.clipboard :as clipboard]))

(defn- selecting
  [ids last-id]
  {:selected-ids ids :last-selected-id last-id :renaming-id nil})

(def ^:private no-selection
  (selecting #{} nil))

(def ^:private no-drag
  {:dragging-ids nil :drop-target-id nil :drop-position nil})

(defn- items-in
  [{:keys [state] address :list}]
  (vec (get-in state (chain-helpers/list-items-path state address))))

(defn- list-ui
  [{:keys [state] address :list} items]
  (item-tree/live-selection (get-in state [:list-ui address]) items))

(defn- merge-ui
  [{:keys [state] address :list} ui]
  {:state (update-in state [:list-ui address] merge ui)})

(defn- edited
  [{:keys [state] address :list} items ui description]
  {:state (cond-> (assoc-in state (chain-helpers/list-items-path state address) items)
            ui (assoc-in [:list-ui address] ui))
   :history/description description})

(defn- stored-ui
  [{:keys [state] address :list}]
  (get-in state [:list-ui address]))

(defn- owned-by?
  [{:keys [domain entity-key]} list-address]
  (and (contains? list-address :owner-id)
       (= domain (:domain list-address))
       (= entity-key (:entity-key list-address))))

(defn- with-selection
  [state address selection]
  (cond-> (update-in state [:list-ui address] merge selection)
    (not (contains? address :owner-id)) (update :list-ui u/remove-keys #(owned-by? address %))))

(defn select-only
  "state with item id alone selected in the list address names, as a click on
   it does: nothing stays selected in the lists its items own."
  [state address id]
  (with-selection state address (item-tree/calculate-selection nil nil id :single)))

(defn select-sole
  "state with the one item of items selected in the list address names, as its
   editor opens (select-only); state when there are none or several."
  [state address items]
  (if (= 1 (count items))
    (select-only state address (:id (first items)))
    state))

(defn- handle-select-item
  [{:keys [item-id mode state] address :list :as event} items]
  {:state (with-selection state address
            (item-tree/calculate-selection (list-ui event items) (chains/collect-all-ids items) item-id mode))})

(defn- handle-select-for-menu
  [{:keys [item-id state] address :list :as event} items]
  {:state (if (contains? (:selected-ids (list-ui event items)) item-id)
            state
            (select-only state address item-id))})

(defn- handle-select-all
  [event items]
  (let [ids (chains/collect-all-ids items)]
    (merge-ui event {:selected-ids (set ids)
                     :last-selected-id (first ids)})))

(defn- handle-start-drag
  [{:keys [item-id] :as event} items]
  (let [{:keys [selected-ids]} (list-ui event items)
        dragged (if (contains? selected-ids item-id) selected-ids #{item-id})]
    (merge-ui event {:dragging-ids (item-tree/normalize-selected-ids dragged items)
                     :selected-ids dragged
                     :last-selected-id item-id})))

(defn- handle-perform-drop
  [{:keys [dragging-ids target-id drop-position] :as event} items]
  (if (and (seq dragging-ids) (seq items))
    (edited event
            (item-tree/move-items items dragging-ids target-id drop-position)
            (merge (stored-ui event) no-drag)
            "Reorder Items")
    (merge-ui event no-drag)))

(defn- selected-roots
  [event items]
  (not-empty (item-tree/normalize-selected-ids (:selected-ids (list-ui event items)) items)))

(defn- handle-delete-selected
  [event items]
  (if-let [ids (selected-roots event items)]
    (edited event (item-tree/remove-by-ids items ids) no-selection "Delete Item(s)")
    {:state (:state event)}))

(defn- selected-clip
  [{address :list :as event} items]
  (when-let [ids (selected-roots event items)]
    (clipboard/list-clip (clipboard/list-type address)
                         (chains/deep-copy-items (item-tree/collect-by-ids items ids))
                         (timing/current-time-ms event))))

(defn- handle-copy-selected
  [{:keys [state] :as event} items]
  (if-let [clip (selected-clip event items)]
    {:state (assoc-in state [:ui :clipboard] clip)
     :clipboard/write clip}
    {:state state}))

(defn- handle-cut-selected
  [{:keys [state] :as event} items]
  (if-let [clip (selected-clip event items)]
    (-> (edited event (item-tree/remove-by-ids items (selected-roots event items)) no-selection "Cut Item(s)")
        (assoc-in [:state :ui :clipboard] clip)
        (assoc :clipboard/write clip))
    {:state state}))

(defn- handle-paste-items
  [{:keys [state] address :list :as event} items]
  (if-let [list-type (clipboard/list-type address)]
    (h/with-clipboard
     event
     (fn [state clip]
       (when-let [clipboard-items (not-empty (clipboard/payload clip list-type))]
         (let [pasted (chains/deep-copy-items clipboard-items)]
           (edited (assoc event :state state)
                   (item-tree/insert-after-id items (:last-selected-id (list-ui event items)) pasted)
                   (selecting (into #{} (map :id) pasted) (:id (last pasted)))
                   "Paste Item(s)")))))
    {:state state}))

(defn- handle-group-selected
  [{:keys [state] :as event} items]
  (if-let [ids (selected-roots event items)]
    (if-let [{:keys [items group-id]} (item-tree/group-items-by-ids items ids)]
      (edited event items (selecting #{group-id} group-id) "Group Items")
      (do
        (log/warn "group-selected - items not at same level")
        {:state state}))
    {:state state}))

(defn- handle-create-empty-group
  [event items]
  (let [group (chains/create-group [])]
    (edited event (conj items group) (selecting #{(:id group)} (:id group)) "Add Group")))

(defn- handle-ungroup
  [{:keys [item-id state] :as event} items]
  (let [ungrouped (item-tree/ungroup-by-id items item-id)]
    (if (= items ungrouped)
      {:state state}
      (edited event ungrouped no-selection "Ungroup"))))

(defn- handle-toggle-collapse
  [{:keys [item-id] :as event} items]
  (edited event (item-tree/update-by-id items item-id #(update % :collapsed? not)) (stored-ui event) "Collapse Group"))

(defn- handle-commit-rename
  [{:keys [item-id new-name] :as event} items]
  (edited event
          (item-tree/set-item-field items item-id :name new-name)
          (assoc (stored-ui event) :renaming-id nil)
          "Rename Item"))

(defn- handle-set-enabled
  [{:keys [item-id enabled?] :as event} items]
  (edited event (item-tree/set-item-field items item-id :enabled? enabled?) (stored-ui event) "Enable/Disable Item"))

(defn- handle-list-event
  [{:keys [event/type] :as event} items]
  (case type
    :list/select-item (if (= :context (:mode event))
                        (handle-select-for-menu event items)
                        (handle-select-item event items))
    :list/select-all (handle-select-all event items)
    :list/clear-selection (merge-ui event no-selection)

    :list/start-drag (handle-start-drag event items)
    :list/update-drop-target (merge-ui event {:drop-target-id (:target-id event) :drop-position (:drop-position event)})
    :list/clear-drag (merge-ui event no-drag)
    :list/perform-drop (handle-perform-drop event items)

    :list/start-rename (merge-ui event {:renaming-id (:item-id event)})
    :list/cancel-rename (merge-ui event {:renaming-id nil})

    :list/delete-selected (handle-delete-selected event items)
    :list/copy-selected (handle-copy-selected event items)
    :list/cut-selected (handle-cut-selected event items)
    :list/paste-items (handle-paste-items event items)
    :list/group-selected (handle-group-selected event items)
    :list/create-empty-group (handle-create-empty-group event items)
    :list/ungroup (handle-ungroup event items)
    :list/toggle-collapse (handle-toggle-collapse event items)
    :list/commit-rename (handle-commit-rename event items)
    :list/set-enabled (handle-set-enabled event items)

    {}))

(defn handle
  "Handle a list event (handle-list-event) with its list's items as they are
   now; {} once the list is gone (chain.helpers/list-items-path), and, logged
   as an error, for an address no list has."
  [{:keys [event/type state] address :list :as event}]
  (cond
    (not (chain-paths/list-address? address)) (do (log/error "No list has the address" (pr-str address) "of" type)
                                                  {})
    (chain-helpers/list-items-path state address) (handle-list-event event (items-in event))
    :else {}))
