(ns laser-show.timeline.take-edits-test
  "Editing a track's takes through model/apply-op (timeline.takes):
   clip-to, backed?, :add-take, :comp and the take-lane ops."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]))

(def ^:private q {:snap {:enabled? true :value 0.25}})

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
  (testing "a clip clipped to a window: its offset follows its new start"
    (let [cc (c :c 2.0 6.0)]
      (is (identical? cc (takes/clip-to cc 0.0 8.0)))
      (is (= [3.0 5.0 1.0] (win (takes/clip-to cc 3.0 5.0))))
      (is (= [4.0 6.0 2.5] (win (takes/clip-to (assoc cc :timeline/offset 0.5) 4.0 8.0))))
      (is (= [4.0 6.0 1.0] (win (takes/clip-to (assoc cc :timeline/offset -1.0) 4.0 8.0))))
      (is (= [2.0 3.0 -1.0] (win (takes/clip-to (assoc cc :timeline/offset -1.0) 0.0 3.0))) "which draws nothing")
      (is (nil? (takes/clip-to cc 6.0 8.0)))
      (is (nil? (takes/clip-to cc 5.97 8.0)) "0.03 left")
      (is (= :c (:id (takes/clip-to cc 3.0 5.0))) "the piece keeps the id"))
    (let [p (prs :p 3.0 3.4)]
      (is (identical? p (takes/clip-to p 0.0 3.2)) "a mark whole")
      (is (nil? (takes/clip-to p 3.2 8.0))))
    (let [g {:id :g :type :group :timeline/start 0.0 :timeline/duration 8.0
             :items [{:id :c1 :timeline/start 1.0 :timeline/duration 1.0}]}
          r (takes/clip-to g 4.0 8.0)]
      (is (= [4.0 8.0 4.0] (win r)))
      (is (= (:items g) (:items r)) "children unchanged"))
    (let [a {:id :a :type :automation :slot :slider-1 :points [[0.0 1.0] [8.0 0.0]] :timeline/start 0.0 :timeline/duration 16.0}
          f {:id :f :type :fx :effects [{:id :e :effect-id :scale}] :fx/cell (tg/fk 4 1) :fx/beat-offset 3.0
             :timeline/start 0.0 :timeline/duration 16.0}]
      (is (= [4.0 8.0 4.0] (win (takes/clip-to a 4.0 8.0))))
      (is (= (:points a) (:points (takes/clip-to a 4.0 8.0))))
      (is (= (dissoc f :timeline/start :timeline/duration) (dissoc (takes/clip-to f 4.0 8.0) :timeline/start :timeline/duration :timeline/offset))))
    (let [b {:id :b :type :blackout :timeline/start 12.0 :timeline/duration 4.0 :recorded {:session :s :pass 1}}]
      (is (= [12.0 14.0 nil] (win (takes/clip-to b 0.0 14.0))))
      (is (= [13.0 14.0 1.0] (win (takes/clip-to b 13.0 14.0))))
      (is (= {:session :s :pass 1} (:recorded (takes/clip-to b 13.0 14.0)))))))

(deftest split-clips-examples-test
  (let [split (fn [item at] (let [r (model/apply-op (tcue item) {:op :split-clips :clip-ids #{(:id item)} :at at :snap? false} q)]
                              (:items r)))]
    (testing "a clip split in two: the second half a fresh id, its offset carried on"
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
        backed? (fn [cue] (takes/backed? (:items cue) (v1c-of cue)))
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
      (is (not (takes/backed? (:items dup) copy)) "but isn't backed where it lands"))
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
        (is (every? #(takes/backed? (:items split) %) halves))))
    (is (not (takes/backed? (:items row-1) (c :m 0.0 1.0))) "a hand-made clip")))

(deftest add-take-examples-test
  (testing "the first take: its lane holds the pass, and the main lane copies of it"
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
        (is (identical? cue (model/apply-op cue {:op :add-take :track-id :t :take {:id :k1 :span span :items [(c :v 9.0 10.0)]}})) (pr-str span)))
      (doseq [t [:f :nope]]
        (is (identical? cue (model/apply-op cue {:op :add-take :track-id t :take {:id :k1 :span [0.0 8.0] :items []}})) (str t)))))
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
    (testing "comping a range: the take's clips in it replace the main lane's, fresh copies"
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
    (testing "renaming and deleting takes"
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
        f {:id :f :type :fx :track-id :t :effects [{:id :e :effect-id :scale}] :fx/cell (tg/fk 4 1) :fx/beat-offset 3.0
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
        (is (same? p (of-type :press)) "v's press goes with it"))
      (let [split (model/apply-op r {:op :split-clips :clip-ids #{:v} :at 2.0 :snap? false} q)
            [left right] (filter #(and (= :k1 (:take-id %)) (= :preset (:type %))) (:items split))]
        (is (every? #(same? v %) [left right]))
        (is (= 0.5 (takes/origin left)) "the first half keeps its origin, inside it")
        (is (< (takes/origin right) (:timeline/start right)) "the second's is before its start: replay pulses no :cue there")))))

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

(deftest take-review-fixes-test
  (testing "a rounding step of offset is no offset"
    (is (not (contains? (takes/with-offset {:id :c} 2.78e-17) :timeline/offset)))
    (is (= 1e-6 (:timeline/offset (takes/with-offset {:id :c} 1e-6))))
    (is (not (contains? (model/trim-start {:id :c :timeline/start 0.3 :timeline/duration 1.0 :timeline/offset 0.1} 0.2 nil)
                        :timeline/offset))
        "0.1 + (0.2 - 0.3) is 2.78e-17, not 0"))
  (testing "inserting beside a take that isn't on the track changes nothing"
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
  (testing "backed? strips only :id: an item referring to its own inner id stops being backed when copied"
    (let [inner #uuid "00000000-0000-4000-8000-0000000000e9"
          v {:id :v :type :group :track-id :t :take-id :k1 :timeline/start 1.0 :timeline/duration 1.0
             :items [{:id inner :type :preset :preset-id :circle}] :focus inner}
          r (record (tcue) :k1 [0.0 8.0] [(dissoc v :take-id)])
          copy (first (main-of r))]
      (is (not= inner (:focus copy)) "deep-copy-item renames the reference")
      (is (not (takes/backed? (:items r) copy)) "so such a copy isn't backed: no item kind does this today"))))
