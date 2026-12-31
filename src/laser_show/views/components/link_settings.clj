(ns laser-show.views.components.link-settings
  "Ableton Link's settings card: Carabiner's and Link's status (Connect while Carabiner
   isn't), Link and BPM sync switches, Align beats (the beat phase, not bars),
   Auto-connect, and the latency (how far aligned beats run ahead)."
  (:require [laser-show.views.components.settings-card :as settings-card]
            [cljfx.api :as fx]
            [laser-show.input.status :as input-status]
            [laser-show.subs.input :as input-subs]
            [laser-show.views.components.number-spinner :as number-spinner]
            [laser-show.views.components.status-dot :as status-dot]))

(defn- dual-status-row
  [{:keys [carabiner-connected? connecting link-enabled? link-bpm link-peers]}]
  {:fx/type :v-box
   :spacing 8
   :padding {:left 8 :right 8 :top 8 :bottom 8}
   :children
   [{:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children (cond-> [{:fx/type status-dot/status-indicator
                         :status (if carabiner-connected? :connected :disconnected)
                         :size 10}
                        {:fx/type :label
                         :text "Carabiner:"
                         :style-class ["label" "text-secondary"]}
                        {:fx/type :label
                         :id "carabiner-status"
                         :text (if carabiner-connected? "Connected" "Disconnected")}]
                 (not carabiner-connected?)
                 (into [{:fx/type :region :h-box/hgrow :always}
                        {:fx/type :button
                         :id "carabiner-connect-button"
                         :text (if connecting "Connecting…" "Connect Carabiner")
                         :disable (some? connecting)
                         :style-class ["button" "primary"]
                         :tooltip {:fx/type :tooltip :text "Connect to the Carabiner daemon (or start the embedded one)"}
                         :on-action {:event/type :timing/carabiner-connect}}]))}
    
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children (filterv some?
                 [{:fx/type status-dot/status-indicator
                   :status (cond
                             (and carabiner-connected? link-enabled?) :connected
                             carabiner-connected? :partial
                             :else :disconnected)
                   :size 10}
                  {:fx/type :label
                   :text "Link:"
                   :style-class ["label" "text-secondary"]}
                  {:fx/type :label
                   :text (cond
                           (not carabiner-connected?) "Unavailable"
                           link-enabled? (format "Enabled (%d peer%s)" 
                                                 link-peers 
                                                 (if (= link-peers 1) "" "s"))
                           :else "Disabled")}
                  (when (and link-enabled? link-bpm)
                    {:fx/type :region :h-box/hgrow :always})
                  (when (and link-enabled? link-bpm)
                    {:fx/type :label
                     :text (format "%.1f BPM" (double link-bpm))
                     :style-class ["label" "text-info"]})])}]})

(defn- setting-row
  [{:keys [id label description checked? disabled? on-change]}]
  {:fx/type :v-box
   :spacing 2
   :children (filterv some?
               [(cond-> {:fx/type :check-box
                         :text label
                         :selected (boolean checked?)
                         :disable (boolean disabled?)
                         :on-selected-changed on-change}
                  id (assoc :id id))
                (when description
                  {:fx/type :label
                   :text description
                   :style-class ["label" "hint"]
                   :padding {:left 24}})])})

(defn- latency-input
  [{:keys [latency-ms disabled?]}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children [{:fx/type :label
               :text "Latency compensation:"
               :style-class ["label" "text-secondary"]}
              {:fx/type number-spinner/number-spinner
               :id "link-latency"
               :address :link-latency
               :value latency-ms
               :min (:lo input-status/link-latency-range)
               :max (:hi input-status/link-latency-range)
               :step 5
               :whole? true
               :pref-width 100
               :disable disabled?
               :on-change (fn [ms] {:event/type :timing/link-set-latency :fx/event ms})}
              {:fx/type :label
               :text "ms"
               :style-class ["label" "text-muted"]}]})

(defn link-settings-section
  "Ableton Link configuration section for settings tab."
  [{:keys [fx/context]}]
  (let [link-state (fx/sub-ctx context input-subs/link-status)
        {:keys [carabiner-connected? connecting link-enabled? sync-enabled? beat-sync?
                auto-connect? latency-ms link-bpm link-peers]} link-state]
    (settings-card/card {} "Ableton Link"
     [{:fx/type :button
       :text (if link-enabled? "Disable Link" "Enable Link")
       :disable (not carabiner-connected?)
       :style-class ["button" (if link-enabled? "warning" "primary")]
       :on-action {:event/type :timing/link-toggle}}]
     [{:fx/type dual-status-row
       :carabiner-connected? carabiner-connected?
       :connecting connecting
       :link-enabled? link-enabled?
       :link-bpm link-bpm
       :link-peers link-peers}
      
      {:fx/type :v-box
       :spacing 8
       :children [{:fx/type :label
                   :text "Sync Settings"
                   :style-class ["label" "text-secondary"]}
                  
                  {:fx/type setting-row
                   :id "link-sync-bpm"
                   :label "Sync BPM from Link"
                   :description "Use Link session tempo as the app BPM"
                   :checked? sync-enabled?
                   :disabled? (not link-enabled?)
                   :on-change {:event/type :timing/choose-tempo-source :source :link}}
                  
                  {:fx/type setting-row
                   :id "link-align-beats"
                   :label "Align beats with Link"
                   :description "Line the app's beats up with the Link session's (beats, not bars; requires BPM sync)"
                   :checked? beat-sync?
                   :disabled? (or (not link-enabled?) (not sync-enabled?))
                   :on-change {:event/type :timing/link-set-beat-sync}}]}
      
      {:fx/type :v-box
       :spacing 8
       :children [{:fx/type :label
                   :text "Startup"
                   :style-class ["label" "text-secondary"]}
                  
                  {:fx/type setting-row
                   :id "link-auto-connect"
                   :label "Auto-connect Carabiner on startup"
                   :description "Automatically connect to Carabiner daemon when the app starts"
                   :checked? auto-connect?
                   :disabled? false
                   :on-change {:event/type :timing/link-set-auto-connect}}]}
      
      {:fx/type :v-box
       :spacing 8
       :children [{:fx/type :label
                   :text "Advanced"
                   :style-class ["label" "text-secondary"]}
                  
                  {:fx/type latency-input
                   :latency-ms latency-ms
                   :disabled? (not link-enabled?)}
                  
                  {:fx/type :label
                   :text "Positive values = packets arrive late, negative = early: the aligned beats run that far ahead of Link"
                   :style-class ["label" "hint"]
                   :padding {:left 8}}]}])))
