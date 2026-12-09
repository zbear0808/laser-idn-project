(ns laser-show.events.effects-handlers-test
  "Tests for effects handler logic.
   
   Effect-level operations (curve points, reorder, remove) now use :chain/* events
   from chain.clj. Effects-specific operations use :effects/*."
  (:require
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.shape]
   [laser-show.events.handlers.effects :as effects-handlers]
   [laser-show.events.handlers.chain.core :as chain]
   [laser-show.state.domains :refer [build-initial-state]]))

(defn make-effect
  "Create a test effect with an ID."
  [id-suffix effect-id]
  {:id (java.util.UUID/fromString (str "00000000-0000-0000-0000-00000000000" id-suffix))
   :effect-id effect-id
   :enabled? true
   :params {}})

(def sample-effects
  [(make-effect "1" :scale)
   (make-effect "2" :rotate)
   (make-effect "3" :intensity)])

(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def sample-state
  "State with effect chain for testing."
  (-> base-state
      (assoc-in [:chains :effect-chains [0 0]] {:items sample-effects :active? true})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-effect-indices] #{})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-paths] #{})))

(deftest handle-effects-update-curve-point-test
  (testing "Corner points can only move in Y axis"
    (let [state-with-curve (assoc-in sample-state
                                     [:chains :effect-chains [0 0] :items 0 :params :r-curve-points]
                                     [[0.0 0.0] [0.5 0.5] [1.0 1.0]])
          event {:event/type :chain/update-curve-point
                 :domain :effect-chains
                 :entity-key [0 0]
                 :effect-path [0]
                 :channel :r
                 :point-idx 0
                 :x 0.2
                 :y 0.4
                 :state state-with-curve}
          result (chain/handle event)
          updated-points (get-in result [:state :chains :effect-chains [0 0] :items 0 :params :r-curve-points])]
      (is (= [0.0 0.4] (first updated-points)))))
  
  (testing "Middle points can move in both X and Y"
    (let [state-with-curve (assoc-in sample-state
                                     [:chains :effect-chains [0 0] :items 0 :params :r-curve-points]
                                     [[0.0 0.0] [0.5 0.5] [1.0 1.0]])
          event {:event/type :chain/update-curve-point
                 :domain :effect-chains
                 :entity-key [0 0]
                 :effect-path [0]
                 :channel :r
                 :point-idx 1
                 :x 0.6
                 :y 0.7
                 :state state-with-curve}
          result (chain/handle event)
          updated-points (get-in result [:state :chains :effect-chains [0 0] :items 0 :params :r-curve-points])]
      (is (= [0.6 0.7] (second updated-points)))))
  
  (testing "Points are sorted by X coordinate after update"
    (let [state-with-curve (assoc-in sample-state
                                     [:chains :effect-chains [0 0] :items 0 :params :r-curve-points]
                                     [[0.0 0.0] [0.4 0.4] [0.8 0.8] [1.0 1.0]])
          event {:event/type :chain/update-curve-point
                 :domain :effect-chains
                 :entity-key [0 0]
                 :effect-path [0]
                 :channel :r
                 :point-idx 1
                 :x 0.6
                 :y 0.4
                 :state state-with-curve}
          result (chain/handle event)
          updated-points (get-in result [:state :chains :effect-chains [0 0] :items 0 :params :r-curve-points])]
      (is (= [[0.0 0.0] [0.6 0.4] [0.8 0.8] [1.0 1.0]] updated-points)))))

(deftest handle-effects-remove-curve-point-test
  (testing "Cannot remove corner points"
    (let [state-with-curve (assoc-in sample-state
                                     [:chains :effect-chains [0 0] :items 0 :params :r-curve-points]
                                     [[0.0 0.0] [0.5 0.5] [1.0 1.0]])
          event {:event/type :chain/remove-curve-point
                 :domain :effect-chains
                 :entity-key [0 0]
                 :effect-path [0]
                 :channel :r
                 :point-idx 0
                 :state state-with-curve}
          result (chain/handle event)
          points (get-in result [:state :chains :effect-chains [0 0] :items 0 :params :r-curve-points])]
      (is (= 3 (count points)))))
  
  (testing "Can remove middle points"
    (let [state-with-curve (assoc-in sample-state
                                     [:chains :effect-chains [0 0] :items 0 :params :r-curve-points]
                                     [[0.0 0.0] [0.25 0.25] [0.5 0.5] [0.75 0.75] [1.0 1.0]])
          event {:event/type :chain/remove-curve-point
                 :domain :effect-chains
                 :entity-key [0 0]
                 :effect-path [0]
                 :channel :r
                 :point-idx 2
                 :state state-with-curve}
          result (chain/handle event)
          points (get-in result [:state :chains :effect-chains [0 0] :items 0 :params :r-curve-points])]
      (is (= 4 (count points)))
      (is (= [[0.0 0.0] [0.25 0.25] [0.75 0.75] [1.0 1.0]] points)))))

(deftest handle-effects-add-curve-point-test
  (testing "New point is inserted and sorted by X"
    (let [state-with-curve (assoc-in sample-state
                                     [:chains :effect-chains [0 0] :items 0 :params :r-curve-points]
                                     [[0.0 0.0] [1.0 1.0]])
          event {:event/type :chain/add-curve-point
                 :domain :effect-chains
                 :entity-key [0 0]
                 :effect-path [0]
                 :channel :r
                 :x 0.5
                 :y 0.25
                 :state state-with-curve}
          result (chain/handle event)
          points (get-in result [:state :chains :effect-chains [0 0] :items 0 :params :r-curve-points])]
      (is (= [[0.0 0.0] [0.5 0.25] [1.0 1.0]] points)))))

(deftest handle-effects-toggle-cell-test
  (testing "Toggle cell on an empty cell is a no-op (nothing to switch on)"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 1
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (nil? (get-in result [:state :chains :effect-chains [0 1]])))
      (is (= [0 1] (get-in result [:state :effects :selected-cell])))))
  
  (testing "Toggle cell disables active cell"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (false? (get-in result [:state :chains :effect-chains [0 0] :active?])))))
  
  (testing "With :fx/event true, sets cell active regardless of current state"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :fx/event true
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (true? (get-in result [:state :chains :effect-chains [0 0] :active?])))))
  
  (testing "With :fx/event false, sets cell inactive regardless of current state"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :fx/event false
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (false? (get-in result [:state :chains :effect-chains [0 0] :active?]))))))

(deftest handle-effects-clear-cell-test
  (testing "Clear cell removes effects"
    (let [event {:event/type :effects/clear-cell
                 :col 0 :row 0
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (empty? (get-in result [:state :chains :effect-chains [0 0] :items]))))))

(deftest new-reaction-fills-an-empty-cell-test
  (let [s0 (build-initial-state)
        new-reaction (fn [s col row kind]
                       (:state (effects-handlers/handle {:event/type :effects/new-reaction :col col :row row :kind kind :state s})))
        s1 (new-reaction s0 2 1 :step-colour)
        cell (get-in s1 [:chains :effect-chains [2 1]])]
    (is (= "Step colour" (:name cell)))
    (is (true? (:active? cell)) "on: the Grid-tab way in, without vibes")
    (is (= [:hue-shift] (mapv :effect-id (:items cell))))
    (is (= :step (get-in cell [:items 0 :params :degrees :type])))
    (is (uuid? (get-in cell [:items 0 :id])))
    (is (= [2 1] (get-in s1 [:effects :selected-cell])))
    (testing "the Strobe, on only while FLASH is held, starts off"
      (is (false? (get-in (new-reaction s0 0 0 :strobe) [:chains :effect-chains [0 0] :active?]))))
    (testing "a cell that has content, or no such kind: nothing"
      (is (= s1 (new-reaction s1 2 1 :flip)))
      (is (= s0 (new-reaction s0 2 1 :nope))))
    (testing "a cell with no effects left counts as empty; one with a disabled effect doesn't"
      (is (= "Flip" (get-in (new-reaction (assoc-in s0 [:chains :effect-chains [2 1]] {:items [] :active? false :name "Old"}) 2 1 :flip)
                            [:chains :effect-chains [2 1] :name])))
      (let [off (assoc-in s0 [:chains :effect-chains [2 1]] {:items [{:effect-id :scale :enabled? false}] :active? false})]
        (is (= off (new-reaction off 2 1 :flip)))))))

(deftest add-effect-from-bank-reads-the-registry-test
  (let [scale (effects/get-effect :scale)
        add (fn [event]
              (effects-handlers/handle (merge {:event/type :effect-chain/add-effect-from-bank :col 2 :row 1 :state base-state} event)))]
    (try
      (effects/register-effect! (assoc-in scale [:parameters 0 :default] 7.0))
      (let [{:keys [state dispatch]} (add {:item-id :scale :item scale})
            [added & more] (get-in state [:chains :effect-chains [2 1] :items])]
        (is (= :scale (:effect-id added)))
        (is (= {:x-scale 7.0 :y-scale 1.0 :uniform? false} (:params added))
            "the definition registered when the click is handled, not one the event carries")
        (is (nil? more))
        (is (uuid? (:id added)))
        (is (false? (get-in state [:chains :effect-chains [2 1] :active?])) "a new cell, off")
        (is (= {:event/type :list/select-item :component-id [:effect-chain 2 1] :item-id (:id added) :mode :single}
               dispatch)))
      (finally
        (effects/register-effect! scale)))
    (is (= {:state base-state} (add {:item-id :no-such-effect})) "an id no effect has: nothing")
    (is (= {:state base-state} (add {:item scale})) "no id: nothing, whatever definition the event carries")))

(deftest an-old-builds-effects-cell-pastes-without-its-zone-selectors-test
  (let [selector {:id (random-uuid) :effect-id :zone-selector :enabled? true :params {:target-zone :auto/left}}
        cell {:active? true
              :items [selector (make-effect "4" :scale)
                      {:id (random-uuid) :type :group :name "G" :items [selector (make-effect "5" :hue-shift)]}]}
        result (effects-handlers/handle {:event/type :effects/paste-cell :col 2 :row 3
                                         :state (assoc-in sample-state [:ui :clipboard] {:type :effects-cell :data cell :copied-at 1})})
        pasted (get-in result [:state :chains :effect-chains [2 3] :items])]
    (is (= [:scale nil] (mapv :effect-id pasted)) "a Zone Selector routes nothing since zones Z4, so it goes")
    (is (= [:hue-shift] (mapv :effect-id (:items (second pasted)))) "inside a group too")
    (is (= sample-effects
           (get-in (effects-handlers/handle {:event/type :effects/paste-cell :col 0 :row 0
                                             :state (assoc-in sample-state [:ui :clipboard]
                                                              {:type :effects-cell :data {:items [selector]} :copied-at 1})})
                   [:state :chains :effect-chains [0 0] :items]))
        "a cell of selectors alone pastes nothing, so the cell under it stays")))
