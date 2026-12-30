(ns laser-show.views.components.visual-editors.timeline.draw
  "How the timeline draws a lane's items on a canvas: clips, marks, recorded BLACKOUTs,
   overlaps, outlines, folder bars and the automation lanes. The lane canvas and the
   record overlay both draw with these, so a recorded item looks the same before its
   pass is written and after."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.param-curves :as curves]
            [laser-show.animation.presets :as presets]
            [laser-show.common.text :as phrases]
            [laser-show.css.canvas :as cc]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.waves :as waves]
            [laser-show.views.components.visual-editors.gradient-cache :as gradient-cache])
  (:import [javafx.scene.canvas GraphicsContext]
           [javafx.scene.paint Color CycleMethod LinearGradient Paint Stop]
           [javafx.scene.text TextAlignment]))

(defn crisp
  "Pixel-snap a coordinate so 1 px lines are sharp."
  ^double [x]
  (+ (Math/floor (double x)) 0.5))

(defn- clip-label [clip]
  (or (phrases/own-name clip)
      (presets/item-name clip)
      (some-> (:preset-id clip) name)
      ""))

(defn clip-bounds
  "The rectangle to clip to for x, y, w, h: [x y w h] on whole pixels with nothing left
   of or above the canvas, or nil when empty. JavaFX clips only such a rectangle
   directly; for any other it blends a mask as large as the canvas at every draw."
  [x y w h]
  (let [x0 (max 0.0 (Math/rint (double x)))
        y0 (max 0.0 (Math/rint (double y)))
        x1 (Math/rint (+ (double x) (double w)))
        y1 (Math/rint (+ (double y) (double h)))]
    (when (and (< x0 x1) (< y0 y1))
      [x0 y0 (- x1 x0) (- y1 y0)])))

(defn clipped!
  "Calls f, its drawing clipped to clip-bounds of x, y, w, h; not at all when that is nil."
  [^GraphicsContext gc x y w h f]
  (when-let [[x y w h] (clip-bounds x y w h)]
    (.save gc)
    (try
      (.beginPath gc)
      (.rect gc x y w h)
      (.clip gc)
      (f)
      (finally (.restore gc)))))

(defn- draw-hatch!
  [^GraphicsContext gc x y w h]
  (clipped! gc x y w h
            (fn []
              (.setStroke gc cc/tl-hatch)
              (.setLineWidth gc 1.0)
              (loop [i (- (double x) (double h))]
                (when (< i (+ x w))
                  (.strokeLine gc i (+ y h) (+ i h) y)
                  (recur (+ i 6.0)))))))

(defn- draw-outline!
  [^GraphicsContext gc x y w h {:keys [selected? hover?]}]
  (cond
    selected? (do (.setStroke gc cc/tl-selection)
                  (.setLineWidth gc 2.0)
                  (.strokeRect gc (+ x 1) (+ y 1) (- w 2) (- h 2)))
    hover? (do (.setStroke gc cc/tl-hover)
               (.setLineWidth gc 1.0)
               (.strokeRect gc (crisp x) (crisp y) (dec w) (dec h)))))

(defn- draw-disclosure!
  [^GraphicsContext gc x y open?]
  (let [x (double x)
        y (double y)
        [xs ys] (if open?
                  [[(- x 3.5) (+ x 3.5) x] [(- y 2.0) (- y 2.0) (+ y 3.0)]]
                  [[(- x 2.0) (- x 2.0) (+ x 3.0)] [(- y 3.5) (+ y 3.5) y]])]
    (.fillPolygon gc (double-array xs) (double-array ys) 3)))

(defn draw-clip!
  "A clip's body, its title strip with a ▸ that opens its effects, its comp regions bright, its name; before
   its origin hollow; over a fader's span as it records, its curve."
  [^GraphicsContext gc view r clip {:keys [dimmed? color audience? regions open?] :as opts}]
  (let [[x y w h] (layout/clip-rect view r clip)
        ^Color base (if color (cc/color color) cc/tl-text-muted)
        body (cc/with-alpha base (if dimmed? 0.25 0.55))
        body (if (:selected? opts) (.brighter body) body)
        title-fill (cc/with-alpha base (if dimmed? 0.40 0.90))
        title-fill (if (:selected? opts) (.brighter title-fill) title-fill)
        bright (cc/with-alpha base 0.75)
        top (if dimmed? (cc/with-alpha base 0.45) base)
        title-h (double (min (double (:title-h layout/metrics)) (double h)))
        light-clip? (not (contains? takes/no-own-light-types (:type clip)))
        offset (takes/clip-offset clip)
        disclosure-x (layout/disclosure-x view r clip)
        label-x (if disclosure-x (+ (double disclosure-x) (double (:disclosure-px layout/metrics))) (+ x 6))
        hollow-w (if (neg? offset) (min (double w) (* (- offset) (double (:zoom view)))) 0.0)]
    (if light-clip?
      (do (.setFill gc title-fill)
          (.fillRect gc (+ x hollow-w) y (- w hollow-w) title-h)
          (.setFill gc body)
          (.fillRect gc (+ x hollow-w) (+ y title-h) (- w hollow-w) (max 0.0 (- h title-h))))
      (do (.setFill gc body)
          (.fillRect gc (+ x hollow-w) y (- w hollow-w) h)))
    (when (pos? hollow-w)
      (.setStroke gc top)
      (.setLineWidth gc 1.0)
      (.setLineDashes gc (double-array [3.0 3.0]))
      (.strokeRect gc (crisp x) (crisp y) (dec hollow-w) (dec h))
      (.setLineDashes gc (double-array 0)))
    (doseq [[a b] regions
            :let [x0 (max (double x) (layout/beat->x view a))
                  x1 (min (+ (double x) (double w)) (layout/beat->x view b))]
            :when (> x1 x0)]
      (.setFill gc bright)
      (.fillRect gc x0 y (- x1 x0) h)
      (.setFill gc cc/tl-comp-highlight)
      (.fillRect gc x0 (- (+ y h) 2) (- x1 x0) 2))
    (when-not light-clip?
      (.setFill gc top)
      (.fillRect gc x y w 2))
    (when (= :automation (:type clip))
      (let [pts (layout/automation-points view r clip)]
        (when (seq pts)
          (.setStroke gc cc/tl-curve)
          (.setLineWidth gc 1.5)
          (.strokePolyline gc (double-array (map first pts)) (double-array (map second pts)) (count pts)))))
    (when (> w 24)
      (let [label-y (if light-clip? (+ y title-h -3.0) (+ y (/ h 2.0) 4))
            label-bg (if light-clip? title-fill body)]
        (clipped! gc (+ x 4) y (- w 8) h
                  (fn []
                    (.setFont gc cc/tl-font-clip)
                    (.setTextAlign gc TextAlignment/LEFT)
                    (.setFill gc (cond
                                   dimmed? cc/tl-text-muted
                                   (< (cc/luminance label-bg) 0.5) cc/tl-text-light
                                   :else cc/tl-text-dark))
                    (.fillText gc (clip-label clip) label-x label-y)
                    (when disclosure-x
                      (draw-disclosure! gc (+ (double disclosure-x) 5.0) (+ y (/ title-h 2.0)) open?))
                    (when-let [n (not-empty (:effects clip))]
                      (.setFont gc cc/tl-font-small)
                      (.setTextAlign gc TextAlignment/RIGHT)
                      (.fillText gc (str "fx " (count n)) (+ x w -6) label-y))))))
    (when audience?
      (.setFill gc cc/tl-record-mark)
      (.fillPolygon gc (double-array [(+ x w -10) (+ x w) (+ x w)]) (double-array [y y (+ y 10)]) 3))
    (draw-outline! gc x y w h opts)))

(def ^:private summary-muted
  (cc/with-alpha cc/tl-text-muted 0.45))

(defn summary-color
  "The fill of a folder's summary bar for an item on a track coloured hex
   (layout/track-colors'; nil: none): the track's colour at 45 %."
  ^Color [hex]
  (if hex (cc/color hex 0.45) summary-muted))

(defn draw-summary-bar!
  "item's bar on folder row r (its summary of the items inside), in fill
   (summary-color's)."
  [^GraphicsContext gc view r item ^Color fill]
  (let [[x y w h] (layout/clip-rect view r item)]
    (.setFill gc fill)
    (.fillRect gc (double x) (double y) (double w) (double h))))

(defn draw-mark!
  "A press: a tick at its start."
  [^GraphicsContext gc view r item {:keys [dimmed? color] :as opts}]
  (let [[x y w h] (layout/mark-rect view r item)]
    (.setFill gc (cc/with-alpha (if color (cc/color color) cc/tl-text-muted) (if dimmed? 0.45 1.0)))
    (.fillRect gc x y w h)
    (.setFill gc cc/tl-mark)
    (.fillRect gc (+ x (/ (double w) 2.0) -0.5) y 1.0 h)
    (draw-outline! gc x y w h opts)))

(defn draw-blackout!
  "A recorded BLACKOUT: a dark band over its window."
  [^GraphicsContext gc view r item opts]
  (let [[x y w h] (layout/clip-rect view r item)]
    (.setFill gc cc/tl-blackout)
    (.fillRect gc x y w h)
    (.setStroke gc cc/tl-mark)
    (.setLineWidth gc 1.0)
    (.strokeRect gc (crisp x) (crisp y) (dec w) (dec h))
    (draw-outline! gc x y w h opts)))

(defn draw-note!
  "A MIDI note's placeholder: a dashed outline in its track's colour, nearly
   empty, and its name."
  [^GraphicsContext gc view r item {:keys [dimmed? color] :as opts}]
  (let [[x y w h] (layout/clip-rect view r item)
        ^Color base (if color (cc/color color) cc/tl-text-muted)
        ink (cc/with-alpha base (if dimmed? 0.45 1.0))]
    (.setFill gc (cc/with-alpha base (if (:selected? opts) 0.30 0.12)))
    (.fillRect gc x y w h)
    (.setStroke gc ink)
    (.setLineWidth gc 1.0)
    (.setLineDashes gc (double-array [3.0 3.0]))
    (.strokeRect gc (crisp x) (crisp y) (dec w) (dec h))
    (.setLineDashes gc (double-array 0))
    (when (> w 24)
      (clipped! gc (+ x 4) y (- w 8) h
                (fn []
                  (.setFont gc cc/tl-font-small)
                  (.setTextAlign gc TextAlignment/LEFT)
                  (.setFill gc ink)
                  (.fillText gc (clip-label item) (+ x 6) (+ y (/ h 2.0) 4)))))
    (draw-outline! gc x y w h opts)))

(defn draw-overlaps!
  "Hatch spans where clips on the same track row overlap (they all play).
   A press sits on the clip it started, a curve or a blackout over the
   light: their overlaps aren't two clips playing at once."
  [^GraphicsContext gc view r clips]
  (let [clips (remove #(contains? takes/no-own-light-types (:type %)) clips)
        spans (->> clips
                   (keep (fn [c] (when-let [e (model/clip-end c)] [(double (model/clip-start c)) e])))
                   (sort-by first)
                   vec)
        [_ y _ h] (when (seq clips) (layout/clip-rect view r (first clips)))]
    (doseq [i (range (count spans))
            j (range (inc i) (count spans))
            :let [[s1 e1] (spans i) [s2 e2] (spans j)
                  s (max s1 s2) e (min e1 e2)]
            :when (< s e)]
      (let [x0 (layout/beat->x view s) x1 (layout/beat->x view e)]
        (draw-hatch! gc x0 y (- x1 x0) h)))))

(defn draw-grid!
  "The vertical lines of ticks (layout/grid-ticks) under the ruler, on a canvas
   width × height; sub-beat lines only where they are 12 px apart."
  [^GraphicsContext gc ticks width height]
  (let [ruler-h (:ruler-h layout/metrics)
        sub-wide? (let [subs (filter #(= :sub (:kind %)) ticks)]
                    (or (< (count subs) 2)
                        (>= (- (double (:x (second subs))) (double (:x (first subs)))) 12.0)))]
    (.setLineWidth gc 1.0)
    (doseq [{:keys [x kind]} ticks
            :when (and (<= 0 x width) (or (not= kind :sub) sub-wide?))]
      (.setStroke gc (case kind :bar cc/tl-grid-bar :beat cc/tl-grid-beat cc/tl-grid-sub))
      (.strokeLine gc (crisp x) ruler-h (crisp x) height))))

(defn draw-ruler!
  "The ruler across width: ticks and their labels, one with :right? to the left of
   its tick, and the loop brace {:span [from to] :on?} in beats, nil for none."
  [^GraphicsContext gc view ticks width brace]
  (let [ruler-h (:ruler-h layout/metrics)
        [band-y band-h] (layout/loop-band-y)]
    (.setFill gc cc/tl-ruler-bg)
    (.fillRect gc 0 0 width ruler-h)
    (.setLineWidth gc 1.0)
    (doseq [{:keys [x kind label right?]} ticks :when (<= -40 x width)]
      (.setStroke gc (case kind :bar cc/tl-grid-bar :beat cc/tl-grid-beat cc/tl-grid-sub))
      (let [tick (case kind :bar (- ruler-h 4) :beat 8 4)]
        (.strokeLine gc (crisp x) (- band-y tick) (crisp x) band-y))
      (when label
        (.setTextAlign gc (if right? TextAlignment/RIGHT TextAlignment/LEFT))
        (let [label-x (if right? (- x 3) (+ x 3))]
          (if (= kind :bar)
            (do (.setFont gc cc/tl-font-ruler) (.setFill gc cc/tl-ruler-text) (.fillText gc label label-x 13))
            (do (.setFont gc cc/tl-font-small) (.setFill gc cc/tl-ruler-text-dim) (.fillText gc label label-x 25))))))
    (when-let [{[ls le] :span :keys [on?]} brace]
      (let [x (layout/beat->x view ls)
            w (* (- (double le) (double ls)) (double (:zoom view)))]
        (.setFill gc (if on? cc/tl-loop-on cc/tl-loop-off))
        (.fillRect gc x band-y w band-h)
        (.setFill gc (if on? cc/tl-selection cc/tl-ruler-text-dim))
        (.fillRect gc x band-y 2 band-h)
        (.fillRect gc (- (+ x w) 2) band-y 2 band-h)))
    (.setStroke gc cc/tl-grid-beat)
    (.strokeLine gc 0 (- ruler-h 0.5) width (- ruler-h 0.5))))

(defn draw-playhead!
  "The playhead at beat: its triangle on the ruler and its line down to
   height; nothing where that is off a canvas width wide."
  [^GraphicsContext gc view beat width height]
  (let [x (double (layout/beat->x view beat))
        ruler-h (double (:ruler-h layout/metrics))
        top (- ruler-h 10.0)]
    (when (<= 0.0 x (double width))
      (.setStroke gc cc/tl-playhead)
      (.setLineWidth gc 2.0)
      (.strokeLine gc x top x (double height))
      (.setFill gc cc/tl-playhead)
      (.fillPolygon gc (double-array [(- x 5.0) (+ x 5.0) x]) (double-array [top top ruler-h]) 3))))

(defn- polyline!
  [^GraphicsContext gc xys]
  (when (seq xys)
    (.strokePolyline gc (double-array (map first xys)) (double-array (map second xys)) (count xys))))

(def ^:private ^:const tint-stops 24)

(def ^:private ^:const dim-alpha 0.35)

(defn- tint-color
  ^Color [spec v alpha]
  (when-let [[r g b] (curves/tint spec v)]
    (Color/color r g b alpha)))

(defn curve-paint
  "What a curve of the parameter spec describes is stroked with, its value 0 at canvas
   y-lo and 1 at y-hi: its tint at each height, or the curve's colour; see-through with
   dim?."
  ^Paint [spec y-lo y-hi dim?]
  (if (:tint spec)
    (let [alpha (if dim? dim-alpha 1.0)]
      (LinearGradient. 0.0 (double y-lo) 0.0 (double y-hi) false CycleMethod/NO_CYCLE
                       ^java.util.List (mapv (fn [i]
                                               (let [v (/ (double i) (double tint-stops))]
                                                 (Stop. v (tint-color spec v alpha))))
                                             (range (inc tint-stops)))))
    (if dim? cc/tl-curve-dim cc/tl-curve)))

(defn- row-paint
  ^Paint [view row dim?]
  (curve-paint (:spec row) (layout/value-y view row 0.0) (layout/value-y view row 1.0) dim?))

(defn- tint-width
  ^double [spec ^double width]
  (if (:tint spec) (+ width 0.5) width))

(defn draw-point-handles!
  "A curve's points at canvas xys: white squares ringed in the curve's colour, or, where
   spec has a tint, squares of it at each of values, ringed white."
  [^GraphicsContext gc xys spec values]
  (let [tinted? (some? (:tint spec))]
    (.setFill gc cc/tl-auto-point)
    (.setStroke gc (if tinted? cc/tl-auto-point cc/tl-curve))
    (.setLineWidth gc 1.0)
    (doseq [[[x y] v] (map vector xys values)]
      (when tinted? (.setFill gc (tint-color spec v 1.0)))
      (.fillRect gc (- (double x) 3.0) (- (double y) 3.0) 6.0 6.0)
      (.strokeRect gc (- (double x) 3.0) (- (double y) 3.0) 6.0 6.0))))

(defn- held-line
  [view row origin pts x0 x1]
  (let [xys (layout/curve-line view row origin pts)
        [first-x y0] (first xys)
        [last-x y1] (peek xys)]
    (-> [[(min (double x0) (double first-x)) y0]]
        (into xys)
        (conj [(max (double x1) (double last-x)) y1]))))

(def ^:private ^:const point-reach
  4.0)

(defn draw-selection-band!
  "A time selection's band, [x0 x1] (layout/selection-band's), across
   automation row row, its edges marked."
  [^GraphicsContext gc view row [x0 x1]]
  (let [y (layout/row-y view row)
        h (double (:h row))
        x0 (double x0)
        x1 (double x1)]
    (.setFill gc cc/tl-auto-selection)
    (.fillRect gc x0 y (- x1 x0) h)
    (.setStroke gc cc/tl-marquee-stroke)
    (.setLineWidth gc 1.0)
    (.strokeLine gc (crisp x0) y (crisp x0) (+ y h))
    (.strokeLine gc (crisp x1) y (crisp x1) (+ y h))))

(defn draw-lane-back!
  "Automation row row's ground across width: grey and hatched outside its
   :lit span, lit inside, darker while it is :off?."
  [^GraphicsContext gc view row width]
  (let [y (layout/row-y view row)
        h (double (:h row))
        [ls le] (:lit row)
        x0 (max 0.0 (layout/beat->x view ls))
        x1 (min (double width) (layout/beat->x view le))]
    (.setFill gc cc/tl-take-lane)
    (.fillRect gc 0 y width h)
    (.setFill gc cc/tl-auto-grey)
    (.fillRect gc 0 y width h)
    (draw-hatch! gc 0 y x0 h)
    (draw-hatch! gc x1 y (- (double width) x1) h)
    (.setFill gc cc/tl-auto-lit)
    (.fillRect gc x0 y (- x1 x0) h)
    (when (:off? row)
      (.setFill gc cc/tl-auto-off)
      (.fillRect gc x0 y (- x1 x0) h))))

(defn draw-lane-edges!
  "The edges of automation row row's :lit span that are in view."
  [^GraphicsContext gc view row width]
  (let [y (layout/row-y view row)
        h (double (:h row))]
    (.setStroke gc cc/tl-auto-edge)
    (.setLineWidth gc 1.0)
    (doseq [x (layout/lit-edges view row width)]
      (.strokeLine gc (crisp x) y (crisp x) (+ y h)))))

(defn draw-lane-curve!
  "The curve of points (at least one) on automation row row, held past its
   ends, in curve-paint of its :spec: bright inside the :lit span, dim outside, all dim
   with :faint? in row, dashed and grey while it is :off?."
  [^GraphicsContext gc view row points width]
  (let [y (layout/row-y view row)
        h (double (:h row))
        [ls le] (:lit row)
        x0 (max 0.0 (layout/beat->x view ls))
        x1 (min (double width) (layout/beat->x view le))
        {:keys [off? faint? origin]} row
        line (held-line view row origin points 0.0 width)]
    (.setLineWidth gc (if faint? 1.0 (tint-width (:spec row) 1.5)))
    (.setStroke gc (if off? cc/tl-curve-dim (row-paint view row true)))
    (when off? (.setLineDashes gc (double-array [4.0 3.0])))
    (if faint?
      (clipped! gc x0 y (- x1 x0) h #(polyline! gc line))
      (do (polyline! gc line)
          (clipped! gc x0 y (- x1 x0) h #(do (.setStroke gc (if off? cc/tl-auto-off-curve (row-paint view row false))) (polyline! gc line)))))
    (.setLineDashes gc (double-array 0))))

(defn draw-envelope-row!
  "A clip envelope's row across width: grey and hatched outside its clip, lit inside,
   the envelope dim outside; a dashed line at the parameter's value with none yet;
   dimmed while :off?. band (or nil) goes under it."
  [^GraphicsContext gc view row width band]
  (let [[ls le] (:lit row)
        x0 (max 0.0 (layout/beat->x view ls))
        x1 (min (double width) (layout/beat->x view le))
        {:keys [points origin]} row]
    (draw-lane-back! gc view row width)
    (when band (draw-selection-band! gc view row band))
    (draw-lane-edges! gc view row width)
    (if (empty? points)
      (let [vy (layout/value-y view row (:static row))]
        (.setLineWidth gc (tint-width (:spec row) 1.5))
        (.setStroke gc (row-paint view row false))
        (.setLineDashes gc (double-array [4.0 3.0]))
        (.strokeLine gc x0 vy x1 vy)
        (.setLineDashes gc (double-array 0)))
      (let [[from to] (if (:off? row)
                        [0 (count points)]
                        (layout/points-across view origin points (- point-reach) (+ (double width) point-reach)))
            points (subvec points from to)]
        (draw-lane-curve! gc view row points width)
        (let [{shown true hidden false} (group-by #(layout/shown-point? row %) points)]
          (.setFill gc cc/tl-curve-dim)
          (doseq [[x py] (layout/envelope-points view row origin hidden)]
            (.fillOval gc (- (double x) 2.0) (- (double py) 2.0) 4.0 4.0))
          (draw-point-handles! gc (layout/envelope-points view row origin shown) (when-not (:off? row) (:spec row)) (map second shown)))))))

(defn- draw-diamond!
  [^GraphicsContext gc x y r picked?]
  (let [x (double x) y (double y) r (double (if picked? (+ 1.5 (double r)) r))
        xs (double-array [(- x r) x (+ x r) x])
        ys (double-array [y (- y r) y (+ y r)])]
    (.setFill gc (if picked? cc/tl-curve cc/tl-auto-point))
    (.setStroke gc (if picked? cc/tl-auto-point cc/tl-curve))
    (.setLineWidth gc 1.0)
    (.fillPolygon gc xs ys 4)
    (.strokePolygon gc xs ys 4)))

(defn draw-swatch!
  "A keyframe's colour rgb, [r g b], at canvas x, y: a dot of it, ringed to show on any
   colour, the ring the curve's colour when selected?; larger when large?."
  [^GraphicsContext gc x y rgb {:keys [selected? large?]}]
  (let [[r g b] rgb
        size (if large? 7.0 5.0)
        dot (fn [ink radius]
              (let [radius (double radius)]
                (.setFill gc ink)
                (.fillOval gc (- (double x) radius) (- (double y) radius) (* 2.0 radius) (* 2.0 radius))))]
    (dot cc/tl-text-dark (+ size 3.0))
    (dot (if selected? cc/tl-curve cc/tl-auto-point) (+ size 2.0))
    (dot (Color/color r g b) size)))

(def ^:private ^:const colour-inset 5.0)

(defn draw-colours!
  "The colour keyframe animation config of an effect with parameters specs plays over
   one period, a band across row, the period from canvas x to x + w."
  [^GraphicsContext gc view row config specs x w]
  (gradient-cache/draw-gradient-strip! gc (gradient-cache/keyframe-gradient config specs w)
                                       x (+ (double (layout/row-y view row)) colour-inset)
                                       w (- (double (:h row)) (* 2.0 colour-inset))))

(def ^:private ^:const least-loop-px 4.0)

(defn- draw-pose-colours!
  [^GraphicsContext gc view row fx x0 x1]
  (let [{:keys [keyframe-modulator effect-id]} fx
        specs (:parameters (effects/get-effect effect-id))
        zoom (double (:zoom view))
        origin (double (:origin row))
        x-of (fn ^double [own] (double (layout/beat->x view (+ origin (double own)))))
        own-at (fn [x] (- (double (layout/x->beat view x)) origin))
        hold (fn [from to position]
               (when (< (double from) (double to))
                 (let [[r g b] (kf/colour-at keyframe-modulator specs position)]
                   (.setFill gc (Color/color r g b))
                   (.fillRect gc from (+ (double (layout/row-y view row)) colour-inset)
                              (- (double to) (double from)) (- (double (:h row)) (* 2.0 colour-inset))))))]
    (when-not (poses/loops? fx)
      (hold x0 (x-of 0) 0.0)
      (hold (x-of (poses/period fx)) x1 1.0))
    (when (< (double x0) (double x1))
      (doseq [[start length] (poses/loop-spans fx [(own-at x0) (own-at x1)] (/ least-loop-px zoom))]
        (draw-colours! gc view row keyframe-modulator specs (x-of start) (* zoom (double length)))))))

(defn draw-pose-row!
  "A clip effect's pose lane across width: a stem and a diamond a pose, joined in a line or on
   the parameter's curve, or a swatch on the colours they play (:colour-of row), a dot where a
   loop repeats one, those picked larger; swept [from to] (show beats, or nil) under them."
  [^GraphicsContext gc view row picked swept width]
  (let [y (double (layout/row-y view row))
        h (double (:h row))
        middle (+ y (/ h 2.0))
        [ls le] (:lit row)
        {again true once false} (group-by :again? (:marks row))
        x-of (fn ^double [mark] (double (first (layout/pose-xy view row mark))))
        near? (fn [mark] (<= -8.0 (x-of mark) (+ (double width) 8.0)))
        fx (:colour-of row)
        colour (when fx
                 (let [specs (:parameters (effects/get-effect (:effect-id fx)))
                       keyframes (:keyframes (:keyframe-modulator fx))]
                   (fn [pose] (kf/shown-colour (:params (nth keyframes pose)) specs))))
        x0 (max 0.0 (double (layout/beat->x view ls)))
        x1 (min (double width) (double (layout/beat->x view le)))]
    (draw-lane-back! gc view row width)
    (when fx
      (clipped! gc x0 y (- x1 x0) h #(draw-pose-colours! gc view row fx x0 x1)))
    (when-let [[a b] swept]
      (draw-selection-band! gc view row [(layout/beat->x view a) (layout/beat->x view b)]))
    (draw-lane-edges! gc view row width)
    (clipped! gc x0 y (- x1 x0) h
              (fn []
                (cond
                  fx nil
                  (:spec row) (draw-lane-curve! gc view row (:points row) width)
                  (next (:marks row)) (do (.setStroke gc cc/tl-curve-dim)
                                          (.setLineWidth gc 1.5)
                                          (.strokeLine gc (x-of (first (:marks row))) middle (x-of (peek (:marks row))) middle)))
                (.setFont gc cc/tl-font-small)
                (.setTextAlign gc TextAlignment/LEFT)
                (.setFill gc cc/tl-ghost-text)
                (when (empty? (:marks row))
                  (.fillText gc "Double-click to add a pose" (+ x0 8.0) (+ middle 4.0)))))
    (doseq [mark again :when (near? mark)
            :let [[x py] (layout/pose-xy view row mark)]]
      (when fx
        (.setFill gc cc/tl-text-dark)
        (.fillOval gc (- (double x) 4.0) (- (double py) 4.0) 8.0 8.0))
      (.setFill gc (if fx cc/tl-auto-point cc/tl-curve))
      (.fillOval gc (- (double x) 2.5) (- (double py) 2.5) 5.0 5.0))
    (doseq [{:keys [pose] :as mark} once :when (near? mark)
            :let [[x py] (layout/pose-xy view row mark)
                  picked? (contains? picked pose)]]
      (.setStroke gc (if picked? cc/tl-auto-point cc/tl-grid-bar))
      (.setLineWidth gc 1.0)
      (.strokeLine gc (crisp x) y (crisp x) (+ y h))
      (if colour
        (draw-swatch! gc x py (colour pose) {:selected? picked? :large? picked?})
        (draw-diamond! gc x py 4.5 picked?)))))

(def ^:private ^:const most-waves-kept 128)

(defonce ^:private waves-drawn
  (atom {}))

(defn- wave-points
  [wave view origin bpm x0 x1]
  (let [k [wave (:zoom view) (:scroll-beat view) origin bpm x0 x1]]
    (or (get @waves-drawn k)
        (let [value (waves/player wave bpm)
              pts (into []
                        (keep (fn [x]
                                (let [x (min (double x) (double x1))]
                                  (when-let [v (value (- (double (layout/x->beat view x)) (double origin)))]
                                    [x v]))))
                        (range x0 (+ (double x1) 2.0) 2.0))]
          (swap! waves-drawn #(assoc (if (< (count %) (long most-waves-kept)) % {}) k pts))
          pts))))

(defn- draw-wave!
  [^GraphicsContext gc view {:keys [lo hi band? spread? spec] :as wave} origin bpm y-of x0 x1]
  (let [top (double (y-of hi))
        bottom (double (y-of lo))
        cycle (waves/cycle-beats wave bpm)
        dense? (and cycle (< (* (double cycle) (double (:zoom view))) 8.0))]
    (when (or band? spread? dense?)
      (.setFill gc cc/tl-auto-selection)
      (.fillRect gc x0 top (- (double x1) (double x0)) (max 1.0 (- bottom top))))
    (when-not (or band? dense?)
      (.setStroke gc (curve-paint spec (y-of 0.0) (y-of 1.0) false))
      (.setLineWidth gc (tint-width spec 1.0))
      (polyline! gc (mapv (fn [[x v]] [x (y-of v)]) (wave-points wave view origin bpm x0 x1))))))

(defn draw-wave-row!
  "A clip effect's wave lane across width at tempo bpm: what it plays over the clip, or a
   band between its ends where that isn't known, and why."
  [^GraphicsContext gc view row width bpm]
  (let [y (double (layout/row-y view row))
        h (double (:h row))
        [ls le] (:lit row)
        x0 (max 0.0 (double (layout/beat->x view ls)))
        x1 (min (double width) (double (layout/beat->x view le)))
        {:keys [note] :as wave} (:wave row)]
    (draw-lane-back! gc view row width)
    (draw-lane-edges! gc view row width)
    (clipped! gc x0 y (- x1 x0) h
              (fn []
                (draw-wave! gc view wave (:origin row) bpm #(layout/value-y view row %) x0 x1)
                (when note
                  (.setFont gc cc/tl-font-small)
                  (.setTextAlign gc TextAlignment/LEFT)
                  (.setFill gc cc/tl-text-light)
                  (.fillText gc note (+ x0 8.0) (+ y 13.0)))))))

(defn draw-effect-row!
  "A clip effect's row across width: a bar over the clip while the effect is on, its
   curves, waves (at tempo bpm) and poses small in it, or only an outline while it is off."
  [^GraphicsContext gc view row width bpm]
  (let [y (double (layout/row-y view row))
        h (double (:h row))
        [ls le] (:lit row)
        x0 (max -2.0 (double (layout/beat->x view ls)))
        x1 (min (+ 2.0 (double width)) (double (layout/beat->x view le)))
        ^Color base (if (:color row) (cc/color (:color row)) cc/tl-text-muted)
        reach (double width)]
    (.setFill gc cc/tl-take-lane)
    (.fillRect gc 0 y width h)
    (when (< x0 x1)
      (when (:on? row)
        (.setFill gc (cc/with-alpha base (if (:group? row) 0.16 0.32)))
        (.fillRect gc x0 (+ y 3.0) (- x1 x0) (- h 6.0)))
      (.setStroke gc (cc/with-alpha base (if (:on? row) 0.7 0.35)))
      (.setLineWidth gc 1.0)
      (.strokeRect gc (crisp x0) (crisp (+ y 3.0)) (- x1 x0 1.0) (- h 7.0))
      (when (:on? row)
        (let [from (max 0.0 x0)
              to (min reach x1)]
          (clipped! gc from y (- to from) h
                    #(doseq [wave (:waves row)]
                       (draw-wave! gc view wave (:origin row) bpm (fn [v] (layout/value-y view row v)) from to))))
        (clipped! gc (max 0.0 x0) y (- (min reach x1) (max 0.0 x0)) h
                  #(doseq [[spec pts] (:curves row)
                           :let [[from to] (layout/points-across view (:origin row) pts 0.0 reach)]]
                     (.setStroke gc (row-paint view (assoc row :spec spec) false))
                     (.setLineWidth gc (tint-width spec 1.0))
                     (polyline! gc (held-line view row (:origin row) (subvec pts from to) 0.0 reach))))
        (doseq [{own :beat} (:pose-marks row)
                :let [x (double (layout/beat->x view (+ (double (:origin row)) (double own))))]
                :when (<= (max 0.0 x0) x (min reach x1))]
          (draw-diamond! gc x (+ y (/ h 2.0)) 3.0 false))))))

(defn draw-selected-point!
  "The selected point of a curve at canvas xy: larger, filled in the curve's colour."
  [^GraphicsContext gc [x y]]
  (.setFill gc cc/tl-curve)
  (.setStroke gc cc/tl-auto-point)
  (.setLineWidth gc 1.5)
  (.fillRect gc (- (double x) 4.5) (- (double y) 4.5) 9.0 9.0)
  (.strokeRect gc (- (double x) 4.5) (- (double y) 4.5) 9.0 9.0))

(defn draw-picked-point!
  "Point i of automation row row as draw-selected-point! has it, on lanes height high."
  [^GraphicsContext gc view row i height]
  (let [[[_ y :as xy]] (layout/envelope-points view row (:origin row) [(nth (:points row) i)])]
    (when (< (double (:ruler-h layout/metrics)) (double y) (double height))
      (draw-selected-point! gc xy))))

(defn draw-guide!
  "The thin line down the lanes, from top to height, at the beat of a
   dragged point, to show where it sits against the grid."
  [^GraphicsContext gc view beat top height]
  (let [x (crisp (layout/beat->x view beat))]
    (.setStroke gc cc/tl-auto-guide)
    (.setLineWidth gc 1.0)
    (.strokeLine gc x (double top) x (double height))))

(defn readout-text
  "What a dragged point reads: its parameter's label and v (0 to 1) in its
   own units, \"X Scale 1.25\"."
  [spec v]
  (str (:label spec) " " (automation/value-text v spec)))

(defn label-size
  "[w h] of draw-label!'s box for text."
  [text]
  [(+ 8.0 (* 6.5 (count text))) 16.0])

(defn draw-label!
  "text in a dark box whose top left corner is at canvas x, y."
  [^GraphicsContext gc ^String text x y]
  (let [[w h] (label-size text)]
    (.setFill gc cc/tl-readout-bg)
    (.fillRect gc x y w h)
    (.setFont gc cc/tl-font-small)
    (.setTextAlign gc TextAlignment/LEFT)
    (.setFill gc cc/tl-text-light)
    (.fillText gc text (+ (double x) 4.0) (+ (double y) 12.0))))

(defn readout-box
  "[x y w h] of a readout's box for text at canvas x, y: above and right of the point,
   flipped where that would leave the lanes (top to height, 0 to width)."
  [x y text top width height]
  (let [[w h] (label-size text)
        w (double w)
        h (double h)
        x (double x)
        y (double y)
        bx (if (> (+ x 8.0 w) (double width)) (- x 8.0 w) (+ x 8.0))
        by (if (< (- y 22.0) (double top)) (+ y 6.0) (- y 22.0))]
    [(Math/clamp bx 0.0 (max 0.0 (- (double width) w)))
     (Math/clamp by (double top) (max (double top) (- (double height) h)))
     w h]))

(defn draw-readout!
  "text in its readout-box by canvas x, y, inside a canvas width × height
   whose lanes start at top."
  [gc x y text top width height]
  (let [[bx by] (readout-box x y text top width height)]
    (draw-label! gc text bx by)))

(defn draw-segment-highlight!
  "The segment a click would act on, its line [[x y] …] (layout/segment-line), drawn
   bold over its lane."
  [^GraphicsContext gc line]
  (.setStroke gc cc/tl-curve)
  (.setLineWidth gc 3.0)
  (polyline! gc line))
