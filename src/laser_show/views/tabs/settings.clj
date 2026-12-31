(ns laser-show.views.tabs.settings
  "The Settings tab: Link, MIDI Clock and MMC, the CDJ network, Timecode, MIDI, OSC,
   keyboard triggers, gamepad, the buffer and add-ons."
  (:require
   [cljfx.api :as fx]
   [laser-show.views.components.addon-settings :as addon-settings]
   [laser-show.views.components.buffer-settings :as buffer-settings]
   [laser-show.views.components.djlink-settings :as djlink-settings]
   [laser-show.views.components.gamepad-settings :as gamepad-settings]
   [laser-show.views.components.keyboard-settings :as keyboard-settings]
   [laser-show.views.components.link-settings :as link-settings]
   [laser-show.views.components.midi-clock-settings :as midi-clock-settings]
   [laser-show.views.components.midi-settings :as midi-settings]
   [laser-show.views.components.osc-settings :as osc-settings]
   [laser-show.views.components.timecode-settings :as timecode-settings]))

(defn- group-title
  [text]
  {:fx/type :label
   :text text
   :style-class ["label" "section-title"]})

(def ^:private not-saved
  {:fx/type :label
   :id "settings-not-saved"
   :text "Another Laser Show window is using this computer's settings. Changes you make here work in this window, but aren't saved."
   :wrap-text true
   :min-height :use-pref-size
   :style-class ["label" "label-warning"]})

(defn settings-tab
  "Complete settings tab with input configuration sections."
  [{:keys [fx/context]}]
  {:fx/type :scroll-pane
   :fit-to-width true
   :style-class ["scroll-pane" "scroll-pane-base"]
   :content {:fx/type :v-box
             :padding 20
             :spacing 20
             :style-class ["container-primary"]
             :children [{:fx/type :v-box
                         :spacing 4
                         :children (cond-> [{:fx/type :label
                                             :text "Settings"
                                             :style-class ["label" "header-primary"]}
                                            {:fx/type :label
                                             :text "Configure input devices and application preferences"
                                             :style-class ["label" "hint"]}]
                                     (fx/sub-val context get-in [:rig-file :read-only?])
                                     (conj not-saved))}
                        
                        (group-title "EXTERNAL SYNC")
                        
                        {:fx/type link-settings/link-settings-section}

                        {:fx/type midi-clock-settings/midi-clock-settings-section}

                        {:fx/type djlink-settings/djlink-settings-section}

                        {:fx/type timecode-settings/timecode-settings-section}
                        
                        (group-title "INPUT DEVICES")
                        
                        {:fx/type midi-settings/midi-settings-section}
                        
                        {:fx/type osc-settings/osc-settings-section}

                        {:fx/type keyboard-settings/keyboard-settings-section}

                        {:fx/type gamepad-settings/gamepad-settings-section}

                        (group-title "OUTPUT")

                        {:fx/type buffer-settings/buffer-settings-section}

                        {:fx/type addon-settings/addon-settings-section}
                        
                        {:fx/type :region
                         :pref-height 20}]}})
