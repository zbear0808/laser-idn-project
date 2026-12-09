(ns laser-show.views.toolbar
  "Toolbar component with transport controls, BPM, beat indicator, and connection status."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.subs :as subs]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [clj-font-awesome.core :as fa]
            [cljfx-svg.core :as svg]
            [laser-show.common.util :as u]
            [laser-show.views.components.text :as text]))

(defn transport-button
  "A transport control button (play/stop/etc), with context-menu when
   given."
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
  (text/count-text n "cue" "cues"))

(def ^:private stop-target
  {:type :stop-all})

(defn transport-controls
  "Play/Stop/Retrigger controls. Stop is the blackout: it holds the cues in
   play (subs/held-cue-count), and Play resumes them. Play/Stop's menu
   learns a control for Stop (:stop-all), which its tooltip names."
  [{:keys [fx/context]}]
  (let [playing? (fx/sub-ctx context subs/playing?)
        held (fx/sub-ctx context subs/held-cue-count)
        learn (fx/sub-ctx context subs/learn-for-target stop-target)
        bindings (fx/sub-ctx context trigger-bank/target-bindings stop-target)
        tip (cond
              playing? "Stop (blackout)"
              (pos? held) (str "Resume " (cues-text held))
              :else "Play")]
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
                                        {:id-prefix "transport-stop" :noun "Stop Control" :target stop-target
                                         :learn learn :bindings bindings
                                         :document-id (fx/sub-ctx context subs/document-id)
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

(def trigger-mode-options
  "Options for global trigger mode dropdown."
  [{:id :default :name "Default"}
   {:id :toggle :name "Toggle"}
   {:id :retrigger :name "Retrigger"}])

(defn trigger-mode-selector
  "Global trigger mode selector dropdown.
   
   Modes:
   - Default: Use per-cue trigger mode settings
   - Toggle: Override all cues to click ON/OFF behavior
   - Retrigger: Override all cues to always restart behavior"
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
                {:fx/type :combo-box
                 :id "trigger-mode-selector"
                 :value current-option
                 :pref-width 90
                 :focus-traversable false
                 :items trigger-mode-options
                 :button-cell (fn [mode]
                                {:text (or (:name mode) "Default")})
                 :cell-factory {:fx/cell-type :list-cell
                                :describe (fn [mode]
                                            {:text (or (:name mode) "Default")})}
                 :on-value-changed {:event/type :timing/set-global-trigger-mode}}]}))

(defn parse-bpm
  "The BPM typed into the BPM field, or nil unless it is a finite tempo
   above 0 (cue-timing/tempo)."
  [text]
  (cue-timing/tempo (parse-double (str/trim text))))

(defn bpm-display
  "BPM display with editable value. It sets the BPM on Enter or when it
   loses focus; text that is no BPM puts the BPM back. Disabled while the
   app follows Link's tempo (Link on with Sync BPM): it shows Link's then,
   and a typed one would change nothing."
  [{:keys [fx/context]}]
  (let [bpm (fx/sub-ctx context subs/bpm)
        following-link? (boolean (fx/sub-ctx context subs/link-sync-enabled?))]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text "BPM:"
                 :style-class "label-secondary"}
                {:fx/type commit-field/commit-field
                 :id "bpm-input"
                 :text (format "%.1f" (double bpm))
                 :disable following-link?
                 :pref-width 60
                 :style-class "text-field-dark-sm"
                 :on-commit (fn [typed]
                              (when-let [new-bpm (parse-bpm typed)]
                                {:event/type :timing/set-bpm
                                 :bpm new-bpm}))}]}))

(defn tap-tempo-button
  "Tap tempo button. Disabled while the app follows Link's tempo (Link on
   with Sync BPM): taps do nothing then, from any source."
  [{:keys [fx/context]}]
  {:fx/type :button
   :id "tap-tempo-btn"
   :disable (boolean (fx/sub-ctx context subs/link-sync-enabled?))
   :pref-width 50
   :text "TAP"
   :graphic {:fx/type fa/icon
             :name :drum
             :size 16}
   :style-class "transport-btn"
   :focus-traversable false
   :tooltip {:fx/type :tooltip :text "Tap to set BPM"}
   :on-action {:event/type :timing/tap-tempo}})

(defn beat-square
  [{:keys [index current-beat? downbeat?]}]
  {:fx/type :region
   :id (str "beat-square-" index)
   :pref-width 12
   :pref-height 12
   :style-class (cond-> ["beat-square"]
                  current-beat? (conj "beat-active")
                  downbeat? (conj "beat-downbeat"))})

(defn beat-indicator
  "4-square beat indicator showing the beat in the bar. It re-renders on each
   beat only: the show clock reports the beat (:show-clock/status), from
   effective beats, which glide smoothly during a tap tempo resync."
  [{:keys [fx/context]}]
  (let [beat-index (fx/sub-ctx context subs/beat-index)]
    {:fx/type :h-box
     :spacing 3
     :alignment :center
     :style-class "beat-indicator"
     :children (mapv (fn [i]
                       {:fx/type beat-square
                        :index i
                        :current-beat? (= i beat-index)
                        :downbeat? (= i 0)})
                     (range 4))}))

(defn bpm-controls
  "BPM display, beat indicator, and tap tempo."
  [{:keys [fx/context]}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children [{:fx/type bpm-display}
              {:fx/type beat-indicator}
              {:fx/type tap-tempo-button}]})

(defn link-button
  "What the toolbar's Link button shows and does for subs/link-status:
   :event connects Carabiner while it isn't connected (one click, as
   Settings' Connect), then enables Link, then toggles whether the app
   follows its tempo; :disable? while that connect waits; :active? while
   the app follows Link's tempo; and its :tooltip."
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

(defn link-sync-button
  "The toolbar's Link button (link-button)."
  [{:keys [fx/context]}]
  (let [{:keys [tooltip event disable? active?]} (link-button (fx/sub-ctx context subs/link-status))]
    {:fx/type :button
     :id "link-sync-btn"
     :disable disable?
     :pref-width 50
     :graphic {:fx/type svg/icon :src "ableton.svg" :color :white :size 36}
     :style-class (if active? "transport-btn-active" "transport-btn")
     :focus-traversable false
     :tooltip {:fx/type :tooltip :text tooltip}
     :on-action event}))

(defn connection-indicator
  "Visual streaming status indicator (a style class per state): green only
   while every wanted output streams; amber while they start, some still
   start (:mixed), they stop, or none is enabled."
  [{:keys [state]}]
  {:fx/type :region
   :id "streaming-indicator"
   :pref-width 10
   :pref-height 10
   :style-class ["status-indicator"
                 (case state
                   :streaming "status-indicator-connected"
                   (:starting :mixed :stopping :idle) "status-indicator-connecting"
                   "status-indicator-disconnected")]})

(defn output-held-chip
  "\"OUTPUT OFF · 4 cues held\" while Stop holds cues: nothing is drawn, and
   Play resumes them. Out of the layout otherwise."
  [{:keys [fx/context]}]
  (let [held (fx/sub-ctx context subs/held-cue-count)]
    {:fx/type :label
     :id "output-held-chip"
     :text (str "OUTPUT OFF · " (cues-text held) " held")
     :style-class "output-held-chip"
     :tooltip {:fx/type :tooltip
               :text "Stop blacks the output out and keeps the cues. Play resumes them."}
     :visible (pos? held)
     :managed (pos? held)}))

(defn low-fps-chip
  "\"LOW FPS · Laser R 14 fps\" while a laser is still below its minimum fps
   after the fit guard (subs/low-fps-projectors, the lowest, and \" +1\" for
   each other one; zones plan Z3); a click opens that laser's card. A laser
   the guard thinned back up to its minimum gets no chip (Q-Z3-5 A). Out of
   the layout otherwise."
  [{:keys [fx/context]}]
  (let [lows (fx/sub-ctx context subs/low-fps-projectors)
        text (load-warning/low-fps-text lows)]
    (text/optional-label text {:id "low-fps-chip"
                               :style-class "low-fps-chip"
                               :tooltip {:fx/type :tooltip :text (load-warning/low-fps-tooltip lows)}
                               :on-mouse-clicked {:event/type :ui/reveal-projector :projector-id (:id (first lows))}})))

(defn connection-status
  "Streaming status and the Stream/Stop button.
   
   The button follows the operator's intent ([:backend :streaming :running?]);
   the label says what the output runtime reports is actually streaming. On
   with no projector enabled, a link opens the Projectors tab."
  [{:keys [fx/context]}]
  (let [{:keys [running? state status-text errors]} (fx/sub-ctx context subs/connection-status)]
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
                  :text (if running? "Stop" "Stream")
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
              {:fx/type trigger-mode-selector}
              {:fx/type :separator :orientation :vertical}
              {:fx/type bpm-controls}
              {:fx/type link-sync-button}
              {:fx/type :separator :orientation :vertical}
              {:fx/type :region :h-box/hgrow :always}
              {:fx/type output-held-chip}
              {:fx/type low-fps-chip}
              {:fx/type connection-status}]})
