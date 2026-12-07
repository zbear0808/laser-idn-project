(ns laser-show.views.components.visual-editors.timeline.draw
  "How the timeline editor draws a lane's items on a canvas: a clip (its
   body, comp regions, name, effect count, an automation item's curve and a
   recorded clip's audience corner), a mark (a press), a recorded BLACKOUT,
   the hatch where a row's clips overlap, the outline of a selected or
   hovered item, and a folder's summary bars. The lane canvas
   (timeline-editor's draw-clips!) and the record overlay (the editor's
   visual-editors.timeline.recording/recording-overlay, a pass's items as
   it records) both draw with these, so a recorded item looks the same
   before its pass is written and after."
  (:require [laser-show.animation.presets :as presets]
            [laser-show.css.canvas :as cc]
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
  (or (:name clip)
      (:name (presets/presets-by-id (:preset-id clip)))
      (some-> (:preset-id clip) name)
      ""))

(defn- draw-hatch!
  "45° hatch over [x y w h] (overlapping clip spans)."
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
  "A clip's body, its comp regions (regions, [[a b] …] beats) bright, its
   name; the part before its origin (a negative offset) hollow, as it
   draws nothing there; an :automation item's curve over it."
  [^GraphicsContext gc view r clip {:keys [dimmed? color audience? regions] :as opts}]
  (let [[x y w h] (layout/clip-rect view r clip)
        ^Color base (if color (cc/color color) cc/tl-text-muted)
        body (cc/with-alpha base (if dimmed? 0.30 0.75))
        body (if (:selected? opts) (.brighter body) body)
        bright (cc/with-alpha base 0.75)
        top (if dimmed? (cc/with-alpha base 0.45) base)
        offset (double (or (:timeline/offset clip) 0.0))
        hollow-w (if (neg? offset) (min (double w) (* (- offset) (double (:zoom view)))) 0.0)]
    (.setFill gc body)
    (.fillRect gc (+ x hollow-w) y (- w hollow-w) h)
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
    (.setFill gc top)
    (.fillRect gc x y w 2)
    (when (= :automation (:type clip))
      (let [pts (layout/automation-points view r clip)]
        (when (seq pts)
          (.setStroke gc cc/tl-curve)
          (.setLineWidth gc 1.5)
          (.strokePolyline gc (double-array (map first pts)) (double-array (map second pts)) (count pts)))))
    (when (> w 24)
      (.save gc)
      (.beginPath gc)
      (.rect gc (+ x 4) y (- w 8) h)
      (.clip gc)
      (.setFont gc cc/tl-font-clip)
      (.setTextAlign gc TextAlignment/LEFT)
      (.setFill gc (cond
                     dimmed? cc/tl-text-muted
                     (< (cc/luminance body) 0.5) cc/tl-text-light
                     :else cc/tl-text-dark))
      (.fillText gc (clip-label clip) (+ x 6) (+ y (/ h 2.0) 4))
      (when-let [n (not-empty (:effects clip))]
        (.setFont gc cc/tl-font-small)
        (.setTextAlign gc TextAlignment/RIGHT)
        (.fillText gc (str "fx " (count n)) (+ x w -6) (+ y (/ h 2.0) 4)))
      (.restore gc))
    ;; A recorded clip that can reach the audience now (Q-R9): a red
    ;; corner, whatever else marks it
    (when audience?
      (.setFill gc cc/tl-record-mark)
      (.fillPolygon gc (double-array [(+ x w -10) (+ x w) (+ x w)]) (double-array [y y (+ y 10)]) 3))
    (draw-outline! gc x y w h opts)))

(def ^:private summary-muted
  "A summary bar's fill for a track with no colour of its own."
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
