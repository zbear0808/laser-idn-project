(ns laser-show.views.dialogs.step-grid-editor
  "The step grid's own non-modal window, opened from a cue's Pattern chip, its pattern
   window or an effects cell: a row per place, a column per step, click or drag to
   paint, ⌘Z / ⇧⌘Z / ⌘Y undo and redo. Greyed out while the pattern's keyframes or the
   show lock are on; the playhead and Now line come from the show clock's newest tick,
   never app state."
  (:require [laser-show.state.grid :as grid]
            [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.step-grid :as step-grid-view]
            [laser-show.views.dialogs.common :as common])
  (:import [javafx.stage WindowEvent]))

(def ^:private dialog-id :step-grid-editor)

(defn window-title
  "\"Step Grid — Cue A1 \"Beams\" · Zone pattern\": where the pattern is and its cue's
   or cell's name, at slot [col row]; a show's pattern gives \"Step Grid — Show
   \"Intro\" · Zone pattern\"."
  [{:keys [domain entity-key]} slot chain-name]
  (if (shows/play-key? entity-key)
    (str "Step Grid — Show \"" (shows/title {:name chain-name}) "\" · Zone pattern")
    (let [[col row] slot]
      (str "Step Grid — " (if (= :effect-chains domain) "Effects " "Cue ") (u/cell-label col row)
           (when (seq chain-name) (str " \"" chain-name "\""))
           " · Zone pattern"))))

(defn- guard-text
  [{:keys [keyframes? locked?]}]
  (cond
    keyframes? "This pattern's keyframes are on. Switch them off to edit its grid."
    locked? "The show lock is on. Unlock it on the Perform tab to edit this grid."
    :else nil))

(defn- note [id text & classes]
  {:fx/type :label
   :id id
   :text text
   :wrap-text true
   :style-class (into ["label" "zone-pattern-fold"] classes)})

(defn- content
  [{:keys [fx/context]}]
  (let [{:keys [target editor-id]} (fx/sub-ctx context subs/dialog-data dialog-id)
        grid (when target (fx/sub-ctx context subs/step-grid target))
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
              :children [{:fx/type step-grid-view/toolbar :target target :grid grid}
                         {:fx/type step-grid-view/grid-view :editor-id editor-id :target target :grid grid}
                         {:fx/type step-grid-view/moves-and-pads :target target :grid grid}]}]
            (when guard
              [(note "step-grid-guard" guard "zone-pattern-warning" "zone-pattern-warning-warn")])
            (when-let [text (:every-laser-note grid)]
              [(note "step-grid-every-laser-note" text)])
            [(assoc (note "step-grid-fold" (fx/sub-ctx context subs/pattern-fold (get-in grid [:params :zones])))
                    :graphic {:fx/type :label :text "ⓘ" :style-class ["label" "zone-pattern-fold-icon"]})]))}}
        {:fx/type :v-box
         :v-box/vgrow :always
         :alignment :center
         :style-class "dialog-placeholder"
         :children [{:fx/type :label
                     :id "step-grid-missing"
                     :text "This pattern is no longer in this cell."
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
  (let [{:keys [target editor-id]} (fx/sub-ctx context subs/dialog-data dialog-id)
        entity-key (:entity-key target)
        effects? (= :effect-chains (:domain target))
        slot (fx/sub-ctx context subs/key-slot (if effects? (grid/fx-key entity-key) entity-key))
        [col row] slot
        chain-name (cond
                     effects? (:name (fx/sub-ctx context subs/effect-cell-chain col row))
                     :else (when-let [p (shows/cue-path entity-key)] (fx/sub-val context get-in (conj p :name))))]
    {:fx/type common/dialog-stage
     :dialog-id dialog-id
     :title (window-title target slot chain-name)
     :min-width 720
     :min-height 460
     :on-close-request (close-request editor-id)
     :content {:fx/type content}}))
