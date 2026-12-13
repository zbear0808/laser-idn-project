(ns laser-show.views.components.visual-editors.sizing
  "How big a visual editor draws by its host's :size: :compact (also for no :size) for
   the tight hosts, :full only where the full editor shows without scrolling. dims holds
   each size's canvases, margins, gaps, box classes and chrome flags; each canvas's own
   drawing is the same at both.")

(def ^:private compact-side 116.0)

(def ^:private full-side 280.0)

(defn- scaled
  [full-px]
  (* full-px (/ compact-side full-side)))

(def ^:private by-size
  {:full {:square full-side
          :hue-strip [420.0 60.0]
          :hue-shift-strip [420.0 100.0]
          :keyframe-timeline [450.0 60.0]
          :swatch [60.0 40.0]
          :scale-margin 30.0
          :scale-pick-radius 15.0
          :curve-padding 25.0
          :spacing 8.0
          :padding 8.0
          :row-height 26.0
          :readout-gap 12.0
          :settings-gap 15.0
          :actions-gap 10.0
          :box-class ["visual-editor"]
          :translate-box-class ["card"]
          :hints? true
          :readouts-beside? false
          :short-labels? false
          :wrap-rows? false
          :titles? true
          :one-scroll? false
          :strip-readouts? true
          :canvas-labels? true}
   :compact {:square compact-side
             :hue-strip [264.0 54.0]
             :hue-shift-strip [264.0 76.0]
             :keyframe-timeline [264.0 52.0]
             :swatch [32.0 32.0]
             :scale-margin (scaled 30.0)
             :scale-pick-radius 9.0
             :curve-padding (scaled 25.0)
             :spacing 4.0
             :padding 4.0
             :row-height 20.0
             :readout-gap 4.0
             :settings-gap 4.0
             :actions-gap 4.0
             :box-class ["visual-editor" "visual-editor-compact"]
             :translate-box-class ["visual-editor" "visual-editor-compact"]
             :hints? false
             :readouts-beside? true
             :short-labels? true
             :wrap-rows? true
             :titles? false
             :one-scroll? true
             :strip-readouts? false
             :canvas-labels? false}})

(defn dims
  "The sizes, layout gaps and chrome flags of size (:compact for nil), as listed in
   docs/VISUAL_EDITORS.md; throws for any other size."
  [size]
  (case size
    (nil :compact) (:compact by-size)
    :full (:full by-size)))
