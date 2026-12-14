(ns laser-show.views.toolbar
  "Toolbar component with transport controls, BLACKOUT, BPM, beat indicator, and
   connection status."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.text :as phrases]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [clj-font-awesome.core :as fa]
            [cljfx-svg.core :as svg]
            [laser-show.common.util :as u]
            [laser-show.common.notice :as notice]
            [laser-show.vibes.engine :as engine]
            [laser-show.views.components.text :as text])
  (:import [javafx.scene.control ProgressBar]))

(defn- transport-button
  [{:keys [icon tooltip on-action active? context-menu]}]
  (cond-> {:fx/type :button
           :id (case icon
                 :play "play-btn"
                 :stop "stop-btn"
                 :rotate-right "retrigger-btn"
                 "transport-btn")
           :graphic {:fx/type fa/icon
                     :name icon
                     :size 12}
           :style-class (if active? "transport-btn-active" "transport-btn")
           :tooltip {:fx/type :tooltip :text tooltip}
           :focus-traversable false
           :on-action on-action}
    context-menu (assoc :context-menu context-menu)))

(defn- cues-text
  [n]
  (phrases/count-text n "cue" "cues"))

(def ^:private stop-target
  {:type :stop-all})

(defn- transport-controls
  [{:keys [fx/context]}]
  (let [playing? (fx/sub-ctx context subs/playing?)
        held (fx/sub-ctx context subs/held-cue-count)
        learn (fx/sub-ctx context input-subs/learn-for-target stop-target)
        bindings (fx/sub-ctx context trigger-bank/target-bindings stop-target)
        dark? (:on? (fx/sub-ctx context subs/blackout-control))
        tip (cond
              playing? "Stop · Space. The cues wait for ▶; a cue you start next plays on its own. Test patterns go off."
              dark? notice/blackout-hint
              (pos? held) (str "Resume " (cues-text held) " · Space")
              :else "Play · Space")]
    {:fx/type :h-box
     :spacing 4
     :alignment :center-left
     :children [{:fx/type transport-button
                 :icon (if playing? :stop :play)
                 :tooltip (if (seq bindings)
                            (str tip "\nStop control: " (trigger-bank/bindings-text bindings ""))
                            tip)
                 :on-action {:event/type (if playing? :transport/stop :transport/play)}
                 :active? playing?
                 :context-menu {:fx/type :context-menu
                                :items (trigger-bank/learn-menu-items
                                        context
                                        {:id-prefix "transport-stop" :noun "Stop Control" :target stop-target
                                         :bindings bindings
                                         :clear {:event/type :input/clear-cell-triggers :target-action stop-target}})}}
                {:fx/type transport-button
                 :icon :rotate-right
                 :tooltip "Retrigger"
                 :on-action {:event/type :transport/retrigger}
                 :active? false}
                {:fx/type :label
                 :id "transport-learn-prompt"
                 :text "Press the control for Stop"
                 :style (trigger-bank/learn-prompt-style)
                 :visible (some? learn)
                 :managed (some? learn)}]}))

(defn- redraw-hold-bar!
  [^ProgressBar bar _ held-at]
  (.setProgress bar (if (number? held-at)
                      (min 1.0 (/ (double (- (System/currentTimeMillis) (long held-at))) (double engine/restore-hold-ms)))
                      0.0)))

(defn- blackout-button
  [{:keys [fx/context]}]
  (let [{:keys [on? held-at]} (fx/sub-ctx context subs/blackout-control)
        held? (some? held-at)
        pointer {:event/type :vibe/pointer :role :blackout}]
    {:fx/type :v-box
     :alignment :center
     :children [{:fx/type :label
                 :id "blackout-btn"
                 :text (if on? "BLACKOUT ON · hold 1 s" "BLACKOUT")
                 :focus-traversable false
                 :max-height Double/MAX_VALUE
                 :style-class (cond-> ["blackout-btn"]
                                on? (conj "blackout-btn-on")
                                held? (conj "blackout-btn-held"))
                 :tooltip {:fx/type :tooltip
                           :text (if on?
                                   "Hold for 1 s, then let go: the held cues and the vibe's bed come back."
                                   "BLACKOUT · Esc. Every laser dark now, test patterns too, and it stays dark: cue presses wait. Hold it for 1 s to bring the light back.")}
                 :on-mouse-pressed pointer
                 :on-mouse-released pointer
                 :on-touch-pressed pointer
                 :on-touch-released pointer}
                {:fx/type clock-view/ext-clock-redraw
                 :redraw! #'redraw-hold-bar!
                 :every-ms 40
                 :sample-every-interval? true
                 :desc {:fx/type :progress-bar
                        :id "blackout-hold-bar"
                        :style-class ["progress-bar" "blackout-hold-bar"]
                        :max-width Double/MAX_VALUE
                        :focus-traversable false
                        :mouse-transparent true
                        :progress 0.0
                        :user-data held-at
                        :visible held?
                        :managed held?}}]}))

(def trigger-mode-options
  "Options for global trigger mode dropdown."
  [{:id :default :name "Default"}
   {:id :toggle :name "Toggle"}
   {:id :retrigger :name "Retrigger"}])

(defn- trigger-mode-selector
  [{:keys [fx/context]}]
  (let [current-mode (fx/sub-ctx context subs/global-trigger-mode)
        current-option (or (u/seek #(= (:id %) current-mode) trigger-mode-options)
                           (first trigger-mode-options))]
    {:fx/type :h-box
     :spacing 4
     :alignment :center-left
     :children [{:fx/type :label
                 :text "Trigger:"
                 :style-class "label-secondary"}
                (text/cells {:fx/type :combo-box
                             :id "trigger-mode-selector"
                             :value current-option
                             :pref-width 90
                             :focus-traversable false
                             :items trigger-mode-options
                             :on-value-changed {:event/type :timing/set-global-trigger-mode}}
                            (fn [mode] {:text (or (:name mode) "Default")}))]}))

(defn parse-bpm
  "The BPM typed into the BPM field, or nil unless it is a finite tempo
   above 0 (cue-timing/tempo)."
  [text]
  (cue-timing/tempo (parse-double (str/trim text))))

(defn- bpm-display
  [{:keys [fx/context]}]
  (let [bpm (fx/sub-ctx context subs/bpm)
        followed? (boolean (fx/sub-ctx context input-subs/tempo-followed?))]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text "BPM:"
                 :style-class "label-secondary"}
                {:fx/type commit-field/commit-field
                 :id "bpm-input"
                 :text (format "%.1f" (double bpm))
                 :disable followed?
                 :pref-width 60
                 :style-class "text-field-dark-sm"
                 :on-commit (fn [typed]
                              (when-let [new-bpm (parse-bpm typed)]
                                {:event/type :timing/set-bpm
                                 :bpm new-bpm}))}]}))

(defn- tap-tempo-button
  [{:keys [fx/context]}]
  {:fx/type :button
   :id "tap-tempo-btn"
   :disable (boolean (fx/sub-ctx context input-subs/tempo-followed?))
   :pref-width 50
   :text "TAP"
   :graphic {:fx/type fa/icon
             :name :drum
             :size 16}
   :style-class "transport-btn"
   :focus-traversable false
   :tooltip {:fx/type :tooltip :text "Tap to set BPM"}
   :on-action {:event/type :timing/tap-tempo}})

(defn- beat-square
  [{:keys [index downbeat?]}]
  {:fx/type :region
   :id (str "beat-square-" index)
   :pref-width 12
   :pref-height 12
   :style-class (cond-> ["beat-square"]
                  downbeat? (conj "beat-downbeat"))})

(defn- beat-indicator
  [_]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'clock-view/redraw-beat-squares!
   :desc {:fx/type :h-box
          :spacing 3
          :alignment :center
          :style-class "beat-indicator"
          :children (mapv (fn [i]
                            {:fx/type beat-square
                             :index i
                             :downbeat? (= i 0)})
                          (range 4))}})

(defn- bpm-controls
  [{:keys [fx/context]}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children [{:fx/type bpm-display}
              {:fx/type beat-indicator}
              {:fx/type tap-tempo-button}]})

(defn link-button
  "The toolbar's Link button for input-subs/link-status: :event connects Carabiner, then
   enables Link, then toggles tempo follow; :disable? while connecting, :active? while
   following, :tooltip."
  [{:keys [carabiner-connected? connecting link-enabled? sync-enabled? link-bpm link-peers]}]
  {:tooltip (cond
              (and (not carabiner-connected?) connecting) "Connecting to Carabiner…"
              (not carabiner-connected?) "Carabiner not connected — click to connect"
              (not link-enabled?) "Carabiner ready - Click to enable Link"
              :else (format "%s (%s, %d peers)\nClick to %s BPM sync"
                            (if sync-enabled? "Syncing BPM from Ableton Link" "Link enabled")
                            (if link-bpm (format "%.1f BPM" (double link-bpm)) "waiting for tempo")
                            link-peers (if sync-enabled? "stop" "enable")))
   :event {:event/type (cond
                         (not carabiner-connected?) :timing/carabiner-connect
                         link-enabled? :timing/toggle-link-sync
                         :else :timing/link-toggle)}
   :disable? (and (not carabiner-connected?) (some? connecting))
   :active? (boolean (and link-enabled? sync-enabled?))})

(defn- link-sync-button
  [{:keys [fx/context]}]
  (let [{:keys [tooltip event disable? active?]} (link-button (fx/sub-ctx context input-subs/link-status))]
    {:fx/type :button
     :id "link-sync-btn"
     :disable disable?
     :pref-width 50
     :graphic {:fx/type svg/icon :src "ableton.svg" :color :white :size 36}
     :style-class (if active? "transport-btn-active" "transport-btn")
     :focus-traversable false
     :tooltip {:fx/type :tooltip :text tooltip}
     :on-action event}))

(defn- connection-indicator
  [{:keys [state]}]
  {:fx/type :region
   :id "streaming-indicator"
   :pref-width 10
   :pref-height 10
   :style-class ["status-indicator"
                 (case state
                   :streaming "status-indicator-connected"
                   (:starting :mixed :stopping) "status-indicator-connecting"
                   (:stopped :idle) "status-indicator-off"
                   "status-indicator-disconnected")]})

(defn- output-held-chip
  [{:keys [fx/context]}]
  (let [{:keys [held chip tooltip]} (fx/sub-ctx context subs/dark-status)
        shown? (boolean (and held (pos? held)))]
    {:fx/type :label
     :id "output-held-chip"
     :text (str chip)
     :style-class "output-held-chip"
     :tooltip {:fx/type :tooltip :text (str tooltip)}
     :visible shown?
     :managed shown?}))

(defn- low-fps-chip
  [{:keys [fx/context]}]
  (let [lows (fx/sub-ctx context projector-subs/low-fps-projectors)
        text (load-warning/low-fps-text lows)]
    (text/optional-label text {:id "low-fps-chip"
                               :style-class "low-fps-chip"
                               :tooltip {:fx/type :tooltip :text (load-warning/low-fps-tooltip lows)}
                               :on-mouse-clicked {:event/type :ui/reveal-projector :projector-id (:id (first lows))}})))

(defn- connection-status
  [{:keys [fx/context]}]
  (let [{:keys [running? state status-text errors]} (fx/sub-ctx context projector-subs/connection-status)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children (filterv
                some?
                [{:fx/type connection-indicator
                  :state state}
                 (cond-> {:fx/type :label
                          :id "streaming-status-label"
                          :text status-text
                          :style-class "label-secondary"}
                   (seq errors) (assoc :tooltip {:fx/type :tooltip
                                                 :text (str/join "\n" errors)}))
                 (when (= :idle state)
                   {:fx/type :hyperlink
                    :id "streaming-projectors-link"
                    :text "Projectors…"
                    :style-class "toolbar-link"
                    :focus-traversable false
                    :on-action {:event/type :ui/set-active-tab :tab-id :projectors}})
                 {:fx/type :button
                  :id "stream-btn"
                  :text (if running? "Stop streaming" "Stream")
                  :tooltip {:fx/type :tooltip
                            :text (if running?
                                    (str "Close every laser's stream. They go dark, and Stream opens them again. "
                                         "BLACKOUT (Esc) goes dark at once and keeps the streams open.")
                                    "Open a stream to every laser that is on.")}
                  :graphic {:fx/type fa/icon
                            :name :network-wired
                            :size 12}
                  :style-class "btn-sm"
                  :focus-traversable false
                  :on-action {:event/type (if running?
                                            :idn/stop-multi-streaming
                                            :idn/start-multi-streaming)}}])}))

(defn toolbar
  [{:keys [fx/context]}]
  {:fx/type :h-box
   :style-class "toolbar"
   :alignment :center-left
   :children [{:fx/type transport-controls}
              {:fx/type :separator :orientation :vertical :padding {:left 12 :right 12}}
              {:fx/type blackout-button}
              {:fx/type :separator :orientation :vertical :padding {:left 12 :right 12}}
              {:fx/type trigger-mode-selector}
              {:fx/type :separator :orientation :vertical}
              {:fx/type bpm-controls}
              {:fx/type link-sync-button}
              {:fx/type :separator :orientation :vertical}
              {:fx/type :region :h-box/hgrow :always}
              {:fx/type output-held-chip}
              {:fx/type low-fps-chip}
              {:fx/type connection-status}]})
