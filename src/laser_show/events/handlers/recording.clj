(ns laser-show.events.handlers.recording
  "Recording the vibe pads into a show (performance recording PR-R,
   plans/2026-12-02-performance-recording/02-record.md §6): the
   :recording/* events and wrap-capture, the pipeline wrapper that logs
   what each event did while a session records (02a §2). The pure work is
   laser-show.timeline.recording's.

   Record (:recording/toggle: the editor's button, F9, a learned control)
   reads the show clock (:show-clock/read) and goes on as :recording/start
   with no session, or :recording/stop with one. The show clock reports
   each pass as :recording/pass-ended, which writes its takes in one
   document change, labelled \"Record Take n\" by its effects, and a session
   that ended with no pass open as :recording/session-ended. Arm, a track's
   input and the options are session state or one undo step each; Clear
   Record Control is one undo step the show lock refuses."
  (:require [laser-show.common.util :as u]
            [laser-show.events.helpers :as h]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]))

(defn wrap-capture
  "Middleware, between wrap-normalize-timelines and wrap-history (02a §2):
   what the event did (its state before and after, normalized: normalizing
   can drop a chase marker the session's end must see) is logged
   (recording/capture), timed by the input, else the event: while a
   session records, into its log; with none, into Capture's always-on log
   (R2). With a route that takes fader 1, the Master's cell is found again
   when the effects grid changed. An event that changed neither the
   playback nor the vibe engine, with no session, costs two identical?
   checks."
  [handler]
  (fn [event]
    (let [effects (handler event)
          before (:state event)]
      (if-let [after (:state effects)]
        (let [captured (recording/capture before after event (or (:input-time event) (h/current-time-ms event)))
              captured (if (and (contains? (get-in captured [:recording :session :routes]) :fader-1)
                                (not (identical? (get-in before [:chains :effect-chains]) (get-in captured [:chains :effect-chains]))))
                         (assoc-in captured [:recording :session :master-cell] (faders/master-at captured))
                         captured)]
          (if (identical? captured after) effects (assoc effects :state captured)))
        effects))))

(defn- event-show
  "The show of the event, or of the open timeline editor (as the editor's
   events find theirs)."
  [{:keys [show-id state]}]
  (or show-id (get-in state [:ui :dialogs :timeline-cue-editor :show-id])))

(defn- handle-toggle
  "Record: with no session, start one for the event's show; with one,
   stop it, whichever show the editor shows; while one is being written,
   the notice. Through :show-clock/read, for the global beats, or for the
   runs (:capture?) when Punch needs to know where a playing show is
   (recording/record-reads-position?)."
  [{:keys [state input-time] :as event}]
  (let [sess (recording/session state)
        t (or input-time (h/current-time-ms event))
        show-id (event-show event)]
    (cond
      (and sess (:stop sess)) (h/show-notice state "Finishing the last take." :info)
      sess {:show-clock/read {:on-read {:event/type :recording/stop :input-time t}}}
      (nil? show-id) (h/show-notice state "Open a show in the timeline editor to record." :warning)
      :else {:show-clock/read (cond-> {:on-read (cond-> {:event/type :recording/start :show-id show-id :t t}
                                                  input-time (assoc :input-time input-time))}
                                (recording/record-reads-position? state show-id) (assoc :capture? true))})))

(defn- handle-start
  "Record starts (02 §7.1, recording/start-plan) at the clock's beats, or
   the refusal's notice and nothing else. Record Quantization is read once,
   now ([:ui :timeline-prefs :quantize :record])."
  [{:keys [state show-id clock input-time t]}]
  (let [{:keys [refusal] :as plan} (recording/start-plan state show-id clock
                                                         {:input-time input-time :t t
                                                          :quantize (get-in state [:ui :timeline-prefs :quantize :record])
                                                          :master-cell (faders/master-at state)})]
    (if refusal
      (h/show-notice state refusal :warning)
      {:state (:state plan)})))

(defn- handle-stop
  "Record again: the session stops at the event's time (the show plays
   on); in the count-in, the show's intent goes, so nothing starts at G."
  [{:keys [state clock input-time] :as event}]
  {:state (recording/stop-session state clock (or input-time (h/current-time-ms event)))})

(defn- recording-show? [state show-id]
  (= show-id (:show-id (recording/session state))))

(defn- handle-arm
  "Arm or disarm a track (session state: no undo step, never unsaved).
   The routes are fixed when Record starts, so while a session records
   this show its arm stays as it is."
  [{:keys [state show-id track-id armed?]}]
  (if (or (nil? show-id) (nil? track-id) (recording-show? state show-id))
    {:state state}
    {:state (update-in state [:recording :armed show-id] (fnil (if armed? conj disj) #{}) track-id)}))

(defn- apply-op [state show-id op]
  (if-let [cue (shows/show-at state show-id)]
    (let [cue' (model/apply-op cue op)]
      (if (identical? cue cue')
        state
        (assoc-in state (shows/show-path show-id) cue')))
    state))

(defn- handle-set-input
  "Records ▸ a role on or off for a leaf track: the :set-track-input op,
   one undo step."
  [{:keys [state show-id track-id role on?]}]
  (let [track (model/find-track (get-in state (conj (shows/show-path show-id) :tracks)) track-id)
        roles ((if on? conj disj) (set (get-in track [:record :input])) role)
        state' (apply-op state show-id {:op :set-track-input :track-id track-id :roles roles})]
    (cond-> {:state state'}
      (not (identical? state state')) (assoc :history/description "Set Track Input"))))

(def ^:private performance-tracks
  "Add performance tracks' five: each role's name and its own palette
   colour (02 §0's HIT orange, §7.2's VIBE green), whatever tracks the show
   holds already."
  [[:hit "HIT" 1] [:accent "ACCENT" 2] [:flash "FLASH" 4] [:vibe "VIBE" 3] [:blackout "BLACKOUT" 5]])

(defn- handle-add-performance-tracks
  "Record ▸ Add performance tracks: a folder \"Performance\" holding a
   track for each role, its input that role, in the role's colour, all
   armed. One undo step."
  [{:keys [state show-id]}]
  (if (or (nil? (shows/show-at state show-id)) (recording-show? state show-id))
    {:state state}
    (let [folder (random-uuid)
          ids (mapv (fn [_] (random-uuid)) performance-tracks)
          ops (into [{:op :add-folder :track-id folder :name "Performance"}]
                    (mapcat (fn [id [role label palette-index]]
                              [{:op :add-track :track-id id :parent-id folder :name label}
                               {:op :set-track-color :track-id id :color (model/palette-color palette-index)}
                               {:op :set-track-input :track-id id :roles #{role}}])
                            ids performance-tracks))
          state' (reduce #(apply-op %1 show-id %2) state ops)]
      {:state (update-in state' [:recording :armed show-id] (fnil into #{}) ids)
       :history/description "Add Performance Tracks"})))

(defn- handle-set-option
  "Record ▸'s count-in (0, 1, 2 or 4 bars), Overdub and Punch, for the
   session."
  [{:keys [state key value]}]
  (let [v (case key
            :count-in (when (some #{value} recording/count-in-choices) value)
            (:overdub? :punch?) (boolean value)
            nil)]
    {:state (if (some? v) (assoc-in state [:recording :settings key] v) state)}))

(defn- handle-clear-control
  "Unbind Record's learned controls ({:type :record} bindings), or with
   :action :capture Capture's: one undo step; nothing bound changes
   nothing."
  [{:keys [state action]}]
  (let [type (if (= :capture action) :capture :record)
        m (get-in state [:config :input :trigger-map])
        kept (u/remove-vals m #(= type (:type %)))]
    (if (= (count m) (count kept))
      {:state state}
      {:state (assoc-in state [:config :input :trigger-map] kept)
       :history/description (if (= :capture type) "Clear Capture Control" "Clear Record Control")})))

(defn- handle-capture
  "Capture (R2): reads the show clock (:show-clock/read with :capture?, so
   its :clock holds the log's global stamps), then writes what was played
   since the last two bars without a press as one take on the armed tracks
   of the event's show (recording/capture-plan), take and undo step both
   named \"Capture\", and Record Quantization as its own step when it is on. The
   continuation is a new event, so a Capture from a learned control still
   gets its undo step. Refusals are notices and change nothing; it never
   changes the transport, the vibe engine or the BPM."
  [{:keys [state clock input-time] :as event}]
  (let [show-id (event-show event)
        t (or input-time (h/current-time-ms event))]
    (cond
      (nil? clock)
      (if (nil? show-id)
        (h/show-notice state "Open a show in the timeline editor to capture." :warning)
        {:show-clock/read {:capture? true
                           :on-read {:event/type :recording/capture :show-id show-id :input-time t}}})

      :else
      (let [{:keys [refusal label quantize notice] written :state} (recording/capture-plan state show-id clock {:t t})]
        (if refusal
          (h/show-notice state refusal :info)
          (cond-> {:state written :history/description label}
            quantize (assoc :dispatch {:event/type :timeline/apply-op :show-id show-id :op quantize})
            notice (h/merge-notice state notice :info)))))))

(defn- handle-pass-ended
  "The show clock's report of a closed pass (02 §7.2): its takes, written
   in one document change labelled \"Record Take n\" (its effects' label
   wins, and it carries no :source-trigger, so a pass recorded from a
   learned control gets its undo step), then Record Quantization as its own
   step when the session has it (Q-R5). A report of another session, one
   written already or one ahead of the pass the session waits for changes
   nothing."
  [{:keys [state] :as report}]
  (if-let [{:keys [label quantize notice] written :state} (recording/write-pass state report)]
    (let [effects (cond-> {:state written}
                    label (assoc :history/description label)
                    quantize (assoc :dispatch {:event/type :timeline/apply-op :show-id (:show-id report) :op quantize}))]
      (if notice
        (h/merge-notice effects state notice :info)
        effects))
    {}))

(defn- handle-session-ended
  "A session that ended with no pass open (a Stop in the count-in, a
   punch-out's or a deck's wait): it goes, and its log, and a count-in's
   intent while it still names the session's run."
  [{:keys [state] :as event}]
  (let [state' (recording/end-session state event)]
    (if (identical? state state') {} {:state state'})))

(defn handle
  "The :recording/* events."
  [{:keys [event/type] :as event}]
  (case type
    :recording/toggle (handle-toggle event)
    :recording/start (handle-start event)
    :recording/stop (handle-stop event)
    :recording/arm (handle-arm event)
    :recording/set-input (handle-set-input event)
    :recording/add-performance-tracks (handle-add-performance-tracks event)
    :recording/set-option (handle-set-option event)
    :recording/clear-control (handle-clear-control event)
    :recording/capture (handle-capture event)
    :recording/pass-ended (handle-pass-ended event)
    :recording/session-ended (handle-session-ended event)
    {}))
