(ns laser-show.views.components.dark-controls
  "The E-STOP and BLACKOUT buttons, in the main window's toolbar and the timeline
   editor's top bar."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.vibes.engine :as engine]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene.control ProgressBar]))

(defn- redraw-hold-bar!
  [^ProgressBar bar _ held-at]
  (.setProgress bar (if (number? held-at)
                      (min 1.0 (/ (double (- (System/currentTimeMillis) (long held-at))) (double engine/clear-hold-ms)))
                      0.0)))

(defn estop-button
  "The red E-STOP button and its hold bar: a press turns it on, a hold of 1 s, let go,
   clears it. id-prefix keeps its ids apart in each window that has one."
  [{:keys [fx/context id-prefix]}]
  (let [{:keys [on? held-at]} (fx/sub-ctx context subs/estop-control)
        held? (some? held-at)
        pointer {:event/type :vibe/pointer :role :estop}]
    {:fx/type :v-box
     :alignment :center
     :children [{:fx/type :label
                 :id (str id-prefix "estop-btn")
                 :text (if on? "E-STOP ON · hold 1 s" "E-STOP")
                 :focus-traversable false
                 :min-width :use-pref-size
                 :max-height Double/MAX_VALUE
                 :style-class (cond-> ["estop-btn"]
                                on? (conj "estop-btn-on")
                                held? (conj "estop-btn-held"))
                 :tooltip {:fx/type :tooltip
                           :text (if on?
                                   "Hold for 1 s, then let go: E-STOP clears. Nothing comes back by itself; start what you want."
                                   "E-STOP. Every laser dark now, test patterns too, and every cue stops. Nothing lights until you hold it for 1 s.")}
                 :on-mouse-pressed pointer
                 :on-mouse-released pointer
                 :on-touch-pressed pointer
                 :on-touch-released pointer}
                {:fx/type clock-view/ext-clock-redraw
                 :redraw! #'redraw-hold-bar!
                 :every-ms 40
                 :sample-every-interval? true
                 :desc {:fx/type :progress-bar
                        :id (str id-prefix "estop-hold-bar")
                        :style-class ["progress-bar" "estop-hold-bar"]
                        :max-width Double/MAX_VALUE
                        :focus-traversable false
                        :mouse-transparent true
                        :progress 0.0
                        :user-data held-at
                        :visible held?
                        :managed held?}}]}))

(defn blackout-button
  "The BLACKOUT button, lit while it is on; id-prefix as estop-button's."
  [{:keys [fx/context id-prefix]}]
  (let [pointer {:event/type :vibe/pointer :role :blackout}]
    {:fx/type :label
     :id (str id-prefix "blackout-btn")
     :text "BLACKOUT"
     :focus-traversable false
     :min-width :use-pref-size
     :style-class (cond-> ["blackout-btn"]
                    (fx/sub-ctx context subs/blackout-on?) (conj "blackout-btn-on"))
     :tooltip {:fx/type :tooltip
               :text "BLACKOUT · Esc. Every laser dark now, and again at each press. It stays dark until something starts: a cue, a vibe key or Space brings back what was playing with it."}
     :on-mouse-pressed pointer
     :on-touch-pressed pointer}))

(defn dark-controls
  "E-STOP and BLACKOUT side by side; id-prefix as estop-button's."
  [{:keys [id-prefix]}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center
   :children [{:fx/type estop-button :id-prefix id-prefix}
              {:fx/type blackout-button :id-prefix id-prefix}]})
