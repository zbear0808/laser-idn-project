(ns laser-show.events.helpers
  "Shared helper functions for event handlers.
   
   These utilities are used across multiple event handler modules to maintain
   consistent behavior and avoid code duplication.
   
   Note: handlers never set [:project :dirty?]. The event pipeline derives it
   (laser-show.events.handlers.history/wrap-dirty)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(defn current-time-ms
  "Get current time from event or system.
   
   Accepts an event map and returns:
   - The :time key from the event if present
   - The current system time in milliseconds otherwise"
  [event]
  (or (:time event) (System/currentTimeMillis)))

(defn finite-number?
  "Is v a number a numeric parameter can hold: not NaN or an infinity?"
  [v]
  (some? (cue-timing/finite v)))

(defn parse-number-text
  "The number typed into a numeric field as text, or nil for text that isn't
   a finite number (\"abc\", \"\", \"NaN\", \"Infinity\") or isn't text at
   all (a text field's ActionEvent: the field reads its text on the FX
   thread). Read as Double/parseDouble reads it, clamped to min and max
   (each ignored when nil), and for an :int parameter (int?) rounded to a
   whole number, a long.
   
   Example:
   (parse-number-text \"1.5\" 0.0 1.0 false)
   => 1.0"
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
  "Effects that put a notice on screen: state with text at [:ui :notice]
   (level :error, :warning or :info), and the :dispatch-later that clears it
   after notice-ms. Each notice gets its own id, so an earlier notice's timer
   never clears a later one (:ui/clear-notice clears only its id).

   Example:
   (show-notice state \"Could not open show.zip\" :error)
   => {:state (assoc-in state [:ui :notice] {:id #uuid \"…\" :text … :level :error})
       :dispatch-later {:event {:event/type :ui/clear-notice :id #uuid \"…\"} :delay-ms 6000}}"
  [state text level]
  (let [id (random-uuid)]
    {:state (assoc-in state [:ui :notice] {:id id :text text :level level})
     :dispatch-later {:event {:event/type :ui/clear-notice :id id}
                      :delay-ms notice-ms}}))

(def ^:private level-rank {:info 0 :warning 1 :error 2})

(defn merge-notice
  "effects, a handler's (with :state), with a notice of text at level added
   safely: for a middleware that adds a notice to effects it didn't write
   (plans/2026-11-25-timeline-shows/07@f4086ea1 §4.1). before is the event's own
   :state co-effect.
   - A notice the handler set in this event (its id differs from before's
     [:ui :notice :id]) is fresh: the two become one notice, the texts
     joined by a space, at the more severe level (:error > :warning >
     :info). Otherwise the new notice replaces the one on screen.
   - Either way the notice gets a new id, and :dispatch-later its clear
     timer. A fresh notice's own timer goes, and every other timer stays:
     one map when one is left, else a vector of them.
   - No other effect changes.

   Example:
   (merge-notice {:state s :dispatch-later {:event {:event/type :projectors/identify-ended} :delay-ms 3000}}
                 s \"Timecode off for 'A'\" :warning)
   => {:state (assoc-in s [:ui :notice] {:id n :text \"Timecode off for 'A'\" :level :warning})
       :dispatch-later [{:event {:event/type :projectors/identify-ended} :delay-ms 3000}
                        {:event {:event/type :ui/clear-notice :id n} :delay-ms 6000}]}"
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
  "event as plain data, to continue later (after a confirm, or the OS
   clipboard's read): without its co-effects, and without the press it came
   from (:history/gesture-id): the continuation is a discrete edit of its
   own, which neither revives nor needs that press (reactivity plan 16)."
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
   false once a New or an Open replaced it. An event without :document-id
   counts as a show's without one, so a test that builds such an event by
   hand for an app's show stamps it too."
  [state event]
  (= (:document-id event) (document-id state)))

(defn stale-paste?
  "Is event a paste back from the OS clipboard's read (:clipboard/system,
   with-clipboard) for a show that New or Open has replaced since
   (same-document?)? It does nothing at all ({}), whatever would look at it
   first: with-clipboard, and the show lock, which would otherwise refuse
   it, and say so, about a show that is gone."
  [state event]
  (and (contains? event :clipboard/system)
       (not (same-document? state event))))

(defn with-clipboard
  "The one place a paste looks at the clipboard: (f state clip), clip being
   [:ui :clipboard], f's effects, or nil when its target takes nothing from
   clip. While the slot is empty (nothing copied in this app yet), the paste
   first asks the OS clipboard: {:clipboard/read {:then event}} (parked, and
   stamped for the show open now: for-document), and the read continues
   with event and :clipboard/system, the clip it found or nil, which the
   slot takes if it is still empty (clipboard/adopt). A read that comes back
   after New or Open replaced that show does nothing at all ({}: no paste,
   no slot, no notice; stale-paste?, which the show lock checks first too).
   A paste after a read that finds nothing to paste says so: \"Nothing to
   paste here\". Without a read, a clip the target doesn't take does
   nothing."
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
  "A cell's copy: the cell at source-path as a clip of clipboard-type
   (clipboard/cell-clip, copied at now) in [:ui :clipboard], and on the OS
   clipboard (:clipboard/write). An empty cell copies nothing: the slot
   keeps what it had, so a paste never empties a cell.

   Example:
   (handle-copy-to-clipboard state [:chains :effect-chains [0 1]] :effects-cell 1763650000000)
   => {:state (assoc-in state [:ui :clipboard] clip) :clipboard/write clip}"
  [state source-path clipboard-type now]
  (if-let [clip (clipboard/cell-clip clipboard-type (get-in state source-path) now)]
    {:state (assoc-in state [:ui :clipboard] clip)
     :clipboard/write clip}
    {:state state}))

(defn prune-projector-ui
  "state with the projector UI's references to projectors and virtual
   projectors it no longer has let go of: the selected card
   ([:projector-ui :active-projector]), the selected virtual projector, the
   projector showing its test pattern, and Identify's flashes. Session UI
   state, never saved or undone: it never selects anything. state as it is
   when everything it names exists."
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
      (:chasing? intent) (cond-> (update state :playback cue-timing/deactivate-cue k)
                           (some? (:chase-id intent)) (assoc-in [:playback :chase-stopped k] (:chase-id intent)))
      (contains? (get-in state [:playback :active-cues]) k) (update state :playback cue-timing/deactivate-cue k)
      (and (contains? (get-in state [:playback :chase-stopped]) k)
           (playback/chases? (shows/cue-at state k))) (update-in state [:playback :chase-stopped] dissoc k))))
