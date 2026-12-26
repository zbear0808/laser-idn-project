(ns laser-show.css.layout
  "Layout styles: the toolbar, side panels' edges and buttons, status indicators, a rig
   card's load meter and badges."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def layout
  "Layout and container styles for the application."
  (css/register ::layout
    (let [{:keys [bg-primary bg-subtle
                  text-primary text-secondary text-muted border-subtle border-default
                  accent-info accent-success accent-danger accent-warning]} theme/semantic-colors]
      
      {".toolbar"
       {:-fx-background-color bg-primary
        :-fx-padding ["8px" "16px"]
        :-fx-spacing 12
        :-fx-border-color border-subtle
        :-fx-border-width ["1px" "0px" "1px" "0px"]}

       ".status-indicator"
       {:-fx-background-radius 5}
       
       ".status-indicator-connected"
       {:-fx-background-color accent-success}
       
       ".status-indicator-disconnected"
       {:-fx-background-color accent-danger}
       
       ".status-indicator-connecting"
       {:-fx-background-color accent-warning}

       ".status-indicator-off"
       {:-fx-background-color text-muted}

       ".rig-card-low"
       {:-fx-border-color accent-warning
        :-fx-border-width 2}
       
       ".load-meter-track"
       {:-fx-background-color bg-subtle
        :-fx-background-radius 3}
       
       ".load-meter"
       {:-fx-background-color accent-success
        :-fx-background-radius 3}
       
       ".load-meter.load-meter-near"
       {:-fx-background-color accent-warning}
       
       ".load-meter.load-meter-over"
       {:-fx-background-color accent-danger}

       ".rig-empty-line"
       {:-fx-text-fill text-secondary
        :-fx-font-size 13}

       ".rig-badge"
       {:-fx-font-size 10
        :-fx-padding "0 4 0 4"
        :-fx-border-color text-muted
        :-fx-border-width 1
        :-fx-border-radius 3
        :-fx-background-radius 3
        :-fx-text-fill text-muted}

       ".rig-badge.rig-badge-warn"
       {:-fx-border-color accent-warning
        :-fx-text-fill accent-warning}

       ".rig-badge.rig-badge-error"
       {:-fx-border-color accent-danger
        :-fx-text-fill accent-danger}

       ".rig-badge.rig-badge-audience"
       {:-fx-border-color accent-warning
        :-fx-text-fill text-primary
        :-fx-background-color (str "linear-gradient(from 0px 0px to 6px 6px, repeat, "
                                   accent-warning "66 0%, " accent-warning "66 40%, transparent 40%, transparent 100%)")}
       
       ".toolbar-link"
       {:-fx-text-fill accent-info
        :-fx-font-size 11
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-underline true}}
       
       ".beat-indicator"
       {:-fx-padding ["0" "4px"]}
       
       ".beat-square"
       {:-fx-background-color bg-subtle
        :-fx-background-radius "2px"
        :-fx-border-color border-default
        :-fx-border-radius "2px"
        :-fx-border-width "1px"}
       
       ".beat-square.beat-active"
       {:-fx-background-color text-muted}
       
       ".beat-square.beat-active.beat-downbeat"
       {:-fx-background-color accent-info}
       
       ".panel-edge"
       {:-fx-background-color border-default}
       ".panel-edge-upright"
       {:-fx-background-insets [0 3.5 0 3.5]
        ":hover" {:-fx-background-color accent-info :-fx-background-insets [0 3 0 3]}
        ":pressed" {:-fx-background-color accent-info :-fx-background-insets [0 3 0 3]}}
       ".panel-edge-across"
       {:-fx-background-insets [3.5 0 3.5 0]
        ":hover" {:-fx-background-color accent-info :-fx-background-insets [3 0 3 0]}
        ":pressed" {:-fx-background-color accent-info :-fx-background-insets [3 0 3 0]}}

       ".panel-button"
       {:-fx-padding ["4px" "5px"]}
       ".panel-icon"
       {:-fx-border-color text-secondary
        :-fx-border-width 1
        :-fx-border-radius 2}
       ".panel-icon-part"
       {:-fx-border-color text-secondary
        :-fx-background-color "transparent"}
       ".panel-icon-left" {:-fx-border-width [0 1 0 0]}
       ".panel-icon-right" {:-fx-border-width [0 0 0 1]}
       ".panel-icon-bottom" {:-fx-border-width [1 0 0 0]}
       ".panel-icon-part.panel-icon-shown" {:-fx-background-color text-secondary}

       ".container-primary"
       {:-fx-background-color bg-primary}})))
