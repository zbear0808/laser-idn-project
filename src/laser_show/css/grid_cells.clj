(ns laser-show.css.grid-cells
  "Grid cell styles: cue and effect cells by state (empty, content, active, held),
   combined as classes ('grid-cell grid-cell-active'), never inline."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def grid-cells
  "Grid cell styles for the application."
  (css/register ::grid-cells
    (let [{:keys [bg-interactive bg-hover text-primary text-muted
                  selection-bg border-default]} theme/semantic-colors
          {:keys [cell-content cell-content-hover]} theme/computed-colors
          {:keys [blue orange]} theme/base-colors]
      
      {".grid-cell"
       {:-fx-background-radius 4
        :-fx-border-radius 4
        :-fx-border-color border-default
        :-fx-border-width 1
        :-fx-cursor "hand"}

       ".grid-cell-empty"
       {:-fx-background-color bg-interactive}
       
       ".grid-cell-selected"
       {:-fx-border-color blue
        :-fx-border-width 2}

       ".grid-cell-learning"
       {:-fx-border-color orange
        :-fx-border-width 2
        :-fx-effect (str "dropshadow(gaussian, " orange ", 8, 0.4, 0, 0)")}
       
       ".grid-cell-content"
       {:-fx-background-color cell-content}
       
       ".grid-cell-content.grid-cell-active"
       {:-fx-background-color selection-bg
        :-fx-effect (str "dropshadow(gaussian, " blue ", 10, 0.5, 0, 0)")}

       ".grid-cell.grid-cell-content.grid-cell-held"
       {:-fx-border-color blue
        :-fx-border-width 2
        :-fx-border-style "dashed"}

       ".grid-cell:hover"
       {:-fx-background-color bg-hover
        :-fx-border-color text-muted}
       
       ".grid-cell.grid-cell-content.grid-cell-active:hover"
       {:-fx-background-color selection-bg
        :-fx-opacity 0.9}
       
       ".grid-cell.grid-cell-content:hover"
       {:-fx-background-color cell-content-hover}

       ".grid-cell-label"
       {:-fx-text-fill text-primary
        :-fx-font-size 12
        :-fx-wrap-text true
        :-fx-text-alignment "center"}

       ".grid-cell-picture-label"
       {:-fx-wrap-text false}

       ".grid-cell-learning-badge"
       {:-fx-text-fill orange
        :-fx-font-size 8
        :-fx-font-weight "bold"}

       ".grid-cell-trigger-indicator"
       {:-fx-text-fill blue
        :-fx-font-size 9}

       ".grid-cell-warning-indicator"
       {:-fx-text-fill orange
        :-fx-font-size 9
        :-fx-font-weight "bold"}})))
