(ns laser-show.views.components.panel-buttons
  "The small window icons that show and hide a window's side panels, the panel's part of
   the icon filled while it shows, and the window's keys for the same (state.panels)."
  (:require [cljfx.api :as fx]
            [laser-show.events.core :as events]
            [laser-show.state.panels :as panels]
            [laser-show.subs :as subs]
            [laser-show.views.components.shortcuts :as shortcuts])
  (:import [javafx.scene.input KeyCode KeyEvent]))

(def slots
  "The sides a panel can be on, in button order."
  [:left :bottom :right])

(defn slot-keys
  "The text of the keys that show or hide place's panel on side slot."
  [place slot]
  (case slot
    :left (shortcuts/shortcut-text :b)
    :right (shortcuts/shortcut-text-with (if (= :timeline-cue-editor place) :v :b) {:alt? true})
    :bottom (if (= :timeline-cue-editor place)
              (shortcuts/shortcut-text-with :3 {:alt? true})
              (shortcuts/shortcut-text :j))))

(defn- icon
  [slot shown?]
  {:fx/type :stack-pane
   :style-class ["panel-icon"]
   :min-width 16 :pref-width 16 :max-width 16
   :min-height 14 :pref-height 14 :max-height 14
   :alignment (case slot :left :center-left :right :center-right :bottom :bottom-center)
   :children [(merge {:fx/type :region
                      :style-class (cond-> ["panel-icon-part" (str "panel-icon-" (name slot))]
                                     shown? (conj "panel-icon-shown"))}
                     (if (= :bottom slot) {:max-height 5} {:max-width 5}))]})

(defn panel-button
  "The button of the panel place (panels/places) has on side slot, with :id. A click
   toggles the panel of :window, a dialog's id or :main for the tab that shows."
  [{:keys [fx/context id place window slot]}]
  (let [panel (get-in panels/places [place slot])
        shown? (fx/sub-ctx context subs/panel-shown? panel)]
    {:fx/type :button
     :id id
     :style-class ["button" "quiet" "panel-button"]
     :focus-traversable false
     :graphic (icon slot shown?)
     :tooltip {:fx/type :tooltip
               :text (str (if shown? "Hide " "Show ") (get-in panels/specs [panel :title])
                          " (" (slot-keys place slot) ")")}
     :on-action {:event/type :ui/toggle-panel :place window :slot slot}}))

(defn buttons
  "A panel-button for each panel place has, ids id-prefix and the side."
  [place window id-prefix]
  (into []
        (comp (filter (get panels/places place {}))
              (map (fn [slot]
                     {:fx/type panel-button :fx/key slot :id (str id-prefix (name slot))
                      :place place :window window :slot slot})))
        slots))

(defn on-key
  "Shows or hides place's panel when the KeyEvent is its shortcut (panels/key-slot), and
   then returns true."
  [place ^KeyEvent e]
  (when-let [slot (panels/key-slot place {:code (condp = (.getCode e) KeyCode/B :b KeyCode/J :j KeyCode/V :v KeyCode/DIGIT3 :digit3 nil)
                                          :shortcut? (.isShortcutDown e)
                                          :alt? (.isAltDown e)
                                          :shift? (.isShiftDown e)})]
    (when (get-in panels/places [place slot])
      (.consume e)
      (events/dispatch! {:event/type :ui/toggle-panel :place place :slot slot})
      true)))
