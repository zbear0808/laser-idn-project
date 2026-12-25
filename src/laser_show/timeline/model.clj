(ns laser-show.timeline.model
  "The timeline document and the owner of its invariants: a cue chain with
   :editor-type :timeline, :items (clips with a finite :timeline/start ≥ 0,
   :timeline/duration ≥ takes/min-clip-length and a leaf :track-id), :tracks
   (tracks and folders) and an optional :loop; every time and tempo finite.
   Pure; requires no views, events or state."
  (:require [clojure.string]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def track-palette
  "Track colours, assigned round-robin to new tracks (clip colour = track colour)."
  ["#4A90D9" "#E67E22" "#9B59B6" "#2EAD8F" "#D9B84A" "#D9577A" "#6C8CD5" "#7CB342"])

(defn palette-color
  "The palette colour for the n-th track."
  [n]
  (nth track-palette (mod (long n) (count track-palette))))

(defn create-track
  "A new track, with a fresh UUID. Without a :target (routing.targets: where
   its clips go) it inherits its folder's, or the cue's; :name defaults to
   \"Track\"; :color is a hex string."
  [{:keys [target name color]}]
  (u/assoc-some
   {:id (random-uuid)
    :type :track
    :name (or name "Track")
    :collapsed? false}
   :target (targets/normalize-target target)
   :color color))

(defn find-track
  "Find a track by its ID recursively in a tracks vector.
   Returns the track map or nil."
  [tracks track-id]
  (when-let [path (chains/find-path-by-id tracks track-id)]
    (get-in (vec tracks) path)))

(defn track-effects?
  "Does any track or folder carry effects?"
  [tracks]
  (some? (some #(or (seq (:effects %)) (track-effects? (:items %))) tracks)))

(declare track-group?)

(defn track-effect-owners
  "{effect-instance-id {:track-id :folder? :effect-id :effect}} of every
   effect on tracks, disabled or in groups: what a :param curve can drive."
  [tracks]
  (letfn [(effects-of [acc owner fxs]
            (reduce (fn [acc fx]
                      (cond
                        (chains/group? fx) (effects-of acc owner (:items fx))
                        (some? (:id fx)) (assoc acc (:id fx) (assoc owner :effect-id (:effect-id fx) :effect fx))
                        :else acc))
                    acc
                    fxs))
          (walk [acc level]
            (reduce (fn [acc t]
                      (let [folder? (track-group? t)
                            acc (effects-of acc {:track-id (:id t) :folder? folder?} (:effects t))]
                        (if folder? (walk acc (:items t [])) acc)))
                    acc
                    level))]
    (walk {} tracks)))

(defn curve-param-spec
  "The automatable spec of param, a :param curve's {:effect :key}, where owners
   says the effect is; nil when it isn't a track's or has no spec."
  [owners {e :effect k :key}]
  (get (effects/automatable-specs (:effect-id (get owners e))) k))

(defn track-group?
  "Returns true if the track is a group/folder."
  [track]
  (or (= (:type track) :group)
      (contains? track :items)))

(defn leaf-track?
  "Returns true if the track is a leaf track (not a group)."
  [track]
  (not (track-group? track)))

(defn curve-track?
  "Is track a curve track, which holds the :param curves of one effect's
   parameter, {:curve-of {:effect :key}} (C-4.2), or the drawn curves of
   a fader, {:curve-of {:slot s}} (C-2), and no clip?"
  [track]
  (some? (:curve-of track)))

(defn first-leaf-track
  "Find the first track that is a leaf (not a group), and not a curve
   track, by traversing the tracks tree recursively (depth-first). Returns
   the track or nil."
  [tracks]
  (some (fn [track]
          (cond
            (track-group? track) (first-leaf-track (:items track []))
            (curve-track? track) nil
            :else track))
        tracks))

(defn- every-track
  [tracks]
  (rest (tree-seq (fn [t] (and (map? t) (track-group? t))) #(:items % []) {:type :group :items tracks})))

(defn clip-track-ids
  "Set of ids of the tracks a clip, a take or a recording pass can go on:
   the leaf tracks that aren't curve tracks (curve-track?)."
  [tracks]
  (into #{}
        (comp (filter #(and (leaf-track? %) (not (curve-track? %)))) (map :id))
        (every-track tracks)))

(defn insert-track
  "The leaf track new content goes to for candidate-id: itself when a leaf,
   a folder's first leaf, else the tree's first leaf (never a curve track)."
  [tracks candidate-id]
  (if-let [candidate (when candidate-id (find-track tracks candidate-id))]
    (if (contains? (clip-track-ids tracks) candidate-id)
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

(defn effective-muted-track-ids
  "Ids of tracks silenced by :muted? or because another existing track is
   soloed (session-only set soloed)."
  [tracks soloed]
  (tracks/effective-muted-track-ids tracks soloed))

(defn- descendant-ids [track]
  (into #{}
        (comp (drop 1) (map :id))
        (tree-seq track-group? #(:items % []) track)))

(def default-clip-length 4.0)

(def conversion-length 16.0)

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
  ^double [beats {:keys [enabled? value]}]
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
                        (update :timeline/start #(+ (double %) (double delta)))))
                    children)))
    item))

(defn move-clip
  "Move a clip by delta beats, keeping its length. The new start is snapped
   and clamped to >= 0; nested children shift by the delta actually applied."
  [item delta snap-opts]
  (let [start (double (clip-start item))
        new-start (max 0.0 (snap (+ start (double delta)) snap-opts))
        applied (- new-start start)]
    (-> item
        (assoc :timeline/start new-start)
        (shift-nested-starts applied))))

(defn trim-start
  "The clip with its left edge at new-start (snapped, clamped to [0, end −
   takes/min-clip-length]), end and content kept: the offset follows the edge. An
   :automation item's start stays at or after its curve's own beat 0."
  [item new-start snap-opts]
  (let [start (double (clip-start item))
        end (double (clip-end item))
        offset (takes/clip-offset item)
        lo (if (= :automation (:type item)) (max 0.0 (- start offset)) 0.0)
        s (-> (snap new-start snap-opts) (max lo) (min (- end takes/min-clip-length)))]
    (-> item
        (assoc :timeline/start s :timeline/duration (- end s))
        (takes/with-offset (+ offset (- s start))))))

(defn trim-end
  "Move the clip's right edge to new-end, keeping its start fixed.
   Length is at least takes/min-clip-length."
  [item new-end snap-opts]
  (let [start (double (clip-start item))
        e (max (+ start takes/min-clip-length) (snap new-end snap-opts))]
    (assoc item :timeline/start start :timeline/duration (- e start))))

(def empty-loop
  "A show's :loop before it has one: off, the length of a new clip from 0."
  {:enabled? false :start 0.0 :duration default-clip-length})

(defn loop-brace
  "The loop's brace of show, [start end], read whether the loop is on or
   off: its :start and :duration finite numbers, the duration positive and
   the end finite too (AGENTS.md, Bad values); nil without one."
  [show]
  (let [{:keys [start duration]} (:loop show)
        s (cue-timing/finite start)
        d (cue-timing/finite duration)]
    (when (and s d (pos? (double d)))
      (let [e (+ (double s) (double d))]
        (when (Double/isFinite e) [(double s) e])))))

(defn loop-of
  "show's loop [start end] while it is on, or nil (loop-brace)."
  [show]
  (when (:enabled? (:loop show))
    (loop-brace show)))

(defn window-beat
  "Where show plays at beats: inside its switched-on loop, beats past its
   end wrap back into it; beats as they are without one. The frames, the
   param index and a card's readout all read the show here."
  ^double [beats show]
  (let [beats (double beats)]
    (if-let [[s e] (loop-of show)]
      (let [s (double s) e (double e)]
        (if (>= beats e) (+ s (u/mod-double (- beats s) (- e s))) beats))
      beats)))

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

(defn- target-name
  [names t]
  (->> (targets/target-refs t)
       (sort-by str)
       (map #(or (get-in names [% :name]) (clojure.core/name %)))
       (clojure.string/join " + ")))

(defn auto-initialize-tracks
  "cue-chain with default :tracks: a \"Default\" folder for the items without a
   target, then a folder and track per distinct item target, named by names
   ({ref {:name}}), and each item on its target's track."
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
  [f coll]
  (let [out (mapv f coll)]
    (if (and (vector? coll) (every? true? (map identical? coll out)))
      coll
      out)))

(defn- timed-children-span
  [group]
  (let [timed (filter #(and (number? (clip-start %)) (number? (clip-length %))) (:items group []))]
    (when (seq timed)
      (let [s (double (apply min (map #(double (clip-start %)) timed)))
            e (double (apply max (map #(double (clip-end %)) timed)))]
        [s (max takes/min-clip-length (- e s))]))))

(defn- normalize-item
  [item leaf-ids default-track-id]
  (let [item (automation/normal-item item)
        start (clip-start item)
        length (clip-length item)
        [span-start span-length] (when (and (nil? start) (nil? length) (chains/group? item))
                                   (timed-children-span item))
        valid-start? (when-let [s (cue-timing/finite start)] (>= (double s) 0.0))
        valid-length? (when-let [l (cue-timing/finite length)] (>= (double l) takes/min-clip-length))]
    (cond-> item
      (not valid-start?) (assoc :timeline/start (if (number? start)
                                                  0.0
                                                  (double (or span-start 0.0))))
      (not valid-length?) (assoc :timeline/duration (if (number? length)
                                                      takes/min-clip-length
                                                      (double (or span-length default-clip-length))))
      (and default-track-id (not (contains? leaf-ids (:track-id item))))
      (assoc :track-id default-track-id))))

(defn- normalize-track-takes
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
         (let [ts (takes/normalize-take-list (:takes t))]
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

(def ^:private ^:const span-tolerance
  1e-9)

(defn- covered? [spans ^double s ^double e]
  (some (fn [[a b]] (and (<= (- (double a) span-tolerance) s) (<= e (+ (double b) span-tolerance)))) spans))

(defn- poking-windows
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

(declare remove-ids)

(defn- drop-orphan-curves
  [cue]
  (let [tracks (:tracks cue [])
        items (:items cue [])
        curves (filter curve-track? (every-track tracks))]
    (if (and (empty? curves) (not-any? automation/param-curve? items))
      cue
      (let [owners (track-effect-owners tracks)
            orphan? (fn [{e :effect s :slot :as param}]
                      (if (some? s)
                        (not (contains? automation/fader-slots s))
                        (let [owner (get owners e)]
                          (or (nil? owner)
                              (and (some? (effects/get-effect (:effect-id owner)))
                                   (nil? (curve-param-spec owners param)))))))
            gone-tracks (into #{} (comp (filter #(orphan? (:curve-of %))) (map :id)) curves)
            gone-items (into #{}
                             (comp (filter #(or (contains? gone-tracks (:track-id %))
                                                (and (automation/param-curve? %) (orphan? (:param %)))))
                                   (map :id))
                             items)]
        (cond-> cue
          (seq gone-tracks) (assoc :tracks (remove-ids tracks gone-tracks))
          (seq gone-items) (assoc :items (remove-ids items gone-items)))))))

(defn normalize-timeline-cue
  "A timeline cue with the invariants enforced: clip timing and tracks,
   takes (C-1, C-2), envelopes and curves in normal form (C-4.5), stale
   overrides and curves gone; others and valid cues identical."
  ([cue-chain] (normalize-timeline-cue cue-chain nil))
  ([cue-chain {:keys [new-track-id]}]
   (if-not (cue-chains/timeline-cue? cue-chain)
     cue-chain
     (let [cue-chain (drop-orphan-curves cue-chain)
           items (:items cue-chain [])
           tracks0 (:tracks cue-chain [])
           tracks1 (mapv-identical automation/normal-item (normalize-track-takes tracks0))
           tracks2 (if (or (empty? items) (first-leaf-track tracks1))
                     tracks1
                     (conj (vec tracks1)
                           (assoc (create-track {:name "Track 1"})
                                  :id (or new-track-id (random-uuid)))))
           leaf-ids (leaf-track-ids tracks2)
           default-id (:id (first-leaf-track tracks2))
           by-track (takes-by-track tracks2)
           take-ids (update-vals by-track #(into #{} (map :id) %))
           items' (mapv-identical #(takes/normalize-take-keys (normalize-item % leaf-ids default-id) take-ids) items)
           tracks3 (if (empty? by-track) tracks2 (widen-spans tracks2 items' by-track))]
       (automation/without-stale-off
        (cond-> cue-chain
          (and (some? (:timeline/length cue-chain)) (nil? (cue-timing/finite (:timeline/length cue-chain))))
          (dissoc :timeline/length)
          (not (identical? tracks0 tracks3)) (assoc :tracks tracks3)
          (not (identical? items items')) (assoc :items items')))))))

(defn- any-takes?
  [tracks]
  (boolean (some #(if (track-group? %) (any-takes? (:items %)) (seq (:takes %))) tracks)))

(defn playing-key
  "{:muted :audition :pass}, what playing-items filters cue's items by; an
   equal key gives an equal result for the same cue."
  [cue {:keys [audition pass soloed]}]
  (let [tracks (:tracks cue)]
    {:muted (effective-muted-track-ids tracks soloed)
     :audition (if (empty? audition) {} (takes/audible (takes-by-track tracks) audition))
     :pass pass}))

(defn playing-items
  "The items of cue that play (C-2): unmuted main lanes, an audible
   audition's take instead, minus what pass quiets; (:items cue) itself when
   nothing is left out."
  [cue {:keys [audition pass soloed]}]
  (let [items (:items cue [])
        tracks (:tracks cue)
        muted (effective-muted-track-ids tracks soloed)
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
  "A plain cue chain (nil for an empty cell) as a timeline cue rendering the
   same: each untimed item a clip over [0, conversion-length) looping;
   timeline cues identical."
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

(defn- spans-end
  ^double [^double m tracks]
  (reduce (fn [^double m t]
            (if (track-group? t)
              (spans-end m (:items t))
              (reduce (fn [^double m take]
                        (reduce (fn [^double m sp]
                                  (if-let [e (cue-timing/finite (nth sp 1 nil))]
                                    (max m (double e))
                                    m))
                                m (:spans take)))
                      m (:takes t))))
          m tracks))

(defn content-end
  "End of the last clip, main lane or take lane, or of any take's span, in
   beats (0 for an empty cue): a show's length counts its takes."
  [cue]
  (spans-end (reduce max 0.0 (keep clip-end (:items cue))) (:tracks cue)))

(defn effective-length
  "Where the timeline ends: :timeline/length when set, else the last clip end."
  [cue]
  (or (:timeline/length cue) (content-end cue)))

(defn- update-items-by-id
  [items ids f]
  (mapv (fn [item]
          (let [item (if (contains? ids (:id item)) (f item) item)]
            (if (seq (:items item))
              (update item :items update-items-by-id ids f)
              item)))
        items))

(defn- remove-ids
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
  [clips]
  (when (seq clips)
    [(apply min (map #(double (clip-start %)) clips))
     (apply max (map #(double (clip-end %)) clips))]))

(defn- group-role
  [item]
  (if (= :press (:type item))
    (:role item)
    (get-in item [:recorded :role])))

(defn- group-key
  [item]
  (when-let [role (group-role item)]
    (when-let [start (clip-start item)]
      [(:track-id item) (:take-id item) (+ 0.0 (double start)) role
       (get-in item [:recorded :session]) (get-in item [:recorded :pass])])))

(defn- fx-lane
  [item takes-recorded]
  (if-let [k (:take-id item)]
    (let [{:keys [session pass]} (get takes-recorded [(:track-id item) k])]
      (when (and (some? session) (some? pass))
        [session pass]))
    :main))

(defn- fx-key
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
  "ids and the ids of every top-level item grouped with one of them: a press
   and the clips it started, and with tracks an FX item and the press that
   switched its cell on. An edit to one is an edit to all."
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
  [cue {:keys [clip-ids delta start to-track to-take anchor-id]} snap-opts]
  (let [ids (with-partners (:items cue []) clip-ids (:tracks cue))
        lands (grouped (set clip-ids) (:items cue []) group-key)
        clips (top-level-clips cue ids)]
    (if (empty? clips)
      cue
      (let [earliest (double (first (clips-span clips)))
            anchor-start (double (or (some #(when (= anchor-id (:id %)) (clip-start %)) clips)
                                     earliest))
            target (snap (if (some? start) (double start) (+ anchor-start (double delta))) snap-opts)
            applied (max (- earliest) (- target anchor-start))
            clip-tracks (clip-track-ids (:tracks cue))
            leaf? (and to-track (contains? clip-tracks to-track)
                       (every? #(contains? clip-tracks (:track-id %)) clips))
            lane (when (and leaf? (some? to-take)
                            (some #(= to-take (:id %)) (:takes (find-track (:tracks cue []) to-track))))
                   to-take)
            land (fn [item]
                   (let [item (assoc item :track-id to-track)]
                     (if lane (assoc item :take-id lane) (dissoc item :take-id))))
            auto-moves (when-not (zero? applied)
                         (into []
                               (keep (fn [item]
                                       (let [tid (:track-id item)
                                             same-track? (or (not (and leaf? (contains? lands (:id item))))
                                                             (and (= to-track tid) (nil? lane)))]
                                         (when (and same-track?
                                                    (nil? (:take-id item))
                                                    (not (contains? takes/no-own-light-types (:type item)))
                                                    (some? (clip-start item))
                                                    (some? (clip-end item)))
                                           [tid (double (clip-start item)) (double (clip-end item))]))))
                               clips))
            cue' (update cue :items
                         (fn [items]
                           (let [moved (mapv (fn [item]
                                               (if (contains? ids (:id item))
                                                 (cond-> (move-clip item applied nil)
                                                   (and leaf? (contains? lands (:id item))) land)
                                                 item))
                                             items)
                                 incoming (filterv #(contains? ids (:id %)) moved)]
                             (region/overwrite-for-items moved incoming))))]
        (if (seq auto-moves)
          (reduce (fn [c [tid s e]]
                    (update c :tracks region/map-track-automation #{tid}
                            #(region/shift-track-pts % s e applied)))
                  cue'
                  auto-moves)
          cue')))))

(defn- quantize-item
  [item {:keys [ends? pass] :as opts}]
  (if (or (= :automation (:type item)) (nil? (clip-start item)))
    item
    (let [start (double (clip-start item))
          end (double (clip-end item))
          offset (takes/clip-offset item)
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

(defn- valid-pass? [{[s e :as span] :span}]
  (let [s (cue-timing/finite s) e (cue-timing/finite e)]
    (and (= 2 (count span)) s e (< (double s) (double e)))))

(defn- quantize-clips
  [cue {:keys [clip-ids grid amount starts? ends? pass]}]
  (let [opts (cond-> {:grid grid
                      :amount (quantize/clamp-amount amount)
                      :starts? (boolean starts?)
                      :ends? (boolean ends?)}
               pass (assoc :pass pass :amount 1.0 :starts? true :ends? false))]
    (if (or (not (cue-timing/positive grid))
            (and pass (not (valid-pass? pass)))
            (and (not pass) (not starts?) (not ends?)))
      cue
      (let [ids (with-partners (:items cue []) (set clip-ids) (:tracks cue))]
        (update cue :items
                (fn [items]
                  (mapv #(if (contains? ids (:id %)) (quantize-item % opts) %) items)))))))

(defn- duplicate-clips
  [cue {:keys [clip-ids]}]
  (let [clips (vec (top-level-clips cue (with-partners (:items cue []) clip-ids (:tracks cue))))]
    (if-let [[s e] (clips-span clips)]
      (let [offset (- (double e) (double s))
            copies (mapv #(move-clip % offset nil) (chains/deep-copy-items clips))]
        (update cue :items (fnil into []) copies))
      cue)))

(defn split-clip
  "[left right]: item split at beat at, both halves keeping its content in
   place (takes/clip-to), the right one with fresh ids inside; nil for a mark,
   or when a half would be under takes/min-clip-length."
  [item at]
  (when-not (takes/mark? item)
    (let [s (double (clip-start item))
          e (double (clip-end item))
          left (takes/clip-to item s at)
          right (takes/clip-to item at e)]
      (when (and left right (not (identical? left item)) (not (identical? right item)))
        [left (chains/deep-copy-item right)]))))

(defn- leaf? [cue track-id]
  (contains? (clip-track-ids (:tracks cue)) track-id))

(defn- edit-takes
  [cue track-id f]
  (if-let [track (when (leaf? cue track-id) (find-track (:tracks cue []) track-id))]
    (let [items (:items cue [])]
      (if-let [{items' :items track' :track} (f items track)]
        (cond-> (update cue :tracks update-items-by-id #{track-id} (constantly track'))
          (not (identical? items' items)) (assoc :items items'))
        cue))
    cue))

(defn- split-clips
  [cue {:keys [clip-ids at]} snap-opts]
  (if-not (number? at)
    cue
    (let [ids (set clip-ids)
          at (snap at snap-opts)]
      (update cue :items
              (fn [items]
                (into [] (mapcat #(or (when (contains? ids (:id %)) (split-clip % at)) [%])) items))))))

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
          (update :items #(remove-ids % clip-ids))))))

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
      (assoc cue :tracks (item-tree/move-items tracks (set track-ids) target-id position))
      cue)))

(defn- set-target
  [items id target]
  (let [t (when-not (= :inherit target) (targets/normalize-target target))]
    (update-items-by-id items #{id} #(if (some? t) (assoc % :target t) (dissoc % :target)))))

(defn- update-effects
  [cue {:keys [clip-id track-id]} f]
  (let [g #(update % :effects (fn [fx] (f (vec fx))))]
    (cond
      clip-id (update cue :items update-items-by-id #{clip-id} g)
      (curve-track? (find-track (:tracks cue) track-id)) cue
      track-id (update-track cue track-id g)
      :else cue)))

(defn- move-effect
  [effects id to]
  (if-let [i (u/index-where #(= id (:id %)) effects)]
    (u/insert-at (u/remove-at effects i) to (effects i))
    effects))

(defn- insert-effect
  [effects index fx]
  (if (some? index)
    (u/insert-at effects index fx)
    (conj effects fx)))

(defn anchor-ms
  "The track time of show's beat 0, in ms: its :show/anchor-ms, or 0.0
   without one or with one that isn't a finite number."
  ^double [show]
  (or (cue-timing/finite (:show/anchor-ms show)) 0.0))

(defn- nudge-alignment
  [cue ms]
  (let [anchor (anchor-ms cue)
        tc (cue-timing/finite (:timeline/tc-start cue))
        floor (cond-> (- anchor) (some? tc) (max (* -1000.0 (double tc))))
        d (max floor (double ms))]
    (if (zero? d)
      cue
      (cond-> (assoc cue :show/anchor-ms (+ anchor d))
        (some? tc) (assoc :timeline/tc-start (+ (double tc) (/ d 1000.0)))))))

(defn- top-level-clip [cue id]
  (u/seek #(= id (:id %)) (:items cue)))

(defn- update-fx-curve
  [fxs effect-instance-id curve-key param-key pts']
  (mapv (fn [fx]
          (if (= effect-instance-id (:id fx))
            (if (empty? pts')
              (let [updated (dissoc (get fx curve-key) param-key)]
                (if (seq updated)
                  (assoc fx curve-key updated)
                  (dissoc fx curve-key)))
              (assoc-in fx [curve-key param-key] pts'))
            fx))
        fxs))

(defn- set-envelope
  [cue {:keys [clip-id effect-instance-id param-key] :as o}]
  (let [{clip :clip fx :effect :as found} (automation/envelope-of cue clip-id effect-instance-id param-key)]
    (if-not found
      cue
      (let [pts (get-in fx [:automation param-key])
            pts' (automation/edit-points pts o (automation/envelope-window clip))]
        (if (identical? pts pts')
          cue
          (-> cue
              (update :items update-items-by-id #{clip-id}
                      #(update % :effects update-fx-curve effect-instance-id :automation param-key pts'))
              (automation/re-enabled effect-instance-id param-key)))))))

(defn- set-curve-points
  [cue {:keys [clip-id] :as o}]
  (let [item (top-level-clip cue clip-id)
        pts (:points item)
        pts' (when (or (automation/param-curve? item) (automation/fader-curve? item))
               (automation/edit-points pts o [0.0 Double/POSITIVE_INFINITY]))]
    (if (or (nil? pts') (identical? pts pts') (empty? pts'))
      cue
      (-> cue
          (update :items update-items-by-id #{clip-id}
                  (fn [it]
                    (assoc it
                           :points pts'
                           :timeline/duration (max (double (:timeline/duration it))
                                                   (- (double (nth (peek pts') 0)) (takes/clip-offset it))))))
          (cond-> (automation/param-curve? item) (automation/re-enabled (get-in item [:param :effect]) (get-in item [:param :key])))))))

(defn- extend-curve
  [cue {:keys [clip-id start end]}]
  (let [item (top-level-clip cue clip-id)]
    (if-not (and (or (automation/param-curve? item) (automation/fader-curve? item))
                 (cue-timing/finite start) (cue-timing/finite end) (< (double start) (double end)))
      cue
      (let [s0 (takes/start-of item)
            e0 (takes/end-of item)
            s (min s0 (double start))
            e (max e0 (double end))]
        (if (and (== s s0) (== e e0))
          cue
          (update cue :items update-items-by-id #{clip-id}
                  (fn [it]
                    (if (< s s0)
                      (let [shift (- (takes/origin it) s)]
                        (-> it
                            (assoc :timeline/start s :timeline/duration (- e s)
                                   :points (mapv #(assoc % 0 (+ (double (nth % 0)) shift)) (:points it)))
                            (dissoc :timeline/offset)))
                      (assoc it :timeline/duration (- e s0))))))))))

(defn- set-track-envelope
  [cue {:keys [track-id effect-instance-id param-key] :as o}]
  (let [{fx :effect :as found} (automation/track-envelope-of cue track-id effect-instance-id param-key)]
    (if-not found
      cue
      (let [pts (get-in fx [:automation param-key] [])
            pts' (automation/edit-points pts o [0.0 Double/POSITIVE_INFINITY])]
        (if (identical? pts pts')
          cue
          (-> cue
              (update-track track-id #(update % :effects update-fx-curve effect-instance-id :automation param-key pts'))
              (automation/re-enabled effect-instance-id param-key)))))))

(defn- set-clip-modulation
  [cue {:keys [clip-id effect-instance-id param-key] :as o}]
  (let [{clip :clip fx :effect :as found} (automation/envelope-of cue clip-id effect-instance-id param-key)]
    (if-not found
      cue
      (let [pts (get-in fx [:modulation param-key] [])
            pts' (automation/edit-points pts o (automation/envelope-window clip))]
        (if (identical? pts pts')
          cue
          (update cue :items update-items-by-id #{clip-id}
                  #(update % :effects update-fx-curve effect-instance-id :modulation param-key pts')))))))

(defn- edit-automation
  [cue {:keys [edits]}]
  (if (and (sequential? edits) (every? #(contains? #{:set-envelope :set-track-envelope :set-clip-modulation :set-automation-points} (:op %)) edits))
    (reduce (fn [c e]
              (case (:op e)
                :set-envelope (set-envelope c e)
                :set-track-envelope (set-track-envelope c e)
                :set-clip-modulation (set-clip-modulation c e)
                :set-automation-points (set-curve-points c e)))
            cue
            edits)
    cue))

(def ^:private ^:const min-curve-length
  16.0)

(defn curve-track-of
  "The curve track of cue whose :curve-of is curve-of ({:effect :key}, or
   a fader's {:slot}), in folders too, or nil."
  [cue curve-of]
  (u/seek #(= curve-of (:curve-of %)) (every-track (:tracks cue))))

(defn- with-curve-track
  [cue track-id curve-of after-id item]
  (let [reused (:id (curve-track-of cue curve-of))
        track-id (or reused track-id)
        length (max min-curve-length (double (effective-length cue)))]
    (-> (if reused
          cue
          (-> (add-track cue {:track-id track-id :name (:name item)})
              (update-track track-id #(assoc % :curve-of curve-of))
              (update :tracks item-tree/move-items #{track-id} after-id :after)))
        (update :items (fnil conj [])
                (assoc item :track-id track-id :timeline/start 0.0 :timeline/duration length)))))

(defn- add-param-curve
  [cue {:keys [owner-id effect-instance-id param-key value track-id clip-id]}]
  (let [owners (track-effect-owners (:tracks cue))
        owner (get owners effect-instance-id)
        param {:effect effect-instance-id :key param-key}
        spec (curve-param-spec owners param)]
    (if (or (nil? spec) (not= owner-id (:track-id owner)) (nil? (cue-timing/finite value))
            (nil? track-id) (nil? clip-id) (some #(= param (:param %)) (:items cue)))
      cue
      (let [name (automation/curve-name (:name (effects/get-effect (:effect-id owner))) (:label spec))]
        (with-curve-track cue track-id param owner-id
          {:id clip-id :type :automation :name name :param param
           :points [[0.0 (curves/unscaled value spec)]]})))))

(defn- add-fader-curve
  [cue {:keys [track-id slot] :as o}]
  (let [curve-of {:slot slot}
        held (:id (curve-track-of cue curve-of))]
    (if (or (not (contains? automation/fader-slots slot))
            (not (contains? (clip-track-ids (:tracks cue)) track-id))
            (and held (some #(= held (:track-id %)) (:items cue))))
      cue
      (with-curve-track cue (or (:curve-track-id o) (random-uuid)) curve-of track-id
        {:id (or (:clip-id o) (random-uuid)) :type :automation :name (automation/fader-slots slot) :slot slot
         :points [[0.0 (automation/fader-start slot)]]}))))

(defn- edit-loop [cue f]
  (update cue :loop #(f (or % empty-loop))))

(defn- set-clips-muted
  [cue {:keys [clip-ids muted?]}]
  (let [ids (set clip-ids)]
    (if (empty? ids)
      cue
      (update cue :items update-items-by-id ids
              #(if muted? (assoc % :muted? true) (dissoc % :muted?))))))

(defn- rename-clip
  [cue {:keys [clip-id name]}]
  (if (and clip-id (top-level-clip cue clip-id))
    (update cue :items update-items-by-id #{clip-id}
            #(if (and (string? name) (not (clojure.string/blank? name)))
               (assoc % :name name)
               (dissoc % :name)))
    cue))

(defn- split-region
  [cue {:keys [regions at]} snap-opts]
  (let [rs (cond
             (seq regions) (filterv region/valid-region? regions)
             (cue-timing/finite at) (let [b (max 0.0 (snap at snap-opts))]
                                      (mapv (fn [t] {:track t :from b :to b}) (region/lane-order (:tracks cue []))))
             :else [])]
    (if (empty? rs)
      cue
      (let [rs (mapv (fn [{:keys [from to] :as r}]
                       (let [s (max 0.0 (snap from snap-opts))
                             e (max s (snap to snap-opts))]
                         (assoc r :from s :to e)))
                     rs)]
        (region/slice cue rs)))))

(defn- clear-region
  [cue {:keys [regions]}]
  (region/clear cue regions))

(defn- paste-region
  [cue {:keys [clip at track-id]} snap-opts]
  (if-not (and (region/valid-clipboard-region? clip) (cue-timing/finite at))
    cue
    (region/paste cue clip (max 0.0 (snap at snap-opts)) track-id)))

(defn- duplicate-region
  [cue {:keys [regions]}]
  (region/duplicate cue regions))

(defn- move-region
  [cue {:keys [regions delta to-track to-take]} snap-opts]
  (if-not (cue-timing/finite delta)
    cue
    (let [span (region/region-span regions)]
      (if-not span
        cue
        (let [s (double (first span))
              target (max 0.0 (snap (+ s (double delta)) snap-opts))
              d (- target s)]
          (region/move cue regions d to-track to-take))))))

(defn- group-at-level
  [level ids folder-id name all-tracks]
  (let [targets (filterv #(contains? ids (:id %)) level)]
    (if (seq targets)
      (let [fid (or folder-id (random-uuid))
            folder (assoc (create-track {:name (or name (str "Group " (inc (count (filter track-group? all-tracks)))))})
                          :id fid :type :group :collapsed? false :items targets)
            placed? (volatile! false)]
        (into []
              (keep (fn [t]
                      (if (contains? ids (:id t))
                        (when-not @placed?
                          (vreset! placed? true)
                          folder)
                        t)))
              level))
      (mapv (fn [t]
              (if (track-group? t)
                (update t :items #(group-at-level % ids folder-id name all-tracks))
                t))
            level))))

(defn- group-tracks
  [cue {:keys [track-ids folder-id name]}]
  (let [ids (set track-ids)
        tracks (:tracks cue [])]
    (if (empty? ids)
      cue
      (let [tracks' (group-at-level tracks ids folder-id name (every-track tracks))]
        (if (= tracks tracks') cue (assoc cue :tracks tracks'))))))

(defn- ungroup-at-level
  [level track-id]
  (into []
        (mapcat (fn [t]
                  (cond
                    (and (= track-id (:id t)) (track-group? t))
                    (:items t [])

                    (track-group? t)
                    [(update t :items ungroup-at-level track-id)]

                    :else [t])))
        level))

(defn- ungroup-track
  [cue {:keys [track-id]}]
  (let [tracks (:tracks cue [])
        tracks' (ungroup-at-level tracks track-id)]
    (if (= tracks tracks') cue (assoc cue :tracks tracks'))))

(defn- apply-op*
  [cue {:keys [op] :as o} {snap-opts :snap}]
  (case op
    :group-tracks (group-tracks cue o)
    :ungroup-track (ungroup-track cue o)
    :move-clips (move-clips cue o snap-opts)
    :trim-start (update cue :items update-items-by-id #{(:clip-id o)} #(trim-start % (:to o) snap-opts))
    :trim-end (update cue :items update-items-by-id #{(:clip-id o)}
                      #(trim-end % (if-some [length (:length o)]
                                     (+ (double (clip-start %)) (double length))
                                     (:to o))
                                 snap-opts))
    :delete-clips (update cue :items #(remove-ids % (with-partners % (:clip-ids o) (:tracks cue))))
    :duplicate-clips (duplicate-clips cue o)
    :split-region (split-region cue o snap-opts)
    :clear-region (clear-region cue o)
    :paste-region (paste-region cue o snap-opts)
    :duplicate-region (duplicate-region cue o)
    :move-region (move-region cue o snap-opts)
    :set-clips-muted (set-clips-muted cue o)
    :rename-clip (rename-clip cue o)
    :insert-silence (region/insert-silence cue (:at o) (:duration o))
    :delete-time (region/delete-time cue (:from o) (:to o))
    :paste-time (region/paste-time cue (:clip o) (:at o))
    :duplicate-time (region/duplicate-time cue (:from o) (:to o))
    :consolidate (region/consolidate cue (:regions o))
    :quantize (quantize-clips cue o)
    :add-take (edit-takes cue (:track-id o) #(takes/add-take %1 %2 (:take o)))
    :split-clips (split-clips cue o snap-opts)
    :comp (edit-takes cue (:track-id o)
                      #(takes/comp-take %1 %2 (:take-id o)
                                        (when (and (number? (:start o)) (number? (:end o))) [(:start o) (:end o)])))
    (:rename-take :delete-take :delete-takes :move-take :insert-take :duplicate-take :show-takes)
    (edit-takes cue (:track-id o) #(takes/take-op %1 %2 o))
    :add-clip (let [track-id (insert-track (:tracks cue []) (:track-id o))
                    clip (-> (cue-chains/create-preset-instance (:preset-id o) {:params (:params o)})
                             (assoc :id (or (:clip-id o) (random-uuid))
                                    :track-id track-id)
                             (u/assoc-some :take-id (:take-id o))
                             (assoc :timeline/start (max 0.0 (snap (or (:start o) 0.0) snap-opts))
                                    :timeline/duration (or (:length o) default-clip-length)))]
                (update cue :items #(conj (region/overwrite-for-items (or % []) [clip]) clip)))
    :add-effect (update-effects cue o #(insert-effect % (:index o)
                                                      {:id (or (:effect-instance-id o) (random-uuid))
                                                       :effect-id (:effect-id o)
                                                       :params (or (:params o) {})
                                                       :enabled? true}))
    :remove-effect (update-effects cue o #(remove-ids % #{(:effect-instance-id o)}))
    :set-effect-enabled (update-effects cue o #(update-items-by-id % #{(:effect-instance-id o)}
                                                                 (fn [fx] (assoc fx :enabled? (boolean (:enabled? o))))))
    :move-effect (update-effects cue o #(move-effect % (:effect-instance-id o) (:to o)))
    :set-clip-track (if (let [clip-tracks (clip-track-ids (:tracks cue))]
                          (and (contains? clip-tracks (:track-id o))
                               (contains? clip-tracks (:track-id (top-level-clip cue (:clip-id o))))))
                      (let [moved (grouped #{(:clip-id o)} (:items cue []) group-key)]
                        (update cue :items update-items-by-id moved
                                #(-> % (assoc :track-id (:track-id o)) (dissoc :take-id))))
                      cue)
    :set-clip-target (update cue :items set-target (:id o) (:target o))
    :set-clip-params (if (and (map? (:params o)) (:preset-id (item-tree/find-by-id (:items cue []) (:clip-id o))))
                       (update cue :items update-items-by-id #{(:clip-id o)} #(update % :params merge (:params o)))
                       cue)
    :set-track-target (update cue :tracks set-target (:id o) (:target o))
    :add-track (add-track cue o)
    :add-folder (add-track cue (assoc o :folder? true))
    :delete-tracks (delete-tracks cue o)
    :move-tracks (move-tracks cue o)
    :rename-track (update-track cue (:track-id o) #(assoc % :name (:name o)))
    :set-track-color (update-track cue (:track-id o) #(assoc % :color (:color o)))
    :set-track-muted (update-track cue (:track-id o) #(if (:muted? o) (assoc % :muted? true) (dissoc % :muted?)))
    :set-collapsed (update-track cue (:track-id o) #(assoc % :collapsed? (boolean (:collapsed? o))))
    :set-track-input (if (leaf? cue (:track-id o))
                       (update-track cue (:track-id o) #(if (seq (:roles o))
                                                          (assoc-in % [:record :input] (set (:roles o)))
                                                          (dissoc % :record)))
                       cue)
    :set-loop (edit-loop cue #(merge % (select-keys o [:enabled? :start :duration])))
    :move-loop (edit-loop cue #(move-loop % (:delta o) snap-opts))
    :trim-loop-start (edit-loop cue #(trim-loop-start % (:to o) snap-opts))
    :trim-loop-end (edit-loop cue #(trim-loop-end % (:to o) snap-opts))
    :set-length (if-let [b (:beats o)]
                  (assoc cue :timeline/length (max takes/min-clip-length (snap (double b) snap-opts)))
                  (dissoc cue :timeline/length))
    :set-tempo (if-let [bpm (:bpm o)]
                 (assoc cue :timeline/tempo-bpm (clamp-tempo bpm))
                 (dissoc cue :timeline/tempo-bpm))
    :set-tc-start (assoc cue :timeline/tc-start (max 0.0 (double (:seconds o))))
    :set-tc-fps (if (tc/frame-rate? (:fps o))
                  (assoc cue :timeline/tc-fps (:fps o))
                  cue)
    :set-chase (if (#{:mtc :djlink} (:source o))
                 (assoc cue :timeline/chase (:source o))
                 (dissoc cue :timeline/chase))
    :nudge-alignment (nudge-alignment cue (:ms o))
    :set-cue-target (let [cue (dissoc cue :target-steps)] (if-let [t (:target o)] (assoc cue :target t) (dissoc cue :target)))
    :set-envelope (set-envelope cue o)
    :set-track-envelope (set-track-envelope cue o)
    :set-clip-modulation (set-clip-modulation cue o)
    :set-automation-points (set-curve-points cue o)
    :edit-automation (edit-automation cue o)
    :add-param-curve (add-param-curve cue o)
    :re-enable-automation (automation/re-enabled cue (:effect-instance-id o) (:param-key o))
    :re-enable-all-automation (automation/all-re-enabled cue)
    :add-fader-curve (add-fader-curve cue o)
    :extend-curve (extend-curve cue o)
    cue))

(def op-types
  "Every op apply-op knows."
  #{:move-clips :trim-start :trim-end :delete-clips :duplicate-clips :add-clip
    :split-region :clear-region :paste-region :duplicate-region :move-region
    :set-clips-muted :rename-clip
    :insert-silence :delete-time :paste-time :duplicate-time :consolidate
    :add-effect :remove-effect :set-clip-track :set-clip-target :set-clip-params :set-track-target :add-track
    :add-folder :delete-tracks :move-tracks :rename-track :set-track-color
    :group-tracks :ungroup-track
    :set-track-muted :set-collapsed :set-loop :move-loop :trim-loop-start
    :trim-loop-end :set-length :set-tempo :set-tc-start :set-tc-fps
    :set-chase :set-effect-enabled :move-effect :nudge-alignment :set-cue-target
    :quantize
    :add-take :split-clips :comp :rename-take :delete-take :delete-takes :move-take :insert-take
    :duplicate-take :show-takes :set-track-input
    :set-envelope :set-track-envelope :set-clip-modulation :set-automation-points :edit-automation :add-param-curve :re-enable-automation
    :re-enable-all-automation :add-fader-curve :extend-curve})

(defn- within-end
  [{:keys [start duration] :as lp} end moved?]
  (let [end (double end)
        start (double start)
        duration (double duration)]
    (if (and (not moved?) (>= (- end start) takes/min-clip-length))
      (assoc lp :duration (- end start))
      (assoc lp :start (max 0.0 (- end duration)) :duration (min duration end)))))

(defn loop-inside
  "cue with its switched-on loop inside the show, was the timeline before the
   edit: an untouched loop past a shortened end ends there or switches off,
   an edited one stops at the end; cue itself when nothing changes."
  [was cue]
  (let [end (double (effective-length cue))
        {:keys [start duration enabled?] :as lp} (:loop cue)
        old (:loop was)]
    (cond
      (not (and (cue-chains/timeline-cue? cue) (when-let [[_ loop-end] (loop-brace cue)] (> (double loop-end) end))))
      cue

      (< end takes/min-clip-length)
      (cond-> cue enabled? (assoc-in [:loop :enabled?] false))

      (= lp old)
      (cond
        (< end (double (effective-length was)))
        (if (>= (- end (double start)) takes/min-clip-length)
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
  [:beats :bpm :delta :to :start :duration :length :seconds :ms])

(def ^:private required-numbers
  {:set-tc-start :seconds :nudge-alignment :ms})

(defn- finite-numbers?
  [op]
  (and (every? (fn [v] (or (not (number? v)) (cue-timing/finite v))) (vals op))
       (every? (fn [k] (let [v (get op k)] (or (nil? v) (number? v)))) timing-keys)
       (if-let [k (required-numbers (:op op))] (number? (get op k)) true)))

(defn apply-op
  "A timeline cue after edit op, normalized; an unknown op or id, or a
   number that isn't finite, leaves it unchanged. opts {:snap {:enabled?
   :value}}; an op's :snap? false ignores snapping."
  ([cue op] (apply-op cue op nil))
  ([cue op opts]
   (if-not (finite-numbers? op)
     cue
     (let [cue' (apply-op* cue op (cond-> opts (false? (:snap? op)) (dissoc :snap)))]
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
    :add-take (str "Record " (or (get-in o [:take :name]) takes/take-prefix))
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
    :split-region "Split"
    :clear-region "Delete"
    :paste-region "Paste"
    :duplicate-region "Duplicate"
    :move-region "Move Selection"
    :set-clips-muted (if (:muted? o) "Deactivate Clips" "Activate Clips")
    :rename-clip "Rename Clip"
    :insert-silence "Insert Silence"
    :delete-time "Delete Time"
    :paste-time "Paste Time"
    :duplicate-time "Duplicate Time"
    :consolidate "Consolidate"
    :add-clip "Add Clip"
    :quantize (if pass "Record Quantization" (str "Quantize " (n-clips (count clip-ids))))
    :add-effect "Add Effect"
    :remove-effect "Remove Effect"
    :set-effect-enabled "Toggle Effect"
    :move-effect "Move Effect"
    :set-clip-track "Move Clip to Track"
    :set-clip-target "Change Clip Target"
    :set-clip-params "Edit Clip"
    :set-track-target "Change Track Target"
    :add-track "Add Track"
    :add-folder "Add Folder"
    :group-tracks "Group Tracks"
    :ungroup-track "Ungroup Folder"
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
    (:set-envelope :set-track-envelope :set-clip-modulation :set-automation-points) (case (:edit o)
                                                                                       :add "Add Automation Point"
                                                                                       :move "Move Automation Point"
                                                                                       :remove "Delete Automation Point"
                                                                                       :draw "Draw Automation"
                                                                                       :curve "Curve Automation"
                                                                                       :insert-shape "Insert Shape"
                                                                                       :scale-span "Transform Automation"
                                                                                       :clear "Clear Automation"
                                                                                       :replace (if (empty? (:points o)) "Delete Automation" "Edit Automation")
                                                                                       :move-span "Move Automation"
                                                                                       "Edit Automation")
    :edit-automation (if-let [e (first (:edits o))] (op-label e) "Edit Automation")
    :add-param-curve "Automate Parameter"
    (:re-enable-automation :re-enable-all-automation) "Re-Enable Automation"
    :add-fader-curve "Add Fader Curve"
    :extend-curve "Extend Curve"
    "Edit Timeline"))
