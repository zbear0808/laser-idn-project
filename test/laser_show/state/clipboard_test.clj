(ns laser-show.state.clipboard-test
  "The clipboard's pure helpers (keyboard plan Phase 4, Step 4a): what a clip
   is, its text on the OS clipboard, and which target takes which clip. No
   app state, no FX toolkit, no OS clipboard."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest testing is]]
            [laser-show.animation.keyframes :as kf]
            [laser-show.routing.targets :as targets]
            [laser-show.state.clipboard :as clipboard]))

(def ^:private item
  {:id #uuid "00000000-0000-0000-0000-000000000001" :type :preset :preset-id :circle
   :params {:radius 0.5} :effects []})

(def ^:private effect
  {:id #uuid "00000000-0000-0000-0000-00000000000a" :effect-id :axis-transform :enabled? true
   :params {:mirror-x? true}})

(deftest list-clip-shapes-test
  (is (= {:type :cue-chain-items :items [item] :copied-at 42}
         (clipboard/list-clip :cue-chain-items [item] 42)))
  (is (= {:type :item-effects :effects [effect] :copied-at 42}
         (clipboard/list-clip :item-effects [effect] 42)))
  (is (nil? (clipboard/list-clip :timeline-tracks [{:id :t1 :type :track}] 42))
      "4b: no list copies tracks")
  (is (nil? (clipboard/list-clip nil [item] 42)) "4b: a list without a type copies nothing")
  (is (nil? (clipboard/list-clip :cue-chain-items [] 42)) "nothing to copy: no clip"))

(deftest cell-clip-shapes-test
  (is (= {:type :cue-chain :data {:items [item]} :copied-at 7}
         (clipboard/cell-clip :cue-chain {:items [item]} 7)))
  (is (= {:type :effects-cell :data {:items [effect] :active? true} :copied-at 7}
         (clipboard/cell-clip :effects-cell {:items [effect] :active? true} 7))))

(deftest an-empty-cell-makes-no-clip-test
  (doseq [cell [nil {} {:items []} {:items [] :active? true} {:tracks [] :items []}]]
    (is (nil? (clipboard/cell-clip :cue-chain cell 7)) (pr-str cell)))
  (is (some? (clipboard/cell-clip :cue-chain {:editor-type :timeline :tracks [{:id :t1}]} 7))
      "a timeline cue with tracks and no clips yet is no empty cell")
  (doseq [target [:cue-chain :effects-cell]]
    (is (not (clipboard/accepts? {:type target :data nil :copied-at 1} target)) "another build's empty-cell clip")
    (is (not (clipboard/accepts? {:type target :data {:items []} :copied-at 1} target)))))

(deftest effect-copies-keep-groups-as-they-are-test
  (let [group {:id #uuid "00000000-0000-0000-0000-00000000000b" :type :group :name "G" :enabled? true
               :items [effect]}]
    (is (= {:type :item-effects :effects [group effect] :copied-at 1}
           (clipboard/list-clip :item-effects [group effect] 1))
        "no :params nil on a group, and its effects as copy keeps them")))

(deftest grid-clip-shapes-test
  (is (= {:type :step-grid :grid {:zones [:zone/a] :steps [[:zone/a] []]} :copied-at 9}
         (clipboard/grid-clip {:zones [:zone/a] :steps [[:zone/a] []]} 9))))

(deftest system-text-round-trip-test
  (doseq [clip [(clipboard/list-clip :cue-chain-items [item] 1)
                (clipboard/list-clip :item-effects [effect] 2)
                (clipboard/cell-clip :cue-chain {:items [item] :target :zone/a} 3)
                (clipboard/grid-clip {:zones [:zone/a :zone/b] :steps [[:zone/a] [:zone/b]]} 4)]]
    (let [text (clipboard/->system-text clip)]
      (is (not (str/includes? text "\n")) "one line of EDN")
      (is (= clip (clipboard/<-system-text text)) (str "the clip back, uuids included: " (:type clip))))))

(deftest system-text-fills-keyframe-settings-test
  (let [km {:enabled? true :driver :radial :keyframes [{:position 0.0 :params {:x 0.0}}]}
        clip (clipboard/list-clip :item-effects [(assoc effect :keyframe-modulator km)] 2)]
    (is (= (merge kf/default-config km)
           (get-in (clipboard/<-system-text (clipboard/->system-text clip)) [:effects 0 :keyframe-modulator]))
        "a clip an older build copied gets the keyframe settings it didn't save, as an opened show does")))

(deftest system-text-ignores-foreign-text-test
  (doseq [text ["hello" "" "   " "{:a 1}" "{:type :no-such-type :items []}" "[1 2]" "{:type"
                "{:type :timeline-tracks :items []}" "{:type :effect-chain :effects []}" "{:type :effect :effect-id :scale}"
                "{:type :cue-chain-items #no/such-tag 1}" "{:type :cue-chain :data {:items 5}}" nil]]
    (is (nil? (clipboard/<-system-text text)) (pr-str (some-> text (subs 0 (min 40 (count text)))))))
  (testing "a text of 5,000,001 characters isn't read at all"
    (is (nil? (clipboard/<-system-text (str "{" (apply str (repeat 5000000 " "))))))))

(deftest an-older-builds-clip-reads-in-z4s-form-test
  (let [selector {:id #uuid "00000000-0000-0000-0000-0000000000e1" :effect-id :zone-selector :enabled? true
                  :params {:target-zone :crowd}}
        hue {:id #uuid "00000000-0000-0000-0000-0000000000e2" :effect-id :hue-shift :enabled? true :params {}}
        group {:id #uuid "00000000-0000-0000-0000-0000000000e3" :type :group :name "G" :items [selector hue]}
        read #(clipboard/<-system-text (pr-str (assoc % :copied-at 1)))
        ids #(mapv :id %)]
    (testing "a cue cell: its destination zone and its items' selectors become targets (migration/cue-z4)"
      (let [cell (:data (read {:type :cue-chain
                               :data {:destination-zone {:zone-group-id :graphics}
                                      :items [(assoc item :effects [selector hue])]}}))]
        (is (= :graphics (:target cell)))
        (is (not (contains? cell :destination-zone)))
        (is (= :crowd (get-in cell [:items 0 :target])))
        (is (= [(:id hue)] (ids (get-in cell [:items 0 :effects]))))))
    (testing "cue items: a :zone-group-id becomes a :target (migration/items-z4)"
      (let [items (:items (read {:type :cue-chain-items :items [(assoc item :zone-group-id :left)]}))]
        (is (= :left (get-in items [0 :target])))
        (is (not (contains? (first items) :zone-group-id)))))
    (testing "effects, and an effects cell's: no selector, inside groups too (migration/effects-z4)"
      (doseq [effects [(:effects (read {:type :item-effects :effects [selector hue group]}))
                       (get-in (read {:type :effects-cell :data {:items [selector hue group] :active? true}}) [:data :items])]]
        (is (= [(:id hue) (:id group)] (ids effects)))
        (is (= [(:id hue)] (ids (:items (second effects)))))))
    (testing "a clip of selectors alone offers no Paste"
      (let [cell-clip (read {:type :effects-cell :data {:items [selector]}})
            list-clip (read {:type :item-effects :effects [selector]})]
        (is (false? (clipboard/accepts? cell-clip :effects-cell)))
        (is (false? (clipboard/accepts? cell-clip :item-effects)))
        (is (false? (clipboard/accepts? list-clip :item-effects)))))))

(deftest list-type-test
  (testing "04 §7: each list's type comes from its component id"
    (is (= :cue-chain-items (clipboard/list-type [:cue-chain 0 0])))
    (is (= :item-effects (clipboard/list-type [:item-effects 2 1])))
    (is (= :item-effects (clipboard/list-type [:effect-chain 0 3])))
    (is (= :item-effects (clipboard/list-type [:projector-effects :p1]))))
  (testing "any other list has none"
    (doseq [id [[:timeline-tracks #uuid "00000000-0000-0000-0000-0000000005b1"] :timeline-tracks [:something 0 0] nil []]]
      (is (nil? (clipboard/list-type id)) (pr-str id)))))

(deftest accepts-strict-types-and-conversions-test
  (let [cue-items (clipboard/list-clip :cue-chain-items [item] 1)
        item-effects (clipboard/list-clip :item-effects [effect] 1)
        effect-chain {:type :effect-chain :effects [effect] :active? true :copied-at 1}
        one-effect (assoc effect :type :effect :copied-at 1)
        tracks {:type :timeline-tracks :items [{:id :t1 :type :track}] :copied-at 1}
        cue-cell (clipboard/cell-clip :cue-chain {:items [item]} 1)
        fx-cell (clipboard/cell-clip :effects-cell {:items [effect] :active? true} 1)
        grid (clipboard/grid-clip {:zones [:zone/a] :steps [[:zone/a]]} 1)
        clips [cue-items item-effects effect-chain one-effect tracks cue-cell fx-cell grid]
        takes (fn [target] (set (map :type (filter #(clipboard/accepts? % target) clips))))]
    (testing "04 §7, second table: a list its own kind, a cell its own"
      (is (contains? (takes :cue-chain-items) :cue-chain-items))
      (is (not (contains? (takes :cue-chain-items) :item-effects)) "effects never land among a cue's presets")
      (is (contains? (takes :item-effects) :item-effects))
      (is (not (contains? (takes :item-effects) :cue-chain-items)) "a cue's presets never land among effects")
      (is (= #{:cue-chain} (takes :cue-chain)))
      (is (= #{:effects-cell} (takes :effects-cell)))
      (is (= #{:step-grid} (takes :step-grid))))
    (testing "types nothing writes paste nowhere"
      (doseq [target [:cue-chain-items :item-effects :cue-chain :effects-cell :step-grid]]
        (is (not-any? #(clipboard/accepts? % target) [effect-chain one-effect tracks]) (str target))))
    (testing "what each target gets"
      (is (= [item] (clipboard/payload cue-items :cue-chain-items)))
      (is (= [effect] (clipboard/payload item-effects :item-effects)))
      (is (= {:items [item]} (clipboard/payload cue-cell :cue-chain)))
      (is (= {:zones [:zone/a] :steps [[:zone/a]]} (clipboard/payload grid :step-grid)))
      (is (nil? (clipboard/payload cue-items :item-effects)))
      (is (nil? (clipboard/payload item-effects :cue-chain-items))))
    (testing "D9 A's two conversions: a cue cell's items into a cue list, an effects cell's effects into an effect list"
      (is (= #{:cue-chain-items :cue-chain} (takes :cue-chain-items)))
      (is (= #{:item-effects :effects-cell} (takes :item-effects)))
      (is (= [item] (clipboard/payload cue-cell :cue-chain-items)))
      (is (= [effect] (clipboard/payload fx-cell :item-effects)))
      (is (nil? (clipboard/payload cue-cell :item-effects)))
      (is (nil? (clipboard/payload fx-cell :cue-chain-items))))
    (testing "a timeline cue's cell pastes nowhere: not onto a cell (TS-3), not into a list"
      (let [timeline (clipboard/cell-clip :cue-chain {:editor-type :timeline :tracks [{:id :t1 :type :track}]
                                                     :items [(assoc item :track-id :t1)]} 1)
            implicit (clipboard/cell-clip :cue-chain {:items [(assoc item :timeline/start 0.0)]} 1)]
        (doseq [c [timeline implicit]]
          (is (clipboard/timeline-clip? c))
          (is (not (clipboard/accepts? c :cue-chain-items)))
          (is (not (clipboard/accepts? c :cue-chain)))
          (is (nil? (clipboard/payload c :cue-chain)))))
      (is (not (clipboard/timeline-clip? cue-cell)) "a plain cue's cell is no timeline")
      (is (not (clipboard/timeline-clip? cue-items)) "nor is a list's copy")
      (is (not (clipboard/timeline-clip? nil))))
    (testing "cue items paste into a list untimed: no :timeline/start, :timeline/duration or :track-id"
      (let [group {:id #uuid "00000000-0000-0000-0000-00000000000c" :type :group :name "G"
                   :items [(assoc item :timeline/start 1.0)]}
            timed (clipboard/list-clip :cue-chain-items
                                       [(assoc item :track-id :t1 :timeline/start 4.0 :timeline/duration 2.0)
                                        (assoc group :track-id :t1)]
                                       1)]
        (is (= [item group] (clipboard/payload timed :cue-chain-items))
            "only top-level items lose them")
        (is (clipboard/accepts? timed :cue-chain-items))))
    (testing "nothing takes nothing, and no target is no list"
      (is (not-any? #(clipboard/accepts? nil %) [:cue-chain-items :item-effects :cue-chain :effects-cell :step-grid]))
      (is (not-any? #(clipboard/accepts? % nil) clips))
      (is (not (clipboard/accepts? (assoc cue-items :items []) :cue-chain-items)) "an empty list pastes nothing"))))

(deftest adopt-fills-only-an-empty-slot-test
  (let [mine (clipboard/list-clip :cue-chain-items [item] 1)
        theirs (clipboard/cell-clip :cue-chain {:items [item]} 2)
        empty-state {:ui {:clipboard nil}}]
    (is (= theirs (get-in (clipboard/adopt empty-state theirs) [:ui :clipboard])) "an empty slot takes the read")
    (is (= mine (get-in (clipboard/adopt (assoc-in empty-state [:ui :clipboard] mine) theirs) [:ui :clipboard]))
        "a copy made while the read was out wins")
    (is (identical? empty-state (clipboard/adopt empty-state nil)) "nothing read: nothing changes")))

(deftest pasted-cue-keeps-its-zone-places-test
  (testing "zones revisions ZV3 (Q-ZV6 A, §7.3): copied where zone A is Beams, pasted where it is Fans"
    (let [cue {:items [(assoc item :target :zone/a)] :target [:zone/a :zone/b]}
          text (clipboard/->system-text (clipboard/cell-clip :cue-chain cue 5))
          pasted (clipboard/payload (clipboard/<-system-text text) :cue-chain)
          here (targets/names [] {:zone/a "Fans"})]
      (is (= :zone/a (get-in pasted [:items 0 :target])) "the place, not the name, travels")
      (is (= [:zone/a :zone/b] (:target pasted)))
      (is (not (str/includes? text "Beams")) "no name goes with it")
      (is (= "Fans" (targets/ref-name here (get-in pasted [:items 0 :target]))) "it reads as this show names zone A")
      (is (= ["Fans" "B"] (mapv #(targets/ref-name here %) (targets/target-refs (:target pasted))))))))
