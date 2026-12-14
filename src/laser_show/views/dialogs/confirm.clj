(ns laser-show.views.dialogs.confirm
  "The one confirm dialog the setup screens share, its state in [:ui :dialogs :confirm].
   Confirm dispatches :ui/confirm, which continues with :confirm-event (plain data from
   the handler that asked) plus the :choice's value. A safety question's Cancel, confirm
   and close send its :safety-review :review-id, so they answer that question only."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.subs :as subs]
            [laser-show.views.dialogs.common :as common]))

(defn- scoped
  [event review-id]
  (cond-> event (some? review-id) (assoc :review-id review-id)))

(defn- choice-row
  [{:keys [choice choice-value]}]
  (let [{:keys [label options]} choice
        text-of (u/map-into :value :text options)
        values (mapv :value options)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text (or label "")
                 :style-class ["label-secondary"]}
                (text/cells {:fx/type :combo-box
                             :id "confirm-choice"
                             :items values
                             :value (if (contains? text-of choice-value) choice-value (first values))
                             :on-value-changed {:event/type :ui/update-dialog-data
                                                :dialog-id :confirm
                                                :updates {:choice-value :fx/event}}}
                            (fn [value] {:text (get text-of value "")}))]}))

(defn- confirm-content
  [{:keys [fx/context]}]
  (let [{:keys [title message details choice confirm-label danger? safety-review] :as data}
        (fx/sub-ctx context subs/dialog-data :confirm)
        review-id (:id safety-review)]
    {:fx/type :v-box
     :id "confirm-dialog"
     :spacing 16
     :padding 20
     :pref-width 460
     :style-class ["container-primary"]
     :children
     (filterv some?
              [{:fx/type :label
                :id "confirm-title"
                :text (or title "")
                :wrap-text true
                :style-class ["header-primary"]}
               (when message
                 {:fx/type :label
                  :id "confirm-message"
                  :text message
                  :wrap-text true
                  :style-class ["label-secondary"]})
               (when details
                 {:fx/type :label
                  :id "confirm-details"
                  :text details
                  :wrap-text true
                  :style-class ["label-hint"]})
               (when choice
                 {:fx/type choice-row
                  :choice choice
                  :choice-value (:choice-value data)})
               {:fx/type :h-box
                :alignment :center-right
                :spacing 8
                :children [{:fx/type :button
                            :id "confirm-cancel"
                            :text "Cancel"
                            :cancel-button true
                            :style-class ["button-secondary"]
                            :on-action (scoped {:event/type :ui/close-dialog :dialog-id :confirm} review-id)}
                           {:fx/type :button
                            :id "confirm-ok"
                            :text (or confirm-label "OK")
                            :default-button true
                            :style-class [(if danger? "button-danger" "button-primary")]
                            :on-action (scoped {:event/type :ui/confirm} review-id)}]}])}))

(defn confirm-dialog
  "The shared confirm window. Application-modal, so nothing else can be
   clicked while the question is open."
  [{:keys [fx/context]}]
  (let [{:keys [title safety-review]} (fx/sub-ctx context subs/dialog-data :confirm)]
    {:fx/type common/dialog-stage
     :dialog-id :confirm
     :title (or title "Confirm")
     :modality :application-modal
     :focus-default-button? true
     :resizable false
     :on-close-request (scoped {:event/type :ui/close-dialog :dialog-id :confirm} (:id safety-review))
     :content {:fx/type confirm-content}}))
