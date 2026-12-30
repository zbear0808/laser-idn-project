(ns laser-show.css.forms
  "Form styles: text fields, spinners, combo boxes and their popups, sliders and check
   boxes. A field is an inset box with a 1px edge that lightens on hover and turns the
   focus grey while focused; a slider is a thin track with a ring thumb, or a triangle
   under the track with the slider-triangle class; a check box is a small inset box,
   outlined, tinted and ticked in the selection blue when on."
  (:require [cljfx.css :as css]
            [laser-show.css.controls :as controls]
            [laser-show.css.theme :as theme]))

(def ^:private triangle "\"M 0 9 L 5 0 L 10 9 Z\"")

(def ^:private tick "\"M 0 3.2 L 1.1 2.1 L 3 4 L 6.9 0 L 8 1.1 L 3 6.2 Z\"")

(def ^:private dash "\"M 0 0 H 8 V 2 H 0 Z\"")

(def ^:private popup-cell
  ".combo-box-popup > .list-view > .virtual-flow > .clipped-container > .sheet > .list-cell")

(defn- framed
  [edge fill]
  {:-fx-background-color (str edge ", " fill)
   :-fx-background-insets "0, 1"
   :-fx-background-radius "2, 1"})

(defn- sized
  [width height]
  {:-fx-min-width width :-fx-pref-width width :-fx-max-width width
   :-fx-min-height height :-fx-pref-height height :-fx-max-height height})

(defn- each
  [selectors style]
  (zipmap selectors (repeat style)))

(def forms
  "Form element styles for the application."
  (css/register ::forms
    (let [{:keys [bg-field border-field border-field-hover focus-ring bg-popup border-popup
                  popup-shadow highlight slider-track slider-thumb bg-primary border-default selection-bg
                  text-primary text-secondary text-muted accent-danger]} theme/semantic-colors
          {:keys [on-bg on-bg-hover on-text selection-hover]} theme/computed-colors
          field (merge (framed border-field bg-field)
                       {:-fx-text-fill text-primary
                        :-fx-padding ["4px" "7px"]
                        :-fx-cursor "text"
                        :-fx-prompt-text-fill text-muted
                        :-fx-highlight-fill border-field-hover
                        :-fx-highlight-text-fill text-primary})
          fields [".text-input"]
          suffixed (fn [suffix] (mapv #(str % suffix) fields))
          shadow (str "dropshadow(gaussian, " popup-shadow ", 8, 0, 0, 2)")]
      (merge
       (each fields field)
       (each (suffixed ":hover") (framed border-field-hover bg-field))
       (each (suffixed ":focused") (framed focus-ring bg-field))
       {".text-field-invalid"
        {:-fx-border-color accent-danger
         :-fx-border-radius 2
         :-fx-border-width 1}

        ".text-input.compact"
        {:-fx-font-size 11 :-fx-padding ["2px" "5px"] :-fx-min-width 40}

        ".dense .hint"
        {:-fx-font-size 10}
        ".dense .text-input"
        {:-fx-font-size 11 :-fx-padding ["2px" "4px"]}

        ".spinner"
        (merge (framed border-field bg-field)
               {" > .text-field" {:-fx-background-color "transparent"}
                " .increment-arrow-button" {:-fx-background-color "transparent"}
                " .decrement-arrow-button" {:-fx-background-color "transparent"}
                " .increment-arrow-button .increment-arrow" {:-fx-background-color text-secondary}
                " .decrement-arrow-button .decrement-arrow" {:-fx-background-color text-secondary}
                " .increment-arrow-button:hover .increment-arrow" {:-fx-background-color text-primary}
                " .decrement-arrow-button:hover .decrement-arrow" {:-fx-background-color text-primary}})
        ".spinner:hover" (framed border-field-hover bg-field)
        ".spinner:contains-focus" (framed focus-ring bg-field)
        ".spinner:contains-focus > .text-field" {:-fx-background-color "transparent"}

        ".combo-box"
        (merge (framed border-field bg-field)
               {" > .list-cell" {:-fx-text-fill text-primary
                                 :-fx-background-color "transparent"}
                " > .arrow-button" {:-fx-background-color "transparent"}
                " > .arrow-button > .arrow" {:-fx-shape controls/chevron
                                             :-fx-background-color text-secondary
                                             :-fx-padding ["2.5px" "4px"]}
                ":hover" (framed border-field-hover bg-field)
                ":hover > .arrow-button > .arrow" {:-fx-background-color text-primary}
                ":focused" (framed focus-ring bg-field)
                ":showing" (framed focus-ring bg-field)})

        ".color-picker" (framed border-field bg-field)
        ".color-picker:hover" (framed border-field-hover bg-field)
        ".color-picker:focused" (framed focus-ring bg-field)
        ".color-picker > .arrow-button" {:-fx-background-color "transparent"}
        ".color-picker > .arrow-button > .arrow" {:-fx-shape controls/chevron
                                                  :-fx-background-color text-secondary
                                                  :-fx-background-insets 0
                                                  :-fx-padding ["2.5px" "4px"]}
        ".color-picker > .color-picker-label" {:-fx-text-fill text-primary}
        ".color-picker.swatch-only" {:-fx-color-label-visible "false"}

        ".combo-box-popup > .list-view"
        (merge (framed border-popup bg-popup)
               {:-fx-padding 1
                :-fx-effect shadow})
        popup-cell
        {:-fx-background-color "transparent"
         :-fx-text-fill text-primary
         :-fx-padding ["3px" "10px"]}
        (str popup-cell ":filled:hover")
        {:-fx-background-color highlight}
        (str popup-cell ":filled:selected")
        {:-fx-background-color "transparent"
         :-fx-font-weight "bold"}
        (str popup-cell ":filled:selected:hover")
        {:-fx-background-color highlight}
        ".combo-box-popup > .list-view > .placeholder > .label"
        {:-fx-text-fill text-muted}

        ".slider"
        {" .track" {:-fx-background-color slider-track
                    :-fx-background-insets 0
                    :-fx-background-radius 1
                    :-fx-padding 1}
         " .thumb" {:-fx-background-color (str slider-thumb ", " bg-primary)
                    :-fx-background-insets "0, 2"
                    :-fx-background-radius "6, 4"
                    :-fx-padding 6
                    :-fx-effect "null"}
         " .thumb:hover" {:-fx-background-color (str text-primary ", " bg-primary)}
         " .thumb:pressed" {:-fx-background-color (str text-primary ", " highlight)}
         ":focused .thumb" {:-fx-background-color (str text-primary ", " bg-primary)}}

        ".slider.slider-triangle"
        {" .thumb" {:-fx-shape triangle
                    :-fx-scale-shape true
                    :-fx-background-color slider-thumb
                    :-fx-background-insets 0
                    :-fx-padding ["5px" "5px"]
                    :-fx-translate-y 6}
         " .thumb:hover" {:-fx-background-color text-primary}
         " .thumb:pressed" {:-fx-background-color text-primary}
         ":focused .thumb" {:-fx-background-color text-primary}}

        ".check-box"
        {" > .box"
         (merge (framed border-default bg-field)
                (sized 14 14)
                {:-fx-padding 0})
         ":hover > .box"
         {:-fx-background-color (str text-muted ", " bg-field)}
         ":focus-visible > .box"
         {:-fx-border-color focus-ring
          :-fx-border-insets -2
          :-fx-border-radius 3}
         " > .box > .mark"
         (merge (sized 8 6)
                {:-fx-shape tick
                 :-fx-background-insets 0
                 :-fx-padding 0})
         ":indeterminate > .box > .mark"
         (merge (sized 8 2)
                {:-fx-shape dash
                 :-fx-background-insets 0
                 :-fx-padding 0})}}
       (each [".check-box:selected > .box" ".check-box:indeterminate > .box"]
             {:-fx-background-color (str selection-bg ", " bg-field ", " on-bg)
              :-fx-background-insets "0, 1, 1"
              :-fx-background-radius "2, 1, 1"})
       (each [".check-box:selected:hover > .box" ".check-box:indeterminate:hover > .box"]
             {:-fx-background-color (str selection-hover ", " bg-field ", " on-bg-hover)})
       (each [".check-box:selected > .box > .mark" ".check-box:indeterminate > .box > .mark"]
             {:-fx-background-color on-text})))))
