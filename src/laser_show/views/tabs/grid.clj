(ns laser-show.views.tabs.grid
  "The cue grid tab: the cue trigger interface, its size set on its header
   (up to 16×16), laid out by the generic grid-tab component."
  (:require
   [cljfx.api :as fx]
   [laser-show.state.grid :as grid]
   [laser-show.subs :as subs]
   [laser-show.views.components.applied-value :as applied-value]
   [laser-show.views.components.grid-tab :as grid-tab]
   [laser-show.views.components.grid-cell :as grid-cell]
   [laser-show.views.components.pattern-pads :as pattern-pads]
   [laser-show.views.components.target-control :as target-control]))

(defn- size-spinner
  [id dim value most]
  {:fx/type applied-value/applied-control
   :property :value
   :address [:grid-size dim]
   :value value
   :on-change (fn [v] (when (some? v) {:event/type :grid/set-size dim v}))
   :desc {:fx/type :spinner
          :id id
          :pref-width 64
          :editable true
          :value-factory {:fx/type :integer-spinner-value-factory
                          :min 1
                          :max most}}})

(defn- size-control
  [{:keys [fx/context]}]
  (let [[cols rows] (fx/sub-ctx context subs/grid-size)]
    {:fx/type :h-box
     :id "grid-size"
     :alignment :center-right
     :spacing 4
     :children [{:fx/type :label :text "Columns"}
                (size-spinner "grid-size-cols" :cols cols grid/max-cols)
                {:fx/type :label :text "Rows"}
                (size-spinner "grid-size-rows" :rows rows grid/max-rows)]}))

(defn grid-tab
  "The cue grid tab: a column's number sets its default target, the pattern pads and
   the grid's size sit right of the title."
  [{:keys [fx/context]}]
  {:fx/type grid-tab/generic-grid-tab
   :cell-component grid-cell/grid-cell
   :column-component target-control/column-target-header
   :header-extra {:fx/type :v-box
                  :alignment :center-right
                  :spacing 4
                  :children [{:fx/type pattern-pads/pattern-strip}
                             {:fx/type size-control}]}
   :header-text "Cue Grid"
   :hint-text "Click: play or stop · Double-click or right-click: edit · Drag: move"})
