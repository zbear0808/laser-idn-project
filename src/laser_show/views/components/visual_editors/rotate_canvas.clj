(ns laser-show.views.components.visual-editors.rotate-canvas
  "A rotation dial: a handle about the centre, 0° at 3 o'clock, positive
   counter-clockwise, -360° to 360°; a drag keeps its turns; arrow keys nudge, right-click resets to 0°."
  (:require [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input MouseButton KeyCode]
           [javafx.scene.text Font FontWeight TextAlignment]))

(def ^:private handle-radius 8)
(def ^:private handle-distance-ratio 0.70)

(defn- mouse-to-angle
  [mx my cx cy]
  (let [dx (- mx cx)
        dy (- my cy)
        radians (Math/atan2 (- dy) dx)
        degrees (Math/toDegrees radians)]
    degrees))

(defn- angle-to-handle-pos
  [angle cx cy radius]
  (let [radians (Math/toRadians angle)
        handle-dist (* radius handle-distance-ratio)
        hx (+ cx (* handle-dist (Math/cos radians)))
        hy (- cy (* handle-dist (Math/sin radians)))]
    [hx hy]))

(defn- clamp-angle
  [angle]
  (u/clamp angle -360.0 360.0))

(defn- turned
  [angle from to]
  (+ angle (ci/half-turn (- to from))))

(defn- jumped
  [angle to]
  (let [near (turned angle angle to)]
    (cond
      (> near 360.0) (- near 360.0)
      (< near -360.0) (+ near 360.0)
      :else near)))

(defn- draw-dial-circle
  [^GraphicsContext gc cx cy radius]
  (.setStroke gc cc/ve-ring)
  (.setLineWidth gc 2.0)
  (.strokeOval gc (- cx radius) (- cy radius) (* 2 radius) (* 2 radius))

  (let [inner-radius (* radius 0.95)]
    (.setStroke gc cc/ve-grid)
    (.setLineWidth gc 1.0)
    (.strokeOval gc (- cx inner-radius) (- cy inner-radius)
                 (* 2 inner-radius) (* 2 inner-radius))))

(defn- draw-angle-labels
  [^GraphicsContext gc cx cy radius]
  (.setFill gc cc/ve-label)
  (.setFont gc (Font/font "System" FontWeight/BOLD 10.0))
  (.setTextAlign gc TextAlignment/CENTER)
  (let [label-r (* radius 0.68)]
    (.fillText gc "0°" (+ cx label-r) (+ cy 4))
    (.fillText gc "90°" cx (- cy label-r -4))
    (.fillText gc "180°" (- cx label-r) (+ cy 4))
    (.fillText gc "270°" cx (+ cy label-r 4))))

(defn- draw-angle-marks
  [^GraphicsContext gc cx cy radius labels?]
  (.setStroke gc cc/ve-grid)
  (.setLineWidth gc 1.0)
  (doseq [deg (range 0 360 15)]
    (when-not (zero? (mod deg 30))
      (let [radians (Math/toRadians deg)
            inner-r (* radius 0.85)
            outer-r (* radius 0.90)
            x1 (+ cx (* inner-r (Math/cos radians)))
            y1 (- cy (* inner-r (Math/sin radians)))
            x2 (+ cx (* outer-r (Math/cos radians)))
            y2 (- cy (* outer-r (Math/sin radians)))]
        (.strokeLine gc x1 y1 x2 y2))))

  (.setStroke gc cc/ve-axis)
  (.setLineWidth gc 1.5)
  (doseq [deg (range 0 360 30)]
    (let [radians (Math/toRadians deg)
          inner-r (* radius 0.80)
          outer-r (* radius 0.92)
          x1 (+ cx (* inner-r (Math/cos radians)))
          y1 (- cy (* inner-r (Math/sin radians)))
          x2 (+ cx (* outer-r (Math/cos radians)))
          y2 (- cy (* outer-r (Math/sin radians)))]
      (.strokeLine gc x1 y1 x2 y2)))

  (when labels?
    (draw-angle-labels gc cx cy radius)))

(defn- draw-angle-arc
  [^GraphicsContext gc cx cy radius angle]
  (when-not (zero? angle)
    (let [arc-radius (* radius 0.35)
          start-angle 0
          arc-extent angle]
      (.setStroke gc cc/ve-accent-arc)
      (.setLineWidth gc 3.0)
      (.strokeArc gc (- cx arc-radius) (- cy arc-radius)
                  (* 2 arc-radius) (* 2 arc-radius)
                  start-angle arc-extent
                  javafx.scene.shape.ArcType/OPEN))))

(defn- draw-center-point
  [^GraphicsContext gc cx cy]
  (.setFill gc cc/ve-label-dim)
  (.fillOval gc (- cx 4) (- cy 4) 8 8)
  (.setStroke gc cc/ve-label)
  (.setLineWidth gc 1.0)
  (.strokeOval gc (- cx 4) (- cy 4) 8 8))

(defn- draw-handle-line
  [^GraphicsContext gc cx cy hx hy]
  (.setStroke gc cc/ve-accent)
  (.setLineWidth gc 2.0)
  (.strokeLine gc cx cy hx hy))

(defn- draw-handle
  [^GraphicsContext gc hx hy hover? dragging?]
  (let [radius (if (or hover? dragging?) (+ handle-radius 2) handle-radius)]
    (ci/draw-handle! gc hx hy radius
                     (when (or hover? dragging?) (if dragging? cc/ve-handle-drag-glow cc/ve-handle-glow))
                     (if dragging? cc/ve-handle-drag cc/ve-handle) cc/ve-handle-ring 1.5)))

(defn- hit-handle?
  [mx my hx hy]
  (let [threshold (+ handle-radius 5)
        dx (- mx hx)
        dy (- my hy)
        dist (Math/sqrt (+ (* dx dx) (* dy dy)))]
    (< dist threshold)))

(defn rotate-canvas
  "The dial at :angle degrees, sending :on-angle-change and :on-reset."
  [{:keys [width height labels? angle on-angle-change on-reset readout-key]}]

  (let [cx (/ width 2.0)
        cy (/ height 2.0)
        radius (- (min cx cy) 20)]
    (ci/interactive-canvas
     {:width  width
      :height height
      :value (float angle)
      :pump? true
      :readout-key readout-key
      :draw-key [width height labels?]
      :cursor "crosshair"

      :render!
      (fn [^Canvas canvas angle drag-info]
        (let [gc (.getGraphicsContext2D canvas)
              [hx hy] (angle-to-handle-pos angle cx cy radius)]
          (ci/draw-background! gc width height cc/ve-bg)
          (draw-dial-circle gc cx cy radius)
          (draw-angle-marks gc cx cy radius labels?)
          (draw-angle-arc gc cx cy radius angle)
          (draw-handle-line gc cx cy hx hy)
          (draw-center-point gc cx cy)
          (draw-handle gc hx hy
                       (some? (:hover-id drag-info))
                       (:dragging? drag-info))))

      :on-press
      (fn [mx my button angle _drag-info]
        (cond
          (= button MouseButton/SECONDARY)
          {:dispatch on-reset}

          (= button MouseButton/PRIMARY)
          (let [angle (clamp-angle angle)
                [hx hy] (angle-to-handle-pos angle cx cy radius)
                pointer (mouse-to-angle mx my cx cy)
                on-handle? (hit-handle? mx my hx hy)
                new-angle (if on-handle? angle (jumped angle pointer))]
            {:drag-start true
             :drag-updates {:pointer pointer :unheld-angle new-angle}
             :preview-value new-angle
             :dispatch (when (and on-angle-change (not on-handle?))
                         (assoc on-angle-change
                                :param-key :angle
                                :value new-angle))})))

      :on-drag
      (fn [mx my _angle drag-info]
        (let [pointer (mouse-to-angle mx my cx cy)
              unheld (turned (:unheld-angle drag-info) (:pointer drag-info) pointer)
              new-angle (clamp-angle unheld)]
          {:preview-value new-angle
           :drag-updates {:pointer pointer :unheld-angle unheld}
           :dispatch (when on-angle-change
                       (assoc on-angle-change
                              :param-key :angle
                              :value new-angle))}))

      :on-hover
      (fn [mx my angle _drag-info]
        (let [[hx hy] (angle-to-handle-pos angle cx cy radius)
              over-handle? (hit-handle? mx my hx hy)]
          {:hover-id (when over-handle? :handle)
           :cursor (if over-handle? "hand" "crosshair")}))

      :on-key
      (fn [key-code shift? angle _drag-info]
        (when (or (= key-code KeyCode/LEFT)
                  (= key-code KeyCode/RIGHT))
          (let [step (if shift? 10.0 1.0)
                delta (if (= key-code KeyCode/RIGHT) step (- step))
                new-angle (clamp-angle (+ angle delta))]
            {:dispatch (when on-angle-change
                         (assoc on-angle-change
                                :param-key :angle
                                :value new-angle))
             :consumed? true})))})))
