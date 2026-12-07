(ns laser-show.timeline.model
  "The timeline document: the single owner of the timeline invariants.
   
   A timeline cue is a cue chain (at [:chains :cue-chains [col row]]) with:
   - :items   clips; every top-level clip has :timeline/start (beats >= 0),
              :timeline/duration (>= min-clip-length) and a :track-id that
              is a leaf track. Children of a group clip may omit timing
              (= always on inside the parent). Windows are absolute beats.
   - :tracks  tree of {:type :track} and {:type :group :items [...]} folders
   - :loop    {:enabled? :start :duration} (optional)
   - :editor-type :timeline
   Every time, length and tempo in it is a finite number: apply-op refuses
   an op that would write NaN or an infinity, and code that writes one of
   them without an op keeps to it too (rekordbox.apply/track-bpm).
   
   Track structure:
   {:id         UUID
    :name       String   — user-visible label
    :target     target   — where its clips go (zones plan Z4; optional:
                           it inherits from its folder, then the cue)
    :color      String   — hex colour (clip colour = track colour)
    :muted?     Boolean  — muted track/folder (live field, not undoable)
    :collapsed? Boolean  — folder collapsed in the editor (live field)
    :effects    [effect] — optional chain applied to everything on the track
                           (a folder's: to all its tracks), at timeline time
    :record     {:input #{role}} — a leaf track's: the roles a recording
                           pass writes onto it (docs/RECORDED_SHOWS.md C-1);
                           the arm is session state}
   
   Pure: used by event handlers, views, frame-service and persistence.
   Must not require views, events or state (the pure list tree helpers in
   events.handlers.list.helpers are the one exception)."
  (:require [clojure.string]
            [clojure.walk :as walk]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.list.helpers :as list-helpers]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.takes :as takes]))

;; ============================================================
;; Track Creation
;; ============================================================

(def track-palette
  "Track colours, assigned round-robin to new tracks (clip colour = track colour)."
  ["#4A90D9" "#E67E22" "#9B59B6" "#2EAD8F" "#D9B84A" "#D9577A" "#6C8CD5" "#7CB342"])

(defn palette-color
  "The palette colour for the n-th track."
  [n]
  (nth track-palette (mod (long n) (count track-palette))))

(defn create-track
  "Create a new track.
   
   Parameters:
   - opts map with:
     :target — optional (routing.targets): where its clips go. Without it
               the track inherits from its folder, or the cue.
     :name   — optional, defaults to \"Track\"
     :color  — optional hex color string
   
   Returns: Track map with fresh UUID."
  [{:keys [target name color]}]
  (u/assoc-some
   {:id (random-uuid)
    :type :track
    :name (or name "Track")
    :collapsed? false}
   :target (targets/normalize-target target)
   :color color))

;; ============================================================
;; Track Queries
;; ============================================================

(defn find-track
  "Find a track by its ID recursively in a tracks vector.
   Returns the track map or nil."
  [tracks track-id]
  (when-let [path (chains/find-path-by-id tracks track-id)]
    (get-in (vec tracks) path)))

(defn track-effects?
  "Does any track or folder carry effects?"
  [tracks]
  (some? (some #(seq (:effects %))
               (tree-seq #(seq (:items %)) :items {:items tracks}))))

(defn track-group?
  "Returns true if the track is a group/folder."
  [track]
  (boolean
   (or (= (:type track) :group)
       (contains? track :items))))

(defn leaf-track?
  "Returns true if the track is a leaf track (not a group)."
  [track]
  (not (track-group? track)))

(defn first-leaf-track
  "Find the first track that is a leaf (not a group) by traversing
   the tracks tree recursively (depth-first). Returns the track or nil."
  [tracks]
  (some (fn [track]
          (if (track-group? track)
            (first-leaf-track (:items track []))
            track))
        tracks))

(defn insert-track
  "The leaf track new content goes to, given a candidate (e.g. the sidebar
   selection). Returns a leaf track ID.
   If candidate-id points to a leaf track, returns candidate-id.
   If candidate-id points to a group folder, returns the first leaf track within that folder.
   If candidate-id is nil or not found, returns the first leaf track in the tracks tree."
  [tracks candidate-id]
  (if-let [candidate (when candidate-id (find-track tracks candidate-id))]
    (if (leaf-track? candidate)
      candidate-id
      (or (:id (first-leaf-track (:items candidate [])))
          (:id (first-leaf-track tracks))))
    (:id (first-leaf-track tracks))))

(defn leaf-track-ids
  "Set of ids of every leaf (non-folder) track in the tracks tree."
  [tracks]
  (into #{}
        (comp (filter leaf-track?) (map :id))
        (tree-seq (fn [t] (and (map? t) (track-group? t))) #(:items % []) {:type :group :items tracks})))

(defn parent-track
  "The folder directly containing track-id, or nil for top-level/unknown tracks."
  [tracks track-id]
  (when-let [path (chains/find-path-by-id tracks track-id)]
    (when (> (count path) 1)
      (get-in (vec tracks) (vec (drop-last 2 path))))))

(defn muted-track-ids
  "Ids of tracks with :muted? true, plus every descendant of a muted folder."
  [tracks]
  (letfn [(walk [acc level muted-parent?]
            (reduce (fn [acc t]
                      (let [muted? (or muted-parent? (true? (:muted? t)))
                            acc (cond-> acc muted? (conj (:id t)))]
                        (if (track-group? t)
                          (walk acc (:items t []) muted?)
                          acc)))
                    acc level))]
    (walk #{} tracks false)))

(defn- descendant-ids [track]
  (into #{}
        (comp (drop 1) (map :id))
        (tree-seq track-group? #(:items % []) track)))

(defn flatten-visible-tracks
  "Takes a nested vector of tracks and returns a flat view of all tracks
   that should be visible on the canvas: every top-level track, plus the
   children of folders that aren't :collapsed?.
   
   Each row carries its effective :target (its folder's when it has none;
   nil at the top: the cue's). A collapsed folder's row also has
   :hidden-descendants, the ids of every track hidden under it."
  [tracks]
  (letfn [(flatten-level [level-tracks parent-target]
            (mapcat (fn [track]
                      (let [effective (or (targets/normalize-target (:target track)) parent-target)
                            row (if (some? effective) (assoc track :target effective) (dissoc track :target))]
                        (cond
                          (not (track-group? track))
                          [row]

                          (:collapsed? track false)
                          [(assoc row :hidden-descendants (descendant-ids track))]

                          :else
                          (into [row]
                                (flatten-level (:items track []) effective)))))
                    level-tracks))]
    (vec (flatten-level tracks nil))))

;; ============================================================
;; Clip Timing
;; ============================================================

(def default-clip-length 4.0)

(def conversion-length 16.0)

(def min-clip-length 0.0625) ;; 1/16 beat

(defn clamp-tempo
  "bpm as a show's locked tempo, :timeline/tempo-bpm: 20 to 999 BPM."
  [bpm]
  (-> (double bpm) (max 20.0) (min 999.0)))

(defn clip-start
  "Clip start in beats, or nil when the item has no timing."
  [item]
  (:timeline/start item))

(defn clip-length
  "Clip length in beats, or nil when the item has no timing."
  [item]
  (:timeline/duration item))

(defn clip-end
  "Clip end in beats, or nil when start or length is missing."
  [item]
  (when-let [s (clip-start item)]
    (when-let [l (clip-length item)]
      (+ (double s) (double l)))))

(defn active-at?
  "Whether an item's timeline window contains beats: start <= beats < end.
   No timing keys = always on (plain cue chains, untimed group children);
   no length = on from start onward."
  [item beats]
  (let [start (clip-start item)
        length (clip-length item)]
    (if (and (nil? start) (nil? length))
      true
      (let [s (double (or start 0.0))]
        (and (>= (double beats) s)
             (or (nil? length)
                 (< (double beats) (+ s (double length)))))))))

(defn snap
  "Snap beats to the nearest multiple of :value when :enabled?."
  [beats {:keys [enabled? value]}]
  (if (and enabled? value (pos? (double value)))
    (quantize/grid-line beats value)
    (double beats)))

(defn shift-nested-starts
  "Shift :timeline/start of every nested child (under :items) by delta."
  [item delta]
  (if (seq (:items item))
    (update item :items
            (fn [children]
              (mapv (fn [child]
                      (cond-> (shift-nested-starts child delta)
                        (number? (:timeline/start child))
                        (update :timeline/start #(+ (double %) delta))))
                    children)))
    item))

(defn move-clip
  "Move a clip by delta beats, keeping its length. The new start is snapped
   and clamped to >= 0; nested children shift by the delta actually applied."
  [item delta snap-opts]
  (let [start (double (or (clip-start item) 0.0))
        new-start (max 0.0 (snap (+ start (double delta)) snap-opts))
        applied (- new-start start)]
    (-> item
        (assoc :timeline/start new-start)
        (shift-nested-starts applied))))

(defn with-offset
  "item with :timeline/offset offset, or without one when it is within
   1e-9 of 0 (what is left of a trim's rounding)."
  [item offset]
  (if (< (Math/abs (double offset)) 1e-9)
    (dissoc item :timeline/offset)
    (assoc item :timeline/offset (double offset))))

(defn trim-start
  "Move the clip's left edge to new-start, keeping its end fixed and its
   content in place (Q-T3): the offset follows the edge, both ways, so
   dragged before the content's start a clip gets a negative offset and
   draws nothing there. Start is snapped, then clamped to [0, end -
   min-clip-length]; an :automation item's start also stays at or after
   its curve's own beat 0, so its curve never moves."
  [item new-start snap-opts]
  (let [start (double (or (clip-start item) 0.0))
        end (double (or (clip-end item) (+ start default-clip-length)))
        offset (double (or (:timeline/offset item) 0.0))
        lo (if (= :automation (:type item)) (max 0.0 (- start offset)) 0.0)
        s (-> (snap new-start snap-opts) (max lo) (min (- end min-clip-length)))]
    (-> item
        (assoc :timeline/start s :timeline/duration (- end s))
        (with-offset (+ offset (- s start))))))

(defn trim-end
  "Move the clip's right edge to new-end, keeping its start fixed.
   Length is at least min-clip-length."
  [item new-end snap-opts]
  (let [start (double (or (clip-start item) 0.0))
        e (max (+ start min-clip-length) (snap new-end snap-opts))]
    (assoc item :timeline/start start :timeline/duration (- e start))))

(defn loop-brace
  "The loop's brace of show, [start end], read whether the loop is on or
   off: its :start and :duration finite numbers, the duration positive
   (AGENTS.md, Bad values); nil without one. Every reader of a show's loop
   comes here or to loop-of."
  [show]
  (let [{:keys [start duration]} (:loop show)
        s (cue-timing/finite start)
        d (cue-timing/finite duration)]
    (when (and s d (pos? (double d)))
      [(double s) (+ (double s) (double d))])))

(defn loop-of
  "show's loop [start end] while it is on, or nil (loop-brace)."
  [show]
  (when (:enabled? (:loop show))
    (loop-brace show)))

(defn- loop->clip [{:keys [start duration]}]
  {:timeline/start (double (or start 0.0)) :timeline/duration (double (or duration default-clip-length))})

(defn- clip->loop [loop-config clip]
  (assoc loop-config :start (:timeline/start clip) :duration (:timeline/duration clip)))

(defn move-loop
  "move-clip for a loop region {:start :duration}."
  [loop-config delta snap-opts]
  (clip->loop loop-config (move-clip (loop->clip loop-config) delta snap-opts)))

(defn trim-loop-start
  "trim-start for a loop region {:start :duration}."
  [loop-config new-start snap-opts]
  (clip->loop loop-config (trim-start (loop->clip loop-config) new-start snap-opts)))

(defn trim-loop-end
  "trim-end for a loop region {:start :duration}."
  [loop-config new-end snap-opts]
  (clip->loop loop-config (trim-end (loop->clip loop-config) new-end snap-opts)))

;; ============================================================
;; Document: auto-initialization, normalization, conversion
;; ============================================================

(defn- target-name
  "A folder's name for target t: its refs' names (names {ref {:name}}, a
   zone by its letters), zones first, joined by \" + \"."
  [names t]
  (->> (targets/target-refs t)
       (sort-by (fn [r] (if-let [i (targets/zone-index r)] [0 i ""] [1 0 (str r)])))
       (map #(or (targets/zone-letter %) (get-in names [% :name]) (clojure.core/name %)))
       (clojure.string/join " + ")))

(defn auto-initialize-tracks
  "Generate default tracks for a CueChain that has no :tracks yet (zones
   plan Z4): a \"Default\" folder, with no target, for the items with none
   of their own, so they still follow the cue, its column and the show; then
   a folder per distinct item :target, in the order the items first use
   them. Each folder holds one track; each item goes on its target's track
   and keeps its own target. Default comes first, even with no item on it.
   
   Parameters:
   - cue-chain: The cue chain map (:items, :target)
   - names: {ref {:name}} for the folders' names (Z2's target-groups by id)
   
   Returns: Updated cue-chain with structured :tracks and items having :track-id."
  [cue-chain names]
  (let [items (:items cue-chain [])
        item-targets (mapv #(targets/normalize-target (:target %)) items)
        folder-targets (distinct (cons nil item-targets))
        folders (into {}
                      (map-indexed
                       (fn [i t]
                         (let [folder-name (if (nil? t) "Default" (target-name names t))
                               child (assoc (create-track {:name (str folder-name " 1")}) :color (palette-color i))
                               folder (assoc (create-track {:target t :name folder-name})
                                             :type :group
                                             :collapsed? false
                                             :items [child])]
                           [t folder])))
                      folder-targets)]
    (assoc cue-chain
           :tracks (mapv folders folder-targets)
           :items (mapv (fn [item t] (assoc item :track-id (get-in folders [t :items 0 :id])))
                        items item-targets))))

(defn- mapv-identical
  "Like mapv, but returns coll itself when f returns every element unchanged."
  [f coll]
  (let [out (mapv f coll)]
    (if (and (vector? coll) (every? true? (map identical? coll out)))
      coll
      out)))

(defn- migrate-track-enabled
  "D10: the old track checkbox wrote :enabled?; mute is now :muted?."
  [tracks]
  (mapv-identical
   (fn [t]
     (let [t' (if (contains? t :enabled?)
                (cond-> (dissoc t :enabled?)
                  (false? (:enabled? t)) (assoc :muted? true))
                t)]
       (if (and (track-group? t') (seq (:items t')))
         (let [children (migrate-track-enabled (:items t'))]
           (if (identical? children (:items t')) t' (assoc t' :items children)))
         t')))
   tracks))

(defn- timed-children-span
  "[start length] covering the group's timed children, or nil."
  [group]
  (let [timed (filter #(and (number? (clip-start %)) (number? (clip-length %))) (:items group []))]
    (when (seq timed)
      (let [s (apply min (map #(double (clip-start %)) timed))
            e (apply max (map #(double (clip-end %)) timed))]
        [s (max min-clip-length (- e s))]))))

(defn- normalize-item
  [item leaf-ids default-track-id]
  (let [start (clip-start item)
        length (clip-length item)
        [span-start span-length] (when (and (nil? start) (nil? length) (chains/group? item))
                                   (timed-children-span item))
        valid-start? (and (number? start) (>= (double start) 0.0))
        valid-length? (and (number? length) (>= (double length) min-clip-length))]
    (cond-> item
      (not valid-start?) (assoc :timeline/start (if (number? start)
                                                  0.0
                                                  (double (or span-start 0.0))))
      (not valid-length?) (assoc :timeline/duration (if (number? length)
                                                      min-clip-length
                                                      (double (or span-length default-clip-length))))
      (and default-track-id (not (contains? leaf-ids (:track-id item))))
      (assoc :track-id default-track-id))))

(defn- finite? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- normalize-spans
  "A take's :spans in normal form: each [s e] two finite numbers, s
   clamped to 0, sorted and merged (takes/merge-spans), none shorter than
   min-clip-length. spans itself when it already is."
  [spans]
  (if-not (sequential? spans)
    []
    (let [valid (into []
                      (keep (fn [sp]
                              (when (and (sequential? sp) (= 2 (count sp)) (finite? (first sp)) (finite? (second sp)))
                                (let [[s e] sp
                                      sp (if (vector? sp) sp [s e])]
                                  (if (neg? (double s)) [0.0 e] sp)))))
                      spans)
          merged (takes/merge-spans valid)
          out (if (every? (fn [[s e]] (>= (- (double e) (double s)) min-clip-length)) merged)
                merged
                (filterv (fn [[s e]] (>= (- (double e) (double s)) min-clip-length)) merged))]
      (if (= out spans) spans out))))

(defn- normalize-take-list
  "A leaf's :takes: maps with an :id, the first of two with one id, each
   with normal :spans; takes itself when nothing changes."
  [takes]
  (if-not (sequential? takes)
    []
    (let [out (loop [[t & more :as ts] (seq takes) seen #{} acc []]
                (cond
                  (empty? ts) acc
                  (not (and (map? t) (some? (:id t)) (not (contains? seen (:id t))))) (recur more seen acc)
                  :else (let [spans (normalize-spans (:spans t))]
                          (recur more (conj seen (:id t))
                                 (conj acc (if (identical? spans (:spans t)) t (assoc t :spans spans)))))))]
      (if (and (vector? takes) (= (count out) (count takes)) (every? true? (map identical? takes out)))
        takes
        out))))

(defn- normalize-track-takes
  "C-1 on the track tree: a folder has no :takes; a leaf's are in normal
   form (normalize-take-list)."
  [tracks]
  (mapv-identical
   (fn [t]
     (if (track-group? t)
       (let [t' (if (contains? t :takes) (dissoc t :takes) t)
             children (:items t')]
         (if (sequential? children)
           (let [children' (normalize-track-takes children)]
             (if (identical? children' children) t' (assoc t' :items children')))
           t'))
       (if (contains? t :takes)
         (let [ts (normalize-take-list (:takes t))]
           (if (identical? ts (:takes t)) t (assoc t :takes ts)))
         t)))
   tracks))

(defn takes-by-track
  "{leaf-id takes} for the leaf tracks with takes; {} without."
  [tracks]
  (letfn [(walk [acc level]
            (reduce (fn [acc t]
                      (cond
                        (track-group? t) (walk acc (:items t []))
                        (seq (:takes t)) (assoc acc (:id t) (:takes t))
                        :else acc))
                    acc level))]
    (walk {} tracks)))

(defn- normalize-take-keys
  "C-2's keys on a top-level item, its :track-id final: a :take-id naming
   no take of its track goes; :take/source only on a main-lane item whose
   source take is on its track; :timeline/offset only when finite and not
   0, and never below 0 on an :automation item, whose curve has no value
   before its own beat 0. take-ids is {leaf-id #{take-id}}."
  [item take-ids]
  (if-not (or (contains? item :take-id) (contains? item :take/source) (contains? item :timeline/offset))
    item
    (let [ids (get take-ids (:track-id item))
          item (if (and (contains? item :take-id) (not (contains? ids (:take-id item))))
                 (dissoc item :take-id)
                 item)
          src (:take/source item)
          item (if (and (contains? item :take/source)
                        (or (contains? item :take-id) (not (map? src)) (not (contains? ids (:take-id src)))))
                 (dissoc item :take/source)
                 item)
          offset (:timeline/offset item)]
      (if (and (contains? item :timeline/offset)
               (not (and (finite? offset) (not (zero? (double offset)))
                         (not (and (= :automation (:type item)) (neg? (double offset)))))))
        (dissoc item :timeline/offset)
        item))))

(def ^:private span-tolerance
  "A lane item's window is covered by a span it passes by less than this:
   a cut item's end may land a rounding step past its span's."
  1e-9)

(defn- covered? [spans ^double s ^double e]
  (some (fn [[a b]] (and (<= (- (double a) span-tolerance) s) (<= e (+ (double b) span-tolerance)))) spans))

(defn- poking-windows
  "{[track-id take-id] [[s e] …]} of the lane items no span of their take
   covers; nil when every one is covered. by-track is takes-by-track."
  [items by-track]
  (reduce (fn [acc item]
            (if-let [k (:take-id item)]
              (let [t (:track-id item)
                    s (double (clip-start item))
                    e (+ s (double (clip-length item)))
                    spans (some #(when (= k (:id %)) (:spans %)) (get by-track t))]
                (if (covered? spans s e)
                  acc
                  (update acc [t k] (fnil conj []) [s e])))
              acc))
          nil
          items))

(defn- widen-spans
  "Each take's :spans widened where one of its items pokes out (C-1);
   tracks itself when none does."
  [tracks items by-track]
  (if-let [windows (poking-windows items by-track)]
    (letfn [(walk [level]
              (mapv-identical
               (fn [t]
                 (cond
                   (track-group? t) (let [children (:items t)]
                                      (if (sequential? children)
                                        (let [c' (walk children)] (if (identical? c' children) t (assoc t :items c')))
                                        t))
                   (seq (:takes t))
                   (let [ts (mapv-identical
                             (fn [take]
                               (if-let [ws (get windows [(:id t) (:id take)])]
                                 (assoc take :spans (takes/merge-spans (into (vec (:spans take)) ws)))
                                 take))
                             (:takes t))]
                     (if (identical? ts (:takes t)) t (assoc t :takes ts)))
                   :else t))
               level))]
      (walk tracks))
    tracks))

(defn normalize-timeline-cue
  "Enforce the timeline invariants on a timeline cue chain. Every top-level
   item gets a numeric start >= 0, a length >= min-clip-length and a :track-id
   that is a leaf track; existing valid timing is never changed. Legacy track
   :enabled? is migrated to :muted?. Takes (C-1 and C-2 of
   docs/RECORDED_SHOWS.md): only leaf tracks have :takes, each take an :id
   unique on its track and :spans in normal form, widened last to cover its
   items; an item's :take-id names a take of its own track, :take/source is
   on main-lane items only and names a take of theirs, and
   :timeline/offset is finite and not 0. Non-timeline cues and cues that
   already satisfy the invariants are returned identical.
   
   opts :new-track-id fixes the id of the track created when items exist but
   there's no leaf track (default: a random uuid)."
  ([cue-chain] (normalize-timeline-cue cue-chain nil))
  ([cue-chain {:keys [new-track-id]}]
   (if-not (cue-chains/timeline-cue? cue-chain)
     cue-chain
     (let [items (:items cue-chain [])
           tracks0 (:tracks cue-chain [])
           tracks1 (normalize-track-takes (migrate-track-enabled tracks0))
           tracks2 (if (or (empty? items) (first-leaf-track tracks1))
                     tracks1
                     (conj (vec tracks1)
                           (assoc (create-track {:name "Track 1"})
                                  :id (or new-track-id (random-uuid)))))
           leaf-ids (leaf-track-ids tracks2)
           default-id (:id (first-leaf-track tracks2))
           by-track (takes-by-track tracks2)
           take-ids (update-vals by-track #(into #{} (map :id) %))
           items' (mapv-identical #(normalize-take-keys (normalize-item % leaf-ids default-id) take-ids) items)
           tracks3 (if (empty? by-track) tracks2 (widen-spans tracks2 items' by-track))]
       (cond-> cue-chain
         (not (identical? tracks0 tracks3)) (assoc :tracks tracks3)
         (not (identical? items items')) (assoc :items items'))))))

(defn- any-takes?
  "Does any leaf track on tracks have a take?"
  [tracks]
  (boolean (some #(if (track-group? %) (any-takes? (:items %)) (seq (:takes %))) tracks)))

(defn playing-key
  "What playing-items filters cue's items by, {:muted :audition :pass}:
   the muted track ids, the entries of audition whose take exists
   (takes/audible), and pass. With the same cue, an equal key gives an
   equal result."
  [cue {:keys [audition pass]}]
  (let [tracks (:tracks cue)]
    {:muted (muted-track-ids tracks)
     :audition (if (empty? audition) {} (takes/audible (takes-by-track tracks) audition))
     :pass pass}))

(defn playing-items
  "The items of cue that play (C-2 of docs/RECORDED_SHOWS.md): the main
   lanes of unmuted tracks; on a track with an audible audition
   ({track-id take-id}), that take's items instead; minus what a recording
   pass {:tracks :fx? :slots :bed? :blackout?} quiets. (:items cue) itself
   when nothing is left out. The render and the replay both read it."
  [cue {:keys [audition pass]}]
  (let [items (:items cue [])
        tracks (:tracks cue)
        muted (muted-track-ids tracks)
        audition (if (empty? audition) {} (takes/audible (takes-by-track tracks) audition))]
    (if (and (empty? muted) (empty? audition) (nil? pass) (not (any-takes? tracks)))
      items
      (let [out (filterv #(takes/plays? % muted audition pass) items)]
        (if (= (count out) (count items)) items out)))))

(defn normalize-timeline-cues
  "normalize-timeline-cue over a {cell -> cue-chain} map.
   Only entries not identical? to old-cue-chains are checked (all, when it's nil).
   Returns new-cue-chains itself when nothing changes."
  ([new-cue-chains] (normalize-timeline-cues nil new-cue-chains))
  ([old-cue-chains new-cue-chains]
   (if-not (map? new-cue-chains)
     new-cue-chains
     (reduce-kv (fn [acc k cc]
                  (if (identical? cc (get old-cue-chains k ::none))
                    acc
                    (let [cc' (normalize-timeline-cue cc)]
                      (if (identical? cc cc') acc (assoc acc k cc')))))
                new-cue-chains
                new-cue-chains))))

(defn convert-to-timeline
  "Turn a plain cue chain (or nil for an empty cell) into a timeline cue
   without changing what it renders: each untimed item becomes a clip over
   [0, conversion-length), and unless the cue already has a :loop, a loop over
   the same span is enabled. Timeline cues are returned identical. names
   ({ref {:name}}) names the folders (auto-initialize-tracks)."
  [cue-chain names]
  (if (cue-chains/timeline-cue? cue-chain)
    cue-chain
    (let [cc (or cue-chain {:items []})
          cc (if (seq (:tracks cc)) cc (auto-initialize-tracks cc (or names {})))
          items (mapv (fn [item]
                        (cond-> item
                          (nil? (clip-start item)) (assoc :timeline/start 0.0)
                          (nil? (clip-length item)) (assoc :timeline/duration conversion-length)))
                      (:items cc []))]
      (normalize-timeline-cue
       (cond-> (assoc cc :items items :editor-type :timeline)
         (and (seq items) (not (contains? cc :loop)))
         (assoc :loop {:enabled? true :start 0.0 :duration conversion-length}))))))


;; ============================================================
;; Timeline settings
;; ============================================================
;;
;; Optional document keys on a timeline cue:
;; :timeline/length     beats; nil = the last clip end
;; :timeline/tempo-bpm  locked tempo; nil = follow the global BPM
;; :timeline/tc-start   timecode of beat 0, in seconds (default 0)
;; :timeline/tc-fps     24, 25, 29.97 (drop-frame) or 30 (default 30)
;; :timeline/chase      the show's sync: nil (Off: played by hand), :mtc to
;;                      follow incoming MIDI timecode, or :djlink to follow
;;                      the CDJ that plays its track (rekordbox plan RK-8:
;;                      needs :show/track and a locked tempo)
;;
;; Written by the rekordbox import (laser-show.rekordbox.apply):
;; :show/track      the recording the show is for, as rekordbox describes it:
;;                  {:title :artist :duration-ms :isrc :master-id :signature
;;                   :usb-path :file-size}, every key optional. Never a
;;                  rekordbox track id (those change per stick)
;; :show/anchor-ms  track time of show beat 0, in ms (default 0). With a
;;                  :timeline/tc-start, tc-start - anchor-ms/1000 is the
;;                  show's timecode slot; :nudge-alignment moves both
;;
;; normalize-timeline-cue never touches these keys.


(defn- spans-end
  "The last end of any take span on tracks, or m."
  ^double [^double m tracks]
  (reduce (fn [^double m t]
            (if (track-group? t)
              (spans-end m (:items t))
              (reduce (fn [^double m take]
                        (reduce (fn [^double m sp]
                                  (let [e (nth sp 1 nil)]
                                    (if (number? e) (max m (double e)) m)))
                                m (:spans take)))
                      m (:takes t))))
          m tracks))

(defn content-end
  "End of the last clip, main lane or take lane, or of any take's span, in
   beats (0 for an empty cue): a show's length counts its takes (Q-T4)."
  [cue]
  (spans-end (reduce max 0.0 (keep clip-end (:items cue))) (:tracks cue)))

(defn effective-length
  "Where the timeline ends: :timeline/length when set, else the last clip end."
  [cue]
  (or (:timeline/length cue) (content-end cue)))


;; ============================================================
;; Edits as data: apply-op
;; ============================================================
;;
;; Every committed timeline edit is one {:op ...} map applied by apply-op, so
;; there's one undo entry per edit with a meaningful label (op-label), and the
;; edit rules live in one place. Ops on unknown ids leave the cue unchanged.


(defn- update-items-by-id
  "Apply f to each item (at any depth) whose :id is in ids."
  [items ids f]
  (mapv (fn [item]
          (let [item (if (contains? ids (:id item)) (f item) item)]
            (if (seq (:items item))
              (update item :items update-items-by-id ids f)
              item)))
        items))

(defn- remove-ids
  "Remove items (at any depth) whose :id is in ids."
  [items ids]
  (into []
        (comp (remove #(contains? ids (:id %)))
              (map #(if (seq (:items %)) (update % :items remove-ids ids) %)))
        items))

(defn- top-level-clips [cue ids]
  (filter #(contains? ids (:id %)) (:items cue [])))

(defn- update-track [cue track-id f]
  (if (find-track (:tracks cue []) track-id)
    (update cue :tracks update-items-by-id #{track-id} f)
    cue))

(defn- clips-span
  "[start end] covering the given clips (missing start = 0, missing length =
   0), or nil for no clips."
  [clips]
  (when (seq clips)
    (let [start #(double (or (clip-start %) 0.0))]
      [(apply min (map start clips))
       (apply max (map #(or (clip-end %) (start %)) clips))])))

(defn- group-role
  "A press's :role, or the role of the press that started a recorded clip;
   nil for an item in no group (a hand-made clip, a recorded BLACKOUT)."
  [item]
  (if (= :press (:type item))
    (:role item)
    (get-in item [:recorded :role])))

(defn- group-key
  "What the items of one group share, or nil. -0.0 is 0.0 here, as == has
   it, so the two start one group."
  [item]
  (when-let [role (group-role item)]
    (when-let [start (clip-start item)]
      [(:track-id item) (:take-id item) (+ 0.0 (double start)) role
       (get-in item [:recorded :session]) (get-in item [:recorded :pass])])))

(defn- fx-lane
  "Where an FX group forms for item: :main on the main lane; on a take lane
   the take's [:recorded :session] and :pass (takes-recorded, {[track-id
   take-id] recorded}), so an item on a take that no pass made (a Kept, an
   inserted or a duplicated take) or on another pass's take joins nothing."
  [item takes-recorded]
  (if-let [k (:take-id item)]
    (let [{:keys [session pass]} (get takes-recorded [(:track-id item) k])]
      (when (and (some? session) (some? pass))
        [session pass]))
    :main))

(defn- fx-key
  "What an FX item and the press that switched its cell on share (04
   §7.8), or nil: the role (an FX item's :flash when the held flash
   switched it on, else :vibe, a vibe change's), the start, the session and
   the pass, and the lane (fx-lane), on any track."
  [item takes-recorded]
  (let [role (case (:type item)
               :fx (if (= :flash (get-in item [:recorded :by])) :flash :vibe)
               :press (#{:flash :vibe} (:role item))
               nil)
        start (clip-start item)
        {:keys [session pass]} (:recorded item)]
    (when (and role start (some? session) (some? pass))
      (when-let [lane (fx-lane item takes-recorded)]
        [role (+ 0.0 (double start)) session pass lane]))))

(defn- takes-recorded [tracks]
  (into {}
        (for [[track-id ts] (takes-by-track tracks)
              take ts
              :when (:recorded take)]
          [[track-id (:id take)] (:recorded take)])))

(defn- grouped
  "ids and every item's id that shares a key-fn key with one of theirs;
   with kinds (a set of item :types), only a key that an item of each kind
   holds forms a group."
  ([ids items key-fn] (grouped ids items key-fn nil))
  ([ids items key-fn kinds]
   (let [keys (into #{} (keep #(when (contains? ids (:id %)) (key-fn %))) items)
         keys (if (and kinds (seq keys))
                (let [held (reduce (fn [m item]
                                     (let [k (key-fn item)]
                                       (if (contains? keys k) (update m k (fnil conj #{}) (:type item)) m)))
                                   {} items)]
                  (into #{} (keep (fn [[k types]] (when (= kinds types) k))) held))
                keys)]
     (if (empty? keys)
       ids
       (into ids (keep #(when (contains? keys (key-fn %)) (:id %))) items)))))

(defn with-partners
  "ids and the id of every top-level item of items in a group with one of
   theirs: a press and the clips it started share a track, a lane, a start,
   a role, a session and a pass, and an edit to one is an edit to all. With
   the show's tracks, an FX item also joins the press that switched its cell
   on (fx-key; its clips come with the press): both on main lanes, or on
   take lanes whose takes carry the same session and pass, so an overdub
   copy never joins (04 §7.8). A group needs both: two FX items that
   merely start together (cut at one pass's start), or two presses on two
   lanes with no FX item, are none.
   Without tracks, no FX item joins a press on a take lane."
  ([items ids] (with-partners items ids nil))
  ([items ids tracks]
   (let [ids (set ids)
         recorded (takes-recorded tracks)
         by-fx #(fx-key % recorded)]
     (-> ids
         (grouped items group-key)
         (grouped items by-fx #{:fx :press})
         (grouped items group-key)))))

(defn- move-clips
  "Move the top-level clips clip-ids by delta beats, or, given start, so
   the anchor starts there: a start comes from what applies when the op
   does, so the same op twice moves them once. A press moves with the
   clips it started (with-partners, Q-T7), and in time an FX item with the
   press that switched its cell on. With :to-track, a leaf, they land on
   that track: on its take :to-take when it has one, else on its main
   lane, with their press-and-clip partners; an FX group's other items
   move in time with them on their own tracks."
  [cue {:keys [clip-ids delta start to-track to-take anchor-id]} snap-opts]
  (let [ids (with-partners (:items cue []) clip-ids (:tracks cue))
        ;; What lands on :to-track: the given items and their press-and-clip
        ;; partners (one track); an FX group's other items, on their own
        ;; tracks, move in time only
        lands (grouped (set clip-ids) (:items cue []) group-key)
        clips (top-level-clips cue ids)]
    (if (empty? clips)
      cue
      (let [earliest (first (clips-span clips))
            ;; Snap where the anchor (the dragged clip; default the earliest)
            ;; lands, then move every clip by the same delta so their offsets
            ;; are kept. The earliest clip stays at >= 0.
            anchor-start (or (some #(when (= anchor-id (:id %)) (double (or (clip-start %) 0.0))) clips)
                             earliest)
            target (snap (if (some? start) (double start) (+ anchor-start (double delta))) snap-opts)
            applied (max (- earliest) (- target anchor-start))
            leaf? (and to-track (contains? (leaf-track-ids (:tracks cue [])) to-track))
            lane (when (and leaf? (some? to-take)
                            (some #(= to-take (:id %)) (:takes (find-track (:tracks cue []) to-track))))
                   to-take)
            land (fn [item]
                   (let [item (assoc item :track-id to-track)]
                     (if lane (assoc item :take-id lane) (dissoc item :take-id))))]
        (update cue :items
                (fn [items]
                  (mapv (fn [item]
                          (if (contains? ids (:id item))
                            (cond-> (move-clip item applied nil)
                              (and leaf? (contains? lands (:id item))) land)
                            item))
                        items)))))))

;; Quantize (plans/2026-12-02-performance-recording/01-quantize.md)

(defn- quantize-item
  "item quantized by opts (quantize/quantize-span on its start and end):
   moved when its start moves, its children with it, and trimmed when its
   end does, so an edge that stays keeps its double. A negative
   :timeline/offset puts where its light starts at start - offset: that
   edge is quantized, and the whole clip moves with it."
  [item {:keys [ends? pass] :as opts}]
  (if (or (= :automation (:type item)) (nil? (clip-start item)))
    item
    (let [start (double (clip-start item))
          end (double (or (clip-end item) (+ start default-clip-length)))
          offset (double (or (:timeline/offset item) 0.0))
          edge (if (neg? offset) (- start offset) start)
          [edge' end'] (quantize/quantize-span [edge end] opts)
          delta (- (double edge') edge)
          moved (if (zero? delta)
                  item
                  (let [m (move-clip item delta nil)
                        target (if (neg? offset) (+ start delta) (double edge'))]
                    (cond-> m (>= target 0.0) (assoc :timeline/start target))))]
      (if (and ends? (not pass) (not= (double end') end))
        (trim-end moved end' nil)
        moved))))

(defn quantize-items
  "Every item of items quantized by opts {:grid beats :amount :starts? :ends?
   :pass}; :automation items as they are."
  [items opts]
  (mapv #(quantize-item % opts) items))

(defn- valid-pass? [{[s e :as span] :span}]
  (and (= 2 (count span)) (number? s) (number? e)
       (Double/isFinite (double s)) (Double/isFinite (double e)) (< (double s) (double e))))

(defn- quantize-clips
  "The :quantize op: the top-level clip-ids and their groups quantized on
   the op's own grid, never the editor's snap. With :pass only starts move,
   at amount 1 (Record Quantization)."
  [cue {:keys [clip-ids grid amount starts? ends? pass]}]
  (let [opts (cond-> {:grid grid
                      :amount (if (number? amount) (-> (double amount) (max 0.0) (min 1.0)) 1.0)
                      :starts? (boolean starts?)
                      :ends? (boolean ends?)}
               pass (assoc :pass pass :amount 1.0 :starts? true :ends? false))]
    (if (or (not (number? grid)) (not (pos? (double grid)))
            (and pass (not (valid-pass? pass)))
            (and (not pass) (not starts?) (not ends?)))
      cue
      (let [ids (with-partners (:items cue []) (set clip-ids) (:tracks cue))]
        (update cue :items
                (fn [items]
                  (mapv #(if (contains? ids (:id %)) (quantize-item % opts) %) (or items []))))))))

(defn- duplicate-clips
  "Copies of the top-level clip-ids and their partners (with-partners),
   right after their span."
  [cue {:keys [clip-ids]}]
  (let [clips (vec (top-level-clips cue (with-partners (:items cue []) clip-ids (:tracks cue))))]
    (if-let [[s e] (clips-span clips)]
      (let [offset (- e s)
            copies (mapv #(move-clip % offset nil) (chains/deep-copy-items clips))]
        (update cue :items (fnil into []) copies))
      cue)))

(defn- mark? [item]
  (contains? takes/mark-types (:type item)))

(defn clip-to
  "item cut to [a b): the part inside, in time, its content in place (the
   offset follows its start), its children's windows as they were; item
   itself when it is inside already. A mark (a press) stays whole when its
   start is inside. nil when nothing, or a piece under min-clip-length, is
   left."
  [item a b]
  (let [a (double a) b (double b)
        s (double (or (clip-start item) 0.0))
        e (double (or (clip-end item) s))]
    (if (mark? item)
      (when (and (<= a s) (< s b)) item)
      (let [s' (max s a) e' (min e b)]
        (cond
          (< (- e' s') min-clip-length) nil
          (and (== s' s) (== e' e)) item
          :else (-> item
                    (assoc :timeline/start s' :timeline/duration (- e' s'))
                    (with-offset (+ (double (or (:timeline/offset item) 0.0)) (- s' s)))))))))

(defn split-clip
  "[left right]: item split at beat at, both halves keeping its content in
   place (clip-to), the right one with fresh ids inside; nil for a mark,
   or when a half would be under min-clip-length."
  [item at]
  (when-not (mark? item)
    (let [s (double (or (clip-start item) 0.0))
          e (double (or (clip-end item) s))
          left (clip-to item s at)
          right (clip-to item at e)]
      (when (and left right (not (identical? left item)) (not (identical? right item)))
        [left (chains/deep-copy-item right)]))))

(defn- touches?
  "Is item in [a b): a mark when its start is, anything else when its
   window meets it."
  [item a b]
  (let [s (double (or (clip-start item) 0.0))
        e (double (or (clip-end item) s))]
    (if (mark? item)
      (and (<= (double a) s) (< s (double b)))
      (and (< s (double b)) (> e (double a))))))

(defn- cut-out
  "The pieces of item outside [a b), in time: the first keeps its id, a
   second (when the cut is inside it) gets fresh ids; none for a mark that
   starts inside, or a sliver under min-clip-length."
  [item a b]
  (cond
    (not (touches? item a b)) [item]
    (mark? item) []
    :else (let [s (double (clip-start item))
                e (double (clip-end item))
                left (when (< s (double a)) (clip-to item s a))
                right (when (> e (double b)) (clip-to item b e))]
            (cond-> []
              left (conj left)
              right (conj (if left (chains/deep-copy-item right) right))))))

(defn- bare
  "x without what a copy may differ in from its source: :id at every
   depth, and at the top its lane, source, timing and live fields. Only
   :id keys are stripped, so this assumes no item refers to an inner id
   of its own elsewhere (deep-copy-item would rename that reference too,
   and it would then differ)."
  [x]
  (walk/postwalk #(if (map? %) (dissoc % :id) %)
                 (dissoc x :take-id :take/source :timeline/start :timeline/duration :timeline/offset
                         :collapsed? :muted?)))

(defn- close? [a b]
  (< (Math/abs (- (double (or a 0.0)) (double (or b 0.0)))) 1e-9))

(defn backed?
  "Is the main-lane copy still its source cut to its own window (C-2)?
   Only then may a replace or a comp remove it without keeping it. Its
   source must still be on its take (takes/copy-source); the two may
   differ in their ids, lane, source and live fields, and in timing by
   1e-9."
  [items copy]
  (boolean
   (when-let [src (takes/copy-source items copy)]
     (when-let [cut (clip-to src (clip-start copy) (clip-end copy))]
       (and (close? (clip-start cut) (clip-start copy))
            (close? (clip-length cut) (clip-length copy))
            (close? (:timeline/offset cut) (:timeline/offset copy))
            (= (bare cut) (bare copy)))))))

(defn- lane-copy
  "A fresh copy of item for take k's lane: no source."
  [item k]
  (-> (chains/deep-copy-item item) (assoc :take-id k) (dissoc :take/source)))

(defn- main-copy
  "A fresh copy of lane item on take k for the main lane, naming it."
  [item k]
  (-> (chains/deep-copy-item item)
      (dissoc :take-id)
      (assoc :take/source {:take-id k :item-id (:id item)})))

(defn- update-takes
  "cue with f applied to leaf track-id's :takes (a vector)."
  [cue track-id f]
  (update cue :tracks update-items-by-id #{track-id} #(assoc % :takes (f (vec (:takes % []))))))

(defn- insert-at [v i x]
  (let [i (-> (long i) (max 0) (min (count v)))]
    (into (conj (subvec v 0 i) x) (subvec v i))))

(defn- take-index [takes take-id]
  (first (keep-indexed #(when (= take-id (:id %2)) %1) takes)))

(defn- lay-down
  "Take k's lane-items laid onto track-id's main lane over pieces (spans):
   first the unbacked main-lane items there that keep? accepts are copied,
   cut to the pieces, into a new Kept take just above k (C-3 step 5); then
   the main lane is cut out of the pieces, and a copy of each lane item's
   part in them goes in, naming it (step 6). before is the cue's items
   before the edit, which say what is backed."
  [cue track-id k pieces lane-items keep? before]
  (let [main? #(and (= track-id (:track-id %)) (nil? (:take-id %)))
        in? (fn [item] (some (fn [[a b]] (touches? item a b)) pieces))
        kept-src (into []
                       (comp (filter #(and (main? %) (in? %) (keep? %) (not (backed? before %))))
                             (mapcat (fn [item] (keep (fn [[a b]] (clip-to item a b)) pieces))))
                       (:items cue []))
        kept-id (when (seq kept-src) (random-uuid))
        kept (mapv #(lane-copy % kept-id) kept-src)
        cut (into []
                  (mapcat (fn [item]
                            (if (main? item)
                              (reduce (fn [pieces' [a b]] (into [] (mapcat #(cut-out % a b)) pieces')) [item] pieces)
                              [item])))
                  (:items cue []))
        copies (into []
                     (comp (mapcat (fn [item] (keep (fn [[a b]] (clip-to item a b)) pieces)))
                           (map #(main-copy % k)))
                     lane-items)]
    (cond-> (assoc cue :items (-> cut (into kept) (into copies)))
      (seq kept) (update-takes track-id
                               (fn [takes]
                                 (insert-at takes (or (take-index takes k) (count takes))
                                            {:id kept-id
                                             :name (takes/next-take-name takes "Kept")
                                             :spans (vec pieces)}))))))

(defn- leaf? [cue track-id]
  (contains? (leaf-track-ids (:tracks cue [])) track-id))

(defn- finite-span [[s e :as span]]
  (when (and (sequential? span) (= 2 (count span))
             (number? s) (number? e) (Double/isFinite (double s)) (Double/isFinite (double e)))
    [(max 0.0 (double s)) (double e)]))

(defn add-take
  "Write a recording pass {:id :name :span [s e] :mode :replace|:overdub
   :items :recorded :quiet} onto leaf track-id as take :id (C-3 of
   docs/RECORDED_SHOWS.md): its items, cut to the span, on the take (a new
   one at the bottom, or the existing take :id, which gains the span); in
   :overdub, copies of the main lane's items there that :quiet (the pass's
   quiet layers, its :tracks aside) let you hear; what the main lane held
   there and no take backs (the quiet ones too, in :overdub) kept first in
   a new Kept take just above it; then the main lane over the span cut out
   and given a copy of each new lane item. cue itself when the track isn't
   a leaf or the span is under min-clip-length. Normalized."
  [cue track-id {:keys [id name span mode items recorded quiet]}]
  (let [[s e :as span] (finite-span span)]
    (if-not (and span (leaf? cue track-id) (>= (- (double e) (double s)) min-clip-length))
      cue
      (let [k (or id (random-uuid))
            before (:items cue [])
            overdub? (= :overdub mode)
            heard-pass (some-> quiet (dissoc :tracks))
            heard? #(takes/plays? % #{} {} heard-pass)
            passed (into []
                         (keep #(clip-to (-> % (assoc :track-id track-id :take-id k) (dissoc :take/source)) s e))
                         items)
            heard (when overdub?
                    (into []
                          (comp (filter #(and (= track-id (:track-id %)) (nil? (:take-id %)) (touches? % s e) (heard? %)))
                                (keep #(clip-to % s e))
                                (map #(lane-copy % k)))
                          before))
            lane-items (into passed heard)
            existing (some #(when (= k (:id %)) %) (:takes (find-track (:tracks cue []) track-id)))
            with-take (-> cue
                          (update-takes track-id
                                        (fn [takes]
                                          (if existing
                                            (mapv #(if (= k (:id %))
                                                     (update % :spans (fn [sp] (takes/merge-spans (conj (vec sp) [s e]))))
                                                     %)
                                                  takes)
                                            (conj takes (cond-> {:id k
                                                                 :name (or name (takes/next-take-name takes "Take"))
                                                                 :spans [[s e]]}
                                                          recorded (assoc :recorded recorded))))))
                          (update :items (fnil into []) lane-items))]
        (normalize-timeline-cue
         (lay-down with-take track-id k [[s e]] lane-items (if overdub? (complement heard?) (constantly true)) before))))))

(defn comp-take
  "Comp take take-id of leaf track-id onto its main lane over range [a b]
   (nil: the whole take), where the take's spans meet it: what the main
   lane held there and no take backs is kept first in a new Kept take just
   above it; then the main lane there is cut out and given a copy of the
   take's items. Normalized; cue itself when the take isn't on the track
   or covers nothing of the range."
  [cue track-id take-id range]
  (let [take (when (leaf? cue track-id)
               (some #(when (= take-id (:id %)) %) (:takes (find-track (:tracks cue []) track-id))))
        pieces (when take
                 (filterv (fn [[a b]] (>= (- (double b) (double a)) min-clip-length))
                          (if range (takes/intersect (:spans take) range) (:spans take))))]
    (if (empty? pieces)
      cue
      (let [before (:items cue [])
            lane-items (filterv #(and (= track-id (:track-id %)) (= take-id (:take-id %))) before)]
        (normalize-timeline-cue (lay-down cue track-id take-id pieces lane-items (constantly true) before))))))

(defn- split-clips
  "The :split-clips op: each top-level clip of clip-ids split at :at."
  [cue {:keys [clip-ids at]} snap-opts]
  (if-not (number? at)
    cue
    (let [ids (set clip-ids)
          at (snap at snap-opts)]
      (update cue :items
              (fn [items]
                (into [] (mapcat #(or (when (contains? ids (:id %)) (split-clip % at)) [%])) (or items [])))))))

(defn- remove-lane-items
  "cue without track-id's lane items on the takes take-ids accepts."
  [cue track-id take-ids]
  (update cue :items (fn [items] (filterv #(not (and (= track-id (:track-id %)) (contains? take-ids (:take-id %)))) (or items [])))))

(defn- take-op
  "The take edits (PR-T §8.11) on leaf track-id; cue itself for a folder,
   an unknown track, or a take that isn't on it."
  [cue {:keys [op track-id take-id] :as o}]
  (let [track (when (leaf? cue track-id) (find-track (:tracks cue []) track-id))
        take (some #(when (= take-id (:id %)) %) (:takes track))]
    (cond
      (nil? track) cue

      (= op :show-takes)
      (cond
        (not (:shown? o)) (update cue :tracks update-items-by-id #{track-id} #(dissoc % :takes-shown?))
        (seq (:takes track)) (update cue :tracks update-items-by-id #{track-id} #(assoc % :takes-shown? true))
        :else cue)

      (= op :delete-takes)
      (if (:unused? o)
        (let [used (takes/used-take-ids (:items cue []) track-id)
              gone (into #{} (comp (map :id) (remove used)) (:takes track))]
          (-> cue
              (update-takes track-id (fn [takes] (filterv #(not (contains? gone (:id %))) takes)))
              (remove-lane-items track-id gone)))
        (if (contains? track :takes)
          (-> cue
              (update :tracks update-items-by-id #{track-id} #(dissoc % :takes))
              (remove-lane-items track-id (into #{} (map :id) (:takes track))))
          cue))

      (and (= op :insert-take) (some? take-id) (nil? take)) cue

      (= op :insert-take)
      (let [new-take {:id (or (:new-take-id o) (random-uuid)) :name (takes/next-take-name (:takes track) "Take") :spans []}]
        (-> cue
            (update-takes track-id (fn [takes]
                                     (insert-at takes
                                                (cond
                                                  take-id (if-let [i (take-index takes take-id)] (inc (long i)) (count takes))
                                                  (number? (:index o)) (:index o)
                                                  :else (count takes))
                                                new-take)))
            (update :tracks update-items-by-id #{track-id} #(assoc % :takes-shown? true))))

      (nil? take) cue

      (= op :rename-take)
      (update-takes cue track-id (fn [takes] (mapv #(if (= take-id (:id %))
                                                  (if (and (string? (:name o)) (not (clojure.string/blank? (:name o)))) (assoc % :name (:name o)) (dissoc % :name))
                                                  %)
                                               takes)))

      (= op :delete-take)
      (-> cue
          (update-takes track-id (fn [takes] (filterv #(not= take-id (:id %)) takes)))
          (remove-lane-items track-id #{take-id}))

      (= op :move-take)
      (if (number? (:to o))
        (update-takes cue track-id (fn [takes]
                                 (let [rest (filterv #(not= take-id (:id %)) takes)]
                                   (insert-at rest (:to o) take))))
        cue)

      (= op :duplicate-take)
      (let [k (or (:new-take-id o) (random-uuid))
            copies (into []
                         (comp (filter #(and (= track-id (:track-id %)) (= take-id (:take-id %))))
                               (map #(lane-copy % k)))
                         (:items cue []))]
        (-> cue
            (update-takes track-id (fn [takes]
                                     (insert-at takes (inc (long (take-index takes take-id)))
                                                {:id k :name (takes/next-take-name takes "Take") :spans (:spans take [])})))
            (update :items (fnil into []) copies)))

      :else cue)))

(defn- delete-tracks [cue {:keys [track-ids]}]
  (let [tracks (:tracks cue [])
        roots (keep #(find-track tracks %) track-ids)
        removed (into #{} (mapcat #(cons (:id %) (descendant-ids %))) roots)
        removed-leaves (into #{} (filter #(contains? removed %)) (leaf-track-ids tracks))
        clip-ids (into #{} (comp (filter #(contains? removed-leaves (:track-id %))) (map :id))
                       (:items cue []))]
    (if (empty? removed)
      cue
      (-> cue
          (assoc :tracks (remove-ids tracks removed))
          (update :items #(remove-ids (or % []) clip-ids))))))

(defn- add-track [cue {:keys [track-id parent-id name folder? target]}]
  (let [tracks (:tracks cue [])
        leaf-count (count (leaf-track-ids tracks))
        base (create-track {:target target
                            :name (or name (if folder?
                                             (str "Folder " (inc (count tracks)))
                                             (str "Track " (inc (count tracks)))))
                            :color (when-not folder? (palette-color leaf-count))})
        track (cond-> (assoc base :id (or track-id (:id base)))
                folder? (assoc :type :group :items []))
        parent (when parent-id (find-track tracks parent-id))]
    (assoc cue :tracks
           (if (and parent (track-group? parent))
             (update-items-by-id tracks #{parent-id} #(update % :items (fnil conj []) track))
             (conj (vec tracks) track)))))

(defn- move-tracks [cue {:keys [track-ids target-id position]}]
  (let [tracks (:tracks cue [])]
    (if (every? #(find-track tracks %) track-ids)
      (assoc cue :tracks (list-helpers/move-items tracks (set track-ids) target-id position))
      cue)))

(defn- set-target
  "The item or track id (at any depth) with target, in normal form; none
   (nil, [], :inherit) removes it, so it inherits."
  [items id target]
  (let [t (when-not (= :inherit target) (targets/normalize-target target))]
    (update-items-by-id items #{id} #(if (some? t) (assoc % :target t) (dissoc % :target)))))

(defn- update-effects
  "Apply f to the :effects vector of the op's target: the clip :clip-id
   (any depth) or, without one, the track or folder :track-id."
  [cue {:keys [clip-id track-id]} f]
  (let [g #(update % :effects (fn [fx] (f (vec (or fx [])))))]
    (cond
      clip-id (update cue :items update-items-by-id #{clip-id} g)
      track-id (update-track cue track-id g)
      :else cue)))

(defn- move-effect
  "Move the top-level effect id to index `to` (clamped)."
  [effects id to]
  (if-let [i (first (keep-indexed #(when (= id (:id %2)) %1) effects))]
    (let [fx (effects i)
          rest (into (subvec effects 0 i) (subvec effects (inc i)))
          to (-> (long to) (max 0) (min (count rest)))]
      (into (conj (subvec rest 0 to) fx) (subvec rest to)))
    effects))

(defn- insert-effect
  "Insert fx at `index` (clamped); without an index, append."
  [effects index fx]
  (if (some? index)
    (let [i (-> (long index) (max 0) (min (count effects)))]
      (into (conj (subvec effects 0 i) fx) (subvec effects i)))
    (conj effects fx)))

(defn- nudge-alignment
  "Move the music under beat 0 by ms: :show/anchor-ms and, when set,
   :timeline/tc-start shift by the same amount, so the slot
   (tc-start - anchor-ms/1000) is kept. The nudge is clamped so neither
   goes below 0; both then move by the clamped amount."
  [cue ms]
  (let [anchor (double (or (:show/anchor-ms cue) 0.0))
        tc (:timeline/tc-start cue)
        floor (cond-> (- anchor) (some? tc) (max (* -1000.0 (double tc))))
        d (max floor (double (or ms 0.0)))]
    (if (zero? d)
      cue
      (cond-> (assoc cue :show/anchor-ms (+ anchor d))
        (some? tc) (assoc :timeline/tc-start (+ (double tc) (/ d 1000.0)))))))

(defn- edit-loop [cue f]
  (update cue :loop #(f (or % {:enabled? false :start 0.0 :duration default-clip-length}))))

(defn- apply-op*
  [cue {:keys [op] :as o} {snap-opts :snap}]
  (case op
    :move-clips (move-clips cue o snap-opts)
    :trim-start (update cue :items update-items-by-id #{(:clip-id o)} #(trim-start % (:to o) snap-opts))
    ;; A :length ends the clip that far from where it starts now, so a
    ;; Length sent with a Start before a render keeps the length typed
    :trim-end (update cue :items update-items-by-id #{(:clip-id o)}
                      #(trim-end % (if-some [length (:length o)]
                                     (+ (double (or (clip-start %) 0.0)) (double length))
                                     (:to o))
                                 snap-opts))
    :delete-clips (update cue :items #(remove-ids (or % []) (with-partners (or % []) (:clip-ids o) (:tracks cue))))
    :duplicate-clips (duplicate-clips cue o)
    :quantize (quantize-clips cue o)
    :add-take (add-take cue (:track-id o) (:take o))
    :split-clips (split-clips cue o snap-opts)
    :comp (comp-take cue (:track-id o) (:take-id o)
                     (when (and (number? (:start o)) (number? (:end o))) [(:start o) (:end o)]))
    (:rename-take :delete-take :delete-takes :move-take :insert-take :duplicate-take :show-takes) (take-op cue o)
    :add-clip (let [track-id (insert-track (:tracks cue []) (:track-id o))
                    clip (-> (cue-chains/create-preset-instance (:preset-id o) {})
                             (assoc :id (or (:clip-id o) (random-uuid))
                                    :track-id track-id)
                             (u/assoc-some :take-id (:take-id o))
                             (assoc :timeline/start (max 0.0 (snap (or (:start o) 0.0) snap-opts))
                                    :timeline/duration (or (:length o) default-clip-length)))]
                (update cue :items (fnil conj []) clip))
    ;; Effect ops target a clip (:clip-id) or a track or folder (:track-id)
    :add-effect (update-effects cue o #(insert-effect % (:index o)
                                                      {:id (or (:effect-instance-id o) (random-uuid))
                                                       :effect-id (:effect-id o)
                                                       :params (or (:params o) {})
                                                       :enabled? true}))
    :remove-effect (update-effects cue o #(remove-ids % #{(:effect-instance-id o)}))
    :set-effect-enabled (update-effects cue o #(update-items-by-id % #{(:effect-instance-id o)}
                                                                 (fn [fx] (assoc fx :enabled? (boolean (:enabled? o))))))
    :move-effect (update-effects cue o #(move-effect % (:effect-instance-id o) (:to o)))
    ;; A move off its lane, as :move-clips with :to-track and no :to-take
    :set-clip-track (if (contains? (leaf-track-ids (:tracks cue [])) (:track-id o))
                      ;; The clip and its press-and-clip partners; an FX group's
                      ;; other items keep their own tracks
                      (let [moved (grouped #{(:clip-id o)} (:items cue []) group-key)]
                        (update cue :items update-items-by-id moved
                                #(-> % (assoc :track-id (:track-id o)) (dissoc :take-id))))
                      cue)
    :set-clip-target (update cue :items set-target (:id o) (:target o))
    :set-track-target (update cue :tracks set-target (:id o) (:target o))
    :add-track (add-track cue o)
    :add-folder (add-track cue (assoc o :folder? true))
    :delete-tracks (delete-tracks cue o)
    :move-tracks (move-tracks cue o)
    :rename-track (update-track cue (:track-id o) #(assoc % :name (:name o)))
    :set-track-color (update-track cue (:track-id o) #(assoc % :color (:color o)))
    :set-track-muted (update-track cue (:track-id o) #(if (:muted? o) (assoc % :muted? true) (dissoc % :muted?)))
    :set-collapsed (update-track cue (:track-id o) #(assoc % :collapsed? (boolean (:collapsed? o))))
    :set-track-input (if (contains? (leaf-track-ids (:tracks cue [])) (:track-id o))
                       (update-track cue (:track-id o) #(if (seq (:roles o))
                                                          (assoc-in % [:record :input] (set (:roles o)))
                                                          (dissoc % :record)))
                       cue)
    :set-loop (edit-loop cue #(merge % (select-keys o [:enabled? :start :duration])))
    :move-loop (edit-loop cue #(move-loop % (:delta o) snap-opts))
    :trim-loop-start (edit-loop cue #(trim-loop-start % (:to o) snap-opts))
    :trim-loop-end (edit-loop cue #(trim-loop-end % (:to o) snap-opts))
    :set-length (if-let [b (:beats o)]
                  (assoc cue :timeline/length (max min-clip-length (snap (double b) snap-opts)))
                  (dissoc cue :timeline/length))
    :set-tempo (if-let [bpm (:bpm o)]
                 (assoc cue :timeline/tempo-bpm (clamp-tempo bpm))
                 (dissoc cue :timeline/tempo-bpm))
    :set-tc-start (assoc cue :timeline/tc-start (max 0.0 (double (or (:seconds o) 0.0))))
    :set-tc-fps (if (some #(== % (double (:fps o 0))) [24 25 29.97 30])
                  (assoc cue :timeline/tc-fps (:fps o))
                  cue)
    :set-chase (if (#{:mtc :djlink} (:source o))
                 (assoc cue :timeline/chase (:source o))
                 (dissoc cue :timeline/chase))
    :nudge-alignment (nudge-alignment cue (:ms o))
    ;; The show's own target, already in normal form; none clears it
    :set-cue-target (if-let [t (:target o)] (assoc cue :target t) (dissoc cue :target))
    cue))

(def op-types
  "Every op apply-op knows."
  #{:move-clips :trim-start :trim-end :delete-clips :duplicate-clips :add-clip
    :add-effect :remove-effect :set-clip-track :set-clip-target :set-track-target :add-track
    :add-folder :delete-tracks :move-tracks :rename-track :set-track-color
    :set-track-muted :set-collapsed :set-loop :move-loop :trim-loop-start
    :trim-loop-end :set-length :set-tempo :set-tc-start :set-tc-fps
    :set-chase :set-effect-enabled :move-effect :nudge-alignment :set-cue-target
    :quantize
    :add-take :split-clips :comp :rename-take :delete-take :delete-takes :move-take :insert-take
    :duplicate-take :show-takes :set-track-input})

(defn- within-end
  "loop ending no later than end, which is at least min-clip-length: its
   start kept and its end at end when that leaves min-clip-length of it,
   unless moved? (its length kept, it slides back to end at end); else it
   slides back, at most end long."
  [{:keys [start duration] :as lp} end moved?]
  (let [start (double start)
        duration (double duration)]
    (if (and (not moved?) (>= (- end start) min-clip-length))
      (assoc lp :duration (- end start))
      (assoc lp :start (max 0.0 (- end duration)) :duration (min duration end)))))

(defn loop-inside
  "Returns cue with its switched-on loop kept inside the show, or cue
   itself when the loop needs no change. was is the same timeline before
   the edit that made cue (nil for a new one); comparing the two tells a
   show made shorter from an edited loop:
   - The show got shorter and its loop wasn't touched: a loop that passes
     the new end ends there, unless less than min-clip-length of it would
     be left (its start at or past the end, say); then it is switched off
     where it is. Lengthening the show again brings neither back; Undo
     does.
   - The loop was edited (switched on, dragged, trimmed, set): it ends at
     the show's end. A drag stops there, its length kept; otherwise its
     start is kept when there is room for the shortest loop, and it slides
     back when there isn't.
   - A switched-on loop past the end that no edit touched (an old file's)
     comes inside the same way at the show's next edit.
   - A show shorter than min-clip-length has room for no loop: one
     switched on is switched off.
   A loop that is switched off may wait past the end until it is switched
   on again."
  [was cue]
  (let [end (double (effective-length cue))
        {:keys [start duration enabled?] :as lp} (:loop cue)
        old (:loop was)]
    (cond
      (not (and (cue-chains/timeline-cue? cue) (some-> (loop-brace cue) second (> end))))
      cue

      (< end min-clip-length)
      (cond-> cue enabled? (assoc-in [:loop :enabled?] false))

      (= lp old)
      (cond
        (< end (double (effective-length was)))
        (if (>= (- end (double start)) min-clip-length)
          (assoc-in cue [:loop :duration] (- end (double start)))
          (cond-> cue enabled? (assoc-in [:loop :enabled?] false)))

        enabled? (assoc cue :loop (within-end lp end false))
        :else cue)

      :else
      (assoc cue :loop (within-end lp end (and (some? old)
                                               (= (double duration) (double (:duration old default-clip-length)))
                                               (not= (double start) (double (:start old 0.0)))))))))

(defn loops-inside
  "loop-inside over a {key -> cue} map an edit changed, each cue not
   identical? to old's at its key (nil for a new one); new itself when no
   loop changes."
  [old new]
  (if-not (map? new)
    new
    (reduce-kv (fn [acc k cue]
                 (let [was (get old k)]
                   (if (identical? cue was)
                     acc
                     (let [cue' (loop-inside was cue)]
                       (if (identical? cue' cue) acc (assoc acc k cue'))))))
               new
               new)))

(def ^:private timing-keys
  "The keys an op gives a time, a length or a tempo in (and :move-effect its
   index, :to): each must be nil or a number (finite-numbers?). A new op's
   timing key goes here, so text there is refused too. Only an op's
   top-level values are checked: a timing number nested deeper needs the
   op's own check, as :quantize's :pass :span has (valid-pass?) and
   :add-take's :take :span (finite-span)."
  [:beats :bpm :delta :to :start :duration :length :seconds :ms])

(defn- finite-numbers?
  "Is every number at op's top level finite, and each of its timing-keys
   nil or a number? A NaN or an infinity under any key, :index or :fps as
   well as the timing-keys (and the times the performance-recording
   plan's ops keep under keys of their own, :split-clips :at, :comp :end
   and :quantize :grid), or text where a time belongs, would go into the
   show as it is, or throw. No op has a non-finite number for a reason."
  [op]
  (and (every? (fn [v] (or (not (number? v)) (Double/isFinite (double v)))) (vals op))
       (every? (fn [k] (let [v (get op k)] (or (nil? v) (number? v)))) timing-keys)))

(defn apply-op
  "Apply one edit op to a timeline cue chain. Returns the cue normalized
   (normalize-timeline-cue). Unknown ops and unknown ids leave it unchanged,
   and so does an op with a number that isn't finite, or a time, a length
   or a tempo that isn't a number (finite-numbers?), so every timing
   number in a show stays finite.
   opts: {:snap {:enabled? bool :value beats}}; an op with :snap? false
   ignores snapping (e.g. Shift held during a drag)."
  ([cue op] (apply-op cue op nil))
  ([cue op opts]
   (if-not (finite-numbers? op)
     cue
     (let [cue' (apply-op* cue op (cond-> opts (false? (:snap? op)) (dissoc :snap)))]
       ;; Ops that find nothing to change may still rebuild maps; return the
       ;; original so callers can use identical? to detect no-ops
       (if (or (identical? cue' cue) (= cue' cue))
         cue
         (normalize-timeline-cue cue'))))))

(defn- n-clips [n] (if (= 1 n) "Clip" (str n " Clips")))
(defn- n-tracks [n] (if (= 1 n) "Track" (str n " Tracks")))

(defn op-label
  "Undo label for an op, e.g. \"Move Clip\", \"Move 3 Clips\", \"Delete Track\"."
  [{:keys [op clip-ids track-ids to-track to-take delta start pass] :as o}]
  (case op
    :move-clips (if (and to-track (nil? start) (zero? (double (or delta 0.0))))
                  (str "Move " (n-clips (count clip-ids)) (if (some? to-take) " to Take Lane" " to Track"))
                  (str "Move " (n-clips (count clip-ids))))
    :add-take (str "Record " (or (get-in o [:take :name]) "Take"))
    :split-clips (str "Split " (n-clips (count clip-ids)))
    :comp "Comp Take"
    :rename-take "Rename Take"
    :delete-take "Delete Take"
    :delete-takes (if (:unused? o) "Delete Unused Take Lanes" "Delete Take Lanes")
    :move-take "Move Take"
    :insert-take "Insert Take Lane"
    :duplicate-take "Duplicate Take"
    :show-takes "Show Take Lanes"
    (:trim-start :trim-end) "Trim Clip"
    :delete-clips (str "Delete " (n-clips (count clip-ids)))
    :duplicate-clips (str "Duplicate " (n-clips (count clip-ids)))
    :add-clip "Add Clip"
    :quantize (if pass "Record Quantization" (str "Quantize " (n-clips (count clip-ids))))
    :add-effect "Add Effect"
    :remove-effect "Remove Effect"
    :set-effect-enabled "Toggle Effect"
    :move-effect "Move Effect"
    :set-clip-track "Move Clip to Track"
    :set-clip-target "Change Clip Target"
    :set-track-target "Change Track Target"
    :add-track "Add Track"
    :add-folder "Add Folder"
    :delete-tracks (str "Delete " (n-tracks (count track-ids)))
    :move-tracks (str "Move " (n-tracks (count track-ids)))
    :rename-track "Rename Track"
    :set-track-color "Change Track Colour"
    :set-track-muted "Mute Track"
    :set-collapsed "Collapse Folder"
    :set-track-input "Set Track Input"
    (:set-loop :move-loop :trim-loop-start :trim-loop-end) "Edit Loop"
    :set-length "Set Timeline Length"
    :set-tempo "Set Timeline Tempo"
    :set-chase "Set Sync"
    :set-cue-target "Change Show Target"
    (:set-tc-start :set-tc-fps) "Set Timecode"
    :nudge-alignment "Nudge Alignment"
    "Edit Timeline"))
