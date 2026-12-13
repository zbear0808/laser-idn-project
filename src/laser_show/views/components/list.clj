(ns laser-show.views.components.list
  "Self-contained hierarchical list component with drag-and-drop reordering and group support.
   
   This component manages its own internal UI state (selection, drag/drop) and
   communicates changes to parents via event dispatch. This eliminates the need for
   external event dispatchers and ensures consistent behavior across all usages.
   
   Features:
   - Multi-select with Click, Ctrl+Click, Shift+Click
   - Drag-and-drop reordering (single item or multiple selected items)
   - Copy/paste operations with deep copy (new UUIDs) via centralized clipboard
   - Delete with proper cleanup
   - Groups/folders with collapse/expand, nesting up to 3 levels
   - Renaming items and groups
   - Keyboard shortcuts (Ctrl+C/V/X/A/G, Delete, Escape, F2)
   
   Event Dispatch API:
   All item operations dispatch to :list/* event handlers in handlers/list.clj.
   Required props:
   - :on-change-event + :on-change-params - Event to dispatch when items change
   - :items-path - Path to items in state (for handlers to read current items)
   With :component-id they are the list's command address: its keys, clicks
   and drops act on the list it shows when they come (list-address).
   What a list copies and pastes comes from its :component-id
   (state.clipboard/list-type).
   
   Public API:
   - list-editor - Complete list editor with keyboard handling, drag-drop,
                   multi-select, copy/paste, and grouping
   
   Styling is defined in laser-show.css.list."
  (:require
   [clojure.string :as str]
   [clj-font-awesome.core :as fa]
   [cljfx.api :as fx]
   [laser-show.animation.chains :as chains]
   [laser-show.common.util :as u]
   [laser-show.events.core :as events]
   [laser-show.state.clipboard :as clipboard]
   [laser-show.subs :as subs]
   [laser-show.views.components.list-dnd :as list-dnd]
   [laser-show.views.components.shortcuts :as shortcuts]
   [laser-show.views.keys :as keys])
  (:import [javafx.scene.input ContextMenuEvent KeyEvent MouseButton MouseEvent]))

(defn- list-address
  [^javafx.scene.Node node]
  (some #(::address (.getUserData ^javafx.scene.Node %)) (keys/lineage node)))

(defn- event-address
  [^javafx.event.Event e]
  (let [source (.getSource e)]
    (when (instance? javafx.scene.Node source)
      (list-address source))))

(defn- on-fx-event
  [f]
  (reify javafx.event.EventHandler
    (handle [_ event] (f event))))

(defn- handle-selection!
  [component-id item-id ctrl? shift? items-path]
  (let [mode (cond
               (and ctrl? shift?) :ctrl-shift
               shift? :shift
               ctrl? :ctrl
               :else :single)]
    (events/dispatch!
     (u/->map& component-id item-id mode items-path
               :event/type :list/select-item))))

(defn- select-all!
  [component-id items-path]
  (events/dispatch! (u/->map& component-id items-path
                              :event/type :list/select-all)))

(defn- clear-selection!
  [component-id]
  (events/dispatch! {:event/type :list/clear-selection
                     :component-id component-id}))

(def ^:private change-keys
  [:component-id :items-path :on-change-event :on-change-params])

(defn- send!
  [address event-type ks extra]
  (events/dispatch! (merge {:event/type event-type} (zipmap ks (map address ks)) extra)))

(defn- send-selection!
  [event-type address]
  (send! address event-type
         (if (= :list/copy-selected event-type) [:component-id :items-path] change-keys)
         {}))

(defn- start-rename!
  [component-id item-id]
  (events/dispatch! (u/->map& component-id item-id
                              :event/type :list/start-rename)))

(defn- cancel-rename!
  [component-id]
  (events/dispatch! {:event/type :list/cancel-rename
                     :component-id component-id}))

(def ^:private max-depth-class
  3)

(defn- depth->class
  [depth]
  (min depth max-depth-class))

(defn- request-list-focus!
  [^javafx.scene.Node node]
  (when-let [^javafx.scene.Node n (u/seek #(.isFocusTraversable ^javafx.scene.Node %) (rest (keys/lineage node)))]
    (.requestFocus n)))

(defn- group-header-style-classes
  [{:keys [depth selected? dragging? drop-before? drop-into? drop-after? effectively-disabled?]}]
  (let [d (depth->class depth)]
    (cond-> ["group-header" (str "group-depth-" d) (str "group-indent-" d)]
      selected? (conj "group-header-selected")
      drop-into? (conj "group-header-drop-into")
      drop-before? (conj "group-header-drop-before")
      drop-after? (conj "group-header-drop-after")
      dragging? (conj "group-header-dragging")
      effectively-disabled? (conj "group-header-disabled"))))

(defn- group-name-style-classes
  [{:keys [depth selected? effectively-disabled?]}]
  (cond-> ["group-name-label"]
    (and (not selected?) (not effectively-disabled?)) (conj (str "group-name-depth-" (depth->class depth)))
    selected? (conj "group-name-selected")
    effectively-disabled? (conj "group-name-disabled")))

(defn- list-item-style-classes
  [{:keys [depth selected? dragging? drop-target? drop-position effectively-disabled?]}]
  (cond-> ["chain-item" (str "item-indent-" (depth->class depth))]
    selected? (conj "chain-item-selected")
    (and drop-target? (= drop-position :before)) (conj "chain-item-drop-before")
    (and drop-target? (= drop-position :after)) (conj "chain-item-drop-after")
    dragging? (conj "chain-item-dragging")
    effectively-disabled? (conj "chain-item-disabled")))

(defn- list-item-name-style-classes
  [{:keys [selected? effectively-disabled?]}]
  (cond-> ["chain-item-name"]
    selected? (conj "chain-item-name-selected")
    effectively-disabled? (conj "chain-item-name-disabled")))

(defn- select-for-menu!
  [^javafx.scene.Node node item-id]
  (when-let [{:keys [component-id items-path]} (list-address node)]
    (events/dispatch! (u/->map& component-id item-id items-path
                                :event/type :list/select-item
                                :mode :context))
    (request-list-focus! node)))

(defn- setup-click-handler!
  [^javafx.scene.Node node item-id]
  (let [menu-press? (volatile! false)]
    (.addEventFilter node MouseEvent/MOUSE_PRESSED
                     (on-fx-event (fn [_] (vreset! menu-press? false))))
    (.addEventHandler node ContextMenuEvent/CONTEXT_MENU_REQUESTED
                      (on-fx-event (fn [_]
                                     (vreset! menu-press? true)
                                     (select-for-menu! node item-id))))
    (.setOnMouseClicked node
                        (on-fx-event
                         (fn [^MouseEvent event]
                           (when-let [{:keys [component-id items-path]} (when-not @menu-press? (list-address node))]
                             (let [button (.getButton event)
                                   click-count (.getClickCount event)
                                   ctrl? (or (.isShortcutDown event) (.isControlDown event))
                                   shift? (.isShiftDown event)]
                               (cond
                                 (= button MouseButton/PRIMARY)
                                 (do
                                   (if (= click-count 2)
                                     (start-rename! component-id item-id)
                                     (handle-selection! component-id item-id ctrl? shift? items-path))
                                   (request-list-focus! node)
                                   (.consume event))

                                 (= button MouseButton/SECONDARY)
                                 (select-for-menu! node item-id)))))))))

(def ^:private list-actions
  (into {}
        (for [event-type [:list/copy-selected :list/cut-selected :list/paste-items :list/delete-selected
                          :list/create-empty-group :list/group-selected]]
          [event-type (fn [e] (some->> (event-address e) (send-selection! event-type)))])))

(defn- enable-action
  [item-id]
  (fn [^javafx.event.ActionEvent e]
    (when-let [address (event-address e)]
      (send! address :list/set-enabled (rest change-keys)
             {:item-id item-id :enabled? (.isSelected ^javafx.scene.control.CheckBox (.getSource e))}))))

(defn- cancel-rename-in!
  [node]
  (some-> (list-address node) :component-id cancel-rename!))

(defn- rename-text-field
  [{:keys [item-id current-name style-class]}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [^javafx.scene.control.TextField node]
                 (.addListener (.focusedProperty node)
                               (reify javafx.beans.value.ChangeListener
                                 (changed [_ _ _ focused?]
                                   (when-not focused?
                                     (cancel-rename-in! node)))))
                 (javafx.application.Platform/runLater
                  (fn []
                    (.requestFocus node)
                    (javafx.application.Platform/runLater #(.selectAll node)))))
   :desc {:fx/type :text-field
          :text (or current-name "Untitled")
          :style-class style-class
          :on-action (fn [^javafx.event.ActionEvent e]
                       (when-let [address (event-address e)]
                         (send! address :list/commit-rename change-keys
                                {:item-id item-id :new-name (.getText ^javafx.scene.control.TextField (.getSource e))})))
          :on-key-pressed (fn [^javafx.scene.input.KeyEvent e]
                            (when (= (.getCode e) javafx.scene.input.KeyCode/ESCAPE)
                              (cancel-rename-in! (.getSource e))))}})

(defn- call-spec
  [spec x]
  (if (vector? spec)
    (apply (first spec) (conj (subvec spec 1) x))
    (spec x)))

(defn- row-text
  [{:keys [get-item-label get-group-label item-id-key item-registry-fn fallback-label]} item]
  (if (chains/group? item)
    (if get-group-label (call-spec get-group-label item) (or (:name item) "Group"))
    (cond
      get-item-label (call-spec get-item-label item)
      (and item-id-key item-registry-fn) (or (:name item)
                                             (:name (call-spec item-registry-fn (get item item-id-key)))
                                             fallback-label)
      :else (or (:name item) fallback-label))))

(defn- list-ui
  [{:keys [selected-ids dragging-ids drop-target-id drop-position renaming-id]}]
  {:selected (set selected-ids)
   :dragging (set dragging-ids)
   :drop (when (some? drop-target-id) [drop-target-id drop-position])
   :renaming renaming-id})

(defn- row-ids
  [item]
  (into #{(:id item)} (mapcat row-ids) (when (chains/group? item) (:items item))))

(defn- ui-within
  [{:keys [selected dragging drop renaming]} ids]
  (cond-> {}
    (some ids selected) (assoc :selected (into #{} (filter ids) selected))
    (some ids dragging) (assoc :dragging (into #{} (filter ids) dragging))
    (and drop (contains? ids (first drop))) (assoc :drop drop)
    (and (some? renaming) (contains? ids renaming)) (assoc :renaming renaming)))

(defn- with-menu
  [context-menu node]
  (if context-menu
    {:fx/type :label
     :content-display :graphic-only
     :padding 0
     :max-width Double/MAX_VALUE
     :style "-fx-background-color: transparent;"
     :context-menu context-menu
     :graphic node}
    node))

(defn- group-header
  [{:keys [group label depth selected? dragging? drop-position renaming? parent-disabled?
           show-enable-toggle? menus]}]
  (let [group-id (:id group)
        enabled? (:enabled? group true)
        effectively-disabled? (or (not enabled?) parent-disabled?)
        collapsed? (:collapsed? group false)
        item-count (chains/count-items-recursive (:items group []))
        drop-before? (= drop-position :before)
        drop-into? (= drop-position :into)
        drop-after? (= drop-position :after)

        header-classes (group-header-style-classes
                        (u/->map depth selected? dragging? drop-before? drop-into? drop-after? effectively-disabled?))
        name-classes (group-name-style-classes
                      (u/->map depth selected? effectively-disabled?))
        header-node {:fx/type fx/ext-on-instance-lifecycle
                     :on-created (fn [node]
                                   (let [address #(list-address node)]
                                     (list-dnd/setup-drag-source! node group-id address)
                                     (list-dnd/setup-drag-target! node group-id true address)
                                     (setup-click-handler! node group-id)))
                     :desc {:fx/type :h-box
                            :style-class header-classes
                            :alignment :center-left
                            :children (filterv
                                       some?
                                       [{:fx/type :button
                                        :graphic {:fx/type fa/icon
                                                  :name (if collapsed? :circle-chevron-right :circle-chevron-down)
                                                  :size 14
                                                  :style-class "group-collapse-icon"}
                                        :style-class "group-collapse-btn"
                                        :tooltip {:fx/type :tooltip :text (if collapsed? "Expand" "Collapse")}
                                        :on-action (fn [e] (some-> (event-address e) (send! :list/toggle-collapse (rest change-keys) {:item-id group-id})))}

                                       (when show-enable-toggle?
                                         {:fx/type :check-box
                                          :selected enabled?
                                          :on-action (enable-action group-id)})

                                       (if renaming?
                                         {:fx/type rename-text-field
                                          :item-id group-id
                                          :current-name (:name group)
                                          :style-class "group-name-input"}
                                         {:fx/type :label
                                          :text label
                                          :style-class name-classes})

                                       {:fx/type :label
                                        :text (str "(" item-count ")")
                                        :style-class "group-count-badge"}

                                       {:fx/type :region :h-box/hgrow :always}

                                       {:fx/type :button
                                        :text "⊗"
                                        :style-class "group-ungroup-btn"
                                        :tooltip {:fx/type :tooltip :text "Ungroup: keep the items, lose the group"}
                                        :on-action (fn [e] (some-> (event-address e) (send! :list/ungroup change-keys {:item-id group-id})))}])}}
        context-menu (some-> (:group menus) (call-spec group))]
    (with-menu context-menu header-node)))

(defn- list-item-card
  [{:keys [item label depth selected? dragging? drop-position renaming? parent-disabled?
           show-enable-toggle? menus]}]
  (let [item-id (:id item)
        enabled? (:enabled? item true)
        effectively-disabled? (or (not enabled?) parent-disabled?)

        item-classes (list-item-style-classes
                      {:depth depth
                       :selected? selected?
                       :dragging? dragging?
                       :drop-target? (some? drop-position)
                       :drop-position drop-position
                       :effectively-disabled? effectively-disabled?})
        name-classes (list-item-name-style-classes
                      {:selected? selected?
                       :effectively-disabled? effectively-disabled?})
        card-node {:fx/type fx/ext-on-instance-lifecycle
                   :on-created (fn [node]
                                 (let [address #(list-address node)]
                                   (list-dnd/setup-drag-source! node item-id address)
                                   (list-dnd/setup-drag-target! node item-id false address)
                                   (setup-click-handler! node item-id)))
                   :desc {:fx/type :h-box
                          :style-class item-classes
                          :children (filterv
                                     some?
                                     [(when show-enable-toggle?
                                        {:fx/type :check-box
                                         :selected enabled?
                                         :on-action (enable-action item-id)})

                                      (if renaming?
                                        {:fx/type rename-text-field
                                         :item-id item-id
                                         :current-name label
                                         :style-class "list-item-name-input"}
                                        {:fx/type :label
                                         :text (or label "Unknown")
                                         :style-class name-classes})])}}
        context-menu (some-> (:item menus) (call-spec item))]
    (with-menu context-menu card-node)))

(declare render-list-item)

(defn- row
  [{:keys [labels ui show-enable-toggle? menus depth parent-disabled?]} item]
  (cond-> {:fx/type render-list-item
           :fx/key (:id item)
           :item item
           :depth depth
           :parent-disabled? parent-disabled?
           :label (row-text labels item)
           :ui (ui-within ui (row-ids item))
           :show-enable-toggle? show-enable-toggle?
           :menus menus}
    (chains/group? item) (assoc :labels labels)))

(defn- render-list-item
  [{:keys [item depth parent-disabled? label ui show-enable-toggle? menus labels]}]
  (let [item-id (:id item)
        {:keys [selected dragging drop renaming]} ui
        own {:depth depth
             :label label
             :selected? (contains? selected item-id)
             :dragging? (contains? dragging item-id)
             :drop-position (when (and drop (= item-id (first drop))) (second drop))
             :renaming? (and (some? renaming) (= item-id renaming))
             :parent-disabled? parent-disabled?
             :show-enable-toggle? show-enable-toggle?
             :menus menus}]
    (if (chains/group? item)
      (let [rows-props {:labels labels :ui ui :show-enable-toggle? show-enable-toggle? :menus menus
                        :depth (inc depth)
                        :parent-disabled? (or (not (:enabled? item true)) parent-disabled?)}]
        {:fx/type :v-box
         :spacing 2
         :children (into [(assoc own
                                 :fx/type group-header
                                 :fx/key [item-id :header]
                                 :group item)]
                         (when-not (:collapsed? item false)
                           (mapv #(row rows-props %) (:items item []))))})
      (assoc own
             :fx/type list-item-card
             :item item))))

(defn- tool-button
  [id text icon tip event-type disable]
  (cond-> {:fx/type :button
           :id id
           :text text
           :graphic (assoc icon :fx/type fa/icon :size 8)
           :style-class (if (= :list/delete-selected event-type) "chain-toolbar-btn-danger" "chain-toolbar-btn")
           :tooltip {:fx/type :tooltip :text tip}
           :on-action (list-actions event-type)}
    (some? disable) (assoc :disable disable)))

(defn- group-toolbar
  [{:keys [selection-count can-create-group?]}]
  {:fx/type :h-box
   :spacing 4
   :children [(tool-button "chain-new-group" "New" {:name :folder-open} "New empty group"
                           :list/create-empty-group nil)
              (tool-button "chain-group-selection" "Group" {:name :folder-tree}
                           (str "Group the selected items (" (shortcuts/shortcut-text :g) ")")
                           :list/group-selected (or (zero? selection-count) (not can-create-group?)))]})

(defn- setup-background-drop!
  [node]
  (list-dnd/setup-container-drop-target! node #(list-address node)))

(defn- list-sidebar
  [{:keys [fx/context items labels menus show-enable-toggle?
           header-label empty-text allow-groups? component-id
           compact? scrollable?]}]
  (let [ui-state (fx/sub-ctx context subs/list-ui-state component-id)
        selection-count (count (:selected-ids ui-state))
        chain-depth (chains/nesting-depth items)
        can-create-group? (and allow-groups? (< chain-depth chains/max-nesting-depth))
        list-type (clipboard/list-type component-id)
        can-paste? (and (some? list-type) (fx/sub-ctx context subs/can-paste? list-type))
        rows-props {:labels labels
                    :ui (list-ui ui-state)
                    :show-enable-toggle? show-enable-toggle?
                    :menus menus
                    :depth 0
                    :parent-disabled? false}
        items-vbox {:fx/type :v-box
                    :spacing 4
                    :children (mapv #(row rows-props %) items)}
        items-content {:fx/type fx/ext-on-instance-lifecycle
                       :v-box/vgrow :always
                       :on-created setup-background-drop!
                       :on-advanced (fn [_ node] (setup-background-drop! node))
                       :desc (cond
                               (empty? items) {:fx/type :label
                                               :text empty-text
                                               :style-class "chain-empty-text"}
                               scrollable? {:fx/type :scroll-pane
                                            :fit-to-width true
                                            :fit-to-height false
                                            :hbar-policy :as-needed
                                            :style-class "scroll-pane-base"
                                            :content items-vbox}
                               :else items-vbox)}]
    {:fx/type :v-box
     :style-class "chain-sidebar"
     :children
     (if compact?
       [items-content]
       [{:fx/type :h-box
         :alignment :center-left
         :children (filterv some?
                            [{:fx/type :label
                              :text header-label
                              :style-class "header-section"}
                             {:fx/type :region :h-box/hgrow :always}
                             (when (pos? selection-count)
                               {:fx/type :label
                                :text (str selection-count " selected")
                                :style-class "chain-selection-count"})])}
        {:fx/type :label
         :text (str (shortcuts/shortcut-text "Click") " multi-select • Drag to reorder • "
                    (shortcuts/shortcut-text :g) " group")
         :style-class "chain-hint-text"}

        (when allow-groups?
          {:fx/type group-toolbar
           :selection-count selection-count
           :can-create-group? can-create-group?})

        {:fx/type :h-box
         :spacing 4
         :children [(tool-button "chain-copy-selection" "Copy" {:name :copy :style :regular}
                                 (str "Copy the selected items (" (shortcuts/shortcut-text :c) ")")
                                 :list/copy-selected (zero? selection-count))
                    (tool-button "chain-cut-selection" "Cut" {:name :scissors}
                                 (str "Cut the selected items (" (shortcuts/shortcut-text :x) ")")
                                 :list/cut-selected (zero? selection-count))
                    (tool-button "chain-paste-items" "Paste" {:name :clipboard}
                                 (str "Paste after the selection (" (shortcuts/shortcut-text :v) ")")
                                 :list/paste-items (not can-paste?))
                    (tool-button "chain-delete-selection" "Delete" {:name :trash-can}
                                 "Delete the selected items (Delete)"
                                 :list/delete-selected (zero? selection-count))]}
        items-content])}))

(defn- setup-keyboard-handlers!
  [^javafx.scene.Node node]
  (keys/claim-keys! node #{:delete :escape})
  (.addEventFilter
   node
   KeyEvent/KEY_PRESSED
   (on-fx-event
    (fn [^KeyEvent event]
      (when (keys/list-key-target? node event)
        (let [code (.getCode event)
              ctrl? (or (.isShortcutDown event) (.isControlDown event))
              {:keys [component-id items-path] :as address} (list-address node)
              handled? (cond
                         (nil? address) false

                         (and ctrl? (= code javafx.scene.input.KeyCode/C))
                         (do (send-selection! :list/copy-selected address) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/V))
                         (do (send-selection! :list/paste-items address) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/X))
                         (do (send-selection! :list/cut-selected address) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/A))
                         (do (select-all! component-id items-path) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/G))
                         (do (send-selection! :list/group-selected address) true)

                         (= code javafx.scene.input.KeyCode/DELETE)
                         (do (send-selection! :list/delete-selected address) true)

                         (= code javafx.scene.input.KeyCode/ESCAPE)
                         (do (clear-selection! component-id) true)

                         :else false)]
          (when handled?
            (.consume event))))))))

(defn list-editor
  "Complete hierarchical list editor with keyboard handling and event dispatch.
   This is the recommended component for most use cases.
   
   Selection state is managed internally in [:list-ui component-id] and can be
   read via subs/list-ui-state subscription.
   
   Props:
   - :items - Vector of items (required)
   - :component-id - Unique ID for state isolation (required)
   
   Label configuration (one of):
   - :get-item-label - Custom function item -> string
   - :item-id-key + :item-registry-fn - For registry lookup (always uses :name)
   
   Each label and menu function here (:get-item-label, :get-group-label,
   :item-registry-fn, :get-context-menu, :get-group-context-menu) is a
   top-level function, or [f & args], called (f args... item) (the
   registry's with the item's :item-id-key value): plain data with it, never
   a closure made in the caller's render, so the list's description stays
   equal while its inputs do and its rows don't render again.
   
   Event dispatch:
   - :on-change-event - Event type for items changed
   - :on-change-params - Base params for change event
   - :items-path - Direct path to items in state, or for an item's effects
     its owner, {:domain :entity-key :owner-id}: the item by its id, which
     the handlers find where it is when an input is handled
     (handlers.list/with-items-path)
   
   UI customization:
   - :header-label - Header text (default 'LIST')
   - :empty-text - Empty state text
   - :allow-groups? - Enable grouping (default true)
   - :fallback-label - Label for unknown items (default \"Unknown\")
   - :compact? - If true, hide toolbar/header chrome (default false)
   - :scrollable? - If true, wrap items in ScrollPane (default true)
   - :show-enable-toggle? - If false, rows have no enable checkbox (default true)
   - :get-context-menu - item -> its context menu's description, or nil
   - :get-group-context-menu - The same for a group (default :get-context-menu)"
  [{:keys [items component-id
           get-item-label get-group-label
           get-context-menu get-group-context-menu
           item-id-key item-registry-fn
           on-change-event on-change-params items-path
           header-label empty-text allow-groups? fallback-label
           compact? scrollable? show-enable-toggle?]
    :or {header-label "LIST"
         empty-text "No items"
         allow-groups? true
         fallback-label "Unknown"
         compact? false
         scrollable? true
         show-enable-toggle? true}}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [^javafx.scene.Node node]
                 (setup-keyboard-handlers! node)
                 (.setFocusTraversable node true))
   :desc {:fx/type :v-box
          :id (str "list-editor-"
                   (str/join "-"
                             (map #(if (keyword? %) (name %) (str %))
                                  (if (sequential? component-id)
                                    component-id
                                    [component-id]))))
          :user-data {::address (u/->map component-id items-path on-change-event on-change-params)}
          :children [(u/->map&
                      items header-label empty-text allow-groups? component-id
                      compact? scrollable? show-enable-toggle?
                      :fx/type list-sidebar
                      :v-box/vgrow :always
                      :labels (u/->map get-item-label get-group-label item-id-key item-registry-fn fallback-label)
                      :menus {:item get-context-menu
                              :group (or get-group-context-menu get-context-menu)})]}})
