(ns laser-show.css.rekordbox-import
  "Styles for File → Import from rekordbox… (views/dialogs/rekordbox_import.clj):
   the playlist list, the rows and their status chips, the sync section."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def rekordbox-import
  (css/register ::rekordbox-import
    (let [{:keys [bg-base text-muted orange red]} theme/base-colors
          {:keys [text-primary text-secondary bg-panel border-panel]} theme/semantic-colors]
      {".rk-import-root"
       {:-fx-background-color bg-base}
       ".rk-source"
       {:-fx-text-fill text-primary}
       ".rk-source-empty"
       {:-fx-text-fill text-muted}
       ".rk-warning"
       {:-fx-text-fill orange}
       ".rk-error"
       {:-fx-text-fill red}
       ".rk-placeholder"
       {:-fx-text-fill text-muted}

       ".rk-pane"
       {:-fx-background-color bg-panel
        :-fx-border-color border-panel
        :-fx-border-width 1}
       ".rk-pane > .viewport"
       {:-fx-background-color bg-panel}
       ".rk-pane .scroll-pane"
       {:-fx-background-color "transparent"}

       ".rk-folder"
       {:-fx-text-fill text-secondary
        :-fx-font-weight "bold"
        :-fx-padding [3 6 3 6]}

       ".rk-row"
       {:-fx-padding [3 6 3 6]
        :-fx-border-color ["transparent" "transparent" border-panel "transparent"]}
       ".rk-cell"
       {:-fx-text-fill text-primary
        :-fx-font-size 12}
       ".rk-cell-muted"
       {:-fx-text-fill text-muted
        :-fx-font-size 12}
       ".rk-tc"
       {:-fx-text-fill text-primary
        :-fx-font-family theme/mono-family
        :-fx-font-size 12}
       ".rk-refused"
       {:-fx-text-fill orange
        :-fx-font-size 11}
       ".rk-tempo-flag"
       {:-fx-text-fill orange
        :-fx-font-size 11}

       ".rk-sync"
       {:-fx-padding [8 0 0 0]
        :-fx-border-color [border-panel "transparent" "transparent" "transparent"]}
       ".rk-summary"
       {:-fx-text-fill text-secondary}})))
