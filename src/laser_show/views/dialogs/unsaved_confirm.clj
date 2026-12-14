(ns laser-show.views.dialogs.unsaved-confirm
  "Asks what to do with unsaved changes before New, Open, Open Example or
   closing, and on closing what to do when the rig file couldn't take the last
   rig changes (:reason :rig). State: [:ui :dialogs :unsaved-confirm]; the
   buttons send :file/confirm-save (or -retry), -discard and -cancel."
  (:require [cljfx.api :as fx]
            [laser-show.state.examples :as examples]
            [laser-show.subs :as subs]
            [laser-show.views.dialogs.common :as common]))

(defn- project-name [file]
  (if file
    (.getName (java.io.File. ^String file))
    "this project"))

(defn- action-label
  [pending]
  (case (:event/type pending)
    :file/new-project "creating a new project"
    :file/open "opening another project"
    :file/open-result (str "opening " (project-name (:file-path pending)))
    :file/open-recent (str "opening " (project-name (:file-path pending)))
    :file/open-example (str "opening the example " (:name (examples/example (:example pending))))
    "closing"))

(defn- question
  [message detail discard-text ok-id ok-text ok-event]
  {:fx/type :v-box
   :id "unsaved-confirm-dialog"
   :spacing 16
   :padding 20
   :pref-width 440
   :style-class ["dialog-content"]
   :children
   [{:fx/type :label
     :id "unsaved-message"
     :text message
     :wrap-text true
     :style-class "header-primary"}
    {:fx/type :label
     :text detail
     :wrap-text true
     :style-class "label-secondary"}
    {:fx/type :h-box
     :alignment :center-right
     :spacing 8
     :children
     [{:fx/type :button
       :id "unsaved-cancel"
       :text "Cancel"
       :cancel-button true
       :style-class ["button-secondary"]
       :on-action {:event/type :file/confirm-cancel}}
      {:fx/type :button
       :id "unsaved-discard"
       :text discard-text
       :style-class ["button-danger"]
       :on-action {:event/type :file/confirm-discard}}
      {:fx/type :button
       :id ok-id
       :text ok-text
       :default-button true
       :style-class ["button-primary"]
       :on-action {:event/type ok-event}}]}]})

(defn- unsaved-confirm-content
  [{:keys [fx/context]}]
  (let [{:keys [pending reason error]} (fx/sub-ctx context subs/dialog-data :unsaved-confirm)
        {:keys [file]} (fx/sub-ctx context subs/project-status)]
    (if (= :rig reason)
      (question (str "Your last rig changes couldn't be saved: " error ".")
                "They include safety zones and calibration."
                "Quit anyway" "unsaved-retry" "Try again" :file/confirm-retry)
      (question (str "Save changes to " (project-name file) " before " (action-label pending) "?")
                "Your changes will be lost if you don't save them."
                "Don't Save" "unsaved-save" "Save" :file/confirm-save))))

(defn unsaved-confirm-dialog
  "The unsaved-changes confirmation window. Application-modal, so nothing else
   can be clicked while the question is open."
  [{:keys [fx/context]}]
  (let [{:keys [reason]} (fx/sub-ctx context subs/dialog-data :unsaved-confirm)]
    {:fx/type common/dialog-stage
     :dialog-id :unsaved-confirm
     :title (if (= :rig reason) "Rig not saved" "Unsaved changes")
     :modality :application-modal
     :focus-default-button? true
     :resizable false
     :on-close-request {:event/type :file/confirm-cancel}
     :content {:fx/type unsaved-confirm-content}}))
