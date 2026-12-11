(ns laser-show.views.tabs.perform
  "The Perform tab: vibe mode, made to read from two metres. The current
   vibe's name and colour with the tempo and the beat, the vibes to jump to,
   the five pads, where the two faders are, and whether the output and the
   controllers are there. The preview stays beside it (views/root.clj).
   
   Each part subscribes to what it shows (subs.clj, Vibe mode), so a press
   re-renders its own pad, a vibe change the strip, the header and VIBE's
   pad, and a beat the tempo only. The banners are always there, hidden
   while they have nothing to say, so showing one never makes new nodes of
   the pads below it: a held pad keeps getting its release. The header
   flashes on each vibe change, from the show clock's newest tick. The show
   lock's switch is in the header (events/show_lock.clj)."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.subs :as subs]
            [laser-show.timeline.recording :as recording]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.slider-meters :as slider-meters]
            [laser-show.views.components.vibe-pads :as vibe-pads]
            [laser-show.views.components.vibe-rotation :as vibe-rotation]
            [laser-show.views.components.vibe-strip :as vibe-strip]
            [laser-show.views.components.zone-map-pads :as zone-map-pads]
            [laser-show.views.components.pattern-pads :as pattern-pads]
            [laser-show.views.components.text :as text])
  (:import [javafx.scene.control Labeled]))

(defn- banner
  [{:keys [fx/context]}]
  (let [{:keys [banner]} (fx/sub-ctx context subs/vibe-header)]
    (text/optional-label banner {:id "vibe-banner"
                                 :style-class "vibe-banner"
                                 :max-width Double/MAX_VALUE
                                 :wrap-text true})))

(defn- output-banner
  [{:keys [fx/context]}]
  (let [text (fx/sub-ctx context subs/vibe-output-banner)]
    (text/optional-label text {:id "vibe-no-output"
                               :style-class "vibe-banner"
                               :max-width Double/MAX_VALUE
                               :wrap-text true})))

(defn- show-lock-controls
  [{:keys [fx/context]}]
  (let [{:keys [locked? notice]} (fx/sub-ctx context subs/vibe-show-lock)]
    {:fx/type :h-box
     :spacing 12
     :alignment :center-right
     :children [(text/optional-label notice {:id "vibe-lock-notice"
                                             :style-class "vibe-lock-notice"})
                {:fx/type :toggle-button
                 :id "vibe-show-lock"
                 :text "SHOW LOCK"
                 :style-class ["toggle-button" "vibe-show-lock"]
                 :focus-traversable false
                 :selected locked?
                 :on-action {:event/type :vibe/set-show-lock :locked? (not locked?)}}]}))

(defn- tempo
  [{:keys [fx/context]}]
  (let [bpm (fx/sub-ctx context subs/bpm)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-right
     :children [{:fx/type :label
                 :id "vibe-bpm"
                 :style-class "vibe-header-text"
                 :text (format "%.1f BPM" (double bpm))}
                {:fx/type clock-view/ext-clock-redraw
                 :redraw! #'clock-view/redraw-beat-squares!
                 :desc {:fx/type :h-box
                        :spacing 8
                        :alignment :center-right
                        :children (mapv (fn [i]
                                          {:fx/type :region
                                           :id (str "vibe-beat-" i)
                                           :min-width 20
                                           :min-height 20
                                           :max-width 20
                                           :max-height 20
                                           :style-class (cond-> ["beat-square"]
                                                          (zero? i) (conj "beat-downbeat"))})
                                        (range 4))}}]}))

(defn rec-texts
  "The ● REC label's two texts for the recording status
   (subs/recording-status): :text, ● REC or ● FINISHING and the show's name (blank with no
   recording), and :count-in-text, shown instead while a recording counts
   in."
  [{:keys [state name]}]
  {:text (case state
           :stopping (str "● FINISHING · " name)
           :recording (str "● REC · " name)
           "")
   :count-in-text (when (= :recording state) (str "● COUNT-IN · " name))})

(defn rec-text
  "The ● REC label's text at the show clock's tick snapshot: the count-in
   text while recording/counting-in? says the session counts in, else the
   label's text."
  [snapshot {:keys [session-id count-in-at text count-in-text]}]
  (if (and count-in-text (recording/counting-in? snapshot session-id count-in-at)) count-in-text text))

(defn- redraw-rec!
  [^Labeled label snapshot data]
  (clock-view/set-text! label (rec-text snapshot data)))

(defn- rec-label
  [{:keys [fx/context]}]
  (let [status (fx/sub-ctx context subs/recording-status)]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-rec!
     :desc {:fx/type :label
            :id "vibe-rec"
            :style-class "vibe-rec"
            :user-data (merge (select-keys status [:session-id :count-in-at]) (rec-texts status))
            :visible (some? status)
            :managed (some? status)}}))

(defn- back-to-show
  [{:keys [fx/context]}]
  (let [overridden? (fx/sub-ctx context subs/automation-overridden?)]
    {:fx/type :button
     :id "re-enable-automation"
     :text "Back to show"
     :style-class (cond-> ["button" "vibe-back-to-show"] overridden? (conj "vibe-back-to-show-lit"))
     :focus-traversable false
     :disable (not overridden?)
     :tooltip {:fx/type :tooltip
               :text "Re-Enable Automation: the playing shows' recorded look, bed and fader curves take over from your live input again"}
     :on-action {:event/type :automation/re-enable}}))

(defn- header
  [{:keys [fx/context]}]
  (let [{vibe-name :name :keys [color energy rotation learning]} (fx/sub-ctx context subs/vibe-header)
        locked? (= :locked rotation)
        audience? (fx/sub-ctx context subs/vibe-audience?)]
    {:fx/type :stack-pane
     :children
     [{:fx/type :v-box
       :id "vibe-header"
       :style-class "vibe-header"
       :style (when color (str "-fx-background-color: " color ";"))
       :spacing 6
       :children [{:fx/type :h-box
                   :alignment :center-left
                   :spacing 16
                   :children [{:fx/type :label
                               :id "vibe-header-name"
                               :style-class "vibe-header-name"
                               :text (if vibe-name (str/upper-case vibe-name) "No vibes yet")}
                              {:fx/type :label
                               :id "vibe-header-locked"
                               :style-class "vibe-header-locked"
                               :text "LOCKED"
                               :visible locked?
                               :managed locked?}
                              {:fx/type :label
                               :id "vibe-header-audience"
                               :style-class "vibe-header-audience"
                               :text "AUDIENCE ALLOWED"
                               :visible audience?
                               :managed audience?}
                              {:fx/type rec-label}
                              {:fx/type back-to-show}
                              {:fx/type :region
                               :h-box/hgrow :always}
                              {:fx/type tempo}]}
                  {:fx/type :h-box
                   :alignment :center-left
                   :spacing 16
                   :children [{:fx/type :label
                               :id "vibe-header-energy"
                               :style-class "vibe-header-text"
                               :text (if energy (str "energy " (vibe-strip/energy-dots energy)) "")}
                              {:fx/type :label
                               :id "vibe-learn-prompt"
                               :style-class "vibe-learn-prompt"
                               :text (if learning (str "Press the key for " (str/upper-case (name learning))) "")
                               :visible (some? learning)
                               :managed (some? learning)}
                              {:fx/type :region
                               :h-box/hgrow :always}
                              {:fx/type vibe-rotation/rotation-controls}
                              {:fx/type show-lock-controls}]}]}
      {:fx/type clock-view/ext-clock-redraw
       :redraw! #'vibe-pads/redraw-pulse!
       :desc {:fx/type :region
              :id "vibe-header-flash"
              :user-data :vibe
              :opacity 0.0
              :mouse-transparent true
              :style-class "vibe-header-flash"}}]}))

(defn- status-line
  [{:keys [fx/context]}]
  (let [{:keys [status-text]} (fx/sub-ctx context subs/connection-status)
        devices (fx/sub-ctx context subs/midi-connected-devices)
        refused (fx/sub-ctx context subs/vibe-refused-text)]
    {:fx/type :h-box
     :id "vibe-status"
     :spacing 24
     :alignment :center-left
     :children [{:fx/type :label
                 :id "vibe-output"
                 :style-class "vibe-status"
                 :text (str "Output: " status-text)}
                {:fx/type :label
                 :id "vibe-midi"
                 :style-class (cond-> ["vibe-status"] (empty? devices) (conj "vibe-status-none"))
                 :text (if (seq devices)
                         (str "MIDI: " (str/join ", " (sort devices)) " ✓")
                         "MIDI: none connected")}
                (text/optional-label refused {:id "vibe-refused"
                                              :style-class ["vibe-status" "zone-pattern-warning" "zone-pattern-warning-warn"]})]}))

(defn perform-tab
  "The Perform tab: the BLACKOUT and NO OUTPUT banners, header, vibe strip,
   pads, the faders' meters, the zone map pads (zones plan Z4), the pattern
   pads (Z5) and status line."
  [_]
  {:fx/type :v-box
   :id "perform-content"
   :spacing 14
   :padding 16
   :children [{:fx/type banner}
              {:fx/type output-banner}
              {:fx/type header}
              {:fx/type vibe-strip/vibe-strip}
              {:fx/type vibe-pads/pad-row :v-box/vgrow :always}
              {:fx/type slider-meters/meter-row}
              {:fx/type zone-map-pads/map-pad-row}
              {:fx/type pattern-pads/pattern-pad-row}
              {:fx/type status-line}]})
