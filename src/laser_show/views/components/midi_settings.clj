(ns laser-show.views.components.midi-settings
  "MIDI's settings card: enable, devices, the channel filter, and Identify MIDI input
   (identify_input.clj)."
  (:require [laser-show.views.components.settings-card :as settings-card]
            [cljfx.api :as fx]
            [laser-show.subs.input :as input-subs]
            [laser-show.css.core :as css]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.identify-input :as identify-input]
            [laser-show.views.components.status-dot :as status-dot]
            [clojure.string :as str]))

(defn- midi-device-row
  [{:keys [device-name connected? waiting]}]
  {:fx/type :h-box
   :spacing 10
   :alignment :center-left
   :padding {:left 8 :right 8 :top 4 :bottom 4}
   :style (str "-fx-background-color: " (css/bg-elevated) "; "
               "-fx-background-radius: 4;")
   :children (cond-> [{:fx/type status-dot/status-indicator
                       :status (cond connected? :connected waiting :partial :else :disconnected)
                       :size 8}
                      {:fx/type :label
                       :text device-name
                       :style (str "-fx-text-fill: " (css/text-primary) ";")
                       :h-box/hgrow :always}]
               waiting (conj {:fx/type :label
                              :text waiting
                              :style (str "-fx-text-fill: " (css/text-muted) ";")})
               true (conj {:fx/type :button
                           :id (str "midi-input-button-" device-name)
                           :text (if (or connected? waiting) "Disconnect" "Connect")
                           :style-class [(if (or connected? waiting) "button-warning" "button-primary")]
                           :on-action {:event/type (if (or connected? waiting)
                                                     :input/midi-disconnect-device
                                                     :input/midi-connect-device)
                                       :device-name device-name}}))})

(defn- device-rows
  [{:keys [available-devices connected-devices pulled-devices]} saved]
  (let [listed (set available-devices)
        pulled? (set pulled-devices)]
    (mapv (fn [device-name]
            {:fx/type midi-device-row
             :fx/key device-name
             :device-name device-name
             :connected? (contains? connected-devices device-name)
             :waiting (cond
                        (contains? connected-devices device-name) nil
                        (and (pulled? device-name) (listed device-name)) "Couldn't open it: trying again"
                        (pulled? device-name) "Unplugged: connects when it is back"
                        (listed device-name) nil
                        :else "Not found or in use: tried again at each start")})
          (into (vec available-devices) (remove listed) (sort (into saved (concat connected-devices pulled-devices)))))))

(defn- channel-filter-event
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
  (let [midi-config (fx/sub-ctx context input-subs/midi-config)
        enabled? (:enabled? midi-config)
        saved (fx/sub-ctx context input-subs/midi-saved-inputs)
        rows (device-rows midi-config saved)
        channel-filter (:channel-filter midi-config)]
    (settings-card/card {} "MIDI Configuration"
     [{:fx/type applied-value/applied-control
       :property :selected
       :address [:backend :input :midi :enabled?]
       :value (boolean enabled?)
       :on-change (fn [on?] {:event/type (if on? :input/midi-enable :input/midi-disable)})
       :desc {:fx/type :check-box
              :id "midi-enabled"
              :text "Enabled"
              :style (str "-fx-text-fill: " (css/text-secondary) ";")}}]
     [{:fx/type :v-box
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
                   :children (if (seq rows)
                               rows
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
                   :disable (every? empty? [(:connected-devices midi-config) (:pulled-devices midi-config) saved])
                   :on-action {:event/type :input/midi-disconnect-all}}]}])))
