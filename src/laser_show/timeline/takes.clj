(ns laser-show.timeline.takes
  "Takes on a timeline track: span
   arithmetic (spans [s e] in beats, sorted, disjoint, merged), cutting a
   clip, and the edits of one track's takes as {:items :track}, which
   model/apply-op finds the track for and normalizes. An audition is
   {track-id take-id}; a pass {:tracks :fx? :bed? :blackout?}. Pure."
  (:require [clojure.string :as str]
            [clojure.walk :as cwalk]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def no-light-types
  "Types that make no light of their own: a press replays a pulse, an FX item changes its
   show's light, a blackout takes it away, a :note is a MIDI note's placeholder until it
   becomes a clip, and :automation is a recording overlay's span, never an item."
  #{:press :fx :automation :blackout :note})

(def no-own-light-types
  "no-light-types but :fx: the others take no effect and draw no clip body;
   an :fx item's effects are its content."
  (disj no-light-types :fx))

(defn makes-light?
  "Is item a clip that makes light of its own, not one of no-light-types?"
  [item]
  (not (contains? no-light-types (:type item))))

(defn takes-effects?
  "Can item hold an effect: is it none of no-own-light-types?"
  [item]
  (not (contains? no-own-light-types (:type item))))

(defn note?
  "Is item a MIDI note's placeholder?"
  [item]
  (= :note (:type item)))

(def mark-types
  "Item types that are instants, never cut: inside a range when their
   start is."
  #{:press})

(def ^:private ^:const origin-tolerance
  1e-9)

(defn start-of
  "An item's start in beats. Every top-level item of a show has one
   (model/normalize-timeline-cue)."
  ^double [item]
  (double (:timeline/start item)))

(defn end-of
  "An item's end in beats: start + :timeline/duration, for an item or span
   that has both (model/clip-end is nil for one that hasn't)."
  ^double [item]
  (+ (start-of item) (double (:timeline/duration item))))

(defn clip-offset
  "How far into its own content an item starts, in beats: its
   :timeline/offset, 0 without one (with-offset drops a 0)."
  ^double [item]
  (double (or (:timeline/offset item) 0.0)))

(defn origin
  "Where an item's own beat 0 falls: start − offset."
  ^double [item]
  (- (start-of item) (clip-offset item)))

(defn same-origin?
  "Do two items' own beat 0 fall at the same beat, within 1e-9?"
  [a b]
  (< (Math/abs (- (origin a) (origin b))) origin-tolerance))

(defn- normal?
  [spans]
  (loop [prev-end nil [[s e :as sp] & more] (seq spans)]
    (cond
      (nil? sp) true
      (not (< (double s) (double e))) false
      (and prev-end (<= (double s) (double prev-end))) false
      :else (recur e more))))

(defn merge-spans
  "spans in normal form: empty ones (e ≤ s) dropped, sorted, and those
   that overlap or touch merged. No length floor: callers drop slivers.
   spans itself when it is in normal form already."
  [spans]
  (if (and (vector? spans) (every? vector? spans) (normal? spans))
    spans
    (let [sorted (sort-by #(double (first %)) (filter (fn [[s e]] (< (double s) (double e))) spans))]
      (reduce (fn [acc [s e]]
                (let [[ps pe] (peek acc)]
                  (if (and pe (<= (double s) (double pe)))
                    (conj (pop acc) [ps (if (> (double e) (double pe)) e pe)])
                    (conj acc [s e]))))
              []
              sorted))))

(defn intersect
  "The parts of spans inside [a b], in normal form."
  [spans [a b]]
  (let [a (double a) b (double b)]
    (merge-spans (keep (fn [[s e]]
                         (let [s' (max a (double s)) e' (min b (double e))]
                           (when (< s' e') [s' e'])))
                       spans))))

(defn overlaps?
  "Does any of spans meet [a b) in more than a point?"
  [spans [a b]]
  (boolean (some (fn [[s e]] (and (< (double s) (double b)) (> (double e) (double a)))) spans)))

(defn- quiet?
  [item {:keys [tracks fx? bed? blackout?]}]
  (let [type (:type item)]
    (or (contains? tracks (:track-id item))
        (and fx? (= :fx type))
        (and bed? (= :bed (get-in item [:recorded :voice])))
        (and blackout? (= :blackout type)))))

(defn plays?
  "Does item play: not deactivated (:muted?), its track not in muted, its
   take's lane when audition has an audible one for its track (else the main
   lane), not quieted by pass?"
  [item muted audition pass]
  (let [track (:track-id item)]
    (and (not (true? (:muted? item)))
         (not (contains? muted track))
         (if-let [k (get audition track)]
           (= k (:take-id item))
           (nil? (:take-id item)))
         (not (and pass (quiet? item pass))))))

(defn audible
  "The entries of audition whose take is still on its track in takes-by-track;
   an undo can leave one naming a take that's gone."
  [takes-by-track audition]
  (if (empty? audition)
    {}
    (into {}
          (filter (fn [[t k]] (some #(= k (:id %)) (get takes-by-track t))))
          audition)))

(defn- lane-item [items track-id take-id item-id]
  (some #(when (and (= item-id (:id %)) (= take-id (:take-id %)) (= track-id (:track-id %))) %) items))

(defn- copy-source
  [items copy]
  (let [{:keys [take-id item-id]} (:take/source copy)]
    (when (and take-id (nil? (:take-id copy)))
      (lane-item items (:track-id copy) take-id item-id))))

(defn comp-regions
  "{take-id [[a b] …]}: where each take of track-id is comped onto its
   main lane: a copy's window inside its source's, while its source is
   still on that take and their origins are equal (Live 21.7)."
  [items track-id]
  (reduce (fn [acc copy]
            (if-let [src (when (and (= track-id (:track-id copy)) (nil? (:take-id copy)) (:take/source copy))
                           (copy-source items copy))]
              (if (same-origin? copy src)
                (let [a (max (start-of copy) (start-of src))
                      b (min (end-of copy) (end-of src))]
                  (if (< a b)
                    (update acc (:take-id src) #(merge-spans (conj (or % []) [a b])))
                    acc))
                acc)
              acc))
          {}
          items))

(defn used-take-ids
  "The takes of track-id a main-lane copy's :take/source names."
  [items track-id]
  (into #{}
        (keep #(when (and (= track-id (:track-id %)) (nil? (:take-id %)))
                 (get-in % [:take/source :take-id])))
        items))

(defn- index-of [takes take-id]
  (first (keep-indexed #(when (= take-id (:id %2)) %1) takes)))

(defn- covered
  ^double [regions a b]
  (reduce + 0.0 (map (fn [[s e]] (- (double e) (double s))) (intersect regions [a b]))))

(defn swap-take-id
  "The take ⌘↓ (:next) or ⌘↑ (:prev) comps into range {:take-id :start :end}
   on track-id, skipping takes that don't meet it, without wrapping; nil for
   none."
  [takes items track-id {:keys [take-id start end]} direction]
  (let [takes (vec takes)
        meets? #(overlaps? (:spans %) [start end])
        current (if take-id
                  (index-of takes take-id)
                  (let [regions (comp-regions items track-id)
                        scored (keep-indexed (fn [i t]
                                               (let [c (covered (get regions (:id t)) start end)]
                                                 (when (pos? c) [i c])))
                                             takes)]
                    (when (seq scored)
                      (first (reduce (fn [[_ bc :as best] [_ c :as x]] (if (> (double c) (double bc)) x best))
                                     scored)))))
        order (if (= :prev direction) (reverse (range (count takes))) (range (count takes)))]
    (cond
      (and take-id (nil? current)) nil
      (nil? current) (some #(when (meets? (takes %)) (:id (takes %))) order)
      :else (some #(when (meets? (takes %)) (:id (takes %)))
                  (if (= :prev direction)
                    (reverse (range 0 current))
                    (range (inc (long current)) (count takes)))))))

(defn reusable-take
  "The take of track-id a pass starting at start adds to: the first of takes
   a pass made, or empty, with nothing ending after start; else nil."
  [takes items track-id start]
  (let [start (double start)]
    (some (fn [{:keys [id spans recorded] :as take}]
            (let [own (filter #(and (= track-id (:track-id %)) (= id (:take-id %))) items)]
              (when (and (or recorded (and (empty? spans) (empty? own)))
                         (not-any? (fn [[_ e]] (> (double e) start)) spans)
                         (not-any? #(> (end-of %) start) own))
                take)))
          takes)))

(defn next-take-name
  "\"<prefix> n\", n one more than the highest of takes' names
   \"<prefix> n\" (\"Take\" for a pass or an inserted lane, \"Kept\" for
   what a replace or a comp keeps)."
  [takes prefix]
  (let [re (re-pattern (str "^" (java.util.regex.Pattern/quote prefix) " (\\d+)$"))
        n (reduce max 0 (keep #(when-let [[_ d] (and (string? (:name %)) (re-find re (:name %)))]
                                 (parse-long d))
                              takes))]
    (str prefix " " (inc (long n)))))

(defn take-name
  "What take take-id of takes is called: its :name, else \"Take n\" by
   its place (C-1); nil when it isn't one of takes."
  [takes take-id]
  (first (keep-indexed (fn [i t] (when (= take-id (:id t))
                                   (if (and (string? (:name t)) (seq (:name t))) (:name t) (str "Take " (inc (long i))))))
                       takes)))

(def ^:const min-clip-length
  "The shortest a clip, a take's span or a recording pass may be, in beats."
  0.0625)

(def take-prefix
  "The name a pass's take and an inserted lane are numbered after."
  "Take")

(defn mark?
  "Is item an instant (mark-types), never cut?"
  [item]
  (contains? mark-types (:type item)))

(defn with-offset
  "item with :timeline/offset offset, or without one when it is within
   1e-9 of 0 (what is left of a trim's rounding)."
  [item offset]
  (if (< (Math/abs (double offset)) 1e-9)
    (dissoc item :timeline/offset)
    (assoc item :timeline/offset (double offset))))

(defn clip-to
  "item cut to [a b), its content in place; item itself when inside already,
   a mark whole when it starts inside; nil when under min-clip-length is left."
  [item a b]
  (let [a (double a) b (double b)
        s (start-of item)
        e (end-of item)]
    (if (mark? item)
      (when (and (<= a s) (< s b)) item)
      (let [s' (max s a) e' (min e b)]
        (cond
          (< (- e' s') min-clip-length) nil
          (and (== s' s) (== e' e)) item
          :else (-> item
                    (assoc :timeline/start s' :timeline/duration (- e' s'))
                    (with-offset (+ (clip-offset item) (- s' s)))))))))

(defn- normalize-spans
  [spans]
  (if-not (sequential? spans)
    []
    (let [valid (into []
                      (keep (fn [sp]
                              (when (and (sequential? sp) (= 2 (count sp)) (cue-timing/finite (first sp)) (cue-timing/finite (second sp)))
                                (let [[s e] sp
                                      sp (if (vector? sp) sp [s e])]
                                  (if (neg? (double s)) [0.0 e] sp)))))
                      spans)
          merged (merge-spans valid)
          out (if (every? (fn [[s e]] (>= (- (double e) (double s)) min-clip-length)) merged)
                merged
                (filterv (fn [[s e]] (>= (- (double e) (double s)) min-clip-length)) merged))]
      (if (= out spans) spans out))))

(defn normalize-take-list
  "A track's :takes in normal form: maps with an id, each id once, their
   spans normal; takes itself when it is already."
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

(defn normalize-take-keys
  "item without a :take-id, :take/source or :timeline/offset that names no
   take of its track in take-ids ({track-id #{take-id}}), or isn't valid."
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
               (not (and (cue-timing/finite offset) (not (zero? (double offset))))))
        (dissoc item :timeline/offset)
        item))))

(defn- touches?
  [item a b]
  (let [s (start-of item)
        e (end-of item)]
    (if (mark? item)
      (and (<= (double a) s) (< s (double b)))
      (and (< s (double b)) (> e (double a))))))

(defn- cut-out
  [item a b]
  (cond
    (not (touches? item a b)) [item]
    (mark? item) []
    :else (let [s (start-of item)
                e (end-of item)
                left (when (< s (double a)) (clip-to item s a))
                right (when (> e (double b)) (clip-to item b e))]
            (cond-> []
              left (conj left)
              right (conj (if left (chains/deep-copy-item right) right))))))

(defn- bare
  [x]
  (cwalk/postwalk #(if (map? %) (dissoc % :id) %)
                  (dissoc x :take-id :take/source :timeline/start :timeline/duration :timeline/offset
                          :collapsed? :muted?)))

(defn- close? [a b]
  (< (Math/abs (- (double (or a 0.0)) (double (or b 0.0)))) 1e-9))

(defn backed?
  "Is the main-lane copy still its take's source cut to its own window
   (C-2), ids, lane and live fields aside, timing to 1e-9? Only then may a
   replace or comp remove it."
  [items copy]
  (boolean
   (when-let [src (copy-source items copy)]
     (when-let [cut (clip-to src (start-of copy) (end-of copy))]
       (and (close? (:timeline/start cut) (:timeline/start copy))
            (close? (:timeline/duration cut) (:timeline/duration copy))
            (close? (:timeline/offset cut) (:timeline/offset copy))
            (= (bare cut) (bare copy)))))))

(defn- lane-copy
  [item k]
  (-> (chains/deep-copy-item item) (assoc :take-id k) (dissoc :take/source)))

(defn- main-copy
  [item k]
  (-> (chains/deep-copy-item item)
      (dissoc :take-id)
      (assoc :take/source {:take-id k :item-id (:id item)})))

(defn- with-takes
  [track f]
  (assoc track :takes (f (vec (:takes track [])))))

(defn- take-index [takes take-id]
  (u/index-where #(= take-id (:id %)) takes))

(defn- lay-down
  [items track k pieces lane-items keep? before]
  (let [track-id (:id track)
        main? #(and (= track-id (:track-id %)) (nil? (:take-id %)))
        in? (fn [item] (some (fn [[a b]] (touches? item a b)) pieces))
        kept-src (into []
                       (comp (filter #(and (main? %) (in? %) (keep? %) (not (backed? before %))))
                             (mapcat (fn [item] (keep (fn [[a b]] (clip-to item a b)) pieces))))
                       items)
        kept-id (when (seq kept-src) (random-uuid))
        kept (mapv #(lane-copy % kept-id) kept-src)
        cut (into []
                  (mapcat (fn [item]
                            (if (main? item)
                              (reduce (fn [pieces' [a b]] (into [] (mapcat #(cut-out % a b)) pieces')) [item] pieces)
                              [item])))
                  items)
        copies (into []
                     (comp (mapcat (fn [item] (keep (fn [[a b]] (clip-to item a b)) pieces)))
                           (map #(main-copy % k)))
                     lane-items)]
    {:items (-> cut (into kept) (into copies))
     :track (cond-> track
              (seq kept) (with-takes (fn [takes]
                                       (u/insert-at takes (or (take-index takes k) (count takes))
                                                    {:id kept-id
                                                     :name (next-take-name takes "Kept")
                                                     :spans (vec pieces)}))))}))

(defn- finite-span [[s e :as span]]
  (let [s (cue-timing/finite s) e (cue-timing/finite e)]
    (when (and (sequential? span) (= 2 (count span)) s e)
      [(max 0.0 (double s)) (double e)])))

(defn add-take
  "{:items :track} of a show's items and its leaf track with recording pass
   {:id :name :span :mode :items :recorded :quiet} written on as a take
   (C-3), what no take backs kept first; nil for a bad span."
  [items track {:keys [id name span mode recorded quiet] pass-items :items}]
  (let [[s e :as span] (finite-span span)]
    (when (and span (>= (- (double e) (double s)) min-clip-length))
      (let [track-id (:id track)
            k (or id (random-uuid))
            overdub? (= :overdub mode)
            heard-pass (some-> quiet (dissoc :tracks))
            heard? #(plays? % #{} {} heard-pass)
            passed (into []
                         (keep #(clip-to (-> % (assoc :track-id track-id :take-id k) (dissoc :take/source)) s e))
                         pass-items)
            heard (when overdub?
                    (into []
                          (comp (filter #(and (= track-id (:track-id %)) (nil? (:take-id %)) (touches? % s e) (heard? %)))
                                (keep #(clip-to % s e))
                                (map #(lane-copy % k)))
                          items))
            lane-items (into passed heard)
            existing (u/seek #(= k (:id %)) (:takes track))
            track' (with-takes track
                     (fn [takes]
                       (if existing
                         (mapv #(if (= k (:id %))
                                  (update % :spans (fn [sp] (merge-spans (conj (vec sp) [s e]))))
                                  %)
                               takes)
                         (conj takes (cond-> {:id k
                                              :name (or name (next-take-name takes take-prefix))
                                              :spans [[s e]]}
                                       recorded (assoc :recorded recorded))))))]
        (lay-down (into items lane-items) track' k [[s e]] lane-items
                  (if overdub? (complement heard?) (constantly true)) items)))))

(defn comp-take
  "{:items :track} with take-id of the leaf track comped onto its main lane
   over range [a b] (the whole take without one); nil when none of it is
   min-clip-length long."
  [items track take-id range]
  (let [take (u/seek #(= take-id (:id %)) (:takes track))
        pieces (when take
                 (filterv (fn [[a b]] (>= (- (double b) (double a)) min-clip-length))
                          (if range (intersect (:spans take) range) (:spans take))))]
    (when (seq pieces)
      (let [track-id (:id track)
            lane-items (filterv #(and (= track-id (:track-id %)) (= take-id (:take-id %))) items)]
        (lay-down items track take-id pieces lane-items (constantly true) items)))))

(defn- remove-lane-items
  [items track-id take-ids]
  (u/removev #(and (= track-id (:track-id %)) (contains? take-ids (:take-id %))) items))

(defn take-op
  "{:items :track} after take edit o (:show-takes :delete-takes :insert-take
   :rename-take :delete-take :move-take :duplicate-take) of the leaf track;
   nil when it changes nothing."
  [items track {:keys [op take-id] :as o}]
  (let [track-id (:id track)
        take (u/seek #(= take-id (:id %)) (:takes track))]
    (cond
      (= op :show-takes)
      (cond
        (not (:shown? o)) {:items items :track (dissoc track :takes-shown?)}
        (seq (:takes track)) {:items items :track (assoc track :takes-shown? true)}
        :else nil)

      (= op :delete-takes)
      (if (:unused? o)
        (let [used (used-take-ids items track-id)
              gone (into #{} (comp (map :id) (remove used)) (:takes track))]
          {:items (remove-lane-items items track-id gone)
           :track (with-takes track (fn [takes] (u/removev #(contains? gone (:id %)) takes)))})
        (when (contains? track :takes)
          {:items (remove-lane-items items track-id (into #{} (map :id) (:takes track)))
           :track (dissoc track :takes)}))

      (and (= op :insert-take) (some? take-id) (nil? take)) nil

      (= op :insert-take)
      (let [new-take {:id (or (:new-take-id o) (random-uuid)) :name (next-take-name (:takes track) take-prefix) :spans []}]
        {:items items
         :track (-> track
                    (with-takes (fn [takes]
                                  (u/insert-at takes
                                               (cond
                                                 take-id (if-let [i (take-index takes take-id)] (inc (long i)) (count takes))
                                                 (number? (:index o)) (:index o)
                                                 :else (count takes))
                                               new-take)))
                    (assoc :takes-shown? true))})

      (nil? take) nil

      (= op :rename-take)
      {:items items
       :track (with-takes track (fn [takes] (mapv #(if (= take-id (:id %))
                                                     (if (and (string? (:name o)) (not (str/blank? (:name o)))) (assoc % :name (:name o)) (dissoc % :name))
                                                     %)
                                                  takes)))}

      (= op :delete-take)
      {:items (remove-lane-items items track-id #{take-id})
       :track (with-takes track (fn [takes] (u/removev #(= take-id (:id %)) takes)))}

      (= op :move-take)
      (when (number? (:to o))
        {:items items
         :track (with-takes track (fn [takes]
                                    (let [rest (u/removev #(= take-id (:id %)) takes)]
                                      (u/insert-at rest (:to o) take))))})

      (= op :duplicate-take)
      (let [k (or (:new-take-id o) (random-uuid))
            copies (into []
                         (comp (filter #(and (= track-id (:track-id %)) (= take-id (:take-id %))))
                               (map #(lane-copy % k)))
                         items)]
        {:items (into items copies)
         :track (with-takes track (fn [takes]
                                    (u/insert-at takes (inc (long (take-index takes take-id)))
                                                 {:id k :name (next-take-name takes take-prefix) :spans (:spans take [])})))})

      :else nil)))
