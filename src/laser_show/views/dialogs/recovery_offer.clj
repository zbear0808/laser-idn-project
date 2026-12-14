(ns laser-show.views.dialogs.recovery-offer
  "Offers the show's recovery copy at start: Recover unsaved work?, with the
   show's name and the copy's time. Restore (the default) sends
   :recovery/restore; Don't restore and closing the window send
   :recovery/decline. State: [:ui :dialogs :recovery-offer]."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.views.dialogs.common :as common])
  (:import [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]
           [java.util Locale]))

(defn- show-name
  [source]
  (if source
    (.getName (java.io.File. ^String source))
    "An untitled show"))

(defn- time-text
  [written-at]
  (if (number? written-at)
    (.format (DateTimeFormatter/ofPattern "EEE d MMM, HH:mm" Locale/ENGLISH)
             (.atZone (Instant/ofEpochMilli (long written-at)) (ZoneId/systemDefault)))
    "earlier"))

(defn- recovery-offer-content
  [{:keys [fx/context]}]
  (let [{:keys [source written-at]} (fx/sub-ctx context subs/dialog-data :recovery-offer)]
    {:fx/type :v-box
     :id "recovery-offer-dialog"
     :spacing 16
     :padding 20
     :pref-width 460
     :style-class ["dialog-content"]
     :children
     [{:fx/type :label
       :text "Recover unsaved work?"
       :wrap-text true
       :style-class "header-primary"}
      {:fx/type :label
       :id "recovery-offer-message"
       :text (str (show-name source) " had changes that weren't saved when Laser Show last closed. "
                  "A copy was kept " (time-text written-at) ".")
       :wrap-text true
       :style-class "label-secondary"}
      {:fx/type :label
       :text "Restore opens the copy with its changes unsaved. Don't restore keeps it in the recovery folder."
       :wrap-text true
       :style-class "label-hint"}
      {:fx/type :h-box
       :alignment :center-right
       :spacing 8
       :children
       [{:fx/type :button
         :id "recovery-offer-decline"
         :text "Don't restore"
         :cancel-button true
         :style-class ["button-secondary"]
         :on-action {:event/type :recovery/decline}}
        {:fx/type :button
         :id "recovery-offer-restore"
         :text "Restore"
         :default-button true
         :style-class ["button-primary"]
         :on-action {:event/type :recovery/restore}}]}]}))

(defn recovery-offer-dialog
  "The start offer's window. Application-modal; closing it is Don't restore."
  [_]
  {:fx/type common/dialog-stage
   :dialog-id :recovery-offer
   :title "Recover unsaved work"
   :modality :application-modal
   :resizable false
   :on-close-request {:event/type :recovery/decline}
   :content {:fx/type recovery-offer-content}})
