(ns laser-show.views.dialogs.cue-chain-editor
  "The cue chain editor: the cue's items and an item's effects on the left, the preset
   and effect banks with their parameters on the right; both lists multi-select, copy
   and paste, drag to reorder and group."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.chains :as chains]
            [laser-show.events.core :as events]
            [laser-show.views.components.list :as list-view]
            [laser-show.views.components.inline-edit :as inline-edit]
            [laser-show.views.components.preset-bank :as preset-bank]
            [laser-show.views.components.preset-param-editor :as preset-param-editor]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.effect-bank :as effect-bank]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.modulator-param-control :as mod-param]
            [laser-show.views.components.text :as text]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.reroute-editor :as reroute-editor]
            [laser-show.views.dialogs.common :as common]
            [laser-show.routing.targets :as targets]
            [laser-show.state.grid :as grid]
            [clojure.string :as str]))

(defn- editor-cue
  [context]
  (let [{:keys [cue col row] :as dialog-data} (fx/sub-ctx context subs/dialog-data :cue-chain-editor)
        k (if (uuid? cue) (grid/cue-key cue) (fx/sub-ctx context subs/cue-key-at col row))
        [col row] (or (some->> k (fx/sub-ctx context subs/key-slot)) [col row])]
    (assoc dialog-data :key k :col col :row row)))

(defn- effect-bank-tabs
  [{:keys [col row item-id active-effect-tab]}]
  {:fx/type effect-bank/effect-bank
   :active-tab active-effect-tab
   :on-tab-change {:event/type :cue-chain/set-effect-tab}
   :item-event-template {:event/type :cue-chain/add-effect-from-bank
                         :col col
                         :row row
                         :owner-id item-id}
   :scope :item})

(defn- item-effect-parameter-editor
  [{:keys [fx/context cue-key item-path item selected-effect-ids dialog-data]}]
  (let [item-effects (:effects item [])
        [effect-path selected-effect] (chains/sole-selected item-effects selected-effect-ids)
        effect-def (when selected-effect
                     (fx/sub-ctx context subs/effect-descriptor (:effect-id selected-effect)))]
    (if selected-effect
      {:fx/type param-editor/effect-parameter-editor
       :domain :cue-chains
       :entity-key (grid/key-id cue-key)
       :effect-path effect-path
       :item-path item-path
       :owner-id (:id item)
       :effect selected-effect
       :effect-def effect-def
       :dialog-data dialog-data}
      {:fx/type :v-box
       :spacing 8
       :style-class "dialog-section"
       :children [{:fx/type :label
                   :text "PARAMETERS"
                   :style-class "header-section"}
                  {:fx/type :label
                   :text "Select an effect from the chain"
                   :style-class "dialog-placeholder-text"}]})))

(def ^:private cue-target-tooltip
  "Where the cue's content goes, unless an item, a group or a track sets its own")

(defn- routing-label
  [{:keys [names explain]} base-name item]
  (let [res (get-in explain [:items (:id item)])
        t (:target res)
        where (if (or (nil? t) (= :all t)) "All" (targets/target-text names t))
        from (some-> (targets/from-text res) (str/replace #"^from " ""))]
    (str base-name " [" where (when from (str " · " from)) "]")))

(defn- cue-chain-item-name
  [item]
  (or (text/own-name item) (presets/item-name item) "Unknown Preset"))

(defn- cue-chain-item-label
  [menu-ctx item]
  (routing-label menu-ctx (cue-chain-item-name item) item))

(defn- cue-chain-group-label
  [menu-ctx group]
  (routing-label menu-ctx (or (text/own-name group) "Group") group))

(defn- item-menu-target
  [context col row item-id]
  (let [items (:items (fx/sub-ctx context subs/cue-cell-chain col row))]
    (when-let [item-path (chains/find-path-by-id items item-id)]
      (let [item (get-in items item-path)]
        {:own (:target item) :group? (chains/group? item)}))))

(defn- item-target-menu
  [{:keys [fx/context col row item-id]}]
  (let [{:keys [own group?] :as target} (fx/sub-ctx context item-menu-target col row item-id)
        explain (fx/sub-ctx context routing-subs/target-explain (fx/sub-ctx context subs/cue-key-at col row))]
    {:fx/type :context-menu
     :items (if target
              (let [rows (target-control/menu-model (assoc (target-control/menu-context context)
                                                           :scope (if group? :group :item)
                                                           :own own
                                                           :inherited (get-in explain [:item-inherits item-id])))]
                [{:fx/type :menu
                  :text "Target"
                  :items (target-control/menu-items rows {:event/type :cue-chain/set-item-target
                                                          :col col
                                                          :row row
                                                          :item-id item-id})}])
              [])}))

(defn- cue-chain-context-menu
  [col row item-or-group]
  {:fx/type item-target-menu :col col :row row :item-id (:id item-or-group)})

(defn- middle-section
  [{:keys [fx/context col row cue-key active-preset-tab selected-item]}]
  (let [is-preset? (and selected-item (= :preset (:type selected-item)))
        is-group? (and selected-item (chains/group? selected-item))
        explain (fx/sub-ctx context routing-subs/target-explain cue-key)
        item-target (fn [scope]
                      {:fx/type target-control/target-field
                       :id "target-chip-item"
                       :from-id "target-from-item"
                       :scope scope
                       :own (:target selected-item)
                       :inherited (get-in explain [:item-inherits (:id selected-item)])
                       :on-set {:event/type :cue-chain/set-item-target :col col :row row :item-id (:id selected-item)}
                       :tooltip (if (= :group scope)
                                  "Where the group's content goes, unless an item in it sets its own"
                                  "Where this preset goes")})]
    {:fx/type :v-box
     :spacing 0
     :children (filterv
                some?
                [{:fx/type preset-bank/preset-bank
                  :item-event-template {:event/type :cue-chain/add-preset :col col :row row}
                  :import-disabled? false
                  :active-tab active-preset-tab
                  :on-tab-change {:event/type :cue-chain/set-preset-tab}}

                 (if is-preset?
                   {:fx/type :v-box
                    :v-box/vgrow :always
                    :spacing 4
                    :children [{:fx/type :h-box
                                :style-class "dialog-section"
                                :children [(item-target :item)]}
                               {:fx/type preset-param-editor/preset-param-editor
                                :v-box/vgrow :always
                                :cell [col row]
                                :preset-instance selected-item}]}
                   (when is-group?
                     {:fx/type :v-box
                      :style-class "dialog-section"
                      :v-box/vgrow :always
                      :spacing 8
                      :children [{:fx/type :label
                                  :text "GROUP PROPERTIES"
                                  :style-class "header-section"}
                                 {:fx/type :label
                                  :text (str "Name: " (:name selected-item "Unnamed Group"))
                                  :style-class "group-properties-label"}
                                 {:fx/type :label
                                  :text (str "Items: " (count (:items selected-item [])))
                                  :style-class "group-properties-label"}
                                 (item-target :group)
                                 {:fx/type :label
                                  :text "Items inside inherit this target unless they have their own."
                                  :style-class "dialog-placeholder-text"}]}))

                 (when (not selected-item)
                   {:fx/type :v-box
                    :v-box/vgrow :always
                    :style-class "dialog-section"
                    :children [{:fx/type :label
                                :text "ITEM PROPERTIES"
                                :style-class "header-section"}
                               {:fx/type :label
                                :text "Select a preset or group from the chain"
                                :style-class "dialog-placeholder-text"}]})])}))

(defn- cue-chain-editor-content
  [{:keys [fx/context]}]
  (let [dialog-data (editor-cue context)
        {:keys [col row active-preset-tab active-effect-tab item-effects-ui] cue-key :key} dialog-data
        cue-id (grid/key-id cue-key)

        cue-list-state (fx/sub-ctx context subs/list-ui-state [:cue-chain col row])
        selected-ids (:selected-ids cue-list-state #{})

        item-effects-list-state (fx/sub-ctx context subs/list-ui-state [:item-effects col row])
        selected-effect-ids (:selected-ids item-effects-list-state #{})

        cue-chain (fx/sub-ctx context subs/cue-chain-of cue-key)

        [first-selected-path selected-item] (chains/sole-selected (:items cue-chain) selected-ids)
        first-selected-id (:id selected-item)
        has-item? (boolean selected-item)
        item-effects (:effects selected-item [])

        effect-dialog-data (merge dialog-data item-effects-ui {:item-effects-ui item-effects-ui})

        label-ctx {:names (fx/sub-ctx context routing-subs/names-ctx)
                   :explain (fx/sub-ctx context routing-subs/target-explain cue-key)}
        effect-descriptors (fx/sub-ctx context subs/effect-descriptors)

        chain-name (:name cue-chain)
        default-name (common/default-name col row)
        editing-name? (:editing-name? dialog-data false)]
    {:fx/type :v-box
     :spacing 0
     :style-class "dialog-content"
     :pref-width 1120
     :pref-height 760
     :children [{:fx/type :h-box
                 :alignment :center-left
                 :style-class "dialog-header"
                 :children [{:fx/type inline-edit/inline-edit-text
                             :id-prefix "cue-chain"
                             :dialog-id :cue-chain-editor
                             :value chain-name
                             :placeholder default-name
                             :editing? editing-name?
                             :on-commit {:event/type :cue-chain/set-name
                                         :col col
                                         :row row}}]}
                {:fx/type :h-box
                 :spacing 0
                 :v-box/vgrow :always
                 :children [{:fx/type :v-box
                             :style-class "cue-chain-left-column"
                             :children [{:fx/type :v-box
                                         :pref-height 300
                                         :children [{:fx/type list-view/list-editor
                                                     :v-box/vgrow :always
                                                     :items (:items cue-chain)
                                                     :component-id [:cue-chain col row]
                                                     :item-id-key :preset-id
                                                     :item-registry-fn presets/presets-by-id
                                                     :fallback-label "Unknown Preset"
                                                     :get-item-label [cue-chain-item-label label-ctx]
                                                     :get-item-name cue-chain-item-name
                                                     :get-group-label [cue-chain-group-label label-ctx]
                                                     :get-context-menu [cue-chain-context-menu col row]
                                                     :on-change-event :chain/set-items
                                                     :on-change-params {:domain :cue-chains :entity-key cue-id}
                                                     :items-path (grid/path cue-key :items)
                                                     :header-label "CUE CHAIN"
                                                     :empty-text "No presets\nAdd from bank →"}]}

                                        {:fx/type :v-box
                                         :v-box/vgrow :always
                                         :style-class "dialog-separator"
                                         :children (if has-item?
                                                     [{:fx/type list-view/list-editor
                                                       :v-box/vgrow :always
                                                       :items item-effects
                                                       :component-id [:item-effects col row]
                                                       :item-id-key :effect-id
                                                       :item-registry-fn [get effect-descriptors]
                                                       :fallback-label "Unknown Effect"
                                                       :on-change-event :cue-chain/set-item-effects
                                                       :on-change-params {:col col :row row :item-id first-selected-id}
                                                       :items-path {:domain :cue-chains :entity-key cue-id :owner-id first-selected-id}
                                                       :header-label "ITEM EFFECTS"
                                                       :empty-text "No effects\nAdd from bank →"
                                                       :allow-groups? true}]
                                                     [{:fx/type :v-box
                                                       :v-box/vgrow :always
                                                       :style-class "dialog-placeholder"
                                                       :alignment :center
                                                       :children [{:fx/type :label
                                                                   :text "Select an item above\nto edit its effects"
                                                                   :style-class "dialog-placeholder-text"}]}])}]}

                            {:fx/type :v-box
                             :h-box/hgrow :always
                             :spacing 0
                             :children (filterv some?
                                                [{:fx/type middle-section
                                                  :col col :row row :cue-key cue-key
                                                  :active-preset-tab active-preset-tab
                                                  :selected-item selected-item}

                                                 (when has-item?
                                                   {:fx/type effect-bank-tabs
                                                    :col col :row row
                                                    :item-id first-selected-id
                                                    :active-effect-tab active-effect-tab})

                                                 (when (and has-item? (seq selected-effect-ids))
                                                   {:fx/type item-effect-parameter-editor
                                                    :v-box/vgrow :always
                                                    :cue-key cue-key
                                                    :item-path first-selected-path
                                                    :item selected-item
                                                    :selected-effect-ids selected-effect-ids
                                                    :dialog-data effect-dialog-data})])}]}

                {:fx/type load-warning/cue-load-warning
                 :cue-key cue-key}

                {:fx/type :h-box
                 :alignment :center-left
                 :spacing 12
                 :style-class "dialog-footer"
                 :children [{:fx/type target-control/target-field
                             :id "target-chip-cue"
                             :from-id "target-from-cue"
                             :scope :cue
                             :cue-key cue-key
                             :own (:target cue-chain)
                             :inherited (targets/cue-fallback nil (fx/sub-ctx context routing-subs/column-target col)
                                                              (fx/sub-ctx context routing-subs/default-target) col)
                             :on-set {:event/type :cue-chain/set-target :col col :row row}
                             :tooltip cue-target-tooltip}
                            {:fx/type reroute-editor/reroute-field
                             :cue-key cue-key}
                            {:fx/type common/trigger-mode-dropdown
                             :col col
                             :row row
                             :trigger-mode (:trigger-mode cue-chain)}
                            {:fx/type mod-param/knob-number-control
                             :owner :cue
                             :field :speed
                             :label "Speed"
                             :value (:speed cue-chain)
                             :param-spec {:min 0.25 :max 4.0 :default 1.0}
                             :event {:event/type :cue-chain/set-speed :col col :row row}}
                            (assoc (common/controls-button col row :cue)
                                   :id "cue-chain-triggers"
                                   :tooltip {:fx/type :tooltip
                                             :text "The keys, MIDI and OSC messages that play this cue"})
                            {:fx/type :region
                             :h-box/hgrow :always}
                            {:fx/type :button
                             :id "cue-chain-new-show"
                             :text "New Show from Cue"
                             :min-width :use-pref-size
                             :style-class "button-secondary"
                             :tooltip {:fx/type :tooltip
                                       :text "Copy this cue into a new timeline show (the cue stays here)"}
                             :on-action (fn [_]
                                          (events/dispatch! {:event/type :ui/close-dialog
                                                             :dialog-id :cue-chain-editor})
                                          (events/dispatch! {:event/type :shows/new-from-cue
                                                             :col col
                                                             :row row}))}
                            (assoc (common/close-button :cue-chain-editor) :id "cue-chain-close")]}]}))

(defn cue-chain-editor-dialog
  [{:keys [fx/context]}]
  (let [{:keys [col row] cue-key :key} (editor-cue context)
        chain-name (:name (fx/sub-ctx context subs/cue-chain-of cue-key))]
    {:fx/type common/dialog-stage
     :dialog-id :cue-chain-editor
     :title (common/window-title "Cue Chain Editor" chain-name col row)
     :min-width 960
     :min-height 640
     :content {:fx/type cue-chain-editor-content}}))
