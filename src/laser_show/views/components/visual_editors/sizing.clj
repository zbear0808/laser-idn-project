(ns laser-show.views.components.visual-editors.sizing
  "How big a visual editor draws, by the :size its host gives. :compact, the
   size for no :size, fits the tight hosts: a timeline card, the chain
   editors' parameter panes, the projectors tab. :full is only for a host
   whose full editor shows without scrolling at its default size (the
   pattern window). Every size's canvases, spacing and the chrome it shows
   are here and nowhere else; their CSS classes are in css.visual-editors.")

(def ^:private by-size
  {:full {:square 280.0
          :hue-strip [420.0 60.0]
          :hue-shift-strip [420.0 100.0]
          :keyframe-timeline [450.0 60.0]
          :swatch [60.0 40.0]
          :spacing 8.0
          :padding 8.0
          :box-class "visual-editor-padded"
          :hints? true
          :side-by-side? false
          :strip-readouts? true
          :section-headers? true}
   :compact {:square 124.0
             :hue-strip [264.0 54.0]
             :hue-shift-strip [264.0 76.0]
             :keyframe-timeline [264.0 48.0]
             :swatch [32.0 32.0]
             :spacing 4.0
             :padding 4.0
             :box-class "visual-editor-compact"
             :hints? false
             :side-by-side? true
             :strip-readouts? false
             :section-headers? false}})

(defn dims
  "The drawing sizes and chrome of size, :compact for nil:
   - :square, the side of a 2D canvas (translate, corner pin, rotation,
     scale, RGB curves)
   - :hue-strip, :hue-shift-strip, :keyframe-timeline, [width height] of
     those canvases; :swatch, [width height] of Set Color's swatch
   - :spacing between an editor's rows, :padding around them, :box-class
     its container's CSS class
   - :hints?, the hint line over a canvas; :side-by-side?, readouts and
     buttons beside a 2D canvas instead of under it; :strip-readouts?, the
     value under a hue strip, which the strip also draws; :section-headers?,
     the editor's PARAMETERS title and KEYFRAME ANIMATION header
   Throws for any other size."
  [size]
  (case size
    (nil :compact) (:compact by-size)
    :full (:full by-size)))
