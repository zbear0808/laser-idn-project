(ns laser-show.views.tabs.grid
  "Grid tab component - the main cue trigger interface.
   
   The grid has 8 columns, and rows down to one past its last cue
   (extractors/cue-grid-size): an empty row is always at the bottom.
   
   Uses the generic grid-tab component for consistent grid layout."
  (:require
   [laser-show.subs :as subs]
   [laser-show.views.components.grid-tab :as grid-tab]
   [laser-show.views.components.grid-cell :as grid-cell]
   [laser-show.views.components.pattern-pads :as pattern-pads]
   [laser-show.views.components.target-control :as target-control]))

(defn grid-tab
  "The cue grid tab: a column's number sets its default target, the pattern pads sit
   right of the title."
  [{:keys [fx/context]}]
  {:fx/type grid-tab/generic-grid-tab
   :size-sub subs/grid-size
   :cell-component grid-cell/grid-cell
   :column-component target-control/column-target-header
   :header-extra {:fx/type :v-box
                  :alignment :center-right
                  :spacing 4
                  :children [{:fx/type pattern-pads/pattern-strip}]}
   :header-text "Cue Grid"
   :hint-text "Click: play or stop · Double-click or right-click: edit · Drag: move"})
