(ns laser-show.routing.targets
  "Targets (zones plan Z4, plans/2026-11-19-zones/06@e842569c §4.1, spec 01 §1, §2):
   where content goes, and where that came from. Pure, and it requires
   only timeline.takes, which requires nothing, so the rig, the timeline
   and the vibes can all read a target.

   A target is nil (inherit), one ref, or several refs (their union), in
   normal form (normalize-target): nil, a keyword, or a vector of 2 or more
   distinct keywords sorted by namespace and name. Frame keys are targets in
   normal form.

   Inheriting (spec §2, resolve-item): an item's own :target, else its
   track's (walking up its folders, track-targets), else its parent group's
   resolution, else the cue's fallback (cue-fallback): the cue's :target,
   its grid column's default, the show's, All. Each resolution says where it
   came from, {:target t :from level :via id}, for the editors' \"from
   column 3\"."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.timeline.takes :as takes]))

(defn normalize-target
  "A target in normal form: nil stays nil and a keyword stays itself; a
   collection becomes its distinct keywords sorted by namespace and name (the
   refs with no namespace first): one keyword when one is left, nil when none
   is. Frame keys are targets in normal form, so two items with the same refs
   in another order share a key."
  [t]
  (if (or (sequential? t) (set? t))
    (let [refs (sort-by (juxt namespace name) (into [] (comp (filter keyword?) (distinct)) t))]
      (case (count refs)
        0 nil
        1 (first refs)
        (vec refs)))
    t))

(defn key-refs
  "The refs a frame key names: [k] for a keyword, k itself for a vector."
  [k]
  (cond
    (vector? k) k
    (nil? k) []
    :else [k]))

(defn target-refs
  "The refs target t names, in normal form's order: [] for nil."
  [t]
  (key-refs (normalize-target t)))

(defn toggle
  "t with ref added, or taken out when t names it, in normal form: :auto/left
   and :auto/right give [:auto/left :auto/right]; taking out the last ref
   gives nil."
  [t ref]
  (let [refs (target-refs t)]
    (normalize-target (if (some #{ref} refs) (remove #{ref} refs) (conj refs ref)))))

(def ^:private default-resolution
  {:target :all :from :default})

(defn cue-fallback
  "Spec §2's levels 4-7, worked out once per cue render: {:target :from},
   the cue's own target (:from :cue), else the grid column's default
   (:column, with :via col when it is given), else the show's
   ([:config :default-target], :show), else :all (:default). Each in normal
   form; an empty one (nil, []) is unset."
  ([cue-target column-target show-target]
   (cue-fallback cue-target column-target show-target nil))
  ([cue-target column-target show-target col]
   (if-let [t (normalize-target cue-target)]
     {:target t :from :cue}
     (if-let [t (normalize-target column-target)]
       (cond-> {:target t :from :column} (some? col) (assoc :via col))
       (if-let [t (normalize-target show-target)]
         {:target t :from :show}
         default-resolution)))))

(defn resolve-item
  "Spec §2 for one item, group or clip: {:target t :from level :via id},
   its own target own (:from :item); else track's ({:target :via}, what
   track-targets gives its track: :from :track, :via the track or folder
   that set it); else parent, its parent group's resolution as a child sees
   it (inherited); else fallback (cue-fallback), All without one. :target is
   in normal form, never nil."
  [own track parent fallback]
  (if-let [t (normalize-target own)]
    {:target t :from :item}
    (if-let [t (normalize-target (:target track))]
      {:target t :from :track :via (:via track)}
      (or parent fallback default-resolution))))

(defn inherited
  "res, a group's resolution, as the group's children see it: the group's
   own target becomes {:from :group :via group-id}; one it inherited passes
   through, so a child says where it really came from (06 SQ-6)."
  [res group-id]
  (if (= :item (:from res))
    {:target (:target res) :from :group :via group-id}
    res))

(defn- index-tracks
  [tracks]
  (letfn [(walk [index parent-id ts]
            (reduce (fn [index t]
                      (if-not (map? t)
                        index
                        (let [tid (:id t)]
                          (cond-> index
                            (some? tid) (assoc-in [:id->track tid] t)
                            (and (some? tid) (some? parent-id)) (assoc-in [:id->parent tid] parent-id)
                            (seq (:items t)) (walk tid (:items t))))))
                    index
                    ts))]
    (walk {:id->track {} :id->parent {}} nil tracks)))

(defn- track-target
  [{:keys [id->track id->parent]} id]
  (loop [curr id
         seen #{}]
    (when (and (some? curr) (not (contains? seen curr)))
      (when-let [t (get id->track curr)]
        (if-let [target (normalize-target (:target t))]
          {:target target :via curr}
          (recur (get id->parent curr) (conj seen curr)))))))

(defn- compute-track-targets [tracks]
  (let [index (index-tracks tracks)]
    (into {}
          (keep (fn [id] (when-let [r (track-target index id)] [id r])))
          (keys (:id->track index)))))

(def ^:private track-cache-size 8)

(defonce ^:private !track-cache
  (atom []))

(defn track-targets
  "{track-id {:target :via}} for every track or folder whose own :target, or
   a folder's above it, is set; :via is the one that set it. A track's
   folders are the ones it is nested in. Worked out once per cue render
   (it replaces the walk every item made), and kept while tracks is
   identical?."
  [tracks]
  (if (empty? tracks)
    {}
    (if-let [[_ result] (u/seek #(identical? tracks (first %)) @!track-cache)]
      result
      (let [result (compute-track-targets tracks)]
        (swap! !track-cache #(into [[tracks result]] (take (dec track-cache-size)) %))
        result))))

(defn- track-names
  [tracks]
  (into {}
        (keep (fn [t] (when (and (map? t) (some? (:id t)))
                        [(:id t) {:name (:name t)
                                  :folder? (or (= :group (:type t)) (contains? t :items))}])))
        (tree-seq #(seq (:items %)) :items {:items tracks})))

(defn- named
  [res group-names tracks-by-id]
  (case (:from res)
    :group (assoc res :via-name (get group-names (:via res)))
    :track (let [{:keys [name folder?]} (get tracks-by-id (:via res))]
             (assoc res :via-name name :via-folder? folder?))
    res))

(defn explain-cue
  "How each level of cue resolves, for the editors: {:cue (cue-fallback of
   the cue's own target, its column's col-target and the show's show-target)
   :items {id res} (every item, group and clip, at any depth: resolve-item)
   :tracks {id res} (a track's or folder's own target, :from :item; else its
   folder's, :from :track :via it; else the cue's) :item-inherits and
   :track-inherits {id res} (what each would inherit were its own target
   cleared: what its chip's Inherit says)}. A res from a group, track or
   folder also carries :via-name, and :via-folder? for a track."
  ([cue col-target show-target]
   (explain-cue cue col-target show-target nil))
  ([cue col-target show-target col]
   (let [fallback (cue-fallback (:target cue) col-target show-target col)
         tracks (:tracks cue)
         by-track (track-targets tracks)
         tracks-by-id (track-names tracks)
         walk (fn walk [acc parent nodes]
                (reduce (fn [acc node]
                          (if-not (map? node)
                            acc
                            (let [track (get by-track (:track-id node))
                                  res (resolve-item (:target node) track parent fallback)
                                  acc (cond-> acc
                                        (some? (:id node)) (-> (assoc-in [:items (:id node)] res)
                                                               (assoc-in [:inherits (:id node)] (resolve-item nil track parent fallback))
                                                               (assoc-in [:names (:id node)] (:name node))))]
                              (if (= :group (:type node))
                                (walk acc (inherited res (:id node)) (:items node))
                                acc))))
                        acc
                        nodes))
         {:keys [items inherits] group-names :names} (walk {:items {} :inherits {} :names {}} nil (:items cue))
         index (index-tracks tracks)
         track-res (fn [id r]
                     (cond
                       (and r (= id (:via r))) {:target (:target r) :from :item}
                       r (named {:target (:target r) :from :track :via (:via r)} group-names tracks-by-id)
                       :else fallback))]
     {:cue fallback
      :items (update-vals items #(named % group-names tracks-by-id))
      :item-inherits (update-vals inherits #(named % group-names tracks-by-id))
      :tracks (into {} (map (fn [id] [id (track-res id (get by-track id))])) (keys tracks-by-id))
      :track-inherits (into {}
                            (map (fn [id] [id (track-res id (track-target index (get-in index [:id->parent id])))]))
                            (keys tracks-by-id))})))

(defn cue-refs
  "Every ref cue's content can draw to: the resolution (spec §2) of each of
   its presets, at any depth, on or off and on muted tracks too, its column's
   default col-target and the show's show-target included; not an item
   that makes no light of its own (takes/no-light-types: a press, an FX or
   automation item, a BLACKOUT). An :fx item's reach counts through its
   effect cell's own refs (the grid cell :fx/cell names), not here. What
   \"used by\" and the audience rule count. A cue with no preset draws nowhere: #{}. (routing.refs/cue-refs
   is the refs a cue's own data names.)"
  [cue col-target show-target]
  (let [fallback (cue-fallback (:target cue) col-target show-target)
        by-track (track-targets (:tracks cue))]
    (letfn [(refs [parent nodes]
              (mapcat (fn [node]
                        (when (and (map? node) (not (contains? takes/no-light-types (:type node))))
                          (let [res (resolve-item (:target node) (get by-track (:track-id node)) parent fallback)]
                            (if (= :group (:type node))
                              (refs (inherited res (:id node)) (:items node))
                              (key-refs (:target res))))))
                      nodes))]
      (set (refs nil (:items cue))))))

(defn names
  "What the text functions read: {:groups {ref group} (Z2's target-groups,
   by id: :name, :kind) :order [ref …] (target-groups' order) :places
   {laser-ref n} (each laser's place, from 1, in target-groups' rig order)}."
  [target-groups]
  {:groups (u/map-into :id target-groups)
   :order (mapv :id target-groups)
   :places (into {} (map-indexed (fn [i g] [(:id g) (inc i)])) (filter #(= :laser (:kind %)) target-groups))})

(defn- capitalized [s]
  (if (str/blank? s) s (str (str/upper-case (subs s 0 1)) (subs s 1))))

(defn ref-name
  "What ref is called: All, a group or laser by its name (\"Left\", \"Laser
   2\"), one the show no longer has as \"Front (missing)\"."
  [names ref]
  (cond
    (contains? (:groups names) ref) (get-in names [:groups ref :name])
    (= :all ref) "All"
    (keyword? ref) (str (capitalized (name ref)) " (missing)")
    :else (str ref)))

(defn target-text
  "What target t says (§7.1): its refs by name, joined by \" + \":
   \"Left + Right\", \"Graphics\". nil for nil."
  [names t]
  (let [refs (sort-by str (target-refs t))]
    (when (seq refs)
      (str/join " + " (map #(ref-name names %) refs)))))

(defn from-text
  "Where a resolution came from, as the chips say it: \"from column 3\",
   \"from the cue\", \"from the show default\", \"from group Pair\", \"from
   folder Beat\", \"from track Kick\"; nil for a level's own target and for
   All with nothing set."
  [{:keys [from via via-name via-folder?]}]
  (case from
    :column (if (some? via) (str "from column " (inc (long via))) "from the column")
    :cue "from the cue"
    :show "from the show default"
    :group (str "from group " (or via-name "…"))
    :track (str "from " (if via-folder? "folder " "track ") (or via-name "…"))
    nil))

(def ^:private auto-short
  {:auto/left "L" :auto/right "R" :auto/center "Ctr" :auto/odd "Odd" :auto/even "Even"})

(defn- cut [n]
  (if (> (count n) 5) (str (subs n 0 5) "…") n))

(defn- short-name
  [names ref]
  (cond
    (contains? auto-short ref) (auto-short ref)
    (= :all ref) "All"
    (contains? (:places names) ref) (str "#" (get-in names [:places ref]))
    :else (cut (or (get-in names [:groups ref :name]) (when (keyword? ref) (name ref)) (str ref)))))

(defn- badge-targets
  [targets]
  (sort-by (juxt (comp boolean vector?) str) (disj (set (map normalize-target targets)) nil :all)))

(defn badge
  "A grid cell's badge (§8.5) for the targets its cue's enabled content
   resolves to: {:text}, each target by short name (Left \"L\", Right \"R\",
   Center \"Ctr\", \"Odd\", \"Even\", a laser by its place \"#2\", All
   \"All\", any other group by its name cut to 5 letters \"Graph…\"), a union joined by \"+\",
   the targets joined by \"/\" (\"L/R\", \"L+R/Graph…\"); nil when
   everything goes to All."
  [names targets]
  (when-let [ts (seq (badge-targets targets))]
    {:text (str/join "/" (map #(str/join "+" (map (fn [r] (short-name names r)) (key-refs %))) ts))}))

(defn badge-tooltip
  "The badge's line in its cell's tooltip (§8.5): each target's text
   (target-text) joined by \" · \": \"Left · Left + Right\". nil when
   there's no badge."
  [names targets]
  (when-let [ts (seq (badge-targets targets))]
    (str/join " · " (map #(target-text names %) ts))))

(defn- content-resolutions
  ([cue col-target show-target]
   (content-resolutions cue col-target show-target nil))
  ([cue col-target show-target col]
   (let [fallback (cue-fallback (:target cue) col-target show-target col)
         by-track (track-targets (:tracks cue))]
     (letfn [(walk [parent nodes]
               (mapcat (fn [node]
                         (when (and (map? node) (not (false? (:enabled? node))))
                           (let [res (resolve-item (:target node) (get by-track (:track-id node)) parent fallback)]
                             (if (= :group (:type node))
                               (walk (inherited res (:id node)) (:items node))
                               [res]))))
                       nodes))]
       (vec (walk nil (:items cue)))))))

(def ^:private from-outside
  #{:column :show :default})

(defn cell-badge
  "The badge of cue, in grid column col (§8.5): badge's {:text} for
   what its content resolves to (content-resolutions), with :targets (those)
   and :inherited? (every one of them comes from the column's default or the
   show's: the badge is dim), then also :from (\"from column 3\"). nil when
   all of it goes to All."
  [names cue col-target show-target col]
  (let [res (content-resolutions cue col-target show-target col)
        ts (into #{} (map :target) res)]
    (when-let [b (badge names ts)]
      (let [inherited? (every? #(contains? from-outside (:from %)) res)]
        (cond-> (assoc b :targets ts :inherited? inherited?)
          inherited? (assoc :from (from-text (first res))))))))

(defn cell-badge-tooltip
  "A cell badge's line in its cell's tooltip: badge-tooltip, then where it
   comes from when it is inherited (\"… · from column 3\"); nil without a
   badge."
  [names {:keys [targets from] :as cell-badge}]
  (when cell-badge
    (when-let [line (badge-tooltip names targets)]
      (cond-> line from (str " · " from)))))
