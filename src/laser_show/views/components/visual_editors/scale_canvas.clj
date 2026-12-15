(ns laser-show.views.components.visual-editors.scale-canvas
  "The scale canvas: a rectangle scaled about its centre by 8 handles, negative to
   mirror; with :uniform? every handle sets both axes to one scale, as the effect then
   scales Y by X. Right-click resets, arrow keys nudge."
  (:require [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input MouseButton KeyCode]))

(def ^:private handle-radius 6)
(def ^:private base-rect-size 0.4)
(def ^:private min-scale -5.0)
(def ^:private max-scale 5.0)

(def ^:private handle-defs
  [{:id :tl :axis :both :pos-fn (fn [x-half y-half] [(- x-half) y-half])}
   {:id :t  :axis :y    :pos-fn (fn [_x-half y-half] [0 y-half])}
   {:id :tr :axis :both :pos-fn (fn [x-half y-half] [x-half y-half])}
   {:id :l  :axis :x    :pos-fn (fn [x-half _y-half] [(- x-half) 0])}
   {:id :r  :axis :x    :pos-fn (fn [x-half _y-half] [x-half 0])}
   {:id :bl :axis :both :pos-fn (fn [x-half y-half] [(- x-half) (- y-half)])}
   {:id :b  :axis :y    :pos-fn (fn [_x-half y-half] [0 (- y-half)])}
   {:id :br :axis :both :pos-fn (fn [x-half y-half] [x-half (- y-half)])}])

(defn- scale-to-canvas
  [scale base-size max-size]
  (* (Math/abs scale) base-size max-size))

(defn- world-to-canvas
  [wx wy cx cy]
  [(+ cx wx) (- cy wy)])

(defn- canvas-to-world
  [px py cx cy]
  [(- px cx) (- cy py)])

(defn- clamp-scale
  [s]
  (u/clamp s min-scale max-scale))

(defn- calculate-handle-positions
  [x-scale y-scale cx cy base-size max-size]
  (let [x-half (scale-to-canvas x-scale base-size max-size)
        y-half (scale-to-canvas y-scale base-size max-size)
        x-sign (if (neg? x-scale) -1 1)
        y-sign (if (neg? y-scale) -1 1)]
    (u/map-into
     :id
     (fn [{:keys [pos-fn]}]
       (let [[wx wy] (pos-fn (* x-sign x-half) (* y-sign y-half))
             [px py] (world-to-canvas wx wy cx cy)]
         {:x px :y py}))
     handle-defs)))

(defn- draw-grid
  [^GraphicsContext gc width height cx cy]
  (.setStroke gc cc/ve-grid)
  (.setLineWidth gc 0.5)
  (let [step 30]
    (doseq [offset (range step (/ width 2) step)]
      (.strokeLine gc (+ cx offset) 0 (+ cx offset) height)
      (.strokeLine gc (- cx offset) 0 (- cx offset) height))
    (doseq [offset (range step (/ height 2) step)]
      (.strokeLine gc 0 (+ cy offset) width (+ cy offset))
      (.strokeLine gc 0 (- cy offset) width (- cy offset)))))

(defn- draw-rectangle
  [^GraphicsContext gc cx cy x-half y-half x-scale y-scale]
  (let [x-sign (if (neg? x-scale) -1 1)
        y-sign (if (neg? y-scale) -1 1)
        left (- cx (* x-sign x-half))
        right (+ cx (* x-sign x-half))
        top (- cy (* y-sign y-half))
        bottom (+ cy (* y-sign y-half))
        x (min left right)
        y (min top bottom)
        w (Math/abs (- right left))
        h (Math/abs (- bottom top))]
    (.setFill gc cc/ve-accent-wash)
    (.fillRect gc x y w h)
    (.setStroke gc cc/ve-accent-light)
    (.setLineWidth gc 2.0)
    (.strokeRect gc x y w h)
    (when (neg? x-scale)
      (.setStroke gc cc/ve-mirror)
      (.setLineWidth gc 1.0)
      (.strokeLine gc cx cy (- cx 15) (- cy 10))
      (.strokeLine gc (- cx 15) (- cy 10) (- cx 15) (- cy 5)))
    (when (neg? y-scale)
      (.setStroke gc cc/ve-mirror)
      (.setLineWidth gc 1.0)
      (.strokeLine gc cx cy (+ cx 10) (- cy 15))
      (.strokeLine gc (+ cx 10) (- cy 15) (+ cx 5) (- cy 15)))))

(defn- draw-handle
  [^GraphicsContext gc x y handle-id axis hover-id dragging-id]
  (let [is-hover? (= handle-id hover-id)
        is-dragging? (= handle-id dragging-id)
        radius (if (or is-hover? is-dragging?) (+ handle-radius 2) handle-radius)
        base-color (case axis
                     :x "#4CAF50"
                     :y "#2196F3"
                     :both "#FFC107")]
    (ci/draw-handle! gc x y radius (when (or is-hover? is-dragging?) (cc/color base-color 0.3))
                     (cc/color base-color (if is-dragging? 1.0 0.9)) cc/ve-handle-ring 1.5)))

(defn- draw-handles
  [^GraphicsContext gc handle-positions hover-id dragging-id]
  (doseq [{:keys [id axis]} handle-defs]
    (when-let [{:keys [x y]} (get handle-positions id)]
      (draw-handle gc x y id axis hover-id dragging-id))))

(defn- find-closest-handle
  [mx my handle-positions threshold]
  (:id (ci/nearest-within threshold
                          (fn [{:keys [id]}]
                            (when-let [{:keys [x y]} (get handle-positions id)]
                              (let [dx (- mx x)
                                    dy (- my y)]
                                (Math/sqrt (+ (* dx dx) (* dy dy))))))
                          handle-defs)))

(defn- calculate-new-scale
  [handle-id mx my cx cy base-size max-size x-scale y-scale uniform?]
  (let [[wx wy] (canvas-to-world mx my cx cy)
        handle-def (u/seek #(= (:id %) handle-id) handle-defs)
        axis (:axis handle-def)
        base-pixel-size (* base-size max-size)
        raw-x-scale (if (pos? base-pixel-size)
                      (/ (Math/abs wx) base-pixel-size)
                      1.0)
        raw-y-scale (if (pos? base-pixel-size)
                      (/ (Math/abs wy) base-pixel-size)
                      1.0)
        x-sign (if (neg? wx) -1 1)
        y-sign (if (pos? wy) 1 -1)
        [new-x new-y]
        (if uniform?
          (let [v (* (if (= :y axis) y-sign x-sign)
                     (clamp-scale (case axis
                                    :x raw-x-scale
                                    :y raw-y-scale
                                    :both (/ (+ raw-x-scale raw-y-scale) 2.0))))]
            [v v])
          (case axis
            :x [(* x-sign (clamp-scale raw-x-scale)) y-scale]
            :y [x-scale (* y-sign (clamp-scale raw-y-scale))]
            :both [(* x-sign (clamp-scale raw-x-scale))
                   (* y-sign (clamp-scale raw-y-scale))]))]
    [new-x new-y]))

(defn scale-canvas
  "The scale canvas at :x-scale :y-scale (-5 to 5): :margin px around the reach of scale
   2.5, :pick-radius px to pick a handle; :on-scale-change gets the new scales as :x and
   :y (a spatial-params event's), :on-reset is sent as it is."
  [{:keys [width height margin pick-radius x-scale y-scale uniform? on-scale-change on-reset readout-key]}]

  (let [cx (/ width 2.0)
        cy (/ height 2.0)
        max-size (- (min cx cy) margin)
        base-size base-rect-size
        fine-step 0.05
        coarse-step 0.25]
    (ci/interactive-canvas
     {:width  width
      :height height
      :value {:x x-scale :y y-scale}
      :pump? true
      :readout-key readout-key
      :draw-key [width height margin]
      :cursor "crosshair"

      :render!
      (fn [^Canvas canvas state drag-info]
        (let [gc (.getGraphicsContext2D canvas)
              {:keys [x y]} state
              x-half (scale-to-canvas x base-size max-size)
              y-half (scale-to-canvas y base-size max-size)
              handle-positions (calculate-handle-positions x y cx cy base-size max-size)]
          (ci/draw-background! gc width height cc/ve-bg)
          (draw-grid gc width height cx cy)
          (ci/draw-axes! gc width height cx cy cc/ve-axis cc/ve-origin)
          (draw-rectangle gc cx cy x-half y-half x y)
          (draw-handles gc handle-positions
                        (:hover-id drag-info)
                        (:drag-id drag-info))))

      :on-press
      (fn [mx my button state _drag-info]
        (cond
          (= button MouseButton/SECONDARY)
          {:dispatch on-reset}

          (= button MouseButton/PRIMARY)
          (let [{:keys [x y]} state
                handle-positions (calculate-handle-positions x y cx cy base-size max-size)
                hit-handle (find-closest-handle mx my handle-positions pick-radius)]
            (when hit-handle
              {:drag-start true
               :drag-id hit-handle}))))

      :on-drag
      (fn [mx my state drag-info]
        (let [{:keys [x y]} state
              handle-id (:drag-id drag-info)
              [new-x new-y] (calculate-new-scale handle-id mx my cx cy
                                                 base-size max-size x y uniform?)]
          {:preview-value {:x new-x :y new-y}
           :dispatch (when on-scale-change
                       (assoc on-scale-change :x new-x :y new-y))}))

      :on-hover
      (fn [mx my state _drag-info]
        (let [{:keys [x y]} state
              handle-positions (calculate-handle-positions x y cx cy base-size max-size)
              hit-handle (find-closest-handle mx my handle-positions pick-radius)]
          {:hover-id hit-handle
           :cursor (if hit-handle "hand" "crosshair")}))

      :on-key
      (fn [key-code shift? state _drag-info]
        (when (or (= key-code KeyCode/LEFT)
                  (= key-code KeyCode/RIGHT)
                  (= key-code KeyCode/UP)
                  (= key-code KeyCode/DOWN))
          (let [{:keys [x y]} state
                step (if shift? coarse-step fine-step)
                [dx dy] (condp = key-code
                          KeyCode/LEFT  [(- step) 0]
                          KeyCode/RIGHT [step 0]
                          KeyCode/UP    [0 step]
                          KeyCode/DOWN  [0 (- step)])
                [new-x new-y]
                (if uniform?
                  (let [v (clamp-scale (+ x (if (not= dx 0) dx dy)))]
                    [v v])
                  [(clamp-scale (+ x dx))
                   (clamp-scale (+ y dy))])]
            {:dispatch (when on-scale-change
                         (assoc on-scale-change :x new-x :y new-y))
             :consumed? true})))})))
