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
            [laser-show.status.problems :as problems]
            [laser-show.input.link :as link]
            [laser-show.input.midi :as midi]
            [laser-show.input.midi-clock :as midi-clock]
            [laser-show.input.pointer :as pointer]
            [laser-show.input.status :as status]
            [laser-show.routing.zone-effects :as ze]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.triggers.tap-tempo :as tap]
            [laser-show.vibes.engine :as engine]
            [clojure.tools.logging :as log]))

(defn counted-request
  "state asking the show clock for kind once, with id [t n]: the event's
   time and the kind's next count, so the same state, event and time give the
   same result."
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

(defn- handle-timing-tap-pointer
  [{:keys [fx/event state] :as e}]
  (if (= :press (pointer/action event))
    (handle-timing-tap-tempo e)
    {:state state}))

(defn- handle-transport-play
  [{:keys [state]}]
  (if (ex/estop? state)
    (notice/show-notice state notice/estop-hint :info)
    (do (ze/reset-zone-debug!)
        {:state (assoc-in state [:playback :playing?] true)})))

(defn- handle-transport-stop
  [{:keys [state reason] :as event}]
  {:state (-> state
              (update :playback assoc :playing? false :stopped? true)
              (engine/stop (timing/event-time event))
              (request :restart (if (and (= :blackout reason)
                                         (some? (get-in state [:recording :session]))
                                         (nil? (get-in state [:recording :session :stop])))
                                  {:keep :all}
                                  {}))
              (update :projector-ui assoc :calibrating-projector-id nil :identify {}))})

(defn wrap-dark
  "handler whose :state never plays while E-STOP is on: an opener that didn't ask (timecode taking a
   show over, or one added later) leaves the transport stopped and its intent held. Else a :state that
   plays ends BLACKOUT ([:vibe-runtime :blackout?]) and Stop ([:playback :stopped?]). Innermost in the pipeline."
  [handler]
  (fn [event]
    (let [result (handler event)
          s (:state result)]
      (cond
        (not (true? (get-in s [:playback :playing?]))) result
        (ex/estop? s) (assoc-in result [:state :playback :playing?] false)
        :else (cond-> result
                (ex/blackout? s) (assoc-in [:state :vibe-runtime :blackout?] false)
                (true? (get-in s [:playback :stopped?])) (assoc-in [:state :playback :stopped?] false))))))

(defn- handle-transport-retrigger
  [{:keys [state]}]
  {:state (request state :restart {:new-beat? true})})

(defn- follow-link-tempo [state bpm]
  (if (link/should-follow-bpm? state bpm)
    (assoc-in state [:timing :bpm] (double bpm))
    state))

(defn- with-link-settings [state link-state]
  (follow-link-tempo (assoc-in state [:backend :link] link-state) (:link-bpm link-state)))

(defn- set-link-setting [state k v]
  (assoc-in state [:config :link k] v))

(def ^:private clock-switches #{:clock-transport? :mmc?})

(defn- follow-clock-tempo
  [state clock]
  (if-let [bpm (midi-clock/new-tempo state clock)]
    (assoc-in state [:timing :bpm] bpm)
    state))

(defn- with-tempo-source
  [state source on?]
  (let [chosen (get-in state [:config :tempo-source])
        state (cond
                on? (assoc-in state [:config :tempo-source] source)
                (= source chosen) (assoc-in state [:config :tempo-source] :manual)
                :else state)]
    (-> state
        (follow-link-tempo (get-in state [:backend :link :link-bpm]))
        (follow-clock-tempo (get-in state [:backend :input :midi :clock])))))

(def ^:private command-switch
  {:start :clock-transport? :continue :clock-transport? :stop :clock-transport?
   :mmc-play :mmc? :mmc-stop :mmc? :mmc-pause :mmc?})

(defn- keeps-beat?
  [state clock]
  (and (some? (:bpm clock)) (= :midi-clock (ex/tempo-source state))))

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
                                         (and (= :start kind) (not (keeps-beat? state clock))) (request :align)))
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
    {:state (assoc-in state [:config :midi setting] (boolean enabled?))}
    {}))

(defn- handle-timing-toggle-link-sync
  [{:keys [state]}]
  {:state (with-tempo-source state :link (not= :link (get-in state [:config :tempo-source])))})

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
                         (link/link-off link-state)
                         (link/link-on link-state))]
    {:state (with-link-settings state new-link-state)}))

(defn- handle-timing-choose-tempo-source
  [{:keys [state source fx/event]}]
  (if (#{:link :midi-clock} source)
    {:state (with-tempo-source state source (boolean event))}
    {}))

(defn- handle-timing-link-set-beat-sync
  [{:keys [state fx/event]}]
  {:state (set-link-setting state :beat-sync? (boolean event))})

(defn- handle-timing-link-set-auto-connect
  [{:keys [state fx/event]}]
  {:state (set-link-setting state :auto-connect? (boolean event))})

(defn- handle-timing-link-set-latency
  [{:keys [state fx/event]}]
  {:state (set-link-setting state :latency-ms (status/link-latency event))})

(defn- handle-timing-link-peers-changed
  [{:keys [state peers]}]
  {:state (assoc-in state [:backend :link :link-peers] peers)})

(defn- handle-timing-carabiner-auto-connect
  [{:keys [state]}]
  (if (get-in state [:config :link :auto-connect?])
    {:state (assoc-in state [:backend :link :connecting] :auto)
     :link/connect {}}
    {}))

(defn- handle-timing-carabiner-connect
  [{:keys [state]}]
  {:state (assoc-in state [:backend :link :connecting] :manual)
   :link/connect {}})

(defn- handle-timing-carabiner-connected
  [{:keys [state connected?] :as event}]
  (let [asked (get-in state [:backend :link :connecting])
        state (cond-> (assoc-in state [:backend :link :connecting] nil)
                connected? (-> (assoc-in [:backend :link :carabiner-connected?] true)
                               (h/resolve-problem [:carabiner]))
                (not connected?) (update-in [:backend :link] assoc
                                            :carabiner-connected? false :link-enabled? false
                                            :link-bpm nil :link-peers 0))]
    (if (and (not connected?) (= :manual asked))
      (h/report-problem state (problems/carabiner-failed "Could not connect to Carabiner") (timing/current-time-ms event))
      {:state state})))

(defn- handle-timing-set-global-trigger-mode
  [{:keys [fx/event state]}]
  (let [mode (or (:id event) :default)]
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
    :timing/tap-pointer (handle-timing-tap-pointer event)
    
    :transport/play (handle-transport-play event)
    :transport/stop (handle-transport-stop event)
    :transport/retrigger (handle-transport-retrigger event)
    
    :show-clock/cue-ended (handle-show-clock-cue-ended event)
    :show-clock/chase (handle-show-clock-chase event)
    :show-clock/apply-chase (handle-show-clock-apply-chase event)
    :show-clock/status (handle-show-clock-status event)

    :automation/re-enable {:state (counted-request (:state event) :re-enable (timing/current-time-ms event))}
    :show-clock/run-failed (handle-show-clock-run-failed event)
    
    :timing/toggle-link-sync (handle-timing-toggle-link-sync event)
    :timing/link-bpm-changed (handle-timing-link-bpm-changed event)
    :timing/align-to-link-beat (handle-timing-align-to-link-beat event)
    
    :timing/link-toggle (handle-timing-link-toggle event)
    :timing/choose-tempo-source (handle-timing-choose-tempo-source event)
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
