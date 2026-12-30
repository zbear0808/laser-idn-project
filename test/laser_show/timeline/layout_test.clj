(ns laser-show.timeline.layout-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.param-curves :as curves]
            [laser-show.timeline.hits :as hits]
            [laser-show.timeline.layout :as layout]))

(def ^:private tracks
  [{:id :f :type :group :items [{:id :t1 :type :track} {:id :t2 :type :track}]}
   {:id :t3 :type :track}])

(def ^:private clips
  [{:id :a :track-id :t1 :timeline/start 0.0 :timeline/duration 4.0}
   {:id :b :track-id :t2 :timeline/start 2.0 :timeline/duration 2.0}
   {:id :c :track-id :t3 :timeline/start 8.0 :timeline/duration 4.0}])

(defn- shape [rows] (mapv (juxt :id :kind :y :h) rows))

(deftest bar-beat-label-names-the-beat-a-beat-is-in-test
  (is (= ["1" "1.2" "2" "2.4" "2.4" "3" "3"]
         (mapv layout/bar-beat-label [0.0 1.0 4.0 7.0 7.5 7.9999999999 8.0]))))

(deftest rows-examples-test
  (testing "expanded: the folder, then each track under it"
    (is (= [[:f :folder 0 26] [:t1 :track 27 44] [:t2 :track 72 44] [:t3 :track 117 44]]
           (shape (layout/rows tracks clips)))))
  (testing "f collapsed"
    (is (= [[:f :folder 0 26] [:t3 :track 27 44]]
           (shape (layout/rows (assoc-in tracks [0 :collapsed?] true) clips)))))
  (testing "depth, clips and inherited targets"
    (let [rows (layout/rows (assoc-in tracks [0 :target] :auto/left) clips)
          by-id (into {} (map (juxt :id identity)) rows)]
      (is (= [0 1 1 0] (mapv :depth rows)))
      (is (= [:a] (mapv :id (get-in by-id [:t1 :clips]))))
      (is (= [:auto/left true] ((juxt :target :target-inherited?) (by-id :t1))))
      (is (= [:auto/left false] ((juxt :target :target-inherited?) (by-id :f))))
      (is (= [nil true] ((juxt :target :target-inherited?) (by-id :t3))) "top level, no target: the cue's"))))

(deftest collapsed-folder-summarizes-children-test
  (let [rows (layout/rows (assoc-in tracks [0 :collapsed?] true) clips)]
    (is (= [:a :b] (mapv :id (:summary-clips (first rows)))))
    (is (= [] (:clips (first rows)))))
  (testing "expanded folders summarize too"
    (is (= [:a :b] (mapv :id (:summary-clips (first (layout/rows tracks clips))))))))

(deftest track-colors-test
  (let [colors (layout/track-colors [{:id :f :type :group :items [{:id :t1 :type :track}
                                                                 {:id :t2 :type :track :color "#123456"}]}
                                     {:id :t3 :type :track}])]
    (is (= {:t1 "#4A90D9" :t2 "#123456" :t3 "#9B59B6"} colors))))

(def ^:private view {:zoom 50.0 :scroll-beat 10.0 :scroll-y 0.0 :width 1000 :height 400})

(deftest zoom-at-keeps-focal-beat-test
  (testing "zoomed 2× at x 500: beat 20 stays under it"
    (let [v (layout/zoom-at view 500 2.0)]
      (is (= 100.0 (:zoom v)))
      (is (= 15.0 (:scroll-beat v)))
      (is (== 20.0 (layout/x->beat v 500)))))
  (testing "clamped to the max zoom"
    (is (= 400.0 (:zoom (layout/zoom-at view 500 1000.0)))))
  (testing "never scrolls before beat 0"
    (is (= 0.0 (:scroll-beat (layout/zoom-at (assoc view :scroll-beat 0.0) 500 0.5))))))

(deftest scroll-clamp-test
  (is (= 0.0 (:scroll-beat (layout/scroll-by (assoc view :scroll-beat 2.0) -300 0))))
  (is (= [0.0 500.0] (layout/visible-beat-range (assoc view :zoom 2.0 :scroll-beat 0.0)))
      "long shows fit; there's no width cap")
  (testing "the open area is under the last row, inside the canvas"
    (let [rows [{:y 0 :h 40}]
          v (assoc view :scroll-y 0.0 :height 200.0)
          y0 (:ruler-h layout/metrics)]
      (is (= [false false true false]
             (mapv #(layout/below-rows? rows v %) [(dec y0) (+ y0 10) (+ y0 60) 200])))
      (is (= 41 (:y (layout/new-track-row rows []))))
      (is (zero? (:y (layout/new-track-row [] []))))))
  (testing "clamp-view keeps the scroll inside the content"
    (let [v (layout/clamp-view (assoc view :scroll-beat 90.0 :scroll-y 500.0) 64.0 200.0)]
      (is (= 44.0 (:scroll-beat v)) "64 beats of content, 20 visible")
      (is (= 0.0 (:scroll-y v)) "content shorter than the lanes"))))

(deftest beat-x-roundtrip-test
  (let [rnd (java.util.Random. 3)]
    (dotimes [_ 200]
      (let [v {:zoom (+ 2.0 (* 398.0 (.nextDouble rnd))) :scroll-beat (* 100 (.nextDouble rnd)) :width 800}
            beat (* 500 (.nextDouble rnd))]
        (is (< (Math/abs (- beat (layout/x->beat v (layout/beat->x v beat)))) 1e-9))))))

(deftest ruler-ticks-levels-test
  (let [kinds (fn [zoom] (set (map :kind (layout/ruler-ticks {:zoom zoom :scroll-beat 0.0 :width 800}))))]
    (is (= #{:bar} (kinds 3.0)))
    (is (= #{:bar :beat} (kinds 12.0)))
    (is (= #{:bar :beat} (kinds 50.0)))
    (is (= #{:bar :beat :sub} (kinds 120.0))))
  (testing "labels: bars at 1-based bar numbers, beats as bar.beat"
    (let [ticks (layout/ruler-ticks {:zoom 50.0 :scroll-beat 0.0 :width 400})]
      (is (= ["1" "1.2" "1.3" "1.4" "2" "2.2"] (take 6 (keep :label ticks))))
      (is (= [0.0 50.0] (take 2 (map :x ticks))))))
  (testing "below 24 px/beat only bars are labelled"
    (is (every? #(= :bar (:kind %)) (filter :label (layout/ruler-ticks {:zoom 12.0 :scroll-beat 0.0 :width 800}))))))

(def ^:private rows (layout/rows tracks clips))
(def ^:private v0 {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000 :height 400})

(deftest hit-test-topmost-first-test
  (let [overlap (layout/rows [{:id :t :type :track}]
                             [{:id :x :track-id :t :timeline/start 0.0 :timeline/duration 4.0}
                              {:id :y :track-id :t :timeline/start 2.0 :timeline/duration 4.0}])
        y (+ 36 18)]
    (is (= :y (get-in (hits/hit-test overlap {} v0 150 y #{}) [:clip :id])) "later start is on top")
    (is (= :x (get-in (hits/hit-test overlap {} v0 150 y #{:x}) [:clip :id])) "selected is on top"))
  (testing "edges"
    (is (= :left (:edge (hits/hit-test rows {} v0 3 (+ 36 27 18) #{}))))
    (is (= :right (:edge (hits/hit-test rows {} v0 196 (+ 36 27 18) #{}))))
    (is (= :center (:edge (hits/hit-test rows {} v0 100 (+ 36 27 18) #{})))))
  (testing "lanes, the ruler and below the rows"
    (is (= :lane (:type (hits/hit-test rows {} v0 600 (+ 36 27 18) #{}))))
    (is (= :ruler (:type (hits/hit-test rows {} v0 600 10 #{}))))
    (is (= :empty (:type (hits/hit-test rows {} v0 600 390 #{}))))))

(deftest hit-test-loop-band-only-test
  (let [cue {:loop {:enabled? true :start 0.0 :duration 8.0}}]
    (is (= {:type :loop :edge :center} (hits/hit-test rows cue v0 200 33 #{})) "inside the 6 px band")
    (is (= :ruler (:type (hits/hit-test rows cue v0 200 12 #{}))) "above the band is ruler")
    (is (= :ruler (:type (hits/hit-test rows {} v0 200 33 #{}))) "no loop, no band")))

(deftest scrolled-rows-test
  (let [v (assoc v0 :scroll-y 27.0)]
    (is (= :t1 (:id (second (layout/row-at rows v (+ 36 5))))) "t1 is now at the top of the lanes")
    (is (= 36.0 (layout/row-y v (second rows))))))

(deftest ruler-time-mode-test
  (let [v {:zoom 50.0 :scroll-beat 0.0 :width 800}
        ticks (layout/ruler-ticks v {:mode :time :bpm 120.0 :tc-start 0.0 :fps 25})
        labelled (filter :label ticks)]
    (testing "120 BPM, 50 px/beat = 100 px/s: a label every second"
      (is (= ["00:00" "00:01" "00:02"] (take 3 (map :label labelled))))
      (is (= [0.0 2.0 4.0] (take 3 (map :beat labelled))) "1 s = 2 beats"))
    (testing "tc-start shifts the labels"
      (is (= "1:00:00" (:label (first (filter :label (layout/ruler-ticks v {:mode :time :bpm 120.0 :tc-start 3600.0}))))))))
  (testing "frame ticks at >= 400 px/s"
    (let [ticks (layout/ruler-ticks {:zoom 250.0 :scroll-beat 0.0 :width 400} {:mode :time :bpm 120.0 :fps 25})]
      (is (some #(= :sub (:kind %)) ticks))
      (is (< (Math/abs (- 0.08 (- (:beat (second ticks)) (:beat (first ticks))))) 1e-9) "1/25 s = 0.08 beats"))))

(deftest hit-test-end-marker-test
  (let [cue {:items [{:timeline/start 0.0 :timeline/duration 8.0}]}]
    (is (= {:type :end :beat 8.0} (hits/hit-test rows cue v0 401 12 #{})))
    (is (= :ruler (:type (hits/hit-test rows cue v0 380 12 #{}))))
    (is (= :ruler (:type (hits/hit-test rows (assoc cue :loop {:enabled? true :start 0.0 :duration 4.0}) v0 401 12 #{})))
        "a looping timeline has no end marker")))

(def ^:private with-lanes
  (conj clips
        {:id :la :track-id :t1 :take-id :k1 :timeline/start 0.0 :timeline/duration 1.0}
        {:id :lc :track-id :t3 :take-id :k3 :timeline/start 8.0 :timeline/duration 1.0}))

(deftest main-rows-hold-main-lane-items-test
  (let [by-id (into {} (map (juxt :id identity)) (layout/rows tracks with-lanes))]
    (is (= [:a] (mapv :id (get-in by-id [:t1 :clips]))) "a track row: its main lane")
    (is (= [:c] (mapv :id (get-in by-id [:t3 :clips]))))
    (is (= [:a :b] (mapv :id (get-in by-id [:f :summary-clips]))) "a folder's summary too"))
  (is (= [:a :b] (mapv :id (:summary-clips (first (layout/rows (assoc-in tracks [0 :collapsed?] true) with-lanes)))))
      "collapsed"))

(deftest visible-item-ids-test
  (is (= #{:a :b :c} (layout/visible-item-ids (layout/rows tracks with-lanes))) "no lane's")
  (is (= #{:a :b :c} (layout/visible-item-ids (layout/rows (assoc-in tracks [0 :collapsed?] true) with-lanes)))
      "a collapsed folder's tracks' clips, as its summary shows them")
  (is (= #{} (layout/visible-item-ids []))))

(def ^:private take-tracks
  [{:id :f :type :group :items [{:id :t1 :type :track :takes-shown? true
                                 :takes [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}
                                         {:id :k2 :name "Take 2" :spans [[0.0 4.0]]}]}
                                {:id :t2 :type :track}]}
   {:id :t3 :type :track :takes [{:id :k3 :spans [[8.0 12.0]]}]}])

(def ^:private take-items
  (conj clips
        {:id :la :track-id :t1 :take-id :k1 :timeline/start 0.0 :timeline/duration 1.0}
        {:id :lb :track-id :t1 :take-id :k2 :timeline/start 2.0 :timeline/duration 1.0}
        {:id :lc :track-id :t3 :take-id :k3 :timeline/start 8.0 :timeline/duration 1.0}))

(deftest rows-with-take-lanes-test
  (let [rows (layout/rows take-tracks take-items)]
    (is (= [[:f :folder 0 26] [:t1 :track 27 44] [[:t1 :k1] :take 72 38] [[:t1 :k2] :take 111 38]
            [:t2 :track 150 44] [:t3 :track 195 44]]
           (shape rows)))
    (let [[k1 k2] (filter #(= :take (:kind %)) rows)]
      (is (= [:t1 :k1 0 2] ((juxt :track-id :take-id :lane :depth) k1)))
      (is (= [:t1 :k2 1] ((juxt :track-id :take-id :lane) k2)))
      (is (= "Take 1" (get-in k1 [:take :name])))
      (is (= [:la] (mapv :id (:clips k1))) "a lane row holds its take's items")
      (is (= [:lb] (mapv :id (:clips k2))))
      (is (= (:color (second rows)) (:color k1)) "the track's colour"))
    (is (= [:a] (mapv :id (:clips (second rows)))) "the track row keeps its main lane")))

(deftest hidden-lanes-make-no-rows-test
  (is (= [:f :t1 :t2 :t3] (mapv :id (layout/rows (assoc-in take-tracks [0 :items 0 :takes-shown?] nil) take-items))))
  (testing "a track with no takes shows none, whatever it says"
    (is (= [:t] (mapv :id (layout/rows [{:id :t :type :track :takes-shown? true}] [])))))
  (testing "a collapsed folder hides its tracks' lanes"
    (is (= [:f :t3] (mapv :id (layout/rows (assoc-in take-tracks [0 :collapsed?] true) take-items))))))

(deftest track-index-skips-lane-rows-test
  (let [rows (layout/rows take-tracks take-items)]
    (is (= [0 1 1 1 2 3] (mapv :index rows)) "a lane row carries its track's index")
    (is (= (mapv :index (layout/rows (assoc-in take-tracks [0 :items 0 :takes-shown?] nil) take-items))
           (mapv :index (remove #(= :take (:kind %)) rows)))
        "track rows keep their index when lanes show")))

(deftest hit-test-lane-rows-and-marks-test
  (let [items (conj take-items
                    {:id :p :type :press :track-id :t1 :take-id :k1 :timeline/start 0.5 :timeline/duration 0.4})
        rows (layout/rows take-tracks items)
        lane-y (+ 36 64 15)]
    (testing "a lane row's background"
      (let [h (hits/hit-test rows {} v0 300 lane-y #{})]
        (is (= [:lane :take [:t1 :k1]] [(:type h) (get-in h [:row :kind]) (get-in h [:row :id])]))))
    (testing "a lane item"
      (is (= :la (get-in (hits/hit-test rows {} v0 40 lane-y #{}) [:clip :id]))))
    (testing "a press is hit before the clip it sits on, and never by an edge"
      (let [h (hits/hit-test rows {} v0 25 lane-y #{})]
        (is (= [:p :center] [(get-in h [:clip :id]) (:edge h)]))))
    (testing "the mark's rect is mark-px wide, centred on its start"
      (let [[x _ w] (layout/mark-rect v0 (nth rows 2) {:timeline/start 0.5})]
        (is (= [22.0 6.0] [x w]))))))

(deftest content-beats-counts-take-spans-test
  (is (= 32.0 (layout/content-beats {:items [] :tracks []})) "at least 16, plus 16")
  (is (= 56.0 (layout/content-beats {:items [] :tracks [{:id :t :type :track :takes [{:id :k :spans [[0.0 40.0]]}]}]}))))

(deftest a-bad-loop-is-no-loop-to-the-layout-test
  (let [cue (fn [lp] {:editor-type :timeline :tracks [{:id :t :type :track}] :loop lp
                      :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
                               :timeline/start 0.0 :timeline/duration 8.0}]})]
    (is (= 56.0 (layout/content-beats (cue {:enabled? true :start 0.0 :duration 40.0}))) "a loop's end counts")
    (is (nil? (layout/end-beat (cue {:enabled? true :start 0.0 :duration 4.0}))) "a looping show draws no end")
    (doseq [lp [{:enabled? true :start ##NaN :duration 40.0} {:enabled? true :start 0.0 :duration ##Inf}
                {:enabled? true :start "0" :duration 40.0} {:enabled? true :start 0.0 :duration "40"}
                {:enabled? true :start 0.0 :duration -4.0}]]
      (is (= 32.0 (layout/content-beats (cue lp))) (pr-str lp))
      (is (= 8.0 (layout/end-beat (cue lp))) (str (pr-str lp) ": it plays to its end, so the end is drawn")))))

(deftest a-clip-past-the-end-test
  (let [cue (fn [start more] (merge {:editor-type :timeline :tracks [{:id :t :type :track}] :timeline/length 16.0
                                     :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
                                              :timeline/start start :timeline/duration 8.0}]}
                                    more))]
    (doseq [[past? start more why] [[false 8.0 {} "ends at the end"]
                                    [true 9.0 {} "runs past it"]
                                    [true 20.0 {} "starts past it"]
                                    [false 20.0 {:timeline/length nil} "no typed length: the last clip is the end"]
                                    [false 20.0 {:loop {:enabled? true :start 0.0 :duration 4.0}} "a looping show has no end"]]]
      (is (= past? (layout/clip-past-end? (cue start more))) why))
    (is (false? (layout/clip-past-end? (assoc-in (cue 20.0 {}) [:items 0 :take-id] :k)))
        "a take lane's item: not what the show plays")))

(deftest automation-points-test
  (let [row {:kind :track :y 0 :h 36}
        item {:type :automation :timeline/start 4.0 :timeline/duration 4.0 :timeline/offset 4.0
              :points [[0.0 0.0] [8.0 1.0] [16.0 0.0]]}
        pts (layout/automation-points v0 row item)
        [_ cy _ ch] (layout/clip-rect v0 row item)
        value (fn [[_ y]] (- 1.0 (/ (- y cy) ch)))]
    (is (= [200.0 400.0] [(ffirst pts) (first (peek pts))]) "cut to its window, beats 4 to 8")
    (is (< (Math/abs (- 0.5 (value (first pts)))) 1e-9) "it starts at its own beat 4, half way up")
    (is (< (Math/abs (- 1.0 (value (peek pts)))) 1e-9) "and ends at its own beat 8")
    (is (= [] (layout/automation-points v0 row (dissoc item :points))))
    (testing "a point that isn't two finite numbers is no point"
      (doseq [bad [[8.0 ##NaN] [##NaN 1.0] [8.0 ##Inf] [##Inf 1.0] 8.0 {:beat 8.0} "8"]]
        (let [pts (layout/automation-points v0 row (assoc-in item [:points 1] bad))]
          (is (seq pts))
          (is (every? (fn [[x y]] (and (Double/isFinite x) (Double/isFinite y))) pts) (pr-str bad)))))))

(deftest several-destinations-get-lines-of-their-own-test
  (let [heights (fn [target & [mx]]
                  (mapv (juxt :kind :target-lines :h)
                        (layout/rows [{:id :f :type :group :target target :items [{:id :t :type :track}]}] [] (merge layout/metrics mx))))]
    (is (= [[:folder 0 26] [:track 0 44]] (heights nil) (heights :auto/left)) "one fits beside the name")
    (is (= [[:folder 1 44.0] [:track 1 44.0]] (heights [:auto/left :auto/right])) "a track's under the folder's too, as its header shows them")
    (is (= [[2 60.0] [2 60.0]] (mapv #(vec (rest (first (heights %)))) [[:auto/left :auto/center :auto/right] [:auto/left :auto/center :auto/right :every-laser]])) "a taller row, so none is cut")
    (is (= [1 44.0] (rest (second (heights [:auto/left :auto/right] {:track-heights {:t 28.0}})))) "however low the track was made")
    (is (= [1 44.0] (rest (second (heights nil {:show-target [:auto/left :auto/right]})))) "the show's own"))
  (is (= [0 61.0] (mapv :y (layout/shown-rows {:tracks [{:id :a :type :track :target [:auto/left :auto/center :auto/right :every-laser]} {:id :b :type :track}] :items []} nil)))
      "the rows below move down with it"))

(deftest visible-item-ids-with-lanes-test
  (is (= #{:a :b :c :la :lb} (layout/visible-item-ids (layout/rows take-tracks take-items)))
      "shown lanes' items, not hidden ones' (t3's)")
  (is (= #{:a :b :c} (layout/visible-item-ids (layout/rows (assoc-in take-tracks [0 :items 0 :takes-shown?] nil) take-items)))))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(defn- env-cue
  [& {:keys [take-id shown?]}]
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track :name "Track 1" :takes-shown? shown?
             :takes [{:id :k1 :name "Take 1" :spans [[0.0 16.0]]} {:id :k2 :name "Take 2" :spans [[0.0 16.0]]}]}
            {:id :t3 :type :track :name "Track 3"}]
   :items [(cond-> {:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true
                    :timeline/start 8.0 :timeline/duration 8.0
                    :effects [{:id :e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
                               :automation {:x-scale env-pts}}]}
             take-id (assoc :take-id take-id))]})

(def ^:private x-scale-edit {:clip-id :c1 :effect-id :e1 :key :x-scale})

(defn- lane-open
  [{:keys [clip-id effect-id]}]
  (when clip-id {:open-clips {:t1 clip-id} :open-effects #{effect-id}}))

(defn- env-rows [cue edit] (layout/shown-rows cue (lane-open edit)))

(def ^:private e1-row [:clip-effect :c1 :e1])

(deftest envelope-row-under-its-clip-test
  (testing "c1 on t1's main lane: its effect's row just after t1's, over its lane, the rows below lower"
    (let [cue (env-cue)
          rows (env-rows cue x-scale-edit)
          env (nth rows 2)]
      (is (= [[:t1 :track 0 44] [e1-row :effect 45 22] [[:envelope :c1 :e1 :x-scale] :envelope 68 96] [:t3 :track 165 44]] (shape rows)))
      (is (= {:track-id :t1 :clip-id :c1 :effect-id :e1 :key :x-scale :lit [8.0 16.0] :index 0 :clips [] :summary-clips []
              :label "X Scale" :points env-pts :origin 8.0}
             (select-keys env [:track-id :clip-id :effect-id :key :lit :index :clips :summary-clips :label :points :origin])))
      (is (= (shape (layout/rows (:tracks cue) (:items cue))) (shape (env-rows cue nil))) "no edit: the rows as they are")))
  (testing "t1's take lanes shown: after them"
    (is (= [:t1 [:t1 :k1] [:t1 :k2] e1-row [:envelope :c1 :e1 :x-scale] :t3] (mapv :id (env-rows (env-cue :shown? true) x-scale-edit)))))
  (testing "c1 on lane k1: just after k1's row"
    (is (= [:t1 [:t1 :k1] e1-row [:envelope :c1 :e1 :x-scale] [:t1 :k2] :t3]
           (mapv :id (env-rows (env-cue :take-id :k1 :shown? true) x-scale-edit)))))
  (testing "c1's row hidden (its lanes not shown): none"
    (is (= [:t1 :t3] (mapv :id (env-rows (env-cue :take-id :k1) x-scale-edit)))))
  (testing "c1 in a collapsed folder: none"
    (let [cue (assoc (env-cue) :tracks [{:id :f :type :group :collapsed? true :items [{:id :t1 :type :track}]}])]
      (is (= [:f] (mapv :id (env-rows cue x-scale-edit))))))
  (testing "c1 gone: none; e1 not open: its row, no lane"
    (is (= [:t1 :t3] (mapv :id (env-rows (env-cue) (assoc x-scale-edit :clip-id :gone)))))
    (is (= [:t1 e1-row :t3] (mapv :id (env-rows (env-cue) (assoc x-scale-edit :effect-id :gone))))))
  (testing "no envelope yet: no lane"
    (is (= [:t1 e1-row :t3] (mapv :id (env-rows (update-in (env-cue) [:items 0 :effects 0] dissoc :automation) x-scale-edit))))))

(deftest clip-effect-rows-test
  (let [scale (fn [id & more] (merge {:id id :effect-id :scale :enabled? true :params {}} (apply hash-map more)))
        cue (-> (env-cue)
                (assoc-in [:items 0 :effects 0 :automation :y-scale] [[0.0 0.5]])
                (update-in [:items 0 :effects] conj
                           (scale :e2 :enabled? false)
                           {:id :g :type :group :name "Look" :items [(scale :e3 :automation {:x-scale env-pts}) {:id :g2 :type :group :items [(scale :e4)]}]}))
        rows (fn [view] (into [] (filter #(= :c1 (:clip-id %))) (layout/shown-rows cue (merge {:open-clips {:t1 :c1}} view))))
        names (fn [view] (mapv (juxt #(or (:name %) (:label %)) :depth) (rows view)))
        by-node (into {} (map (juxt :node-id identity)) (rows {}))]
    (is (= [["Scale" 1] ["Scale" 1] ["Look" 1] ["Scale" 2] [nil 2] ["Scale" 3]] (names {})) "a folder in a folder")
    (is (= [["Scale" 1] ["Scale" 1] ["Look" 1]] (names {:folded-groups #{:g}})))
    (is (= [["Scale" 1] ["X Scale" 1] ["Y Scale" 1] ["Scale" 1] ["Look" 1]] (names {:folded-groups #{:g} :open-effects #{:e1}})))
    (is (= ["X Scale"] (keep :label (rows {:open-effects #{:e1} :hidden-lanes {:c1 [[:e1 :y-scale]]}}))))
    (is (= [2 0 1] (mapv #(count (:curves (by-node %))) [:e1 :e2 :e3])))
    (is (= [true false true] (mapv #(:on? (by-node %)) [:e1 :e2 :e3])))
    (testing "a group clip's children are folders, and one turned off turns off what it holds"
      (let [group {:id :c1 :type :group :track-id :t1 :timeline/start 0.0 :timeline/duration 4.0
                   :items [{:id :i1 :type :preset :preset-id :circle :enabled? false :effects [(scale :e5)]}
                           {:id :i2 :type :preset :preset-id :circle}]}
            rows (rest (layout/shown-rows (assoc cue :items [group]) {:open-clips {:t1 :c1}}))]
        (is (= [["Circle" false] ["Scale" false]] (mapv (juxt :name :on?) (take 2 rows))))
        (is (= [:t3] (mapv :id (drop 2 rows))) "a child with no effects has no row")))
    (testing "the ▸ is on the title of a clip wide enough, with effects"
      (let [row (first (layout/shown-rows cue nil))
            clip (first (:items cue))
            at (fn [clip zoom] (layout/disclosure-x {:zoom zoom :scroll-beat 0.0 :scroll-y 0.0} row clip))]
        (is (= 167.0 (at clip 20.0)))
        (is (nil? (at clip 2.0)))
        (is (nil? (at (dissoc clip :effects) 20.0)))))))

(def ^:private hit-view {:zoom 20.0 :scroll-beat 0.0 :scroll-y 0.0 :width 800 :height 600})

(deftest pose-row-and-its-hits-test
  (let [posed {:id :e1 :effect-id :scale :enabled? true :params {}
               :keyframe-modulator {:enabled? true :driver :time :time-unit :beats :loop-mode :loop :edge-behavior :clamp :period 4.0
                                    :keyframes [{:position 0.0 :params {:x-scale 0.0}} {:position 0.5 :params {:x-scale 5.0}}]}}
        with (fn [fx] (assoc-in (env-cue) [:items 0 :effects 0] fx))
        view {:open-clips {:t1 :c1} :open-effects #{:e1}}
        rows (layout/shown-rows (with posed) view)
        row (nth rows 2)
        hit (fn [rows x y] (select-keys (hits/hit-test rows (with posed) hit-view x y #{}) [:type :pose :on-point? :lit?]))]
    (is (= [[:t1 :track] [e1-row :effect] [[:poses :c1 :e1] :pose] [:t3 :track]] (mapv (juxt :id :kind) rows)) "one lane for them all")
    (is (= [40 [0.0 2.0 4.0 6.0]] [(:h row) (mapv :beat (:marks row))]))
    (is (= 1 (:pose (hit rows 280.0 124.0))) "in a later loop: the pose it repeats")
    (is (= {:type :pose :pose 1 :on-point? true :lit? true} (hit rows 200.0 124.0)))
    (is (= {:type :pose :lit? true} (hit rows 220.0 124.0)))
    (is (= {:type :pose :lit? false} (hit rows 100.0 124.0)))
    (testing "where a loop ends on a pose, that one, not the first come round again"
      (let [posed (assoc-in posed [:keyframe-modulator :keyframes 1 :position] 1.0)
            rows (layout/shown-rows (with posed) view)]
        (is (= 1 (:pose (hits/hit-test rows (with posed) hit-view 240.0 124.0 #{}))))
        (is (= 1 (:pose (hits/hit-test rows (with posed) hit-view 243.0 124.0 #{}))))))
    (testing "one value drawn: taller, on its curve, through every loop"
      (let [rows (layout/shown-rows (with posed) (assoc view :pose-params {:e1 :x-scale}))
            row (nth rows 2)]
        (is (= 96 (:h row)))
        (is (= [0.5 1.0] (:values row)))
        (is (= 1.0 (curves/value-at (:points row) 6.0)))
        (is (= {:type :pose :pose 1 :on-point? true :lit? true} (hit rows 200.0 107.0)))
        (is (= {:type :pose :pose 1 :on-point? false :lit? true} (hit rows 200.0 180.0)) "its stem")))
    (testing "a colour is drawn whole, never a channel's curve"
      (let [colour (assoc posed :effect-id :set-color)
            row (nth (layout/shown-rows (with colour) (assoc view :pose-params {:e1 :red})) 2)]
        (is (= [colour nil []] ((juxt :colour-of :spec :automatable) row)))))))

(deftest a-lane-only-for-what-moves-it-test
  (let [view {:open-clips {:t1 :c1} :open-effects #{:e1}}
        rows (fn [fx & [more]] (layout/shown-rows (assoc-in (env-cue) [:items 0 :effects 0] (assoc fx :id :e1)) (merge view more)))
        kinds (fn [rows] (mapv (juxt :kind #(or (:label %) (:name %))) (butlast (rest rows))))
        scale (fn [& more] (merge {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0}} (apply hash-map more)))
        sine {:type :sine :active? true :min 0.5 :max 2.0 :period 2.0}]
    (is (= [[:effect "Scale"]] (kinds (rows (scale)))) "nothing moves it: no lane, though it could have several")
    (is (= [[:effect "Scale"] [:wave "X Scale · Sine"]] (kinds (rows (scale :params {:x-scale sine :y-scale 1.0})))))
    (is (= [[:effect "Scale"] [:envelope "X Scale · off"] [:wave "X Scale · Sine"]]
           (kinds (rows (scale :params {:x-scale sine} :automation {:x-scale [[0.0 0.5]]} :automation-off #{:x-scale})))) "overridden: the wave plays")
    (is (= [[:effect "Scale"] [:wave "Keyframes"]]
           (kinds (rows (scale :keyframe-modulator {:enabled? true :driver :radial :keyframes [{:position 0.0 :params {:x-scale 1.0}}]})))))
    (testing "every effect's ▸ is there exactly when opening it adds a row"
      (doseq [{:keys [id]} (effects/list-effects)
              :let [k (:key (first (vals (effects/number-specs id))))
                    keyframes {:enabled? true :driver :time :time-unit :beats :period 4.0 :keyframes [{:position 0.0 :params {}}]}
                    ks (keys (effects/automatable-specs id))]
              fx (cond-> [{:effect-id id} {:effect-id id :keyframe-modulator keyframes} {:effect-id id :keyframe-modulator (assoc keyframes :driver :pos-x)}]
                   k (conj {:effect-id id :params {k sine}})
                   (seq ks) (conj {:effect-id id :automation {(first ks) [[0.0 0.5]]}}))
              hidden [nil {:hidden-lanes {:c1 (mapv #(vector :e1 %) ks)}}]
              :let [[_ row & lanes] (butlast (rows fx hidden))]]
        (is (= (:lanes? row) (boolean (seq lanes))) (pr-str id fx hidden))))))

(def ^:private track-auto-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track :name "Track 1"
             :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}
                        :automation {:hue [[0.0 0.0] [32.0 1.0]]}}]}
            {:id :f :type :group :name "F"
             :effects [{:id :e8 :effect-id :scale :enabled? true :params {}
                        :automation {:x-scale [[0.0 0.5]]}}]
             :items [{:id :t4 :type :track :name "Child"}]}]
   :master {:automation {:slider-1 [[0.0 1.0] [8.0 0.5]]}}
   :items []})

(def ^:private auto-ui {:automation-mode? true :shown-lanes {:t1 [[:e7 :hue]]} :folded-lanes #{}})

(deftest inline-track-and-master-automation-rows-test
  (let [rows (layout/with-track-automation-rows
               (layout/rows (:tracks track-auto-cue) (:items track-auto-cue))
               track-auto-cue auto-ui)
        by-id (into {} (map (juxt :id identity)) rows)]
    (is (= [[:t1 :track 0 44]
            [[:track-envelope :t1 :e7 :hue] :envelope 45 96]
            [:f :folder 142 26]
            [[:track-envelope :f :e8 :x-scale] :envelope 169 96]
            [:t4 :track 266 44]
            [[:master-envelope :slider-1] :envelope 311 96]]
           (shape rows)))
    (is (true? (:track-envelope? (by-id [:track-envelope :t1 :e7 :hue]))))
    (is (true? (:master-envelope? (by-id [:master-envelope :slider-1]))))
    (is (= "Track · Set Hue · Hue" (:label (by-id [:track-envelope :t1 :e7 :hue]))))
    (is (= "Folder · Scale · X Scale" (:label (by-id [:track-envelope :f :e8 :x-scale]))))
    (is (= "Master · Intensity" (:label (by-id [:master-envelope :slider-1]))))))

(defn- auto-rows
  [cue ui]
  (layout/with-track-automation-rows (layout/rows (:tracks cue) (:items cue)) cue ui))

(deftest the-masters-curve-shows-without-automation-mode-test
  (let [off (assoc auto-ui :automation-mode? false)
        tracks [[:t1 :track 0 44] [:f :folder 45 26] [:t4 :track 72 44]]
        no-points (assoc-in track-auto-cue [:master :automation :slider-1] [])]
    (is (= (conj tracks [[:master-envelope :slider-1] :envelope 117 44]) (shape (auto-rows track-auto-cue off)))
        "last, and a track high")
    (is (= tracks (shape (auto-rows track-auto-cue (assoc off :hidden-lanes {:master [:slider-1]})))) "hidden")
    (is (= tracks (shape (auto-rows no-points (assoc off :shown-lanes {:master [:slider-1]})))) "no points")))

(defn- lane-ids [cue ui] (into [] (keep layout/lane-id) (auto-rows cue ui)))

(deftest a-folders-lanes-stay-under-it-test
  (let [f-lane [:track-envelope :f :e8 :x-scale]
        collapsed (assoc-in track-auto-cue [:tracks 1 :collapsed?] true)]
    (is (= [:t1 [:track-envelope :t1 :e7 :hue] :f f-lane [:master-envelope :slider-1]]
           (mapv :id (auto-rows collapsed auto-ui)))
        "collapsed: its tracks are hidden, its own lanes aren't")
    (is (not-any? #{f-lane} (lane-ids track-auto-cue (assoc auto-ui :folded-lanes #{:f}))) "its lanes folded")
    (is (= [f-lane [:track-envelope :f :e8 :y-scale]]
           (filterv #(= :f (second %)) (lane-ids track-auto-cue (assoc auto-ui :shown-lanes {:f [[:e8 :y-scale]]}))))
        "a lane with no points, shown by hand")))

(deftest a-grouped-effects-lanes-and-dot-test
  (let [cue (update-in track-auto-cue [:tracks 0 :effects]
                       (fn [fxs] [{:id :g :type :group :items [{:id :g2 :type :group :items fxs}]}]))
        dots (fn [cue] (into {} (map (juxt :id :has-automation?)) (layout/rows (:tracks cue) (:items cue))))]
    (is (= [[:track-envelope :t1 :e7 :hue]] (filterv #(= :t1 (second %)) (lane-ids cue (assoc auto-ui :shown-lanes {}))))
        "two groups deep")
    (is (= {:t1 true :f true :t4 false} (dots cue)))
    (is (= {:t1 false :f true :t4 false} (dots (update-in cue [:tracks 0 :effects 0 :items 0 :items 0] dissoc :automation))))))

(deftest a-hidden-lane-is-hidden-with-its-points-test
  (let [track [:track-envelope :t1 :e7 :hue]
        folder [:track-envelope :f :e8 :x-scale]
        master [:master-envelope :slider-1]]
    (doseq [[hidden left] [[{} [track folder master]]
                           [{:t1 [[:e7 :hue]]} [folder master]]
                           [{:f [[:e8 :x-scale]]} [track master]]
                           [{:master [:slider-1]} [track folder]]
                           [{:t1 [[:e7 :no-such]] :master [:slider-2]} [track folder master]]]]
      (is (= left (lane-ids track-auto-cue (assoc auto-ui :hidden-lanes hidden))) (pr-str hidden)))
    (is (true? (:has-automation? (first (auto-rows track-auto-cue (assoc auto-ui :hidden-lanes {:t1 [[:e7 :hue]]})))))
        "the header's dot stays")))

(deftest envelope-hit-test-table-test
  (let [cue (env-cue)
        rows (env-rows cue x-scale-edit)
        at (fn [x y] (dissoc (hits/hit-test rows cue hit-view x (+ 23 y) #{:c1}) :row :row-idx))]
    (testing "the envelope row's top is at canvas 104; its value axis 107 to 197"
      (is (= {:type :envelope :lit? true :editable? true :beat 12.05 :value 0.7 :point 1} (update (at 241 111) :beat #(/ (Math/round (* 100 (double %))) 100.0)))
          "on its second point (own 4, show 12)")
      (is (= {:type :envelope :lit? true :editable? true :beat 10.0 :value 0.25} (at 200 151.5)) "the lit span, no point or line near")
      (is (= false (:lit? (at 100 129))) "before c1: grey")
      (is (= false (:lit? (at 330 129))) "after c1: grey")
      (is (nil? (:point (at 330 124))) "a hidden point has no handle")
      (is (= 0 (:point (at 162 125))) "a point within 5 px")
      (is (= 1.0 (:value (at 200 82))) "above the axis: 1")))
  (testing "an inline track envelope row's point is hit without selection"
    (let [rows (layout/with-track-automation-rows
                 (layout/rows (:tracks track-auto-cue) (:items track-auto-cue))
                 track-auto-cue auto-ui)
          y-of (fn [v] (+ 36 45 3 (* (- 1.0 v) 90)))
          hit (hits/hit-test rows track-auto-cue hit-view 0 (y-of 0.0) #{})]
      (is (= 0 (:point hit)))
      (is (= :envelope (:type hit)))
      (is (true? (:editable? hit))))))

(deftest segment-hit-test-table-test
  (let [cue (env-cue)
        rows (env-rows cue x-scale-edit)
        y-of (fn [v] (+ 107.0 (* 90.0 (- 1.0 (double v)))))
        at (fn [beat y] (select-keys (hits/hit-test rows cue hit-view (* 20.0 beat) y #{:c1})
                                     [:type :lit? :point :segment :near?]))]
    (doseq [[why beat y hit] [["on point 1" 12.0 (y-of 0.7) {:type :envelope :lit? true :point 1}]
                              ["on the line at beat 10" 10.0 (y-of 0.625) {:type :envelope :lit? true :segment 0}]
                              ["8 px above it" 10.0 (- (y-of 0.625) 8.0) {:type :envelope :lit? true :segment 0 :near? true}]
                              ["30 px above it: the background" 10.0 (- (y-of 0.625) 30.0) {:type :envelope :lit? true}]
                              ["3 px below the line at beat 14" 14.0 (+ (y-of 0.625) 3.0) {:type :envelope :lit? true :segment 1}]
                              ["beat 6: the grey part" 6.0 (y-of 0.55) {:type :envelope :lit? false}]]]
      (is (= hit (at beat y)) why))
    (testing "a bent segment is hit where it is drawn, not on the straight line between its points"
      (doseq [shape [:exp-grow :step]
              :let [cue (assoc-in (env-cue) [:items 0 :effects 0 :automation :x-scale] [[0.0 0.0 shape] [4.0 1.0]])
                    rows (env-rows cue x-scale-edit)
                    drawn (if (= :step shape) 0.0 (Math/pow 0.5 2.5))
                    hit (fn [v] (select-keys (hits/hit-test rows cue hit-view 200 (y-of v) #{:c1}) [:segment :near?]))]]
        (is (= {:segment 0} (hit drawn)) (str shape " on its line"))
        (is (= {} (hit 0.75)) (str shape " off it"))))
    (testing "a track lane with no points: its static line is segment -1"
      (let [cue (update-in track-auto-cue [:tracks 0 :effects 0] assoc :automation {} :params {:hue 180.0})
            rows (layout/shown-rows cue auto-ui)
            y-of (fn [v] (+ 84.0 (* 90.0 (- 1.0 (double v)))))]
        (is (= -1 (:segment (hits/hit-test rows cue hit-view 200 (y-of 0.5) #{}))))
        (is (= [-1 true] ((juxt :segment :near?) (hits/hit-test rows cue hit-view 200 (- (y-of 0.5) 9.0) #{}))))))
    (testing "an inline track envelope row: line hit past its last point holds flat"
      (let [rows (layout/with-track-automation-rows
                   (layout/rows (:tracks track-auto-cue) (:items track-auto-cue))
                   track-auto-cue auto-ui)
            curve-y (fn [v] (+ 36 45 3 (* (- 1.0 v) 90)))
            hit (hits/hit-test rows track-auto-cue hit-view 800 (curve-y 1.0) #{})]
        (is (= [:envelope 1 true] [(:type hit) (:segment hit) (:editable? hit)]))
        (is (= [:envelope 0] ((juxt :type :segment) (hits/hit-test rows track-auto-cue hit-view 320 (curve-y 0.5) #{}))))))))

(deftest points-across-test
  (let [pts [[0.0 0.1] [10.0 0.2] [20.0 0.3] [20.0 0.4] [30.0 0.5]]
        view {:zoom 10.0 :scroll-beat 0.0}]
    (doseq [[why origin x0 x1 span] [["all" 0.0 0.0 300.0 [0 5]]
                                     ["the points inside, and the one each side the line runs to" 0.0 120.0 250.0 [1 5]]
                                     ["none inside: the two either side" 0.0 120.0 180.0 [1 3]]
                                     ["before the first" 0.0 -50.0 -10.0 [0 1]]
                                     ["past the last" 0.0 400.0 500.0 [4 5]]
                                     ["from its origin" 100.0 1120.0 1180.0 [1 3]]]]
      (is (= span (layout/points-across view origin pts x0 x1)) why))
    (is (= [0 0] (layout/points-across view 0.0 [] 0.0 100.0)))))

(deftest lane-ids-and-the-selection-band-test
  (let [cue (env-cue)
        rows (env-rows cue x-scale-edit)
        [t1 _ env t3] rows
        track-rows (layout/with-track-automation-rows
                     (layout/rows (:tracks track-auto-cue) (:items track-auto-cue))
                     track-auto-cue auto-ui)
        track-env (second track-rows)]
    (is (= [nil [:envelope :c1 :e1 :x-scale] nil [:track-envelope :t1 :e7 :hue]]
           (mapv layout/lane-id [t1 env t3 track-env])))
    (is (= [180.0 220.0] (layout/selection-band hit-view env {:lanes [[:envelope :c1 :e1 :x-scale]] :start 9.0 :end 11.0})))
    (is (= [160.0 320.0] (layout/selection-band hit-view env {:lanes [[:envelope :c1 :e1 :x-scale]] :start 4.0 :end 20.0}))
        "an envelope row's band stops at its lit span")
    (is (= [80.0 400.0] (layout/selection-band hit-view track-env {:lanes [[:track-envelope :t1 :e7 :hue]] :start 4.0 :end 20.0}))
        "a track envelope row's spans freely")
    (is (nil? (layout/selection-band hit-view env {:lanes [[:track-envelope :t1 :e7 :hue]] :start 9.0 :end 11.0})) "not one of its lanes")
    (is (nil? (layout/selection-band hit-view env nil)))
    (testing "in-selection? clips as the band does"
      (let [sel {:lanes [[:envelope :c1 :e1 :x-scale]] :start 4.0 :end 20.0}]
        (is (true? (layout/in-selection? env sel 12.0)))
        (is (false? (layout/in-selection? env sel 6.0)) "outside the lit span")
        (is (false? (layout/in-selection? t1 sel 12.0)) "not one of its lanes")))))

(deftest shown-lanes-are-the-rows-lanes-test
  (is (= #{[:track-envelope :t1 :e7 :hue] [:track-envelope :f :e8 :x-scale] [:master-envelope :slider-1]}
         (layout/shown-lanes track-auto-cue auto-ui)))
  (is (= #{[:master-envelope :slider-1]} (layout/shown-lanes track-auto-cue nil)) "automation mode off: only the Master's")
  (is (= #{[:track-envelope :f :e8 :x-scale] [:master-envelope :slider-1]}
         (layout/shown-lanes track-auto-cue (assoc auto-ui :folded-lanes #{:t1})))
      "folded track hides its lane")
  (is (= #{[:envelope :c1 :e1 :x-scale]} (layout/shown-lanes (env-cue) (lane-open x-scale-edit))))
  (is (= #{} (layout/shown-lanes (env-cue) nil)) "no envelope open")
  (is (= #{} (layout/shown-lanes (env-cue :take-id :k1) (lane-open x-scale-edit))) "its clip on a take lane that isn't shown")
  (is (= #{[:envelope :c1 :e1 :x-scale]} (layout/shown-lanes (env-cue :take-id :k1 :shown? true) (lane-open x-scale-edit)))))

(deftest envelope-row-static-value-is-the-params-own-test
  (let [with-param (fn [p] (assoc-in track-auto-cue [:tracks 0 :effects 0] {:id :e7 :effect-id :scale :enabled? true :params {:x-scale p}}))
        static (fn [p] (:static (second (layout/shown-rows (with-param p) (assoc auto-ui :shown-lanes {:t1 [[:e7 :x-scale]]})))))
        close? (fn [a b] (< (Math/abs (- (double a) (double b))) 1e-9))]
    (is (close? 0.625 (static {:type :sine :min 0.5 :max 2.0 :period 4.0})) "a modulator's static value, 1.25, as a new curve starts")
    (is (close? 0.7 (static 2.0)))
    (is (close? 0.6 (static ##NaN)) "a bad value: the default, 1.0")))

(deftest lit-edges-are-the-clips-own-test
  (let [env (nth (env-rows (env-cue) x-scale-edit) 2)]
    (is (= [160.0 320.0] (layout/lit-edges hit-view env 800)) "both on the canvas")
    (is (= [120.0] (layout/lit-edges (assoc hit-view :scroll-beat 10.0) env 800)) "its start scrolled off: only its end")
    (is (= [160.0] (layout/lit-edges hit-view env 200)) "its end past the canvas: only its start")))

(deftest an-envelope-row-keeps-the-stripes-below-it-test
  (let [cue (env-cue)
        plain (layout/rows (:tracks cue) (:items cue))]
    (is (= (layout/alt-stripe-ids plain) (layout/alt-stripe-ids (env-rows cue x-scale-edit))))
    (is (= #{:t3} (layout/alt-stripe-ids plain)))))

(deftest overridden-lane-is-drawn-off-test
  (testing "an envelope row: :off? while its key is in its effect's :automation-off"
    (let [cue (env-cue)
          off (assoc-in cue [:items 0 :effects 0 :automation-off] #{:x-scale})]
      (is (false? (:off? (nth (env-rows cue x-scale-edit) 2))))
      (is (true? (:off? (nth (env-rows off x-scale-edit) 2))))
      (is (= "X Scale · off" (:label (nth (env-rows off x-scale-edit) 2))) "its header says so")))
  (testing "an inline track envelope row: :off? while its effect has its key off"
    (let [off (assoc-in track-auto-cue [:tracks 0 :effects 0 :automation-off] #{:hue})
          by-id (into {} (map (juxt :id identity))
                      (layout/with-track-automation-rows (layout/rows (:tracks off) (:items off)) off auto-ui))]
      (is (true? (:off? (by-id [:track-envelope :t1 :e7 :hue]))))
      (is (= "Track · Set Hue · Hue · off" (:label (by-id [:track-envelope :t1 :e7 :hue]))))
      (is (false? (:off? (by-id [:master-envelope :slider-1]))))
      (is (nil? (:off? (by-id :t1))) "a track row has none"))))

(deftest grid-lines-follow-snap-test
  (let [v {:zoom 50.0 :scroll-beat 0.0 :width 400}
        fixed (layout/grid-ticks v {:enabled? true :value 0.5 :adaptive? false} {:mode :bars})
        adaptive (layout/grid-ticks v {:enabled? true :value 0.5 :adaptive? true} {:mode :bars})]
    (is (= [0.0 0.5 1.0 1.5 2.0] (take 5 (map :beat fixed))) "fixed grid matches snap value")
    (is (= [0.0 1.0 2.0 3.0 4.0] (take 5 (map :beat adaptive))) "adaptive follows zoom")))

(deftest grid-step-is-the-drawn-spacing-test
  (doseq [[zoom value step] [[61.0 0.25 0.25] [20.0 0.25 0.5] [4.0 0.25 2.0] [0.1 0.25 16.0]]
          :let [view {:zoom zoom :scroll-beat 0.0 :width 400}
                beats (mapv :beat (layout/grid-ticks view {:value value} nil))]]
    (is (= step (layout/grid-step view value)) (str "zoom " zoom))
    (is (every? #(= step %) (map - (rest beats) beats)) (str "the lines at zoom " zoom))))
