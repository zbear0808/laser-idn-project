(ns laser-show.views.components.gamepad-settings
  "The gamepad input switch."
  (:require [cljfx.api :as fx]
            [laser-show.css.core :as css]
            [laser-show.subs.input :as input-subs]
            [laser-show.views.components.applied-value :as applied-value]))

(defn gamepad-settings-section [{:keys [fx/context]}]
  (let [enabled? (fx/sub-ctx context input-subs/gamepad-enabled?)]
    {:fx/type :v-box
     :id "gamepad-settings"
     :style-class "card"
     :style "-fx-background-radius: 8; -fx-border-radius: 8;"
     :padding 16
     :spacing 12
     :children [{:fx/type :h-box
                 :spacing 8
                 :alignment :center-left
                 :children [{:fx/type :label :text "Gamepad" :style-class "header-primary"}
                            {:fx/type :region :h-box/hgrow :always}
                            {:fx/type applied-value/applied-control
                             :property :selected
                             :address [:backend :input :gamepad :enabled?]
                             :value (boolean enabled?)
                             :on-change (fn [on?] {:event/type (if on? :input/gamepad-enable :input/gamepad-disable)})
                             :desc {:fx/type :check-box
                                    :id "gamepad-enabled"
                                    :text "Enable gamepad input"
                                    :style (str "-fx-text-fill: " (css/text-secondary) ";")
                                    :tooltip {:fx/type :tooltip :text "Off: the app stops reading gamepads, and any held button lets go."}}}]}]}))
