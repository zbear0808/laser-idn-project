(ns laser-show.events.cue-chain-handlers-test
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.shape]
   [laser-show.animation.presets :as presets]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.history :as history-handlers]
   [laser-show.state.history :as history]
   [laser-show.events.handlers.cue-chain :as cue-chain]
   [laser-show.events.handlers.chain.core :as chain]
   [laser-show.events.handlers.list :as list-handlers]
   [laser-show.views.components.list :as list-view]
   [laser-show.state.domains :refer [build-initial-state]]
   [laser-show.test-support.pipeline :as pipeline]))

(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def sample-state-with-item
  "State with a single cue chain item."
  (-> base-state
      (tg/with-cue [0 0] {:items [{:preset-id :circle
                          :params {:size 100}
                          :effects []}]})
      (assoc-in [:ui :dialogs :cue-chain-editor] {:open? false :col 0 :row 0 :selected-paths #{}})
      (assoc-in [:cue-chain-editor :cell] [0 0])
      (assoc-in [:cue-chain-editor :selected-paths] #{})
      (assoc-in [:cue-chain-editor :clipboard] nil)))

(def sample-state-with-effect
  (-> base-state
      (tg/with-cue [0 0] {:items [{:preset-id :circle
                          :params {:size 100}
                          :effects [{:id (java.util.UUID/fromString "123e4567-e89b-12d3-a456-426614174000")
                                     :effect-id :rgb-curves
                                     :enabled? true
                                     :params {:r-curve-points [[0.0 0.0] [1.0 1.0]]
                                              :g-curve-points [[0.0 0.0] [1.0 1.0]]
                                              :b-curve-points [[0.0 0.0] [1.0 1.0]]}}]}]})
      (assoc-in [:ui :dialogs :cue-chain-editor] {:open? false :col 0 :row 0})
      (assoc-in [:cue-chain-editor :cell] [0 0])))

(def sample-state-with-spatial-effect
  "State with a cue chain item that has a spatial effect."
  (-> base-state
      (tg/with-cue [0 0] {:items [{:preset-id :circle
                          :effects [{:id (java.util.UUID/fromString "123e4567-e89b-12d3-a456-426614174001")
                                     :effect-id :translate
                                     :enabled? true
                                     :params {:x 0.0 :y 0.0}}]}]})
      (assoc-in [:ui :dialogs :cue-chain-editor] {:open? false :col 0 :row 0})
      (assoc-in [:cue-chain-editor :cell] [0 0])))

(def ^:private curve-homes
  {:effect-chains {:chain {:items [{:id (random-uuid) :effect-id :rgb-curves :enabled? true :params {}}] :active? true}
                   :effect-path [0]
                   :params-path [:chains :effect-chains (tg/fid 0 0) :items 0 :params]}
   :cue-chains {:chain {:items [{:preset-id :circle
                                 :effects [{:id (random-uuid) :effect-id :rgb-curves :enabled? true :params {}}]}]}
                :effect-path [0 :effects 0]
                :params-path [:chains :cue-chains (tg/cid 0 0) :items 0 :effects 0 :params]}})

(defn- curve-after
  [domain points {:keys [channel] :as event}]
  (let [{:keys [chain effect-path params-path]} (curve-homes domain)
        path (conj params-path (keyword (str (name channel) "-curve-points")))
        state (cond-> (if (= :cue-chains domain) (tg/with-cue base-state [0 0] chain) (tg/with-fx base-state [0 0] chain))
                points (assoc-in path points))]
    (get-in (chain/handle (assoc event :domain domain :entity-key (if (= :cue-chains domain) (tg/cid 0 0) (tg/fid 0 0)) :effect-path effect-path :state state))
            (into [:state] path))))

(deftest curve-point-rules-test
  (let [three [[0.0 0.0] [0.5 0.5] [1.0 1.0]]
        five [[0.0 0.0] [0.25 0.25] [0.5 0.5] [0.75 0.75] [1.0 1.0]]]
    (doseq [domain [:effect-chains :cue-chains]
            [why points event expected]
            [["an added point goes in sorted by x" [[0.0 0.0] [1.0 1.0]]
              {:event/type :chain/add-curve-point :channel :r :x 0.5 :y 0.25} [[0.0 0.0] [0.5 0.25] [1.0 1.0]]]
             ["a channel with no points starts from the identity curve" nil
              {:event/type :chain/add-curve-point :channel :g :x 0.8 :y 0.4} [[0.0 0.0] [0.8 0.4] [1.0 1.0]]]
             ["a middle point moves in x and y" three
              {:event/type :chain/update-curve-point :channel :r :point-idx 1 :x 0.55 :y 0.4} [[0.0 0.0] [0.55 0.4] [1.0 1.0]]]
             ["the left corner moves only in y" three
              {:event/type :chain/update-curve-point :channel :r :point-idx 0 :x 0.2 :y 0.4} [[0.0 0.4] [0.5 0.5] [1.0 1.0]]]
             ["the right corner moves only in y" three
              {:event/type :chain/update-curve-point :channel :b :point-idx 2 :x 0.8 :y 0.6} [[0.0 0.0] [0.5 0.5] [1.0 0.6]]]
             ["a moved point is re-sorted by x" five
              {:event/type :chain/update-curve-point :channel :r :point-idx 1 :x 0.6 :y 0.25}
              [[0.0 0.0] [0.5 0.5] [0.6 0.25] [0.75 0.75] [1.0 1.0]]]
             ["a middle point is removed" five
              {:event/type :chain/remove-curve-point :channel :r :point-idx 2} [[0.0 0.0] [0.25 0.25] [0.75 0.75] [1.0 1.0]]]
             ["the left corner stays" three {:event/type :chain/remove-curve-point :channel :r :point-idx 0} three]
             ["the right corner stays" three {:event/type :chain/remove-curve-point :channel :r :point-idx 2} three]]]
      (testing (str domain ": " why)
        (is (= expected (curve-after domain points event)))))))

(deftest handle-update-spatial-params-center
  (testing "Updating center point spatial parameters"
    (let [param-map {:center {:x :x :y :y}}
          event {:event/type :chain/update-spatial-params
                 :domain :cue-chains
                 :entity-key (tg/cid 0 0)
                 :effect-path [0 :effects 0]
                 :point-id :center :x 0.5 :y -0.3
                 :param-map param-map
                 :state sample-state-with-spatial-effect}
          result (chain/handle event)]
      (is (= 0.5 (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects 0 :params :x))))
      (is (= -0.3 (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects 0 :params :y)))))))

(deftest handle-update-spatial-params-multiple-points
  (testing "Updating with multiple point mappings"
    (let [initial-state (tg/assoc-cue-in sample-state-with-spatial-effect [0 0] [:items 0 :effects 0 :params] {:x1 0.0 :y1 0.0 :x2 1.0 :y2 1.0})
          param-map {:p1 {:x :x1 :y :y1}
                     :p2 {:x :x2 :y :y2}}
          event1 {:event/type :chain/update-spatial-params
                  :domain :cue-chains
                  :entity-key (tg/cid 0 0)
                  :effect-path [0 :effects 0]
                  :point-id :p1 :x -0.5 :y 0.5
                  :param-map param-map
                  :state initial-state}
          result1 (chain/handle event1)
          event2 {:event/type :chain/update-spatial-params
                  :domain :cue-chains
                  :entity-key (tg/cid 0 0)
                  :effect-path [0 :effects 0]
                  :point-id :p2 :x 0.8 :y -0.8
                  :param-map param-map
                  :state (:state result1)}
          result2 (chain/handle event2)]
      (is (= -0.5 (get-in (:state result2) (tg/cue-path (:state result2) [0 0] :items 0 :effects 0 :params :x1))))
      (is (= 0.5 (get-in (:state result2) (tg/cue-path (:state result2) [0 0] :items 0 :effects 0 :params :y1))))
      (is (= 0.8 (get-in (:state result2) (tg/cue-path (:state result2) [0 0] :items 0 :effects 0 :params :x2))))
      (is (= -0.8 (get-in (:state result2) (tg/cue-path (:state result2) [0 0] :items 0 :effects 0 :params :y2)))))))

(deftest handle-update-spatial-params-unknown-point
  (testing "Updating unknown point ID does nothing"
    (let [param-map {:center {:x :x :y :y}}
          event {:event/type :chain/update-spatial-params
                 :domain :cue-chains
                 :entity-key (tg/cid 0 0)
                 :effect-path [0 :effects 0]
                 :point-id :nonexistent :x 0.5 :y -0.3
                 :param-map param-map
                 :state sample-state-with-spatial-effect}
          result (chain/handle event)]
      (is (= 0.0 (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects 0 :params :x))))
      (is (= 0.0 (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects 0 :params :y)))))))

(deftest handle-add-preset-to-empty-cell
  (testing "Adding preset to empty cell creates cell"
    (let [event {:event/type :cue-chain/add-preset
                 :col 0
                 :row 0
                 :item-id :circle
                 :state {:chains {:cue-chains {}}
                         :ui {:dialogs {:cue-chain-editor {:open? false}}}
                         :project {:dirty? false}}}
          result (cue-chain/handle event)
          items (get-in (:state result) (tg/cue-path (:state result) [0 0] :items))
          dispatch-result (when-let [dispatch-event (:dispatch result)]
                            (list-handlers/handle (assoc dispatch-event :state (:state result))))
          final-state (if dispatch-result (:state dispatch-result) (:state result))
          new-item-id (:id (first items))
          selected-ids (get-in final-state [:list-ui [:cue-chain 0 0] :selected-ids])]
      (is (= 1 (count items)))
      (is (= :circle (:preset-id (first items))))
      (is (history/derive-dirty (:state event) (:state result)))
      (is (= #{new-item-id} selected-ids)))))

(deftest handle-add-preset-to-existing-cell
  (testing "Adding preset to cell with content appends to list"
    (let [event {:event/type :cue-chain/add-preset
                 :col 0
                 :row 0
                 :item-id :wave
                 :state sample-state-with-item}
          result (cue-chain/handle event)
          items (get-in (:state result) (tg/cue-path (:state result) [0 0] :items))
          dispatch-result (when-let [dispatch-event (:dispatch result)]
                            (list-handlers/handle (assoc dispatch-event :state (:state result))))
          final-state (if dispatch-result (:state dispatch-result) (:state result))
          new-item-id (:id (second items))
          selected-ids (get-in final-state [:list-ui [:cue-chain 0 0] :selected-ids])]
      (is (= 2 (count items)))
      (is (= :circle (:preset-id (first items))))
      (is (= :wave (:preset-id (second items))))
      (is (= #{new-item-id} selected-ids)))))

(deftest add-effect-from-bank-reads-the-registry-test
  (let [scale (effects/get-effect :scale)
        state (tg/assoc-cue-in sample-state-with-item [0 0] [:items 0 :id] :circle)
        add (fn [event]
              (cue-chain/handle (merge {:event/type :cue-chain/add-effect-from-bank :col 0 :row 0 :owner-id :circle
                                        :state state}
                                       event)))]
    (try
      (effects/register-effect! (assoc-in scale [:parameters 0 :default] 7.0))
      (let [{:keys [state dispatch]} (add {:item-id :scale :item scale})
            [added & more] (get-in state (tg/cue-path state [0 0] :items 0 :effects))]
        (is (= :scale (:effect-id added)))
        (is (= {:x-scale 7.0 :y-scale 1.0 :uniform? false :smart? false} (:params added))
            "the definition registered when the click is handled, not one the event carries")
        (is (nil? more))
        (is (= {:event/type :list/select-item :component-id [:item-effects 0 0] :item-id (:id added) :mode :single}
               dispatch)))
      (finally
        (effects/register-effect! scale)))
    (is (= {:state state} (add {:item-id :no-such-effect})) "an id no effect has: nothing")))

(def ^:private with-effect
  (tg/assoc-cue-in sample-state-with-effect [0 0] [:items 0 :id] :circle))

(deftest handle-set-item-effects
  (testing "Setting item effects replaces the effects array"
    (let [new-effects [{:id (java.util.UUID/randomUUID) :effect-id :rotate :enabled? true :params {}}]
          event {:event/type :cue-chain/set-item-effects
                 :col 0 :row 0
                 :item-id :circle
                 :items new-effects
                 :state with-effect}
          result (cue-chain/handle event)]
      (is (= 1 (count (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects)))))
      (is (= :rotate (:effect-id (first (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects))))))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-set-item-effects-empty
  (testing "Setting empty effects array clears effects"
    (let [event {:event/type :cue-chain/set-item-effects
                 :col 0 :row 0
                 :item-id :circle
                 :items []
                 :state with-effect}
          result (cue-chain/handle event)]
      (is (empty? (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :effects))))
      (is (history/derive-dirty (:state event) (:state result))))))

(def ^:private with-items
  (tg/assoc-cue-in sample-state-with-item [0 0] [:items] [{:type :preset :id :circle :preset-id :circle :params {:size 100} :effects []}
             {:type :group :id :pair :name "Pair" :items [{:type :preset :id :star :preset-id :star :params {}}]}]))

(defn- set-item-target [state item-id target]
  (cue-chain/handle {:event/type :cue-chain/set-item-target :col 0 :row 0 :item-id item-id :target target :state state}))

(deftest set-item-target-test
  (testing "an item's own target, in normal form"
    (let [result (set-item-target with-items :circle :auto/left)]
      (is (= :auto/left (get-in (:state result) (tg/cue-path (:state result) [0 0] :items 0 :target))))
      (is (history/derive-dirty with-items (:state result)) "an edit")
      (is (= [:auto/left :auto/right] (get-in (:state (set-item-target with-items :circle [:auto/right :auto/left :auto/right])) (tg/cue-path (:state (set-item-target with-items :circle [:auto/right :auto/left :auto/right])) [0 0] :items 0 :target))))))
  (testing "a group and its child, each its own"
    (let [group (:state (set-item-target with-items :pair [:auto/left :auto/right]))
          child (:state (set-item-target group :star :graphics))]
      (is (= [:auto/left :auto/right] (get-in child (tg/cue-path child [0 0] :items 1 :target))))
      (is (= :graphics (get-in child (tg/cue-path child [0 0] :items 1 :items 0 :target))))))
  (testing "from a picker's choice (:fx/event)"
    (is (= :graphics (get-in (cue-chain/handle {:event/type :cue-chain/set-item-target :col 0 :row 0 :item-id :circle
                                                 :fx/event {:id :graphics :name "Graphics"} :state with-items})
                             [:state :chains :cue-chains (tg/cid 0 0) :items 0 :target]))))
  (testing "the item where it is when the choice is handled (follow-up R2): one made before a reorder sets its own item"
    (let [reordered (tg/update-cue-in with-items [0 0] [:items] (comp vec reverse))]
      (is (= [[:pair nil] [:circle :auto/right]]
             (map (juxt :id :target) (get-in (:state (set-item-target reordered :circle :auto/right)) (tg/cue-path (:state (set-item-target reordered :circle :auto/right)) [0 0] :items)))))))
  (testing "an item that isn't there, in another cue or none: nothing ({})"
    (is (= {} (set-item-target with-items :gone :auto/left)))
    (is (= {} (cue-chain/handle {:event/type :cue-chain/set-item-target :col 1 :row 0 :item-id :circle :target :auto/left
                                 :state with-items})))
    (is (= {} (cue-chain/handle {:event/type :cue-chain/set-item-target :state base-state})))))

(deftest inherit-removes-the-target-test
  (let [with-target (tg/assoc-cue-in with-items [0 0] [:items 0 :target] :auto/left)]
    (doseq [target [nil [] :inherit]]
      (let [item (get-in (:state (set-item-target with-target :circle target)) (tg/cue-path (:state (set-item-target with-target :circle target)) [0 0] :items 0))]
        (is (not (contains? item :target)) (str (pr-str target) ": no key, it inherits"))))
    (is (not (contains? (get-in (cue-chain/handle {:event/type :cue-chain/set-item-target :col 0 :row 0 :item-id :circle
                                                   :fx/event {:id :inherit :name "Inherit"} :state with-target})
                                [:state :chains :cue-chains (tg/cid 0 0) :items 0])
                        :target))
        "the picker's Inherit")))

(deftest set-cue-target-test
  (let [set-target #(cue-chain/handle (merge {:event/type :cue-chain/set-target :col 0 :row 0 :state sample-state-with-item} %))]
    (is (= :auto/right (get-in (:state (set-target {:target :auto/right})) (tg/cue-path (:state (set-target {:target :auto/right})) [0 0] :target))))
    (is (= [:graphics :auto/left] (get-in (:state (set-target {:target [:auto/left :graphics]})) (tg/cue-path (:state (set-target {:target [:auto/left :graphics]})) [0 0] :target))))
    (is (= :crowd (get-in (:state (set-target {:fx/event {:id :crowd}})) (tg/cue-path (:state (set-target {:fx/event {:id :crowd}})) [0 0] :target))) "from a picker")
    (let [cleared (set-target {:target nil :state (tg/assoc-cue-in sample-state-with-item [0 0] [:target] :auto/left)})]
      (is (not (contains? (get-in (:state cleared) (tg/cue-path (:state cleared) [0 0])) :target)) "nil: none, it inherits"))
    (is (= {:state sample-state-with-item} (set-target {:col 4})) "a cell with no cue: nothing")
    (is (= {:state base-state} (cue-chain/handle {:event/type :cue-chain/set-target :state base-state})))))

(deftest setting-a-target-removes-steps-test
  (let [stepping (tg/assoc-cue-in sample-state-with-item [0 0] [:target-steps]
                           {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 2.0})
        set-target #(get-in (cue-chain/handle (merge {:event/type :cue-chain/set-target :col 0 :row 0 :state stepping} %))
                            [:state :chains :cue-chains (tg/cid 0 0)])]
    (is (= :auto/right (:target (set-target {:target :auto/right}))))
    (is (not (contains? (set-target {:target :auto/right}) :target-steps)) "a target: the steps go")
    (let [inherit (set-target {:fx/event {:id :inherit :name "Inherit"}})]
      (is (not (contains? inherit :target-steps)) "Inherit too: the cue goes back to inheriting")
      (is (not (contains? inherit :target))))))

(def ^:private presets
  (tg/assoc-cue-in sample-state-with-item [0 0] [:items] [{:type :preset :id :circle :preset-id :circle :params {:radius 0.5 :red 1.0 :green 1.0 :blue 1.0} :effects []}
             {:type :preset :id :square :preset-id :square :params {:size 0.5 :red 1.0 :green 1.0 :blue 1.0} :effects []}
             {:type :group :id :pair :name "Pair" :items [{:type :preset :id :star :preset-id :star :params {:spikes 5}}]}]))

(defn- preset-edit
  [state type item-id & {:as more}]
  (cue-chain/handle (merge {:event/type type :col 0 :row 0 :item-id item-id :state state} more)))

(defn- params-of
  [state item-id]
  (let [items (get-in state (tg/cue-path state [0 0] :items))]
    (:params (some #(when (= item-id (:id %)) %) (tree-seq map? #(concat (:items %)) {:items items})))))

(deftest preset-edits-find-their-item-test
  (let [reordered (tg/update-cue-in presets [0 0] [:items] (fn [[c s p]] [s p c]))]
    (testing "a value, typed text and a colour, each on its item"
      (is (= 0.3 (:radius (params-of (:state (preset-edit presets :cue-chain/update-preset-param :circle :param-key :radius :fx/event 0.3)) :circle))))
      (is (= 0.25 (:radius (params-of (:state (preset-edit presets :cue-chain/update-preset-param-from-text :circle :param-key :radius
                                                           :min 0.1 :max 1.0 :is-int? false :text "0.25"))
                                      :circle))))
      (is (= {:red 0.0 :green 0.5 :blue 1.0}
             (select-keys (params-of (:state (preset-edit presets :cue-chain/update-preset-color :circle :color [0.0 0.5 1.0])) :circle)
                          [:red :green :blue]))))
    (testing "one in a group, and an :int parameter's number whole (follow-up N1)"
      (is (= 7 (:spikes (params-of (:state (preset-edit presets :cue-chain/update-preset-param :star :param-key :spikes :fx/event 6.7)) :star)))))
    (testing "made before a reorder, handled after it: its own item, where it is now; the others as they were"
      (doseq [[type more] [[:cue-chain/update-preset-param {:param-key :radius :fx/event 0.3}]
                           [:cue-chain/update-preset-param-from-text {:param-key :radius :min 0.1 :max 1.0 :is-int? false :text "0.3"}]
                           [:cue-chain/update-preset-color {:color [0.0 0.5 1.0]}]]]
        (let [after (:state (apply preset-edit reordered type :circle (mapcat identity more)))]
          (is (not= (params-of reordered :circle) (params-of after :circle)) (str type ": Circle, now last"))
          (is (= (params-of reordered :square) (params-of after :square)) (str type ": Square, now first, as it was"))
          (is (= (tg/update-cue-in reordered [0 0] [:items 2] dissoc :params)
                 (tg/update-cue-in after [0 0] [:items 2] dissoc :params))
              (str type ": nothing else")))))
    (testing "an item that is gone, another cue's, a group or none: nothing ({})"
      (let [deleted (tg/update-cue-in presets [0 0] [:items] (comp vec rest))]
        (doseq [[type more] [[:cue-chain/update-preset-param {:param-key :radius :fx/event 0.3}]
                             [:cue-chain/update-preset-param-from-text {:param-key :radius :min 0.1 :max 1.0 :is-int? false :text "0.3"}]
                             [:cue-chain/update-preset-color {:color [0.0 0.5 1.0]}]]]
          (is (= {} (apply preset-edit deleted type :circle (mapcat identity more))) (str type ": Circle deleted, Square in its place"))
          (is (= {} (apply preset-edit presets type :circle :col 1 (mapcat identity more))) (str type ": another cell"))
          (is (= {} (apply preset-edit presets type :pair (mapcat identity more))) (str type ": a group"))
          (is (= {} (apply preset-edit presets type nil (mapcat identity more))) (str type ": no item named")))))
    (testing "what changes nothing: nothing ({})"
      (is (= {} (preset-edit presets :cue-chain/update-preset-param :circle :param-key :radius :fx/event 0.5)) "the value it has")
      (is (= {} (preset-edit presets :cue-chain/update-preset-param-from-text :circle :param-key :radius
                             :min 0.1 :max 1.0 :is-int? false :text "abc"))
          "text that isn't a number")
      (is (= {} (preset-edit presets :cue-chain/update-preset-color :circle :fx/event (javafx.event.ActionEvent.)))
          "a colour edit with no colour"))
    (testing "through the pipeline: one undo step, Edit Preset"
      (let [s0 (history/mark-clean presets)
            after (:state (events/handle-event-pipeline {:event/type :cue-chain/update-preset-param :col 0 :row 0 :item-id :circle
                                                         :param-key :radius :fx/event 0.3 :state s0}))]
        (is (= 0.3 (:radius (params-of after :circle))))
        (is (= "Edit Preset" (history/undo-label (:history after))))))))

(def ^:private fx-a {:id :fx-a :effect-id :intensity :enabled? true :params {:amount 1.0}})
(def ^:private fx-b {:id :fx-b :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0 :uniform? false}})
(def ^:private fx-c {:id :fx-c :effect-id :intensity :enabled? true :params {:amount 0.5}})

(def ^:private with-item-effects
  (-> sample-state-with-item
      (tg/assoc-cue-in [0 0] [:items] [{:type :preset :id :circle :preset-id :circle :params {} :effects [fx-a fx-b]}
                 {:type :preset :id :square :preset-id :square :params {} :effects [fx-c]}
                 {:type :group :id :pair :name "Pair" :effects []
                  :items [{:type :preset :id :star :preset-id :star :params {} :effects []}]}])
      (history/mark-clean)))

(defn- effects-of
  [state item-id]
  (let [items (get-in state (tg/cue-path state [0 0] :items))]
    (some #(when (= item-id (:id %)) (mapv :id (:effects %))) (tree-seq map? #(concat (:items %)) {:items items}))))

(defn- item-effects-event
  [type item-id & {:as more}]
  (merge {:event/type type :component-id [:item-effects 0 0]
          :items-path {:domain :cue-chains :entity-key (tg/cid 0 0) :owner-id item-id}
          :on-change-event :cue-chain/set-item-effects
          :on-change-params {:col 0 :row 0 :item-id item-id}}
         more))

(deftest item-effects-find-their-item-test
  (let [reordered (tg/update-cue-in with-item-effects [0 0] [:items] (fn [[c s p]] [s p c]))
        set-effects (fn [state item-id items & {:as more}]
                      (cue-chain/handle (merge {:event/type :cue-chain/set-item-effects :col 0 :row 0 :item-id item-id
                                                :items items :state state}
                                               more)))
        add (fn [state owner-id & {:as more}]
              (cue-chain/handle (merge {:event/type :cue-chain/add-effect-from-bank :col 0 :row 0 :owner-id owner-id
                                        :item-id :rotation :state state}
                                       more)))]
    (testing "the list's change: the effects of its own item, a group's, an item's in a group"
      (is (= [:fx-b :fx-a] (effects-of (:state (set-effects with-item-effects :circle [fx-b fx-a])) :circle)))
      (is (= [:fx-c] (effects-of (:state (set-effects with-item-effects :pair [fx-c])) :pair)))
      (is (= [:fx-c] (effects-of (:state (set-effects with-item-effects :star [fx-c])) :star))))
    (testing "the bank's add: on its own item, the new effect selected"
      (let [{:keys [state dispatch]} (add with-item-effects :star)
            [added] (get-in state (tg/cue-path state [0 0] :items 2 :items 0 :effects))]
        (is (= :rotation (:effect-id added)))
        (is (= {:event/type :list/select-item :component-id [:item-effects 0 0] :item-id (:id added) :mode :single}
               dispatch))))
    (testing "made before a reorder, handled after it: its own item, where it is now; the others as they were"
      (let [changed (:state (set-effects reordered :circle [fx-b fx-a]))
            added (:state (add reordered :circle))]
        (is (= [:fx-b :fx-a] (effects-of changed :circle)) "Circle's, now last")
        (is (= [:fx-a :fx-b] (pop (effects-of added :circle))) "Circle's, and one more")
        (is (= :rotation (:effect-id (peek (get-in added (tg/cue-path added [0 0] :items 2 :effects))))))
        (doseq [s [changed added]]
          (is (= [:fx-c] (effects-of s :square)) "Square's, now first, as they were")
          (is (= [] (effects-of s :star))))))
    (testing "an item that is gone, another cue's or none: nothing ({})"
      (let [deleted (tg/update-cue-in with-item-effects [0 0] [:items] (comp vec rest))]
        (is (= {} (set-effects deleted :circle [fx-b fx-a])) "Circle deleted, Square in its place")
        (is (= {} (add deleted :circle)))
        (is (= {} (set-effects with-item-effects :circle [] :col 1)) "another cell")
        (is (= {} (add with-item-effects :circle :col 1)))
        (is (= {} (set-effects with-item-effects nil [])) "no item named")
        (is (= {} (add with-item-effects nil)))))
    (testing "through the pipeline, as the editor sends them, behind a reorder: one undo step each"
      (let [s0 (assoc-in reordered [:list-ui [:item-effects 0 0]] {:selected-ids #{:fx-a} :last-selected-id :fx-a})
            dropped (pipeline/run-event s0 (item-effects-event :list/perform-drop :circle :dragging-ids #{:fx-a} :target-id :fx-b
                                                :drop-position :after))
            deleted (pipeline/run-event s0 (item-effects-event :list/delete-selected :circle))
            added (pipeline/run-event s0 {:event/type :cue-chain/add-effect-from-bank :col 0 :row 0 :owner-id :circle :item-id :rotation})]
        (is (= [:fx-b :fx-a] (effects-of dropped :circle)))
        (is (= "Reorder Items" (history/undo-label (:history dropped))))
        (is (= [:fx-b] (effects-of deleted :circle)))
        (is (= "Delete Item(s)" (history/undo-label (:history deleted))))
        (is (= 3 (count (effects-of added :circle))))
        (is (= "Add Effect" (history/undo-label (:history added))))
        (doseq [s [dropped deleted added]]
          (is (= 1 (count (get-in s [:history :undo-stack]))) "one undo step")
          (is (= [:fx-c] (effects-of s :square)) "Square's as they were")))
      (testing "; for an item deleted since: nothing, and no undo step"
        (let [gone (-> reordered
                       (tg/update-cue-in [0 0] [:items] #(filterv (fn [i] (not= :circle (:id i))) %))
                       (assoc-in [:list-ui [:item-effects 0 0]] {:selected-ids #{:fx-a} :last-selected-id :fx-a}))]
          (doseq [event [(item-effects-event :list/perform-drop :circle :dragging-ids #{:fx-a} :target-id :fx-b
                                             :drop-position :after)
                         (item-effects-event :list/delete-selected :circle)
                         {:event/type :cue-chain/add-effect-from-bank :col 0 :row 0 :owner-id :circle :item-id :rotation}]]
            (is (= {} (events/handle-event-pipeline (assoc event :state gone :time 1000))) (str (:event/type event)))))))))

(defn- effect-of
  [state item-id effect-id]
  (let [items (get-in state (tg/cue-path state [0 0] :items))
        item (some #(when (= item-id (:id %)) %) (tree-seq map? #(concat (:items %)) {:items items}))]
    (some #(when (= effect-id (:id %)) %) (:effects item))))

(deftest item-effect-edits-find-their-effect-test
  (let [moved (-> with-item-effects
                  (tg/update-cue-in [0 0] [:items] (fn [[c s p]] [s p (update c :effects (comp vec reverse))]))
                  (history/mark-clean))
        now {:fx-a [:chains :cue-chains (tg/cid 0 0) :items 2 :effects 1]
             :fx-b [:chains :cue-chains (tg/cid 0 0) :items 2 :effects 0]}
        edit (fn [type effect-id rendered-at & {:as more}]
               (merge {:event/type type :domain :cue-chains :entity-key (tg/cid 0 0) :effect-path rendered-at
                       :effect-instance-id effect-id :owner-id :circle}
                      more))
        edits [(edit :chain/update-param :fx-a [0 :effects 0] :param-key :amount :value 0.4)
               (edit :chain/update-param-from-text :fx-a [0 :effects 0] :param-key :amount :min 0.0 :max 3.0
                     :is-int? false :text "0.4")
               (edit :keyframe/toggle-enabled :fx-a [0 :effects 0] :enabled? true)
               (edit :chain/set-clamp-after :fx-b [0 :effects 1] :value false)]]
    (testing "each lands on its own effect, where it is now, and on nothing else: one undo step"
      (doseq [event edits]
        (let [after (pipeline/run-event moved event)
              id (:effect-instance-id event)]
          (is (not= (effect-of moved :circle id) (effect-of after :circle id)) (str (:event/type event) ": its effect"))
          (is (= (:chains moved) (:chains (assoc-in after (now id) (get-in moved (now id)))))
              (str (:event/type event) ": nothing else (Square's C as it was)"))
          (is (= 1 (count (get-in after [:history :undo-stack]))) (str (:event/type event) ": one undo step"))
          (is (= (if (= :chain/set-clamp-after (:event/type event))
                   "Change Transform Clamping"
                   (history-handlers/format-event-description (:event/type event)))
                 (history/undo-label (:history after)))
              "labelled as before"))))
    (testing "its UI mode is kept under its id, so it stays with the effect (follow-up N15)"
      (is (= :numeric (get-in (pipeline/run-event moved (edit :chain/set-ui-mode :fx-a [0 :effects 0] :mode :numeric))
                              [:ui :dialogs :cue-chain-editor :ui-modes :fx-a]))))
    (testing "once its effect is gone, or its item, or another item is named: nothing ({})"
      (let [no-a (tg/update-cue-in moved [0 0] [:items 2 :effects] #(filterv (fn [e] (not= :fx-a (:id e))) %))
            no-circle (tg/update-cue-in moved [0 0] [:items] (comp vec butlast))
            a-edits (conj (pop edits) (edit :chain/set-ui-mode :fx-a [0 :effects 0] :mode :numeric))]
        (doseq [[s events why] [[no-a a-edits "A deleted, C where it was rendered"]
                                [no-circle edits "Circle deleted"]
                                [moved (map #(assoc % :owner-id :square) edits) "Square named"]]
                event events]
          (is (= {} (events/handle-event-pipeline (assoc event :state s :time 1000)))
              (str (:event/type event) ": " why)))))
    (testing "one that names no instance goes by its place, as before"
      (is (= 0.4 (get-in (pipeline/run-event moved {:event/type :chain/update-param :domain :cue-chains :entity-key (tg/cid 0 0)
                                     :effect-path [0 :effects 0] :param-key :amount :value 0.4})
                         [:chains :cue-chains (tg/cid 0 0) :items 0 :effects 0 :params :amount]))
          "Square's C, at that place"))))

(deftest list-editor-component-rendering-test
  (testing "list-editor component description can be constructed with context menu"
    (let [items [{:id (java.util.UUID/randomUUID) :preset-id :circle}
                 {:type :group :id (java.util.UUID/randomUUID) :name "Group" :items []}]
          desc {:fx/type list-view/list-editor
                :items items
                :component-id [:test-list 0 0]
                :get-context-menu (fn [_item]
                                    {:fx/type :context-menu
                                     :items [{:fx/type :menu-item :text "Action"}]})
                :get-group-context-menu (fn [_group]
                                          {:fx/type :context-menu
                                           :items [{:fx/type :menu-item :text "Group Action"}]})
                :header-label "TEST"}]
      (is (map? desc))
      (is (= list-view/list-editor (:fx/type desc))))))

(deftest set-name-clears-the-editor-name-flag-test
  (let [s0 {:ui {:dialogs {:cue-chain-editor {:editing-name? true}}}}
        s1 (:state (cue-chain/handle {:event/type :cue-chain/set-name
                                      :col 0 :row 0 :name "Intro"
                                      :state s0}))]
    (is (= "Intro" (get-in s1 (tg/cue-path s1 [0 0] :name))))
    (is (false? (get-in s1 [:ui :dialogs :cue-chain-editor :editing-name?])))))

(deftest update-preset-text-test
  (let [texts (tg/assoc-cue-in sample-state-with-item [0 0] [:items] [{:type :preset :id :words :preset-id :text :params {:text "LASER"} :effects []}])
        edit #(preset-edit texts :cue-chain/update-preset-param :words :param-key :text :value %)]
    (is (= "DROP" (:text (params-of (:state (edit "DROP")) :words))))
    (is (= "café" (:text (params-of (:state (edit "café")) :words))) "stored as typed: the font folds it only to draw it")
    (is (= 64 (count (:text (params-of (:state (edit (apply str (repeat 100 "W")))) :words)))) "at most 64")
    (is (history/derive-dirty texts (:state (edit "DROP"))))
    (is (= "Edit Preset" (history-handlers/format-event-description :cue-chain/update-preset-param)))
    (doseq [bad [42 nil :x]]
      (is (= {} (edit bad)) (pr-str bad)))
    (is (= {} (edit "LASER")) "the same text: nothing")))

(defn- stm-speed-of [result] (get-in result [:state :chains :cue-chains (tg/cid 0 0) :speed] ::none))

(defn- stm-set-speed [event & [state]]
  (cue-chain/handle (merge {:event/type :cue-chain/set-speed :col 0 :row 0 :state (or state sample-state-with-item)} event)))

(deftest set-speed-clamps-and-reads-finite-test
  (doseq [[event expected] [[{:value 1.5} 1.5] [{:value 9} 4.0] [{:value 0.1} 0.25] [{:value -3.0} 0.25]
                            [{:text "2"} 2.0] [{:text " 0.5 "} 0.5] [{:fx/event 3.0} 3.0]]]
    (is (== expected (stm-speed-of (stm-set-speed event))) (pr-str event)))
  (doseq [bad [{:value ##NaN} {:value ##Inf} {:text "fast"} {:value "2"} {:value {:type :sine}} {}]]
    (is (= {} (stm-set-speed bad)) (pr-str bad)))
  (is (= ::none (stm-speed-of (stm-set-speed {:value 1.0} (tg/assoc-cue-in sample-state-with-item [0 0] [:speed] 2.0))))
      "1: no Speed, as a cue without one")
  (is (= {} (stm-set-speed {:value 2.0 :col 5})) "a cell with no cue: nothing")
  (testing "a knob"
    (let [on (stm-speed-of (stm-set-speed {:knob-toggle? true :fx/event true}))]
      (is (= {:type :midi :active? true :min 0.25 :max 4.0} (select-keys on [:type :active? :min :max])))
      (let [knobbed (tg/assoc-cue-in sample-state-with-item [0 0] [:speed] on)]
        (is (= 22 (:cc (stm-speed-of (stm-set-speed {:mod-param-key :cc :fx/event 22} knobbed)))))
        (is (= :macro (:type (stm-speed-of (stm-set-speed {:mod-type :macro} knobbed)))))
        (is (= {} (stm-set-speed {:mod-type :sine} knobbed)) "only a MIDI CC, OSC or Fader")
        (is (== 2.125 (stm-speed-of (stm-set-speed {:knob-toggle? true :fx/event false} knobbed)))
            "off: its static value, the middle of 0.25..4")))))

(deftest apply-look-test
  (let [id (random-uuid)
        state (tg/with-cue base-state [0 0]
                {:items [{:type :preset :id id :preset-id :abstract :effects []
                          :params (assoc (presets/get-default-params :abstract) :red 1.0 :green 0.0 :blue 0.0 :size 0.9)}]})
        look (fn [state look-id item-id]
               (cue-chain/handle {:event/type :cue-chain/apply-look :col 0 :row 0 :item-id item-id :look-id look-id :state state}))
        starred (:state (look state :star id))]
    (is (= (assoc (presets/look-params :abstract :star) :red 1.0 :green 0.0 :blue 0.0)
           (get-in starred (tg/cue-path starred [0 0] :items 0 :params)))
        "the look's params over the item's, which keeps its colour")
    (testing "nothing for the look it has, a look there isn't, or an item that's gone"
      (is (= {} (look starred :star id)))
      (is (= {} (look state :nope id)))
      (is (= {} (look state :star (random-uuid)))))))
