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
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.envelope-ranges :as envelope-ranges]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.poses :as poses]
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
   its clips go) it inherits its folder's, or the cue's; :color is a
   hex string."
  [{:keys [target name color]}]
  (u/assoc-some
   {:id (random-uuid)
    :type :track
    :name name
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
  (tracks/track-effects? tracks))

(declare track-group?)

(defn track-effect-owners
  "{effect-instance-id {:track-id :folder? :effect-id :effect}} of every
   effect on tracks, disabled or in groups."
  [tracks]
  (tracks/track-effect-owners tracks))

(defn track-group?
  "Returns true if the track is a group/folder."
  [track]
  (or (= (:type track) :group)
      (contains? track :items)))

(defn leaf-track?
  "Returns true if the track is a leaf track (not a group)."
  [track]
  (not (track-group? track)))

(defn first-leaf-track
  "Find the first leaf track (not a group) by traversing the tracks tree
   recursively (depth-first). Returns the track or nil."
  [tracks]
  (tracks/first-leaf-track tracks))

(defn- every-track
  [tracks]
  (tracks/every-track tracks))

(defn clip-track-ids
  "Set of ids of the tracks a clip, a take or a recording pass can go on."
  [tracks]
  (tracks/clip-track-ids tracks))

(defn insert-track
  "The leaf track new content goes to for candidate-id: itself when a leaf,
   a folder's first leaf, else the tree's first leaf."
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
  (tracks/descendant-ids track))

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
   takes/min-clip-length]), end and content kept: the offset follows the edge."
  [item new-start snap-opts]
  (let [start (double (clip-start item))
        end (double (clip-end item))
        offset (takes/clip-offset item)
        s (-> (snap new-start snap-opts) (max 0.0) (min (- end takes/min-clip-length)))]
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

(defn normalize-timeline-cue
  "A timeline cue with the invariants enforced: clip timing and tracks, takes
   (C-1, C-2), automation in normal form (C-4.5), stale overrides and items
   of type :automation gone; others and valid cues identical."
  ([cue-chain] (normalize-timeline-cue cue-chain nil))
  ([cue-chain {:keys [new-track-id]}]
   (if-not (cue-chains/timeline-cue? cue-chain)
     cue-chain
     (let [items0 (:items cue-chain [])
           items (if (some #(= :automation (:type %)) items0) (into [] (remove #(= :automation (:type %))) items0) items0)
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
           tracks3 (if (empty? by-track) tracks2 (widen-spans tracks2 items' by-track))
           master0 (:master cue-chain)
           master' (when (some? master0) (automation/normal-master master0))]
       (automation/without-stale-off
        (cond-> cue-chain
          (and (some? (:timeline/length cue-chain)) (nil? (cue-timing/finite (:timeline/length cue-chain))))
          (dissoc :timeline/length)
          (not (identical? tracks0 tracks3)) (assoc :tracks tracks3)
          (not (identical? items0 items')) (assoc :items items')
          (and (some? master0) (nil? master')) (dissoc :master)
          (and (some? master') (not= master0 master')) (assoc :master master')))))))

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
          cc (if (seq (:tracks cc)) cc (auto-initialize-tracks cc names))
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

(defn- master-end
  ^double [^double m cue]
  (reduce (fn [^double m pts]
            (if-let [e (cue-timing/finite (nth (peek pts) 0 nil))] (max m (double e)) m))
          m (vals (get-in cue [:master :automation]))))

(defn content-end
  "End of the last clip, main lane or take lane, of any take's span, or of
   the Master automation, in beats (0 for an empty cue)."
  [cue]
  (-> (double (reduce max 0.0 (keep clip-end (:items cue))))
      (spans-end (:tracks cue))
      (master-end cue)))

(defn effective-length
  "Where the timeline ends: :timeline/length when set, else content-end."
  [cue]
  (or (:timeline/length cue) (content-end cue)))

(defn whole-loop
  "The loop range that covers all of show, {:start 0.0 :duration beats}; nil when show is
   too short to loop."
  [show]
  (when-let [end (cue-timing/finite (effective-length show))]
    (when (>= (double end) takes/min-clip-length)
      {:start 0.0 :duration (double end)})))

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

(defn- top-level-clip [cue id]
  (u/seek #(= id (:id %)) (:items cue)))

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

(defn- lane-shift
  [cue clip-ids anchor-id to-track]
  (let [order (tracks/lane-order (:tracks cue []))
        lane (zipmap order (range))
        clips (top-level-clips cue clip-ids)
        anchor (or (u/seek #(= anchor-id (:id %)) clips) (first clips))
        lanes (map #(lane (:track-id %)) clips)]
    (if (and (lane to-track) (seq lanes) (every? some? lanes))
      (Math/clamp (- (long (lane to-track)) (long (lane (:track-id anchor))))
                  (- (long (apply min lanes)))
                  (- (dec (count order)) (long (apply max lanes))))
      0)))

(defn- shifted-track
  [tracks track-id shift]
  (let [order (tracks/lane-order tracks)]
    (nth order (+ (long (u/index-where #(= track-id %) order)) (long shift)))))

(defn landing-track
  "The track clip anchor-id lands on when clip-ids are dragged with it onto to-track: every
   clip moves as many tracks down or up, so one at the top or the bottom holds the rest back."
  [cue clip-ids anchor-id to-track]
  (when-let [clip (top-level-clip cue anchor-id)]
    (shifted-track (:tracks cue []) (:track-id clip) (lane-shift cue clip-ids anchor-id to-track))))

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
            shift (if leaf? (lane-shift cue clip-ids anchor-id to-track) 0)
            dest (fn [item]
                   (if (and leaf? (contains? lands (:id item)))
                     (shifted-track (:tracks cue []) (:track-id item) shift)
                     (:track-id item)))
            land (fn [item]
                   (let [to (dest item)
                         item (assoc item :track-id to)]
                     (if (and lane (= to-track to)) (assoc item :take-id lane) (dissoc item :take-id))))
            stretches (when-not (zero? applied)
                         (into []
                               (keep (fn [item]
                                       (let [tid (:track-id item)
                                             same-track? (or (not (and leaf? (contains? lands (:id item))))
                                                             (and (= tid (dest item)) (nil? lane)))]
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
        (if (seq stretches)
          (envelope-ranges/move cue' (update-vals (group-by first stretches) #(mapv (fn [[_ s e]] [s e]) %)) applied)
          cue')))))

(defn- trim-clips
  [cue {:keys [clip-ids anchor-id to]} edge trim snap-opts]
  (if-let [anchor (when (contains? clip-ids anchor-id) (top-level-clip cue anchor-id))]
    (let [by (- (double (edge (trim anchor to snap-opts))) (double (edge anchor)))]
      (update cue :items update-items-by-id clip-ids
              #(if (= anchor-id (:id %))
                 (trim % to snap-opts)
                 (trim % (+ (double (edge %)) by) nil))))
    cue))

(defn- set-lengths
  [cue {:keys [clip-ids length]} snap-opts]
  (update cue :items update-items-by-id clip-ids
          #(trim-end % (+ (double (clip-start %)) (double length)) snap-opts)))

(defn- quantize-item
  [item {:keys [ends? pass] :as opts}]
  (if (nil? (clip-start item))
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

(defn- with-new-track
  [cue new-track? track-id]
  (if new-track? (add-track cue {:track-id track-id}) cue))

(defn- move-clips-op
  [cue {:keys [new-track? to-track] :as o} snap-opts]
  (let [moved (move-clips (with-new-track cue new-track? to-track) o snap-opts)]
    (if (and new-track? (not-any? #(= to-track (:track-id %)) (:items moved)))
      cue
      moved)))

(defn- move-tracks [cue {:keys [track-ids target-id position]}]
  (let [tracks (:tracks cue [])]
    (if (every? #(find-track tracks %) track-ids)
      (assoc cue :tracks (item-tree/move-items tracks (set track-ids) target-id position))
      cue)))

(defn- set-target
  [items ids target]
  (let [t (when-not (= :inherit target) (targets/normalize-target target))]
    (update-items-by-id items ids #(if (some? t) (assoc % :target t) (dissoc % :target)))))

(defn- update-effects
  [cue {:keys [clip-ids track-id]} f]
  (let [g (fn [owner] (update owner :effects #(f (vec %) (:id owner))))]
    (cond
      clip-ids (update cue :items update-items-by-id clip-ids g)
      track-id (update-track cue track-id g)
      :else cue)))

(defn- with-effect-enabled
  [node ids enabled?]
  (cond-> node
    (seq (:effects node)) (update :effects update-items-by-id ids #(assoc % :enabled? enabled?))
    (seq (:items node)) (update :items (partial mapv #(with-effect-enabled % ids enabled?)))))

(defn- set-effect-enabled
  [cue {:keys [clip-ids track-id effect-instance-ids enabled?]}]
  (let [f #(with-effect-enabled % effect-instance-ids (boolean enabled?))]
    (cond
      clip-ids (update cue :items update-items-by-id clip-ids f)
      track-id (update-track cue track-id f)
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

(defn- with-fx-curve
  [node effect-instance-id curve-key param-key pts']
  (automation/map-effects
   (fn [fx]
     (if (not= effect-instance-id (:id fx))
       fx
       (if (seq pts')
         (assoc-in fx [curve-key param-key] pts')
         (let [updated (dissoc (get fx curve-key) param-key)]
           (if (seq updated)
             (assoc fx curve-key updated)
             (dissoc fx curve-key))))))
   node))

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
                      #(with-fx-curve % effect-instance-id :automation param-key pts'))
              (automation/re-enabled effect-instance-id param-key)))))))

(defn- edit-poses
  [cue {:keys [clip-id effect-instance-id] :as o}]
  (let [clip (top-level-clip cue clip-id)
        fx (automation/effect-in clip effect-instance-id)
        fx' (when fx (:effect (poses/edited fx o (automation/envelope-window clip))))]
    (if (or (nil? fx) (= fx fx'))
      cue
      (update cue :items update-items-by-id #{clip-id}
              (partial automation/map-effects #(if (= effect-instance-id (:id %)) fx' %))))))

(defn- split-poses
  [cue {:keys [clip-id effect-instance-id]}]
  (let [clip (top-level-clip cue clip-id)
        end (when clip (second (automation/envelope-window clip)))]
    (if clip
      (update cue :items update-items-by-id #{clip-id}
              (partial automation/map-effects
                       #(if (= effect-instance-id (:id %)) (:effect (keyframe-curves/converted % end nil)) %)))
      cue)))

(defn- set-master-envelope
  [cue {:keys [slot] :as o}]
  (if-not (contains? automation/fader-slots slot)
    cue
    (let [pts (get-in cue [:master :automation slot] [])
          pts' (automation/edit-points pts o [0.0 Double/POSITIVE_INFINITY])]
      (if (identical? pts pts')
        cue
        (if (empty? pts')
          (let [m (dissoc (get-in cue [:master :automation]) slot)]
            (if (seq m)
              (assoc-in cue [:master :automation] m)
              (dissoc cue :master)))
          (assoc-in cue [:master :automation slot] pts'))))))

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
              (update-track track-id #(with-fx-curve % effect-instance-id :automation param-key pts'))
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
                  #(with-fx-curve % effect-instance-id :modulation param-key pts')))))))

(defn- edit-automation
  [cue {:keys [edits]}]
  (if (and (sequential? edits) (every? #(contains? #{:set-envelope :set-track-envelope :set-clip-modulation :set-master-envelope} (:op %)) edits))
    (reduce (fn [c e]
              (case (:op e)
                :set-envelope (set-envelope c e)
                :set-track-envelope (set-track-envelope c e)
                :set-clip-modulation (set-clip-modulation c e)
                :set-master-envelope (set-master-envelope c e)))
            cue
            edits)
    cue))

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

(defn- import-notes
  [cue {:keys [folder-id name tracks]}]
  (let [first-color (count (leaf-track-ids (:tracks cue [])))
        built (u/mapv-indexed
               (fn [i {:keys [notes] :as t}]
                 (let [track (create-track {:name (:name t) :color (palette-color (+ first-color (long i)))})]
                   {:track track
                    :items (mapv #(assoc % :id (random-uuid) :type :note :track-id (:id track)) notes)}))
               tracks)
        folder (assoc (create-track {:name name}) :id folder-id :type :group :items (mapv :track built))]
    (-> cue
        (update :tracks #(conj (vec %) folder))
        (update :items #(into (vec %) (mapcat :items) built)))))

(def ^:private note-place-keys
  [:id :track-id :take-id :timeline/start :timeline/duration :muted?])

(def ^:private clip-own-keys
  (into note-place-keys [:take/source :timeline/offset :enabled? :target :effects :recorded]))

(defn- with-content
  [content item own-keys]
  (merge (chains/deep-copy-item content) (select-keys item own-keys)))

(defn- in-colour-of
  [content item]
  (if (and (interpolation/colour-of (:params content)) (interpolation/colour-of (:params item)))
    (update content :params merge (select-keys (:params item) interpolation/colour-keys))
    content))

(defn- replace-content
  [cue {:keys [contents]}]
  (update cue :items
          (partial mapv (fn [item]
                          (let [content (get contents (:id item))]
                            (if (and content (takes/makes-light? item))
                              (with-content (in-colour-of content item) item clip-own-keys)
                              item))))))

(defn- convert-notes
  [cue {:keys [contents]}]
  (let [converts? #(and (= :note (:type %)) (contains? contents (:id %)))
        items (:items cue [])
        items' (mapv #(if (converts? %) (with-content (get contents (:id %)) % note-place-keys) %) items)
        converted (into #{} (comp (filter converts?) (map :id)) items)]
    (if (empty? converted)
      cue
      (assoc cue :items (region/overwrite-for-items items' (filterv #(contains? converted (:id %)) items'))))))

(defn- apply-op*
  [cue {:keys [op] :as o} {snap-opts :snap}]
  (case op
    :group-tracks (group-tracks cue o)
    :ungroup-track (ungroup-track cue o)
    :move-clips (move-clips-op cue o snap-opts)
    :trim-start (trim-clips cue o clip-start trim-start snap-opts)
    :trim-end (if (:length o)
                (set-lengths cue o snap-opts)
                (trim-clips cue o clip-end trim-end snap-opts))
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
    :paste-time (if (region/valid-clipboard-region? (:clip o))
                  (region/paste-time cue (:clip o) (:at o))
                  cue)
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
    :add-clip (let [cue (with-new-track cue (:new-track? o) (:track-id o))
                    track-id (insert-track (:tracks cue []) (:track-id o))
                    clip (-> (cue-chains/create-preset-instance (:preset-id o) {:params (:params o)})
                             (assoc :id (or (:clip-id o) (random-uuid))
                                    :track-id track-id)
                             (u/assoc-some :take-id (:take-id o))
                             (assoc :timeline/start (max 0.0 (snap (:start o) snap-opts))
                                    :timeline/duration (or (:length o) default-clip-length)))]
                (update cue :items #(conj (region/overwrite-for-items (or % []) [clip]) clip)))
    :import-notes (import-notes cue o)
    :convert-notes (convert-notes cue o)
    :replace-content (replace-content cue o)
    :add-effect (update-effects cue o (fn [effects owner-id]
                                        (insert-effect effects (:index o)
                                                       {:id (or (get (:new-ids o) owner-id) (random-uuid))
                                                        :effect-id (:effect-id o)
                                                        :params (:params o)
                                                        :enabled? true})))
    :remove-effect (update-effects cue o (fn [effects _] (remove-ids effects (:effect-instance-ids o))))
    :set-effect-enabled (set-effect-enabled cue o)
    :move-effect (update-effects cue o (fn [effects _] (move-effect effects (:effect-instance-id o) (:to o))))
    :set-clip-track (if (let [clip-tracks (clip-track-ids (:tracks cue))]
                          (and (contains? clip-tracks (:track-id o))
                               (contains? clip-tracks (:track-id (top-level-clip cue (:clip-id o))))))
                      (let [moved (grouped #{(:clip-id o)} (:items cue []) group-key)]
                        (update cue :items update-items-by-id moved
                                #(-> % (assoc :track-id (:track-id o)) (dissoc :take-id))))
                      cue)
    :set-clip-target (update cue :items set-target (:clip-ids o) (:target o))
    :set-clip-params (if (map? (:params o))
                       (update cue :items update-items-by-id (:clip-ids o)
                               #(cond-> % (:preset-id %) (update :params merge (:params o))))
                       cue)
    :set-track-target (update cue :tracks set-target #{(:id o)} (:target o))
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
    :set-master-envelope (set-master-envelope cue o)
    :edit-automation (edit-automation cue o)
    :edit-poses (edit-poses cue o)
    :split-poses (split-poses cue o)
    :re-enable-automation (automation/re-enabled cue (:effect-instance-id o) (:param-key o))
    :re-enable-all-automation (automation/all-re-enabled cue)
    cue))

(def op-types
  "Every op apply-op knows."
  #{:move-clips :trim-start :trim-end :delete-clips :duplicate-clips :add-clip
    :import-notes :convert-notes :replace-content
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
    :set-envelope :set-track-envelope :set-clip-modulation :set-master-envelope :edit-automation
    :edit-poses :split-poses
    :re-enable-automation :re-enable-all-automation})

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
  [{:keys [op clip-ids track-ids to-track to-take delta start pass new-track?] :as o}]
  (case op
    :move-clips (str "Move " (n-clips (count clip-ids))
                     (cond
                       new-track? " to New Track"
                       (not (and to-track (nil? start) (zero? (double delta)))) nil
                       (some? to-take) " to Take Lane"
                       :else " to Track"))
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
    (:trim-start :trim-end) (str "Trim " (n-clips (count clip-ids)))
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
    :import-notes "Import MIDI Notes"
    :convert-notes "Convert Notes to Clips"
    :replace-content (str "Replace " (n-clips (count (:contents o))))
    :quantize (if pass "Record Quantization" (str "Quantize " (n-clips (count clip-ids))))
    :add-effect (str "Add Effect" (when (next clip-ids) (str " to " (n-clips (count clip-ids)))))
    :remove-effect (str "Remove Effect" (when (next clip-ids) (str " from " (n-clips (count clip-ids)))))
    :set-effect-enabled "Toggle Effect"
    :move-effect "Move Effect"
    :set-clip-track "Move Clip to Track"
    :set-clip-target (if (= 1 (count clip-ids)) "Change Clip Target" (str "Change Target of " (n-clips (count clip-ids))))
    :set-clip-params (str "Edit " (n-clips (count clip-ids)))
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
    (:set-envelope :set-track-envelope :set-clip-modulation :set-master-envelope) (case (:edit o)
                                                                                     :add "Add Automation Point"
                                                                                     :set "Set Automation Point"
                                                                                     :move "Move Automation Point"
                                                                                     :remove "Delete Automation Point"
                                                                                     :draw "Draw Automation"
                                                                                     :curve "Curve Automation"
                                                                                     :shape "Shape Automation"
                                                                                     :insert-shape "Insert Shape"
                                                                                     :scale-span "Transform Automation"
                                                                                     :simplify "Simplify Automation"
                                                                                     :clear "Clear Automation"
                                                                                     :replace (if (empty? (:points o)) "Delete Automation" "Edit Automation")
                                                                                     :move-span "Move Automation"
                                                                                     "Edit Automation")
    :edit-poses (case (:edit o)
                  :add "Add Pose"
                  :move "Move Pose"
                  :delete "Delete Pose"
                  :shape "Shape Poses"
                  :loop "Loop Poses"
                  :paste "Paste Poses"
                  "Edit Poses")
    :split-poses "Split into Curves"
    :edit-automation (if-let [e (first (:edits o))] (op-label e) "Edit Automation")
    (:re-enable-automation :re-enable-all-automation) "Re-Enable Automation"
    "Edit Timeline"))
