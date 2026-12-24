(ns laser-show.views.components.visual-editors.timeline.viewport
  "Moving the timeline editor's view (timeline.layout), local view state. Each fn takes
   the editor's viewport, {:swap-state :content-beats :content-height}: values, equal
   from one scroll to the next, so what is given one renders only when the content
   changes. FX thread."
  (:require [laser-show.timeline.layout :as layout])
  (:import [javafx.scene.input ScrollEvent]))

(defn- moved
  [state {:keys [content-beats content-height]} f args]
  (update state :view #(layout/clamp-view (apply f % args) content-beats content-height)))

(defn zoom-view!
  "The view becomes (f view & args), kept inside the content."
  [{:keys [swap-state] :as viewport} f & args]
  (swap-state moved viewport f args))

(defn scroll-view!
  "zoom-view!, and the editor stops following the playhead."
  [{:keys [swap-state] :as viewport} f & args]
  (swap-state #(assoc (moved % viewport f args) :follow? false)))

(defn- zoom-middle
  [{:keys [width] :as view} factor]
  (layout/zoom-at view (/ (double width) 2.0) factor))

(defn zoom-by!
  "Zooms by factor about the middle of the lanes."
  [viewport factor]
  (zoom-view! viewport zoom-middle factor))

(defn zoom-to!
  "Zooms to zoom px a beat about the middle of the lanes."
  [viewport zoom]
  (zoom-view! viewport #(zoom-middle % (/ (double zoom) (double (:zoom %))))))

(defn fit!
  "Zooms so the whole content shows."
  [{:keys [content-beats] :as viewport}]
  (zoom-view! viewport layout/fit content-beats))

(defn on-wheel!
  "A wheel tick: with Shortcut or Control it zooms at the pointer; sideways or with
   Shift it scrolls along, else up and down."
  [viewport ^ScrollEvent e]
  (let [dx (.getDeltaX e) dy (.getDeltaY e)]
    (cond
      (or (.isShortcutDown e) (.isControlDown e))
      (zoom-view! viewport layout/zoom-at (.getX e) (if (pos? dy) 1.15 (/ 1.0 1.15)))

      (or (.isShiftDown e) (> (Math/abs dx) (Math/abs dy)))
      (scroll-view! viewport layout/scroll-by (- (if (zero? dx) dy dx)) 0)

      :else
      (scroll-view! viewport layout/scroll-by 0 (- dy)))
    (.consume e)))
