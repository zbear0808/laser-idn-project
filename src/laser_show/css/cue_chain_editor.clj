(ns laser-show.css.cue-chain-editor
  "Cue chain editor dialog styles: its layout, sections and placeholders."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def cue-chain-editor
  "Cue chain editor styles."
  (css/register ::cue-chain-editor
    (let [{:keys [bg-primary border-subtle]} theme/semantic-colors]
      
      {
       ".dialog-content"
       {:-fx-background-color bg-primary
        :-fx-spacing 0}
       
       ".dialog-footer"
       {:-fx-background-color bg-primary
        :-fx-padding 12
        :-fx-spacing 8
        :-fx-border-color border-subtle
        :-fx-border-width ["1px" "0px" "0px" "0px"]}
       
       ".dialog-warning-line"
       {:-fx-background-color bg-primary
        :-fx-text-fill (:orange theme/base-colors)
        :-fx-font-size 11
        :-fx-padding ["6px" "12px"]
        :-fx-border-color border-subtle
        :-fx-border-width ["1px" "0px" "0px" "0px"]}
       
       ".dialog-section"
       {:-fx-background-color bg-primary
        :-fx-padding 8
        :-fx-spacing 8
        :-fx-border-color border-subtle
        :-fx-border-width [0 0 1 0]}
       
       ".dialog-section.flush"
       {:-fx-padding 0
        :-fx-spacing 0}

       ".dialog-placeholder"
       {:-fx-background-color bg-primary
        :-fx-alignment "center"}

       ".dialog-separator"
       {:-fx-border-color border-subtle
        :-fx-border-width ["1px" "0px" "0px" "0px"]}
       
       ".cue-chain-left-column"
       {:-fx-pref-width 280
        :-fx-max-width 280
        :-fx-spacing 0}})))
