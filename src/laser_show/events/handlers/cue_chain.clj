(ns laser-show.events.handlers.cue-chain
  "Cue chain editor events (:cue-chain/*): open (by slot, which makes a cue in
   an empty one), and the edits of the cue :cue-key names, which do nothing ({})
   once it is gone: add a preset, a preset's params and colour and its effects
   (by the item's :id, where it is now), the banks' tabs and targets.
   Effect-level edits are :chain/* events with {:domain :cue-chains}."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-defs :as mod-defs]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.chain.params :as params]
            [laser-show.events.handlers.modulator :as modulator]
            [laser-show.events.helpers :as h]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]))

(defn- cue-of
  [state cue-key]
  (when (grid/cue-key? cue-key) (grid/chain state cue-key)))

(defn- cue-chain-path
  [state cue-key]
  (when (cue-of state cue-key) (grid/path cue-key :items)))

(defn- cue-item-path
  [state cue-key item-id]
  (let [items-path (cue-chain-path state cue-key)
        items (some->> items-path (get-in state))]
    (when (and (some? item-id) (sequential? items))
      (some->> (chains/find-path-by-id (vec items) item-id) (into items-path)))))

(defn- handle-cue-chain-open-editor
  [{:keys [col row state]}]
  (log/debug "Opening cue chain editor" {:col col :row row})
  (let [[state k] (grid/ensure-at state :cues [col row])]
    {:state (update-in state [:ui :dialogs :cue-chain-editor] merge
                       {:open? true
                        :cue-key k
                        :opened-empty? (grid/empty-chain? (grid/chain state k))
                        :active-preset-tab (get-in domains/ui-initial [:dialogs :cue-chain-editor :active-preset-tab])
                        :editing-name? false})
     :dispatch {:event/type :list/auto-select-single-item
                :component-id [:cue-chain col row]
                :items-path (grid/path k :items)}}))

(defn- handle-cue-chain-add-preset
  [{:keys [cue-key item-id params state]}]
  (if-let [items-path (cue-chain-path state cue-key)]
    (let [new-preset (chains/ensure-item-fields (cue-chains/create-preset-instance item-id {:params params}))]
      {:state (update-in state items-path (fnil conj []) new-preset)
       :dispatch {:event/type :list/select-item
                  :component-id (into [:cue-chain] (grid/slot-of state cue-key))
                  :item-id (:id new-preset)
                  :mode :single}})
    {}))

(defn- handle-cue-chain-add-effect-from-bank
  [{:keys [cue-key owner-id item-id state]}]
  (if-let [owner-path (cue-item-path state cue-key owner-id)]
    (if-let [params-map (effects/get-default-params item-id)]
      (let [new-effect (chains/ensure-item-fields {:effect-id item-id
                                              :params params-map})
            new-effect-id (:id new-effect)
            target-path (conj owner-path :effects)
            current-effects (get-in state target-path [])]
        {:state (-> state
                    (assoc-in target-path (conj current-effects new-effect)))
         :dispatch {:event/type :list/select-item
                    :component-id (into [:item-effects] (grid/slot-of state cue-key))
                    :item-id new-effect-id
                    :mode :single}})
      {:state state})
    {}))

(defn- preset-edit
  [{:keys [cue-key item-id state]} f]
  (let [config (chain-paths/chain-config :cue-chains (grid/key-id cue-key))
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

(defn- handle-apply-look
  [{:keys [look-id] :as event}]
  (preset-edit event (fn [state config path]
                       (let [item-path (into (:items-path config) path)
                             look (presets/look-params (:preset-id (get-in state item-path)) look-id)]
                         (if look
                           (update-in state (conj item-path :params) merge look)
                           state)))))

(defn- handle-cue-chain-set-preset-tab
  [{:keys [tab-id state]}]
  {:state (assoc-in state [:ui :dialogs :cue-chain-editor :active-preset-tab] tab-id)})

(defn- handle-cue-chain-set-effect-tab
  [{:keys [tab-id state]}]
  {:state (assoc-in state [:ui :dialogs :cue-chain-editor :active-effect-tab] tab-id)})

(defn- handle-cue-chain-set-item-effects
  [{:keys [cue-key item-id items state]}]
  (if-let [item-path (cue-item-path state cue-key item-id)]
    {:state (assoc-in state (conj item-path :effects) items)}
    {}))

(defn- with-target
  [m t]
  (if (some? t) (assoc m :target t) (dissoc m :target)))

(defn- handle-cue-chain-set-target
  [{:keys [cue-key state] :as event}]
  (if (cue-of state cue-key)
    {:state (update-in state (grid/path cue-key) #(-> % (dissoc :target-steps) (with-target (h/chosen-target event))))}
    {}))

(defn- handle-cue-chain-set-item-target
  [{:keys [cue-key item-id state] :as event}]
  (if-let [item-path (cue-item-path state cue-key item-id)]
    {:state (update-in state item-path with-target (h/chosen-target event))}
    {}))

(def ^:private speed-range
  {:min 0.25 :max 4.0})

(defn- speed-number
  [v]
  (when-let [d (cue-timing/finite v)]
    (Math/clamp (double d) (double (:min speed-range)) (double (:max speed-range)))))

(defn- with-speed
  [cue speed]
  (if (and (number? speed) (== 1.0 (double speed))) (dissoc cue :speed) (assoc cue :speed speed)))

(defn- knob-speed
  [knob {:keys [mod-type mod-param-key knob-toggle?] on? :fx/event :as event}]
  (cond
    knob-toggle? (cond
                   (and on? (mod/knob? knob)) nil
                   on? (mod-defs/build-default-modulator :midi speed-range)
                   (mod/knob? knob) (speed-number (reg/get-static-value knob 1.0)))
    (not (mod/knob? knob)) nil
    mod-type (when (and (= :external (:category (reg/get-modulator mod-type))) (not= mod-type (:type knob)))
               (merge (mod-defs/build-default-modulator mod-type speed-range) (select-keys knob [:min :max])))
    mod-param-key (when-let [field (u/seek #(= mod-param-key (:key %)) (reg/get-params (:type knob)))]
                    (some->> (modulator/field-value field event) (assoc knob mod-param-key)))))

(defn- typed-speed
  [{:keys [text] :as event}]
  (speed-number (if (string? text) (parse-double (str/trim text)) (h/first-some (:value event) (:fx/event event)))))

(defn- handle-cue-chain-set-speed
  [{:keys [cue-key state mod-type mod-param-key knob-toggle?] :as event}]
  (if-let [cue (cue-of state cue-key)]
    (let [speed (if (or knob-toggle? mod-type mod-param-key)
                  (knob-speed (:speed cue) event)
                  (typed-speed event))
          cue' (when (some? speed) (with-speed cue speed))]
      (if (and cue' (not= cue' cue))
        {:state (assoc-in state (grid/path cue-key) cue')}
        {}))
    {}))

(defn- handle-cue-chain-set-name
  [{:keys [cue-key name state]}]
  (if (cue-of state cue-key)
    {:state (-> state
                (assoc-in (grid/path cue-key :name) (when (seq name) name))
                (assoc-in [:ui :dialogs :cue-chain-editor :editing-name?] false))}
    {}))

(defn- handle-cue-chain-set-trigger-mode
  [{:keys [cue-key fx/event state]}]
  (if (cue-of state cue-key)
    {:state (assoc-in state (grid/path cue-key :trigger-mode) (or (:id event) :toggle))}
    {}))

(defn handle
  "Handles a :cue-chain/* event; effect lists, params, curves and UI modes
   are :chain/* events with {:domain :cue-chains :entity-key cue-id}."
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
    :cue-chain/set-speed (handle-cue-chain-set-speed event)
    
    :cue-chain/update-preset-param (handle-update-preset-param event)
    :cue-chain/update-preset-param-from-text (handle-update-preset-param-from-text event)
    :cue-chain/update-preset-color (handle-update-preset-color event)
    :cue-chain/apply-look (handle-apply-look event)
    
    :cue-chain/set-name (handle-cue-chain-set-name event)
    
    :cue-chain/set-trigger-mode (handle-cue-chain-set-trigger-mode event)
    
    {}))
