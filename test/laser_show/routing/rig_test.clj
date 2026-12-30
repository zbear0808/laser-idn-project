(ns laser-show.routing.rig-test
  "The rig as data: projector order, the automatic groups, the refs reaching
   each projector, stable identity and scan matching, and the routing each
   tick carries, worked out again only when the rig or a group changes."
  (:require [clojure.edn :as edn]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.safety :as safety]
            [laser-show.routing.rig :as rig]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.test-support.walk :as walk]))

(defn- pid [k] (keyword (str "p" k)))

(defn- w [k] [(pid k) nil nil])

(defn- rig-state
  [n & {:keys [middle disabled excluded]}]
  {:projectors (into {} (for [k (range 1 (inc n))]
                          [(pid k) (cond-> {:name (str "Laser " k) :host (str "10.0.0." k) :service-id 1
                                            :enabled? (not (contains? disabled k))
                                            :zone-groups []}
                                     (contains? excluded k) (assoc :exclude-from-all? true))]))
   :rig (cond-> {:order []} middle (assoc :middle middle))})

(def ^:private five [:auto/left :auto/right :auto/center :auto/odd :auto/even])

(defn- folded [state]
  (select-keys (rig/auto-groups (rig/rig-inputs state)) five))

(def ^:private table
  {0 {:auto/left [] :auto/right [] :auto/center [] :auto/odd [] :auto/even []}
   1 {:auto/left [[:p1 :L nil]] :auto/right [[:p1 :R nil]] :auto/center [(w 1)]
      :auto/odd [[:p1 :L nil]] :auto/even [[:p1 :R nil]]}
   2 {:auto/left [(w 1)] :auto/right [(w 2)] :auto/center [(w 1) (w 2)] :auto/odd [(w 1)] :auto/even [(w 2)]}
   3 {:auto/left [(w 1) [:p2 :L nil]] :auto/right [[:p2 :R nil] (w 3)] :auto/center [(w 2)]
      :auto/odd [(w 1) (w 3)] :auto/even [(w 2)]}
   4 {:auto/left [(w 1) (w 2)] :auto/right [(w 3) (w 4)] :auto/center [(w 2) (w 3)]
      :auto/odd [(w 1) (w 3)] :auto/even [(w 2) (w 4)]}
   5 {:auto/left [(w 1) (w 2) [:p3 :L nil]] :auto/right [[:p3 :R nil] (w 4) (w 5)] :auto/center [(w 3)]
      :auto/odd [(w 1) (w 3) (w 5)] :auto/even [(w 2) (w 4)]}
   6 {:auto/left [(w 1) (w 2) (w 3)] :auto/right [(w 4) (w 5) (w 6)] :auto/center [(w 3) (w 4)]
      :auto/odd [(w 1) (w 3) (w 5)] :auto/even [(w 2) (w 4) (w 6)]}})

(deftest auto-groups-table-test
  (doseq [[n expected] table]
    (testing (str "n = " n)
      (is (= expected (folded (rig-state n))))
      (testing "and one group per laser"
        (is (= (into {} (for [k (range 1 (inc n))] [(keyword "auto.laser" (str "p" k)) [(w k)]]))
               (apply dissoc (rig/auto-groups (rig/rig-inputs (rig-state n))) five)))))))

(deftest driver-id-is-idn-without-one-test
  (is (= :acme/nova (rig/driver-id {:driver :acme/nova})))
  (is (= :idn (rig/driver-id {:host "10.0.0.5"})))
  (is (nil? (rig/driver-id {:driver nil})) "an explicit nil is no driver, not IDN")
  (is (not (rig/idn? {:driver nil})))
  (is (not (rig/idn? {:driver :acme/nova}))))

(deftest middle-policy-test
  (testing "n = 3"
    (doseq [[middle left right] [[:split [(w 1) [:p2 :L nil]] [[:p2 :R nil] (w 3)]]
                                 [:both [(w 1) [:p2 nil :left]] [[:p2 nil :right] (w 3)]]
                                 [:left [(w 1) (w 2)] [(w 3)]]
                                 [:right [(w 1)] [(w 2) (w 3)]]
                                 [:none [(w 1)] [(w 3)]]]]
      (testing (name middle)
        (is (= {:auto/left left :auto/right right :auto/center [(w 2)]
                :auto/odd [(w 1) (w 3)] :auto/even [(w 2)]}
               (folded (rig-state 3 :middle middle)))))))
  (testing "n = 5"
    (doseq [[middle left right] [[:split [(w 1) (w 2) [:p3 :L nil]] [[:p3 :R nil] (w 4) (w 5)]]
                                 [:both [(w 1) (w 2) [:p3 nil :left]] [[:p3 nil :right] (w 4) (w 5)]]
                                 [:left [(w 1) (w 2) (w 3)] [(w 4) (w 5)]]
                                 [:right [(w 1) (w 2)] [(w 3) (w 4) (w 5)]]
                                 [:none [(w 1) (w 2)] [(w 4) (w 5)]]]]
      (testing (name middle)
        (is (= {:auto/left left :auto/right right :auto/center [(w 3)]
                :auto/odd [(w 1) (w 3) (w 5)] :auto/even [(w 2) (w 4)]}
               (folded (rig-state 5 :middle middle)))))))
  (testing "the policy doesn't matter with an even count"
    (doseq [middle [:split :both :left :right :none]]
      (is (= (table 4) (folded (rig-state 4 :middle middle))))))
  (testing "anything else is the default, :split, and the split width is clamped"
    (is (= :split (:middle (rig/rig-inputs (rig-state 3 :middle :sideways)))))
    (is (= (table 3) (folded (rig-state 3 :middle :sideways))))
    (is (= 0.75 (:split-width (rig/rig-inputs {}))))
    (is (= 0.5 (:split-width (rig/rig-inputs {:rig {:split-width 0.1}}))))
    (is (= 1.0 (:split-width (rig/rig-inputs {:rig {:split-width 3}}))))
    (is (= 0.75 (:split-width (rig/rig-inputs {:rig {:split-width "wide"}}))))
    (doseq [bad [##NaN ##Inf ##-Inf]]
      (is (= 0.75 (:split-width (rig/rig-inputs {:rig {:split-width bad}}))) (str bad ": not a finite number, the default")))))

(deftest one-laser-splits-left-right-and-odd-even-test
  (let [state (rig-state 1)]
    (is (= (table 1) (folded state)) "Left and Right, and Odd and Even, are its halves")
    (is (= [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :auto.laser/p1]
           (rig/refs-for state :p1))
        "so it draws both halves' content")
    (is (= (table 1) (folded (rig-state 1 :middle :none))) "whatever the middle policy")))

(deftest disabled-projectors-are-skipped-test
  (let [state (rig-state 3 :disabled #{2})]
    (is (= {:auto/left [(w 1)] :auto/right [(w 3)] :auto/center [(w 1) (w 3)] :auto/odd [(w 1)] :auto/even [(w 3)]}
           (folded state))
        "the two that are on fold as two lasers")
    (is (not (contains? (rig/auto-groups (rig/rig-inputs state)) :auto.laser/p2)) "no group for a laser that is off")
    (is (= [:p1 :p2 :p3] (:order (rig/rig-inputs state))) "it keeps its place")
    (testing "a missing :enabled? counts as on, as the engines say"
      (is (rig/enabled? {}))
      (is (not (rig/enabled? {:enabled? false})))
      (is (= (table 3) (folded (update-in (rig-state 3) [:projectors :p2] dissoc :enabled?)))))))

(deftest offline-laser-keeps-its-place-test
  (let [state (rig-state 3)
        offline (assoc-in state [:backend :streaming :status :projectors :p2] {:state :error :error "unreachable"})]
    (is (= (folded state) (folded offline)) "the streaming status is never read")
    (is (= (table 3) (folded offline)))))

(deftest excluded-laser-leaves-all-and-the-folded-groups-test
  (let [state (rig-state 3 :excluded #{2})
        groups (rig/auto-groups (rig/rig-inputs state))]
    (is (= {:auto/left [(w 1)] :auto/right [(w 3)] :auto/center [(w 1) (w 3)] :auto/odd [(w 1)] :auto/even [(w 3)]}
           (select-keys groups five))
        "the others fold without it")
    (is (= [(w 2)] (get groups :auto.laser/p2)) "it keeps its own group")
    (is (= [(w 1) (w 3)] (:all (rig/ref-entries (rig/rig-inputs state)))))
    (is (= [:auto.laser/p2] (rig/refs-for state :p2)))
    (is (= [:graphics :auto.laser/p2]
           (rig/refs-for (assoc-in state [:projectors :p2 :zone-groups] [:graphics]) :p2))
        "and your groups")))

(deftest ref-entries-test
  (let [state (-> (rig-state 3 :disabled #{3})
                  (assoc-in [:projectors :p1 :zone-groups] [:graphics])
                  (assoc-in [:projectors :p3 :zone-groups] [:graphics])
                  (assoc :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd Scanning"}}))
        entries (rig/ref-entries (rig/rig-inputs state))]
    (is (= [(w 1) (w 2)] (:all entries)) "All: the lasers that are on, whole")
    (is (= [(w 1)] (:graphics entries)) "a group: its members that are on, whole, in rig order")
    (is (= [] (:crowd entries)) "a group nobody is in")
    (is (= [(w 1)] (:auto/left entries)))))

(deftest effective-order-test
  (let [projectors {:a {:host "10.0.0.10"} :b {:host "10.0.0.9" :name "Beta"} :c {:host "10.0.0.9" :name "alpha"}
                    :d {:host "laser-b.local"} :e {:host "laser-a.local"} :f {:host "10.0.0.2"}}]
    (is (= [:f :c :b :a :e :d] (rig/effective-order [] projectors))
        "by IP as numbers (.9 before .10), then name; host names after the IPs")
    (is (= [:a :d :f :c :b :e] (rig/effective-order [:a :gone :d :a] projectors))
        "the stored order first, without ids that are gone, each once; then the others as above")
    (is (= [] (rig/effective-order [:a] {})))
    (testing "the same IP and name: by output, then id"
      (is (= [:x2 :x1 :x3] (rig/effective-order nil {:x1 {:host "10.0.0.5" :service-id 2}
                                                      :x2 {:host "10.0.0.5" :service-id 1}
                                                      :x3 {:host "10.0.0.5" :service-id 2}}))))))

(deftest enabled-order-test
  (let [projectors {:a {:host "10.0.0.3"} :b {:host "10.0.0.2" :enabled? false} :c {:host "10.0.0.1" :enabled? true}}]
    (is (= [:c :a] (rig/enabled-order projectors [])) "the ones that are on (a missing :enabled? is on), in effective-order")
    (is (= [:a :c] (rig/enabled-order projectors [:b :a])) "the stored order first, without the ones that are off")
    (is (= [] (rig/enabled-order {} [:a])))))

(def ^:private old-show
  {:projectors {:projector-10-0-0-5-1 {:name "Laser L" :host "10.0.0.5" :service-id 1 :enabled? true
                                       :zone-groups [:graphics] :exclude-from-all? false}
                :projector-10-0-0-12-1 {:name "Aud" :host "10.0.0.12" :service-id 1 :enabled? true
                                        :zone-groups [:crowd] :tags #{:crowd-scanning} :exclude-from-all? true}
                :projector-10-0-0-7-1 {:name "Laser R" :host "10.0.0.7" :service-id 1 :enabled? true
                                       :zone-groups [:right] :exclude-from-all? false}}
   :rig {:order [] :middle :split :split-width 0.75}})

(deftest refs-for-order-test
  (is (= [:projector-10-0-0-5-1 :projector-10-0-0-7-1 :projector-10-0-0-12-1]
         (:order (rig/rig-inputs old-show)))
      "10.0.0.12 last: as text it would come first")
  (is (= [:all :right :auto/right :auto/center :auto/even :auto.laser/projector-10-0-0-7-1]
         (rig/refs-for old-show :projector-10-0-0-7-1))
      "All, its groups in their order, then the automatic ones it is in, then its own")
  (is (= [:all :graphics :auto/left :auto/center :auto/odd :auto.laser/projector-10-0-0-5-1]
         (rig/refs-for old-show :projector-10-0-0-5-1)))
  (is (= [:crowd :auto.laser/projector-10-0-0-12-1] (rig/refs-for old-show :projector-10-0-0-12-1))
      "excluded: no All, no folded groups")
  (testing "All and the automatic groups are never taken from the stored list, and nothing twice"
    (is (= [:all :graphics :auto/left :auto/center :auto/odd :auto.laser/projector-10-0-0-5-1]
           (rig/refs-for (assoc-in old-show [:projectors :projector-10-0-0-5-1 :zone-groups]
                                   [:all :graphics :auto/right :graphics :auto.laser/x])
                         :projector-10-0-0-5-1)))))

(deftest refs-for-is-cached-by-identity-test
  (let [state (rig-state 3)
        refs (rig/refs-for state :p1)]
    (is (identical? refs (rig/refs-for state :p1)))
    (is (identical? refs (rig/refs-for (assoc state :chains {:cue-chains {}} :zone-groups {}) :p1))
        "nothing but the projectors and [:rig] counts")
    (testing "a reorder gives the new refs"
      (let [moved (assoc-in state [:rig :order] [:p2 :p1 :p3])]
        (is (= [:all :auto/left :auto/right :auto/center :auto/even :auto.laser/p1]
               (rig/refs-for moved :p1)))
        (is (identical? (rig/refs-for moved :p1) (rig/refs-for moved :p1)))))
    (testing "an equal state that isn't identical computes the same refs"
      (is (= refs (rig/refs-for (update state :projectors #(into {} %)) :p1))))))

(deftest refs-for-disabled-is-nil-test
  (let [state (rig-state 2 :disabled #{2})]
    (is (nil? (rig/refs-for state :p2)) "a laser that is off draws nothing")
    (is (nil? (rig/refs-for state :nope)) "nor does one that doesn't exist")
    (is (nil? (rig/refs-for {} :p1)))))

(deftest refs-reaching-test
  (let [state (-> (rig-state 3)
                  (assoc-in [:projectors :p3 :tags] #{:crowd-scanning})
                  (assoc-in [:projectors :p2 :enabled?] false)
                  (assoc-in [:projectors :p2 :tags] #{:crowd-scanning})
                  (assoc-in [:projectors :p2 :zone-groups] [:balcony]))
        crowd? #(contains? (set (:tags %)) :crowd-scanning)]
    (is (= (into #{:all :balcony :auto.laser/p2} (rig/refs-for state :p3))
           (rig/refs-reaching state crowd?))
        "an enabled one: its refs; one that is off: All, its groups and its own, as today's rule counts it")
    (is (= #{} (rig/refs-reaching state (constantly false))))))

(deftest stable-id-test
  (is (= [:unit "0A 1B 2C 3D" 1] (rig/stable-id {:unit-id " 0a 1b  2c 3D " :service-id 1 :host "10.0.0.5"}))
      "the unit id, upper case, single spaces, and the output")
  (doseq [unusable ["00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00" "FF FF FF FF" "ff ff" "" "   " nil]]
    (is (= [:host "10.0.0.5" 1] (rig/stable-id {:unit-id unusable :service-id 1 :host "10.0.0.5"}))
        (pr-str unusable)))
  (is (= [:host "10.0.0.5" 0] (rig/stable-id {:host "10.0.0.5"})) "a projector added by hand")
  (testing "the label says which"
    (is (= "Unit 0A 1B 2C 3D … · output 1"
           (rig/identity-label {:stable-id [:unit "0A 1B 2C 3D 4E 5F 60 71" 1]})))
    (is (= "Unit 0A 1B · output 2" (rig/identity-label {:unit-id "0a 1b" :service-id 2 :host "10.0.0.5"})))
    (is (= "IP 10.0.0.5 · output 1 (the device sends no unit id)"
           (rig/identity-label {:stable-id [:host "10.0.0.5" 1]})))))

(deftest refs-and-names-test
  (is (= :auto.laser/projector-10-0-0-5-1 (rig/laser-ref :projector-10-0-0-5-1)))
  (is (= :projector-10-0-0-5-1 (rig/laser-of :auto.laser/projector-10-0-0-5-1)))
  (is (nil? (rig/laser-of :auto/left)))
  (is (every? rig/derived-ref? [:all :auto/left :auto/even :auto.laser/p1]))
  (is (not-any? rig/derived-ref? [:left :graphics :group-balcony nil "all"]))
  (is (= [:left :graphics] (rig/custom-refs {:zone-groups [:all :left :auto/left :auto.laser/p1 "x" :graphics :left]}))
      "an output lists only its custom groups, each once: All and the automatic groups aren't stored")
  (let [state (assoc old-show :zone-groups {:right {:name "Right (manual)"} :crowd {:name "Crowd Scanning"}})]
    (is (= ["All" "Left" "Even" "Laser R" "Right (manual)" "Crowd Scanning" "balcony"]
           (mapv #(rig/ref-name state %) [:all :auto/left :auto/even :auto.laser/projector-10-0-0-7-1
                                          :right :crowd :balcony])))
    (is (= "#4A90D9" (get-in rig/group-defs [:auto/left :color])))))

(def ^:private unit-l "0A 1B 2C 3D 4E 5F 60 71 82 93 A4 B5 C6 D7 E8 F9")
(def ^:private unit-r "1F 2E 3D 4C 5B 6A 79 88 97 A6 B5 C4 D3 E2 F1 00")

(defn- device [address unit-id & service-ids]
  {:address address :port 7255 :unit-id unit-id :host-name "DAC"
   :services (mapv (fn [s] {:service-id s :name (str "Out " s)}) service-ids)})

(deftest unique-projector-id-test
  (is (= :projector-10-0-0-5-1 (rig/unique-projector-id {} "10.0.0.5" 1)))
  (is (= :projector-10-0-0-5-0 (rig/unique-projector-id {} "10.0.0.5" nil)))
  (is (= :projector-10-0-0-5-1-3 (rig/unique-projector-id {:projector-10-0-0-5-1 {} :projector-10-0-0-5-1-2 {}}
                                                          "10.0.0.5" 1))))

(defn- reads-back-from-edn?
  [id]
  (try (= id (edn/read-string (pr-str id)))
       (catch Exception _ false)))

(deftest projector-ids-read-back-for-any-host-test
  (testing "IPv4 hosts and names keep the ids they had"
    (is (= [:projector-10-0-0-5-1 :projector-192-168-1-100-0 :projector-a-1-2]
           [(rig/projector-id "10.0.0.5" 1) (rig/projector-id "192.168.1.100" nil) (rig/projector-id "a-1" 2)])))
  (testing "every other character of a host is made -"
    (is (= [:projector-fe80--1-0 :projector-2001-db8--5-2 :projector-fe80--1-en0-1 :projector-FE80-0-0-0-1-2-3-4-0]
           [(rig/projector-id "fe80::1" nil) (rig/projector-id "2001:db8::5" 2) (rig/projector-id "fe80::1%en0" 1)
            (rig/projector-id "FE80:0:0:0:1:2:3:4" 0)])))
  (testing "they read back from EDN, as a host itself wouldn't"
    (doseq [host ["fe80::1" "2001:db8::5" "fe80::1%en0" "10.0.0.5" "laser one"]]
      (is (reads-back-from-edn? (rig/projector-id host 0)) host))
    (is (not (reads-back-from-edn? (keyword "projector-fe80::1-0"))))
    (is (not (reads-back-from-edn? (keyword "projector-laser one-0"))) "it reads back as :projector-laser"))
  (testing "made unique as before"
    (is (= :projector-fe80--1-0-2 (rig/unique-projector-id #{:projector-fe80--1-0} "fe80::1" 0)))))

(deftest match-discovered-test
  (testing "a move: the same unit and output at a new address"
    (let [projectors {:projector-10-0-0-5-1 {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1
                                             :stable-id [:unit unit-l 1]}}]
      (is (= {:moves {:projector-10-0-0-5-1 {:host "10.0.0.57" :port 7255}} :upgrades {} :new []
              :notices ["Laser L moved to 10.0.0.57 (same unit)."]}
             (rig/match-discovered projectors [(device "10.0.0.57" unit-l 1)] (constantly false))))
      (is (= {:moves {} :upgrades {} :new [] :notices []}
             (rig/match-discovered projectors [(device "10.0.0.5" unit-l 1)] (constantly false)))
          "found where it was: nothing to do")))
  (testing "a laser that keeps its host is claimed, with no notice"
    (let [projectors {:l {:name "Laser L" :host "10.0.0.255" :service-id 1 :stable-id [:unit unit-l 1]}
                      :r {:name "Laser R" :host "10.0.0.7" :service-id 1 :stable-id [:unit unit-r 1]}}]
      (is (= {:moves {:l {:host "10.0.0.5" :port 7255} :r {:host "10.0.0.71" :port 7255}} :upgrades {} :new []
              :notices ["Laser R moved to 10.0.0.71 (same unit)."]}
             (rig/match-discovered projectors [(device "10.0.0.5" unit-l 1) (device "10.0.0.71" unit-r 1)]
                                   (fn [_ p] (= "10.0.0.255" (:host p))))))))
  (testing "two moves, one notice"
    (let [projectors {:l {:name "Laser L" :host "10.0.0.5" :service-id 1 :stable-id [:unit unit-l 1]}
                      :r {:name "Laser R" :host "10.0.0.7" :service-id 1 :stable-id [:unit unit-r 1]}}]
      (is (= ["2 lasers have new addresses: Laser L, Laser R."]
             (:notices (rig/match-discovered projectors [(device "10.0.0.51" unit-l 1) (device "10.0.0.71" unit-r 1)] (constantly false)))))))
  (testing "an upgrade: a laser added by hand, then found by a scan"
    (let [projectors {:projector-1700000000000 {:name "Stage" :host "10.0.0.5" :port 7255 :enabled? true}}]
      (is (= {:moves {} :upgrades {:projector-1700000000000 [:unit unit-l 1]} :new [] :notices []}
             (rig/match-discovered projectors [(device "10.0.0.5" unit-l 1)] (constantly false))))
      (is (= {:projector-1700000000000 [:unit unit-l 0]}
             (:upgrades (rig/match-discovered projectors [(device "10.0.0.5" unit-l)] (constantly false))))
          "a device with no outputs")
      (let [{:keys [upgrades new]} (rig/match-discovered projectors [(device "10.0.0.5" unit-l 1 2)] (constantly false))]
        (is (= {:projector-1700000000000 [:host "10.0.0.5" 0]} upgrades)
            "with two outputs it can't tell which one: only its own identity is written")
        (is (= [:projector-10-0-0-5-1 :projector-10-0-0-5-2] (mapv :id new))))))
  (testing "a new laser gets a free id, its stable id, and never a moved laser's id"
    (let [projectors {:projector-10-0-0-5-1 {:name "Laser L" :host "10.0.0.57" :service-id 1 :stable-id [:unit unit-l 1]}}
          {:keys [moves upgrades new]} (rig/match-discovered projectors [(device "10.0.0.5" unit-r 1)] (constantly false))]
      (is (= [{:id :projector-10-0-0-5-1-2 :stable-id [:unit unit-r 1]}] (mapv #(select-keys % [:id :stable-id]) new)))
      (is (= ["10.0.0.5" {:service-id 1 :name "Out 1"}] ((juxt (comp :address :device) :service) (first new))))
      (is (= {} moves))
      (is (= {} upgrades)))
    (testing "ids are free of each other in one scan too"
      (is (= [:projector-a-1-2 :projector-a-1-2-2]
             (mapv :id (:new (rig/match-discovered {:projector-a-1 {:host "zzz" :stable-id [:unit "ZZ" 1]}}
                                                   [(device "a" "AA" 1) (device "a-1" "BB" 2)] (constantly false))))))))
  (testing "two devices in one scan with one unit id are matched by IP"
    (let [projectors {:a {:name "A" :host "10.0.0.5" :service-id 1 :stable-id [:host "10.0.0.5" 1]}}
          {:keys [moves upgrades new notices]} (rig/match-discovered projectors [(device "10.0.0.6" unit-l 1)
                                                                                 (device "10.0.0.5" unit-l 1)] (constantly false))]
      (is (= ["Two devices report the same unit id (10.0.0.5, 10.0.0.6): matched by IP."] notices))
      (is (= {} moves))
      (is (= {} upgrades) ":a is found by its address")
      (is (= [[:host "10.0.0.6" 1]] (mapv :stable-id new)))))
  (testing "two saved projectors with one unit id (two lasers added by hand at one address)"
    (let [projectors {:projector-10-0-0-5-1 {:name "Old" :host "10.0.0.5" :service-id 1 :unit-id unit-l :enabled? false}
                      :projector-10-0-0-6-1 {:name "New" :host "10.0.0.6" :service-id 1 :unit-id unit-l :enabled? true}}]
      (is (= {:projector-10-0-0-6-1 [:unit unit-l 1] :projector-10-0-0-5-1 [:host "10.0.0.5" 1]}
             (rig/settled-ids projectors))
          "the enabled one keeps it, the other falls back to its address")
      (is (= {:moves {} :new [] :notices []
              :upgrades {:projector-10-0-0-6-1 [:unit unit-l 1] :projector-10-0-0-5-1 [:host "10.0.0.5" 1]}}
             (rig/match-discovered projectors [(device "10.0.0.6" unit-l 1)] (constantly false)))
          "both get their identity written; the other stays where it is")
      (is (= {:projector-10-0-0-5-1 [:unit unit-l 1] :projector-10-0-0-6-1 [:host "10.0.0.6" 1]}
             (rig/settled-ids (assoc-in projectors [:projector-10-0-0-6-1 :enabled?] false)))
          "neither on: the smaller id keeps it")))
  (testing "two of another driver, added by hand, that share one (a copied file): each its own"
    (is (= {:a [:manual :lsps :a] :b [:manual :lsps :b]}
           (rig/settled-ids {:a {:driver :lsps :stable-id [:manual :lsps :b]} :b {:driver :lsps :stable-id [:manual :lsps :b]}})))))

(deftest match-discovered-ipv6-test
  (testing "a new laser at an IPv6 address gets an id that reads back"
    (let [{:keys [new]} (rig/match-discovered {} [(device "fe80::1" unit-l 1) (device "2001:db8::5" nil 0)] (constantly false))]
      (is (= [:projector-fe80--1-1 :projector-2001-db8--5-0] (mapv :id new)))
      (is (every? reads-back-from-edn? (map :id new)))))
  (testing "a known unit that moves to another IPv6 address keeps its projector"
    (let [projectors {:projector-fe80--1-1 {:name "Laser L" :host "fe80::1" :service-id 1 :stable-id [:unit unit-l 1]}}]
      (is (= {:moves {:projector-fe80--1-1 {:host "fe80::2" :port 7255}} :upgrades {} :new []
              :notices ["Laser L moved to fe80::2 (same unit)."]}
             (rig/match-discovered projectors [(device "fe80::2" unit-l 1)] (constantly false)))))))

(defn- driver-device [driver key & outputs]
  {:driver driver :device-key key :name (str "Nova " key)
   :outputs (mapv (fn [[o cfg]] {:output-id o :name (str "Output " o) :driver-config cfg}) (partition 2 outputs))})

(deftest driver-projector-id-test
  (testing "the driver, the device key and the output index, joined into one id"
    (is (= :projector-acme-nova-NV-00123-0 (rig/driver-projector-id :acme/nova "NV-00123" 0)))
    (is (= :projector-zeta-beam-0x1A2B-0 (rig/driver-projector-id :zeta/beam "0x1A2B" 0)))
    (is (= :projector-acme-nova-10-0-0-9-2 (rig/driver-projector-id :acme/nova "10.0.0.9" 2))))
  (testing "an unqualified driver, a number for a key, odd characters"
    (is (= :projector-lsps-7-a (rig/driver-projector-id :lsps 7 "a")))
    (is (= :projector-acme-nova-bus-1-port--3-0 (rig/driver-projector-id :acme/nova "bus 1/port #3" 0))))
  (testing "made unique as unique-projector-id does"
    (is (= :projector-acme-nova-NV-1-0-3
           (rig/unique-projector-id #{:projector-acme-nova-NV-1-0 :projector-acme-nova-NV-1-0-2}
                                    (rig/driver-projector-id :acme/nova "NV-1" 0))))))

(deftest match-discovered-driver-devices-test
  (let [known {:stage {:name "Stage" :driver :acme/nova :driver-config {:serial "NV-1" :host "10.0.0.9"}
                       :stable-id [:device :acme/nova "NV-1" 0]}
               :hand {:name "Hand" :driver :acme/nova :driver-config {:serial "NV-1"}
                      :stable-id [:manual :acme/nova :hand]}}]
    (testing "new: each output its stable id and a free id"
      (let [{:keys [moves upgrades new notices]} (rig/match-discovered {} [(driver-device :acme/nova "NV-1" 0 {:serial "NV-1"} 1 {:serial "NV-1" :o 1})] (constantly false))]
        (is (= [{:id :projector-acme-nova-NV-1-0 :stable-id [:device :acme/nova "NV-1" 0]}
                {:id :projector-acme-nova-NV-1-1 :stable-id [:device :acme/nova "NV-1" 1]}]
               (mapv #(select-keys % [:id :stable-id]) new)))
        (is (= [{:output-id 1 :name "Output 1" :driver-config {:serial "NV-1" :o 1}} "NV-1"]
               ((juxt :output (comp :device-key :device)) (second new))))
        (is (= [{} {} []] [moves upgrades notices]))))
    (testing "known, with the same settings: nothing to do; one added by hand is never matched"
      (is (= {:moves {} :upgrades {} :new [] :notices []}
             (rig/match-discovered known [(driver-device :acme/nova "NV-1" 0 {:serial "NV-1" :host "10.0.0.9"})] (constantly false)))))
    (testing "moved: the complete new config from the output, including a key's removal"
      (is (= {:moves {:stage {:driver-config {:host "10.0.0.20"}}} :upgrades {} :new []
              :notices ["Stage moved (same device)."]}
             (rig/match-discovered known [(driver-device :acme/nova "NV-1" 0 {:host "10.0.0.20"})] (constantly false))))
      (is (= ["2 lasers moved (same devices): Stage, Two."]
             (:notices (rig/match-discovered (assoc known :two {:name "Two" :driver :acme/nova :driver-config {:host "a"}
                                                                :stable-id [:device :acme/nova "NV-2" 0]})
                                             [(driver-device :acme/nova "NV-1" 0 {:host "b"})
                                              (driver-device :acme/nova "NV-2" 0 {:host "b"})] (constantly false))))))
    (testing "an id that is taken, and another driver's device with the same key"
      (let [{:keys [new]} (rig/match-discovered {:projector-acme-nova-NV-1-0 {:name "Old" :driver :acme/nova
                                                                              :stable-id [:manual :acme/nova :projector-acme-nova-NV-1-0]}}
                                                [(driver-device :acme/nova "NV-1" 0 {})
                                                 (driver-device :acme/nova "NV.1" 0 {})
                                                 (driver-device :zeta/beam "NV-1" 0 {})] (constantly false))]
        (is (= [:projector-acme-nova-NV-1-0-2 :projector-acme-nova-NV-1-0-3 :projector-zeta-beam-NV-1-0]
               (mapv :id new)))))
    (testing "IDN devices and driver devices in one scan"
      (let [{:keys [new]} (rig/match-discovered {} [(device "10.0.0.5" unit-l 1) (driver-device :acme/nova "NV-1" 0 {})] (constantly false))]
        (is (= [:projector-10-0-0-5-1 :projector-acme-nova-NV-1-0] (mapv :id new)))
        (is (= [[:unit unit-l 1] [:device :acme/nova "NV-1" 0]] (mapv :stable-id new)))))))

(defn- ids-of [entries] (mapv first entries))

(defn- in-order?
  [v xs]
  (let [index (zipmap v (range))]
    (and (every? index xs) (apply < -1 (map index xs)))))

(defn- seeded-shuffle [^java.util.Random rng coll]
  (let [al (java.util.ArrayList. ^java.util.Collection (vec coll))]
    (java.util.Collections/shuffle al rng)
    (vec al)))

(deftest fold-properties-test
  (let [rng (java.util.Random. 20261119)]
    (doseq [n (range 0 13)
            middle [:split :both :left :right :none]
            _ (range 4)]
      (let [extra (.nextInt rng 3)
            total (+ n extra)
            out (take extra (seeded-shuffle rng (range 1 (inc total))))
            state (-> (rig-state total :middle middle)
                      (update :projectors (fn [ps] (reduce #(assoc-in %1 [(pid %2) (if (even? %2) :enabled? :exclude-from-all?)]
                                                                      (odd? %2))
                                                           ps out)))
                      (assoc-in [:rig :order] (mapv pid (seeded-shuffle rng (range 1 (inc total))))))
            inputs (rig/rig-inputs state)
            e (filterv #(and ((:enabled inputs) %) (not ((:excluded inputs) %))) (:order inputs))
            m (count e)
            {:auto/keys [left right center odd even]} (rig/auto-groups inputs)
            regions (fn [entries] (set (keep second entries)))]
        (testing (str "n = " m ", " middle)
          (is (= n m))
          (is (= (set e) (into (set (ids-of odd)) (ids-of even))) "Odd and Even cover E")
          (when (not= 1 m)
            (is (empty? (set/intersection (set (ids-of odd)) (set (ids-of even)))) "and share no laser"))
          (is (= (take-nth 2 e) (ids-of odd)) "by position")
          (is (<= (count (set/intersection (set (ids-of left)) (set (ids-of right)))) 1)
              "Left and Right share at most one laser")
          (when (= 1 m)
            (is (= #{:L} (regions left) (regions odd)))
            (is (= #{:R} (regions right) (regions even))))
          (when (and (odd? m) (> m 1))
            (is (= (if (= :split middle) #{:L} #{}) (regions left)))
            (is (= (if (= :split middle) #{:R} #{}) (regions right))))
          (when (even? m)
            (is (every? empty? (map regions [left right center odd even])) "halves only for n = 1 and a split middle"))
          (is (every? #(in-order? e (ids-of %)) [left right center odd even]) "each in rig order")
          (is (= (pos? m) (boolean (seq center))) "Center is never empty when n ≥ 1"))))))

(defn- close-fits?
  [a b]
  (and (= (set (keys a)) (set (keys b)))
       (every? (fn [k] (every? true? (map #(< (Math/abs (- (double %1) (double %2))) 1e-9) (get a k) (get b k))))
               (keys a))))

(defn- routing-of [state] (rig/routing (rig/routing-inputs state)))

(deftest key-refs-test
  (is (= [:all] (rig/key-refs :all)))
  (is (= [:all :graphics] (rig/key-refs [:all :graphics]))))

(deftest routing-has-every-ref-the-rig-knows-test
  (testing "one laser: Left and Right, Odd and Even, are its halves"
    (let [r (routing-of (rig-state 1))]
      (is (= {:all [(w 1)] :auto/left [[:p1 :L nil]] :auto/right [[:p1 :R nil]] :auto/center [(w 1)]
              :auto/odd [[:p1 :L nil]] :auto/even [[:p1 :R nil]] :auto.laser/p1 [(w 1)]}
             (:refs r)))
      (is (= #{:refs :by-laser :groups-of :outputs} (set (keys r))) "no map, lanes, overrides or past-lanes")))
  (testing "three, the middle split"
    (is (= {:auto/left [(w 1) [:p2 :L nil]] :auto/right [[:p2 :R nil] (w 3)] :auto/center [(w 2)]}
           (select-keys (:refs (routing-of (rig-state 3))) [:auto/left :auto/right :auto/center]))))
  (testing "three, the middle in both: whole, with its side"
    (is (= {:auto/left [(w 1) [:p2 nil :left]] :auto/right [[:p2 nil :right] (w 3)]}
           (select-keys (:refs (routing-of (rig-state 3 :middle :both))) [:auto/left :auto/right]))))
  (testing "All leaves out a laser that is excluded or off; its own group is there while it is on"
    (let [refs (:refs (routing-of (rig-state 4 :excluded #{2} :disabled #{4})))]
      (is (= [(w 1) (w 3)] (:all refs)))
      (is (= [(w 2)] (:auto.laser/p2 refs)))
      (is (not (contains? refs :auto.laser/p4)))))
  (testing "your groups: their members that are on, whole, in rig order; an empty one reaches nothing"
    (let [refs (:refs (routing-of (-> (rig-state 3 :disabled #{3})
                                      (assoc-in [:projectors :p3 :zone-groups] [:graphics])
                                      (assoc-in [:projectors :p1 :zone-groups] [:graphics])
                                      (assoc :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd"}}))))]
      (is (= [(w 1)] (:graphics refs)))
      (is (= [] (:crowd refs)))
      (is (= [] (rig/resolve-ref {:refs refs} :nobody)) "a ref the rig doesn't know: nothing")
      (is (= [(w 1)] (rig/resolve-ref {:refs refs} :graphics)))))
  (testing "a stray :all in a laser's list never overrides All"
    (let [refs (:refs (routing-of (-> (rig-state 2 :excluded #{2})
                                      (assoc-in [:projectors :p1 :zone-groups] [:all :all])
                                      (assoc-in [:projectors :p2 :zone-groups] [:all]))))]
      (is (= [(w 1)] (:all refs)) "once, and never the excluded laser"))))

(deftest outputs-carry-scan-rate-fit-and-region-fits-test
  (let [state (-> (rig-state 4 :excluded #{3} :disabled #{4})
                  (assoc-in [:projectors :p1 :scan-rate] 40000)
                  (assoc-in [:projectors :p2 :scan-rate] 10)
                  (assoc-in [:projectors :p2 :fit] {:min-fps 30 :dim? true})
                  (assoc-in [:projectors :p1 :safety] {:limit [-0.8 -0.5 0.8 0.5] :blocked []}))
        {:keys [outputs]} (routing-of state)]
    (is (= #{:p1 :p2 :p3} (set (keys outputs))) "every laser that is on, an excluded one too, and none that is off")
    (is (= [0 1 nil] (mapv #(get-in outputs [% :index]) [:p1 :p2 :p3])) "its place in E; an excluded laser has none")
    (is (= [40000 1000 25000] (mapv #(get-in outputs [% :scan-rate]) [:p1 :p2 :p3]))
        "clamped as the engine clamps it, 25,000 without one")
    (is (= fit-guard/defaults (get-in outputs [:p1 :fit])))
    (is (= (assoc fit-guard/defaults :min-fps 30 :dim? true) (get-in outputs [:p2 :fit])) "its own over the defaults")
    (is (close-fits? {:L [-0.2 0.0 0.5] :R [0.2 0.0 0.5]} (get-in outputs [:p1 :regions])) "from its safety limit")
    (is (close-fits? {:L [-0.25 0.0 0.75] :R [0.25 0.0 0.75]} (get-in outputs [:p3 :regions])) "the whole range without one")))

(deftest routing-scan-rate-keeps-to-the-drivers-range-test
  (testing "each laser's scan rate lowered to its driver's maximum ([:backend :output :drivers]), as its engine's is; one under its minimum stays"
    (let [drivers {:idn {:capabilities {:scan-rate {:min 1000 :max 100000 :default 25000}}}
                   :test/slow {:capabilities {:scan-rate {:min 1000 :max 30000 :default 30000}}}
                   :test/fast {:capabilities {:scan-rate {:min 30000 :max 40000 :default 35000}}}}
          state (-> (rig-state 5)
                    (update-in [:projectors :p1] assoc :driver :test/slow :scan-rate 60000)
                    (update-in [:projectors :p2] assoc :driver :test/slow :scan-rate 10)
                    (update-in [:projectors :p3] assoc :driver :test/fast)
                    (assoc-in [:projectors :p4 :scan-rate] 60000)
                    (update-in [:projectors :p5] assoc :driver :acme/nova :scan-rate 200000)
                    (assoc-in [:backend :output :drivers] drivers))
          rates #(mapv (fn [id] (get-in (routing-of %) [:outputs id :scan-rate])) [:p1 :p2 :p3 :p4 :p5])]
      (is (= [30000 1000 25000 60000 100000] (rates state))
          "P4's 60,000 at its driver's 30,000; 10 at the core's 1,000; none at 25,000, which stays under the fast driver's minimum of 30,000; IDN's 60,000 as it is; a driver that isn't installed, the core's 1,000-100,000")
      (is (= 20000 (nth (rates (assoc-in state [:projectors :p3 :scan-rate] 20000)) 2))
          "a rate stored under the driver's minimum runs as it is")
      (is (= [60000 1000 25000 60000 100000] (rates (update state :backend dissoc :output)))
          "with no descriptors in state, the core's range only")
      (testing "cached-routing follows the descriptors"
        (let [[cache r] (rig/cached-routing nil (rig/routing-inputs state))
              raised (assoc-in state [:backend :output :drivers :test/slow :capabilities :scan-rate :max] 50000)
              [_ r'] (rig/cached-routing cache (rig/routing-inputs raised))]
          (is (identical? r (second (rig/cached-routing cache (rig/routing-inputs state)))) "the same ones: the same routing")
          (is (= 50000 (get-in r' [:outputs :p1 :scan-rate])) "new ones: worked out again")))
      (testing "a maximum outside the core's stays inside 1,000-100,000, as the engine does; a bound that isn't finite counts for nothing, and never stops the routing"
        (let [odd {:test/high {:capabilities {:scan-rate {:min 120000 :max 200000}}}
                   :test/low {:capabilities {:scan-rate {:min 100 :max 500}}}
                   :test/inf {:capabilities {:scan-rate {:min ##Inf :max 1e30}}}
                   :test/nan {:capabilities {:scan-rate {:min ##NaN :max ##NaN}}}
                   :test/list {:capabilities {:scan-rate '(1000 30000 5)}}}
              state (-> (rig-state 5)
                        (update-in [:projectors :p1] assoc :driver :test/high :scan-rate 60000)
                        (update-in [:projectors :p2] assoc :driver :test/low :scan-rate 60000)
                        (update-in [:projectors :p3] assoc :driver :test/inf :scan-rate 60000)
                        (update-in [:projectors :p4] assoc :driver :test/nan :scan-rate 60000)
                        (update-in [:projectors :p5] assoc :driver :test/list :scan-rate 60000)
                        (assoc-in [:backend :output :drivers] odd))]
          (is (= [60000 1000 60000 60000 60000] (mapv #(get-in (routing-of state) [:outputs % :scan-rate]) [:p1 :p2 :p3 :p4 :p5]))
              "120,000-200,000: 60,000 as it is, its minimum counting for nothing; 100-500 at the core's 1,000; an infinite minimum and a NaN range left out, and a maximum of 1e30 lowers nothing; a range that isn't a map (a list of odd length) counts for nothing"))))))

(defn- decimate [fps] {:id (random-uuid) :effect-id :decimate :enabled? true :params {:kpps 25 :fps fps}})

(deftest outputs-carry-each-lasers-decimate-budget-test
  (testing "the budget of the Decimate in a laser's calibration chain, the smallest of several, read from its params"
    (let [state (-> (rig-state 5)
                    (assoc-in [:chains :projector-effects :p1 :items] [(decimate 30)])
                    (assoc-in [:chains :projector-effects :p2 :items] [(decimate 30) (decimate 60)])
                    (assoc-in [:chains :projector-effects :p3 :items] [(assoc (decimate 30) :enabled? false)])
                    (assoc-in [:chains :projector-effects :p4 :items] 5))
          {:keys [outputs]} (routing-of state)]
      (is (= [833 416] (mapv #(get-in outputs [% :decimate-budget]) [:p1 :p2])))
      (is (= [[25.0 30.0] [25.0 60.0]] (mapv #((juxt :decimate-kpps :decimate-fps) (get outputs %)) [:p1 :p2]))
          "and that Decimate's scan rate and target, for the cue warnings' advice")
      (is (not-any? #(some (partial contains? (get outputs %)) [:decimate-budget :decimate-kpps :decimate-fps]) [:p3 :p4 :p5])
          "none for a disabled one, for a chain that can't be read (the routing is worked out all the same), or without one")
      (is (= (dissoc (:outputs (routing-of (rig-state 5))) :p1 :p2) (dissoc outputs :p1 :p2)) "and nothing else changes"))))

(deftest region-fits-follow-the-safety-limit-test
  (is (close-fits? {:L [-0.25 0.0 0.75] :R [0.25 0.0 0.75]} (rig/region-fits [-1.0 -1.0 1.0 1.0] 0.75))
      "L is -1…0.5 and R -0.5…1, each scaled by min(1.5, 2)/2")
  (is (close-fits? {:L [-0.2 0.0 0.5] :R [0.2 0.0 0.5]} (rig/region-fits [-0.8 -0.5 0.8 0.5] 0.75))
      "min(1.2, 1.0)/2: the height limits it")
  (is (close-fits? {:L [0.0 0.0 1.0] :R [0.0 0.0 1.0]} (rig/region-fits [-1.0 -1.0 1.0 1.0] 1.0))
      "a split width of 1: each half is the whole width")
  (is (nil? (rig/region-fits [0.0 -1.0 0.04 1.0] 0.75)) "under 0.05 wide: no halves")
  (is (nil? (rig/region-fits [-1.0 0.0 1.0 0.04] 0.75)) "or under 0.05 high")
  (testing "a limit with its corners swapped: the box safety/normalize makes of it"
    (let [regions #(get-in (routing-of (assoc-in (rig-state 1) [:projectors :p1 :safety] {:limit %})) [:outputs :p1 :regions])]
      (is (some? (regions [0.8 0.5 -0.8 -0.5])))
      (is (= (regions [-0.8 -0.5 0.8 0.5]) (regions [0.8 0.5 -0.8 -0.5]))))))

(deftest unreadable-safety-zone-draws-no-halves-test
  (let [state (rig-state 3)
        unreadable {:limit [0.0 0.0]}
        good (routing-of state)
        r (routing-of (assoc-in state [:projectors :p2 :safety] unreadable))]
    (is (thrown? clojure.lang.ExceptionInfo (safety/normalize unreadable)) "a zone safety/normalize can't read")
    (is (contains? (:outputs r) :p2))
    (is (nil? (get-in r [:outputs :p2 :regions])) "takes that laser's halves away")
    (is (= (dissoc (get-in good [:outputs :p2]) :regions) (dissoc (get-in r [:outputs :p2]) :regions))
        "and nothing else of it")
    (is (= (:refs good) (:refs r)) "every group is as it was")
    (is (= (dissoc (:outputs good) :p2) (dissoc (:outputs r) :p2)) "and so is every other laser")
    (testing "so is a zone that isn't a map at all"
      (is (nil? (get-in (routing-of (assoc-in state [:projectors :p2 :safety] "wide")) [:outputs :p2 :regions]))))))

(deftest cached-routing-is-reused-while-inputs-are-identical-test
  (let [state (rig-state 3)
        [cache r] (rig/cached-routing nil (rig/routing-inputs state))
        [cache' r'] (rig/cached-routing cache (rig/routing-inputs state))]
    (is (= (routing-of state) r))
    (is (identical? r r') "the same routing, not an equal one")
    (is (identical? cache cache'))
    (testing "nothing but the rig, the projectors, the groups and the lasers' calibration chains counts"
      (is (identical? r (second (rig/cached-routing cache (rig/routing-inputs (assoc state :chains {:cue-chains {}}
                                                                                     :playback {:playing? true}))))))
      (let [state (assoc-in state [:chains :projector-effects :p1 :items] [(decimate 30)])
            [cache r] (rig/cached-routing nil (rig/routing-inputs state))]
        (is (identical? r (second (rig/cached-routing cache (rig/routing-inputs (tg/with-cue state [0 0] {:items []})))))
            "a cue's chain isn't one")))))

(deftest cached-routing-follows-an-edit-test
  (let [state (rig-state 3)
        [cache r] (rig/cached-routing nil (rig/routing-inputs state))]
    (doseq [[what edited] [["a reorder" (assoc-in state [:rig :order] [:p3 :p2 :p1])]
                           ["the middle laser" (assoc-in state [:rig :middle] :both)]
                           ["the split width" (assoc-in state [:rig :split-width] 0.6)]
                           ["a laser turned off" (assoc-in state [:projectors :p2 :enabled?] false)]
                           ["a laser put in a group" (assoc-in state [:projectors :p1 :zone-groups] [:graphics])]
                           ["a group defined" (assoc state :zone-groups {:graphics {:name "Graphics"}})]
                           ["a fit setting" (assoc-in state [:projectors :p1 :fit :min-fps] 30)]
                           ["a safety limit" (assoc-in state [:projectors :p1 :safety :limit] [-0.5 -0.5 0.5 0.5])]
                           ["a laser's calibration chain" (assoc-in state [:chains :projector-effects :p1 :items] [(decimate 30)])]]]
      (testing what
        (let [inputs (rig/routing-inputs edited)
              [cache' r'] (rig/cached-routing cache inputs)]
          (is (not (identical? r r')))
          (is (= (rig/routing inputs) r'))
          (is (identical? r' (second (rig/cached-routing cache' inputs))) "and kept from then on"))))
    (testing "Decimate put in a laser's calibration chain, then its target fps changed: that laser's outputs follow"
      (let [with (assoc-in state [:chains :projector-effects :p1 :items] [(decimate 30)])
            [cache' r'] (rig/cached-routing cache (rig/routing-inputs with))
            [_ r''] (rig/cached-routing cache' (rig/routing-inputs (assoc-in with [:chains :projector-effects :p1 :items 0 :params :fps] 60)))]
        (is (= [nil 833 416] (mapv #(get-in % [:outputs :p1 :decimate-budget]) [r r' r''])))))
    (testing "an equal state that isn't identical is worked out again, to the same routing"
      (let [[_ r'] (rig/cached-routing cache (rig/routing-inputs (update state :projectors #(into {} %))))]
        (is (not (identical? r r')))
        (is (= r r'))))))

(deftest routing-of-an-invented-rig-test
  (testing "the resolver is pure: data no app holds gives the same routing every time"
    (let [inputs {:rig {:order [:x :y] :middle :both :split-width 0.6}
                  :projectors {:x {:name "X" :host "a" :zone-groups [:wall]}
                               :y {:name "Y" :host "b" :scan-rate 30000 :safety {:limit [-0.5 -0.5 0.5 0.5]}}}
                  :zone-groups {:wall {:name "Wall"}}}
          r (rig/routing inputs)]
      (is (= r (rig/routing inputs) (rig/routing (into {} inputs))))
      (is (= {:all [[:x nil nil] [:y nil nil]] :auto/left [[:x nil nil]] :auto/right [[:y nil nil]]
              :auto/center [[:x nil nil] [:y nil nil]] :auto/odd [[:x nil nil]] :auto/even [[:y nil nil]]
              :auto.laser/x [[:x nil nil]] :auto.laser/y [[:y nil nil]] :wall [[:x nil nil]]}
             (:refs r)))
      (is (= {:index 0 :scan-rate 25000 :fit fit-guard/defaults} (dissoc (get-in r [:outputs :x]) :regions)))
      (is (close-fits? {:L [-0.4 0.0 0.6] :R [0.4 0.0 0.6]} (get-in r [:outputs :x :regions])))
      (is (= {:index 1 :scan-rate 30000 :fit fit-guard/defaults} (dissoc (get-in r [:outputs :y]) :regions)))
      (is (close-fits? {:L [-0.2 0.0 0.3] :R [0.2 0.0 0.3]} (get-in r [:outputs :y :regions]))))))

(defn- with-groups [state]
  (-> state
      (assoc-in [:projectors :p1 :zone-groups] [:graphics])
      (assoc-in [:projectors :p4 :zone-groups] [:graphics :crowd])
      (assoc :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd"}})))

(deftest resolve-ref-for-is-resolve-ref-for-one-laser-test
  (testing "every ref and laser of several rigs: :by-laser gives what filtering every entry gave"
    (doseq [[what state] [["three, the middle split" (rig-state 3)]
                          ["three, the middle in both" (rig-state 3 :middle :both)]
                          ["one laser, its halves" (rig-state 1)]
                          ["four, one excluded, one off" (rig-state 4 :excluded #{2} :disabled #{4})]
                          ["five, groups" (with-groups (rig-state 5))]]
            :let [r (rig/routing (rig/routing-inputs state))
                  refs (concat (keys (:refs r)) [:nobody])]]
      (testing what
        (is (contains? r :by-laser))
        (doseq [ref refs
                p (concat (keys (:outputs r)) [:p99])]
          (is (= (filterv #(= p (nth % 0)) (rig/resolve-ref r ref)) (rig/resolve-ref-for r ref p)) (pr-str ref p))))))
  (testing "resolve-ref is the plain lookup"
    (let [r (rig/routing (rig/routing-inputs (with-groups (rig-state 5))))]
      (doseq [ref (concat (keys (:refs r)) [:nobody])]
        (is (= (get (:refs r) ref []) (rig/resolve-ref r ref)) (pr-str ref)))))
  (testing "a routing made by hand, with no :by-laser: its entries filtered"
    (let [hand {:refs {:all [(w 1) (w 2)] :graphics [[:p2 :L nil] (w 3)]}}]
      (is (= [[:p2 :L nil]] (rig/resolve-ref-for hand :graphics :p2)))
      (is (= [] (rig/resolve-ref-for hand :nobody :p1))))))

(deftest output-key-covers-drivers-test
  (let [nova (fn [key output] {:driver :acme/nova :driver-config {} :stable-id [:device :acme/nova key output]})
        keys-of {:l {:name "Laser L" :host "10.0.0.5" :service-id 1}
                 :no-service {:host "10.0.0.6"}
                 :no-host {:service-id 1}
                 :n1a (nova "NV-1" 0)
                 :n1b (nova "NV-1" 1)
                 :n2 (nova "NV-2" 0)
                 :hand {:driver :acme/nova :driver-config {} :stable-id [:manual :acme/nova :hand]}
                 :b {:driver :lsps :driver-config {:host "127.0.0.1" :port 7266} :stable-id [:manual :lsps :b]}
                 :lost {:driver :lsps :driver-config {} :stable-id [:device :lsps "X" 0]}
                 :other-driver {:driver :lsps :driver-config {} :stable-id [:device :acme/nova "NV-1" 0]}}]
    (is (= {:l ["10.0.0.5" 1] :no-service ["10.0.0.6" 0] :no-host nil
            :n1a [:acme/nova "NV-1" 0] :n1b [:acme/nova "NV-1" 1] :n2 [:acme/nova "NV-2" 0]
            :hand nil :b nil :lost [:lsps "X" 0] :other-driver nil}
           (update-vals keys-of rig/output-key))
        "[host service] for IDN (service 0 without one, none without a host); [driver key output] for a device another driver found; none for one added by hand, or a device of another driver")
    (is (= {:l ["10.0.0.5"] :n1a [:acme/nova "NV-1"] :n1b [:acme/nova "NV-1"] :lost [:lsps "X"]}
           (update-vals (select-keys keys-of [:l :n1a :n1b :lost]) (comp pop rig/output-key)))
        "popping the output gives the device: both of NV-1's outputs are one device")))

(deftest audience-reads-either-key-test
  (testing "the Scans the audience box or membership of Crowd Scanning: either switch protects"
    (is (true? (rig/audience? {:tags #{:crowd-scanning} :zone-groups []})))
    (is (true? (rig/audience? {:tags #{} :zone-groups [:crowd]})) "in Crowd Scanning without the box")
    (is (true? (rig/audience? {:tags [:crowd-scanning]})) "a vector of tags reads the same"))
  (testing "Graphics and nothing at all are no audience"
    (is (false? (rig/audience? {:tags #{:graphics} :zone-groups [:graphics]})))
    (is (false? (rig/audience? {})))
    (is (false? (rig/audience? nil)))))

(deftest ref-entries-unchanged-test
  (let [records (edn/read-string (slurp "test-resources/routing/ref-entries-golden.edn"))]
    (is (= 37 (count records)))
    (doseq [{:keys [inputs entries]} records]
      (is (= entries (rig/ref-entries inputs))))))

(deftest groups-of-is-refs-for-test
  (let [e1 (rigs/rig-state 3 :middle :split :groups {2 [:g1] 3 [:g1 :g2]})
        e3 (rigs/rig-state 3 :middle :split :disabled #{2} :excluded #{3} :groups {3 [:g1 :g2]})
        stress (rigs/stress-rig 200)]
    (is (= {:p1 [:all :auto/left :auto/odd :auto.laser/p1]
            :p2 [:all :g1 :auto/left :auto/right :auto/center :auto/even :auto.laser/p2]
            :p3 [:all :g1 :g2 :auto/right :auto/odd :auto.laser/p3]}
           (:groups-of (rigs/routing-on e1))))
    (is (= {:p1 [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :auto.laser/p1]
            :p3 [:g1 :g2 :auto.laser/p3]}
           (:groups-of (rigs/routing-on e3))))
    (doseq [s [e1 e3 (rigs/shared-rig) stress]
            :let [r (rigs/routing-on s)
                  g (:groups-of r)]
            p (conj (keys (:projectors s)) :unknown)]
      (is (= (rig/refs-for s p) (get g p)) (str p)))
    (doseq [seed (walk/seeds "ROUTING_FUZZ" [20261218])]
      (let [rng (java.util.Random. (long seed))
            pick (fn [xs] (nth xs (.nextInt rng (count xs))))]
        (dotimes [_ 100]
          (let [n (.nextInt rng 12)
                gpool [:g1 :g2 :g3 :g4]
                groups (into {} (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.6)]
                                  [k (vec (distinct (repeatedly (.nextInt rng 4) #(pick gpool))))]))
                disabled (set (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.25)] k))
                excluded (set (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.25)] k))
                s (rigs/rig-state n :middle (pick [:split :both :left :right :none])
                                  :groups groups :disabled disabled :excluded excluded)
                g (:groups-of (rigs/routing-on s))]
            (doseq [p (conj (keys (:projectors s)) :unknown)]
              (is (= (rig/refs-for s p) (get g p)) (str "ROUTING_FUZZ_SEED=" seed " " p)))))))))
