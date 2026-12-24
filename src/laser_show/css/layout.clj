(ns laser-show.css.layout
  "Layout styles: the toolbar (its OUTPUT OFF and LOW FPS chips), status indicators,
   panels, a rig card's load meter and badges."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def layout
  "Layout and container styles for the application."
  (css/register ::layout
    (let [{:keys [bg-primary bg-elevated bg-subtle
                  text-primary text-secondary text-muted border-subtle border-default
                  accent-info accent-success accent-danger accent-warning]} theme/semantic-colors]
      
      {".toolbar"
       {:-fx-background-color bg-primary
        :-fx-padding ["8px" "16px"]
        :-fx-spacing 24
        :-fx-border-color border-subtle
        :-fx-border-width ["1px" "0px" "1px" "0px"]}
       
       ".panel-primary"
       {:-fx-background-color bg-primary
        :-fx-border-color border-subtle
        :-fx-border-width 1
        :-fx-border-radius 4
        :-fx-background-radius 4}
       
       ".panel-elevated"
       {:-fx-background-color bg-elevated
        :-fx-border-color border-subtle
        :-fx-border-width 1
        :-fx-border-radius 4
        :-fx-background-radius 4}
       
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
       
       ".output-held-chip"
       {:-fx-background-color accent-warning
        :-fx-background-radius 8
        :-fx-padding ["2px" "8px"]
        :-fx-text-fill bg-primary
        :-fx-font-size 11
        :-fx-font-weight "bold"}
       
       ".low-fps-chip"
       {:-fx-background-color accent-warning
        :-fx-background-radius 8
        :-fx-padding ["2px" "8px"]
        :-fx-text-fill bg-primary
        :-fx-font-size 11
        :-fx-font-weight "bold"
        :-fx-cursor "hand"}
       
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
       
       ".container-primary"
       {:-fx-background-color bg-primary}})))
