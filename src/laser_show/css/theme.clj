(ns laser-show.css.theme
  "The theme: base-colors (the only raw hex values), semantic-colors (names the views
   use: bg-primary, accent-success …) and computed-colors (hover, active and disabled
   variants made from them), and the base classes."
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
   :inset        "#0A0A0A"
   :panel        "#161616"
   :raised       "#1E1E1E"
   :panel-line   "#262626"
   :raised-line  "#2E2E2E"
   :ring         "#C8C8C8"
   :shadow       "#00000099"
   
   :green   "#3D8B40"
   :blue    "#4992db"
   :orange  "#FF9800"
   :red     "#fd3636"
   :vermillion "#D55E00"
   :violet     "#7B5CD6"
   
   :cat-blue   "#4A7B9D"
   :cat-purple "#6B5B8C"
   :cat-green  "#5B8C6B"
   :cat-brown  "#8C7B5B"})

(def mono-family
  "The family of every number that must keep its width, as an -fx-font-family."
  "'Menlo', 'Consolas', 'DejaVu Sans Mono', monospace")

(def semantic-colors
  "Colors with semantic meaning - use these in your code.
   Maps meaningful UI concepts to base color values."
  (let [{:keys [bg-base interactive border hover text-muted green blue orange red vermillion violet
                inset panel raised panel-line raised-line ring shadow]} base-colors]
    {:bg-primary     bg-base
     :bg-surface     bg-base
     :bg-elevated    bg-base
     :bg-panel       panel
     :bg-raised      raised
     :bg-subtle      raised
     :bg-interactive interactive
     :bg-hover       hover
     :bg-active      border
     
     :text-primary   "#ffffff"
     :text-secondary "#B0B0B0"
     :text-muted     text-muted
     
     :border-subtle  interactive
     :border-default border
     :border-panel   panel-line
     :border-raised  raised-line
     
     :accent-success green
     :accent-info    blue
     :accent-warning orange
     :accent-danger  red

     :state-live      green
     :state-attention orange
     :state-fault     red
     :state-dark      vermillion
     :state-lock      violet
     :state-off       text-muted
     
     :selection-bg   blue

     :bg-field           inset
     :border-field       interactive
     :border-field-hover border
     :focus-ring         "#B0B0B0"
     :bg-popup           raised
     :border-popup       interactive
     :popup-shadow       shadow
     :highlight          interactive
     :slider-track       border
     :slider-thumb       ring
     :bg-check           "#2A2A2A"
     :bg-check-hover     "#4A4A4A"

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
     :step-playhead        "#4C9AFF"
     :keyframe-selected    "#00BFFF"
     :keyframe-marker      "#AAAAAA"
     :keyframe-bar         "#2A2A2A"
     :keyframe-bar-border  "#444444"
     :keyframe-tick-label  "#888888"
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
  (let [{:keys [bg-interactive accent-success accent-warning accent-danger selection-bg text-muted]} semantic-colors
        {:keys [blue interactive border]} base-colors]
    {:bg-interactive-hover  (colors/lighten bg-interactive 0.10)
     :bg-interactive-active (colors/darken bg-interactive 0.10)
     
     :accent-success-hover  (colors/lighten accent-success 0.20)
     :accent-success-active (colors/darken accent-success 0.15)
     
     :accent-danger-hover   (colors/darken accent-danger 0.15)
     :accent-danger-active  (colors/darken accent-danger 0.25)
     
     :primary-bg            (colors/darken selection-bg 0.30)
     :primary-hover         (colors/darken selection-bg 0.15)
     :danger-bg             (colors/desaturate (colors/darken accent-danger 0.45) 0.45)
     :danger-hover          (colors/desaturate (colors/darken accent-danger 0.30) 0.35)
     :warning-bg            (colors/darken accent-warning 0.5)
     :warning-hover         (colors/darken accent-warning 0.3)
     :on-bg                 (colors/with-alpha selection-bg 0.2)
     :on-bg-hover           (colors/with-alpha selection-bg 0.3)
     :on-text               selection-bg
     
     :selection-hover       (colors/lighten selection-bg 0.10)
     :selection-focus       (colors/lighten selection-bg 0.15)
     
     :drop-target-bg        blue
     :drop-target-border    blue
     :drop-target-glow      (colors/with-alpha blue 0.6)
     
     :text-disabled-muted   (colors/with-alpha text-muted 0.6)
     :bg-disabled           (colors/desaturate interactive 0.5)
     
     :cell-content          border
     :cell-content-hover    (colors/lighten border 0.12)}))

(def band-colors
  "The status band's colours by its :tone: {:line :bg :word}, :line the state's own
   colour, :bg a dark of it, :word a light of it."
  (into {}
        (map (fn [[tone k]]
               (let [c (semantic-colors k)]
                 [tone {:line c :bg (colors/darken c 0.75) :word (colors/lighten c 0.5)}])))
        {:live :state-live :attention :state-attention :fault :state-fault
         :dark :state-dark :lock :state-lock :off :state-off}))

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
  "The base stylesheet (.root, panels, labels, scroll panes), whose map also holds each
   semantic colour by key: (::bg-primary theme) is \"#121212\"."
  (css/register ::theme
    (let [{:keys [bg-primary bg-surface bg-elevated bg-interactive bg-hover bg-active
                  text-primary text-secondary text-muted
                  border-subtle border-default
                  accent-success accent-info accent-warning accent-danger
                  selection-bg
                  bg-field focus-ring highlight border-field-hover]} semantic-colors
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
        :-fx-text-fill text-primary
        :-fx-accent accent-info
        :-fx-focus-color focus-ring
        :-fx-faint-focus-color "transparent"
        :-fx-selection-bar highlight
        :-fx-selection-bar-non-focused highlight
        :-fx-cell-focus-inner-border "transparent"
        :-fx-control-inner-background bg-field
        :-fx-highlight-fill border-field-hover
        :-fx-highlight-text-fill text-primary
        :-fx-prompt-text-fill text-muted}

       ".text-muted"
       {:-fx-text-fill text-muted}

       ".text-secondary"
       {:-fx-text-fill text-secondary}

       ".text-warning"
       {:-fx-text-fill accent-warning}

       ".text-success"
       {:-fx-text-fill accent-success}

       ".text-danger"
       {:-fx-text-fill accent-danger}

       ".text-info"
       {:-fx-text-fill accent-info}
       
       ".label-primary"
       {:-fx-text-fill text-primary}

       ".scroll-pane-base"
       {:-fx-background-color "transparent"
        :-fx-background "transparent"
        
        " > .viewport"
        {:-fx-background-color "transparent"}}})))
