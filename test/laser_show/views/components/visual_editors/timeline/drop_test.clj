(ns laser-show.views.components.visual-editors.timeline.drop-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.hits :as hits]
            [laser-show.timeline.layout :as layout]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]))

(def ^:private clip-a
  {:id :a :type :preset :preset-id :circle :track-id :t1 :timeline/start 2.0 :timeline/duration 4.0
   :effects [{:id :e0 :effect-id :scale :params {} :enabled? true}
             {:id :e1 :effect-id :rotation :params {} :enabled? true}]})

(def ^:private cue
  {:editor-type :timeline
   :tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}
            {:id :t2 :type :track}]
   :items [clip-a]})

(def ^:private rows (layout/rows (:tracks cue) (:items cue)))

(def ^:private view {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000 :height 400})

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-000000000001")

(def ^:private opts {:show-id show-id :cue cue :snap {:enabled? true :value 0.25}})

(def ^:private square {:laser-show/drag :bank-item :kind :preset :id :square :category :geometric})
(def ^:private scale {:laser-show/drag :bank-item :kind :effect :id :scale :category :shape})
(def ^:private zone-fx {:laser-show/drag :bank-item :kind :effect :id :zone-reroute :category :zone})

(defn- hit
  [x y]
  (assoc (hits/hit-test rows cue view x y #{}) :beat (layout/x->beat view x)))

(defn- drop-at [payload x y] (drop/drop-target payload (hit x y) opts))

(def ^:private add-clip {:event/type :timeline/add-preset-to-track :show-id show-id :item-id :square})
(def ^:private add-fx {:event/type :timeline/add-effect-to-item :show-id show-id :item-id :scale})

(deftest preset-on-lane-snaps-start-test
  (is (= {:event (assoc add-clip :track-id :t2 :start 8.25)
          :preview {:ghost {:row-id :t2 :start 8.25 :length 4.0}}}
         (drop-at square 413 118)))
  (testing "never before 0, and unsnapped when snap is off"
    (is (= 0.0 (get-in (drop/drop-target square (assoc (hit 5 118) :beat -0.4) opts) [:event :start])))
    (is (= 8.26 (get-in (drop/drop-target square (hit 413 118) (assoc opts :snap {:enabled? false :value 0.25}))
                        [:event :start])))
    (is (= 8.26 (get-in (drop/drop-target square (hit 413 118) (dissoc opts :snap)) [:event :start])))))

(deftest preset-on-folder-row-targets-folder-test
  (testing "the event names the folder; the ghost is on the leaf the handler will pick"
    (is (= {:event (assoc add-clip :track-id :f :start 3.0)
            :preview {:ghost {:row-id :t1 :start 3.0 :length 4.0}}}
           (drop-at square 150 49)))
    (is (= :f (get-in (drop-at square 600 40) [:event :track-id])) "the empty part of the folder row"))
  (testing "no leaf track anywhere: nothing to add to"
    (let [tracks [{:id :g :type :group :items []}]
          r (first (layout/rows tracks []))]
      (is (nil? (drop/drop-target square {:type :lane :row r :row-idx 0 :beat 1.0} (assoc opts :cue {:tracks tracks})))))))

(deftest preset-or-grid-cue-on-a-clip-replaces-it-test
  (let [replace-by (fn [item ids] {:event {:event/type :timeline/replace-content :show-id show-id :clip-id :a :item item}
                                   :preview {:highlight-clips ids}})
        square-item {:kind :preset :id :square}
        beside (fn [id more] (merge {:id id :type :preset :preset-id :circle :track-id :t2 :timeline/start 3.0 :timeline/duration 2.0} more))
        with (update cue :items conj (beside :b {}) (beside :n {:type :note}) (beside :p {:type :press}))
        drop-with (fn [more] (drop/drop-target square (hit 150 81) (merge opts {:cue with} more)))]
    (is (= (replace-by square-item #{:a}) (drop-at square 150 81)))
    (is (= (replace-by {:kind :grid :id show-id} #{:a}) (drop-at {:kind :grid :id show-id} 150 81)))
    (testing "every clip that will change is outlined, no note or press"
      (is (= (replace-by square-item #{:a :b}) (drop-with {:selection #{:a :b :n :p}})))
      (is (= (replace-by square-item #{:a :b})
             (drop-with {:time-selection {:from 2.5 :to 3.5 :lanes [{:track :t1} {:track :t2}]}})))
      (is (= (replace-by square-item #{:a}) (drop-with {:selection #{:b :n}})) "outside the selection: it alone"))))

(deftest a-preset-or-grid-cue-on-a-note-converts-it-test
  (let [note-hit (assoc-in (hit 150 81) [:clip :type] :note)
        opts (assoc opts :selection #{:a :b :c}
                    :cue (assoc cue :items [(assoc clip-a :type :note) (assoc clip-a :id :b :type :note) (assoc clip-a :id :c)]))
        cell #uuid "6f1c0000-0000-4000-8000-000000000002"
        convert (fn [item] {:event {:event/type :timeline/convert-notes :show-id show-id :clip-id :a :item item}
                            :preview {:highlight-clips #{:a :b}}})]
    (is (= (convert {:kind :preset :id :square}) (drop/drop-target square note-hit opts)))
    (is (= (convert {:kind :preset :id :text :params {:text "HI"}})
           (drop/drop-target {:kind :preset :id :text :params {:text "HI"}} note-hit opts)))
    (is (= (convert {:kind :grid :id cell}) (drop/drop-target {:kind :grid :id cell} note-hit opts)))
    (is (nil? (drop/drop-target scale note-hit opts)) "a note takes no effect")
    (is (= :timeline/add-preset-to-track
           (get-in (drop/drop-target square (assoc-in (hit 150 49) [:clip :type] :note) opts) [:event :event/type]))
        "a folder's summary bar isn't the note")))

(deftest drop-under-the-last-row-makes-a-track-test
  (is (= {:event (assoc add-clip :new-track? true :start 8.25)
          :preview {:ghost {:new-track? true :start 8.25 :length 4.0}}}
         (drop-at square 413 200)))
  (is (= :timeline/add-grid-cue-to-track
         (get-in (drop-at {:kind :grid :id show-id} 413 200) [:event :event/type])))
  (is (nil? (drop-at scale 413 200)) "an effect needs a clip or track"))

(deftest preset-on-header-uses-cursor-test
  (is (= {:event (assoc add-clip :track-id :t2)}
         (drop/drop-target square {:type :header :track-id :t2} opts)))
  (is (nil? (drop/drop-target square {:type :header} opts))))

(deftest effect-on-clip-targets-clip-test
  (is (= {:event (assoc add-fx :target-item-ids #{:a} :select-target? true)
          :preview {:highlight-clips #{:a}}}
         (drop-at scale 150 81)))
  (let [with (update cue :items conj (assoc clip-a :id :b) (assoc clip-a :id :n :type :note) (assoc clip-a :id :p :type :press))
        drop-with (fn [selection] (drop/drop-target scale (hit 150 81) (assoc opts :cue with :selection selection)))]
    (is (= {:event (assoc add-fx :target-item-ids #{:a :b}) :preview {:highlight-clips #{:a :b}}}
           (drop-with #{:a :b :n :p}))
        "one of several selected: each that takes an effect, and they stay selected")
    (is (= (drop-at scale 150 81) (drop-with #{:b :n})) "outside the selection: it alone")))

(deftest effect-on-lane-header-and-summary-targets-track-test
  (is (= {:event (assoc add-fx :target-track-id :t1 :select-target? true)
          :preview {:highlight-row :t1}}
         (drop-at scale 400 81))
      "empty part of :t1")
  (is (= {:event (assoc add-fx :target-track-id :t2 :select-target? true)
          :preview {:highlight-row :t2}}
         (drop/drop-target scale {:type :header :track-id :t2} opts)))
  (is (= {:event (assoc add-fx :target-track-id :f :select-target? true)
          :preview {:highlight-row :f}}
         (drop-at scale 150 49))
      "the summary bar on folder :f"))

(deftest zone-effect-only-on-clips-test
  (is (= (assoc add-fx :item-id :zone-reroute :target-item-ids #{:a} :select-target? true)
         (:event (drop-at zone-fx 150 81))))
  (is (= #{:a} (get-in (drop-at (assoc zone-fx :category #{:zone :shape}) 150 81) [:event :target-item-ids]))
      "a category set containing :zone")
  (doseq [[what h] [["lane" (hit 400 81)]
                    ["summary bar" (hit 150 49)]
                    ["header" {:type :header :track-id :t2}]
                    ["track chain" {:type :chain :index 0 :target {:kind :track :entity {:id :t2}}}]]]
    (is (nil? (drop/drop-target zone-fx h opts)) what))
  (is (= 1 (get-in (drop/drop-target zone-fx {:type :chain :index 1 :target {:kind :clip :entity clip-a}} opts)
                   [:event :index]))
      "the chain of a clip is that clip"))

(deftest rejected-hits-and-payloads-test
  (testing "ruler, loop, end marker"
    (doseq [[what h] [["ruler" (hit 150 20)]
                      ["loop" {:type :loop :edge :center}]
                      ["end" {:type :end :beat 16.0}]
                      ["empty, no beat" {:type :empty}]
                      ["nil" nil]
                      ["odd" {:type :clip}]
                      ["odd lane" {:type :lane :beat 1.0}]
                      ["not a map" [:lane]]]
            p [square scale]]
      (is (nil? (drop/drop-target p h opts)) (str what " " (:kind p))))
    (is (nil? (drop/drop-target square {:type :lane :row {:id :t2} :beat "x"} opts)) "a preset needs a beat"))
  (testing "foreign or malformed payloads"
    (doseq [p [nil {} "square" {:kind :preset} {:kind :preset :id "square"} {:kind :clip :id :a}
               {:kind :effect :id :scale :category "shape"} {:kind :effect :id :scale :category #{"shape"}}]]
      (is (nil? (drop/drop-target p (hit 413 118) opts)) (pr-str p))))
  (testing "odd opts don't throw"
    (is (nil? (drop/drop-target square (hit 150 49) {:cue {:tracks :nonsense}})))))

(deftest chain-insert-index-test
  (let [spans [[0 320] [326 320]]]
    (is (= 0 (drop/chain-insert-index spans 100)))
    (is (= 1 (drop/chain-insert-index spans 400)))
    (is (= 2 (drop/chain-insert-index spans 700)))
    (is (= 0 (drop/chain-insert-index [] 50)) "no cards"))
  (is (= [1 2 3] (mapv #(drop/chain-insert-index [[0 36] [42 36] [84 320]] %) [50 70 300])) "folded cards are narrow"))

(deftest chain-drop-test
  (let [on-chain (fn [target i] (drop/drop-target scale {:type :chain :target target :index i} opts))]
    (is (= {:event (assoc add-fx :target-item-ids #{:a} :index 1)}
           (on-chain {:kind :clip :entity clip-a} (drop/chain-insert-index [[0 320] [326 320]] 400))))
    (is (= {:event (assoc add-fx :target-track-id :f :index 0)}
           (on-chain {:kind :track :entity {:id :f :type :group}} 0)))
    (is (= {:event (assoc add-fx :target-item-ids #{:a})} (on-chain {:kind :clips :ids #{:a :gone}} 0))
        "several clips: at the end of each that's there")
    (is (nil? (on-chain {:kind :clips :ids #{:gone}} 0)))
    (is (nil? (on-chain {:kind :timeline} 0)))
    (is (nil? (on-chain {:kind :clip :entity clip-a} nil)) "needs an index")
    (is (nil? (drop/drop-target square {:type :chain :target {:kind :clip :entity clip-a} :index 0} opts))
        "presets don't go in the chain")))

(def ^:private lane-cue
  {:editor-type :timeline
   :tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}
            {:id :t2 :type :track :takes-shown? true :takes [{:id :k1 :spans [[0.0 8.0]]}]}]
   :items [clip-a
           {:id :la :type :preset :preset-id :square :track-id :t2 :take-id :k1 :timeline/start 0.0 :timeline/duration 2.0}
           {:id :p :type :press :track-id :t2 :timeline/start 3.0 :timeline/duration 0.4}
           {:id :b :type :blackout :track-id :t2 :timeline/start 10.0 :timeline/duration 2.0}
           {:id :x :type :fx :track-id :t2 :effects [] :timeline/start 14.0 :timeline/duration 2.0}]})

(def ^:private lane-rows (layout/rows (:tracks lane-cue) (:items lane-cue)))

(defn- lane-drop [payload x y]
  (drop/drop-target payload
                    (assoc (hits/hit-test lane-rows lane-cue view x y #{}) :beat (layout/x->beat view x))
                    (assoc opts :cue lane-cue)))

(defn- lane-row-y [pred]
  (let [r (first (filter pred lane-rows))]
    (+ (layout/row-y view r) (/ (double (:h r)) 2.0))))

(def ^:private t2-y (lane-row-y #(= :t2 (:id %))))
(def ^:private k1-y (lane-row-y #(= :take (:kind %))))

(deftest preset-drop-on-a-lane-row-test
  (is (= {:event (assoc add-clip :track-id :t2 :take-id :k1 :start 8.0)
          :preview {:ghost {:row-id [:t2 :k1] :start 8.0 :length 4.0}}}
         (lane-drop square 400 k1-y)))
  (is (= [:timeline/replace-content :la] ((juxt :event/type :clip-id) (:event (lane-drop square 50 k1-y))))
      "a lane's clip is replaced there")
  (doseq [[what x] [["a press" 150] ["a blackout" 550] ["an FX item" 750]]]
    (is (= [:timeline/add-preset-to-track :t2] ((juxt :event/type :track-id) (:event (lane-drop square x t2-y)))) what)))

(deftest effect-drop-on-a-no-light-item-is-refused-test
  (doseq [[what x] [["a press" 150] ["a blackout" 550]]]
    (is (nil? (lane-drop scale x t2-y)) what))
  (is (= #{:x} (get-in (lane-drop scale 750 t2-y) [:event :target-item-ids])) "an :fx item takes it")
  (is (nil? (lane-drop scale 400 k1-y)) "a lane row's background")
  (is (= #{:la} (get-in (lane-drop scale 50 k1-y) [:event :target-item-ids])) "a lane item takes it"))

(deftest preset-drop-carries-params-test
  (let [file {:sha "g" :name "GHOST.ild" :frames 916}
        ilda (assoc square :id :ilda :category :ilda :params {:file file})]
    (is (drop/valid-payload? ilda))
    (is (not (drop/valid-payload? (assoc ilda :params "x"))))
    (is (= {:file file} (get-in (drop-at ilda 413 118) [:event :params])))
    (is (not (contains? (:event (drop-at square 413 118)) :params)))))

(deftest nothing-lands-on-an-envelope-row-test
  (is (nil? (drop/drop-target square {:type :envelope :row {:id [:envelope :a :e0 :x-scale] :kind :envelope} :beat 2.0 :lit? true}
                              opts))
      "on a clip envelope row")
  (is (nil? (drop/drop-target square {:type :envelope :row {:id [:track-envelope :t1 :e7 :hue] :kind :envelope :track-envelope? true} :beat 2.0 :lit? true}
                              opts))
      "on a track envelope row")
  (is (nil? (drop/drop-target square {:type :envelope :row {:id [:master-envelope :slider-1] :kind :envelope :master-envelope? true} :beat 2.0 :lit? true}
                              opts))
      "on a master envelope row"))
