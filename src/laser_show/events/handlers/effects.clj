(ns laser-show.events.handlers.effects
  "Effects grid cell events (:effects/*): toggle (a click never switches a Master off, its
   editor's Active box does), clear, copy, paste, move, a tap reaction in an empty cell, and
   effect files (state.cell-file), loaded off. Its editor (:effect-chain/*) opens by slot and
   edits the cell :cell-key names, doing nothing ({}) once it is gone; effect-level edits are
   :chain/* events with {:domain :effect-chains} and its id."
 (:require [laser-show.animation.chains :as chains]
           [laser-show.animation.effects :as effects]
           [laser-show.common.notice :as notice]
           [laser-show.common.timing :as timing]
           [laser-show.events.handlers.list :as list-handlers]
           [laser-show.events.helpers :as h]
           [laser-show.state.clipboard :as clipboard]
           [laser-show.state.domains :as domains]
           [laser-show.state.extractors :as ex]
           [laser-show.state.grid :as grid]
           [laser-show.vibes.faders :as faders]
           [laser-show.vibes.reactions :as reactions]))

(defn- toggled
  [state k explicit]
  (if-let [cell (grid/chain state k)]
    (assoc-in state (grid/path k :active?) (if (some? explicit) explicit (not (:active? cell false))))
    state))

(defn- clicked
  [state k]
  (let [cell (grid/chain state k)]
    (if (and (:active? cell) (faders/holds-master? cell))
      state
      (toggled state k nil))))

(defn- handle-effects-toggle-cell
  [{:keys [col row state] :as event}]
  (let [k (grid/key-at state :effects [col row])
        explicit (get event :fx/event)]
    {:state (-> (cond
                  (nil? k) state
                  (some? explicit) (toggled state k explicit)
                  :else (clicked state k))
                (assoc-in [:effects :selected-cell] [col row]))}))

(defn- handle-effects-toggle-key
  [{:keys [key state] :as event}]
  (if (and (grid/fx-key? key) (grid/chain state key))
    {:state (toggled state key (get event :fx/event))}
    {}))

(defn- handle-effects-clear-cell
  [{:keys [col row state]}]
  {:state (grid/delete state :effects [col row])})

(defn- handle-effects-copy-cell
  [{:keys [col row state] :as event}]
  (if-let [k (grid/key-at state :effects [col row])]
    (h/handle-copy-to-clipboard state (grid/path k) :effects-cell (timing/current-time-ms event))
    {:state state}))

(defn- handle-effects-paste-cell
  [{:keys [col row] :as event}]
  (h/with-clipboard event
    (fn [state clip]
      (when (clipboard/accepts? clip :effects-cell)
        {:state (first (grid/put state :effects [col row]
                                 (chains/fresh-ids (clipboard/payload clip :effects-cell))))}))))

(defn- handle-effects-move-cell
  [{:keys [from-col from-row to-col to-row state]}]
  (if (:has-content? (chains/stored-effect-content (:items (grid/chain-at state :effects [from-col from-row]))))
    {:state (grid/move state :effects [from-col from-row] [to-col to-row])}
    {:state state}))

(defn- handle-effects-new-reaction
  [{:keys [col row kind state]}]
  (if-let [cell (and (not (:has-content? (chains/stored-effect-content (:items (grid/chain-at state :effects [col row])))))
                     (reactions/reaction-cell kind nil))]
    {:state (-> (first (grid/put state :effects [col row]
                                 (-> cell
                                     (update :items #(mapv chains/ensure-item-fields %))
                                     (assoc :active? (not= :flash-fx (:into (reactions/template kind)))))))
                (assoc-in [:effects :selected-cell] [col row]))}
    {:state state}))

(defn- effects-content?
  [state col row]
  (:has-content? (chains/stored-effect-content (:items (grid/chain-at state :effects [col row])))))

(defn- save-effects
  [state col row folder]
  (if (effects-content? state col row)
    {:state state
     :cell-file/write {:kind :effect
                       :folder folder
                       :cell (grid/chain-at state :effects [col row])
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
  (first (grid/put state :effects [col row] (assoc (chains/fresh-ids cell) :active? false))))

(defn- handle-effects-drop-file
  [{:keys [col row path kind example-cell state]}]
  (if (and (string? path) (grid/slot? [col row]))
    (case kind
      :effect {:state state
               :cell-file/read {:kind :effect
                                :path path
                                :on-result (h/for-document {:event/type :effects/file-read :col col :row row} state)}}
      :example-effect (if-let [cell (:effects (ex/browser-example state path :example-effect example-cell))]
                        {:state (loaded state col row cell)}
                        {:state state})
      {:state state})
    {:state state}))

(defn- handle-effects-file-read
  [{:keys [col row cell error state] :as event}]
  (cond
    (not (h/same-document? state event)) {:state state}
    (string? error) (notice/show-notice state error :error)
    (and (map? cell) (grid/slot? [col row])) {:state (loaded state col row cell)}
    :else {:state state}))

(defn- cell-list
  [cell-key]
  {:domain :effect-chains :entity-key (grid/key-id cell-key)})

(defn- handle-effect-chain-open-editor
  [{:keys [col row state]}]
  (let [[state k] (grid/ensure-at state :effects [col row])
        [item & more] (:items (grid/chain state k))]
    {:state (cond-> (update-in state [:ui :dialogs :effect-chain-editor] merge
                                    {:open? true
                                     :cell-key k
                                     :opened-empty? (grid/empty-chain? (grid/chain state k))
                                     :active-bank-tab (get-in domains/ui-initial [:dialogs :effect-chain-editor :active-bank-tab])
                                     :editing-name? false})
              (and item (nil? more)) (list-handlers/select-only (cell-list k) (:id item)))}))

(defn- cell-of
  [state cell-key]
  (when (grid/fx-key? cell-key) (grid/chain state cell-key)))

(defn- handle-effect-chain-set-name
  [{:keys [cell-key name state]}]
  (if (cell-of state cell-key)
    {:state (-> state
                (assoc-in (grid/path cell-key :name) (when (seq name) name))
                (assoc-in [:ui :dialogs :effect-chain-editor :editing-name?] false))}
    {}))

(defn- handle-effect-chain-add-effect-from-bank
  [{:keys [cell-key item-id state]}]
  (let [params-map (effects/get-default-params item-id)]
    (cond
      (nil? (cell-of state cell-key)) {}
      (nil? params-map) {:state state}
      :else
      (let [new-effect (chains/ensure-item-fields {:effect-id item-id
                                                   :params params-map})]
        {:state (-> state
                    (update-in (grid/path cell-key :items) (fnil conj []) new-effect)
                    (list-handlers/select-only (cell-list cell-key) (:id new-effect)))}))))

(defn handle
  "Handles an :effects/* event; effect-level edits are :chain/* events."
  [{:keys [event/type] :as event}]
  (case type
    :effects/toggle-cell (handle-effects-toggle-cell event)
    :effects/toggle-key (handle-effects-toggle-key event)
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
