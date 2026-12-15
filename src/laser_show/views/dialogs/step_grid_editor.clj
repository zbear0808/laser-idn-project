(ns laser-show.views.dialogs.step-grid-editor
  "The steps window, a cue's own non-modal window, opened from its Target menu or its
   grid cell's ⇄: a row per group, a column per step, click or drag to paint, ⌘Z / ⇧⌘Z
   / ⌘Y undo and redo. Greyed out while the show lock is on; the playhead and Now line
   come from the show clock's newest tick, never app state."
  (:require [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.step-grid :as step-grid-view]
            [laser-show.views.dialogs.common :as common])
  (:import [javafx.stage WindowEvent]))

(def ^:private dialog-id :step-grid-editor)

(defn window-title
  "\"Steps — Cue A1 \"Beams\"\": the cue under playback key cue-key and its name; a
   show's steps give \"Steps — Show \"Intro\"\"."
  [cue-key chain-name]
  (if (shows/play-key? cue-key)
    (str "Steps — Show \"" (shows/title {:name chain-name}) "\"")
    (let [[col row] cue-key]
      (str "Steps — Cue " (u/cell-label col row)
           (when (seq chain-name) (str " \"" chain-name "\""))))))

(defn- guard-text
  [{:keys [locked?]}]
  (when locked? "The show lock is on. Unlock it on the Perform tab to edit these steps."))

(defn- note [id text & classes]
  {:fx/type :label
   :id id
   :text text
   :wrap-text true
   :style-class (into ["label" "zone-pattern-fold"] classes)})

(defn- content
  [{:keys [fx/context]}]
  (let [{:keys [cue-key editor-id]} (fx/sub-ctx context subs/dialog-data dialog-id)
        grid (fx/sub-ctx context routing-subs/step-grid cue-key)
        guard (when grid (guard-text grid))
        close {:event/type :ui/close-dialog :dialog-id dialog-id :editor-id editor-id}]
    {:fx/type :v-box
     :spacing 0
     :style-class "dialog-content"
     :pref-width 940
     :pref-height 600
     :children
     [(if grid
        {:fx/type :scroll-pane
         :v-box/vgrow :always
         :fit-to-width true
         :style-class "scroll-pane-base"
         :content
         {:fx/type :v-box
          :spacing 12
          :padding 14
          :children
          (vec
           (concat
            [{:fx/type :v-box
              :id "step-grid-edit-area"
              :spacing 12
              :disable (some? guard)
              :children [{:fx/type step-grid-view/toolbar :cue-key cue-key :grid grid}
                         {:fx/type step-grid-view/grid-view :editor-id editor-id :cue-key cue-key :grid grid}]}]
            (when guard
              [(note "step-grid-guard" guard "zone-pattern-warning" "zone-pattern-warning-warn")])
            (map-indexed (fn [i {:keys [level text]}]
                           (note (str "step-grid-warning-" i) text "zone-pattern-warning" (str "zone-pattern-warning-" (name level))))
                         (:warnings grid))
            [(assoc (note "step-grid-fold" (fx/sub-ctx context routing-subs/steps-fold (mapv :ref (:rows grid))))
                    :graphic {:fx/type :label :text "ⓘ" :style-class ["label" "zone-pattern-fold-icon"]})]))}}
        {:fx/type :v-box
         :v-box/vgrow :always
         :alignment :center
         :style-class "dialog-placeholder"
         :children [{:fx/type :label
                     :id "step-grid-missing"
                     :text "This cue has no steps."
                     :style-class "dialog-placeholder-text"}]})
      {:fx/type :h-box
       :alignment :center-left
       :spacing 12
       :style-class "dialog-footer"
       :children (cond-> []
                   grid (conj {:fx/type step-grid-view/now-line :grid grid})
                   :always (into [{:fx/type :region :h-box/hgrow :always}
                                  {:fx/type :button
                                   :id "step-grid-close"
                                   :text "Close"
                                   :min-width :use-pref-size
                                   :style-class "button-primary"
                                   :on-action close}]))}]}))

(defn- close-request
  [editor-id]
  (fn [^WindowEvent e]
    (.consume e)
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id dialog-id :editor-id editor-id})))

(defn step-grid-editor-dialog
  "The step grid window."
  [{:keys [fx/context]}]
  (let [{:keys [cue-key editor-id]} (fx/sub-ctx context subs/dialog-data dialog-id)
        chain-name (when (some? cue-key) (fx/sub-val context get-in (conj (shows/cue-path cue-key) :name)))]
    {:fx/type common/dialog-stage
     :dialog-id dialog-id
     :title (if (some? cue-key) (window-title cue-key chain-name) "Steps")
     :min-width 720
     :min-height 460
     :on-close-request (close-request editor-id)
     :content {:fx/type content}}))
