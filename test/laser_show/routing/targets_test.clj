(ns laser-show.routing.targets-test
  "Targets (zones plan Z4, 06 §4.1, §8.2, §8.5; spec 01 §1, §2): the normal
   form, inheriting with where it came from, the tracks' folders, the refs
   a cue can draw to, and what the UI says of a target."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.targets :as targets]))

(def ^:private groups
  [{:id :all :name "All" :kind :all}
   {:id :auto/left :name "Left" :kind :auto}
   {:id :auto/right :name "Right" :kind :auto}
   {:id :auto/center :name "Center" :kind :auto}
   {:id :auto/odd :name "Odd" :kind :auto}
   {:id :auto/even :name "Even" :kind :auto}
   {:id :auto.laser/p1 :name "Laser 1" :kind :laser :projector-id :p1}
   {:id :auto.laser/p2 :name "Laser 2" :kind :laser :projector-id :p2}
   {:id :beams :name "Beams" :kind :custom}
   {:id :graphics :name "Graphics" :kind :custom}])

(def ^:private names (targets/names groups))

(deftest normal-form-test
  (is (nil? (targets/normalize-target nil)))
  (is (= :auto/left (targets/normalize-target :auto/left)))
  (is (= [:auto/left :auto/right] (targets/normalize-target [:auto/right :auto/left])))
  (is (= :auto/left (targets/normalize-target [:auto/left :auto/left])) "one ref left: the keyword")
  (is (nil? (targets/normalize-target [])) "none left: nil, it inherits")
  (is (= [:all :graphics :auto/left :auto/right] (targets/normalize-target #{:auto/right :auto/left :graphics :all}))
      "refs with no namespace first, then by namespace and name")
  (is (= [:graphics :auto/left] (targets/normalize-target [:graphics "x" nil :auto/left])) "only keywords")
  (testing "idempotent"
    (doseq [t [nil :all [:auto/right :auto/left] #{:graphics :auto/left} [:x] []]]
      (let [n (targets/normalize-target t)]
        (is (= n (targets/normalize-target n)) (pr-str t)))))
  (is (= [] (targets/target-refs nil)))
  (is (= [:auto/left] (targets/target-refs :auto/left)))
  (is (= [:auto/left :auto/right] (targets/target-refs [:auto/right :auto/left]))))

(def ^:private section-8-1-cue
  {:name "Beams"
   :items [{:type :preset :id :i1 :preset-id :beam-fan}
           {:type :preset :id :i2 :preset-id :wave :target :auto/right}
           {:type :group :id :i3 :name "Pair" :target [:auto/left :auto/right]
            :items [{:type :preset :id :i4 :preset-id :square}]}
           {:type :preset :id :i5 :preset-id :star :target :graphics}]})

(defn- shown
  [res]
  (let [from (targets/from-text res)]
    (str (targets/target-text names (:target res)) (when from (str " · " from)))))

(deftest resolve-levels-test
  (let [{:keys [cue items]} (targets/explain-cue section-8-1-cue :auto/left nil 2)]
    (is (= {:target :auto/left :from :column :via 2} cue) "the cue has none: its column's")
    (testing "beam-fan: nothing of its own, the column's"
      (is (= {:target :auto/left :from :column :via 2} (items :i1)))
      (is (= "Left · from column 3" (shown (items :i1)))))
    (testing "wave: its own"
      (is (= {:target :auto/right :from :item} (items :i2)))
      (is (= "Right" (shown (items :i2)))))
    (testing "Pair, a group: its own union"
      (is (= {:target [:auto/left :auto/right] :from :item} (items :i3)))
      (is (= "Left + Right" (shown (items :i3)))))
    (testing "square, in Pair: the group's"
      (is (= {:target [:auto/left :auto/right] :from :group :via :i3 :via-name "Pair"} (items :i4)))
      (is (= "Left + Right · from group Pair" (shown (items :i4)))))
    (testing "star: its own"
      (is (= {:target :graphics :from :item} (items :i5)))
      (is (= "Graphics" (shown (items :i5))))))
  (testing "a clip on track Kick, in folder Beat (on Center): the folder's"
    (let [cue {:editor-type :timeline
               :tracks [{:id :beat :type :group :name "Beat" :target :auto/center
                         :items [{:id :kick :type :track :name "Kick"}]}]
               :items [{:type :preset :id :clip :track-id :kick}]}
          {:keys [items tracks]} (targets/explain-cue cue nil nil)]
      (is (= {:target :auto/center :from :track :via :beat :via-name "Beat" :via-folder? true} (items :clip)))
      (is (= "Center · from folder Beat" (shown (items :clip))))
      (is (= {:target :auto/center :from :item} (tracks :beat)) "the folder's own")
      (is (= "from folder Beat" (targets/from-text (tracks :kick))) "the track's, from its folder")))
  (testing "nothing set anywhere: All"
    (let [{:keys [cue items]} (targets/explain-cue {:items [{:type :preset :id :x}]} nil nil)]
      (is (= {:target :all :from :default} cue (items :x)))
      (is (= "All" (shown (items :x))))
      (is (nil? (targets/from-text (items :x))))))
  (testing "the fallback's order: the cue, its column, the show, All"
    (is (= {:target :graphics :from :cue} (targets/cue-fallback :graphics :auto/left :auto/right)))
    (is (= {:target :auto/left :from :column} (targets/cue-fallback nil :auto/left :auto/right)))
    (is (= {:target :auto/right :from :show} (targets/cue-fallback [] nil :auto/right)) "an empty target is none")
    (is (= {:target :all :from :default} (targets/cue-fallback nil nil nil)))
    (is (= "from the cue" (targets/from-text {:from :cue})))
    (is (= "from the show default" (targets/from-text {:from :show}))))
  (testing "resolve-item: own, then track, then parent, then fallback"
    (let [fallback {:target :auto/odd :from :cue}
          parent {:target :auto/even :from :group :via :g}
          track {:target :beams :via :t}]
      (is (= {:target :auto/left :from :item} (targets/resolve-item [:auto/left] track parent fallback)))
      (is (= {:target :beams :from :track :via :t} (targets/resolve-item nil track parent fallback)))
      (is (= parent (targets/resolve-item nil nil parent fallback)))
      (is (= fallback (targets/resolve-item [] nil nil fallback)))
      (is (= {:target :all :from :default} (targets/resolve-item nil nil nil nil))))))

(deftest explain-says-what-each-level-would-inherit-test
  (let [cue {:editor-type :timeline
             :target :graphics
             :tracks [{:id :beat :type :group :name "Beat" :target :auto/center
                       :items [{:id :kick :type :track :name "Kick" :target :beams}
                               {:id :snare :type :track :name "Snare"}]}
                      {:id :lead :type :track :name "Lead" :target :auto/right}]
             :items [{:type :preset :id :c1 :track-id :kick :target :auto/left}
                     {:type :preset :id :c2 :track-id :snare}
                     {:type :preset :id :c3 :track-id :lead}]}
        {:keys [item-inherits track-inherits]} (targets/explain-cue cue nil nil)]
    (testing "a clip: its track's, whatever its own"
      (is (= {:target :beams :from :track :via :kick :via-name "Kick" :via-folder? false} (item-inherits :c1)))
      (is (= {:target :auto/center :from :track :via :beat :via-name "Beat" :via-folder? true} (item-inherits :c2))))
    (testing "a track: its folder's, whatever its own; at the top, the cue's"
      (is (= {:target :auto/center :from :track :via :beat :via-name "Beat" :via-folder? true} (track-inherits :kick)))
      (is (= {:target :graphics :from :cue} (track-inherits :lead) (track-inherits :beat))))
    (testing "list items: their group's, or the cue's fallback"
      (let [{:keys [item-inherits]} (targets/explain-cue {:items [{:type :group :id :g :name "G" :target :auto/right
                                                                    :items [{:type :preset :id :x :target :auto/left}]}
                                                                   {:type :preset :id :y :target :auto/left}]}
                                                          :auto/odd nil 2)]
        (is (= {:target :auto/right :from :group :via :g :via-name "G"} (item-inherits :x)))
        (is (= {:target :auto/odd :from :column :via 2} (item-inherits :y) (item-inherits :g)))))))

(deftest group-passes-through-what-it-inherits-test
  (let [cue {:target :auto/center
             :items [{:type :group :id :outer :name "Outer"
                      :items [{:type :preset :id :a}
                              {:type :group :id :inner :name "Inner" :target :auto/right
                               :items [{:type :group :id :deep :name "Deep"
                                        :items [{:type :preset :id :b}]}]}]}]}
        {:keys [items]} (targets/explain-cue cue nil nil)]
    (is (= {:target :auto/center :from :cue} (items :outer)))
    (is (= {:target :auto/center :from :cue} (items :a)) "Outer has none of its own: the cue's passes through")
    (is (= {:target :auto/right :from :group :via :inner :via-name "Inner"} (items :deep)))
    (is (= {:target :auto/right :from :group :via :inner :via-name "Inner"} (items :b))
        "through a group with none: still Inner's")
    (is (= (targets/inherited {:target :auto/right :from :track :via :t} :g) {:target :auto/right :from :track :via :t}))))

(deftest track-targets-walk-folders-test
  (let [tracks [{:id :f :type :group :name "F" :target :auto/left
                 :items [{:id :t1 :type :track}
                         {:id :t2 :type :track :target :graphics}
                         {:id :g :type :group :items [{:id :t3 :type :track}]}]}
                {:id :t4 :type :track}
                {:id :x :type :group :items [{:id :x :type :track}]}]
        result (targets/track-targets tracks)]
    (is (= {:target :auto/left :via :f} (result :f)))
    (is (= {:target :auto/left :via :f} (result :t1)) "a track in a folder: the folder's")
    (is (= {:target :graphics :via :t2} (result :t2)) "its own beats the folder's")
    (is (= {:target :auto/left :via :f} (result :t3)) "two folders up")
    (is (nil? (result :t4)) "none anywhere")
    (is (nil? (result :x)) "a track with its folder's id, and no target: the walk stops")
    (is (identical? result (targets/track-targets tracks)) "kept while the tracks are the same")
    (is (= {} (targets/track-targets nil)))))

(deftest toggle-builds-unions-test
  (is (= :auto/left (targets/toggle nil :auto/left)))
  (is (= [:auto/left :auto/right] (targets/toggle :auto/left :auto/right)))
  (is (= :auto/right (targets/toggle [:auto/left :auto/right] :auto/left)))
  (is (nil? (targets/toggle :auto/right :auto/right)) "the last one out: it inherits")
  (is (= [:graphics :auto/left :auto/right] (targets/toggle [:auto/right :graphics] :auto/left)) "in normal form"))

(deftest cue-refs-include-disabled-items-test
  (let [cue {:tracks [{:id :m :type :track :muted? true}]
             :items [{:type :preset :id :a :enabled? false :target :auto/center}
                     {:type :preset :id :b :track-id :m :target :crowd}
                     {:type :preset :id :c}
                     {:type :group :id :g :target [:beams :graphics]
                      :items [{:type :preset :id :d}
                              {:type :preset :id :e :target :auto/left}]}]}]
    (is (= #{:auto/center :crowd :auto/right :beams :graphics :auto/left} (targets/cue-refs cue :auto/right nil))
        "off, muted, inherited from the column, through a group")
    (is (= #{:auto/center :crowd :auto/odd :beams :graphics :auto/left} (targets/cue-refs cue nil :auto/odd)) "the show's")
    (is (= #{:auto/center :crowd :all :beams :graphics :auto/left} (targets/cue-refs cue nil nil)) "All by default")
    (is (= #{} (targets/cue-refs {:target :auto/left :items []} nil nil)) "no preset: nowhere")))

(deftest badge-test
  (testing "06 §8.5's table: each target by short name, a union joined by +, the targets by /"
    (doseq [[ts badge tooltip] [[#{:all} nil nil]
                                [#{:auto/left} {:text "L"} "Left"]
                                [#{:auto/left :auto/right} {:text "L/R"} "Left · Right"]
                                [#{[:auto/left :auto/right]} {:text "L+R"} "Left + Right"]
                                [#{:auto/left :graphics} {:text "L/Graph…"} "Left · Graphics"]
                                [#{:graphics [:auto/left :beams]} {:text "Graph…/Beams+L"} "Graphics · Left + Beams"]]]
      (testing (pr-str ts)
        (is (= badge (targets/badge names ts)))
        (is (= tooltip (targets/badge-tooltip names ts))))))
  (testing "short names"
    (is (= {:text "Ctr/Even/Odd"} (targets/badge names #{:auto/center :auto/odd :auto/even})))
    (is (= {:text "#2"} (targets/badge names #{:auto.laser/p2})) "a laser by its place")
    (is (= {:text "Beams"} (targets/badge names #{:beams})) "five letters stay"))
  (testing "a cell's badge says where an inherited one comes from"
    (let [b (targets/cell-badge names {:items [{:type :preset :id :x}]} :auto/left nil 2)]
      (is (= {:text "L" :targets #{:auto/left} :inherited? true :from "from column 3"} b))
      (is (= "Left · from column 3" (targets/cell-badge-tooltip names b))))
    (is (nil? (targets/cell-badge names {:items [{:type :preset :id :x}]} nil nil 0)) "All: no badge")))

(deftest ref-name-test
  (is (= "Left" (targets/ref-name names :auto/left)))
  (is (= "Laser 2" (targets/ref-name names :auto.laser/p2)))
  (is (= "All" (targets/ref-name names :all)))
  (is (= "All" (targets/ref-name {} :all)) "All even with no groups")
  (is (= "Front (missing)" (targets/ref-name names :front)) "one the show no longer has")
  (testing "a target's text"
    (is (= "Left" (targets/target-text names :auto/left)))
    (is (= "Left + Right" (targets/target-text names [:auto/left :auto/right])) "§7.3: a union names each ref")
    (is (= "Left + Graphics" (targets/target-text names [:auto/left :graphics])))
    (is (nil? (targets/target-text names nil)))))

(deftest press-items-draw-nowhere-test
  (let [cue (fn [& items] {:editor-type :timeline :target :auto/right :tracks [{:id :t :type :track}] :items (vec items)})]
    (is (= #{} (targets/cue-refs (cue {:id :p :type :press :role :hit :track-id :t}) nil nil)) "a press alone")
    (is (= #{} (targets/cue-refs (cue {:id :f :type :fx :track-id :t} {:id :a :type :automation :track-id :t}
                                      {:id :b :type :blackout :track-id :t})
                                 nil nil))
        "FX, automation and BLACKOUT items")
    (is (= #{:auto/left} (targets/cue-refs (cue {:id :p :type :press :track-id :t}
                                             {:id :c :type :preset :preset-id :circle :track-id :t :target :auto/left})
                                        nil nil))
        "a clip beside it still counts")))

(deftest no-zone-refs-in-src-test
  (testing "invariant 1 of the zone maps removal: no ref in src/ is a zone (:zone/<letter>)"
    (let [hits (for [f (file-seq (io/file "src"))
                     :when (.isFile ^java.io.File f)
                     [i line] (map-indexed vector (str/split-lines (slurp f)))
                     :when (re-find #":zone/[a-z]" line)]
                 (str (.getPath ^java.io.File f) ":" (inc i)))]
      (is (empty? hits) (pr-str hits)))))

(def ^:private stepping
  {:rows [:auto/left :auto/right :beams]
   :steps [[:auto/left] [:auto/right] [] [:auto/left :auto/right]]
   :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})

(deftest cue-steps-fallback-test
  (is (= {:target :auto/right :from :steps} (targets/cue-fallback nil :graphics :beams 2 :auto/right))
      "the step's target is the cue's own, before the column's and the show's")
  (is (= {:target nil :from :steps :rest? true} (targets/cue-fallback nil :graphics :beams 2 targets/rest-step))
      "a rest has no target and doesn't fall through (invariant 4)")
  (is (= {:target :graphics :from :column :via 2} (targets/cue-fallback nil :graphics :beams 2 nil)) "no steps: as before")
  (testing "resolve-item passes a rest on, and an item's own target wins over it (invariant 3)"
    (let [rest (targets/cue-fallback nil nil nil nil targets/rest-step)]
      (is (identical? rest (targets/resolve-item nil nil nil rest)))
      (is (= {:target :auto.laser/p2 :from :item} (targets/resolve-item :auto.laser/p2 nil nil rest)))
      (is (= {:target :beams :from :track :via :t1} (targets/resolve-item nil {:target :beams :via :t1} nil rest)))
      (is (identical? rest (targets/resolve-item nil nil (targets/inherited rest :g1) rest)) "a group passes it to its children")))
  (is (= "from the cue's steps" (targets/from-text {:target :auto/left :from :steps}))))

(deftest steps-readers-use-the-union-test
  (let [cue {:items [{:type :preset :id :p :preset-id :circle}
                     {:type :preset :id :own :preset-id :square :target :auto.laser/p2}]
             :target-steps stepping}]
    (is (= #{:auto/left :auto/right :auto.laser/p2} (targets/cue-refs cue :graphics :beams))
        "cue-refs: every row some step lights, on every step, and never the column's or show's (invariant 6)")
    (is (= #{:auto/left :auto/right} (targets/cue-refs (update cue :items pop) nil nil)) "Beams is a row no step lights")
    (is (= #{:crowd :auto.laser/p2} (targets/cue-refs {:items [{:type :preset :id :own :preset-id :square :target :auto.laser/p2}]
                                                       :target-steps {:rows [:crowd] :steps [[] [:crowd]]}}
                                                      nil nil))
        "steps onto the crowd reach it, even with no item inheriting them")
    (is (= #{} (targets/cue-refs {:items [] :target-steps stepping} nil nil)) "no preset: nothing")
    (let [explained (targets/explain-cue cue :graphics :beams 2)]
      (is (= {:target [:auto/left :auto/right] :from :steps} (:cue explained)) "explain-cue: the union")
      (is (= {:target [:auto/left :auto/right] :from :steps} (get-in explained [:items :p])))
      (is (= {:target :auto.laser/p2 :from :item} (get-in explained [:items :own]))))
    (is (= {:target nil :from :steps :rest? true}
           (:cue (targets/explain-cue {:items [] :target-steps {:rows [:auto/left] :steps [[] []]}} :graphics nil 2)))
        "steps that light nothing: a rest, not the column's")
    (let [b (targets/cell-badge names cue :graphics :beams 2)]
      (is (= "#2/L+R" (:text b)) "cell-badge: the item's own, and the union")
      (is (false? (:inherited? b)) "steps are the cue's own: not dim"))))

(deftest steps-that-arent-a-map-are-no-steps-test
  (doseq [bad ["x" 7 [] [[:auto/left]]]]
    (is (nil? (targets/cue-steps {:target-steps bad})) (pr-str bad))
    (let [cue {:items [{:type :preset :id :p :preset-id :circle}] :target :auto/right :target-steps bad}]
      (is (= #{:auto/right} (targets/cue-refs cue :graphics nil)) (str (pr-str bad) ": the cue's target is its reach"))
      (is (= {:target :auto/right :from :cue} (:cue (targets/explain-cue cue :graphics nil 2)))
          (str (pr-str bad) ": the cue plays its target")))
    (is (= {:target :graphics :from :column :via 2}
           (:cue (targets/explain-cue {:items [] :target-steps bad} :graphics nil 2)))
        (str (pr-str bad) " and no target: the column's")))
  (is (= stepping (targets/cue-steps {:target-steps stepping})) "a map is the cue's steps")
  (is (nil? (targets/cue-steps {})) "none")
  (is (nil? (targets/cue-steps "x")) "a cue that isn't a map"))
