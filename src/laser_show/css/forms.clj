(ns laser-show.css.forms
  "Form styles: text fields, spinners, combo boxes and their popups, sliders and check
   boxes. A field is an inset box with a 1px edge that lightens on hover and turns the
   focus grey while focused; a slider is a thin track with a ring thumb, or a triangle
   under the track with the slider-triangle class."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def ^:private chevron "\"M 0 0 L 3.5 3.5 L 7 0 L 7.8 0.8 L 3.5 5.1 L -0.8 0.8 Z\"")

(def ^:private triangle "\"M 0 9 L 5 0 L 10 9 Z\"")

(def ^:private popup-cell
  ".combo-box-popup > .list-view > .virtual-flow > .clipped-container > .sheet > .list-cell")

(defn- framed
  [edge fill]
  {:-fx-background-color (str edge ", " fill)
   :-fx-background-insets "0, 1"
   :-fx-background-radius "2, 1"})

(defn- each
  [selectors style]
  (zipmap selectors (repeat style)))

(def forms
  "Form element styles for the application."
  (css/register ::forms
    (let [{:keys [bg-field border-field border-field-hover focus-ring bg-popup border-popup
                  popup-shadow highlight slider-track slider-thumb bg-primary bg-check bg-check-hover
                  text-primary text-secondary text-muted accent-danger]} theme/semantic-colors
          field (merge (framed border-field bg-field)
                       {:-fx-text-fill text-primary
                        :-fx-highlight-fill border-field-hover
                        :-fx-highlight-text-fill text-primary})
          fields [".text-input" ".text-field" ".text-field-dark" ".text-field-dark-sm"]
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

        ".text-field-dark-sm"
        (merge field {:-fx-font-size 11 :-fx-padding ["2px" "4px"]})

        ".param-text-field"
        {:-fx-min-width 40
         ":hover"
         {:-fx-cursor "text"}}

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
                " > .arrow-button > .arrow" {:-fx-shape chevron
                                             :-fx-background-color text-secondary
                                             :-fx-padding ["2.5px" "4px"]}
                ":hover" (framed border-field-hover bg-field)
                ":hover > .arrow-button > .arrow" {:-fx-background-color text-primary}
                ":focused" (framed focus-ring bg-field)
                ":showing" (framed focus-ring bg-field)})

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
         {:-fx-background-color bg-check
          :-fx-background-radius 1}

         ":hover > .box"
         {:-fx-background-color bg-check-hover}

         ":selected > .box > .mark"
         {:-fx-background-color text-primary}}}))))
