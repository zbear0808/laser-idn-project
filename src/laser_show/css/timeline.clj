(ns laser-show.css.timeline
  "Styles for the timeline editor's node chrome: toolbar, header column,
   detail panel (inspector + device chain) and browser. The canvas itself draws with laser-show.css.canvas.
   See plans/2026-11-08-timeline-rework/05-visual-design.md@779b0cf8 §3.5-§3.10."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def ^:private toolbar-control-height 26)

(def ^:private toolbar-gap 6)

(def ^:private toolbar-title-max-width 240)

(def ^:private zoom-slider-width 120)

(def ^:private zoom-slider-min-width 16)

(def timeline
  (css/register ::timeline
    (let [{:keys [bg-base interactive text-muted blue orange red]} theme/base-colors
          {:keys [text-primary text-secondary]} theme/semantic-colors
          control-height {:-fx-min-height toolbar-control-height
                          :-fx-pref-height toolbar-control-height
                          :-fx-max-height toolbar-control-height}]
      {".tl-root"
       {:-fx-background-color bg-base}

       ".tl-toolbar"
       {:-fx-background-color "#161616"
        :-fx-pref-height 40
        :-fx-min-height 40
        :-fx-padding [0 8 0 8]
        :-fx-spacing toolbar-gap
        :-fx-alignment "center-left"
        :-fx-border-color ["transparent" "transparent" "#262626" "transparent"]}
       ".tl-toolbar-group"
       {:-fx-spacing toolbar-gap
        :-fx-alignment "center-left"}
       ".tl-toolbar-title"
       {:-fx-max-width toolbar-title-max-width}
       ".tl-toolbar-tucking .button" control-height
       ".tl-toolbar-tucking .toggle-button" control-height
       ".tl-toolbar-tucking .menu-button" control-height
       ".tl-toolbar-tucking .combo-box" control-height
       ".tl-toolbar-tucking .menu-button.tl-icon-button > .label"
       {:-fx-padding 0}
       ".tl-toolbar-tucking .menu-button.tl-icon-button > .arrow-button"
       {:-fx-padding [0 0 0 4]}
       ".tl-toolbar-tucking .menu-button.tl-overflow-button > .arrow-button"
       {:-fx-padding 0}
       ".tl-toolbar-tucking .menu-button.tl-overflow-button > .arrow-button > .arrow"
       {:-fx-padding 0}
       ".tl-overflow-button"
       {:-fx-font-size 14}
       ".tl-toolbar-sep"
       {:-fx-background-color "#2E2E2E"
        :-fx-min-width 1 :-fx-pref-width 1 :-fx-max-width 1
        :-fx-pref-height 22 :-fx-max-height 22}
       ".tl-readout"
       {:-fx-font-family "monospace"
        :-fx-font-size 13
        :-fx-text-fill text-primary
        :-fx-min-width 70
        :-fx-alignment "center"}
       ".tl-mtc-chip"
       {:-fx-font-family "monospace"
        :-fx-font-size 11
        :-fx-padding [2 6 2 6]
        :-fx-background-radius 3
        :-fx-text-fill "#101010"
        :-fx-background-color "#5A5A5A"}
       ".tl-mtc-chip.tl-mtc-running"
       {:-fx-background-color (:accent-success theme/semantic-colors)}
       ".tl-mtc-chip.tl-mtc-freewheel"
       {:-fx-background-color (:accent-warning theme/semantic-colors)}
       ".tl-mtc-chip.tl-mtc-stopped"
       {:-fx-text-fill text-secondary
        :-fx-background-color "#2A2A2A"}
       ".tl-warning"
       {:-fx-text-fill (:accent-warning theme/semantic-colors)
        :-fx-font-size 11}
       ".tl-readout-tc"
       {:-fx-text-fill text-secondary
        :-fx-min-width 100}
       ".tl-readout-approx"
       {:-fx-opacity 0.6}
       ".tl-tempo"
       {:-fx-min-width 76
        :-fx-font-size 12}
       ".tl-segment"
       {:-fx-padding [3 8 3 8]
        :-fx-font-size 11}
       ".tl-icon-button"
       {:-fx-background-color "transparent"
        :-fx-background-radius 4
        :-fx-padding [4 7 4 7]
        :-fx-text-fill text-secondary
        :-fx-cursor "hand"
        ":hover" {:-fx-background-color "#262626"}
        ":disabled" {:-fx-opacity 0.35}}
       ".tl-toggle"
       {:-fx-background-color "transparent"
        :-fx-background-radius 4
        :-fx-padding [4 7 4 7]
        :-fx-text-fill text-muted
        :-fx-cursor "hand"
        ":hover" {:-fx-background-color "#262626"}
        ":selected" {:-fx-background-color (str blue "33")
                     :-fx-text-fill blue}}
       ".tl-toggle .label"
       {:-fx-text-fill "inherit"}
       ".tl-snap-combo"
       {:-fx-pref-width 78
        :-fx-font-size 11}
       ".tl-zoom-slider"
       {:-fx-pref-width zoom-slider-width
        :-fx-min-width zoom-slider-min-width}

       ".tl-header-column"
       {:-fx-background-color "#141414"
        :-fx-min-width 220 :-fx-pref-width 220 :-fx-max-width 220
        :-fx-border-color ["transparent" "#262626" "transparent" "transparent"]}
       ".tl-header-corner"
       {:-fx-min-height 36 :-fx-pref-height 36 :-fx-max-height 36
        :-fx-padding [0 4 0 10]
        :-fx-alignment "center-left"
        :-fx-background-color "#161616"}
       ".tl-section-label"
       {:-fx-text-fill text-muted
        :-fx-font-size 11
        :-fx-font-weight "bold"}
       ".tl-header-row"
       {:-fx-background-color "#181818"
        :-fx-alignment "center-left"
        :-fx-spacing 4
        :-fx-padding [0 4 0 0]
        :-fx-cursor "hand"
        ":hover" {:-fx-background-color "#222222"}}
       ".tl-header-row-folder"
       {:-fx-background-color "#222222"}
       ".tl-header-row-take"
       {:-fx-background-color bg-base
        :-fx-cursor "default"}
       ".tl-header-row-envelope"
       {:-fx-background-color bg-base
        :-fx-cursor "default"
        :-fx-border-color ["transparent" "transparent" "transparent" orange]
        :-fx-border-width [0 0 0 2]}
       ".tl-lane-kind"
       {:-fx-font-size 11
        :-fx-font-weight "bold"}
       ".tl-lane-kind-clip"
       {:-fx-text-fill orange}
       ".tl-lane-kind-track"
       {:-fx-text-fill text-secondary}
       ".tl-header-row-selected"
       {:-fx-background-color (str blue "2E")
        :-fx-border-color ["transparent" "transparent" "transparent" blue]
        :-fx-border-width [0 0 0 2]}
       ".label:drop-target > .tl-header-row"
       {:-fx-background-color (str blue "2E")
        :-fx-border-color blue
        :-fx-border-width 1}
       ".tl-header-name"
       {:-fx-text-fill "#E0E0E0"
        :-fx-font-size 12}
       ".tl-header-name-folder"
       {:-fx-font-size 11
        :-fx-font-weight "bold"}
       ".tl-header-name-muted"
       {:-fx-text-fill text-muted}
       ".tl-header-name-input"
       {:-fx-font-size 12
        :-fx-pref-height 22
        :-fx-padding [1 4 1 4]}
       ".tl-chevron"
       {:-fx-background-color "transparent"
        :-fx-padding [0 2 0 2]
        :-fx-text-fill text-secondary
        :-fx-cursor "hand"}
       ".tl-mute"
       {:-fx-min-width 18 :-fx-pref-width 18 :-fx-max-width 18
        :-fx-min-height 18 :-fx-pref-height 18 :-fx-max-height 18
        :-fx-padding 0
        :-fx-font-size 10
        :-fx-font-weight "bold"
        :-fx-background-color "transparent"
        :-fx-border-color interactive
        :-fx-border-radius 3
        :-fx-background-radius 3
        :-fx-text-fill text-muted
        :-fx-cursor "hand"
        ":selected" {:-fx-background-color orange
                     :-fx-border-color orange
                     :-fx-text-fill "#121212"}}

       ".tl-re-enable-lit"
       {:-fx-background-color orange
        :-fx-border-color orange
        :-fx-text-fill bg-base}
       ".tl-re-enable-lit .label"
       {:-fx-text-fill bg-base}

       ".tl-arm"
       {":selected" {:-fx-background-color red
                     :-fx-border-color red
                     :-fx-text-fill bg-base}}
       ".tl-record"
       {:-fx-text-fill text-muted
        :-fx-font-size 14}
       ".tl-record.tl-record-on"
       {:-fx-text-fill red}
       ".tl-automation-arm:selected"
       {:-fx-background-color (str red "33")
        :-fx-text-fill red}
       ".tl-record.tl-record-on:count-in"
       {:-fx-text-fill orange}
       ".tl-record.tl-record-on:count-in:blink"
       {:-fx-text-fill text-muted}

       ".tl-detail"
       {:-fx-background-color "#161616"
        :-fx-border-color ["#262626" "transparent" "transparent" "transparent"]}
       ".tl-detail-resize"
       {:-fx-min-height 5 :-fx-pref-height 5 :-fx-max-height 5
        :-fx-background-color "#1C1C1C"}
       ".tl-inspector"
       {:-fx-background-color "#161616"
        :-fx-min-width 300 :-fx-pref-width 300 :-fx-max-width 300
        :-fx-padding 10
        :-fx-spacing 8}
       ".tl-device-chain"
       {:-fx-background-color "#121212"
        :-fx-padding [8 8 8 10]
        :-fx-spacing 6
        :-fx-border-color ["transparent" "transparent" "transparent" "#262626"]}
       ".tl-device"
       {:-fx-background-color "#1C1C1C"
        :-fx-border-color "#2E2E2E"
        :-fx-min-width 320 :-fx-pref-width 320 :-fx-max-width 320
        :-fx-padding 6
        :-fx-spacing 6}
       ".tl-device-off"
       {:-fx-opacity 0.55}
       ".tl-device:drop-before"
       {:-fx-border-color ["#2E2E2E" "#2E2E2E" "#2E2E2E" blue]
        :-fx-border-width [1 1 1 3]}
       ".tl-device:drop-after"
       {:-fx-border-color ["#2E2E2E" blue "#2E2E2E" "#2E2E2E"]
        :-fx-border-width [1 3 1 1]}
       ".tl-hint:drop-target"
       {:-fx-text-fill blue}
       ".tl-device-header"
       {:-fx-padding [0 0 4 0]
        :-fx-border-color ["transparent" "transparent" "#2E2E2E" "transparent"]}
       ".tl-device-name"
       {:-fx-text-fill text-primary
        :-fx-font-size 12
        :-fx-font-weight "bold"}

       ".tl-browser"
       {:-fx-background-color "#161616"
        :-fx-min-width 280 :-fx-pref-width 280 :-fx-max-width 280
        :-fx-border-color ["transparent" "transparent" "transparent" "#262626"]}
       ".tl-browser-bank-idle"
       {:-fx-opacity 0.55}
       ".tl-inspector-title"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-font-weight "bold"}
       ".tl-inspector-name"
       {:-fx-text-fill text-primary
        :-fx-font-size 13
        :-fx-font-weight "bold"}
       ".tl-field-label"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}
       ".tl-field-value"
       {:-fx-text-fill "#E0E0E0"
        :-fx-font-size 11}
       ".tl-swatch"
       {:-fx-min-width 18 :-fx-pref-width 18 :-fx-max-width 18
        :-fx-min-height 18 :-fx-pref-height 18 :-fx-max-height 18
        :-fx-background-radius 9
        :-fx-border-radius 9
        :-fx-cursor "hand"}
       ".tl-swatch-selected"
       {:-fx-border-color text-primary
        :-fx-border-width 2}

       ".tl-hint"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}

       ".tl-scroll-bar"
       {:-fx-background-color bg-base}})))
