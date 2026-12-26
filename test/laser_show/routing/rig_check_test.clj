(ns laser-show.routing.rig-check-test
  "Check rig's rows: one fixture per kind, the order,
   and every fix an event the app routes that takes its row away."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.rig-check :as rig-check]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.pipeline :as pipeline]))

(def ^:private sbd-zone {:limit [-0.5 -0.5 0.5 0.5] :blocked []})

(defn- sbd-check-state
  [projectors & {:keys [looked-at running? calibrating]}]
  (cond-> (-> (domains/build-initial-state)
              (assoc :projectors projectors)
              (assoc-in [:rig :order] (vec (keys projectors)))
              (assoc-in [:rig-ui :looked-at] (set looked-at))
              (assoc-in [:backend :streaming :running?] (boolean running?)))
    calibrating (assoc-in [:projector-ui :calibrating-projector-id] calibrating)))

(defn- sbd-laser [n & {:as more}]
  (merge {:name n :host (str n ".local") :enabled? true :zone-groups [] :tags #{} :exclude-from-all? false :safety sbd-zone}
         more))

(defn- kinds-of [state]
  (mapv (juxt :kind :level) (rig-check/problems state)))

(deftest problems-test
  (testing "nothing to fix: every zone set, the audience laser out of All and looked at"
    (is (= [] (rig-check/problems (sbd-check-state {:p1 (sbd-laser "Stage")
                                                    :p2 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd]
                                                                   :exclude-from-all? true)}
                                                   :looked-at [:p2])))))
  (testing "an audience laser in All"
    (let [[row] (rig-check/problems (sbd-check-state {:p5 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd])}
                                                     :looked-at [:p5]))]
      (is (= {:id [:rig :audience-in-all :p5] :kind :audience-in-all :level :warning :projector-id :p5
              :text "Truss 2 scans the audience and is in All: every cue on All, Left, Right, Odd and Even reaches it."
              :go {:event/type :ui/reveal-projector :projector-id :p5}
              :actions [{:label "Exclude from All"
                         :event {:event/type :projectors/set-exclude-from-all :projector-id :p5 :exclude? true}}]}
             row))))
  (testing "a zone that can't be read"
    (is (= [[:zone-unreadable :warning]] (kinds-of (sbd-check-state {:p1 (sbd-laser "Stage Left" :safety {:limit "x"})}))))
    (is (= "Stage Left's safety zone can't be read, so it stays dark."
           (:text (first (rig-check/problems (sbd-check-state {:p1 (sbd-laser "Stage Left" :safety {:limit "x"})})))))))
  (testing "a zone never set: a warning when on, info when off"
    (let [never (dissoc (sbd-laser "Stage Left") :safety)]
      (is (= [[:zone-never-set :warning]] (kinds-of (sbd-check-state {:p1 never}))))
      (is (= [[:zone-never-set :info]] (kinds-of (sbd-check-state {:p1 (assoc never :enabled? false)}))))
      (is (= ["Set its zone" "Keep the whole range"]
             (mapv :label (:actions (first (rig-check/problems (sbd-check-state {:p1 never})))))))))
  (testing "an audience laser with the whole range"
    (is (= [[:audience-whole-range :warning]]
           (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd]
                                                      :exclude-from-all? true :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []})}
                                      :looked-at [:p1])))))
  (testing "the test pattern, while it shows"
    (is (= [[:test-pattern :warning]] (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 1")} :running? true :calibrating :p1))))
    (is (= [] (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 1")} :running? false :calibrating :p1)))
        "with Stream off it draws nothing"))
  (testing "an audience laser nobody has looked at this session"
    (is (= [[:audience-not-looked-at :info]]
           (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd]
                                                      :exclude-from-all? true)})))))
  (testing "a laser whose two switches disagree"
    (let [tag-only (sbd-laser "Truss 2" :tags #{:crowd-scanning} :exclude-from-all? true)
          group-only (sbd-laser "Truss 3" :zone-groups [:crowd] :exclude-from-all? true)
          rows (rig-check/problems (sbd-check-state {:a tag-only :b group-only} :looked-at [:a :b]))]
      (is (= [[:audience-split "Put it in"] [:audience-split "Set it"]] (mapv (juxt :kind (comp :label first :actions)) rows)))
      (is (= "Truss 3 is in Crowd Scanning but isn't set to Scans the audience." (:text (second rows))))))
  (testing "Graphics marked but not in the group"
    (is (= [[:graphics-split :info]] (kinds-of (sbd-check-state {:p1 (sbd-laser "Stage Left" :tags #{:graphics})}))))))

(defn- w2d-shared
  [projectors]
  (->> (rig-check/problems (sbd-check-state projectors))
       (filter (comp #{:shared-output :shared-default-output} :kind))
       (mapv (juxt :id :level :text))))

(deftest lasers-that-share-an-output-test
  (let [at (fn [n host service & {:as more}] (merge (sbd-laser n :host host :port 7255 :service-id service) more))
        left (at "Left" "10.0.0.5" 1)
        right (at "Right" "10.0.0.5" 1)]
    (testing "two that are on at one host, port and service: one row, on the first in rig order"
      (is (= [[[:rig :shared-output :a] :warning
               "Left and Right both drive 10.0.0.5 output 1: each one's safety zone limits only its own picture."]]
             (w2d-shared {:a left :b right}))))
    (testing "three"
      (is (= ["Left, Right and Truss all drive 10.0.0.5 output 1: each one's safety zone limits only its own picture."]
             (mapv peek (w2d-shared {:a left :b right :c (at "Truss" "10.0.0.5" 1)})))))
    (testing "the address as it is sent to: no port is 7255, no service is 0, case and spaces don't count"
      (is (= ["Left and Right both drive DAC.local's default output: each one's safety zone limits only its own picture."]
             (mapv peek (w2d-shared {:a (at "Left" "DAC.local" 0) :b (at "Right" " dac.LOCAL " nil :port nil)}))))
      (is (= ["Left and Right both drive 10.0.0.5:7300 output 1: each one's safety zone limits only its own picture."]
             (mapv peek (w2d-shared {:a (assoc left :port 7300) :b (assoc right :port 7300)})))))
    (testing "service 0 is the unit's default output, which may be another laser's"
      (is (= [[[:rig :shared-default-output :b] :warning
               "Right drives 10.0.0.5's default output, which may be the one Left drives: each one's safety zone limits only its own picture."]]
             (w2d-shared {:a left :b (assoc right :service-id 0)})))
      (is (= [[:rig :shared-output :a] [:rig :shared-default-output :a]]
             (mapv first (w2d-shared {:a (at "A" "10.0.0.5" 0) :b (at "B" "10.0.0.5" 0) :c (at "C" "10.0.0.5" 2)})))
          "and two on the default are certain"))
    (testing "no row: one off, another output, port or unit, another driver, no address"
      (doseq [other [(assoc right :enabled? false) (assoc right :service-id 2) (assoc right :port 7300)
                     (assoc right :host "10.0.0.6") (assoc right :driver :lsps)]]
        (is (= [] (w2d-shared {:a left :b other})) (pr-str other)))
      (is (= [] (w2d-shared {:a (assoc left :host "") :b (assoc right :host "")}))))
    (testing "an IPv6 address is in brackets before a port"
      (is (= ["Left and Right both drive [fe80::1]:7300 output 1: each one's safety zone limits only its own picture."]
             (mapv peek (w2d-shared {:a (at "Left" "fe80::1" 1 :port 7300) :b (at "Right" "fe80::1" 1 :port 7300)}))))
      (is (= ["Left and Right both drive fe80::1 output 1: each one's safety zone limits only its own picture."]
             (mapv peek (w2d-shared {:a (at "Left" "fe80::1" 1) :b (at "Right" "fe80::1" 1)})))))
    (testing "lasers of one name are told apart by their place in the rig"
      (let [[row] (rig-check/problems (sbd-check-state {:x (sbd-laser "Other") :a (at "Laser" "10.0.0.5" 1)
                                                        :b (at "Laser" "10.0.0.5" 1) :c (at "Truss" "10.0.0.5" 1)}))]
        (is (= ["Turn Laser (no. 2 from the left) off" "Turn Laser (no. 3 from the left) off" "Turn Truss off"]
               (mapv :label (:actions row))))
        (is (= "Laser (no. 2 from the left), Laser (no. 3 from the left) and Truss all drive 10.0.0.5 output 1: each one's safety zone limits only its own picture."
               (:text row)))))
    (testing "turning either off is the fix"
      (is (= [["Turn Left off" {:event/type :projectors/set-enabled :projector-id :a :enabled? false}]
              ["Turn Right off" {:event/type :projectors/set-enabled :projector-id :b :enabled? false}]]
             (mapv (juxt :label :event) (:actions (first (rig-check/problems (sbd-check-state {:a left :b right}))))))))))

(deftest a-host-more-than-one-unit-takes-test
  (let [lan [{:name "en0" :up? true :loopback? false :networks [{:address "10.0.0.176" :prefix 24}]}]
        rows (fn [laser rig-ui]
               (->> (rig-check/problems (update (sbd-check-state {:a (sbd-laser "Truss") :b laser}) :rig-ui merge rig-ui))
                    (filter (comp #{:shared-address} :kind))))
        texts #(mapv :text (rows %1 %2))
        scanned {:last-scan {:at-ms 1 :networks lan}}
        rear #(sbd-laser "Rear" :host %)
        said (fn [address kind]
               [(str "Rear sends to " address ", a " kind " address: every unit that takes its packets draws Rear's picture, whatever that unit's own zone says.")])]
    (testing "an address known without an interface list"
      (is (= [{:id [:rig :shared-address :b] :kind :shared-address :level :warning :projector-id :b
               :text (first (said "255.255.255.255" "broadcast"))
               :go {:event/type :ui/reveal-projector :projector-id :b}
               :actions [{:label "Turn Rear off" :event {:event/type :projectors/set-enabled :projector-id :b :enabled? false}}]}]
             (rows (rear "255.255.255.255") {})))
      (is (= (said "239.0.0.1" "multicast") (texts (rear " 239.0.0.1 ") {}))))
    (testing "a network's own, once a scan or a check read the interfaces"
      (is (= [] (texts (rear "10.0.0.255") {})))
      (is (= (said "10.0.0.255" "broadcast") (texts (rear "10.0.0.255") scanned))))
    (testing "a name, by what its last check found it to be"
      (let [found {:reach {:b {:state :silent :at-ms 2 :host "all.example" :address "10.0.0.255" :networks lan}}}]
        (is (= (said "all.example (10.0.0.255)" "broadcast") (texts (rear "all.example") found)))
        (is (= [] (texts (rear "rear.example") found)) "the check was of another host")))
    (testing "no row: one unit's address, an odd host, off, another driver"
      (doseq [laser [(rear "10.0.0.5") (rear "rear.local") (rear nil) (rear 7) (rear "")
                     (assoc (rear "10.0.0.255") :enabled? false) (assoc (rear "10.0.0.255") :driver :lsps)]]
        (is (= [] (texts laser scanned)) (pr-str laser))))))

(deftest problems-are-ordered-test
  (let [rows (rig-check/problems (sbd-check-state {:a (sbd-laser "A" :tags #{:graphics})
                                                   :b (dissoc (sbd-laser "B") :safety)
                                                   :c (sbd-laser "C" :tags #{:crowd-scanning} :zone-groups [:crowd])}))]
    (is (= [[:b :zone-never-set] [:c :audience-in-all] [:a :graphics-split] [:c :audience-not-looked-at]]
           (mapv (juxt :projector-id :kind) rows))
        "warnings first, then rig order")
    (is (= rows (rig-check/problems (sbd-check-state {:a (sbd-laser "A" :tags #{:graphics})
                                                      :b (dissoc (sbd-laser "B") :safety)
                                                      :c (sbd-laser "C" :tags #{:crowd-scanning} :zone-groups [:crowd])})))
        "pure: the same state, the same rows")))

(deftest every-fix-is-a-routed-event-test
  (let [state (sbd-check-state {:a (sbd-laser "A" :tags #{:graphics})
                                :b (dissoc (sbd-laser "B") :safety)
                                :c (sbd-laser "C" :tags #{:crowd-scanning} :zone-groups [:crowd])
                                :d (sbd-laser "D" :tags #{:crowd-scanning} :exclude-from-all? true)
                                :e (sbd-laser "E" :zone-groups [:crowd] :exclude-from-all? true :safety {:limit "x"})
                                :f (sbd-laser "F")
                                :g (sbd-laser "G" :host "10.0.0.5" :service-id 1)
                                :h (sbd-laser "H" :host "10.0.0.5" :service-id 1)
                                :i (sbd-laser "I" :host "10.0.0.6" :service-id 0)
                                :j (sbd-laser "J" :host "10.0.0.6" :service-id 1)
                                :k (sbd-laser "K" :host "239.0.0.1")}
                               :running? true :calibrating :f)]
    (doseq [{:keys [id actions go]} (rig-check/problems state)
            {:keys [label event]} (cons {:label "go" :event go} actions)]
      (testing (pr-str id label)
        (let [after (pipeline/run-event state event)]
          (is (not= state after) "the app routes it, and it does something")
          (when (and (not= "go" label) (not (#{"Set its zone" "Go there"} label)))
            (is (not (some #{id} (map :id (rig-check/problems after)))) "and its row goes")))))))
