(ns laser-show.views.components.visual-editors.keyframe-timeline
  "Canvas component for keyframe modulator timeline.
   
   Features:
   - Horizontal timeline bar showing 0% to 100% of period
   - Draggable keyframe markers (diamond shapes)
   - Click empty space to add new keyframe
   - Right-click to delete keyframe (except if last one)
   - Selected keyframe is highlighted
   - Current playback position indicator (vertical line)
   - Hover states with position display
   
   Refactored to Stateless Interactive Canvas."
  (:require
   [laser-show.common.util :as u]
   [laser-show.css.theme :as theme]
   [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input MouseButton]
           [javafx.scene.paint Color]
           [javafx.scene.text Font FontWeight TextAlignment]))

(def ^:private marker-size 10)
(def ^:private marker-half (/ marker-size 2))
(def ^:private padding-left 30)
(def ^:private padding-right 30)
(def ^:private padding-top 25)
(def ^:private playhead-color "#FFD700")
(def ^:private selected-color "#00BFFF")
(def ^:private normal-color "#AAAAAA")
(def ^:private hover-color "#FFFFFF")
(def ^:private timeline-bg-color "#2A2A2A")
(def ^:private timeline-border-color "#444444")

(defn- position-to-x
  ^double [^double position ^double width]
  (let [usable-width (- width padding-left padding-right)]
    (+ padding-left (* position usable-width))))

(defn- x-to-position
  ^double [^double x ^double width]
  (let [usable-width (- width padding-left padding-right)
        clamped-x (max padding-left (min (- width padding-right) x))]
    (/ (- clamped-x padding-left) usable-width)))

(defn- draw-background
  [^GraphicsContext gc ^double width ^double height]
  (.setFill gc (Color/web (:bg-base theme/base-colors)))
  (.fillRect gc 0 0 width height))

(defn- draw-timeline-bar
  [^GraphicsContext gc ^double width ^double height]
  (let [bar-y (+ padding-top 5)
        bar-height 8
        bar-x padding-left
        bar-width (- width padding-left padding-right)]
    (.setFill gc (Color/web timeline-bg-color))
    (.fillRoundRect gc bar-x bar-y bar-width bar-height 4 4)
    (.setStroke gc (Color/web timeline-border-color))
    (.setLineWidth gc 1.0)
    (.strokeRoundRect gc bar-x bar-y bar-width bar-height 4 4)))

(defn- draw-tick-marks
  [^GraphicsContext gc ^double width ^double height]
  (let [bar-y (+ padding-top 5)
        tick-positions [0.0 0.25 0.5 0.75 1.0]
        labels ["0%" "25%" "50%" "75%" "100%"]]
    (.setStroke gc (Color/web "#555555"))
    (.setLineWidth gc 1.0)
    (.setFill gc (Color/web "#888888"))
    (.setFont gc (Font/font "System" 9.0))
    (.setTextAlign gc TextAlignment/CENTER)

    (doseq [[pos label] (map vector tick-positions labels)]
      (let [x (position-to-x pos width)]
        (.strokeLine gc x (- bar-y 2) x (+ bar-y 10))
        (.fillText gc label x (- bar-y 6))))))

(defn- draw-playhead
  [^GraphicsContext gc ^double width ^double height current-phase]
  (when current-phase
    (let [x (position-to-x current-phase width)
          bar-y (+ padding-top 5)
          top-y (- bar-y 4)
          bottom-y (+ bar-y 16)]
      (.setStroke gc (Color/web playhead-color))
      (.setLineWidth gc 2.0)
      (.strokeLine gc x top-y x bottom-y)
      (.setFill gc (Color/web playhead-color))
      (.fillPolygon gc
                    (double-array [(- x 4) x (+ x 4)])
                    (double-array [top-y (+ top-y 5) top-y])
                    3))))

(defn- draw-keyframe-marker
  [^GraphicsContext gc x y selected? hover?]
  (let [x (double x)
        y (double y)
        color (cond
                selected? selected-color
                hover? hover-color
                :else normal-color)
        size (if (or selected? hover?) (+ marker-half 2) marker-half)]
    (.setFill gc (Color/web color))
    (.fillPolygon gc
                  (double-array [(- x size) x (+ x size) x])
                  (double-array [y (- y size) y (+ y size)])
                  4)
    (.setStroke gc (Color/web "#FFFFFF" 0.8))
    (.setLineWidth gc (if selected? 2.0 1.0))
    (.strokePolygon gc
                    (double-array [(- x size) x (+ x size) x])
                    (double-array [y (- y size) y (+ y size)])
                    4)
    (when selected?
      (.setFill gc (Color/web selected-color))
      (.fillPolygon gc
                    (double-array [(- x 4) x (+ x 4)])
                    (double-array [(+ y size 4) (+ y size 10) (+ y size 4)])
                    3))))

(defn- draw-keyframe-markers
  [^GraphicsContext gc width height keyframes selected-idx hover-idx]
  (let [width (double width)
        height (double height)
        marker-y (+ padding-top 9)]
    (doseq [[idx kf] (map-indexed vector keyframes)]
      (let [x (position-to-x (:position kf) width)
            selected? (= idx selected-idx)
            hover? (= idx hover-idx)]
        (draw-keyframe-marker gc x marker-y selected? hover?)))))

(defn- draw-position-tooltip
  [^GraphicsContext gc width height keyframes hover-idx]
  (let [width (double width)]
    (when hover-idx
      (when-let [kf (nth keyframes hover-idx nil)]
        (let [x (position-to-x (:position kf) width)
              y (+ padding-top 9)
              text (format "%.0f%%" (* 100 (:position kf)))
              tx (+ x 12)
              ty (- y 8)]
          (.setFill gc (Color/web "#000000" 0.9))
          (.fillRoundRect gc (- tx 4) (- ty 10) 40 14 3 3)
          (.setFill gc (Color/web "#FFFFFF"))
          (.setFont gc (Font/font "Consolas" FontWeight/NORMAL 10.0))
          (.setTextAlign gc TextAlignment/LEFT)
          (.fillText gc text tx ty))))))

(defn- get-zone-color [zone-id zone-groups]
  (if (= zone-id :all)
    "#888888"
    (or (some #(when (= (:id %) zone-id) (:color %)) zone-groups) "#666666")))

(defn- draw-step-segments
  [^GraphicsContext gc {:keys [width keyframes selected-idx param-key zone-groups]}]
  (let [width (double width)
        bar-y (+ padding-top 5)
        bar-height 8
        bar-x padding-left
        usable-width (- width padding-left padding-right)]
    (doseq [[idx kf] (map-indexed vector keyframes)]
      (let [x1 (position-to-x (:position kf) width)
            next-kf (nth keyframes (inc idx) nil)
            x2 (if next-kf (position-to-x (:position next-kf) width) (+ padding-left usable-width))
            seg-width (- x2 x1)
            zone-id (get-in kf [:params param-key] :all)
            color (get-zone-color zone-id zone-groups)
            selected? (= idx selected-idx)]
        (when (> seg-width 0)
          (.setFill gc (Color/web color (if selected? 1.0 0.7)))
          (.fillRect gc x1 bar-y seg-width bar-height)
          (.setStroke gc (Color/web (if selected? "#FFFFFF" "#333333")))
          (.setLineWidth gc (if selected? 1.5 1.0))
          (.strokeRect gc x1 bar-y seg-width bar-height))))))

(defn- find-closest-keyframe
  [mx my keyframes width height threshold]
  (let [marker-y (+ padding-top 9)]
    (when (and (seq keyframes)
               (< (Math/abs (- my marker-y)) threshold))
      (let [results
            (for [[idx kf] (map-indexed vector keyframes)]
              (let [kf-x (position-to-x (:position kf) width)
                    dist (Math/abs (- mx kf-x))]
                {:idx idx :dist dist}))]
        (->> results
             (filter #(< (:dist %) threshold))
             (sort-by :dist)
             first
             :idx)))))

(defn- find-keyframe-segment
  [mx my keyframes width height threshold]
  (let [bar-y (+ padding-top 5)
        bar-height 8]
    (when (and (seq keyframes)
               (>= my (- bar-y threshold))
               (<= my (+ bar-y bar-height threshold)))
      (let [pos (x-to-position mx width)]
        (->> (map-indexed vector keyframes)
             (filter (fn [[_ kf]] (<= (:position kf) pos)))
             last
             first)))))

(defn keyframe-timeline
  "Canvas component for keyframe modulator timeline.
   
   Props:
   - :width - Canvas width in pixels (default 400)
   - :height - Canvas height in pixels (default 60)
   - :keyframes - Vector of {:position :params} maps
   - :selected-idx - Index of currently selected keyframe
   - :current-phase - Current playback position (0.0-1.0) for preview
   - :param-type - Type of parameter
   - :param-key - Key of parameter
   - :zone-groups - List of zone groups
   - :on-select - Event template for selecting keyframe (receives :keyframe-idx)
   - :on-add - Event template for adding keyframe (receives :position)
   - :on-move - Event template for moving keyframe (receives :keyframe-idx :new-position)
   - :on-delete - Event template for deleting keyframe (receives :keyframe-idx)"
  [{:keys [width height keyframes selected-idx current-phase
           param-type param-key zone-groups
           on-select on-add on-move on-delete]
    :or {width 400 height 60}}]

  (ci/interactive-canvas
   {:width width
    :height height
    :value keyframes
    :cursor "crosshair"

    :render!
    (fn [^Canvas canvas keyframes drag-info]
      (let [gc (.getGraphicsContext2D canvas)
            hover-idx (:hover-id drag-info)]
        (draw-background gc width height)
        (draw-timeline-bar gc width height)
        (when (= param-type :zone-group-id)
          (draw-step-segments gc (u/->map width keyframes selected-idx param-key zone-groups)))
        (draw-tick-marks gc width height)
        (draw-keyframe-markers gc width height keyframes selected-idx hover-idx)
        (draw-playhead gc width height current-phase)
        (draw-position-tooltip gc width height keyframes hover-idx)))

    :on-press
    (fn [mx my button keyframes drag-info]
      (let [hit-marker-idx (find-closest-keyframe mx my keyframes width height 15)
            hit-segment-idx (when (= param-type :zone-group-id)
                              (find-keyframe-segment mx my keyframes width height 5))
            hit-idx (or hit-marker-idx hit-segment-idx)]
        (cond
          (and (= button MouseButton/SECONDARY) hit-idx)
          (when (and (> (count keyframes) 1) on-delete)
            {:dispatch (assoc on-delete :keyframe-idx hit-idx)})

          (and (= button MouseButton/PRIMARY) hit-idx)
          {:drag-start true
           :drag-id hit-idx
           :dispatch (when on-select
                       (assoc on-select :keyframe-idx hit-idx))}

          (and (= button MouseButton/PRIMARY) (nil? hit-idx))
          (let [position (x-to-position mx width)
                clamped-pos (max 0.0 (min 1.0 position))]
            (when on-add
              {:dispatch (assoc on-add :position clamped-pos)}))

          :else nil)))

    :on-drag
    (fn [mx my keyframes drag-info]
      (let [keyframe-idx (:drag-id drag-info)
            position (x-to-position mx width)
            clamped-pos (max 0.0 (min 1.0 position))
            new-idx (when (and (int? keyframe-idx) (< -1 keyframe-idx (count keyframes)))
                      (->> (map-indexed vector keyframes)
                           (map (fn [[i kf]] [i (if (= i keyframe-idx) clamped-pos (:position kf))]))
                           (sort-by second)
                           (map first)
                           (keep-indexed (fn [sorted-i i] (when (= i keyframe-idx) sorted-i)))
                           first))]
        (when on-move
          (cond-> {:dispatch (assoc on-move
                                    :keyframe-idx keyframe-idx
                                    :new-position clamped-pos)}
            new-idx (assoc :drag-id new-idx)))))

    :on-hover
    (fn [mx my keyframes drag-info]
      (let [hover-idx (find-closest-keyframe mx my keyframes width height 15)]
        {:hover-id hover-idx
         :cursor (if hover-idx "hand" "crosshair")}))}))
