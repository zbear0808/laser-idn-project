(ns laser-show.events.handlers.ui
  "Event handlers for UI state management.
   
   Handles:
   - Tab switching
   - Dialog management
   - The status bar's notice (clearing it)
   - Where the divider between a tab and the preview sits
   - Preview grid layout"
  (:require [clojure.tools.logging :as log]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.step-grid :as step-grid]))


(defn- handle-ui-set-active-tab
  "Change the active tab."
  [{:keys [tab-id state]}]
  {:state (assoc-in state [:ui :active-tab] tab-id)})

(defn- handle-ui-reveal-projector
  "Open a laser's card: the Projectors tab, with the laser selected (the
   toolbar's LOW FPS chip, zones plan Z3). A laser that is gone opens the
   tab only."
  [{:keys [projector-id state]}]
  {:state (cond-> (assoc-in state [:ui :active-tab] :projectors)
            (contains? (:projectors state) projector-id)
            (-> (assoc-in [:projector-ui :active-projector] projector-id)
                (assoc-in [:projector-ui :active-virtual-projector] nil)))})

(def ^:private handler-owned
  "The dialogs only their handlers open and fill, each with the keys
   :ui/update-dialog-data may still write. Each holds a question and what its
   answer goes on with, so a generic write would answer it for nobody
   (improvement review 2026-12-03, 02 #1): the shared confirm, a safety
   zone's question too (safety-guard/ask-review, whose Allow is :ui/confirm
   with its :review-id), and its choice combo's :choice-value
   (views/dialogs/confirm.clj); the unsaved changes question, whose Don't
   Save sends its :pending again (handlers/menu.clj ask-first); the rig
   report, whose Import and Set up take its :hardware (menu/prepare-open).
   :ui/open-dialog opens none of them."
  {:confirm #{:choice-value}
   :unsaved-confirm #{}
   :rig-report #{}})

(defn- handle-ui-open-dialog
  "Open a dialog.
   
   FLATTENED STRUCTURE: Dialog fields are stored directly alongside :open?
   Data map is merged into [:ui :dialogs dialog-id] (not into a nested :data key).
   A dialog only its handlers open (handler-owned) stays as it is."
  [{:keys [dialog-id data state]}]
  (if (contains? handler-owned dialog-id)
    (do (log/warn ":ui/open-dialog opens no" dialog-id "dialog: only its handlers do")
        {:state state})
    (do (log/debug "Opening dialog via ui/open-dialog"
                   {:dialog-id dialog-id
                    :data data
                    :current-open? (get-in state [:ui :dialogs dialog-id :open?])})
        {:state (-> state
                    (update-in [:ui :dialogs dialog-id] merge data)
                    (assoc-in [:ui :dialogs dialog-id :open?] true))})))

(defn- handle-ui-close-dialog
  "Close the dialog. Cancel and window close discard the Add Projector form,
   just like a successful Add; editors keep their per-dialog UI state. The
   step grid window closes by its session (:editor-id): its held press's
   paint is sealed in the same state, and an old session's close does
   nothing (handlers.step-grid/close-editor). A safety zone's question
   ([:ui :dialogs :confirm :safety-review], safety-guard/ask-review)
   closes, its review with it, only with its own :review-id (its Cancel's
   and its window's); a :review-id closes no other question."
  [{:keys [dialog-id editor-id review-id state]}]
  (let [review (when (= :confirm dialog-id) (get-in state [:ui :dialogs :confirm :safety-review :id]))]
    {:state (cond
              (= :add-projector-manual dialog-id) (assoc-in state [:ui :dialogs dialog-id] {:open? false})
              (= :step-grid-editor dialog-id) (step-grid/close-editor state editor-id)
              (and (= :confirm dialog-id) (or (some? review-id) (some? review)))
              (if (and (some? review-id) (= review-id review))
                (assoc-in state [:ui :dialogs :confirm] {:open? false})
                state)
              :else (assoc-in state [:ui :dialogs dialog-id :open?] false))}))

(def ^:private not-dialog-fields
  "An event's unqualified keys that are no dialog's fields: where it goes,
   and what the pipeline and the inputs add to every event (the co-effects
   :state and :time, a learn attempt's :fresh-learn-id, a trigger's
   :source-trigger and :source-input; 02 #10). A qualified key (:event/type,
   :fx/event, the app's :fx/context, the undo meta keys :history/*) is none
   either."
  #{:dialog-id :updates :tab-id :state :time :fresh-learn-id :source-trigger :source-input})

(defn- dialog-field?
  "Can k, an event's top-level key, be a dialog's field?"
  [k]
  (and (simple-keyword? k) (not (contains? not-dialog-fields k))))

(defn- handle-ui-update-dialog-data
  "Update data associated with a dialog (e.g., selected item within dialog).
   
   FLATTENED STRUCTURE: Updates are merged directly into [:ui :dialogs dialog-id]
   (not into a nested :data key).
   
   Supports:
   - :updates - A map of keys to merge into dialog state
   - :tab-id - If present without :updates, sets :active-bank-tab to this value
               (used by styled-tab-bar in dialogs)
   - Otherwise the event's other keys that can be a dialog's fields
     (dialog-field?), so a view can send :editing-name? without wrapping it
     in :updates
   A dialog only its handlers fill (handler-owned) takes only the keys listed
   there."
  [{:keys [dialog-id updates tab-id state] :as event}]
  (let [actual-updates (cond
                         updates updates
                         tab-id {:active-bank-tab tab-id}
                         :else (u/filter-keys event dialog-field?))
        allowed (get handler-owned dialog-id)
        written (cond-> actual-updates allowed (select-keys allowed))]
    (when (< (count written) (count actual-updates))
      (log/warn ":ui/update-dialog-data dropped" (vec (remove (set (keys written)) (keys actual-updates)))
                "for the" dialog-id "dialog: only its handlers fill it"))
    {:state (update-in state [:ui :dialogs dialog-id] merge written)}))

(defn- handle-ui-clear-notice
  "Clear the notice with :id: its timer's (events/helpers.clj show-notice) or
   a click on it. A later notice, with another id, stays; with nothing to
   clear there is no effect."
  [{:keys [id state]}]
  (if (and (some? id) (= id (get-in state [:ui :notice :id])))
    {:state (assoc-in state [:ui :notice] nil)}
    {}))

(defn- handle-ui-confirm
  "The shared confirm dialog's confirm button (views/dialogs/confirm.clj):
   close it, and continue with its :confirm-event, plus the picked option
   under its choice's :key when it has a choice. A closed dialog continues
   with nothing. A safety zone's question (:safety-review,
   safety-guard/ask-review) answers only to its own :review-id, and stays
   open for the answer it continues with, which closes it in this turn; a
   :review-id answers no other question. Only the handlers that ask write
   the dialog (handler-owned), so what it continues with is what they asked
   about."
  [{:keys [review-id state]}]
  (let [{:keys [open? confirm-event choice choice-value safety-review]} (get-in state [:ui :dialogs :confirm])
        closed (assoc-in state [:ui :dialogs :confirm] {:open? false})]
    (cond
      (or (some? review-id) (some? safety-review))
      (if (and open? confirm-event (some? review-id) (= review-id (:id safety-review)))
        {:dispatch confirm-event}
        {:state state})

      (and open? confirm-event)
      {:state closed
       :dispatch (cond-> confirm-event
                   (:key choice) (assoc (:key choice) choice-value))}

      :else {:state closed})))

(defn- handle-ui-set-grid-split
  "Remember where the user left the divider between a tab and the preview
   (the split pane dispatches it when the mouse lets go of the divider,
   views/root.clj). [:config :window :grid-split] is a preference: saved
   with the project, not undoable."
  [{:keys [position state]}]
  (if (number? position)
    {:state (assoc-in state [:config :window :grid-split] (double position))}
    {}))

(defn- parse-grid-layout
  "Parse grid layout string like '2x2' to [cols rows]."
  [s]
  (let [[cols rows] (mapv #(Integer/parseInt %) (str/split s #"x"))]
    [cols rows]))

(defn- handle-preview-set-grid-layout
  "Set the preview grid layout.
   
   Parses layout string like '2x2' and resizes cell array as needed.
   Zone groups are cycled dynamically from available zone groups."
  [{:keys [state] :as event}]
  (let [layout-str (or (:fx/event event) "2x2")
        [cols rows] (parse-grid-layout layout-str)
        current-cells (get-in state [:config :preview :grid-cells] [])
        ;; Get available zone groups from state
        zone-groups (vals (get state :zone-groups {}))
        zone-group-ids (mapv :id zone-groups)
        ;; Build defaults: nil (master) first, then cycle through zone groups
        default-zone-ids (cons nil (cycle (if (seq zone-group-ids)
                                            zone-group-ids
                                            [:all :auto/left :auto/right :auto/center])))
        total-cells (* cols rows)
        ;; Resize cells - keep existing, fill new ones from defaults
        new-cells (vec (map-indexed
                        (fn [idx _]
                          (or (get current-cells idx)
                              {:target (nth default-zone-ids idx nil)}))
                        (range total-cells)))]
    (log/debug "Setting preview grid layout:" [cols rows] "cells:" (count new-cells))
    {:state (-> state
                (assoc-in [:config :preview :grid-layout] [cols rows])
                (assoc-in [:config :preview :grid-cells] new-cells))}))

(defn- handle-preview-set-cell-zone
  "Set what a preview cell shows: :target, a ref (a group: what is sent to
   it; a laser's :auto.laser/<id>: what that laser draws) or nil (the master
   view, everything); :zone-group-id, the old key, still works. The cell is
   written {:target …} (zones plan Z3; Z4 renames this event
   :preview/set-cell-target), and the zone selector popup closes."
  [{:keys [cell-index state] :as event}]
  (let [target (if (contains? event :target) (:target event) (:zone-group-id event))]
    (log/debug "Setting preview cell" cell-index "target to:" target)
    {:state (-> state
                (assoc-in [:config :preview :grid-cells cell-index] {:target target})
                (assoc-in [:ui :preview-zone-selector-open] nil))}))

(defn- handle-preview-open-zone-selector
  "Open the zone selector popup for a specific cell."
  [{:keys [cell-index state]}]
  (log/debug "Opening zone selector for cell:" cell-index)
  {:state (assoc-in state [:ui :preview-zone-selector-open] cell-index)})

(defn- handle-preview-close-zone-selector
  "Close the zone selector popup."
  [{:keys [state]}]
  (log/debug "Closing zone selector popup")
  {:state (assoc-in state [:ui :preview-zone-selector-open] nil)})


;; Public API


(defn handle
  "Dispatch UI events to their handlers.
   
   Accepts events with :event/type in the :ui/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :ui/set-active-tab (handle-ui-set-active-tab event)
    :ui/reveal-projector (handle-ui-reveal-projector event)
    :ui/open-dialog (handle-ui-open-dialog event)
    :ui/close-dialog (handle-ui-close-dialog event)
    :ui/update-dialog-data (handle-ui-update-dialog-data event)
    :ui/clear-notice (handle-ui-clear-notice event)
    :ui/confirm (handle-ui-confirm event)
    :ui/set-grid-split (handle-ui-set-grid-split event)
    :preview/set-grid-layout (handle-preview-set-grid-layout event)
    :preview/set-cell-zone (handle-preview-set-cell-zone event)
    :preview/open-zone-selector (handle-preview-open-zone-selector event)
    :preview/close-zone-selector (handle-preview-close-zone-selector event)

    ;; Unknown event in this domain
    {}))
