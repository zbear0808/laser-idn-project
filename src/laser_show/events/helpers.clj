(ns laser-show.events.helpers
  "Shared helper functions for event handlers.
   
   These utilities are used across multiple event handler modules to maintain
   consistent behavior and avoid code duplication.
   
   Note: handlers never set [:project :dirty?]. The event pipeline derives it
   (laser-show.events.handlers.history/wrap-dirty)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(defn current-time-ms
  "The event's :time, else the system time in ms."
  [event]
  (or (:time event) (System/currentTimeMillis)))

(defn finite-number?
  "Is v a number a numeric parameter can hold: not NaN or an infinity?"
  [v]
  (some? (cue-timing/finite v)))

(defn parse-number-text
  "The number in a numeric field's text, clamped to min and max (each
   ignored when nil) and rounded to a long when int?; nil for text that isn't a
   finite number, or no text (a field's ActionEvent)."
  [text min max int?]
  (let [parsed (when (string? text) (parse-double text))
        clamped (when (finite-number? parsed)
                  (cond-> (double parsed)
                    (number? min) (clojure.core/max (double min))
                    (number? max) (clojure.core/min (double max))))]
    (when (finite-number? clamped)
      (if int? (Math/round (double clamped)) clamped))))

(defn first-some
  "Return the first argument that is not nil. Unlike `or`, keeps `false`
   (e.g. an unchecked checkbox's :fx/event)."
  [& values]
  (reduce (fn [_ v] (when (some? v) (reduced v))) nil values))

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

(def notice-ms
  "How long a notice stays at the left of the status bar, unless clicked away."
  6000)

(defn show-notice
  "{:state :dispatch-later}: text at [:ui :notice] at level (:error
   :warning :info) with its own id, and the timer that clears that id after
   notice-ms."
  [state text level]
  (let [id (random-uuid)]
    {:state (assoc-in state [:ui :notice] {:id id :text text :level level})
     :dispatch-later {:event {:event/type :ui/clear-notice :id id}
                      :delay-ms notice-ms}}))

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

(def blackout-hint
  "The one sentence that says how the light comes back while BLACKOUT is on:
   the notice of a refused Play or a tap on BLACKOUT."
  "BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back.")

(def ^:private level-rank {:info 0 :warning 1 :error 2})

(defn merge-notice
  "effects with a notice added by a middleware: a notice the handler set in
   this event (id differs from before's) joins it, at the more severe level;
   else it replaces the one on screen. A fresh id and clear timer either way."
  [effects before text level]
  (let [state (:state effects)
        prior (get-in state [:ui :notice])
        fresh? (and (some? (:id prior)) (not= (:id prior) (get-in before [:ui :notice :id])))
        id (random-uuid)
        notice (if fresh?
                 {:id id
                  :text (str (:text prior) " " text)
                  :level (if (> (level-rank level 0) (level-rank (:level prior) 0)) level (:level prior))}
                 {:id id :text text :level level})
        later (let [v (:dispatch-later effects)] (cond (nil? v) [] (map? v) [v] :else (vec v)))
        prior-clear {:event/type :ui/clear-notice :id (:id prior)}
        later (conj (if fresh? (filterv #(not= prior-clear (:event %)) later) later)
                    {:event {:event/type :ui/clear-notice :id id} :delay-ms notice-ms})]
    (assoc effects
           :state (assoc-in state [:ui :notice] notice)
           :dispatch-later (if (= 1 (count later)) (first later) later))))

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

(defn stale-paste?
  "Is event a clipboard read's paste back (:clipboard/system) for a show
   New or Open has replaced since? It then does nothing ({}), before the show
   lock or with-clipboard look at it."
  [state event]
  (and (contains? event :clipboard/system)
       (not (same-document? state event))))

(defn with-clipboard
  "A paste's one look at the clipboard: (f state clip), nil when the target
   takes nothing. An empty slot asks the OS clipboard first ({:clipboard/read
   {:then event}}); a read finding nothing says \"Nothing to paste here\"."
  [{:keys [state] :as event} f]
  (let [read? (contains? event :clipboard/system)]
    (cond
      (and (nil? (get-in state [:ui :clipboard])) (not read?))
      {:clipboard/read {:then (for-document (parked event) state)}}

      (stale-paste? state event)
      {}

      :else
      (let [state' (clipboard/adopt state (:clipboard/system event))]
        (or (f state' (get-in state' [:ui :clipboard]))
            (if read?
              (show-notice state' "Nothing to paste here" :info)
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
   Identify's flashes); as it is when all exist."
  [state]
  (let [{:keys [active-projector active-virtual-projector calibrating-projector-id identify]} (:projector-ui state)
        projectors (:projectors state)
        gone? (fn [m id] (and (some? id) (not (contains? m id))))
        kept (u/filter-keys identify #(contains? projectors %))]
    (cond-> state
      (gone? projectors active-projector) (assoc-in [:projector-ui :active-projector] nil)
      (gone? (:virtual-projectors state) active-virtual-projector) (assoc-in [:projector-ui :active-virtual-projector] nil)
      (gone? projectors calibrating-projector-id) (assoc-in [:projector-ui :calibrating-projector-id] nil)
      (< (count kept) (count identify)) (assoc-in [:projector-ui :identify] kept))))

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
