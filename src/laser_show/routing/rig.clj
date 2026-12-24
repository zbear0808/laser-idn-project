(ns laser-show.routing.rig
  "The rig as data: projectors left to right and the refs they make (:all,
   :auto/left … :auto/even, :auto.laser/<id>, custom groups), each ref's
   entries [projector-id region side]. Pure. routing works them out with each
   laser's scan rate, fit and halves, once per change (cached-routing);
   everything reads entries through resolve-ref and resolve-ref-for."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects.points :as points]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.safety :as safety]
            [laser-show.common.util :as u]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.routing.targets :as targets]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn enabled?
  "The engines' rule: a missing :enabled? counts as on."
  [p]
  (boolean (:enabled? p true)))

(defn zone-set?
  "Was p's safety zone ever set: does it hold :safety? A scanned or added
   projector has none (it can draw anywhere it can reach) until one is written."
  [p]
  (contains? p :safety))

(defn idn-host?
  "Is host one an IDN projector can stream to: a string, not blank?"
  [host]
  (and (string? host) (not (str/blank? host))))

(defn- excluded? [p]
  (true? (:exclude-from-all? p)))

(def tag-groups
  "The tags that are a group's switch: the box and the group's row are one."
  {:crowd-scanning :crowd
   :graphics :graphics})

(def group-tag
  "The tag whose switch a group is (tag-groups inverted), or nil."
  (into {} (map (fn [[t g]] [g t])) tag-groups))

(defn switch-on?
  "Is output's switch for tag on: the tag, or its group (tag-groups)?"
  [output tag]
  (boolean (or (some #{tag} (:tags output))
               (when-let [g (tag-groups tag)] (some #{g} (:zone-groups output))))))

(defn with-switch
  "output with tag, and its group (tag-groups), both set to on?."
  [output tag on?]
  (let [g (tag-groups tag)
        tags (set (:tags output))
        groups (vec (:zone-groups output))]
    (cond-> (assoc output :tags (if on? (conj tags tag) (disj tags tag)))
      g (assoc :zone-groups (cond
                              (not on?) (u/removev #{g} groups)
                              (some #{g} groups) groups
                              :else (conj groups g))))))

(defn audience?
  "Does output (a projector or virtual projector) scan the audience: its
   Scans the audience switch (switch-on?: the tag or Crowd Scanning) is on?"
  [output]
  (switch-on? output :crowd-scanning))

(defn laser-ref
  "The ref of one projector's own group: :auto.laser/<id>."
  [id]
  (keyword "auto.laser" (name id)))

(defn laser-of
  "The projector id of a laser ref, or nil."
  [ref]
  (when (and (keyword? ref) (= "auto.laser" (namespace ref)))
    (keyword (name ref))))

(defn derived-ref?
  "Is ref All or an automatic group (never stored)?"
  [ref]
  (boolean (and (keyword? ref)
                (or (= :all ref) (contains? #{"auto" "auto.laser"} (namespace ref))))))

(defn custom-refs
  "The custom groups an output (projector or virtual projector) lists, in its
   order, each once: never All or an automatic group, which hand-edited
   data may still list."
  [output]
  (into [] (comp (filter keyword?) (remove derived-ref?) (distinct)) (:zone-groups output)))

(defn stored-refs
  "The refs an output reaches by its own settings: :all unless it is
   excluded, then its custom groups."
  [output]
  (cond->> (custom-refs output)
    (not (excluded? output)) (into [:all])))

(def ^{:arglists '([k])
       :doc "routing.targets/key-refs: the refs a frame key names."}
  key-refs
  targets/key-refs)

(def group-defs
  "Names, colours and descriptions of All and the automatic groups. Each
   laser's own group is laser-color, named after its projector."
  {:all {:name "All" :color "#808080" :description "Every laser that's on, except those set to Exclude from All."}
   :auto/left {:name "Left" :color "#4A90D9" :description "The left half of the rig."}
   :auto/right {:name "Right" :color "#D94A4A" :description "The right half of the rig."}
   :auto/center {:name "Center" :color "#4AD94A" :description "The middle laser, or the middle two."}
   :auto/odd {:name "Odd" :color "#F1C40F" :description "Every other laser from the left: 1st, 3rd, 5th…"}
   :auto/even {:name "Even" :color "#1ABC9C" :description "Every other laser from the left: 2nd, 4th…"}})

(def laser-color "#4A6FA5")

(def auto-refs
  "The automatic groups folded from the order, in the order they are listed
   and joined."
  [:auto/left :auto/right :auto/center :auto/odd :auto/even])

(defn display-name
  "What projector, of id, is called: its name, or its id when the name is
   blank or isn't text."
  [projector id]
  (let [n (:name projector)]
    (if (and (string? n) (not (str/blank? n))) n (name id))))

(defn projector-name
  "What projector id in state is called (display-name)."
  [state id]
  (display-name (get-in state [:projectors id]) id))

(defn ref-name
  "What the pickers call ref: \"All\", \"Left\" …, a laser's own group by
   its projector's name, a custom group by its name (or its id)."
  [state ref]
  (cond
    (contains? group-defs ref) (get-in group-defs [ref :name])
    (laser-of ref) (projector-name state (laser-of ref))
    :else (let [n (get-in state [:zone-groups ref :name])]
            (cond
              (and (string? n) (not (str/blank? n))) n
              (keyword? ref) (name ref)
              :else (str ref)))))

(defn known-ref?
  "Is ref something a cue can be sent to: All, an automatic group, the
   group of a projector that exists, or a stored group?"
  [state ref]
  (or (contains? group-defs ref)
      (when-let [id (laser-of ref)] (contains? (:projectors state) id))
      (contains? (:zone-groups state) ref)))

(defn- usable-unit-id
  [unit-id]
  (when (string? unit-id)
    (let [tokens (remove str/blank? (str/split (str/upper-case unit-id) #"\s+"))]
      (when (and (seq tokens) (not-every? #{"00"} tokens) (not-every? #{"FF"} tokens))
        (str/join " " tokens)))))

(defn output-number
  "A projector's IDN service id as its scan and stable ids number it: the
   integer, else 0 (a hand-added projector has none)."
  [service-id]
  (if (integer? service-id) service-id 0))

(defn stable-id
  "[:unit \"0A 1B …\" s] when the unit id is usable, else [:host host s],
   where s is the service id (0 without one)."
  [{:keys [unit-id service-id host]}]
  (let [s (output-number service-id)]
    (if-let [u (usable-unit-id unit-id)]
      [:unit u s]
      [:host host s])))

(defn manual-stable-id
  "The stable id of a projector of another driver than IDN added by hand:
   [:manual driver projector-id],
   its own, so a scan never matches it and two never share one."
  [driver projector-id]
  [:manual driver projector-id])

(defn driver-id
  "The id of the driver a projector, a scanned device or the add dialog's
   data names: its :driver, :idn without one. An explicit nil stays nil, so
   a projector saved with one opens no output (not installed)."
  [m]
  (get m :driver :idn))

(defn idn?
  "Is m (a projector, a scanned device or the add dialog's data) IDN's?"
  [m]
  (= :idn (driver-id m)))

(defn output-key
  "The key of a projector's output in a scan: [host service] for IDN,
   [driver device-key output-id] for another driver. A manually added
   non-IDN projector has no scan key. Popping the output gives its device."
  [{:keys [host service-id stable-id driver] :as p}]
  (if (idn? p)
    (when host [host (output-number service-id)])
    (let [[kind d k o] stable-id]
      (when (and (= :device kind) (= driver d) (some? k) (some? o)) [d k o]))))

(defn identity-label
  "How a projector's stable id reads: \"Unit 0A 1B … · output 1\", \"IP 10.0.0.5
   · output 1 (the device sends no unit id)\", \"Added by hand: …\" or \"Device
   NV-00123 · output 0\"; why goes inside the parentheses."
  ([p] (identity-label p nil))
  ([p why]
   (let [[kind v s o] (or (:stable-id p) (stable-id p))]
     (case kind
       :unit (let [tokens (str/split v #" ")]
               (str "Unit " (if (> (count tokens) 4) (str (str/join " " (take 4 tokens)) " …") v)
                    " · output " s))
       :manual "Added by hand: a scan doesn't look for it"
       :device (str "Device " s " · output " o)
       (str "IP " v " · output " s " (the device sends no unit id" why ")")))))

(defn- ipv4
  [host]
  (when (string? host)
    (when-let [[_ & parts] (re-matches #"(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})" (str/trim host))]
      (let [nums (mapv parse-long parts)]
        (when (every? #(<= 0 % 255) nums) nums)))))

(defn- id-text [id]
  (if (keyword? id) (str (symbol id)) (str id)))

(defn- ipv4-first
  [ip]
  [(if ip 0 1) (or ip [0 0 0 0])])

(defn- placement-key
  [id p]
  (let [ip (ipv4 (:host p))
        n (:name p)]
    (conj (ipv4-first ip)
          (if ip "" (str/lower-case (str (:host p))))
          (if (string? n) (str/lower-case n) "")
          (output-number (:service-id p))
          (id-text id))))

(defn effective-order
  "The projectors from left to right: the stored order (ids that still
   exist, each once), then every other projector by placement-key: by IP,
   then name. So a newly found laser lands after the placed ones."
  [stored projectors]
  (let [placed (into [] (comp (filter #(contains? projectors %)) (distinct)) stored)
        placed? (set placed)]
    (into placed
          (comp (remove (comp placed? key))
                (map key))
          (sort-by (fn [[id p]] (placement-key id p)) projectors))))

(defn enabled-order
  "The ids of projectors that are on (enabled?), left to right as
   effective-order puts them under the stored order."
  [projectors stored]
  (filterv #(enabled? (get projectors %)) (effective-order stored projectors)))

(def middle-policies #{:split :both :left :right :none})

(def default-split-width 0.75)

(defn- middle-policy
  [rig]
  (let [m (:middle rig)]
    (if (contains? middle-policies m) m :split)))

(defn- split-width
  [rig]
  (cue-timing/finite-in (:split-width rig) 0.5 1.0 default-split-width))

(defn rig-inputs
  "What the groups are folded from: {:order (effective-order) :enabled #{id}
   :excluded #{id} :middle :split-width :member-of {id [custom group]}
   :groups #{custom group defined in [:zone-groups]}}."
  [state]
  (let [projectors (:projectors state)
        rig (:rig state)
        order (effective-order (:order rig) projectors)]
    {:order order
     :enabled (into #{} (filter #(enabled? (get projectors %))) order)
     :excluded (into #{} (filter #(excluded? (get projectors %))) order)
     :middle (middle-policy rig)
     :split-width (split-width rig)
     :member-of (into {} (map (fn [id] [id (custom-refs (get projectors id))])) order)
     :groups (into #{} (remove derived-ref?) (keys (:zone-groups state)))}))

(defn e-order
  "E: the enabled projectors that aren't excluded, in rig order."
  [{:keys [order enabled excluded]}]
  (filterv #(and (contains? enabled %) (not (contains? excluded %))) order))

(defn- whole [id] [id nil nil])

(defn- fold
  [e middle]
  (let [n (count e)
        odd (into [] (comp (take-nth 2) (map whole)) e)
        even (into [] (comp (drop 1) (take-nth 2) (map whole)) e)]
    (cond
      (zero? n) {:auto/left [] :auto/right [] :auto/center [] :auto/odd [] :auto/even []}

      (= 1 n) (let [p (first e)]
                {:auto/left [[p :L nil]] :auto/right [[p :R nil]] :auto/center [(whole p)]
                 :auto/odd [[p :L nil]] :auto/even [[p :R nil]]})

      (even? n) (let [h (quot n 2)]
                  {:auto/left (mapv whole (subvec e 0 h))
                   :auto/right (mapv whole (subvec e h))
                   :auto/center [(whole (e (dec h))) (whole (e h))]
                   :auto/odd odd
                   :auto/even even})

      :else (let [m (quot n 2)
                  pm (e m)
                  [in-left in-right] (case middle
                                       :both [[[pm nil :left]] [[pm nil :right]]]
                                       :left [[(whole pm)] []]
                                       :right [[] [(whole pm)]]
                                       :none [[] []]
                                       [[[pm :L nil]] [[pm :R nil]]])]
              {:auto/left (into (mapv whole (subvec e 0 m)) in-left)
               :auto/right (into in-right (map whole) (subvec e (inc m)))
               :auto/center [(whole pm)]
               :auto/odd odd
               :auto/even even}))))

(defn auto-groups
  "{ref [[projector-id region side] …]}: the five folded groups (halves for
   one laser and the split middle) and :auto.laser/<id> for every enabled
   laser, excluded or not."
  [inputs]
  (into (fold (e-order inputs) (:middle inputs))
        (comp (filter (:enabled inputs))
              (map (fn [id] [(laser-ref id) [(whole id)]])))
        (:order inputs)))

(defn ref-entries
  "Every ref the rig knows, with its entries: auto-groups, :all (E, whole),
   and each custom group (its enabled members, whole, in rig order). What
   the resolver puts under :refs."
  [inputs]
  (let [{:keys [order enabled member-of groups]} inputs
        by-group (reduce (fn [acc id]
                           (if (contains? enabled id)
                             (let [entry (whole id)]
                               (reduce (fn [acc g] (update acc g (fnil conj []) entry))
                                       acc
                                       (distinct (get member-of id))))
                             acc))
                         {}
                         order)
        custom (into (set groups) (mapcat val) member-of)]
    (-> (auto-groups inputs)
        (assoc :all (mapv whole (e-order inputs)))
        (into (map (fn [g] [g (get by-group g [])])) custom))))

(defn groups-of
  "{pid [ref …]} for every enabled projector in inputs (rig-inputs), in join
   order: :all unless excluded, its custom groups in its own order, its
   automatic groups in auto-refs order, and its own :auto.laser/<id>."
  [inputs]
  (let [{:keys [order enabled excluded member-of]} inputs
        groups (auto-groups inputs)
        auto-of (reduce (fn [acc ref]
                          (reduce (fn [acc entry]
                                    (let [id (nth entry 0)
                                          cur (get acc id [])]
                                      (if (= ref (peek cur))
                                        acc
                                        (assoc acc id (conj cur ref)))))
                                  acc
                                  (get groups ref)))
                        {}
                        auto-refs)]
    (into {}
          (keep (fn [id]
                  (when (contains? enabled id)
                    [id (-> (if (contains? excluded id) [] [:all])
                            (into (get member-of id))
                            (into (get auto-of id))
                            (conj (laser-ref id)))])))
          order)))

(def ^:private ^:const min-box
  0.05)

(defn region-fits
  "{:L [cx cy s] :R [cx cy s]}: each half of a laser within its safety
   limit's box [x0 y0 x1 y1] at split width w, keeping aspect; nil for a box
   under 0.05 wide or high."
  [limit w]
  (when (and (sequential? limit) (= 4 (count limit)) (every? number? limit))
    (let [[a b c d] limit
          a (double a) b (double b) c (double c) d (double d)
          x0 (min a c) x1 (max a c) y0 (min b d) y1 (max b d)
          width (- x1 x0)
          height (- y1 y0)]
      (when (and (>= width min-box) (>= height min-box))
        (let [half (* (double w) width)
              s (/ (min half height) 2.0)
              cy (/ (+ y0 y1) 2.0)]
          {:L [(+ x0 (/ half 2.0)) cy s]
           :R [(- x1 (/ half 2.0)) cy s]})))))

(def ^:private routing-keys [:rig :projectors :zone-groups :projector-effects :drivers])

(defn routing-inputs
  "The slices of a tick's app state routing reads: {:rig :projectors
   :zone-groups :projector-effects :drivers}; their identity is
   cached-routing's key."
  [state]
  {:rig (:rig state)
   :projectors (:projectors state)
   :zone-groups (:zone-groups state)
   :projector-effects (get-in state [:chains :projector-effects])
   :drivers (get-in state [:backend :output :drivers])})

(defn- halves
  [p w]
  (try
    (region-fits (:limit (safety/normalize (:safety p))) w)
    (catch Exception _ nil)))

(defn- decimate-of
  [projector-effects id]
  (try
    (points/chain-decimate (get-in projector-effects [id :items]))
    (catch Exception _ nil)))

(defn routing
  "{:refs :by-laser :groups-of :outputs} of every enabled laser: ref entries,
   entries grouped by laser, each laser's refs, and per-output limits (scan
   rates capped as engines cap them)."
  [{:keys [rig projectors zone-groups projector-effects drivers]}]
  (let [inputs (rig-inputs {:rig rig :projectors projectors :zone-groups zone-groups})
        index (zipmap (e-order inputs) (range))
        w (:split-width inputs)
        refs (ref-entries inputs)]
    {:refs refs
     :by-laser (update-vals refs #(group-by first %))
     :groups-of (groups-of inputs)
     :outputs (into {}
                    (keep (fn [id]
                            (when (contains? (:enabled inputs) id)
                              (let [p (get projectors id)
                                    decimate (decimate-of projector-effects id)]
                                [id (cond-> {:index (get index id)
                                             :scan-rate (scan-rate/of-projector (get drivers (driver-id p)) (:scan-rate p))
                                             :fit (fit-guard/settings (:fit p))
                                             :regions (halves p w)}
                                      decimate (assoc :decimate-budget (:budget decimate)
                                                      :decimate-kpps (:kpps decimate)
                                                      :decimate-fps (:fps decimate)))]))))
                    (:order inputs))}))

(defn resolve-ref
  "ref's entries in routing, [] for a ref it doesn't know: the way to read
   them all (one laser's: resolve-ref-for)."
  [routing ref]
  (get (:refs routing) ref []))

(defn resolve-ref-for
  "resolve-ref's entries for projector pid alone, in order, from the
   routing's :by-laser when it has it."
  [routing ref pid]
  (if-let [by-laser (:by-laser routing)]
    (get (get by-laser ref) pid [])
    (filterv #(= pid (nth % 0)) (resolve-ref routing ref))))

(defn cached-routing
  "[cache routing] for inputs (routing-inputs): the cached routing while
   every input is identical? to the cached one (every tick without an edit),
   otherwise a new one, which the new cache keeps."
  [cache inputs]
  (if (and cache (every? #(identical? (get inputs %) (get-in cache [:inputs %])) routing-keys))
    [cache (:routing cache)]
    (let [r (routing inputs)]
      [{:inputs inputs :routing r} r])))

(defonce ^:private !refs
  (atom nil))

(defn refs-for
  "The refs that reach projector id, in join order: :all unless excluded,
   its custom groups, its automatic ones; nil when unknown or disabled.
   identical? while [:projectors] and [:rig] are."
  [state id]
  (let [projectors (:projectors state)
        rig (:rig state)
        cached @!refs]
    (if (and cached (identical? projectors (:projectors cached)) (identical? rig (:rig cached)))
      (get (:refs cached) id)
      (let [refs (groups-of (rig-inputs state))]
        (reset! !refs {:projectors projectors :rig rig :refs refs})
        (get refs id)))))

(defn reaching
  "The refs that reach projector id: refs-for when it is enabled; when it is
   off, :all unless excluded, its custom groups and its own (today's
   audience rule counts lasers that are off too)."
  [state id]
  (when-let [p (get-in state [:projectors id])]
    (if (enabled? p)
      (refs-for state id)
      (conj (stored-refs p) (laser-ref id)))))

(defn refs-reaching
  "Every ref that reaches a projector (pred projector) accepts."
  [state pred]
  (into #{}
        (mapcat (fn [[id p]] (when (pred p) (reaching state id))))
        (:projectors state)))

(defn target-groups
  "Everything a cue can be sent to, in the pickers' order, each {:id :name
   :color :description :kind} (:all :auto :laser :custom), a laser's with
   :projector-id. state needs :projectors, :rig and :zone-groups."
  [state]
  (let [projectors (:projectors state)
        derived (for [ref (cons :all auto-refs)]
                  (assoc (group-defs ref) :id ref :kind (if (= :all ref) :all :auto)))
        lasers (for [id (effective-order (get-in state [:rig :order]) projectors)
                     :let [n (projector-name state id)]]
                 {:id (laser-ref id)
                  :name (cond-> n (not (enabled? (get projectors id))) (str " (off)"))
                  :color laser-color
                  :description (str "Just " n ".")
                  :kind :laser
                  :projector-id id})
        custom (->> (:zone-groups state)
                    (remove (comp derived-ref? key))
                    (map (fn [[id g]] (assoc g :id id :kind :custom)))
                    (sort-by (fn [g] [(str/lower-case (str (:name g))) (name (:id g))])))]
    (u/concatv derived lasers custom)))

(defn- entry-mark [[_ region]]
  (case region :L :left-half :R :right-half :whole))

(defn ref-marks
  "{projector-id mark} of ref (or :each-laser) over the rig: :whole,
   :left-half, :right-half, :not-in, :excluded or :off for automatic refs,
   :member or :not-member for your groups."
  [inputs groups ref]
  (let [{:keys [order enabled excluded member-of]} inputs
        lacking (fn [id] (cond (not (contains? enabled id)) :off
                               (contains? excluded id) :excluded))
        auto? (set auto-refs)]
    (into {}
          (map (fn [id]
                 [id (cond
                       (= :all ref) (or (lacking id) :whole)
                       (auto? ref) (or (lacking id)
                                       (if-let [entry (u/seek #(= id (first %)) (get groups ref))]
                                         (entry-mark entry)
                                         :not-in))
                       (= :each-laser ref) (if (contains? enabled id) :whole :off)
                       (laser-of ref) (cond (not= id (laser-of ref)) :not-in
                                            (contains? enabled id) :whole
                                            :else :off)
                       :else (if (some #{ref} (get member-of id)) :member :not-member))]))
          order)))

(defn matrix
  "{:columns [pid …] :rows [{:id :name :color :kind :cells}]}, the rows
   under the rig strip: All, the automatic groups, each laser, your groups."
  [state]
  (let [inputs (rig-inputs state)
        groups (auto-groups inputs)
        rows (concat (for [ref (cons :all auto-refs)]
                       (assoc (group-defs ref) :id ref :kind (if (= :all ref) :all :auto)))
                     [{:id :each-laser :name "Each laser" :color laser-color :kind :laser}]
                     (filter #(= :custom (:kind %)) (target-groups state)))]
    {:columns (:order inputs)
     :rows (mapv (fn [row]
                   (assoc (select-keys row [:id :name :color :kind])
                          :cells (ref-marks inputs groups (:id row))))
                 rows)}))

(defn- id-safe
  [text]
  (str/replace (str text) #"[^A-Za-z0-9-]" "-"))

(defn projector-id
  "A new projector's id from its host and service id, characters outside
   [A-Za-z0-9-] made -: :projector-10-0-0-5-1."
  [host service-id]
  (keyword (str "projector-" (id-safe host) "-" (output-number service-id))))

(defn unique-projector-id
  "A base projector id (or one made from an IDN host and service), with
   -2, -3 … added while taken (a map or set of ids)."
  ([taken base]
   (->> (cons base (map #(keyword (str (name base) "-" %)) (iterate inc 2)))
        (remove #(contains? taken %))
        first))
  ([taken host service-id] (unique-projector-id taken (projector-id host service-id))))

(defn driver-projector-id
  "A new projector's id for output-id of another driver's device, characters
   outside [A-Za-z0-9-] made -: :projector-acme-nova-NV-00123-0."
  [driver device-key output-id]
  (keyword (id-safe (str/join "-" (remove nil? ["projector" (namespace driver) (name driver) device-key output-id])))))

(defn- host-id [p]
  [:host (:host p) (output-number (:service-id p))])

(defn- own-id
  [id p]
  (if (idn? p) (stable-id p) (manual-stable-id (:driver p) id)))

(defn settled-ids
  "{id stable-id} of the saved projectors; when two share one, the enabled
   (else the smaller id) keeps it and the others fall back to their host's
   or manual stable id."
  [projectors]
  (let [own (into {} (map (fn [[id p]] [id (or (:stable-id p) (own-id id p))])) projectors)
        fallback (fn [id p] (if (idn? p) (host-id p) (manual-stable-id (:driver p) id)))]
    (reduce (fn [acc [[kind _ named] ids]]
              (if (< 1 (count ids))
                (let [keeper (or (when (= :manual kind) (some #{named} ids))
                                 (first (sort-by (fn [id] [(if (enabled? (get projectors id)) 0 1) (id-text id)]) ids)))]
                  (reduce #(if (= keeper %2) %1 (assoc %1 %2 (fallback %2 (get projectors %2)))) acc ids))
                acc))
            own
            (group-by own (keys own)))))

(defn- address-key [address]
  (conj (ipv4-first (ipv4 address)) (str address)))

(defn- count-word [n]
  (if (= 2 n) "Two" (str n)))

(defn- move-notice [projectors moved moves]
  (case (count moved)
    0 nil
    1 (let [id (first moved)]
        (str (display-name (get projectors id) id) " moved to " (get-in moves [id :host]) " (same unit)."))
    (str (count moved) " lasers have new addresses: "
         (str/join ", " (map #(display-name (get projectors %) %) moved)) ".")))

(defn- device-move-notice [projectors moved]
  (case (count moved)
    0 nil
    1 (str (display-name (get projectors (first moved)) (first moved)) " moved (same device).")
    (str (count moved) " lasers moved (same devices): "
         (str/join ", " (map #(display-name (get projectors %) %) moved)) ".")))

(defn- match-driver-output
  [projectors by-sid acc [{:keys [driver device-key] :as d} {:keys [output-id driver-config] :as o}]]
  (let [sid [:device driver device-key output-id]]
    (if-let [id (get by-sid sid)]
      (cond-> acc
        (not= driver-config (get-in projectors [id :driver-config]))
        (-> (assoc-in [:moves id] {:driver-config driver-config}) (update :device-moved conj id)))
      (let [id (unique-projector-id (:taken acc) (driver-projector-id driver device-key output-id))]
        (-> acc
            (update :taken conj id)
            (update :new conj {:id id :device d :output o :stable-id sid}))))))

(defn match-discovered
  "{:moves :upgrades :new [{:id :device …}] :notices} matching a scan's
   devices to the saved projectors by stable id, a host-only one upgrading to the
   unit's. A move that (keeps-host? id projector) is no notice: the caller leaves it."
  [projectors devices keeps-host?]
  (let [projectors (or projectors {})
        driver-devices (remove idn? devices)
        devices (into [] (comp (filter idn?)
                               (filter #(and (string? (:address %)) (not (str/blank? (:address %)))))
                               (distinct))
                      devices)
        shared (->> (group-by #(usable-unit-id (:unit-id %)) devices)
                    (filter (fn [[u ds]] (and u (< 1 (count (distinct (map :address ds)))))))
                    (map (fn [[_ ds]] (sort-by address-key (distinct (map :address ds)))))
                    (sort-by (comp address-key first)))
        shared? (set (apply concat shared))
        settled (settled-ids projectors)
        by-sid (reduce (fn [m [id sid]] (if (contains? m sid) m (assoc m sid id)))
                       {}
                       (sort-by (comp id-text key) settled))
        outputs (for [d devices s (or (seq (:services d)) [nil])] [d s])
        result (reduce
                (fn [{:keys [claimed] :as acc} [d s]]
                  (let [address (:address d)
                        n (output-number (:service-id s))
                        sid (if (shared? address)
                              [:host address n]
                              (stable-id {:unit-id (:unit-id d) :service-id n :host address}))
                        free (fn [id] (when (and id (not (contains? claimed id))) id))
                        hand-added (free (let [id (get by-sid [:host address 0])]
                                           (when (and id (<= (count (:services d)) 1)
                                                      (nil? (get-in projectors [id :service-id])))
                                             id)))]
                    (if-let [id (free (get by-sid sid))]
                      (let [p (get projectors id)
                            away? (not= address (:host p))]
                        (cond-> (update acc :claimed conj id)
                          away? (assoc-in [:moves id] {:host address :port (:port d)})
                          (and away? (not (keeps-host? id p))) (update :moved conj id)))
                      (if-let [id (or (free (get by-sid [:host address n])) hand-added)]
                        (-> acc
                            (update :claimed conj id)
                            (assoc-in [:upgrades id] sid))
                        (let [id (unique-projector-id (:taken acc) address n)]
                          (-> acc
                              (update :taken conj id)
                              (update :new conj {:id id :device d :service s :stable-id sid})))))))
                {:moves {} :upgrades {} :new [] :moved [] :device-moved [] :claimed #{} :taken (set (keys projectors))}
                outputs)
        result (reduce (partial match-driver-output projectors by-sid)
                       result
                       (for [d driver-devices o (:outputs d)] [d o]))
        unstored (into {} (remove (fn [[id sid]] (= sid (get-in projectors [id :stable-id])))) settled)]
    {:moves (:moves result)
     :upgrades (merge unstored (:upgrades result))
     :new (:new result)
     :notices (into (mapv #(str (count-word (count %)) " devices report the same unit id ("
                                (str/join ", " %) "): matched by IP.")
                          shared)
                    (keep identity [(move-notice projectors (:moved result) (:moves result))
                                    (device-move-notice projectors (:device-moved result))]))}))
