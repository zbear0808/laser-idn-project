(ns laser-show.css.controls
  "The controls every screen shares, styled on JavaFX's own classes, so a control with
   no class of ours looks right. A variant is added to the base class
   ([\"button\" \"primary\"]) and is a compound selector, since cljfx.css writes a map of
   more than eight rules in hash order. E-STOP and BLACKOUT are here too."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def chevron
  "The arrow of every dropdown and menu button, as an -fx-shape."
  "\"M 0 0 L 3.5 3.5 L 7 0 L 7.8 0.8 L 3.5 5.1 L -0.8 0.8 Z\"")

(def ^:private buttons [".button" ".toggle-button" ".menu-button"])

(defn- each
  [selectors suffix style]
  (zipmap (map #(str % suffix) selectors) (repeat style)))

(def controls
  "Buttons and their variants, split buttons, radio buttons, dividers and separators."
  (css/register ::controls
    (let [{:keys [bg-primary bg-interactive bg-hover bg-active bg-field
                  text-primary text-secondary text-muted
                  border-panel focus-ring highlight accent-danger]} theme/semantic-colors
          {:keys [primary-bg primary-hover danger-bg danger-hover warning-bg warning-hover
                  on-bg on-text]} theme/computed-colors
          fill (fn [bg] {:-fx-background-color bg})
          filled (fn [variant bg hover]
                   (merge (each buttons variant {:-fx-background-color bg :-fx-text-fill text-primary})
                          (each buttons (str variant ":hover") (fill hover))
                          (each buttons (str variant ":pressed") (fill bg))
                          (each buttons (str variant ":hover:pressed") (fill bg))))
          on {:-fx-background-color on-bg
              :-fx-text-fill on-text}]
      (merge
       (each buttons ""
             {:-fx-background-color bg-interactive
              :-fx-background-insets 0
              :-fx-background-radius 2
              :-fx-text-fill text-primary
              :-fx-padding ["5px" "12px"]
              :-fx-cursor "hand"})
       (each buttons ":hover" (fill bg-hover))
       (each buttons ":pressed" (fill bg-active))
       (each buttons ":hover:pressed" (fill bg-active))
       (each buttons ":disabled" {:-fx-cursor "default"})
       (each buttons ":focus-visible"
             {:-fx-border-color focus-ring
              :-fx-border-radius 2
              :-fx-border-insets -1})

       (filled ".primary" primary-bg primary-hover)
       (filled ".danger" danger-bg danger-hover)
       (filled ".warning" warning-bg warning-hover)

       (each buttons ".compact"
             {:-fx-font-size 11
              :-fx-padding ["2px" "8px"]})
       (each buttons ".large"
             {:-fx-font-size 14
              :-fx-min-width 40
              :-fx-min-height 32
              :-fx-padding ["0px" "8px"]})

       (each buttons ".quiet"
             {:-fx-background-color "transparent"
              :-fx-text-fill text-secondary
              :-fx-padding ["4px" "7px"]})
       (each buttons ".quiet:hover" (fill highlight))
       (each buttons ".quiet.compact" {:-fx-padding ["2px" "6px"]})
       {".browser-row:focused" (fill highlight)}

       {".toggle-button .label" {:-fx-text-fill "inherit"}
        ".button.on .label" {:-fx-text-fill "inherit"}
        ".toggle-button:selected" on
        ".toggle-button:selected:hover" on
        ".toggle-button.quiet:selected" on
        ".toggle-button.quiet:selected:hover" on
        ".button.on" on
        ".button.on:hover" on
        ".button.quiet.on" on
        ".button.quiet.on:hover" on

        ".menu-button > .label" {:-fx-padding 0
                                 :-fx-text-fill "inherit"}
        ".menu-button > .arrow-button" {:-fx-background-color "transparent"
                                        :-fx-padding ["0px" "0px" "0px" "8px"]}
        ".menu-button > .arrow-button > .arrow" {:-fx-shape chevron
                                                 :-fx-background-color text-secondary
                                                 :-fx-background-insets 0
                                                 :-fx-padding ["2.5px" "4px"]}

        ".split-menu-button" {:-fx-background-color "transparent"
                              :-fx-background-insets 0
                              :-fx-padding 0}
        ".split-menu-button > .label" {:-fx-background-color bg-interactive
                                       :-fx-background-insets 0
                                       :-fx-background-radius "2 0 0 2"
                                       :-fx-text-fill text-primary
                                       :-fx-padding ["5px" "12px"]
                                       :-fx-cursor "hand"}
        ".split-menu-button > .arrow-button" {:-fx-background-color bg-interactive
                                              :-fx-background-insets 0
                                              :-fx-background-radius "0 2 2 0"
                                              :-fx-border-color ["transparent" "transparent" "transparent" bg-primary]
                                              :-fx-border-width [0 0 0 1]
                                              :-fx-padding ["5px" "8px"]
                                              :-fx-cursor "hand"}
        ".split-menu-button > .label:hover" (fill bg-hover)
        ".split-menu-button > .arrow-button:hover" (fill bg-hover)
        ".split-menu-button > .arrow-button > .arrow" {:-fx-shape chevron
                                                       :-fx-background-color text-primary
                                                       :-fx-background-insets 0
                                                       :-fx-padding ["2.5px" "4px"]}
        ".split-menu-button.primary > .label" (fill primary-bg)
        ".split-menu-button.primary > .arrow-button" (fill primary-bg)
        ".split-menu-button.primary > .label:hover" (fill primary-hover)
        ".split-menu-button.primary > .arrow-button:hover" (fill primary-hover)

        ".radio-button" {:-fx-text-fill text-primary}
        ".radio-button > .radio" {:-fx-background-color (str border-panel ", " bg-field)
                                  :-fx-background-insets "0, 1"
                                  :-fx-background-radius "1em"
                                  :-fx-padding 4}
        ".radio-button:hover > .radio" (fill (str text-muted ", " bg-field))
        ".radio-button:focus-visible > .radio" (fill (str focus-ring ", " bg-field))
        ".radio-button:selected > .radio > .dot" {:-fx-background-color text-primary
                                                  :-fx-background-insets 0}

        ".split-pane" {:-fx-background-color bg-primary
                       :-fx-background-insets 0
                       :-fx-padding 0}
        ".split-pane > .split-pane-divider" {:-fx-background-color bg-interactive
                                             :-fx-background-insets 0
                                             :-fx-padding ["0px" "2px"]}
        ".split-pane > .split-pane-divider:hover" (fill bg-hover)
        ".split-pane:horizontal > .split-pane-divider > .horizontal-grabber" {:-fx-background-color "transparent"
                                                                              :-fx-padding 0}
        ".split-pane:vertical > .split-pane-divider > .vertical-grabber" {:-fx-background-color "transparent"
                                                                          :-fx-padding 0}
        ".separator > .line" {:-fx-border-color bg-interactive
                              :-fx-border-insets 0}
        ".separator:horizontal > .line" {:-fx-border-width [1 0 0 0]}
        ".separator:vertical > .line" {:-fx-border-width [0 0 0 1]}

        ".tab-btn"
        {:-fx-background-color bg-primary
         :-fx-text-fill text-muted
         :-fx-background-radius 0
         :-fx-padding ["8px" "16px"]
         :-fx-cursor "hand"
         :-fx-border-color ["transparent" bg-active bg-active "transparent"]
         :-fx-border-width [2 1 1 0]}
        ".tab-btn:hover"
        {:-fx-background-color highlight
         :-fx-text-fill text-primary}
        ".tab-btn.tab-btn-active"
        {:-fx-background-color bg-primary
         :-fx-text-fill text-primary
         :-fx-cursor "default"
         :-fx-border-color [(:accent-info theme/semantic-colors) bg-active "transparent" "transparent"]
         :-fx-border-width [2 1 0 0]}
        ".tab-btn.tab-btn-active:hover" (fill bg-primary)

        ".estop-btn"
        {:-fx-background-color bg-interactive
         :-fx-text-fill accent-danger
         :-fx-font-size 13
         :-fx-font-weight "bold"
         :-fx-min-height 32
         :-fx-padding ["0px" "12px"]
         :-fx-alignment "center"
         :-fx-border-color accent-danger
         :-fx-border-width 2
         :-fx-border-radius 2
         :-fx-background-radius 2
         :-fx-cursor "hand"}
        ".estop-btn.estop-btn-on"
        {:-fx-background-color accent-danger
         :-fx-text-fill text-primary}
        ".estop-btn.estop-btn-held"
        {:-fx-border-color text-primary}
        ".estop-hold-bar"
        {:-fx-pref-height 4
         :-fx-max-height 4
         " .track" {:-fx-background-color bg-primary :-fx-background-radius 0}
         " .bar" {:-fx-background-color text-primary :-fx-background-insets 0 :-fx-background-radius 0}}

        ".blackout-btn"
        {:-fx-background-color bg-interactive
         :-fx-text-fill text-primary
         :-fx-font-size 12
         :-fx-font-weight "bold"
         :-fx-min-height 32
         :-fx-padding ["0px" "12px"]
         :-fx-alignment "center"
         :-fx-background-radius 2
         :-fx-cursor "hand"
         ":hover" {:-fx-background-color bg-hover}}
        ".blackout-btn.blackout-btn-on"
        {:-fx-background-color bg-primary
         :-fx-text-fill accent-danger}}))))
