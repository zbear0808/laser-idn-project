(ns laser-show.views.dialogs.zone-pattern-editor
  "A cue's Reroute window (\"Reroute — Cue A1 \"Beams\"\"), dialog data {:cue-key k}:
   the shared effect parameter editor on the cue's :cue-zone-patterns; Remove takes it
   away."
  (:require [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.dialogs.common :as common]))

(defn window-title
  "\"Reroute — Cue A1 \"Beams\"\": the cell and the cue's name; a show's key gives
   \"Reroute — Show \"Intro\"\"."
  [cue-key cue-name]
  (if (shows/play-key? cue-key)
    (str "Reroute — Show \"" (shows/title {:name cue-name}) "\"")
    (let [[col row] cue-key]
      (str "Reroute — Cue " (u/cell-label col row)
           (when (seq cue-name) (str " \"" cue-name "\""))))))

(defn- content
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :zone-pattern-editor)
        cue-key (:cue-key dialog-data)
        {:keys [effect-path] reroute :effect} (fx/sub-ctx context routing-subs/cue-reroute cue-key)
        close {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor}]
    {:fx/type :v-box
     :spacing 0
     :style-class "dialog-content"
     :pref-width 760
     :pref-height 620
     :children
     [(if reroute
        {:fx/type param-editor/effect-parameter-editor
         :v-box/vgrow :always
         :domain :cue-zone-patterns
         :entity-key cue-key
         :effect-path effect-path
         :effect reroute
         :effect-def (fx/sub-ctx context subs/effect-descriptor (:effect-id reroute))
         :dialog-data dialog-data
         :size :full}
        {:fx/type :v-box
         :v-box/vgrow :always
         :alignment :center
         :style-class "dialog-placeholder"
         :children [{:fx/type :label
                     :text "This cue has no Reroute. Click its Reroute chip to add one."
                     :style-class "dialog-placeholder-text"}]})
      {:fx/type :h-box
       :alignment :center-left
       :spacing 12
       :style-class "dialog-footer"
       :children [{:fx/type :region :h-box/hgrow :always}
                  {:fx/type :button
                   :id "reroute-window-remove"
                   :text "Remove"
                   :min-width :use-pref-size
                   :disable (nil? reroute)
                   :style-class "button-secondary"
                   :tooltip {:fx/type :tooltip :text "Take the Reroute off this cue: its pictures stay in the places they're drawn into"}
                   :on-action (fn [_]
                                (events/dispatch! {:event/type :zone-patterns/remove-cue-reroute :cue-key cue-key})
                                (events/dispatch! close))}
                  {:fx/type :button
                   :id "reroute-window-close"
                   :text "Close"
                   :min-width :use-pref-size
                   :style-class "button-primary"
                   :on-action close}]}]}))

(defn zone-pattern-editor-dialog
  "A cue's Reroute window."
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :zone-pattern-editor)
        cue-key (:cue-key dialog-data)
        cue-name (when (some? cue-key) (fx/sub-val context get-in (conj (shows/cue-path cue-key) :name)))]
    {:fx/type common/dialog-stage
     :dialog-id :zone-pattern-editor
     :title (window-title cue-key cue-name)
     :min-width 640
     :min-height 480
     :content {:fx/type content}}))
