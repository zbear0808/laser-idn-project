(ns laser-show.timeline.editor-defaults
  "The timeline editor's defaults, in one place for the app state's
   domains, the editor's handlers and its views. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.quantize :as quantize]))

(def browser-width-bounds
  "[min max] width of the timeline editor's browser sidebar, px."
  [200.0 520.0])

(def default-browser-width 280.0)

(def default-grid-step 0.25)

(defn clamp-browser-width
  "Clamp browser sidebar width into browser-width-bounds, defaulting non-finite
   values to default-browser-width."
  ^double [w]
  (let [[lo hi] browser-width-bounds
        v (or (cue-timing/finite w) default-browser-width)]
    (Math/clamp (double v) (double lo) (double hi))))

(defn grid-step
  "The active snap step in beats from snap prefs, or default-grid-step."
  ^double [snap]
  (let [v (when (:enabled? snap) (cue-timing/finite (:value snap)))]
    (if (and v (pos? (double v))) (double v) default-grid-step)))

(def simplify-epsilon
  "How far, in value (0 to 1), Simplify Automation may move the line."
  0.02)

(def default-view
  "A show's editor view state before it is touched ([:ui :timeline-editor
   show-id]). Zoom and scroll are the editor's own. :shown-lanes and
   :hidden-lanes are {owner [lane …]}: a track's or folder's id and
   [effect-id key], or :master and a fader slot."
  {:selection #{}
   :cursor-beat 0.0
   :shown-lanes {}
   :hidden-lanes {}
   :folded-lanes #{}
   :soloed #{}
   :track-heights {}
   :audition {}})

(defn view
  "A show's editor view state as stored ([:ui :timeline-editor show-id],
   nil before it is touched) over default-view."
  [stored]
  (merge default-view stored))

(def default-prefs
  "The editor-wide timeline preferences before any change ([:ui
   :timeline-prefs])."
  {:snap {:enabled? true :value default-grid-step}
   :add-panel {:open? false
               :preset-tab :geometric
               :effect-tab :shape
               :category :all
               :search ""
               :width default-browser-width}
   :inspector-open? true
   :ruler-mode :bars
   :detail-height layout/default-detail-height
   :quantize quantize/default-settings})
