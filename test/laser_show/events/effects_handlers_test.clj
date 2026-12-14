(ns laser-show.events.effects-handlers-test
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.shape]
   [laser-show.events.handlers.effects :as effects-handlers]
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
      (tg/with-fx [0 0] {:items sample-effects :active? true})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-effect-indices] #{})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-paths] #{})))

(deftest handle-effects-toggle-cell-test
  (testing "Toggle cell on an empty cell is a no-op (nothing to switch on)"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 1
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (nil? (get-in (:state result) (tg/fx-path (:state result) [0 1]))))
      (is (= [0 1] (get-in result [:state :effects :selected-cell])))))
  
  (testing "Toggle cell disables active cell"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (false? (get-in (:state result) (tg/fx-path (:state result) [0 0] :active?))))))
  
  (testing "With :fx/event true, sets cell active regardless of current state"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :fx/event true
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (true? (get-in (:state result) (tg/fx-path (:state result) [0 0] :active?))))))
  
  (testing "With :fx/event false, sets cell inactive regardless of current state"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :fx/event false
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (false? (get-in (:state result) (tg/fx-path (:state result) [0 0] :active?)))))))

(deftest handle-effects-clear-cell-test
  (testing "Clear cell removes effects"
    (let [event {:event/type :effects/clear-cell
                 :col 0 :row 0
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (empty? (get-in (:state result) (tg/fx-path (:state result) [0 0] :items)))))))

(deftest new-reaction-fills-an-empty-cell-test
  (let [s0 (build-initial-state)
        new-reaction (fn [s col row kind]
                       (:state (effects-handlers/handle {:event/type :effects/new-reaction :col col :row row :kind kind :state s})))
        s1 (new-reaction s0 2 1 :step-colour)
        cell (get-in s1 (tg/fx-path s1 [2 1]))]
    (is (= "Step colour" (:name cell)))
    (is (true? (:active? cell)) "on: the Grid-tab way in, without vibes")
    (is (= [:hue-shift] (mapv :effect-id (:items cell))))
    (is (= :step (get-in cell [:items 0 :params :degrees :type])))
    (is (uuid? (get-in cell [:items 0 :id])))
    (is (= [2 1] (get-in s1 [:effects :selected-cell])))
    (testing "the Strobe, on only while FLASH is held, starts off"
      (let [strobe (new-reaction s0 0 0 :strobe)]
        (is (false? (get-in strobe (tg/fx-path strobe [0 0] :active?))))))
    (testing "a cell that has content, or no such kind: nothing"
      (is (= s1 (new-reaction s1 2 1 :flip)))
      (is (= s0 (new-reaction s0 2 1 :nope))))
    (testing "a cell with no effects left counts as empty; one with a disabled effect doesn't"
      (is (= "Flip" (get-in (new-reaction (tg/with-fx s0 [2 1] {:items [] :active? false :name "Old"}) 2 1 :flip) (tg/fx-path (new-reaction (tg/with-fx s0 [2 1] {:items [] :active? false :name "Old"}) 2 1 :flip) [2 1] :name))))
      (let [off (tg/with-fx s0 [2 1] {:items [{:effect-id :scale :enabled? false}] :active? false})]
        (is (= off (new-reaction off 2 1 :flip)))))))

(deftest add-effect-from-bank-reads-the-registry-test
  (let [scale (effects/get-effect :scale)
        add (fn [event]
              (effects-handlers/handle (merge {:event/type :effect-chain/add-effect-from-bank :col 2 :row 1 :state base-state} event)))]
    (try
      (effects/register-effect! (assoc-in scale [:parameters 0 :default] 7.0))
      (let [{:keys [state dispatch]} (add {:item-id :scale :item scale})
            [added & more] (get-in state (tg/fx-path state [2 1] :items))]
        (is (= :scale (:effect-id added)))
        (is (= {:x-scale 7.0 :y-scale 1.0 :uniform? false} (:params added))
            "the definition registered when the click is handled, not one the event carries")
        (is (nil? more))
        (is (uuid? (:id added)))
        (is (false? (get-in state (tg/fx-path state [2 1] :active?))) "a new cell, off")
        (is (= {:event/type :list/select-item :component-id [:effect-chain 2 1] :item-id (:id added) :mode :single}
               dispatch)))
      (finally
        (effects/register-effect! scale)))
    (is (= {:state base-state} (add {:item-id :no-such-effect})) "an id no effect has: nothing")
    (is (= {:state base-state} (add {:item scale})) "no id: nothing, whatever definition the event carries")))


(deftest move-onto-a-filled-cell-deletes-its-cell-test
  (let [pad-a {:source :midi :channel 0 :note 36}
        pad-b {:source :midi :channel 0 :note 37}
        before (-> base-state
                   (tg/set-fxs {[0 0] {:items [(make-effect "1" :scale)] :active? true}
                                [1 0] {:items [(make-effect "2" :rotation)] :active? false}})
                   (assoc-in [:config :input :trigger-map] {pad-a {:type :trigger-effect :target (tg/fk 0 0)}
                                                            pad-b {:type :trigger-effect :target (tg/fk 1 0)}})
                   (assoc-in [:config :vibes :library :v] {:id :v :fx [(tg/fk 0 0) (tg/fk 1 0)] :flash {:fx [(tg/fk 1 0)]}}))
        after (:state (effects-handlers/handle {:event/type :effects/move-cell :from-col 0 :from-row 0 :to-col 1 :to-row 0
                                                :state before}))]
    (is (= {[1 0] (tg/fid 0 0)} (get-in after [:grid :effects])) "the moved cell sits there, under its own id")
    (is (nil? (get-in after [:chains :effect-chains (tg/fid 1 0)])) "the cell that was there is gone")
    (is (= {pad-a {:type :trigger-effect :target (tg/fk 0 0)}} (get-in after [:config :input :trigger-map]))
        "its binding goes with it; the moved cell's stays as it was")
    (is (= [[(tg/fk 0 0)] []] [(get-in after [:config :vibes :library :v :fx]) (get-in after [:config :vibes :library :v :flash :fx])])
        "and so do the vibes' names of it")))
