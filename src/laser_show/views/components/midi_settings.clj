(ns laser-show.views.components.midi-settings
  "MIDI configuration UI component for the settings tab.
   
   Provides:
   - Enable/disable MIDI input
   - Device discovery and connection
   - Channel filter configuration
   - Identify MIDI input: what a control sends (views/components/identify_input.clj)"
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.css.core :as css]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.identify-input :as identify-input]
            [laser-show.views.components.status-dot :as status-dot]
            [clojure.string :as str]))

(defn- midi-device-row
  [{:keys [device-name connected?]}]
  {:fx/type :h-box
   :spacing 10
   :alignment :center-left
   :padding {:left 8 :right 8 :top 4 :bottom 4}
   :style (str "-fx-background-color: " (css/bg-elevated) "; "
               "-fx-background-radius: 4;")
   :children [{:fx/type status-dot/status-indicator
               :status (if connected? :connected :disconnected)
               :size 8}
              {:fx/type :label
               :text device-name
               :style (str "-fx-text-fill: " (css/text-primary) ";")
               :h-box/hgrow :always}
              {:fx/type :button
               :text (if connected? "Disconnect" "Connect")
               :style-class [(if connected? "button-warning" "button-primary")]
               :on-action {:event/type (if connected?
                                         :input/midi-disconnect-device
                                         :input/midi-connect-device)
                           :device-name device-name}}]})

(defn channel-filter-event
  "The event the Channel Filter field commits for typed: blank listens to
   all channels (:channels nil), a list of channels 1-16 (as Identify and
   the bindings show them) sets those, 0-based as MIDI sends them, and nil
   for anything else (a bad or out-of-range channel, or none), which puts
   the filter that is set back in the field."
  [typed]
  (if (str/blank? typed)
    {:event/type :input/midi-set-channel-filter :channels nil}
    (let [channels (map commit-field/parse-whole (remove str/blank? (str/split typed #"[,\s]+")))]
      (when (and (seq channels) (every? #(and % (<= 1 % 16)) channels))
        {:event/type :input/midi-set-channel-filter :channels (set (map dec channels))}))))

(defn- format-channel-filter
  [channels]
  (str/join ", " (map inc (sort channels))))

(defn midi-settings-section
  [{:keys [fx/context]}]
  (let [midi-config (fx/sub-ctx context subs/midi-config)
        enabled? (:enabled? midi-config)
        connected-devices (:connected-devices midi-config #{})
        available-devices (:available-devices midi-config [])
        channel-filter (:channel-filter midi-config)]
    {:fx/type :v-box
     :spacing 12
     :style (str "-fx-background-color: " (css/bg-primary) "; "
                 "-fx-padding: 16; "
                 "-fx-background-radius: 8; "
                 "-fx-border-color: " (css/border) "; "
                 "-fx-border-radius: 8; "
                 "-fx-border-width: 1;")
     :children
     [{:fx/type :h-box
       :spacing 8
       :alignment :center-left
       :children [{:fx/type :label
                   :text "MIDI Configuration"
                   :style (str "-fx-font-size: 16; -fx-font-weight: bold; "
                               "-fx-text-fill: " (css/text-primary) ";")}
                  {:fx/type :region :h-box/hgrow :always}
                  {:fx/type applied-value/applied-control
                   :property :selected
                   :address [:backend :input :midi :enabled?]
                   :value (boolean enabled?)
                   :on-change (fn [on?] {:event/type (if on? :input/midi-enable :input/midi-disable)})
                   :desc {:fx/type :check-box
                          :id "midi-enabled"
                          :text "Enabled"
                          :style (str "-fx-text-fill: " (css/text-secondary) ";")}}]}
      
      {:fx/type :v-box
       :spacing 8
       :children [{:fx/type :h-box
                   :spacing 8
                   :alignment :center-left
                   :children [{:fx/type :label
                               :text "Available Devices"
                               :style (str "-fx-text-fill: " (css/text-secondary) ";")
                               :h-box/hgrow :always}
                              {:fx/type :button
                               :text "Refresh"
                               :style-class ["button-secondary"]
                               :on-action {:event/type :input/midi-refresh-devices}}]}
                  
                  {:fx/type :v-box
                   :spacing 4
                   :children (if (seq available-devices)
                               (mapv (fn [device-name]
                                       {:fx/type midi-device-row
                                        :fx/key device-name
                                        :device-name device-name
                                        :connected? (contains? connected-devices device-name)})
                                     available-devices)
                               [{:fx/type :label
                                 :text "No MIDI devices found. Click 'Refresh' to scan."
                                 :style (str "-fx-text-fill: " (css/text-muted) "; "
                                             "-fx-font-style: italic; "
                                             "-fx-padding: 8;")}])}]}
      
      {:fx/type :v-box
       :spacing 4
       :children [{:fx/type :label
                   :text "Channel Filter"
                   :style (str "-fx-text-fill: " (css/text-secondary) ";")}
                  {:fx/type :h-box
                   :spacing 8
                   :alignment :center-left
                   :children [{:fx/type commit-field/commit-field
                               :id "midi-channel-filter-field"
                               :prompt-text "All channels (leave empty)"
                               :text (format-channel-filter channel-filter)
                               :pref-width 200
                               :on-commit channel-filter-event}
                              {:fx/type :label
                               :text "(comma-separated, 1-16)"
                               :style (str "-fx-text-fill: " (css/text-muted) "; "
                                           "-fx-font-size: 10;")}]}]}
      
      {:fx/type :v-box
       :spacing 4
       :children [{:fx/type :label
                   :text "Identify"
                   :style (str "-fx-text-fill: " (css/text-secondary) ";")}
                  {:fx/type identify-input/identify-input
                   :source :midi}]}
      
      {:fx/type :h-box
       :spacing 8
       :children [{:fx/type :region :h-box/hgrow :always}
                  {:fx/type :button
                   :text "Auto-Connect"
                   :style-class ["button-secondary"]
                   :on-action {:event/type :input/midi-auto-connect}}
                  {:fx/type :button
                   :id "midi-disconnect-all-button"
                   :text "Disconnect All"
                   :style-class ["button-secondary"]
                   :disable (empty? connected-devices)
                   :on-action {:event/type :input/midi-disconnect-all}}]}]}))
