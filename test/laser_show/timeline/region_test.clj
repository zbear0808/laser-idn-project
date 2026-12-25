(ns laser-show.timeline.region-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.param-curves :as curves]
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

(deftest no-overlap-invariant-region-walk-test
  (let [seed (or (some-> (System/getenv "REGION_FUZZ_SEED") parse-long) 42)
        rng (java.util.Random. (long seed))
        no-overlap? (fn [cue]
                      (every? (fn [tid]
                                (let [ss (spans cue tid)]
                                  (every? (fn [[[_ e1] [s2 _]]] (<= (double e1) (+ (double s2) 1e-9)))
                                          (partition 2 1 ss))))
                              [t1 t2]))]
    (testing (str "seed " seed)
      (loop [i 0
             cue (make-cue [(make-clip c1 t1 0.0 4.0) (make-clip c2 t2 2.0 4.0)])]
        (when (< i 40)
          (let [op (.nextInt rng 4)
                tid (if (zero? (.nextInt rng 2)) t1 t2)
                s (* 0.5 (.nextInt rng 16))
                len (* 0.5 (inc (.nextInt rng 8)))
                rs [{:track tid :from s :to (+ s len)}]
                cue' (case op
                       0 (region/slice cue rs)
                       1 (region/clear cue rs)
                       2 (region/duplicate cue rs)
                       3 (region/move cue rs (* 0.5 (- (.nextInt rng 9) 4))
                                      (if (zero? (.nextInt rng 2)) t1 t2) nil))]
            (is (no-overlap? cue') (str "overlap at step " i " op " op " rs " rs))
            (recur (inc i) cue')))))))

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
