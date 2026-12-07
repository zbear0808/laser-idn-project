(ns laser-show.css.forms
  "Form element styles for the laser show UI using cljfx/css.
   
   Provides CSS classes for:
   - Text fields and inputs
   - Labels
   - Checkboxes
   
   Usage:
   Include (::css/url forms) in your scene's :stylesheets vector."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def forms
  "Form element styles for the application."
  (css/register ::forms
                (let [{:keys [bg-interactive text-primary text-secondary border-default]} theme/semantic-colors
                      {:keys [accent-success]} theme/semantic-colors]

                  {".text-field"
                   {:-fx-background-color bg-interactive
                    :-fx-text-fill text-primary
                    :-fx-background-radius 3}

                   ".text-field-dark"
                   {:-fx-background-color bg-interactive
                    :-fx-text-fill text-primary
                    :-fx-background-radius 3}

                   ".text-field-invalid"
                   {:-fx-border-color (:accent-danger theme/semantic-colors)
                    :-fx-border-radius 3
                    :-fx-border-width 1}

                   ".text-field-dark-sm"
                   {:-fx-background-color bg-interactive
                    :-fx-text-fill text-primary
                    :-fx-font-size 11
                    :-fx-padding ["2px" "4px"]
                    :-fx-background-radius 3}

                   ".param-text-field"
                   {":hover"
                    {:-fx-cursor "text"}}

                   ".check-box"
                   {" > .box"
                    {:-fx-background-color "#2A2A2A"
                     :-fx-background-radius 1}

                    ":hover > .box"
                    {:-fx-background-color "#4A4A4A"}

                    ":selected > .box > .mark"
                    {:-fx-background-color "white"}}})))
