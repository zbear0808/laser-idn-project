(ns laser-show.views.tabs.settings
  "Settings tab for application configuration.
   
   Includes:
   - Ableton Link configuration
   - MIDI Clock and MMC
   - The CDJ network (Pro DJ Link)
   - Timecode: the source a show following timecode takes it from
   - MIDI input configuration
   - OSC input configuration
   - Keyboard triggers
   - Gamepad input
   - Add-ons (output drivers from add-on jars)"
  (:require
   [laser-show.css.core :as css]
   [laser-show.views.components.addon-settings :as addon-settings]
   [laser-show.views.components.djlink-settings :as djlink-settings]
   [laser-show.views.components.gamepad-settings :as gamepad-settings]
   [laser-show.views.components.keyboard-settings :as keyboard-settings]
   [laser-show.views.components.link-settings :as link-settings]
   [laser-show.views.components.midi-clock-settings :as midi-clock-settings]
   [laser-show.views.components.midi-settings :as midi-settings]
   [laser-show.views.components.osc-settings :as osc-settings]
   [laser-show.views.components.timecode-settings :as timecode-settings]))

(defn settings-tab
  "Complete settings tab with input configuration sections."
  [{:keys [fx/context]}]
  {:fx/type :scroll-pane
   :fit-to-width true
   :style (str "-fx-background-color: " (css/bg-primary) "; "
               "-fx-background: " (css/bg-primary) ";")
   :content {:fx/type :v-box
             :padding 20
             :spacing 20
             :style (str "-fx-background-color: " (css/bg-primary) ";")
             :children [{:fx/type :v-box
                         :spacing 4
                         :children [{:fx/type :label
                                     :text "Settings"
                                     :style (str "-fx-font-size: 24; -fx-font-weight: bold; "
                                                 "-fx-text-fill: " (css/text-primary) ";")}
                                    {:fx/type :label
                                     :text "Configure input devices and application preferences"
                                     :style (str "-fx-text-fill: " (css/text-muted) "; "
                                                 "-fx-font-size: 11;")}]}
                        
                        {:fx/type :label
                         :text "EXTERNAL SYNC"
                         :style (str "-fx-text-fill: " (css/text-secondary) "; "
                                     "-fx-font-size: 12; "
                                     "-fx-font-weight: bold;")}
                        
                        {:fx/type link-settings/link-settings-section}

                        {:fx/type midi-clock-settings/midi-clock-settings-section}

                        {:fx/type djlink-settings/djlink-settings-section}

                        {:fx/type timecode-settings/timecode-settings-section}
                        
                        {:fx/type :label
                         :text "INPUT DEVICES"
                         :style (str "-fx-text-fill: " (css/text-secondary) "; "
                                     "-fx-font-size: 12; "
                                     "-fx-font-weight: bold;")}
                        
                        {:fx/type midi-settings/midi-settings-section}
                        
                        {:fx/type osc-settings/osc-settings-section}

                        {:fx/type keyboard-settings/keyboard-settings-section}

                        {:fx/type gamepad-settings/gamepad-settings-section}

                        {:fx/type :label
                         :text "OUTPUT"
                         :style (str "-fx-text-fill: " (css/text-secondary) "; "
                                     "-fx-font-size: 12; "
                                     "-fx-font-weight: bold;")}

                        {:fx/type addon-settings/addon-settings-section}
                        
                        {:fx/type :region
                         :pref-height 20}]}})
