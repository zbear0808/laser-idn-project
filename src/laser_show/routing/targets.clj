(ns laser-show.routing.targets
  "Targets: where content goes and where that came from. Pure; it requires
   only timeline.takes. A target is nil (inherit), a ref, or a sorted vector
   of 2 or more refs (normalize-target). An item inherits its own, its
   track's, its group's, then the cue's (or its step's), column's, show's and
   All (resolve-item), each {:target :from :via}."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn normalize-target
  "A target in normal form: nil, a keyword, or 2 or more distinct keywords
   sorted by namespace and name (unnamespaced first); frame keys are these."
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

(def rest-step
  "What routing.target-steps/target-at gives for a step that lights no row:
   a rest."
  ::rest)

(def ^:private rest-resolution
  {:target nil :from :steps :rest? true})

(defn cue-steps
  "The target steps of cue: its :target-steps when that is a map, else
   nil (no steps, and the cue plays its :target). Every reader of whether a
   cue has steps asks here."
  [cue]
  (when (map? cue)
    (let [ts (:target-steps cue)]
      (when (map? ts) ts))))

(defn steps-rows
  "The rows of target steps ts, top to bottom: its :rows' refs, each once."
  [ts]
  (let [rows (:rows ts)]
    (if (sequential? rows) (vec (distinct (filter keyword? rows))) [])))

(defn steps-reach
  "Every row of target steps ts that some step lights, in row order: where
   a cue with steps can draw, on every step."
  [ts]
  (let [steps (:steps ts)
        lit (into #{} (comp (filter sequential?) cat) (when (sequential? steps) steps))]
    (filterv lit (steps-rows ts))))

(defn cue-fallback
  "{:target :from} of a cue: step-target (:steps; rest-step is {:target nil
   :rest? true}, which falls through to nothing), else its own (:cue), its
   column's (:column, :via col), the show's, else :all; empty is unset."
  ([cue-target column-target show-target]
   (cue-fallback cue-target column-target show-target nil nil))
  ([cue-target column-target show-target col]
   (cue-fallback cue-target column-target show-target col nil))
  ([cue-target column-target show-target col step-target]
   (cond
     (= rest-step step-target) rest-resolution
     (some? step-target) {:target step-target :from :steps}
     :else
     (if-let [t (normalize-target cue-target)]
       {:target t :from :cue}
       (if-let [t (normalize-target column-target)]
         (cond-> {:target t :from :column} (some? col) (assoc :via col))
         (if-let [t (normalize-target show-target)]
           {:target t :from :show}
           default-resolution))))))

(defn- static-fallback
  [cue col-target show-target col]
  (if-let [ts (cue-steps cue)]
    (cue-fallback nil nil nil col (if-let [t (normalize-target (steps-reach ts))] t rest-step))
    (cue-fallback (:target cue) col-target show-target col)))

(defn resolve-item
  "{:target :from :via} of one item: its own, its track's, its parent's as a
   child sees it, else fallback; :target in normal form, nil only for a
   rest (:rest? true), which draws nothing."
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

(def ^:private ^:const track-cache-size 8)

(defonce ^:private !track-cache
  (atom []))

(defn track-targets
  "{track-id {:target :via}} of every track or folder whose own target, or a
   folder's above it, is set; kept while tracks is identical?."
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
  "{:cue :items :tracks :item-inherits :track-inherits} of how each level of
   cue resolves (a cue's steps to every row they light), and what each would
   inherit with its own target cleared: what the editors' chips say."
  ([cue col-target show-target]
   (explain-cue cue col-target show-target nil))
  ([cue col-target show-target col]
   (let [fallback (static-fallback cue col-target show-target col)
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
  "Every ref cue's presets can draw to, on or off, muted, defaults included,
   and every row its steps light, on every step, a :target saved beside them
   too; #{} without a preset. What \"used by\" and the audience rule count."
  [cue col-target show-target]
  (let [fallback (static-fallback cue col-target show-target nil)
        by-track (track-targets (:tracks cue))]
    (letfn [(refs [parent nodes]
              (mapcat (fn [node]
                        (when (and (map? node) (not (contains? takes/no-light-types (:type node))))
                          (let [res (resolve-item (:target node) (get by-track (:track-id node)) parent fallback)]
                            (if (= :group (:type node))
                              (refs (inherited res (:id node)) (:items node))
                              (key-refs (:target res))))))
                      nodes))]
      (let [drawn (set (refs nil (:items cue)))
            ts (cue-steps cue)]
        (if (and (seq drawn) ts)
          (into drawn (concat (steps-reach ts) (target-refs (:target cue))))
          drawn)))))

(defn names
  "What the text functions read: {:groups {ref group} (target-groups,
   by id: :name, :kind) :order [ref …] (target-groups' order) :places
   {laser-ref n} (each laser's place, from 1, in target-groups' rig order)}."
  [target-groups]
  {:groups (u/map-into :id target-groups)
   :order (mapv :id target-groups)
   :places (into {} (map-indexed (fn [i g] [(:id g) (inc (long i))])) (filter #(= :laser (:kind %)) target-groups))})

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
  "What target t says: its refs by name, joined by \" + \":
   \"Left + Right\", \"Graphics\". nil for nil."
  [names t]
  (let [refs (sort-by str (target-refs t))]
    (when (seq refs)
      (str/join " + " (map #(ref-name names %) refs)))))

(defn from-text
  "Where a resolution came from, as the chips say it: \"from column 3\", \"from
   the cue\", \"from group Pair\" …; nil for its own target and a plain All."
  [{:keys [from via via-name via-folder?]}]
  (case from
    :column (if (some? via) (str "from column " (inc (long via))) "from the column")
    :cue "from the cue"
    :steps "from the cue's steps"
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
  "A grid cell's badge {:text} of the targets its enabled content resolves
   to, by short name (\"L\", \"#2\", \"Graph…\"), a union by \"+\", targets by \"/\";
   nil when everything goes to All."
  [names targets]
  (when-let [ts (seq (badge-targets targets))]
    {:text (str/join "/" (map #(str/join "+" (map (fn [r] (short-name names r)) (key-refs %))) ts))}))

(defn badge-tooltip
  "The badge's line in its cell's tooltip: each target's text
   (target-text) joined by \" · \": \"Left · Left + Right\". nil when
   there's no badge."
  [names targets]
  (when-let [ts (seq (badge-targets targets))]
    (str/join " · " (map #(target-text names %) ts))))

(defn- content-resolutions
  ([cue col-target show-target]
   (content-resolutions cue col-target show-target nil))
  ([cue col-target show-target col]
   (let [fallback (static-fallback cue col-target show-target col)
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
  "badge of cue in column col with :targets and :inherited? (all from the
   column's or show's default: dim), then :from; nil when all goes to All."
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
