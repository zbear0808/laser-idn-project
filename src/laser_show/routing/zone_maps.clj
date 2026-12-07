(ns laser-show.routing.zone-maps
  "Zone maps (zones plan Z4, plans/2026-11-19-zones/06 §4.1, spec 01 §4,
   §9): which group each zone means right now. Pure; it requires
   routing.targets only (routing.rig requires it, never the reverse).

   A map is {:id :name :lanes [ref …] :overrides {zone ref} :past-lanes
   ref}: zone i goes to its override, else to lane i while the map has one,
   else to :past-lanes, and with none nowhere (zone-lane; Q-Z1 C, zones
   revisions ZV2). The built-ins (Left / Right, the default, Odd / Even,
   Unison, Each laser) are derived, never saved; Unison's :past-lanes is
   All, so every zone is All under it, and Each laser's lanes are the rig's
   lasers, one each (:each-laser?, routing.rig/map-lanes). Yours are the
   show's, [:zone-maps id].

   The map in use is [:zone-map :active], live and saved with the show
   (D-14). A press schedules a switch (schedule): at once within 50 ms of a
   beat, else on the next beat, or bar; it waits in [:zone-map :pending]
   until the show clock's beats reach it, and the clock treats it as the
   effective map from then on (effective-map-id) while the commit comes back
   as an event. Every switch lands through commit."
  (:require [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.state.extractors :as ex]))


;; The maps

(def default-map-id
  "The map a show starts on, and any id that is no map falls back to."
  :map/left-right)

(def built-ins
  "The built-in maps, in their order (spec §4): derived, never saved, read
   only. Each laser (Q-ZV4 A, zones revisions ZV4) has no lanes of its own:
   the rig's are its (:each-laser?, routing.rig/map-lanes), so zone i is the
   (i+1)-th laser of E, and a zone past them goes nowhere."
  [{:id :map/left-right :name "Left / Right" :lanes [:auto/left :auto/right] :overrides {} :built-in? true}
   {:id :map/odd-even :name "Odd / Even" :lanes [:auto/odd :auto/even] :overrides {} :built-in? true}
   {:id :map/unison :name "Unison" :lanes [:all] :past-lanes :all :overrides {} :built-in? true}
   {:id :map/each-laser :name "Each laser" :lanes [] :each-laser? true :overrides {} :built-in? true}])

(def ^:private built-in-by-id (u/map-into :id built-ins))

(defn built-in?
  "Is id a built-in map's?"
  [id]
  (contains? built-in-by-id id))

(defn all-maps
  "Every map of state's show: the built-ins, then yours ([:zone-maps]) by
   name, then id. A stored map with a built-in's id is left out."
  [state]
  (into built-ins
        (->> (:zone-maps state)
             (remove (comp built-in? key))
             (map (fn [[id m]] (assoc m :id id)))
             (sort-by (fn [m] [(str/lower-case (str (:name m))) (str (:id m))])))))

(defn map-by-id
  "The map id names in state's show (a built-in, or one of yours), or nil."
  [state id]
  (or (built-in-by-id id)
      (when-let [m (get-in state [:zone-maps id])]
        (assoc m :id id))))

(def ^{:arglists '([m zone])
       :doc "routing.targets/zone-lane: zone's lane in map m, its override first,
   then lane i, then m's :past-lanes; nil (nothing) with no lane for it or
   an empty one."}
  zone-lane
  targets/zone-lane)

(def ^{:arglists '([m t])
       :doc "routing.targets/pin: t with each zone swapped for its lane in m."}
  pin
  targets/pin)


;; The effective map (spec §4)

(defn due?
  "Has a switch pending at at-beat come, at the global beats?"
  [at-beat beats]
  (>= (+ (double beats) 1e-9) (double at-beat)))

(defn- holds-cycle?
  "Does an effects cell's chain hold an enabled Map cycle (zones plan Z5)?"
  [chain]
  (boolean (some #(= :zone-map-cycle (:effect-id %)) (chains/flatten-chain (:items chain)))))

(defn cycle-on?
  "Does a Map cycle run (zones plan Z5): an enabled :zone-map-cycle in an
   effects cell that is on?"
  [state]
  (boolean (some (fn [[_ chain]] (and (:active? chain) (holds-cycle? chain)))
                 (get-in state [:chains :effect-chains]))))

(defn effective-map-id
  "The map in use at a tick, at the global beats (spec §4's order): the
   pending map once due? (:cycle, the CYCLE pad's, is cycle then); else
   cycle, the Map cycle's pick (zones plan Z5; nil without one), unless
   [:zone-map :cycle-paused?]; else [:zone-map :active]. An id that is no
   map is Left / Right."
  [state beats cycle]
  (let [{:keys [active pending cycle-paused?]} (:zone-map state)
        due (when (and pending (due? (:at-beat pending) beats)) (:map pending))
        id (cond
             (= :cycle due) (or cycle active)
             due due
             (and cycle (not cycle-paused?)) cycle
             :else active)]
    (if (map-by-id state id) id default-map-id)))


;; When a switch lands (spec §9, 06 §8.4)

(def window-s
  "A press this close after a beat counts from that beat: at once."
  0.05)

(def beats-per-bar
  "Bars of 4 beats, counted from global beat 0, as the beat squares are."
  4)

(def ^:private max-input-age-ms
  "How far back a learned key's press is dated, at most."
  250.0)

(defn switch-at
  "The global beat a press at beats lands on, or nil for at once: within
   window-s after a beat (or a bar, bar?) it is that one, now; otherwise the
   next one. With no clock (clock? false: the clock thread off, or the
   transport stopped), no tempo (bpm not a finite positive number) or no
   beats (not a finite number), at once. The pads' callers pass ex/bpm,
   which is always positive, so no tempo comes only from a caller that
   passes its own bpm."
  [{:keys [beats bpm bar? clock?]}]
  (let [bpm (cue-timing/tempo bpm)
        beats (cue-timing/finite beats)]
    (when (and clock? bpm beats)
      (let [unit (double (if bar? beats-per-bar 1))
            t (/ (double beats) unit)
            window (/ (* window-s (double bpm)) 60.0 unit)
            fraction (- t (Math/floor t))]
        (when (> fraction window)
          (* unit (Math/ceil t)))))))

(defn press-beats
  "The beats a press counts from: clock's :beats, backed off to its
   :input-time (a learned key's, on clock's :now-ms wall clock) by bpm, at
   most 250 ms and never ahead. A pad press has none: now."
  [{:keys [beats now-ms input-time]} bpm]
  (let [beats (double (or beats 0.0))]
    (if (and (number? input-time) (number? now-ms) (number? bpm))
      (let [age (Math/clamp (- (double now-ms) (double input-time)) 0.0 (double max-input-age-ms))]
        (- beats (/ (* (double bpm) age) 60000.0)))
      beats)))


;; Switching

(defn commit
  "state with map id in use, and no switch pending. Every switch lands here:
   a press at once, a due one, Stop and Retrigger, Use now. While a Map
   cycle runs, a map that lands pauses it on that map ([:zone-map
   :cycle-paused?], zones plan Z5 S-2, Z5-Q2 A); :cycle, the CYCLE pad's,
   resumes it and leaves the active map as it is."
  [state id]
  (if (= :cycle id)
    (-> state
        (assoc-in [:zone-map :pending] nil)
        (assoc-in [:zone-map :cycle-paused?] false))
    (cond-> (-> state
                (assoc-in [:zone-map :active] id)
                (assoc-in [:zone-map :pending] nil))
      (cycle-on? state) (assoc-in [:zone-map :cycle-paused?] true))))

(defn resume-cycle
  "state with a paused Map cycle resumed when one of cells (effects cells
   just switched on) holds a Map cycle (zones plan Z5, 07 §8.6)."
  [state cells]
  (if (and (get-in state [:zone-map :cycle-paused?])
           (some #(holds-cycle? (get-in state [:chains :effect-chains %])) cells))
    (assoc-in state [:zone-map :cycle-paused?] false)
    state))

(defn cycling?
  "Does the Map cycle pick the map now: one runs (cycle-on?) and isn't
   paused?"
  [state]
  (and (cycle-on? state) (not (get-in state [:zone-map :cycle-paused?]))))

(defn- clock-on?
  "Can a press wait for a beat: the clock thread runs and the transport
   plays (06 SQ-2)?"
  [clock]
  (boolean (and (:running? clock) (:playing? clock))))

(defn schedule-slot
  "The rule for when a live switch lands (spec §9, 06 §8.4), the map pads'
   and the pattern pads' alike (zones plan Z5): a press of value (Shift or
   the pad's setting: bar?) on slot {:active (the value in use) :pending (a
   switch waiting, {:id k value :at-beat :bar?}, or nil) :key k (what the
   waiting switch names its value by: :map, :style)}, at clock {:beats (the
   global beats) :running? (the clock thread's) :playing? (the transport's)
   :bpm :now-ms :input-time :id}. A waiting switch already due lands first;
   then pressing the value in use cancels a waiting one; otherwise the press
   lands at once (switch-at nil: no clock, or no tempo from a caller that
   passes its own :bpm; or a beat already reached) or waits, replacing any other, named by :id (a new uuid
   without). nil is a value like any other. Returns {:active :pending
   :landed [v …]}: the slot after the press, and what landed, in order."
  [{:keys [active pending key]} value bar? clock]
  (let [now (double (or (:beats clock) 0.0))
        due-first? (boolean (and pending (due? (:at-beat pending) now)))
        landed (if due-first? [(get pending key)] [])
        active (if due-first? (get pending key) active)]
    (if (= value active)
      {:active active :pending nil :landed landed}
      (let [bpm (:bpm clock)
            at (switch-at {:beats (press-beats clock bpm) :bpm bpm :bar? bar? :clock? (clock-on? clock)})]
        (if (or (nil? at) (due? at now))
          {:active value :pending nil :landed (conj landed value)}
          {:active active
           :pending {:id (or (:id clock) (random-uuid)) key value :at-beat at :bar? (boolean bar?)}
           :landed landed})))))

(defn schedule
  "A press of map-id (Shift or the pad's setting: bar?), from clock ({:beats
   the global beats :running? the clock thread's :now-ms :input-time :id}):
   schedule-slot on [:zone-map], with the tempo (ex/bpm) and the
   transport [:playback :playing?]. While a Map cycle picks the map, the
   value in use is :cycle (zones plan Z5): a map pad then switches and
   pauses it, even the active map's, and CYCLE cancels a waiting switch;
   with no Map cycle on, CYCLE does nothing. What lands goes through
   commit; a switch that waits is [:zone-map :pending] {:id :map :at-beat
   :bar?}."
  [state map-id bar? clock]
  (if (and (= :cycle map-id) (not (cycle-on? state)))
    state
    (let [{:keys [pending landed]} (schedule-slot {:active (if (cycling? state)
                                                             :cycle
                                                             (or (get-in state [:zone-map :active]) default-map-id))
                                                   :pending (get-in state [:zone-map :pending])
                                                   :key :map}
                                                  map-id bar?
                                                  (assoc clock
                                                         :bpm (ex/bpm state)
                                                         :playing? (boolean (get-in state [:playback :playing?]))))]
      (assoc-in (reduce commit state landed) [:zone-map :pending] pending))))


;; The map editor's warnings (06 §7.5)

(defn- lane-zones
  "The zone that lands on lane i of m: zone i, unless its override sends it
   elsewhere (no zone wraps onto a lane, Q-Z1 C)."
  [m i]
  (let [zone (targets/zone-ref i)]
    (if (contains? (:overrides m) zone) [] [zone])))

(defn- past-zones
  "The zones of in-use (the zones the show uses) past m's lanes with no
   override, in order: those :past-lanes sends, or that go nowhere."
  [m in-use]
  (let [n (count (:lanes m))]
    (sort-by targets/zone-index
             (filter #(and (<= n (long (targets/zone-index %))) (not (contains? (:overrides m) %))) in-use))))

(defn- zones-text [names zs]
  (if (next zs)
    (str "zones " (str/join ", " (map #(targets/zone-name names %) zs)) " go nowhere")
    (str "zone " (targets/zone-name names (first zs)) " goes nowhere")))

(defn- known? [names ref]
  (or (= :all ref) (contains? (:groups names) ref)))

(defn- gone-name [names ref]
  (str/replace (targets/ref-name names ref) #" \(missing\)$" ""))

(defn- ref-line
  "What is wrong with where label (\"Lane 2\", \"Past the lanes\") sends
   zs: nothing, a group that's gone, one with no projector (said only when
   zs isn't empty), or one that reaches the audience (when audience?)."
  [{:keys [names reach audience]} label ref zs audience?]
  (cond
    (nil? ref) (when (seq zs) (str label " is empty: " (zones-text names zs) "."))
    (not (known? names ref)) (when (seq zs) (str label ": " (gone-name names ref) " no longer exists, so " (zones-text names zs) "."))
    (zero? (long (get reach ref 0))) (when (seq zs) (str label " (" (targets/ref-name names ref) ") has no projector: " (zones-text names zs) "."))
    (and audience? (contains? audience ref)) (str label " (" (targets/ref-name names ref) ") reaches the audience.")))

(defn- lanes-text [n]
  (str n (if (= 1 n) " lane" " lanes")))

(defn- nowhere-line
  "The line for zs, zones past m's lanes that go nowhere: what to do, for
   one of yours (a lane, an override, Past the lanes) or a built-in
   (Duplicate it)."
  [names m zs]
  (let [one? (not (next zs))
        said (str/join ", " (map #(targets/zone-name names %) zs))
        n (count (:lanes m))]
    (str (if one? "Zone " "Zones ") said (if one? " goes nowhere: " " go nowhere: ")
         (if (:built-in? m)
           (str (:name m) " has " (lanes-text n) ". Duplicate it to send " (if one? said "them") " somewhere.")
           (str "this map has " (lanes-text n) ". Give " (if one? "it" "them") " a lane or an override, or set Past the lanes.")))))

(defn map-warnings
  "What the map editor says of map m (06 §7.5), in lane order, then of the
   zones past its lanes, then of the overrides: \"No lanes: every zone goes
   nowhere.\", \"Lane 2 is empty: zone B goes nowhere.\", \"Lane 2
   (Graphics) has no projector: …\", \"Lane 2 (Crowd Scanning) reaches the
   audience.\"; \"Zone D goes nowhere: this map has 2 lanes. …\" for the
   zones the show uses past the lanes with no override, when m has no
   :past-lanes, else its lines as a lane's (\"Past the lanes (Graphics) has
   no projector: zone D goes nowhere.\"); \"Override C → Front: Front no
   longer exists.\" ctx: {:names (targets/names) :in-use (the zones the
   show uses) :reach {ref n} (how many lasers each ref reaches) :audience
   (the refs that reach the crowd)}."
  [m {:keys [names in-use] :as ctx}]
  (let [lanes (:lanes m)
        past (:past-lanes m)]
    (if (and (empty? lanes) (nil? past))
      ["No lanes: every zone goes nowhere."]
      (let [zs (past-zones m in-use)]
        (-> []
            (into (keep-indexed (fn [i lane] (ref-line ctx (str "Lane " (inc i)) lane (lane-zones m i) true))) lanes)
            (into (if (nil? past)
                    (when (seq zs) [(nowhere-line names m zs)])
                    (keep identity [(ref-line ctx "Past the lanes" past zs (not (some #{past} lanes)))])))
            (into (keep (fn [[zone ref]]
                          (when-not (known? names ref)
                            (let [n (gone-name names ref)]
                              (str "Override " (targets/zone-name names zone) " → " n ": " n " no longer exists.")))))
                  (sort-by (comp targets/zone-index key) (:overrides m))))))))


;; Who uses a group (06 §8.7)

(defn- tally
  "usage's counts over ref-sets: {:direct :through :zones (a set)}."
  [m ref-sets ref]
  (let [sends? #(and (targets/zone-ref? %) (= ref (zone-lane m %)))]
    (reduce (fn [acc refs]
              (if (contains? refs ref)
                (update acc :direct inc)
                (if-let [zs (seq (filter sends? refs))]
                  (-> acc (update :through inc) (update :zones into zs))
                  acc)))
            {:direct 0 :through 0 :zones #{}}
            ref-sets)))

(defn usage
  "Who draws to ref (06 §8.7, Q-Z5 A), from ref-sets (each cue's refs,
   targets/cue-refs: its column's and the show's defaults included) and m,
   the map in use: {:direct (the cues with ref among their refs) :through
   (the others, with a zone m sends to ref) :zones (those zones, in order)}.
   A cue that does both counts once, as direct, so the two add up to every
   cue that reaches ref. Given show-ref-sets too (the library's shows'),
   they count among :direct and :through, and :shows {:direct :through}
   says how many of those are shows, when any is."
  ([m ref-sets ref]
   (update (tally m ref-sets ref) :zones #(vec (sort-by targets/zone-index %))))
  ([m ref-sets show-ref-sets ref]
   (let [cues (tally m ref-sets ref)
         shows (tally m show-ref-sets ref)]
     (cond-> {:direct (+ (:direct cues) (:direct shows))
              :through (+ (:through cues) (:through shows))
              :zones (vec (sort-by targets/zone-index (into (:zones cues) (:zones shows))))}
       (pos? (+ (:direct shows) (:through shows)))
       (assoc :shows (select-keys shows [:direct :through]))))))

(defn next-custom-id
  "A new custom map's id: :map/custom-1, or the first unused one."
  [state]
  (first (remove #(contains? (:zone-maps state) %)
                 (map #(keyword "map" (str "custom-" %)) (iterate inc 1)))))
