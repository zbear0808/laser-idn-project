(ns laser-show.views.components.visual-editors.timeline.draw
  "How the timeline draws a lane's items on a canvas: clips, marks, recorded BLACKOUTs,
   overlaps, outlines, folder bars and the automation lanes. The lane canvas and the
   record overlay both draw with these, so a recorded item looks the same before its
   pass is written and after."
  (:require [laser-show.animation.param-curves :as curves]
            [laser-show.animation.presets :as presets]
            [laser-show.common.text :as phrases]
            [laser-show.css.canvas :as cc]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes])
  (:import [javafx.scene.canvas GraphicsContext]
           [javafx.scene.paint Color]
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

(defn- draw-hatch!
  [^GraphicsContext gc x y w h]
  (.save gc)
  (.beginPath gc)
  (.rect gc x y w h)
  (.clip gc)
  (.setStroke gc cc/tl-hatch)
  (.setLineWidth gc 1.0)
  (loop [i (- (double x) (double h))]
    (when (< i (+ x w))
      (.strokeLine gc i (+ y h) (+ i h) y)
      (recur (+ i 6.0))))
  (.restore gc))

(defn- draw-outline!
  [^GraphicsContext gc x y w h {:keys [selected? hover?]}]
  (cond
    selected? (do (.setStroke gc cc/tl-selection)
                  (.setLineWidth gc 2.0)
                  (.strokeRect gc (+ x 1) (+ y 1) (- w 2) (- h 2)))
    hover? (do (.setStroke gc cc/tl-hover)
               (.setLineWidth gc 1.0)
               (.strokeRect gc (crisp x) (crisp y) (dec w) (dec h)))))

(defn draw-clip!
  "A clip's body, its title strip, its comp regions bright, its name; before
   its origin hollow; an :automation item's curve over it, dashed and grey
   while its row is :off? (overridden by hand)."
  [^GraphicsContext gc view r clip {:keys [dimmed? color audience? regions] :as opts}]
  (let [[x y w h] (layout/clip-rect view r clip)
        ^Color base (if color (cc/color color) cc/tl-text-muted)
        body (cc/with-alpha base (cond dimmed? 0.25 (:curve r) 0.35 :else 0.55))
        body (if (:selected? opts) (.brighter body) body)
        title-fill (cc/with-alpha base (cond dimmed? 0.40 (:curve r) 0.50 :else 0.90))
        title-fill (if (:selected? opts) (.brighter title-fill) title-fill)
        bright (cc/with-alpha base 0.75)
        top (if dimmed? (cc/with-alpha base 0.45) base)
        title-h (double (min (double (:title-h layout/metrics)) (double h)))
        light-clip? (and (not (:curve r)) (not (contains? takes/no-own-light-types (:type clip))))
        offset (takes/clip-offset clip)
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
          (.setStroke gc (if (:off? r) cc/tl-auto-off-curve cc/tl-curve))
          (.setLineWidth gc 1.5)
          (when (:off? r) (.setLineDashes gc (double-array [4.0 3.0])))
          (.strokePolyline gc (double-array (map first pts)) (double-array (map second pts)) (count pts))
          (.setLineDashes gc (double-array 0)))))
    (when (> w 24)
      (let [label-y (if light-clip? (+ y title-h -3.0) (+ y (/ h 2.0) 4))
            label-bg (if light-clip? title-fill body)]
        (.save gc)
        (.beginPath gc)
        (.rect gc (+ x 4) y (- w 8) h)
        (.clip gc)
        (.setFont gc cc/tl-font-clip)
        (.setTextAlign gc TextAlignment/LEFT)
        (.setFill gc (cond
                       dimmed? cc/tl-text-muted
                       (< (cc/luminance label-bg) 0.5) cc/tl-text-light
                       :else cc/tl-text-dark))
        (.fillText gc (clip-label clip) (+ x 6) label-y)
        (when-let [n (not-empty (:effects clip))]
          (.setFont gc cc/tl-font-small)
          (.setTextAlign gc TextAlignment/RIGHT)
          (.fillText gc (str "fx " (count n)) (+ x w -6) label-y))
        (.restore gc)))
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

(defn- polyline!
  [^GraphicsContext gc xys]
  (when (seq xys)
    (.strokePolyline gc (double-array (map first xys)) (double-array (map second xys)) (count xys))))

(defn- clipped!
  [^GraphicsContext gc x y w h f]
  (when (> (double w) 0.0)
    (.save gc)
    (.beginPath gc)
    (.rect gc x y w h)
    (.clip gc)
    (f)
    (.restore gc)))

(defn- draw-point-handles!
  [^GraphicsContext gc xys]
  (.setFill gc cc/tl-auto-point)
  (.setStroke gc cc/tl-curve)
  (.setLineWidth gc 1.0)
  (doseq [[x y] xys]
    (.fillRect gc (- (double x) 3.0) (- (double y) 3.0) 6.0 6.0)
    (.strokeRect gc (- (double x) 3.0) (- (double y) 3.0) 6.0 6.0)))

(def ^:private ^:const curve-samples 12)

(defn- curved-xys
  [pts xys]
  (let [n (count xys)]
    (if (< n 2)
      xys
      (loop [i 0 out [(first xys)]]
        (if (>= i (dec n))
          out
          (let [p0 (nth pts i)
                [x0 y0] (nth xys i)
                [x1 y1] (nth xys (inc i))
                shape (when (>= (count p0) 3) (nth p0 2))]
            (cond
              (= :step shape)
              (recur (inc i) (conj out [(double x1) (double y0)] [(double x1) (double y1)]))

              (some? shape)
              (let [samples (mapv (fn [k]
                                    (let [t (/ (double k) (double curve-samples))
                                          u (curves/apply-curve t shape)]
                                      [(+ (double x0) (* t (- (double x1) (double x0))))
                                       (+ (double y0) (* u (- (double y1) (double y0))))]))
                                  (range 1 (inc curve-samples)))]
                (recur (inc i) (into out samples)))

              :else
              (recur (inc i) (conj out [(double x1) (double y1)])))))))))

(defn- held-line
  [view row origin pts x0 x1]
  (let [raw-xys (layout/envelope-points view row origin pts)
        xys (curved-xys pts raw-xys)
        [_ y0] (first xys)
        [_ y1] (peek xys)]
    (-> [[(min (double x0) (double (ffirst xys))) y0]]
        (into xys)
        (conj [(max (double x1) (double (first (peek xys)))) y1]))))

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

(defn draw-envelope-row!
  "A clip envelope's row across width: grey and hatched outside its clip, lit inside,
   the envelope dim outside; a dashed line at the parameter's value with none yet;
   dimmed while :off?. band (or nil) goes under it."
  [^GraphicsContext gc view row width band]
  (let [y (layout/row-y view row)
        h (double (:h row))
        [ls le] (:lit row)
        x0 (max 0.0 (layout/beat->x view ls))
        x1 (min (double width) (layout/beat->x view le))
        {:keys [points origin]} row]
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
      (.fillRect gc x0 y (- x1 x0) h))
    (when band (draw-selection-band! gc view row band))
    (.setStroke gc cc/tl-auto-edge)
    (.setLineWidth gc 1.0)
    (doseq [x (layout/lit-edges view row width)]
      (.strokeLine gc (crisp x) y (crisp x) (+ y h)))
    (.setLineWidth gc 1.5)
    (if (empty? points)
      (let [vy (layout/value-y view row (:static row))]
        (.setStroke gc cc/tl-curve)
        (.setLineDashes gc (double-array [4.0 3.0]))
        (.strokeLine gc x0 vy x1 vy)
        (.setLineDashes gc (double-array 0)))
      (let [line (held-line view row origin points 0.0 width)
            off? (:off? row)]
        (.setStroke gc cc/tl-curve-dim)
        (when off? (.setLineDashes gc (double-array [4.0 3.0])))
        (polyline! gc line)
        (clipped! gc x0 y (- x1 x0) h #(do (.setStroke gc (if off? cc/tl-auto-off-curve cc/tl-curve)) (polyline! gc line)))
        (.setLineDashes gc (double-array 0))
        (let [{shown true hidden false} (group-by #(layout/shown-point? row %) points)]
          (.setFill gc cc/tl-curve-dim)
          (doseq [[x py] (layout/envelope-points view row origin hidden)]
            (.fillOval gc (- (double x) 2.0) (- (double py) 2.0) 4.0 4.0))
          (draw-point-handles! gc (layout/envelope-points view row origin shown)))))))

(defn- uncovered
  [items]
  (loop [[it & more] (sort-by #(double (model/clip-start %)) items)
         covered 0.0
         gaps []]
    (if-not it
      (conj gaps [covered Double/POSITIVE_INFINITY])
      (let [s (double (model/clip-start it))]
        (recur more (max covered (double (model/clip-end it))) (cond-> gaps (> s covered) (conj [covered s])))))))

(defn draw-curve-lane!
  "A curve track's row over its items: dashed, what each stretch no item covers gets
   from the governing curve (timeline.automation/governing), or on a :fader? lane the
   live fader; handles on the sole selection's points."
  [^GraphicsContext gc view row selection width]
  (let [items (filterv #(seq (:points %)) (:clips row))]
    (when (seq items)
      (.setStroke gc (if (:off? row) cc/tl-auto-off-curve cc/tl-curve-dim))
      (.setLineWidth gc 1.5)
      (.setLineDashes gc (double-array [4.0 3.0]))
      (doseq [[a b] (when-not (:fader? row) (uncovered items))
              :let [governing (automation/governing items a)
                    from (max 0.0 (layout/beat->x view a))
                    to (min (double width) (layout/beat->x view (min b 1e12)))]
              :when (< from to)]
        (clipped! gc from (layout/row-y view row) (- to from) (:h row)
                  #(polyline! gc (held-line view row (takes/origin governing) (:points governing) from to))))
      (.setLineDashes gc (double-array 0))
      (when-let [sole (when (= 1 (count selection)) (some #(when (contains? selection (:id %)) %) items))]
        (draw-point-handles! gc (layout/envelope-points view row (takes/origin sole) (:points sole)))))))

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

(defn readout-box
  "[x y w h] of a readout's box for text at canvas x, y: above and right of the point,
   flipped where that would leave the lanes (top to height, 0 to width)."
  [x y text top width height]
  (let [w (+ 8.0 (* 6.5 (count text)))
        h 16.0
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
  [^GraphicsContext gc x y text top width height]
  (let [[bx by w h] (readout-box x y text top width height)]
    (.setFill gc cc/tl-readout-bg)
    (.fillRect gc bx by w h)
    (.setFont gc cc/tl-font-small)
    (.setTextAlign gc TextAlignment/LEFT)
    (.setFill gc cc/tl-text-light)
    (.fillText gc text (+ (double bx) 4.0) (+ (double by) 12.0))))

(defn draw-segment-highlight!
  "The segment [[x0 y0] [x1 y1]] a click would act on, drawn bold over its
   lane."
  [^GraphicsContext gc [[x0 y0] [x1 y1]]]
  (.setStroke gc cc/tl-curve)
  (.setLineWidth gc 3.0)
  (.strokeLine gc (double x0) (double y0) (double x1) (double y1)))
