(ns laser-show.views.tabs.grid
  "Grid tab component - the main cue trigger interface.
   
   The grid has 8 columns, and rows down to one past its last cue
   (extractors/cue-grid-size): an empty row is always at the bottom.
   
   Uses the generic grid-tab component for consistent grid layout."
  (:require
   [laser-show.subs :as subs]
   [laser-show.views.components.file-browser :as file-browser]
   [laser-show.views.components.grid-tab :as grid-tab]
   [laser-show.views.components.grid-cell :as grid-cell]
   [laser-show.views.components.shortcuts :as shortcuts]
   [laser-show.views.components.target-control :as target-control]))

(defn grid-tab
  "The cue grid tab: the file browser on its left, a column's number sets its
   default target."
  [_]
  (file-browser/beside
   {:fx/type grid-tab/generic-grid-tab
    :size-sub subs/grid-size
    :max-rows subs/max-cue-rows
    :cell-component grid-cell/grid-cell
    :column-component target-control/column-target-header
    :header-extra {:fx/type :h-box
                   :alignment :center-right
                   :spacing 8
                   :children [{:fx/type file-browser/toggle-button}]}
    :header-text "Cue Grid"
    :hint-text (str "Click: play or stop · Right-click or " (shortcuts/alt-click-text) ": edit · Drag: move")}))
