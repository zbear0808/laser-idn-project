(ns laser-show.css.shows
  "Styles for the Shows tab: its header, the table and its cells.
   There is no row-level
   \"playing\" style: the ▶ cell shows what plays."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def shows
  (css/register ::shows
    (let [{:keys [bg-base text-muted]} theme/base-colors
          {:keys [text-primary text-secondary bg-panel border-panel accent-info accent-warning accent-success]} theme/semantic-colors
          {:keys [on-bg-hover]} theme/computed-colors]
      {".shows-header"
       {:-fx-background-color bg-base
        :-fx-padding [0 0 4 0]
        :-fx-spacing 8
        :-fx-alignment "center-left"}
       ".shows-search"
       {:-fx-pref-width 260
        :-fx-border-color accent-info
        :-fx-border-radius 3
        :-fx-border-width 0}
       ".shows-search:focused"
       {:-fx-border-width 1}

       ".shows-table"
       {:-fx-background-color bg-base
        :-fx-control-inner-background bg-base
        :-fx-control-inner-background-alt bg-panel
        :-fx-table-cell-border-color border-panel
        :-fx-border-color border-panel}
       ".shows-table .column-header-background"
       {:-fx-background-color bg-panel}
       ".shows-table .column-header"
       {:-fx-background-color bg-panel
        :-fx-border-color ["transparent" border-panel border-panel "transparent"]}
       ".shows-table .filler"
       {:-fx-background-color bg-panel}
       ".shows-table .column-header .label"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-font-weight "bold"}
       ".shows-table .column-header .arrow"
       {:-fx-background-color text-secondary}
       ".shows-table .table-row-cell"
       {:-fx-background-color bg-base
        :-fx-border-color ["transparent" "transparent" border-panel "transparent"]}
       ".shows-table .table-row-cell:odd"
       {:-fx-background-color bg-panel}
       ".shows-table .table-row-cell:selected"
       {:-fx-background-color on-bg-hover}
       ".shows-table .table-cell"
       {:-fx-text-fill text-primary
        :-fx-padding [0 6 0 6]
        :-fx-alignment "center-left"}
       ".shows-table .table-cell .label"
       {:-fx-text-fill text-primary
        :-fx-font-size 12}
       ".shows-table .placeholder .label"
       {:-fx-text-fill text-muted}

       ".shows-table .table-cell .label.shows-cell-muted"
       {:-fx-text-fill text-muted}
       ".shows-table .table-cell .label.shows-cell-approx"
       {:-fx-opacity 0.6}
       ".shows-table .table-cell .label.shows-cell-mono"
       {:-fx-font-family theme/mono-family}
       ".shows-status"
       {:-fx-text-fill accent-success
        :-fx-font-size 11}
       ".shows-tc-problem"
       {:-fx-text-fill accent-warning}

       ".shows-edit-field"
       {:-fx-padding [0 4 0 4]
        :-fx-font-size 12}

       ".shows-anchor"
       {:-fx-font-family theme/mono-family
        :-fx-text-fill text-primary
        :-fx-font-size 12}
       ".shows-track"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11}})))
