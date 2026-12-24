(ns laser-show.css.components
  "Component styles: chips, list items, cards, panels and scrollbars."
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]
            [laser-show.css.theme :as theme]))

(def components
  "Component styles for the application."
  (css/register ::components
    (let [{:keys [bg-primary bg-surface bg-interactive bg-hover
                  text-primary text-secondary text-muted
                  accent-info
                  selection-bg border-default]} theme/semantic-colors
          {:keys [interactive]} theme/base-colors]
      
      {
       ".transform-advanced"
       {" > .title" {:-fx-background-color bg-interactive}
        " > .title > .text" {:-fx-fill text-secondary}
        " > .content" {:-fx-background-color bg-surface :-fx-border-color border-default}
        " .check-box" {:-fx-text-fill text-primary}}

       ".param-section"
       {" > .title" {:-fx-background-color bg-interactive}
        " > .title > .text" {:-fx-fill text-primary}
        " > .content" {:-fx-background-color bg-surface :-fx-border-color border-default :-fx-padding 2}
        " .check-box" {:-fx-text-fill text-primary}}

       ".param-heading"
       {:-fx-text-fill accent-info
        :-fx-font-weight "bold"
        :-fx-padding ["6px" 0 0 0]}

       ".look-btn"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 10
        :-fx-padding 4
        :-fx-cursor "hand"
        :-fx-background-radius 4

        ":hover"
        {:-fx-background-color bg-hover}}

       ".chip"
       {:-fx-text-fill "white"
        :-fx-padding ["2px" "6px"]
        :-fx-background-radius 8
        :-fx-font-size 10
        :-fx-cursor "hand"
        :-fx-opacity 0.6
        
        ":hover"
        {:-fx-opacity 1.0}}
       
       ".chip-selected"
       {:-fx-text-fill "white"
        :-fx-padding ["2px" "6px"]
        :-fx-background-radius 8
        :-fx-font-size 10
        :-fx-cursor "hand"
        :-fx-opacity 1.0}

       ".list-item"
       {:-fx-background-color interactive
        :-fx-background-radius 4
        :-fx-padding 8
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color bg-hover}}
       
       ".list-item-selected"
       {:-fx-background-color selection-bg
        :-fx-background-radius 4
        :-fx-padding 8
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color (colors/lighten selection-bg 0.10)}}
       
       ".card"
       {:-fx-background-color bg-primary
        :-fx-background-radius 4
        :-fx-border-color border-default
        :-fx-border-width 1
        :-fx-border-radius 4}
       
       ".scroll-pane-dark"
       {:-fx-background-color bg-surface
        :-fx-background bg-surface
        
        " > .viewport"
        {:-fx-background-color bg-surface}}


       ".scroll-bar"
       {:-fx-background-color "transparent"
        :-fx-background-radius 6}
       
       ".scroll-bar .track"
       {:-fx-background-color "transparent"
        :-fx-background-radius 6}
       
       ".scroll-bar .track-background"
       {:-fx-background-color "transparent"}
       
       ".scroll-bar .thumb"
       {:-fx-background-color (colors/lighten border-default 0.20)
        :-fx-background-radius 6
        :-fx-background-insets 2}
       
       ".scroll-bar:hover .thumb"
       {:-fx-background-color (colors/lighten border-default 0.35)
        :-fx-background-insets 0}
       
       ".scroll-bar .increment-button"
       {:-fx-pref-width 0
        :-fx-pref-height 0
        :-fx-padding 0}
       
       ".scroll-bar .decrement-button"
       {:-fx-pref-width 0
        :-fx-pref-height 0
        :-fx-padding 0}
       
       ".scroll-bar .increment-arrow"
       {:-fx-padding 0}
       
       ".scroll-bar .decrement-arrow"
       {:-fx-padding 0}
       
       ".scroll-bar:vertical"
       {:-fx-pref-width 6}
       
       ".scroll-bar:vertical:hover"
       {:-fx-pref-width 8}
       
       ".scroll-bar:horizontal"
       {:-fx-pref-height 6}
       
       ".scroll-bar:horizontal:hover"
       {:-fx-pref-height 8}

       ".inline-edit-placeholder"
       {:-fx-text-fill text-muted}

       ".dialog-header"
       {:-fx-padding ["8px" "12px"]
        :-fx-border-width [0 0 1 0]
        :-fx-border-color border-default}
       
       ".dialog-name-label"
       {:-fx-text-fill text-primary
        :-fx-font-size 16
        :-fx-font-weight "bold"
        :-fx-cursor "hand"
        :-fx-padding ["6px" "12px"]
        
        ":hover"
        {:-fx-background-color bg-hover
         :-fx-background-radius 4}}
       
       ".dialog-name-field"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 16
        :-fx-font-weight "bold"
        :-fx-padding ["6px" "12px"]
        :-fx-border-color accent-info
        :-fx-border-width 2
        :-fx-border-radius 4
        :-fx-background-radius 4
        :-fx-min-width 200}})))
