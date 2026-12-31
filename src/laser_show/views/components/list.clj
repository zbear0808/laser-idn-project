(ns laser-show.views.components.list
  "A self-contained hierarchical list: multi-select, drag and drop, copy and paste (new
   ids), groups nested up to 3 deep, rename, keyboard shortcuts. Each edit is a :list/*
   event with the list's address (:list, chain.helpers/list-items-path), read from its
   node when the input comes (list-address), so it acts on the list then shown."
  (:require
   [clojure.string :as str]
   [clj-font-awesome.core :as fa]
   [cljfx.api :as fx]
   [laser-show.animation.chains :as chains]
   [laser-show.animation.item-tree :as item-tree]
   [laser-show.common.text :as phrases]
   [laser-show.common.util :as u]
   [laser-show.events.core :as events]
   [laser-show.state.clipboard :as clipboard]
   [laser-show.state.core :as state]
   [laser-show.subs :as subs]
   [laser-show.views.components.applied-value :as applied-value]
   [laser-show.views.components.list-dnd :as list-dnd]
   [laser-show.views.components.shortcuts :as shortcuts]
   [laser-show.views.components.text :as text]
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

(defn- send!
  ([address event-type] (send! address event-type {}))
  ([address event-type extra]
   (events/dispatch! (merge {:event/type event-type :list address} extra))))

(defn- click-mode
  [ctrl? shift?]
  (cond
    (and ctrl? shift?) :ctrl-shift
    shift? :shift
    ctrl? :ctrl
    :else :single))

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
    (cond-> ["group-header" "row" (str "group-depth-" d) (str "group-indent-" d)]
      selected? (conj "selected")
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
  (cond-> ["chain-item" "row" (str "item-indent-" (depth->class depth))]
    selected? (conj "selected")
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
  (when-let [address (list-address node)]
    (send! address :list/select-item {:item-id item-id :mode :context})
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
                           (when-let [address (when-not @menu-press? (list-address node))]
                             (let [button (.getButton event)
                                   click-count (.getClickCount event)
                                   ctrl? (or (.isShortcutDown event) (.isControlDown event))
                                   shift? (.isShiftDown event)]
                               (cond
                                 (= button MouseButton/PRIMARY)
                                 (do
                                   (if (= click-count 2)
                                     (send! address :list/start-rename {:item-id item-id})
                                     (send! address :list/select-item {:item-id item-id :mode (click-mode ctrl? shift?)}))
                                   (request-list-focus! node)
                                   (.consume event))

                                 (= button MouseButton/SECONDARY)
                                 (select-for-menu! node item-id)))))))))

(def ^:private list-actions
  (into {}
        (for [event-type [:list/copy-selected :list/cut-selected :list/paste-items :list/delete-selected
                          :list/create-empty-group :list/group-selected]]
          [event-type (fn [e] (some-> (event-address e) (send! event-type)))])))

(defn- enabled-box
  [address {:keys [id] :as item}]
  {:fx/type applied-value/applied-control
   :property :selected
   :address [address id :enabled?]
   :value (:enabled? item true)
   :on-change (fn [on?] {:event/type :list/set-enabled :list address :item-id id :enabled? on?})
   :desc {:fx/type :check-box}})

(defn- cancel-rename-in!
  [node]
  (some-> (list-address node) (send! :list/cancel-rename)))

(defn- rename-done!
  [^javafx.scene.control.TextField field]
  (.put (.getProperties field) ::rename-done true))

(defn- commit-rename-in!
  [^javafx.scene.control.TextField field]
  (rename-done! field)
  (when-let [address (list-address field)]
    (send! address :list/commit-rename
           {:item-id (:item-id (::rename (.getUserData field))) :new-name (.getText field)})))

(defn- finish-rename-in!
  [^javafx.scene.control.TextField field]
  (if (= (.getText field) (:shown (::rename (.getUserData field))))
    (do (rename-done! field)
        (cancel-rename-in! field))
    (commit-rename-in! field)))

(defn- rename-blurred!
  [^javafx.scene.control.TextField field]
  (when-not (.get (.getProperties field) ::rename-done)
    (finish-rename-in! field)))

(defn- rename-text-field
  [{:keys [item-id current-name style-class]}]
  (let [shown (or current-name "Untitled")]
    {:fx/type fx/ext-on-instance-lifecycle
     :on-created (fn [^javafx.scene.control.TextField node]
                   (.addListener (.focusedProperty node)
                                 (reify javafx.beans.value.ChangeListener
                                   (changed [_ _ _ focused?]
                                     (when-not focused?
                                       (rename-blurred! node)))))
                   (javafx.application.Platform/runLater
                    (fn []
                      (.requestFocus node)
                      (javafx.application.Platform/runLater #(.selectAll node)))))
     :desc {:fx/type :text-field
            :id (str "list-rename-" item-id)
            :text shown
            :style-class style-class
            :user-data {::rename {:item-id item-id :shown shown}}
            :on-action (fn [^javafx.event.ActionEvent e]
                         (finish-rename-in! (.getSource e)))
            :on-key-pressed (fn [^javafx.scene.input.KeyEvent e]
                              (when (= (.getCode e) javafx.scene.input.KeyCode/ESCAPE)
                                (.consume e)
                                (rename-done! (.getSource e))
                                (cancel-rename-in! (.getSource e))))}}))

(defn group-name
  "What a list calls group: its own name, else \"Group\"."
  [group]
  (or (phrases/own-name group) "Group"))

(defn- row-text
  [{:keys [get-item-label get-group-label item-id-key item-registry-fn fallback-label]} item]
  (if (chains/group? item)
    (if get-group-label (text/call-spec get-group-label item) (group-name item))
    (cond
      get-item-label (text/call-spec get-item-label item)
      (and item-id-key item-registry-fn) (or (phrases/own-name item)
                                             (:name (text/call-spec item-registry-fn (get item item-id-key)))
                                             fallback-label)
      :else (or (phrases/own-name item) fallback-label))))

(defn- rename-text
  [{:keys [get-item-name]} item label]
  (cond
    (chains/group? item) (phrases/own-name item)
    get-item-name (text/call-spec get-item-name item)
    :else label))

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
  [{:keys [group label rename-from depth selected? dragging? drop-position renaming? parent-disabled? menus] address :list}]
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
                                   (let [shown-list #(list-address node)]
                                     (list-dnd/setup-drag-source! node group-id shown-list)
                                     (list-dnd/setup-drag-target! node group-id true shown-list)
                                     (setup-click-handler! node group-id)))
                     :desc {:fx/type :h-box
                            :style-class header-classes
                            :alignment :center-left
                            :children [{:fx/type :button
                                        :graphic {:fx/type fa/icon
                                                  :name (if collapsed? :circle-chevron-right :circle-chevron-down)
                                                  :size 14
                                                  :style-class "group-collapse-icon"}
                                        :style-class "group-collapse-btn"
                                        :tooltip {:fx/type :tooltip :text (if collapsed? "Expand" "Collapse")}
                                        :on-action (fn [e] (some-> (event-address e) (send! :list/toggle-collapse {:item-id group-id})))}

                                       (enabled-box address group)

                                       (if renaming?
                                         {:fx/type rename-text-field
                                          :item-id group-id
                                          :current-name rename-from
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
                                        :on-action (fn [e] (some-> (event-address e) (send! :list/ungroup {:item-id group-id})))}]}}
        context-menu (some-> (:group menus) (text/call-spec group))]
    (with-menu context-menu header-node)))

(defn- list-item-card
  [{:keys [item label rename-from depth selected? dragging? drop-position renaming? parent-disabled? menus] address :list}]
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
                                 (let [shown-list #(list-address node)]
                                   (list-dnd/setup-drag-source! node item-id shown-list)
                                   (list-dnd/setup-drag-target! node item-id false shown-list)
                                   (setup-click-handler! node item-id)))
                   :desc {:fx/type :h-box
                          :style-class item-classes
                          :children [(enabled-box address item)

                                     (if renaming?
                                       {:fx/type rename-text-field
                                        :item-id item-id
                                        :current-name rename-from
                                        :style-class "list-item-name-input"}
                                       {:fx/type :label
                                        :text label
                                        :style-class name-classes})]}}
        context-menu (some-> (:item menus) (text/call-spec item))]
    (with-menu context-menu card-node)))

(declare render-list-item)

(defn- row
  [{:keys [labels ui menus depth parent-disabled?] address :list} item]
  (let [label (row-text labels item)]
    (cond-> {:fx/type render-list-item
             :fx/key (:id item)
             :list address
             :item item
             :depth depth
             :parent-disabled? parent-disabled?
             :label label
             :rename-from (rename-text labels item label)
             :ui (ui-within ui (row-ids item))
             :menus menus}
      (chains/group? item) (assoc :labels labels))))

(defn- render-list-item
  [{:keys [item depth parent-disabled? label rename-from ui menus labels] address :list}]
  (let [item-id (:id item)
        {:keys [selected dragging drop renaming]} ui
        own {:list address
             :depth depth
             :label label
             :rename-from rename-from
             :selected? (contains? selected item-id)
             :dragging? (contains? dragging item-id)
             :drop-position (when (and drop (= item-id (first drop))) (second drop))
             :renaming? (and (some? renaming) (= item-id renaming))
             :parent-disabled? parent-disabled?
             :menus menus}]
    (if (chains/group? item)
      (let [rows-props {:list address :labels labels :ui ui :menus menus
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
           :style-class (cond-> ["button" "compact"] (= :list/delete-selected event-type) (conj "danger"))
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
  [{:keys [fx/context items labels menus header-label header-action empty-text] address :list}]
  (let [ui-state (subs/list-ui context address items)
        selection-count (count (:selected-ids ui-state))
        chain-depth (chains/nesting-depth items)
        can-create-group? (< chain-depth chains/max-nesting-depth)
        list-type (clipboard/list-type address)
        can-paste? (and (some? list-type) (fx/sub-ctx context subs/can-paste? list-type))
        rows-props {:list address
                    :labels labels
                    :ui (list-ui ui-state)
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
                       :desc (if (empty? items)
                               {:fx/type :label
                                :text empty-text
                                :style-class "chain-empty-text"}
                               {:fx/type :scroll-pane
                                :fit-to-width true
                                :fit-to-height false
                                :hbar-policy :as-needed
                                :style-class "scroll-pane-base"
                                :content items-vbox})}]
    {:fx/type :v-box
     :style-class "chain-sidebar"
     :children
     [{:fx/type :h-box
       :spacing 8
       :alignment :center-left
       :children (filterv some?
                          [{:fx/type :label
                            :text header-label
                            :style-class "section-title"}
                           {:fx/type :region :h-box/hgrow :always}
                           (when (pos? selection-count)
                             {:fx/type :label
                              :text (str selection-count " selected")
                              :style-class "chain-selection-count"})
                           header-action])}
      {:fx/type :label
       :text (str (shortcuts/shortcut-text "Click") " multi-select • Drag to reorder • "
                  (shortcuts/shortcut-text :g) " group")
       :style-class ["label" "hint" "compact" "chain-hint-text"]}

      {:fx/type group-toolbar
       :selection-count selection-count
       :can-create-group? can-create-group?}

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
      items-content]}))

(defn- anything-selected?
  [^javafx.scene.Node node address]
  (seq (:selected-ids (item-tree/live-selection (get-in (state/get-raw-state) [:list-ui address])
                                                (::items (.getUserData node))))))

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
              address (list-address node)
              handled? (cond
                         (nil? address) false

                         (and ctrl? (= code javafx.scene.input.KeyCode/C))
                         (do (send! address :list/copy-selected) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/V))
                         (do (send! address :list/paste-items) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/X))
                         (do (send! address :list/cut-selected) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/A))
                         (do (send! address :list/select-all) true)

                         (and ctrl? (= code javafx.scene.input.KeyCode/G))
                         (do (send! address :list/group-selected) true)

                         (= code javafx.scene.input.KeyCode/DELETE)
                         (do (send! address :list/delete-selected) true)

                         (and (= code javafx.scene.input.KeyCode/ESCAPE)
                              (anything-selected? node address))
                         (do (send! address :list/clear-selection) true)

                         :else false)]
          (when handled?
            (.consume event))))))))

(defn list-id
  "The :id of the node of the list address names."
  [{:keys [domain entity-key owner-id]}]
  (->> (flatten [domain entity-key owner-id])
       (filter some?)
       (map #(if (keyword? %) (name %) (str %)))
       (str/join "-")
       (str "list-editor-")))

(defn list-editor
  "The list editor of the list :list names, its selection in [:list-ui address]. Every
   label and menu fn is a top-level fn or [f & args], never a closure, so its rows don't re-render.
   get-item-name: what a rename starts from, for a label that says more than the name."
  [{:keys [items
           get-item-label get-item-name get-group-label
           get-context-menu
           item-id-key item-registry-fn
           header-label header-action empty-text fallback-label]
    address :list}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [^javafx.scene.Node node]
                 (setup-keyboard-handlers! node)
                 (.setFocusTraversable node true))
   :desc {:fx/type :v-box
          :id (list-id address)
          :user-data {::address address
                      ::items items}
          :children [(u/->map&
                      items header-label header-action empty-text
                      :fx/type list-sidebar
                      :list address
                      :v-box/vgrow :always
                      :labels (u/->map get-item-label get-item-name get-group-label item-id-key item-registry-fn fallback-label)
                      :menus {:item get-context-menu
                              :group get-context-menu})]}})
