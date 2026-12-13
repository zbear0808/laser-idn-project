(ns laser-show.views.components.visual-editors.timeline.gesture-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.views.components.visual-editors.timeline.gesture :as gesture]))

(def ^:private clip-a
  {:id :a :type :preset :preset-id :circle :track-id :t1 :timeline/start 2.0 :timeline/duration 4.0})

(def ^:private cue
  {:editor-type :timeline
   :tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}
            {:id :t2 :type :track}]
   :items [clip-a]})

(def ^:private rows (layout/rows (:tracks cue) (:items cue)))

(def ^:private view
  {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000 :height 400 :rows rows :selection #{}})

(def ^:private snap {:snap {:enabled? true :value 0.25}})

(def ^:private folder-y 49)
(def ^:private row1-y 81)
(def ^:private row2-y 118)

(defn- hit [v x y] (layout/hit-test rows cue v x y (:selection v)))

(defn- drag-in
  [v [x0 y0] & points]
  (reduce (fn [g [x y & {:as mods}]]
            (gesture/update g (merge {:x x :y y} mods) cue v))
          (gesture/start (hit v x0 y0) {:x x0 :y y0} cue v)
          points))

(defn- drag [from & points] (apply drag-in view from points))

(deftest gesture-examples-test
  (testing "press and release without moving: selection only"
    (let [g (drag [150 row1-y])]
      (is (= {:ids [:a] :mode :replace} (:press-select g)))
      (is (nil? (gesture/finish g)))))
  (testing "move right by 75 px = 1.5 beats"
    (is (= {:op :move-clips :clip-ids #{:a} :anchor-id :a :delta 1.5 :snap? true}
           (:op (gesture/finish (drag [150 row1-y] [225 row1-y]))))))
  (testing "left edge to x=42: trim start to 0.78, which snaps to 0.75"
    (let [{:keys [op]} (gesture/finish (drag [103 row1-y] [42 row1-y]))]
      (is (= :trim-start (:op op)))
      (is (< (Math/abs (- 0.78 (:to op))) 1e-9))
      (is (= 0.75 (:timeline/start (first (:items (model/apply-op cue op snap))))))))
  (testing "drag down into row 2 moves the clip to track :t2"
    (let [{:keys [op select-track]} (gesture/finish (drag [150 row1-y] [150 row2-y]))]
      (is (= :t2 (:to-track op)))
      (is (= 0.0 (:delta op)))
      (is (= :t2 select-track))))
  (testing "dragging onto the folder row keeps the track"
    (is (nil? (:to-track (:op (gesture/finish (drag [150 row1-y] [150 folder-y]))))))))

(deftest scrolled-view-test
  (testing "moves are the same under a scrolled viewport"
    (let [v (assoc view :scroll-beat 1.0)]
      (is (= 1.5 (:delta (:op (gesture/finish (drag-in v [100 row1-y] [175 row1-y])))))))))

(deftest shift-drag-is-unsnapped-test
  (let [{:keys [op]} (gesture/finish (drag [150 row1-y] [165 row1-y :shift? true]))
        moved (first (:items (model/apply-op cue op snap)))]
    (is (false? (:snap? op)))
    (is (< (Math/abs (- 2.3 (:timeline/start moved))) 1e-9))))

(deftest preview-equals-commit-test
  (let [cue (assoc cue :loop {:enabled? true :start 0.0 :duration 8.0})
        loop-hit (layout/hit-test rows cue view 150 33 #{})]
    (is (= :loop (:type loop-hit)))
    (doseq [[h from to] [[(hit view 150 row1-y) [150 row1-y] [233 row2-y]]
                         [(hit view 103 row1-y) [103 row1-y] [173 row1-y]]
                         [(hit view 297 row1-y) [297 row1-y] [350 row1-y]]
                         [loop-hit [150 33] [230 33]]]]
      (let [g (gesture/update (gesture/start h {:x (first from) :y (second from)} cue view)
                              {:x (first to) :y (second to)} cue view)]
        (is (= (gesture/preview cue g snap)
               (model/loop-inside cue (model/apply-op cue (:op (gesture/finish g)) snap)))
            (pr-str (:type h) (:edge h)))))))

(deftest click-without-move-is-selection-only-test
  (testing "a 2 px wobble is still a click"
    (let [g (drag [150 row1-y] [152 row1-y])]
      (is (not (:moved? g)))
      (is (nil? (:op (gesture/finish g))))
      (is (identical? cue (gesture/preview cue g snap)))))
  (testing "clicking an already-selected clip collapses a multi-selection on release"
    (let [v (assoc view :selection #{:a :b})
          g (gesture/start (hit v 150 row1-y) {:x 150 :y row1-y} cue v)]
      (is (nil? (:press-select g)) "the press keeps the selection so both can be dragged")
      (is (= #{:a :b} (:clip-ids g)))
      (is (= {:select {:ids [:a] :mode :replace}} (gesture/finish g)))))
  (testing "Ctrl/Cmd-click toggles, Shift-click adds"
    (is (= :toggle (:mode (:press-select (gesture/start (hit view 150 row1-y) {:x 150 :y row1-y :shortcut? true} cue view)))))
    (is (= :add (:mode (:press-select (gesture/start (hit view 150 row1-y) {:x 150 :y row1-y :shift? true} cue view)))))))

(deftest ruler-press-starts-a-scrub-test
  (is (= :scrub (:kind (gesture/start (hit view 150 10) {:x 150 :y 10} cue view)))))

(deftest marquee-selects-intersecting-clips-test
  (let [g (drag [50 40] [160 row2-y])]
    (is (= {:select {:ids [:a] :mode :replace}} (gesture/finish g)))
    (is (= [50 40 110 (- row2-y 40)] (mapv long (gesture/marquee-rect g)))))
  (testing "a marquee that misses every clip selects nothing"
    (is (= {:select {:ids [] :mode :replace}} (gesture/finish (drag [10 row2-y] [60 row2-y]))))))

(deftest scrub-and-end-marker-test
  (testing "a ruler press is a scrub; release seeks to where it ended"
    (let [g (drag [100 10] [175 12])]
      (is (= :scrub (:kind g)))
      (is (= {:seek 3.5} (gesture/finish g)))
      (is (= {:seek 2.0} (gesture/finish (drag [100 10]))) "a click seeks too")))
  (testing "dragging the end marker sets the length"
    (let [v view
          g (gesture/update (gesture/start {:type :end :beat 6.0} {:x 300 :y 10} cue v) {:x 400 :y 10} cue v)]
      (is (= {:op :set-length :beats 8.0 :snap? true} (:op (gesture/finish g)))))))

(deftest end-marker-drawn-into-the-loop-previews-it-trimmed-test
  (let [cue (assoc cue :timeline/length 8.0 :loop {:enabled? true :start 4.0 :duration 4.0})
        g (gesture/update (gesture/start {:type :end :beat 8.0} {:x 400 :y 10} cue view) {:x 300 :y 10} cue view)]
    (is (= {:op :set-length :beats 6.0 :snap? true} (:op (gesture/finish g))))
    (is (= {:enabled? true :start 4.0 :duration 2.0} (:loop (gesture/preview cue g snap))))))

(def ^:private lane-cue
  {:editor-type :timeline
   :tracks [{:id :f :type :group
             :items [{:id :t1 :type :track :takes-shown? true
                      :takes [{:id :k1 :spans [[0.0 16.0]]} {:id :k2 :spans [[0.0 16.0]]}]}]}
            {:id :t2 :type :track :takes-shown? true :takes [{:id :k3 :spans [[0.0 8.0]]}]}]
   :items [clip-a
           {:id :l1 :type :preset :preset-id :square :track-id :t1 :take-id :k1
            :timeline/start 6.0 :timeline/duration 2.0}]})

(def ^:private lane-rows (layout/rows (:tracks lane-cue) (:items lane-cue)))

(def ^:private lane-view (assoc view :rows lane-rows))

(def ^:private k1-y 115)
(def ^:private k2-y 146)
(def ^:private t2-y 180)
(def ^:private k3-y 214)

(defn- lane-drag [[x0 y0 & {:as mods0}] & points]
  (reduce (fn [g [x y & {:as mods}]]
            (gesture/update g (merge {:x x :y y} mods) lane-cue lane-view))
          (gesture/start (layout/hit-test lane-rows lane-cue lane-view x0 y0 #{})
                         (merge {:x x0 :y y0} mods0) lane-cue lane-view)
          points))

(deftest range-on-a-lane-test
  (testing "a drag on a lane row's background selects a range on that lane"
    (is (= {:select-range {:track-id :t1 :take-id :k2 :start 1.0 :end 3.0 :snap? true}}
           (gesture/finish (lane-drag [150 k2-y] [50 k2-y])))))
  (testing "Shift drags it unsnapped"
    (is (false? (get-in (gesture/finish (lane-drag [150 k2-y] [60 k2-y :shift? true])) [:select-range :snap?])))))

(deftest alt-drag-selects-a-range-test
  (testing "on a track row's background: its main lane"
    (is (= {:track-id :t2 :take-id nil :start 1.0 :end 4.0}
           (dissoc (:select-range (gesture/finish (lane-drag [50 t2-y :alt? true] [200 t2-y]))) :snap?))))
  (testing "on a clip of a track row: that row's main lane, not a move"
    (let [g (lane-drag [150 row1-y :alt? true] [250 row1-y])]
      (is (nil? (:op g)))
      (is (= [:t1 nil 3.0 5.0] ((juxt :track-id :take-id :start :end) (:select-range (gesture/finish g)))))))
  (testing "on a lane item: that lane"
    (is (= :k1 (get-in (gesture/finish (lane-drag [350 k1-y :alt? true] [380 k1-y])) [:select-range :take-id])))))

(deftest move-between-lanes-test
  (testing "onto a lane row of its track"
    (is (= [:t1 :k2] ((juxt :to-track :to-take) (:op (gesture/finish (lane-drag [150 row1-y] [150 k2-y])))))))
  (testing "onto a lane row of another track"
    (let [r (gesture/finish (lane-drag [150 row1-y] [150 k3-y]))]
      (is (= [:t2 :k3] ((juxt :to-track :to-take) (:op r))))
      (is (= :t2 (:select-track r)))))
  (testing "a lane item back to a track row: its main lane"
    (let [op (:op (gesture/finish (lane-drag [350 k1-y] [350 row1-y])))]
      (is (= :t1 (:to-track op)))
      (is (not (contains? op :to-take)))))
  (testing "within its own lane: no :to-track, so it stays on its take"
    (let [op (:op (gesture/finish (lane-drag [350 k1-y] [400 k1-y])))]
      (is (= [#{:l1} 1.0] [(:clip-ids op) (:delta op)]))
      (is (not (contains? op :to-track))))))

(deftest lane-click-test
  (is (= {:lane-click {:track-id :t1 :take-id :k1 :beat 1.0}} (gesture/finish (lane-drag [50 k1-y]))))
  (testing "a click on a lane's clip names its lane, beside the clip's own selection"
    (is (= {:clip-lane-click {:track-id :t1 :take-id :k1}} (gesture/finish (lane-drag [350 k1-y])))))
  (testing "an Alt-click on a track row is nothing"
    (is (nil? (gesture/finish (lane-drag [50 t2-y :alt? true]))))))

(deftest folder-rows-are-as-today-test
  (testing "a folder row's background is a marquee, with or without Alt"
    (is (= :marquee (:kind (lane-drag [600 folder-y]))))
    (is (= :marquee (:kind (lane-drag [600 folder-y :alt? true])))))
  (testing "a track row's background without Alt is a marquee"
    (is (= :marquee (:kind (lane-drag [600 t2-y])))))
  (testing "a clip dropped on a folder row keeps its track"
    (is (nil? (:to-track (:op (gesture/finish (lane-drag [150 row1-y] [150 folder-y]))))))))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(def ^:private env-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track :name "Track 1"}
            {:id :t2 :type :track :name "Set Hue · Hue" :curve-of {:effect :e7 :key :hue}}
            {:id :t3 :type :track :name "Track 3" :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}]
   :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true
            :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id :e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                       :automation {:x-scale env-pts}}]}
           {:id :a3 :type :automation :name "Set Hue · Hue" :param {:effect :e7 :key :hue}
            :points [[0.0 0.0] [8.0 1.0]] :track-id :t2 :timeline/start 4.0 :timeline/duration 8.0}
           {:id :c3 :type :preset :preset-id :square :track-id :t3 :enabled? true :effects []
            :timeline/start 0.0 :timeline/duration 4.0}]})

(defn- env-view
  [selection]
  (let [rows (layout/with-envelope-row (layout/rows (:tracks env-cue) (:items env-cue)) env-cue
                                       {:clip-id :c1 :effect-id :e1 :key :x-scale})]
    {:zoom 20.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000 :height 600 :rows rows :selection selection
     :snap {:enabled? true :value 1.0}}))

(def ^:private env-top 73.0)

(defn- env-y [v] (+ env-top 3.0 (* 90.0 (- 1.0 (double v)))))

(def ^:private curve-top (+ 36.0 37.0 97.0))

(defn- curve-y [v] (+ curve-top 3.0 (* 90.0 (- 1.0 (double v)))))

(defn- env-drag
  [selection [x0 y0 & {:as mods0}] & points]
  (let [v (env-view selection)]
    (reduce (fn [g [x y & {:as mods}]]
              (gesture/update g (merge {:x x :y y} mods) env-cue v))
            (gesture/start (layout/hit-test (:rows v) env-cue v x0 y0 selection) (merge {:x x0 :y y0} mods0) env-cue v)
            points)))

(def ^:private set-x-scale {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale})

(defn- round-op [op] (cond-> op (:point op) (update :point (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p)))))

(deftest point-gestures-test
  (testing "a press in the grey part starts nothing"
    (is (nil? (env-drag #{} [100 (env-y 0.5)]))))
  (testing "on a point, no move: remove it"
    (is (= (assoc set-x-scale :edit :remove :index 1) (:op (gesture/finish (env-drag #{} [240 (env-y 0.7)]))))))
  (testing "on a point, dragged +40 px and -45 px: +2 beats, +0.5, snapped in show beats"
    (is (= (assoc set-x-scale :edit :move :index 1 :point [6.0 1.0])
           (round-op (:op (gesture/finish (env-drag #{} [240 (env-y 0.7)] [262 (- (env-y 0.7) 20)] [280 (- (env-y 0.7) 45)])))))))
  (testing "with Shift: no snap and a quarter of the height"
    (is (= (assoc set-x-scale :edit :move :index 0 :point [2.55 0.675])
           (round-op (:op (gesture/finish (env-drag #{} [160 (env-y 0.55)] [211 (- (env-y 0.55) 45) :shift? true])))))))
  (testing "the lit span, no point near, no move: add at the snapped beat and the value under the pointer"
    (is (= (assoc set-x-scale :edit :add :point [2.0 0.5]) (round-op (:op (gesture/finish (env-drag #{} [196 (env-y 0.5)])))))))
  (testing "a drag from there writes nothing (P1)"
    (is (nil? (gesture/finish (env-drag #{} [196 (env-y 0.5)] [260 (env-y 0.2)])))))
  (testing "a curve's point, while it is the sole selection"
    (let [set-hue {:op :set-automation-points :clip-id :a3}]
      (is (= (assoc set-hue :edit :remove :index 1) (:op (gesture/finish (env-drag #{:a3} [240 (curve-y 1.0)])))))
      (is (= (assoc set-hue :edit :move :index 0 :point [1.0 0.5])
             (round-op (:op (gesture/finish (env-drag #{:a3} [80 (curve-y 0.0)] [100 (curve-y 0.5)]))))))
      (testing "its body, no point near: a drag moves it, as today; a click adds a point"
        (is (= :move-clips (:op (:op (gesture/finish (env-drag #{:a3} [160 (curve-y 0.9)] [200 (curve-y 0.9)]))))))
        (is (= (assoc set-hue :edit :add :point [4.0 0.9]) (round-op (:op (gesture/finish (env-drag #{:a3} [160 (curve-y 0.9)])))))))
      (testing "outside any item: add to the curve that governs there"
        (is (= (assoc set-hue :edit :add :point [16.0 0.5])
               (round-op (:op (gesture/finish (env-drag #{:a3} [400 (curve-y 0.5)])))))))
      (testing "unselected: a click selects it, as today"
        (let [g (env-drag #{} [200 (curve-y 0.9)])]
          (is (= {:ids [:a3] :mode :replace} (:press-select g)))
          (is (nil? (gesture/finish g))))))))

(deftest no-move-onto-a-curve-or-envelope-row-test
  (let [from [40 (+ curve-top 97.0 18.0)]]
    (is (= :t1 (:to-track (:op (gesture/finish (env-drag #{} from [40 54]))))) "onto a track: lands")
    (is (nil? (:to-track (:op (gesture/finish (env-drag #{} from [40 (curve-y 0.5)]))))) "onto a curve track: no")
    (is (nil? (:to-track (:op (gesture/finish (env-drag #{} from [40 (env-y 0.5)]))))) "onto an envelope row: no")))

(deftest a-point-drag-survives-its-row-going-test
  (let [v (env-view #{})
        g (gesture/start (layout/hit-test (:rows v) env-cue v 240 (env-y 0.7) #{}) {:x 240 :y (env-y 0.7)} env-cue v)
        gone (assoc v :rows (layout/rows (:tracks env-cue) (:items env-cue)))]
    (is (= (assoc set-x-scale :edit :move :index 1 :point [6.0 1.0])
           (round-op (:op (gesture/update g {:x 280 :y (- (env-y 0.7) 45)} env-cue gone))))
        "an undo mid-drag closed the envelope: the drag still reads the value axis it pressed on")))
