(ns laser-show.css.theme
  "Core theme definitions for the laser show UI using cljfx/css.
   
   This namespace provides:
   - Base color palette (raw hex values)
   - Semantic colors (meaningful names mapped to base colors)
   - Computed color variants (hover, active, disabled states)
   - Base CSS classes for typography, containers, and common elements
   - Theme URL for stylesheet loading
   
   Color Architecture:
   1. base-colors     - Foundation palette, only raw hex values here
   2. semantic-colors - Meaningful names (bg-primary, accent-success, etc.)
   3. computed-colors - Auto-derived state variants using color utilities
   
   Usage:
   Include (::css/url theme) in your scene's :stylesheets vector.
   Access color constants directly: (::bg-primary theme)"
  (:require [cljfx.css :as css]
            [laser-show.css.colors :as colors]))

(def base-colors
  "Foundation color palette - raw hex values only.
   Use semantic-colors for actual UI usage."
  {:bg-base      "#121212"
   :interactive  "#3D3D3D"
   :border       "#505050"
   :hover        "#606060"
   :text-muted   "#808080"
   
   :green   "#3D8B40"
   :blue    "#4992db"
   :orange  "#FF9800"
   :red     "#fd3636"
   
   :cat-blue   "#4A7B9D"
   :cat-purple "#6B5B8C"
   :cat-green  "#5B8C6B"
   :cat-brown  "#8C7B5B"})

(def semantic-colors
  "Colors with semantic meaning - use these in your code.
   Maps meaningful UI concepts to base color values."
  (let [{:keys [bg-base interactive border hover text-muted green blue orange red]} base-colors]
    {:bg-primary     bg-base
     :bg-surface     bg-base
     :bg-elevated    bg-base
     :bg-interactive interactive
     :bg-hover       hover
     :bg-active      border
     
     :text-primary   "#ffffff"
     :text-secondary "#B0B0B0"
     :text-muted     text-muted
     
     :border-subtle  interactive
     :border-default border
     
     :accent-success green
     :accent-info    blue
     :accent-warning orange
     :accent-danger  red
     
     :selection-bg   blue

     :canvas-bg            "#000000"
     :canvas-grid          "#303030"
     :canvas-ring          "#404040"
     :canvas-axis          border
     :canvas-label         text-muted
     :canvas-label-dim     hover
     :canvas-origin        "#707070"
     :canvas-outline       "#555555"
     :canvas-accent        "#4A6FA5"
     :canvas-accent-fill   "#4A6FA520"
     :canvas-accent-light  "#7AB8FF"
     :canvas-handle        "#4CAF50"
     :canvas-handle-drag   "#6A9FD5"
     :canvas-mirror        "#FF6B6B"
     :canvas-key-selected  "#FFFF00"
     :canvas-point-label   "#E0E0E0"
     :keyframe-playhead    "#FFD700"
     :keyframe-selected    "#00BFFF"
     :keyframe-marker      "#AAAAAA"
     :keyframe-bar         "#2A2A2A"
     :keyframe-bar-border  "#444444"
     :keyframe-tick-label  "#888888"
     :keyframe-zone-all    "#888888"
     :keyframe-zone-other  "#666666"
     :keyframe-segment-border "#333333"
     :safety-bg            "#141414"
     :safety-frame         "#333333"
     :safety-limit         "#4CAF50"
     :safety-limit-fill    "#4CAF5022"
     :safety-blocked       "#E53935"
     :safety-blocked-fill  "#E5393533"
     :safety-blocked-hatch "#E5393588"
     :safety-blocked-label "#E57373"
     :safety-stored        "#9E9E9E"}))

(def computed-colors
  "Automatically derived color variants for different UI states.
   Generated using the color utility functions."
  (let [{:keys [bg-interactive accent-success accent-danger selection-bg text-muted]} semantic-colors
        {:keys [blue interactive border]} base-colors]
    {:bg-interactive-hover  (colors/lighten bg-interactive 0.10)
     :bg-interactive-active (colors/darken bg-interactive 0.10)
     
     :accent-success-hover  (colors/lighten accent-success 0.20)
     :accent-success-active (colors/darken accent-success 0.15)
     
     :accent-danger-hover   (colors/darken accent-danger 0.15)
     :accent-danger-active  (colors/darken accent-danger 0.25)
     
     :selection-hover       (colors/lighten selection-bg 0.10)
     :selection-focus       (colors/lighten selection-bg 0.15)
     
     :drop-target-bg        blue
     :drop-target-border    blue
     :drop-target-glow      (colors/with-alpha blue 0.6)
     
     :text-disabled-muted   (colors/with-alpha text-muted 0.6)
     :bg-disabled           (colors/desaturate interactive 0.5)
     
     :cell-content          border
     :cell-content-hover    (colors/lighten border 0.12)}))

(def category-colors
  "Colors for visual differentiation of categories/types.
   Used for group headers, preset categories, etc."
  (let [{:keys [cat-blue cat-purple cat-green cat-brown]} base-colors]
    {:depth-0   cat-blue
     :depth-1   cat-purple
     :depth-2   cat-green
     :depth-3   cat-brown
     :geometric cat-blue
     :wave      cat-purple
     :beam      cat-green
     :abstract  cat-brown}))

(def theme
  "Main application theme with colors and base styles.
   
   Access colors via keyword keys:
   (::bg-primary theme) => \"#121212\"
   
   Load CSS via URL:
   (::css/url theme)"
  (css/register ::theme
    (let [{:keys [bg-primary bg-surface bg-elevated bg-interactive bg-hover bg-active
                  text-primary text-secondary text-muted
                  border-subtle border-default
                  accent-success accent-info accent-warning accent-danger
                  selection-bg]} semantic-colors
          {:keys [accent-success-hover accent-danger-hover]} computed-colors]
      
      {
       ::bg-primary bg-primary
       ::bg-surface bg-surface
       ::bg-elevated bg-elevated
       ::bg-interactive bg-interactive
       ::bg-hover bg-hover
       ::bg-active bg-active
       
       ::text-primary text-primary
       ::text-secondary text-secondary
       ::text-muted text-muted
       
       ::border-subtle border-subtle
       ::border-default border-default
       
       ::accent-success accent-success
       ::accent-info accent-info
       ::accent-warning accent-warning
       ::accent-danger accent-danger
       ::accent-success-hover accent-success-hover
       ::accent-danger-hover accent-danger-hover
       
       ::selection-bg selection-bg

       ".root"
       {:-fx-base bg-primary
        :-fx-background bg-primary
        :-fx-text-background-color text-primary
        :-fx-text-fill text-primary}

       ".panel-primary"
       {:-fx-background-color bg-primary}
       
       ".text-muted"
       {:-fx-text-fill text-muted}
       
       ".label-primary"
       {:-fx-text-fill text-primary}

       ".panel-bordered"
       {:-fx-border-color border-default
        :-fx-border-width 1
        :-fx-border-radius 4
        :-fx-background-radius 4}
       
       ".interactive-item"
       {:-fx-background-radius 4
        :-fx-cursor "hand"
        
        ":hover"
        {:-fx-background-color bg-hover}}

       ".scroll-pane-base"
       {:-fx-background-color "transparent"
        :-fx-background "transparent"
        
        " > .viewport"
        {:-fx-background-color "transparent"}}
       })))
