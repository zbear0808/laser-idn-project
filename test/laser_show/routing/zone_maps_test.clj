(ns laser-show.routing.zone-maps-test
  "Zone maps (zones plan Z4, 06 §4.1, §8.4; spec 01 §4, §9): the built-ins,
   zones past the lanes going nowhere or to Past the lanes (zones revisions
   ZV2, Q-Z1 C), overrides, the effective map's order, when a switch lands,
   a press scheduling it, pinning, and the editor's warnings.
   no-zone-reaches-more-than-it-did-test is seeded: ZONES_FUZZ_SEED=<n>
   runs one seed, ZONES_FUZZ_SEEDS=<n> seeds 1 to n."
  (:require [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.walk :as walk]))

(def ^:private crowd-sweep
  {:id :map/custom-1 :name "Crowd sweep" :lanes [:auto/left :crowd] :overrides {:zone/c :auto/center}})

(def ^:private state
  {:zone-maps {:map/custom-1 crowd-sweep
               :map/custom-2 {:id :map/custom-2 :name "Beams first" :lanes [:graphics]}}
   :zone-map {:active :map/left-right :pending nil}
   :timing {:bpm 120.0}
   :playback {:playing? true}})

(def ^:private running {:running? true})

(deftest built-in-maps-test
  (is (= [{:id :map/left-right :name "Left / Right" :lanes [:auto/left :auto/right] :overrides {} :built-in? true}
          {:id :map/odd-even :name "Odd / Even" :lanes [:auto/odd :auto/even] :overrides {} :built-in? true}
          {:id :map/unison :name "Unison" :lanes [:all] :past-lanes :all :overrides {} :built-in? true}
          {:id :map/each-laser :name "Each laser" :lanes [] :each-laser? true :overrides {} :built-in? true}]
         zone-maps/built-ins))
  (is (= [nil nil :all nil] (mapv :past-lanes zone-maps/built-ins)) "Unison sends the zones past its one lane to All (Q-ZV1 A)")
  (is (= :map/left-right zone-maps/default-map-id))
  (testing "every map: the built-ins, then yours by name"
    (is (= [:map/left-right :map/odd-even :map/unison :map/each-laser :map/custom-2 :map/custom-1]
           (mapv :id (zone-maps/all-maps state)))))
  (testing "by id"
    (is (= "Odd / Even" (:name (zone-maps/map-by-id state :map/odd-even))))
    (is (= crowd-sweep (zone-maps/map-by-id state :map/custom-1)))
    (is (nil? (zone-maps/map-by-id state :map/gone)))
    (is (zone-maps/built-in? :map/unison))
    (is (not (zone-maps/built-in? :map/custom-1)))
    (testing "a stored map can't take a built-in's place"
      (is (= "Left / Right" (:name (zone-maps/map-by-id (assoc-in state [:zone-maps :map/left-right] {:name "Mine"}) :map/left-right)))))))

(deftest each-laser-is-a-built-in-test
  (testing "zones revisions ZV4 (Q-ZV4 A): Each laser, the fourth built-in, its lanes the rig's (routing.rig/map-lanes)"
    (let [each (zone-maps/map-by-id state :map/each-laser)]
      (is (= "Each laser" (:name each)))
      (is (zone-maps/built-in? :map/each-laser))
      (is (true? (:each-laser? each)))
      (is (= [] (:lanes each)) "derived from the rig, never stored")
      (is (nil? (:past-lanes each)) "a zone past the lasers goes nowhere")
      (is (= :map/each-laser (zone-maps/effective-map-id (assoc-in state [:zone-map :active] :map/each-laser) 0.0 nil))
          "a map the show can be on")
      (is (= "Each laser" (:name (zone-maps/map-by-id (assoc-in state [:zone-maps :map/each-laser] {:name "Mine"}) :map/each-laser)))
          "a stored map can't take its place either"))))

(deftest zones-past-the-lanes-go-nowhere-test
  (let [lr (zone-maps/map-by-id state :map/left-right)]
    (is (= [:auto/left :auto/right nil nil nil]
           (mapv #(zone-maps/zone-lane lr %) [:zone/a :zone/b :zone/c :zone/d :zone/e]))
        "§7.2: A, B, C, D, E: Left, Right, then nowhere (Q-Z1 C)")
    (is (nil? (zone-maps/zone-lane lr :zone/ab)) "zone 27 too")
    (is (= [nil nil] (mapv #(zone-maps/zone-lane (zone-maps/map-by-id state :map/odd-even) %) [:zone/c :zone/d])) "Odd / Even too")
    (is (= [true true false false] (mapv #(targets/goes-nowhere? lr %) [:zone/c :zone/ab :zone/a :graphics]))
        "goes-nowhere?: never for a zone with a lane, nor for a ref that isn't a zone")
    (is (= [:all :all :all :all] (mapv #(zone-maps/zone-lane (zone-maps/map-by-id state :map/unison) %) [:zone/a :zone/b :zone/z :zone/aa]))
        "§7.2: Unison sends every zone to All, through its Past the lanes (Q-ZV1 A)")
    (is (= [:graphics nil] (mapv #(zone-maps/zone-lane {:lanes [:graphics]} %) [:zone/a :zone/q])) "one lane: Q past it")
    (is (nil? (zone-maps/zone-lane {:lanes [:all]} :zone/b)) "§7.2: a copy of Unison saved before: B goes nowhere")
    (is (nil? (zone-maps/zone-lane lr :graphics)) "a ref that isn't a zone has no lane")))

(deftest overrides-reach-past-the-lanes-test
  (is (= [:auto/left :crowd :auto/center nil]
         (mapv #(zone-maps/zone-lane crowd-sweep %) [:zone/a :zone/b :zone/c :zone/d]))
      "§7.2's Quad: C, past the two lanes, goes to Center by its override; D goes nowhere")
  (is (= :auto/center (zone-maps/zone-lane {:lanes [] :overrides {:zone/c :auto/center}} :zone/c))
      "an override needs no lane")
  (is (= :auto/center (zone-maps/zone-lane {:lanes [:all] :past-lanes :graphics :overrides {:zone/c :auto/center}} :zone/c))
      "and beats Past the lanes")
  (is (= :graphics (zone-maps/zone-lane {:lanes [:all] :overrides {:zone/a :graphics}} :zone/a)) "and a lane"))

(deftest empty-lanes-go-nowhere-test
  (is (nil? (zone-maps/zone-lane {:lanes []} :zone/a)) "no lanes")
  (is (nil? (zone-maps/zone-lane {} :zone/a)))
  (is (= [:auto/left nil nil nil] (mapv #(zone-maps/zone-lane {:lanes [:auto/left nil]} %) [:zone/a :zone/b :zone/c :zone/d]))
      "§7.2: an empty lane's zone goes nowhere, and so do the zones past the lanes")
  (is (nil? (zone-maps/zone-lane {:lanes [:zone/b]} :zone/a)) "a zone never maps to a zone"))

(deftest past-lanes-sends-the-rest-test
  (let [m {:lanes [:graphics] :past-lanes :all}]
    (is (= [:graphics :all :all] (mapv #(zone-maps/zone-lane m %) [:zone/a :zone/b :zone/q])) "§7.2: Q goes to All")
    (is (false? (targets/goes-nowhere? m :zone/q))))
  (is (nil? (zone-maps/zone-lane {:lanes [:graphics] :past-lanes nil} :zone/b)) "nil: nowhere")
  (is (nil? (zone-maps/zone-lane {:lanes [:graphics] :past-lanes :zone/a} :zone/b)) "a zone never maps to a zone")
  (is (= [:auto/left nil :all] (mapv #(zone-maps/zone-lane {:lanes [:auto/left nil] :past-lanes :all} %) [:zone/a :zone/b :zone/c]))
      "an empty lane stays empty: Past the lanes is for the zones past them")
  (is (= :all (zone-maps/zone-lane {:lanes [] :past-lanes :all} :zone/a)) "with no lanes, every zone"))

(defn- zm-wrapped-lane
  "426648c2's rule, the seeded test's oracle: zone i's override, else lane
   i mod n, so zones wrapped over the lanes."
  [m zone]
  (when-let [i (targets/zone-index zone)]
    (let [lanes (:lanes m)
          n (count lanes)
          lane (get (:overrides m) zone (when (pos? n) (nth lanes (mod i n))))]
      (when (and (keyword? lane) (not (targets/zone-ref? lane)))
        lane))))

(defn- zm-fuzz-state
  "A rig and a map from steps (zm-fuzz-steps): lasers in order, each with its
   switches and groups; the map in use a built-in, or a map of yours from
   the lanes and overrides the steps keep, saved before ZV2 (no
   :past-lanes)."
  [steps]
  (let [lasers (filter #(= :laser (:op %)) steps)
        {:keys [built-in middle] :or {middle :split}} (some #(when (= :map (:op %)) %) steps)]
    {:projectors (into {} (map-indexed (fn [i {:keys [id enabled? excluded? groups]}]
                                         [id {:name (name id) :host (str "10.0.1." (inc i)) :service-id 1
                                              :enabled? enabled? :exclude-from-all? excluded? :zone-groups groups}])
                                       lasers))
     :rig {:order (mapv :id lasers) :middle middle}
     :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd"}}
     :zone-maps (if built-in
                  {}
                  {:map/custom-1 {:name "Mine"
                                  :lanes (into [] (keep #(when (= :lane (:op %)) (:ref %))) steps)
                                  :overrides (into {} (keep #(when (= :override (:op %)) [(:zone %) (:ref %)])) steps)}})
     ::map-id (or built-in :map/custom-1)}))

(defn- zm-fuzz-steps [^java.util.Random rng]
  (let [pick #(nth % (.nextInt rng (count %)))
        n (.nextInt rng 13)
        refs (into [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :graphics :crowd :gone nil :zone/b]
                   (map #(rig/laser-ref (keyword (str "z" %))) (range 1 (inc n))))]
    (vec (concat
          (for [k (range 1 (inc n))]
            {:op :laser :id (keyword (str "z" k)) :enabled? (< (.nextDouble rng) 0.85) :excluded? (< (.nextDouble rng) 0.15)
             :groups (vec (distinct (repeatedly (.nextInt rng 3) #(pick [:graphics :crowd]))))})
          (repeatedly (.nextInt rng 6) (fn [] {:op :lane :ref (pick refs)}))
          (repeatedly (.nextInt rng 3) (fn [] {:op :override :zone (targets/zone-ref (.nextInt rng 8)) :ref (pick refs)}))
          [{:op :map :middle (pick [:split :both :left :right :none])
            :built-in (pick [nil nil :map/left-right :map/odd-even :map/unison])}]))))

(defn- zm-fuzz-problem
  "What is wrong with the steps' world: a zone that reaches an entry now it
   didn't reach with zones wrapping, or under Unison anything but what it
   did; nil for nothing."
  [steps]
  (let [state (zm-fuzz-state steps)
        map-id (::map-id state)
        m (zone-maps/map-by-id state map-id)
        r (rig/routing (rig/routing-inputs state map-id))]
    (some (fn [i]
            (let [zone (targets/zone-ref i)
                  now (set (rig/resolve-ref r zone))
                  before (set (get (:refs r) (zm-wrapped-lane m zone) []))]
              (cond
                (not (set/subset? now before)) {:problem (str (pr-str zone) " under " map-id " reaches " (pr-str (sort-by str (set/difference now before))) " it didn't")}
                (and (= :map/unison map-id) (not= now before)) {:problem (str (pr-str zone) " under Unison: " (pr-str now) ", was " (pr-str before))})))
          (range 30))))

(deftest no-zone-reaches-more-than-it-did-test
  (testing "§7.2's invariant: with zones no longer wrapping, what a zone reaches is a subset of what it reached, and under Unison the same"
    (doseq [seed (walk/seeds "ZONES_FUZZ" [20261203])]
      (let [rng (java.util.Random. (long seed))
            failure (some (fn [_] (let [steps (zm-fuzz-steps rng)]
                                    (when (zm-fuzz-problem steps) steps)))
                          (range 400))]
        (is (nil? failure)
            (when failure
              (let [{:keys [steps] {:keys [problem]} :failure} (walk/shrink failure zm-fuzz-problem)]
                (println (str "ZONES FUZZ FAILURE, seed " seed " (ZONES_FUZZ_SEED=" seed "): " problem
                              "\nInput: " (pr-str failure) "\nShrunk: " (pr-str steps)))
                (str "seed " seed ": " problem))))))))

(deftest effective-map-order-test
  (let [pending (fn [at] (assoc-in state [:zone-map :pending] {:id 1 :map :map/odd-even :at-beat at :bar? false}))]
    (testing "the active map"
      (is (= :map/left-right (zone-maps/effective-map-id state 3.0 nil))))
    (testing "a pending switch, once due"
      (is (= :map/left-right (zone-maps/effective-map-id (pending 17.0) 16.99 nil)) "not yet")
      (is (= :map/odd-even (zone-maps/effective-map-id (pending 17.0) 17.0 nil)) "on the beat")
      (is (= :map/odd-even (zone-maps/effective-map-id (pending 17.0) (- 17.0 1e-12) nil)) "a hair before counts")
      (is (= :map/odd-even (zone-maps/effective-map-id (pending 17.0) 18.5 nil)) "and after, until it is committed"))
    (testing "the Map cycle's pick (Z5) beats the active map, unless the cycle is paused"
      (is (= :map/unison (zone-maps/effective-map-id state 3.0 :map/unison)))
      (is (= :map/left-right (zone-maps/effective-map-id (assoc-in state [:zone-map :cycle-paused?] true) 3.0 :map/unison)))
      (is (= :map/odd-even (zone-maps/effective-map-id (pending 2.0) 3.0 :map/unison)) "a due switch beats the cycle"))
    (testing "an id that is no map is Left / Right"
      (is (= :map/left-right (zone-maps/effective-map-id (assoc-in state [:zone-map :active] :map/gone) 0.0 nil)))
      (is (= :map/left-right (zone-maps/effective-map-id {} 0.0 nil)) "nothing set")
      (is (= :map/custom-1 (zone-maps/effective-map-id (assoc-in state [:zone-map :active] :map/custom-1) 0.0 nil))))))

(deftest switch-at-table-test
  (testing "06 §8.4 at 120 BPM: the window is 0.1 beat, 0.025 bar"
    (doseq [[beats bar? at] [[16.04 false nil]
                             [16.50 false 17.0]
                             [16.93 false 17.0]
                             [16.04 true nil]
                             [17.00 true 20.0]
                             [19.95 true 20.0]]]
      (is (= at (zone-maps/switch-at {:beats beats :bpm 120.0 :bar? bar? :clock? true}))
          (str beats (if bar? " bar" " beat")))))
  (testing "no clock, no tempo: at once"
    (is (nil? (zone-maps/switch-at {:beats 16.5 :bpm 120.0 :clock? false})))
    (is (nil? (zone-maps/switch-at {:beats 16.5 :bpm 0.0 :clock? true})))
    (is (nil? (zone-maps/switch-at {:beats 16.5 :bpm nil :clock? true})))
    (doseq [bpm [##NaN ##Inf ##-Inf -120.0 "120"]]
      (is (nil? (zone-maps/switch-at {:beats 16.5 :bpm bpm :clock? true})) (str "a tempo of " (pr-str bpm))))
    (doseq [beats [##NaN ##Inf ##-Inf nil "16.5"]]
      (is (nil? (zone-maps/switch-at {:beats beats :bpm 120.0 :clock? true})) (str "beats of " (pr-str beats))))
    (is (= 17.0 (zone-maps/switch-at {:beats 33/2 :bpm 120 :clock? true})) "a ratio and a long read as doubles"))
  (testing "the window follows the tempo: 0.2 beat at 240 BPM"
    (is (nil? (zone-maps/switch-at {:beats 16.15 :bpm 240.0 :clock? true})))
    (is (= 17.0 (zone-maps/switch-at {:beats 16.25 :bpm 240.0 :clock? true}))))
  (testing "a press dated by its input counts from then, at most 250 ms back"
    (let [close? (fn [a b] (< (Math/abs (- (double a) (double b))) 1e-9))]
      (is (close? 16.0 (zone-maps/press-beats {:beats 16.3 :now-ms 1150 :input-time 1000} 120.0)) "150 ms: 0.3 beat")
      (is (close? 15.8 (zone-maps/press-beats {:beats 16.3 :now-ms 5000 :input-time 1000} 120.0)) "never more than 250 ms")
      (is (= 16.3 (zone-maps/press-beats {:beats 16.3 :now-ms 1000} 120.0)) "a pad press: now")
      (is (= 16.3 (zone-maps/press-beats {:beats 16.3 :now-ms 1000 :input-time 2000} 120.0)) "never ahead"))))

(deftest schedule-test
  (let [clock (fn [beats] (assoc running :beats beats :now-ms 0 :id :p1))]
    (testing "within 50 ms of a beat: at once"
      (is (= {:active :map/odd-even :pending nil}
             (:zone-map (zone-maps/schedule state :map/odd-even false (clock 16.04))))))
    (testing "otherwise on the next beat, pending"
      (is (= {:active :map/left-right :pending {:id :p1 :map :map/odd-even :at-beat 17.0 :bar? false}}
             (:zone-map (zone-maps/schedule state :map/odd-even false (clock 16.5))))))
    (testing "or the next bar"
      (is (= {:id :p1 :map :map/unison :at-beat 20.0 :bar? true}
             (get-in (zone-maps/schedule state :map/unison true (clock 17.0)) [:zone-map :pending]))))
    (let [waiting (zone-maps/schedule state :map/odd-even false (clock 16.5))]
      (testing "another press replaces the pending one"
        (is (= {:active :map/left-right :pending {:id :p1 :map :map/unison :at-beat 17.0 :bar? false}}
               (:zone-map (zone-maps/schedule waiting :map/unison false (clock 16.6))))))
      (testing "pressing the active map cancels it"
        (is (= {:active :map/left-right :pending nil}
               (:zone-map (zone-maps/schedule waiting :map/left-right false (clock 16.6))))))
      (testing "a pending switch already due is committed first"
        (is (= {:active :map/odd-even :pending {:id :p1 :map :map/unison :at-beat 18.0 :bar? false}}
               (:zone-map (zone-maps/schedule waiting :map/unison false (clock 17.5)))))
        (is (= {:active :map/odd-even :pending nil}
               (:zone-map (zone-maps/schedule waiting :map/odd-even false (clock 17.5))))
            "and then it is the active map: nothing to do")))
    (testing "no clock thread, or the transport stopped: at once"
      (is (= :map/odd-even (get-in (zone-maps/schedule state :map/odd-even false (assoc (clock 16.5) :running? false)) [:zone-map :active])))
      (is (= :map/odd-even (get-in (zone-maps/schedule (assoc-in state [:playback :playing?] false) :map/odd-even false (clock 16.5))
                                   [:zone-map :active]))))
    (testing "a press from a key counts from when it was played"
      (is (= :map/odd-even (get-in (zone-maps/schedule state :map/odd-even false (assoc (clock 16.2) :now-ms 1100 :input-time 1000))
                                   [:zone-map :active]))
          "16.2 beats now, 16.0 when it was pressed: at once"))
    (testing "every switch lands through commit"
      (is (= {:active :map/unison :pending nil} (:zone-map (zone-maps/commit (assoc-in state [:zone-map :pending] {:map :map/odd-even}) :map/unison)))))))

(deftest schedule-slot-is-the-map-rule-test
  ;; Zones plan Z5 (07 §4.3): the rule a map pad's press follows, on any live
  ;; switch's slot, so the pattern pads land as the map pads do
  (let [clock (fn [beats & {:as more}]
                (merge {:beats beats :running? true :playing? true :bpm 120.0 :now-ms 0 :id :p1} more))
        slot {:active :alternate :pending nil :key :style}
        press (fn [slot value & [bar? c]] (zone-maps/schedule-slot slot value bar? (or c (clock 16.5))))]
    (testing "within 50 ms of a beat: it lands at once"
      (is (= {:active :chase :pending nil :landed [:chase]} (press slot :chase false (clock 16.04)))))
    (testing "otherwise it waits for the next beat, under the slot's key"
      (is (= {:active :alternate :pending {:id :p1 :style :chase :at-beat 17.0 :bar? false} :landed []}
             (press slot :chase))))
    (testing "or the next bar"
      (is (= {:id :p1 :style :off :at-beat 20.0 :bar? true} (:pending (press slot :off true (clock 17.0))))))
    (let [waiting (press slot :chase)]
      (testing "another press replaces the waiting one"
        (is (= {:active :alternate :pending {:id :p2 :style :swap :at-beat 17.0 :bar? false} :landed []}
               (press (assoc waiting :key :style) :swap false (clock 16.6 :id :p2)))))
      (testing "pressing the value in use cancels it"
        (is (= {:active :alternate :pending nil :landed []} (press (assoc waiting :key :style) :alternate false (clock 16.6)))))
      (testing "one already due lands first"
        (is (= {:active :chase :pending {:id :p1 :style :swap :at-beat 18.0 :bar? false} :landed [:chase]}
               (press (assoc waiting :key :style) :swap false (clock 17.5))))
        (is (= {:active :chase :pending nil :landed [:chase]} (press (assoc waiting :key :style) :chase false (clock 17.5)))
            "and then it is the value in use: nothing more")))
    (testing "nil is a value like any other (the pattern pads' As set)"
      (is (= {:active nil :pending nil :landed []} (press {:active nil :key :style} nil)))
      (is (= {:active nil :pending nil :landed [nil]} (press slot nil false (clock 16.5 :running? false)))))
    (testing "no clock thread, the transport stopped, no tempo: at once"
      (doseq [c [(clock 16.5 :running? false) (clock 16.5 :playing? false) (clock 16.5 :bpm 0.0) (clock 16.5 :bpm nil)]]
        (is (= {:active :chase :pending nil :landed [:chase]} (press slot :chase false c)))))
    (testing "a learned key's press counts from when it was played"
      (is (= [:chase] (:landed (press slot :chase false (clock 16.2 :now-ms 1100 :input-time 1000))))))
    (testing "a waiting switch is named: the clock's :id, else a new one"
      (is (uuid? (get-in (press slot :chase false (dissoc (clock 16.5) :id)) [:pending :id]))))
    (testing "the map pads' schedule is this rule on [:zone-map], with the show's tempo and transport"
      (let [c (fn [beats] {:beats beats :running? true :now-ms 0 :id :p1})]
        (doseq [[label s map-id bar? beats] [["at once" state :map/odd-even false 16.04]
                                             ["the next beat" state :map/odd-even false 16.5]
                                             ["the bar" state :map/unison true 17.0]
                                             ["stopped" (assoc-in state [:playback :playing?] false) :map/odd-even false 16.5]
                                             ["due first" (assoc-in state [:zone-map :pending] {:id :p0 :map :map/unison :at-beat 16.0 :bar? false})
                                              :map/odd-even false 16.5]]]
          (testing label
            (let [{:keys [active pending landed]} (zone-maps/schedule-slot (assoc (:zone-map s) :key :map) map-id bar?
                                                                           (assoc (c beats) :bpm (get-in s [:timing :bpm])
                                                                                  :playing? (get-in s [:playback :playing?])))]
              (is (= {:active active :pending pending} (select-keys (:zone-map (zone-maps/schedule s map-id bar? (c beats))) [:active :pending])))
              (is (vector? landed)))))))))

(deftest pin-test
  (let [lr (zone-maps/map-by-id state :map/left-right)]
    (is (= :auto/left (zone-maps/pin lr :zone/a)))
    (is (= [:auto/left :auto/right] (zone-maps/pin lr [:zone/a :zone/b])))
    (is (= [:graphics :auto/right] (zone-maps/pin lr [:graphics :zone/b])) "a group stays")
    (is (= :graphics (zone-maps/pin lr :graphics)))
    (is (= :graphics (zone-maps/pin {:lanes [nil]} [:zone/a :graphics])) "a zone on an empty lane goes")
    (is (= :auto/left (zone-maps/pin lr [:zone/a :zone/c])) "and so does one past the lanes")
    (is (nil? (zone-maps/pin {:lanes []} :zone/a)))
    (is (= [:crowd :auto/center] (zone-maps/pin crowd-sweep [:zone/b :zone/c])) "overrides too")
    (is (= targets/pin zone-maps/pin))))

(deftest map-warnings-test
  (let [names (targets/names [{:id :all :name "All" :kind :all} {:id :auto/left :name "Left" :kind :auto}
                              {:id :auto/right :name "Right" :kind :auto} {:id :auto/center :name "Center" :kind :auto}
                              {:id :graphics :name "Graphics" :kind :custom} {:id :crowd :name "Crowd Scanning" :kind :custom}]
                             {})
        ctx {:names names :in-use #{:zone/a :zone/b :zone/d}
             :reach {:all 3 :auto/left 1 :auto/right 1 :auto/center 1 :crowd 1 :graphics 0}
             :audience #{:crowd}}
        d-past "Zone D goes nowhere: this map has 2 lanes. Give it a lane or an override, or set Past the lanes."]
    (is (= [] (zone-maps/map-warnings {:lanes [:auto/left :all :all :all]} ctx)) "nothing to say")
    (is (= [d-past] (zone-maps/map-warnings {:lanes [:auto/left :all]} ctx)) "§7.2: D, in use, past the two lanes")
    (is (= ["Zone D goes nowhere: Left / Right has 2 lanes. Duplicate it to send D somewhere."]
           (zone-maps/map-warnings (zone-maps/map-by-id {} :map/left-right) ctx))
        "§7.2: a built-in says to duplicate it")
    (is (= ["Zones B, D go nowhere: this map has 1 lane. Give them a lane or an override, or set Past the lanes."]
           (zone-maps/map-warnings {:lanes [:auto/left]} ctx)))
    (is (= [] (zone-maps/map-warnings (zone-maps/map-by-id {} :map/unison) ctx)) "Unison sends them to All")
    (is (= ["No lanes: every zone goes nowhere."] (zone-maps/map-warnings {:lanes []} ctx)))
    (is (= ["Lane 2 is empty: zone B goes nowhere." d-past] (zone-maps/map-warnings {:lanes [:auto/left nil]} ctx))
        "§7.2: an empty lane's zone, then the zones past the lanes")
    (is (= ["Lane 3 is empty: zone C goes nowhere." "Zone D goes nowhere: this map has 3 lanes. Give it a lane or an override, or set Past the lanes."]
           (zone-maps/map-warnings {:lanes [:auto/left :all nil]} ctx))
        "lane 3's zone, though the show doesn't use it")
    (is (= ["Lane 2 (Graphics) has no projector: zone B goes nowhere." d-past] (zone-maps/map-warnings {:lanes [:auto/left :graphics]} ctx)))
    (is (= ["Lane 2 (Crowd Scanning) reaches the audience." d-past] (zone-maps/map-warnings crowd-sweep ctx)))
    (is (= ["Zones B, D go nowhere: this map has 1 lane. Give them a lane or an override, or set Past the lanes."
            "Override C → Front: Front no longer exists."]
           (zone-maps/map-warnings {:lanes [:all] :overrides {:zone/c :front}} ctx)))
    (is (= ["Lane 1: Front no longer exists, so zone A goes nowhere."
            "Zones B, D go nowhere: this map has 1 lane. Give them a lane or an override, or set Past the lanes."]
           (zone-maps/map-warnings {:lanes [:front]} ctx)))
    (testing "a zone with an override isn't on its lane, nor past them"
      (is (= ["Lane 2 is empty: zone B goes nowhere."] (zone-maps/map-warnings {:lanes [:auto/left nil] :overrides {:zone/d :all}} ctx)))
      (is (= [] (zone-maps/map-warnings {:lanes [:auto/left nil] :overrides {:zone/b :all :zone/d :all}} ctx))
          "an empty lane whose zone has an override sends nothing nowhere"))
    (testing "zones revisions ZV3: a zone by its name"
      (let [named (assoc ctx :names (targets/names [{:id :all :name "All" :kind :all} {:id :auto/left :name "Left" :kind :auto}
                                                    {:id :auto/right :name "Right" :kind :auto}]
                                                   {:zone/b "Fans" :zone/d "Drops"}))]
        (is (= ["Lane 2 is empty: zone Fans goes nowhere."
                "Zone Drops goes nowhere: this map has 2 lanes. Give it a lane or an override, or set Past the lanes."]
               (zone-maps/map-warnings {:lanes [:auto/left nil]} named)))
        (is (= ["Zone Drops goes nowhere: Left / Right has 2 lanes. Duplicate it to send Drops somewhere."]
               (zone-maps/map-warnings (zone-maps/map-by-id {} :map/left-right) (assoc named :reach {:auto/left 1 :auto/right 1}))))
        (is (= ["Override Drops → Front: Front no longer exists."]
               (zone-maps/map-warnings {:lanes [:all :all] :overrides {:zone/d :front}} (assoc named :reach {:all 3}))))))
    (testing "Past the lanes is a lane: gone, no projector, the audience (§7.2)"
      (is (= [] (zone-maps/map-warnings {:lanes [:auto/left :all] :past-lanes :all} ctx)))
      (is (= ["Lane 2 (Graphics) has no projector: zone B goes nowhere."
              "Past the lanes (Graphics) has no projector: zone D goes nowhere."]
             (zone-maps/map-warnings {:lanes [:auto/left :graphics] :past-lanes :graphics} ctx)))
      (is (= ["Past the lanes: Front no longer exists, so zone D goes nowhere."]
             (zone-maps/map-warnings {:lanes [:auto/left :all] :past-lanes :front} ctx)))
      (is (= ["Past the lanes (Crowd Scanning) reaches the audience."]
             (zone-maps/map-warnings {:lanes [:auto/left :all] :past-lanes :crowd} ctx)))
      (is (= ["Lane 2 (Crowd Scanning) reaches the audience."]
             (zone-maps/map-warnings {:lanes [:auto/left :crowd] :past-lanes :crowd} ctx))
          "said once, for a lane that is the same group")
      (is (= ["Past the lanes (Graphics) has no projector: zones A, B, D go nowhere."]
             (zone-maps/map-warnings {:lanes [] :past-lanes :graphics} ctx))
          "with no lanes, every zone goes there"))
    (testing "the next custom id"
      (is (= :map/custom-3 (zone-maps/next-custom-id state)))
      (is (= :map/custom-1 (zone-maps/next-custom-id {}))))))


;; The Map cycle (zones plan Z5, 07 §8.6; spec §4 with S-2)

(def ^:private cycling
  "state with a Map cycle on in cell [1 1] (B2) and Unison in use."
  (-> state
      (assoc-in [:zone-map :active] :map/unison)
      (assoc-in [:chains :effect-chains [1 1]] {:active? true :items [(zone-patterns/cycle-instance)]})))

(deftest effective-map-order-with-a-cycle-test
  (is (= :map/odd-even (zone-maps/effective-map-id cycling 5.0 :map/odd-even)) "(2) the cycle's pick beats the active map")
  (is (= :map/unison (zone-maps/effective-map-id cycling 5.0 nil)) "(3) no pick: the active map")
  (is (= :map/left-right (zone-maps/effective-map-id (assoc-in cycling [:zone-map :pending] {:id 1 :map :map/left-right :at-beat 2.0}) 5.0 :map/odd-even))
      "(1) a due switch beats the pick")
  (testing "a waiting CYCLE (:cycle) is the pick once due, though the cycle is paused"
    (let [s (-> cycling
                (assoc-in [:zone-map :cycle-paused?] true)
                (assoc-in [:zone-map :pending] {:id 1 :map :cycle :at-beat 14.0}))]
      (is (= :map/unison (zone-maps/effective-map-id s 13.9 :map/odd-even)) "not yet: paused, the active map")
      (is (= :map/odd-even (zone-maps/effective-map-id s 14.0 :map/odd-even)))
      (is (= :map/unison (zone-maps/effective-map-id s 14.0 nil)) "no pick: the active map")))
  (is (= :map/left-right (zone-maps/effective-map-id cycling 5.0 :map/gone)) "a pick that is no map: Left / Right"))

(deftest paused-cycle-gives-the-active-map-test
  (let [paused (assoc-in cycling [:zone-map :cycle-paused?] true)]
    (is (= :map/unison (zone-maps/effective-map-id paused 5.0 :map/odd-even)))
    (testing "a map that lands while the cycle runs pauses it (S-2): the last thing done wins"
      (is (= {:active :map/left-right :pending nil :cycle-paused? true}
             (select-keys (:zone-map (zone-maps/commit cycling :map/left-right)) [:active :pending :cycle-paused?])))
      (is (true? (get-in (zone-maps/commit paused :map/odd-even) [:zone-map :cycle-paused?])) "paused already: it stays so"))
    (testing "CYCLE landing resumes it and leaves the active map as it was"
      (is (= {:active :map/unison :pending nil :cycle-paused? false}
             (select-keys (:zone-map (zone-maps/commit paused :cycle)) [:active :pending :cycle-paused?]))))
    (testing "with no cycle on, a switch pauses nothing"
      (is (not (get-in (zone-maps/commit state :map/odd-even) [:zone-map :cycle-paused?])))
      (is (not (zone-maps/cycle-on? state)))
      (is (zone-maps/cycle-on? cycling))
      (is (not (zone-maps/cycle-on? (assoc-in cycling [:chains :effect-chains [1 1] :active?] false))) "its cell off")
      (is (not (zone-maps/cycle-on? (assoc-in cycling [:chains :effect-chains [1 1] :items 0 :enabled?] false))) "its effect off"))
    (testing "resume-cycle: only for cells that hold a Map cycle"
      (is (false? (get-in (zone-maps/resume-cycle paused [[1 1]]) [:zone-map :cycle-paused?])))
      (is (identical? paused (zone-maps/resume-cycle paused [[0 3]])) "another cell")
      (is (identical? cycling (zone-maps/resume-cycle cycling [[1 1]])) "nothing paused: nothing to do"))
    (testing "a press while the cycle runs: CYCLE is the value in use, so a map pad switches and CYCLE cancels"
      (let [clock {:beats 9.3 :running? true :now-ms 0 :id :p1}
            s (assoc-in cycling [:playback :playing?] true)
            waiting (zone-maps/schedule s :map/unison false clock)]
        (is (= {:id :p1 :map :map/unison :at-beat 10.0 :bar? false} (get-in waiting [:zone-map :pending]))
            "07 §8.6: Unison pressed at 9.30 waits for 10, though it is the active map")
        (is (nil? (get-in (zone-maps/schedule waiting :cycle false clock) [:zone-map :pending])) "CYCLE cancels it")
        (is (= {:id :p1 :map :cycle :at-beat 14.0 :bar? false}
               (get-in (zone-maps/schedule (assoc-in s [:zone-map :cycle-paused?] true) :cycle false (assoc clock :beats 13.5))
                       [:zone-map :pending]))
            "paused, CYCLE waits for the beat like any pad")
        (is (identical? state (zone-maps/schedule state :cycle false clock)) "no cycle on: CYCLE does nothing")))))
