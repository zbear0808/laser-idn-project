(ns laser-show.timeline.shows
  "The show library at [:chains :shows] ({uuid show}, a show a timeline cue
   holding no :id), and the key [:show id] its shows play under beside a
   cue's [:cue id] (state.grid). Pure. cue-at is where a key's cue lives,
   key-order the one order over keys (plain compare throws on the mix)."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.timecode :as tc]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn play-key
  "The playback key of show id: [:show id]."
  [id]
  [:show id])

(defn play-key?
  "Is k a show's playback key: exactly [:show uuid]?"
  [k]
  (and (vector? k) (= 2 (count k)) (= :show (nth k 0)) (uuid? (nth k 1))))

(defn key-show-id
  "The show id of a show's playback key, else nil."
  [k]
  (when (play-key? k) (nth k 1)))

(defn show-path
  "Where show id lives in app state."
  [id]
  [:chains :shows id])

(defn show-at
  "Show id in state, or nil (for a nil id too)."
  [state id]
  (when (some? id)
    (get-in state (show-path id))))

(defn hand-show-id
  "The show last played by hand ([:ui :shows :manual]), or nil: none was, or it is gone (Undo took it away)."
  [state]
  (let [id (get-in state [:ui :shows :manual])]
    (when (show-at state id) id)))

(defn live-timing
  "Show id's [:playback :active-cues] entry while the transport runs, paused
   or not; nil for one that Stop, BLACKOUT or E-STOP holds, and for a nil id."
  [state id]
  (when (and (some? id) (ex/playing? state))
    (get-in state [:playback :active-cues (play-key id)])))

(def browser-key
  "The playback key the file browser's cue plays on the lasers under: one at a
   time, in no cell and no show."
  [:browser :live])

(defn cue-path
  "Where the cue a playback key plays lives: a show's under [:chains
   :shows], a cue's [:cue id] under [:chains :cue-chains], the file browser's
   (browser-key) in its session state; nil for any other key."
  [k]
  (cond
    (play-key? k) (show-path (key-show-id k))
    (= browser-key k) [:ui :browser :live :cue]
    (grid/cue-key? k) (grid/path k)))

(def untitled
  "The name of a show or track without one."
  "Untitled")

(defn- text-value [v]
  (when (and (string? v) (not (str/blank? v))) v))

(defn new-show
  "An empty show named name (\"Untitled\" when blank), one Default folder and
   track, normalized; no :id (its key in the library is)."
  [{:keys [name]}]
  (assoc (model/convert-to-timeline nil {})
         :name (or (some-> (text-value name) str/trim) untitled)))

(defn cue-at
  "The cue the playback key k plays in state, or nil."
  [state k]
  (cond
    (play-key? k) (get (get-in state [:chains :shows]) (key-show-id k))
    (= browser-key k) (get-in state (cue-path k))
    :else (grid/chain state k)))

(defn- editor-session-at
  [state k field]
  (when (play-key? k)
    (let [{:keys [open? show-id]} (get-in state [:ui :dialogs :timeline-cue-editor])]
      (when (and open? (some? show-id) (= show-id (key-show-id k)))
        (not-empty (get-in state [:ui :timeline-editor show-id field]))))))

(defn audition-at
  "The audition {track-id take-id} of the show at playback key k while the
   timeline editor is open on it, else nil: an audition plays only there,
   so the Shows tab, triggers and timecode play main lanes."
  [state k]
  (editor-session-at state k :audition))

(defn- solo-at
  [state cue-key]
  (editor-session-at state cue-key :soloed))

(defn time-selection-at
  "The time selected in the show at playback key k while the timeline
   editor is open on it, else nil."
  [state k]
  (editor-session-at state k :time-selection))

(defn loop-range
  "What Loop turns on in show id, [start end] in beats: the show's own range, else the
   time-selection-at, fitted into the show as the edit is (model/loop-inside), else the
   whole show; nil for a show too short to loop."
  [state id]
  (let [show (show-at state id)]
    (when-let [whole (model/whole-loop show)]
      (let [[start end :as beats] (or (model/loop-brace show)
                                      (region/span-of show (time-selection-at state (play-key id)) nil))
            looped (if beats {:start start :duration (- (double end) (double start))} whole)]
        (model/loop-brace (model/loop-inside show (update show :loop merge looped {:enabled? true})))))))

(defn play-opts
  "Session-only playback options ({:audition :soloed}) for playback key k."
  [state k]
  {:audition (audition-at state k)
   :soloed (solo-at state k)})

(defn- key-rank ^long [slots k]
  (cond (and (grid/cue-key? k) (contains? @slots (nth k 1))) 0
        (grid/cue-key? k) 1
        (play-key? k) 2
        :else 3))

(defn key-order
  "A total comparator over playback keys for state: placed cues by slot
   [col row], then unplaced cues by id, then shows by id, then anything else
   by its printed form."
  [state]
  (let [slots (delay (persistent! (reduce-kv (fn [m slot id] (assoc! m id slot)) (transient {}) (grid/layout state :cues))))]
    (fn [a b]
      (let [ra (key-rank slots a)
            rb (key-rank slots b)]
        (if (not= ra rb)
          (compare ra rb)
          (case ra
            0 (compare (get @slots (nth a 1)) (get @slots (nth b 1)))
            1 (compare (str (nth a 1)) (str (nth b 1)))
            2 (compare (str (key-show-id a)) (str (key-show-id b)))
            (compare (pr-str a) (pr-str b))))))))

(defn chases-mtc?
  "Does this cue follow incoming MIDI timecode?"
  [cue]
  (and (= :mtc (:timeline/chase cue)) (cue-chains/timeline-cue? cue)))

(defn chases-djlink?
  "Does this cue follow the CDJs: the driving deck's
   track position when that deck plays its track?"
  [cue]
  (and (= :djlink (:timeline/chase cue)) (cue-chains/timeline-cue? cue)))

(defn chases?
  "Does this cue follow a chase source, timecode or the CDJs, so the
   source drives it: it isn't played by hand and the transport leaves it
   alone?"
  [cue]
  (or (chases-mtc? cue) (chases-djlink? cue)))

(defn playable-shows
  "{(play-key id) show} of every show following MIDI timecode or the CDJs:
   what the show clock chases."
  [state]
  (reduce-kv (fn [acc id show] (if (chases? show) (assoc acc (play-key id) show) acc))
             {}
             (get-in state [:chains :shows])))

(def ^:private ^:const tc-eps
  1e-6)

(defn- locked-bpm
  [show]
  (cue-timing/tempo (:timeline/tempo-bpm show)))

(defn length-beats
  "show's length in beats (model/effective-length): 0.0 when it isn't a
   finite number, and never below 0."
  ^double [show]
  (if-let [len (cue-timing/finite (model/effective-length show))]
    (max 0.0 (double len))
    0.0))

(defn tc-range
  "{:start :end :fps}, the timecode seconds [start, end) a show following
   MTC plays over at its locked tempo; nil without a tempo or tc-start, or
   length 0. Its :loop is ignored."
  [show]
  (let [bpm (locked-bpm show)
        len (length-beats show)
        start (tc/tc-start show)]
    (when (and bpm (pos? len) start)
      {:start start
       :end (+ (double start) (tc/beats->seconds len bpm))
       :fps (tc/cue-fps show)})))

(defn tc-overlap?
  "Do ranges a and b ({:start :end}, half-open seconds) overlap by more
   than 1 µs? Ends that touch don't. No frame snapping, no 24 h wrap."
  [a b]
  (and (< (double (:start a)) (- (double (:end b)) tc-eps))
       (< (double (:start b)) (- (double (:end a)) tc-eps))))

(defn- by-id-str
  [pairs]
  (sort-by (comp str key) pairs))

(defn- enabled-ranges
  [shows]
  (reduce-kv (fn [acc id show]
               (if-let [r (and (chases-mtc? show) (tc-range show))] (assoc acc id r) acc))
             {}
             shows))

(defn- problem-against
  [show others]
  (cond
    (not (locked-bpm show)) {:reason :no-bpm}
    (nil? (tc/tc-start show)) {:reason :bad-start}
    :else (if-let [r (tc-range show)]
            (some (fn [[id2 r2]] (when (tc-overlap? r r2) {:reason :overlap :with id2 :range r2}))
                  others)
            {:reason :empty})))

(defn timecode-problem
  "Why show id can't follow timecode against every other MTC show, in (str
   id) order: {:reason :no-bpm|:bad-start|:empty} or {:reason :overlap :with
   :range}; nil when it can."
  [shows id]
  (when-let [show (get shows id)]
    (problem-against show (by-id-str (dissoc (enabled-ranges shows) id)))))

(defn invalid-timecode-ids
  "[[id problem] …] of the shows in changed-ids that follow MTC and overlap
   another's timecode, each checked against the unchanged followers and the changed ones
   passed already: of two that overlap only the later is reported."
  [shows changed-ids]
  (let [ranges (enabled-ranges shows)
        changed (->> (set changed-ids)
                     (filter #(chases-mtc? (get shows %)))
                     (sort-by str))]
    (loop [kept (reduce dissoc ranges changed)
           [id & more :as ids] changed
           bad []]
      (if (empty? ids)
        bad
        (if-let [p (problem-against (get shows id) (by-id-str kept))]
          (recur kept more (conj bad [id p]))
          (recur (assoc kept id (get ranges id)) more bad))))))

(defn- has-track? [show]
  (let [t (:show/track show)]
    (and (map? t) (boolean (seq t)))))

(defn djlink-problem
  "Why show can't follow the CDJs: {:reason :no-track|:no-bpm|:empty}, or
   nil. A CDJ show never overlaps anything."
  [show]
  (cond
    (not (has-track? show)) {:reason :no-track}
    (not (locked-bpm show)) {:reason :no-bpm}
    (not (pos? (length-beats show))) {:reason :empty}
    :else nil))

(defn sync-problem
  "Why show id of library can't take sync (nil, :mtc, :djlink): an :mtc
   timecode-problem or a :djlink djlink-problem; nil when it can. global-bpm
   isn't used."
  ([library id sync] (sync-problem library id sync nil))
  ([library id sync _global-bpm]
   (when-let [show (get library id)]
     (case sync
       :mtc (timecode-problem library id)
       :djlink (djlink-problem show)
       nil))))

(defn invalid-sync-ids
  "[[id problem] …] of the shows in changed-ids whose sync an edit left
   impossible: MTC ones (invalid-timecode-ids), then CDJ ones, by (str id)."
  [shows changed-ids]
  (into (invalid-timecode-ids shows changed-ids)
        (keep (fn [id]
                (let [show (get shows id)]
                  (when (chases-djlink? show)
                    (when-let [p (djlink-problem show)] [id p])))))
        (sort-by str (set changed-ids))))

(defn invariant-violations
  "Every MTC show with a timecode problem (no range, or an overlap with
   another), then every CDJ show that can't follow, as [[id problem] …]; [] when they all hold. For tests."
  [shows]
  (let [enabled (by-id-str (filter #(chases-mtc? (val %)) shows))
        unranged (keep (fn [[id show]] (when-let [p (problem-against show nil)] [id p])) enabled)
        ranged (sort-by (juxt (comp :start second) (comp str first))
                        (keep (fn [[id show]] (when-let [r (tc-range show)] [id r])) enabled))
        djlink (keep (fn [[id show]] (when (chases-djlink? show)
                                       (when-let [p (djlink-problem show)] [id p])))
                     (by-id-str shows))]
    (-> (vec unranged)
        (into (second
               (reduce (fn [[latest bad] [id r :as entry]]
                         (let [[lid lr] latest]
                           [(if (or (nil? latest) (> (double (:end r)) (double (:end lr)))) entry latest)
                            (if (and latest (tc-overlap? r lr))
                              (conj bad [id {:reason :overlap :with lid :range lr}])
                              bad)]))
                       [nil []]
                       ranged)))
        (into djlink))))

(defn title
  "What a notice calls show: its :name, or \"Untitled\"."
  [show]
  (or (text-value (:name show)) untitled))

(defn tc-range-text
  "A range ({:start :end :fps}, tc-range's) as a notice writes it, at its
   own fps: the start's frame, then the first frame at or after its end
   (tc/seconds->tc-ceil), \"00:05:00:00–00:10:00:00\"."
  [{:keys [start end fps]}]
  (str (tc/format-tc (tc/seconds->tc start fps)) "–" (tc/format-tc (tc/seconds->tc-ceil end fps))))

(defn- usable-bpm
  [global-bpm]
  (or (cue-timing/tempo global-bpm) cue-timing/default-bpm))

(defn duration-s
  "{:seconds :approx?} show plays for: its length at its locked tempo, or at
   global-bpm and :approx? while it has none (0 s is exact)."
  [show global-bpm]
  (let [len (length-beats show)
        locked (locked-bpm show)]
    {:seconds (tc/beats->seconds len (or locked (usable-bpm global-bpm)))
     :approx? (and (nil? locked) (pos? len))}))

(defn- row [id show]
  (let [info (:show/info show)
        {:keys [seconds approx?]} (duration-s show nil)]
    {:id id
     :title (text-value (:name show))
     :artist (text-value (:artist info))
     :album (text-value (:album info))
     :bpm (locked-bpm show)
     :key (text-value (:key info))
     :genre (text-value (:genre info))
     :length-beats (length-beats show)
     :duration-s (when-not approx? seconds)
     :approx? approx?
     :tc-start-s (tc/tc-start show)
     :tc-end-s (:end (tc-range show))
     :fps (tc/cue-fps show)
     :timecode? (= :mtc (:timeline/chase show))
     :problem nil}))

(defn rows
  "A row map per show of library for the Shows table, blank text nil; an
   unlocked show's :duration-s nil (:approx? true)."
  [shows]
  (mapv (fn [[id show]] (row id show)) shows))

(defn- row-seconds
  [r global-bpm]
  (or (:duration-s r)
      (some-> (:length-beats r) (tc/beats->seconds (usable-bpm global-bpm)))))

(def scopes
  "The search scopes, in the scope menu's order."
  [:all :name :artist :album :key :genre :bpm :duration])

(def ^:private text-columns [:title :artist :album :key :genre])

(defn- tokens
  [query scope]
  (let [q (str/lower-case (str/trim (str query)))
        q (if (#{:bpm :duration} scope)
            (-> q (str/replace #"\s*-\s*" "-") (str/replace #"\s+\+" "+"))
            q)]
    (remove str/blank? (str/split q #"\s+"))))

(defn- parse-number [s]
  (when (re-matches #"\d+(\.\d+)?|\.\d+" s) (Double/parseDouble s)))

(defn- parse-duration
  [s]
  (if-let [[_ m ss] (re-matches #"(\d+):([0-5]\d)" s)]
    (+ (* 60.0 (Long/parseLong m)) (Long/parseLong ss))
    (parse-number s)))

(defn- range-pred
  [parse tol token]
  (cond
    (str/ends-with? token "+")
    (when-let [a (parse (subs token 0 (dec (count token))))]
      (fn [v] (>= (double v) (double a))))

    (str/includes? token "-")
    (let [[a b] (str/split token #"-" 2)
          a (some-> a parse)
          b (some-> b parse)]
      (when (and a b)
        (let [a (double a) b (double b) lo (min a b) hi (max a b)]
          (fn [v] (<= lo v hi)))))

    :else
    (when-let [n (parse token)]
      (fn [v] (< (Math/abs (- (double v) (double n))) (double tol))))))

(defn- bpm-pred [token]
  (range-pred parse-number 0.5 token))

(defn- duration-pred
  [token]
  (if (re-find #"[-+]" token)
    (when-let [p (range-pred parse-duration 0.0 token)]
      (fn [s] (p (Math/floor s))))
    (when-let [n (parse-duration token)]
      (fn [s] (== (double n) (Math/floor s))))))

(defn- text-pred [columns token]
  (fn [r] (some #(some-> (get r %) str/lower-case (str/includes? token)) columns)))

(defn- token-pred [scope token global-bpm]
  (case scope
    :bpm (if-let [p (bpm-pred token)]
           (fn [r] (some-> (:bpm r) p))
           (constantly false))
    :duration (if-let [p (duration-pred token)]
                (fn [r] (some-> (row-seconds r global-bpm) p))
                (constantly false))
    (text-pred (case scope
                 (:all nil) text-columns
                 :name [:title]
                 [scope])
               token)))

(defn filter-rows
  "The rows matching every whitespace token of query in scope, ignoring case:
   a text field (:all any), or :bpm and :duration ranges (n, a-b, a+); a bad
   token matches nothing; an empty query keeps all."
  [rows query scope global-bpm]
  (let [toks (tokens query scope)]
    (if (empty? toks)
      (vec rows)
      (let [preds (mapv #(token-pred scope % global-bpm) toks)]
        (filterv (fn [r] (every? #(% r) preds)) rows)))))

(defn query-problem
  "nil, or :unparsed when a token of query doesn't parse in a number scope
   (:bpm, :duration): the search field is marked invalid."
  [query scope]
  (when-let [parse (case scope :bpm bpm-pred :duration duration-pred nil)]
    (when (some #(nil? (parse %)) (tokens query scope))
      :unparsed)))

(def sort-columns
  "The row keys the table sorts by."
  #{:title :artist :album :bpm :key :genre :duration-s :tc-start-s :tc-end-s :timecode?})

(defn- sort-value
  [column global-bpm r]
  (case column
    (:bpm :tc-start-s :tc-end-s) (some-> (get r column) double)
    :duration-s (row-seconds r global-bpm)
    :timecode? (if (:timecode? r) 0 1)
    (some-> (get r column) str/lower-case)))

(defn- compare-empty-last [a b]
  (cond (and (nil? a) (nil? b)) 0
        (nil? a) 1
        (nil? b) -1
        :else (compare a b)))

(defn sort-rows
  "rows sorted by {:keys [column dir]}: text without case, numbers as numbers,
   empty values last, ties by title then id, an unknown column by title."
  [rows {:keys [column dir]} global-bpm]
  (let [column (if (contains? sort-columns column) column :title)
        desc? (= :desc dir)
        decorated (mapv (fn [r]
                          [(sort-value column global-bpm r)
                           (some-> (:title r) str/lower-case)
                           (str (:id r))
                           r])
                        rows)
        cmp (fn [[va ta ia] [vb tb ib]]
              (let [c (long (cond (and (nil? va) (nil? vb)) 0
                                  (nil? va) 1
                                  (nil? vb) -1
                                  desc? (compare vb va)
                                  :else (compare va vb)))]
                (if (zero? c)
                  (let [c (long (compare-empty-last ta tb))]
                    (if (zero? c) (compare ia ib) c))
                  c)))]
    (mapv peek (sort cmp decorated))))

(defn visible-ids
  "The ids of state's shows the Shows table shows, in its order (its query,
   scope and sort at the BPM), for the next and selection handlers."
  [state]
  (let [{:keys [query scope] sort-spec :sort} (get-in state [:ui :shows])
        global-bpm (ex/bpm state)
        shown (filter-rows (rows (get-in state [:chains :shows])) query scope global-bpm)]
    (mapv :id (sort-rows shown sort-spec global-bpm))))
