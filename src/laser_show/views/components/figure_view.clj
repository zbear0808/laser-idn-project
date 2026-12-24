(ns laser-show.views.components.figure-view
  "A preset's picture in its parameter editor: the item alone, before its effects,
   moving at the show's tempo whether or not its cue plays (figure), and a strip of
   the preset's looks, each a small still picture to start from (looks-strip)."
  (:require [cljfx.api :as fx]
            [laser-show.animation.presets :as presets]
            [laser-show.common.timing :as timing]
            [laser-show.subs :as subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.preview :as preview])
  (:import [javafx.scene.canvas Canvas]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private look-side 46)

(def ^:private look-moment
  {:effective-beats 1.0 :time-ms 500.0})

(def ^:private ^:const max-step-ms
  100.0)

(defn advance
  "The figure's moment {:now-ns :time-ms :effective-beats} at now-ns, on from the last
   one at bpm: a new tempo goes on from there, and a gap (its window was hidden) counts
   as 100 ms at most. The first is 0."
  [{:keys [time-ms effective-beats] was :now-ns} now-ns bpm]
  (if was
    (let [ms (min max-step-ms (/ (double (- (long now-ns) (long was))) 1e6))]
      {:now-ns now-ns
       :time-ms (+ (double time-ms) ms)
       :effective-beats (+ (double effective-beats) (/ (* ms (double bpm)) 60000.0))})
    {:now-ns now-ns :time-ms 0.0 :effective-beats 0.0}))

(defn- redraw-figure!
  [^Canvas canvas _snapshot {:keys [preset-id params bpm]}]
  (let [props (.getProperties canvas)
        moment (advance (.get props ::moment) (timing/nanotime) bpm)]
    (.put props ::moment moment)
    (preview/draw-thumbnail! canvas (presets/generate-frame-with-params preset-id params moment) nil nil)))

(defn figure
  "The moving picture of preset-id with params, side px square."
  [{:keys [fx/context preset-id params side]}]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-figure!
   :every-ms 33
   :sample-every-interval? true
   :desc {:fx/type :canvas
          :id "figure-view"
          :width side
          :height side
          :user-data {:preset-id preset-id :params params :bpm (fx/sub-ctx context subs/bpm)}}})

(def ^:private look-draws
  (delay
    (into {}
          (for [{preset-id :id :keys [looks]} presets/all-presets
                {:keys [id]} looks
                :let [frame (presets/generate-frame-with-params preset-id (presets/look-params preset-id id) look-moment)]]
            [[preset-id id] (fn [canvas] (preview/draw-thumbnail! canvas frame nil nil))]))))

(defn looks-strip
  "preset-id's looks as buttons, each sending event with its :look-id."
  [{:keys [preset-id event]}]
  {:fx/type :flow-pane
   :id "looks-strip"
   :hgap 4
   :vgap 4
   :children (vec (for [{:keys [id] look-name :name} (:looks (presets/presets-by-id preset-id))]
                    {:fx/type :button
                     :fx/key [preset-id id]
                     :id (str "look-" (name id))
                     :text look-name
                     :content-display :top
                     :style-class ["button" "look-btn"]
                     :graphic {:fx/type :canvas
                               :width look-side
                               :height look-side
                               :draw (get @look-draws [preset-id id])}
                     :on-action (assoc event :look-id id)}))})
