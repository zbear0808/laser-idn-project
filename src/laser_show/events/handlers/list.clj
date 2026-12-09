(ns laser-show.events.handlers.list
  "Event handlers for hierarchical list UI state.
   
   These handlers manage selection, drag-drop, rename state, and item operations
   for all hierarchical list components (effect chains, cue chains, item effects).
   
   State is stored directly in [:list-ui component-id]
   
   Item operations (delete, copy, paste, group, etc.) read items from state
   using :items-path to avoid stale closure issues. An item effects list's
   :items-path names its item by its id instead of its place
   (with-items-path, follow-up N14)."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.helpers :as h]
            [laser-show.state.extractors :as ex]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.migration :as migration]))

(defn- resolve-items
  [{:keys [items-path on-change-params component-id]} state]
  (or (when items-path
        (get-in state items-path))
      (when-let [{:keys [domain entity-key]} on-change-params]
        (get-in state [:chains domain entity-key :items]))
      (when component-id
        (ex/chain-items state component-id))
      []))

(defn- resolve-ordered-ids
  [{:keys [items-path on-change-params component-id] :as event} state]
  (or (when items-path
        (let [extracted (ex/chain-ordered-ids state items-path)]
          (when (seq extracted) extracted)))
      (when-let [{:keys [domain entity-key]} on-change-params]
        (let [domain-items (get-in state [:chains domain entity-key :items])]
          (when (seq domain-items)
            (chains/collect-all-ids domain-items))))
      (when component-id
        (let [extracted (ex/chain-ordered-ids state component-id)]
          (when (seq extracted) extracted)))
      (chains/collect-all-ids (resolve-items event state))))

(defn- handle-select-item
  [{:keys [component-id item-id mode selected-ids-override last-id-override state] :as event}]
  (let [current-state (get-in state [:list-ui component-id] {})
        new-state (cond
                    selected-ids-override
                    {:selected-ids selected-ids-override
                     :last-selected-id (or last-id-override (:last-selected-id current-state))}

                    (#{:single :ctrl} mode)
                    (item-tree/calculate-selection current-state nil item-id mode)

                    :else
                    (let [all-ids (resolve-ordered-ids event state)]
                      (item-tree/calculate-selection current-state all-ids item-id mode)))
        state-with-selection (update-in state [:list-ui component-id] merge new-state)
        state-final (if (and (vector? component-id)
                             (= :cue-chain (first component-id)))
                      (let [[_ col row] component-id
                            item-effects-component-id [:item-effects col row]]
                        (assoc-in state-with-selection
                                  [:list-ui item-effects-component-id]
                                  {:selected-ids #{} :last-selected-id nil}))
                      state-with-selection)]
    {:state state-final}))

(defn- handle-select-for-menu
  [{:keys [component-id item-id state] :as event}]
  (if (contains? (get-in state [:list-ui component-id :selected-ids]) item-id)
    {:state state}
    (handle-select-item (assoc event :mode :single))))

(defn- handle-select-all
  [{:keys [component-id state] :as event}]
  (let [ids (resolve-ordered-ids event state)]
    {:state (update-in state [:list-ui component-id]
                       merge {:selected-ids (set ids)
                              :last-selected-id (first ids)})}))

(defn- handle-clear-selection
  [{:keys [component-id state]}]
  {:state (update-in state [:list-ui component-id]
                     merge {:selected-ids #{}
                            :last-selected-id nil
                            :renaming-id nil})})

(defn- handle-start-drag
  [{:keys [component-id item-id items-path state]}]
  (let [current-state (get-in state [:list-ui component-id] {})
        selected-ids (:selected-ids current-state #{})
        items (when items-path (get-in state items-path []))
        initial-dragging (if (contains? selected-ids item-id)
                           selected-ids
                           #{item-id})
        dragging-ids (if (seq items)
                       (item-tree/normalize-selected-ids initial-dragging items)
                       initial-dragging)
        new-selected (if (contains? selected-ids item-id)
                       selected-ids
                       #{item-id})]
    {:state (update-in state [:list-ui component-id]
                       merge {:dragging-ids dragging-ids
                              :selected-ids new-selected
                              :last-selected-id item-id})}))

(defn- handle-update-drop-target
  [{:keys [component-id target-id drop-position state]}]
  {:state (update-in state [:list-ui component-id]
                     merge {:drop-target-id target-id
                            :drop-position drop-position})})

(defn- handle-clear-drag
  [{:keys [component-id state]}]
  {:state (update-in state [:list-ui component-id]
                     merge {:dragging-ids nil
                            :drop-target-id nil
                            :drop-position nil})})

(defn- handle-perform-drop
  [{:keys [component-id dragging-ids target-id drop-position
           on-change-event on-change-params items-path state]}]
  (let [{:keys [domain entity-key]} on-change-params
        items-path (or items-path [:chains domain entity-key :items])
        items (get-in state items-path [])
        clear-drag-state {:dragging-ids nil
                          :drop-target-id nil
                          :drop-position nil}]
    (if (and (seq dragging-ids) (seq items))
      (let [new-items (item-tree/move-items items dragging-ids target-id drop-position)]
        {:state (update-in state [:list-ui component-id] merge clear-drag-state)
         :dispatch (assoc on-change-params
                          :event/type on-change-event
                          :items new-items
                          :history/description "Reorder Items")})
      {:state (update-in state [:list-ui component-id] merge clear-drag-state)})))

(defn- handle-start-rename
  [{:keys [component-id item-id state]}]
  {:state (assoc-in state [:list-ui component-id :renaming-id] item-id)})

(defn- handle-cancel-rename
  [{:keys [component-id state]}]
  {:state (assoc-in state [:list-ui component-id :renaming-id] nil)})

(defn- handle-auto-select-single-item
  [{:keys [component-id items-path state]}]
  (let [items (get-in state items-path [])
        single-item? (= 1 (count items))
        first-item-id (when single-item? (:id (first items)))]
    (if single-item?
      {:state state
       :dispatch {:event/type :list/select-item
                  :component-id component-id
                  :item-id first-item-id
                  :mode :single}}
      {:state state})))

(defn- handle-delete-selected
  [{:keys [component-id items-path on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        selected-ids (get-in state [:list-ui component-id :selected-ids] #{})]
    (if (seq selected-ids)
      (let [normalized-ids (item-tree/normalize-selected-ids selected-ids items)
            new-items (item-tree/remove-by-ids items normalized-ids)
            cleared-state (assoc-in state [:list-ui component-id]
                                    {:selected-ids #{}
                                     :last-selected-id nil
                                     :renaming-id nil})]
        {:state cleared-state
         :dispatch (assoc on-change-params
                          :event/type on-change-event
                          :items new-items
                          :history/description "Delete Item(s)")})
      {:state state})))

(defn- handle-copy-selected
  [{:keys [component-id items-path state] :as event}]
  (let [items (get-in state items-path [])
        selected-ids (get-in state [:list-ui component-id :selected-ids] #{})
        clip (when (seq selected-ids)
               (let [normalized-ids (item-tree/normalize-selected-ids selected-ids items)
                     selected-items (item-tree/collect-by-ids items normalized-ids)]
                 (clipboard/list-clip (clipboard/list-type component-id)
                                      (chains/deep-copy-items selected-items)
                                      (h/current-time-ms event))))]
    (if clip
      {:state (assoc-in state [:ui :clipboard] clip)
       :clipboard/write clip}
      {:state state})))

(defn- handle-cut-selected
  [{:keys [component-id items-path on-change-event on-change-params state] :as event}]
  (let [items (get-in state items-path [])
        selected-ids (get-in state [:list-ui component-id :selected-ids] #{})
        normalized-ids (when (seq selected-ids) (item-tree/normalize-selected-ids selected-ids items))
        clip (when (seq normalized-ids)
               (clipboard/list-clip (clipboard/list-type component-id)
                                    (chains/deep-copy-items (item-tree/collect-by-ids items normalized-ids))
                                    (h/current-time-ms event)))]
    (if clip
      {:state (-> state
                  (assoc-in [:ui :clipboard] clip)
                  (assoc-in [:list-ui component-id] {:selected-ids #{}
                                                     :last-selected-id nil
                                                     :renaming-id nil}))
       :clipboard/write clip
       :dispatch (assoc on-change-params
                        :event/type on-change-event
                        :items (item-tree/remove-by-ids items normalized-ids)
                        :history/description "Cut Item(s)")}
      {:state state})))

(defn- handle-paste-items
  [{:keys [component-id items-path on-change-event on-change-params state] :as event}]
  (if-let [list-type (clipboard/list-type component-id)]
    (h/with-clipboard
     event
     (fn [state clip]
       (when-let [clipboard-items (not-empty (cond-> (clipboard/payload clip list-type)
                                               (= list-type :item-effects) migration/effects-z4))]
         (let [items (get-in state items-path [])
               last-selected-id (get-in state [:list-ui component-id :last-selected-id])
               items-to-paste (cond-> (chains/deep-copy-items clipboard-items)
                                (= list-type :cue-chain-items) migration/items-z4)
               new-items (if last-selected-id
                           (item-tree/insert-after-id items last-selected-id items-to-paste)
                           (into (vec items) items-to-paste))
               pasted-ids (set (map :id items-to-paste))
               last-pasted-id (:id (last items-to-paste))
               new-state (assoc-in state [:list-ui component-id]
                                   {:selected-ids pasted-ids
                                    :last-selected-id last-pasted-id
                                    :renaming-id nil})]
           {:state new-state
            :dispatch (assoc on-change-params
                             :event/type on-change-event
                             :items new-items
                             :history/description "Paste Item(s)")}))))
    {:state state}))

(defn- handle-group-selected
  [{:keys [component-id items-path on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        selected-ids (get-in state [:list-ui component-id :selected-ids] #{})]
    (if (and (seq items) (seq selected-ids))
      (let [normalized-ids (item-tree/normalize-selected-ids selected-ids items)]
        (if-let [{:keys [items group-id]} (item-tree/group-items-by-ids items normalized-ids)]
          {:state (assoc-in state [:list-ui component-id]
                            {:selected-ids #{group-id}
                             :last-selected-id group-id
                             :renaming-id nil})
           :dispatch (assoc on-change-params
                            :event/type on-change-event
                            :items items
                            :history/description "Group Items")}
          (do
            (log/warn "group-selected - items not at same level")
            {:state state})))
      {:state state})))

(defn- handle-create-empty-group
  [{:keys [component-id items-path on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        new-group (chains/create-group [])
        new-items (conj items new-group)
        group-id (:id new-group)
        new-state (assoc-in state [:list-ui component-id]
                            {:selected-ids #{group-id}
                             :last-selected-id group-id
                             :renaming-id nil})]
    {:state new-state
     :dispatch (assoc on-change-params
                      :event/type on-change-event
                      :items new-items
                      :history/description "Add Group")}))

(defn- handle-ungroup
  [{:keys [component-id items-path item-id on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        new-items (item-tree/ungroup-by-id items item-id)]
    (if (not= items new-items)
      {:state (assoc-in state [:list-ui component-id]
                        {:selected-ids #{}
                         :last-selected-id nil
                         :renaming-id nil})
       :dispatch (assoc on-change-params
                        :event/type on-change-event
                        :items new-items
                        :history/description "Ungroup")}
      {:state state})))

(defn- handle-toggle-collapse
  [{:keys [items-path item-id on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        new-items (item-tree/update-by-id items item-id #(update % :collapsed? not))]
    {:state state
     :dispatch (assoc on-change-params
                      :event/type on-change-event
                      :items new-items
                      :history/description "Collapse Group")}))

(defn- handle-commit-rename
  [{:keys [component-id items-path item-id new-name on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        new-items (item-tree/set-item-field items item-id :name new-name)
        new-state (assoc-in state [:list-ui component-id :renaming-id] nil)]
    {:state new-state
     :dispatch (assoc on-change-params
                      :event/type on-change-event
                      :items new-items
                      :history/description "Rename Item")}))

(defn- handle-set-enabled
  [{:keys [items-path item-id enabled? on-change-event on-change-params state]}]
  (let [items (get-in state items-path [])
        new-items (item-tree/set-item-field items item-id :enabled? enabled?)]
    {:state state
     :dispatch (assoc on-change-params
                      :event/type on-change-event
                      :items new-items
                      :history/description "Enable/Disable Item")}))

(defn- handle-list-event
  [{:keys [event/type] :as event}]
  (case type
    :list/select-item (if (= :context (:mode event))
                        (handle-select-for-menu event)
                        (handle-select-item event))
    :list/select-all (handle-select-all event)
    :list/clear-selection (handle-clear-selection event)

    :list/start-drag (handle-start-drag event)
    :list/update-drop-target (handle-update-drop-target event)
    :list/clear-drag (handle-clear-drag event)
    :list/perform-drop (handle-perform-drop event)

    :list/start-rename (handle-start-rename event)
    :list/cancel-rename (handle-cancel-rename event)

    :list/delete-selected (handle-delete-selected event)
    :list/copy-selected (handle-copy-selected event)
    :list/cut-selected (handle-cut-selected event)
    :list/paste-items (handle-paste-items event)
    :list/group-selected (handle-group-selected event)
    :list/create-empty-group (handle-create-empty-group event)
    :list/ungroup (handle-ungroup event)
    :list/toggle-collapse (handle-toggle-collapse event)
    :list/commit-rename (handle-commit-rename event)
    :list/set-enabled (handle-set-enabled event)

    :list/auto-select-single-item (handle-auto-select-single-item event)

    {}))

(defn- with-items-path
  [{:keys [items-path items-owner state] :as event}]
  (if-let [owner (or items-owner (when (map? items-path) items-path))]
    (when-let [path (chain-helpers/owner-effects-path state owner)]
      (assoc event :items-path path :items-owner owner))
    event))

(defn handle
  "Handle a list event (handle-list-event) with its list's items where they
   are now (with-items-path): an event in an item's effects list for an
   item that is gone does nothing ({})."
  [event]
  (if-let [event (with-items-path event)]
    (handle-list-event event)
    {}))
