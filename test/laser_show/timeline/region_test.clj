(ns laser-show.timeline.region-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.param-curves :as curves]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.takes :as takes]))

(def ^:private t1 (java.util.UUID/fromString "00000000-0000-0000-0000-000000000001"))
(def ^:private t2 (java.util.UUID/fromString "00000000-0000-0000-0000-000000000002"))
(def ^:private c1 (java.util.UUID/fromString "00000000-0000-0000-0000-000000000011"))
(def ^:private c2 (java.util.UUID/fromString "00000000-0000-0000-0000-000000000012"))

(defn- make-clip [id track start dur]
  (assoc (cue-chains/create-preset-instance :circle {})
         :id id :track-id track
         :timeline/start (double start)
         :timeline/duration (double dur)))

(defn- make-cue [items]
  {:editor-type :timeline
   :tracks [{:id t1 :type :track :name "T1" :collapsed? false}
            {:id t2 :type :track :name "T2" :collapsed? false}]
   :items (vec items)})

(defn- spans [cue track]
  (->> (:items cue)
       (filter #(= track (:track-id %)))
       (sort-by takes/start-of)
       (mapv (juxt takes/start-of takes/end-of))))

(deftest slice-cuts-at-both-edges-test
  (let [cue (make-cue [(make-clip c1 t1 0.0 8.0)])
        sliced (region/slice cue [{:track t1 :from 2.0 :to 4.0}])]
    (is (= [[0.0 2.0] [2.0 4.0] [4.0 8.0]] (spans sliced t1)))
    (is (= 3 (count (distinct (map :id (:items sliced))))) "each piece has a fresh unique id")))

(deftest clear-removes-inside-region-test
  (let [cue (make-cue [(make-clip c1 t1 0.0 8.0)])
        cleared (region/clear cue [{:track t1 :from 2.0 :to 4.0}])]
    (is (= [[0.0 2.0] [4.0 8.0]] (spans cleared t1)))))

(deftest duplicate-advances-the-selection-test
  (let [cue (make-cue [(make-clip c1 t1 0.0 4.0)])
        r1 (region/duplicate-result cue [{:track t1 :from 0.0 :to 4.0}])
        rs2 (region/selection->regions (:cue r1) (:selection r1))
        r2 (region/duplicate-result (:cue r1) rs2)]
    (is (= {:from 4.0 :to 8.0 :lanes [{:track t1 :take nil}]} (:selection r1)))
    (is (= [[0.0 4.0] [4.0 8.0] [8.0 12.0]] (spans (:cue r2) t1)))
    (is (= {:from 8.0 :to 12.0 :lanes [{:track t1 :take nil}]} (:selection r2)))))

(deftest paste-overwrites-test
  (let [cue (make-cue [(make-clip c1 t1 0.0 4.0)
                       (make-clip c2 t1 4.0 4.0)])
        clip (region/copy cue [{:track t1 :from 0.0 :to 4.0}])
        pasted (region/paste cue clip 2.0 t1)]
    (is (= [[0.0 2.0] [2.0 6.0] [6.0 8.0]] (spans pasted t1)))
    (is (= 2.0 (takes/clip-offset (last (sort-by takes/start-of (:items pasted)))))
        "trimmed remainder keeps its content in place")))

(deftest move-clips-overwrites-test
  (let [cue (make-cue [(make-clip c1 t1 0.0 4.0)
                       (make-clip c2 t1 4.0 4.0)])
        moved (model/apply-op cue {:op :move-clips :clip-ids #{c1} :delta 2.0 :snap? false})]
    (is (= [[2.0 6.0] [6.0 8.0]] (spans moved t1)))))

(deftest slice-changes-no-frame-test
  (let [cue (make-cue [(make-clip c1 t1 0.0 8.0)])
        sliced (region/slice cue [{:track t1 :from 2.0 :to 5.0}])
        active-origin (fn [c beat]
                        (some->> (:items c)
                                 (filter #(and (<= (takes/start-of %) beat) (< beat (takes/end-of %))))
                                 first
                                 takes/origin))]
    (doseq [b [0.0 1.5 2.0 3.5 5.0 7.9]]
      (is (= (active-origin cue b) (active-origin sliced b)) (str "beat " b)))))

(deftest copy-clear-paste-round-trip-test
  (let [cue (make-cue [(make-clip c1 t1 1.0 5.0)
                       (make-clip c2 t2 2.0 3.0)])
        rs [{:track t1 :from 2.0 :to 4.0}
            {:track t2 :from 2.0 :to 4.0}]
        clip (region/copy cue rs)
        cleared (region/clear cue rs)
        restored (region/paste cleared clip 2.0 t1)]
    (is (= [[1.0 2.0] [2.0 4.0] [4.0 6.0]] (spans restored t1)))
    (is (= [[2.0 4.0] [4.0 5.0]] (spans restored t2)))))

(defn- gen-region-step [^java.util.Random rng]
  (let [half-beats (fn [n] (* 0.5 (.nextInt rng n)))
        track (fn [] (if (zero? (.nextInt rng 2)) t1 t2))
        from (half-beats 16)
        to (+ from 0.5 (half-beats 8))]
    (case (.nextInt rng 10)
      0 [:slice (track) from to]
      1 [:clear (track) from to]
      2 [:duplicate (track) from to]
      3 [:move (track) from to (- (half-beats 9) 2.0) (track)]
      4 [:paste (track) from to (half-beats 24) (track)]
      5 [:consolidate (track) from to]
      6 [:insert-silence from (- to from)]
      7 [:delete-time from to]
      8 [:duplicate-time from to]
      9 [:paste-time from to (half-beats 24)])))

(defn- run-region-step [cue [op a b c d e]]
  (let [regions [{:track a :from b :to c}]]
    (case op
      :slice (region/slice cue regions)
      :clear (region/clear cue regions)
      :duplicate (region/duplicate cue regions)
      :move (region/move cue regions d e nil)
      :paste (if-let [clip (region/copy cue regions)] (region/paste cue clip d e) cue)
      :consolidate (region/consolidate cue regions)
      :insert-silence (region/insert-silence cue a b)
      :delete-time (region/delete-time cue a b)
      :duplicate-time (region/duplicate-time cue a b)
      :paste-time (if-let [clip (region/copy-time cue a b)] (region/paste-time cue clip c) cue))))

(defn- region-walk-problem [cue]
  (or (some (fn [track]
              (some (fn [[[_ end] [start _] :as pair]] (when (> (double end) (+ (double start) 1e-9)) [:overlap pair]))
                    (partition 2 1 (spans cue track))))
            [t1 t2])
      (some (fn [item] (when-not (< -1e-9 (takes/start-of item) (takes/end-of item)) [:span item])) (:items cue))
      (when-not (apply distinct? nil (map :id (:items cue))) [:same-id (mapv :id (:items cue))])))

(defn- replay-region-walk [steps]
  (loop [cue (assoc (make-cue [(make-clip c1 t1 0.0 4.0) (make-clip c2 t2 2.0 4.0)]) :timeline/length 16.0)
         [step & more] steps
         i 0]
    (when step
      (let [cue (run-region-step cue step)]
        (if-let [problem (region-walk-problem cue)]
          {:step i :problem problem}
          (recur cue more (inc i)))))))

(deftest region-commands-keep-clips-apart-walk-test
  (doseq [seed (walk/seeds "REGION_FUZZ" [42 1 2 3 4])]
    (let [rng (java.util.Random. (long seed))
          steps (vec (repeatedly 40 #(gen-region-step rng)))
          failure (replay-region-walk steps)]
      (is (nil? failure)
          (when failure
            (str "REGION_FUZZ_SEED=" seed ": " (:problem failure)
                 "\nshrunk: " (pr-str (:steps (walk/shrink steps replay-region-walk)))))))))

(deftest moving-time-carries-track-automation-test
  (let [e1 (java.util.UUID/fromString "00000000-0000-0000-0000-0000000000e1")
        cue {:editor-type :timeline
             :tracks [{:id t1 :type :track :name "T1"
                       :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                                  :automation {:x-scale [[0.0 0.1] [2.5 0.6] [3.5 0.9] [10.0 0.2]]}}]}
                      {:id t2 :type :track :name "T2"}]
             :items [(make-clip c1 t1 2.0 2.0)]}
        same-track (region/move cue [{:track t1 :from 2.0 :to 4.0}] 6.0 t1 nil)
        pts-same (get-in same-track [:tracks 0 :effects 0 :automation :x-scale])
        other-track (region/move cue [{:track t1 :from 2.0 :to 4.0}] 6.0 t2 nil)
        pts-other (get-in other-track [:tracks 0 :effects 0 :automation :x-scale])]
    (is (= [[0.0 0.1] [8.5 0.6] [9.5 0.9]] (filterv (fn [[b _]] (or (<= b 0.0) (<= 8.5 b 9.5))) pts-same))
        "same-track move carries points under [2,4) to [8,10)")
    (is (<= (Math/abs (- (second (first pts-same)) 0.1)) 1e-9))
    (is (<= (Math/abs (- 0.3 (curves/value-at pts-same 1.0))) 1e-9)
        "value outside both ranges stays unchanged")
    (is (= [[0.0 0.1] [2.5 0.6] [3.5 0.9] [10.0 0.2]] pts-other) "cross-track move leaves track automation in place")))

(deftest insert-silence-delete-time-and-consolidate-test
  (let [cue (assoc (make-cue [(make-clip c1 t1 0.0 4.0) (make-clip c2 t1 4.0 4.0)])
                   :timeline/length 8.0)
        with-silence (region/insert-silence cue 2.0 4.0)
        deleted (region/delete-time with-silence 2.0 6.0)
        consolidated (region/consolidate cue [{:track t1 :from 0.0 :to 8.0}])]
    (is (= [[0.0 2.0] [6.0 8.0] [8.0 12.0]] (spans with-silence t1)))
    (is (= 12.0 (:timeline/length with-silence)))
    (is (= [[0.0 2.0] [2.0 4.0] [4.0 8.0]] (spans deleted t1)))
    (is (= 8.0 (:timeline/length deleted)))
    (is (= [[0.0 8.0]] (spans consolidated t1)))))

(deftest duplicate-with-empty-top-lane-keeps-row-test
  (let [t3 (java.util.UUID/fromString "00000000-0000-0000-0000-000000000003")
        cue {:editor-type :timeline
             :tracks [{:id t1 :type :track :name "T1"}
                      {:id t2 :type :track :name "T2"}
                      {:id t3 :type :track :name "T3"}]
             :items [(make-clip c1 t2 0.0 4.0)]}
        res (region/duplicate-result cue [{:track t1 :from 0.0 :to 4.0}
                                          {:track t2 :from 0.0 :to 4.0}])]
    (is (= [[0.0 4.0] [4.0 8.0]] (spans (:cue res) t2)) "copy stays on T2, not shifted down to T3")
    (is (= [] (spans (:cue res) t3)))))

(deftest multi-track-move-carries-each-tracks-automation-test
  (let [e1 (java.util.UUID/fromString "00000000-0000-0000-0000-0000000000e1")
        e2 (java.util.UUID/fromString "00000000-0000-0000-0000-0000000000e2")
        cue {:editor-type :timeline
             :tracks [{:id t1 :type :track :name "T1"
                       :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                                  :automation {:x-scale [[0.0 0.0] [2.5 0.6] [8.0 1.0]]}}]}
                      {:id t2 :type :track :name "T2"
                       :effects [{:id e2 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                                  :automation {:x-scale [[0.0 0.0] [3.0 0.8] [8.0 1.0]]}}]}]
             :items [(make-clip c1 t1 2.0 2.0) (make-clip c2 t2 2.0 2.0)]}
        moved (region/move cue [{:track t1 :from 2.0 :to 4.0}
                                {:track t2 :from 2.0 :to 4.0}] 6.0 nil nil)
        pts1 (get-in moved [:tracks 0 :effects 0 :automation :x-scale])
        pts2 (get-in moved [:tracks 1 :effects 0 :automation :x-scale])]
    (is (some #(= [8.5 0.6] %) pts1))
    (is (some #(= [9.0 0.8] %) pts2))))

(deftest insert-silence-delete-time-folder-automation-and-loop-test
  (let [f1 (java.util.UUID/fromString "00000000-0000-0000-0000-0000000000f1")
        fe (java.util.UUID/fromString "00000000-0000-0000-0000-0000000000fe")
        cue {:editor-type :timeline
             :loop {:enabled? true :start 4.0 :duration 4.0}
             :timeline/length 12.0
             :tracks [{:id f1 :type :group :name "Folder"
                       :effects [{:id fe :effect-id :set-hue :enabled? true :params {:hue 0.0}
                                  :automation {:hue [[0.0 0.0] [6.0 0.5] [12.0 1.0]]}}]
                       :items [{:id t1 :type :track :name "T1"}]}]
             :items [(make-clip c1 t1 0.0 8.0)]}
        with-sil (region/insert-silence cue 2.0 4.0)
        fpts-sil (get-in with-sil [:tracks 0 :effects 0 :automation :hue])
        deleted (region/delete-time with-sil 2.0 6.0)
        fpts-del (get-in deleted [:tracks 0 :effects 0 :automation :hue])]
    (is (= {:enabled? true :start 8.0 :duration 4.0} (:loop with-sil)))
    (is (some #(= [10.0 0.5] %) fpts-sil))
    (is (= {:enabled? true :start 4.0 :duration 4.0} (:loop deleted)))
    (is (some #(= [6.0 0.5] %) fpts-del))))

(deftest consolidate-preserves-offset-and-multiple-clips-test
  (let [single-cue (make-cue [(assoc (make-clip c1 t1 2.0 4.0) :timeline/offset 1.5)])
        c-single (first (:items (region/consolidate single-cue [{:track t1 :from 2.0 :to 6.0}])))
        multi-cue (make-cue [(make-clip c1 t1 0.0 2.0) (make-clip c2 t1 2.0 2.0)])
        c-multi (first (:items (region/consolidate multi-cue [{:track t1 :from 0.0 :to 4.0}])))]
    (is (= 1.5 (:timeline/offset c-single)) "single clip keeps its offset")
    (is (= :group (:type c-multi)) "multiple clips consolidate into a group keeping all children")
    (is (= 2 (count (:items c-multi))))))

(deftest duplicate-time-on-empty-span-inserts-silence-test
  (let [cue (assoc (make-cue [(make-clip c1 t1 4.0 4.0)]) :timeline/length 8.0)
        dup (region/duplicate-time cue 0.0 2.0)]
    (is (= [[6.0 10.0]] (spans dup t1)))
    (is (= 10.0 (:timeline/length dup)))))

(def ^:private hue-id #uuid "00000000-0000-0000-0000-0000000000e7")
(def ^:private folder-hue-id #uuid "00000000-0000-0000-0000-0000000000e8")
(def ^:private folder-id #uuid "00000000-0000-0000-0000-0000000000f1")

(defn- automated-show [track-points folder-points master-points]
  (model/normalize-timeline-cue
   {:editor-type :timeline
    :timeline/length 24.0
    :master {:automation {:slider-1 master-points}}
    :tracks [{:id folder-id :type :group :name "Folder"
              :effects [{:id folder-hue-id :effect-id :set-hue :enabled? true :params {:hue 0.0}
                         :automation {:hue folder-points}}]
              :items [{:id t1 :type :track :name "T1"
                       :effects [{:id hue-id :effect-id :set-hue :enabled? true :params {:hue 0.0}
                                  :automation {:hue track-points}}]}]}
             {:id t2 :type :track :name "T2"}]
    :items [(make-clip c1 t1 8.0 4.0)]}))

(defn- track-hue [cue] (get-in cue [:tracks 0 :items 0 :effects 0 :automation :hue]))
(defn- folder-hue [cue] (get-in cue [:tracks 0 :effects 0 :automation :hue]))
(defn- intensity [cue] (get-in cue [:master :automation :slider-1]))

(def ^:private all-curves {"track" track-hue "folder" folder-hue "Master" intensity})

(def ^:private three-points [[0.0 1.0] [8.0 0.0] [16.0 1.0]])

(deftest time-commands-carry-every-envelope-and-master-test
  (let [cue (automated-show three-points three-points three-points)
        op (fn [o] (model/apply-op cue o))]
    (doseq [[label points-of] all-curves]
      (testing label
        (is (= [[0.0 1.0] [4.0 0.5] [8.0 0.5] [12.0 0.0] [20.0 1.0]]
               (points-of (op {:op :insert-silence :at 4.0 :duration 4.0})))
            "Insert Silence holds the value there and moves what follows")
        (is (= [[0.0 0.5] [4.0 0.0] [12.0 1.0]] (points-of (op {:op :delete-time :from 0.0 :to 4.0})))
            "Delete Time from the start")
        (is (= [[0.0 1.0] [4.0 0.5] [8.0 1.0]] (points-of (op {:op :delete-time :from 4.0 :to 12.0})))
            "Delete Time inside")
        (is (= [[0.0 1.0] [8.0 0.0] [12.0 0.5] [12.0 0.0] [16.0 0.5] [20.0 1.0]]
               (points-of (op {:op :duplicate-time :from 8.0 :to 12.0})))
            "Duplicate Time plays the stretch twice")
        (is (= [[0.0 0.0] [4.0 0.5] [4.0 1.0] [12.0 0.0] [20.0 1.0]]
               (points-of (op {:op :paste-time :clip (region/copy-time cue 8.0 12.0) :at 0.0})))
            "Paste Time lays the copied points at the start")))))

(deftest cut-time-then-paste-time-restores-the-show-test
  (let [points [[0.0 1.0] [8.0 0.0 0.5] [10.0 0.75 :step] [11.0 0.25] [16.0 1.0]]
        cue (automated-show points points points)
        clip (region/copy-time cue 7.0 12.0)
        cut (model/apply-op cue {:op :delete-time :from 7.0 :to 12.0})
        back (model/apply-op cut {:op :paste-time :clip clip :at 7.0})]
    (is (region/valid-clipboard-region? clip))
    (is (= [[8.0 12.0]] (spans back t1)))
    (is (= 24.0 (:timeline/length back)))
    (doseq [[label points-of] all-curves
            beat (range 0.0 20.0 0.25)]
      (is (< (Math/abs (- (curves/value-at (points-of cue) beat) (curves/value-at (points-of back) beat))) 1e-9)
          (str label " at " beat)))))

(deftest time-commands-keep-jumps-and-ends-test
  (let [op (fn [points o] (intensity (model/apply-op (automated-show three-points three-points points) o)))]
    (is (= [[4.0 0.2] [12.0 0.6]] (op [[4.0 0.2] [12.0 0.6]] {:op :insert-silence :at 12.0 :duration 4.0}))
        "at the last point: what follows holds it already")
    (is (= [[8.0 0.2] [16.0 0.6]] (op [[4.0 0.2] [12.0 0.6]] {:op :insert-silence :at 2.0 :duration 4.0}))
        "before the first point: all of them move")
    (is (= [[0.0 0.2] [8.0 0.2] [12.0 0.2] [12.0 0.9]]
           (op [[0.0 0.2] [8.0 0.2] [8.0 0.9]] {:op :insert-silence :at 8.0 :duration 4.0}))
        "at a jump: the old value holds, then it jumps")
    (is (= [[0.0 1.0] [8.0 1.0] [8.0 0.0]] (op [[0.0 1.0] [10.0 1.0] [12.0 0.0]] {:op :delete-time :from 8.0 :to 16.0}))
        "a fade cut out: what followed it stays dark")
    (is (= [[4.0 0.2] [12.0 0.6]] (op [[4.0 0.2] [12.0 0.6]] {:op :delete-time :from 14.0 :to 16.0})))))

(deftest a-time-clip-of-automation-alone-pastes-test
  (let [cue (assoc (automated-show three-points three-points three-points) :items [])
        clip (region/copy-time cue 0.0 4.0)
        pasted (model/apply-op cue {:op :paste-time :clip clip :at 8.0})]
    (let [copied (clipboard/region-clip clip 1)]
      (is (= copied (clipboard/<-system-text (clipboard/->system-text copied))) "it survives the OS clipboard"))
    (is (= [[0.0 1.0] [8.0 0.0] [8.0 1.0] [12.0 0.5] [12.0 0.0] [20.0 1.0]] (intensity pasted)))
    (testing "a clip whose automation isn't points is refused"
      (doseq [bad [(assoc clip :master {:slider-1 [[[0.0 ##NaN]]]}) (assoc clip :master 7)
                   (assoc clip :envelopes {t1 {hue-id {:hue 3}}}) (assoc clip :envelopes {t1 [[]]})]]
        (is (not (region/valid-clipboard-region? bad)))
        (is (identical? cue (model/apply-op cue {:op :paste-time :clip bad :at 8.0})))))))

(deftest duplicate-time-keeps-clips-on-their-tracks-test
  (let [cue (assoc (make-cue [(make-clip c1 t2 0.0 4.0)]) :timeline/length 4.0)
        dup (region/duplicate-time cue 0.0 4.0)]
    (is (= [] (spans dup t1)) "the first track has no clip, and gets none")
    (is (= [[0.0 4.0] [4.0 8.0]] (spans dup t2)))))

(deftest paste-time-after-a-reorder-loses-no-clip-test
  (let [cue (assoc (make-cue [(make-clip c1 t1 0.0 4.0) (make-clip c2 t2 0.0 2.0)]) :timeline/length 4.0)
        clip (region/copy-time cue 0.0 4.0)
        pasted (region/paste-time (update cue :tracks (comp vec rseq)) clip 4.0)]
    (is (= [[0.0 4.0] [4.0 8.0]] (spans pasted t1)))
    (is (= [[0.0 2.0] [4.0 6.0]] (spans pasted t2)) "each clip back on its own track")))

(deftest cutting-a-bent-segment-keeps-what-follows-test
  (doseq [shape [-1.0 -0.9 -0.5 0.5 0.9 1.0 :step :exp-decay :exp-grow :ease-in-out :sine]
          at [0.5 8.0 15.5]
          :let [points [[0.0 0.0 shape] [16.0 1.0]]
                cue (automated-show points points points)
                silent (intensity (model/apply-op cue {:op :insert-silence :at at :duration 4.0}))
                deleted (intensity (model/apply-op cue {:op :delete-time :from 0.0 :to at}))]
          beat (range at 16.0 0.05)
          :let [was (curves/value-at points beat)]]
    (is (< (Math/abs (- was (curves/value-at silent (+ (double beat) 4.0)))) 0.006) (str "silence " shape " at " at ", beat " beat))
    (is (< (Math/abs (- was (curves/value-at deleted (- (double beat) at)))) 0.006) (str "delete " shape " to " at ", beat " beat))))

(deftest a-clipboard-run-outside-its-stretch-is-refused-test
  (let [clip (region/copy-time (automated-show three-points three-points three-points) 0.0 4.0)]
    (is (region/valid-clipboard-region? clip))
    (doseq [run [[[0.0 1.0 nil nil]] [[-20.0 1.0] [2.0 0.0]] [[0.0 1.0] [900.0 0.0]] []]]
      (is (not (region/valid-clipboard-region? (assoc clip :master {:slider-1 [run]}))) (pr-str run)))))

(def ^:private rise [[0.0 0.0] [10.0 1.0] [16.0 1.0]])

(deftest region-edits-carry-a-main-lanes-envelopes-test
  (let [cue (automated-show rise three-points three-points)
        rs [{:track t1 :from 8.0 :to 16.0}]
        op (fn [o] (model/apply-op cue o))
        clip (region/copy cue rs)]
    (testing "clear: a straight line between the edges"
      (is (= [[0.0 0.0] [8.0 0.8] [16.0 1.0]] (track-hue (op {:op :clear-region :regions rs})))))
    (testing "clear of two clips: the gap between them keeps its automation"
      (let [clips [(make-clip c1 t1 0.0 2.0) (make-clip c2 t1 8.0 4.0)]
            cleared (region/clear (assoc cue :items clips) (region/clips->regions clips))]
        (is (= [] (:items cleared)))
        (is (< (Math/abs (- 0.5 (curves/value-at (track-hue cleared) 5.0))) 1e-9))))
    (testing "duplicate: the stretch again after itself"
      (is (= [[0.0 0.0] [10.0 1.0] [16.0 1.0] [16.0 0.8] [18.0 1.0] [24.0 1.0]]
             (track-hue (op {:op :duplicate-region :regions rs})))))
    (testing "cut, then paste on its own track"
      (is (= [[0.0 0.0] [8.0 0.8] [16.0 1.0] [20.0 1.0] [20.0 0.8] [22.0 1.0] [28.0 1.0]]
             (track-hue (-> (op {:op :clear-region :regions rs})
                            (model/apply-op {:op :paste-region :clip clip :at 20.0 :track-id t1}))))))
    (testing "a paste onto another track takes only the clips"
      (let [pasted (op {:op :paste-region :clip clip :at 20.0 :track-id t2})]
        (is (= [[20.0 24.0]] (spans pasted t2)))
        (is (= rise (track-hue pasted)))))
    (testing "move keeps the value at the clip's start"
      (let [moved (op {:op :move-region :regions rs :delta 16.0})]
        (is (= [[24.0 28.0]] (spans moved t1)))
        (is (= [[0.0 0.0] [8.0 0.8] [16.0 1.0] [24.0 1.0] [24.0 0.8] [26.0 1.0] [32.0 1.0]] (track-hue moved)))))
    (testing "moving the clip itself does the same over its own span"
      (is (= 0.8 (curves/value-at (track-hue (op {:op :move-clips :clip-ids #{c1} :delta 16.0})) 24.0))))
    (testing "folder envelopes and the Master stay out of a track's region"
      (doseq [o [{:op :clear-region :regions rs} {:op :duplicate-region :regions rs} {:op :move-region :regions rs :delta 4.0}]]
        (is (= [three-points three-points] ((juxt folder-hue intensity) (op o))))))
    (testing "a take lane's region leaves the envelopes alone"
      (is (= rise (track-hue (op {:op :clear-region :regions [{:track t1 :take :k :from 8.0 :to 16.0}]})))))))

(deftest a-region-with-only-an-envelope-copies-test
  (let [cue (assoc (automated-show rise three-points three-points) :items [])
        {:keys [cue pasted-ids selection]} (region/duplicate-result cue [{:track t1 :from 0.0 :to 4.0}])]
    (is (= #{} pasted-ids))
    (is (= {:from 4.0 :to 8.0 :lanes [{:track t1 :take nil}]} selection))
    (is (= [[0.0 0.0] [4.0 0.4] [4.0 0.0] [8.0 0.4] [8.0 0.8] [10.0 1.0] [16.0 1.0]] (track-hue cue)))))

(deftest neighbouring-clips-move-with-their-own-automation-test
  (let [points [[0.0 0.1] [4.0 0.4] [6.0 0.9] [8.0 0.2]]
        cue (-> (automated-show points three-points three-points)
                (assoc :items [(make-clip c1 t1 0.0 4.0) (make-clip c2 t1 4.0 4.0)]))
        moved (track-hue (model/apply-op cue {:op :move-clips :clip-ids #{c1 c2} :delta 2.0}))]
    (doseq [beat (range 0.0 8.0 0.5)]
      (is (< (Math/abs (- (curves/value-at points beat) (curves/value-at moved (+ beat 2.0)))) 1e-9)
          (str "own beat " beat)))))
