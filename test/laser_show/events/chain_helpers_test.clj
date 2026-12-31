(ns laser-show.events.chain-helpers-test
  "Where an edit's effect and an owner's effects are now, for a grid cell's
   key and a show's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.test-support.grid :as tg]))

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
