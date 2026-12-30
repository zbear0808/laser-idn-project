(ns laser-show.views.components.visual-editors.timeline.gesture-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.timeline.hits :as hits]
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
(def ^:private row1-y 72)
(def ^:private row2-y 126)

(defn- hit [v x y] (hits/hit-test rows cue v x y (:selection v)))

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
  (testing "an edge of a selected clip trims every selected one but presses; another's edge, it alone"
    (let [both (update cue :items conj {:id :b :type :preset :preset-id :circle :track-id :t2 :timeline/start 8.0 :timeline/duration 2.0}
                       {:id :p :type :press :track-id :t2 :timeline/start 12.0 :timeline/duration 0.5})
          trimmed (fn [selection]
                    (let [v (assoc view :selection selection)]
                      (:op (gesture/finish (gesture/update (gesture/start (hit v 297 row1-y) {:x 297 :y row1-y} both v)
                                                           {:x 347 :y row1-y} both v)))))]
      (is (= {:op :trim-end :clip-ids #{:a :b} :anchor-id :a :to 7.0 :snap? true} (trimmed #{:a :b :p})))
      (is (= #{:a} (:clip-ids (trimmed #{:b}))))))
  (testing "drag down into row 2 moves the clip to track :t2"
    (let [{:keys [op select-track]} (gesture/finish (drag [150 row1-y] [150 row2-y]))]
      (is (= :t2 (:to-track op)))
      (is (= 0.0 (:delta op)))
      (is (= :t2 select-track))))
  (testing "dragging onto the folder row keeps the track"
    (is (nil? (:to-track (:op (gesture/finish (drag [150 row1-y] [150 folder-y]))))))))

(deftest drag-under-the-last-row-makes-a-track-test
  (let [below-y 200
        g (drag [150 row1-y] [150 row2-y] [200 below-y])
        {:keys [op select-track]} (gesture/finish g)
        after (model/apply-op cue op snap)
        added (last (:tracks after))
        [moved] (:items after)]
    (is (true? (:new-track? op)))
    (is (= (:to-track op) select-track (:id added) (:track-id moved)))
    (is (= 3.0 (:timeline/start moved)))
    (is (= [:f :t2] (map :id (butlast (:tracks after)))) "at the end, outside any folder")
    (is (= after (gesture/preview cue g snap)) "the preview is what the release commits"))
  (testing "back onto a row before the release: no new track"
    (let [{:keys [op]} (gesture/finish (drag [150 row1-y] [150 200] [150 row2-y]))]
      (is (= :t2 (:to-track op)))
      (is (not (contains? op :new-track?)))))
  (testing "past the canvas's bottom edge isn't the open area"
    (is (nil? (:to-track (:op (gesture/finish (drag [150 row1-y] [150 450])))))))
  (testing "several clips keep their tracks there, as between rows"
    (let [v (assoc view :selection #{:a :b})]
      (is (nil? (:to-track (:op (gesture/finish (drag-in v [150 row1-y] [150 200]))))))))
  (testing "Alt copies onto the new track"
    (let [start (gesture/start (hit view 150 row1-y) {:x 150 :y row1-y :alt? true} cue view)
          {:keys [copy-move]} (gesture/finish (gesture/update start {:x 150 :y 200 :alt? true} cue view))]
      (is (true? (:new-track? copy-move)))
      (is (uuid? (:to-track copy-move))))))

(deftest drag-several-to-another-track-test
  (let [show (-> cue
                 (update :tracks conj {:id :t3 :type :track})
                 (update :items conj {:id :b :type :preset :preset-id :circle :track-id :t2 :timeline/start 8.0 :timeline/duration 2.0}))
        rows (layout/rows (:tracks show) (:items show))
        v (assoc view :rows rows :selection #{:a :b})
        y-of (fn [id] (let [r (some #(when (= id (:id %)) %) rows)] (+ (double (layout/row-y v r)) 5.0)))
        dragged (fn [show & [mods]]
                  (fn [to]
                    (gesture/finish (gesture/update (gesture/start (hits/hit-test rows show v 150 (y-of :t1) #{:a :b})
                                                                   (merge {:x 150 :y (y-of :t1)} mods) show v)
                                                    {:x 150 :y (y-of to)} show v))))
        to #((juxt (comp :to-track :op) :select-track) ((dragged show) %))]
    (is (= [:t2 :t2] (to :t2)))
    (is (= [:t2 :t2] (to :t3)) "the other is at the bottom by then: the track selected is the one it lands on")
    (is (= [nil nil] (to :f)) "a folder row keeps their tracks")
    (is (= [nil nil] ((juxt (comp :to-track :op) :select-track)
                      ((dragged (update show :items (partial mapv #(cond-> % (= :b (:id %)) (assoc :take-id :k1))))) :t2)))
        "so does a clip on a take lane among them")
    (is (nil? (get-in ((dragged show {:alt? true}) :t2) [:copy-move :to-track])) "an Alt-drag copies on their own tracks")))

(deftest scrolled-view-test
  (testing "moves are the same under a scrolled viewport"
    (let [v (assoc view :scroll-beat 1.0)]
      (is (= 1.5 (:delta (:op (gesture/finish (drag-in v [100 row1-y] [175 row1-y])))))))))

(deftest shortcut-drag-is-unsnapped-test
  (let [{:keys [op]} (gesture/finish (drag [150 row1-y] [165 row1-y :shortcut? true]))
        moved (first (:items (model/apply-op cue op snap)))]
    (is (false? (:snap? op)))
    (is (< (Math/abs (- 2.3 (:timeline/start moved))) 1e-9))))

(deftest preview-equals-commit-test
  (let [cue (-> (assoc cue :loop {:enabled? true :start 0.0 :duration 8.0})
                (update :items conj {:id :b :type :preset :preset-id :circle :track-id :t2 :timeline/start 1.0 :timeline/duration 1.0}))
        view (assoc view :selection #{:a :b})
        loop-hit (hits/hit-test rows cue view 150 33 #{})]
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
    (is (= {:select {:ids [] :mode :replace}} (gesture/finish (drag [10 40] [60 40]))))))

(deftest scrub-and-end-marker-test
  (testing "a ruler press is a scrub; release seeks to where it ended"
    (let [g (drag [100 10] [175 12])]
      (is (= :scrub (:kind g)))
      (is (= {:seek 3.5} (gesture/finish g)))
      (is (= {:seek 2.0} (gesture/finish (drag [100 10]))) "a click seeks too")
      (testing "off either edge, it stays on the beats in view, so the view doesn't turn a page under it"
        (let [scrolled (assoc view :scroll-beat 8.0)]
          (is (= {:seek 8.0} (gesture/finish (drag-in scrolled [100 10] [-300 10]))))
          (is (= {:seek 27.98} (gesture/finish (drag-in scrolled [100 10] [4000 10]))))))))
  (testing "dragging the end marker sets the length"
    (let [v view
          g (gesture/update (gesture/start {:type :end :beat 6.0} {:x 300 :y 10} cue v) {:x 400 :y 10} cue v)]
      (is (= {:op :set-length :beats 8.0 :snap? true} (:op (gesture/finish g))))
      (is (= {:seek 6.0} (gesture/finish (gesture/start {:type :end :beat 6.0} {:x 302 :y 10} cue v)))
          "a click on it seeks to the end exactly"))))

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

(def ^:private k1-y 116)
(def ^:private k2-y 155)
(def ^:private t2-y 202)
(def ^:private k3-y 245)

(defn- lane-drag [[x0 y0 & {:as mods0}] & points]
  (reduce (fn [g [x y & {:as mods}]]
            (gesture/update g (merge {:x x :y y} mods) lane-cue lane-view))
          (gesture/start (hits/hit-test lane-rows lane-cue lane-view x0 y0 #{})
                         (merge {:x x0 :y y0} mods0) lane-cue lane-view)
          points))

(deftest range-on-a-lane-test
  (testing "a drag on a lane row's background with Alt selects a range on that lane"
    (is (= {:select-range {:track-id :t1 :take-id :k2 :start 1.0 :end 3.0 :snap? true}}
           (gesture/finish (lane-drag [150 k2-y :alt? true] [50 k2-y])))))
  (testing "a plain drag on a lane row selects time"
    (is (= :clip-time-select (:kind (lane-drag [150 k2-y] [50 k2-y])))))
  (testing "Cmd/Ctrl drags it unsnapped"
    (is (false? (get-in (gesture/finish (lane-drag [150 k2-y :alt? true] [60 k2-y :shortcut? true])) [:select-range :snap?])))))

(deftest alt-drag-selects-a-range-test
  (testing "on a track row's background: its main lane"
    (is (= {:track-id :t2 :take-id nil :start 1.0 :end 4.0}
           (dissoc (:select-range (gesture/finish (lane-drag [50 t2-y :alt? true] [200 t2-y]))) :snap?))))
  (testing "alt-drag on a clip title bar copies it"
    (let [g (lane-drag [150 row1-y :alt? true] [250 row1-y])]
      (is (= :copy-move (:kind g)))
      (is (some? (:copy-move (gesture/finish g))))))
  (testing "alt-drag on a lane item title bar copies it"
    (is (= :copy-move (:kind (lane-drag [350 k1-y :alt? true] [380 k1-y]))))))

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

(deftest a-click-in-a-clips-body-selects-it-test
  (let [body-y 95
        click (fn [v mods] (gesture/finish (gesture/start (hit v 150 body-y) (merge {:x 150 :y body-y} mods) cue v)))
        timed (assoc view :time-selection {:from 4.0 :to 8.0 :lanes [{:track :t1}]})]
    (is (= {:set-cursor {:beat 3.0 :snap? true :track-id :t1} :select {:ids [:a] :mode :replace}} (click view {})))
    (testing "as its title does: the shortcut key toggles it, Shift adds it, and the insert marker stays"
      (is (= {:select {:ids [:a] :mode :toggle}} (click view {:shortcut? true}) (click timed {:shortcut? true})))
      (is (= {:select {:ids [:a] :mode :add}} (click view {:shift? true}))))
    (testing "with time selected Shift stretches that"
      (is (= {:select-time {:from 3.0 :to 3.0 :lanes [{:track :t1}] :extend? true :snap? true}} (click timed {:shift? true}))))
    (testing "a drag selects time, whatever is held"
      (is (= [:select-time] (keys (gesture/finish (drag-in view [150 body-y] [250 body-y :shortcut? true]))))))
    (testing "a take's clip names its lane, as its title does"
      (is (= {:select {:ids [:l1] :mode :toggle} :clip-lane-click {:track-id :t1 :take-id :k1}}
             (gesture/finish (lane-drag [350 (+ k1-y 16) :shortcut? true])))))))

(deftest lane-click-test
  (is (= {:set-cursor {:beat 1.0 :snap? true :track-id :t1}
          :lane-click {:track-id :t1 :take-id :k1 :beat 1.0}}
         (gesture/finish (lane-drag [50 k1-y]))))
  (testing "a click on a lane's clip title names its lane, beside the clip's own selection"
    (is (= {:clip-lane-click {:track-id :t1 :take-id :k1}} (gesture/finish (lane-drag [350 k1-y])))))
  (testing "an Alt-click on a track row is nothing"
    (is (nil? (gesture/finish (lane-drag [50 t2-y :alt? true]))))))

(deftest folder-rows-are-as-today-test
  (testing "a folder row's background is a marquee, with or without Alt"
    (is (= :marquee (:kind (lane-drag [600 folder-y]))))
    (is (= :marquee (:kind (lane-drag [600 folder-y :alt? true])))))
  (testing "a track row's background without Alt selects time"
    (is (= :clip-time-select (:kind (lane-drag [600 t2-y])))))
  (testing "a clip dropped on a folder row keeps its track"
    (is (nil? (:to-track (:op (gesture/finish (lane-drag [150 row1-y] [150 folder-y]))))))))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(def ^:private env-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track :name "Track 1"}
            {:id :t3 :type :track :name "Track 3"
             :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}
                        :automation {:hue [[4.0 0.0] [12.0 1.0]]}}]}]
   :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true
            :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id :e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                       :automation {:x-scale env-pts}}]}
           {:id :c3 :type :preset :preset-id :square :track-id :t3 :enabled? true :effects []
            :timeline/start 0.0 :timeline/duration 4.0}]})

(defn- env-view
  [selection]
  (let [rows (layout/shown-rows env-cue {:open-clips {:t1 :c1} :open-effects #{:e1}
                                         :automation-mode? true :shown-lanes {:t3 [[:e7 :hue]]} :folded-lanes #{}})]
    {:zoom 20.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000 :height 600 :rows rows :selection selection
     :snap {:enabled? true :value 1.0}}))

(def ^:private env-top 104.0)

(defn- env-y [v] (+ env-top 3.0 (* 90.0 (- 1.0 (double v)))))

(def ^:private t3-top (+ 36.0 45.0 23.0 97.0))

(def ^:private curve-top (+ t3-top 45.0))

(defn- curve-y [v] (+ curve-top 3.0 (* 90.0 (- 1.0 (double v)))))

(def ^:private t3-lane [:track-envelope :t3 :e7 :hue])

(defn- env-drag
  [selection [x0 y0 & {:as mods0}] & points]
  (let [v (env-view selection)]
    (reduce (fn [g [x y & {:as mods}]]
              (gesture/update g (merge {:x x :y y} mods) env-cue v))
            (gesture/start (hits/hit-test (:rows v) env-cue v x0 y0 selection) (merge {:x x0 :y y0} mods0) env-cue v)
            points)))

(def ^:private set-x-scale {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale})

(defn- round-op [op] (cond-> op (:point op) (update :point (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p)))))

(deftest point-gestures-test
  (testing "a press in the grey part starts nothing"
    (is (nil? (env-drag #{} [100 (env-y 0.5)]))))
  (testing "on a point, no move: select it"
    (is (= {:select-point {:lane [:envelope :c1 :e1 :x-scale] :beat 12.0 :index 1}} (gesture/finish (env-drag #{} [240 (env-y 0.7)])))))
  (testing "on a point, dragged +40 px and -45 px: +2 beats, +0.5, snapped in show beats"
    (is (= (assoc set-x-scale :edit :move :index 1 :point [6.0 1.0])
           (round-op (:op (gesture/finish (env-drag #{} [240 (env-y 0.7)] [262 (- (env-y 0.7) 20)] [280 (- (env-y 0.7) 45)])))))))
  (testing "on the line, no move: add a point there, at the snapped beat"
    (is (= (assoc set-x-scale :edit :add :point [2.0 0.625]) (round-op (:op (gesture/finish (env-drag #{} [196 (env-y 0.6175)])))))))
  (testing "an inline track envelope's point, without needing selection"
    (let [set-hue {:op :set-track-envelope :track-id :t3 :effect-instance-id :e7 :param-key :hue}]
      (is (= {:select-point {:lane t3-lane :beat 12.0 :index 1}} (gesture/finish (env-drag #{} [240 (curve-y 1.0)]))))
      (is (= (assoc set-hue :edit :remove :index 1) (:op (gesture/finish (env-drag #{} [240 (curve-y 1.0) :click-count 2])))))
      (is (= (assoc set-hue :edit :move :index 0 :point [5.0 0.5])
             (round-op (:op (gesture/finish (env-drag #{} [80 (curve-y 0.0)] [100 (curve-y 0.5)]))))))
      (testing "on its line: a click adds a point"
        (is (= (assoc set-hue :edit :add :point [8.0 0.5]) (round-op (:op (gesture/finish (env-drag #{} [160 (curve-y 0.5)])))))))
      (testing "past its last point, on the held line: add to it"
        (is (= (assoc set-hue :edit :add :point [20.0 1.0])
               (round-op (:op (gesture/finish (env-drag #{} [400 (curve-y 1.0)]))))))))))

(def ^:private env-lane [:envelope :c1 :e1 :x-scale])

(defn- p3-view
  [selection auto-selection]
  (assoc (env-view selection) :snap {:enabled? true :value 0.25} :auto-selection auto-selection))

(def ^:private on-c1 {:selection #{:c1}})

(defn- p3-drag
  [{:keys [selection auto]} [x0 y0 & {:as mods0}] & points]
  (let [v (p3-view selection auto)]
    (reduce (fn [g [x y & {:as mods}]]
              (gesture/update g (merge {:x x :y y} mods0 mods) env-cue v))
            (gesture/start (hits/hit-test (:rows v) env-cue v x0 y0 selection) (merge {:x x0 :y y0} mods0) env-cue v)
            points)))

(defn- p3 [& args] (gesture/finish (apply p3-drag args)))

(defn- p3-op [& args] (round-op (:op (apply p3 args))))

(defn- rounded-by [op] (cond-> op (:by op) (update :by (fn [by] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) by)))))

(defn- points-after [op]
  (let [cue (model/apply-op env-cue op {:snap {:enabled? true :value 0.25}})]
    (mapv (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p))
          (get-in (first (:items cue)) [:effects 0 :automation :x-scale]))))

(def ^:private line-10 (env-y 0.625))

(deftest ableton-breakpoint-gestures-test
  (testing "point 1"
    (is (= {:select-point {:lane env-lane :beat 12.0 :index 1}} (p3 on-c1 [240 (env-y 0.7)])) "a click selects it")
    (is (= {:op (assoc set-x-scale :edit :remove :index 1)} (p3 on-c1 [240 (env-y 0.7) :click-count 2])) "a double-click removes it")
    (is (= {:lane env-lane :beat 14.0} (:select-point (p3 on-c1 [240 (env-y 0.7)] [280 (- (env-y 0.7) 45)]))) "a drag selects it where it lands")
    (is (= (assoc set-x-scale :edit :move :index 1 :point [6.0 1.0]) (p3-op on-c1 [240 (env-y 0.7)] [280 (- (env-y 0.7) 45)])))
    (let [op (p3-op on-c1 [240 (env-y 0.7)] [340 (env-y 0.7)])]
      (is (= (assoc set-x-scale :edit :move :index 1 :point [9.0 0.7]) op))
      (is (= [[0.0 0.55] [8.0 0.7]] (points-after op)) "own 9 clamps to the window's 8, over point 2, which goes")))
  (testing "segment 0 at beat 10, on the line"
    (is (= (assoc set-x-scale :edit :add :point [2.0 0.625]) (p3-op on-c1 [200 line-10])) "a click adds a point there")
    (is (= (assoc set-x-scale :edit :add :point [2.0 0.825]) (p3-op on-c1 [200 line-10] [200 (- line-10 18)]))
        "a drag moves the point it adds"))
  (testing "near segment 0, or Shift on it"
    (is (= {:select-automation {:lanes [env-lane] :start 8.0 :end 12.0 :snap? false}} (p3 on-c1 [200 (- line-10 8)]))
        "a click selects the segment")
    (is (= {:select-automation {:lanes [env-lane] :start 8.0 :end 12.0 :snap? false}} (p3 on-c1 [200 line-10 :shift? true])))
    (let [op (rounded-by (:op (p3 on-c1 [200 (- line-10 8)] [200 (- line-10 8 18)])))]
      (is (= (assoc set-x-scale :edit :move-span :span [0.0 4.0] :by [0.0 0.2]) op) "a drag moves it")
      (is (= [[0.0 0.75] [4.0 0.9] [8.0 0.55]] (points-after op))))
    (let [op (rounded-by (:op (p3 on-c1 [200 line-10 :shift? true] [200 (- line-10 18)])))]
      (is (= (assoc set-x-scale :edit :move-span :span [0.0 4.0] :by [0.0 0.05]) op) "Shift: a quarter as far")
      (is (= [[0.0 0.6] [4.0 0.75] [8.0 0.55]] (points-after op)))))
  (testing "in a time selection"
    (let [op (rounded-by (:op (p3 {:selection #{:c1} :auto {:lanes [env-lane] :start 9.0 :end 11.0}} [200 (- line-10 8)] [200 (- line-10 8 9)])))]
      (is (= (assoc set-x-scale :edit :move-span :span [1.0 3.0] :by [0.0 0.1] :edges? true) op)
          "a segment dragged inside it: the block moves")
      (is (= [[0.0 0.55] [1.0 0.5875] [1.0 0.6875] [3.0 0.7625] [3.0 0.6625] [4.0 0.7] [8.0 0.55]] (points-after op))))
    (let [op (rounded-by (:op (p3 {:selection #{:c1} :auto {:lanes [env-lane] :start 11.0 :end 16.0}} [240 (env-y 0.7)] [240 (- (env-y 0.7) 9)])))]
      (is (= (assoc set-x-scale :edit :move-span :span [3.0 8.0] :by [0.0 0.1]) op) "a point dragged inside it: all of them")
      (is (= [[0.0 0.55] [4.0 0.8] [8.0 0.65]] (points-after op)))))
  (testing "the background"
    (is (= {:select-automation {:lanes [env-lane] :start 9.0 :end 11.0 :snap? true}} (p3 on-c1 [180 (env-y 0.1)] [220 (env-y 0.1)]))
        "a drag selects time")
    (is (= {:select-automation {:lanes [env-lane] :start 14.0 :end 14.0 :snap? true :extend? true}}
           (p3 {:selection #{:c1} :auto {:lanes [env-lane] :start 9.0 :end 11.0}} [280 (env-y 0.1) :shift? true]))
        "a Shift-click extends it to there")
    (is (= (assoc set-x-scale :edit :add :point [2.0 0.9]) (p3-op on-c1 [200 (env-y 0.9) :click-count 2])) "a double-click adds a point")
    (is (= {:auto-click {:beat 10.0 :clear-selection? false}} (p3 on-c1 [200 (env-y 0.1)])) "a click: the cursor"))
  (testing "a double-click on the line does nothing: its first click acted"
    (is (nil? (p3-drag on-c1 [200 line-10 :click-count 2]))))
  (testing "the grey part: nothing"
    (is (nil? (p3-drag on-c1 [100 (env-y 0.5)]))))
  (testing "an inline track envelope row"
    (is (= {:select-automation {:lanes [t3-lane] :start 6.0 :end 8.0 :snap? true}}
           (p3 {:selection #{}} [120 (curve-y 0.9)] [160 (curve-y 0.9)]))
        "a drag away from its line: a time selection")))

(deftest shift-locks-an-axis-and-shortcut-skips-snap-test
  (is (= (assoc set-x-scale :edit :move :index 1 :point [4.0 0.825])
         (p3-op on-c1 [240 (env-y 0.7) :shift? true] [280 (- (env-y 0.7) 45)]))
      "Shift: the vertical wins (45 > 40), a quarter as far")
  (is (= (assoc set-x-scale :edit :move :index 1 :point [6.0 0.7])
         (p3-op on-c1 [240 (env-y 0.7) :shift? true] [280 (- (env-y 0.7) 10)]))
      "the horizontal wins: the value stays, the beat snaps")
  (is (= (assoc set-x-scale :edit :move :index 1 :point [5.35 0.7]) (p3-op on-c1 [240 (env-y 0.7) :shortcut? true] [267 (env-y 0.7)]))
      "the shortcut: no snap (5.25 with it)")
  (is (= (assoc set-x-scale :edit :move :index 1 :point [5.25 0.7]) (p3-op on-c1 [240 (env-y 0.7)] [267 (env-y 0.7)])))
  (is (= (assoc set-x-scale :edit :move :index 1 :point [8.0 0.7]) (p3-op on-c1 [240 (env-y 0.7) :shortcut? true] [323 (env-y 0.7)]))
      "within 5 px of a neighbour's beat: onto it, a jump")
  (testing "a segment moved in time snaps its first point to the grid unless the shortcut is held"
    (is (= [0.25 0.0] (:by (rounded-by (:op (p3 on-c1 [200 (- line-10 8)] [206 (- line-10 8)]))))))
    (is (= [0.3 0.0] (:by (rounded-by (:op (p3 on-c1 [200 (- line-10 8) :shortcut? true] [206 (- line-10 8)]))))))))

(deftest background-drag-selects-time-test
  (is (= {:lanes [env-lane] :start 9.0 :end 11.0}
         (dissoc (:select-automation (p3 on-c1 [180 (env-y 0.1)] [220 (env-y 0.1)])) :snap?)))
  (is (= {:lanes [env-lane t3-lane] :start 9.0 :end 11.0}
         (dissoc (:select-automation (p3 on-c1 [180 (env-y 0.1)] [220 (curve-y 0.5)])) :snap?))
      "down onto track envelope row t3: both lanes")
  (is (false? (:snap? (:select-automation (p3 on-c1 [180 (env-y 0.1) :shortcut? true] [220 (env-y 0.1)])))) "the shortcut: unsnapped")
  (is (= {:lanes [env-lane] :start 9.0 :end 11.0} (:selecting (p3-drag on-c1 [180 (env-y 0.1)] [220 (env-y 0.1)])))
      "while it is dragged, the gesture holds it"))

(deftest a-track-envelope-row-never-starts-a-clip-range-test
  (is (= :time-select (:kind (p3-drag {:selection #{}} [400 (curve-y 0.2) :alt? true] [440 (curve-y 0.2)]))))
  (is (= {:select-automation {:lanes [t3-lane] :start 20.0 :end 22.0 :snap? true}}
         (p3 {:selection #{}} [400 (curve-y 0.2) :alt? true] [440 (curve-y 0.2)])))
  (is (= {:auto-click {:beat 20.0 :clear-selection? false}} (p3 {:selection #{}} [400 (curve-y 0.2)]))))

(deftest pose-gestures-test
  (let [cue (assoc-in env-cue [:items 0 :effects 0]
                      {:id :e1 :effect-id :scale :enabled? true :params {}
                       :keyframe-modulator {:enabled? true :driver :time :time-unit :beats :loop-mode :once :edge-behavior :clamp :period 8.0
                                            :keyframes (mapv (fn [p v] {:position p :params {:x-scale v}}) [0.0 0.5 1.0] [0.0 5.0 0.0])}})
        run (fn [{:keys [param picks]} [x0 y0 & {:as mods0}] & points]
              (let [v (assoc (env-view #{:c1}) :pose-picks {:e1 (or picks #{0})}
                             :rows (layout/shown-rows cue {:open-clips {:t1 :c1} :open-effects #{:e1} :pose-params {:e1 param}}))]
                (gesture/finish
                 (reduce (fn [g [x y & {:as mods}]] (gesture/update g (merge {:x x :y y} mods) cue v))
                         (gesture/start (hits/hit-test (:rows v) cue v x0 y0 #{:c1}) (merge {:x x0 :y y0} mods0) cue v)
                         points))))
        op {:op :edit-poses :clip-id :c1 :effect-instance-id :e1}
        lane [:poses :c1 :e1]
        y 124.0]
    (is (= {:select-poses {:lane lane :idxs #{1} :edited 1 :beat 12.0 :toggle? false}} (run {} [240 y])))
    (is (true? (get-in (run {} [240 y :shift? true]) [:select-poses :toggle?])))
    (is (= {:edit-poses (assoc op :edit :move :idxs #{1} :by [1.0 0.0])} (run {} [240 y] [262 (- y 30)])) "snapped, and no value with none drawn")
    (is (= {:edit-poses (assoc op :edit :move :idxs #{1 2} :by [-1.0 0.0])} (run {:picks #{1 2}} [240 y] [220 y])) "with those picked")
    (is (= #{0} (get-in (run {:picks #{1 2}} [160 y] [180 y]) [:edit-poses :idxs])) "not one that isn't")
    (is (= #{1 2} (get-in (run {:picks #{1 2}} [240 y :shift? true] [220 y :shift? true]) [:edit-poses :idxs])) "Shift too")
    (is (= {:edit-poses (assoc op :edit :delete :idxs #{1})} (run {} [240 y :click-count 2])))
    (is (= {:edit-poses (assoc op :edit :add :beat 2.0)} (run {} [201 y :click-count 2])))
    (is (= {:focus-poses {:lane lane :beat 10.0}} (run {} [200 y])))
    (is (= {:select-poses {:lane lane :idxs #{1 2} :edited 1}} (run {} [200 y] [320 y])))
    (is (nil? (run {} [180 y] [220 y])) "a sweep over none")
    (is (nil? (run {} [100 y])) "outside the clip")
    (testing "a value drawn: the point moves it, the stem only the time"
      (let [{:keys [edit-poses]} (run {:param :x-scale} [240 107.0] [240 152.0])]
        (is (= [:x-scale 0.0 -0.5] [(:param-key edit-poses) (first (:by edit-poses)) (second (:by edit-poses))])))
      (is (= [1.0 0.0] (get-in (run {:param :x-scale} [240 170.0] [260 120.0]) [:edit-poses :by]))))))

(deftest no-move-onto-an-envelope-row-test
  (let [from [40 (+ t3-top 9.0)]]
    (is (= :t1 (:to-track (:op (gesture/finish (env-drag #{} from [40 54]))))) "onto a track: lands")
    (is (nil? (:to-track (:op (gesture/finish (env-drag #{} from [40 (curve-y 0.5)]))))) "onto a track envelope row: no")
    (is (nil? (:to-track (:op (gesture/finish (env-drag #{} from [40 (env-y 0.5)]))))) "onto a clip envelope row: no")))

(deftest a-point-drag-survives-its-row-going-test
  (let [v (env-view #{})
        g (gesture/start (hits/hit-test (:rows v) env-cue v 240 (env-y 0.7) #{}) {:x 240 :y (env-y 0.7)} env-cue v)
        gone (assoc v :rows (layout/rows (:tracks env-cue) (:items env-cue)))]
    (is (= (assoc set-x-scale :edit :move :index 1 :point [6.0 1.0])
           (round-op (:op (gesture/update g {:x 280 :y (- (env-y 0.7) 45)} env-cue gone))))
        "an undo mid-drag closed the envelope: the drag still reads the value axis it pressed on")))

(deftest a-segment-snaps-to-a-neighbours-beat-test
  (is (= [4.0 0.0] (:by (rounded-by (:op (p3 on-c1 [200 (- line-10 8) :shortcut? true] [278 (- line-10 8)])))))
      "its end within 5 px of point 2's beat: onto it, though the shortcut skips the grid")
  (is (= [3.5 0.0] (:by (rounded-by (:op (p3 on-c1 [200 (- line-10 8)] [270 (- line-10 8)])))))
      "farther than 5 px: the grid")
  (testing "the selection's points dragged: its outermost point snaps to one outside"
    (is (= [-4.0 0.0] (:by (rounded-by (:op (p3 {:selection #{:c1} :auto {:lanes [env-lane] :start 11.0 :end 16.0}}
                                                [240 (env-y 0.7) :shortcut? true] [162 (env-y 0.7)]))))))))

(deftest moving-selected-points-in-time-moves-the-selection-test
  (let [auto {:selection #{:c1} :auto {:lanes [env-lane] :start 11.0 :end 16.0}}]
    (is (= 1.0 (:move-selection (p3 auto [240 (env-y 0.7)] [260 (env-y 0.7)]))) "a point of it, a beat later")
    (is (nil? (:move-selection (p3 auto [240 (env-y 0.7)] [240 (- (env-y 0.7) 9)]))) "only up: it stays")
    (is (nil? (:move-selection (p3 on-c1 [240 (env-y 0.7)] [260 (env-y 0.7)]))) "a point outside any selection: none")))
