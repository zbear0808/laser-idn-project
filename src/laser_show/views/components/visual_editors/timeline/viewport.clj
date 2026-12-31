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

(defn- zoom-view!
  [{:keys [swap-state] :as viewport} f & args]
  (swap-state moved viewport f args))

(defn scroll-view!
  "The view becomes (f view & args), kept inside the content, and the editor stops
   following the playhead."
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

(defn zoom-to-span!
  "Pushes the current zoom/scroll onto :zoom-stack and zooms to [from to]."
  [{:keys [swap-state] :as viewport} from to]
  (swap-state (fn [state]
                (let [prev (select-keys (:view state) [:zoom :scroll-beat])]
                  (-> state
                      (update :zoom-stack (fnil conj []) prev)
                      (moved viewport layout/zoom-to-span [from to]))))))

(defn zoom-back!
  "Pops the previous zoom/scroll from :zoom-stack."
  [{:keys [swap-state] :as viewport}]
  (swap-state (fn [state]
                (if-let [prev (peek (:zoom-stack state))]
                  (-> state
                      (update :zoom-stack pop)
                      (moved viewport merge [prev]))
                  state))))

(defn fit-height!
  "Scrolls vertically to the top so rows start in view."
  [viewport]
  (scroll-view! viewport assoc :scroll-y 0.0))

(defn reveal-beat!
  "Scrolls the lanes so beat shows, near their left edge, and stops following the
   playhead; nothing when it already shows."
  [{:keys [swap-state] :as viewport} beat]
  (swap-state (fn [{:keys [view] :as state}]
                (let [[from to] (layout/visible-beat-range view)
                      lead (* 0.1 (double (layout/visible-beats view)))]
                  (if (<= (double from) (double beat) (double to))
                    state
                    (assoc (moved state viewport assoc [:scroll-beat (max 0.0 (- (double beat) lead))])
                           :follow? false))))))

(defn toggle-follow!
  "Toggles follow playhead."
  [{:keys [swap-state]}]
  (swap-state update :follow? not))

(defn resume-follow!
  "Turns follow playhead back on."
  [{:keys [swap-state]}]
  (swap-state assoc :follow? true))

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
