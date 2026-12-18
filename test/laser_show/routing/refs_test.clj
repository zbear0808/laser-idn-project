(ns laser-show.routing.refs-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.refs :as refs]))

(defn- preset [id & {:as fields}]
  (merge {:id id :type :preset :preset-id :circle :enabled? true :params {} :effects []} fields))

(def ^:private one-per-place
  {[0 0] {:target :balcony :items [(preset "p")]}
   [1 0] {:items [(preset "p" :target :balcony)]}
   [2 0] {:items [{:id "g" :type :group :target :balcony :items [(preset "p")]}]}
   [3 0] {:items [{:id "g" :type :group :items [(preset "p" :target :balcony)]}]}
   [0 1] {:editor-type :timeline
          :tracks [{:id "t1" :type :track :target :balcony}]
          :items [(preset "clip" :track-id "t1")]}
   [1 1] {:editor-type :timeline
          :tracks [{:id "f1" :type :group :target :balcony
                    :items [{:id "t1" :type :track}]}]
          :items [(preset "clip" :track-id "t1")]}
   [3 1] {:editor-type :timeline
          :tracks [{:id "t1" :type :track}]
          :items [{:id "gclip" :type :group :track-id "t1"
                   :items [(preset "p" :target :balcony)]}]}})

(defn- cues-using
  [cues ref]
  (refs/cues-using cues (zipmap (keys cues) (keys cues)) ref))

(defn- names?
  [x kw]
  (boolean (some #{kw} (tree-seq coll? seq x))))

(defn- show-state []
  {:chains {:cue-chains (assoc one-per-place [9 9] {:target :left
                                                    :items [(preset "other" :target :right)]})
            :effect-chains {[0 0] {:items [{:effect-id :scale :params {}}]}}}
   :config {:preview {:grid-cells [{:target nil} {:target :balcony} {:target :right}]}}
   :projectors {:p1 {:zone-groups [:balcony]}}
   :virtual-projectors {:vp {:zone-groups [:balcony]}}})

(deftest cues-using-finds-every-place-test
  (is (= (set (keys one-per-place)) (cues-using one-per-place :balcony)))
  (testing "sorted by cell"
    (is (= (sort (keys one-per-place)) (seq (cues-using one-per-place :balcony)))))
  (testing "each place on its own"
    (doseq [[cell cue] one-per-place]
      (is (contains? (refs/cue-refs cue) :balcony) (str cell)))))

(deftest cue-without-target-names-all-test
  (is (contains? (refs/cue-refs {:items []}) :all))
  (is (not (contains? (refs/cue-refs {:target :left :items []}) :all)))
  (is (= #{[0 0]} (cues-using {[0 0] {:items []} [1 0] nil} :all))))

(deftest replace-refs-rewrites-every-place-test
  (let [state (refs/replace-refs (show-state) {:balcony :left})]
    (is (not (names? (:chains state) :balcony)))
    (is (not (names? (get-in state [:config :preview]) :balcony)))
    (is (= (conj (set (keys one-per-place)) [9 9])
           (cues-using (get-in state [:chains :cue-chains]) :left))
        "every cue that named :balcony now names :left, beside [9 9], which already did")
    (is (= :left (get-in state [:chains :cue-chains [0 0] :target])))
    (is (= :left (get-in state [:chains :cue-chains [3 1] :items 0 :items 0 :target])) "a clip in a group clip")
    (is (= [{:target nil} {:target :left} {:target :right}] (get-in state [:config :preview :grid-cells]))
        "the preview's one place: its cells")))

(deftest replace-refs-to-nil-inherits-test
  (let [state (refs/replace-refs (show-state) {:balcony nil})
        cues (get-in state [:chains :cue-chains])]
    (is (not (names? (:chains state) :balcony)))
    (testing "the cue falls back to its column's, the show's, or All"
      (is (not (contains? (get cues [0 0]) :target))))
    (testing "items, groups, tracks and folders inherit"
      (is (not (contains? (get-in cues [[1 0] :items 0]) :target)))
      (is (not (contains? (get-in cues [[2 0] :items 0]) :target)))
      (is (not (contains? (get-in cues [[3 0] :items 0 :items 0]) :target)))
      (is (not (contains? (get-in cues [[0 1] :tracks 0]) :target)))
      (is (not (contains? (get-in cues [[1 1] :tracks 0]) :target)))
      (is (not (contains? (get-in cues [[3 1] :items 0 :items 0]) :target))))
    (testing "the preview cell shows the master view"
      (is (= {:target nil} (get-in state [:config :preview :grid-cells 1]))))))

(deftest replace-refs-leaves-membership-alone-test
  (let [before (show-state)
        after (refs/replace-refs before {:balcony :left})]
    (is (= (:projectors before) (:projectors after)))
    (is (= (:virtual-projectors before) (:virtual-projectors after)))))

(deftest replace-refs-unused-is-identical-test
  (let [state (show-state)]
    (is (identical? state (refs/replace-refs state {:nothing-names-this :left})))
    (testing "a cue it doesn't touch keeps its identity"
      (let [after (refs/replace-refs state {:balcony :left})]
        (is (identical? (get-in state [:chains :cue-chains [9 9]])
                        (get-in after [:chains :cue-chains [9 9]])))
        (is (identical? (get-in state [:chains :effect-chains]) (get-in after [:chains :effect-chains])))))))

(deftest effects-grid-and-preview-dont-count-as-cues-test
  (let [state (show-state)
        cues (dissoc (get-in state [:chains :cue-chains]) [0 0])]
    (is (not (contains? (cues-using cues :balcony) [0 0])))
    (is (= #{} (cues-using {[9 9] (get-in state [:chains :cue-chains [9 9]])} :balcony))
        "the preview names :balcony, but no cue does")))

(deftest replace-refs-rewrites-a-cells-target-test
  (let [state (assoc-in (show-state) [:config :preview :grid-cells] [{:target nil} {:target :balcony} {:target :right}])]
    (is (= [{:target nil} {:target :left} {:target :right}]
           (get-in (refs/replace-refs state {:balcony :left}) [:config :preview :grid-cells])))
    (is (= {:target nil} (get-in (refs/replace-refs state {:balcony nil}) [:config :preview :grid-cells 1]))
        "cleared: the master view")
    (is (identical? state (refs/replace-refs state {:graphics :left})) "nothing it names: the same state")))

(defn- z4-state []
  {:chains {:cue-chains {[0 0] {:target [:balcony :auto/left] :items [(preset "p")]}
                         [1 0] {:items [(preset "p" :target :balcony)
                                        {:id "g" :type :group :target [:balcony :graphics]
                                         :items [(preset "q" :target :auto/odd)]}]}
                         [2 0] {:editor-type :timeline
                                :tracks [{:id "f" :type :group :target :balcony :items [{:id "t" :type :track :target [:balcony :auto/center]}]}]
                                :items [(preset "clip" :track-id "t" :target :balcony)]}
                         [3 0] {:target :auto/left :items [(preset "p" :target :graphics)]}}}
   :grid {:column-targets {2 :balcony 3 [:balcony :auto/even] 4 :auto/left}}
   :config {:default-target :balcony}})

(deftest z4-places-are-re-targeted-test
  (let [before (z4-state)
        state (refs/replace-refs before {:balcony :auto/right})
        cues (get-in state [:chains :cue-chains])]
    (is (not (names? state :balcony)))
    (testing "a target, inside a union too, in normal form again"
      (is (= [:auto/left :auto/right] (get-in cues [[0 0] :target])))
      (is (= :auto/right (get-in cues [[1 0] :items 0 :target])))
      (is (= [:graphics :auto/right] (get-in cues [[1 0] :items 1 :target])))
      (is (= :auto/right (get-in cues [[2 0] :tracks 0 :target])) "a folder")
      (is (= [:auto/center :auto/right] (get-in cues [[2 0] :tracks 0 :items 0 :target])) "a track")
      (is (= :auto/right (get-in cues [[2 0] :items 0 :target])) "a clip"))
    (testing "a column and the show default"
      (is (= {2 :auto/right 3 [:auto/even :auto/right] 4 :auto/left} (get-in state [:grid :column-targets])))
      (is (= :auto/right (get-in state [:config :default-target]))))
    (testing "what doesn't name it keeps its identity"
      (is (identical? (get-in before [:chains :cue-chains [3 0]]) (get cues [3 0])))
      (is (identical? before (refs/replace-refs before {:nothing :left}))))
    (testing "the cues that name it, by their own data or a union"
      (is (= #{[0 0] [1 0] [2 0]} (cues-using (get-in before [:chains :cue-chains]) :balcony)))
      (is (= #{:balcony :auto/left} (refs/cue-refs (get-in before [:chains :cue-chains [0 0]]))))
      (is (= #{:auto/left :graphics} (refs/cue-refs (get-in before [:chains :cue-chains [3 0]])))
          "a cue with a target of its own names it, not All"))))

(deftest nothing-takes-the-ref-out-of-every-place-test
  (let [state (refs/replace-refs (z4-state) {:balcony nil})
        cues (get-in state [:chains :cue-chains])]
    (is (not (names? state :balcony)))
    (testing "a target loses the ref, and with none left inherits"
      (is (= :auto/left (get-in cues [[0 0] :target])))
      (is (not (contains? (get-in cues [[1 0] :items 0]) :target)))
      (is (= :graphics (get-in cues [[1 0] :items 1 :target])))
      (is (not (contains? (get-in cues [[2 0] :tracks 0]) :target)))
      (is (= :auto/center (get-in cues [[2 0] :tracks 0 :items 0 :target]))))
    (testing "a column default goes, and the show's is All again"
      (is (= {3 :auto/even 4 :auto/left} (get-in state [:grid :column-targets])))
      (is (nil? (get-in state [:config :default-target]))))))

(def ^:private stage-refs #'refs/stage-refs)
(def ^:private map-stage-refs #'refs/map-stage-refs)

(def ^:private cue-off
  {:effect-id :reroute :enabled? false :params {:table {:auto/center :auto.laser/a}}})

(def ^:private cue-on
  {:effect-id :reroute :params {:table {:auto.laser/a :auto/left}}})

(def ^:private cell-items
  [{:type :group :enabled? false
    :items [{:effect-id :reroute :params {:table {:auto/odd :all}}
             :keyframe-modulator {:enabled? false
                                  :keyframes [{:position 0.0 :params {:table {:auto.laser/a :auto/odd}}}]}}]}
   {:effect-id :scale :params {:x-scale 1.0} :vendor/note :auto.laser/a}
   {:effect-id :hue-shift :params {:table {:auto.laser/a :all}}}
   {:effect-id :reroute :id :auto.laser/a :params {:table {:auto/even :auto/even}}}])

(deftest stored-reroute-refs-are-read-and-rewritten-test
  (let [cue-reroutes [cue-off cue-on]]
    (testing "every stored from and to, a Reroute that is off too, through a group that is off and every keyframe"
      (is (= #{:auto/center :auto.laser/a :auto/left} (stage-refs cue-reroutes)))
      (is (= #{:auto/odd :all :auto.laser/a :auto/even} (stage-refs cell-items))))
    (testing "the literal elsewhere is no ref"
      (is (= #{} (stage-refs (subvec cell-items 1 3))) "a point effect's metadata, another effect's table")
      (is (= #{:auto/even} (stage-refs [(cell-items 3)])) "an instance id")
      (is (= #{} (stage-refs [{:type :preset :preset-id :circle :effects [cue-on]}])) "a cue item's point effects"))
    (testing "the rewrite touches the same refs, and only them"
      (let [cue' (map-stage-refs cue-reroutes {:auto.laser/a :auto.laser/b})
            cells' (map-stage-refs cell-items {:auto.laser/a :auto.laser/b})]
        (is (= #{:auto/center :auto.laser/b :auto/left} (stage-refs cue')))
        (is (= [{:position 0.0 :params {:table {:auto.laser/b :auto/odd}}}]
               (get-in cells' [0 :items 0 :keyframe-modulator :keyframes])))
        (is (= [(cell-items 1) (cell-items 2)] (subvec cells' 1 3)))
        (is (every? true? (map identical? (subvec cell-items 1 3) (subvec cells' 1 3)))
            "the point effects keep their identity, the literal in them too")
        (is (= :auto.laser/a (get-in cells' [3 :id])))))
    (testing "the owners: a cue's Reroutes are the cue's, an effect cell's its cell's"
      (let [cues {[2 0] {:items [] :reroutes cue-reroutes}
                  [5 5] {:target :graphics :items []}}
            cells {[2 0] {:active? false :items cell-items}
                   [0 3] {:active? true :items [{:effect-id :scale :params {}}]}}]
        (is (= {:all {:cues #{[2 0]} :effect-cells #{[2 0]}}
                :graphics {:cues #{[5 5]} :effect-cells #{}}
                :auto/center {:cues #{[2 0]} :effect-cells #{}}
                :auto/left {:cues #{[2 0]} :effect-cells #{}}
                :auto.laser/a {:cues #{[2 0]} :effect-cells #{[2 0]}}
                :auto/odd {:cues #{} :effect-cells #{[2 0]}}
                :auto/even {:cues #{} :effect-cells #{[2 0]}}}
               (refs/chain-ref-usage cues cells))
            "a cue with no target of its own still names All, as cue-refs says")
        (is (= #{[2 0]} (cues-using cues :auto.laser/a)) "cues-using: cues only")
        (is (= #{[2 0]} (refs/effect-cells-using cells (into {} (map (juxt key key)) cells) :auto.laser/a)))
        (is (= #{} (refs/effect-cells-using cells (into {} (map (juxt key key)) cells) :graphics)))))
    (testing "a show: re-pointed in both grids, everything else as it was"
      (let [state {:chains {:cue-chains {[2 0] {:items [] :reroutes cue-reroutes}
                                         [5 5] {:target :graphics :items []}}
                            :effect-chains {[2 0] {:active? false :items cell-items}
                                            [0 3] {:active? true :items [{:effect-id :scale :params {}}]}}}}
            after (refs/replace-refs state {:auto.laser/a :auto.laser/b})]
        (is (not (names? (get-in after [:chains :cue-chains [2 0] :reroutes]) :auto.laser/a)))
        (is (= {:auto.laser/b :auto/left} (get-in after [:chains :cue-chains [2 0] :reroutes 1 :params :table])))
        (is (identical? (get-in state [:chains :cue-chains [5 5]]) (get-in after [:chains :cue-chains [5 5]])))
        (is (identical? (get-in state [:chains :effect-chains [0 3]]) (get-in after [:chains :effect-chains [0 3]])))
        (is (identical? (get-in state [:chains :cue-chains [2 0] :items]) (get-in after [:chains :cue-chains [2 0] :items])))
        (is (false? (get-in after [:chains :effect-chains [2 0] :active?])) "nothing is switched on")
        (is (identical? state (refs/replace-refs state {:auto.laser/zz :auto.laser/b})) "nothing names it: the same state")))))

(def ^:private rewrite-target-steps #'refs/rewrite-target-steps)

(defn- steps-after
  [ts replacements]
  (:target-steps (rewrite-target-steps {:target-steps ts} replacements)))

(deftest steps-replacements-preserve-order-and-rests-test
  (testing "a swap, one lookup per original ref"
    (let [swap {:auto.laser/a :auto.laser/b :auto.laser/b :auto.laser/a}
          ts {:rows [:auto.laser/a :auto.laser/b] :steps [[:auto.laser/b] [] [:auto.laser/a]]}]
      (is (= {:rows [:auto.laser/b :auto.laser/a] :steps [[:auto.laser/a] [] [:auto.laser/b]]} (steps-after ts swap)))
      (is (= ts (steps-after (steps-after ts swap) swap)) "applied twice, it swaps back: not idempotent")))
  (testing "merged and cleared, the rhythm kept"
    (is (= {:rows [:group-kept :auto/center] :steps [[:group-kept :auto/center] [:group-kept] [] []]}
           (steps-after {:rows [:group-old :auto/center :group-kept :group-gone]
                         :steps [[:auto/center :group-kept] [:group-old :group-gone] [:group-gone] []]}
                        {:group-old :group-kept :group-gone nil}))
        "the merged row at the first place it had, its lights once a step, in the rows' new order; rests and length kept"))
  (testing "many refs onto one"
    (is (= {:rows [:k :auto/center] :steps [[:k] [:k :auto/center] []]}
           (steps-after {:rows [:x :auto/center :y] :steps [[:y :x] [:auto/center :y] []]} {:x :k :y :k}))))
  (testing "its settings stay"
    (is (= {:rate 2.0 :step-on :hit :rows [:group-new :auto/center] :steps [[:group-new :auto/center] []]}
           (steps-after {:rate 2.0 :step-on :hit :rows [:group-old :auto/center] :steps [[:group-old :auto/center] []]}
                        {:group-old :group-new}))))
  (testing "the last row cleared: no rows, not none, and every step a rest"
    (let [after (steps-after {:rows [:a] :steps [[:a] []]} {:a nil})]
      (is (= {:rows [] :steps [[] []]} after))
      (is (contains? after :rows))))
  (testing "what isn't a ref stays as it is"
    (is (= {:rows [:b {:not :a}] :steps [{:a 1} [:b]]}
           (steps-after {:rows [:a {:not :a}] :steps [{:a 1} [:a]]} {:a :b}))))
  (testing "a list stays a list"
    (let [after (steps-after {:rows '(:a :auto/center) :steps '((:a) ())} {:a :b})]
      (is (= '(:b :auto/center) (:rows after)))
      (is (list? (:rows after)))
      (is (list? (:steps after)))
      (is (list? (first (:steps after))))))
  (testing "nothing to do: the same cue"
    (let [cue {:target-steps {:rows [:a] :steps [[:a] []]}}]
      (is (identical? cue (rewrite-target-steps cue {})))
      (is (identical? cue (rewrite-target-steps cue {:nothing :b})))
      (is (identical? cue (rewrite-target-steps cue {:a :a})) "a ref onto itself"))))

(defn- reroute [table] {:effect-id :reroute :id :rr :params {:table table}})

(defn- table-after
  [table replacements]
  (get-in (first (map-stage-refs [(reroute table)] replacements)) [:params :table]))

(deftest reroute-table-rename-and-clear-test
  (testing "a Reroute's table is a ref place, its keys and its values"
    (is (= {:lasers :all :auto/left :lasers} (table-after {:beams :all :auto/left :beams} {:beams :lasers})) "a rename")
    (is (= {:b :auto/odd} (table-after {:a :all :b :auto/odd} {:a :b})) "renamed onto a key it has: the existing entry wins")
    (is (= {} (table-after {:beams :all :auto/left :beams} {:beams nil})) "a clear takes every entry naming it"))
  (testing "a swap, one lookup per original ref; an entry onto itself goes"
    (is (= {:b :x :a :y} (table-after {:a :x :b :y} {:a :b :b :a})))
    (is (= {:auto/right :x} (table-after {:a :b :auto/right :x} {:a :b}))))
  (testing "a row onto itself that the rewrite didn't move stays"
    (is (= {:lasers :all :auto/right :auto/right} (table-after {:beams :all :auto/right :auto/right} {:beams :lasers})))
    (is (= {:auto/right :auto/right} (table-after {:beams :all :auto/right :auto/right} {:beams nil}))))
  (testing "many keys onto one: the first by key keeps it"
    (is (= {:k :auto/odd} (table-after {:x :auto/odd :y :auto/even} {:x :k :y :k}))))
  (testing "nothing to do: the same items"
    (let [items [(reroute {:a :b})]]
      (is (identical? items (map-stage-refs items {:c :d})))
      (is (identical? items (map-stage-refs items {})) "no replacements")))
  (testing "its refs are read where they are written"
    (is (= #{:a :b :d} (stage-refs [(reroute {:a :b "text" :c :d [:e]})]))
        "a key or value that isn't a ref is none")
    (is (= #{:auto/left :auto/odd} (refs/cue-refs {:target :auto/left :reroutes [(reroute {:auto/left :auto/odd})]})))
    (is (= #{[0 0]} (refs/effect-cells-using {[0 0] {:items [(reroute {:auto/left :group/beams})]}} {[0 0] [0 0]} :group/beams)))
    (let [state {:chains {:cue-chains {[0 0] {:items [] :reroutes [(reroute {:group/beams :all})]}}
                          :effect-chains {[1 0] {:items [(reroute {:auto/left :group/beams})]}}}}
          after (refs/replace-refs state {:group/beams nil})]
      (is (= {} (get-in after [:chains :cue-chains [0 0] :reroutes 0 :params :table])) "on a cue")
      (is (= {} (get-in after [:chains :effect-chains [1 0] :items 0 :params :table])) "in an effect cell"))))

(def ^:private show-a #uuid "00000000-0000-0000-0000-00000000000a")
(def ^:private show-b #uuid "00000000-0000-0000-0000-00000000000b")

(defn- shows-state []
  {:chains {:cue-chains {[0 0] {:target :left :items [(preset "p")]}}
            :shows {show-a {:editor-type :timeline
                            :target :graphics
                            :tracks [{:id "t1" :type :track :target :graphics}
                                     {:id "t2" :type :track}]
                            :items [(preset "clip" :track-id "t1")
                                    (preset "clip2" :track-id "t2" :target :graphics)]}
                    show-b {:editor-type :timeline
                            :target :left
                            :tracks [{:id "t1" :type :track}]
                            :items [(preset "clip" :track-id "t1")]}}}})

(deftest shows-are-a-ref-place-test
  (let [state (shows-state)
        after (refs/replace-refs state {:graphics :crowd})
        show (get-in after [:chains :shows show-a])]
    (testing "a show's :target, a track's and a clip's are re-pointed"
      (is (= :crowd (:target show)))
      (is (= :crowd (get-in show [:tracks 0 :target])))
      (is (= :crowd (get-in show [:items 1 :target])))
      (is (not (names? (get-in after [:chains :shows]) :graphics))))
    (testing "what names nothing keeps its identity"
      (is (identical? (get-in state [:chains :shows show-b]) (get-in after [:chains :shows show-b])))
      (is (identical? (get-in state [:chains :shows show-a :items 0]) (get-in show [:items 0])))
      (is (identical? (get-in state [:chains :cue-chains]) (get-in after [:chains :cue-chains]))))
    (testing "cleared: the show's levels inherit"
      (let [cleared (get-in (refs/replace-refs state {:graphics nil}) [:chains :shows show-a])]
        (is (not (contains? cleared :target)))
        (is (not (contains? (get-in cleared [:tracks 0]) :target)))
        (is (not (contains? (get-in cleared [:items 1]) :target)))))
    (testing "no ref named: the same state"
      (is (identical? state (refs/replace-refs state {:nothing-names-this :crowd}))))
    (testing "no shows, or none stored: fine"
      (let [no-key {:chains {:cue-chains {[0 0] {:target :graphics :items []}}}}
            nil-shows (assoc-in no-key [:chains :shows] nil)]
        (is (= :crowd (get-in (refs/replace-refs no-key {:graphics :crowd}) [:chains :cue-chains [0 0] :target])))
        (is (not (contains? (:chains (refs/replace-refs no-key {:graphics :crowd})) :shows)))
        (is (nil? (get-in (refs/replace-refs nil-shows {:graphics :crowd}) [:chains :shows])))
        (is (identical? no-key (refs/replace-refs no-key {:nothing :crowd})))))))

(deftest shows-using-test
  (let [shows (get-in (shows-state) [:chains :shows])]
    (is (= #{show-a} (refs/shows-using shows :graphics)))
    (is (= #{show-b} (refs/shows-using shows :left)))
    (is (sorted? (refs/shows-using shows :left)))
    (is (= #{} (refs/shows-using shows :crowd)))
    (is (= #{show-a} (refs/shows-using {show-a {:items []} show-b nil} :all))
        "a show with no target of its own names All, as a cue; an absent show none")
    (is (= #{} (refs/shows-using nil :graphics)))))

(deftest chain-ref-usage-with-shows-test
  (let [{:keys [chains]} (shows-state)
        cells {[1 1] {:items [{:effect-id :reroute :params {:table {:graphics :graphics}}}]}}]
    (is (= {:left {:cues #{[0 0]} :effect-cells #{} :shows #{show-b}}
            :graphics {:cues #{} :effect-cells #{[1 1]} :shows #{show-a}}}
           (refs/chain-ref-usage (:cue-chains chains) cells (:shows chains))))
    (is (= {:left {:cues #{[0 0]} :effect-cells #{}}
            :graphics {:cues #{} :effect-cells #{[1 1]}}}
           (refs/chain-ref-usage (:cue-chains chains) cells))
        "two grids only: the entries as before")
    (is (= {:left {:cues #{[0 0]} :effect-cells #{} :shows #{}}}
           (refs/chain-ref-usage (:cue-chains chains) nil nil))
        "no shows: :shows there, empty")))

(deftest lane-item-targets-are-named-and-rewritten-test
  (let [show {:editor-type :timeline
              :tracks [{:id "t1" :type :track :takes [{:id "k1" :spans [[0.0 8.0]]}]}]
              :items [(preset "lane" :track-id "t1" :take-id "k1" :target :balcony :timeline/start 0.0 :timeline/duration 1.0)]}
        state (refs/replace-refs {:chains {:cue-chains {} :shows {#uuid "00000000-0000-4000-8000-000000000001" show}}} {:balcony :left})]
    (is (contains? (refs/cue-refs show) :balcony) "named")
    (is (= :left (get-in state [:chains :shows #uuid "00000000-0000-4000-8000-000000000001" :items 0 :target])) "rewritten")))

(deftest group-delete-reaches-target-steps-test
  (let [ts {:rows [:group/front :auto/right] :steps [[:group/front] [:auto/right]] :rate 2.0}
        state {:chains {:cue-chains {[0 0] {:items [(preset "p")] :target-steps ts}}
                        :shows {:s1 {:items [(preset "p")] :target-steps ts}}}}]
    (is (= #{[0 0]} (cues-using (get-in state [:chains :cue-chains]) :group/front)) "a row is a use")
    (is (= #{:s1} (refs/shows-using (get-in state [:chains :shows]) :group/front)) "a show's too")
    (is (= #{:group/front :auto/right} (refs/cue-refs {:target-steps ts})) "its refs, and no :all: steps are its own target")
    (testing "a deleted group leaves its rows and steps"
      (let [after (refs/replace-refs state {:group/front nil})]
        (is (= {:rows [:auto/right] :steps [[] [:auto/right]] :rate 2.0} (get-in after [:chains :cue-chains [0 0] :target-steps])))
        (is (= {:rows [:auto/right] :steps [[] [:auto/right]] :rate 2.0} (get-in after [:chains :shows :s1 :target-steps])))))
    (testing "a rename keeps it in its place, each step in row order"
      (is (= {:rows [:group/back :auto/right] :steps [[:group/back] [:auto/right]] :rate 2.0}
             (get-in (refs/replace-refs state {:group/front :group/back}) [:chains :cue-chains [0 0] :target-steps])))
      (is (= {:rows [:auto/right] :steps [[:auto/right] [:auto/right]] :rate 2.0}
             (get-in (refs/replace-refs state {:group/front :auto/right}) [:chains :cue-chains [0 0] :target-steps]))
          "onto a row it already has: one row"))
    (is (identical? state (refs/replace-refs state {:group/nothing :auto/left})) "nothing it names: the same state")))
