(ns laser-show.views.components.slider-meters
  "The Perform tab's Intensity and Morph meters, drawn from the show clock's newest tick
   (the snapshot's :faders) on each screen refresh, never app state: a bar and a
   percentage, \"–\" before the fader moves or while nothing is learned, \"not wired\"
   while the playing vibe follows neither."
  (:require [cljfx.api :as fx]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene Node]
           [javafx.scene.control Label ProgressBar]))

(defn- percent [value] (str (Math/round (* 100.0 (double value))) " %"))

(defn meter-text
  "\"Intensity 45 %\", \"Intensity –\" before the first value, then \" · show 80 %\"
   while a playing show's curve drives the slot, then \" · not wired\" while nothing
   follows it."
  ([label value wired?] (meter-text label value wired? nil))
  ([label value wired? show-value]
   (str label " " (if value (percent value) "–")
        (when show-value (str " · show " (percent show-value)))
        (when-not wired? " · not wired"))))

(defn- redraw-meter!
  [^Node node snapshot {:keys [slot label wired?]}]
  (let [value (get-in snapshot [:faders slot])]
    (when-let [^ProgressBar bar (.lookup node ".vibe-meter-bar")]
      (.setProgress bar (if value (double value) 0.0)))
    (when-let [^Label text (.lookup node ".vibe-meter-text")]
      (.setText text (meter-text label value wired? (get-in snapshot [:automation slot]))))))

(defn- meter
  [{:keys [fx/context slot]}]
  (let [{:keys [wired?] :as data} (fx/sub-ctx context vibe-subs/vibe-meter slot)
        id (str "vibe-meter-" (name slot))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-meter!
     :desc {:fx/type :v-box
            :id id
            :user-data data
            :style-class (cond-> ["vibe-meter"] (not wired?) (conj "vibe-meter-off"))
            :spacing 6
            :min-width 120
            :pref-width 120
            :max-width Double/MAX_VALUE
            :children [{:fx/type :label
                        :id (str id "-text")
                        :style-class "vibe-meter-text"
                        :text ""}
                       {:fx/type :progress-bar
                        :id (str id "-bar")
                        :style-class "vibe-meter-bar"
                        :max-width Double/MAX_VALUE
                        :progress 0.0}]}}))

(defn meter-row
  "The two meters, side by side, sharing the width."
  [_]
  {:fx/type :h-box
   :id "vibe-meter-row"
   :spacing 12
   :children [{:fx/type meter :slot :slider-1 :h-box/hgrow :always}
              {:fx/type meter :slot :slider-2 :h-box/hgrow :always}]})
