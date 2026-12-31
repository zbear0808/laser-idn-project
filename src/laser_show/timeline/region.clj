(ns laser-show.timeline.region
  "Time-selection region operations on a timeline cue: slice, clear, copy,
   paste, duplicate, move, lane overwrite, time commands and consolidate.
   A region is {:track track-id :from s :to e} (with optional :take take-id);
   one with a :clip-id reaches that clip alone, not what else is there. One on
   a main lane carries its track's envelopes. Pure."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.timeline.envelope-ranges :as envelope-ranges]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const beat-eps 1e-9)

(defn lane-order
  "Top-to-bottom ids of every leaf track that holds clips (not folders)."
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

(defn- by-reach
  [regions]
  (group-by #(select-keys % [:track :take :clip-id]) (mapv #(merge {:take nil} %) regions)))

(defn- regions-on
  [reach item]
  (let [lane (lane-key item)]
    (into (get reach lane []) (get reach (assoc lane :clip-id (:id item))))))

(defn- cut-items
  [items cuts-of cut-fn bounds-fn]
  (into []
        (mapcat (fn [item]
                  (if-let [cuts (seq (cuts-of item))]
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
      (let [reach (by-reach rs)
            items (:items cue [])
            items' (into []
                         (mapcat (fn [item]
                                   (if-let [found (seq (regions-on reach item))]
                                     (split-item-at-edges item (into (sorted-set) (mapcat (juxt :from :to)) found))
                                     [item])))
                         items)]
        (if (= items items') cue (assoc cue :items items'))))))

(defn- envelope-spans
  [regions]
  (-> (reduce (fn [acc {:keys [track take from to]}]
                (cond-> acc (nil? take) (update track (fnil conj []) [(double from) (double to)])))
              {}
              regions)
      (update-vals takes/merge-spans)))

(defn- clear-items
  [cue regions]
  (let [rs (filterv non-empty-region? regions)]
    (if (empty? rs)
      cue
      (let [items (:items cue [])
            items' (cut-items items (partial regions-on (by-reach rs)) cut-span-out (juxt :from :to))]
        (if (= items items') cue (assoc cue :items items'))))))

(defn clear
  "cue with every item inside the non-empty regions removed (edge items
   trimmed or split at the region boundaries), and the envelopes under the
   main-lane ones a straight line."
  [cue regions]
  (-> (clear-items cue regions)
      (envelope-ranges/clear (envelope-spans (filterv non-empty-region? regions)))))

(defn- items-in-regions
  [cue regions]
  (let [rs (filterv valid-region? regions)]
    (if (empty? rs)
      []
      (let [reach (by-reach rs)]
        (filterv (fn [item]
                   (some (fn [{:keys [from to]}]
                           (let [s (double from) e (double to)]
                             (if (== s e)
                               (and (<= (takes/start-of item) s) (< s (takes/end-of item)))
                               (overlaps-span? item s e))))
                         (regions-on reach item)))
                 (:items cue []))))))

(defn- clip-ids-in-regions
  [cue regions]
  (into #{} (map :id) (items-in-regions cue regions)))

(defn clips-to-edit
  "The ids of the clips an edit asked for on clip-id changes, those takes-it? holds for:
   selection's, else those time-selection touches; clip-id alone when it is outside them. A
   nil clip-id is an edit of what's selected."
  [cue time-selection selection clip-id takes-it?]
  (let [ids (cond
              (seq selection) (set selection)
              (active-time-selection? time-selection)
              (clip-ids-in-regions cue (selection->regions cue time-selection))
              :else #{})
        asked (if (or (nil? clip-id) (contains? ids clip-id)) ids #{clip-id})]
    (into #{} (comp (filter #(and (contains? asked (:id %)) (takes-it? %))) (map :id)) (:items cue))))

(defn effect-takers
  "The ids of the clips of cue among selection that can hold an effect."
  [cue selection]
  (clips-to-edit cue nil selection nil takes/takes-effects?))

(defn selection-for-clips
  "A time selection {:from :to :lanes} spanning clips (top-level items), or nil."
  [clips]
  (when (seq clips)
    (let [s (reduce min (map takes/start-of clips))
          e (reduce max (map takes/end-of clips))
          lanes (vec (distinct (map lane-key clips)))]
      {:from s :to e :lanes lanes})))

(defn clips->regions
  "A region for each of clips (top-level items) over its own span, reaching it alone.
   A press that starts with another of them on its lane takes that clip's span, so it
   adds no time where it outlasts it."
  [clips]
  (let [place (juxt lane-key takes/start-of)
        played (into {} (comp (remove takes/mark?) (map (juxt place identity))) clips)]
    (mapv (fn [clip]
            (let [timed (if (takes/mark? clip) (get played (place clip) clip) clip)]
              (assoc (lane-key clip) :from (takes/start-of timed) :to (takes/end-of timed) :clip-id (:id clip))))
          clips)))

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
      (let [incoming-ids (into #{} (map :id) lights)
            by-lane (group-by lane-key lights)]
        (cut-items items
                   #(when-not (or (some? (:take-id %))
                                  (contains? incoming-ids (:id %))
                                  (contains? takes/no-own-light-types (:type %)))
                      (get by-lane (lane-key %)))
                   cut-span-lights
                   (fn [it] [(takes/start-of it) (takes/end-of it)]))))))

(defn copy
  "A region clipboard map {:length l :rows [{:row n :track t :take k :items [...]}]
   :envelopes (envelope-ranges/copy) :clips? (all from clips->regions)}, times from the
   first region's start; a main lane with only envelopes has a row too. nil: nothing there."
  [cue regions]
  (let [rs (filterv non-empty-region? regions)]
    (when-let [[s e] (region-span rs)]
      (let [s (double s)
            e (double e)
            sliced (slice cue rs)
            envelopes (envelope-ranges/copy cue (envelope-spans rs) s)
            order (lane-order (:tracks cue []))
            idx-of (into {} (map-indexed (fn [i id] [id i]) order))
            lanes (sort-by (fn [{:keys [track take]}] [(get idx-of track Long/MAX_VALUE) (str take)])
                           (distinct (map region-lane-key rs)))
            reach (by-reach rs)
            raw-rows (into []
                           (keep (fn [{:keys [track take] :as lk}]
                                   (let [row-items (into []
                                                         (comp (filter #(and (same-lane? % lk)
                                                                             (some (fn [{:keys [from to]}]
                                                                                     (overlaps-span? % (double from) (double to)))
                                                                                   (regions-on reach %))))
                                                               (map #(shift-item (chains/deep-copy-item %) (- s))))
                                                         (:items sliced []))]
                                     (when (or (seq row-items) (and (nil? take) (contains? envelopes track)))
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
            (cond-> {:length (- e s)
                     :rows rows}
              (every? :clip-id rs) (assoc :clips? true)
              (seq envelopes) (assoc :envelopes envelopes))))))))

(defn- destination-track [order anchor-track ^long row-offset]
  (when-let [start-idx (u/index-where #(= anchor-track %) order)]
    (let [dest-idx (+ (long start-idx) row-offset)]
      (when (and (>= dest-idx 0) (< dest-idx (count order)))
        (nth order dest-idx)))))

(defn paste-result
  "{:cue :pasted-ids :lanes :from :to} after pasting region clip at beat at from
   track-id down (the first track when it's none), overwriting covered light
   clips; a main lane landing on its own track lays its envelopes too."
  [cue {:keys [length rows envelopes]} at track-id]
  (let [at (max 0.0 (double at))
        len (max 0.0 (double (or (cue-timing/finite length) 0.0)))
        order (lane-order (:tracks cue []))
        valid-tracks (set order)
        anchor (if (contains? valid-tracks track-id) track-id (first order))]
    (if (or (empty? rows) (nil? anchor))
      {:cue cue :pasted-ids #{} :lanes [] :from at :to (+ at len)}
      (let [landed (into []
                         (keep (fn [r] (when-let [dest (destination-track order anchor (long (:row r)))]
                                         (assoc r :dest dest))))
                         rows)
            home (into []
                       (comp (filter #(and (nil? (:take %)) (= (:track %) (:dest %)) (contains? envelopes (:track %))))
                             (map :track))
                       landed)
            placed (for [{:keys [dest take items]} landed
                         item items]
                     (-> (chains/deep-copy-item item)
                         (shift-item at)
                         (assoc :track-id dest)
                         (cond-> (some? take) (assoc :take-id take)
                                 (nil? take) (dissoc :take-id))))
            placed (vec placed)
            lanes (into [] (distinct) (concat (map lane-key placed) (map (fn [t] {:track t :take nil}) home)))
            cleared (overwrite-for-items (:items cue []) placed)
            cue' (-> (assoc cue :items (into cleared placed))
                     (envelope-ranges/paste envelopes home at))]
        {:cue cue'
         :pasted-ids (into #{} (map :id) placed)
         :lanes lanes
         :from at
         :to (+ at len)}))))

(defn paste
  "cue after pasting region clip at beat at starting on track-id, overwriting
   covered light clips on each destination lane (paste-result)."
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

(defn- move-result
  [cue regions delta to-track to-take]
  (let [rs (filterv non-empty-region? regions)]
    (if-let [[s _e] (region-span rs)]
      (let [s (double s)
            d (max (- s) (double delta))
            clip (copy cue rs)]
        (if-not clip
          {:cue cue :moved-ids #{} :selection nil}
          (let [src-track (:track (first (:rows clip)))
                dest-track (or to-track src-track)
                single-lane? (= 1 (count (:rows clip)))
                carry? (and (not (zero? d)) (= src-track dest-track) (nil? to-take))
                cleared (if carry? (clear cue rs) (clear-items cue rs))
                clip' (cond-> clip
                        (not carry?) (dissoc :envelopes)
                        (and single-lane? (some? to-track))
                        (update :rows (fn [rws]
                                        (mapv #(cond-> (assoc % :row 0)
                                                 (some? to-take) (assoc :take to-take)
                                                 (nil? to-take) (dissoc :take))
                                              rws))))
                {:keys [cue pasted-ids lanes from to]} (paste-result cleared clip' (+ s d) dest-track)]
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
   track, folder and track envelopes, Master automation, :loop and
   :timeline/length."
  [cue at duration]
  (let [at (max 0.0 (double at))
        dur (max 0.0 (double duration))]
    (if (zero? dur)
      cue
      (let [rs (all-regions cue at at)
            sliced (slice cue rs)
            items' (mapv (fn [item]
                           (if (and (cue-timing/finite (:timeline/start item))
                                    (>= (takes/start-of item) (- at beat-eps)))
                             (shift-item item dur)
                             item))
                         (:items sliced []))]
        (cond-> (envelope-ranges/insert-time (assoc sliced :items items') at dur)
          (cue-timing/finite (:timeline/length cue)) (update :timeline/length #(+ (double %) dur))
          (map? (:loop cue)) (update :loop shift-loop at dur))))))

(defn delete-time
  "cue with [from to) deleted across every clip track, folder and track
   envelopes, Master automation, :loop and :timeline/length, pulling
   everything after to left."
  [cue from to]
  (let [s (max 0.0 (double from))
        e (max s (double to))
        dur (- e s)]
    (if (zero? dur)
      cue
      (let [rs (all-regions cue s e)
            cleared (clear-items cue rs)
            items' (mapv (fn [item]
                           (if (and (cue-timing/finite (:timeline/start item))
                                    (>= (takes/start-of item) (- e beat-eps)))
                             (shift-item item (- dur))
                             item))
                         (:items cleared []))]
        (cond-> (envelope-ranges/delete-time (assoc cleared :items items') s e)
          (cue-timing/finite (:timeline/length cue)) (update :timeline/length #(max 0.0 (- (double %) dur)))
          (map? (:loop cue)) (update :loop delete-loop s e))))))

(defn copy-time
  "Region copy across every clip track over [from to), with the folders'
   envelopes too and :master, the Master automation there
   (envelope-ranges/copy-master); nil when the show has none of them there."
  [cue from to]
  (let [s (double from)
        e (double to)
        tracks (:tracks cue [])
        clip (copy cue (all-regions cue s e))
        envelopes (envelope-ranges/copy cue (into {} (map (fn [t] [(:id t) [[s e]]])) (tracks/every-track tracks)) s)
        master (envelope-ranges/copy-master cue s e)]
    (when (and (< s e) (or clip (seq envelopes) (seq master)))
      (cond-> (or clip {:length (- e s) :rows [{:row 0 :track (first (lane-order tracks)) :items []}]})
        (seq envelopes) (assoc :envelopes envelopes)
        (seq master) (assoc :master master)))))

(defn paste-time
  "cue with region clip pasted back on its own tracks at beat at after
   inserting its length of silence, folder envelopes and Master automation
   included."
  [cue {:keys [length rows envelopes master] :as clip} at]
  (let [len (double length)
        at (max 0.0 (double at))
        order (lane-order (:tracks cue []))
        anchor (get (set order) (:track (first rows)) (first order))
        index-of (into {} (map-indexed (fn [i id] [id i])) order)
        rows' (mapv (fn [r]
                      (if-let [i (index-of (:track r))]
                        (assoc r :row (- (long i) (long (index-of anchor))))
                        r))
                    rows)
        folders (remove (into #{} (map :track) rows) (keys envelopes))]
    (if (pos? len)
      (-> cue
          (insert-silence at len)
          (paste (assoc clip :rows rows') at anchor)
          (envelope-ranges/paste envelopes folders at)
          (envelope-ranges/paste-master master at))
      cue)))

(defn duplicate-time
  "cue with [from to) duplicated across every clip track, inserting space
   (inserts silence when the span holds nothing)."
  [cue from to]
  (let [s (max 0.0 (double from))
        e (max s (double to))]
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
                (:rows r))
        (envelope-ranges/valid-copy? (:envelopes r) (:master r) (cue-timing/finite (:length r))))))
