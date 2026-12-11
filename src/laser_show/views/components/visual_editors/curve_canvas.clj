(ns laser-show.views.components.visual-editors.curve-canvas
  "Canvas component for editing 1D brightness transfer curves.
   
   Features:
   - A square canvas with grid display, inset by :padding
   - NORMALIZED 0.0-1.0 input (X) and output (Y) axes
   - Draggable points with real-time updates"
  (:require
   [laser-show.animation.effects.curves :as curves]
   [laser-show.css.canvas :as cc]
   [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input MouseButton]
           [javafx.scene.text Font FontWeight]))

(defn- value-to-canvas
  [value canvas-size padding]
  (let [usable-size (- canvas-size (* 2 padding))
        clamped-value (Math/clamp (double value) 0.0 1.0)]
    (+ padding (* clamped-value usable-size))))

(defn- canvas-to-value
  [pixel canvas-size padding]
  (let [usable-size (- canvas-size (* 2 padding))
        clamped (max padding (min (- canvas-size padding) pixel))
        normalized (/ (- clamped padding) usable-size)]
    (Math/clamp (double normalized) 0.0 1.0)))

(defn- point-to-canvas
  [[x y] width height padding]
  (let [cx (value-to-canvas x width padding)
        cy (- height (value-to-canvas y height padding))]
    [cx cy]))

(defn- canvas-to-point
  [cx cy width height padding]
  (let [x (canvas-to-value cx width padding)
        y (canvas-to-value (- height cy) height padding)]
    [(Math/clamp (double x) 0.0 1.0)
     (Math/clamp (double y) 0.0 1.0)]))

(defn- draw-grid
  [^GraphicsContext gc width height padding]
  (.setStroke gc cc/ve-grid)
  (.setLineWidth gc 0.5)

  (let [usable-size (- width (* 2 padding))
        grid-count 8
        step (/ usable-size grid-count)]
    (doseq [i (range (inc grid-count))]
      (let [x (+ padding (* i step))]
        (.strokeLine gc x padding x (- height padding))))
    (doseq [i (range (inc grid-count))]
      (let [y (+ padding (* i step))]
        (.strokeLine gc padding y (- width padding) y)))))

(defn- draw-diagonal
  [^GraphicsContext gc width height padding]
  (.setStroke gc cc/ve-ring)
  (.setLineWidth gc 1.0)
  (.setLineDashes gc (double-array [4.0 4.0]))
  (.strokeLine gc padding (- height padding)
               (- width padding) padding)
  (.setLineDashes gc nil))

(defn- draw-axis-labels
  [^GraphicsContext gc width height padding]
  (.setFill gc cc/ve-label-dim)
  (.setFont gc (Font/font "System" 9.0))
  (.fillText gc "0.0" (- padding 8) (+ (- height padding) 12))
  (.fillText gc "1.0" (- width padding 10) (+ (- height padding) 12))
  (.fillText gc "0.0" (- padding 20) (- height padding))
  (.fillText gc "1.0" (- padding 20) (+ padding 4)))

(defn- draw-curve
  [^GraphicsContext gc width height padding control-points color]
  (when (seq control-points)
    (let [samples (curves/sample-curve-for-display control-points 100)
          canvas-points (mapv #(point-to-canvas % width height padding) samples)]
      (.setStroke gc (cc/color color))
      (.setLineWidth gc 2.0)
      (.beginPath gc)
      (when-let [[first-x first-y] (first canvas-points)]
        (.moveTo gc first-x first-y)
        (doseq [[x y] (rest canvas-points)]
          (.lineTo gc x y)))
      (.stroke gc))))

(defn- draw-control-point
  [^GraphicsContext gc x y radius color hover? is-corner?]
  (ci/draw-handle! gc x y (if hover? (+ radius 2) radius) (when hover? (cc/color color 0.3))
                   (cc/color color (if is-corner? 0.8 1.0)) cc/ve-handle-ring (if is-corner? 2.0 1.5)))

(defn- draw-control-points
  [^GraphicsContext gc width height padding control-points color hover-idx]
  (doseq [[idx [x y]] (map-indexed vector control-points)]
    (let [[cx cy] (point-to-canvas [x y] width height padding)
          is-corner? (or (= idx 0) (= idx (dec (count control-points))))
          hover? (= idx hover-idx)]
      (draw-control-point gc cx cy 5 color hover? is-corner?))))

(defn- draw-coordinate-tooltip
  [^GraphicsContext gc width height padding control-points hover-idx]
  (when hover-idx
    (when-let [[x y] (nth control-points hover-idx nil)]
      (let [[cx cy] (point-to-canvas [x y] width height padding)
            text (format "(%.3f, %.3f)" (double x) (double y))
            tx (+ cx 10)
            ty (- cy 10)]
        (.setFill gc cc/ve-tooltip-bg)
        (.fillRoundRect gc (- tx 4) (- ty 12) 80 16 4 4)
        (.setFill gc cc/ve-ink)
        (.setFont gc (Font/font "Consolas" FontWeight/NORMAL 10.0))
        (.fillText gc text tx ty)))))

(defn- find-closest-point
  [mx my control-points width height padding threshold]
  (ci/nearest-within threshold
                     (fn [idx]
                       (let [[x y] (nth control-points idx)
                             [cx cy] (point-to-canvas [x y] width height padding)]
                         (Math/sqrt (+ (Math/pow (- mx cx) 2)
                                       (Math/pow (- my cy) 2)))))
                     (range (count control-points))))

(defn curve-canvas
  "Canvas component for editing 1D brightness transfer curves.
   
   Props:
   - :width - Canvas width in pixels
   - :height - Canvas height in pixels
   - :padding - px from the canvas's edge to the curve's 0 and 1
   - :labels? - Draw the 0.0 and 1.0 axis labels in the padding
   - :color - Color for curve and points (e.g., \"#FF5555\" for red)
   - :control-points - Vector of [x y] pairs (must be sorted by x)
   - :on-add-point - Event map to dispatch when adding a point
   - :on-update-point - Event map for point updates
   - :on-remove-point - Event map for point removal"
  [{:keys [width height padding labels? color control-points on-add-point on-update-point on-remove-point]}]
  (ci/interactive-canvas
   {:width width
    :height height
    :value control-points
    :pump? true
    :draw-key [width height padding labels? color]
    :cursor "crosshair"

    :render!
    (fn [^Canvas canvas points drag-info]
      (let [gc (.getGraphicsContext2D canvas)
            hover-idx (:hover-id drag-info)]
        (ci/draw-background! gc width height cc/ve-bg)
        (draw-grid gc width height padding)
        (draw-diagonal gc width height padding)
        (when labels?
          (draw-axis-labels gc width height padding))
        (draw-curve gc width height padding points color)
        (draw-control-points gc width height padding points color hover-idx)
        (draw-coordinate-tooltip gc width height padding points hover-idx)))

    :on-press
    (fn [mx my button points _drag-info]
      (let [hit-idx (find-closest-point mx my points width height padding 12)]
        (cond
          (and (= button MouseButton/SECONDARY) hit-idx)
          (let [n (count points)
                is-corner? (or (= hit-idx 0) (= hit-idx (dec n)))]
            (when (and (not is-corner?) on-remove-point)
              {:dispatch (assoc on-remove-point :point-idx hit-idx)}))

          (and (= button MouseButton/PRIMARY) hit-idx)
          {:drag-start true
           :drag-id hit-idx
           :drag-updates {:held (nth points hit-idx)}}

          (and (= button MouseButton/PRIMARY) (nil? hit-idx))
          (let [[x y] (canvas-to-point mx my width height padding)]
            (when on-add-point
              {:dispatch (assoc on-add-point
                                :x (double x)
                                :y (double y))})))))

    :on-drag
    (fn [mx my points drag-info]
      (let [points (or (:preview-value drag-info) points)
            point-idx (:drag-id drag-info)
            n (count points)
            is-corner? (or (= point-idx 0) (= point-idx (dec n)))
            [x y] (canvas-to-point mx my width height padding)
            moved [(double (if is-corner? (first (nth points point-idx)) x)) (double y)]
            preview (vec (sort-by first (assoc points point-idx moved)))]
        (when on-update-point
          {:dispatch (assoc on-update-point
                            :point (:held drag-info)
                            :x (first moved)
                            :y (second moved))
           :held-after moved
           :preview-value preview
           :drag-id (.indexOf ^java.util.List preview moved)})))

    :on-hover
    (fn [mx my points _drag-info]
      (let [hover-idx (find-closest-point mx my points width height padding 12)]
        {:hover-id hover-idx
         :cursor (if hover-idx "hand" "crosshair")}))}))
