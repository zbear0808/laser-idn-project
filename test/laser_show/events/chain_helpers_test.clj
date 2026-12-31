(ns laser-show.events.chain-helpers-test
  "Where an edit's effect and an owner's effects are now, for a grid cell's
   key and a show's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.modulators]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]))

(def u #uuid "6f1c0000-0000-0000-0000-000000000001")

(deftest show-key-edits-resolve-in-the-show-test
  (let [fx-id #uuid "00000000-0000-0000-0000-0000000000f1"
        clip #uuid "00000000-0000-0000-0000-0000000000c1"
        state {:chains {:shows {u {:items [{:id clip :effects [{:id fx-id :effect-id :scale}]}]
                                   :reroutes [{:id fx-id :effect-id :reroute}]}}
                        :cue-chains {}}}]
    (is (= [0 :effects 0] (chain-helpers/resolve-effect-instance-path
                           state {:domain :timeline-items :entity-key [:show u] :owner-id clip :effect-instance-id fx-id})))
    (is (= [0] (chain-helpers/resolve-effect-instance-path
                state {:domain :cue-reroutes :entity-key [:show u] :effect-instance-id fx-id})))))

(deftest a-lists-items-are-found-where-they-are-now-test
  (let [state (-> {:projectors {:p1 {} :p2 {}}
                   :chains {:shows {u {:tracks [{:id :t1 :type :track}] :reroutes [] :items [{:id :clip}]}}
                            :projector-effects {:p1 {:items []} :gone {:items []}}}}
                  (tg/with-cue [0 0] {:items [{:id :g :type :group :items [{:id :b}]} {:id :a}] :reroutes []})
                  (tg/with-fx [0 0] {:items []}))
        cue [:chains :cue-chains (tg/cid 0 0) :items]
        tracks {:domain :timeline-tracks :entity-key [:show u]}]
    (doseq [[what address path]
            [["a cue's" (tg/cue-list 0 0) cue]
             ["an item's effects" (tg/cue-list 0 0 :a) (into cue [1 :effects])]
             ["an item's, moved into a group" (tg/cue-list 0 0 :b) (into cue [0 :items 0 :effects])]
             ["an effect cell's" (tg/fx-list 0 0) [:chains :effect-chains (tg/fid 0 0) :items]]
             ["a laser's" (tg/laser-list :p1) [:chains :projector-effects :p1 :items]]
             ["a laser's with no calibration yet" (tg/laser-list :p2) [:chains :projector-effects :p2 :items]]
             ["a show's tracks" tracks [:chains :shows u :tracks]]
             ["a cue that is gone" (tg/cue-list 1 0) nil]
             ["an item that is gone" (tg/cue-list 0 0 :c) nil]
             ["no item named" (tg/cue-list 0 0 nil) nil]
             ["a cell that is gone" (tg/fx-list 1 0) nil]
             ["an effect cell has no items that own effects" (assoc (tg/fx-list 0 0) :owner-id :a) nil]
             ["a laser that is gone" (tg/laser-list :gone) nil]
             ["a show that is gone" (assoc tracks :entity-key [:show (random-uuid)]) nil]
             ["no playback key" (assoc tracks :entity-key u) nil]
             ["a cue's Reroutes" {:domain :cue-reroutes :entity-key (tg/ck 0 0)} nil]
             ["none" nil nil]]]
      (testing what
        (is (= path (chain-helpers/list-items-path state address)))))))

(deftest an-edits-effect-is-found-where-it-is-now-test
  (let [[a b p other] [#uuid "aaaaaaaa-0000-0000-0000-0000000000f1" #uuid "bbbbbbbb-0000-0000-0000-0000000000f1"
                       #uuid "cccccccc-0000-0000-0000-0000000000f1" #uuid "dddddddd-0000-0000-0000-0000000000f1"]
        [fx-a fx-b] [{:id a :effect-id :scale} {:id b :effect-id :scale}]
        in-group [{:type :group :id other :items [fx-b fx-a]}]
        owner {:id p :type :preset}
        cell [:chains :effect-chains (tg/fid 0 0) :items]
        cue [:chains :cue-chains (tg/cid 0 0) :items]
        tracks [:chains :shows u :tracks]
        in-cell {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-instance-id a}
        in-cue {:domain :cue-chains :entity-key (tg/cid 0 0) :effect-instance-id a :owner-id p}
        in-track {:domain :timeline-tracks :entity-key [:show u] :effect-instance-id a :owner-id p}]
    (doseq [[what address root items path]
            [["moved" in-cell cell [fx-b fx-a] [1]]
             ["in a group" in-cell cell in-group [0 :items 1]]
             ["gone, another in its place" in-cell cell [fx-b] nil]
             ["in another cell" (assoc in-cell :entity-key (tg/fid 1 0)) cell [fx-a] nil]
             ["no instance named, only a place" (-> in-cell (dissoc :effect-instance-id) (assoc :effect-path [0])) cell [fx-a] nil]
             ["no chain named" (dissoc in-cell :entity-key) cell [fx-a] nil]
             ["no such domain" (assoc in-cell :domain :no-such-domain) cell [fx-a] nil]
             ["its owner moved" in-cue cue [{:id other :effects [fx-a]} (assoc owner :effects [fx-b fx-a])] [1 :effects 1]]
             ["in a group of its owner's" in-cue cue [(assoc owner :effects in-group)] [0 :effects 0 :items 1]]
             ["gone from its owner" in-cue cue [(assoc owner :effects [fx-b])] nil]
             ["its owner gone" in-cue cue [{:id other :effects [fx-a]}] nil]
             ["no owner named" (dissoc in-cue :owner-id) cue [(assoc owner :effects [fx-a])] nil]
             ["a track's, in a folder" in-track tracks
              [{:id other :type :group :items [{:id :t1 :type :track} {:id p :type :track :effects [fx-b fx-a]}]}]
              [0 :items 1 :effects 1]]
             ["a folder's own" in-track tracks [{:id p :type :group :effects [fx-a] :items []}] [0 :effects 0]]]]
      (testing what
        (is (= path (chain-helpers/resolve-effect-instance-path (assoc-in {} root items) address)))))))

(deftest shared-effect-edit-test
  (let [clips [:a :b :c]
        fx-of {:a :fx-a :b :fx-b :c :fx-c}
        with (fn [effect]
               (-> (domains/build-initial-state)
                   (assoc-in [:chains :shows u]
                             {:editor-type :timeline :tracks [{:id :t :type :track}]
                              :items (mapv (fn [c start] {:id c :type :preset :preset-id :circle :track-id :t :timeline/start start :timeline/duration 4.0
                                                          :effects [(assoc effect :id (fx-of c) :enabled? true)]})
                                           clips [0.0 4.0 8.0])})
                   (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})))
        event (fn [type more]
                (merge {:event/type type :domain :timeline-items :entity-key [:show u] :owner-id :a :effect-instance-id :fx-a
                        :shared-with [{:owner-id :b :effect-instance-id :fx-b} {:owner-id :gone :effect-instance-id :fx-gone}
                                      {:owner-id :c :effect-instance-id :fx-c}]}
                       more))
        effects (fn [s] (mapv #(first (:effects %)) (get-in s [:chains :shows u :items])))
        run (fn [s & events] (reduce pipeline/run-event s events))
        same (fn [s read] (let [found (map read (effects s))] (when (apply = found) (first found))))
        scale (with {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0}})
        modulate (event :modulator/toggle {:param-key :x-scale :param-spec {:min 0.0 :max 2.0} :fx/event true})]
    (testing "one edit reaches every clip's own effect, in one undo step; one that's gone is skipped"
      (doseq [[why s0 e read expected]
              [["a slider" scale (event :chain/update-param {:param-key :x-scale :fx/event 1.5}) (comp :x-scale :params) 1.5]
               ["a canvas" scale (event :chain/update-spatial-params {:point-id :p :x 0.5 :y 2.0 :param-map {:p {:x :x-scale :y :y-scale}}})
                :params {:x-scale 0.5 :y-scale 2.0}]
               ["a colour" (with {:effect-id :set-color :params {:red 1.0 :green 1.0 :blue 1.0}})
                (event :chain/update-color-param {:color [1.0 0.0 0.5]}) :params {:red 1.0 :green 0.0 :blue 0.5}]
               ["Modulate on" scale modulate (comp :type :x-scale :params) :sine]
               ["its Period" (run scale modulate) (event :modulator/update-param {:param-key :x-scale :mod-param-key :period :fx/event 2.5})
                (comp :period :x-scale :params) 2.5]
               ["Clamp after" scale (event :chain/set-clamp-after {:value false}) :clamp-after? false]]
              :let [s1 (run s0 e)]]
        (is (= expected (same s1 read)) why)
        (is (= 1 (- (pipeline/undo-depth s1) (pipeline/undo-depth s0))) why)
        (is (= (effects s0) (effects (run s1 {:event/type :edit/undo}))) why)))
    (testing "a modulator switched off on some clips only: what they all show stays alike"
      (let [off {:type :sine :active? false :value 1.0 :min 0.0 :max 5.0 :period 9.0}
            stash (fn [i] (assoc-in scale [:chains :shows u :items i :effects 0 :params :x-scale] off))
            slide-off (event :modulator/update-static-value {:param-key :x-scale :fx/event 1.5})
            slide (event :chain/update-param {:param-key :x-scale :fx/event 1.5})]
        (doseq [[why s0 e expected] [["the first's comes back on for all" (stash 0) modulate (assoc off :active? true)]
                                     ["another's isn't what comes on" (stash 1) modulate (get-in (effects (run scale modulate)) [0 :params :x-scale])]
                                     ["its slider, on the first" (stash 0) slide-off (assoc off :value 1.5)]
                                     ["the slider, off on another" (stash 1) slide 1.5]]
                :let [s1 (run s0 e)]]
          (is (= expected (same s1 (comp :x-scale :params))) why)
          (is (= 1 (- (pipeline/undo-depth s1) (pipeline/undo-depth s0))) why))
        (is (= [1.5 3.0 1.5] (mapv (comp :x-scale :params)
                                   (effects (run (assoc-in scale [:chains :shows u :items 1 :effects 0 :params :x-scale] 3.0)
                                                 (event :modulator/update-static-value {:param-key :x-scale :fx/event 1.5})
                                                 (assoc slide :shared-with [{:owner-id :c :effect-instance-id :fx-c}])))))
            "an effect that isn't alike is left as it is")))
    (testing "the first clip's own effect gone: the others still change"
      (let [s (run (update-in scale [:chains :shows u :items 0] dissoc :effects)
                   (event :chain/update-param {:param-key :x-scale :fx/event 1.5}))]
        (is (= [nil 1.5 1.5] (mapv (comp :x-scale :params) (effects s))))))
    (testing "◆ left on for the first clip's: a value on each, no point in one"
      (let [s (run (assoc-in scale [:ui :timeline-editor u :write-curves] #{:fx-a})
                   (event :chain/update-param {:param-key :x-scale :fx/event 1.5}))]
        (is (= [[1.5 nil] [1.5 nil] [1.5 nil]] (map (juxt (comp :x-scale :params) :automation) (effects s))))))
    (testing "a slider's drag stays one step"
      (let [begin {:event/type :history/begin-transaction :label "Adjust X" :source-id :s :history/gesture-id u}
            drag (fn [v] (event :chain/update-param {:param-key :x-scale :fx/event v :history/gesture-id u}))
            s (run scale begin (drag 1.2) (drag 1.7) {:event/type :history/commit-transaction :source-id :s :history/gesture-id u})]
        (is (= [1.7 1] [(same s (comp :x-scale :params)) (pipeline/undo-depth s)]))))))
