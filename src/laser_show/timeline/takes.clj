(ns laser-show.timeline.takes
  "Takes on a timeline track (performance recording PR-T, C-1 and C-2 of
   docs/RECORDED_SHOWS.md): span arithmetic, and the questions the render,
   the editor and recording ask of a show's takes without editing an item:
   whether an item plays, which take a swap picks, where a comp is
   highlighted, which take a pass reuses, what the next take is called.
   The edits themselves (add-take, comp, split, the take ops) are
   laser-show.timeline.model's, which requires this.

   A span is [s e], s < e, in beats; spans are in normal form when sorted,
   disjoint, and touching spans merged. A lane item has a :take-id naming
   a take of its own :track-id; a main-lane item has none, and a copy
   there carries :take/source {:take-id :item-id}. An audition is
   {track-id take-id}; a pass is what a recording pass quiets, {:tracks
   #{…} :fx? :slots #{…} :bed? :blackout?}.

   Pure, and requires nothing.")

(def no-light-types
  "Item types that make no light of their own: a press replays a pulse,
   an FX item and an automation item change the light of the show they
   are in, a blackout only takes it away."
  #{:press :fx :automation :blackout})

(def no-own-light-types
  "no-light-types but :fx: a press, a curve and a blackout take no effect
   and draw no clip body; an :fx item's effects are its content."
  (disj no-light-types :fx))

(def mark-types
  "Item types that are instants, never cut: inside a range when their
   start is."
  #{:press})

(def ^:private origin-tolerance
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

(defn subtract
  "spans with [a b] taken out, in normal form."
  [spans [a b]]
  (let [a (double a) b (double b)]
    (merge-spans (mapcat (fn [[s e]]
                           (let [s (double s) e (double e)]
                             (if (or (<= e a) (>= s b))
                               [[s e]]
                               (cond-> []
                                 (< s a) (conj [s a])
                                 (> e b) (conj [b e])))))
                         spans))))

(defn overlaps?
  "Does any of spans meet [a b) in more than a point?"
  [spans [a b]]
  (boolean (some (fn [[s e]] (and (< (double s) (double b)) (> (double e) (double a)))) spans)))

(defn- quiet?
  [item {:keys [tracks fx? slots bed? blackout?]}]
  (let [type (:type item)]
    (or (contains? tracks (:track-id item))
        (and fx? (= :fx type))
        (and (= :automation type) (contains? slots (:slot item)))
        (and bed? (= :bed (get-in item [:recorded :voice])))
        (and blackout? (= :blackout type)))))

(defn plays?
  "Does item play: its track not in muted; on a track with an entry in
   audition (an audible one, audible's), that take's items instead of the
   main lane's, else the main lane's; and not quieted by pass (nil: a
   pass quiets nothing)."
  [item muted audition pass]
  (let [track (:track-id item)]
    (and (not (contains? muted track))
         (if-let [k (get audition track)]
           (= k (:take-id item))
           (nil? (:take-id item)))
         (not (and pass (quiet? item pass))))))

(defn audible
  "The entries {track-id take-id} of audition whose take is on its track
   in takes-by-track ({track-id takes}). An undo can leave an audition
   naming a take that's gone (PR-T P-13), so every reader of one reads it
   through this."
  [takes-by-track audition]
  (if (empty? audition)
    {}
    (into {}
          (filter (fn [[t k]] (some #(= k (:id %)) (get takes-by-track t))))
          audition)))

(defn- lane-item [items track-id take-id item-id]
  (some #(when (and (= item-id (:id %)) (= take-id (:take-id %)) (= track-id (:track-id %))) %) items))

(defn copy-source
  "The lane item a main-lane copy came from, while it is still on its
   take of the copy's track, else nil."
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
  "The take ⌘↓ (direction :next) or ⌘↑ (:prev) comps into range
   {:take-id :start :end} on track-id, or nil: the next or the previous of
   takes, skipping takes none of whose spans meets the range, with no
   wrap. From a lane, from that lane; from the main lane (no :take-id),
   from the take most of the range is comped from (comp-regions, the
   upper one on a tie), or with none, the first (:next) or the last
   (:prev) take that meets it."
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
  "The take of track-id a pass starting at start adds to, as Live reuses
   a lane with nothing after the punch-in (21.3): the first of takes, top
   to bottom, that a pass made (it has :recorded) or that is empty (no
   span and no item), with no span or item ending after start; else nil.
   A Kept or a duplicated take has spans and no :recorded, so it is never
   picked."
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
