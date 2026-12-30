(ns laser-show.views.components.visual-editors.spatial-canvas
  "A 2D canvas of points to drag (or a polygon to drag inside), on a grid with axes, in
   world coordinates, its bounds a handle's width inside its edge; arrow keys nudge."
  (:require [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input MouseButton KeyCode]
           [javafx.scene.text Font FontWeight TextAlignment]))

(def ^:private edge-inset 12.0)

(defn- inner [side] (- side (* 2 edge-inset)))

(defn world-to-canvas
  "The pixel [x y] of world point x y on a width × height canvas of bounds."
  [x y width height {:keys [x-min x-max y-min y-max]}]
  (let [canvas-x (+ edge-inset (* (/ (- x x-min) (- x-max x-min)) (inner width)))
        canvas-y (+ edge-inset (* (/ (- y-max y) (- y-max y-min)) (inner height)))]
    [canvas-x canvas-y]))

(defn- canvas-to-world
  [canvas-x canvas-y width height {:keys [x-min x-max y-min y-max]}]
  (let [x (+ x-min (* (/ (- canvas-x edge-inset) (inner width)) (- x-max x-min)))
        y (- y-max (* (/ (- canvas-y edge-inset) (inner height)) (- y-max y-min)))]
    [x y]))

(defn- clamp-to-bounds
  [x y {:keys [x-min x-max y-min y-max]}]
  [(u/clamp x x-min x-max)
   (u/clamp y y-min y-max)])

(defn- held-delta
  [delta values lo hi]
  (u/clamp delta (min 0.0 (- lo (reduce min values))) (max 0.0 (- hi (reduce max values)))))

(defn- draw-grid
  [^GraphicsContext gc width height bounds]
  (.setStroke gc cc/ve-grid)
  (.setLineWidth gc 0.5)
  (let [{:keys [x-min x-max y-min y-max]} bounds
        grid-step 0.5]
    (doseq [x (range x-min (+ x-max grid-step) grid-step)]
      (let [[cx _] (world-to-canvas x 0 width height bounds)]
        (.strokeLine gc cx 0 cx height)))
    (doseq [y (range y-min (+ y-max grid-step) grid-step)]
      (let [[_ cy] (world-to-canvas 0 y width height bounds)]
        (.strokeLine gc 0 cy width cy)))))

(defn- draw-coordinate-labels
  [^GraphicsContext gc width height bounds]
  (let [{:keys [x-min x-max y-min y-max]} bounds]
    (.setFill gc cc/ve-label)
    (.setFont gc (Font/font "System" 9.0))
    (.fillText gc (format "%.1f" x-min) 5 (- height 5))
    (.fillText gc (format "%.1f" x-max) (- width 35) (- height 5))
    (.fillText gc (format "%.1f" y-max) 5 12)
    (.fillText gc (format "%.1f" y-min) 5 (- height 20))))

(defn- draw-line
  [^GraphicsContext gc width height bounds {:keys [from to color line-width]} points-map]
  (when-let [from-point (get points-map from)]
    (when-let [to-point (get points-map to)]
      (let [[x1 y1] (world-to-canvas (:x from-point) (:y from-point) width height bounds)
            [x2 y2] (world-to-canvas (:x to-point) (:y to-point) width height bounds)]
        (.setStroke gc (if color (cc/color color) cc/ve-accent))
        (.setLineWidth gc line-width)
        (.strokeLine gc x1 y1 x2 y2)))))

(defn- draw-polygon
  [^GraphicsContext gc width height bounds {:keys [points color]} points-map]
  (when (seq points)
    (let [coords (for [point-id points
                       :let [point (get points-map point-id)]
                       :when point]
                   (world-to-canvas (:x point) (:y point) width height bounds))]
      (when (>= (count coords) 3)
        (let [xs (double-array (map first coords))
              ys (double-array (map second coords))]
          (.setFill gc (if color (cc/color color) cc/ve-accent-fill))
          (.fillPolygon gc xs ys (count coords)))))))

(defn- draw-rect
  [^GraphicsContext gc width height bounds {:keys [corners keep]} points-map]
  (let [[a b] (map points-map corners)]
    (when (and a b)
      (let [[ax ay] (world-to-canvas (:x a) (:y a) width height bounds)
            [bx by] (world-to-canvas (:x b) (:y b) width height bounds)
            x0 (min ax bx) y0 (min ay by) w (abs (- bx ax)) h (abs (- by ay))
            inverted? (or (> (:x a) (:x b)) (> (:y a) (:y b)))]
        (.setFill gc cc/ve-accent-fill)
        (cond
          (= :outside keep) (if inverted?
                              (.fillRect gc 0 0 width height)
                              (do (.fillRect gc 0 0 width y0)
                                  (.fillRect gc 0 (+ y0 h) width (- height y0 h))
                                  (.fillRect gc 0 y0 x0 h)
                                  (.fillRect gc (+ x0 w) y0 (- width x0 w) h)))
          inverted? nil
          :else (.fillRect gc x0 y0 w h))
        (.setStroke gc cc/ve-accent-light)
        (.setLineWidth gc 2)
        (.strokeRect gc x0 y0 w h)))))

(defn- draw-point
  [^GraphicsContext gc width x y radius color label hover? keyboard-selected?]
  (let [actual-radius (if hover? (+ radius 2) radius)
        offset (+ actual-radius 5)
        room? (< (+ x offset (* 8 (count label))) width)]
    (ci/draw-handle! gc x y actual-radius (when (or hover? keyboard-selected?) (cc/color color 0.3)) (cc/color color)
                     (if keyboard-selected? cc/ve-key-selected-ring cc/ve-handle-ring)
                     (if keyboard-selected? 2.5 1.5))
    (when label
      (.setFill gc cc/ve-point-label)
      (.setFont gc (Font/font "System" FontWeight/BOLD 10.0))
      (.setTextAlign gc (if room? TextAlignment/LEFT TextAlignment/RIGHT))
      (.fillText gc label (if room? (+ x offset) (- x offset)) (max 10.0 (- y actual-radius)))
      (.setTextAlign gc TextAlignment/LEFT))))

(defn- find-closest-point
  [mx my points width height bounds threshold]
  (:id (ci/nearest-within threshold
                          (fn [{:keys [x y]}]
                            (let [[cx cy] (world-to-canvas x y width height bounds)]
                              (Math/sqrt (+ (Math/pow (- mx cx) 2)
                                            (Math/pow (- my cy) 2)))))
                          points)))

(defn- point-in-polygon?
  [px py polygon-points]
  (when (>= (count polygon-points) 3)
    (let [n (count polygon-points)]
      (loop [i 0
             j (dec n)
             inside? false]
        (if (< i n)
          (let [[xi yi] (nth polygon-points i)
                [xj yj] (nth polygon-points j)
                intersect? (and (or (and (> yi py) (<= yj py))
                                    (and (> yj py) (<= yi py)))
                                (< px (+ xj (* (/ (- py yj) (- yi yj)) (- xi xj)))))]
            (recur (inc i) i (if intersect? (not inside?) inside?)))
          inside?)))))

(defn- check-polygon-hit
  [mx my polygon points-map width height bounds]
  (when (and polygon (seq (:points polygon)))
    (let [polygon-point-ids (:points polygon)
          polygon-coords (for [point-id polygon-point-ids
                               :let [point (get points-map point-id)]
                               :when point]
                           (world-to-canvas (:x point) (:y point) width height bounds))]
      (when (>= (count polygon-coords) 3)
        (point-in-polygon? mx my polygon-coords)))))

(defn- update-point-in-list
  [points point-id x y]
  (mapv (fn [p]
          (if (= (:id p) point-id)
            (assoc p :x x :y y)
            p))
        points))

(defn- update-points-in-list
  [points updates-map]
  (mapv (fn [p]
          (if-let [updates (get updates-map (:id p))]
            (merge p updates)
            p))
        points))

(defn spatial-canvas
  "The spatial canvas of :points in :bounds, with :lines, :polygon and :rect (the box
   two :corners span, filled inside for :keep :inside, around for :outside, nothing
   inside when inverted), sending :on-point-drag and :on-reset."
  [{:keys [width height bounds points lines polygon rect on-point-drag on-reset readout-key]}]

  (ci/interactive-canvas
   {:width width
    :height height
    :value points
    :pump? true
    :readout-key readout-key
    :draw-key [width height bounds lines polygon rect]
    :cursor "crosshair"

    :initial-drag-state {:keyboard-selected-id (some-> points first :id)}

    :render!
    (fn [^Canvas canvas points drag-info]
      (let [gc (.getGraphicsContext2D canvas)
            points-map (u/map-into :id points)]
        (.clearRect gc 0 0 width height)
        (ci/draw-background! gc width height cc/ve-bg)
        (draw-grid gc width height bounds)
        (let [[x y] (world-to-canvas 0 0 width height bounds)]
          (ci/draw-axes! gc width height x y cc/ve-axis cc/ve-origin))
        (draw-coordinate-labels gc width height bounds)
        (when polygon
          (draw-polygon gc width height bounds polygon points-map))
        (when rect
          (draw-rect gc width height bounds rect points-map))
        (doseq [line lines]
          (draw-line gc width height bounds line points-map))
        (doseq [{:keys [id x y color label]} (vals points-map)]
          (let [[cx cy] (world-to-canvas x y width height bounds)
                hover? (= id (:hover-id drag-info))
                keyboard-selected? (= id (:keyboard-selected-id drag-info))]
            (draw-point gc width cx cy 6 color label hover? keyboard-selected?)))))

    :on-press
    (fn [mx my button points _drag-info]
      (let [points-map (u/map-into :id points)
            hit-point-id (find-closest-point mx my (vals points-map) width height bounds 10)
            [wx wy] (canvas-to-world mx my width height bounds)]
        (if (= button MouseButton/SECONDARY)
          (when on-reset {:dispatch on-reset})

          (cond
            hit-point-id
            {:drag-start true
             :drag-id hit-point-id
             :drag-updates {:drag-type :point
                            :drag-start-world [wx wy]
                            :initial-points points-map
                            :keyboard-selected-id hit-point-id}}

            (and polygon (check-polygon-hit mx my polygon points-map width height bounds))
            {:drag-start true
             :drag-id :polygon
             :drag-updates {:drag-type :polygon
                            :drag-start-world [wx wy]
                            :initial-points points-map}}

            :else nil))))

    :on-drag
    (fn [mx my points drag-info]
      (let [[wx wy] (canvas-to-world mx my width height bounds)
            drag-type (:drag-type drag-info)]
        (case drag-type
          :point
          (let [[clamped-x clamped-y] (clamp-to-bounds wx wy bounds)
                point-id (:drag-id drag-info)]
            (when on-point-drag
              {:dispatch (assoc on-point-drag
                                :point-id point-id
                                :x (double clamped-x)
                                :y (double clamped-y))
               :preview-value (update-point-in-list points point-id clamped-x clamped-y)}))

          :polygon
          (let [[start-wx start-wy] (:drag-start-world drag-info)
                initial-points (:initial-points drag-info)
                polygon-point-ids (:points polygon)
                moving (keep initial-points polygon-point-ids)
                dx (held-delta (- wx start-wx) (map :x moving) (:x-min bounds) (:x-max bounds))
                dy (held-delta (- wy start-wy) (map :y moving) (:y-min bounds) (:y-max bounds))

                updates-map (into {}
                                  (for [point-id polygon-point-ids
                                        :let [initial-point (get initial-points point-id)]
                                        :when initial-point]
                                    (let [new-x (+ (:x initial-point) dx)
                                          new-y (+ (:y initial-point) dy)
                                          [clamped-x clamped-y] (clamp-to-bounds new-x new-y bounds)]
                                      [point-id {:x clamped-x :y clamped-y}])))

                events (for [[point-id {:keys [x y]}] updates-map]
                         (assoc on-point-drag
                                :point-id point-id
                                :x (double x)
                                :y (double y)))]
            (when (seq events)
              {:dispatch (vec events)
               :preview-value (update-points-in-list points updates-map)}))

          nil)))

    :on-hover
    (fn [mx my points _drag-info]
      (let [points-map (u/map-into :id points)
            hover-point-id (find-closest-point mx my (vals points-map) width height bounds 10)
            inside-polygon? (and polygon
                                 (not hover-point-id)
                                 (check-polygon-hit mx my polygon points-map width height bounds))]
        {:hover-id hover-point-id
         :cursor (cond
                   hover-point-id "hand"
                   inside-polygon? "move"
                   :else "crosshair")}))

    :on-key
    (fn [^KeyCode code shift? points drag-info]
      (let [fine-step 0.005
            coarse-step 0.02
            step (if shift? coarse-step fine-step)
            selected-id (:keyboard-selected-id drag-info)
            points-map (u/map-into :id points)]

        (cond
          (= code KeyCode/TAB)
          (let [point-ids (mapv :id points)
                current-idx (.indexOf point-ids selected-id)
                next-idx (if shift?
                           (mod (dec current-idx) (count point-ids))
                           (mod (inc current-idx) (count point-ids)))
                next-id (nth point-ids next-idx)]
            {:consumed? true
             :drag-updates {:keyboard-selected-id next-id}})

          (and selected-id (#{KeyCode/LEFT KeyCode/RIGHT KeyCode/UP KeyCode/DOWN} code))
          (let [[dx dy] (condp = code
                          KeyCode/LEFT [(- step) 0.0]
                          KeyCode/RIGHT [step 0.0]
                          KeyCode/UP [0.0 step]
                          KeyCode/DOWN [0.0 (- step)])]
            (when-let [point (get points-map selected-id)]
              (let [new-x (+ (:x point) dx)
                    new-y (+ (:y point) dy)
                    [clamped-x clamped-y] (clamp-to-bounds new-x new-y bounds)]
                (when on-point-drag
                  {:dispatch (assoc on-point-drag
                                    :point-id selected-id
                                    :x (double clamped-x)
                                    :y (double clamped-y))
                   :consumed? true
                   :preview-value (update-point-in-list points selected-id clamped-x clamped-y)})))))))}))
