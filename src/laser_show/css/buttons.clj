(ns laser-show.css.buttons
  "Button styles: transport, E-STOP, BLACKOUT, action (primary, secondary, danger, warning), icon
   and small buttons."
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]
            [laser-show.css.theme :as theme]))

(def buttons
  "Button styles for the application."
  (css/register ::buttons
    (let [{:keys [bg-primary bg-interactive bg-hover bg-active
                  text-primary text-muted
                  accent-success accent-info accent-warning accent-danger]} theme/semantic-colors
          {:keys [accent-success-hover accent-danger-hover]} theme/computed-colors
          {:keys [border red]} theme/base-colors
          
          radius-standard 2
          radius-small 1
          transport (fn [bg hover]
                      {:-fx-background-color bg
                       :-fx-text-fill text-primary
                       :-fx-font-size 14
                       :-fx-min-width 40
                       :-fx-min-height 32
                       :-fx-background-radius radius-standard
                       :-fx-alignment "center"
                       :-fx-cursor "hand"
                       ":hover" {:-fx-background-color hover}})
          toggle (fn [bg hover]
                   {:-fx-background-color bg
                    :-fx-text-fill text-primary
                    :-fx-font-size 10
                    :-fx-padding ["2px" "4px"]
                    :-fx-cursor "hand"
                    :-fx-background-radius radius-small
                    :-fx-min-width 28
                    ":hover" {:-fx-background-color hover}})
          action (fn [bg hover side-padding]
                   {:-fx-background-color bg
                    :-fx-text-fill text-primary
                    :-fx-padding ["6px" side-padding]
                    :-fx-cursor "hand"
                    :-fx-background-radius radius-standard
                    ":hover" {:-fx-background-color hover}
                    ":disabled" {:-fx-background-color "#404040"
                                 :-fx-text-fill "#606060"
                                 :-fx-cursor "default"}})]
     
     {
       ".btn-sm"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-cursor "hand"
        :-fx-background-radius radius-standard
        :-fx-font-size 11
        :-fx-padding ["2px" "8px"]
        
        ":hover"
        {:-fx-background-color bg-hover}

        ":disabled"
        {:-fx-opacity 0.4}}

       ".transport-btn"
       (transport bg-interactive bg-hover)
       
       ".transport-btn-active"
       (transport accent-success accent-success-hover)

       ".estop-btn"
       {:-fx-background-color bg-interactive
        :-fx-text-fill red
        :-fx-font-size 13
        :-fx-font-weight "bold"
        :-fx-min-height 32
        :-fx-padding ["0px" "12px"]
        :-fx-alignment "center"
        :-fx-border-color red
        :-fx-border-width 2
        :-fx-border-radius radius-standard
        :-fx-background-radius radius-standard
        :-fx-cursor "hand"}

       ".estop-btn.estop-btn-on"
       {:-fx-background-color red
        :-fx-text-fill text-primary}

       ".estop-btn.estop-btn-held"
       {:-fx-border-color text-primary}

       ".blackout-btn"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 12
        :-fx-font-weight "bold"
        :-fx-min-height 32
        :-fx-padding ["0px" "12px"]
        :-fx-alignment "center"
        :-fx-background-radius radius-standard
        :-fx-cursor "hand"
        ":hover" {:-fx-background-color bg-hover}}

       ".blackout-btn.blackout-btn-on"
       {:-fx-background-color bg-primary
        :-fx-text-fill red}

       ".estop-hold-bar"
       {:-fx-pref-height 4
        :-fx-max-height 4
        " .track" {:-fx-background-color bg-primary :-fx-background-radius 0}
        " .bar" {:-fx-background-color text-primary :-fx-background-insets 0 :-fx-background-radius 0}}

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
       (toggle bg-interactive bg-hover)
       
       ".modulator-toggle-active"
       (toggle accent-success accent-success-hover)

       ".button-primary"
       (action accent-success accent-success-hover "16px")
       
       ".button-secondary"
       (action border bg-hover "16px")
       
       ".button-danger"
       (action "#663333" accent-danger-hover "12px")
       
       ".button-warning"
       (action (colors/darken accent-warning 0.5) (colors/darken accent-warning 0.3) "16px")
       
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
