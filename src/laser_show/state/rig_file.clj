(ns laser-show.state.rig-file
  "The rig as a document of its own (D-30): the projectors, their order,
   safety zones, calibration and group membership belong to the machine, the
   show is the art. Pure; the file is state.rig-store's. It holds the rig paths
   (rig-paths) and a copy of the groups the rig's lasers are in (group-copy)."
  (:require [clojure.string :as str]
            [clojure.walk :as cwalk]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.safety :as safety]
            [laser-show.routing.refs :as refs]
            [laser-show.routing.rig :as rig]
            [laser-show.state.domains :as domains]))

(def ^:private rig-rows
  (filterv #(= :rig (:owner %)) domains/document-paths))

(def rig-paths
  "The rig's paths in state, domains/document-paths' :owner :rig: what the
   rig file holds. A show's zip still carries a copy of them (Q-ZR-2)."
  (mapv :path rig-rows))

(defn- listed-groups
  [state]
  (into #{}
        (mapcat rig/custom-refs)
        (concat (vals (:projectors state)) (vals (:virtual-projectors state)))))

(defn group-copy
  "The rig's copy of the groups its lasers are in: fallback (the previous
   copy) with the show's definitions over it, kept to the groups some laser
   lists. Membership is the rig's, definitions the show's (spec 01 §12)."
  ([state] (group-copy state (get-in state [:rig-file :group-copy])))
  ([state fallback]
   (select-keys (merge fallback (:zone-groups state)) (listed-groups state))))

(defn with-group-copy
  "state with [:rig-file :group-copy] brought to group-copy from fallback
   (the copy itself by default), keeping its map when equal."
  ([state] (with-group-copy state (get-in state [:rig-file :group-copy])))
  ([state fallback]
   (let [copy (group-copy state fallback)]
     (if (= copy (get-in state [:rig-file :group-copy] {}))
       state
       (assoc-in state [:rig-file :group-copy] copy)))))

(defn rig-document
  "The rig file's contents for state (09 §8): {:projectors :virtual-projectors
   :rig :chains {:projector-effects} :zone-groups (the group copy)}."
  [state]
  (reduce (fn [doc path] (assoc-in doc path (get-in state path)))
          {:zone-groups (group-copy state)}
          rig-paths))

(defn rig-changed?
  "Did the rig the file holds change from old to new: a rig path (an equal
   value rebuilt doesn't count), or the definition of a group its lasers are
   in?"
  [old new]
  (boolean
   (or (some #(domains/differs? (get-in old %) (get-in new %)) rig-paths)
       (and (or (not (identical? (:zone-groups old) (:zone-groups new)))
                (not (identical? (get-in old [:rig-file :group-copy]) (get-in new [:rig-file :group-copy]))))
            (not= (group-copy old) (group-copy new))))))

(defn- free-id
  [taken id p]
  (if (rig/idn? p)
    (rig/unique-projector-id taken (:host p) (:service-id p))
    (rig/unique-projector-id taken id)))

(defn pin-map
  "{show-id rig-id} for each laser of a show's hardware.edn: the one here
   with its stable id (rig/settled-ids); one not here keeps its id while free,
   else gets a free one, so its pins reach nothing here."
  [state hardware]
  (let [show (or (:projectors hardware) {})
        here (or (:projectors state) {})
        here-by-sid (into {} (map (fn [[id sid]] [sid id])) (rig/settled-ids here))
        matched (into {} (keep (fn [[id sid]] (when-let [r (get here-by-sid sid)] [id r]))) (rig/settled-ids show))]
    (reduce (fn [m [id p]]
              (cond
                (contains? m id) m
                (not (contains? here id)) (assoc m id id)
                :else (assoc m id (free-id (into (set (keys here)) (concat (keys show) (vals m))) id p))))
            matched
            (sort-by (comp str key) show))))

(defn rename-pins
  "state with every pin to one of a show's lasers naming its id here
   (pin-map), wherever refs/replace-refs finds one, so pins follow units, not
   addresses (S-ZR-5). identical? when nothing is renamed."
  [state hardware]
  (refs/replace-refs state (into {}
                                 (keep (fn [[s r]] (when (not= s r) [(rig/laser-ref s) (rig/laser-ref r)])))
                                 (pin-map state hardware))))

(defn set-up?
  "Is the rig set up: is some laser turned on (rig/enabled?), or does the
   stored order list one (a rig set up from a show, its lasers still off)?"
  [state]
  (boolean (or (some rig/enabled? (vals (:projectors state)))
               (seq (get-in state [:rig :order])))))

(defn- show-lasers
  [hardware]
  (rig/enabled-order (or (:projectors hardware) {}) (get-in hardware [:rig :order])))

(defn- readable-zone
  [zone]
  (try (safety/normalize zone)
       (catch Exception _ ::unreadable)))

(defn- incoming-safety
  [p]
  (if (contains? p :safety)
    (let [zone (readable-zone (:safety p))]
      (if (= ::unreadable zone) p (assoc p :safety zone)))
    p))

(def ^:private identity-keys
  [:host :port :service-id :service-name :unit-id :stable-id :driver :driver-config])

(def ^:private kept-here-keys
  (conj identity-keys :enabled?))

(defn- matched-by-ip
  [state hardware]
  (let [here (set (vals (rig/settled-ids (:projectors state))))
        sids (rig/settled-ids (:projectors hardware))]
    (filterv #(let [[kind :as sid] (get sids %)] (and (= :host kind) (contains? here sid)))
             (show-lasers hardware))))

(defn- unreadable-zones
  [hardware]
  (filterv #(let [p (get-in hardware [:projectors %])]
              (and (contains? p :safety) (= ::unreadable (readable-zone (:safety p)))))
           (show-lasers hardware)))

(defn set-up-question
  "What the set-up question says of a show's hardware on this rig:
   {:lasers [name …] (in the show's order) :matched-by-ip [{:name :host}]
   :unreadable [name …]}, or nil when the show was made with no laser on."
  [state hardware]
  (when-let [ids (seq (show-lasers hardware))]
    (let [name-of #(rig/projector-name hardware %)]
      {:lasers (mapv name-of ids)
       :matched-by-ip (mapv (fn [id] {:name (name-of id) :host (get-in hardware [:projectors id :host])})
                            (matched-by-ip state hardware))
       :unreadable (mapv name-of (unreadable-zones hardware))})))

(defn- renamed-since
  [pins-then pins]
  (into {}
        (keep (fn [[s r]]
                (let [then (get pins-then s r)]
                  (when (not= then r) [(rig/laser-ref then) (rig/laser-ref r)]))))
        pins))

(defn- bring-lasers
  [state hardware chains ids pins]
  (let [brought (set ids)]
    (as-> state s
      (reduce (fn [s id]
                (let [r (get pins id id)
                      show-p (incoming-safety (get-in hardware [:projectors id]))
                      here (get-in s [:projectors r])]
                  (cond-> (assoc-in s [:projectors r] (if here
                                                        (merge (apply dissoc show-p kept-here-keys) (select-keys here kept-here-keys))
                                                        (assoc show-p :enabled? false)))
                    (get chains id) (assoc-in [:chains :projector-effects r] (get chains id)))))
              s
              ids)
      (reduce-kv (fn [s vp-id vp]
                   (if (contains? brought (:parent-projector-id vp))
                     (assoc-in s [:virtual-projectors vp-id] (update vp :parent-projector-id #(get pins % %)))
                     s))
                 s
                 (or (:virtual-projectors hardware) {})))))

(defn set-up-from-show
  "state with a show's rig as this rig (Set up rig, 09 §7): its lasers at
   pin-map's ids (a new one off, one here keeping its On), its order, middle
   laser and split width; pins-then pins follow. chains: its calibration."
  [state hardware chains pins-then]
  (let [pins (pin-map state hardware)
        ids (show-lasers hardware)
        rig-of-show (:rig hardware)]
    (-> state
        (bring-lasers hardware chains ids pins)
        (assoc-in [:rig :order] (mapv #(get pins % %) ids))
        (update :rig merge (select-keys rig-of-show [:middle :split-width]))
        (refs/replace-refs (renamed-since pins-then pins)))))

(defn- name-key
  [n]
  (let [k (str/lower-case (str/trim (str n)))]
    (when-not (str/blank? k) k)))

(defn- listing
  [state group]
  (into [] (comp (filter #(some #{group} (rig/custom-refs (val %)))) (map key)) (:projectors state)))

(defn- ref-owners
  [state]
  (refs/chain-ref-usage (get-in state [:chains :cue-chains]) (get-in state [:chains :effect-chains])
                        (get-in state [:chains :shows])))

(defn- owner-counts
  [usage ref]
  (let [{:keys [cues effect-cells shows]} (get usage ref)]
    (cond-> {:cues (count cues)}
      (seq effect-cells) (assoc :effect-cells (count effect-cells))
      (seq shows) (assoc :shows (count shows)))))

(defn- by-name [k]
  (fn [row] [(or (name-key (:name row)) "") (str (get row k))]))

(defn- groups-without-lasers
  [state usage]
  (let [listed (listed-groups state)
        rig-groups (sort-by (comp str key) (group-copy state))]
    (->> (:zone-groups state)
         (remove (comp rig/derived-ref? key))
         (filter (fn [[id _]] (and (contains? usage id) (not (contains? listed id)))))
         (map (fn [[id g]]
                (let [k (name-key (:name g))
                      same (when k (some (fn [[rid rg]] (when (and (not= rid id) (= k (name-key (:name rg)))) [rid rg])) rig-groups))]
                  (cond-> (merge {:group-id id :name (:name g)} (owner-counts usage id))
                    same (assoc :same-name {:group-id (first same) :name (:name (second same))
                                            :lasers (count (listing state (first same)))})))))
         (sort-by (by-name :group-id))
         vec)))

(defn- missing-pins
  [state hardware usage]
  (let [show-id (into {} (map (fn [[s r]] [r s])) (pin-map state hardware))]
    (->> (keys usage)
         (keep (fn [ref]
                 (when-let [id (rig/laser-of ref)]
                   (when-not (contains? (:projectors state) id)
                     (merge {:ref ref :name (rig/projector-name hardware (get show-id id id))} (owner-counts usage ref))))))
         (sort-by (by-name :ref))
         vec)))

(defn- strip-ids
  [items]
  (cwalk/postwalk #(if (map? %) (dissoc % :id :collapsed?) %) (vec items)))

(defn- setup-differs
  [state hardware chains]
  (let [pins (pin-map state hardware)]
    (into []
          (keep (fn [s]
                  (let [r (get pins s)]
                    (when (contains? (:projectors state) r)
                      (let [show-zone (readable-zone (get-in hardware [:projectors s :safety]))
                            what (cond-> #{}
                                   (not= show-zone (readable-zone (get-in state [:projectors r :safety]))) (conj :safety)
                                   (not= (strip-ids (get-in chains [s :items]))
                                         (strip-ids (get-in state [:chains :projector-effects r :items])))
                                   (conj :calibration))]
                        (when (seq what)
                          (cond-> {:projector-id r :name (rig/projector-name state r) :what what}
                            (= ::unreadable show-zone) (assoc :unreadable? true))))))))
          (show-lasers hardware))))

(defn match-report
  "What doesn't fit when a show (hardware.edn, calibration chains) is open
   on this rig (09 §8): {:file :show-lasers :rig-lasers :groups-without-lasers
   :missing-pins :rig-groups-not-in-show :setup-differs :matched-by-ip :new-lasers}."
  [state hardware chains]
  (let [pins (pin-map state hardware)
        usage (ref-owners state)
        without (groups-without-lasers state usage)
        offered (into #{} (keep #(get-in % [:same-name :group-id])) without)
        file (get-in state [:project :current-file])]
    {:file (when file (last (str/split (str file) #"[/\\]")))
     :show-lasers (count (show-lasers hardware))
     :rig-lasers (count (filter rig/enabled? (vals (:projectors state))))
     :groups-without-lasers without
     :missing-pins (missing-pins state hardware usage)
     :rig-groups-not-in-show (->> (group-copy state)
                                  (remove (fn [[id _]] (or (contains? (:zone-groups state) id) (contains? offered id))))
                                  (map (fn [[id g]] {:group-id id :name (:name g) :lasers (count (listing state id))}))
                                  (sort-by (by-name :group-id))
                                  vec)
     :setup-differs (setup-differs state hardware chains)
     :matched-by-ip (mapv (fn [id] {:name (rig/projector-name hardware id) :host (get-in hardware [:projectors id :host])})
                          (matched-by-ip state hardware))
     :new-lasers (filterv #(not (contains? (:projectors state) (get pins %))) (show-lasers hardware))}))

(defn warning-count
  "How many ⚠ rows a report has: a group with no laser here, a pinned laser
   that isn't here. The report opens after an Open only with one."
  [report]
  (+ (count (:groups-without-lasers report)) (count (:missing-pins report))))

(defn import-new-lasers
  "state with the show's lasers this rig lacks brought on at their pins'
   ids, after the rest by IP, each off, with the show's zone and calibration;
   a laser already here and the order never change."
  [state hardware chains pins-then]
  (let [pins (pin-map state hardware)
        ids (filterv #(not (contains? (:projectors state) (get pins %))) (show-lasers hardware))]
    (-> state
        (bring-lasers hardware chains ids pins)
        (refs/replace-refs (renamed-since pins-then pins)))))

(defn use-show-setup
  "state with the show's safety zone (safety/normalize) and calibration for
   projector-id, nothing else; nil when the show has no laser with its stable
   id or its zone can't be read."
  [state hardware chains projector-id]
  (when-let [s (and (contains? (:projectors state) projector-id)
                    (some (fn [[s r]] (when (= r projector-id) s)) (pin-map state hardware)))]
    (let [p (get-in hardware [:projectors s])
          zone (when (contains? p :safety) (readable-zone (:safety p)))
          chain (get chains s)]
      (when-not (= ::unreadable zone)
        (cond-> state
          zone (assoc-in [:projectors projector-id :safety] zone)
          (nil? zone) (update-in [:projectors projector-id] dissoc :safety)
          chain (assoc-in [:chains :projector-effects projector-id] chain)
          (nil? chain) (update-in [:chains :projector-effects] dissoc projector-id))))))

(defn adopt-group
  "state with the show's group group-id on the lasers in this rig's group
   from (Use this rig's \"Graphics\"): each projector and virtual projector
   that lists from lists group-id too, and a tag's group its tag."
  [state group-id from]
  (if (or (nil? group-id) (nil? from) (rig/derived-ref? group-id) (rig/derived-ref? from))
    state
    (let [adopt (fn [outputs]
                  (reduce-kv (fn [m id o]
                               (if (and (some #{from} (:zone-groups o)) (not (some #{group-id} (:zone-groups o))))
                                 (assoc m id (if-let [tag (some (fn [[t g]] (when (= g group-id) t)) rig/tag-groups)]
                                               (rig/with-switch o tag true)
                                               (update o :zone-groups #(conj (vec %) group-id))))
                                 m))
                             outputs
                             outputs))]
      (cond-> (update state :projectors adopt)
        (contains? state :virtual-projectors) (update :virtual-projectors adopt)))))

(defn add-groups-to-show
  "state with this rig's groups group-ids (their copy's definitions) in the
   show (Add them to this show)."
  [state group-ids]
  (let [copy (group-copy state)]
    (reduce (fn [s id]
              (if (and (contains? copy id) (not (contains? (:zone-groups s) id)))
                (assoc-in s [:zone-groups id] (get copy id))
                s))
            state
            group-ids)))

(defn repin
  "state with every reference to from, a laser not here, pinned to to: a
   laser here or :all (refs/replace-refs)."
  [state from to]
  (if (and (rig/laser-of from)
           (not= from to)
           (or (= :all to) (and (rig/laser-of to) (rig/known-ref? state to))))
    (refs/replace-refs state {from to})
    state))

(defn- map-or-nil? [v]
  (or (nil? v) (map? v)))

(defn valid-rig-document?
  "Is doc shaped like a rig file: a map whose :projectors is a map
   (rig-document always writes it) of a map for each projector, with maps
   (or nothing) at the rig's other paths and :zone-groups?"
  [doc]
  (and (map? doc)
       (map? (:projectors doc))
       (every? #(map-or-nil? (get-in doc %)) (into [[:chains] [:zone-groups]] rig-paths))
       (every? map? (vals (:projectors doc)))))

(defn apply-rig-document
  "state with its rig paths replaced by doc's (missing: initial;
   :merge-defaults? keys: defaults), the file's group copy at [:rig-file
   :group-copy], keyframes filled. The show's paths stay."
  [state doc]
  (let [initial (domains/build-initial-state)]
    (-> (reduce (fn [s {:keys [path] :as row}]
                  (assoc-in s path (domains/loaded-value row (get-in initial path) (get-in doc path))))
                state
                rig-rows)
        (assoc-in [:rig-file :group-copy] (or (:zone-groups doc) {}))
        (update-in [:chains :projector-effects] kf/filled))))
