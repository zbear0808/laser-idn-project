(ns laser-show.events.cell-editors
  "Closes the cue editor and the effects editor once the cell each has open is
   gone, whatever took it but an Undo back to the empty slot it was opened on. Pure."
  (:require [laser-show.state.grid :as grid]))

(def ^:private editors
  [[:cue-chain-editor :cue grid/cue-key]
   [:effect-chain-editor :cell grid/fx-key]])

(def ^:private restores?
  #{:edit/undo :edit/redo})

(defn- emptied-slot
  [{:keys [event/type] before :state} state k]
  (when (restores? type)
    (when-let [slot (grid/slot-of before k)]
      (when (nil? (grid/key-at state (grid/key-grid k) slot))
        slot))))

(defn- close-if-gone
  [event state [dialog-id id-key ->key]]
  (let [{:keys [open? opened-empty?] id id-key} (get-in state [:ui :dialogs dialog-id])
        k (->key id)]
    (if (and open? (uuid? id) (nil? (grid/chain state k)))
      (if-let [slot (and opened-empty? (emptied-slot event state k))]
        (grid/put-empty state k slot)
        (assoc-in state [:ui :dialogs dialog-id :open?] false))
      state)))

(defn wrap-close-gone
  "Middleware: an editor whose cell isn't in the state the event leaves is
   closed in that state. A cell that only moved keeps its editor, by its id; one
   opened empty (:opened-empty?) that Undo or Redo takes comes back empty."
  [handler]
  (fn [event]
    (let [effects (handler event)]
      (cond-> effects
        (:state effects) (update :state #(reduce (partial close-if-gone event) % editors))))))
