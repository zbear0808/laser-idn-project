(ns laser-show.rekordbox.match
  "Which show is a rekordbox track's show. Pure. Levels, the first with a
   hit winning: :signature, :isrc, :master-id, :name+duration (within 2 s)
   match; :name and :show-name suggest. More than one show at the winning
   level is :ambiguous, never picked. The rekordbox track id is never used."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u])
  (:import [java.text Normalizer Normalizer$Form]))

(def ^:private feat-word "(?:feat\\.?|ft\\.?|featuring)")

(defn- strip-accents [s]
  (-> (Normalizer/normalize s Normalizer$Form/NFD)
      (str/replace #"\p{M}+" "")))

(defn normalise-name
  "Title or artist for comparing: lower case, accents removed,
   \"(original mix)\" and feat./ft./featuring parts dropped, punctuation
   and whitespace collapsed to single spaces. nil gives \"\"."
  [s]
  (-> (strip-accents (str s))
      (str/lower-case)
      (str/replace #"[\(\[]\s*original mix\s*[\)\]]" " ")
      (str/replace #"\s+-\s+original mix\s*$" " ")
      (str/replace (re-pattern (str "[\\(\\[]\\s*" feat-word "\\s[^\\)\\]]*[\\)\\]]")) " ")
      (str/replace (re-pattern (str "\\s" feat-word "\\s[^\\(\\[]*")) " ")
      (str/replace #"[^\p{L}\p{N}]+" " ")
      (str/trim)))

(defn base-title
  "normalise-name without the version: every (…) and […] part, and a
   trailing \" - … mix/edit/remix/version/dub\", removed. \"Strobe (Radio
   Edit)\" and \"Strobe (Original Mix)\" are both \"strobe\"."
  [s]
  (-> (str s)
      (str/replace #"[\(\[][^\)\]]*[\)\]]" " ")
      (str/replace #"(?i)\s+-\s+[^-]*\b(?:mix|edit|remix|version|dub|rework|vip|bootleg)\s*$" " ")
      (normalise-name)))

(def identity-keys
  "The keys of :show/track (RK-3)."
  [:title :artist :duration-ms :isrc :master-id :signature :usb-path :file-size])

(defn track-identity
  "The :show/track map for a reader track: only identity-keys with a value.
   Never the rekordbox track id, which changes per stick."
  [track]
  (into {}
        (keep (fn [k]
                (let [v (get track k)]
                  (when-not (or (nil? v) (and (string? v) (str/blank? v)))
                    [k v]))))
        identity-keys))

(defn- isrc [s]
  (when s
    (let [v (str/upper-case (str/replace (str s) #"[\s-]" ""))]
      (when-not (str/blank? v) v))))

(defn present
  "s as trimmed text, or nil when it is nil or blank."
  [s]
  (when (some? s)
    (let [v (str/trim (str s))]
      (when-not (str/blank? v) v))))

(def duration-tolerance-ms 2000)

(defn- same-artist? [a b]
  (= (normalise-name a) (normalise-name b)))

(defn- level
  [track show]
  (if-let [id (:show/track show)]
    (let [eq (fn [f k] (when-let [v (f (get track k))] (= v (f (get id k)))))
          title? (and (present (:title track))
                      (= (normalise-name (:title track)) (normalise-name (:title id))))
          base? (and (present (:title track))
                     (= (base-title (:title track)) (base-title (:title id))))
          artist? (same-artist? (:artist track) (:artist id))
          d1 (:duration-ms track)
          d2 (:duration-ms id)]
      (cond
        (eq present :signature) :signature
        (eq isrc :isrc) :isrc
        (eq present :master-id) :master-id
        (and title? artist? d1 d2
             (<= (Math/abs (- (double d1) (double d2))) duration-tolerance-ms)) :name+duration
        (and base? artist?) :name
        :else nil))
    (let [artist (get-in show [:show/info :artist])]
      (when (and (present (:title track))
                 (or (= (normalise-name (:name show)) (normalise-name (:title track)))
                     (= (normalise-name (:name show)) (base-title (:title track))))
                 (or (nil? (present artist)) (same-artist? artist (:artist track))))
        :show-name))))

(def ^:private levels [:signature :isrc :master-id :name+duration :name :show-name])

(def ^:private matched-levels #{:signature :isrc :master-id :name+duration})

(defn- key-order [ks] (vec (sort-by str ks)))

(defn match-track
  "The show for a track: {:status :matched|:suggested :show-id k :by level},
   {:status :ambiguous :by level :candidates [k …]} (in (str k) order), or
   {:status :none}."
  [shows track]
  (let [hits (group-by first (keep (fn [[k show]] (when-let [l (level track show)] [l k])) shows))]
    (if-let [l (u/seek hits levels)]
      (let [ks (key-order (map second (hits l)))]
        (if (= 1 (count ks))
          {:status (if (matched-levels l) :matched :suggested) :show-id (first ks) :by l}
          {:status :ambiguous :by l :candidates ks}))
      {:status :none})))

(defn find-playlist
  "The playlist with id in the library: searched through :playlists and
   their folders' :children, then :histories. [:history id] names a
   history only (their ids are a separate sequence)."
  [library playlist-id]
  (let [history? (and (vector? playlist-id) (= :history (first playlist-id)))
        id (if history? (second playlist-id) playlist-id)
        walk (fn walk [nodes]
               (some (fn [p] (if (= id (:id p)) p (walk (:children p)))) nodes))]
    (if history?
      (walk (:histories library))
      (or (walk (:playlists library)) (walk (:histories library))))))

(defn claimed-by
  "Index of the row whose choice is show-id, or nil."
  [rows show-id]
  (some #(when (= show-id (get-in % [:choice :show-id])) (:index %)) rows))

(defn match-playlist
  "The import dialog's rows in playlist order, [{:index :track-key :track
   :match :choice} …]: :matched picks its show unless an earlier row has it,
   :none is :new, a repeated track is :skip; missing keys are left out."
  [shows library playlist-id]
  (let [tracks (:tracks library)
        track-keys (keep #(when (contains? tracks %) %) (:tracks (find-playlist library playlist-id)))]
    (reduce (fn [rows k]
              (let [track (get tracks k)
                    m (match-track shows track)
                    i (count rows)
                    dup (some #(when (= k (:track-key %)) (:index %)) rows)
                    claim (when (= :matched (:status m)) (claimed-by rows (:show-id m)))
                    [m choice] (cond
                                 dup [m :skip]
                                 claim [(assoc m :status :suggested :claimed-by claim) nil]
                                 :else [m (case (:status m)
                                            :matched {:show-id (:show-id m)}
                                            :none :new
                                            nil)])]
                (conj rows (cond-> {:index i :track-key k :track track :match m :choice choice}
                             dup (assoc :duplicate-of dup)))))
            []
            track-keys)))
