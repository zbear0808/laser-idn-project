(ns laser-show.css.components
  "Component styles for the laser show UI using cljfx/css.
   
   Provides CSS classes for:
   - Badges (colored labels)
   - Chips (clickable colored tags)
   - List items (selectable rows)
   - Cards and panels
   - Scrollbars (modern minimal styling)
   
   Usage:
   Include (::css/url components) in your scene's :stylesheets vector."
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]
            [laser-show.css.theme :as theme]))

(def components
  "Component styles for the application."
  (css/register ::components
    (let [{:keys [bg-primary bg-surface bg-elevated bg-interactive bg-hover
                  text-primary text-secondary text-muted
                  accent-success accent-info accent-warning accent-danger
                  selection-bg border-default]} theme/semantic-colors
          {:keys [interactive]} theme/base-colors]
      
      {
       ".transform-advanced"
       {" > .title" {:-fx-background-color bg-interactive}
        " > .title > .text" {:-fx-fill text-secondary}
        " > .content" {:-fx-background-color bg-surface :-fx-border-color border-default}
        " .check-box" {:-fx-text-fill text-primary}}

       ".badge"
       {:-fx-text-fill "white"
        :-fx-padding ["2px" "6px"]
        :-fx-background-radius 3
        :-fx-font-size 9}
       
       ".badge-default"
       {:-fx-background-color "#4A6FA5"}
       
       ".badge-success"
       {:-fx-background-color accent-success}
       
       ".badge-info"
       {:-fx-background-color accent-info}
       
       ".badge-warning"
       {:-fx-background-color accent-warning}
       
       ".badge-danger"
       {:-fx-background-color accent-danger}
       
       ".badge-purple"
       {:-fx-background-color "#9B59B6"}
       
       ".badge-orange"
       {:-fx-background-color "#E67E22"}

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
       
       ".list-item-disabled"
       {:-fx-background-color interactive
        :-fx-background-radius 4
        :-fx-padding 8
        :-fx-opacity 0.5}

       ".card"
       {:-fx-background-color bg-primary
        :-fx-background-radius 4
        :-fx-border-color border-default
        :-fx-border-width 1
        :-fx-border-radius 4}
       
       ".panel-content"
       {:-fx-background-color bg-elevated
        :-fx-background-radius 4}

       ".scroll-pane-dark"
       {:-fx-background-color bg-surface
        :-fx-background bg-surface
        
        " > .viewport"
        {:-fx-background-color bg-surface}}

       ".status-dot"
       {:-fx-background-radius 100}
       
       ".status-dot-online"
       {:-fx-background-color accent-success}
       
       ".status-dot-offline"
       {:-fx-background-color accent-danger}
       
       ".status-dot-connecting"
       {:-fx-background-color accent-info}
       
       ".status-dot-warning"
       {:-fx-background-color accent-warning}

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
       {:-fx-shape ""
        :-fx-padding 0}
       
       ".scroll-bar .decrement-arrow"
       {:-fx-shape ""
        :-fx-padding 0}
       
       ".scroll-bar:vertical"
       {:-fx-pref-width 6}
       
       ".scroll-bar:vertical:hover"
       {:-fx-pref-width 8}
       
       ".scroll-bar:horizontal"
       {:-fx-pref-height 6}
       
       ".scroll-bar:horizontal:hover"
       {:-fx-pref-height 8}

       ".inline-edit-container"
       {:-fx-min-height 28
        :-fx-alignment "center-left"}
       
       ".inline-edit-label"
       {:-fx-text-fill text-primary
        :-fx-font-size 14
        :-fx-font-weight "bold"
        :-fx-cursor "hand"
        :-fx-padding ["4px" "8px"]
        
        ":hover"
        {:-fx-background-color bg-hover
         :-fx-background-radius 4}}
       
       ".inline-edit-placeholder"
       {:-fx-text-fill text-muted}
       
       ".inline-edit-field"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 14
        :-fx-font-weight "bold"
        :-fx-padding ["4px" "8px"]
        :-fx-border-color accent-info
        :-fx-border-width 1
        :-fx-border-radius 4
        :-fx-background-radius 4}

       ".dialog-header"
       {:-fx-padding ["8px" "12px"]
        :-fx-border-width [0 0 1 0]
        :-fx-border-color border-default}
       
       ".dialog-name-edit"
       {:-fx-min-height 36}
       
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
