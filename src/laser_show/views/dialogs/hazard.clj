(ns laser-show.views.dialogs.hazard
  "Help > Laser safety…: what the app can't do to keep light safe, shown at
   every start (app/start!) until I understand is pressed. State: [:ui
   :dialogs :hazard] {:open?}, set by :help/laser-safety. No button is the
   default, so Enter doesn't skip it; Quit, Escape and the window's close
   all quit the app through :file/exit. README § Laser safety holds notice
   word for word (laser-show.docs-test)."
  (:require [laser-show.events.core :as events]
            [laser-show.views.dialogs.common :as common])
  (:import [javafx.stage WindowEvent]))

(def notice
  "The notice's paragraphs, in README's markdown: ** marks the lead."
  ["**Lasers can blind people and start fires.** This is alpha software. It is not a safety system and has no audience-scanning safety: it does not calculate exposure limits, detect a stopped or slow beam, or know where your scanners really point. Its safety zone clips only what it sends."
   "Use a projector with a hardware interlock, an emergency stop within reach, and scan-fail protection. Start at low power with a beam stop, and leave a margin around every zone. Stop streaming and BLACKOUT are software controls: if the app, the computer or the network stops, what the projector shows is up to the projector."
   "Never scan an audience unless you are qualified and it is legal where you are (in the US it needs an FDA variance). Provided without warranty (GPL-3.0 §15–16); you are responsible for how you use it."])

(defn- paragraph-descs
  [i paragraph]
  (if-let [[_ lead more] (re-matches #"\*\*(.+?)\*\*\s*(.*)" paragraph)]
    [{:fx/type :label
      :id "hazard-lead"
      :text lead
      :wrap-text true
      :style-class ["header-primary"]}
     {:fx/type :label
      :id (str "hazard-paragraph-" i)
      :text more
      :wrap-text true
      :style-class ["label-secondary"]}]
    [{:fx/type :label
      :id (str "hazard-paragraph-" i)
      :text paragraph
      :wrap-text true
      :style-class ["label-secondary"]}]))

(defn- hazard-content
  [_props]
  {:fx/type :v-box
   :id "hazard-dialog"
   :spacing 16
   :padding 20
   :pref-width 520
   :style-class ["container-primary"]
   :children [{:fx/type :v-box
               :id "hazard-text"
               :spacing 12
               :children (into [] (comp (map-indexed paragraph-descs) cat) notice)}
              {:fx/type :h-box
               :alignment :center-right
               :spacing 8
               :children [{:fx/type :button
                           :id "hazard-quit"
                           :text "Quit"
                           :cancel-button true
                           :style-class ["button-secondary"]
                           :on-action {:event/type :file/exit}}
                          {:fx/type :button
                           :id "hazard-ok"
                           :text "I understand"
                           :style-class ["button-primary"]
                           :on-action {:event/type :ui/close-dialog :dialog-id :hazard}}]}]})

(defn- quit-on-close
  [^WindowEvent e]
  (.consume e)
  (events/dispatch! {:event/type :file/exit}))

(defn hazard-dialog
  "The laser-safety window: application-modal, so nothing else in the app
   can be clicked until it's answered."
  [_props]
  {:fx/type common/dialog-stage
   :dialog-id :hazard
   :title "Laser safety"
   :modality :application-modal
   :resizable false
   :on-close-request quit-on-close
   :content {:fx/type hazard-content}})
