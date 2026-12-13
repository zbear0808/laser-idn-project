(ns laser-show.css.visual-editors
  "CSS styles for visual parameter editors (spatial canvas, curve editor, etc.).
   
   Provides CSS classes for:
   - Visual editor containers (corner pin, translate, RGB curves)
   - Hint text labels
   - Coordinate display labels
   - Mode selector buttons
   - Info panels
   
   Usage:
   Include (::css/url visual-editors) in your scene's :stylesheets vector."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def visual-editors
  "Visual editor styles for the application."
  (css/register ::visual-editors
    (let [{:keys [bg-primary bg-elevated bg-interactive bg-hover
                  text-secondary text-muted]} theme/semantic-colors]
      
      {
       ".visual-editor"
       {:-fx-background-color bg-primary
        :-fx-background-radius 4}
       
       ".visual-editor-hint"
       {:-fx-text-fill text-muted
        :-fx-font-size 10
        :-fx-font-style "italic"}

       ".visual-editor-coord"
       {:-fx-font-size 10
        :-fx-font-family "'Consolas', monospace"}
       
       ".visual-editor-coord-tl"
       {:-fx-text-fill "#FF5722"
        :-fx-font-size 10
        :-fx-font-family "'Consolas', monospace"}
       
       ".visual-editor-coord-tr"
       {:-fx-text-fill "#4CAF50"
        :-fx-font-size 10
        :-fx-font-family "'Consolas', monospace"}
       
       ".visual-editor-coord-bl"
       {:-fx-text-fill "#2196F3"
        :-fx-font-size 10
        :-fx-font-family "'Consolas', monospace"}
       
       ".visual-editor-coord-br"
       {:-fx-text-fill "#FFC107"
        :-fx-font-size 10
        :-fx-font-family "'Consolas', monospace"}

       ".visual-editor-reset-btn"
       {:-fx-background-color bg-hover
        :-fx-text-fill text-secondary
        :-fx-font-size 10
        :-fx-padding ["4px" "12px"]}

       ".scale-uniform-checkbox"
       {:-fx-text-fill text-secondary
        :-fx-font-size 10}
       
       ".scale-uniform-checkbox > .box > .mark"
       {:-fx-background-color "white"}
       
       ".scale-uniform-checkbox > .box"
       {:-fx-background-color bg-interactive
        :-fx-border-color "#606060"
        :-fx-border-radius 2
        :-fx-background-radius 2}

       ".visual-editor-modulator-header"
       {:-fx-padding ["4px" "8px"]
        :-fx-background-color bg-elevated
        :-fx-border-color "#404040"
        :-fx-border-width ["0px" "0px" "1px" "0px"]
        :-fx-border-radius ["4px" "4px" "0px" "0px"]
        :-fx-background-radius ["4px" "4px" "0px" "0px"]}
       
       ".visual-editor-modulator-toggle"
       {:-fx-font-size 10
        :-fx-padding ["3px" "10px"]
        :-fx-background-color "#404040"
        :-fx-text-fill "#B0B0B0"
        :-fx-cursor "hand"}
       
       ".visual-editor-modulator-active"
       {:-fx-font-size 10
        :-fx-padding ["3px" "10px"]
        :-fx-background-color (:accent-success theme/semantic-colors)
        :-fx-text-fill "white"
        :-fx-cursor "hand"}})))
