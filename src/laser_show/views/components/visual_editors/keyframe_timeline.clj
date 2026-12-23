(ns laser-show.views.components.visual-editors.keyframe-timeline
  "The keyframe timeline canvas: diamonds at 0-100 % of the period to drag or select, a
   click on empty space adds one, right-click deletes (not the last), and the playback
   position as a line."
  (:require
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.css.canvas :as cc]
   [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input MouseButton]
           [javafx.scene.text Font FontWeight TextAlignment]))

(def ^:private marker-size 10)
(def ^:private marker-half (/ marker-size 2))
(def ^:private padding-left 30)
(def ^:private padding-right 30)
(def ^:private padding-top 25)

(def ^:private marker-y (+ padding-top 9))

(def ^:private selected-pointer 10)

(def drawn-height
  "How far down the timeline draws, px: the selected marker's pointer under
   its enlarged diamond. A timeline's canvas is at least this tall."
  (+ marker-y marker-half 2 selected-pointer))

(defn- position-of
  ^double [keyframe]
  (cue-timing/finite-or (:position keyframe) 0.0))

(defn position-text
  "Where keyframe is, 0 to 1, as a percent, \"25%\"; \"0%\" when a file gave it a
   :position that is no finite number, where the timeline draws it too."
  [keyframe]
  (format "%.0f%%" (* 100.0 (position-of keyframe))))

(defn- position-to-x
  ^double [^double position ^double width]
  (let [usable-width (- width padding-left padding-right)]
    (+ padding-left (* position usable-width))))

(defn- x-to-position
  ^double [^double x ^double width]
  (let [usable-width (- width padding-left padding-right)
        clamped-x (max padding-left (min (- width padding-right) x))]
    (/ (- clamped-x padding-left) usable-width)))

(defn- draw-timeline-bar
  [^GraphicsContext gc ^double width]
  (let [bar-y (+ padding-top 5)
        bar-height 8
        bar-x padding-left
        bar-width (- width padding-left padding-right)]
    (.setFill gc cc/kf-bar)
    (.fillRoundRect gc bar-x bar-y bar-width bar-height 4 4)
    (.setStroke gc cc/kf-bar-border)
    (.setLineWidth gc 1.0)
    (.strokeRoundRect gc bar-x bar-y bar-width bar-height 4 4)))

(defn- draw-tick-marks
  [^GraphicsContext gc ^double width]
  (let [bar-y (+ padding-top 5)
        tick-positions [0.0 0.25 0.5 0.75 1.0]
        labels ["0%" "25%" "50%" "75%" "100%"]]
    (.setStroke gc cc/ve-outline)
    (.setLineWidth gc 1.0)
    (.setFill gc cc/kf-tick-label)
    (.setFont gc (Font/font "System" 9.0))
    (.setTextAlign gc TextAlignment/CENTER)

    (doseq [[pos label] (map vector tick-positions labels)]
      (let [x (position-to-x pos width)]
        (.strokeLine gc x (- bar-y 2) x (+ bar-y 10))
        (.fillText gc label x (- bar-y 6))))))

(defn- draw-playhead
  [^GraphicsContext gc ^double width current-phase]
  (when current-phase
    (let [x (position-to-x current-phase width)
          bar-y (+ padding-top 5)
          top-y (- bar-y 4)
          bottom-y (+ bar-y 16)]
      (.setStroke gc cc/kf-playhead)
      (.setLineWidth gc 2.0)
      (.strokeLine gc x top-y x bottom-y)
      (.setFill gc cc/kf-playhead)
      (.fillPolygon gc
                    (double-array [(- x 4) x (+ x 4)])
                    (double-array [top-y (+ top-y 5) top-y])
                    3))))

(defn- draw-keyframe-marker
  [^GraphicsContext gc x y selected? hover?]
  (let [x (double x)
        y (double y)
        color (cond
                selected? cc/kf-selected
                hover? cc/ve-ink
                :else cc/kf-marker)
        size (if (or selected? hover?) (+ marker-half 2) marker-half)]
    (.setFill gc color)
    (.fillPolygon gc
                  (double-array [(- x size) x (+ x size) x])
                  (double-array [y (- y size) y (+ y size)])
                  4)
    (.setStroke gc cc/ve-handle-ring)
    (.setLineWidth gc (if selected? 2.0 1.0))
    (.strokePolygon gc
                    (double-array [(- x size) x (+ x size) x])
                    (double-array [y (- y size) y (+ y size)])
                    4)
    (when selected?
      (.setFill gc cc/kf-selected)
      (.fillPolygon gc
                    (double-array [(- x 4) x (+ x 4)])
                    (double-array [(+ y size 4) (+ y size selected-pointer) (+ y size 4)])
                    3))))

(defn- draw-keyframe-markers
  [^GraphicsContext gc width keyframes selected-idx hover-idx]
  (let [width (double width)]
    (doseq [[idx kf] (map-indexed vector keyframes)]
      (let [x (position-to-x (position-of kf) width)
            selected? (= idx selected-idx)
            hover? (= idx hover-idx)]
        (draw-keyframe-marker gc x marker-y selected? hover?)))))

(defn- draw-position-tooltip
  [^GraphicsContext gc width keyframes hover-idx]
  (let [width (double width)]
    (when hover-idx
      (when-let [kf (nth keyframes hover-idx nil)]
        (let [x (position-to-x (position-of kf) width)
              y marker-y
              text (position-text kf)
              tx (+ x 12)
              ty (- y 8)]
          (.setFill gc cc/ve-tooltip-bg-strong)
          (.fillRoundRect gc (- tx 4) (- ty 10) 40 14 3 3)
          (.setFill gc cc/ve-ink)
          (.setFont gc (Font/font "Consolas" FontWeight/NORMAL 10.0))
          (.setTextAlign gc TextAlignment/LEFT)
          (.fillText gc text tx ty))))))

(defn- find-closest-keyframe
  [mx my keyframes width threshold]
  (when (and (seq keyframes)
             (< (Math/abs (- my marker-y)) threshold))
    (ci/nearest-within threshold
                       (fn [idx] (Math/abs (- mx (position-to-x (position-of (nth keyframes idx)) width))))
                       (range (count keyframes)))))

(defn keyframe-timeline
  "The keyframe timeline of :keyframes [{:position :params}]; :on-select, :on-add,
   :on-move and :on-delete get :keyframe-idx, :position or :new-position."
  [{:keys [width height keyframes selected-idx current-phase
           on-select on-add on-move on-delete]}]

  (ci/interactive-canvas
   {:width width
    :height height
    :value keyframes
    :pump? true
    :draw-key [width height selected-idx current-phase]
    :cursor "crosshair"

    :render!
    (fn [^Canvas canvas keyframes drag-info]
      (let [gc (.getGraphicsContext2D canvas)
            hover-idx (:hover-id drag-info)]
        (ci/draw-background! gc width height cc/kf-bg)
        (draw-timeline-bar gc width)
        (draw-tick-marks gc width)
        (draw-keyframe-markers gc width keyframes
                               (if (:dragging? drag-info) (:drag-id drag-info) selected-idx)
                               hover-idx)
        (draw-playhead gc width current-phase)
        (draw-position-tooltip gc width keyframes hover-idx)))

    :on-press
    (fn [mx my button keyframes _drag-info]
      (let [hit-idx (find-closest-keyframe mx my keyframes width 15)]
        (cond
          (and (= button MouseButton/SECONDARY) hit-idx)
          (when (and (> (count keyframes) 1) on-delete)
            {:dispatch (assoc on-delete :keyframe-idx hit-idx)})

          (and (= button MouseButton/PRIMARY) hit-idx)
          {:drag-start true
           :drag-id hit-idx
           :drag-updates {:held (nth keyframes hit-idx)}
           :dispatch (when on-select
                       (assoc on-select :keyframe-idx hit-idx))}

          (and (= button MouseButton/PRIMARY) (nil? hit-idx))
          (let [position (x-to-position mx width)
                clamped-pos (Math/clamp position 0.0 1.0)]
            (when on-add
              {:dispatch (assoc on-add :position clamped-pos)}))

          :else nil)))

    :on-drag
    (fn [mx _my keyframes drag-info]
      (let [keyframe-idx (:drag-id drag-info)
            clamped-pos (Math/clamp (x-to-position mx width) 0.0 1.0)]
        (when (and on-move (int? keyframe-idx) (< -1 keyframe-idx (count keyframes)))
          (let [moved (assoc (nth keyframes keyframe-idx) :position clamped-pos)
                preview (vec (sort-by position-of (assoc keyframes keyframe-idx moved)))]
            {:dispatch (assoc on-move
                              :keyframe (:held drag-info)
                              :new-position clamped-pos)
             :held-after (assoc (:held drag-info) :position clamped-pos)
             :preview-value preview
             :drag-id (.indexOf ^java.util.List preview moved)}))))

    :on-hover
    (fn [mx my keyframes _drag-info]
      (let [hover-idx (find-closest-keyframe mx my keyframes width 15)]
        {:hover-id hover-idx
         :cursor (if hover-idx "hand" "crosshair")}))}))
