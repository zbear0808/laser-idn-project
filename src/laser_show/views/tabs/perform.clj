(ns laser-show.views.tabs.perform
  "The Perform tab: vibe mode, read from two metres: the vibe, tempo and beat, the vibes
   to jump to, the five pads, the faders and controllers, and learning their controls
   (a right-click on a pad or a meter, or Learn all). Each part subscribes
   to what it shows, so a press re-renders its own pad; the banners are always there,
   hidden while empty, so showing one never makes new pad nodes and a held pad keeps
   getting its release."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.timeline.recording :as recording]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.slider-meters :as slider-meters]
            [laser-show.views.components.vibe-pads :as vibe-pads]
            [laser-show.views.components.vibe-rotation :as vibe-rotation]
            [laser-show.views.components.vibe-strip :as vibe-strip]
            [laser-show.views.components.pattern-pads :as pattern-pads]
            [laser-show.views.components.text :as text])
  (:import [javafx.scene.control Labeled]))

(defn- banner
  [{:keys [fx/context]}]
  (let [{:keys [banner]} (fx/sub-ctx context vibe-subs/vibe-header)]
    (text/optional-label banner {:id "vibe-banner"
                                 :style-class "vibe-banner"
                                 :max-width Double/MAX_VALUE
                                 :wrap-text true})))

(defn- output-banner
  [{:keys [fx/context]}]
  (let [text (fx/sub-ctx context vibe-subs/vibe-output-banner)]
    (text/optional-label text {:id "vibe-no-output"
                               :style-class "vibe-banner"
                               :max-width Double/MAX_VALUE
                               :wrap-text true})))

(defn- show-lock-controls
  [{:keys [fx/context]}]
  (let [{:keys [locked? notice]} (fx/sub-ctx context vibe-subs/vibe-show-lock)]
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
  "The ● REC label's :text (● REC or ● FINISHING and the show's name, blank with none)
   and :count-in-text, shown instead while it counts in."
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
  (let [status (fx/sub-ctx context timeline-subs/recording-status)]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-rec!
     :desc {:fx/type :label
            :id "vibe-rec"
            :style-class "vibe-rec"
            :user-data (merge (select-keys status [:session-id :count-in-at]) (rec-texts status))
            :visible (some? status)
            :managed (some? status)}}))

(def ^:private slot-names {:slider-1 "INTENSITY" :slider-2 "MORPH"})

(defn- role-name [role] (str/upper-case (name role)))

(defn learn-prompt-text
  "What the header asks for while a learn waits (vibe-header's :learning, {:role r} or
   {:slot s}): the key for a pad, with Learn all's step and the key it refused
   (wizard, vibe-wizard's), or the fader for a meter; nil while nothing learns."
  [{:keys [role slot]} {:keys [step of refused]}]
  (cond
    role (str "Press the key for " (role-name role)
              (when step (str " (" step " of " of ")"))
              (when refused (str " · that key is " (role-name refused) "'s already")))
    slot (str "Move the fader for " (slot-names slot))))

(defn- learn-prompt
  [{:keys [fx/context]}]
  (let [{:keys [learning wizard]} (fx/sub-ctx context vibe-subs/vibe-header)
        text (learn-prompt-text learning wizard)
        learn (when wizard (fx/sub-ctx context input-subs/learn-for-target {:type :vibe :role (:role wizard)}))]
    {:fx/type :h-box
     :spacing 12
     :alignment :center-left
     :visible (some? text)
     :managed (some? text)
     :children [{:fx/type :label
                 :id "vibe-learn-prompt"
                 :style-class "vibe-learn-prompt"
                 :text (str text)
                 :visible (some? text)}
                {:fx/type :button
                 :id "vibe-wizard-cancel"
                 :style-class "button-secondary"
                 :focus-traversable false
                 :text "Cancel"
                 :visible (some? wizard)
                 :managed (some? wizard)
                 :on-action (merge {:event/type :vibe/wizard-cancel} learn)}]}))

(defn- back-to-show
  [{:keys [fx/context]}]
  (let [overridden? (fx/sub-ctx context timeline-subs/automation-overridden?)]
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
  (let [{vibe-name :name :keys [color energy rotation]} (fx/sub-ctx context vibe-subs/vibe-header)
        locked? (= :locked rotation)
        audience? (fx/sub-ctx context vibe-subs/vibe-audience?)]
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
                              {:fx/type learn-prompt}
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
  (let [{:keys [status-text]} (fx/sub-ctx context projector-subs/connection-status)
        devices (fx/sub-ctx context input-subs/midi-connected-devices)
        refused (fx/sub-ctx context vibe-subs/vibe-refused-text)
        {:keys [all-learned?]} (fx/sub-ctx context vibe-subs/vibe-perform-status)
        wizard? (some? (fx/sub-ctx context vibe-subs/vibe-wizard))]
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
                                              :style-class ["vibe-status" "zone-pattern-warning" "zone-pattern-warning-warn"]})
                {:fx/type :region :h-box/hgrow :always}
                {:fx/type :label
                 :id "vibe-learn-hint"
                 :style-class ["vibe-status" "vibe-status-none"]
                 :text "Right-click a pad or fader to learn a control"
                 :visible (not all-learned?)
                 :managed (not all-learned?)}
                {:fx/type :button
                 :id "vibe-learn-all"
                 :style-class "button-secondary"
                 :focus-traversable false
                 :text "Learn all"
                 :visible (not wizard?)
                 :managed (not wizard?)
                 :on-action {:event/type :vibe/learn-all :document-id (fx/sub-ctx context subs/document-id)}}]}))

(defn perform-tab
  "The Perform tab: the BLACKOUT and NO OUTPUT banners, header, vibe strip,
   pads, the faders' meters, the pattern pads (zones plan Z5) and status
   line."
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
              {:fx/type pattern-pads/pattern-pad-row}
              {:fx/type status-line}]})
