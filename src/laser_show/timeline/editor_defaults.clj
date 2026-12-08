(ns laser-show.timeline.editor-defaults
  "The timeline editor's defaults, in one place for the app state's
   domains, the editor's handlers and its views. Pure."
  (:require [laser-show.timeline.layout :as layout]
            [laser-show.timeline.quantize :as quantize]))

(def default-view
  "A show's editor view state before it is touched ([:ui :timeline-editor
   show-id]). Zoom and scroll are the editor's own."
  {:selection #{} :cursor-beat 0.0})

(defn view
  "A show's editor view state as stored ([:ui :timeline-editor show-id],
   nil before it is touched) over default-view."
  [stored]
  (merge default-view stored))

(def default-prefs
  "The editor-wide timeline preferences before any change ([:ui
   :timeline-prefs])."
  {:snap {:enabled? true :value 0.25}
   :add-panel {:open? false :preset-tab :geometric :effect-tab :shape}
   :inspector-open? true
   :ruler-mode :bars
   :detail-height layout/default-detail-height
   :quantize quantize/default-settings})
