(ns laser-show.test-support.rigs
  "Rigs of any size for the routing's tests, as plain data
   routing.rig/routing-inputs reads: rig-state's n lasers in order, shared-rig's
   100 in groups of neighbours, and bare lasers; routing-on routes one."
  (:require [laser-show.routing.rig :as rig]))

(defn pid
  "Laser k's projector id: :p1 … :pn."
  [k]
  (keyword (str "p" k)))

(defn host
  "Laser k's address, unique up to 62,500 lasers and in their order:
   10.0.0.1 … 10.0.0.250, 10.0.1.1 …"
  [k]
  (let [i (dec (long k))]
    (str "10.0." (quot i 250) "." (inc (rem i 250)))))

(defn rig-state
  "n lasers :p1 … :pn, on, as {:projectors :rig :zone-groups}; opts :middle,
   :groups {k [group …]}, :excluded and :disabled (sets of k), :limits {k [x0 y0
   x1 y1]}."
  [n & {:keys [middle groups excluded disabled limits]}]
  {:projectors (into {} (for [k (range 1 (inc n))]
                          [(pid k) (cond-> {:name (str "Laser " k) :host (host k) :service-id 1
                                            :enabled? (not (contains? disabled k))
                                            :zone-groups (get groups k [])}
                                     (contains? excluded k) (assoc :exclude-from-all? true)
                                     (get limits k) (assoc :safety {:limit (get limits k) :blocked []}))]))
   :rig (cond-> {:order (mapv pid (range 1 (inc n)))} middle (assoc :middle middle))
   :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd"}}})

(defn lasers
  "n lasers :p1 … :pn at hosts in that order, on and in no group, as the
   :projectors map."
  [n]
  (into {} (for [k (range 1 (inc n))]
             [(pid k) {:name (str "Laser " k) :host (host k) :enabled? true :zone-groups []}])))

(defn routing-on
  "The routing (routing.rig/routing) of state's rig."
  [state]
  (rig/routing (rig/routing-inputs state)))

(def shared-groups
  "shared-rig's groups of neighbours, each [first last] laser: Front p1-p45,
   Mid p41-p70 (so p41-p45 are in both), Back p71-p100."
  {:front [1 45] :mid [41 70] :back [71 100]})

(defn shared-rig
  "100 lasers (rig-state) in shared-groups, named Front, Mid and Back."
  []
  (let [member-of (fn [k] (vec (keep (fn [[g [lo hi]]] (when (<= lo k hi) g)) (sort-by (comp first val) shared-groups))))]
    (-> (rig-state 100 :groups (into {} (map (fn [k] [k (member-of k)])) (range 1 101)))
        (update :zone-groups merge {:front {:name "Front"} :mid {:name "Mid"} :back {:name "Back"}}))))

(defn stress-group
  "Laser k's own zone group keyword in stress-rig: :stress-g<k>."
  [k]
  (keyword (str "stress-g" k)))

(defn stress-rig
  "n lasers (rig-state), each in its own :stress-g<k> zone group."
  [n]
  (let [ks (range 1 (inc n))]
    (-> (rig-state n :groups (into {} (map (fn [k] [k [(stress-group k)]])) ks))
        (assoc :zone-groups (into {} (map (fn [k] [(stress-group k) {:name (str "Group " k)}])) ks)))))

(defn stress-items
  "One cue's items for stress-rig's n lasers: item k a points-point circle
   aimed at :stress-g<k>, turned by a rotation a sine of its own period and
   phase drives."
  [n points]
  (mapv (fn [k]
          (let [f (/ (double k) n)]
            {:id (java.util.UUID. 9 k) :type :preset :preset-id :circle :enabled? true
             :target (stress-group k)
             :params {:num-points points :radius (+ 0.3 (* 0.4 f)) :red 1.0 :green f :blue (- 1.0 f)}
             :effects [{:id (java.util.UUID. 10 k) :effect-id :rotation :enabled? true
                        :params {:angle {:type :sine :min 0.0 :max 360.0 :period (+ 1.0 (mod k 4)) :phase f
                                         :time-unit :beats :loop-mode :loop}}}]}))
        (range 1 (inc n))))

(defn static-stress-items
  "stress-items with every rotation at angle degrees, a number: a chain
   that reads no time."
  [n points angle]
  (mapv #(assoc-in % [:effects 0 :params :angle] angle) (stress-items n points)))
