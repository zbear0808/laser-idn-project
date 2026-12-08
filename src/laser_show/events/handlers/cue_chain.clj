(ns laser-show.events.handlers.cue-chain
  "Event handlers for cue chain operations (presets and groups).
   
   The cue chain editor allows building complex cues by combining multiple
   presets with per-preset effect chains.
   
   This file handles cue-chain-specific operations:
   - Editor lifecycle (open)
   - Preset management (add)
   - A preset's own parameters and colour, by the item's :id and the cue's
     cell, found where the item is when the edit is handled (follow-up N10)
   - An item's effects: its effects list's changes and the effect bank's
     adds, by the item's :id the same way (follow-up N14)
   - Tab switching (preset banks, effect banks)
   - Targets: the cue's and each item's (zones plan Z4)
   
   Effect-level operations have moved to chain.clj:
   - Effect CRUD (add, remove, set-enabled)
   - Parameter updates (update-param, update-param-from-text)
   - Spatial and curve editing
   - UI mode switching
   
   UI components should use :chain/* events with {:domain :cue-chains}
   for cue-chain item operations and effect parameter editing."
  (:require [clojure.tools.logging :as log]
            [laser-show.events.helpers :as h]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.effects :as effects]
            [laser-show.events.handlers.chain.params :as params]
            [laser-show.routing.targets :as targets]
            [laser-show.state.domains :as domains]))

(defn- cue-chain-path
  [col row]
  [:chains :cue-chains [col row] :items])

(defn- cue-item-path
  [state col row item-id]
  (let [items-path (cue-chain-path col row)
        items (get-in state items-path)]
    (when (and (some? item-id) (sequential? items))
      (some->> (chains/find-path-by-id (vec items) item-id) (into items-path)))))

(defn- handle-cue-chain-open-editor
  [{:keys [col row state]}]
  (log/debug "Opening cue chain editor" {:col col :row row})
  {:state (-> state
              (update-in [:ui :dialogs :cue-chain-editor] merge
                         {:open? true
                          :col col
                          :row row
                          :active-preset-tab (get-in domains/ui-initial [:dialogs :cue-chain-editor :active-preset-tab])
                          :selected-effect-id nil
                          :item-effects-ui {}
                          :editing-name? false}))
   :dispatch {:event/type :list/auto-select-single-item
              :component-id [:cue-chain col row]
              :items-path [:chains :cue-chains [col row] :items]}})

(defn- handle-cue-chain-add-preset
  [{:keys [col row item-id params state]}]
  (let [new-preset (h/ensure-item-fields (cue-chains/create-preset-instance item-id {:params params}))
        new-preset-id (:id new-preset)]
    {:state (-> state
                (update-in (cue-chain-path col row) (fnil conj []) new-preset))
     :dispatch {:event/type :list/select-item
                :component-id [:cue-chain col row]
                :item-id new-preset-id
                :mode :single}}))

(defn- handle-cue-chain-add-effect-from-bank
  [{:keys [col row owner-id item-id state]}]
  (if-let [owner-path (cue-item-path state col row owner-id)]
    (if-let [params-map (effects/get-default-params item-id)]
      (let [new-effect (h/ensure-item-fields {:effect-id item-id
                                              :params params-map})
            new-effect-id (:id new-effect)
            target-path (conj owner-path :effects)
            current-effects (get-in state target-path [])]
        {:state (-> state
                    (assoc-in target-path (conj current-effects new-effect)))
         :dispatch {:event/type :list/select-item
                    :component-id [:item-effects col row]
                    :item-id new-effect-id
                    :mode :single}})
      {:state state})
    {}))

(defn- preset-edit
  [{:keys [col row item-id state]} f]
  (let [config (chain-paths/chain-config :cue-chains [col row])
        items (get-in state (:items-path config))
        path (when (and (some? item-id) (sequential? items))
               (chains/find-path-by-id (vec items) item-id))
        item-path (when path (into (:items-path config) path))]
    (if (and path (some? (:preset-id (get-in state item-path))))
      (let [new-state (f state config path)]
        (if (= (get-in state item-path) (get-in new-state item-path))
          {}
          {:state new-state}))
      {})))

(defn- handle-update-preset-param
  [event]
  (preset-edit event #(params/handle-update-param %1 %2 (assoc (select-keys event [:param-key :fx/event :value])
                                                               :effect-path %3))))

(defn- handle-update-preset-param-from-text
  [event]
  (preset-edit event #(params/handle-update-param-from-text %1 %2 (assoc (select-keys event [:param-key :min :max :is-int? :text])
                                                                         :effect-path %3))))

(defn- handle-update-preset-color
  [event]
  (preset-edit event #(params/write-color %1 %2 %3 (params/color-value event))))

(defn- handle-cue-chain-set-preset-tab
  [{:keys [tab-id state]}]
  {:state (assoc-in state [:ui :dialogs :cue-chain-editor :active-preset-tab] tab-id)})

(defn- handle-cue-chain-set-effect-tab
  [{:keys [tab-id state]}]
  {:state (assoc-in state [:ui :dialogs :cue-chain-editor :active-effect-tab] tab-id)})

(defn- handle-cue-chain-set-item-effects
  [{:keys [col row item-id items state]}]
  (if-let [item-path (cue-item-path state col row item-id)]
    {:state (assoc-in state (conj item-path :effects) items)}
    {}))

(defn- chosen-target
  [{:keys [fx/event] :as e}]
  (let [t (if (contains? e :target) (:target e) (:id event))]
    (when-not (= :inherit t)
      (targets/normalize-target t))))

(defn- with-target
  [m t]
  (if (some? t) (assoc m :target t) (dissoc m :target)))

(defn- handle-cue-chain-set-target
  [{:keys [col row state] :as event}]
  (if-let [cue (get-in state [:chains :cue-chains [col row]])]
    {:state (assoc-in state [:chains :cue-chains [col row]] (with-target cue (chosen-target event)))}
    {:state state}))

(defn- handle-cue-chain-set-item-target
  [{:keys [col row item-id state] :as event}]
  (let [items-path (cue-chain-path col row)
        item-path (when (some? item-id)
                    (chains/find-path-by-id (get-in state items-path) item-id))]
    (if item-path
      {:state (update-in state (into items-path item-path) with-target (chosen-target event))}
      {})))

(defn- handle-cue-chain-set-name
  [{:keys [col row name state]}]
  (let [name-path [:chains :cue-chains [col row] :name]]
    {:state (-> state
                (assoc-in name-path (when (seq name) name))
                (assoc-in [:ui :dialogs :cue-chain-editor :editing-name?] false))}))

(defn- handle-cue-chain-set-trigger-mode
  [{:keys [col row fx/event state]}]
  (let [mode (or (:mode event) (:id event) :toggle)
        mode-path [:chains :cue-chains [col row] :trigger-mode]]
    (log/debug "Setting per-cue trigger mode:" {:col col :row row :mode mode :fx-event event})
    {:state (-> state
                (assoc-in mode-path mode))}))

(defn handle
  "Dispatch cue chain events to their handlers.
   
   Accepts events with :event/type in the :cue-chain/* namespace.
   
   Note: Effect CRUD, parameter, curve, and UI mode operations should use :chain/* events:
   - :chain/add-item, :chain/set-items
   - :chain/update-param, :chain/update-param-from-text
   - :chain/add-curve-point, :chain/update-curve-point, :chain/remove-curve-point
   - :chain/set-active-curve-channel
   - :chain/update-spatial-params
   - :chain/set-ui-mode
   
   Pass {:domain :cue-chains :entity-key [col row]} to these events."
  [{:keys [event/type] :as event}]
  (case type
    :cue-chain/open-editor (handle-cue-chain-open-editor event)
    
    :cue-chain/add-preset (handle-cue-chain-add-preset event)
    
    :cue-chain/add-effect-from-bank (handle-cue-chain-add-effect-from-bank event)
    
    :cue-chain/set-preset-tab (handle-cue-chain-set-preset-tab event)
    :cue-chain/set-effect-tab (handle-cue-chain-set-effect-tab event)
    
    :cue-chain/set-item-effects (handle-cue-chain-set-item-effects event)
    
    :cue-chain/set-target (handle-cue-chain-set-target event)
    :cue-chain/set-item-target (handle-cue-chain-set-item-target event)
    
    :cue-chain/update-preset-param (handle-update-preset-param event)
    :cue-chain/update-preset-param-from-text (handle-update-preset-param-from-text event)
    :cue-chain/update-preset-color (handle-update-preset-color event)
    
    :cue-chain/set-name (handle-cue-chain-set-name event)
    
    :cue-chain/set-trigger-mode (handle-cue-chain-set-trigger-mode event)
    
    {}))
