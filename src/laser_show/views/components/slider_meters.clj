(ns laser-show.views.components.slider-meters
  "The Perform tab's Intensity and Morph meters, drawn from the show clock's newest tick
   (the snapshot's :faders) on each screen refresh, never app state: a bar and a
   percentage, \"–\" before the fader moves or while nothing is learned, \"not wired\"
   while the playing vibe follows neither. Right-click learns or clears a meter's fader,
   and adds the Master (Intensity) or a Morph to the playing vibe (Morph)."
  (:require [cljfx.api :as fx]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.vibes.faders :as faders]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.trigger-bank :as trigger-bank])
  (:import [javafx.scene Node]
           [javafx.scene.control Label Labeled ProgressBar]
           [javafx.scene.layout Region]))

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

(defn- fill-width!
  [^Labeled meter]
  (when-let [^Region graphic (.getGraphic meter)]
    (let [width (- (.getWidth meter) (.snappedLeftInset meter) (.snappedRightInset meter))]
      (when (and (pos? width) (not= width (.getPrefWidth graphic)))
        (.setPrefWidth graphic width)))))

(defn- redraw-meter!
  [^Node node snapshot {:keys [slot label wired?]}]
  (fill-width! node)
  (let [value (get-in snapshot [:faders slot])]
    (when-let [^ProgressBar bar (.lookup node ".vibe-meter-bar")]
      (.setProgress bar (if value (double value) 0.0)))
    (when-let [^Label text (.lookup node ".vibe-meter-text")]
      (.setText text (meter-text label value wired? (get-in snapshot [:automation slot]))))))

(defn- add-item
  [slot {:keys [master free? vibe vibe-name]}]
  (case slot
    :slider-1 {:fx/type :menu-item
               :id "vibe-add-master"
               :text "Add master intensity"
               :disable (or (some? master) (not free?))
               :on-action {:event/type :vibe/add-master}}
    :slider-2 {:fx/type :menu
               :id "vibe-add-morph"
               :text (if vibe-name (str "Add Morph to " vibe-name) "Add Morph")
               :disable (or (nil? vibe) (not free?))
               :items (mapv (fn [{:keys [kind menu]}]
                              {:fx/type :menu-item
                               :id (str "vibe-add-morph-" (name kind))
                               :text menu
                               :on-action {:event/type :vibe/add-morph :vibe vibe :kind kind}})
                            faders/morph-templates)}))

(defn meter
  "The meter of slot (:slider-1 Intensity, :slider-2 Morph): its text over its bar,
   and a menu to learn, cancel or clear its fader, then add what it drives."
  [{:keys [fx/context slot]}]
  (let [{:keys [wired? learning? bindings] :as data} (fx/sub-ctx context vibe-subs/vibe-meter slot)
        id (str "vibe-meter-" (name slot))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-meter!
     :desc {:fx/type :label
            :id id
            :user-data data
            :style-class (cond-> ["vibe-meter"]
                           (not wired?) (conj "vibe-meter-off")
                           learning? (conj "vibe-meter-learning"))
            :focus-traversable false
            :pick-on-bounds true
            :min-width 120
            :pref-width 120
            :max-width Double/MAX_VALUE
            :content-display :graphic-only
            :context-menu {:fx/type :context-menu
                           :items (conj (trigger-bank/learn-menu-items
                                         context
                                         {:id-prefix id
                                          :noun "Fader"
                                          :target {:type :macro :slot slot}
                                          :capture :continuous
                                          :bindings bindings
                                          :clear {:event/type :vibe/clear-control :slot slot}})
                                        {:fx/type :separator-menu-item}
                                        (add-item slot data))}
            :graphic {:fx/type :v-box
                      :spacing 6
                      :mouse-transparent true
                      :children [{:fx/type :label
                                  :id (str id "-text")
                                  :style-class "vibe-meter-text"
                                  :text ""}
                                 {:fx/type :progress-bar
                                  :id (str id "-bar")
                                  :style-class "vibe-meter-bar"
                                  :max-width Double/MAX_VALUE
                                  :progress 0.0}]}}}))

(defn meter-row
  "The two meters, side by side, sharing the width."
  [_]
  {:fx/type :h-box
   :id "vibe-meter-row"
   :spacing 12
   :children [{:fx/type meter :slot :slider-1 :h-box/hgrow :always}
              {:fx/type meter :slot :slider-2 :h-box/hgrow :always}]})
