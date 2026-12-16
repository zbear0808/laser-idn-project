(ns laser-show.events.handlers.effects
  "Effects grid cell events (:effects/*): toggle, clear, copy, paste and
   move a cell, make an empty one a tap reaction, and effect files
   (state.cell-file): a cell saved to one, one loaded into a cell, off.
   Effect-level edits are :chain/* events with {:domain :effect-chains}."
 (:require [laser-show.animation.chains :as chains]
           [laser-show.animation.effects :as effects]
           [laser-show.common.notice :as notice]
           [laser-show.events.helpers :as h]
           [laser-show.common.timing :as timing]
           [laser-show.state.clipboard :as clipboard]
           [laser-show.state.domains :as domains]
           [laser-show.state.extractors :as ex]
           [laser-show.vibes.reactions :as reactions]
           [laser-show.vibes.refs :as refs]))

(defn- handle-effects-toggle-cell
  [{:keys [col row state] :as event}]
  (let [explicit-value (get event :fx/event)
        cell (get-in state [:chains :effect-chains [col row]])
        current-active (:active? cell false)
        new-active (if (some? explicit-value)
                     explicit-value
                     (not current-active))]
    (if (nil? cell)
      {:state (assoc-in state [:effects :selected-cell] [col row])}
      {:state (-> state
                  (assoc-in [:chains :effect-chains [col row] :active?] new-active)
                  (assoc-in [:effects :selected-cell] [col row]))})))

(defn- handle-effects-clear-cell
  [{:keys [col row state]}]
  {:state (-> state
              (update-in [:chains :effect-chains] dissoc [col row])
              (update-in [:config :input :trigger-map] refs/remove-trigger-targets [col row] :trigger-effect)
              (refs/remove-fx [col row]))})

(defn- handle-effects-copy-cell
  [{:keys [col row state] :as event}]
  (h/handle-copy-to-clipboard state
                              [:chains :effect-chains [col row]]
                              :effects-cell
                              (timing/current-time-ms event)))

(defn- handle-effects-paste-cell
  [{:keys [col row] :as event}]
  (h/with-clipboard event
    (fn [state clip]
      (when (clipboard/accepts? clip :effects-cell)
        {:state (assoc-in state [:chains :effect-chains [col row]]
                          (chains/fresh-ids (clipboard/payload clip :effects-cell)))}))))

(defn- handle-effects-move-cell
  [{:keys [from-col from-row to-col to-row state]}]
  (let [cell-data (get-in state [:chains :effect-chains [from-col from-row]])]
    (if (:has-content? (chains/stored-effect-content (:items cell-data)))
      {:state (-> state
                  (update-in [:chains :effect-chains] dissoc [from-col from-row])
                  (assoc-in [:chains :effect-chains [to-col to-row]] cell-data)
                  (update-in [:config :input :trigger-map]
                             refs/move-trigger-targets [from-col from-row] [to-col to-row] :trigger-effect)
                  (refs/move-fx [from-col from-row] [to-col to-row]))}
      {:state state})))

(defn- handle-effects-new-reaction
  [{:keys [col row kind state]}]
  (if-let [cell (and (not (:has-content? (chains/stored-effect-content (get-in state [:chains :effect-chains [col row] :items]))))
                     (reactions/reaction-cell kind nil))]
    {:state (-> state
                (assoc-in [:chains :effect-chains [col row]]
                          (-> cell
                              (update :items #(mapv chains/ensure-item-fields %))
                              (assoc :active? (not= :flash-fx (:into (reactions/template kind))))))
                (assoc-in [:effects :selected-cell] [col row]))}
    {:state state}))

(defn- effects-content?
  [state col row]
  (:has-content? (chains/stored-effect-content (get-in state [:chains :effect-chains [col row] :items]))))

(defn- save-effects
  [state col row folder]
  (if (effects-content? state col row)
    {:state state
     :cell-file/write {:kind :effect
                       :folder folder
                       :cell (get-in state [:chains :effect-chains [col row]])
                       :on-result {:event/type :browser/file-saved}}}
    {:state state}))

(defn- handle-effects-save-to-project
  [{:keys [col row state]}]
  (if-let [folder (ex/project-folder state)]
    (save-effects state col row folder)
    (notice/show-notice state "Save the show first: a cell is saved in the show's folder." :info)))

(defn- handle-effects-save-file
  [{:keys [col row folder state]}]
  (if (string? folder)
    (save-effects state col row folder)
    {:state state}))

(defn- loaded
  [state col row cell]
  (assoc-in state [:chains :effect-chains [col row]] (assoc (chains/fresh-ids cell) :active? false)))

(defn- example-effect
  [state path example-cell]
  (some #(when (and (= :example-effect (:kind %)) (= example-cell (:cell %))) (:effects %))
        (get-in state [:ui :browser :listings path :entries])))

(defn- handle-effects-drop-file
  [{:keys [col row path kind example-cell state]}]
  (if (and (string? path) (nat-int? col) (nat-int? row))
    (case kind
      :effect {:state state
               :cell-file/read {:kind :effect
                                :path path
                                :on-result (h/for-document {:event/type :effects/file-read :col col :row row} state)}}
      :example-effect (if-let [cell (example-effect state path example-cell)]
                        {:state (loaded state col row cell)}
                        {:state state})
      {:state state})
    {:state state}))

(defn- handle-effects-file-read
  [{:keys [col row cell error state] :as event}]
  (cond
    (not (h/same-document? state event)) {:state state}
    (string? error) (notice/show-notice state error :error)
    (map? cell) {:state (loaded state col row cell)}
    :else {:state state}))

(defn- handle-effect-chain-open-editor
  [{:keys [col row state]}]
  {:state (-> state
              (update-in [:ui :dialogs :effect-chain-editor] merge
                         {:open? true
                          :col col
                          :row row
                          :active-bank-tab (get-in domains/ui-initial [:dialogs :effect-chain-editor :active-bank-tab])
                          :editing-name? false}))
   :dispatch {:event/type :list/auto-select-single-item
              :component-id [:effect-chain col row]
              :items-path [:chains :effect-chains [col row] :items]}})

(defn- handle-effect-chain-set-name
  [{:keys [col row name state]}]
  (let [name-path [:chains :effect-chains [col row] :name]]
    {:state (-> state
                (assoc-in name-path (when (seq name) name))
                (assoc-in [:ui :dialogs :effect-chain-editor :editing-name?] false))}))

(defn- handle-effect-chain-add-effect-from-bank
  [{:keys [col row item-id state]}]
  (if-let [params-map (effects/get-default-params item-id)]
    (let [new-effect (chains/ensure-item-fields {:effect-id item-id
                                            :params params-map})
          new-effect-id (:id new-effect)
          ensure-cell (fn [s]
                        (if (get-in s [:chains :effect-chains [col row]])
                          s
                          (assoc-in s [:chains :effect-chains [col row]] {:items [] :active? false})))
          state-with-cell (ensure-cell state)
          current-effects (get-in state-with-cell [:chains :effect-chains [col row] :items] [])]
      {:state (-> state-with-cell
                  (assoc-in [:chains :effect-chains [col row] :items] (conj current-effects new-effect)))
       :dispatch {:event/type :list/select-item
                  :component-id [:effect-chain col row]
                  :item-id new-effect-id
                  :mode :single}})
    {:state state}))

(defn handle
  "Handles an :effects/* event; effect-level edits are :chain/* events."
  [{:keys [event/type] :as event}]
  (case type
    :effects/toggle-cell (handle-effects-toggle-cell event)
    :effects/clear-cell (handle-effects-clear-cell event)
    :effects/copy-cell (handle-effects-copy-cell event)
    :effects/paste-cell (handle-effects-paste-cell event)
    :effects/move-cell (handle-effects-move-cell event)
    :effects/new-reaction (handle-effects-new-reaction event)
    :effects/save-to-project (handle-effects-save-to-project event)
    :effects/save-file (handle-effects-save-file event)
    :effects/drop-file (handle-effects-drop-file event)
    :effects/file-read (handle-effects-file-read event)
    
    :effect-chain/open-editor (handle-effect-chain-open-editor event)
    :effect-chain/set-name (handle-effect-chain-set-name event)
    
    :effect-chain/add-effect-from-bank (handle-effect-chain-add-effect-from-bank event)
    
    {}))
