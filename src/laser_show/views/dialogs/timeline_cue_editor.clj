(ns laser-show.views.dialogs.timeline-cue-editor
  "The editor of one library show, named by the dialog's :show-id: its timeline, Target,
   Reroute and name; a placeholder while the show isn't in the library (an undo
   took it)."
  (:require [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [laser-show.subs :as subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.inline-edit :as inline-edit]
            [laser-show.views.components.visual-editors.timeline-editor :as timeline-editor]
            [laser-show.views.components.visual-editors.timeline.canvas-input :as canvas-input]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.panel-buttons :as panel-buttons]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.reroute-editor :as reroute-editor]
            [laser-show.views.dialogs.common :as common]
            [laser-show.views.keys :as keys]
            [laser-show.routing.targets :as targets])
  (:import [javafx.application Platform]
           [javafx.scene Scene]
           [javafx.scene.input KeyCode KeyEvent]))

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
                (common/close-button :timeline-cue-editor)]}]})

(defn- timeline-cue-editor-content
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :timeline-cue-editor)
        {:keys [show-id]} dialog-data

        show (fx/sub-ctx context subs/show-cue show-id)]
    (if (nil? show)
      {:fx/type show-gone}
      (let [timeline-ui (fx/sub-ctx context timeline-subs/timeline-ui show-id)
            timeline-prefs (fx/sub-ctx context timeline-subs/timeline-prefs)
            play-key (shows/play-key show-id)
            editing-name? (:editing-name? dialog-data false)]
        {:fx/type :v-box
         :event-filter keys/leave-text-field-on-click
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
                   :id-prefix "timeline-show"
                   :dialog-id :timeline-cue-editor
                   :value (:name show)
                   :placeholder "Untitled"
                   :editing? editing-name?
                   :context-menu {:fx/type :context-menu
                                  :items [{:fx/type :menu-item
                                           :id "timeline-rename-show"
                                           :text "Rename show…"
                                           :on-action (inline-edit/start-edit :timeline-cue-editor)}]}
                   :on-commit {:event/type :timeline/set-name
                               :show-id show-id}}}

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
                       :cue-key play-key
                       :own (:target show)
                       :inherited (targets/cue-fallback nil nil (fx/sub-ctx context routing-subs/default-target))
                       :on-set {:event/type :timeline/set-cue-target :show-id show-id}
                       :tooltip "Where the show's content goes, unless a clip, a group or a track sets its own"}
                      {:fx/type reroute-editor/reroute-field
                       :cue-key play-key}
                      {:fx/type :region
                       :h-box/hgrow :always}
                      (common/close-button :timeline-cue-editor)]}]}))))

(def ^:private window-keys
  {:space (fn [^KeyEvent e]
            (events/dispatch! {:event/type (if (.isShiftDown e) :timeline/continue-play :timeline/play-from-cursor)}))
   :f9 (fn [_] (events/dispatch! {:event/type :recording/toggle}))})

(defn- escape!
  [^Scene scene]
  (let [state (state/get-raw-state)
        show-id (get-in state [:ui :dialogs :timeline-cue-editor :show-id])
        view (editor-defaults/view (get-in state [:ui :timeline-editor show-id]))
        value (when-let [show (shows/show-at state show-id)]
                (assoc view :cue show :rows (layout/shown-rows show view)))
        props (.getProperties scene)
        event (canvas-input/escape-event show-id value (.get props ::asked))]
    (.put props ::asked (when (not= :vibe/press (:event/type event)) view))
    (events/dispatch! event)))

(defn- handle-transport-key
  [^KeyEvent e]
  (let [shortcut? (or (.isShortcutDown e) (.isControlDown e))]
    (cond
      (panel-buttons/on-key :timeline-cue-editor e)
      nil

      (and shortcut? (= KeyCode/S (.getCode e)))
      (do (.consume e)
          (events/dispatch! {:event/type (if (.isShiftDown e) :file/save-as :file/save)}))

      (and (not shortcut?) (not (keys/typing-target? e)))
      (when (= KeyCode/ESCAPE (.getCode e))
        (.consume e)
        (escape! (.getSource e))))))

(defn- window-title
  [show]
  (str "Timeline Editor - " (if (nil? show) "(deleted)" (shows/title show))))

(def ^:private ext-home-on-record
  (fx/make-ext-with-props
   {:session-id (prop/make (mutator/setter (fn [node session-id]
                                             (when session-id
                                               (Platform/runLater #(keys/go-home! node)))))
                           lifecycle/scalar)}))

(defn timeline-cue-editor-dialog
  [{:keys [fx/context]}]
  (let [{:keys [show-id]} (fx/sub-ctx context subs/dialog-data :timeline-cue-editor)
        show (fx/sub-ctx context subs/show-cue show-id)
        recording (fx/sub-ctx context timeline-subs/recording-status)]
    {:fx/type common/dialog-stage
     :dialog-id :timeline-cue-editor
     :title (window-title show)
     :window-keys window-keys
     :on-key-extra handle-transport-key
     :own-escape? true
     :on-focused-changed {:event/type :trigger/window-focus}
     :content {:fx/type fx/ext-on-instance-lifecycle
               :on-created (fn [node]
                             (Platform/runLater #(keys/take-focus-from-removed-owners! node)))
               :desc {:fx/type ext-home-on-record
                      :props {:session-id (when (= show-id (:show-id recording)) (:session-id recording))}
                      :desc {:fx/type timeline-cue-editor-content}}}}))
