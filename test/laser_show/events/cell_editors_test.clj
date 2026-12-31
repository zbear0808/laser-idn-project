(ns laser-show.events.cell-editors-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]))

(def ^:private grids
  [{:grid :cues :dialog :cue-chain-editor :id-key :cue-key :open :cue-chain/open-editor
    :move :grid/move-cell :clear :grid/clear-cell :paste :grid/paste-cell
    :add {:event/type :cue-chain/add-preset :item-id :circle} :rename :cue-chain/set-name
    :clip {:type :cue-chain :data {:items [{:type :preset :preset-id :circle}]} :copied-at 1}
    :place #(tg/set-cues %1 (update-vals %2 (fn [id] {:items [{:id id :type :preset :preset-id :circle}]})))}
   {:grid :effects :dialog :effect-chain-editor :id-key :cell-key :open :effect-chain/open-editor
    :move :effects/move-cell :clear :effects/clear-cell :paste :effects/paste-cell
    :add {:event/type :effect-chain/add-effect-from-bank :item-id :scale} :rename :effect-chain/set-name
    :clip {:type :effects-cell :data {:items [{:effect-id :scale :enabled? true :params {}}]} :copied-at 1}
    :place #(tg/set-fxs %1 (update-vals %2 (fn [id] {:items [{:id id :effect-id :scale :enabled? true :params {}}] :active? false})))}])

(deftest an-editor-closes-when-its-cell-goes-test
  (doseq [{:keys [grid dialog id-key open move clear paste add rename clip place]} grids
          :let [move (fn [from to] {:event/type move :from-col from :from-row 0 :to-col to :to-row 0})
                clear {:event/type clear :col 0 :row 0}
                paste {:event/type paste :col 0 :row 0}
                open {:event/type open :col 0 :row 0}
                in-editor (fn [event] (fn [state] (assoc event id-key (get-in state [:ui :dialogs dialog id-key]))))
                add (in-editor add)
                rename (in-editor {:event/type rename :name "Mine"})
                undo {:event/type :edit/undo}
                redo {:event/type :edit/redo}
                both {[0 0] (random-uuid) [1 0] (random-uuid)}]
          [why cells events open? slot]
          [["another cell moves onto it" both [open (move 1 0)] false nil]
           ["and Undo brings the cell back, not the window" both [open (move 1 0) undo] false [0 0]]
           ["it is cleared" both [open clear] false nil]
           ["Undo takes back the paste that made it" {} [paste open undo] false nil]
           ["Redo clears it again" both [clear undo open redo] false nil]
           ["it moves" both [open (move 0 2)] true [2 0]]
           ["it moves onto another" both [open (move 0 1)] true [1 0]]
           ["another cell is pasted over it" both [open paste] true [0 0]]
           ["Undo of an earlier edit, with the cell opened empty" (dissoc both [0 0]) [(move 1 2) open undo] true [0 0]]
           ["Undo takes back the first item of a slot opened empty" {} [open add undo] true [0 0]]
           ["and Redo puts it back" {} [open add undo redo] true [0 0]]
           ["Undo takes back its first name" {} [open rename undo] true [0 0]]
           ["Undo takes back its move, then its first item" {} [open add (move 0 2) undo undo] true [0 0]]
           ["a slot opened empty, filled and cleared" {} [open add clear] false nil]
           ["a slot filled, then opened again" {} [open add open undo] false nil]]]
    (testing (str grid ": " why)
      (let [after (reduce #(pipeline/run-event %1 (if (fn? %2) (%2 %1) %2))
                          (-> (domains/build-initial-state) (assoc-in [:ui :clipboard] clip) (place cells))
                          events)
            editor (get-in after [:ui :dialogs dialog])]
        (is (= [open? slot]
               [(:open? editor) (grid/slot-of after (id-key editor))]))))))
