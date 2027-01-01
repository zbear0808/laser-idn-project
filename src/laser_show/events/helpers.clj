(ns laser-show.events.helpers
  "Shared helper functions for event handlers.
   
   These utilities are used across multiple event handler modules to maintain
   consistent behavior and avoid code duplication.
   
   Note: handlers never set [:project :dirty?]. The event pipeline derives it
   (laser-show.events.handlers.history/wrap-dirty)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.notice :as notice]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.extractors :as ex]
            [laser-show.state.panels :as panels]
            [laser-show.status.problems :as problems]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(defn first-some
  "Return the first argument that is not nil. Unlike `or`, keeps `false`
   (e.g. an unchecked checkbox's :fx/event)."
  [& values]
  (reduce (fn [_ v] (when (some? v) (reduced v))) nil values))

(def ^:private stored-problems [:ui :problems :stored])

(defn keep-problem
  "state with a failure's row (status.problems) kept in the problems list until it is
   dismissed or put right."
  [state row now]
  (update-in state stored-problems problems/add-stored row now))

(defn resolve-problem
  "state without the kept problem of id: what failed went through."
  [state id]
  (update-in state stored-problems problems/without id))

(defn report-problem
  "A failure's effects: its row kept (keep-problem), and its text as the notice."
  [state {:keys [text level] :as row} now]
  (notice/show-notice (keep-problem state row now) text level))

(defn event-show
  "The show an event acts on: its :show-id, else the one the timeline
   editor has open."
  [{:keys [show-id state]}]
  (or show-id (get-in state [:ui :dialogs :timeline-cue-editor :show-id])))

(defn chosen-target
  "The target a Target menu's pick sets, normalized (targets/normalize-target):
   the event's :target when it has one, else its :fx/event's :id (a menu
   item's); nil for :inherit or no target."
  [{:keys [fx/event] :as e}]
  (let [t (if (contains? e :target) (:target e) (:id event))]
    (when-not (= :inherit t)
      (targets/normalize-target t))))

(defn input-request
  "[state id]: state waiting for id's answer to a new request of kind (:list,
   :connections, :server, :line) to device (:midi, :osc, :ltc) of [:backend :input]."
  [state device kind]
  (let [id (random-uuid)]
    [(assoc-in state [:backend :input device :requests kind] id) id]))

(defn latest-request?
  "Does event answer device's newest request of kind (input-request)? An older
   one's answer is out of date."
  [state device kind {:keys [request-id]}]
  (and (some? request-id)
       (= request-id (get-in state [:backend :input device :requests kind]))))

(defn answered-request
  "state no longer waiting for device's request of kind."
  [state device kind]
  (update-in state [:backend :input device :requests] dissoc kind))

(defn sync-problem-words
  "A show's sync problem (shows/sync-problem) in a few words, for a notice that
   lists several shows of library."
  [library {:keys [reason with]}]
  (case reason
    :no-track "needs a track"
    :no-bpm "needs a BPM"
    :bad-start "its timecode start can't be read"
    :empty "empty"
    :overlap (str "overlaps '" (shows/title (get library with)) "'")))

(defn with-checks
  "result (a handler's {:state …}) with an address check of each of projector-ids
   that is an IDN laser with a host and port: its [:rig-ui :reach id] :checking under
   a new :check-id, and a :projectors/check entry. batch ties Stream on's together."
  [{:keys [state] :as result} projector-ids batch]
  (let [checks (for [id projector-ids
                     :let [{:keys [host port] :as p} (get-in state [:projectors id])]
                     :when (and p (rig/idn? p) (rig/idn-host? host) (int? port))]
                 {:projector-id id :check-id (random-uuid) :host host :port port})]
    (if (empty? checks)
      result
      (-> result
          (update :state #(reduce (fn [s {:keys [projector-id check-id host port]}]
                                    (assoc-in s [:rig-ui :reach projector-id]
                                              {:state :checking :check-id check-id :batch batch :host host :port port}))
                                  % checks))
          (assoc :projectors/check (vec checks))))))

(defn parked
  "event as plain data to continue later (after a confirm or a clipboard
   read): no co-effects, no :fx/event and no :history/gesture-id, so it is a
   discrete edit of its own."
  [event]
  (dissoc event :state :time :fx/event :history/gesture-id))

(defn document-id
  "The identity of the show open in state, [:project :document-id] (see
   state.domains): new at start and with each File > New and Open; nil in a
   bare state."
  [state]
  (get-in state [:project :document-id]))

(defn for-document
  "event, to come back later, stamped for the show open in state: with its
   document-id as :document-id (none in a bare state). When it is back,
   same-document? says whether that show is still the one open."
  [event state]
  (if-let [id (document-id state)]
    (assoc event :document-id id)
    event))

(defn same-document?
  "Is the show open in state the one event was stamped for (for-document)?
   false once New or Open replaced it; no :document-id counts as one without."
  [state event]
  (= (:document-id event) (document-id state)))

(defn with-clipboard
  "A paste's one look at the clipboard: (f state clip), nil when the target takes nothing. An empty slot asks
   the OS clipboard first ({:clipboard/read {:then event}}); a read finding nothing says \"Nothing to paste
   here\", and one back after New or Open replaced its show does nothing ({})."
  [{:keys [state] :as event} f]
  (let [read? (contains? event :clipboard/system)]
    (cond
      (and (nil? (get-in state [:ui :clipboard])) (not read?))
      {:clipboard/read {:then (for-document (parked event) state)}}

      (and read? (not (same-document? state event)))
      {}

      :else
      (let [state' (clipboard/adopt state (:clipboard/system event))]
        (or (f state' (get-in state' [:ui :clipboard]))
            (if read?
              (notice/show-notice state' "Nothing to paste here" :info)
              {:state state'}))))))

(defn handle-copy-to-clipboard
  "A cell's copy: the cell at source-path as a clip of clipboard-type in
   [:ui :clipboard] and on the OS clipboard (:clipboard/write); an empty cell
   copies nothing."
  [state source-path clipboard-type now]
  (if-let [clip (clipboard/cell-clip clipboard-type (get-in state source-path) now)]
    {:state (assoc-in state [:ui :clipboard] clip)
     :clipboard/write clip}
    {:state state}))

(defn prune-projector-ui
  "state with the projector UI's references to lasers it no longer has let
   go of (the selected card and virtual projector, the test pattern's laser,
   Identify's flashes, warp-grid test pattern links); as it is when all exist."
  [state]
  (let [{:keys [active-projector active-virtual-projector calibrating-projector-id identify calibration-warp-grid]} (:projector-ui state)
        projectors (:projectors state)
        gone? (fn [m id] (and (some? id) (not (contains? m id))))
        kept (u/filter-keys identify #(contains? projectors %))
        kept-warp (u/filter-keys calibration-warp-grid #(contains? projectors %))]
    (cond-> state
      (gone? projectors active-projector) (assoc-in [:projector-ui :active-projector] nil)
      (gone? (:virtual-projectors state) active-virtual-projector) (assoc-in [:projector-ui :active-virtual-projector] nil)
      (gone? projectors calibrating-projector-id) (assoc-in [:projector-ui :calibrating-projector-id] nil)
      (< (count kept) (count identify)) (assoc-in [:projector-ui :identify] kept)
      (< (count kept-warp) (count calibration-warp-grid)) (assoc-in [:projector-ui :calibration-warp-grid] kept-warp))))

(defn remember-recent
  "effects with :recent/remember for file-path, a show just opened or saved,
   when state has a recent.edn ([:recent :path], app/start! sets it); else
   effects as they are (start-test!, unit tests)."
  [effects state file-path]
  (if-let [path (get-in state [:recent :path])]
    (assoc effects :recent/remember {:path path :file-path file-path})
    effects))

(defn toggle-chase
  "A toggle press on play key k: a chasing cue stops and stays stopped (its
   :chase-id under [:playback :chase-stopped]), a playing one stops, a
   stopped chase whose cue still chases follows again; nil for none of these."
  [state k]
  (let [intent (get-in state [:playback :active-cues k])]
    (cond
      (contains? (get-in state [:playback :active-cues]) k)
      (cond-> (update state :playback cue-timing/deactivate-cue k)
        (and (:chasing? intent) (some? (:chase-id intent))) (assoc-in [:playback :chase-stopped k] (:chase-id intent)))
      (and (contains? (get-in state [:playback :chase-stopped]) k)
           (playback/chases? (shows/cue-at state k))) (update-in state [:playback :chase-stopped] dissoc k))))

(defn refuse-by-hand
  "A notice of why show, which follows timecode or the CDJs, can't be played by hand."
  [state show]
  (notice/show-notice state
                      (if (playback/chases-djlink? show)
                        "Follows the CDJs. Set Sync to Off to play it by hand."
                        "Follows timecode. Set Sync to Off to play it by hand.")
                      :info))

(defn play-following
  "Play on show, which follows timecode or the CDJs: after BLACKOUT the main Play, which brings it back with
   what else was held; else refuse-by-hand."
  [state show]
  (if (ex/blackout? state)
    {:dispatch {:event/type :transport/play}}
    (refuse-by-hand state show)))

(defn stop-browser-live
  "state with the browser item playing on the lasers stopped, or no longer being read."
  [state]
  (-> state
      (assoc-in [:ui :browser :live] nil)
      (update :playback cue-timing/deactivate-cue shows/browser-key)))

(defn update-panels
  "state with its side panels (state.panels) as (f panels & args) gives them; the same
   state when that changes nothing."
  [state f & args]
  (let [before (get-in state [:config :window :panels])
        after (apply f before args)]
    (if (= before after) state (assoc-in state [:config :window :panels] after))))

(defn show-panel
  "state with side panel id shown, and the panel it is in."
  [state id]
  (update-panels state panels/with-shown id true))

(defn stop-browser-items
  "state with no browser item playing, on screen or on the lasers: Stop, or its browser going."
  [state]
  (assoc-in (stop-browser-live state) [:ui :browser :playing] nil))
