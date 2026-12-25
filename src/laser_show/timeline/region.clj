(ns laser-show.timeline.region
  "Time-selection region operations on a timeline cue: slice, clear, copy,
   paste, duplicate, move and lane overwrite. A region is
   {:track track-id :from s :to e} (with optional :take take-id). Pure."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- track-group? [track]
  (or (= (:type track) :group) (contains? track :items)))

(defn- curve-track? [track]
  (some? (:curve-of track)))

(defn lane-order
  "Top-to-bottom ids of every leaf track that holds clips (not folders or
   curve tracks)."
  [tracks]
  (letfn [(walk [acc level]
            (reduce (fn [acc t]
                      (cond
                        (track-group? t) (walk acc (:items t []))
                        (curve-track? t) acc
                        :else (conj acc (:id t))))
                    acc
                    level))]
    (walk [] tracks)))

(defn- lane-key [item]
  {:track (:track-id item) :take (:take-id item)})

(defn- region-lane-key [{:keys [track take]}]
  {:track track :take take})

(defn- same-lane? [item {:keys [track take]}]
  (and (= (:track-id item) track) (= (:take-id item) take)))

(defn- clip-start ^double [item]
  (takes/start-of item))

(defn- clip-end ^double [item]
  (takes/end-of item))

(defn- overlaps-span? [item ^double from ^double to]
  (if (takes/mark? item)
    (let [s (clip-start item)] (and (<= from s) (< s to)))
    (and (< (clip-start item) to) (> (clip-end item) from))))

(defn- split-at-beat [item ^double at]
  (if (takes/mark? item)
    [item]
    (let [s (clip-start item)
          e (clip-end item)]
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
    (let [s (clip-start item)
          e (clip-end item)
          left (when (< s from) (takes/clip-to item s from))
          right (when (> e to) (takes/clip-to item to e))]
      (cond-> []
        left (conj left)
        right (conj (if left (chains/deep-copy-item right) right))))))

(defn- cut-span-lights [item ^double from ^double to]
  (if (contains? takes/no-own-light-types (:type item))
    [item]
    (cut-span-out item from to)))

(defn valid-region?
  "Is r a {:track :from :to} map with finite non-negative bounds and from <= to?"
  [{:keys [track from to]}]
  (let [s (cue-timing/finite from)
        e (cue-timing/finite to)]
    (boolean (and (some? track) s e (>= (double s) 0.0) (<= (double s) (double e))))))

(defn- non-empty-region? [r]
  (and (valid-region? r) (< (double (:from r)) (double (:to r)))))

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
      (let [by-lane (group-by region-lane-key rs)
            items (:items cue [])
            items' (into []
                         (mapcat (fn [item]
                                   (if-let [lrs (get by-lane (lane-key item))]
                                     (reduce (fn [pieces {:keys [from to]}]
                                               (into [] (mapcat #(cut-span-out % (double from) (double to))) pieces))
                                             [item]
                                             lrs)
                                     [item])))
                         items)]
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
                                  (and (<= (clip-start item) s) (< s (clip-end item)))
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
    (let [s (reduce min (map clip-start clips))
          e (reduce max (map clip-end clips))
          lanes (vec (distinct (map lane-key clips)))]
      {:from s :to e :lanes lanes})))

(defn- shift-item [item ^double delta]
  (let [new-start (max 0.0 (+ (clip-start item) delta))
        applied (- new-start (clip-start item))]
    (if (seq (:items item))
      (-> item
          (assoc :timeline/start new-start)
          (update :items (fn [children]
                           (mapv (fn [c]
                                   (cond-> c
                                     (number? (:timeline/start c))
                                     (update :timeline/start #(+ (double %) applied))))
                                 children))))
      (assoc item :timeline/start new-start))))

(defn overwrite-for-items
  "items with any light clips covered by incoming (different ids, same lane,
   non-no-own-light-types) trimmed or split out of the way."
  [items incoming]
  (let [lights (filterv #(and (not (contains? takes/no-own-light-types (:type %)))
                              (number? (:timeline/start %))
                              (number? (:timeline/duration %)))
                        incoming)]
    (if (empty? lights)
      items
      (let [incoming-ids (into #{} (map :id) lights)
            by-lane (group-by lane-key lights)]
        (into []
              (mapcat (fn [item]
                        (if (or (contains? incoming-ids (:id item))
                                (contains? takes/no-own-light-types (:type item)))
                          [item]
                          (if-let [cov (get by-lane (lane-key item))]
                            (reduce (fn [pieces inc-item]
                                      (into [] (mapcat #(cut-span-lights % (clip-start inc-item) (clip-end inc-item))) pieces))
                                    [item]
                                    cov)
                            [item]))))
              items)))))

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
            base-row (or (get idx-of (:track (first lanes))) 0)
            by-lane (group-by region-lane-key rs)
            rows (into []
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
                                   (cond-> {:row (- (long (get idx-of track base-row)) (long base-row))
                                            :track track
                                            :items row-items}
                                     (some? take) (assoc :take take))))))
                       lanes)]
        (when (seq rows)
          {:length (- e s)
           :rows rows})))))

(defn- destination-track [order anchor-track ^long row-offset]
  (let [start-idx (long (or (u/index-where #(= anchor-track %) order) 0))
        dest-idx (+ start-idx row-offset)]
    (when (and (>= dest-idx 0) (< dest-idx (count order)))
      (nth order dest-idx))))

(defn paste-result
  "{:cue :pasted-ids :lanes :from :to} after pasting region clip at beat at
   starting on track-id (or the clip's own row tracks when track-id is nil),
   overwriting covered light clips on each destination lane."
  [cue {:keys [length rows]} at track-id]
  (let [at (max 0.0 (double (or (cue-timing/finite at) 0.0)))
        len (double (or (cue-timing/finite length) 0.0))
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

(defn- shift-track-pts
  [pts ^double from ^double to ^double delta]
  (let [moved (keep (fn [p]
                      (let [b (double (nth p 0))]
                        (cond
                          (and (<= from b) (< b to))
                          (into [(max 0.0 (+ b delta)) (nth p 1)] (subvec (vec p) 2))

                          (and (<= (+ from delta) b) (< b (+ to delta)))
                          nil

                          :else p)))
                    pts)]
    (vec (sort-by #(double (nth % 0)) moved))))

(defn- clear-track-pts
  [pts ^double from ^double to]
  (filterv (fn [p]
             (let [b (double (nth p 0))]
               (or (< b from) (>= b to))))
           pts))

(defn- shift-all-track-pts-from
  [pts ^double at ^double delta]
  (vec (sort-by #(double (nth % 0))
                (keep (fn [p]
                        (let [b (double (nth p 0))]
                          (if (>= b at)
                            (let [nb (+ b delta)]
                              (when (>= nb at)
                                (into [nb (nth p 1)] (subvec (vec p) 2))))
                            p)))
                      pts))))

(defn- map-track-automation
  [tracks target-ids f]
  (let [target-ids (set target-ids)]
    (letfn [(walk [level]
              (mapv (fn [t]
                      (cond
                        (track-group? t)
                        (update t :items walk)

                        (and (contains? target-ids (:id t)) (seq (:effects t)))
                        (update t :effects
                                (fn [fxs]
                                  (mapv (fn [fx]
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
                                        fxs)))

                        :else t))
                    level))]
      (walk tracks))))

(defn move-result
  "{:cue :moved-ids :selection} moving regions' contents by delta beats (and
   optionally onto to-track / to-take), overwriting covered light clips and
   carrying track automation when staying on the same track."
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
                same-track? (and single-lane? (= src-track dest-track) (nil? (:take (first rs))) (nil? to-take))
                clip' (if (and single-lane? (some? to-track))
                        (update clip :rows (fn [rws]
                                             (mapv #(cond-> (assoc % :row 0)
                                                      (some? to-take) (assoc :take to-take)
                                                      (nil? to-take) (dissoc :take))
                                                   rws)))
                        clip)
                {:keys [cue pasted-ids lanes from to]} (paste-result cleared clip' (+ s d) dest-track)
                cue (if (and same-track? (not (zero? d)))
                      (let [{r-from :from r-to :to} (first rs)]
                        (update cue :tracks map-track-automation #{src-track}
                                #(shift-track-pts % (double r-from) (double r-to) d)))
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
   track and its inline track automation, updating :timeline/length if set."
  [cue at duration]
  (let [at (max 0.0 (double (or (cue-timing/finite at) 0.0)))
        dur (max 0.0 (double (or (cue-timing/finite duration) 0.0)))]
    (if (zero? dur)
      cue
      (let [rs (all-regions cue at at)
            sliced (slice cue rs)
            items' (mapv (fn [item]
                           (if (and (number? (:timeline/start item))
                                    (>= (clip-start item) (- at 1e-9)))
                             (shift-item item dur)
                             item))
                         (:items sliced []))
            tracks' (map-track-automation (:tracks sliced [])
                                          (lane-order (:tracks sliced []))
                                          #(shift-all-track-pts-from % at dur))]
        (cond-> (assoc sliced :items items' :tracks tracks')
          (number? (:timeline/length cue)) (update :timeline/length #(+ (double %) dur)))))))

(defn delete-time
  "cue with [from to) deleted across every clip track and its inline track
   automation, pulling everything after to left and updating :timeline/length."
  [cue from to]
  (let [s (max 0.0 (double (or (cue-timing/finite from) 0.0)))
        e (max s (double (or (cue-timing/finite to) s)))
        dur (- e s)]
    (if (zero? dur)
      cue
      (let [rs (all-regions cue s e)
            cleared (clear cue rs)
            items' (mapv (fn [item]
                           (if (and (number? (:timeline/start item))
                                    (>= (clip-start item) (- e 1e-9)))
                             (shift-item item (- dur))
                             item))
                         (:items cleared []))
            tracks' (map-track-automation (:tracks cleared [])
                                          (lane-order (:tracks cleared []))
                                          #(-> %
                                               (clear-track-pts s e)
                                               (shift-all-track-pts-from s (- dur))))]
        (cond-> (assoc cleared :items items' :tracks tracks')
          (number? (:timeline/length cue)) (update :timeline/length #(max 0.0 (- (double %) dur))))))))

(defn copy-time
  "Region copy across every clip track over [from to)."
  [cue from to]
  (copy cue (all-regions cue from to)))

(defn paste-time
  "cue with region clip pasted at beat at after inserting its length of silence."
  [cue clip at]
  (if-not (seq (:rows clip))
    cue
    (let [at (max 0.0 (double (or (cue-timing/finite at) 0.0)))
          len (double (:length clip 0.0))
          anchor (first (lane-order (:tracks cue [])))]
      (-> cue
          (insert-silence at len)
          (paste clip at anchor)))))

(defn duplicate-time
  "cue with [from to) duplicated across every clip track, inserting space."
  [cue from to]
  (if-let [clip (copy-time cue from to)]
    (paste-time cue clip to)
    cue))

(defn consolidate
  "cue with each region's overlapping clips merged into one clip per track
   spanning [from, to) (keeping the earliest clip's content and effects)."
  [cue regions]
  (let [rs (filterv non-empty-region? regions)]
    (if (empty? rs)
      cue
      (let [sliced (slice cue rs)
            by-region (reduce (fn [c r]
                                (let [found (sort-by clip-start (items-in-regions c [r]))
                                      lights (remove #(contains? takes/no-own-light-types (:type %)) found)]
                                  (if-let [first-clip (first lights)]
                                    (let [ids (into #{} (map :id) lights)
                                          s (double (:from r))
                                          e (double (:to r))
                                          merged (-> (chains/deep-copy-item first-clip)
                                                     (assoc :timeline/start s
                                                            :timeline/duration (- e s))
                                                     (dissoc :timeline/offset))
                                          items' (conj (u/removev #(contains? ids (:id %)) (:items c [])) merged)]
                                      (assoc c :items items'))
                                    c)))
                              sliced
                              rs)]
        by-region))))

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
