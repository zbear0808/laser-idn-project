(ns laser-show.views.components.visual-editors.warp-canvas
  "The warp canvas: the field (±1) and Warp's 4 × 4 handles, with the lines through them
   as the effect bends them (warp/handles-xy). A handle drags, also past the canvas's
   edge; the view fits the furthest one, and holds still during a drag. Tab picks the
   next handle, arrows nudge it, a right-click puts the one under it at rest. A strip
   along the bottom, clear of the handles, reads out the selected one."
  (:require [laser-show.animation.warp :as warp]
            [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input KeyCode MouseButton]))

(def param-map
  "Each handle [i j]'s params {:x :x-i-j :y :y-i-j}, as a spatial-params event names
   them; column i from the left, row j from the bottom."
  (into {} (for [j (range warp/handle-size) i (range warp/handle-size)]
             [[i j] {:x (warp/handle-key :x i j) :y (warp/handle-key :y i j)}])))

(def ^:private handle-ids
  (vec (for [j (range warp/handle-size) i (range warp/handle-size)] [i j])))

(def ^:private rest-coords
  (mapv #(warp/handle-identity (warp/handle-key :x % 0)) (range warp/handle-size)))

(def ^:private nearest-reach 1.1)

(def ^:private edge-px 10.0)

(def ^:private readout-px 12.0)

(def ^:private samples 24)

(def ^:private handle-radius 5)

(def ^:private fine-step 0.005)

(def ^:private coarse-step 0.02)

(defn- position
  [value id]
  (let [{:keys [x y]} (param-map id)]
    [(double (get value x)) (double (get value y))]))

(defn- moved
  [value id [x y]]
  (let [ks (param-map id)]
    (assoc value (:x ks) x (:y ks) y)))

(defn- reach-of
  [value]
  (reduce max nearest-reach (map #(abs (double (get value %))) warp/handle-keys)))

(defn- shown-reach
  [value drag-info]
  (if (:dragging? drag-info) (:reach drag-info) (reach-of value)))

(defn- center
  [side]
  [(/ side 2.0) (/ (- side readout-px) 2.0)])

(defn- px-per-unit
  [side reach]
  (/ (- (second (center side)) edge-px) reach))

(defn- to-canvas
  [side reach [wx wy]]
  (let [[cx cy] (center side)
        k (px-per-unit side reach)]
    [(+ cx (* wx k)) (- cy (* wy k))]))

(defn- to-world
  [side reach [px py]]
  (let [[cx cy] (center side)
        k (px-per-unit side reach)]
    [(/ (- px cx) k) (/ (- cy py) k)]))

(defn- in-canvas
  [side [px py]]
  [(u/clamp px edge-px (- side edge-px)) (u/clamp py edge-px (- side readout-px edge-px))])

(defn- handle-px
  [side reach value id]
  (in-canvas side (to-canvas side reach (position value id))))

(defn- handle-at
  [side pick-radius value drag-info mx my]
  (let [reach (shown-reach value drag-info)]
    (ci/nearest-within pick-radius
                       (fn [id]
                         (let [[hx hy] (handle-px side reach value id)]
                           (Math/hypot (- mx hx) (- my hy))))
                       handle-ids)))

(defn- readout-text
  [value [i j :as id]]
  (let [[x y] (position value id)]
    (format "C%d R%d: %.2f, %.2f" (inc i) (inc j) x y)))

(defn- draw-field!
  [^GraphicsContext gc side reach]
  (let [[cx cy] (center side)
        [x0 y0] (to-canvas side reach [-1.0 1.0])
        field (* 2.0 (px-per-unit side reach))]
    (ci/draw-axes! gc side (- side readout-px) cx cy cc/ve-axis cc/ve-origin)
    (.setStroke gc cc/ve-outline)
    (.setLineWidth gc 1.0)
    (.strokeRect gc x0 y0 field field)))

(defn- draw-curve!
  [^GraphicsContext gc points]
  (.strokePolyline gc (double-array (map first points)) (double-array (map second points)) (count points)))

(defn- draw-surface!
  [^GraphicsContext gc side reach value]
  (let [h (warp/handle-array value)
        ts (map #(- (/ (* 2.0 %) samples) 1.0) (range (inc samples)))]
    (doseq [at rest-coords
            :let [edge? (== 1.0 (abs at))]]
      (.setStroke gc (if edge? cc/ve-accent-light cc/ve-accent))
      (.setLineWidth gc (if edge? 2.0 1.5))
      (draw-curve! gc (map #(to-canvas side reach (warp/handles-xy h % at)) ts))
      (draw-curve! gc (map #(to-canvas side reach (warp/handles-xy h at %)) ts)))))

(defn- draw-handles!
  [^GraphicsContext gc side reach value {:keys [hover-id drag-id selected-id]}]
  (doseq [id handle-ids]
    (let [[hx hy] (handle-px side reach value id)
          dragged? (= id drag-id)
          lit? (or dragged? (= id hover-id))
          selected? (= id selected-id)]
      (ci/draw-handle! gc hx hy (if lit? (+ handle-radius 2) handle-radius)
                       (when (or lit? selected?) (if dragged? cc/ve-handle-drag-glow cc/ve-handle-glow))
                       (if dragged? cc/ve-handle-drag cc/ve-handle)
                       (if selected? cc/ve-key-selected-ring cc/ve-handle-ring)
                       (if selected? 2.5 1.5)))))

(defn- draw-readout!
  [^GraphicsContext gc side value id]
  (.setFill gc cc/ve-point-label)
  (.setFont gc cc/tl-font-small)
  (.fillText gc (readout-text value id) 3 (- side 3)))

(defn- next-handle
  [id shift?]
  (nth handle-ids (mod ((if shift? dec inc) (.indexOf ^java.util.List handle-ids id)) (count handle-ids))))

(defn warp-canvas
  "The warp canvas, side px square, of :handles {param-key number} (all of
   warp/handle-keys), each coordinate held to :bounds [lo hi], :pick-radius px to pick
   one. :on-handle-change, a spatial-params event, gets :point-id [i j], :x and :y."
  [{:keys [side pick-radius handles bounds on-handle-change]}]
  (let [[lo hi] bounds
        change (fn [value id [x y]]
                 (let [at [(double (u/clamp x lo hi)) (double (u/clamp y lo hi))]]
                   {:preview-value (moved value id at)
                    :dispatch (assoc on-handle-change :point-id id :x (first at) :y (second at))}))]
    (ci/interactive-canvas
     {:id "warp-canvas"
      :width side
      :height side
      :value handles
      :pump? true
      :draw-key side
      :cursor "crosshair"
      :initial-drag-state {:selected-id (first handle-ids)}

      :render!
      (fn [^Canvas canvas value drag-info]
        (let [gc (.getGraphicsContext2D canvas)
              reach (shown-reach value drag-info)]
          (ci/draw-background! gc side side cc/ve-bg)
          (draw-field! gc side reach)
          (draw-surface! gc side reach value)
          (draw-readout! gc side value (:selected-id drag-info))
          (draw-handles! gc side reach value drag-info)))

      :on-press
      (fn [mx my button value drag-info]
        (when-let [id (handle-at side pick-radius value drag-info mx my)]
          (condp = button
            MouseButton/PRIMARY
            {:drag-start true
             :drag-id id
             :drag-updates {:selected-id id :reach (reach-of value)}}

            MouseButton/SECONDARY
            {:dispatch (:dispatch (change value id (position warp/handle-identity id)))
             :drag-updates {:selected-id id}}

            nil)))

      :on-drag
      (fn [mx my value {:keys [drag-id reach]}]
        (change value drag-id (to-world side reach [mx my])))

      :on-hover
      (fn [mx my value drag-info]
        (let [id (handle-at side pick-radius value drag-info mx my)]
          {:hover-id id
           :cursor (if id "hand" "crosshair")}))

      :on-key
      (fn [key-code shift? value {:keys [selected-id]}]
        (let [step (if shift? coarse-step fine-step)
              nudge (fn [dx dy]
                      (let [[x y] (position value selected-id)]
                        {:consumed? true
                         :dispatch (:dispatch (change value selected-id [(+ x dx) (+ y dy)]))}))]
          (condp = key-code
            KeyCode/TAB {:consumed? true :drag-updates {:selected-id (next-handle selected-id shift?)}}
            KeyCode/LEFT (nudge (- step) 0.0)
            KeyCode/RIGHT (nudge step 0.0)
            KeyCode/UP (nudge 0.0 step)
            KeyCode/DOWN (nudge 0.0 (- step))
            nil)))})))
