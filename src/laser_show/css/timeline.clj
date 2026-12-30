(ns laser-show.css.timeline
  "Styles for the timeline editor's node chrome: toolbar, header column,
   detail panel (inspector + device chain) and browser. The canvas itself draws with laser-show.css.canvas."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def ^:private toolbar-control-height 26)

(def ^:private toolbar-gap 4)

(def ^:private toolbar-title-max-width 240)

(def ^:private zoom-slider-width 120)

(def ^:private zoom-slider-min-width 16)

(def timeline
  (css/register ::timeline
    (let [{:keys [bg-base interactive text-muted blue orange red]} theme/base-colors
          {:keys [text-primary text-secondary bg-panel bg-raised border-panel border-raised]} theme/semantic-colors
          {:keys [on-bg]} theme/computed-colors
          lit (fn [colour] {:-fx-background-color colour
                            :-fx-border-color colour
                            :-fx-text-fill bg-base})
          mute-on (lit orange)
          arm-on (lit red)
          automation-on {:-fx-background-color (str red "33")
                         :-fx-text-fill red}
          control-height {:-fx-min-height toolbar-control-height
                          :-fx-pref-height toolbar-control-height
                          :-fx-max-height toolbar-control-height}]
      {".tl-root"
       {:-fx-background-color bg-base}

       ".tl-toolbar"
       {:-fx-background-color bg-panel
        :-fx-pref-height 40
        :-fx-min-height 40
        :-fx-padding [0 8 0 8]
        :-fx-spacing toolbar-gap
        :-fx-alignment "center-left"
        :-fx-border-color ["transparent" "transparent" border-panel "transparent"]}
       ".tl-toolbar-group"
       {:-fx-spacing toolbar-gap
        :-fx-alignment "center-left"}
       ".tl-toolbar-title"
       {:-fx-max-width toolbar-title-max-width}
       ".tl-toolbar-tucking .button" control-height
       ".tl-toolbar-tucking .toggle-button" control-height
       ".tl-toolbar-tucking .menu-button" control-height
       ".tl-toolbar-tucking .combo-box" control-height
       ".tl-toolbar-tucking .menu-button.quiet > .label"
       {:-fx-padding 0}
       ".tl-toolbar-tucking .menu-button.quiet > .arrow-button"
       {:-fx-padding [0 0 0 4]}
       ".tl-toolbar-tucking .menu-button.tl-overflow-button > .arrow-button"
       {:-fx-padding 0}
       ".tl-toolbar-tucking .menu-button.tl-overflow-button > .arrow-button > .arrow"
       {:-fx-padding 0}
       ".tl-overflow-button"
       {:-fx-font-size 14}
       ".tl-toolbar-sep"
       {:-fx-background-color border-raised
        :-fx-min-width 1 :-fx-pref-width 1 :-fx-max-width 1
        :-fx-pref-height 22 :-fx-max-height 22}
       ".tl-readout"
       {:-fx-font-family theme/mono-family
        :-fx-font-size 13
        :-fx-text-fill text-primary
        :-fx-min-width 70
        :-fx-alignment "center"}
       ".tl-readout-tc"
       {:-fx-text-fill text-secondary
        :-fx-min-width 100}
       ".tl-readout-approx"
       {:-fx-opacity 0.6}
       ".tl-tempo"
       {:-fx-min-width 76
        :-fx-font-size 12}
       ".tl-snap-combo"
       {:-fx-pref-width 78
        :-fx-font-size 11}
       ".tl-zoom-slider"
       {:-fx-pref-width zoom-slider-width
        :-fx-min-width zoom-slider-min-width}

       ".tl-header-column"
       {:-fx-background-color bg-panel
        :-fx-min-width 220 :-fx-pref-width 220 :-fx-max-width 220
        :-fx-border-color ["transparent" border-panel "transparent" "transparent"]}
       ".tl-header-corner"
       {:-fx-min-height 36 :-fx-pref-height 36 :-fx-max-height 36
        :-fx-padding [0 4 0 10]
        :-fx-alignment "center-left"
        :-fx-background-color bg-panel}
       ".tl-header-row"
       {:-fx-background-color bg-panel
        :-fx-alignment "center-left"
        :-fx-spacing 4
        :-fx-padding [0 4 0 0]
        :-fx-cursor "hand"
        ":hover" {:-fx-background-color border-panel}}
       ".tl-header-row-folder"
       {:-fx-background-color border-panel}
       ".tl-header-row-take"
       {:-fx-background-color bg-base
        :-fx-cursor "default"}
       ".tl-header-row-envelope"
       {:-fx-background-color bg-base
        :-fx-cursor "default"
        :-fx-border-color ["transparent" "transparent" "transparent" orange]
        :-fx-border-width [0 0 0 2]}
       ".menu-button.tl-pose-param"
       {:-fx-padding 0
        :-fx-font-size 10
        :-fx-max-width 96
        :-fx-background-color "transparent"
        :-fx-border-color interactive
        :-fx-border-radius 3}
       ".tl-header-row-effect"
       {:-fx-background-color bg-base
        :-fx-cursor "default"
        :-fx-padding [0 6 0 0]}
       ".tl-lane-kind"
       {:-fx-font-size 11
        :-fx-font-weight "bold"}
       ".combo-box.keyframe-param"
       {:-fx-border-color ["transparent" "transparent" "transparent" orange]
        :-fx-border-width [0 0 0 2]
        " > .list-cell" {:-fx-text-fill orange
                         :-fx-font-weight "bold"}}
       ".tl-lane-kind-clip"
       {:-fx-text-fill orange}
       ".tl-lane-kind-track"
       {:-fx-text-fill text-secondary}
       ".tl-header-row-selected"
       {:-fx-background-color on-bg
        :-fx-border-color ["transparent" "transparent" "transparent" blue]
        :-fx-border-width [0 0 0 2]}
       ".label:drop-target > .tl-header-row"
       {:-fx-background-color on-bg
        :-fx-border-color blue
        :-fx-border-width 1}
       ".tl-header-name"
       {:-fx-text-fill text-primary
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
       ".button.tl-fold"
       {:-fx-background-color "transparent"
        :-fx-border-color "transparent"
        :-fx-padding [2 4 2 0]
        :-fx-font-size 11
        :-fx-font-weight "bold"
        :-fx-text-fill text-secondary
        :-fx-cursor "hand"
        ":hover" {:-fx-text-fill text-primary}}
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
        :-fx-cursor "hand"}

       ".menu-button.tl-mute > .label" {:-fx-padding 0
                                        :-fx-alignment "center"}
       ".menu-button.tl-mute > .arrow-button"
       {:-fx-padding 0 :-fx-min-width 0 :-fx-pref-width 0 :-fx-max-width 0}
       ".menu-button.tl-mute > .arrow-button > .arrow" {:-fx-padding 0}

       ".toggle-button.tl-mute:selected" mute-on
       ".toggle-button.tl-mute:selected:hover" mute-on
       ".toggle-button.tl-mute.tl-arm:selected" arm-on
       ".toggle-button.tl-mute.tl-arm:selected:hover" arm-on
       ".button.tl-re-enable-lit" mute-on
       ".button.tl-re-enable-lit:hover" mute-on
       ".button.quiet.tl-re-enable-lit" mute-on
       ".button.quiet.tl-re-enable-lit:hover" mute-on
       ".button.tl-re-enable-lit .label"
       {:-fx-text-fill bg-base}
       ".toggle-button.quiet.tl-automation-arm:selected" automation-on
       ".toggle-button.quiet.tl-automation-arm:selected:hover" automation-on

       ".tl-record"
       {:-fx-text-fill text-muted
        :-fx-font-size 14}
       ".tl-record.tl-record-on"
       {:-fx-text-fill red}
       ".tl-record.tl-record-on:count-in"
       {:-fx-text-fill orange}
       ".tl-record.tl-record-on:count-in:blink"
       {:-fx-text-fill text-muted}

       ".tl-inspector"
       {:-fx-background-color bg-panel
        :-fx-padding 10
        :-fx-spacing 8}
       ".tl-device-chain"
       {:-fx-background-color bg-base
        :-fx-padding [8 8 8 10]
        :-fx-spacing 6}
       ".tl-device"
       {:-fx-background-color bg-raised
        :-fx-border-color border-raised
        :-fx-min-width 320 :-fx-pref-width 320 :-fx-max-width 320
        :-fx-padding 6
        :-fx-spacing 4}
       ".tl-device.tl-device-folded"
       {:-fx-min-width 36 :-fx-pref-width 36 :-fx-max-width 36
        :-fx-min-height 0
        :-fx-alignment "top-center"}
       ".tl-device-off"
       {:-fx-opacity 0.55}
       ".tl-device:drop-before"
       {:-fx-border-color [border-raised border-raised border-raised blue]
        :-fx-border-width [1 1 1 3]}
       ".tl-device:drop-after"
       {:-fx-border-color [border-raised blue border-raised border-raised]
        :-fx-border-width [1 3 1 1]}
       ".hint:drop-target"
       {:-fx-text-fill blue}
       ".tl-device-header"
       {:-fx-padding [0 0 4 0]
        :-fx-border-color ["transparent" "transparent" border-raised "transparent"]}
       ".button.tl-device-write"
       {:-fx-min-height 18 :-fx-pref-height 18 :-fx-max-height 18
        :-fx-padding [0 5 0 5]
        :-fx-font-size 10}
       ".toggle-button.tl-device-write"
       {:-fx-min-height 18 :-fx-pref-height 18 :-fx-max-height 18
        :-fx-padding [0 5 0 5]
        :-fx-font-size 10
        :-fx-background-color "transparent"
        :-fx-border-color interactive
        :-fx-border-radius 3
        :-fx-background-radius 3
        :-fx-text-fill text-muted}
       ".toggle-button.tl-device-write:selected" automation-on
       ".toggle-button.tl-device-write:selected:hover" automation-on
       ".tl-device-name"
       {:-fx-text-fill text-primary
        :-fx-font-size 12
        :-fx-font-weight "bold"}

       ".tl-browser"
       {:-fx-background-color bg-panel}
       ".tl-browser-cats"
       {:-fx-min-width 74 :-fx-pref-width 74
        :-fx-padding 4
        :-fx-spacing 2
        :-fx-border-color ["transparent" border-panel "transparent" "transparent"]}
       ".tl-browser-cat"
       {:-fx-alignment "center-left"
        :-fx-font-size 11
        :-fx-padding [3 6 3 6]}
       ".tl-browser-cat-active"
       {:-fx-background-color on-bg
        :-fx-text-fill text-primary}
       ".tl-browser-item"
       {:-fx-alignment "center-left"
        :-fx-font-size 11
        :-fx-padding [3 6 3 6]}
       ".tl-browser-item-selected"
       {:-fx-background-color on-bg
        :-fx-text-fill text-primary}
       ".tl-browser-bank-idle"
       {:-fx-opacity 0.55}
       ".tl-inspector-name"
       {:-fx-text-fill text-primary
        :-fx-font-size 13
        :-fx-font-weight "bold"}
       ".tl-field-value"
       {:-fx-text-fill text-primary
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

       ".tl-scroll-bar"
       {:-fx-background-color bg-base}})))
