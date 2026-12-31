(ns laser-show.events.cell-editors
  "Closes the cue editor and the effects editor once the cell each has open is
   gone, whatever took it. Pure."
  (:require [laser-show.state.grid :as grid]))

(def ^:private editors
  [[:cue-chain-editor :cue grid/cue-key]
   [:effect-chain-editor :cell grid/fx-key]])

(defn- close-if-gone
  [state [dialog-id id-key ->key]]
  (let [{:keys [open?] id id-key} (get-in state [:ui :dialogs dialog-id])]
    (if (and open? (uuid? id) (nil? (grid/chain state (->key id))))
      (assoc-in state [:ui :dialogs dialog-id :open?] false)
      state)))

(defn wrap-close-gone
  "Middleware: an editor whose cell isn't in the state the event leaves is
   closed in that state. A cell that only moved keeps its editor, by its id."
  [handler]
  (fn [event]
    (let [effects (handler event)]
      (cond-> effects
        (:state effects) (update :state #(reduce close-if-gone % editors))))))
