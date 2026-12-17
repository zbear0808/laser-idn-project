(ns laser-show.views.components.visual-editors.bend-canvas
  "The bend canvas: the field (±1, of ±1.3 shown) and its line as Bend bends it at
   :amount and :squareness (shape/bent-x, bent-y). The middle handle drags up and down
   for Amount, either shoulder (the line's points at x = ±0.5) sideways for Squareness.
   Arrow keys nudge, up and down Amount, left and right Squareness; right-click resets."
  (:require [laser-show.animation.effects.shape :as shape]
            [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input KeyCode MouseButton]))

(def ^:private view-half 1.3)

(def ^:private shoulder 0.5)

(def ^:private shoulder-reach
  (* 0.5 shoulder (- 1.0 (* shoulder shoulder))))

(def ^:private samples 48)

(def ^:private handle-radius 6)

(def ^:private fine-step 0.05)

(def ^:private coarse-step 0.25)

(defn- px-per-unit
  ^double [side]
  (/ (* 0.5 (double side)) view-half))

(defn- to-canvas
  [[wx wy] cx cy k]
  [(+ cx (* (double wx) k)) (- cy (* (double wy) k))])

(defn- to-world
  [px py cx cy k]
  [(/ (- px cx) k) (/ (- cy py) k)])

(defn- in-view
  [[wx wy]]
  (let [edge (- view-half 0.05)]
    [(u/clamp wx (- edge) edge) (u/clamp wy (- edge) edge)]))

(defn- handle-points
  [{:keys [amount squareness]}]
  (let [a (double amount)
        s (double squareness)]
    {:middle [0.0 (shape/bent-y 0.0 0.0 a)]
     :left [(shape/bent-x (- shoulder) s) (shape/bent-y (- shoulder) 0.0 a)]
     :right [(shape/bent-x shoulder s) (shape/bent-y shoulder 0.0 a)]}))

(defn- handle-positions
  [value cx cy k]
  (update-vals (handle-points value) #(to-canvas (in-view %) cx cy k)))

(defn- draw-field!
  [^GraphicsContext gc width height cx cy k]
  (.setStroke gc cc/ve-grid)
  (.setLineWidth gc 0.5)
  (doseq [f [-0.5 0.5]]
    (let [[gx gy] (to-canvas [f f] cx cy k)]
      (.strokeLine gc gx 0 gx height)
      (.strokeLine gc 0 gy width gy)))
  (ci/draw-axes! gc width height cx cy cc/ve-axis cc/ve-origin)
  (let [[x0 y0] (to-canvas [-1.0 1.0] cx cy k)
        side (* 2.0 k)]
    (.setStroke gc cc/ve-outline)
    (.setLineWidth gc 1.0)
    (.strokeRect gc x0 y0 side side)))

(defn- draw-line!
  [^GraphicsContext gc {:keys [amount squareness]} cx cy k]
  (let [a (double amount)
        s (double squareness)
        pts (for [i (range (inc samples))
                  :let [x (- (/ (* 2.0 i) samples) 1.0)]]
              (to-canvas [(shape/bent-x x s) (shape/bent-y x 0.0 a)] cx cy k))]
    (.setStroke gc cc/ve-accent-light)
    (.setLineWidth gc 2.5)
    (.strokePolyline gc (double-array (map first pts)) (double-array (map second pts)) (count pts))))

(defn- draw-handles!
  [^GraphicsContext gc positions hover-id drag-id]
  (doseq [[id [hx hy]] positions]
    (let [dragging? (= id drag-id)
          lit? (or dragging? (= id hover-id))]
      (ci/draw-handle! gc hx hy (if lit? (+ handle-radius 2) handle-radius)
                       (when lit? (if dragging? cc/ve-handle-drag-glow cc/ve-handle-glow))
                       (if dragging? cc/ve-handle-drag cc/ve-handle) cc/ve-handle-ring 1.5))))

(defn- nearest-handle
  [mx my positions pick-radius]
  (first (ci/nearest-within pick-radius
                            (fn [[_ [hx hy]]] (Math/hypot (- (double mx) (double hx)) (- (double my) (double hy))))
                            positions)))

(defn- clamp-to
  [[lo hi] v]
  (u/clamp v lo hi))

(defn- dragged-value
  [handle-id [wx wy] value bounds]
  (case handle-id
    :middle (assoc value :amount (clamp-to (:amount bounds) wy))
    (:left :right) (assoc value :squareness (clamp-to (:squareness bounds)
                                                      (/ (- (Math/abs (double wx)) shoulder) shoulder-reach)))))

(defn- sent
  [on-bend-change {:keys [amount squareness]}]
  (when on-bend-change
    (assoc on-bend-change :x squareness :y amount)))

(defn bend-canvas
  "The bend canvas at :amount and :squareness, each within :bounds {:amount [lo hi]
   :squareness [lo hi]}, :pick-radius px to pick a handle; :on-bend-change gets :x the
   squareness and :y the amount (a spatial-params event's), :on-reset is sent as it is."
  [{:keys [width height pick-radius amount squareness bounds on-bend-change on-reset readout-key]}]
  (let [cx (/ width 2.0)
        cy (/ height 2.0)
        k (px-per-unit (min width height))]
    (ci/interactive-canvas
     {:width width
      :height height
      :value {:amount amount :squareness squareness}
      :pump? true
      :readout-key readout-key
      :draw-key [width height]
      :cursor "crosshair"

      :render!
      (fn [^Canvas canvas value drag-info]
        (let [gc (.getGraphicsContext2D canvas)]
          (ci/draw-background! gc width height cc/ve-bg)
          (draw-field! gc width height cx cy k)
          (draw-line! gc value cx cy k)
          (draw-handles! gc (handle-positions value cx cy k) (:hover-id drag-info) (:drag-id drag-info))))

      :on-press
      (fn [mx my button value _drag-info]
        (cond
          (= button MouseButton/SECONDARY)
          {:dispatch on-reset}

          (= button MouseButton/PRIMARY)
          (when-let [id (nearest-handle mx my (handle-positions value cx cy k) pick-radius)]
            {:drag-start true
             :drag-id id})))

      :on-drag
      (fn [mx my value drag-info]
        (let [new-value (dragged-value (:drag-id drag-info) (to-world mx my cx cy k) value bounds)]
          {:preview-value new-value
           :dispatch (sent on-bend-change new-value)}))

      :on-hover
      (fn [mx my value _drag-info]
        (let [id (nearest-handle mx my (handle-positions value cx cy k) pick-radius)]
          {:hover-id id
           :cursor (case id
                     :middle "v-resize"
                     (:left :right) "h-resize"
                     "crosshair")}))

      :on-key
      (fn [key-code shift? value _drag-info]
        (let [step (if shift? coarse-step fine-step)
              nudge (fn [param delta] (update value param #(clamp-to (get bounds param) (+ (double %) delta))))
              new-value (condp = key-code
                          KeyCode/UP (nudge :amount step)
                          KeyCode/DOWN (nudge :amount (- step))
                          KeyCode/RIGHT (nudge :squareness step)
                          KeyCode/LEFT (nudge :squareness (- step))
                          nil)]
          (when new-value
            {:dispatch (sent on-bend-change new-value)
             :consumed? true})))})))
