(ns laser-show.views.components.step-pad
  "Perform's STEP pad: it presses the Zone step key at once (:zone-step/pointer),
   shows the presses counted and its control, and flashes on each press. Its row
   shows while a cue or show has steps (routing-subs/steps-in-use?)."
  (:require [cljfx.api :as fx]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.vibe-pads :as vibe-pads])
  (:import [javafx.scene.control Labeled]))

(def ^:private id "step-pad")

(defn tooltip
  "The STEP pad's tooltip: what it does, then its controls."
  [bindings]
  (str "Steps the cues that step on the Zone step key"
       (when (seq bindings) (str " · " (trigger-bank/bindings-text bindings)))))

(defn- redraw-count!
  [^Labeled node snapshot _]
  (let [n (get-in (clock-view/fresh-tick snapshot) [:pulses :zone-step :count])]
    (clock-view/set-text! node (str (or n 0)))))

(defn step-pad
  "STEP: the presses counted, its control, and a pulse bar that flashes on each
   press."
  [{:keys [fx/context]}]
  (let [{:keys [learning? bindings]} (fx/sub-ctx context routing-subs/step-pad)
        pointer {:event/type :zone-step/pointer}]
    {:fx/type :label
     :id id
     :focus-traversable false
     :pick-on-bounds true
     :style-class (cond-> ["step-pad"] learning? (conj "step-pad-learning"))
     :on-mouse-pressed pointer
     :on-touch-pressed pointer
     :tooltip {:fx/type :tooltip :text (tooltip bindings)}
     :context-menu {:fx/type :context-menu
                    :items (trigger-bank/learn-menu-items
                            context
                            {:id-prefix id
                             :noun "Control"
                             :target {:type :zone-step}
                             :bindings bindings
                             :clear {:event/type :zone-step/clear-control}})}
     :min-width 90
     :pref-width 130
     :min-height 64
     :alignment :center
     :content-display :graphic-only
     :graphic {:fx/type :v-box
               :alignment :center
               :spacing 2
               :mouse-transparent true
               :children [{:fx/type :label :text "STEP" :style-class ["label" "step-pad-name"]}
                          {:fx/type clock-view/ext-clock-redraw
                           :redraw! #'redraw-count!
                           :desc {:fx/type :label :id (str id "-count") :text "0" :style-class ["label" "step-pad-count"]}}
                          {:fx/type clock-view/ext-clock-redraw
                           :redraw! #'vibe-pads/redraw-pulse!
                           :desc {:fx/type :region
                                  :id (str id "-pulse")
                                  :user-data :zone-step
                                  :opacity 0.0
                                  :mouse-transparent true
                                  :min-width 48 :pref-width 48 :max-width 48
                                  :min-height 4 :pref-height 4 :max-height 4
                                  :style-class "step-pad-pulse"}}
                          {:fx/type :label
                           :id (str id "-keys")
                           :text (trigger-bank/bindings-text bindings)
                           :visible (boolean (seq bindings))
                           :managed (boolean (seq bindings))
                           :wrap-text true
                           :text-alignment :center
                           :style-class ["label" "step-pad-keys"]}]}}))

(defn step-row
  "Perform's STEPS row: the STEP pad, while a cue or show has steps. Always there,
   hidden otherwise, so the tab never remakes its nodes."
  [{:keys [fx/context]}]
  (let [shown? (fx/sub-ctx context routing-subs/steps-in-use?)]
    {:fx/type :v-box
     :id "step-row"
     :spacing 6
     :visible shown?
     :managed shown?
     :children (if shown?
                 [{:fx/type :label :text "STEPS" :style-class ["label" "step-row-title"]}
                  {:fx/type :h-box :children [{:fx/type step-pad}]}]
                 [])}))
