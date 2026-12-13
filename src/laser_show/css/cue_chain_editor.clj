(ns laser-show.css.cue-chain-editor
  "CSS styles for the cue chain editor dialog.
   
   Provides CSS classes for:
   - Main dialog layout
   - Preset bank (tabbed browser)
   - Preset parameter editor
   - Cue chain sidebar (extends effect-chain-sidebar styles)
   
   Usage:
   Include (::css/url cue-chain-editor) in your scene's :stylesheets vector."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def cue-chain-editor
  "Cue chain editor styles."
  (css/register ::cue-chain-editor
    (let [{:keys [bg-primary text-muted text-secondary border-subtle]} theme/semantic-colors]
      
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
        :-fx-border-width 1
        :-fx-border-radius 4}
       
       ".dialog-placeholder"
       {:-fx-background-color bg-primary
        :-fx-alignment "center"}
       
       ".dialog-placeholder-text"
       {:-fx-text-fill text-muted
        :-fx-font-style "italic"
        :-fx-font-size 11
        :-fx-text-alignment "center"}
       
       ".dialog-separator"
       {:-fx-border-color border-subtle
        :-fx-border-width ["1px" "0px" "0px" "0px"]}
       
       ".cue-chain-left-column"
       {:-fx-pref-width 280
        :-fx-max-width 280
        :-fx-spacing 0}

       ".zone-picker-label"
       {:-fx-text-fill text-secondary
        :-fx-font-size 10}
       
       ".group-properties-label"
       {:-fx-text-fill text-secondary
        :-fx-font-size 10}})))
