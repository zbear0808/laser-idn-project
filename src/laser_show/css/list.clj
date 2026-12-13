(ns laser-show.css.list
  "CSS styles for the hierarchical list component.
   
   Provides CSS classes for:
   - Sidebar container
   - Group headers with depth colors and state variants
   - List items with state variants
   - Toolbar buttons
   - Indentation classes for nested items
   
   This consolidates styles that were previously in effect-chain-sidebar.clj
   into a single reusable stylesheet for all hierarchical list components.
   
   State variants use compound selectors (e.g., .chain-item.chain-item-selected)
   for proper specificity when multiple classes are applied.
   
   Usage:
   Include (::css/url list) in your scene's :stylesheets vector."
  (:refer-clojure :exclude [list])
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def list
  "Hierarchical list styles."
  (css/register ::list
    (let [{:keys [bg-primary bg-elevated bg-interactive bg-hover
                  text-primary text-secondary
                  selection-bg border-default]} theme/semantic-colors
          {:keys [drop-target-bg drop-target-border
                  drop-target-glow]} theme/computed-colors
          {:keys [blue text-muted]} theme/base-colors
          
          depth (mapv theme/category-colors [:depth-0 :depth-1 :depth-2 :depth-3])
          
          base-padding 8
          depth-indent 18]
      (into
      {
       ".chain-sidebar"
       {:-fx-background-color bg-primary
        :-fx-padding 8
        :-fx-spacing 8
        :-fx-min-width 180
        :-fx-pref-width 220
        :-fx-border-color border-default
        :-fx-border-width ["0px" "1px" "0px" "0px"]}

       ".chain-selection-count"
       {:-fx-text-fill blue
        :-fx-font-size 9}
       
       ".chain-hint-text"
       {:-fx-text-fill text-muted
        :-fx-font-size 8
        :-fx-font-style "italic"}
       
       ".chain-empty-text"
       {:-fx-text-fill text-muted
        :-fx-font-style "italic"
        :-fx-font-size 11}

       ".chain-toolbar-btn"
       {:-fx-background-color bg-interactive
        :-fx-text-fill text-primary
        :-fx-font-size 9
        :-fx-padding ["2px" "6px"]
        
        ":hover"
        {:-fx-background-color bg-hover}
        
        ":disabled"
        {:-fx-opacity 0.4
         :-fx-text-fill text-muted
         :-fx-background-color bg-primary}}
       
       ".chain-toolbar-btn-danger"
       {:-fx-background-color "#803030"
        :-fx-text-fill text-primary
        :-fx-font-size 9
        :-fx-padding ["2px" "6px"]
        
        ":hover"
        {:-fx-background-color "#A54040"}
        
        ":disabled"
        {:-fx-opacity 0.4
         :-fx-text-fill text-muted
         :-fx-background-color "#503030"}}

       ".group-header"
       {:-fx-spacing 6
        :-fx-alignment "CENTER_LEFT"
        :-fx-background-color bg-elevated
        :-fx-background-radius 4
        :-fx-border-radius 4
        :-fx-border-width ["0px" "0px" "0px" "3px"]
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color bg-hover}
        
        ".group-header-selected"
        {:-fx-background-color selection-bg}
        
        ".group-header-drop-into"
        {:-fx-background-color drop-target-bg
         :-fx-border-color drop-target-border
         :-fx-border-width "2px"
         :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 12, 0, 0, 0)")}
        
        ".group-header-drop-before"
        {:-fx-border-color drop-target-border
         :-fx-border-width ["3px" "0px" "0px" "3px"]
         :-fx-background-color drop-target-bg
         :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 8, 0, 0, -3)")}
        
        ".group-header-drop-after"
        {:-fx-border-color drop-target-border
         :-fx-border-width ["0px" "0px" "3px" "3px"]
         :-fx-background-color drop-target-bg
         :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 8, 0, 0, 3)")}
        
        ".group-header-dragging"
        {:-fx-opacity 0.5
         :-fx-effect "dropshadow(three-pass-box, rgba(0, 0, 0, 0.4), 6, 0, 2, 2)"}
        
        ".group-header-disabled"
        {:-fx-opacity 0.6}}
       
       ".group-header.group-header-drop-before"
       {:-fx-border-color drop-target-border
        :-fx-border-width ["3px" "0px" "0px" "3px"]
        :-fx-background-color drop-target-bg
        :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 8, 0, 0, -3)")}

       ".group-header.group-header-drop-after"
       {:-fx-border-color drop-target-border
        :-fx-border-width ["0px" "0px" "3px" "3px"]
        :-fx-background-color drop-target-bg
        :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 8, 0, 0, 3)")}

       ".group-header.group-header-drop-into"
       {:-fx-background-color drop-target-bg
        :-fx-border-color drop-target-border
        :-fx-border-width "2px"
        :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 12, 0, 0, 0)")}

       ".group-collapse-btn"
       {:-fx-background-color "transparent"
        :-fx-text-fill text-muted
        :-fx-font-size 10
        :-fx-padding "0px"
        :-fx-min-width 14
        :-fx-min-height 14
        
        " .group-collapse-icon"
        {:-fx-text-fill text-muted}
        
        ":hover"
        {:-fx-text-fill text-primary
         
         " .group-collapse-icon"
         {:-fx-text-fill text-primary}}}
       
       ".group-name-label"
       (into {:-fx-font-size 12
              :-fx-font-weight "bold"
              :-fx-cursor "hand"
              ".group-name-selected" {:-fx-text-fill "white"}
              ".group-name-disabled" {:-fx-text-fill text-muted}}
             (for [d (range 4)] [(str ".group-name-depth-" d) {:-fx-text-fill (depth d)}]))
       
       ".group-name-input"
       {:-fx-background-color bg-primary
        :-fx-text-fill text-primary
        :-fx-font-size 12
        :-fx-font-weight "bold"
        :-fx-padding ["0px" "4px"]}
       
       ".group-count-badge"
       {:-fx-text-fill text-muted
        :-fx-font-size 10}
       
       ".group-ungroup-btn"
       {:-fx-background-color "transparent"
        :-fx-text-fill text-secondary
        :-fx-padding ["1px" "3px"]
        :-fx-font-size 8
        :-fx-background-radius 3
        
        ":hover"
        {:-fx-background-color bg-interactive
         :-fx-text-fill text-primary}}

       ".chain-item"
       {:-fx-spacing 6
        :-fx-alignment "CENTER_LEFT"
        :-fx-background-color bg-interactive
        :-fx-background-radius 4
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color bg-hover}}

       ".chain-item.chain-item-selected"
       {:-fx-background-color selection-bg}
       
       ".chain-item.chain-item-drop-before"
       {:-fx-border-color drop-target-border
        :-fx-border-width ["3px" "0px" "0px" "0px"]
        :-fx-border-radius 4
        :-fx-background-color drop-target-bg
        :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 8, 0, 0, -3)")}
       
       ".chain-item.chain-item-drop-after"
       {:-fx-border-color drop-target-border
        :-fx-border-width ["0px" "0px" "3px" "0px"]
        :-fx-border-radius 4
        :-fx-background-color drop-target-bg
        :-fx-effect (str "dropshadow(three-pass-box, " drop-target-glow ", 8, 0, 0, 3)")}
       
       ".chain-item.chain-item-dragging"
       {:-fx-opacity 0.5
        :-fx-effect "dropshadow(three-pass-box, rgba(0, 0, 0, 0.4), 6, 0, 2, 2)"}
       
       ".chain-item.chain-item-disabled"
       {:-fx-opacity 0.6}

       ".chain-item-name"
       {:-fx-font-size 12
        :-fx-text-fill text-primary
        
        ".chain-item-name-selected"
        {:-fx-text-fill "white"}
        
        ".chain-item-name-disabled"
        {:-fx-text-fill text-muted}}}
      (for [d (range 4)
            :let [padding {:-fx-padding ["6px" "8px" "6px" (str (+ base-padding (* d depth-indent)) "px")]}]
            rule [[(str ".group-header.group-depth-" d) {:-fx-border-color (depth d)}]
                  [(str ".group-header.group-indent-" d) padding]
                  [(str ".chain-item.item-indent-" d) padding]]]
        rule)))))
