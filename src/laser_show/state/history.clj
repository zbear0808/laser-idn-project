(ns laser-show.state.history
  "Pure state history management for undo/redo.
   
   This module handles:
   - Extracting document-only subtrees from global state
   - The document policy: which document data is undoable, which only marks
     the project unsaved, and which is live (neither)
   - Capturing immutable snapshots: the document, and beside it the
     definitions of the groups only the rig's copy defines that its
     membership lists (:rig-only-group-definitions, reactivity plan 23),
     and who owns the effect cells that are on (:effect-owners,
     vibes.refs/fx-owners, follow-up B8)
   - Pushing/popping undo and redo stacks
   - Gesture transactions (press -> continuous drag -> release): one open
     whole-document baseline at a time, owned by one press, its
     :gesture-id (reactivity plan 16)
   - Restoring snapshots while keeping live state and preferences, the rig's
     group copy with the restored membership (restore-snapshot)
   - Deriving the unsaved-changes flag by comparing against the saved document
   
   Document policy (see plans/2026-11-08-undo-history-boundary.md@779b0cf8):
   | Data                                              | Undo? | Unsaved? |
   |---------------------------------------------------|-------|----------|
   | show content (cue and effect chains, zone groups, | yes   | yes      |
   |   grid size and column targets, [:config :grid/   |       |          |
   |   :input/:vibes/:default-target])                 |       |          |
   | rig (projectors, virtual projectors, the rig,     | yes   | no: the  |
   |   [:chains :projector-effects])                   |       | rig file |
   |                                                   |       | saves it |
   | prefs ([:config <prefs-config-keys>])             | no    | yes      |
   | live: [:timing :bpm], effect cell :active?,       | no    | no       |
   |   item fields in live-item-paths                  |       |          |
   | live, own domain: [:zone-map :active] (saved by   | no    | no       |
   |   persistent-state-mapping, zones plan Z4)        |       |          |
   | live, own domain: [:pattern-pads] (not saved,     | no    | no       |
   |   zones plan Z5), and [:zone-map :cycle-paused?]  |       |          |
   Everything above is still written when the project is saved; the rig
   also has a file of its own, saved by itself (zones plan ZR, state.rig-file)."
  (:require [clojure.walk :as walk]
            [laser-show.common.util :as u]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.vibes.refs :as refs]))

(def default-max-depth
  "Default maximum number of history snapshots to retain."
  50)

(def coalesce-window-ms
  "Pushes with the same :coalesce-key within this window merge into one undo step."
  1000)

(def stale-transaction-ms
  "A gesture's deadline: an open transaction with no activity from its own
   press for this long is sealed (guards against a missed mouse-up disabling
   undo). The event pipeline arms a wake-up for it (:history/gesture-alarm),
   so it is sealed even while nothing else happens."
  60000)

(def prefs-config-keys
  "[:config k] entries that are saved and mark the project unsaved, but are not undoable."
  #{:preview :window :idn :osc :midi :cue :djlink})

(def live-item-paths
  "Paths inside any chain map with an :id that hold view/live state.
   They are neither undoable nor unsaved changes."
  [[:collapsed?] [:muted?] [:takes-shown?] [:keyframe-modulator :selected-keyframe]])

(def ^:private document-roots
  "Top-level state keys that extract-document-state reads from. [:zone-map]
   isn't one: the map in use is live (zones plan Z4 §5)."
  [:config :timing :grid :projectors :virtual-projectors :zone-groups :rig :chains :zone-maps :zones])

(defn extract-document-state
  "Extract document configuration from state.
   Only captures persistent project fields (cues, effects, projectors, zone groups, zone maps and
   zones' labels, the rig, config, bpm, grid size and column targets).
   Excludes all runtime data (playback, streaming engines, IDN discovery, transient UI, history)
   and the live zone map in use."
  [state]
  (let [{:keys [config timing grid projectors virtual-projectors zone-groups rig chains zone-maps zones]} state]
    {:config config
     :timing {:bpm (:bpm timing)}
     :grid {:size (:size grid) :column-targets (or (:column-targets grid) {})}
     :projectors (or projectors {})
     :virtual-projectors (or virtual-projectors {})
     :zone-groups (or zone-groups {})
     :rig (or rig {})
     :chains (or chains {})
     :zone-maps (or zone-maps {})
     :zones {:labels (or (:labels zones) {})}}))

(defn document-roots-identical?
  "True when no document root changed between the two states (cheap fast path)."
  [old-state new-state]
  (every? #(identical? (get old-state %) (get new-state %)) document-roots))


;; Document Policy: Comparison
;;
;; Comparisons ignore live fields without rebuilding anything: they walk both
;; values in step and stop at the first identical? pair, so an edit to one
;; item only compares the path down to that item.


(defn- differs?
  [a b]
  (and (not (identical? a b)) (not= a b)))

(defn- chain-item? [x]
  (and (map? x) (contains? x :id)))

(def ^:private live-item-keys
  "Top-level keys of live-item-paths."
  (into #{} (comp (filter #(= 1 (count %))) (map first)) live-item-paths))
(def ^:private live-keyframe-keys #{:selected-keyframe})

(declare equiv-ignoring-live?)

(defn- map-equiv?
  "Map equality ignoring the keys in ignore. Chain items also ignore their
   live fields (including :selected-keyframe inside :keyframe-modulator)."
  [a b ignore]
  (let [item? (or (chain-item? a) (chain-item? b))
        ignore (if item? (into ignore live-item-keys) ignore)
        child-equiv? (fn [k x y]
                       (if (and item? (= k :keyframe-modulator) (map? x) (map? y))
                         (or (identical? x y) (map-equiv? x y live-keyframe-keys))
                         (equiv-ignoring-live? x y)))]
    (and (every? (fn [[k v]]
                   (or (contains? ignore k)
                       (and (contains? b k) (child-equiv? k v (get b k)))))
                 a)
         (every? (fn [k] (or (contains? ignore k) (contains? a k))) (keys b)))))

(defn- equiv-ignoring-live?
  [a b]
  (cond
    (identical? a b) true
    (and (map? a) (map? b)) (map-equiv? a b #{})
    (and (sequential? a) (sequential? b)) (and (= (count a) (count b))
                                               (every? true? (map equiv-ignoring-live? a b)))
    :else (= a b)))

(defn- entry-equiv?
  "Compare one chain entry (e.g. [:chains :cue-chains [0 0]]). For effect cells
   :active? is live, and an entry holding nothing but :active? equals no entry."
  [domain a b]
  (if (= domain :effect-chains)
    (let [a (or a {}) b (or b {})]
      (or (identical? a b)
          (and (map? a) (map? b) (map-equiv? a b #{:active?}))))
    (equiv-ignoring-live? a b)))

(defn- chains-changed?
  "Did a chain domain that domain? accepts change?"
  [old-chains new-chains domain?]
  (boolean
   (and (not (identical? old-chains new-chains))
        (some (fn [domain]
                (let [o (get old-chains domain)
                      n (get new-chains domain)]
                  (and (not (identical? o n))
                       (some (fn [k]
                               (let [oe (get o k)
                                     ne (get n k)]
                                 (and (not (identical? oe ne))
                                      (not (entry-equiv? domain oe ne)))))
                             (into (set (keys o)) (keys n))))))
              (filter domain? (into (set (keys old-chains)) (keys new-chains)))))))

(defn- config-changed?
  [old-config new-config include-key?]
  (boolean
   (and (not (identical? old-config new-config))
        (some (fn [k]
                (and (include-key? k)
                     (differs? (get old-config k) (get new-config k))))
              (into (set (keys old-config)) (keys new-config))))))

(def ^:private rig-chain-domains
  "The chain domains that are the rig's: the projectors' calibration."
  #{:projector-effects})

(defn show-content-changed?
  "True when the show's undoable content differs between two documents: the
   grid, the zone group definitions, the zone maps and the zones' labels,
   config without prefs, the cue and effect chains."
  [old-doc new-doc]
  (boolean
   (or (some #(differs? (get old-doc %) (get new-doc %)) [:grid :zone-groups :zone-maps :zones])
       (config-changed? (:config old-doc) (:config new-doc) (complement prefs-config-keys))
       (chains-changed? (:chains old-doc) (:chains new-doc) (complement rig-chain-domains)))))

(defn rig-content-changed?
  "True when the rig differs between two documents: the projectors, the
   virtual projectors, [:rig] and the projectors' calibration chains. Undoable,
   but never unsaved: the rig file saves itself (zones plan ZR)."
  [old-doc new-doc]
  (boolean
   (or (some #(differs? (get old-doc %) (get new-doc %)) [:projectors :virtual-projectors :rig])
       (chains-changed? (:chains old-doc) (:chains new-doc) rig-chain-domains))))

(defn undoable-changed?
  "True when undoable content differs between two documents (from extract-document-state):
   the show's or the rig's. Ignores BPM, effect cell :active?, live item fields and config prefs."
  [old-doc new-doc]
  (or (show-content-changed? old-doc new-doc)
      (rig-content-changed? old-doc new-doc)))

(defn persisted-changed?
  "True when anything that counts as an unsaved change differs between two documents:
   the show's undoable content plus config prefs. Ignores live state, and the
   rig, which is saved in its own file."
  [old-doc new-doc]
  (boolean
   (or (show-content-changed? old-doc new-doc)
       (config-changed? (:config old-doc) (:config new-doc) prefs-config-keys))))


;; Document Policy: Restore


(defn- chain-items [entry]
  (filter chain-item? (tree-seq coll? seq entry)))

(defn- live-item-index
  "Map of item :id -> current item, for ids that occur exactly once in entry
   (duplicate ids are ambiguous, so those items keep the snapshot's values)."
  [entry]
  (let [items (chain-items entry)
        counts (frequencies (map :id items))]
    (into {} (comp (filter #(= 1 (counts (:id %)))) (map (juxt :id identity))) items)))

(defn- clamp-selected-keyframe [kf-mod]
  (let [n (count (:keyframes kf-mod))
        sel (:selected-keyframe kf-mod)]
    (if (and (integer? sel) (or (neg? sel) (>= sel n)))
      (assoc kf-mod :selected-keyframe (max 0 (dec n)))
      kf-mod)))

(defn- graft-live-item
  "Copy live fields from the current version of an item onto the restored one."
  [restored current]
  (let [item (reduce (fn [m k]
                       (if (contains? current k) (assoc m k (get current k)) (dissoc m k)))
                     restored
                     live-item-keys)
        r-kf (:keyframe-modulator item)
        c-kf (:keyframe-modulator current)]
    (if (map? r-kf)
      (assoc item :keyframe-modulator
             (clamp-selected-keyframe
              ;; The current selection only means the same keyframe if the
              ;; keyframes themselves are unchanged
              (if (and (map? c-kf)
                       (contains? c-kf :selected-keyframe)
                       (= (:keyframes c-kf) (:keyframes r-kf)))
                (assoc r-kf :selected-keyframe (:selected-keyframe c-kf))
                r-kf)))
      item)))

(defn- graft-live-entry
  "Copy live fields from the current entry onto the restored entry."
  [current-entry restored-entry]
  (if (or (nil? current-entry) (identical? current-entry restored-entry) (not (map? restored-entry)))
    restored-entry
    (let [index (live-item-index current-entry)]
      (if (seq index)
        (walk/postwalk (fn [x]
                         (if-let [current (and (chain-item? x) (get index (:id x)))]
                           (graft-live-item x current)
                           x))
                       restored-entry)
        restored-entry))))

(defn- item-id-set [entry]
  (not-empty (set (keep :id (:items entry)))))

(defn- holding
  "The current effect cell that holds exactly the items ids, or nil."
  [current-cells ids]
  (when ids
    (some (fn [[ck e]] (when (= ids (item-id-set e)) ck)) current-cells)))

(defn- taken-by-another?
  "Does the current cell at k hold another restored cell's content (its
   items), which a move put there?"
  [current-cells restored-cells k]
  (when-let [ids (item-id-set (get current-cells k))]
    (some (fn [[rk e]] (and (not= rk k) (map? e) (= ids (item-id-set e)))) restored-cells)))

(defn- effect-source
  "The current effect cell a restored one (k, restored-entry) takes its
   on/off from, the one with its content: the cell at k while it holds the
   same items; else the cell that holds them now (it was moved); else the
   cell at k, edited in place, unless what it holds is another restored
   cell's (a move put it there in place of k's own: replaced?); otherwise
   none (nil). restored-cells: every restored effect cell."
  [current-cells restored-cells k restored-entry]
  (let [ids (item-id-set restored-entry)
        here (get current-cells k)]
    (or (when (and here (= ids (item-id-set here))) k)
        (holding current-cells ids)
        (when (and here (not (taken-by-another? current-cells restored-cells k))) k))))

(defn- replaced?
  "Did a move put another restored cell's content where restored cell k's
   was, so k's own is nowhere now (effect-source has none for it, though
   the cell at k is there)?"
  [current-cells restored-cells k restored-entry]
  (and (some? (get current-cells k))
       (nil? (effect-source current-cells restored-cells k restored-entry))))

(defn- restored-effect-active
  "On/off state for a restored effect cell: its effect-source's state; for
   one a move had replaced (replaced?), its own, as the snapshot has it
   (vibes.refs/restore-fx gives it back to what owned it then, or switches
   it off when that owner is gone); off otherwise."
  [current-cells restored-cells k restored-entry]
  (if-let [source (effect-source current-cells restored-cells k restored-entry)]
    (boolean (:active? (get current-cells source)))
    (boolean (and (replaced? current-cells restored-cells k restored-entry)
                  (:active? restored-entry)))))

(defn effect-cell-sources
  "{restored cell -> cell of state} for restoring document-state into state
   (restore-document): for each restored effect cell, the current one whose
   on/off it takes (effect-source). A restored cell without one comes back
   off, or with its own on/off when a move had replaced it
   (replaced-effect-cells), and isn't a key. Live state that names effect
   cells uses it to follow them as their on/off does
   (vibes.refs/restore-fx)."
  [state document-state]
  (let [current-cells (get-in state [:chains :effect-chains])
        restored-cells (get-in document-state [:chains :effect-chains])]
    (into {}
          (keep (fn [[k entry]]
                  (when-let [source (and (map? entry) (effect-source current-cells restored-cells k entry))]
                    [k source])))
          restored-cells)))

(defn replaced-effect-cells
  "The restored effect cells of document-state a move had replaced in
   state (replaced?): the restore puts their own content back, which is
   nowhere in state, in place of another restored cell's. Each comes back
   on or off as document-state has it (restore-document); live state gives
   it back to what owned it then (vibes.refs/restore-fx, with the step's
   :effect-owners)."
  [state document-state]
  (let [current-cells (get-in state [:chains :effect-chains])
        restored-cells (get-in document-state [:chains :effect-chains])]
    (into #{}
          (keep (fn [[k entry]]
                  (when (and (map? entry) (replaced? current-cells restored-cells k entry))
                    k)))
          restored-cells)))

(defn- graft-live-chains
  [current-chains restored-chains]
  (reduce-kv
   (fn [acc domain entries]
     (let [current-cells (get current-chains domain)]
       (assoc acc domain
              (reduce-kv (fn [m k entry]
                           (let [grafted (graft-live-entry (get current-cells k) entry)]
                             (assoc m k (if (and (= domain :effect-chains) (map? grafted))
                                          (assoc grafted :active? (restored-effect-active current-cells entries k entry))
                                          grafted))))
                         entries
                         entries))))
   restored-chains
   restored-chains))

(defn restore-document
  "Restore the undoable content of a document snapshot into state.
   Keeps current live state (BPM, effect cell :active?, live item fields, the
   zone map in use) and config prefs. Runtime systems are untouched. Does not set :dirty?; that is
   derived by the event pipeline."
  [state document-state]
  (let [{:keys [config grid projectors virtual-projectors zone-groups rig chains zone-maps zones]} document-state
        current-config (:config state)
        restored-config (merge (apply dissoc config prefs-config-keys)
                               (select-keys current-config prefs-config-keys))]
    (-> state
        (assoc :config restored-config)
        (assoc-in [:grid :size] (:size grid))
        (assoc-in [:grid :column-targets] (or (:column-targets grid) {}))
        (assoc :projectors (or projectors {}))
        (assoc :virtual-projectors (or virtual-projectors {}))
        (assoc :zone-groups (or zone-groups {}))
        (assoc :zone-maps (or zone-maps {}))
        (assoc-in [:zones :labels] (or (:labels zones) {}))
        (assoc :rig (or rig {}))
        (assoc :chains (graft-live-chains (:chains state) (or chains {}))))))

(defn restore-snapshot
  "Restore snapshot into state: its document (restore-document), and the
   rig's copy of the groups its lasers are in ([:rig-file :group-copy])
   brought to the restored membership with the definitions the snapshot
   kept (:rig-only-group-definitions) as its fallback, so the last member of
   a group only the rig defines comes back with the definition. A present
   {} is all there was; a snapshot without the field falls back on the copy
   as it is. No other [:rig-file] field changes, and the copy keeps its map
   when it is equal."
  [state snapshot]
  (rig-file/with-group-copy (restore-document state (:document-state snapshot))
                            (if (contains? snapshot :rig-only-group-definitions)
                              (:rig-only-group-definitions snapshot)
                              (get-in state [:rig-file :group-copy]))))


;; Backfill
;;
;; Some events add document content that isn't a user edit (network scan
;; creating projectors, filling in timeline fields). They return a pure
;; (fn [document] document) as :history/backfill. Applying it to every stored
;; snapshot and to the saved baseline means undo/redo never remove that content
;; and it never counts as an unsaved change.


(defn- backfill-snapshot [snapshot f]
  (if snapshot (update snapshot :document-state f) snapshot))

(defn backfill-history
  "Apply f to the document of every undo/redo snapshot and the open transaction baseline."
  [history-state f]
  (cond-> history-state
    (:undo-stack history-state) (update :undo-stack #(mapv (fn [s] (backfill-snapshot s f)) %))
    (:redo-stack history-state) (update :redo-stack #(mapv (fn [s] (backfill-snapshot s f)) %))
    (get-in history-state [:transaction :baseline-snapshot])
    (update-in [:transaction :baseline-snapshot] backfill-snapshot f)))

(defn backfill-baseline
  "Apply f to the saved baseline document, if there is one."
  [state f]
  (if (get-in state [:project :saved-document])
    (update-in state [:project :saved-document] f)
    state))

;; Unsaved Changes


(defn mark-clean
  "Record the current document as the saved baseline and clear :dirty?."
  [state]
  (-> state
      (assoc-in [:project :saved-document] (extract-document-state state))
      (assoc-in [:project :dirty?] false)))

(defn derive-dirty
  "Return the :dirty? flag for new-state.
   With a saved baseline: true when the persisted document differs from it.
   Without one (bare states in tests): the flag already on new-state, or
   changed by this event."
  [old-state new-state]
  (if-let [baseline (get-in new-state [:project :saved-document])]
    (persisted-changed? baseline (extract-document-state new-state))
    (or (boolean (get-in new-state [:project :dirty?]))
        (and (not (document-roots-identical? old-state new-state))
             (persisted-changed? (extract-document-state old-state)
                                 (extract-document-state new-state))))))

(defn- rig-only-definitions
  "The definitions of the groups state's projectors and virtual projectors
   are in that its show doesn't define, as the rig's copy has them
   (rig-file/group-copy): {id definition}, {} for none."
  [state]
  (apply dissoc (rig-file/group-copy state) (keys (:zone-groups state))))

(defn make-snapshot
  "Create a HistorySnapshot map from current state: its document and, beside
   it, :rig-only-group-definitions (rig-only-definitions), what a restore of
   its membership needs (restore-snapshot), and :effect-owners
   (vibes.refs/fx-owners), who owns the effect cells that are on, which a
   restore gives a cell a move had replaced back to (replaced-effect-cells).
   Neither the document nor the saved baseline holds them."
  [{:keys [state description ui-context timestamp]}]
  (let [document-state (extract-document-state state)
        rig-only-group-definitions (rig-only-definitions state)
        effect-owners (refs/fx-owners state)
        snapshot-time (or timestamp (System/currentTimeMillis))]
    (cond-> (u/->map& document-state rig-only-group-definitions description ui-context
                      :timestamp snapshot-time)
      effect-owners (assoc :effect-owners effect-owners))))

(defn- cap-stack
  [stack max-depth]
  (let [limit (or max-depth default-max-depth)]
    (if (>= (count stack) limit)
      (subvec stack (- (count stack) (dec limit)))
      stack)))

(defn push-undo-snapshot
  "Pushes a snapshot onto the undo stack and clears the redo stack.
   Enforces max-depth limit.
   
   With opts {:coalesce-key k :now ms}: if the top undo entry has the same
   :coalesce-key, was pushed or touched less than coalesce-window-ms ago, and
   redo is empty, the push is merged into it (the top entry keeps its older
   baseline). Used for bursts like arrow-key nudges."
  ([history-state snapshot]
   (push-undo-snapshot history-state snapshot default-max-depth))
  ([history-state snapshot max-depth]
   (push-undo-snapshot history-state snapshot max-depth nil))
  ([history-state snapshot max-depth {:keys [coalesce-key now]}]
   (let [undo-stack (:undo-stack history-state [])
         top (peek undo-stack)
         now (or now (System/currentTimeMillis))]
     (if (and coalesce-key
              top
              (= coalesce-key (:coalesce-key top))
              (empty? (:redo-stack history-state))
              (< (- now (or (:last-touched top) (:timestamp top) 0)) coalesce-window-ms))
       (assoc history-state :undo-stack (conj (pop undo-stack) (assoc top :last-touched now)))
       (assoc history-state
              :undo-stack (conj (cap-stack undo-stack max-depth)
                                (cond-> snapshot
                                  coalesce-key (assoc :coalesce-key coalesce-key :last-touched now)))
              :redo-stack [])))))

(defn can-undo?
  "Returns true if an undo action is available."
  [history-state]
  (boolean (seq (:undo-stack history-state))))

(defn can-redo?
  "Returns true if a redo action is available."
  [history-state]
  (boolean (seq (:redo-stack history-state))))

(defn undo-label
  "Returns the description of the action that will be undone, or nil."
  [history-state]
  (:description (peek (:undo-stack history-state))))

(defn redo-label
  "Returns the description of the action that will be redone, or nil."
  [history-state]
  (:description (peek (:redo-stack history-state))))

(defn gesture-id
  "The id of the press whose transaction is open, or nil."
  [history-state]
  (get-in history-state [:transaction :gesture-id]))

(defn commit-transaction
  "Seal the open transaction, whichever press it is: compare the current
   undoable content with its baseline snapshot, push the baseline onto the
   undo stack if they differ, and clear the transaction. A net-zero
   gesture leaves no step and keeps redo. For an interruption (another
   undoable edit, expiry, Close, Undo); a press's own end goes through
   finish-transaction, which needs its id."
  ([history-state current-state]
   (commit-transaction history-state current-state default-max-depth))
  ([history-state current-state max-depth]
   (if-let [tx (:transaction history-state)]
     (let [baseline (:baseline-snapshot tx)
           changed? (undoable-changed? (:document-state baseline)
                                       (extract-document-state current-state))
           history-without-tx (assoc history-state :transaction nil)]
       (if changed?
         (push-undo-snapshot history-without-tx baseline max-depth)
         history-without-tx))
     history-state)))

(defn finish-transaction
  "A press's end (release, blur, disposal): its transaction sealed
   (commit-transaction) when id is the open one's; nothing for a late end
   or another press's."
  [history-state current-state id]
  (if (and (some? id) (= id (gesture-id history-state)))
    (commit-transaction history-state current-state)
    history-state))

(defn begin-transaction
  "A press's transaction, gesture-id (a fresh UUID, the press's own) its
   owner: a baseline document snapshot of the current state, taken at now.
   source-id describes the control, not the press. The same press again is
   inert; another press seals the open transaction first, even on the same
   control. Without a UUID nothing begins."
  [history-state current-state {:keys [label gesture-id source-id ui-context now]}]
  (let [open-tx (:transaction history-state)
        now (or now (System/currentTimeMillis))]
    (cond
      (not (uuid? gesture-id)) history-state
      (= gesture-id (:gesture-id open-tx)) history-state
      :else
      (let [history-state (if open-tx
                            (commit-transaction history-state current-state)
                            history-state)
            baseline (make-snapshot {:state current-state
                                     :description label
                                     :ui-context ui-context
                                     :timestamp now})]
        (assoc history-state
               :transaction (u/->map& gesture-id label source-id
                                      :baseline-snapshot baseline
                                      :start-time now))))))

(defn transaction-deadline
  "When the open transaction is due: stale-transaction-ms after its press's
   last undoable change (or its start); nil with none open."
  [history-state]
  (when-let [tx (:transaction history-state)]
    (when-let [last-active (or (:last-activity tx) (:start-time tx))]
      (+ last-active stale-transaction-ms))))

(defn stale-transaction?
  "Is the open transaction due at now (its deadline reached)?"
  [history-state now]
  (when-let [deadline (transaction-deadline history-state)]
    (>= now deadline)))

(defn touch-transaction
  "Record activity on the open transaction when id is its press's (an
   undoable change of that press's), so a long drag isn't sealed; nothing
   for another press."
  [history-state id now]
  (if (and (some? id) (= id (gesture-id history-state)))
    (assoc-in history-state [:transaction :last-activity] now)
    history-state))

(defn abort-transaction
  "Abort id's transaction without saving it to the undo stack: {:history
   (without it) :baseline (its snapshot, to restore)}; for another press,
   or none open, {:history history-state :baseline nil}."
  [history-state id]
  (let [tx (:transaction history-state)]
    (if (and tx (some? id) (= id (:gesture-id tx)))
      {:history (assoc history-state :transaction nil)
       :baseline (:baseline-snapshot tx)}
      {:history history-state
       :baseline nil})))

(defn pop-undo
  "Pop the top snapshot from the undo stack to restore it.
   Captures current document state onto the redo stack.
   Returns {:history updated-history-state :snapshot snapshot-to-restore} or nil."
  [history-state current-state current-ui-context]
  (when (can-undo? history-state)
    (let [snapshot-to-restore (peek (:undo-stack history-state))
          undo-description (or (:description snapshot-to-restore) "Action")
          redo-snapshot (make-snapshot {:state current-state
                                        :description undo-description
                                        :ui-context current-ui-context})
          new-undo (pop (:undo-stack history-state))
          new-redo (conj (or (:redo-stack history-state) []) redo-snapshot)]
      {:history (assoc history-state
                       :undo-stack new-undo
                       :redo-stack new-redo
                       :transaction nil)
       :snapshot snapshot-to-restore})))

(defn pop-redo
  "Pop the top snapshot from the redo stack to re-apply it.
   Captures current document state onto the undo stack.
   Returns {:history updated-history-state :snapshot snapshot-to-restore} or nil."
  ([history-state current-state current-ui-context]
   (pop-redo history-state current-state current-ui-context default-max-depth))
  ([history-state current-state current-ui-context max-depth]
   (when (can-redo? history-state)
     (let [snapshot-to-restore (peek (:redo-stack history-state))
           redo-description (or (:description snapshot-to-restore) "Action")
           undo-snapshot (make-snapshot {:state current-state
                                         :description redo-description
                                         :ui-context current-ui-context})
           new-undo (conj (cap-stack (:undo-stack history-state []) max-depth) undo-snapshot)
           new-redo (pop (:redo-stack history-state))]
       {:history (assoc history-state
                        :undo-stack new-undo
                        :redo-stack new-redo
                        :transaction nil)
        :snapshot snapshot-to-restore}))))

(defn clear-history
  "Clears all undo and redo history."
  [_history-state]
  {:undo-stack []
   :redo-stack []
   :transaction nil})

