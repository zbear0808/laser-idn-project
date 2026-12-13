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
   state.domains/document-paths says, path by path, what the document holds,
   what is undoable and what is unsaved. Kept here as code: config's
   prefs-config-keys (saved and unsaved, not undoable), and what is live
   (neither): an effect cell's :active? and the item fields in
   live-item-paths. A domain document-paths doesn't name, such as
   [:pattern-pads], is not in the document."
  (:require [clojure.walk :as cwalk]
            [laser-show.common.util :as u]
            [laser-show.state.domains :as domains]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.vibes.refs :as refs]))

(def default-max-depth
  "Default maximum number of history snapshots to retain."
  50)

(def default-description
  "An undo step's description when its edit gave none."
  "Action")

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
  #{:preview :window :idn :osc :midi :cue :djlink :timecode})

(def live-item-paths
  "Paths inside any chain map with an :id that hold view/live state.
   They are neither undoable nor unsaved changes."
  [[:collapsed?] [:muted?] [:takes-shown?] [:keyframe-modulator :selected-keyframe]])

(def ^:private document-roots
  (into [] (comp (filter :document) (map (comp first :path)) (distinct)) domains/document-paths))

(def ^:private document-keys
  (into {}
        (keep (fn [{:keys [path document]}]
                (when (and (= 1 (count path)) (vector? document))
                  [(first path) document])))
        domains/document-paths))

(defn extract-document-state
  "The document of state: each root domains/document-paths gives a
   :document, whole or the keys it lists (a key or a root that isn't there
   is nil). Excludes all runtime data (playback, streaming engines, IDN
   discovery, transient UI, history)."
  [state]
  (into {}
        (map (fn [root]
               (let [v (get state root)]
                 [root (if-let [ks (document-keys root)]
                         (into {} (map (fn [k] [k (get v k)])) ks)
                         v)])))
        document-roots))

(defn document-roots-identical?
  "True when no document root changed between the two states (cheap fast path)."
  [old-state new-state]
  (every? #(identical? (get old-state %) (get new-state %)) document-roots))

(defn- chain-item? [x]
  (and (map? x) (contains? x :id)))

(def ^:private live-item-keys
  (into #{} (comp (filter #(= 1 (count %))) (map first)) live-item-paths))
(def ^:private live-keyframe-keys #{:selected-keyframe})

(declare equiv-ignoring-live?)

(defn- map-equiv?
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
  [domain a b]
  (if (= domain :effect-chains)
    (let [a (or a {}) b (or b {})]
      (or (identical? a b)
          (and (map? a) (map? b) (map-equiv? a b #{:active?}))))
    (equiv-ignoring-live? a b)))

(defn- chains-changed?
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
                     (domains/differs? (get old-config k) (get new-config k))))
              (into (set (keys old-config)) (keys new-config))))))

(defn- undoable-roots
  [owner]
  (into []
        (comp (filter #(and (:undo? %) (= owner (:owner %)) (= 1 (count (:path %)))
                            (not= [:config] (:path %))))
              (map (comp first :path)))
        domains/document-paths))

(def ^:private show-roots (undoable-roots :show))

(def ^:private rig-roots (undoable-roots :rig))

(def ^:private rig-chain-domains
  (into #{}
        (comp (filter #(and (= :rig (:owner %)) (= :chains (first (:path %)))))
              (map (comp second :path)))
        domains/document-paths))

(defn show-content-changed?
  "True when the show's undoable content differs between two documents: the
   grid, the zone group definitions, config without prefs, the cue and
   effect chains."
  [old-doc new-doc]
  (boolean
   (or (some #(domains/differs? (get old-doc %) (get new-doc %)) show-roots)
       (config-changed? (:config old-doc) (:config new-doc) (complement prefs-config-keys))
       (chains-changed? (:chains old-doc) (:chains new-doc) (complement rig-chain-domains)))))

(defn rig-content-changed?
  "True when the rig differs between two documents: the projectors, the
   virtual projectors, [:rig] and the projectors' calibration chains. Undoable,
   but never unsaved: the rig file saves itself (zones plan ZR)."
  [old-doc new-doc]
  (boolean
   (or (some #(domains/differs? (get old-doc %) (get new-doc %)) rig-roots)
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

(defn- chain-items [entry]
  (filter chain-item? (tree-seq coll? seq entry)))

(defn- live-item-index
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
              (if (and (map? c-kf)
                       (contains? c-kf :selected-keyframe)
                       (= (:keyframes c-kf) (:keyframes r-kf)))
                (assoc r-kf :selected-keyframe (:selected-keyframe c-kf))
                r-kf)))
      item)))

(defn- graft-live-entry
  [current-entry restored-entry]
  (if (or (nil? current-entry) (identical? current-entry restored-entry) (not (map? restored-entry)))
    restored-entry
    (let [index (live-item-index current-entry)]
      (if (seq index)
        (cwalk/postwalk (fn [x]
                          (if-let [current (and (chain-item? x) (get index (:id x)))]
                            (graft-live-item x current)
                            x))
                        restored-entry)
        restored-entry))))

(defn- item-id-set [entry]
  (not-empty (set (keep :id (:items entry)))))

(defn- holding
  [current-cells ids]
  (when ids
    (some (fn [[ck e]] (when (= ids (item-id-set e)) ck)) current-cells)))

(defn- taken-by-another?
  [current-cells restored-cells k]
  (when-let [ids (item-id-set (get current-cells k))]
    (some (fn [[rk e]] (and (not= rk k) (map? e) (= ids (item-id-set e)))) restored-cells)))

(defn- effect-source
  [current-cells restored-cells k restored-entry]
  (let [ids (item-id-set restored-entry)
        here (get current-cells k)]
    (or (when (and here (= ids (item-id-set here))) k)
        (holding current-cells ids)
        (when (and here (not (taken-by-another? current-cells restored-cells k))) k))))

(defn- replaced?
  [current-cells restored-cells k restored-entry]
  (and (some? (get current-cells k))
       (nil? (effect-source current-cells restored-cells k restored-entry))))

(defn- restored-effect-active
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
   Keeps current live state (BPM, effect cell :active?, live item fields)
   and config prefs. Runtime systems are untouched. Does not set :dirty?; that is
   derived by the event pipeline."
  [state document-state]
  (let [{:keys [config grid projectors virtual-projectors zone-groups rig chains]} document-state
        current-config (:config state)
        restored-config (merge (apply dissoc config prefs-config-keys)
                               (select-keys current-config prefs-config-keys))]
    (-> state
        (assoc :config restored-config)
        (assoc-in [:grid :size] (:size grid))
        (assoc-in [:grid :column-targets] (:column-targets grid))
        (assoc :projectors projectors)
        (assoc :virtual-projectors virtual-projectors)
        (assoc :zone-groups zone-groups)
        (assoc :rig rig)
        (assoc :chains (graft-live-chains (:chains state) chains)))))

(defn restore-snapshot
  "Restore snapshot into state: its document (restore-document), and the
   rig's copy of the groups its lasers are in ([:rig-file :group-copy])
   brought to the restored membership with the definitions the snapshot
   kept (:rig-only-group-definitions) as its fallback, so the last member of
   a group only the rig defines comes back with the definition. No other
   [:rig-file] field changes, and the copy keeps its map when it is equal."
  [state snapshot]
  (rig-file/with-group-copy (restore-document state (:document-state snapshot))
                            (:rig-only-group-definitions snapshot)))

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
  [state]
  (apply dissoc (rig-file/group-copy state) (keys (:zone-groups state))))

(defn make-snapshot
  "Create a HistorySnapshot map from current state: its document and, beside
   it, :rig-only-group-definitions (rig-only-definitions), what a restore of
   its membership needs (restore-snapshot), and :effect-owners
   (vibes.refs/fx-owners), who owns the effect cells that are on, which a
   restore gives a cell a move had replaced back to (replaced-effect-cells).
   Neither the document nor the saved baseline holds them. A step given no
   description is default-description's."
  [{:keys [state description ui-context timestamp]}]
  (let [document-state (extract-document-state state)
        rig-only-group-definitions (rig-only-definitions state)
        effect-owners (refs/fx-owners state)
        description (or description default-description)
        snapshot-time (or timestamp (System/currentTimeMillis))]
    (cond-> (u/->map& document-state rig-only-group-definitions description ui-context
                      :timestamp snapshot-time)
      effect-owners (assoc :effect-owners effect-owners))))

(defn- cap-stack
  [stack max-depth]
  (if (>= (count stack) max-depth)
    (subvec stack (- (count stack) (dec max-depth)))
    stack))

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
  [history-state]
  (boolean (seq (:undo-stack history-state))))

(defn can-redo?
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
         (push-undo-snapshot history-without-tx
                             (cond-> baseline (:recording tx) (assoc :recording (:recording tx)))
                             max-depth)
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
        (-> history-state
            (dissoc :aborted-gesture)
            (assoc :transaction (u/->map& gesture-id label source-id
                                          :baseline-snapshot baseline
                                          :start-time now)))))))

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
   or none open, {:history history-state :baseline nil}. :aborted-gesture
   keeps id, so a recording drops what the press played (C-4.6)."
  [history-state id]
  (let [tx (:transaction history-state)]
    (if (and tx (some? id) (= id (:gesture-id tx)))
      {:history (assoc history-state :transaction nil :aborted-gesture id)
       :baseline (:baseline-snapshot tx)}
      {:history history-state
       :baseline nil})))

(defn- sessions?
  [sid tagged]
  (= sid (get-in tagged [:recording :session])))

(defn recording-step
  "history-state after a recording pass's write for session sid, one undo
   step labelled description, as Live makes one recording one step (C-4.6),
   at now. The session's hand moves, the steps tagged {:recording
   {:session sid}} on top of the undo stack, come off it, and the step is
   pushed from the oldest of their snapshots, else from the session's open
   press's baseline (a recorded parameter's press), else from
   before-snapshot, the document before the write (before-state). Any
   other open press (a clip's drag, a grid slider) is sealed as its own
   step first and nothing under it is folded. An open press stays open,
   its baseline the document after the write (after-state), so its later
   moves still go through, and Escape returns to just after the write."
  [history-state before-snapshot before-state after-state description sid now]
  (let [tx (:transaction history-state)
        own? (and tx (sessions? sid tx))
        h (if (and tx (not own?)) (commit-transaction history-state before-state) history-state)
        stack (vec (:undo-stack h []))
        tagged (if (and tx (not own?)) [] (reverse (take-while #(sessions? sid %) (rseq stack))))
        base (or (first tagged) (when own? (:baseline-snapshot tx)) before-snapshot)
        h (-> h
              (assoc :undo-stack (subvec stack 0 (- (count stack) (count tagged))))
              (push-undo-snapshot (-> base (dissoc :recording :coalesce-key :last-touched) (assoc :description description))))]
    (if tx
      (assoc h :transaction (assoc tx :baseline-snapshot
                                   (make-snapshot {:state after-state :description (:label tx)
                                                   :ui-context (:ui-context (:baseline-snapshot tx)) :timestamp now})))
      h)))

(defn pop-undo
  "Pop the top snapshot from the undo stack to restore it.
   Captures current document state onto the redo stack, with the popped
   step's :recording tag (a hand move a recording session took); such an
   Undo sets :undone {:moves #{[effect-id key]} :n}, the moves the session
   is to drop from its pass (C-4.6).
   Returns {:history updated-history-state :snapshot snapshot-to-restore} or nil."
  [history-state current-state current-ui-context]
  (when (can-undo? history-state)
    (let [snapshot-to-restore (peek (:undo-stack history-state))
          undo-description (:description snapshot-to-restore)
          tag (:recording snapshot-to-restore)
          redo-snapshot (cond-> (make-snapshot {:state current-state
                                                :description undo-description
                                                :ui-context current-ui-context})
                          tag (assoc :recording tag))
          new-undo (pop (:undo-stack history-state))
          new-redo (conj (:redo-stack history-state) redo-snapshot)]
      {:history (cond-> (assoc history-state
                               :undo-stack new-undo
                               :redo-stack new-redo
                               :transaction nil)
                  tag (assoc :undone {:moves (:moves tag) :n (inc (long (get-in history-state [:undone :n] 0)))}))
       :snapshot snapshot-to-restore})))

(defn pop-redo
  "Pop the top snapshot from the redo stack to re-apply it.
   Captures current document state onto the undo stack, with the popped
   step's :recording tag.
   Returns {:history updated-history-state :snapshot snapshot-to-restore} or nil."
  ([history-state current-state current-ui-context]
   (pop-redo history-state current-state current-ui-context default-max-depth))
  ([history-state current-state current-ui-context max-depth]
   (when (can-redo? history-state)
     (let [snapshot-to-restore (peek (:redo-stack history-state))
           redo-description (:description snapshot-to-restore)
           undo-snapshot (cond-> (make-snapshot {:state current-state
                                                 :description redo-description
                                                 :ui-context current-ui-context})
                           (:recording snapshot-to-restore) (assoc :recording (:recording snapshot-to-restore)))
           new-undo (conj (cap-stack (:undo-stack history-state []) max-depth) undo-snapshot)
           new-redo (pop (:redo-stack history-state))]
       {:history (assoc history-state
                        :undo-stack new-undo
                        :redo-stack new-redo
                        :transaction nil)
        :snapshot snapshot-to-restore}))))
