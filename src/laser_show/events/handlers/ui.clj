(ns laser-show.events.handlers.ui
  "UI state events: tabs, dialogs, clearing the notice and the problems, the side panels,
   the window's size (which Save writes) and the preview grid's layout."
  (:require [clojure.tools.logging :as log]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.events.helpers :as h]
            [laser-show.events.handlers.step-grid :as step-grid-handlers]
            [laser-show.state.panels :as panels]))

(defn- handle-ui-set-active-tab
  [{:keys [tab-id state]}]
  {:state (assoc-in state [:ui :active-tab] tab-id)})

(defn- handle-ui-reveal-projector
  [{:keys [projector-id state]}]
  {:state (cond-> (assoc-in state [:ui :active-tab] :projectors)
            (contains? (:projectors state) projector-id)
            (-> (assoc-in [:projector-ui :active-projector] projector-id)
                (assoc-in [:projector-ui :active-virtual-projector] nil)
                (h/show-panel :projectors/inspector)))})

(def ^:private handler-owned
  {:confirm #{:choice-value}
   :unsaved-confirm #{}
   :rig-report #{}
   :recovery-offer #{}})

(defn- handle-ui-open-dialog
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
  [{:keys [dialog-id editor-id review-id state]}]
  (let [review (when (= :confirm dialog-id) (get-in state [:ui :dialogs :confirm :safety-review :id]))]
    {:state (cond
              (= :add-projector-manual dialog-id) (assoc-in state [:ui :dialogs dialog-id] {:open? false})
              (= :timeline-cue-editor dialog-id) (assoc-in (h/stop-browser-items state) [:ui :dialogs dialog-id :open?] false)
              (= :step-grid-editor dialog-id) (step-grid-handlers/close-editor state editor-id)
              (and (= :confirm dialog-id) (or (some? review-id) (some? review)))
              (if (and (some? review-id) (= review-id review))
                (assoc-in state [:ui :dialogs :confirm] {:open? false})
                state)
              :else (assoc-in state [:ui :dialogs dialog-id :open?] false))}))

(def ^:private not-dialog-fields
  #{:dialog-id :updates :tab-id :state :time :fresh-learn-id :source-trigger :source-input})

(defn- dialog-field?
  [k]
  (and (simple-keyword? k) (not (contains? not-dialog-fields k))))

(defn- handle-ui-update-dialog-data
  [{:keys [dialog-id updates tab-id state] :as event}]
  (let [actual-updates (cond
                         updates updates
                         tab-id {:active-bank-tab tab-id}
                         :else (u/filter-keys event dialog-field?))
        allowed (get handler-owned dialog-id)
        written (cond-> actual-updates allowed (select-keys allowed))]
    (when (< (count written) (count actual-updates))
      (log/warn ":ui/update-dialog-data dropped" (u/removev (set (keys written)) (keys actual-updates))
                "for the" dialog-id "dialog: only its handlers fill it"))
    {:state (update-in state [:ui :dialogs dialog-id] merge written)}))

(defn- handle-ui-clear-notice
  [{:keys [id state]}]
  (if (and (some? id) (= id (get-in state [:ui :notice :id])))
    {:state (assoc-in state [:ui :notice] nil)}
    {}))

(defn- handle-problems-dismiss
  [{:keys [id state]}]
  {:state (h/resolve-problem state id)})

(defn- handle-problems-clear-all
  [{:keys [state]}]
  {:state (assoc-in state [:ui :problems :stored] [])})

(defn- handle-ui-confirm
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

(defn- hide-panel
  [state id]
  (cond-> (h/update-panels state panels/with-shown id false)
    (#{:timeline/browser :main/files} id) h/stop-browser-items))

(defn- handle-ui-panel
  [{:keys [event/type panel size state]}]
  (if (contains? panels/specs panel)
    {:state (case type
              :ui/set-panel-size (h/update-panels state panels/with-size panel size)
              :ui/reset-panel-size (h/update-panels state panels/with-default-size panel)
              :ui/hide-panel (hide-panel state panel)
              :ui/show-panel (h/show-panel state panel))}
    {}))

(defn- handle-ui-toggle-panel
  [{:keys [place slot state]}]
  (let [place (if (= :main place) (get-in state [:ui :active-tab]) place)]
    (if-let [id (get-in panels/places [place slot])]
      {:state (if (panels/shown? (get-in state [:config :window :panels]) id)
                (hide-panel state id)
                (h/show-panel state id))}
      {})))

(defn- handle-ui-window-resized
  [{:keys [state dimension] :as event}]
  (let [v (cue-timing/finite (:fx/event event))]
    (if (and (contains? #{:width :height} dimension) v (pos? v) (not (get-in state [:ui :fullscreen?])))
      {:state (assoc-in state [:ui :window-size dimension] v)}
      {})))

(defn- parse-grid-layout
  [s]
  (let [[cols rows] (mapv #(Integer/parseInt %) (str/split s #"x"))]
    [cols rows]))

(defn- handle-preview-set-grid-layout
  [{:keys [state] :as event}]
  (let [[cols rows] (parse-grid-layout (:fx/event event))
        current-cells (get-in state [:config :preview :grid-cells] [])
        zone-groups (vals (get state :zone-groups {}))
        zone-group-ids (mapv :id zone-groups)
        default-zone-ids (cons nil (cycle (if (seq zone-group-ids)
                                            zone-group-ids
                                            [:all :auto/left :auto/right :auto/center])))
        total-cells (* cols rows)
        new-cells (mapv (fn [idx target] (or (get current-cells idx) {:target target}))
                        (range total-cells)
                        default-zone-ids)]
    (log/debug "Setting preview grid layout:" [cols rows] "cells:" (count new-cells))
    {:state (-> state
                (assoc-in [:config :preview :grid-layout] [cols rows])
                (assoc-in [:config :preview :grid-cells] new-cells))}))

(defn- handle-preview-set-cell-zone
  [{:keys [cell-index state] :as event}]
  (let [target (:target event)]
    (log/debug "Setting preview cell" cell-index "target to:" target)
    {:state (-> state
                (assoc-in [:config :preview :grid-cells cell-index] {:target target})
                (assoc-in [:ui :preview-zone-selector-open] nil))}))

(defn- handle-preview-open-zone-selector
  [{:keys [cell-index state]}]
  (log/debug "Opening zone selector for cell:" cell-index)
  {:state (assoc-in state [:ui :preview-zone-selector-open] cell-index)})

(defn- handle-preview-close-zone-selector
  [{:keys [state]}]
  (log/debug "Closing zone selector popup")
  {:state (assoc-in state [:ui :preview-zone-selector-open] nil)})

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
    :problems/dismiss (handle-problems-dismiss event)
    :problems/clear-all (handle-problems-clear-all event)
    :ui/confirm (handle-ui-confirm event)
    (:ui/set-panel-size :ui/reset-panel-size :ui/hide-panel :ui/show-panel) (handle-ui-panel event)
    :ui/toggle-panel (handle-ui-toggle-panel event)
    :ui/window-resized (handle-ui-window-resized event)
    :preview/set-grid-layout (handle-preview-set-grid-layout event)
    :preview/set-cell-zone (handle-preview-set-cell-zone event)
    :preview/open-zone-selector (handle-preview-open-zone-selector event)
    :preview/close-zone-selector (handle-preview-close-zone-selector event)

    {}))
