(ns laser-show.css.zones
  "Zones' styles: the Target chip and its menu, the grid cells' badges, the column
   numbers and their one-at-a-time mark, the Reroute chip and table, the steps
   window's notes, the STEP pad and the step grid. cljfx.css writes a map of more
   than eight rules in hash order, so a state rule has one class more than the
   rule it overrides."
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]
            [laser-show.css.theme :as theme]))

(def zones
  "Zone, target, Reroute and steps styles."
  (css/register ::zones
    (let [{:keys [bg-interactive text-primary text-secondary text-muted accent-success]} theme/semantic-colors
          {:keys [blue orange red border]} theme/base-colors]
      {".target-chip"
       {:-fx-background-radius 9
        :-fx-border-radius 9
        :-fx-padding [1 7 1 7]
        :-fx-font-size 11
        :-fx-background-color (str blue "40")
        :-fx-text-fill blue
        :-fx-cursor "hand"
        :-fx-mark-color "transparent"}
       ".target-chip .label"
       {:-fx-text-fill "inherit"}
       ".target-chip .arrow-button"
       {:-fx-padding 0}
       ".target-chip .arrow"
       {:-fx-padding 0}
       ".target-chip.target-chip-compact"
       {:-fx-font-size 10}
       ".target-chip.target-chip-inherited"
       {:-fx-background-color "transparent"
        :-fx-border-color border
        :-fx-text-fill text-muted
        :-fx-font-style "italic"}
       ".target-chip.target-chip-missing"
       {:-fx-border-color orange
        :-fx-text-fill orange}
       ".target-from"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}
       ".target-field-label"
       {:-fx-text-fill text-secondary}

       ".target-menu-header"
       {:-fx-opacity 1.0}
       ".target-menu-header .label"
       {:-fx-text-fill text-muted
        :-fx-font-size 10
        :-fx-font-weight "bold"}
       ".target-menu-audience .label"
       {:-fx-text-fill orange}

       ".grid-cell-target-badge"
       {:-fx-background-color (colors/with-alpha "#000000" 0.45)
        :-fx-background-radius 6
        :-fx-padding [0 4 0 4]}
       ".grid-cell-target-badge .grid-cell-target-badge-text"
       {:-fx-font-size 10
        :-fx-font-weight "bold"
        :-fx-text-fill text-primary}
       ".grid-cell-target-badge.grid-cell-target-badge-inherited"
       {:-fx-opacity 0.55}
       ".grid-cell-target-badge-inherited .grid-cell-target-badge-text"
       {:-fx-font-weight "normal"}

       ".grid-column-header"
       {:-fx-background-color "transparent"
        :-fx-background-insets 0
        :-fx-background-radius 4
        :-fx-border-color "transparent"
        :-fx-border-width [0 0 2 0]
        :-fx-padding 0
        :-fx-text-fill text-secondary
        :-fx-cursor "hand"}
       ".grid-column-header:hover"
       {:-fx-background-color bg-interactive}
       ".grid-column-header .grid-column-header-text"
       {:-fx-text-fill text-secondary}
       ".grid-column-header.grid-column-header-set .grid-column-header-text"
       {:-fx-text-fill blue}
       ".grid-column-header.grid-column-header-one"
       {:-fx-border-color ["transparent" "transparent" accent-success "transparent"]}
       ".grid-column-header .arrow-button"
       {:-fx-padding 0
        :-fx-background-color "transparent"}
       ".grid-column-header .arrow"
       {:-fx-padding 0
        :-fx-background-color "transparent"}

       ".target-chip.reroute-chip.reroute-chip-none"
       {:-fx-background-color "transparent"
        :-fx-border-color border
        :-fx-text-fill text-muted}
       ".reroute-place"
       {:-fx-background-color (str blue "30")
        :-fx-background-radius 9
        :-fx-padding [1 2 1 8]}
       ".reroute-arrow"
       {:-fx-text-fill text-secondary}
       ".zone-hint"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}
       ".zone-now"
       {:-fx-text-fill text-primary
        :-fx-font-weight "bold"}
       ".zone-fold"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-graphic-text-gap 6}
       ".zone-fold .zone-fold-icon"
       {:-fx-text-fill blue}
       ".zone-warning"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11}
       ".zone-warning.zone-warning-warn"
       {:-fx-text-fill orange}
       ".zone-warning.zone-warning-error"
       {:-fx-text-fill red}
       ".grid-cell-target-badge .grid-cell-steps-glyph"
       {:-fx-text-fill blue}

       ".step-row-title"
       {:-fx-text-fill text-secondary
        :-fx-font-size 12
        :-fx-font-weight "bold"}
       ".step-pad"
       {:-fx-background-color bg-interactive
        :-fx-background-radius 8
        :-fx-border-radius 8
        :-fx-border-color border
        :-fx-border-width 1
        :-fx-text-fill text-primary
        :-fx-padding [6 8 6 8]
        :-fx-cursor "hand"}
       ".step-pad .step-pad-name"
       {:-fx-text-fill text-primary
        :-fx-font-weight "bold"
        :-fx-font-size 13}
       ".step-pad .step-pad-keys"
       {:-fx-text-fill text-muted
        :-fx-font-size 10}
       ".step-pad .step-pad-count"
       {:-fx-text-fill text-primary
        :-fx-font-size 13}
       ".step-pad .step-pad-pulse"
       {:-fx-background-color orange
        :-fx-background-radius 3}
       ".step-pad.step-pad-learning"
       {:-fx-border-color red
        :-fx-border-width 2}

       ".step-grid-body"
       {:-fx-background-color (colors/with-alpha "#000000" 0.25)}
       ".step-grid-body:focused"
       {:-fx-background-color (colors/with-alpha blue 0.08)}
       ".step-cell"
       {:-fx-background-color bg-interactive
        :-fx-background-insets 2
        :-fx-background-radius 3}
       ".step-cell.step-cell-on"
       {:-fx-background-color blue}
       ".step-cell.step-cell-cursor"
       {:-fx-border-color text-primary
        :-fx-border-width 2
        :-fx-border-radius 4}
       ".step-grid-beat-line"
       {:-fx-background-color (colors/with-alpha text-muted 0.55)}
       ".step-grid-bar-line"
       {:-fx-background-color text-secondary}
       ".step-row-label"
       {:-fx-text-fill text-secondary
        :-fx-font-size 12
        :-fx-padding [0 6 0 0]
        :-fx-text-overrun "ellipsis"}
       ".step-number"
       {:-fx-text-fill text-muted
        :-fx-font-size 10}
       ".step-number.step-number-bar"
       {:-fx-text-fill text-secondary
        :-fx-font-weight "bold"}
       ".step-playhead"
       {:-fx-background-color "transparent"}
       ".button.step-grid-button"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-padding [3 9 3 9]
        :-fx-font-size 11
        :-fx-background-radius 4
        :-fx-cursor "hand"}
       ".button.step-grid-button:hover"
       {:-fx-background-color (colors/with-alpha blue 0.35)}
       ".button.step-grid-button.step-grid-button-selected"
       {:-fx-background-color (colors/with-alpha blue 0.6)}
       ".button.step-grid-button:disabled"
       {:-fx-opacity 0.45}})))
