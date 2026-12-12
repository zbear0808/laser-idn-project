(ns laser-show.views.components.visual-editors.timeline.param-readout
  "The marker a timeline card's parameter row shows while the show
   automates that parameter (plan 2026-12-04-param-automation §4 P2): ●
   and the value its curve plays at the playhead (at the cursor while the
   show is stopped), wrapped into the show's loop as its frames are; ○
   while a hand edit overrides it (C-4.3). The shared parameter controls
   (modulator-param-control) place it; the timeline's reading of a show
   stays here."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene.control Label]))

(defn text-at
  "What the readout of parameter k of effect instance e reads at snapshot
   (the show clock's newest tick; its :positions at the readout's
   :play-key, else cursor-beat), that beat wrapped into the show's loop
   (model/window-beat): \"● 1.25\", or \"●\" while nothing drives it there.
   readout is subs/param-automation-readout's."
  [{:keys [cue playing play-key]} snapshot cursor-beat e k spec]
  (let [b (get (:positions snapshot) play-key)
        beat (model/window-beat (if (some? b) b cursor-beat) cue)
        v (automation/param-value-at playing e k beat)]
    (if (some? v) (str "● " (automation/value-text v spec)) "●")))

(defn- redraw!
  [^Label node snapshot {:keys [readout cursor-beat effect-id param-key param-spec]}]
  (.setText node (text-at readout snapshot cursor-beat effect-id param-key param-spec)))

(defn readout
  "Props: :show-id :effect-id :param-key :param-spec, and :state
   (subs/param-automation): :on, the live ● value, redrawn on the show
   clock's ticks; :off, a ○."
  [{:keys [fx/context show-id effect-id param-key param-spec state]}]
  (let [id (str "param-" (name param-key) "-automation")]
    (if (= :off state)
      {:fx/type :label
       :id id
       :style-class ["label" "label-hint"]
       :min-width :use-pref-size
       :text "○"
       :tooltip {:fx/type :tooltip :text "Overridden by hand: Re-Enable it in its lane or its Automate menu"}}
      {:fx/type clock-view/ext-clock-redraw
       :redraw! #'redraw!
       :desc {:fx/type :label
              :id id
              :style-class ["label" "label-hint"]
              :min-width :use-pref-size
              :text "●"
              :tooltip {:fx/type :tooltip :text "Its automation plays this value"}
              :user-data {:readout (fx/sub-ctx context subs/param-automation-readout show-id effect-id param-key)
                          :cursor-beat (:cursor-beat (fx/sub-ctx context subs/timeline-ui show-id))
                          :effect-id effect-id :param-key param-key :param-spec param-spec}}})))
