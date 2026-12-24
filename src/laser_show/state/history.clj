(ns laser-show.state.history
  "Undo and redo, pure: the document (state.domains/document-paths says what
   is undoable, unsaved or live), snapshots, the stacks, gesture transactions
   (one open baseline, owned by one press's :gesture-id), restores that keep
   live state and prefs, and the unsaved flag against the saved document."
  (:require [clojure.walk :as cwalk]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.common.util :as u]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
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
  "A gesture's deadline: an open transaction with no activity from its
   press for this long is sealed (a missed mouse-up); the pipeline arms
   :history/gesture-alarm for it."
  60000)

(def prefs-config-keys
  "[:config k] entries that are saved with the show and mark it unsaved, but
   are not undoable. This machine's settings (domains/machine-config-keys)
   are none of the document."
  #{:preview :cue})

(def ^:private live-item-keys
  #{:collapsed? :muted? :takes-shown?})

(def ^:private document-roots
  (into [] (comp (filter :document) (map (comp first :path)) (distinct)) domains/document-paths))

(def ^:private document-keys
  (into {}
        (keep (fn [{:keys [path document]}]
                (when (and (= 1 (count path)) (vector? document))
                  [(first path) document])))
        domains/document-paths))

(defn extract-document-state
  "The document of state: each document-paths root's :document, whole or
   the keys it lists (missing: nil), without the empty cells an editor made
   (grid/prune-empty). No runtime data."
  [state]
  (grid/prune-empty
   (into {}
         (map (fn [root]
                (let [v (get state root)]
                  [root (if-let [ks (document-keys root)]
                          (into {} (map (fn [k] [k (get v k)])) ks)
                          v)])))
         document-roots)))

(defn document-roots-identical?
  "True when no document root changed between the two states (cheap fast path)."
  [old-state new-state]
  (every? #(identical? (get old-state %) (get new-state %)) document-roots))

(defn- chain-item? [x]
  (and (map? x) (contains? x :id)))

(declare equiv-ignoring-live?)

(defn- map-equiv?
  [a b ignore]
  (let [ignore (if (or (chain-item? a) (chain-item? b)) (into ignore live-item-keys) ignore)]
    (and (every? (fn [[k v]]
                   (or (contains? ignore k)
                       (and (contains? b k) (equiv-ignoring-live? v (get b k)))))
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
   but never unsaved: the rig file saves itself."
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

(defn- graft-live-item
  [restored current]
  (reduce (fn [m k]
            (if (contains? current k) (assoc m k (get current k)) (dissoc m k)))
          restored
          live-item-keys))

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

(defn- replaced?
  [state document-state id]
  (let [current (get-in state [:chains :effect-chains])
        restored (get-in document-state [:chains :effect-chains])
        slot (grid/slot-in (get-in document-state [:grid :effects]) id)
        now (get-in state [:grid :effects slot])]
    (and (not (contains? current id))
         (some? now)
         (not= now id)
         (contains? restored now))))

(defn- restored-effect-active
  [state document-state id restored-entry]
  (if-let [here (get-in state [:chains :effect-chains id])]
    (boolean (:active? here))
    (boolean (and (replaced? state document-state id) (:active? restored-entry)))))

(defn effect-cell-sources
  "{restored cell's key -> key of state's}: each effect cell of
   document-state that state still has takes its own on/off; one without
   comes back off, or its own way when a move replaced it."
  [state document-state]
  (let [current (get-in state [:chains :effect-chains])]
    (into {}
          (keep (fn [[id entry]]
                  (when (and (map? entry) (contains? current id))
                    [(grid/fx-key id) (grid/fx-key id)])))
          (get-in document-state [:chains :effect-chains]))))

(defn replaced-effect-cells
  "The effect cells of document-state a move onto their slot deleted in
   state: the restore puts their content back on or off as the snapshot has
   it, and live state returns them to their owner (vibes.refs/restore-fx)."
  [state document-state]
  (into #{}
        (keep (fn [[id entry]]
                (when (and (map? entry) (replaced? state document-state id))
                  (grid/fx-key id))))
        (get-in document-state [:chains :effect-chains])))

(defn- graft-live-chains
  [state document-state]
  (let [current-chains (:chains state)]
    (reduce-kv
     (fn [acc domain entries]
       (let [current-cells (get current-chains domain)]
         (assoc acc domain
                (reduce-kv (fn [m k entry]
                             (let [grafted (graft-live-entry (get current-cells k) entry)]
                               (assoc m k (if (and (= domain :effect-chains) (map? grafted))
                                            (assoc grafted :active? (restored-effect-active state document-state k entry))
                                            grafted))))
                           entries
                           entries))))
     (:chains document-state)
     (:chains document-state))))

(defn restore-document
  "state with document-state's undoable content restored, keeping live state
   (BPM, effect cells' :active?, live item fields, an editor's empty cells:
   grid/keep-empty), prefs, this machine's settings and runtime."
  [state document-state]
  (let [{:keys [config grid projectors virtual-projectors zone-groups rig]} document-state
        restored-config (merge (:config state) (apply dissoc config prefs-config-keys))]
    (-> state
        (assoc :config restored-config)
        (assoc-in [:grid :column-targets] (:column-targets grid))
        (assoc-in [:grid :one-at-a-time] (:one-at-a-time grid))
        (assoc-in [:grid :cues] (:cues grid))
        (assoc-in [:grid :effects] (:effects grid))
        (assoc :projectors projectors)
        (assoc :virtual-projectors virtual-projectors)
        (assoc :zone-groups zone-groups)
        (assoc :rig rig)
        (assoc :chains (graft-live-chains state document-state))
        (grid/keep-empty state))))

(def ^:private keyframe-picks
  (into {}
        (map (fn [[domain chains]]
               [(conj (:ui-path (chain-paths/chain-config domain nil)) :selected-keyframes) chains]))
        {:effect-chains [:effect-chains]
         :cue-chains [:cue-chains]
         :cue-reroutes [:cue-chains :shows]
         :timeline-items [:shows]
         :timeline-tracks [:shows]}))

(defn- selected-keyframes
  [state]
  (into {}
        (keep (fn [path] (when-let [picks (not-empty (get-in state path))] [path picks])))
        (keys keyframe-picks)))

(defn- keyframes-of
  [document chains effect-id]
  (into #{}
        (comp (mapcat #(chain-items (get-in document [:chains %])))
              (filter #(= effect-id (:id %)))
              (map #(get-in % [:keyframe-modulator :keyframes])))
        chains))

(defn- restore-selected-keyframes
  [restored state {:keys [document-state] :as snapshot}]
  (reduce (fn [s [path effect-id chains]]
            (let [pick (get-in snapshot [:selected-keyframes path effect-id])]
              (cond
                (= (keyframes-of state chains effect-id) (keyframes-of document-state chains effect-id)) s
                (nil? pick) (update-in s path dissoc effect-id)
                :else (assoc-in s (conj path effect-id) pick))))
          restored
          (for [[path chains] keyframe-picks
                :let [now (get-in state path)
                      then (get-in snapshot [:selected-keyframes path])]
                effect-id (into (set (keys now)) (keys then))
                :when (not= (get now effect-id) (get then effect-id))]
            [path effect-id chains])))

(defn restore-snapshot
  "state with snapshot's document restored, the rig's group copy brought to its
   membership (:rig-only-group-definitions the fallback), and the editors' selected
   keyframe the snapshot's for each effect whose keyframes the restore changed."
  [state snapshot]
  (-> (restore-document state (:document-state snapshot))
      (restore-selected-keyframes state snapshot)
      (rig-file/with-group-copy (:rig-only-group-definitions snapshot))))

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
  "new-state's :dirty?: whether the persisted document differs from the
   saved baseline; without one (bare test states), the flag on new-state or
   one this event changed."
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
  "A snapshot of state: its document, :rig-only-group-definitions and
   :effect-owners and :selected-keyframes (what a restore needs), :description
   (default-description's when none), :ui-context and :timestamp."
  [{:keys [state description ui-context timestamp]}]
  (let [document-state (extract-document-state state)
        rig-only-group-definitions (rig-only-definitions state)
        effect-owners (refs/fx-owners state)
        selected (selected-keyframes state)
        description (or description default-description)
        snapshot-time (or timestamp (System/currentTimeMillis))]
    (cond-> (u/->map& document-state rig-only-group-definitions description ui-context
                      :timestamp snapshot-time)
      effect-owners (assoc :effect-owners effect-owners)
      (seq selected) (assoc :selected-keyframes selected))))

(defn- cap-stack
  [stack max-depth]
  (u/last-n stack (dec max-depth)))

(defn push-undo-snapshot
  "history-state with snapshot pushed onto undo (capped at max-depth) and
   redo cleared; with {:coalesce-key :now} merged into a top entry of the same
   key within coalesce-window-ms while redo is empty."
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
  "Seals the open transaction: its baseline pushed when the undoable content
   changed (a net-zero gesture leaves no step and keeps redo). For an
   interruption; a press's own end is finish-transaction."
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
  "A transaction owned by gesture-id (a fresh UUID, the press's): a baseline
   snapshot at now. The same press again is inert; another press seals the
   open one first. No UUID, nothing begins."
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

(defn follow-selected-keyframes
  "after's history: while the open press has changed nothing, its baseline takes
   the keyframe an event selected since before, so its Undo selects the one the
   press took hold of."
  [before after]
  (let [{:keys [transaction] :as history-state} (:history after)
        selected (when transaction (selected-keyframes after))]
    (if (and transaction
             (not= selected (selected-keyframes before))
             (not (undoable-changed? (get-in transaction [:baseline-snapshot :document-state])
                                     (extract-document-state after))))
      (assoc-in history-state [:transaction :baseline-snapshot :selected-keyframes] selected)
      history-state)))

(defn abort-transaction
  "{:history :baseline}: id's transaction dropped and its snapshot to
   restore, :aborted-gesture kept (C-4.6); for another press or none, the
   history as it was and nil."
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
  "history-state after recording session sid's write, one undo step
   labelled description (C-4.6): the session's tagged hand moves folded into
   it; another open press sealed first, the session's own left open."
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

(defn- swap-top
  [history-state from to current-state current-ui-context cap]
  (let [snapshot (peek (get history-state from))
        back (cond-> (make-snapshot {:state current-state
                                     :description (:description snapshot)
                                     :ui-context current-ui-context})
               (:recording snapshot) (assoc :recording (:recording snapshot)))]
    {:history (assoc history-state
                     from (pop (get history-state from))
                     to (conj (cap (get history-state to [])) back)
                     :transaction nil)
     :snapshot snapshot}))

(defn pop-undo
  "The top undo snapshot to restore, the current document pushed onto redo
   with its :recording tag; a tagged step sets :undone {:moves :n} for the
   recording session to drop (C-4.6). {:history :snapshot}, or nil."
  [history-state current-state current-ui-context]
  (when (can-undo? history-state)
    (let [{:keys [snapshot] :as popped} (swap-top history-state :undo-stack :redo-stack current-state current-ui-context identity)
          tag (:recording snapshot)]
      (cond-> popped
        tag (assoc-in [:history :undone] {:moves (:moves tag) :n (inc (long (get-in history-state [:undone :n] 0)))})))))

(defn pop-redo
  "The top redo snapshot to re-apply, the current document pushed onto undo
   (capped at max-depth) with its :recording tag. {:history :snapshot}, or nil."
  ([history-state current-state current-ui-context]
   (pop-redo history-state current-state current-ui-context default-max-depth))
  ([history-state current-state current-ui-context max-depth]
   (when (can-redo? history-state)
     (swap-top history-state :redo-stack :undo-stack current-state current-ui-context
               #(cap-stack % max-depth)))))
