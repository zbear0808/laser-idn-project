(ns laser-show.timeline.region
  "Time-selection region operations on a timeline cue: slice, clear, copy,
   paste, duplicate, move, lane overwrite, time commands and consolidate.
   A region is {:track track-id :from s :to e} (with optional :take take-id). Pure."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const beat-eps 1e-9)

(defn lane-order
  "Top-to-bottom ids of every leaf track that holds clips (not folders or
   curve tracks)."
  [tracks]
  (tracks/lane-order tracks))

(defn- lane-key [item]
  {:track (:track-id item) :take (:take-id item)})

(defn- region-lane-key [{:keys [track take]}]
  {:track track :take take})

(defn- same-lane? [item {:keys [track take]}]
  (and (= (:track-id item) track) (= (:take-id item) take)))

(defn- overlaps-span? [item ^double from ^double to]
  (if (takes/mark? item)
    (let [s (takes/start-of item)] (and (<= from s) (< s to)))
    (and (< (takes/start-of item) to) (> (takes/end-of item) from))))

(defn- split-at-beat [item ^double at]
  (if (takes/mark? item)
    [item]
    (let [s (takes/start-of item)
          e (takes/end-of item)]
      (if (and (< s at) (< at e))
        (let [left (takes/clip-to item s at)
              right (takes/clip-to item at e)]
          (if (and left right (not (identical? left item)) (not (identical? right item)))
            [left (chains/deep-copy-item right)]
            [item]))
        [item]))))

(defn- cut-span-out [item ^double from ^double to]
  (cond
    (not (overlaps-span? item from to)) [item]
    (takes/mark? item) []
    :else
    (let [s (takes/start-of item)
          e (takes/end-of item)
          left (when (< s from) (takes/clip-to item s from))
          right (when (> e to) (takes/clip-to item to e))]
      (cond-> []
        left (conj left)
        right (conj (if left (chains/deep-copy-item right) right))))))

(defn- cut-span-lights [item ^double from ^double to]
  (if (contains? takes/no-own-light-types (:type item))
    [item]
    (cut-span-out item from to)))

(defn- cut-lanes
  [items by-lane skip? cut-fn bounds-fn]
  (into []
        (mapcat (fn [item]
                  (if-let [cuts (when-not (skip? item) (get by-lane (lane-key item)))]
                    (reduce (fn [pieces entry]
                              (let [[s e] (bounds-fn entry)]
                                (into [] (mapcat #(cut-fn % (double s) (double e))) pieces)))
                            [item]
                            cuts)
                    [item])))
        items))

(defn valid-region?
  "Is r a {:track :from :to} map with finite non-negative bounds and from <= to?"
  [{:keys [track from to]}]
  (let [s (cue-timing/finite from)
        e (cue-timing/finite to)]
    (boolean (and (some? track) s e (>= (double s) 0.0) (<= (double s) (double e))))))

(defn- non-empty-region? [r]
  (and (valid-region? r) (< (double (:from r)) (double (:to r)))))

(defn active-time-selection?
  "Is sel a {:from :to :lanes} time selection with non-empty span and lanes?"
  [sel]
  (let [s (cue-timing/finite (:from sel))
        e (cue-timing/finite (:to sel))]
    (boolean (and s e (< (double s) (double e)) (seq (:lanes sel))))))

(defn span-of
  "[from to] for an active time selection, else the bounding span of clips
   in cue matching selection-ids, or nil."
  [cue time-selection selection-ids]
  (cond
    (active-time-selection? time-selection)
    [(double (:from time-selection)) (double (:to time-selection))]

    (seq selection-ids)
    (let [clips (filterv #(contains? selection-ids (:id %)) (:items cue []))]
      (when (seq clips)
        [(reduce min (map takes/start-of clips))
         (reduce max (map takes/end-of clips))]))

    :else nil))

(defn selection->regions
  "Regions for a time selection {:from :to :lanes [{:track :take}]}, keeping
   only lanes whose track is a clip track of cue."
  [cue {:keys [from to lanes]}]
  (let [s (cue-timing/finite from)
        e (cue-timing/finite to)
        valid-tracks (set (lane-order (:tracks cue [])))]
    (if (and s e (<= 0.0 (double s)) (<= (double s) (double e)) (seq lanes))
      (into []
            (comp (filter #(contains? valid-tracks (:track %)))
                  (distinct)
                  (map (fn [{:keys [track take]}]
                         (cond-> {:track track :from (double s) :to (double e)}
                           (some? take) (assoc :take take)))))
            lanes)
      [])))

(defn region-span
  "[min-from max-to] covering all regions, or nil when empty."
  [regions]
  (when-let [rs (seq (filter valid-region? regions))]
    [(reduce min (map #(double (:from %)) rs))
     (reduce max (map #(double (:to %)) rs))]))

(defn- split-item-at-edges [item edges]
  (reduce (fn [pieces at]
            (into [] (mapcat #(split-at-beat % (double at))) pieces))
          [item]
          edges))

(defn slice
  "cue with every item on a region's lane split at both edges (:from and :to).
   Preserves frames identically; marks are never cut."
  [cue regions]
  (let [rs (filterv valid-region? regions)]
    (if (empty? rs)
      cue
      (let [by-lane (reduce (fn [acc {:keys [track take from to]}]
                              (update acc {:track track :take take}
                                      (fnil into (sorted-set)) [(double from) (double to)]))
                            {}
                            rs)
            items (:items cue [])
            items' (into []
                         (mapcat (fn [item]
                                   (if-let [edges (get by-lane (lane-key item))]
                                     (split-item-at-edges item edges)
                                     [item])))
                         items)]
        (if (= items items') cue (assoc cue :items items'))))))

(defn clear
  "cue with every item inside the non-empty regions removed (edge items
   trimmed or split at the region boundaries)."
  [cue regions]
  (let [rs (filterv non-empty-region? regions)]
    (if (empty? rs)
      cue
      (let [items (:items cue [])
            items' (cut-lanes items (group-by region-lane-key rs) (constantly false)
                              cut-span-out (fn [{:keys [from to]}] [from to]))]
        (if (= items items') cue (assoc cue :items items'))))))

(defn items-in-regions
  "Top-level items of cue overlapping any region (point match when from == to)."
  [cue regions]
  (let [rs (filterv valid-region? regions)]
    (if (empty? rs)
      []
      (filterv (fn [item]
                 (some (fn [{:keys [from to] :as r}]
                         (let [s (double from) e (double to)]
                           (and (same-lane? item r)
                                (if (== s e)
                                  (and (<= (takes/start-of item) s) (< s (takes/end-of item)))
                                  (overlaps-span? item s e)))))
                       rs))
               (:items cue [])))))

(defn clip-ids-in-regions
  "Set of top-level item ids overlapping any region."
  [cue regions]
  (into #{} (map :id) (items-in-regions cue regions)))

(defn selection-for-clips
  "A time selection {:from :to :lanes} spanning clips (top-level items), or nil."
  [clips]
  (when (seq clips)
    (let [s (reduce min (map takes/start-of clips))
          e (reduce max (map takes/end-of clips))
          lanes (vec (distinct (map lane-key clips)))]
      {:from s :to e :lanes lanes})))

(defn- shift-nested
  [items ^double delta]
  (mapv (fn [c]
          (let [s (cue-timing/finite (:timeline/start c))
                c (cond-> c
                    s (assoc :timeline/start (+ (double s) delta)))]
            (cond-> c
              (seq (:items c)) (update :items shift-nested delta))))
        items))

(defn- shift-item [item ^double delta]
  (let [start (takes/start-of item)
        new-start (max 0.0 (+ start delta))
        applied (- new-start start)]
    (cond-> (assoc item :timeline/start new-start)
      (and (seq (:items item)) (not (zero? applied)))
      (update :items shift-nested applied))))

(defn overwrite-for-items
  "items with any main-lane light clips covered by incoming main-lane clips
   (different ids, same track, non-no-own-light-types) trimmed or split out of
   the way. Take-lane items are never overwritten."
  [items incoming]
  (let [lights (filterv #(and (nil? (:take-id %))
                              (not (contains? takes/no-own-light-types (:type %)))
                              (some? (cue-timing/finite (:timeline/start %)))
                              (some? (cue-timing/finite (:timeline/duration %))))
                        incoming)]
    (if (empty? lights)
      items
      (let [incoming-ids (into #{} (map :id) lights)]
        (cut-lanes items (group-by lane-key lights)
                   #(or (some? (:take-id %))
                        (contains? incoming-ids (:id %))
                        (contains? takes/no-own-light-types (:type %)))
                   cut-span-lights
                   (fn [it] [(takes/start-of it) (takes/end-of it)]))))))

(defn copy
  "A region clipboard map {:length l :rows [{:row n :track t :take k :items [...]}]}
   with item times relative to the selection's start; nil when regions are empty."
  [cue regions]
  (let [rs (filterv non-empty-region? regions)]
    (when-let [[s e] (region-span rs)]
      (let [s (double s)
            e (double e)
            sliced (slice cue rs)
            order (lane-order (:tracks cue []))
            idx-of (into {} (map-indexed (fn [i id] [id i]) order))
            lanes (sort-by (fn [{:keys [track take]}] [(get idx-of track Long/MAX_VALUE) (str take)])
                           (distinct (map region-lane-key rs)))
            by-lane (group-by region-lane-key rs)
            raw-rows (into []
                           (keep (fn [{:keys [track take] :as lk}]
                                   (let [lrs (get by-lane lk)
                                         row-items (into []
                                                         (comp (filter #(and (same-lane? % lk)
                                                                             (some (fn [{:keys [from to]}]
                                                                                     (overlaps-span? % (double from) (double to)))
                                                                                   lrs)))
                                                               (map #(shift-item (chains/deep-copy-item %) (- s))))
                                                         (:items sliced []))]
                                     (when (seq row-items)
                                       (cond-> {:row-idx (long (get idx-of track 0))
                                                :track track
                                                :items row-items}
                                         (some? take) (assoc :take take))))))
                           lanes)]
        (when (seq raw-rows)
          (let [base-idx (long (:row-idx (first raw-rows)))
                rows (mapv #(-> %
                                (assoc :row (- (long (:row-idx %)) base-idx))
                                (dissoc :row-idx))
                           raw-rows)]
            {:length (- e s)
             :rows rows}))))))

(defn- destination-track [order anchor-track ^long row-offset]
  (when-let [start-idx (u/index-where #(= anchor-track %) order)]
    (let [dest-idx (+ (long start-idx) row-offset)]
      (when (and (>= dest-idx 0) (< dest-idx (count order)))
        (nth order dest-idx)))))

(defn paste-result
  "{:cue :pasted-ids :lanes :from :to} after pasting region clip at beat at
   starting on track-id (or the clip's own row tracks when track-id is nil),
   overwriting covered light clips on each destination lane."
  [cue {:keys [length rows]} at track-id]
  (let [at (max 0.0 (double (or (cue-timing/finite at) 0.0)))
        len (max 0.0 (double (or (cue-timing/finite length) 0.0)))
        order (lane-order (:tracks cue []))
        valid-tracks (set order)
        anchor (if (contains? valid-tracks track-id) track-id (first order))]
    (if (or (empty? rows) (nil? anchor))
      {:cue cue :pasted-ids #{} :lanes [] :from at :to (+ at len)}
      (let [placed (for [{:keys [row take items]} rows
                         :let [dest (destination-track order anchor (long row))]
                         :when (some? dest)
                         item items]
                     (-> (chains/deep-copy-item item)
                         (shift-item at)
                         (assoc :track-id dest)
                         (cond-> (some? take) (assoc :take-id take)
                                 (nil? take) (dissoc :take-id))))
            placed (vec placed)
            lanes (into [] (distinct) (map lane-key placed))
            cleared (overwrite-for-items (:items cue []) placed)
            cue' (assoc cue :items (into cleared placed))]
        {:cue cue'
         :pasted-ids (into #{} (map :id) placed)
         :lanes lanes
         :from at
         :to (+ at len)}))))

(defn paste
  "cue after pasting region clip at beat at starting on track-id, overwriting
   covered light clips on each destination lane."
  [cue clip at track-id]
  (:cue (paste-result cue clip at track-id)))

(defn duplicate-result
  "{:cue :pasted-ids :selection} duplicating regions immediately after their span,
   overwriting covered light clips."
  [cue regions]
  (if-let [clip (copy cue regions)]
    (let [[_ e] (region-span regions)
          dest-track (:track (first (:rows clip)))
          {:keys [cue pasted-ids lanes from to]} (paste-result cue clip e dest-track)]
      {:cue cue
       :pasted-ids pasted-ids
       :selection {:from from :to to :lanes lanes}})
    {:cue cue :pasted-ids #{} :selection nil}))

(defn duplicate
  "cue with regions duplicated immediately after their span."
  [cue regions]
  (:cue (duplicate-result cue regions)))

(defn- point-at [b v p]
  (if (and (sequential? p) (>= (count p) 3))
    [b v (nth p 2)]
    [b v]))

(defn shift-track-pts
  "pts with points in [from, to) moved by delta beats onto [from+delta, to+delta),
   preserving values just outside both ranges."
  [pts ^double from ^double to ^double delta]
  (if (or (empty? pts) (zero? delta) (>= from to))
    pts
    (let [dst-from (max 0.0 (+ from delta))
          dst-to (max dst-from (+ to delta))
          inside-src? (fn [^double b] (and (<= from b) (< b to)))
          inside-dst? (fn [^double b] (and (<= dst-from b) (< b dst-to)))
          v-from (curves/value-at pts from)
          v-to (curves/value-at pts to)
          v-dst-from (curves/value-at pts dst-from)
          v-dst-to (curves/value-at pts dst-to)
          first-b (double (nth (first pts) 0))
          last-b (double (nth (peek pts) 0))
          kept (into []
                     (remove (fn [p]
                               (let [b (double (nth p 0))]
                                 (or (inside-src? b) (inside-dst? b)))))
                     pts)
          moved (into []
                      (comp (filter #(inside-src? (double (nth % 0))))
                            (map (fn [p]
                                   (point-at (max 0.0 (+ (double (nth p 0)) delta))
                                             (nth p 1)
                                             p))))
                      pts)
          anchors (cond-> []
                    (< first-b from) (conj [from v-from])
                    (and (> last-b to) (not (inside-dst? to))) (conj [to v-to])
                    (and (< first-b dst-from) (not (inside-src? dst-from))) (conj [dst-from v-dst-from])
                    (and (> last-b dst-to) (not (inside-src? dst-to))) (conj [dst-to v-dst-to]))
          merged (into (into kept moved) anchors)]
      (vec (sort-by #(double (nth % 0)) merged)))))

(defn- clear-track-pts
  [pts ^double from ^double to]
  (if (or (empty? pts) (>= from to))
    pts
    (let [v-from (curves/value-at pts from)
          v-to (curves/value-at pts to)
          first-b (double (nth (first pts) 0))
          last-b (double (nth (peek pts) 0))
          kept (filterv (fn [p]
                          (let [b (double (nth p 0))]
                            (or (< b from) (>= b to))))
                        pts)
          anchors (cond-> []
                    (< first-b from) (conj [from v-from])
                    (> last-b to) (conj [to v-to]))]
      (vec (sort-by #(double (nth % 0)) (into kept anchors))))))

(defn- shift-all-track-pts-from
  [pts ^double at ^double delta]
  (vec (sort-by #(double (nth % 0))
                (keep (fn [p]
                        (let [b (double (nth p 0))]
                          (if (>= b at)
                            (let [nb (+ b delta)]
                              (when (>= nb at)
                                (point-at nb (nth p 1) p)))
                            p)))
                      pts))))

(defn- update-fx-automation
  [fx f]
  (if (seq (:automation fx))
    (let [env' (reduce-kv (fn [acc k pts]
                            (let [p' (f pts)]
                              (if (empty? p')
                                (dissoc acc k)
                                (assoc acc k p'))))
                          (:automation fx)
                          (:automation fx))]
      (if (seq env')
        (assoc fx :automation env')
        (dissoc fx :automation)))
    fx))

(defn map-track-automation
  "tracks with f applied to every inline :automation envelope on target-ids
   (or every track and folder when target-ids is nil)."
  [tracks target-ids f]
  (let [all? (nil? target-ids)
        targets (when-not all? (set target-ids))]
    (letfn [(walk-fxs [fxs]
              (mapv (fn [fx]
                      (if (chains/group? fx)
                        (update fx :items walk-fxs)
                        (update-fx-automation fx f)))
                    fxs))
            (walk [level]
              (mapv (fn [t]
                      (let [t (if (and (or all? (contains? targets (:id t))) (seq (:effects t)))
                                (update t :effects walk-fxs)
                                t)]
                        (if (tracks/track-group? t)
                          (update t :items walk)
                          t)))
                    level))]
      (walk tracks))))

(defn- shift-loop
  [lp ^double at ^double delta]
  (if (and (map? lp) (cue-timing/finite (:start lp)) (cue-timing/finite (:duration lp)))
    (let [s (double (:start lp))
          e (+ s (double (:duration lp)))]
      (cond
        (>= s at) (assoc lp :start (max at (+ s delta)))
        (> e at) (assoc lp :duration (max takes/min-clip-length (+ (- e s) delta)))
        :else lp))
    lp))

(defn- delete-loop
  [lp ^double from ^double to]
  (if (and (map? lp) (cue-timing/finite (:start lp)) (cue-timing/finite (:duration lp)))
    (let [s (double (:start lp))
          e (+ s (double (:duration lp)))
          dur (- to from)
          s' (double (cond (<= e from) s
                           (>= s to) (- s dur)
                           (>= s from) from
                           :else s))
          e' (double (cond (<= e from) e
                           (>= e to) (- e dur)
                           :else from))]
      (assoc lp :start (max 0.0 s') :duration (max takes/min-clip-length (- e' s'))))
    lp))

(defn move-result
  "{:cue :moved-ids :selection} moving regions' contents by delta beats (and
   optionally onto to-track / to-take), overwriting covered light clips and
   carrying track automation for each lane that stays on its own track."
  [cue regions delta to-track to-take]
  (let [rs (filterv non-empty-region? regions)]
    (if-let [[s _e] (region-span rs)]
      (let [s (double s)
            d (max (- s) (double (or (cue-timing/finite delta) 0.0)))
            clip (copy cue rs)]
        (if-not clip
          {:cue cue :moved-ids #{} :selection nil}
          (let [cleared (clear cue rs)
                src-track (:track (first (:rows clip)))
                dest-track (or to-track src-track)
                single-lane? (= 1 (count (:rows clip)))
                clip' (if (and single-lane? (some? to-track))
                        (update clip :rows (fn [rws]
                                             (mapv #(cond-> (assoc % :row 0)
                                                      (some? to-take) (assoc :take to-take)
                                                      (nil? to-take) (dissoc :take))
                                                   rws)))
                        clip)
                {:keys [cue pasted-ids lanes from to]} (paste-result cleared clip' (+ s d) dest-track)
                moved-tracks (when (and (not (zero? d)) (= src-track dest-track) (nil? to-take))
                               (into [] (comp (filter #(nil? (:take %))) (map :track)) (:rows clip)))
                cue (if (seq moved-tracks)
                      (reduce (fn [c tid]
                                (if-let [r (u/seek #(and (= tid (:track %)) (nil? (:take %))) rs)]
                                  (update c :tracks map-track-automation #{tid}
                                          #(shift-track-pts % (double (:from r)) (double (:to r)) d))
                                  c))
                              cue
                              moved-tracks)
                      cue)]
            {:cue cue
             :moved-ids pasted-ids
             :selection {:from from :to to :lanes lanes}})))
      {:cue cue :moved-ids #{} :selection nil})))

(defn move
  "cue with regions' contents moved by delta beats (and optionally onto to-track / to-take)."
  [cue regions delta to-track to-take]
  (:cue (move-result cue regions delta to-track to-take)))

(defn- all-regions [cue from to]
  (let [s (double from) e (double to)]
    (mapv (fn [t] {:track t :from s :to e}) (lane-order (:tracks cue [])))))

(defn insert-silence
  "cue with duration beats of silence inserted at beat at across every clip
   track, folder/track inline automation, :loop and :timeline/length."
  [cue at duration]
  (let [at (max 0.0 (double (or (cue-timing/finite at) 0.0)))
        dur (max 0.0 (double (or (cue-timing/finite duration) 0.0)))]
    (if (zero? dur)
      cue
      (let [rs (all-regions cue at at)
            sliced (slice cue rs)
            items' (mapv (fn [item]
                           (if (and (cue-timing/finite (:timeline/start item))
                                    (>= (takes/start-of item) (- at beat-eps)))
                             (shift-item item dur)
                             item))
                         (:items sliced []))
            tracks' (map-track-automation (:tracks sliced []) nil
                                          #(shift-all-track-pts-from % at dur))]
        (cond-> (assoc sliced :items items' :tracks tracks')
          (cue-timing/finite (:timeline/length cue)) (update :timeline/length #(+ (double %) dur))
          (map? (:loop cue)) (update :loop shift-loop at dur))))))

(defn delete-time
  "cue with [from to) deleted across every clip track, folder/track inline
   automation, :loop and :timeline/length, pulling everything after to left."
  [cue from to]
  (let [s (max 0.0 (double (or (cue-timing/finite from) 0.0)))
        e (max s (double (or (cue-timing/finite to) s)))
        dur (- e s)]
    (if (zero? dur)
      cue
      (let [rs (all-regions cue s e)
            cleared (clear cue rs)
            items' (mapv (fn [item]
                           (if (and (cue-timing/finite (:timeline/start item))
                                    (>= (takes/start-of item) (- e beat-eps)))
                             (shift-item item (- dur))
                             item))
                         (:items cleared []))
            tracks' (map-track-automation (:tracks cleared []) nil
                                          #(-> %
                                               (clear-track-pts s e)
                                               (shift-all-track-pts-from s (- dur))))]
        (cond-> (assoc cleared :items items' :tracks tracks')
          (cue-timing/finite (:timeline/length cue)) (update :timeline/length #(max 0.0 (- (double %) dur)))
          (map? (:loop cue)) (update :loop delete-loop s e))))))

(defn copy-time
  "Region copy across every clip track over [from to)."
  [cue from to]
  (copy cue (all-regions cue from to)))

(defn paste-time
  "cue with region clip pasted at beat at after inserting its length of silence."
  [cue clip at]
  (let [len (max 0.0 (double (or (cue-timing/finite (:length clip)) 0.0)))
        at (max 0.0 (double (or (cue-timing/finite at) 0.0)))]
    (cond
      (seq (:rows clip))
      (let [anchor (first (lane-order (:tracks cue [])))]
        (-> cue
            (insert-silence at len)
            (paste clip at anchor)))

      (pos? len) (insert-silence cue at len)
      :else cue)))

(defn duplicate-time
  "cue with [from to) duplicated across every clip track, inserting space
   (inserts silence when the span holds no clips)."
  [cue from to]
  (let [s (max 0.0 (double (or (cue-timing/finite from) 0.0)))
        e (max s (double (or (cue-timing/finite to) s)))]
    (if (== s e)
      cue
      (if-let [clip (copy-time cue s e)]
        (paste-time cue clip e)
        (insert-silence cue e (- e s))))))

(defn consolidate
  "cue with each region's overlapping light clips merged into one clip per
   track spanning [from, to) without discarding content or offsets."
  [cue regions]
  (let [rs (filterv non-empty-region? regions)]
    (if (empty? rs)
      cue
      (let [sliced (slice cue rs)]
        (reduce (fn [c r]
                  (let [found (sort-by takes/start-of (items-in-regions c [r]))
                        lights (vec (remove #(contains? takes/no-own-light-types (:type %)) found))]
                    (if (empty? lights)
                      c
                      (let [ids (into #{} (map :id) lights)
                            s (double (:from r))
                            e (double (:to r))
                            merged (if (= 1 (count lights))
                                     (-> (chains/deep-copy-item (first lights))
                                         (assoc :timeline/start s
                                                :timeline/duration (- e s)))
                                     (cond-> {:id (random-uuid)
                                              :type :group
                                              :enabled? true
                                              :track-id (:track r)
                                              :timeline/start s
                                              :timeline/duration (- e s)
                                              :items (mapv #(shift-item (chains/deep-copy-item %) (- s)) lights)}
                                       (some? (:name (first lights))) (assoc :name (:name (first lights)))
                                       (some? (:take r)) (assoc :take-id (:take r))))
                            items' (conj (u/removev #(contains? ids (:id %)) (:items c [])) merged)]
                        (assoc c :items items')))))
                sliced
                rs)))))

(defn valid-clipboard-region?
  "Is r a well-formed region map stored in a :timeline-region clipboard clip?"
  [r]
  (boolean
   (and (map? r)
        (when-let [l (cue-timing/finite (:length r))] (>= (double l) 0.0))
        (vector? (:rows r))
        (every? (fn [row]
                  (and (map? row)
                       (integer? (:row row))
                       (u/maps-or-nil? (:items row))))
                (:rows r)))))
