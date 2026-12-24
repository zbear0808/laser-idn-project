(ns laser-show.css.visual-editors
  "Visual parameter editor styles: containers, hints and coordinate labels."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def visual-editors
  "Visual editor styles for the application."
  (css/register ::visual-editors
    (let [{:keys [bg-primary bg-elevated 
                  text-secondary ]} theme/semantic-colors]
      
      {
       ".visual-editor"
       {:-fx-background-color bg-primary
        :-fx-background-radius 4}

       ".visual-editor-coord-tl"
       {:-fx-text-fill "#FF5722"
        :-fx-font-size 10
        :-fx-font-family theme/mono-family}
       
       ".visual-editor-coord-tr"
       {:-fx-text-fill "#4CAF50"
        :-fx-font-size 10
        :-fx-font-family theme/mono-family}
       
       ".visual-editor-coord-bl"
       {:-fx-text-fill "#2196F3"
        :-fx-font-size 10
        :-fx-font-family theme/mono-family}
       
       ".visual-editor-coord-br"
       {:-fx-text-fill "#FFC107"
        :-fx-font-size 10
        :-fx-font-family theme/mono-family}

       ".scale-flag-checkbox"
       {:-fx-text-fill text-secondary
        :-fx-font-size 10}
       
       ".visual-editor-modulator-header"
       {:-fx-padding ["4px" "8px"]
        :-fx-background-color bg-elevated
        :-fx-border-color (:border-subtle theme/semantic-colors)
        :-fx-border-width ["0px" "0px" "1px" "0px"]
        :-fx-border-radius ["4px" "4px" "0px" "0px"]
        :-fx-background-radius ["4px" "4px" "0px" "0px"]}})))
