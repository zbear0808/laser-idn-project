(ns laser-show.css.components
  "What a panel holds: rows, cards, chips, scroll panes and bars, and a dialog's header."
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]
            [laser-show.css.theme :as theme]))

(def components
  "Component styles for the application."
  (css/register ::components
    (let [{:keys [bg-primary bg-surface bg-panel bg-raised bg-interactive bg-hover
                  text-primary text-secondary text-muted
                  accent-info accent-success accent-warning
                  selection-bg border-default border-raised focus-ring]} theme/semantic-colors
          {:keys [on-bg on-bg-hover]} theme/computed-colors
          titled-pane (fn [title-color content]
                        {" > .title" {:-fx-background-color bg-interactive}
                         " > .title > .text" {:-fx-fill title-color}
                         " > .content" (merge {:-fx-background-color bg-surface :-fx-border-color border-default} content)
                         " .check-box" {:-fx-text-fill text-primary}})]
      
      {
       ".transform-advanced"
       (titled-pane text-secondary {})

       ".param-section"
       (titled-pane text-primary {:-fx-padding 2})

       ".row"
       {:-fx-background-color bg-raised
        :-fx-background-insets 0
        :-fx-background-radius 2
        :-fx-border-color "transparent"
        :-fx-border-width [0 0 0 3]
        :-fx-text-fill text-primary
        :-fx-alignment "center-left"
        :-fx-padding ["6px" "8px"]
        :-fx-cursor "hand"}
       ".row:hover"
       {:-fx-background-color bg-interactive}
       ".row.selected"
       {:-fx-background-color on-bg
        :-fx-border-color ["transparent" "transparent" "transparent" selection-bg]}
       ".row.selected:hover"
       {:-fx-background-color on-bg-hover}
       ".row.selected:focus-visible"
       {:-fx-border-color ["transparent" "transparent" "transparent" focus-ring]}
       ".row.plain"
       {:-fx-background-color "transparent"}
       ".row.plain:hover"
       {:-fx-background-color bg-interactive}
       ".row.plain.selected"
       {:-fx-background-color on-bg}

       ".card"
       {:-fx-background-color bg-panel
        :-fx-background-radius 4
        :-fx-border-color border-raised
        :-fx-border-width 1
        :-fx-border-radius 4}

       ".chip"
       {:-fx-background-color bg-interactive
        :-fx-background-radius 9
        :-fx-border-radius 9
        :-fx-padding ["1px" "8px"]
        :-fx-text-fill text-secondary
        :-fx-font-size 11}
       ".chip.mono"
       {:-fx-font-family theme/mono-family}
       ".chip.running"
       {:-fx-background-color accent-success
        :-fx-text-fill text-primary}
       ".chip.freewheel"
       {:-fx-background-color accent-warning
        :-fx-text-fill bg-primary}
       ".chip.warning"
       {:-fx-background-color accent-warning
        :-fx-text-fill bg-primary
        :-fx-font-weight "bold"}
       ".chip.outline"
       {:-fx-background-color "transparent"
        :-fx-border-color border-default
        :-fx-border-width 1}
       ".chip.outline.matched"
       {:-fx-text-fill text-primary
        :-fx-border-color accent-success}
       ".chip.outline.suggested"
       {:-fx-text-fill text-primary
        :-fx-border-color accent-info}
       ".chip.outline.ambiguous"
       {:-fx-text-fill accent-warning
        :-fx-border-color accent-warning}
       ".chip.outline.duplicate"
       {:-fx-border-style "segments(3, 3)"}
       ".chip.outline.used"
       {:-fx-border-style "segments(3, 3)"}

       ".scroll-pane-panel"
       {:-fx-background-color bg-panel
        :-fx-background bg-panel}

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
