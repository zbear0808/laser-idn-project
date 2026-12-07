(ns laser-show.css.rekordbox-import
  "Styles for File → Import from rekordbox… (views/dialogs/rekordbox_import.clj):
   the playlist list, the rows and their status chips, the sync section."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def rekordbox-import
  (css/register ::rekordbox-import
    (let [{:keys [bg-base interactive border text-muted green blue orange red]} theme/base-colors
          {:keys [text-primary text-secondary selection-bg]} theme/semantic-colors]
      {".rk-import-root"
       {:-fx-background-color bg-base}
       ".rk-section-label"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-font-weight "bold"}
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
       {:-fx-background-color "#161616"
        :-fx-border-color "#262626"
        :-fx-border-width 1}
       ".rk-pane > .viewport"
       {:-fx-background-color "#161616"}
       ".rk-pane .scroll-pane"
       {:-fx-background-color "transparent"}

       ".rk-playlist"
       {:-fx-background-color "transparent"
        :-fx-background-radius 3
        :-fx-text-fill text-primary
        :-fx-alignment "center-left"
        :-fx-padding [3 6 3 6]}
       ".rk-playlist:hover"
       {:-fx-background-color interactive}
       ".rk-playlist-selected"
       {:-fx-background-color (str selection-bg "55")}
       ".rk-playlist-selected:hover"
       {:-fx-background-color (str selection-bg "77")}
       ".rk-folder"
       {:-fx-text-fill text-secondary
        :-fx-font-weight "bold"
        :-fx-padding [3 6 3 6]}

       ".rk-header-cell"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-font-weight "bold"}
       ".rk-row"
       {:-fx-padding [3 6 3 6]
        :-fx-border-color ["transparent" "transparent" "#1E1E1E" "transparent"]}
       ".rk-cell"
       {:-fx-text-fill text-primary
        :-fx-font-size 12}
       ".rk-cell-muted"
       {:-fx-text-fill text-muted
        :-fx-font-size 12}
       ".rk-tc"
       {:-fx-text-fill text-primary
        :-fx-font-family "monospace"
        :-fx-font-size 12}
       ".rk-refused"
       {:-fx-text-fill orange
        :-fx-font-size 11}
       ".rk-tempo-flag"
       {:-fx-text-fill orange
        :-fx-font-size 11}

       ".rk-chip"
       {:-fx-background-radius 8
        :-fx-border-radius 8
        :-fx-border-width 1
        :-fx-padding [1 7 1 7]
        :-fx-font-size 11}
       ".rk-chip-matched"
       {:-fx-text-fill text-primary :-fx-border-color green :-fx-background-color (str green "55")}
       ".rk-chip-suggested"
       {:-fx-text-fill text-primary :-fx-border-color blue :-fx-background-color (str blue "33")}
       ".rk-chip-ambiguous"
       {:-fx-text-fill orange :-fx-border-color orange :-fx-background-color "transparent"}
       ".rk-chip-new"
       {:-fx-text-fill text-secondary :-fx-border-color border :-fx-background-color "transparent"}
       ".rk-chip-duplicate"
       {:-fx-text-fill text-muted :-fx-border-color border :-fx-border-style "segments(3, 3)"
        :-fx-background-color "transparent"}
       ".rk-chip-used"
       {:-fx-text-fill text-muted :-fx-border-color border :-fx-border-style "segments(3, 3)"
        :-fx-background-color "transparent"}

       ".rk-sync"
       {:-fx-padding [8 0 0 0]
        :-fx-border-color ["#262626" "transparent" "transparent" "transparent"]}
       ".rk-summary"
       {:-fx-text-fill text-secondary}})))
