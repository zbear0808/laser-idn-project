(ns laser-show.views.tabs.effects
  "Effects grid tab - for managing effect chains per cell.
   
   Similar to the cue grid but for effect modifiers.
   Uses the generic grid-tab component for consistent grid layout."
  (:require
   [cljfx.api :as fx]
   [laser-show.subs :as subs]
   [laser-show.views.components.file-browser :as file-browser]
   [laser-show.views.components.grid-tab :as grid-tab]
   [laser-show.views.components.grid-cell :as grid-cell]))

(defn effects-tab
  "The effects tab's grid, the file browser on its left while open; while no cell but a
   new project's Master has an effect, a line says what they are for."
  [{:keys [fx/context]}]
  (cond-> {:fx/type :border-pane
           :center {:fx/type grid-tab/generic-grid-tab
                    :size-sub subs/effects-grid-size
                    :max-rows subs/effects-grid-rows
                    :cell-component grid-cell/effects-cell
                    :header-extra {:fx/type file-browser/toggle-button}
                    :header-text "Effects Grid"
                    :hint-text "Click: on or off · Double-click or right-click: edit · Drag: move"
                    :empty-hint (when (fx/sub-ctx context subs/effects-grid-empty?)
                                  "Effect cells change every playing cue. Double-click one to start")}}
    (fx/sub-ctx context subs/browser-open?) (assoc :left {:fx/type file-browser/file-browser})))
