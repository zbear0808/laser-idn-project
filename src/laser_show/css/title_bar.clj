(ns laser-show.css.title-bar
  "The menu bar and context menu styles (menu-theme): a menu's title, and an item under
   the pointer or keyboard, grey; menus raised over the window with a shadow."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def menu-theme
  "Dark theme styling for menu components.
   
   This creates a registered cljfx/css style map that can be loaded as a URL.
   The URL is available at (::css/url menu-theme)."
  (css/register ::menu-theme
    (let [{:keys [bg-popup border-popup popup-shadow highlight
                  text-primary text-secondary text-muted
                  border-default bg-primary]} theme/semantic-colors]
      
      {".header-bar"
       {:-fx-background-color bg-primary}

       ".window-title"
       {:-fx-text-fill text-primary
        :-fx-font-size "13px"
        :-fx-font-weight "normal"}

       ".menu-container"
       {:-fx-background-color bg-primary}

       ".menu-bar-transparent"
       {:-fx-background-color :transparent
        :-fx-text-fill text-primary
        :-fx-border-color :transparent
        :-fx-border-width "0"
        :-fx-padding "0"}

       ".menu-label"
       {:-fx-text-fill text-primary}

       ".menu-bar-transparent > .container > .menu-button"
       {:-fx-background-color "transparent"
        :-fx-background-radius 0
        :-fx-padding ["3px" "8px"]

        ":hover" {:-fx-background-color highlight}
        ":focused" {:-fx-background-color highlight}
        ":showing" {:-fx-background-color highlight}
        " > .label" {:-fx-text-fill text-primary}}

       ".menu"
       {" > .arrow-button"
        {:-fx-padding "0"
         :-fx-min-width "0"
         :-fx-pref-width "0"
         :-fx-max-width "0"}
        " > .arrow-button > .arrow"
        {:-fx-padding "0"
         :-fx-min-width "0"
         :-fx-pref-width "0"
         :-fx-max-width "0"}}

       ".context-menu"
       {:-fx-background-color (str border-popup ", " bg-popup)
        :-fx-background-insets "0, 1"
        :-fx-background-radius 2
        :-fx-padding ["4px" "1px"]
        :-fx-effect (str "dropshadow(gaussian, " popup-shadow ", 10, 0, 0, 3)")}

       ".popup-panel"
       {:-fx-background-color (str border-popup ", " bg-popup)
        :-fx-background-insets "0, 1"
        :-fx-background-radius 2
        :-fx-padding 4
        :-fx-effect (str "dropshadow(gaussian, " popup-shadow ", 8, 0, 0, 2)")}

       ".menu-item"
       {:-fx-background-color "transparent"
        :-fx-text-fill text-primary
        :-fx-background-radius 0
        :-fx-padding ["4px" "22px" "4px" "14px"]

        ":hover" {:-fx-background-color highlight}
        ":focused" {:-fx-background-color highlight}

        " .label" {:-fx-text-fill text-primary}
        " .accelerator-text" {:-fx-text-fill text-muted}
        " > .right-container > .arrow" {:-fx-background-color text-secondary}}

       ".menu-item:disabled"
       {:-fx-opacity 0.4

        " .label"
        {:-fx-text-fill text-muted}}

       ".separator-menu-item"
       {:-fx-padding ["2px" "0px"]

        " .line"
        {:-fx-border-color border-default
         :-fx-border-width "1px 0 0 0"
         :-fx-padding "0px"}}})))
