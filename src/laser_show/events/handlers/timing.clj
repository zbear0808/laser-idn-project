(ns laser-show.events.handlers.timing
  "Timing events: BPM and tap tempo, the transport, Ableton Link (through
   input.link's Carabiner connection; app state holds only its status), and
   the show clock's reports (:show-clock/*). Show time is the show clock's:
   these write intents and requests to [:playback] for its next tick."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.helpers :as h]
            [laser-show.common.timing :as timing]
            [laser-show.common.notice :as notice]
            [laser-show.input.link :as link]
            [laser-show.input.midi :as midi]
            [laser-show.input.status :as status]
            [laser-show.routing.zone-effects :as ze]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.triggers.tap-tempo :as tap]
            [clojure.tools.logging :as log]))

(defn counted-request
  "state asking the show clock for kind once, with id [t n]: the event's
   time and the kind's next count, so the same state, event and time give the
   same result (the vibe fuzz's invariant 11)."
  [state kind t]
  (let [id (get-in state [:playback :requests kind :id])
        n (if (vector? id) (long (second id)) 0)]
    (assoc-in state [:playback :requests kind] {:id [t (inc n)]})))

(defn- request
  ([state kind] (request state kind {}))
  ([state kind extra]
   (assoc-in state [:playback :requests kind] (assoc extra :id (random-uuid)))))

(defn- handle-timing-set-bpm
  [{:keys [bpm state]}]
  {:state (if (ex/tempo-followed? state)
            state
            (assoc-in state [:timing :bpm] (double bpm)))})

(defn- handle-timing-tap-tempo
  [{:keys [state] :as event}]
  (let [now (timing/event-time event)
        taps (get-in state [:timing :tap])
        taps' (tap/tap taps now)]
    {:state (if (or (ex/tempo-followed? state) (identical? taps taps'))
              state
              (cond-> (-> state
                          (assoc-in [:timing :tap] taps')
                          (request :align))
                (and (next (:taps taps')) (:bpm taps')) (assoc-in [:timing :bpm] (:bpm taps'))))}))

(defn- handle-transport-play
  [{:keys [state]}]
  (if (ex/estop? state)
    (notice/show-notice state notice/estop-hint :info)
    (do (ze/reset-zone-debug!)
        {:state (assoc-in state [:playback :playing?] true)})))

(defn- commit-pending-style
  [state]
  (if-let [pending (get-in state [:pattern-pads :pending])]
    (zone-patterns/commit-style state (:style pending))
    state))

(defn- handle-transport-stop
  [{:keys [state reason]}]
  {:state (-> state
              (assoc-in [:playback :playing?] false)
              (request :restart (if (and (= :blackout reason)
                                         (some? (get-in state [:recording :session]))
                                         (nil? (get-in state [:recording :session :stop])))
                                  {:keep :all}
                                  {}))
              (commit-pending-style)
              (update :projector-ui assoc :calibrating-projector-id nil :identify {}))})

(defn wrap-dark
  "handler whose :state never plays while E-STOP is on: an opener that didn't ask (timecode taking a
   show over, or one added later) leaves the transport stopped and its intent held. Else a :state that
   plays ends BLACKOUT ([:vibe-runtime :blackout?]). Innermost in the pipeline."
  [handler]
  (fn [event]
    (let [result (handler event)
          s (:state result)]
      (cond
        (not (true? (get-in s [:playback :playing?]))) result
        (ex/estop? s) (assoc-in result [:state :playback :playing?] false)
        (true? (get-in s [:vibe-runtime :blackout?])) (assoc-in result [:state :vibe-runtime :blackout?] false)
        :else result))))

(defn- handle-transport-retrigger
  [{:keys [state]}]
  {:state (-> state
              (request :restart)
              (commit-pending-style))})

(defn- follow-link-tempo [state bpm]
  (if (link/should-follow-bpm? state bpm)
    (assoc-in state [:timing :bpm] (double bpm))
    state))

(defn- with-link-settings [state link-state]
  (follow-link-tempo (assoc-in state [:backend :link] link-state) (:link-bpm link-state)))

(defn- set-link-bpm-sync [state enabled?]
  (cond-> (with-link-settings state (assoc (get-in state [:backend :link]) :sync-enabled? enabled?))
    enabled? (assoc-in [:config :midi :clock-follow?] false)))

(def ^:private clock-switches #{:clock-follow? :clock-transport? :mmc?})

(defn- follow-clock-tempo
  [state clock]
  (let [bpm (cue-timing/tempo (:bpm clock))]
    (if (and bpm (= :running (:state clock))
             (ex/following-midi-clock? state) (not (ex/link-sync-enabled? state))
             (not= bpm (get-in state [:timing :bpm])))
      (assoc-in state [:timing :bpm] bpm)
      state)))

(def ^:private command-switch
  {:start :clock-transport? :continue :clock-transport? :stop :clock-transport?
   :mmc-play :mmc? :mmc-stop :mmc? :mmc-pause :mmc?})

(defn- apply-clock-command
  [state old-clock clock]
  (let [[_ kind :as command] (:command clock)
        playing? (true? (get-in state [:playback :playing?]))]
    (if (and command
             (not= command (:command old-clock))
             (true? (get-in state [:config :midi (command-switch kind)])))
      (case kind
        (:start :continue :mmc-play) (if (or playing? (ex/estop? state))
                                       state
                                       (cond-> (:state (handle-transport-play {:state state}))
                                         (= :start kind) (request :align)))
        (:stop :mmc-stop :mmc-pause) (if playing?
                                       (:state (handle-transport-stop {:state state}))
                                       state))
      state)))

(defn- follow-midi-clock
  [state clock]
  (-> state
      (follow-clock-tempo clock)
      (apply-clock-command (get-in state [:backend :input :midi :clock]) clock)))

(defn- handle-timing-midi-mmc-device-id
  [{:keys [state value]}]
  (let [id (midi/mmc-device-id value)]
    (if (or (nil? value) (some? id))
      {:state (assoc-in state [:config :midi :mmc-device-id] id)}
      {})))

(defn- handle-timing-midi-clock-input
  [{:keys [state device]}]
  (if (status/input-choice? device)
    {:state (assoc-in state [:config :midi :clock-input] device)}
    {}))

(defn- handle-timing-midi-clock-sync
  [{:keys [state setting enabled?]}]
  (if (clock-switches setting)
    (let [on? (boolean enabled?)
          s (assoc-in state [:config :midi setting] on?)]
      {:state (if (and on? (= :clock-follow? setting))
                (-> (with-link-settings s (assoc (get-in s [:backend :link]) :sync-enabled? false))
                    (follow-clock-tempo (get-in s [:backend :input :midi :clock])))
                s)})
    {}))

(defn- handle-timing-toggle-link-sync
  [{:keys [state]}]
  {:state (set-link-bpm-sync state (not (get-in state [:backend :link :sync-enabled?])))})

(defn- handle-timing-link-bpm-changed
  [{:keys [state bpm]}]
  {:state (-> (cond-> state
                (link/bpm-changed? (get-in state [:backend :link :link-bpm]) bpm)
                (assoc-in [:backend :link :link-bpm] bpm))
              (follow-link-tempo bpm))})

(defn- handle-timing-align-to-link-beat
  [{:keys [state offset]}]
  (let [offset (cue-timing/finite offset)]
    (if (and offset (link/aligning? state))
      {:state (request state :shift {:offset offset})}
      {})))

(defn- handle-show-clock-cue-ended
  [{:keys [cell run position-ids state]}]
  (let [playback (:playback state)
        intent (get-in playback [:active-cues cell])]
    {:state (if (and (some? run)
                     (= run (:run intent))
                     (not (:chasing? intent))
                     (not (playback/chases? (shows/cue-at state cell)))
                     (= position-ids (cue-timing/position-ids playback cell)))
              (update state :playback cue-timing/deactivate-cue cell)
              state)}))

(def ^:private chase-report-keys
  [:cell :active? :document-id :source-version :expected-owner :chase-id :start])

(defn- handle-show-clock-chase
  [{:keys [cell state] :as event}]
  (if (and (some? (:document-id event)) (h/same-document? state event))
    {:show-clock/read {:chase-cell cell
                       :on-read (assoc (select-keys event chase-report-keys) :event/type :show-clock/apply-chase)}}
    {}))

(defn- owner-kind
  [owner]
  (if (vector? owner) (first owner) owner))

(defn- install-chase
  [playback cell owner k start]
  (let [playback' (assoc-in playback [:active-cues cell] {:chasing? true :timeline? true :chase-id k})]
    (if (= :chase (owner-kind owner))
      playback'
      (assoc playback'
             :active-cell cell
             :playing? (or (true? (:playing? playback))
                           (and (true? (:allowed? start))
                                (contains? start :restart)
                                (= (:restart start) (get-in playback [:requests :restart :id]))
                                (empty? (:active-cues playback))))))))

(defn- handle-show-clock-apply-chase
  [{:keys [cell active? document-id source-version expected-owner chase-id start clock state] :as event}]
  (let [intent (get-in state [:playback :active-cues cell])
        owner (playback/intent-owner intent)
        version (playback/source-version state cell)
        observed (:chase-id clock)
        stopped (get-in state [:playback :chase-stopped])
        holds? (and (some? document-id)
                    (h/same-document? state event)
                    (contains? event :source-version)
                    (= source-version version)
                    (contains? event :expected-owner)
                    (= expected-owner owner)
                    (contains? clock :chase-id))]
    (cond
      (not holds?) {}

      (true? active?)
      (if (and (some? version) (some? chase-id) (= chase-id observed) (not= chase-id (get stopped cell)))
        {:state (cond-> (update state :playback install-chase cell owner chase-id start)
                  (contains? stopped cell) (update-in [:playback :chase-stopped] dissoc cell))}
        {})

      (and (false? active?)
           (nil? observed)
           (or (= :chase (owner-kind owner))
               (and (= :run (owner-kind owner)) (some? version))))
      {:state (update state :playback cue-timing/deactivate-cue cell)}

      :else {})))

(defn- handle-show-clock-pattern-due
  [{:keys [id state]}]
  {:state (if (and (some? id) (= id (get-in state [:pattern-pads :pending :id])))
            (zone-patterns/commit-style state (get-in state [:pattern-pads :pending :style]))
            state)})

(defn- handle-show-clock-status
  [{:keys [status state]}]
  {:state (reduce-kv (fn [s k path] (assoc-in s path (get status k)))
                     (follow-midi-clock state (:midi-clock status))
                     show-time/status-paths)})

(defn- handle-show-clock-run-failed
  [{:keys [cell message]}]
  {:output/error {:key [:run cell] :message message}})

(defn- handle-timing-link-toggle
  [{:keys [state]}]
  (let [link-enabled? (get-in state [:backend :link :link-enabled?])
        link-state (get-in state [:backend :link])
        new-link-state (if link-enabled?
                         (link/disable-link! link-state)
                         (link/enable-link! link-state))]
    {:state (with-link-settings state new-link-state)}))

(defn- handle-timing-link-set-sync-enabled
  [{:keys [state fx/event]}]
  {:state (set-link-bpm-sync state event)})

(defn- handle-timing-link-set-beat-sync
  [{:keys [state fx/event]}]
  {:state (assoc-in state [:backend :link :beat-sync?] (boolean event))})

(defn- handle-timing-link-set-auto-connect
  [{:keys [state fx/event]}]
  {:state (assoc-in state [:backend :link :auto-connect?] (boolean event))})

(defn- handle-timing-link-set-latency
  [{:keys [state fx/event]}]
  {:state (assoc-in state [:backend :link :latency-ms] (int (or event 0)))})

(defn- handle-timing-link-peers-changed
  [{:keys [state peers]}]
  {:state (assoc-in state [:backend :link :link-peers] peers)})

(defn- handle-timing-carabiner-auto-connect
  [{:keys [state]}]
  (if (get-in state [:backend :link :auto-connect?])
    {:state (assoc-in state [:backend :link :connecting] :auto)
     :link/connect {}}
    {}))

(defn- handle-timing-carabiner-connect
  [{:keys [state]}]
  {:state (assoc-in state [:backend :link :connecting] :manual)
   :link/connect {}})

(defn- handle-timing-carabiner-connected
  [{:keys [state connected?]}]
  (let [asked (get-in state [:backend :link :connecting])
        state (cond-> (assoc-in state [:backend :link :connecting] nil)
                connected? (assoc-in [:backend :link :carabiner-connected?] true)
                (not connected?) (update-in [:backend :link] assoc
                                            :carabiner-connected? false :link-enabled? false
                                            :link-bpm nil :link-peers 0))]
    (if (and (not connected?) (= :manual asked))
      (notice/show-notice state "Could not connect to Carabiner" :warning)
      {:state state})))

(defn- handle-timing-set-global-trigger-mode
  [{:keys [fx/event state]}]
  (let [mode (or (:mode event) (:id event) :default)]
    (log/info "Setting global trigger mode:" {:mode mode :fx-event event})
    {:state (assoc-in state [:config :cue :trigger-mode] mode)}))

(defn handle
  "Dispatch timing and transport events to their handlers.
   
   Accepts events with :event/type in the :timing/*, :transport/*,
   :show-clock/* or :automation/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :timing/set-bpm (handle-timing-set-bpm event)
    :timing/tap-tempo (handle-timing-tap-tempo event)
    
    :transport/play (handle-transport-play event)
    :transport/stop (handle-transport-stop event)
    :transport/retrigger (handle-transport-retrigger event)
    
    :show-clock/cue-ended (handle-show-clock-cue-ended event)
    :show-clock/chase (handle-show-clock-chase event)
    :show-clock/apply-chase (handle-show-clock-apply-chase event)
    :show-clock/status (handle-show-clock-status event)

    :automation/re-enable {:state (counted-request (:state event) :re-enable (timing/current-time-ms event))}
    :show-clock/pattern-due (handle-show-clock-pattern-due event)
    :show-clock/run-failed (handle-show-clock-run-failed event)
    
    :timing/toggle-link-sync (handle-timing-toggle-link-sync event)
    :timing/link-bpm-changed (handle-timing-link-bpm-changed event)
    :timing/align-to-link-beat (handle-timing-align-to-link-beat event)
    
    :timing/link-toggle (handle-timing-link-toggle event)
    :timing/link-set-sync-enabled (handle-timing-link-set-sync-enabled event)
    :timing/link-set-beat-sync (handle-timing-link-set-beat-sync event)
    :timing/link-set-auto-connect (handle-timing-link-set-auto-connect event)
    :timing/link-set-latency (handle-timing-link-set-latency event)
    :timing/link-peers-changed (handle-timing-link-peers-changed event)
    
    :timing/carabiner-auto-connect (handle-timing-carabiner-auto-connect event)
    :timing/carabiner-connect (handle-timing-carabiner-connect event)
    :timing/carabiner-connected (handle-timing-carabiner-connected event)
    
    :timing/set-global-trigger-mode (handle-timing-set-global-trigger-mode event)
    :timing/midi-clock-sync (handle-timing-midi-clock-sync event)
    :timing/midi-mmc-device-id (handle-timing-midi-mmc-device-id event)
    :timing/midi-clock-input (handle-timing-midi-clock-input event)
    
    {}))
