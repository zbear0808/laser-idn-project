(ns laser-show.views.components.visual-editors.sizing
  "How big a visual editor draws, by the :size its host gives. :compact, the
   size for no :size, fits the tight hosts: a timeline card, the chain
   editors' parameter panes, the projectors tab. :full is only for a host
   whose full editor shows without scrolling at its default size (the
   pattern window). The table holds each size's canvas sizes, the margins
   inside them, the gaps and padding between an editor's rows, its box's
   CSS classes, and the flags for the chrome each size shows (dims). The
   editors' own drawing (handle radii, fonts, the colours) is in each
   canvas's namespace, the same at both sizes.")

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
  "The sizes and chrome of size, :compact for nil.
   Canvases, px:
   - :square, the side of a 2D canvas (translate, corner pin, rotation,
     scale, RGB curves); :hue-strip, :hue-shift-strip, :keyframe-timeline,
     [width height] of those; :swatch, [width height] of Set Color's swatch
   - :scale-margin, the Scale canvas's margin around its reach, and
     :curve-padding, the curves' inset: compact's are full's scaled with
     the side, so a drag maps a fraction of the canvas to the same value.
     :scale-pick-radius, how near a press picks a Scale handle: compact's
     isn't scaled under the 8 px a hovered handle is drawn
   Layout, px: :spacing between an editor's rows and :padding around them;
   :row-height, the least height of a row of the zone pattern's rows;
   :readout-gap between readouts in a row and before Set Color's swatch;
   :settings-gap and :actions-gap between the keyframe panel's settings
   and actions; :box-class and :translate-box-class, the editor box's CSS
   classes (\"visual-editor-compact\" marks a compact editor and has no rule).
   Flags:
   - :hints?, the hint line over a canvas (without it, the hint is the
     canvas's tooltip)
   - :readouts-beside?, readouts and buttons in a column beside a canvas
     (2D canvases, the dial's ∿ header, Set Color's picker) instead of rows
     under it
   - :short-labels?, \"Reset\", \"Uniform\" and \"Keyframes\" for \"Reset to
     Defaults\", \"Uniform Scale\" and \"Enable\"
   - :wrap-rows?, the keyframe panel's settings and actions wrap
   - :titles?, the PARAMETERS title, the keyframe panel's header label and
     the \"Edit Mode:\" label
   - :one-scroll?, the keyframe panel in the same scroll pane as the
     parameters
   - :strip-readouts?, the value under a hue strip, which the strip also
     draws (a modulated value says so at either size)
   - :canvas-labels?, the labels a canvas draws in its margins: the dial's
     degrees, the curves' axis values
   Throws for any other size."
  [size]
  (case size
    (nil :compact) (:compact by-size)
    :full (:full by-size)))
