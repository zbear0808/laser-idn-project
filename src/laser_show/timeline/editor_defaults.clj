(ns laser-show.timeline.editor-defaults
  "The timeline editor's defaults, in one place for the app state's
   domains, the editor's handlers and its views. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.timeline.quantize :as quantize]))

(def default-grid-step 0.25)

(defn grid-step
  "The active snap step in beats from snap prefs, or default-grid-step."
  ^double [snap]
  (let [v (when (:enabled? snap) (cue-timing/finite (:value snap)))]
    (if (and v (pos? (double v))) (double v) default-grid-step)))

(def simplify-epsilon
  "How far, in value (0 to 1), Simplify Automation may move the line."
  0.02)

(def default-view
  "A show's editor view state before it is touched ([:ui :timeline-editor id]).
   :shown-lanes and :hidden-lanes are {track-id [[effect-id key] …] :master [slot …]},
   a clip's under its own id. :open-clips {track-id clip-id} show their effects, the lanes
   of those in :open-effects, groups in :folded-groups folded.
   :write-curves holds the effects whose hand edits set points at the marker.
   Zoom and scroll are the editor's own."
  {:selection #{}
   :cursor-beat 0.0
   :shown-lanes {}
   :hidden-lanes {}
   :folded-lanes #{}
   :open-clips {}
   :open-effects #{}
   :folded-groups #{}
   :write-curves #{}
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
   :add-panel {:preset-tab :geometric
               :effect-tab :shape
               :category :all
               :search ""}
   :ruler-mode :bars
   :quantize quantize/default-settings})
