(ns laser-show.css.canvas
  "Pre-built JavaFX Colors and Fonts for canvas drawing, derived from the theme.
   Canvas code uses these instead of calling Color/web or Font. while drawing.
   
   Timeline tokens follow plans/2026-11-08-timeline-rework/05-visual-design.md@779b0cf8 §3.1."
  (:require [laser-show.css.theme :as theme])
  (:import [java.util.concurrent ConcurrentHashMap]
           [java.util.function Function]
           [javafx.scene.paint Color]
           [javafx.scene.text Font FontWeight]))

(defn- web ^Color [hex] (Color/web hex))

(defn- web-a ^Color [hex alpha] (Color/web hex (double alpha)))

(def ^:private ^ConcurrentHashMap color-cache (ConcurrentHashMap.))

(defn color
  "Color for a hex string at an alpha (default 1.0), cached."
  (^Color [hex] (color hex 1.0))
  (^Color [hex alpha]
   (.computeIfAbsent color-cache [hex (double alpha)]
                     (reify Function
                       (apply [_ _] (web-a hex alpha))))))

(defn with-alpha
  "c with its opacity set to alpha, cached."
  ^Color [^Color c alpha]
  (.computeIfAbsent color-cache [c (double alpha)]
                    (reify Function
                      (apply [_ _] (Color. (.getRed c) (.getGreen c) (.getBlue c) (double alpha))))))

(defn luminance
  "Relative luminance (WCAG) of a Color."
  ^double [^Color c]
  (let [lin (fn [v] (let [v (double v)]
                      (if (<= v 0.03928) (/ v 12.92) (Math/pow (/ (+ v 0.055) 1.055) 2.4))))]
    (+ (* 0.2126 (lin (.getRed c)))
       (* 0.7152 (lin (.getGreen c)))
       (* 0.0722 (lin (.getBlue c))))))

(let [{:keys [bg-base blue orange red text-muted]} theme/base-colors
      {:keys [text-primary text-secondary]} theme/semantic-colors]
  (def tl-bg (web bg-base))
  (def tl-lane (web "#181818"))
  (def tl-lane-alt (web "#1C1C1C"))
  (def tl-lane-folder (web "#222222"))
  (def tl-lane-selected (web-a blue 0.10))
  (def tl-grid-bar (web "#3A3A3A"))
  (def tl-grid-beat (web "#2A2A2A"))
  (def tl-grid-sub (web "#222222"))
  (def tl-ruler-bg (web "#161616"))
  (def tl-ruler-text (web text-secondary))
  (def tl-ruler-text-dim (web text-muted))
  (def tl-playhead (web red))
  (def tl-cursor (web orange))
  (def tl-loop-on (web-a "#2EAD8F" 0.9))
  (def tl-loop-off (web-a "#2EAD8F" 0.35))
  (def tl-loop-tint (web-a "#2EAD8F" 0.05))
  (def tl-selection (web text-primary))
  (def tl-hover (web-a "#FFFFFF" 0.4))
  (def tl-hatch (web-a "#FFFFFF" 0.15))
  (def tl-marquee-fill (web-a blue 0.15))
  (def tl-marquee-stroke (web blue))
  (def tl-snap-guide (web-a orange 0.5))
  (def tl-drop-target (web blue))
  (def tl-drop-lane (web-a blue 0.18))
  (def tl-text-dark (web "#121212"))
  (def tl-text-light (web "#FFFFFF"))
  (def tl-text-muted (web text-muted))
  (def tl-ghost-text (web "#5A5A5A"))
  (def tl-past-end (web-a "#000000" 0.35))
  (def tl-end-marker (web-a "#FFFFFF" 0.4))
  (def tl-record-band (web-a red 0.12))
  (def tl-record-mark (web red))
  (def tl-record-run (web red))
  (def tl-record-cover (web-a bg-base 0.85))
  (def tl-record-quiet (web-a bg-base 0.3))
  (def tl-take-lane (web bg-base))
  (def tl-comp-highlight (web text-primary))
  (def tl-range (web-a blue 0.22))
  (def tl-mark (web text-primary))
  (def tl-curve (web orange))
  (def tl-curve-dim (web-a orange 0.35))
  (def tl-auto-lit (web-a orange 0.08))
  (def tl-auto-grey (web-a bg-base 0.6))
  (def tl-auto-edge (web orange))
  (def tl-auto-point (web text-primary))
  (def tl-auto-off (web-a bg-base 0.35))
  (def tl-auto-off-curve (web-a text-muted 0.8))
  (def tl-auto-selection (web-a text-primary 0.18))
  (def tl-auto-guide (web-a text-primary 0.6))
  (def tl-readout-bg (web-a bg-base 0.85))
  (def tl-blackout (web-a bg-base 0.9)))

(let [c theme/semantic-colors]
  (def ve-bg (web (:canvas-bg c)))
  (def ve-tooltip-bg (web-a (:canvas-bg c) 0.8))
  (def ve-tooltip-bg-strong (web-a (:canvas-bg c) 0.9))
  (def ve-ink (web (:text-primary c)))
  (def ve-handle-ring (web-a (:text-primary c) 0.8))
  (def ve-grid (web (:canvas-grid c)))
  (def ve-ring (web (:canvas-ring c)))
  (def ve-axis (web (:canvas-axis c)))
  (def ve-label (web (:canvas-label c)))
  (def ve-label-dim (web (:canvas-label-dim c)))
  (def ve-origin (web (:canvas-origin c)))
  (def ve-outline (web (:canvas-outline c)))
  (def ve-accent (web (:canvas-accent c)))
  (def ve-accent-arc (web-a (:canvas-accent c) 0.6))
  (def ve-accent-wash (web-a (:canvas-accent c) 0.15))
  (def ve-accent-fill (web (:canvas-accent-fill c)))
  (def ve-accent-light (web (:canvas-accent-light c)))
  (def ve-mirror (web-a (:canvas-mirror c) 0.5))
  (def ve-key-selected-ring (web-a (:canvas-key-selected c) 0.9))
  (def ve-point-label (web (:canvas-point-label c)))
  (def ve-handle (web (:canvas-handle c)))
  (def ve-handle-glow (web-a (:canvas-handle c) 0.3))
  (def ve-handle-drag (web (:canvas-handle-drag c)))
  (def ve-handle-drag-glow (web-a (:canvas-handle-drag c) 0.3))
  (def kf-bg (web (:bg-primary c)))
  (def kf-playhead (web (:keyframe-playhead c)))
  (def kf-selected (web (:keyframe-selected c)))
  (def kf-marker (web (:keyframe-marker c)))
  (def kf-bar (web (:keyframe-bar c)))
  (def kf-bar-border (web (:keyframe-bar-border c)))
  (def kf-tick-label (web (:keyframe-tick-label c)))
  (def step-playhead-fill (web-a (:step-playhead c) 0.35))
  (def step-playhead-edge (web-a (:text-primary c) 0.9))
  (def safety-bg (web (:safety-bg c)))
  (def safety-frame (web (:safety-frame c)))
  (def safety-limit (web (:safety-limit c)))
  (def safety-limit-fill (web (:safety-limit-fill c)))
  (def safety-blocked (web (:safety-blocked c)))
  (def safety-blocked-fill (web (:safety-blocked-fill c)))
  (def safety-blocked-hatch (web (:safety-blocked-hatch c)))
  (def safety-blocked-label (web (:safety-blocked-label c)))
  (def safety-stored (web (:safety-stored c))))

(def tl-font-ruler (Font/font "System" FontWeight/BOLD 11.0))
(def tl-font-clip (Font/font "System" FontWeight/BOLD 11.0))
(def tl-font-small (Font/font "System" 10.0))
(def tl-font-hint (Font/font "System" 12.0))
