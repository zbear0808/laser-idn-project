(ns laser-show.views.components.visual-editors.hue-canvas
  "Horizontal gradient canvas for hue selection (0-360°).
   
   Features:
   - Horizontal hue gradient strip from 0° to 360°
   - Draggable indicator showing current hue value
   - Click anywhere to jump to that hue
   - Keyboard arrow keys for fine adjustment (±1° or ±10° with Shift)
   
   Usage:
   {:fx/type hue-canvas
    :fx/key [unique-id]
    :hue 180.0
    :size :compact
    :on-hue-change {:event/type :chain/update-param ...}}"
  (:require [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.gradient-cache :as gradient-cache]
            [laser-show.views.components.visual-editors.sizing :as sizing])
  (:import [javafx.scene.canvas Canvas]
           [javafx.scene.input MouseButton KeyCode]
           [javafx.scene.text Font]))

(defn- draw-set-hue-gradient!
  [^Canvas canvas width height current-hue]
  (let [gc (.getGraphicsContext2D canvas)
        w (double width)
        h (double height)
        gradient-height (- h 30)
        gradient-top 0.0]
    (.clearRect gc 0 0 w h)

    (let [gradient (gradient-cache/get-hsv-gradient! (int w))]
      (gradient-cache/draw-gradient-strip! gc gradient 0 gradient-top w gradient-height))

    (.setStroke gc cc/ve-outline)
    (.setLineWidth gc 1.0)
    (.strokeRect gc 0 gradient-top w gradient-height)

    (let [indicator-x (* (/ current-hue 360.0) w)
          indicator-top (+ gradient-top gradient-height)
          triangle-height 10.0
          triangle-half-width 6.0]

      (.setFill gc cc/ve-ink)
      (.beginPath gc)
      (.moveTo gc indicator-x indicator-top)
      (.lineTo gc (- indicator-x triangle-half-width) (+ indicator-top triangle-height))
      (.lineTo gc (+ indicator-x triangle-half-width) (+ indicator-top triangle-height))
      (.closePath gc)
      (.fill gc)

      (.setStroke gc cc/ve-bg)
      (.setLineWidth gc 1.0)
      (.beginPath gc)
      (.moveTo gc indicator-x indicator-top)
      (.lineTo gc (- indicator-x triangle-half-width) (+ indicator-top triangle-height))
      (.lineTo gc (+ indicator-x triangle-half-width) (+ indicator-top triangle-height))
      (.closePath gc)
      (.stroke gc)

      (.setStroke gc cc/ve-ink)
      (.setLineWidth gc 2.0)
      (.strokeLine gc indicator-x gradient-top indicator-x gradient-height)
      (.setStroke gc cc/ve-bg)
      (.setLineWidth gc 1.0)
      (.strokeLine gc (dec indicator-x) gradient-top (dec indicator-x) gradient-height)
      (.strokeLine gc (inc indicator-x) gradient-top (inc indicator-x) gradient-height)

      (.setFill gc cc/ve-ink)
      (.setFont gc (Font. "Monospace" 10))
      (let [label-text (format "%.0f°" current-hue)
            label-width (* (count label-text) 6)
            label-x (max 2 (min (- w label-width 2) (- indicator-x (/ label-width 2))))]
        (.fillText gc label-text label-x (+ indicator-top triangle-height 12))))))

(defn- clamp-hue
  [hue]
  (u/clamp hue 0.0 360.0))

(defn- mouse-to-hue
  [mx width]
  (-> (/ mx (double width))
      (* 360.0)
      (max 0.0)
      (min 360.0)))

(defn hue-canvas
  "Horizontal gradient canvas for hue selection.
   
   Props:
   - :hue - Current hue in degrees (0 to 360)
   - :size - :compact (no :size) or :full, its width and height (sizing/dims)
   - :on-hue-change - Event map to dispatch when hue changes (nil = disabled/read-only)"
  [{:keys [hue size on-hue-change readout-key]}]
  (let [[width height] (:hue-strip (sizing/dims size))]
    (ci/interactive-canvas
     {:width  width
      :height height
      :value hue
      :pump? true
      :readout-key readout-key
      :draw-key [width height]
      :cursor (if on-hue-change "crosshair" "default")

      :render!
      (fn [^Canvas canvas current-hue _drag-info]
        (draw-set-hue-gradient! canvas width height current-hue))

      :on-press
      (fn [mx _my button _value _drag-info]
        (when (and (= button MouseButton/PRIMARY) on-hue-change)
          (let [new-hue (mouse-to-hue mx width)]
            {:drag-start true
             :preview-value new-hue
             :dispatch (assoc on-hue-change :param-key :hue :value new-hue)})))

      :on-drag
      (fn [mx _my _value _drag-info]
        (when on-hue-change
          (let [new-hue (mouse-to-hue mx width)]
            {:preview-value new-hue
             :dispatch (assoc on-hue-change :param-key :hue :value new-hue)})))

      :on-key
      (fn [key-code shift? value _drag-info]
        (when on-hue-change
          (let [step (if shift? 10.0 1.0)]
            (when (or (= key-code KeyCode/LEFT)
                      (= key-code KeyCode/RIGHT))
              (let [delta (if (= key-code KeyCode/RIGHT) step (- step))
                    new-hue (clamp-hue (+ value delta))]
                {:dispatch (assoc on-hue-change :param-key :hue :value new-hue)
                 :consumed? true})))))})))
