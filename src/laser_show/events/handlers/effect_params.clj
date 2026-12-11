(ns laser-show.events.handlers.effect-params
  "Pure helpers for effect parameter manipulation.
   
   Works with any effect regardless of where it lives in state:
   - Effect chains: [:chains :effect-chains [col row] :items ...]
   - Cue chain items: [:chains :cue-chains [col row] :items ... :effects ...]  
   - Projector effects: [:chains :projector-effects id :items ...]
   
   All functions are path-agnostic and take explicit paths to the effect's
   :params map. This allows the same logic to be reused across different
   domains without duplication."
  (:require [laser-show.animation.effects.curves :as curves]
            [laser-show.common.util :as u]))

(defn- curve-points-path
  [params-path channel]
  (conj params-path (keyword (str (name channel) "-curve-points"))))

(defn add-curve-point
  "Add a new point to a curve, maintaining sorted order by X coordinate.
   params-path is the effect's :params map, channel :r, :g or :b, and x
   and y are normalized (0.0-1.0)."
  [state params-path channel x y]
  (let [curve-path (curve-points-path params-path channel)
        current-points (get-in state curve-path curves/identity-points)
        new-point [(double x) (double y)]
        new-points (->> (conj current-points new-point)
                        (sort-by first)
                        vec)]
    (assoc-in state curve-path new-points)))

(defn curve-point-idx
  "The index of channel's first curve point equal to point ([x y]) under
   params-path in state, or nil."
  [state params-path channel point]
  (u/index-where #(= point %) (get-in state (curve-points-path params-path channel) curves/identity-points)))

(defn update-curve-point
  "Update a curve point at the given index.
   Corner points (first/last) can only move in Y direction to maintain curve bounds.
   Non-corner points can move freely and will be re-sorted by X.
   params-path is the effect's :params map, channel :r, :g or :b, and x
   and y are normalized (0.0-1.0)."
  [state params-path channel point-idx x y]
  (let [curve-path (curve-points-path params-path channel)
        current-points (get-in state curve-path curves/identity-points)
        num-points (count current-points)
        is-corner? (or (= point-idx 0) (= point-idx (dec num-points)))
        current-point (nth current-points point-idx [0.0 0.0])
        updated-point (if is-corner?
                        [(first current-point) (double y)]
                        [(double x) (double y)])
        updated-points (assoc current-points point-idx updated-point)
        sorted-points (->> updated-points
                          (sort-by first)
                          vec)]
    (assoc-in state curve-path sorted-points)))

(defn remove-curve-point
  "Remove a curve point at the given index.
   Corner points (first/last) cannot be removed - they define the curve bounds.
   params-path is the effect's :params map, channel :r, :g or :b."
  [state params-path channel point-idx]
  (let [curve-path (curve-points-path params-path channel)
        current-points (get-in state curve-path curves/identity-points)
        num-points (count current-points)
        is-corner? (or (= point-idx 0) (= point-idx (dec num-points)))]
    (if is-corner?
      state
      (assoc-in state curve-path (u/remove-at current-points point-idx)))))

(defn update-spatial-params
  "Update x/y parameters from spatial drag operation.
   Uses param-map to translate point-id to actual parameter keys.
   params-path is the effect's :params map, point-id the dragged point
   (:center, :tl, :tr, :br, :bl), x and y in world space, and param-map
   {point-id {:x param-key :y param-key}}, e.g. {:center {:x :x :y :y} :tl
   {:x :tl-x :y :tl-y}}. Unchanged when point-id isn't in param-map."
  [state params-path point-id x y param-map]
  (let [point-params (get param-map point-id)]
    (if point-params
      (let [x-key (:x point-params)
            y-key (:y point-params)]
        (-> state
            (assoc-in (conj params-path x-key) x)
            (assoc-in (conj params-path y-key) y)))
      state)))

(defn update-scale-params
  "Update x-scale and y-scale parameters from scale drag operation.
   params-path is the effect's :params map."
  [state params-path x-scale y-scale]
  (-> state
      (assoc-in (conj params-path :x-scale) x-scale)
      (assoc-in (conj params-path :y-scale) y-scale)))

(defn reset-params
  "Reset effect parameters to their default values.
   Uses the defaults-map to determine what values to reset to.
   params-path is the effect's :params map, defaults-map {param-key
   default}, e.g. {:angle 0.0} or {:scale-x 1.0 :scale-y 1.0}."
  [state params-path defaults-map]
  (reduce (fn [s [k v]]
            (assoc-in s (conj params-path k) v))
          state
          defaults-map))

(defn set-active-curve-channel
  "Set which curve channel (R/G/B) is currently active in the UI.
   This is UI state, not effect state, so it uses a different path.
   ui-path is the curve editor's UI state, channel :r, :g or :b."
  [state ui-path channel]
  (assoc-in state (conj ui-path :active-curve-channel) channel))
