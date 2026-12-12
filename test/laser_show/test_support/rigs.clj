(ns laser-show.test-support.rigs
  "Rigs of any size for the routing's tests (zones revisions ZV4,
   plans/2026-12-03-zones-revisions.md §7.4): rig-state's n lasers in order,
   and shared-rig's 100 lasers in a few groups that a map's lanes name, as a
   big rig puts many lasers in one zone (Q-ZV7), and lasers' bare ones.
   Plain data, as routing.rig/routing-inputs reads it: no app state;
   routing-on routes one of them."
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
  "n lasers :p1 … :pn at hosts in that order, on, as {:projectors :rig
   :zone-groups} with opts: :middle; :groups {k [group …]} (Graphics and
   Crowd are defined); :excluded and :disabled, sets of k; :limits {k
   [x0 y0 x1 y1]}, a safety limit."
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
  "The routing (routing.rig/routing) of state's rig through the zone map
   map-id."
  [state map-id]
  (rig/routing (rig/routing-inputs state map-id)))

(def shared-groups
  "shared-rig's groups of neighbours, each [first last] laser: Front p1-p45,
   Mid p41-p70 (so p41-p45 are in both), Back p71-p100."
  {:front [1 45] :mid [41 70] :back [71 100]})

(def shared-map-id :map/custom-1)

(defn shared-rig
  "100 lasers (rig-state) in shared-groups, and the map Front / Mid / Back
   (shared-map-id), whose lanes are those groups: zone A is Front, B Mid, C
   Back."
  []
  (let [member-of (fn [k] (vec (keep (fn [[g [lo hi]]] (when (<= lo k hi) g)) (sort-by (comp first val) shared-groups))))]
    (-> (rig-state 100 :groups (into {} (map (fn [k] [k (member-of k)])) (range 1 101)))
        (update :zone-groups merge {:front {:name "Front"} :mid {:name "Mid"} :back {:name "Back"}})
        (assoc :zone-maps {shared-map-id {:name "Front / Mid / Back" :lanes [:front :mid :back] :overrides {}}}))))
