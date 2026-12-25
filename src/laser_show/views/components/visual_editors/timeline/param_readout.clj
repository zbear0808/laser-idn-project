(ns laser-show.views.components.visual-editors.timeline.param-readout
  "The marker on a timeline card's parameter row while the show automates it: ● and the
   value its curve plays at the playhead (at the cursor while stopped), wrapped into the
   show's loop; ○ while a hand edit overrides it."
  (:require [cljfx.api :as fx]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene.control Label]))

(defn text-at
  "What the readout of parameter k of effect e reads at snapshot, its play key's
   position (else cursor-beat) wrapped into the loop: \"● 1.25\", or \"●\" while nothing
   drives it there."
  [{:keys [cue playing play-key]} snapshot cursor-beat e k spec]
  (let [b (get (:positions snapshot) play-key)
        beat (model/window-beat (if (some? b) b cursor-beat) cue)
        v (automation/param-value-at playing (:tracks cue) e k beat)]
    (if (some? v) (str "● " (automation/value-text v spec)) "●")))

(defn- redraw!
  [^Label node snapshot {:keys [readout cursor-beat effect-id param-key param-spec]}]
  (.setText node (text-at readout snapshot cursor-beat effect-id param-key param-spec)))

(defn readout
  "Props: :show-id :effect-id :param-key :param-spec, and :state
   (timeline-subs/param-automation): :on, the live ● value, redrawn on the show
   clock's ticks; :off, a ○."
  [{:keys [fx/context show-id effect-id param-key param-spec state]}]
  (let [id (str "param-" (name param-key) "-automation")]
    (if (= :off state)
      {:fx/type :label
       :id id
       :style-class ["label" "hint"]
       :min-width :use-pref-size
       :text "○"
       :tooltip {:fx/type :tooltip :text "Overridden by hand: Re-Enable it in its lane or its Automate menu"}}
      {:fx/type clock-view/ext-clock-redraw
       :redraw! #'redraw!
       :desc {:fx/type :label
              :id id
              :style-class ["label" "hint"]
              :min-width :use-pref-size
              :text "●"
              :tooltip {:fx/type :tooltip :text "Its automation plays this value"}
              :user-data {:readout (fx/sub-ctx context timeline-subs/param-automation-readout show-id effect-id param-key)
                          :cursor-beat (:cursor-beat (fx/sub-ctx context timeline-subs/timeline-ui show-id))
                          :effect-id effect-id :param-key param-key :param-spec param-spec}}})))
