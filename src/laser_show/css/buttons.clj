(ns laser-show.css.buttons
  "Button styles for the laser show UI using cljfx/css.
   
   Provides CSS classes for:
   - Transport buttons (play, stop, etc.)
   - Action buttons (primary, secondary, danger, warning)
   - Icon buttons
   - Small utility buttons
   
   Usage:
   Include (::css/url buttons) in your scene's :stylesheets vector."
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]
            [laser-show.css.theme :as theme]))

(def buttons
  "Button styles for the application."
  (css/register ::buttons
    (let [{:keys [bg-primary bg-interactive bg-hover bg-active
                  text-primary text-muted border-default
                  accent-success accent-info accent-warning accent-danger]} theme/semantic-colors
          {:keys [accent-success-hover accent-danger-hover]} theme/computed-colors
          {:keys [border]} theme/base-colors
          
          radius-standard 2
          radius-small 1]
     
     {
      ".btn"
      {:-fx-cursor "hand"
       :-fx-background-color bg-interactive
       :-fx-text-fill text-primary
       :-fx-background-radius radius-standard
       
       ":hover"
       {:-fx-background-color bg-hover}
       
       ":disabled"
       {:-fx-opacity 0.5
        :-fx-cursor "default"}}
      
       ".btn-sm"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        :-fx-font-size 11
        :-fx-padding ["2px" "8px"]
        
        ":hover"
        {:-fx-background-color bg-hover}}

       ".transport-btn"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 14
        :-fx-min-width 40
        :-fx-min-height 32
        :-fx-background-radius radius-standard
        :-fx-alignment "center"
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color bg-hover}}
       
       ".transport-btn-active"
       {:-fx-background-color accent-success
        :-fx-text-fill text-primary
        :-fx-font-size 14
        :-fx-min-width 40
        :-fx-min-height 32
        :-fx-background-radius radius-standard
        :-fx-alignment "center"
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color accent-success-hover}}

       ".tab-btn"
       {:-fx-background-color bg-primary
        :-fx-text-fill text-muted
        :-fx-background-radius 0
        :-fx-padding ["8px" "16px"]
        :-fx-cursor "hand"
        :-fx-border-color ["transparent" border border "transparent"]
        :-fx-border-width [2 1 1 0]
        
        ":hover"
        {:-fx-background-color bg-hover
         :-fx-text-fill text-primary}}
       
       ".tab-btn-active"
       {:-fx-background-color bg-primary
        :-fx-text-fill text-primary
        :-fx-background-radius 0
        :-fx-padding ["8px" "16px"]
        :-fx-cursor "default"
        :-fx-border-color [accent-info border "transparent" "transparent"]
        :-fx-border-width [2 1 0 0]}

       ".bank-item-btn"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 10
        :-fx-padding ["4px" "8px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        
        ":hover"
        {:-fx-background-color bg-hover}
        
        ":pressed"
        {:-fx-background-color bg-active}}

       ".retrigger-button"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 10
        :-fx-padding ["2px" "8px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        
        ":hover"
        {:-fx-background-color accent-success
         :-fx-text-fill text-primary}
        
        ":pressed"
        {:-fx-background-color accent-success-hover}}

       ".modulator-toggle"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 10
        :-fx-padding ["2px" "4px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        :-fx-min-width 28
        
        ":hover"
        {:-fx-background-color bg-hover}}
       
       ".modulator-toggle-active"
       {:-fx-background-color accent-success
        :-fx-text-fill text-primary
        :-fx-font-size 10
        :-fx-padding ["2px" "4px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        :-fx-min-width 28
        
        ":hover"
        {:-fx-background-color accent-success-hover}}

       ".button-primary"
       {:-fx-background-color accent-success
        :-fx-text-fill text-primary
        :-fx-padding ["6px" "16px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        
        ":hover"
        {:-fx-background-color accent-success-hover}
        
        ":disabled"
        {:-fx-background-color "#404040"
         :-fx-text-fill "#606060"
         :-fx-cursor "default"}}
       
       ".button-primary-sm"
       {:-fx-background-color accent-success
        :-fx-text-fill text-primary
        :-fx-padding ["4px" "12px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        :-fx-font-size 11
        
        ":hover"
        {:-fx-background-color accent-success-hover}
        
        ":disabled"
        {:-fx-background-color "#404040"
         :-fx-text-fill "#606060"
         :-fx-cursor "default"}}
       
       ".button-secondary"
       {:-fx-background-color border
        :-fx-text-fill text-primary
        :-fx-padding ["6px" "16px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        
        ":hover"
        {:-fx-background-color bg-hover}
        
        ":disabled"
        {:-fx-background-color "#404040"
         :-fx-text-fill "#606060"
         :-fx-cursor "default"}}
       
       ".button-danger"
       {:-fx-background-color "#663333"
        :-fx-text-fill text-primary
        :-fx-padding ["6px" "12px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        
        ":hover"
        {:-fx-background-color accent-danger-hover}
        
        ":disabled"
        {:-fx-background-color "#404040"
         :-fx-text-fill "#606060"
         :-fx-cursor "default"}}
       
       ".button-warning"
       {:-fx-background-color (colors/darken accent-warning 0.5)
        :-fx-text-fill text-primary
        :-fx-padding ["6px" "16px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        
        ":hover"
        {:-fx-background-color (colors/darken accent-warning 0.3)}
        
        ":disabled"
        {:-fx-background-color "#404040"
         :-fx-text-fill "#606060"
         :-fx-cursor "default"}}
       
       ".button-info"
       {:-fx-background-color accent-info
        :-fx-text-fill text-primary
        :-fx-padding ["6px" "16px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        
        ":hover"
        {:-fx-background-color "#1976D2"}
        
        ":disabled"
        {:-fx-background-color "#404040"
         :-fx-text-fill "#606060"
         :-fx-cursor "default"}}

       ".button-icon"
       {:-fx-background-color "transparent"
        :-fx-text-fill text-muted
        :-fx-font-size 14
        :-fx-padding ["2px" "6px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        
        ":hover"
        {:-fx-text-fill text-primary
         :-fx-background-color bg-hover}}
       
       ".button-add"
       {:-fx-background-color border
        :-fx-text-fill text-primary
        :-fx-font-size 12
        :-fx-padding ["2px" "8px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        
        ":hover"
        {:-fx-background-color bg-hover}}
       
       ".button-close"
       {:-fx-background-color "transparent"
        :-fx-text-fill text-muted
        :-fx-font-size 14
        :-fx-padding ["2px" "6px"]
        :-fx-cursor "hand"
        :-fx-background-radius radius-small
        
        ":hover"
        {:-fx-text-fill accent-danger
         :-fx-background-color bg-interactive}}})))
