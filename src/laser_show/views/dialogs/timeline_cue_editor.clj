(ns laser-show.views.dialogs.timeline-cue-editor
  "The timeline editor dialog: the editor of one library show
   (plans/2026-11-25-timeline-shows/05-editor-rekey.md@f4086ea1 §4.3).

   The dialog's data names the show by :show-id. Provides:
   - Timeline view for sequencing items with start/duration
   - The show's Target (zones plan Z4) and its zone pattern (Z5)
   - Editable show name
   - A placeholder while the show isn't in the library (an undo took it
     away; a redo brings the editor back)"
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.events.core :as events]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.inline-edit :as inline-edit]
            [laser-show.views.components.visual-editors.timeline-editor :as timeline-editor]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.zone-pattern-editor :as zone-pattern-editor]
            [laser-show.views.dialogs.common :as common]
            [laser-show.views.keys :as keys]
            [laser-show.routing.targets :as targets])
  (:import [javafx.scene.input KeyCode KeyEvent]))

(def ^:private close-button
  {:fx/type :button
   :text "Close"
   :style-class "button-primary"
   :on-action {:event/type :ui/close-dialog
               :dialog-id :timeline-cue-editor}})

(defn- show-gone
  [_]
  {:fx/type :v-box
   :spacing 0
   :style-class "dialog-content"
   :pref-width 1280
   :pref-height 760
   :min-width 960
   :min-height 560
   :children
   [{:fx/type :v-box
     :v-box/vgrow :always
     :alignment :center
     :children [{:fx/type :label
                 :id "timeline-show-gone"
                 :text "This show is no longer in the library."}]}
    {:fx/type :h-box
     :alignment :center-left
     :spacing 12
     :style-class "dialog-footer"
     :children [{:fx/type :region
                 :h-box/hgrow :always}
                close-button]}]})

(def ^:private start-rename
  {:event/type :ui/update-dialog-data
   :dialog-id :timeline-cue-editor
   :editing-name? true})

(defn- timeline-cue-editor-content
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :timeline-cue-editor)
        {:keys [show-id]} dialog-data

        show (fx/sub-ctx context subs/show-cue show-id)]
    (if (nil? show)
      {:fx/type show-gone}
      (let [timeline-ui (fx/sub-ctx context subs/timeline-ui show-id)
            timeline-prefs (fx/sub-ctx context subs/timeline-prefs)
            play-key (shows/play-key show-id)
            editing-name? (:editing-name? dialog-data false)]
        {:fx/type :v-box
         :spacing 0
         :style-class "dialog-content"
         :pref-width 1280
         :pref-height 760
         :min-width 960
         :min-height 560
         :children
         [{:fx/type timeline-editor/timeline-editor
           :v-box/vgrow :always
           :show-id show-id
           :cue show
           :timeline-ui timeline-ui
           :timeline-prefs timeline-prefs
           :title {:fx/type inline-edit/inline-edit-text
                   :id "timeline-show-name"
                   :value (:name show)
                   :placeholder "Untitled"
                   :editing? editing-name?
                   :on-start-edit start-rename
                   :context-menu {:fx/type :context-menu
                                  :items [{:fx/type :menu-item
                                           :id "timeline-rename-show"
                                           :text "Rename show…"
                                           :on-action start-rename}]}
                   :on-commit {:event/type :timeline/set-name
                               :show-id show-id}
                   :on-cancel {:event/type :ui/update-dialog-data
                               :dialog-id :timeline-cue-editor
                               :editing-name? false}}}

          {:fx/type load-warning/cue-load-warning
           :cue-key play-key}

          {:fx/type :h-box
           :alignment :center-left
           :spacing 12
           :style-class "dialog-footer"
           :children [{:fx/type target-control/target-field
                       :id "target-chip-cue"
                       :from-id "target-from-cue"
                       :scope :cue
                       :own (:target show)
                       :inherited (targets/cue-fallback nil nil (fx/sub-ctx context subs/default-target))
                       :on-set {:event/type :timeline/set-cue-target :show-id show-id}
                       :tooltip "Where the show's content goes, unless a clip, a group or a track sets its own"}
                      {:fx/type zone-pattern-editor/pattern-field
                       :id "pattern-chip-cue"
                       :cue-key play-key}
                      {:fx/type :region
                       :h-box/hgrow :always}
                      close-button]}]}))))

(defn- handle-transport-key
  [^KeyEvent e]
  (when (and (not (or (.isShortcutDown e) (.isControlDown e)))
             (not (keys/typing-target? e)))
    (condp = (.getCode e)
      KeyCode/SPACE (do (.consume e) (events/dispatch! {:event/type :timeline/toggle-play}))
      KeyCode/F9 (do (.consume e) (events/dispatch! {:event/type :recording/toggle}))
      nil)))

(defn- window-title
  [show]
  (str "Timeline Editor - " (if (nil? show) "(deleted)" (shows/title show))))

(defn timeline-cue-editor-dialog
  [{:keys [fx/context]}]
  (let [{:keys [show-id]} (fx/sub-ctx context subs/dialog-data :timeline-cue-editor)
        show (fx/sub-ctx context subs/show-cue show-id)]
    {:fx/type common/dialog-stage
     :dialog-id :timeline-cue-editor
     :title (window-title show)
     :claimed-keys #{:space :f9}
     :on-key-extra handle-transport-key
     :content {:fx/type timeline-cue-editor-content}}))
