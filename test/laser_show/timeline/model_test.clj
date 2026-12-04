(ns laser-show.timeline.model-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.model :as model]))

(deftest track-group?-test
  (testing "identifies groups correctly"
    (is (model/track-group? {:type :group}))
    (is (model/track-group? {:type :track :items []}))
    (is (not (model/track-group? {:type :track})))))

(deftest flatten-visible-tracks-test
  (testing "flattens and inherits targets; collapsed folders hide their children"
    (let [tracks [{:id "t1"
                   :type :track
                   :target :zone/a}
                  {:id "g1"
                   :type :group
                   :target :zone/b
                   :items [{:id "t2"
                            :type :track} ;; Should inherit :zone/b
                           {:id "t3"
                            :type :track
                            :target :zone/c}]} ;; Should override to :zone/c
                  {:id "g2"
                   :type :group
                   :collapsed? true
                   :target [:graphics :zone/d]
                   :items [{:id "t4"
                            :type :track}]}
                  {:id "t5" :type :track}] ;; Children hidden, but group row remains
          result (model/flatten-visible-tracks tracks)]

      (is (= 6 (count result)) "t1, g1, t2, t3, g2, t5")
      (is (= ["t1" "g1" "t2" "t3" "g2" "t5"] (mapv :id result)))
      (is (= [:zone/a :zone/b :zone/b :zone/c [:graphics :zone/d] nil] (mapv :target result))
          "each row its effective target; nil at the top: the cue's"))))

(deftest flatten-visible-tracks-hidden-descendants-test
  (let [tracks [{:id :f :type :group :collapsed? true
                 :items [{:id :t1 :type :track}
                         {:id :g :type :group :items [{:id :t2 :type :track}]}]}
                {:id :open :type :group :items [{:id :t3 :type :track}]}]
        rows (model/flatten-visible-tracks tracks)]
    (is (= [:f :open :t3] (mapv :id rows)))
    (is (= #{:t1 :g :t2} (:hidden-descendants (first rows))))
    (is (nil? (:hidden-descendants (second rows))))))

(deftest first-leaf-track-test
  (testing "finds the first non-group track at any depth"
    (let [tracks [{:id "g1"
                   :type :group
                   :items []} ;; Empty group, should skip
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
          cue-chain {:target :zone/b
                     :items [{:id "item1" :effects []}
                             {:id "item2" :target :auto/left :effects []}
                             {:id "item3" :target :auto/left :effects []}
                             {:id "item4" :target [:zone/a :graphics] :effects []}]}
          result (model/auto-initialize-tracks cue-chain names)
          tracks (:tracks result)
          items (:items result)]
      (is (= ["Default" "Left" "A + Graphics"] (mapv :name tracks)) "Default first, then by first use")
      (is (= [nil :auto/left [:graphics :zone/a]] (mapv :target tracks)) "each folder its target; Default none")
      (is (every? #(= :group (:type %)) tracks))
      (is (every? #(= 1 (count (:items %))) tracks) "one track in each")
      (is (not-any? #(contains? (first (:items %)) :target) tracks) "the tracks inherit their folder's")
      (let [track-of (into {} (map (fn [f] [(:target f) (:id (first (:items f)))])) tracks)]
        (is (= [(track-of nil) (track-of :auto/left) (track-of :auto/left) (track-of [:graphics :zone/a])]
               (mapv :track-id items))
            "each item on its target's track"))
      (is (= [nil :auto/left :auto/left [:zone/a :graphics]] (mapv :target items)) "the items keep their own")
      (is (= :zone/b (:target result)) "and the cue its own, so it still inherits it")))
  (testing "nothing set anywhere: one Default folder"
    (is (= ["Default"] (mapv :name (:tracks (model/auto-initialize-tracks {:items [{:id 1}]} {})))))))

(deftest target-ops-test
  (let [cue {:editor-type :timeline
             :tracks [{:id :f :type :group :items [{:id :t :type :track}]}]
             :items [{:id :c :type :preset :track-id :t :timeline/start 0.0 :timeline/duration 4.0}]}
        track-target (model/apply-op cue {:op :set-track-target :id :f :target [:zone/b :zone/a]})
        clip-target (model/apply-op track-target {:op :set-clip-target :id :c :target :graphics})]
    (is (= [:zone/a :zone/b] (get-in track-target [:tracks 0 :target])) "in normal form")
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
      (is (= :zone/c (:target (model/create-track {:target :zone/c}))))
      (is (not (contains? (model/create-track {}) :target)))
      (is (= "Track" (:name (model/create-track {:target :zone/c}))) "named Track, not after a zone"))))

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

(deftest normalize-migrates-disabled-tracks-to-muted-test
  (let [cue (model/normalize-timeline-cue
             {:editor-type :timeline
              :tracks [{:id :f :type :group :enabled? true
                        :items [{:id :t1 :type :track :enabled? false}]}]
              :items []})]
    (is (= [{:id :f :type :group :items [{:id :t1 :type :track :muted? true}]}]
           (:tracks cue)))))

(defn- random-cue [^java.util.Random rnd]
  (let [pick (fn [& xs] (nth xs (.nextInt rnd (count xs))))
        leaf-ids [:t1 :t2]
        item (fn [i]
               (cond-> {:id i :type (pick :preset :group)}
                 (.nextBoolean rnd) (assoc :timeline/start (pick -1.0 0.0 2.5 7.0))
                 (.nextBoolean rnd) (assoc :timeline/duration (pick 0.0 0.01 1.0 4.0))
                 (.nextBoolean rnd) (assoc :track-id (pick :t1 :t2 :f :gone nil))))]
    {:editor-type :timeline
     :tracks (pick [] [{:id :t1 :type :track}]
                   [{:id :f :type :group :enabled? (.nextBoolean rnd)
                     :items (mapv (fn [id] {:id id :type :track}) leaf-ids)}])
     :items (mapv item (range (.nextInt rnd 4)))}))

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
          (is (contains? leaf-ids (:track-id item))))))))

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

(deftest parent-track-test
  (let [tracks [{:id :f :type :group :items [{:id :t1 :type :track}]} {:id :t2 :type :track}]]
    (is (= :f (:id (model/parent-track tracks :t1))))
    (is (nil? (model/parent-track tracks :t2)))
    (is (nil? (model/parent-track tracks :missing)))))

(defn- legacy-in-timeline-window?
  "frame_service/in-timeline-window? before Phase 2, copied verbatim."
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

;; apply-op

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
  ;; Every timing number in a show is finite (improvement review 01 #3): an
  ;; op that would write NaN, an infinity or a value that isn't a number
  ;; changes nothing, so it makes no undo step either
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
      ;; An op performance recording adds keeps a time under its own key
      ;; (:split-clips :at, :comp :end, :quantize :grid): it can't reopen
      ;; the hole by being left out of the list. :index and :fps too
      (doseq [op [{:op :set-tempo :bpm 128.0 :at ##NaN}
                  {:op :set-length :beats 8.0 :snap? false :grid ##Inf}
                  {:op :add-effect :clip-id :a :effect-id :scale :effect-instance-id :n :index ##NaN}
                  {:op :add-effect :clip-id :a :effect-id :scale :effect-instance-id :n :index ##-Inf}
                  {:op :set-tc-fps :fps ##Inf}]]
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
  ;; The inspector's Start field sends where the clip starts, not a delta
  ;; from the clip as it rendered: the same op twice moves it once
  (let [c (op-cue (clip :a 1.0 4.0 :t1) (clip :b 6.0 2.0 :t1))
        move #(model/apply-op %1 (merge {:op :move-clips :clip-ids #{:a :b} :anchor-id :b} %2) q)
        starts #(mapv :timeline/start (:items %))]
    (is (= [5.0 10.0] (starts (move c {:start 10.0}))) "the anchor at the start, the other keeps its offset")
    (is (= (move c {:start 10.0}) (move (move c {:start 10.0}) {:start 10.0})) "twice is once")
    (is (= [5.0 10.0] (starts (move c {:start 10.1}))) "snapped where the anchor lands")
    (is (= [0.0 5.0] (starts (move c {:start 0.0}))) "the earliest stays at >= 0")
    (is (= [1.0 6.0] (starts (move c {:start 6.0 :delta 3.0}))) "a start wins over a delta")))

(deftest trim-end-to-a-length-test
  ;; The inspector's Length field sends the length typed, and the clip's end
  ;; is worked out from where it starts when the op applies: a Length
  ;; committed after a Start, before a render, keeps the length typed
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
        beats #(- (* 0.25 (.nextInt rnd 80)) 4.0)]
    (case (.nextInt rnd 12)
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
      11 {:op :trim-loop-end :to (beats)})))

(deftest apply-op-output-is-normalized-test
  (let [rnd (java.util.Random. 1234)]
    (loop [cue (op-cue (clip :a 0.0 4.0 :t1)) step 0]
      (when (< step 500)
        (let [op (random-op rnd cue)
              cue' (model/apply-op cue op q)
              leaves (model/leaf-track-ids (:tracks cue'))]
          (is (identical? cue' (model/normalize-timeline-cue cue')) (pr-str op))
          (doseq [c (:items cue')]
            (is (contains? leaves (:track-id c)) (pr-str op c)))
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
