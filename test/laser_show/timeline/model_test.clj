(ns laser-show.timeline.model-test
  (:require [clojure.edn]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.takes :as takes])
  (:import [java.util Random]))

(deftest track-group?-test
  (testing "identifies groups correctly"
    (is (model/track-group? {:type :group}))
    (is (model/track-group? {:type :track :items []}))
    (is (not (model/track-group? {:type :track})))))

(deftest first-leaf-track-test
  (testing "finds the first non-group track at any depth"
    (let [tracks [{:id "g1"
                   :type :group
                   :items []}
                  {:id "g2"
                   :type :group
                   :items [{:id "g3"
                            :type :group
                            :items [{:id "t1" :type :track}
                                    {:id "t2" :type :track}]}]}
                  {:id "t3" :type :track}]]
      (is (= "t1" (:id (model/first-leaf-track tracks))))
      (is (nil? (model/first-leaf-track [])))
      (is (nil? (model/first-leaf-track [{:id "g" :type :group :items []}]))))))

(deftest insert-track-test
  (testing "resolves candidate track or falls back to first leaf track"
    (let [tracks [{:id "g1"
                   :type :group
                   :items [{:id "t1" :type :track}
                           {:id "t2" :type :track}]}
                  {:id "t3" :type :track}]]
      (is (= "t1" (model/insert-track tracks "t1")) "Already leaf track")
      (is (= "t1" (model/insert-track tracks "g1")) "Folder resolves to child track")
      (is (= "t3" (model/insert-track tracks "t3")) "Other leaf track")
      (is (= "t1" (model/insert-track tracks nil)) "Nil resolves to first leaf track")
      (is (= "t1" (model/insert-track tracks "unknown")) "Unknown resolves to first leaf track"))))

(deftest auto-initialize-tracks-test
  (testing "a folder per distinct item target, and Default, with none, for the rest"
    (let [names {:auto/left {:name "Left"} :graphics {:name "Graphics"}}
          cue-chain {:target :auto/right
                     :items [{:id "item1" :effects []}
                             {:id "item2" :target :auto/left :effects []}
                             {:id "item3" :target :auto/left :effects []}
                             {:id "item4" :target [:auto/left :graphics] :effects []}]}
          result (model/auto-initialize-tracks cue-chain names)
          tracks (:tracks result)
          items (:items result)]
      (is (= ["Default" "Left" "Left + Graphics"] (mapv :name tracks)) "Default first, then by first use")
      (is (= [nil :auto/left [:graphics :auto/left]] (mapv :target tracks)) "each folder its target; Default none")
      (is (every? #(= :group (:type %)) tracks))
      (is (every? #(= 1 (count (:items %))) tracks) "one track in each")
      (is (not-any? #(contains? (first (:items %)) :target) tracks) "the tracks inherit their folder's")
      (let [track-of (into {} (map (fn [f] [(:target f) (:id (first (:items f)))])) tracks)]
        (is (= [(track-of nil) (track-of :auto/left) (track-of :auto/left) (track-of [:graphics :auto/left])]
               (mapv :track-id items))
            "each item on its target's track"))
      (is (= [nil :auto/left :auto/left [:auto/left :graphics]] (mapv :target items)) "the items keep their own")
      (is (= :auto/right (:target result)) "and the cue its own, so it still inherits it")))
  (testing "nothing set anywhere: one Default folder"
    (is (= ["Default"] (mapv :name (:tracks (model/auto-initialize-tracks {:items [{:id 1}]} {})))))))

(deftest target-ops-test
  (let [cue {:editor-type :timeline
             :tracks [{:id :f :type :group :items [{:id :t :type :track}]}]
             :items [{:id :c :type :preset :track-id :t :timeline/start 0.0 :timeline/duration 4.0}]}
        track-target (model/apply-op cue {:op :set-track-target :id :f :target [:auto/right :auto/left]})
        clip-target (model/apply-op track-target {:op :set-clip-target :id :c :target :graphics})]
    (is (= [:auto/left :auto/right] (get-in track-target [:tracks 0 :target])) "in normal form")
    (is (= :graphics (get-in clip-target [:items 0 :target])))
    (is (not (contains? (get-in (model/apply-op clip-target {:op :set-clip-target :id :c :target nil}) [:items 0]) :target))
        "nil: it inherits")
    (is (not (contains? (get-in (model/apply-op track-target {:op :set-track-target :id :f :target []}) [:tracks 0]) :target)))
    (is (identical? cue (model/apply-op cue {:op :set-clip-target :id :nope :target :graphics})) "an unknown id: no change")
    (is (= ["Change Clip Target" "Change Track Target"]
           [(model/op-label {:op :set-clip-target}) (model/op-label {:op :set-track-target})]))
    (is (every? model/op-types [:set-clip-target :set-track-target]))
    (is (not-any? model/op-types [:set-clip-zone :set-track-zone]) "the zone ops are gone")
    (testing "a new track or folder takes a target"
      (is (= :auto/center (:target (model/create-track {:target :auto/center}))))
      (is (not (contains? (model/create-track {}) :target)))
      (is (= "Track" (:name (model/create-track {:target :auto/center}))) "named Track, not after a zone"))))

(deftest insert-track-resolves-folders-and-fallbacks-test
  (testing "resolves leaf track or falls back according to hierarchy"
    (let [tracks [{:id "g1"
                   :type :group
                   :items [{:id "t1" :type :track}
                           {:id "t2" :type :track}]}
                  {:id "t3" :type :track}]]
      (is (= "t2" (model/insert-track tracks "t2")))
      (is (= "t1" (model/insert-track tracks "g1")))
      (is (= "t1" (model/insert-track tracks nil)))
      (is (= "t1" (model/insert-track tracks "deleted-id")))
      (is (nil? (model/insert-track [] "t1"))))))

(def ^:private snap-q {:enabled? true :value 0.25})

(def ^:private clip-1-4 {:id :c :timeline/start 1.0 :timeline/duration 4.0})

(defn- span [item] [(:timeline/start item) (:timeline/duration item)])

(deftest trim-start-keeps-end-test
  (testing "plan §7.3 examples"
    (is (= [0.0 5.0] (span (model/trim-start clip-1-4 -3.0 snap-q))) "clamped to 0")
    (is (= [4.9375 0.0625] (span (model/trim-start clip-1-4 9.0 snap-q))) "min length wins")
    (is (= [1.5 3.5] (span (model/trim-start clip-1-4 1.6 snap-q))) "snapped"))
  (testing "end never moves for in-range targets"
    (doseq [target (range -2.0 8.0 0.37)]
      (let [r (model/trim-start clip-1-4 target snap-q)]
        (is (== 5.0 (model/clip-end r)))
        (is (>= (:timeline/start r) 0.0))
        (is (>= (:timeline/duration r) model/min-clip-length))))))

(deftest trim-end-keeps-start-test
  (is (= [1.0 0.0625] (span (model/trim-end clip-1-4 0.5 snap-q))))
  (is (= [1.0 6.0] (span (model/trim-end clip-1-4 7.1 snap-q))))
  (doseq [target (range -2.0 10.0 0.41)]
    (let [r (model/trim-end clip-1-4 target snap-q)]
      (is (== 1.0 (:timeline/start r)))
      (is (>= (:timeline/duration r) model/min-clip-length)))))

(deftest move-clip-shifts-children-test
  (let [group (assoc clip-1-4 :items [{:id :child :timeline/start 1.0 :timeline/duration 2.0}
                                      {:id :untimed}])]
    (testing "+2.1 snaps to start 3.0, child shifted by the applied +2.0"
      (let [r (model/move-clip group 2.1 snap-q)]
        (is (= [3.0 4.0] (span r)))
        (is (== 3.0 (get-in r [:items 0 :timeline/start])))
        (is (not (contains? (get-in r [:items 1]) :timeline/start)) "untimed child stays untimed")))
    (testing "-5 clamps to 0, child shifted by the applied -1.0"
      (let [r (model/move-clip group -5.0 snap-q)]
        (is (= [0.0 4.0] (span r)))
        (is (== 0.0 (get-in r [:items 0 :timeline/start])))))))

(deftest loop-trims-test
  (let [lp {:enabled? true :start 1.0 :duration 4.0}]
    (is (= {:enabled? true :start 0.0 :duration 5.0} (model/trim-loop-start lp -3.0 snap-q)))
    (is (= {:enabled? true :start 1.0 :duration 6.0} (model/trim-loop-end lp 7.0 snap-q)))
    (is (= {:enabled? true :start 3.0 :duration 4.0} (model/move-loop lp 2.1 snap-q)))))

(def ^:private norm-tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}])

(defn- norm-item [item]
  (first (:items (model/normalize-timeline-cue {:editor-type :timeline :tracks norm-tracks :items [item]}))))

(deftest normalize-timeline-cue-examples-test
  (testing "plan §7.1 table"
    (is (= {:id :a :type :preset :timeline/start 0.0 :timeline/duration 4.0 :track-id :t1}
           (norm-item {:id :a :type :preset})))
    (is (= {:id :a :type :preset :timeline/start 8.0 :timeline/duration 4.0 :track-id :t1}
           (norm-item {:id :a :type :preset :timeline/start 8.0 :track-id :t1})))
    (is (= :t1 (:track-id (norm-item {:id :a :track-id :gone :timeline/start 2.0 :timeline/duration 1.0})))
        "dangling track id goes to the first leaf")
    (let [g (norm-item {:id :g :type :group
                        :items [{:id :c1 :timeline/start 4.0 :timeline/duration 2.0}
                                {:id :c2 :timeline/start 8.0 :timeline/duration 4.0}]})]
      (is (= [4.0 8.0] [(:timeline/start g) (:timeline/duration g)]) "group spans its timed children")
      (is (= [{:id :c1 :timeline/start 4.0 :timeline/duration 2.0}
              {:id :c2 :timeline/start 8.0 :timeline/duration 4.0}]
             (:items g)) "children unchanged"))
    (let [g (norm-item {:id :g :type :group :items [{:id :c1}]})]
      (is (= [0.0 4.0] [(:timeline/start g) (:timeline/duration g)]))))
  (testing "a start or length that is no finite number is 0 and the shortest clip"
    (doseq [bad [##Inf ##-Inf ##NaN]]
      (is (= {:id :a :timeline/start 0.0 :timeline/duration model/min-clip-length :track-id :t1}
             (norm-item {:id :a :timeline/start bad :timeline/duration bad :track-id :t1}))
          (str bad))))
  (testing "a complete cue is returned identical"
    (let [cue {:editor-type :timeline :tracks norm-tracks
               :items [{:id :a :timeline/start 1.0 :timeline/duration 2.0 :track-id :t1}]}]
      (is (identical? cue (model/normalize-timeline-cue cue)))))
  (testing "no leaf track: one is appended and used"
    (let [cue (model/normalize-timeline-cue {:editor-type :timeline :tracks [] :items [{:id :a}]}
                                         {:new-track-id :new})]
      (is (= [{:id :new :type :track :name "Track 1" :collapsed? false}] (:tracks cue)))
      (is (= :new (get-in cue [:items 0 :track-id])))))
  (testing "non-timeline cues are untouched"
    (let [cue {:editor-type :cue-chain :items [{:id :a}]}]
      (is (identical? cue (model/normalize-timeline-cue cue))))))

(def ^:private takes-tracks
  [{:id :f :type :group :items [{:id :t1 :type :track :takes [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}]}
                                {:id :t2 :type :track}]}])

(defn- takes-cue [& items]
  {:editor-type :timeline :tracks takes-tracks :items (vec items)})

(defn- t1-takes [cue] (:takes (model/find-track (:tracks cue) :t1)))

(deftest normalize-takes-examples-test
  (let [norm model/normalize-timeline-cue
        one (fn [item] (first (:items (norm (takes-cue item)))))
        lane {:id :a :type :preset :track-id :t1 :take-id :k1 :timeline/start 1.0 :timeline/duration 1.0}]
    (testing "§8.1"
      (let [plain {:editor-type :timeline :tracks [{:id :t :type :track}]
                   :items [{:id :a :type :preset :track-id :t :timeline/start 0.0 :timeline/duration 1.0}]}]
        (is (identical? plain (norm plain)) "a show with no takes: the same map"))
      (let [c (takes-cue lane)] (is (identical? c (norm c)) "a lane item of t1's k1: unchanged"))
      (is (not (contains? (one (assoc lane :take-id :k9)) :take-id)) "no such take")
      (is (not (contains? (one (assoc lane :track-id :t2)) :take-id)) "k1 isn't t2's")
      (let [moved (one (assoc lane :track-id :gone))]
        (is (= [:t1 :k1] ((juxt :track-id :take-id) moved)) "a deleted track's item goes to the first leaf, t1, which has k1"))
      (let [moved (first (:items (norm {:editor-type :timeline
                                        :tracks [{:id :t2 :type :track} {:id :t1 :type :track :takes [{:id :k1 :spans []}]}]
                                        :items [(assoc lane :track-id :gone)]})))]
        (is (= :t2 (:track-id moved)))
        (is (not (contains? moved :take-id)) "the first leaf has no k1"))
      (is (not (contains? (one (assoc lane :take/source {:take-id :k1 :item-id :x})) :take/source)) "a lane item has no source")
      (let [main (dissoc lane :take-id)]
        (is (not (contains? (one (assoc main :take/source {:take-id :k9 :item-id :x})) :take/source)) "no such take")
        (is (= {:take-id :k1 :item-id :gone} (:take/source (one (assoc main :take/source {:take-id :k1 :item-id :gone}))))
            "a missing source item is allowed")
        (is (not (contains? (one (assoc main :take/source "k1")) :take/source)))
        (doseq [bad ["2" ##NaN ##Inf 0.0 0]]
          (is (not (contains? (one (assoc main :timeline/offset bad)) :timeline/offset)) (pr-str bad)))
        (is (= -1.0 (:timeline/offset (one (assoc main :timeline/offset -1.0)))) "a negative offset is kept"))
      (is (not (contains? (first (:tracks (norm (assoc-in (takes-cue) [:tracks 0 :takes] [{:id :kf :spans []}]))))
                          :takes))
          "a folder has no takes")
      (let [ks (fn [takes] (t1-takes (norm (assoc-in (takes-cue) [:tracks 0 :items 0 :takes] takes))))]
        (is (= [{:id :k1 :spans []}] (ks [{:name "no id" :spans []} {:id :k1 :spans []} "junk"])) "a take with no :id goes")
        (is (= [{:id :k1 :spans [[0 4]]}] (ks [{:id :k1 :spans [[0 4] [1] ["a" 3] [0 ##NaN] :x]}])) "spans that aren't two numbers go")
        (doseq [[in out] [[[[8 4]] []]
                          [[[-2 3]] [[0.0 3]]]
                          [[[0 4] [3 6]] [[0 6]]]
                          [[[0 4] [4 6]] [[0 6]]]
                          [[[0 0.01]] []]]]
          (is (= [{:id :k1 :spans out}] (ks [{:id :k1 :spans in}])) (pr-str in)))
        (is (= [{:id :k1 :spans []}] (ks [{:id :k1}])) "no spans: none")
        (is (= [{:id :k1 :name "first" :spans []}] (ks [{:id :k1 :name "first" :spans []} {:id :k1 :name "second" :spans [[0 1]]}]))
            "two takes k1: the second goes"))
      (is (= [[0.0 8.0] [10.0 11.0]] (:spans (first (t1-takes (norm (takes-cue (assoc lane :timeline/start 10.0))))))) "widened")
      (is (= [[0.0 9.0]] (:spans (first (t1-takes (norm (takes-cue (assoc lane :timeline/start 7.0 :timeline/duration 2.0))))))))
      (let [c (assoc-in (takes-cue) [:tracks 0 :items 1 :takes-shown?] true)]
        (is (identical? c (norm c)) ":takes-shown? on a track with no takes: unchanged")))
    (testing "the invariants, on the recorded show"
      (let [show (val (first (clojure.edn/read-string (slurp "test-resources/recorded-shows/recorded-show.edn"))))]
        (is (identical? show (norm show)))))))

(defn- random-cue [^java.util.Random rnd]
  (let [pick (fn [& xs] (nth xs (.nextInt rnd (count xs))))
        leaf-ids [:t1 :t2]
        item (fn [i]
               (cond-> {:id i :type (pick :preset :group :press :fx :automation :blackout)}
                 (.nextBoolean rnd) (assoc :timeline/start (pick -1.0 0.0 2.5 7.0 30.0))
                 (.nextBoolean rnd) (assoc :timeline/duration (pick 0.0 0.01 1.0 4.0))
                 (.nextBoolean rnd) (assoc :track-id (pick :t1 :t2 :f :gone nil))
                 (.nextBoolean rnd) (assoc :take-id (pick :k1 :k2 :k9 nil))
                 (.nextBoolean rnd) (assoc :take/source (pick {:take-id :k1 :item-id 0} {:take-id :k9 :item-id 1} nil "k1"))
                 (.nextBoolean rnd) (assoc :timeline/offset (pick 0.0 -1.0 2.5 "x" ##NaN))))
        spans #(pick [] [[0.0 8.0]] [[8.0 4.0] [-2.0 3.0]] [[0.0 4.0] [4.0 6.0] [5.0 9.0]] [[0.0 0.01]] [[1] ["a" 2]])
        takes #(pick nil [] [{:id :k1 :spans (spans)}]
                     [{:id :k1 :spans (spans)} {:id :k2 :name "Take 2" :spans (spans)} {:id :k1 :spans (spans)} {:spans []}])
        leaf (fn [id] (cond-> {:id id :type :track}
                        (.nextBoolean rnd) (assoc :takes (takes))
                        (.nextBoolean rnd) (assoc :takes-shown? true)))]
    {:editor-type :timeline
     :tracks (pick [] [(leaf :t1)]
                   [{:id :f :type :group :enabled? (.nextBoolean rnd) :takes (takes)
                     :items (mapv leaf leaf-ids)}])
     :items (mapv item (range (.nextInt rnd 5)))}))

(deftest normalize-timeline-cue-idempotent-test
  (let [rnd (java.util.Random. 42)]
    (dotimes [_ 200]
      (let [cue (random-cue rnd)
            once (model/normalize-timeline-cue cue {:new-track-id :new})
            twice (model/normalize-timeline-cue once {:new-track-id :other})
            leaf-ids (model/leaf-track-ids (:tracks once))]
        (is (identical? once twice) (pr-str cue))
        (doseq [item (:items once)]
          (is (>= (:timeline/start item) 0.0))
          (is (>= (:timeline/duration item) model/min-clip-length))
          (is (contains? leaf-ids (:track-id item)))
          (when-let [k (:take-id item)]
            (let [take (some #(when (= k (:id %)) %) (:takes (model/find-track (:tracks once) (:track-id item))))]
              (is (some? take) (str "names a take of its own track: " (pr-str cue)))
              (is (some (fn [[s e]] (and (<= s (:timeline/start item)) (<= (+ (:timeline/start item) (:timeline/duration item)) e)))
                        (:spans take))
                  (str "a span covers it: " (pr-str cue)))))
          (when (:take/source item) (is (nil? (:take-id item)) "a source on main-lane items only")))
        (doseq [t (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks once)})]
          (if (= :group (:type t))
            (is (not (contains? t :takes)) "no folder has takes")
            (doseq [{:keys [spans]} (:takes t)]
              (is (= spans (sort-by first spans)))
              (is (every? (fn [[s e]] (and (>= s 0.0) (>= (- e s) model/min-clip-length))) spans))
              (is (every? (fn [[[_ e] [s _]]] (< e s)) (partition 2 1 spans)) "disjoint, not touching"))))))))

(deftest convert-to-timeline-examples-test
  (testing "empty cell"
    (let [cue (model/convert-to-timeline nil {})]
      (is (= :timeline (:editor-type cue)))
      (is (= [] (:items cue)))
      (is (seq (:tracks cue)))
      (is (not (contains? cue :loop)))))
  (testing "plain cue"
    (let [cue (model/convert-to-timeline {:items [{:id :a :type :preset}]} {})
          item (first (:items cue))]
      (is (= [0.0 16.0] [(:timeline/start item) (:timeline/duration item)]))
      (is (contains? (model/leaf-track-ids (:tracks cue)) (:track-id item)))
      (is (= {:enabled? true :start 0.0 :duration 16.0} (:loop cue)))))
  (testing "keeps an existing loop"
    (is (= {:enabled? false :start 0.0 :duration 8.0}
           (:loop (model/convert-to-timeline {:items [{:id :a}] :loop {:enabled? false :start 0.0 :duration 8.0}} {})))))
  (testing "timeline cues are returned identical"
    (let [cue {:editor-type :timeline :items []}]
      (is (identical? cue (model/convert-to-timeline cue {}))))))

(deftest muted-track-ids-includes-folder-descendants-test
  (is (= #{:f :t1 :g :t2 :t3}
         (model/muted-track-ids [{:id :f :type :group :muted? true
                               :items [{:id :t1 :type :track}
                                       {:id :g :type :group :items [{:id :t2} {:id :t3 :type :track}]}]}
                              {:id :t4 :type :track}])))
  (is (= #{:t4} (model/muted-track-ids [{:id :t4 :type :track :muted? true}]))))

(defn- legacy-in-timeline-window?
  [item current-beats]
  (let [start (:timeline/start item)
        duration (:timeline/duration item)]
    (if (and (nil? start) (nil? duration))
      true
      (let [s (or start 0.0)]
        (and (>= current-beats s)
             (or (nil? duration)
                 (< current-beats (+ s duration))))))))

(deftest active-at?-matches-legacy-window-test
  (doseq [item [{} {:timeline/start 2.0} {:timeline/duration 3.0}
                {:timeline/start 2.0 :timeline/duration 3.0}
                {:timeline/start 0.0 :timeline/duration 0.0625}]
          beats [0.0 1.9 2.0 3.0 4.999 5.0 100.0]]
    (is (= (legacy-in-timeline-window? item beats) (model/active-at? item beats))
        (pr-str item beats))))

(def ^:private q {:snap {:enabled? true :value 0.25}})

(defn- op-cue [& clips]
  {:editor-type :timeline
   :tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}
            {:id :t2 :type :track}]
   :items (vec clips)})

(defn- clip [id start len track]
  {:id id :type :preset :preset-id :circle :timeline/start start :timeline/duration len :track-id track})

(defn- by-id [cue] (into {} (map (juxt :id identity)) (:items cue)))

(deftest apply-op-examples-test
  (testing "move: delta is clamped so the earliest clip stays at >= 0, same delta for all"
    (let [r (by-id (model/apply-op (op-cue (clip :a 1.0 4.0 :t1) (clip :b 6.0 2.0 :t1))
                                   {:op :move-clips :clip-ids #{:a :b} :delta -3.0} q))]
      (is (= 0.0 (get-in r [:a :timeline/start])))
      (is (= 5.0 (get-in r [:b :timeline/start])))))
  (testing "move to a folder is ignored"
    (let [c (op-cue (clip :a 1.0 4.0 :t1))]
      (is (identical? c (model/apply-op c {:op :move-clips :clip-ids #{:a} :delta 0.0 :to-track :f} q)))))
  (testing "move to a leaf changes the track"
    (is (= :t2 (get-in (by-id (model/apply-op (op-cue (clip :a 1.0 4.0 :t1))
                                               {:op :move-clips :clip-ids #{:a} :delta 0.0 :to-track :t2} q))
                       [:a :track-id]))))
  (testing "deleting a track deletes its clips"
    (let [r (model/apply-op (op-cue (clip :a 0.0 4.0 :t1) (clip :b 0.0 4.0 :t2))
                            {:op :delete-tracks :track-ids #{:t2}} q)]
      (is (= [:a] (mapv :id (:items r))))
      (is (nil? (model/find-track (:tracks r) :t2)))))
  (testing "duplicate places copies right after the span of the originals"
    (let [r (model/apply-op (op-cue (clip :a 0.0 4.0 :t1) (clip :b 4.0 2.0 :t1))
                            {:op :duplicate-clips :clip-ids #{:a :b}} q)
          copies (drop 2 (:items r))]
      (is (= 4 (count (:items r))))
      (is (= [6.0 10.0] (mapv :timeline/start copies)))
      (is (= [4.0 2.0] (mapv :timeline/duration copies)))
      (is (every? #(= :t1 (:track-id %)) copies))
      (is (not-any? #{:a :b} (map :id copies)) "fresh ids")))
  (testing "add-clip snaps the start and uses the first leaf"
    (let [r (model/apply-op (op-cue) {:op :add-clip :clip-id :new :preset-id :circle :start 3.1} q)
          c (first (:items r))]
      (is (= [:new 3.0 4.0 :t1] [(:id c) (:timeline/start c) (:timeline/duration c) (:track-id c)]))))
  (testing "unknown ids leave the cue unchanged"
    (let [c (op-cue (clip :a 1.0 4.0 :t1))]
      (doseq [op [{:op :move-clips :clip-ids #{:zz} :delta 1.0}
                  {:op :trim-start :clip-id :zz :to 0.0}
                  {:op :delete-tracks :track-ids #{:zz}}
                  {:op :rename-track :track-id :zz :name "x"}
                  {:op :no-such-op}]]
        (is (identical? c (model/apply-op c op q)) (pr-str op))))))

(deftest timing-ops-refuse-non-finite-numbers-test
  (let [c (-> (op-cue (clip :a 1.0 4.0 :t1))
              (assoc :timeline/tempo-bpm 120.0 :loop {:enabled? false :start 0.0 :duration 4.0})
              model/normalize-timeline-cue)]
    (testing "refused: the cue itself"
      (doseq [op [{:op :set-length :beats ##NaN :snap? false}
                  {:op :set-length :beats ##Inf}
                  {:op :set-tempo :bpm ##NaN}
                  {:op :set-tempo :bpm ##Inf}
                  {:op :set-tempo :bpm "128"}
                  {:op :move-clips :clip-ids #{:a} :delta ##Inf :snap? false}
                  {:op :move-clips :clip-ids #{:a} :delta ##NaN}
                  {:op :trim-start :clip-id :a :to ##-Inf}
                  {:op :trim-end :clip-id :a :to ##Inf :snap? false}
                  {:op :set-loop :start ##NaN}
                  {:op :set-loop :enabled? true :duration ##Inf}
                  {:op :move-loop :delta ##NaN}
                  {:op :trim-loop-start :to ##NaN}
                  {:op :trim-loop-end :to ##Inf}
                  {:op :add-clip :preset-id :circle :start ##Inf}
                  {:op :add-clip :preset-id :circle :start 2.0 :length ##NaN}
                  {:op :set-tc-start :seconds ##NaN}
                  {:op :nudge-alignment :ms ##-Inf}]]
        (is (identical? c (model/apply-op c op q)) (pr-str op))))
    (testing "a NaN or an infinity under a key timing-keys doesn't name: refused too"
      (doseq [op [{:op :set-tempo :bpm 128.0 :at ##NaN}
                  {:op :set-length :beats 8.0 :snap? false :grid ##Inf}
                  {:op :add-effect :clip-id :a :effect-id :scale :effect-instance-id :n :index ##NaN}
                  {:op :add-effect :clip-id :a :effect-id :scale :effect-instance-id :n :index ##-Inf}
                  {:op :set-tc-fps :fps ##Inf}]]
        (is (identical? c (model/apply-op c op q)) (pr-str op))))
    (testing "an op with no number where it needs one, or text: refused"
      (doseq [op [{:op :set-tc-start}
                  {:op :set-tc-start :seconds nil}
                  {:op :nudge-alignment :ms nil}
                  {:op :set-tc-fps :fps "25"}
                  {:op :set-tc-fps}]]
        (is (identical? c (model/apply-op c op q)) (pr-str op))))
    (testing "finite numbers still apply, and nil still clears"
      (is (= 128.0 (:timeline/tempo-bpm (model/apply-op c {:op :set-tempo :bpm 128.0} q))))
      (is (= 999.0 (:timeline/tempo-bpm (model/apply-op c {:op :set-tempo :bpm 5000} q))) "clamped, as before")
      (is (not (contains? (model/apply-op c {:op :set-tempo :bpm nil} q) :timeline/tempo-bpm)) "follow")
      (is (= 24.0 (:timeline/length (model/apply-op c {:op :set-length :beats 24.0 :snap? false} q))))
      (is (not (contains? (model/apply-op (assoc c :timeline/length 8.0) {:op :set-length :beats nil} q)
                          :timeline/length))
          "Auto")
      (is (= 3.0 (get-in (by-id (model/apply-op c {:op :move-clips :clip-ids #{:a} :delta 2.0} q)) [:a :timeline/start])))
      (is (= {:enabled? false :start 2.0 :duration 4.0} (:loop (model/apply-op c {:op :set-loop :start 2.0} q))))
      (is (= 1.5 (:timeline/tc-start (model/apply-op c {:op :set-tc-start :seconds 1.5} q)))))))

(deftest move-clips-to-a-start-test
  (let [c (op-cue (clip :a 1.0 4.0 :t1) (clip :b 6.0 2.0 :t1))
        move #(model/apply-op %1 (merge {:op :move-clips :clip-ids #{:a :b} :anchor-id :b} %2) q)
        starts #(mapv :timeline/start (:items %))]
    (is (= [5.0 10.0] (starts (move c {:start 10.0}))) "the anchor at the start, the other keeps its offset")
    (is (= (move c {:start 10.0}) (move (move c {:start 10.0}) {:start 10.0})) "twice is once")
    (is (= [5.0 10.0] (starts (move c {:start 10.1}))) "snapped where the anchor lands")
    (is (= [0.0 5.0] (starts (move c {:start 0.0}))) "the earliest stays at >= 0")
    (is (= [1.0 6.0] (starts (move c {:start 6.0 :delta 3.0}))) "a start wins over a delta")))

(deftest trim-end-to-a-length-test
  (let [c (op-cue (clip :a 1.0 4.0 :t1))
        trim #(model/apply-op %1 (merge {:op :trim-end :clip-id :a} %2) q)
        span #(let [a (first (:items %))] [(:timeline/start a) (:timeline/duration a)])]
    (is (= [1.0 2.0] (span (trim c {:length 2.0}))))
    (is (= [5.0 2.0] (span (-> c
                                (model/apply-op {:op :move-clips :clip-ids #{:a} :start 5.0} q)
                                (trim {:length 2.0}))))
        "from the start it has now")
    (is (= [1.0 2.0] (span (trim c {:length 2.0 :to 9.0}))) "a length wins over an end")
    (is (= [1.0 model/min-clip-length] (span (trim c {:length 0.0}))) "at least min-clip-length")
    (is (identical? c (trim c {:length ##Inf})) "a length that isn't finite changes nothing")))

(deftest move-clips-keeps-relative-offsets-test
  (let [rnd (java.util.Random. 7)]
    (dotimes [_ 100]
      (let [starts (repeatedly 3 #(* 0.25 (.nextInt rnd 40)))
            c (apply op-cue (map-indexed (fn [i s] (clip i s 1.0 :t1)) starts))
            delta (- (* 0.5 (.nextInt rnd 40)) 10.0)
            r (model/apply-op c {:op :move-clips :clip-ids #{0 1 2} :delta delta} q)
            before (mapv :timeline/start (:items c))
            after (mapv :timeline/start (:items r))]
        (is (apply = (map - after before)) (pr-str before delta after))
        (is (every? #(>= % 0.0) after))))))

(deftest delete-tracks-deletes-clips-test
  (let [r (model/apply-op (op-cue (clip :a 0.0 4.0 :t1) (clip :b 0.0 4.0 :t2))
                          {:op :delete-tracks :track-ids #{:f}} q)]
    (is (= [:b] (mapv :id (:items r))) "deleting a folder deletes the clips of its tracks")
    (is (= [:t2] (mapv :id (:tracks r))))))

(defn- random-op [^java.util.Random rnd cue]
  (let [pick (fn [xs] (when (seq xs) (nth (vec xs) (.nextInt rnd (count xs)))))
        seeded-shuffle (fn [xs] (let [l (java.util.ArrayList. ^java.util.Collection (vec xs))]
                                  (java.util.Collections/shuffle l rnd)
                                  (vec l)))
        clip-ids (map :id (:items cue))
        track-ids (map :id (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks cue)}))
        beats #(- (* 0.25 (.nextInt rnd 80)) 4.0)
        take-ids (for [t (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks cue)}) k (:takes t)] [(:id t) (:id k)])
        [tk-track tk-id] (or (pick take-ids) [(pick track-ids) :k])
        fresh #(java.util.UUID. 9 (.nextLong rnd))]
    (case (.nextInt rnd 24)
      0 {:op :move-clips :clip-ids (set (take 2 (seeded-shuffle clip-ids))) :delta (beats) :to-track (pick track-ids)}
      1 {:op :trim-start :clip-id (pick clip-ids) :to (beats)}
      2 {:op :trim-end :clip-id (pick clip-ids) :to (beats)}
      3 {:op :delete-clips :clip-ids #{(pick clip-ids)}}
      4 {:op :duplicate-clips :clip-ids (set (take 2 clip-ids))}
      5 {:op :add-clip :preset-id :circle :track-id (pick track-ids) :start (beats)}
      6 {:op :add-track :parent-id (pick track-ids)}
      7 {:op :add-folder}
      8 {:op :delete-tracks :track-ids #{(pick (rest track-ids))}}
      9 {:op :set-clip-track :clip-id (pick clip-ids) :track-id (pick track-ids)}
      10 {:op :move-tracks :track-ids #{(pick (rest track-ids))} :target-id (pick (rest track-ids)) :position :into}
      11 {:op :trim-loop-end :to (beats)}
      12 {:op :quantize :clip-ids (set (take 2 (seeded-shuffle clip-ids))) :grid (pick [0.25 1.0 (/ 1.0 3)])
          :amount (pick [1.0 0.5]) :starts? true :ends? (.nextBoolean rnd)}
      13 (let [s (* 0.5 (.nextInt rnd 20))]
           {:op :add-take :track-id (pick track-ids)
            :take {:id (if (.nextBoolean rnd) tk-id (fresh)) :span [s (+ s (pick [0.03 1.0 4.0 8.0]))]
                   :mode (pick [:replace :overdub]) :quiet (pick [nil {:fx? true}])
                   :items [(clip (fresh) (+ s (beats)) 2.0 :t1)
                           {:id (fresh) :type :press :role :hit :timeline/start (+ s 0.5) :timeline/duration 0.25}]}})
      14 {:op :comp :track-id tk-track :take-id tk-id :start (beats) :end (+ 4.0 (beats))}
      15 {:op :split-clips :clip-ids #{(pick clip-ids)} :at (beats)}
      16 {:op :delete-take :track-id tk-track :take-id tk-id}
      17 {:op :delete-takes :track-id tk-track :unused? (.nextBoolean rnd)}
      18 {:op :duplicate-take :track-id tk-track :take-id tk-id}
      19 {:op :insert-take :track-id (pick track-ids) :take-id (when (.nextBoolean rnd) tk-id)}
      20 {:op :move-take :track-id tk-track :take-id tk-id :to (.nextInt rnd 4)}
      21 {:op :show-takes :track-id tk-track :shown? (.nextBoolean rnd)}
      22 {:op :move-clips :clip-ids #{(pick clip-ids)} :delta 0.0 :to-track tk-track :to-take tk-id}
      23 {:op :rename-take :track-id tk-track :take-id tk-id :name (pick ["Verse" "" nil])})))

(deftest apply-op-output-is-normalized-test
  (let [rnd (java.util.Random. 1234)]
    (loop [cue (op-cue (clip :a 0.0 4.0 :t1)) step 0]
      (when (< step 500)
        (let [op (random-op rnd cue)
              cue' (model/apply-op cue op q)
              leaves (model/leaf-track-ids (:tracks cue'))]
          (is (identical? cue' (model/normalize-timeline-cue cue')) (pr-str op))
          (doseq [c (:items cue')]
            (is (contains? leaves (:track-id c)) (pr-str op c))
            (is (and (double? (:timeline/start c)) (Double/isFinite (:timeline/start c)) (>= (:timeline/start c) 0.0)
                     (double? (:timeline/duration c)) (Double/isFinite (:timeline/duration c))
                     (>= (:timeline/duration c) model/min-clip-length))
                (str "every top-level item is timed, so its start and length are read bare: " (pr-str op c))))
          (let [by-track (model/takes-by-track (:tracks cue'))]
            (doseq [c (:items cue') :when (:take-id c)]
              (is (some #(= (:take-id c) (:id %)) (get by-track (:track-id c))) (pr-str op c))))
          (recur cue' (inc step)))))))

(deftest op-label-test
  (is (= "Move Clip" (model/op-label {:op :move-clips :clip-ids #{:a} :delta 1.0})))
  (is (= "Move 3 Clips" (model/op-label {:op :move-clips :clip-ids #{:a :b :c} :delta 1.0})))
  (is (= "Move Clip to Track" (model/op-label {:op :move-clips :clip-ids #{:a} :delta 0.0 :to-track :t})))
  (is (= "Move Clip" (model/op-label {:op :move-clips :clip-ids #{:a} :start 2.0 :to-track :t}))
      "a start moves it, so it isn't only a change of track")
  (is (= "Trim Clip" (model/op-label {:op :trim-start})))
  (is (= "Delete Track" (model/op-label {:op :delete-tracks :track-ids #{:t}})))
  (is (= "Edit Loop" (model/op-label {:op :move-loop})))
  (is (= "Quantize Clip" (model/op-label {:op :quantize :clip-ids #{:a}})))
  (is (= "Quantize 3 Clips" (model/op-label {:op :quantize :clip-ids #{:a :b :c}})))
  (is (= "Record Quantization" (model/op-label {:op :quantize :clip-ids #{:a} :pass {:span [0.0 4.0]}})))
  (doseq [op model/op-types]
    (is (string? (model/op-label {:op op})))))

(deftest effect-ops-target-clips-tracks-and-folders-test
  (let [c (op-cue (clip :a 0.0 4.0 :t1))
        add (fn [cue target id] (model/apply-op cue (merge target {:op :add-effect :effect-id :scale
                                                                  :effect-instance-id id}) q))
        fx-ids (fn [effects] (mapv :id effects))]
    (testing "add to a clip, a track and a folder"
      (let [r (-> c (add {:clip-id :a} :e1) (add {:track-id :t1} :e2) (add {:track-id :f} :e3))]
        (is (= [:e1] (fx-ids (get-in (by-id r) [:a :effects]))))
        (is (= [:e2] (fx-ids (:effects (model/find-track (:tracks r) :t1)))))
        (is (= [:e3] (fx-ids (:effects (model/find-track (:tracks r) :f)))))
        (is (model/track-group? (model/find-track (:tracks r) :f)) "still a folder")
        (is (model/track-effects? (:tracks r)))
        (is (not (model/track-effects? (:tracks c))))))
    (let [r (-> c (add {:track-id :t2} :x) (add {:track-id :t2} :y) (add {:track-id :t2} :z))
          t2 #(:effects (model/find-track (:tracks %) :t2))
          op #(model/apply-op r (merge {:track-id :t2} %) q)]
      (testing "move"
        (is (= [:y :z :x] (fx-ids (t2 (op {:op :move-effect :effect-instance-id :x :to 2})))))
        (is (= [:z :x :y] (fx-ids (t2 (op {:op :move-effect :effect-instance-id :z :to 0})))))
        (is (= [:y :z :x] (fx-ids (t2 (op {:op :move-effect :effect-instance-id :x :to 99})))) "clamped"))
      (testing "enable and remove"
        (is (= [true false true] (mapv :enabled? (t2 (op {:op :set-effect-enabled :effect-instance-id :y :enabled? false})))))
        (is (= [:x :z] (fx-ids (t2 (op {:op :remove-effect :effect-instance-id :y}))))))
      (testing "an unknown target changes nothing"
        (is (= r (model/apply-op r {:op :add-effect :track-id :nope :effect-id :scale} q)))))))

(deftest add-effect-at-index-test
  (let [c (-> (op-cue (clip :a 0.0 4.0 :t1))
              (model/apply-op {:op :add-effect :clip-id :a :effect-id :scale :effect-instance-id :x} q)
              (model/apply-op {:op :add-effect :clip-id :a :effect-id :scale :effect-instance-id :y} q))
        add (fn [target index]
              (model/apply-op c (cond-> (merge target {:op :add-effect :effect-id :rotation :effect-instance-id :n})
                                  (some? index) (assoc :index index))
                              q))
        clip-fx #(mapv :id (get-in (by-id %) [:a :effects]))]
    (is (= [:n :x :y] (clip-fx (add {:clip-id :a} 0))))
    (is (= [:x :n :y] (clip-fx (add {:clip-id :a} 1))) "middle")
    (is (= [:x :y :n] (clip-fx (add {:clip-id :a} 99))) "past the end clamps")
    (is (= [:n :x :y] (clip-fx (add {:clip-id :a} -3))) "negative clamps")
    (is (= [:x :y :n] (clip-fx (add {:clip-id :a} nil))) "no index appends")
    (testing "on a folder"
      (let [f (-> c
                  (model/apply-op {:op :add-effect :track-id :f :effect-id :scale :effect-instance-id :fx1} q)
                  (model/apply-op {:op :add-effect :track-id :f :effect-id :scale :effect-instance-id :fx0 :index 0} q))]
        (is (= [:fx0 :fx1] (mapv :id (:effects (model/find-track (:tracks f) :f)))))
        (is (model/track-group? (model/find-track (:tracks f) :f)))))
    (is (= "Add Effect" (model/op-label {:op :add-effect :index 1})))))

(deftest anchor-ms-bad-value-test
  (doseq [[stored read] [[120 120.0] [nil 0.0] [##NaN 0.0] [##-Inf 0.0] ["x" 0.0]]]
    (is (= read (model/anchor-ms (cond-> {} (some? stored) (assoc :show/anchor-ms stored)))) (pr-str stored)))
  (is (= 10.0 (:show/anchor-ms (model/apply-op {:editor-type :timeline :show/anchor-ms ##NaN} {:op :nudge-alignment :ms 10})))
      "Nudge repairs a NaN anchor"))

(deftest nudge-alignment-keeps-slot-test
  (let [cue {:editor-type :timeline :items [] :tracks []
             :show/anchor-ms 120.0 :timeline/tc-start 3600.12}
        slot #(- (:timeline/tc-start %) (/ (:show/anchor-ms %) 1000.0))
        nudge #(model/apply-op %1 {:op :nudge-alignment :ms %2})]
    (testing "anchor and tc-start move together, so the slot stays"
      (let [c (nudge cue 10)]
        (is (== 130.0 (:show/anchor-ms c)))
        (is (< (Math/abs (- 3600.13 (:timeline/tc-start c))) 1e-9))
        (is (< (Math/abs (- 3600.0 (slot c))) 1e-9)))
      (let [c (nudge cue -50)]
        (is (== 70.0 (:show/anchor-ms c)))
        (is (< (Math/abs (- 3600.0 (slot c))) 1e-9))))
    (testing "clamped at an anchor of 0; tc-start moves by the same clamped amount"
      (let [c (nudge cue -500)]
        (is (== 0.0 (:show/anchor-ms c)))
        (is (< (Math/abs (- 3600.0 (:timeline/tc-start c))) 1e-9))))
    (testing "tc-start never goes below 0 either"
      (let [c (nudge {:editor-type :timeline :show/anchor-ms 900.0 :timeline/tc-start 0.2} -1000)]
        (is (== 700.0 (:show/anchor-ms c)))
        (is (< (Math/abs (:timeline/tc-start c)) 1e-9))))
    (testing "without a tc-start only the anchor moves, from a default of 0"
      (let [c (nudge {:editor-type :timeline :items []} 25)]
        (is (== 25.0 (:show/anchor-ms c)))
        (is (not (contains? c :timeline/tc-start)))))
    (testing "a tc-start that isn't a finite number is left as it is; the anchor still moves"
      (doseq [bad [##NaN ##Inf "3600"]]
        (let [c (nudge {:editor-type :timeline :items [] :show/anchor-ms 100.0 :timeline/tc-start bad} 25)]
          (is (== 125.0 (:show/anchor-ms c)) (pr-str bad))
          (is (= (pr-str bad) (pr-str (:timeline/tc-start c)))))))
    (testing "a nudge clamped to nothing is a no-op"
      (let [c {:editor-type :timeline :items []}]
        (is (identical? c (nudge c -10)))))
    (testing "normalize keeps the keys; label"
      (is (= 120.0 (:show/anchor-ms (model/normalize-timeline-cue (assoc cue :items [{:id :a}])))))
      (is (= {:title "Strobe"} (:show/track (model/normalize-timeline-cue (assoc cue :show/track {:title "Strobe"} :items [{:id :a}])))))
      (is (contains? model/op-types :nudge-alignment))
      (is (= "Nudge Alignment" (model/op-label {:op :nudge-alignment :ms 10}))))))

(deftest set-chase-accepts-djlink-test
  (testing "a show's sync is nil, :mtc or :djlink (rekordbox plan RK-8)"
    (let [cue (model/normalize-timeline-cue {:editor-type :timeline :items []})]
      (is (= :djlink (:timeline/chase (model/apply-op cue {:op :set-chase :source :djlink}))))
      (is (= :mtc (:timeline/chase (model/apply-op cue {:op :set-chase :source :mtc}))))
      (is (= :mtc (:timeline/chase (-> cue
                                       (model/apply-op {:op :set-chase :source :djlink})
                                       (model/apply-op {:op :set-chase :source :mtc}))))
          "CDJ to timecode")
      (is (not (contains? (model/apply-op (assoc cue :timeline/chase :djlink) {:op :set-chase :source nil})
                          :timeline/chase))
          "Off removes the key")
      (is (not (contains? (model/apply-op (assoc cue :timeline/chase :djlink) {:op :set-chase :source :osc})
                          :timeline/chase))
          "anything else is Off")
      (is (= "Set Sync" (model/op-label {:op :set-chase :source :djlink}))))))

(defn- quantize-cue
  [& extra]
  {:editor-type :timeline
   :tracks [{:id :t-hit :type :track :takes [{:id :k1 :name "Take 1" :spans [[8.0 16.0]]}]}
            {:id :t2 :type :track}]
   :items (into [{:id :v7 :type :group :track-id :t-hit :take-id :k1 :target :auto/left
                  :recorded {:role :hit :voice :hit :cell [2 0] :session :s1 :pass 1 :allow-audience? false}
                  :timeline/start 12.1 :timeline/duration 0.94
                  :items [{:id :n1 :type :preset :preset-id :circle :timeline/start 12.1 :timeline/duration 0.5}]}
                 {:id :p7 :type :press :role :hit :track-id :t-hit :take-id :k1 :recorded {:session :s1 :pass 1}
                  :timeline/start 12.1 :timeline/duration 0.39 :press {:src :input}}
                 {:id :v7c :type :group :track-id :t-hit :target :auto/left :take/source {:take-id :k1 :item-id :v7}
                  :recorded {:role :hit :voice :hit :cell [2 0] :session :s1 :pass 1 :allow-audience? false}
                  :timeline/start 12.1 :timeline/duration 0.94
                  :items [{:id :n1c :type :preset :preset-id :circle :timeline/start 12.1 :timeline/duration 0.5}]}
                 {:id :p7c :type :press :role :hit :track-id :t-hit :take/source {:take-id :k1 :item-id :p7}
                  :recorded {:session :s1 :pass 1} :timeline/start 12.1 :timeline/duration 0.39 :press {:src :input}}
                 {:id :m1 :type :preset :preset-id :circle :track-id :t2 :timeline/start 3.9 :timeline/duration 4.0
                  :timeline/offset 2.0}]
                extra)})

(defn- quantized [cue op]
  (model/apply-op cue (merge {:op :quantize :amount 1.0} op) q))

(defn- starts [cue] (into {} (map (juxt :id :timeline/start)) (:items cue)))

(deftest quantize-moves-groups-test
  (let [moved (fn [cue ids] (set (keep (fn [[id s]] (when (not= s (get (starts cue) id)) id))
                                       (starts (quantized cue {:clip-ids ids :grid 0.25 :starts? true})))))]
    (is (= #{:v7c :p7c} (moved (quantize-cue) #{:v7c})) "same track, main lane, start, role, session and pass")
    (is (= #{:p7 :v7} (moved (quantize-cue) #{:p7})) "both on lane :k1; the main-lane copies don't move")
    (is (= #{:m1} (moved (quantize-cue) #{:m1})) "it moves alone: it has no role")
    (is (= #{:m1} (model/with-partners (:items (quantize-cue)) #{:m1})))
    (let [c (assoc-in (quantize-cue) [:items 3 :timeline/start] 12.2)]
      (is (= #{:v7c} (moved c #{:v7c})) "their starts differ"))
    (let [accent {:id :pa :type :press :role :accent :track-id :t-hit :recorded {:session :s1 :pass 1}
                  :timeline/start 12.1 :timeline/duration 0.2 :press {:src :input}}]
      (is (not (contains? (moved (quantize-cue accent) #{:v7c}) :pa)) "another role"))
    (let [p9c {:id :p9c :type :press :role :hit :track-id :t-hit :recorded {:session :s1 :pass 2}
               :timeline/start 12.1 :timeline/duration 0.2 :press {:src :input}}]
      (is (= #{:v7c :p7c} (moved (quantize-cue p9c) #{:v7c})) "another pass"))
    (let [b2 {:id :b2 :type :group :track-id :t2 :recorded {:role :vibe :voice :bed :session :s1 :pass 1}
              :timeline/start 10.2 :timeline/duration 4.0 :items []}
          c1 {:id :c1 :type :press :role :vibe :track-id :t2 :recorded {:session :s1 :pass 1}
              :timeline/start 10.2 :timeline/duration 0.1 :press {:src :input}}
          r (starts (quantized (quantize-cue b2 c1) {:clip-ids #{:b2} :grid 0.25 :starts? true}))]
      (is (= [10.25 10.25] [(:b2 r) (:c1 r)]) "a bed clip's role is its VIBE change's"))))

(deftest quantize-op-examples-test
  (testing "a main-lane copy moves with its press; its length, target and source kept"
    (let [r (by-id (quantized (quantize-cue) {:clip-ids #{:v7c} :grid 0.25 :starts? true}))]
      (is (= [12.0 0.94] [(get-in r [:v7c :timeline/start]) (get-in r [:v7c :timeline/duration])]))
      (is (= 12.0 (get-in r [:v7c :items 0 :timeline/start])))
      (is (= [:auto/left {:take-id :k1 :item-id :v7}] [(get-in r [:v7c :target]) (get-in r [:v7c :take/source])]))
      (is (= [12.0 0.39] [(get-in r [:p7c :timeline/start]) (get-in r [:p7c :timeline/duration])]))
      (is (= (select-keys (by-id (quantize-cue)) [:v7 :p7 :m1]) (select-keys r [:v7 :p7 :m1]))
          "the rest doesn't change")))
  (testing "a lane item and a main-lane one each bring their own lane's partner"
    (is (= [12.0 12.0 12.0 12.0]
           ((juxt :v7 :p7 :v7c :p7c) (starts (quantized (quantize-cue) {:clip-ids #{:v7 :p7c} :grid 0.25 :starts? true}))))))
  (testing "a hand-made clip, its offset kept"
    (let [m1 (:m1 (by-id (quantized (quantize-cue) {:clip-ids #{:m1} :grid 4.0 :starts? true})))]
      (is (= [4.0 4.0 2.0] [(:timeline/start m1) (:timeline/duration m1) (:timeline/offset m1)]))))
  (testing "a negative offset: the edge quantized is where the content starts"
    (let [c (update-in (quantize-cue) [:items 4] assoc :timeline/start 2.4 :timeline/duration 5.5 :timeline/offset -1.6)]
      (is (identical? c (quantized c {:clip-ids #{:m1} :grid 1.0 :starts? true})))))
  (testing "amount 0.5, both edges"
    (let [m1 (:m1 (by-id (quantized (quantize-cue) {:clip-ids #{:m1} :grid 1.0 :amount 0.5 :starts? true :ends? true})))]
      (is (< (Math/abs (- 3.95 (:timeline/start m1))) 1e-9))
      (is (< (Math/abs (- 7.95 (+ (:timeline/start m1) (:timeline/duration m1)))) 1e-9))))
  (testing "two clips that meet on one line both stay"
    (let [r (quantized (quantize-cue (clip :m2 4.05 1.0 :t2)) {:clip-ids #{:m1 :m2} :grid 1.0 :starts? true})]
      (is (= [4.0 4.0] ((juxt :m1 :m2) (starts r))))
      (is (= 6 (count (:items r))))))
  (testing "End: each item of the group gets its own end"
    (let [r (by-id (quantized (quantize-cue) {:clip-ids #{:p7c} :grid 0.25 :ends? true}))]
      (is (= 12.1 (get-in r [:p7c :timeline/start])))
      (is (< (Math/abs (- 12.5 (model/clip-end (:p7c r)))) 1e-9))
      (is (< (Math/abs (- 13.0 (model/clip-end (:v7c r)))) 1e-9))))
  (testing "a recorded BLACKOUT quantizes like a clip, in no group"
    (let [bk {:id :bk :type :blackout :track-id :t-hit :timeline/start 12.1 :timeline/duration 2.0
              :recorded {:session :s1 :pass 1}}
          r (by-id (quantized (quantize-cue bk) {:clip-ids #{:bk} :grid 0.25 :starts? true :ends? true}))]
      (is (= 12.0 (get-in r [:bk :timeline/start])))
      (is (< (Math/abs (- 14.0 (model/clip-end (:bk r)))) 1e-9))
      (is (= 12.1 (get-in r [:v7c :timeline/start])))
      (is (= 12.1 (get-in (by-id (quantized (quantize-cue bk) {:clip-ids #{:v7c} :grid 0.25 :starts? true})) [:bk :timeline/start])))))
  (testing "what changes nothing"
    (let [a1 {:id :a1 :type :automation :name "Intensity" :slot :slider-1 :points [[0.0 1.0] [4.0 0.5]]
              :track-id :t2 :timeline/start 3.9 :timeline/duration 4.0}
          c (quantize-cue a1)
          once (quantized (quantize-cue) {:clip-ids #{:v7c} :grid 0.25 :starts? true})]
      (doseq [op [{:clip-ids #{:a1} :grid 0.25 :starts? true :ends? true}
                  {:clip-ids #{:zz} :grid 0.25 :starts? true}
                  {:clip-ids #{:n1} :grid 0.25 :starts? true}
                  {:clip-ids #{:v7c} :grid 0 :starts? true}
                  {:clip-ids #{:v7c} :grid -1.0 :starts? true}
                  {:clip-ids #{:v7c} :grid 0.25}
                  {:clip-ids #{:v7c} :grid 0.25 :amount 0.0 :starts? true :ends? true}
                  {:clip-ids #{:v7c} :grid 0.25 :starts? true :pass {:span [16.0 8.0]}}]]
        (is (identical? c (quantized c op)) (pr-str op)))
      (is (identical? once (quantized once {:clip-ids #{:v7c} :grid 0.25 :starts? true})) "a second run"))))

(deftest quantize-never-moves-automation-test
  (testing "04 §7.8, C-2: an :automation item has no group and Quantize never moves it, selected or not"
    (let [a1 {:id :a1 :type :automation :name "Intensity" :slot :slider-1 :points [[0.0 1.0] [4.0 0.5]]
              :track-id :t2 :recorded {:session :s1 :pass 1} :timeline/start 12.1 :timeline/duration 3.9}
          c (quantize-cue a1)
          a1-in #(some (fn [i] (when (= :a1 (:id i)) i)) (:items %))]
      (is (not (contains? (model/with-partners (:items c) #{:p7c} (:tracks c)) :a1)) "no group, though it starts with :p7c in its pass")
      (doseq [ids [#{:a1} #{:a1 :v7c :m1} #{:v7c} #{:m1}]
              amount [1.0 0.5]
              pass [nil {:span [0.0 16.0]}]
              :let [op (cond-> {:clip-ids ids :grid 0.25 :amount amount :starts? true :ends? true}
                         pass (assoc :pass pass))]]
        (is (= (a1-in c) (a1-in (quantized c op))) (pr-str op))))))

(deftest quantize-op-pass-test
  (let [item (fn [id type start len & kvs]
               (merge (cond-> {:id id :type type :track-id :t-hit :take-id :k1
                               :recorded {:session :rec-1 :pass 1}
                               :timeline/start start :timeline/duration len}
                        (= :press type) (assoc :role :hit :press {:src :input})
                        (= :group type) (assoc :items [] :recorded {:role :hit :voice :hit :session :rec-1 :pass 1}))
                      (apply hash-map kvs)))
        lane [(item :p1 :press 3.92 0.30) (item :v1 :group 3.92 0.94)
              (item :p2 :press 15.90 0.20) (item :v2 :group 15.90 0.10)]
        copies (mapv #(-> % (dissoc :take-id) (assoc :id (keyword (str (name (:id %)) "c"))
                                                    :take/source {:take-id :k1 :item-id (:id %)}))
                     lane)
        cue {:editor-type :timeline
             :tracks [{:id :t-hit :type :track :takes [{:id :k1 :name "Take 1" :spans [[0.0 16.0]]}]}]
             :items (into lane copies)}
        r (model/apply-op cue {:op :quantize :clip-ids #{:p1 :v1 :p2 :v2 :p1c :v1c :p2c :v2c} :grid 0.25
                               :amount 1.0 :starts? true :ends? false :pass {:span [0.0 16.0] :loop? true}} q)
        by (by-id r)]
    (is (= {:p1 4.0 :v1 4.0 :p2 0.0 :v2 0.0 :p1c 4.0 :v1c 4.0 :p2c 0.0 :v2c 0.0} (starts r)))
    (is (= (mapv :timeline/duration (:items cue)) (mapv :timeline/duration (:items r))) "durations the same doubles")
    (is (= "Record Quantization" (model/op-label {:op :quantize :clip-ids #{:p1} :pass {:span [0.0 16.0]}})))
    (is (= 0.94 (get-in by [:v1 :timeline/duration])))))

(defn- quantize-fuzz-cue
  [^Random rnd]
  (let [beat #(* 0.01 (.nextInt rnd 3200))
        pairs (for [i (range (+ 2 (.nextInt rnd 6)))
                    :let [pass (inc (.nextInt rnd 2))
                          lane (if (.nextBoolean rnd) :k1 :k2)
                          start (beat)
                          role (if (.nextBoolean rnd) :hit :accent)
                          rec {:session :s1 :pass pass}]
                    [lane? [pid cid]] [[true [(keyword (str "p" i)) (keyword (str "v" i))]]
                                       [false [(keyword (str "p" i "c")) (keyword (str "v" i "c"))]]]]
                [(cond-> {:id pid :type :press :role role :track-id :t1 :recorded rec
                          :timeline/start start :timeline/duration 0.3 :press {:src :input}}
                   lane? (assoc :take-id lane))
                 (cond-> {:id cid :type :group :track-id :t1 :recorded (assoc rec :role role :voice role)
                          :timeline/start start :timeline/duration (+ 0.1 (* 0.01 (.nextInt rnd 300)))
                          :items [{:id (keyword (str (name cid) "n")) :type :preset :preset-id :circle
                                   :timeline/start start :timeline/duration 0.5}]}
                   lane? (assoc :take-id lane))])]
    {:editor-type :timeline
     :tracks [{:id :t1 :type :track :takes [{:id :k1 :name "Take 1"} {:id :k2 :name "Take 2"}]}
              {:id :t2 :type :track}]
     :items (-> (vec (apply concat pairs))
                (conj {:id :bk :type :blackout :track-id :t1 :timeline/start (beat) :timeline/duration 1.0
                       :recorded {:session :s1 :pass 1}}
                      {:id :a1 :type :automation :track-id :t2 :timeline/start (beat) :timeline/duration 4.0
                       :points [[0.0 1.0]]}
                      (clip :m1 (beat) 2.0 :t2)
                      (clip :m2 (beat) 1.5 :t2)))}))

(defn- quantize-item-problems
  [cue op]
  (let [cue' (model/apply-op cue op q)
        before (:items cue)
        after (:items cue')
        partners (model/with-partners before (:clip-ids op))
        timing #{:timeline/start :timeline/duration}
        strip (fn [item] (-> (apply dissoc item timing)
                             (update :items (fn [xs] (mapv #(dissoc % :timeline/start) xs)))))
        group (fn [items] (group-by (juxt :track-id :take-id :timeline/start
                                          #(or (:role %) (get-in % [:recorded :role]))
                                          #(get-in % [:recorded :pass]))
                                    (filter #(or (:role %) (get-in % [:recorded :role])) items)))]
    (cond-> []
      (not= (mapv :id before) (mapv :id after)) (conj "2: items added, removed or reordered")
      (not= (mapv strip before) (mapv strip after)) (conj "1: only timing changes")
      (some #(< (double (:timeline/duration %)) (- model/min-clip-length 1e-12)) after) (conj "3: a duration under min-clip-length")
      (some (fn [[b a]] (and (not (contains? partners (:id b))) (not= b a))) (map vector before after))
      (conj "8: an item outside the given ids and their groups changed")
      (some (fn [[b a]] (and (= :automation (:type b)) (not= b a))) (map vector before after))
      (conj "8: an automation item moved")
      (some (fn [[_ members]]
              (let [ids (set (map :id members))
                    starts' (set (keep #(when (ids (:id %)) (:timeline/start %)) after))]
                (and (some partners ids) (< 1 (count starts')))))
            (group before))
      (conj "7: a group that started together no longer does"))))

(deftest quantize-changes-only-timing-test
  (doseq [seed (walk/seeds "QUANTIZE_FUZZ" [1 2 3])]
    (let [rnd (Random. (long seed))]
      (dotimes [_ 200]
        (let [cue (quantize-fuzz-cue rnd)
              ids (vec (map :id (:items cue)))
              op {:op :quantize
                  :clip-ids (set (repeatedly (inc (.nextInt rnd 3)) #(nth ids (.nextInt rnd (count ids)))))
                  :grid (double (:beats (nth quantize/grid-choices (.nextInt rnd (count quantize/grid-choices)))))
                  :amount (if (.nextBoolean rnd) 1.0 (.nextDouble rnd))
                  :starts? (.nextBoolean rnd) :ends? (.nextBoolean rnd)}
              problems (quantize-item-problems cue op)]
          (when (seq problems)
            (let [{small :steps} (walk/shrink (:items cue)
                                              (fn [items] (when (seq (quantize-item-problems (assoc cue :items items) op))
                                                            {:items items})))]
              (is (empty? problems)
                  (str "QUANTIZE_FUZZ_SEED=" seed " " (pr-str op) ": " problems " items " (pr-str small))))))))))

(deftest trim-start-keeps-content-in-place-test
  (let [trim (fn [item to] (let [r (model/trim-start item to nil)]
                             [(:timeline/start r) (model/clip-end r) (:timeline/offset r)]))
        c {:id :c :timeline/start 1.0 :timeline/duration 4.0}]
    (testing "§8.5"
      (is (= [2.0 5.0 1.0] (trim c 2.0)) "the content stays in place")
      (is (= [0.5 5.0 0.5] (trim (assoc c :timeline/offset 1.0) 0.5)))
      (is (= [0.0 5.0 nil] (trim (assoc c :timeline/offset 1.0) 0.0)) "offset removed at 0")
      (is (= [3.0 5.0 nil] (trim {:id :c :timeline/start 2.0 :timeline/duration 3.0 :timeline/offset -1.0} 3.0))))
    (testing "the origin never moves while the start is free"
      (doseq [to (range 0.0 4.9 0.13)]
        (let [r (model/trim-start (assoc c :timeline/offset 0.25) to nil)]
          (is (< (Math/abs (- 0.75 (- (:timeline/start r) (or (:timeline/offset r) 0.0)))) 1e-9) (str to)))))))

(deftest trim-before-content-keeps-it-in-place-test
  (let [trim (fn [item to] (let [r (model/trim-start item to nil)]
                             [(:timeline/start r) (:timeline/duration r) (:timeline/offset r)]))
        c {:id :c :timeline/start 1.0 :timeline/duration 4.0}]
    (is (= [0.0 5.0 -1.0] (trim c 0.0)) "the content still starts at 1")
    (is (= [0.0 5.0 -0.5] (trim (assoc c :timeline/offset 0.5) -3.0)) "the start stops at 0, the content stays at 0.5")
    (is (= [4.0 1.0 1.0] (trim {:id :c :timeline/start 2.0 :timeline/duration 3.0 :timeline/offset -1.0} 4.0))
        "dragged back, as a split leaves its second half")
    (let [g {:id :g :type :group :timeline/start 2.0 :timeline/duration 6.0
             :items [{:id :c1 :timeline/start 3.0 :timeline/duration 1.0}]}
          r (model/trim-start g 1.0 nil)]
      (is (= [1.0 7.0 -1.0] ((juxt :timeline/start :timeline/duration :timeline/offset) r)))
      (is (= (:items g) (:items r)) "its children's windows as they were"))
    (testing "an FX item and a blackout: the edge just moves"
      (is (= [2.0 6.0 -2.0] (trim {:id :f :type :fx :timeline/start 4.0 :timeline/duration 4.0} 2.0)))
      (is (= [2.0 6.0 -2.0] (trim {:id :b :type :blackout :timeline/start 4.0 :timeline/duration 4.0} 2.0))))
    (testing "the op, as the editor sends it"
      (let [cue (op-cue (clip :a 1.0 4.0 :t1))
            a (first (:items (model/apply-op cue {:op :trim-start :clip-id :a :to 0.0} q)))]
        (is (= [0.0 5.0 -1.0] ((juxt :timeline/start :timeline/duration :timeline/offset) a)))))
    (testing "loops keep only start and length"
      (is (= {:enabled? true :start 0.0 :duration 5.0} (model/trim-loop-start {:enabled? true :start 1.0 :duration 4.0} 0.0 nil))))))

(deftest automation-trim-keeps-its-curve-test
  (let [trim (fn [item to] (let [r (model/trim-start item to nil)]
                             [(:timeline/start r) (model/clip-end r) (:timeline/offset r)]))
        a {:id :a :type :automation :slot :slider-1 :points [[0.0 1.0] [4.0 0.0]]
           :timeline/start 4.0 :timeline/duration 12.0}]
    (is (= [6.0 16.0 2.0] (trim a 6.0)))
    (is (= [4.0 16.0 nil] (trim a 2.0)) "its start stops at its curve's own beat 0")
    (is (= [4.0 16.0 nil] (trim (assoc a :timeline/start 6.0 :timeline/duration 10.0 :timeline/offset 2.0) 3.0))
        "offset removed")
    (is (= (:points a) (:points (model/trim-start a 9.0 nil))) "the curve itself never changes")))

(deftest content-end-counts-take-spans-test
  (let [cue (op-cue (clip :a 0.0 2.0 :t1))]
    (is (= 2.0 (model/content-end cue)) "the main lane, as before")
    (is (= 16.0 (model/content-end (assoc-in cue [:tracks 0 :items 0 :takes] [{:id :k1 :spans [[0.0 16.0]]}]))))
    (is (= 2.0 (model/content-end (assoc-in cue [:tracks 0 :items 0 :takes] [{:id :k1 :spans [[0.0 1.0]]}]))))
    (is (= 24.0 (model/effective-length (assoc-in cue [:tracks 1 :takes] [{:id :k :spans [[0.0 8.0] [16.0 24.0]]}]))))
    (is (= 4.0 (model/effective-length (-> cue
                                           (assoc-in [:tracks 1 :takes] [{:id :k :spans [[0.0 8.0]]}])
                                           (assoc :timeline/length 4.0))))
        "a set length wins")
    (is (= 0.0 (model/content-end {:editor-type :timeline :items [] :tracks []})))
    (doseq [bad [##NaN ##Inf "8"]]
      (is (= 2.0 (model/content-end (assoc-in cue [:tracks 1 :takes] [{:id :k :spans [[0.0 bad]]}])))
          (str "a span end of " (pr-str bad) " from a file that skipped normalize ends nothing")))))

(deftest loop-fits-a-recorded-span-test
  (let [cue (model/normalize-timeline-cue
             {:editor-type :timeline :tracks [{:id :t :type :track :takes [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}]}]
              :items [] :loop {:enabled? true :start 0.0 :duration 8.0}})]
    (is (= 8.0 (model/effective-length cue)) "an empty show whose first pass was [0 8) with no presses")
    (is (identical? cue (model/loop-inside nil cue)) "its switched-on loop keeps fitting")))

(def ^:private take-tracks
  [{:id :t :type :track} {:id :u :type :track} {:id :f :type :group :items [{:id :w :type :track}]}])

(defn- tcue [& items] {:editor-type :timeline :tracks take-tracks :items (vec items)})

(defn- c [id s e & kvs]
  (merge {:id id :type :preset :preset-id :circle :track-id :t :target :auto/left
          :timeline/start s :timeline/duration (- e s)}
         (apply hash-map kvs)))

(defn- prs [id s e & kvs]
  (merge {:id id :type :press :role :hit :track-id :t :timeline/start s :timeline/duration (- e s)
          :press {:src :input}}
         (apply hash-map kvs)))

(defn- win
  [item]
  (let [r #(/ (Math/round (* 1e9 (double %))) 1e9)]
    [(r (:timeline/start item)) (r (+ (:timeline/start item) (:timeline/duration item)))
     (some-> (:timeline/offset item) r)]))

(defn- t-takes [cue] (:takes (model/find-track (:tracks cue) :t)))
(defn- take-names [cue] (mapv :name (t-takes cue)))
(defn- take-id-named [cue n] (some #(when (= n (:name %)) (:id %)) (t-takes cue)))
(defn- on-lane [cue k] (filterv #(and (= :t (:track-id %)) (= k (:take-id %))) (:items cue)))
(defn- main-of [cue] (filterv #(and (= :t (:track-id %)) (nil? (:take-id %))) (:items cue)))
(defn- source-of [item] (some-> (:take/source item) ((juxt :take-id :item-id))))
(defn- item-by [cue id] (some #(when (= id (:id %)) %) (:items cue)))

(defn- record
  ([cue k span items] (record cue k span items nil))
  ([cue k span items extra]
   (model/apply-op cue {:op :add-take :track-id :t :take (merge {:id k :span span :items items} extra)})))

(def ^:private row-1
  (record (tcue) :k1 [0.0 8.0] [(c :v1 1.0 2.0) (prs :p1 1.0 1.25)]))

(deftest clip-to-examples-test
  (testing "§8.3"
    (let [cc (c :c 2.0 6.0)]
      (is (identical? cc (model/clip-to cc 0.0 8.0)))
      (is (= [3.0 5.0 1.0] (win (model/clip-to cc 3.0 5.0))))
      (is (= [4.0 6.0 2.5] (win (model/clip-to (assoc cc :timeline/offset 0.5) 4.0 8.0))))
      (is (= [4.0 6.0 1.0] (win (model/clip-to (assoc cc :timeline/offset -1.0) 4.0 8.0))))
      (is (= [2.0 3.0 -1.0] (win (model/clip-to (assoc cc :timeline/offset -1.0) 0.0 3.0))) "which draws nothing")
      (is (nil? (model/clip-to cc 6.0 8.0)))
      (is (nil? (model/clip-to cc 5.97 8.0)) "0.03 left")
      (is (= :c (:id (model/clip-to cc 3.0 5.0))) "the piece keeps the id"))
    (let [p (prs :p 3.0 3.4)]
      (is (identical? p (model/clip-to p 0.0 3.2)) "a mark whole")
      (is (nil? (model/clip-to p 3.2 8.0))))
    (let [g {:id :g :type :group :timeline/start 0.0 :timeline/duration 8.0
             :items [{:id :c1 :timeline/start 1.0 :timeline/duration 1.0}]}
          r (model/clip-to g 4.0 8.0)]
      (is (= [4.0 8.0 4.0] (win r)))
      (is (= (:items g) (:items r)) "children unchanged"))
    (let [a {:id :a :type :automation :slot :slider-1 :points [[0.0 1.0] [8.0 0.0]] :timeline/start 0.0 :timeline/duration 16.0}
          f {:id :f :type :fx :effects [{:id :e :effect-id :scale}] :fx/cell [4 1] :fx/beat-offset 3.0
             :timeline/start 0.0 :timeline/duration 16.0}]
      (is (= [4.0 8.0 4.0] (win (model/clip-to a 4.0 8.0))))
      (is (= (:points a) (:points (model/clip-to a 4.0 8.0))))
      (is (= (dissoc f :timeline/start :timeline/duration) (dissoc (model/clip-to f 4.0 8.0) :timeline/start :timeline/duration :timeline/offset))))
    (let [b {:id :b :type :blackout :timeline/start 12.0 :timeline/duration 4.0 :recorded {:session :s :pass 1}}]
      (is (= [12.0 14.0 nil] (win (model/clip-to b 0.0 14.0))))
      (is (= [13.0 14.0 1.0] (win (model/clip-to b 13.0 14.0))))
      (is (= {:session :s :pass 1} (:recorded (model/clip-to b 13.0 14.0)))))))

(deftest split-clips-examples-test
  (let [split (fn [item at] (let [r (model/apply-op (tcue item) {:op :split-clips :clip-ids #{(:id item)} :at at :snap? false} q)]
                              (:items r)))]
    (testing "§8.3"
      (let [[l r :as halves] (split (c :c 0.0 8.0) 3.0)]
        (is (= 2 (count halves)))
        (is (= [[0.0 3.0 nil] [3.0 8.0 3.0]] (mapv win halves)))
        (is (= :c (:id l)))
        (is (uuid? (:id r)) "the second half's id is fresh"))
      (is (= [[2.0 4.0 1.0] [4.0 6.0 3.0]] (mapv win (split (c :c 2.0 6.0 :timeline/offset 1.0) 4.0))))
      (is (= [[2.0 4.0 -1.0] [4.0 6.0 1.0]] (mapv win (split (c :c 2.0 6.0 :timeline/offset -1.0) 4.0))))
      (doseq [at [0.0 8.0 7.97 9.0]]
        (let [cue (tcue (c :c 0.0 8.0))]
          (is (identical? cue (model/apply-op cue {:op :split-clips :clip-ids #{:c} :at at :snap? false} q)) (str at))))
      (let [cue (tcue (prs :p 3.0 3.4))]
        (is (identical? cue (model/apply-op cue {:op :split-clips :clip-ids #{:p} :at 3.2 :snap? false} q)) "a press"))
      (let [lane (record (tcue) :k1 [0.0 8.0] [(c :v1 0.0 8.0)])
            v1c (first (filter #(= [:k1 :v1] (source-of %)) (:items lane)))
            r (model/apply-op lane {:op :split-clips :clip-ids #{:v1 (:id v1c)} :at 4.0 :snap? false} q)]
        (is (= [[0.0 4.0 nil] [4.0 8.0 4.0]] (mapv win (on-lane r :k1))) "both halves keep :take-id")
        (is (= [[0.0 4.0 nil] [4.0 8.0 4.0]] (mapv win (filter #(= [:k1 :v1] (source-of %)) (:items r))))
            "both halves keep the source")))
    (testing "the editor sends the cursor, snapped unless :snap? false"
      (is (= [[0.0 3.0 nil] [3.0 8.0 3.0]]
             (mapv win (:items (model/apply-op (tcue (c :c 0.0 8.0)) {:op :split-clips :clip-ids #{:c} :at 3.1} q))))))))

(deftest backed-examples-test
  (let [v1c-of (fn [cue] (first (filter #(= [:k1 :v1] (source-of %)) (:items cue))))
        backed? (fn [cue] (model/backed? (:items cue) (v1c-of cue)))
        update-v1c (fn [cue f] (update cue :items (fn [xs] (mapv #(if (= [:k1 :v1] (source-of %)) (f %) %) xs))))
        id (:id (v1c-of row-1))
        op #(model/apply-op %1 %2 q)]
    (is (backed? row-1) "as add-take makes it")
    (is (backed? (op row-1 {:op :trim-end :clip-id id :to 1.5})) "shortened at its end")
    (is (backed? (op row-1 {:op :trim-start :clip-id id :to 1.5})) "shortened at its start")
    (is (not (backed? (op row-1 {:op :move-clips :clip-ids #{id} :delta 0.25}))) "moved")
    (is (not (backed? (op row-1 {:op :quantize :clip-ids #{id} :grid 4.0 :amount 1.0 :starts? true}))) "quantized")
    (let [dup (op row-1 {:op :duplicate-clips :clip-ids #{id}})
          copy (last (:items dup))]
      (is (= [:k1 :v1] (source-of copy)) "a duplicate keeps the source (P-10)")
      (is (not (model/backed? (:items dup) copy)) "but isn't backed where it lands"))
    (is (not (backed? (op row-1 {:op :trim-end :clip-id id :to 3.0}))) "extended past its source")
    (is (not (backed? (op row-1 {:op :add-effect :clip-id id :effect-id :scale :effect-instance-id :e}))) "an effect added")
    (is (not (backed? (op row-1 {:op :move-clips :clip-ids #{:v1} :delta 0.5}))) "its source moved")
    (is (not (backed? (op row-1 {:op :delete-clips :clip-ids #{:v1}}))) "its source went")
    (is (not (backed? (update-v1c row-1 #(assoc % :timeline/offset 1e-6)))) "an origin 1e-6 off")
    (is (backed? (update-v1c row-1 #(assoc % :timeline/offset 1e-12))) "within 1e-9")
    (testing "as a comp and a split make it"
      (let [comped (model/apply-op row-1 {:op :comp :track-id :t :take-id :k1 :start 1.5 :end 8.0} q)]
        (is (backed? comped)))
      (let [split (op row-1 {:op :split-clips :clip-ids #{id} :at 1.5 :snap? false})
            halves (filter #(= [:k1 :v1] (source-of %)) (:items split))]
        (is (= 2 (count halves)))
        (is (every? #(model/backed? (:items split) %) halves))))
    (is (not (model/backed? (:items row-1) (c :m 0.0 1.0))) "a hand-made clip")))

(deftest add-take-examples-test
  (testing "§8.2 row 1"
    (is (= [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}] (t-takes row-1)))
    (is (= [:v1 :p1] (mapv :id (on-lane row-1 :k1))))
    (is (= #{[:k1 :v1] [:k1 :p1]} (set (map source-of (main-of row-1)))))
    (is (every? #(not (#{:v1 :p1} (:id %))) (main-of row-1)) "every copy has a fresh id"))
  (let [row-2 (record row-1 :k2 [0.0 8.0] [(c :v2 3.0 4.0)])]
    (testing "row 2"
      (is (= ["Take 1" "Take 2"] (take-names row-2)) "no Kept take: v1c and p1c were backed")
      (is (= [[:k2 :v2]] (mapv source-of (main-of row-2))))
      (is (= (on-lane row-1 :k1) (on-lane row-2 :k1)) "k1 unchanged")
      (is (= [:v2] (mapv :id (on-lane row-2 :k2))) "v2 on k2"))
    (testing "row 3"
      (let [row-3 (record row-2 :k3 [0.0 8.0] [(c :v3 5.0 6.0)] {:mode :overdub})
            k3 (on-lane row-3 :k3)
            v2' (first (filter #(= [3.0 4.0 nil] (win %)) k3))]
        (is (= ["Take 1" "Take 2" "Take 3"] (take-names row-3)))
        (is (= 2 (count k3)))
        (is (and v2' (nil? (:take/source v2')) (not= :v2 (:id v2'))) "a copy of v2c, no source")
        (is (some #(= :v3 (:id %)) k3))
        (is (= #{[:k3 (:id v2')] [:k3 :v3]} (set (map source-of (main-of row-3)))))
        (is (not-any? #(= [:k2 :v2] (source-of %)) (main-of row-3)) "v2c left the main lane")
        (is (= [:v2] (mapv :id (on-lane row-3 :k2))) "v2 still on k2"))))
  (testing "row 4"
    (let [r (record (tcue (c :m1 6.0 10.0)) :k1 [0.0 8.0] [])
          kept (take-id-named r "Kept 1")]
      (is (= ["Kept 1" "Take 1"] (take-names r)) "Kept 1 just above k1")
      (is (= [[6.0 8.0 nil]] (mapv win (on-lane r kept))))
      (is (= [[0.0 8.0]] (:spans (first (t-takes r)))))
      (is (= [[:m1 [8.0 10.0 2.0]]] (mapv (juxt :id win) (main-of r))))
      (is (empty? (on-lane r :k1)))
      (is (= ["Kept 1" "Take 1" "Take 2"] (take-names (record r :k2 [0.0 8.0] []))) "a second replace keeps nothing")
      (let [comped (model/apply-op r {:op :comp :track-id :t :take-id kept} q)]
        (is (= 2 (count (t-takes comped))))
        (is (= ["Kept 1" "Take 1" "Take 2"] (take-names (record comped :k2 [0.0 8.0] [])))
            "Kept 1 comped back: its copy is backed"))))
  (testing "rows 5-7"
    (let [r (record (tcue (c :m2 12.0 20.0)) :k1 [16.0 24.0] [])]
      (is (= [[16.0 20.0 4.0]] (mapv win (on-lane r (take-id-named r "Kept 1")))))
      (is (= [[12.0 16.0 nil]] (mapv win (main-of r)))))
    (let [r (record (tcue (c :m3 0.0 32.0)) :k1 [8.0 16.0] [(c :v4 9.0 10.0)])
          main (main-of r)]
      (is (= [[8.0 16.0 8.0]] (mapv win (on-lane r (take-id-named r "Kept 1")))))
      (is (= [[:m3 [0.0 8.0 nil]]] (mapv (juxt :id win) (filter #(= :m3 (:id %)) main))))
      (is (some #(= [16.0 32.0 16.0] (win %)) main))
      (is (some #(= [:k1 :v4] (source-of %)) main)))
    (let [c1 #uuid "00000000-0000-4000-8000-0000000000d1"
          c2 #uuid "00000000-0000-4000-8000-0000000000d2"
          g {:id :g :type :group :track-id :t :timeline/start 0.0 :timeline/duration 8.0
             :items [{:id c1 :type :preset :preset-id :circle :timeline/start 1.0 :timeline/duration 1.0}
                     {:id c2 :type :preset :preset-id :circle :timeline/start 5.0 :timeline/duration 2.0}]}
          r (record (tcue g) :k1 [4.0 6.0] [])
          [g-left g-right] (main-of r)]
      (is (= [[4.0 6.0 4.0]] (mapv win (on-lane r (take-id-named r "Kept 1")))))
      (is (= [:g [0.0 4.0 nil]] ((juxt :id win) g-left)))
      (is (= (:items g) (:items g-left)) "children unchanged")
      (is (= [6.0 8.0 6.0] (win g-right)))
      (is (= (mapv win (:items g)) (mapv win (:items g-right))) "the children's windows")
      (is (not-any? #{c1 c2} (map :id (:items g-right))) "fresh ids")))
  (testing "row 8"
    (let [r (record (tcue) :k1 [8.0 16.0] [(c :v5 7.5 8.5) (prs :p5 7.9 8.0)])]
      (is (= [[:v5 [8.0 8.5 0.5]]] (mapv (juxt :id win) (on-lane r :k1))) "p5 dropped: it starts before 8")
      (is (= [[8.0 8.5 0.5]] (mapv win (main-of r))))))
  (testing "row 9"
    (let [cue (assoc-in (tcue) [:tracks 0 :takes] [{:id :k1 :name "Mine" :spans [[0.0 8.0]] :recorded {:pass 1}}])
          r (record cue :k1 [16.0 24.0] [(c :v6 17.0 18.0)])]
      (is (= [{:id :k1 :name "Mine" :spans [[0.0 8.0] [16.0 24.0]] :recorded {:pass 1}}] (t-takes r)))
      (is (= [:v6] (mapv :id (on-lane r :k1))))
      (is (= [[:k1 :v6]] (mapv source-of (main-of r))))))
  (testing "row 10"
    (let [r (record (tcue (c :m4 7.98 8.5)) :k1 [8.0 16.0] [])
          [kept] (on-lane r (take-id-named r "Kept 1"))]
      (is (= [8.0 8.5] (subvec (win kept) 0 2)))
      (is (< (Math/abs (- 0.02 (:timeline/offset kept))) 1e-9))
      (is (empty? (main-of r)) "0.02 beats would be left before 8")))
  (testing "row 11"
    (let [r (record (tcue (c :m5 2.0 3.0) (c :m6 2.0 3.0 :track-id :u)) :k1 [0.0 8.0] [])]
      (is (= 1 (count (on-lane r (take-id-named r "Kept 1")))))
      (is (empty? (main-of r)))
      (is (= (c :m6 2.0 3.0 :track-id :u) (item-by r :m6)))))
  (testing "row 12"
    (let [r (record (tcue) :k1 [0.0 8.0] [(c :v 1.0 2.0 :track-id :u :take-id :kx :take/source {:take-id :kx :item-id :z})])]
      (is (= [[:t :k1 nil]] (mapv (juxt :track-id :take-id :take/source) (filter #(= :v (:id %)) (:items r)))))))
  (testing "rows 13 and 14"
    (let [cue (tcue (c :m 0.0 16.0))]
      (doseq [span [[8.0 8.0] [8.0 8.03] [8.0 4.0] [##NaN 8.0]]]
        (is (identical? cue (model/add-take cue :t {:id :k1 :span span :items [(c :v 9.0 10.0)]})) (pr-str span)))
      (doseq [t [:f :nope]]
        (is (identical? cue (model/add-take cue t {:id :k1 :span [0.0 8.0] :items []})) (str t)))))
  (let [after-row-1 (fn [f] (record (f row-1) :k2 [0.0 8.0] []))
        kept-of (fn [r] (on-lane r (take-id-named r "Kept 1")))
        v1c-id (:id (first (filter #(= [:k1 :v1] (source-of %)) (:items row-1))))
        p1c-id (:id (first (filter #(= [:k1 :p1] (source-of %)) (:items row-1))))]
    (testing "row 15"
      (let [r (after-row-1 #(model/apply-op % {:op :delete-clips :clip-ids #{:v1}} q))]
        (is (= [[1.0 2.0 nil]] (mapv win (kept-of r))) "v1c is unbacked now; p1c just goes")
        (is (empty? (main-of r)))))
    (testing "row 16"
      (let [r (after-row-1 #(model/apply-op % {:op :move-clips :clip-ids #{v1c-id p1c-id} :delta 0.25} q))]
        (is (= #{[1.25 2.25 nil] [1.25 1.5 nil]} (set (map win (kept-of r)))) "moved, both are kept where they are"))
      (let [r (after-row-1 #(model/apply-op % {:op :trim-end :clip-id v1c-id :to 3.0} q))]
        (is (= [[1.0 3.0 nil]] (mapv win (kept-of r))) "dragged long, v1c alone, whole")))
    (testing "row 17"
      (let [r (after-row-1 #(model/apply-op % {:op :add-effect :clip-id v1c-id :effect-id :scale :effect-instance-id :e} q))]
        (is (= [[:scale]] (mapv #(mapv :effect-id (:effects %)) (kept-of r))) "its effect included"))
      (let [trimmed (model/apply-op row-1 {:op :trim-end :clip-id v1c-id :to 1.5} q)
            r (record trimmed :k2 [0.0 8.0] [])]
        (is (= 2 (count (t-takes r))) "trimmed, still backed: no Kept take")
        (let [back (model/apply-op r {:op :comp :track-id :t :take-id :k1 :start 1.0 :end 1.5} q)
              v1c' (first (filter #(= [:k1 :v1] (source-of %)) (:items back)))]
          (is (= (dissoc (item-by trimmed v1c-id) :id) (dissoc v1c' :id)) "a comp of k1 [1 1.5) gives it back")))))
  (testing "row 18: the Look"
    (let [f0 {:id :f0 :type :fx :track-id :t :effects [{:id :e0 :effect-id :scale}] :timeline/start 0.0 :timeline/duration 8.0}
          f1 (assoc f0 :id :f1 :effects [{:id :e1 :effect-id :rotation}])
          r (record (tcue f0 (c :n0 2.0 3.0)) :k1 [0.0 8.0] [f1] {:mode :overdub :quiet {:tracks #{:t} :fx? true}})
          kept (on-lane r (take-id-named r "Kept 1"))
          k1 (on-lane r :k1)]
      (is (= [[:scale]] (mapv #(mapv :effect-id (:effects %)) kept)) "f0 wasn't heard: kept")
      (is (= #{:preset :fx} (set (map :type k1))))
      (is (= [[:rotation]] (mapv #(mapv :effect-id (:effects %)) (filter #(= :fx (:type %)) k1))) "k1 holds f1, not f0")
      (is (= #{:preset :fx} (set (map :type (main-of r)))))
      (is (every? #(= :k1 (first (source-of %))) (main-of r)))
      (is (= 1 (count (filter #(= :fx (:type %)) (main-of r)))) "the old look doesn't stack on the new one")))
  (testing "row 19: the VIBE track"
    (let [b0 {:id :b0 :type :group :track-id :t :take-id :k0 :recorded {:role :vibe :voice :bed :session :s :pass 1}
              :timeline/start 0.0 :timeline/duration 8.0 :items []}
          c0 (prs :c0 0.0 0.0625 :role :vibe :take-id :k0 :press {:to :v2 :from :v1 :src :pad} :recorded {:session :s :pass 1})
          main #(-> % (dissoc :take-id) (assoc :id (keyword (str (name (:id %)) "c")) :take/source {:take-id :k0 :item-id (:id %)}))
          cue (model/normalize-timeline-cue (assoc-in (tcue b0 c0 (main b0) (main c0)) [:tracks 0 :takes] [{:id :k0 :spans [[0.0 8.0]] :recorded {:pass 1}}]))
          b1 (assoc b0 :id :b1 :take-id nil :recorded {:role :vibe :voice :bed :session :s :pass 2})
          r (record cue :k1 [0.0 8.0] [(dissoc b1 :take-id)] {:mode :overdub :quiet {:tracks #{:t} :bed? true}})
          k1 (on-lane r :k1)]
      (is (= 2 (count (t-takes r))) "b0c was backed by k0: no Kept take")
      (is (= #{:press :group} (set (map :type k1))) "k1 holds c0c' (a press plays through a pass) and b1")
      (is (= #{:b1} (set (keep #(when (= :group (:type %)) (:id %)) k1))))
      (is (= 2 (count (main-of r))))
      (is (every? #(= :k1 (first (source-of %))) (main-of r)))))
  (testing "row 20: the HIT track, in row 18's pass"
    (let [f9 {:id :f9 :type :fx :track-id :t :effects [{:id :e9 :effect-id :scale}] :timeline/start 0.0 :timeline/duration 8.0}
          pass {:mode :overdub :quiet {:tracks #{:t} :fx? true}}
          r (record (tcue (c :v0 1.0 2.0) f9) :k2 [0.0 8.0] [(c :v1 3.0 4.0)] pass)]
      (is (= [:fx] (mapv :type (on-lane r (take-id-named r "Kept 1")))) "f9 wasn't heard either")
      (is (= #{[1.0 2.0 nil] [3.0 4.0 nil]} (set (map win (on-lane r :k2)))))
      (let [r (record (tcue (c :v0 1.0 2.0)) :k2 [0.0 8.0] [(c :v1 3.0 4.0)] pass)]
        (is (= 1 (count (t-takes r))) "without f9, as row 3")))))

(def ^:private comp-cue
  (let [base (-> (tcue (c :a1 1.0 2.0 :take-id :k1) (c :a2 5.0 7.0 :take-id :k1) (c :b1 3.0 4.0 :take-id :k2)
                       (c :a1c 1.0 2.0 :take/source {:take-id :k1 :item-id :a1})
                       (c :a2c 5.0 7.0 :take/source {:take-id :k1 :item-id :a2}))
                 (assoc-in [:tracks 0 :takes] [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}
                                               {:id :k2 :name "Take 2" :spans [[0.0 8.0]]}]))]
    (model/normalize-timeline-cue base)))

(defn- comp-of
  ([cue k] (model/apply-op cue {:op :comp :track-id :t :take-id k} q))
  ([cue k a b] (model/apply-op cue {:op :comp :track-id :t :take-id k :start a :end b} q)))

(deftest comp-examples-test
  (let [main #(set (map (juxt source-of win) (main-of %)))]
    (testing "§8.4"
      (is (= #{[[:k2 :b1] [3.0 4.0 nil]] [[:k1 :a2] [5.0 7.0 nil]]} (main (comp-of comp-cue :k2 0.0 4.0))))
      (is (= #{[[:k1 :a1] [1.0 2.0 nil]] [[:k1 :a2] [6.0 7.0 1.0]] [[:k2 :b1] [3.0 4.0 nil]]} (main (comp-of comp-cue :k2 2.0 6.0))))
      (is (= #{[[:k1 :a1] [1.0 2.0 nil]] [[:k1 :a2] [5.0 6.0 nil]]} (main (comp-of comp-cue :k2 6.0 12.0)))
          "nothing added: k2 is silent in [6 8); [8 12) untouched")
      (let [r (comp-of comp-cue :k1)]
        (is (= #{[[:k1 :a1] [1.0 2.0 nil]] [[:k1 :a2] [5.0 7.0 nil]]} (main r)))
        (is (not-any? #{:a1c :a2c} (map :id (main-of r))) "fresh copies"))
      (is (identical? comp-cue (comp-of comp-cue :k2 10.0 12.0)))
      (is (identical? comp-cue (comp-of comp-cue :k9)))
      (is (identical? comp-cue (model/apply-op comp-cue {:op :comp :track-id :f :take-id :k1} q))))
    (testing "what no take backs is kept first"
      (let [r (comp-of (update comp-cue :items conj (c :h1 3.0 5.0)) :k2 0.0 4.0)
            kept (second (t-takes r))]
        (is (= ["Take 1" "Kept 1" "Take 2"] (take-names r)) "just above k2")
        (is (= [[0.0 4.0]] (:spans kept)))
        (is (= [[3.0 4.0 nil]] (mapv win (on-lane r (:id (second (t-takes r)))))))
        (is (= [:h1 [4.0 5.0 1.0]] ((juxt :id win) (item-by r :h1)))))
      (let [r (comp-of (update comp-cue :items (fn [xs] (mapv #(if (= :a1c (:id %)) (assoc % :timeline/start 1.25) %) xs))) :k2 0.0 4.0)
            kept (second (t-takes r))]
        (is (= "Kept 1" (:name kept)))
        (is (= [[1.25 2.25 nil]] (mapv win (on-lane r (:id kept)))) "a1c as it is")
        (is (= #{[[:k2 :b1] [3.0 4.0 nil]] [[:k1 :a2] [5.0 7.0 nil]]} (main r))))
      (let [fx (model/apply-op comp-cue {:op :add-effect :clip-id :a2c :effect-id :scale :effect-instance-id :e} q)
            r (comp-of fx :k2 2.0 6.0)
            kept (second (t-takes r))]
        (is (= [[2.0 6.0]] (:spans kept)))
        (is (= [[[5.0 6.0 nil] [:scale]]] (mapv (juxt win #(mapv :effect-id (:effects %))) (on-lane r (:id kept)))))
        (is (= [[6.0 7.0 1.0] [:scale]] ((juxt win #(mapv :effect-id (:effects %))) (item-by r :a2c))) "a2c keeps its effect")))
    (testing "swapping back and forth keeps nothing"
      (let [r (-> comp-cue (comp-of :k2 0.0 4.0) (comp-of :k1 0.0 4.0) (comp-of :k2 0.0 4.0) (comp-of :k1 0.0 4.0))]
        (is (= ["Take 1" "Take 2"] (take-names r)))
        (is (= #{[[:k1 :a1] [1.0 2.0 nil]] [[:k1 :a2] [5.0 7.0 nil]]} (main r)))
        (is (some #(= :a2c (:id %)) (main-of r)) "a2c, outside [0 4), as it was")))
    (testing "invariants: lane items never change; targets are their sources'"
      (doseq [r [(comp-of comp-cue :k2 0.0 4.0) (comp-of comp-cue :k1)]]
        (is (= (filterv :take-id (:items comp-cue)) (filterv :take-id (:items r))))
        (is (every? #(= :auto/left (:target %)) (main-of r)))))))

(def ^:private edits-cue
  (model/normalize-timeline-cue
   (-> (tcue (c :v1 1.0 2.0 :take-id :k1) (prs :p1 1.0 1.25 :take-id :k1) (c :v2 3.0 4.0 :take-id :k2)
             (c :v1c 1.0 2.0 :take/source {:take-id :k1 :item-id :v1})
             (prs :p1c 1.0 1.25 :take/source {:take-id :k1 :item-id :p1}))
       (assoc-in [:tracks 0 :takes] [{:id :kk :name "Kept 1" :spans [[0.0 8.0]]}
                                     {:id :k1 :name "Take 1" :spans [[0.0 8.0]] :recorded {:pass 1}}
                                     {:id :k2 :name "Take 2" :spans [[0.0 8.0]] :recorded {:pass 2}}]))))

(deftest take-edits-examples-test
  (let [op #(model/apply-op edits-cue (merge {:track-id :t} %) q)]
    (testing "§8.11"
      (is (= ["Kept 1" "Verse" "Take 2"] (take-names (op {:op :rename-take :take-id :k1 :name "Verse"}))))
      (is (not (contains? (second (t-takes (op {:op :rename-take :take-id :k1 :name ""}))) :name)))
      (let [r (op {:op :delete-take :take-id :k1})]
        (is (= [:kk :k2] (mapv :id (t-takes r))))
        (is (not-any? #{:v1 :p1} (map :id (:items r))) "its items go with it")
        (is (= [nil nil] (mapv :take/source (main-of r))) "v1c and p1c stay, their sources dropped"))
      (let [r (op {:op :delete-takes :unused? true})]
        (is (= [:k1] (mapv :id (t-takes r))))
        (is (not-any? #{:v2} (map :id (:items r)))))
      (let [r (op {:op :delete-takes})]
        (is (not (contains? (model/find-track (:tracks r) :t) :takes)))
        (is (= [:v1c :p1c] (mapv :id (:items r))))
        (is (every? (comp nil? :take/source) (:items r))))
      (is (= [:k2 :kk :k1] (mapv :id (t-takes (op {:op :move-take :take-id :k2 :to 0})))))
      (is (= [:kk :k1 :k2] (mapv :id (t-takes (op {:op :move-take :take-id :k2 :to 9})))) "clamped")
      (let [ins #(op (merge {:op :insert-take :new-take-id :new} %))]
        (is (= [:kk :k1 :new :k2] (mapv :id (t-takes (ins {:take-id :k1})))))
        (is (= "Take 3" (:name (some #(when (= :new (:id %)) %) (t-takes (ins {:take-id :k1}))))))
        (is (= [:new :kk :k1 :k2] (mapv :id (t-takes (ins {:index 0})))))
        (is (= [:kk :k1 :k2 :new] (mapv :id (t-takes (ins {})))))
        (is (true? (:takes-shown? (model/find-track (:tracks (ins {})) :t))) "each also shows the lanes"))
      (let [r (op {:op :duplicate-take :take-id :k1 :new-take-id :dup})
            dup (some #(when (= :dup (:id %)) %) (t-takes r))]
        (is (= [:kk :k1 :dup :k2] (mapv :id (t-takes r))))
        (is (= {:id :dup :name "Take 3" :spans [[0.0 8.0]]} dup) "its spans, no :recorded")
        (is (= (mapv win (on-lane edits-cue :k1)) (mapv win (on-lane r :dup))) "copies, the same timing")
        (is (not-any? #{:v1 :p1} (map :id (on-lane r :dup))) "fresh ids")
        (is (= (main-of edits-cue) (main-of r)) "the main lane unchanged"))
      (let [shown (op {:op :show-takes :shown? true})]
        (is (true? (:takes-shown? (model/find-track (:tracks shown) :t))))
        (is (not (contains? (model/find-track (:tracks (model/apply-op shown {:op :show-takes :track-id :t :shown? false} q)) :t)
                            :takes-shown?))))
      (let [cue (tcue)]
        (is (identical? cue (model/apply-op cue {:op :show-takes :track-id :t :shown? true} q)) "a track with no takes"))
      (doseq [o [{:op :rename-take :take-id :k1 :name "x"} {:op :delete-take :take-id :k1} {:op :delete-takes}
                 {:op :move-take :take-id :k1 :to 0} {:op :insert-take} {:op :duplicate-take :take-id :k1}
                 {:op :show-takes :shown? true}]]
        (is (identical? edits-cue (model/apply-op edits-cue (assoc o :track-id :f) q)) (str "a folder: " o)))
      (doseq [o [{:op :rename-take :take-id :k9 :name "x"} {:op :delete-take :take-id :k9}
                 {:op :move-take :take-id :k9 :to 0} {:op :duplicate-take :take-id :k9}]]
        (is (identical? edits-cue (model/apply-op edits-cue (assoc o :track-id :t) q)) (str "no such take: " o))))))

(deftest copies-keep-replay-keys-test
  (let [rec {:role :hit :voice :hit :cell [2 0] :vibe :vibe-1 :session :s :pass 1 :allow-audience? false}
        v (c :v 1.0 3.0 :recorded rec :timeline/offset 0.5)
        p (prs :p 1.0 1.25 :recorded {:session :s :pass 1})
        f {:id :f :type :fx :track-id :t :effects [{:id :e :effect-id :scale}] :fx/cell [4 1] :fx/beat-offset 3.0
           :timeline/start 0.0 :timeline/duration 8.0 :recorded {:vibe :vibe-1 :by :set :session :s :pass 1}}
        a {:id :a :type :automation :track-id :t :slot :slider-1 :points [[0.0 1.0] [3.5 0.42]]
           :timeline/start 0.0 :timeline/duration 8.0 :recorded {:session :s :pass 1}}
        replay-keys [:target :role :recorded :effects :fx/cell :fx/beat-offset :slot :points :type :preset-id]
        replay (fn [item] (cond-> (select-keys item replay-keys)
                            (:effects item) (update :effects (fn [fx] (mapv #(dissoc % :id) fx)))))
        same? (fn [orig copy] (= (replay orig) (replay copy)))
        r (record (tcue) :k1 [0.0 8.0] [v p f a])]
    (testing "add-take: the lane items and their main-lane copies"
      (doseq [orig [v p f a]]
        (is (same? orig (item-by r (:id orig))))
        (is (same? orig (first (filter #(= [:k1 (:id orig)] (source-of %)) (:items r)))))
        (is (= (win orig) (win (first (filter #(= [:k1 (:id orig)] (source-of %)) (:items r))))) "uncut: the same timing")))
    (testing "comp, duplicate and split"
      (let [comped (comp-of r :k1 2.0 6.0)]
        (doseq [orig [v f a]]
          (is (same? orig (first (filter #(and (= [:k1 (:id orig)] (source-of %)) (= 2.0 (:timeline/start %))) (:items comped)))))))
      (let [dup (model/apply-op r {:op :duplicate-clips :clip-ids #{:v :f}} q)
            copies (drop (count (:items r)) (:items dup))
            of-type (fn [t] (some #(when (= t (:type %)) %) copies))]
        (is (same? v (of-type :preset)))
        (is (same? f (of-type :fx)))
        (is (same? p (of-type :press)) "v's press goes with it (Q-T7)"))
      (let [split (model/apply-op r {:op :split-clips :clip-ids #{:v} :at 2.0 :snap? false} q)
            [left right] (filter #(and (= :k1 (:take-id %)) (= :preset (:type %))) (:items split))]
        (is (every? #(same? v %) [left right]))
        (is (= 0.5 (takes/origin left)) "the first half keeps its origin, inside it")
        (is (< (takes/origin right) (:timeline/start right)) "the second's is before its start: PR-P pulses no :cue there")))))

(deftest move-clips-between-lanes-test
  (let [mv #(model/apply-op row-1 (merge {:op :move-clips :delta 0.0} %) q)
        v1c (:id (first (filter #(= [:k1 :v1] (source-of %)) (:items row-1))))]
    (is (nil? (:take-id (item-by (mv {:clip-ids #{:v1} :to-track :t}) :v1))) "to its track's main lane")
    (is (= [:u nil] ((juxt :track-id :take-id) (item-by (mv {:clip-ids #{:v1} :to-track :u}) :v1))) "another track's main lane")
    (let [r (mv {:clip-ids #{v1c} :to-track :t :to-take :k1})]
      (is (= [:t :k1 nil] ((juxt :track-id :take-id :take/source) (item-by r v1c))) "onto a lane: no source")
      (is (some (fn [[s e]] (and (<= s 1.0) (<= 2.0 e))) (:spans (first (t-takes r))))))
    (is (nil? (:take-id (item-by (mv {:clip-ids #{v1c} :to-track :u :to-take :k1}) v1c))) "k1 isn't u's: its main lane")
    (is (= :k1 (:take-id (item-by (mv {:clip-ids #{:v1} :delta 1.0}) :v1))) "without :to-track it stays on its lane")
    (is (= "Move Clip to Take Lane" (model/op-label {:op :move-clips :clip-ids #{:a} :delta 0.0 :to-track :t :to-take :k1})))))

(deftest delete-tracks-removes-its-takes-test
  (let [r (model/apply-op (update row-1 :items conj (c :m 0.0 1.0 :track-id :u)) {:op :delete-tracks :track-ids #{:t}} q)]
    (is (= [:m] (mapv :id (:items r))) "its lane items and their copies go too")
    (is (nil? (model/find-track (:tracks r) :t)))))

(deftest move-tracks-keeps-takes-test
  (let [r (model/apply-op row-1 {:op :move-tracks :track-ids #{:t} :target-id :f :position :into} q)
        t (model/find-track (:tracks r) :t)]
    (is (some #(= :t (:id %)) (:items (model/find-track (:tracks r) :f))))
    (is (= (t-takes row-1) (:takes t)) "its takes go with it")
    (is (= (:items row-1) (:items r)))))

(deftest add-clip-on-a-take-test
  (let [r (model/apply-op row-1 {:op :add-clip :clip-id :n :preset-id :circle :track-id :t :take-id :k1 :start 4.0} q)]
    (is (= :k1 (:take-id (item-by r :n))))
    (is (nil? (:take-id (item-by (model/apply-op row-1 {:op :add-clip :clip-id :n :preset-id :circle :track-id :u :take-id :k1 :start 4.0} q) :n)))
        "a take of another track: its main lane")))

(deftest take-op-labels-test
  (is (= ["Record Take 3" "Record Take" "Split Clip" "Split 3 Clips" "Comp Take" "Rename Take" "Delete Take"
          "Delete Take Lanes" "Delete Unused Take Lanes" "Move Take" "Insert Take Lane" "Duplicate Take"]
         (mapv model/op-label [{:op :add-take :take {:name "Take 3"}} {:op :add-take :take {}}
                               {:op :split-clips :clip-ids #{:a}} {:op :split-clips :clip-ids #{:a :b :c}}
                               {:op :comp} {:op :rename-take} {:op :delete-take} {:op :delete-takes}
                               {:op :delete-takes :unused? true} {:op :move-take} {:op :insert-take} {:op :duplicate-take}])))
  (is (every? model/op-types [:add-take :split-clips :comp :rename-take :delete-take :delete-takes :move-take
                              :insert-take :duplicate-take :show-takes])))

(def ^:private playing-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track :takes [{:id :k1 :spans [[0.0 8.0]]} {:id :k2 :spans [[0.0 8.0]]}]}
            {:id :t2 :type :track} {:id :t3 :type :track}]
   :items [{:id :main1 :track-id :t1 :timeline/start 0.0 :timeline/duration 1.0}
           {:id :lane1 :track-id :t1 :take-id :k1 :timeline/start 0.0 :timeline/duration 1.0}
           {:id :main2 :track-id :t2 :timeline/start 0.0 :timeline/duration 1.0}
           {:id :lane2 :track-id :t1 :take-id :k2 :timeline/start 0.0 :timeline/duration 1.0}]})

(deftest playing-items-examples-test
  (let [ids (fn [cue opts] (mapv :id (model/playing-items cue opts)))]
    (testing "§8.6"
      (is (= [:main1 :main2] (ids playing-cue {})) "main lanes play, lanes don't")
      (is (= [:lane1 :main2] (ids playing-cue {:audition {:t1 :k1}})) "the audition instead of t1's main lane")
      (is (= [:main2] (ids (assoc-in playing-cue [:tracks 0 :muted?] true) {:audition {:t1 :k1}})) "muted: neither")
      (is (= [:main1 :main2] (ids playing-cue {:audition {:t1 :k9}})) "no such take: the main lane")
      (is (= [:main2] (ids playing-cue {:audition {:t1 :k1} :pass {:tracks #{:t1}}}))
          "a pass quiets its tracks' auditioned lanes too")
      (let [cue {:editor-type :timeline :tracks [{:id :t1 :type :track} {:id :t2 :type :track} {:id :t3 :type :track}]
                 :items [{:id :fx :type :fx :track-id :t2} {:id :s1 :type :automation :slot :slider-1 :track-id :t2}
                         {:id :s2 :type :automation :slot :slider-2 :track-id :t2} {:id :clip :type :preset :track-id :t1}
                         {:id :bed :type :group :track-id :t2 :recorded {:voice :bed}} {:id :bk :type :blackout :track-id :t3}]}]
        (is (= [:s2] (ids cue {:pass {:tracks #{:t1} :fx? true :slots #{:slider-1} :bed? true :blackout? true}})))))
    (testing "nothing left out: (:items cue) itself"
      (let [old {:editor-type :timeline :tracks [{:id :t :type :track}] :items [{:id :a :track-id :t}]}]
        (is (identical? (:items old) (model/playing-items old {})))
        (is (identical? (:items old) (model/playing-items old {:pass {:fx? true}})) "a pass that quiets none of it"))
      (let [no-lane (update playing-cue :items #(filterv (comp nil? :take-id) %))]
        (is (identical? (:items no-lane) (model/playing-items no-lane {}))) "takes, but no lane item in the show"))))

(deftest playing-key-test
  (is (= {:muted #{} :audition {} :pass nil}
         (model/playing-key {:editor-type :timeline :tracks [{:id :t :type :track}] :items []} {})))
  (is (= {:muted #{} :audition {:t1 :k1} :pass nil} (model/playing-key playing-cue {:audition {:t1 :k1 :t2 :k1}})))
  (is (= (model/playing-key playing-cue {:audition {:t1 :k9}}) (model/playing-key playing-cue {})) "a take that's gone: the same key")
  (let [rnd (Random. 5)
        auditions [{} {:t1 :k1} {:t1 :k2} {:t1 :k9} {:t2 :k1}]
        passes [nil {:tracks #{:t1}} {:fx? true}]]
    (dotimes [_ 100]
      (let [a (nth auditions (.nextInt rnd 5)) b (nth auditions (.nextInt rnd 5))
            p (nth passes (.nextInt rnd 3)) p' (nth passes (.nextInt rnd 3))]
        (when (= (model/playing-key playing-cue {:audition a :pass p}) (model/playing-key playing-cue {:audition b :pass p'}))
          (is (= (model/playing-items playing-cue {:audition a :pass p}) (model/playing-items playing-cue {:audition b :pass p'}))
              "an equal key, an equal result"))))))

(deftest press-goes-with-its-clip-test
  (let [cue (model/normalize-timeline-cue (quantize-cue))
        op #(model/apply-op cue % q)
        at (fn [c id] (:timeline/start (item-by c id)))]
    (let [r (op {:op :move-clips :clip-ids #{:v7c} :delta 1.0 :snap? false})]
      (is (= [13.1 13.1] [(at r :v7c) (at r :p7c)]) "move")
      (is (= [12.1 12.1] [(at r :v7) (at r :p7)]) "the lane's pair stays"))
    (let [r (op {:op :move-clips :clip-ids #{:p7c} :delta -0.25 :snap? false})]
      (is (= [11.85 11.85] [(at r :v7c) (at r :p7c)]) "a nudge of the press brings its clip"))
    (let [r (op {:op :move-clips :clip-ids #{:v7c} :delta 0.0 :to-track :t2})]
      (is (= [:t2 :t2] [(:track-id (item-by r :v7c)) (:track-id (item-by r :p7c))]) "to another track, together"))
    (let [r (op {:op :duplicate-clips :clip-ids #{:v7c}})
          copies (drop (count (:items cue)) (:items r))]
      (is (= #{:group :press} (set (map :type copies))) "duplicate")
      (is (apply = (map :timeline/start copies)) "the copies start together"))
    (let [r (op {:op :delete-clips :clip-ids #{:v7c}})]
      (is (nil? (item-by r :v7c)))
      (is (nil? (item-by r :p7c)) "delete")
      (is (some? (item-by r :v7))))
    (testing "a hand-made clip moves alone, and so does each clip of a show with no partners"
      (is (= #{:m1} (model/with-partners (:items cue) #{:m1})))
      (let [plain (op-cue (clip :a 0.0 4.0 :t1) (clip :b 0.0 4.0 :t1))]
        (is (= #{:a} (model/with-partners (:items plain) #{:a})))
        (is (= [:b] (mapv :id (:items (model/apply-op plain {:op :delete-clips :clip-ids #{:a}} q)))))))))

(deftest take-review-fixes-test
  (testing "a rounding step of offset is no offset"
    (is (not (contains? (model/with-offset {:id :c} 2.78e-17) :timeline/offset)))
    (is (= 1e-6 (:timeline/offset (model/with-offset {:id :c} 1e-6))))
    (is (not (contains? (model/trim-start {:id :c :timeline/start 0.3 :timeline/duration 1.0 :timeline/offset 0.1} 0.2 nil)
                        :timeline/offset))
        "0.1 + (0.2 - 0.3) is 2.78e-17, not 0"))
  (testing "§8.11: inserting beside a take that isn't on the track changes nothing"
    (is (identical? edits-cue (model/apply-op edits-cue {:op :insert-take :track-id :t :take-id :k9} q))))
  (testing "an automation item's offset never goes below 0"
    (let [a {:id :a :type :automation :slot :slider-1 :points [[0.0 1.0]] :track-id :t
             :timeline/start 4.0 :timeline/duration 4.0 :timeline/offset -1.0}]
      (is (not (contains? (first (:items (model/normalize-timeline-cue (tcue a)))) :timeline/offset)))
      (is (= -1.0 (:timeline/offset (first (:items (model/normalize-timeline-cue (tcue (assoc a :type :preset)))))))
          "a clip's may")))
  (testing "a lane item a rounding step past its span doesn't widen it"
    (let [cue (assoc-in (tcue (c :v 1.0 (+ 8.0 1e-12) :take-id :k1)) [:tracks 0 :takes] [{:id :k1 :spans [[0.0 8.0]]}])]
      (is (= [[0.0 8.0]] (:spans (first (t-takes (model/normalize-timeline-cue cue))))))))
  (testing ":set-clip-track is a move off the lane, with the clip's press"
    (let [cue (model/normalize-timeline-cue (quantize-cue))
          r (model/apply-op cue {:op :set-clip-track :clip-id :v7 :track-id :t-hit} q)]
      (is (= [nil nil] [(:take-id (item-by r :v7)) (:take-id (item-by r :p7))]) "both on the main lane")
      (let [r (model/apply-op cue {:op :set-clip-track :clip-id :v7c :track-id :t2} q)]
        (is (= [:t2 :t2] [(:track-id (item-by r :v7c)) (:track-id (item-by r :p7c))])))))
  (testing "backed? strips only :id: an item referring to its own inner id stops being backed when copied"
    (let [inner #uuid "00000000-0000-4000-8000-0000000000e9"
          v {:id :v :type :group :track-id :t :take-id :k1 :timeline/start 1.0 :timeline/duration 1.0
             :items [{:id inner :type :preset :preset-id :circle}] :focus inner}
          r (record (tcue) :k1 [0.0 8.0] [(dissoc v :take-id)])
          copy (first (main-of r))]
      (is (not= inner (:focus copy)) "deep-copy-item renames the reference")
      (is (not (model/backed? (:items r) copy)) "so such a copy isn't backed: no item kind does this today"))))

(defn- fx-fixture
  []
  (let [p2 {:session :rec-1 :pass 2}
        press (fn [id track role start dur & [take]]
                (cond-> {:id id :type :press :role role :track-id track :timeline/start start :timeline/duration dur
                         :press {:src :pad} :recorded p2}
                  take (assoc :take-id take)))
        clip (fn [id track role start dur & [take]]
               (cond-> {:id id :type :group :items [] :track-id track :timeline/start start :timeline/duration dur
                        :recorded (assoc p2 :role role)}
                 take (assoc :take-id take)))
        fx (fn [id by start dur & [take rec]]
             (cond-> {:id id :type :fx :fx/cell [2 1] :effects [] :track-id :t-look :timeline/start start
                      :timeline/duration dur :recorded (merge {:vibe :v1 :by by} p2 rec)}
               take (assoc :take-id take)))]
    {:editor-type :timeline
     :tracks [{:id :t-flash :type :track :takes [{:id :kF2 :name "Take 2" :spans [[0.0 8.0]] :recorded p2}]}
              {:id :t-look :type :track :takes [{:id :kL2 :name "Take 2" :spans [[0.0 16.0]] :recorded p2}]}
              {:id :t-vibe :type :track}
              {:id :t-faders :type :track}]
     :items [(press :p3 :t-flash :flash 4.2 0.9)
             (clip :v9 :t-flash :flash 4.2 0.9)
             (fx :f3 :flash 4.2 0.9)
             (fx :f4 :set 8.1 7.9)
             (fx :f1 :set 0.0 8.1)
             (press :c1 :t-vibe :vibe 8.1 0.0625)
             (fx :f7 :flash 4.2 0.5 nil {:pass 3})
             {:id :a1 :type :automation :slot :slider-1 :points [[0.0 1.0] [4.0 0.5]] :track-id :t-faders
              :timeline/start 0.1 :timeline/duration 15.0 :recorded p2}
             (press :p3k :t-flash :flash 4.2 0.9 :kF2)
             (clip :v9k :t-flash :flash 4.2 0.9 :kF2)
             (fx :f3k :flash 4.2 0.9 :kL2)]}))

(deftest an-fx-item-moves-with-its-press-test
  (let [cue (fx-fixture)
        partners #(model/with-partners (:items %1) %2 (:tracks %1))]
    (is (= #{:p3 :v9 :f3} (partners cue #{:p3})) "the press, its clip and the flash's FX item; f3k on its lane stays")
    (is (= #{:f3 :p3 :v9} (partners cue #{:f3})) "from the FX item's side; v9 through p3")
    (is (= #{:f7} (partners cue #{:f7})) "pass 3's FX item and pass 2's press don't group")
    (is (= #{:c1 :f4} (partners cue #{:c1})) "the vibe change and the cell it switched on; f1 began at 0.0")
    (is (= #{:a1} (partners cue #{:a1})) "automation has no group")
    (is (= #{:f3k :p3k :v9k} (partners cue #{:f3k})) "on take lanes whose takes are both pass 2's")
    (testing "after p3 was moved by hand to 4.25"
      (is (= #{:f3} (partners (assoc-in cue [:items 0 :timeline/start] 4.25) #{:f3}))))
    (testing "without the tracks, a lane FX item joins nothing"
      (is (= #{:f3k} (model/with-partners (:items cue) #{:f3k}))))
    (testing "an overdub copy never joins: pass 3's take kF3 holds copies of p3 and v9 with pass 2's :recorded"
      (let [od (-> cue
                   (update-in [:tracks 0 :takes] conj {:id :kF3 :name "Take 3" :spans [[0.0 8.0]] :recorded {:session :rec-1 :pass 3}})
                   (update :items conj
                           (assoc (get-in cue [:items 0]) :id :p3o :take-id :kF3)
                           (assoc (get-in cue [:items 1]) :id :v9o :take-id :kF3)))]
        (is (= #{:f3k :p3k :v9k} (partners od #{:f3k})))
        (is (= #{:p3o :v9o} (partners od #{:p3o})) "PR-Q's rule on their one take; f3k doesn't join")))
    (testing "Quantize moves the group and never an automation item"
      (let [q (model/apply-op cue {:op :quantize :clip-ids #{:p3 :a1} :grid 0.25 :amount 1.0 :starts? true :ends? false})
            at (fn [id] (some #(when (= id (:id %)) (:timeline/start %)) (:items q)))]
        (is (= [4.25 4.25 4.25] (mapv at [:p3 :v9 :f3])))
        (is (= 0.1 (at :a1)))
        (is (= 4.2 (at :f3k)) "the lane's original stays")))
    (testing "§7.8's #{:c1} row: given #{:c1 :f1} with End on, f1's end lands on 8.0 too"
      (let [q (model/apply-op cue {:op :quantize :clip-ids #{:c1 :f1} :grid 0.25 :amount 1.0 :starts? true :ends? true})
            span (fn [id] (some #(when (= id (:id %)) [(:timeline/start %) (+ (:timeline/start %) (:timeline/duration %))]) (:items q)))]
        (is (= [0.0 8.0] (span :f1)) "its start on the grid already, its end 8.1 to 8.0")
        (is (= [8.0 8.0] [(first (span :c1)) (first (span :f4))]) "the vibe change and the cell it switched on")))))

(deftest an-fx-item-keeps-its-track-when-its-press-changes-track-test
  (let [cue (model/normalize-timeline-cue (update (fx-fixture) :tracks conj {:id :t-other :type :track}))
        at (fn [c id] (some #(when (= id (:id %)) ((juxt :track-id :timeline/start) %)) (:items c)))]
    (testing ":to-track with a delta: the group moves in time, the FX item stays on the Look track"
      (let [moved (model/apply-op cue {:op :move-clips :clip-ids #{:p3} :delta 1.0 :to-track :t-other})]
        (is (= [:t-other 5.2] (at moved :p3)))
        (is (= [:t-other 5.2] (at moved :v9)))
        (is (= [:t-look 5.2] (at moved :f3)) "in time with its press, on its own track")))
    (testing ":set-clip-track: the press and its clip change track, the FX item doesn't"
      (let [moved (model/apply-op cue {:op :set-clip-track :clip-id :p3 :track-id :t-other})]
        (is (= [:t-other 4.2] (at moved :p3)))
        (is (= [:t-other 4.2] (at moved :v9)))
        (is (= [:t-look 4.2] (at moved :f3)))))))

(deftest fx-items-group-only-through-a-press-test
  (testing "04 §7.8: an FX item joins the press that switched its cell on; two FX items with one start, session and pass but no such press are no group"
    (let [cue (fx-fixture)
          lone (update cue :items (fn [items] (into (filterv #(not= :c1 (:id %)) items)
                                                     [{:id :f5 :type :fx :fx/cell [3 1] :effects [] :track-id :t-look
                                                       :timeline/start 8.1 :timeline/duration 1.0
                                                       :recorded {:vibe :v1 :by :set :session :rec-1 :pass 2}}])))
          with-press (update cue :items conj {:id :f5 :type :fx :fx/cell [3 1] :effects [] :track-id :t-look
                                              :timeline/start 8.1 :timeline/duration 1.0
                                              :recorded {:vibe :v1 :by :set :session :rec-1 :pass 2}})
          partners #(model/with-partners (:items %1) %2 (:tracks %1))]
      (is (= #{:f4} (partners lone #{:f4})) "no press at 8.1: f4 and f5 aren't partners")
      (is (= #{:f4 :f5 :c1} (partners with-press #{:f4})) "with the vibe change at 8.1, both cells it switched on join it"))))

(deftest a-dragged-fx-item-lands-where-it-is-dragged-test
  (testing "an FX item given to :move-clips or :set-clip-track goes to that track; only an FX partner keeps its own"
    (let [cue (model/normalize-timeline-cue (update (fx-fixture) :tracks conj {:id :t-other :type :track}))
          at (fn [c id] (some #(when (= id (:id %)) ((juxt :track-id :take-id :timeline/start) %)) (:items c)))]
      (is (= [:t-other nil 5.2] (at (model/apply-op cue {:op :move-clips :clip-ids #{:f3} :delta 1.0 :to-track :t-other}) :f3)))
      (is (= [:t-other nil 4.2] (at (model/apply-op cue {:op :move-clips :clip-ids #{:f3k} :delta 0.0 :to-track :t-other :to-take nil}) :f3k))
          "a lane FX item dragged to another track's main lane")
      (is (= [:t-other nil 4.2] (at (model/apply-op cue {:op :set-clip-track :clip-id :f3 :track-id :t-other}) :f3)))
      (let [moved (model/apply-op cue {:op :move-clips :clip-ids #{:f3} :delta 1.0 :to-track :t-other})]
        (is (= [:t-flash nil 5.2] (at moved :p3)) "its press, a partner, moves in time on its own track")))))

(deftest two-presses-without-an-fx-item-are-no-fx-group-test
  (testing "two VIBE presses on two lanes whose takes are one pass's, with no FX item at their start, don't group"
    (let [cue (-> (fx-fixture)
                  (update-in [:tracks 2] assoc :takes [{:id :kV2 :name "Take 2" :spans [[0.0 16.0]] :recorded {:session :rec-1 :pass 2}}
                                                       {:id :kV3 :name "Take 3" :spans [[0.0 16.0]] :recorded {:session :rec-1 :pass 2}}])
                  (update :items into [{:id :q1 :type :press :role :vibe :track-id :t-vibe :take-id :kV2 :timeline/start 12.0
                                        :timeline/duration 0.0625 :press {:src :pad} :recorded {:session :rec-1 :pass 2}}
                                       {:id :q2 :type :press :role :vibe :track-id :t-vibe :take-id :kV3 :timeline/start 12.0
                                        :timeline/duration 0.0625 :press {:src :pad} :recorded {:session :rec-1 :pass 2}}]))]
      (is (= #{:q1} (model/with-partners (:items cue) #{:q1} (:tracks cue)))))))

(deftest loop-brace-reads-a-usable-loop-only-test
  (is (= [2.0 6.0] (model/loop-brace {:loop {:enabled? false :start 2.0 :duration 4.0}})) "on or off")
  (is (= [2.0 6.0] (model/loop-of {:loop {:enabled? true :start 2 :duration 4}})))
  (is (nil? (model/loop-of {:loop {:enabled? false :start 2.0 :duration 4.0}})))
  (doseq [lp [{:start ##NaN :duration 4.0} {:start 0.0 :duration ##Inf} {:start "0" :duration 4.0}
              {:start 0.0 :duration 0.0} {:start 0.0 :duration -4.0} {:duration 4.0}
              {:start 1e308 :duration 1e308}]]
    (is (nil? (model/loop-brace {:loop (assoc lp :enabled? true)})) (pr-str lp))))

(deftest track-effects-looks-at-every-level-test
  (let [fx [{:id :e :effect-id :scale}]
        tracks [{:id :f :type :group :items [{:id :g :type :group :items [{:id :t :type :track}]}]}]]
    (is (false? (model/track-effects? tracks)))
    (is (false? (model/track-effects? [])))
    (is (true? (model/track-effects? (assoc-in tracks [0 :items 0 :items 0 :effects] fx))) "a track two folders down")
    (is (true? (model/track-effects? (assoc-in tracks [0 :items 0 :effects] fx))) "a folder inside a folder")
    (is (true? (model/track-effects? (assoc-in tracks [0 :effects] fx))) "the top folder")
    (is (false? (model/track-effects? (assoc-in tracks [0 :effects] []))) "an empty chain is none")))

(deftest add-clip-with-params-test
  (let [file {:sha "g" :name "GHOST.ild" :frames 916}
        c (first (:items (model/apply-op (op-cue) {:op :add-clip :clip-id :n :preset-id :ilda :params {:file file} :length 61.0} q)))]
    (is (= file (get-in c [:params :file])))
    (is (= :fps (get-in c [:params :timing])))
    (is (= 61.0 (:timeline/duration c)))))

(deftest set-clip-param-test
  (let [cue (op-cue (clip :a 0.0 4.0 :t1) {:id :fx1 :type :fx :timeline/start 0.0 :timeline/duration 2.0 :track-id :t1})]
    (is (= 0.25 (get-in (model/apply-op cue {:op :set-clip-params :clip-id :a :params {:radius 0.25}} q)
                        [:items 0 :params :radius])))
    (is (identical? cue (model/apply-op cue {:op :set-clip-params :clip-id :gone :params {:radius 0.25}} q)))
    (is (identical? cue (model/apply-op cue {:op :set-clip-params :clip-id :fx1 :params {:radius 0.25}} q))
        "a clip with no preset has no params")
    (is (= "Edit Clip" (model/op-label {:op :set-clip-params})))))

(def ^:private pa-t1 #uuid "00000000-0000-4000-8000-0000000d0001")
(def ^:private pa-t2 #uuid "00000000-0000-4000-8000-0000000d0002")
(def ^:private pa-f #uuid "00000000-0000-4000-8000-0000000d000f")
(def ^:private pa-c1 #uuid "00000000-0000-4000-8000-0000000d00c1")
(def ^:private pa-a3 #uuid "00000000-0000-4000-8000-0000000d00a3")
(def ^:private pa-e1 #uuid "00000000-0000-4000-8000-0000000d00e1")
(def ^:private pa-e7 #uuid "00000000-0000-4000-8000-0000000d00e7")
(def ^:private pa-e9 #uuid "00000000-0000-4000-8000-0000000d00e9")

(defn- pa-show
  [& {:as more}]
  (model/normalize-timeline-cue
   (merge {:editor-type :timeline
           :tracks [{:id pa-t1 :type :track :name "Track 1"
                     :effects [{:id pa-e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}
                               {:id pa-e9 :effect-id :zone-pattern :enabled? true :params {}}]}
                    {:id pa-f :type :group :name "Folder" :effects [{:id :fe :effect-id :scale :enabled? true :params {}}]
                     :items [{:id :ft :type :track :name "Inside"}]}]
           :items [{:id pa-c1 :type :preset :preset-id :circle :track-id pa-t1 :enabled? true :params {}
                    :timeline/start 8.0 :timeline/duration 6.0 :timeline/offset 2.0
                    :effects [{:id pa-e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}}]}]}
          more)))

(defn- envelope-of [cue]
  (get-in (some #(when (= pa-c1 (:id %)) %) (:items cue)) [:effects 0 :automation :x-scale]))

(defn- set-env [cue edit & {:as more}]
  (model/apply-op cue (merge {:op :set-envelope :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale :edit edit} more)))

(deftest set-envelope-op-test
  (testing "c1 at [8, 14), offset 2: the window is own [2, 8]"
    (let [cue (pa-show)]
      (is (= [[2.0 0.25]] (envelope-of (set-env cue :add :point [1.0 0.25]))) "before the window: its start")
      (is (= [[8.0 0.25]] (envelope-of (set-env cue :add :point [9.0 0.25]))) "after it: its end")
      (is (= [[4.0 1.0]] (envelope-of (set-env cue :add :point [4.0 1.7]))) "a value above 1: 1")
      (let [three (-> cue (set-env :add :point [3.0 0.2]) (set-env :add :point [5.0 0.4]) (set-env :add :point [7.0 0.6]))]
        (is (= [[3.0 0.2] [5.0 0.4] [7.0 0.6]] (envelope-of three)))
        (is (= [[2.0 0.9] [7.0 0.6]] (envelope-of (set-env three :move :index 1 :point [1.0 0.9])))
            "a moved point passes its neighbour, which goes, and stops at the window's start")
        (is (= [[3.0 0.2] [8.0 0.1]] (envelope-of (set-env three :move :index 1 :point [12.0 0.1]))))
        (is (= [[3.0 0.2] [7.0 0.1] [7.0 0.6]] (envelope-of (set-env three :move :index 1 :point [7.0 0.1])))
            "onto its neighbour's beat: a jump")
        (is (= [[3.0 0.2] [7.0 0.6]] (envelope-of (set-env three :remove :index 1)))))
      (let [one (set-env cue :add :point [4.0 0.5])
            none (set-env one :remove :index 0)]
        (is (nil? (get-in (some #(when (= pa-c1 (:id %)) %) (:items none)) [:effects 0 :automation]))
            "removing the only point removes the key, and :automation with it"))
      (doseq [[why o] [["an unknown clip" {:clip-id :nope}]
                       ["an unknown effect" {:effect-instance-id :nope}]
                       ["a key with no number spec" {:param-key :uniform?}]
                       ["an unknown edit" {:edit :bogus}]]]
        (is (identical? cue (model/apply-op cue (merge {:op :set-envelope :clip-id pa-c1 :effect-instance-id pa-e1
                                                        :param-key :x-scale :edit :add :point [4.0 0.5]}
                                                       o)))
            why))))
  (testing "labels"
    (is (= "Add Automation Point" (model/op-label {:op :set-envelope :edit :add})))
    (is (= "Move Automation Point" (model/op-label {:op :set-automation-points :edit :move})))
    (is (= "Delete Automation Point" (model/op-label {:op :set-envelope :edit :remove})))
    (is (= "Automate Parameter" (model/op-label {:op :add-param-curve})))))

(deftest edit-automation-is-one-step-test
  (let [cue (-> (pa-show :timeline/length 24.0)
                (set-env :add :point [2.0 0.2])
                (set-env :add :point [8.0 0.6])
                (model/apply-op {:op :add-param-curve :owner-id pa-t1 :effect-instance-id pa-e7 :param-key :hue
                                 :value 0.0 :track-id pa-t2 :clip-id pa-a3}))
        op {:op :edit-automation
            :edits [{:op :set-envelope :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale
                     :edit :replace :span [3.0 5.0] :points []}
                    {:op :set-automation-points :clip-id pa-a3 :edit :move-span :span [0.0 0.0] :by [0.0 0.5]}]}
        after (model/apply-op cue op)
        curve (some #(when (= pa-a3 (:id %)) %) (:items after))]
    (is (= [[2.0 0.2] [3.0 0.266667] [5.0 0.4] [8.0 0.6]] (mapv (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p)) (envelope-of after)))
        "the envelope's edit")
    (is (= [[0.0 0.5]] (:points curve)) "and the curve's, in one op")
    (is (= "Delete Automation" (model/op-label op)) "labelled by its first edit")
    (is (= "Move Automation" (model/op-label (update op :edits (comp vec rest)))))
    (is (identical? cue (model/apply-op cue (assoc op :edits []))) "no edit: no change")
    (is (identical? cue (model/apply-op cue (assoc op :edits [{:op :delete-clips :clip-ids #{pa-c1}}])))
        "only the two point ops")
    (is (identical? cue (model/apply-op cue (update op :edits conj {:op :delete-clips :clip-ids #{pa-c1}})))
        "one other op among them refuses the whole edit")
    (is (contains? model/op-types :edit-automation))))

(defn- add-curve [cue & {:as more}]
  (model/apply-op cue (merge {:op :add-param-curve :owner-id pa-t1 :effect-instance-id pa-e7 :param-key :hue :value 0.0
                              :track-id pa-t2 :clip-id pa-a3}
                             more)))

(deftest add-param-curve-test
  (let [cue (pa-show :timeline/length 24.0)
        added (add-curve cue)
        curve-track (model/find-track (:tracks added) pa-t2)
        item (some #(when (= pa-a3 (:id %)) %) (:items added))]
    (is (= [pa-t1 pa-t2 pa-f] (mapv :id (:tracks added))) "just after its owner, at its level")
    (is (= {:effect pa-e7 :key :hue} (:curve-of curve-track)))
    (is (= "Set Hue · Hue" (:name curve-track)))
    (is (= {:type :automation :param {:effect pa-e7 :key :hue} :points [[0.0 0.0]] :track-id pa-t2
            :timeline/start 0.0 :timeline/duration 24.0 :name "Set Hue · Hue"}
           (dissoc item :id)))
    (is (= [[0.0 0.5]] (:points (some #(when (= pa-a3 (:id %)) %) (:items (add-curve cue :value 180.0)))))
        ":value is the parameter's own: 180 of 0..360")
    (is (= 16.0 (:timeline/duration (some #(when (= pa-a3 (:id %)) %)
                                          (:items (add-curve (pa-show :items []))))))
        "an empty show: 16 beats")
    (testing "a folder's effect: its curve track goes after the folder"
      (let [folded (add-curve cue :owner-id pa-f :effect-instance-id :fe :param-key :x-scale :value 1.0)]
        (is (= [pa-t1 pa-f pa-t2] (mapv :id (:tracks folded))))
        (is (= [[0.0 0.6]] (:points (some #(when (= pa-a3 (:id %)) %) (:items folded)))))))
    (doseq [[why o] [["an existing curve for (e7 :hue)" {:track-id :other :clip-id :other}]
                     ["a clip effect" {:effect-instance-id pa-e1 :param-key :x-scale}]
                     ["a zone-stage effect" {:effect-instance-id pa-e9 :param-key :rate}]
                     ["a key with no number spec" {:owner-id pa-f :effect-instance-id :fe :param-key :uniform?}]
                     ["an effect not on its owner" {:owner-id pa-f}]
                     ["no track id: the caller mints it" {:track-id nil}]
                     ["no curve id" {:clip-id nil}]
                     ["a value that isn't finite" {:value ##Inf}]]]
      (let [base (if (= "an existing curve for (e7 :hue)" why) added cue)]
        (is (identical? base (add-curve base o)) why)))))

(deftest set-automation-points-extends-a-curve-test
  (let [cue (add-curve (pa-show :timeline/length 24.0))
        set-pts (fn [c edit & {:as more}] (model/apply-op c (merge {:op :set-automation-points :clip-id pa-a3 :edit edit} more)))
        item (fn [c] (some #(when (= pa-a3 (:id %)) %) (:items c)))]
    (is (= [[0.0 0.0] [10.0 0.5]] (:points (item (set-pts cue :add :point [10.0 0.5])))))
    (let [far (set-pts cue :add :point [30.0 0.5])]
      (is (= [[0.0 0.0] [30.0 0.5]] (:points (item far))))
      (is (= 30.0 (:timeline/duration (item far))) "the duration grows to cover the last point"))
    (is (= [[0.0 0.0] [0.0 0.5]] (:points (item (set-pts cue :add :point [-3.0 0.5])))) "beats stay at 0 or after")
    (is (identical? cue (set-pts cue :remove :index 0)) "removing the only point is refused: Delete removes the item")
    (is (identical? cue (model/apply-op cue {:op :set-automation-points :clip-id pa-c1 :edit :add :point [1.0 0.5]}))
        "not a :param curve")))

(deftest curve-tracks-take-no-clips-test
  (let [cue (add-curve (pa-show))
        tracks (:tracks cue)]
    (is (= pa-t1 (model/insert-track tracks pa-t2)) "new content skips a curve track")
    (is (= pa-t1 (:id (model/first-leaf-track (into [(model/find-track tracks pa-t2)] tracks)))))
    (is (identical? cue (model/apply-op cue {:op :set-clip-track :clip-id pa-c1 :track-id pa-t2})) "no clip onto it")
    (is (identical? cue (model/apply-op cue {:op :set-clip-track :clip-id pa-a3 :track-id pa-t1})) "and its curves stay on it")
    (is (= pa-t1 (:track-id (some #(when (= pa-c1 (:id %)) %)
                                  (:items (model/apply-op cue {:op :move-clips :clip-ids #{pa-c1} :delta 0.0 :to-track pa-t2}))))))))

(deftest curve-tracks-take-no-takes-and-record-nothing-test
  (let [cue (add-curve (pa-show))]
    (is (identical? cue (model/apply-op cue {:op :insert-take :track-id pa-t2})) "no take lane")
    (is (identical? cue (model/apply-op cue {:op :set-track-input :track-id pa-t2 :roles #{:hit}})) "no input to record")
    (is (identical? cue (model/add-take cue pa-t2 {:id :k :span [0.0 4.0] :mode :replace :items []})) "no pass lands on it")
    (is (= #{pa-t1 :ft} (model/clip-track-ids (:tracks cue))) "the tracks a clip can go on")
    (is (identical? cue (model/apply-op cue {:op :add-effect :track-id pa-t2 :effect-id :scale})) "no effect on it")))

(defn- pa-ids [cue]
  {:tracks (into #{} (map :id) (tree-seq #(seq (:items %)) :items {:items (:tracks cue)}))
   :items (into #{} (map :id) (:items cue))})

(deftest remove-effect-drops-its-curve-track-test
  (let [cue (add-curve (pa-show))
        removed (model/apply-op cue {:op :remove-effect :track-id pa-t1 :effect-instance-id pa-e7})]
    (is (contains? (:tracks (pa-ids cue)) pa-t2))
    (is (not (contains? (:tracks (pa-ids removed)) pa-t2)) "its curve track goes with it")
    (is (not (contains? (:items (pa-ids removed)) pa-a3)) "and its curve")
    (is (contains? (:items (pa-ids removed)) pa-c1) "a clip stays")
    (testing "another effect's curve stays"
      (let [two (add-curve cue :owner-id pa-f :effect-instance-id :fe :param-key :x-scale :value 1.0
                           :track-id :t-fe :clip-id :a-fe)
            one (model/apply-op two {:op :remove-effect :track-id pa-t1 :effect-instance-id pa-e7})]
        (is (= #{:t-fe} (set (filter #{pa-t2 :t-fe} (:tracks (pa-ids one))))))
        (is (contains? (:items (pa-ids one)) :a-fe))))
    (testing "a show with no orphan is itself"
      (is (identical? cue (model/normalize-timeline-cue cue))))
    (testing "an orphan opened from a file goes on normalize"
      (let [orphan (update cue :tracks (fn [ts] (mapv #(if (= pa-t1 (:id %)) (assoc % :effects []) %) ts)))]
        (is (not (contains? (:tracks (pa-ids (model/normalize-timeline-cue orphan))) pa-t2)))))
    (testing "a curve of a key the effect can't drive goes too"
      (let [bad (update cue :tracks (fn [ts] (mapv #(if (= pa-t2 (:id %)) (assoc % :curve-of {:effect pa-e7 :key :nope}) %) ts)))]
        (is (not (contains? (:tracks (pa-ids (model/normalize-timeline-cue bad))) pa-t2)))))))

(deftest delete-tracks-drops-curves-of-its-effects-test
  (let [cue (add-curve (pa-show))
        deleted (model/apply-op cue {:op :delete-tracks :track-ids #{pa-t1}})]
    (is (not (contains? (:tracks (pa-ids deleted)) pa-t2)) "the owner's curve track goes with it")
    (is (not (contains? (:items (pa-ids deleted)) pa-a3)))
    (testing "deleting a folder drops its effects' curves"
      (let [folded (add-curve cue :owner-id pa-f :effect-instance-id :fe :param-key :x-scale :value 1.0
                              :track-id :t-fe :clip-id :a-fe)
            gone (model/apply-op folded {:op :delete-tracks :track-ids #{pa-f}})]
        (is (not (contains? (:tracks (pa-ids gone)) :t-fe)))
        (is (not (contains? (:items (pa-ids gone)) :a-fe)))
        (is (contains? (:tracks (pa-ids gone)) pa-t2) "t1's curve stays")))
    (testing "deleting the curve track alone keeps the effect"
      (let [only (model/apply-op cue {:op :delete-tracks :track-ids #{pa-t2}})]
        (is (= [pa-e7 pa-e9] (mapv :id (:effects (model/find-track (:tracks only) pa-t1)))))))))

(deftest automate-reuses-an-empty-curve-track-test
  (let [cue (add-curve (pa-show :timeline/length 24.0))
        emptied (model/apply-op cue {:op :delete-clips :clip-ids #{pa-a3}})
        again (add-curve emptied :track-id :t-new :clip-id :a-new)
        item (some #(when (= :a-new (:id %)) %) (:items again))]
    (is (some? (model/find-track (:tracks emptied) pa-t2)) "its track stays when its last curve goes")
    (is (= pa-t2 (:track-id item)) "the new curve goes on it")
    (is (nil? (model/find-track (:tracks again) :t-new)) "and no track is added")
    (is (= [pa-t1 pa-t2 pa-f] (mapv :id (:tracks again))))
    (testing "a curve track of another parameter isn't reused"
      (let [other (add-curve emptied :effect-instance-id :fe :owner-id pa-f :param-key :x-scale :value 1.0
                             :track-id :t-fe :clip-id :a-fe)]
        (is (= :t-fe (:track-id (some #(when (= :a-fe (:id %)) %) (:items other)))))))))

(defn- pa-overridden []
  (-> (add-curve (pa-show))
      (set-env :add :point [4.0 0.5])
      (update :items (fn [items] (mapv (fn [it]
                                         (if (= pa-c1 (:id it))
                                           (assoc-in it [:effects 0 :automation-off] #{:x-scale})
                                           it))
                                       items)))
      (update :tracks (fn [ts] (mapv #(if (= pa-t1 (:id %)) (assoc-in % [:effects 0 :automation-off] #{:hue}) %) ts)))))

(defn- pa-off [cue] (automation/off-keys cue))

(deftest re-enable-automation-test
  (let [cue (pa-overridden)]
    (is (= #{[pa-e1 :x-scale] [pa-e7 :hue]} (pa-off cue)))
    (is (= #{[pa-e7 :hue]} (pa-off (model/apply-op cue {:op :re-enable-automation :effect-instance-id pa-e1 :param-key :x-scale}))))
    (is (= #{[pa-e1 :x-scale]} (pa-off (model/apply-op cue {:op :re-enable-automation :effect-instance-id pa-e7 :param-key :hue}))))
    (is (identical? cue (model/apply-op cue {:op :re-enable-automation :effect-instance-id pa-e1 :param-key :y-scale})))
    (is (= "Re-Enable Automation" (model/op-label {:op :re-enable-automation})))))

(deftest re-enable-all-automation-test
  (let [cue (pa-overridden)]
    (is (= #{} (pa-off (model/apply-op cue {:op :re-enable-all-automation}))))
    (is (= "Re-Enable Automation" (model/op-label {:op :re-enable-all-automation})))
    (let [none (pa-show)]
      (is (identical? none (model/apply-op none {:op :re-enable-all-automation}))))))

(deftest point-op-re-enables-test
  (let [cue (pa-overridden)]
    (is (= #{[pa-e7 :hue]} (pa-off (set-env cue :add :point [6.0 0.2]))) "an envelope point added")
    (is (= #{[pa-e7 :hue]} (pa-off (set-env cue :move :index 0 :point [5.0 0.2]))) "moved")
    (is (= #{[pa-e7 :hue]} (pa-off (set-env cue :draw :points [[3.0 0.1] [5.0 0.3]]))) "drawn")
    (is (= #{[pa-e1 :x-scale]} (pa-off (model/apply-op cue {:op :set-automation-points :clip-id pa-a3 :edit :add :point [8.0 0.5]})))
        "a curve point added")
    (is (identical? cue (set-env cue :remove :index 5)) "an edit that changes nothing re-enables nothing")
    (testing "removing an envelope's last point drops its override with it"
      (is (= #{[pa-e7 :hue]} (pa-off (set-env cue :remove :index 0)))))))

(deftest normal-form-drops-stale-overrides-test
  (let [stale (update-in (pa-show) [:items 0 :effects 0] assoc :automation-off #{:x-scale})]
    (is (nil? (get-in (model/normalize-timeline-cue stale) [:items 0 :effects 0 :automation-off]))
        "no envelope, no curve: the override goes")))

(defn- add-fader [cue & {:as more}]
  (model/apply-op cue (merge {:op :add-fader-curve :track-id pa-t1 :slot :slider-1
                              :curve-track-id :tf :clip-id :af}
                             more)))

(deftest add-fader-curve-test
  (let [cue (pa-show :timeline/length 24.0)
        added (add-fader cue)
        track (model/find-track (:tracks added) :tf)
        item (some #(when (= :af (:id %)) %) (:items added))]
    (is (= [pa-t1 :tf pa-f] (mapv :id (:tracks added))) "a curve track just after the track")
    (is (= {:slot :slider-1} (:curve-of track)))
    (is (= "Intensity" (:name track)))
    (is (= {:type :automation :slot :slider-1 :name "Intensity" :points [[0.0 1.0]] :track-id :tf
            :timeline/start 0.0 :timeline/duration 24.0}
           (dissoc item :id)))
    (is (= "Add Fader Curve" (model/op-label {:op :add-fader-curve})))
    (testing "its points are edited as a param curve's"
      (is (= [[0.0 1.0] [8.0 0.25]]
             (:points (some #(when (= :af (:id %)) %)
                            (:items (model/apply-op added {:op :set-automation-points :clip-id :af :edit :add :point [8.0 0.25]})))))))
    (testing "it outlives normal form: it drives a fader, not an effect"
      (is (some? (model/find-track (:tracks (model/normalize-timeline-cue added)) :tf))))
    (testing "a second for the slot is refused; Morph is its own"
      (is (identical? added (add-fader added :curve-track-id :tf2 :clip-id :af2)))
      (is (= "Morph" (:name (model/find-track (:tracks (add-fader added :slot :slider-2 :curve-track-id :tm :clip-id :am)) :tm)))))
    (doseq [[why o] [["an unknown slot" {:slot :slider-9}]
                     ["a curve track" {:track-id :tf}]]]
      (is (identical? (if (= why "a curve track") added cue) (add-fader (if (= why "a curve track") added cue) o)) why))))

(deftest an-unregistered-effect-keeps-its-curves-test
  (let [cue (model/normalize-timeline-cue
             {:editor-type :timeline
              :tracks [{:id pa-t1 :type :track :name "Track 1"
                        :effects [{:id pa-e7 :effect-id :from-an-addon-not-loaded :enabled? true :params {:amount 0.5}}]}
                       {:id pa-t2 :type :track :name "Curve" :curve-of {:effect pa-e7 :key :amount}}]
              :items [{:id pa-a3 :type :automation :param {:effect pa-e7 :key :amount} :points [[0.0 0.5]]
                       :track-id pa-t2 :timeline/start 0.0 :timeline/duration 16.0}]})]
    (is (some? (model/find-track (:tracks cue) pa-t2)) "normal form doesn't read the effect registry to drop it")
    (is (some #(= pa-a3 (:id %)) (:items cue)))))
