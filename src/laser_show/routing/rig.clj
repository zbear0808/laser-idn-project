(ns laser-show.routing.rig
  "The rig as data: the projectors from left to right, and the groups that
   come from that order (plans/2026-11-19-zones/01 §3, 04 §4). Pure.

   Refs (spec 01 §1):
   - :all, every enabled projector that isn't set to :exclude-from-all?;
   - :auto/left :auto/right :auto/center :auto/odd :auto/even, folded from E,
     the enabled projectors in rig order without the excluded ones (D-33);
   - :auto.laser/<id>, one projector, for every enabled one, excluded or not;
   - a custom group id (:graphics, :crowd, ...), the projectors that list it
     in their :zone-groups.
   All and the automatic groups are derived: never saved, never listed in a
   projector's :zone-groups.

   An entry of a group is [projector-id region side]: region nil (the whole
   laser), :L or :R (a half); side nil, or :left/:right for a :both middle.
   The engines compose from them (routing/compose.clj), halves and all.

   Identity (D-23): a projector is known by its :stable-id, [:unit \"0A 1B …\"
   output] when the device reports a usable unit id, else [:host address
   output]. The :projectors keys stay as they are (04 S-7).

   The routing (05 §4, spec 01 §5): routing works out, from the rig, the
   projectors, the groups and the effective zone map, every ref's entries,
   the map's lanes, and each laser's scan rate, fit settings and the boxes
   its halves fit into. The show clock keeps it (cached-routing) and puts it
   in each tick's snapshot. Everything reads a ref's entries through
   resolve-ref, or one laser's of them through resolve-ref-for; both send a
   zone through the map's lanes (zones plan Z4)."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [laser-show.animation.effects.points :as points]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.safety :as safety]
            [laser-show.common.util :as u]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-maps :as zone-maps]))


;; Enabled, excluded, the stored groups

(defn enabled?
  "The engines' rule: a missing :enabled? counts as on."
  [p]
  (boolean (:enabled? p true)))

(defn- excluded? [p]
  (true? (:exclude-from-all? p)))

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
   order, each once: never All or an automatic group, which old or
   hand-edited data may still list."
  [output]
  (into [] (comp (filter keyword?) (remove derived-ref?) (distinct)) (:zone-groups output)))

(defn stored-refs
  "The refs an output reaches by its own settings: :all unless it is
   excluded, then its custom groups."
  [output]
  (cond->> (custom-refs output)
    (not (excluded? output)) (into [:all])))


;; Targets and frame keys (spec 01 §1): routing.targets' (zones plan Z4),
;; named here too, so Z3's callers read them where they did

(def ^{:arglists '([t])
       :doc "routing.targets/normalize-target: a target in normal form."}
  normalize-target
  targets/normalize-target)

(def ^{:arglists '([k])
       :doc "routing.targets/key-refs: the refs a frame key names."}
  key-refs
  targets/key-refs)

(def ^{:arglists '([ref])
       :doc "routing.targets/zone-index: a zone ref's index (:zone/a 0), nil for any other ref."}
  zone-index
  targets/zone-index)


;; Display data for the derived refs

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

(defn projector-name
  "A projector's name, or its id when it has none."
  [state id]
  (let [n (get-in state [:projectors id :name])]
    (if (and (string? n) (not (str/blank? n))) n (name id))))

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
  (boolean (or (contains? group-defs ref)
               (when-let [id (laser-of ref)] (contains? (:projectors state) id))
               (contains? (:zone-groups state) ref))))


;; Stable identity

(defn- usable-unit-id
  "The unit id as upper-case bytes with single spaces, or nil when it can't
   tell devices apart: nil, blank, or every byte 00 (or every byte FF)."
  [unit-id]
  (when (string? unit-id)
    (let [tokens (remove str/blank? (str/split (str/upper-case unit-id) #"\s+"))]
      (when (and (seq tokens) (not-every? #{"00"} tokens) (not-every? #{"FF"} tokens))
        (str/join " " tokens)))))

(defn- output-number [service-id]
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
  "The stable id of a projector of another driver than IDN added by hand
   (plans/2026-11-19-output-drivers/01@639000ae §5.3): [:manual driver projector-id],
   its own, so a scan never matches it and two never share one."
  [driver projector-id]
  [:manual driver projector-id])

(defn- idn? [p]
  (= :idn (:driver p :idn)))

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
  "\"Unit 0A 1B 2C 3D … · output 1\", or \"IP 10.0.0.5 · output 1 (the device
   sends no unit id)\"; why (\", so a new address …\") is added inside the
   parentheses. Another driver's projector added by hand ([:manual …]):
   \"Added by hand: a scan doesn't look for it\"; one a driver's scan found
   ([:device driver key output], output drivers D4): \"Device NV-00123 ·
   output 0\"."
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


;; The order

(defn- ipv4
  "The four numbers of an IPv4 address, or nil."
  [host]
  (when (string? host)
    (when-let [[_ & parts] (re-matches #"(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})" (str/trim host))]
      (let [nums (mapv parse-long parts)]
        (when (every? #(<= 0 % 255) nums) nums)))))

(defn- id-text [id]
  (if (keyword? id) (str (symbol id)) (str id)))

(defn placement-key
  "Where a projector goes when it has no place yet: IPv4 hosts first, as
   four numbers, then other hosts by text; then name, service id and id."
  [id p]
  (let [ip (ipv4 (:host p))
        n (:name p)]
    [(if ip 0 1)
     (or ip [0 0 0 0])
     (if ip "" (str/lower-case (str (:host p))))
     (if (string? n) (str/lower-case n) "")
     (output-number (:service-id p))
     (id-text id)]))

(defn effective-order
  "The projectors from left to right: the stored order (ids that still
   exist, each once), then every other projector by placement-key. So an old
   show is ordered by IP, then name, and a newly found laser lands after the
   placed ones."
  [stored projectors]
  (let [projectors (or projectors {})
        placed (into [] (comp (filter #(contains? projectors %)) (distinct)) stored)
        placed? (set placed)]
    (into placed
          (comp (remove (comp placed? key))
                (map key))
          (sort-by (fn [[id p]] (placement-key id p)) projectors))))


;; The rig's inputs and the groups folded from them

(def middle-policies #{:split :both :left :right :none})

(def default-split-width 0.75)

(defn middle-policy
  "[:rig :middle], or :split for anything that isn't a policy."
  [rig]
  (let [m (:middle rig)]
    (if (contains? middle-policies m) m :split)))

(defn split-width
  "[:rig :split-width] clamped to 0.5-1.0, or 0.75 when it isn't a number."
  [rig]
  (let [w (:split-width rig)]
    (if (and (number? w) (not (Double/isNaN (double w))))
      (max 0.5 (min 1.0 (double w)))
      default-split-width)))

(defn rig-inputs
  "What the groups are folded from: {:order (effective-order) :enabled #{id}
   :excluded #{id} :middle :split-width :member-of {id [custom group]}
   :groups #{custom group defined in [:zone-groups]}}."
  [state]
  (let [projectors (or (:projectors state) {})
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
  "Spec 01 §3: Left, Right, Center, Odd and Even of E."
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
  "{ref [[projector-id region side] …]}: the five folded groups (spec 01 §3:
   halves for one laser and for the :split middle, the side tag for :both;
   empty with no laser in E), and :auto.laser/<id> for every enabled laser,
   excluded or not."
  [inputs]
  (into (fold (e-order inputs) (:middle inputs))
        (comp (filter (:enabled inputs))
              (map (fn [id] [(laser-ref id) [(whole id)]])))
        (:order inputs)))

(defn ref-entries
  "Every ref the rig knows, with its entries: auto-groups, :all (E, whole),
   and each custom group (its enabled members, whole, in rig order). What
   Z3's resolver puts under :refs."
  [inputs]
  (let [{:keys [order enabled member-of groups]} inputs
        members (fn [g] (into [] (comp (filter enabled)
                                       (filter #(some #{g} (get member-of %)))
                                       (map whole))
                              order))
        custom (into (set groups) (mapcat val) member-of)]
    (-> (auto-groups inputs)
        (assoc :all (mapv whole (e-order inputs)))
        (into (map (fn [g] [g (members g)])) custom))))


;; The routing each tick carries (zones plan Z3, spec 01 §5)

(def ^:private min-box
  "A safe box narrower or lower than this has no halves (05 S-9)."
  0.05)

(defn region-fits
  "Spec 01 §7: where each half of a laser draws, from the bounding box of its
   safety limit [x0 y0 x1 y1] and the split width w: {:L [cx cy s] :R [cx cy
   s]}, a point (x, y) of a half's picture going to (cx + s·x, cy + s·y). :L
   spans the box's left w of the width and :R its right w; s is half of the
   smaller of a half's width and the box's height, so shapes keep their
   aspect. nil for a box under 0.05 wide or high (S-9)."
  [limit w]
  (when (and (sequential? limit) (= 4 (count limit)) (every? number? limit))
    (let [[a b c d] (map double limit)
          x0 (min a c) x1 (max a c) y0 (min b d) y1 (max b d)
          width (- x1 x0)
          height (- y1 y0)]
      (when (and (>= width min-box) (>= height min-box))
        (let [half (* (double w) width)
              s (/ (min half height) 2.0)
              cy (/ (+ y0 y1) 2.0)]
          {:L [(+ x0 (/ half 2.0)) cy s]
           :R [(- x1 (/ half 2.0)) cy s]})))))

(def ^:private routing-keys [:rig :projectors :zone-groups :zone-maps :projector-effects :drivers :map])

(defn routing-inputs
  "What the routing is worked out from, slices of one tick's app state:
   {:rig :projectors :zone-groups :zone-maps (your zone maps) :map (the
   effective map id, routing.zone-maps/effective-map-id) :projector-effects
   (the lasers' calibration chains, for their Decimate budgets) :drivers
   (the output drivers' descriptors, [:backend :output :drivers], for the
   range each laser's scan rate is kept in)}. Their identity is
   cached-routing's key."
  [state map-id]
  {:rig (:rig state)
   :projectors (:projectors state)
   :zone-groups (:zone-groups state)
   :zone-maps (:zone-maps state)
   :projector-effects (get-in state [:chains :projector-effects])
   :drivers (get-in state [:backend :output :drivers])
   :map map-id})

(defn- halves
  "region-fits of a projector's safety limit as safety/normalize reads it,
   or nil when it can't be read: that laser draws no halves, and the safety
   stage sends it dark (D-29)."
  [p w]
  (try
    (region-fits (:limit (safety/normalize (:safety p))) w)
    (catch Exception _ nil)))

(defn- decimate-of
  "points/chain-decimate of a laser's calibration chain, or nil when the
   chain can't be read: the cue warnings count its cues as they are."
  [projector-effects id]
  (try
    (points/chain-decimate (get-in projector-effects [id :items]))
    (catch Exception _ nil)))

(defn map-lanes
  "Zone map m's lanes on the rig (inputs, rig-inputs): its own; Each
   laser's (:each-laser?, zones revisions ZV4) are E's lasers' own refs in
   rig order, or with one laser its halves, Left and Right, as Every laser
   has them (routing.zone-remap/lane)."
  [inputs m]
  (if (:each-laser? m)
    (let [e (e-order inputs)]
      (if (= 1 (count e)) [:auto/left :auto/right] (mapv laser-ref e)))
    (vec (:lanes m))))

(defonce ^:private !each-laser
  ;; {:projectors :rig :lanes}: the last Each laser lanes computed, for the
  ;; identity of [:projectors] and [:rig], all E reads, as !refs keeps the
  ;; refs: a vibe's press reads them for every zone of every cue it checks.
  ;; The engine threads and the UI share it; a race only recomputes.
  (atom nil))

(defn each-laser-lanes
  "Each laser's lanes on state's rig (map-lanes): E's lasers' own refs in
   rig order, or one laser's halves. The same value (identical?) while
   [:projectors] and [:rig] are."
  [state]
  (let [projectors (:projectors state)
        rig (:rig state)
        cached @!each-laser]
    (if (and cached (identical? projectors (:projectors cached)) (identical? rig (:rig cached)))
      (:lanes cached)
      (let [lanes (map-lanes (rig-inputs {:projectors projectors :rig rig}) {:each-laser? true})]
        (reset! !each-laser {:projectors projectors :rig rig :lanes lanes})
        lanes))))

(defn rig-map
  "Zone map m on state's rig: Each laser with the lanes the rig gives it
   (each-laser-lanes), any other map as it is; nil for nil. Each laser's
   own :lanes are [], so whatever reads a map's lanes and isn't the routing
   (which carries map-lanes) reads the map through this."
  [state m]
  (if (:each-laser? m)
    (assoc m :lanes (each-laser-lanes state))
    m))

(defn routing
  "The routing (spec 01 §5): {:map map-id :lanes [ref …] :overrides {zone
   ref} :past-lanes ref :refs {ref [[projector-id region side] …]}
   :by-laser {ref {projector-id [entry …]}} :outputs {projector-id {:index
   :scan-rate :fit :regions :decimate-budget :decimate-kpps
   :decimate-fps}}}. :lanes (map-lanes), :overrides and :past-lanes are the
   effective map's (zones plan Z4: routing.zone-maps/map-by-id; Left /
   Right's for an id that is no map, or none), which resolve-ref sends a
   zone through. :refs is ref-entries: every ref the rig knows but the
   zones. :by-laser is :refs by laser, each ref's entries for each laser in
   their order, which resolve-ref-for reads, so composing a laser's frame
   doesn't scan every laser's entries (plans/2026-12-04-frame-copying).
   :outputs has every enabled laser, excluded ones too: :index its place in
   E (nil when excluded from All), :scan-rate lowered to its driver's
   maximum as its engine's is (output.scan-rate/of-projector, the
   descriptor from :drivers; a rate under the driver's minimum stays,
   decision 32), :fit its fit-guard/settings, :regions the region-fits of
   its safety
   limit, and, only while its calibration chain has an enabled Decimate,
   that Decimate's (points/chain-decimate): :decimate-budget, the most
   points the cue warnings count a cue at on it (zones plan 12, Q-D-2 B),
   which also has the load meter count what the laser draws (Q-D-3 B); and
   its scan rate and target fps, :decimate-kpps and :decimate-fps, which
   the warnings' advice reads (Q-D-4 B). Pure."
  [{:keys [rig projectors zone-groups zone-maps projector-effects drivers] map-id :map}]
  (let [inputs (rig-inputs {:rig rig :projectors projectors :zone-groups zone-groups})
        index (zipmap (e-order inputs) (range))
        w (:split-width inputs)
        zone-map (or (zone-maps/map-by-id {:zone-maps zone-maps} map-id)
                     (zone-maps/map-by-id {} zone-maps/default-map-id))
        refs (ref-entries inputs)]
    {:map map-id
     :lanes (map-lanes inputs zone-map)
     :overrides (or (:overrides zone-map) {})
     :past-lanes (:past-lanes zone-map)
     :refs refs
     :by-laser (update-vals refs #(group-by first %))
     :outputs (into {}
                    (keep (fn [id]
                            (when (contains? (:enabled inputs) id)
                              (let [p (get projectors id)
                                    decimate (decimate-of projector-effects id)]
                                [id (cond-> {:index (get index id)
                                             :scan-rate (scan-rate/of-projector (get drivers (:driver p :idn)) (:scan-rate p))
                                             :fit (fit-guard/settings (:fit p))
                                             :regions (halves p w)}
                                      decimate (assoc :decimate-budget (:budget decimate)
                                                      :decimate-kpps (:kpps decimate)
                                                      :decimate-fps (:fps decimate)))]))))
                    (:order inputs))}))

(defn resolve-ref
  "ref's entries in routing, [] for a ref it doesn't know: the way to read
   them all (one laser's: resolve-ref-for). A zone resolves through the
   effective map (zones plan Z4): its lane's entries (zone-maps/zone-lane
   over the routing's :lanes, :overrides and :past-lanes), [] for an empty
   lane or none."
  [routing ref]
  (if (targets/zone-ref? ref)
    (if-let [lane (zone-maps/zone-lane routing ref)]
      (get (:refs routing) lane [])
      [])
    (get (:refs routing) ref [])))

(defn resolve-ref-for
  "resolve-ref's entries for projector pid alone, in their order: the way
   to read one laser's. From the routing's :by-laser, so a laser's lookup
   doesn't scan every laser's; a routing without it (one made by hand) has
   its entries filtered."
  [routing ref pid]
  (if-let [by-laser (:by-laser routing)]
    (let [lane (if (targets/zone-ref? ref) (zone-maps/zone-lane routing ref) ref)]
      (get (get by-laser lane) pid []))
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


;; The refs that reach a projector, for the vibes' audience rule (refs-reaching):
;; no engine reads them, since the engines compose from the tick's routing

(defn- compute-refs
  "{projector-id [ref …]} of every enabled projector, in join order."
  [state]
  (let [inputs (rig-inputs state)
        groups (auto-groups inputs)
        in? (fn [ref id] (some #(= id (first %)) (get groups ref)))]
    (into {}
          (keep (fn [id]
                  (when (contains? (:enabled inputs) id)
                    [id (-> (if (contains? (:excluded inputs) id) [] [:all])
                            (into (get (:member-of inputs) id))
                            (into (filter #(in? % id)) auto-refs)
                            (conj (laser-ref id)))])))
          (:order inputs))))

(defonce ^:private !refs
  ;; {:projectors :rig :refs}: the last computed, for the identity of
  ;; [:projectors] and [:rig]. The engine threads and the UI share it; a race
  ;; only recomputes.
  (atom nil))

(defn refs-for
  "The refs that reach projector id, in join order: :all unless it is
   excluded; its stored custom groups, in their order; the automatic groups
   it is in (Left, Right, Center, Odd, Even, then its own). A half counts as
   the whole laser. nil for an unknown or disabled
   projector. The same value (identical?) while [:projectors] and [:rig]
   are."
  [state id]
  (let [projectors (:projectors state)
        rig (:rig state)
        cached @!refs]
    (if (and cached (identical? projectors (:projectors cached)) (identical? rig (:rig cached)))
      (get (:refs cached) id)
      (let [refs (compute-refs state)]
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


;; What the pickers list

(defn target-groups
  "Everything a cue can be sent to, in the pickers' order: All; Left, Right,
   Center, Odd, Even; each laser's own group, in rig order (\"(off)\" while
   it is off: it reaches nothing then); then your groups by name. Each is
   {:id :name :color :description :kind}, :kind one of :all :auto :laser
   :custom; a laser's also has :projector-id. state needs :projectors,
   :rig and :zone-groups."
  [state]
  (let [projectors (or (:projectors state) {})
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


;; How each laser is in a group (the rows under the cards, and the Zone
;; Groups tab)

(defn- entry-mark [[_ region]]
  (case region :L :left-half :R :right-half :whole))

(defn ref-marks
  "{projector-id mark} for ref (or :each-laser, every laser's own group at
   once) over the rig's projectors (inputs, and groups: their auto-groups),
   as zone-chips/member-mark shows them: :whole :left-half :right-half for
   All and the automatic groups (:not-in when not in one, :excluded for a
   laser excluded from All, :off for one that is off); :member :not-member
   for your groups, whatever the laser's state."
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
  "The rows under the rig strip's cards: {:columns [projector-id …] (rig
   order) :rows [{:id :name :color :kind :cells {projector-id mark}}]}, the
   rows All, Left, Right, Center, Odd, Even, Each laser (:each-laser), then
   your groups by name. state needs :projectors, :rig and :zone-groups."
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


;; The scan's matching (04 §4)

(defn- id-safe
  "text with every character outside [A-Za-z0-9-] made -, so a keyword made
   of it reads back as EDN."
  [text]
  (str/replace (str text) #"[^A-Za-z0-9-]" "-"))

(defn projector-id
  "A new projector's id, from its host and service id, every character of
   the host outside [A-Za-z0-9-] made -, so that a show or rig file holding
   it reads back: :projector-10-0-0-5-1, and for the IPv6 host fe80::1 and
   no service id :projector-fe80--1-0."
  [host service-id]
  (keyword (str "projector-" (id-safe host) "-" (output-number service-id))))

(defn readable-id?
  "Does projector id read back as itself from EDN, so a show or rig file can
   hold it? An earlier build made ids from IPv6 hosts that don't
   (:projector-fe80::1-0)."
  [id]
  (try (= id (edn/read-string (pr-str id)))
       (catch Exception _ false)))

(defn unique-projector-id
  "A base projector id (or one made from an IDN host and service), with
   -2, -3 … added while taken (a map or set of ids)."
  ([taken base]
   (->> (cons base (map #(keyword (str (name base) "-" %)) (iterate inc 2)))
        (remove #(contains? taken %))
        first))
  ([taken host service-id] (unique-projector-id taken (projector-id host service-id))))

(defn readable-renames
  "{id new-id} for the projectors (a map or set of ids) whose id doesn't
   read back (readable-id?): the same id with every character outside
   [A-Za-z0-9-] made -, as projector-id makes one now
   (:projector-fe80::1-0 → :projector-fe80--1-0), with -2, -3 … added while
   another projector has it. {} when every id reads back."
  [projectors]
  (let [ids (if (map? projectors) (keys projectors) projectors)
        unreadable (sort-by id-text (filter #(and (keyword? %) (not (readable-id? %))) ids))]
    (first (reduce (fn [[renames taken] id]
                     (let [new-id (unique-projector-id taken (keyword (id-safe (name id))))]
                       [(assoc renames id new-id) (conj taken new-id)]))
                   [{} (set ids)]
                   unreadable))))

(defn driver-projector-id
  "A new projector's id for output-id of another driver's device
   (plans/2026-11-19-output-drivers/01@639000ae §5.3): \"projector-\", the driver's
   namespace and name, the device key and the output, joined by -, every
   character outside [A-Za-z0-9-] made -: :projector-acme-nova-NV-00123-0."
  [driver device-key output-id]
  (keyword (id-safe (str/join "-" (remove nil? ["projector" (namespace driver) (name driver) device-key output-id])))))

(defn- host-id [p]
  [:host (:host p) (output-number (:service-id p))])

(defn- own-id
  "A projector's identity when it has none stored: the one stable-id gives
   for IDN, else its manual-stable-id (another driver's has no host)."
  [id p]
  (if (idn? p) (stable-id p) (manual-stable-id (:driver p) id)))

(defn settled-ids
  "{id stable-id} of the saved projectors: each its :stable-id, or own-id.
   When two share one (an old show made one per IP), the enabled one keeps
   it (otherwise the smaller id; a [:manual …] one, the projector it names)
   and the others fall back to [:host address s], or for another driver than
   IDN to their own manual-stable-id."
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
  (let [ip (ipv4 address)]
    [(if ip 0 1) (or ip [0 0 0 0]) (str address)]))

(defn- count-word [n]
  (if (= 2 n) "Two" (str n)))

(defn- move-notice [projectors moved moves]
  (case (count moved)
    0 nil
    1 (let [id (first moved)]
        (str (projector-name {:projectors projectors} id) " moved to " (get-in moves [id :host]) " (same unit)."))
    (str (count moved) " lasers have new addresses: "
         (str/join ", " (map #(projector-name {:projectors projectors} %) moved)) ".")))

(defn- device-move-notice [projectors moved]
  (case (count moved)
    0 nil
    1 (str (projector-name {:projectors projectors} (first moved)) " moved (same device).")
    (str (count moved) " lasers moved (same devices): "
         (str/join ", " (map #(projector-name {:projectors projectors} %) moved)) ".")))

(defn- match-driver-output
  "Match a driver's validated output by its stable identity. Only its
   connection config can move; an unknown output reserves a new rig id."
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
  "Match a scan's devices to the saved projectors by stable id:
   1. each output gets a stable id; devices of one scan that report the same
      usable unit id are matched by IP this time, with a notice;
   2. a projector with that stable id moves when its host differs (host and
      port, nothing else);
   3. otherwise a projector whose stable id is [:host address s] upgrades to
      the unit identity (a laser added by hand, then found by a scan); one
      added by hand with no service id matches a device with one output or
      none;
   4. otherwise the output is new, with a free id (unique-projector-id);
   5. two saved projectors with one stable id: see settled-ids.
   Another driver's device (:driver, :device-key, :outputs; output drivers
   D4, 01 §5.3): each output's stable id is [:device driver key output-id];
   a projector that has it moves when the output's :driver-config differs,
   and anything else is new (driver-projector-id, made unique). An IDN device without an :address is
   dropped.
   Returns {:moves {id {:host :port} or {:driver-config}} :upgrades {id
   stable-id} (every identity to write: step 3's, and saved projectors whose
   settled id isn't stored yet) :new [{:id :device :service :stable-id} or
   {:id :device :output :stable-id}] :notices [text]}."
  [projectors devices]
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
                      (cond-> (update acc :claimed conj id)
                        (not= address (get-in projectors [id :host]))
                        (-> (assoc-in [:moves id] {:host address :port (or (:port d) 7255)})
                            (update :moved conj id)))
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
