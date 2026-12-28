(ns laser-show.events.keyframe-handlers-test
  "Unit tests for keyframe modulator event handlers.
   
   Tests the keyframe modulator operations for effect chains.
   These handlers follow the re-frame pattern: pure functions that receive
   state as part of the event map and return effect maps with :state key."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as kf]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.events.handlers.keyframe :as keyframe]
            [laser-show.common.util :as u]
            [laser-show.test-support.grid :as tg])
  (:import [javafx.event ActionEvent]))

(def sample-effect
  "A typical effect instance with params."
  {:id #uuid "11111111-1111-1111-1111-111111111111"
   :effect-id :translate
   :enabled? true
   :params {:x 0.5 :y 0.3 :z 0.0}})

(def sample-effect-with-keyframes
  "An effect with an existing keyframe modulator."
  {:id #uuid "22222222-2222-2222-2222-222222222222"
   :effect-id :scale
   :enabled? true
   :params {:x 1.0 :y 1.0}
   :keyframe-modulator {:enabled? true
                        :period 4.0
                        :time-unit :beats
                        :loop-mode :loop
                        :keyframes [{:position 0.0 :params {:x 0.5 :y 0.5}}
                                    {:position 0.5 :params {:x 1.5 :y 1.5}}
                                    {:position 1.0 :params {:x 0.5 :y 0.5}}]}})

(defn make-test-state
  "Create a test state with effects at [0 0] cell."
  [effects]
  (tg/placed {:chains {:effect-chains {[0 0] {:items effects}}}
   :ui {:dialogs {:effect-chain-editor {:open? false}}}
   :project {:dirty? false}}))

(def sample-config
  "Chain config for effect-chains at [0 0]."
  (chain-paths/chain-config :effect-chains (tg/fid 0 0)))

(def ^:private selections-path
  [:ui :dialogs :effect-chain-editor :selected-keyframes])

(defn- with-selected
  [state idx]
  (assoc-in state (conj selections-path (:id sample-effect-with-keyframes)) idx))

(defn- selected-of
  [state]
  (get-in state (conj selections-path (:id sample-effect-with-keyframes))))

(deftest clamp-position-test
  (testing "Clamps position to valid range"
    (let [clamp-position #'keyframe/clamp-position]
      (is (= 0.5 (clamp-position 0.5)) "Value in range stays unchanged")
      (is (= 0.0 (clamp-position -0.5)) "Negative value clamps to 0.0")
      (is (= 1.0 (clamp-position 1.5)) "Value > 1.0 clamps to 1.0")
      (is (= 0.0 (clamp-position 0.0)) "Edge case: exactly 0.0")
      (is (= 1.0 (clamp-position 1.0)) "Edge case: exactly 1.0"))))

(deftest handle-toggle-enabled-test
  (testing "Enabling creates new keyframe modulator when none exists"
    (let [state (make-test-state [sample-effect])
          result (keyframe/handle-toggle-enabled state sample-config [0] true)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))]
      (is (some? kf-mod) "Keyframe modulator should be created")
      (is (true? (:enabled? kf-mod)) "Should be enabled")
      (is (= 4.0 (:period kf-mod)) "Should have default period")
      (is (= :beats (:time-unit kf-mod)) "Should have default time-unit")
      (is (= :loop (:loop-mode kf-mod)) "Should have default loop-mode")
      (is (= 2 (count (:keyframes kf-mod))) "Should have 2 default keyframes")
      (is (= 0.0 (-> kf-mod :keyframes first :position)) "First keyframe at 0.0")
      (is (= 1.0 (-> kf-mod :keyframes second :position)) "Second keyframe at 1.0")
      (is (= {:x 0.5 :y 0.3 :z 0.0} (-> kf-mod :keyframes first :params)) 
          "Keyframes should use effect's current params")))
  
  (testing "a flag stays what it is: false isn't made 0.0, which a checkbox shows as on"
    (let [state (make-test-state [(assoc sample-effect :effect-id :scale :params {:x-scale 1.5 :uniform? false :smart? true})])
          result (keyframe/handle-toggle-enabled state sample-config [0] true)]
      (is (= {:x-scale 1.5 :uniform? false :smart? true}
             (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator :keyframes 0 :params))))))

  (testing "Enabling existing modulator just sets enabled? flag"
    (let [state (make-test-state [sample-effect-with-keyframes])
          disabled-state (tg/assoc-fx-in state [0 0] [:items 0 :keyframe-modulator :enabled?] false)
          result (keyframe/handle-toggle-enabled disabled-state sample-config [0] true)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))]
      (is (true? (:enabled? kf-mod)) "Should be enabled")
      (is (= 3 (count (:keyframes kf-mod))) "Should preserve existing keyframes")))
  
  (testing "Disabling sets enabled? to false"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-toggle-enabled state sample-config [0] false)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))]
      (is (false? (:enabled? kf-mod)) "Should be disabled")
      (is (= 3 (count (:keyframes kf-mod))) "Should preserve keyframes")))
  
  (testing "Marks project dirty"
    (let [state (make-test-state [sample-effect])
          result (keyframe/handle-toggle-enabled state sample-config [0] true)]
      (is (history/derive-dirty state result) "Project should be marked dirty"))))

(deftest handle-update-setting-test
  (testing "Updates a single setting"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-update-setting state sample-config [0] :period 16.0)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))]
      (is (= 16.0 (:period kf-mod)))
      (is (= :beats (:time-unit kf-mod)) "Other settings should be preserved"))))

(deftest handle-update-setting-refuses-bad-values-test
  (let [state (make-test-state [sample-effect-with-keyframes])
        km-of #(get-in % (tg/fx-path % [0 0] :items 0 :keyframe-modulator))]
    (is (= 2.5 (:repeats (km-of (keyframe/handle-update-setting state sample-config [0] :repeats 2.5)))))
    (is (= 64.0 (:repeats (km-of (keyframe/handle-update-setting state sample-config [0] :repeats 64.0)))))
    (doseq [[k bad] [[:repeats 0.0] [:repeats -1.0] [:repeats ##NaN] [:repeats ##Inf] [:repeats "2"]
                     [:scroll ##NaN] [:scroll "1"] [:period 0.0] [:time-unit :ms]]]
      (is (identical? state (keyframe/handle-update-setting state sample-config [0] k bad)) (pr-str k bad)))
    (is (= :back (:moves (km-of (keyframe/handle-update-setting state sample-config [0] :moves :back))))
        "a setting default-config doesn't hold is stored as given")))

(deftest driver-edge-and-normalize-are-stored-test
  (doseq [[event-type setting values] [[:keyframe/set-driver :driver [:point-index :pos-x :pos-y :radial :time]]
                                       [:keyframe/set-edge-behavior :edge-behavior [:wrap :clamp]]
                                       [:keyframe/set-normalize :normalize? [false true]]]
          value values
          :let [state (make-test-state [sample-effect-with-keyframes])
                result (keyframe/handle {:event/type event-type :domain :effect-chains :entity-key (tg/fid 0 0)
                                         :effect-path [0] :fx/event value :state state})]]
    (is (= {:state (tg/assoc-fx-in state [0 0] [:items 0 :keyframe-modulator setting] value)} result)
        (str (name setting) " " value ": that setting, and nothing else"))))

(deftest handle-select-keyframe-test
  (testing "Selects a keyframe by index"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-select-keyframe state sample-config [0] 2)]
      (is (= 2 (selected-of result)))
      (is (identical? (:chains state) (:chains result)) "the show stays as it was")
      (is (false? (history/derive-dirty state result)))))

  (testing "An index that is no keyframe's selects nothing new"
    (let [state (with-selected (make-test-state [sample-effect-with-keyframes]) 1)]
      (doseq [idx [-1 3 nil 1.0]]
        (is (identical? state (keyframe/handle-select-keyframe state sample-config [0] idx)) (pr-str idx))))))

(deftest handle-add-keyframe-test
  (testing "Adds keyframe at specified position"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-add-keyframe state sample-config [0] 0.25 nil)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          keyframes (:keyframes kf-mod)]
      (is (= 4 (count keyframes)) "Should have 4 keyframes now")
      (is (= [0.0 0.25 0.5 1.0] (mapv :position keyframes)))))
  
  (testing "Adds keyframe with provided params"
    (let [state (make-test-state [sample-effect-with-keyframes])
          custom-params {:x 2.0 :y 3.0}
          result (keyframe/handle-add-keyframe state sample-config [0] 0.75 custom-params)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          new-kf (u/seek #(= 0.75 (:position %)) (:keyframes kf-mod))]
      (is (= custom-params (:params new-kf)))))
  
  (testing "Clamps position to valid range"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-add-keyframe state sample-config [0] 1.5 nil)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          positions (mapv :position (:keyframes kf-mod))]
      (is (every? #(<= 0.0 % 1.0) positions) "All positions should be in valid range")))
  
  (testing "Selects newly added keyframe"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-add-keyframe state sample-config [0] 0.25 nil)]
      (is (= 1 (selected-of result))))))

(deftest handle-move-keyframe-test
  (testing "Moves keyframe to new position"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-move-keyframe state sample-config [0] 1 0.75)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          positions (mapv :position (:keyframes kf-mod))]
      (is (= [0.0 0.75 1.0] positions))))
  
  (testing "Re-sorts keyframes after move"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-move-keyframe state sample-config [0] 0 0.9)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          positions (mapv :position (:keyframes kf-mod))]
      (is (= [0.5 0.9 1.0] positions))))
  
  (testing "The moved keyframe is the selected one"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-move-keyframe state sample-config [0] 0 0.9)]
      (is (= 1 (selected-of result)))))
  
  (testing "Clamps position to valid range"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-move-keyframe state sample-config [0] 1 -0.5)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          positions (mapv :position (:keyframes kf-mod))]
      (is (every? #(<= 0.0 % 1.0) positions))))
  
  (testing "Returns state unchanged for invalid keyframe index"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-move-keyframe state sample-config [0] 10 0.5)]
      (is (= state result)))))

(deftest handle-delete-keyframe-test
  (testing "Deletes keyframe at index"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-delete-keyframe state sample-config [0] 1)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          keyframes (:keyframes kf-mod)]
      (is (= 2 (count keyframes)))
      (is (= [0.0 1.0] (mapv :position keyframes)))))
  
  (testing "Cannot delete if only one keyframe remains"
    (let [one-kf-effect (assoc-in sample-effect-with-keyframes 
                                  [:keyframe-modulator :keyframes]
                                  [{:position 0.5 :params {:x 1.0 :y 1.0}}])
          state (make-test-state [one-kf-effect])
          result (keyframe/handle-delete-keyframe state sample-config [0] 0)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))]
      (is (= 1 (count (:keyframes kf-mod))) "Should still have 1 keyframe")))
  
  (testing "The selection after a delete"
    (doseq [[selected deleted expected why] [[2 0 1 "one before it: the same keyframe, one place down"]
                                             [0 2 0 "one after it: where it was"]
                                             [2 2 1 "the last, selected: the new last"]
                                             [1 1 0 "the middle, selected: the one before"]
                                             [0 0 0 "the first, selected: the new first"]
                                             [nil 0 0 "none picked yet: the first"]
                                             [9 0 1 "a selection past the end: the last"]]]
      (let [state (with-selected (make-test-state [sample-effect-with-keyframes]) selected)
            result (keyframe/handle-delete-keyframe state sample-config [0] deleted)]
        (is (= expected (selected-of result)) why))))
  
  (testing "Returns state unchanged for invalid index"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-delete-keyframe state sample-config [0] -1)]
      (is (= state result)))))

(deftest handle-update-keyframe-param-test
  (testing "Updates a single parameter in keyframe"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-update-keyframe-param state sample-config [0] 0 :x 0.8)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          first-kf (first (:keyframes kf-mod))]
      (is (= 0.8 (get-in first-kf [:params :x])))
      (is (= 0.5 (get-in first-kf [:params :y])) "Other params should be preserved")))
  
  (testing "Returns state unchanged for invalid index"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-update-keyframe-param state sample-config [0] 10 :x 0.8)]
      (is (= state result)))))

(def keyframed-intensity
  "An Intensity whose keyframes set its :amount (a :float, 0 to 3), and a
   :look its definition doesn't have."
  {:id #uuid "44444444-4444-4444-4444-444444444444"
   :effect-id :intensity
   :enabled? true
   :params {:amount 1.0}
   :keyframe-modulator {:enabled? true
                        :keyframes [{:position 0.0 :params {:amount 0.3 :look :soft}}
                                    {:position 1.0 :params {:amount 0.9 :look :soft}}]}})

(deftest update-param-commits-only-numbers-to-numeric-params-test
  (let [state (make-test-state [keyframed-intensity sample-effect-with-keyframes])
        edit (fn [event]
               (keyframe/handle (merge {:event/type :keyframe/update-param :domain :effect-chains :entity-key (tg/fid 0 0)
                                        :effect-path [0] :keyframe-idx 1 :param-key :amount :state state}
                                       event)))
        frames (fn [result effect-idx]
                 (mapv :params (get-in (:state result) (tg/fx-path (:state result) [0 0] :items effect-idx :keyframe-modulator :keyframes))))
        amounts #(mapv :amount (frames % 0))
        typed {:min 0.0 :max 3.0 :is-int? false}]
    (testing "a field's typed text (read on the FX thread): a number in the addressed keyframe, clamped"
      (is (= [0.3 0.42] (amounts (edit (assoc typed :text "0.42")))))
      (is (= [0.3 3.0] (amounts (edit (assoc typed :text "12")))))
      (is (= [0.3 0.0] (amounts (edit (assoc typed :text "-1")))))
      (is (= [0.3 2] (amounts (edit (assoc typed :text "1.7" :is-int? true)))) "a whole number for an :int")
      (is (= 1.0 (get-in (edit (assoc typed :text "0.42")) [:state :chains :effect-chains (tg/fid 0 0) :items 0 :params :amount]))
          "the effect's own value stays"))
    (testing "text that isn't a finite number commits nothing"
      (doseq [text ["abc" "" "NaN" "Infinity" nil]]
        (is (= {} (edit (assoc typed :text text))) (pr-str text))))
    (testing "a slider's number still commits, zero too"
      (is (= [0.3 0.6] (amounts (edit {:fx/event 0.6}))))
      (is (= [0.3 0.0] (amounts (edit {:value 0.0})))))
    (testing "an ActionEvent or another non-number never lands in a numeric parameter"
      (doseq [payload [(ActionEvent.) ##NaN ##Inf "0.4" :fast nil]]
        (is (= {} (edit {:fx/event payload})) (str ":fx/event " (pr-str payload)))
        (is (= {} (edit {:value payload})) (str ":value " (pr-str payload)))))
    (testing "a parameter its definition doesn't have keeps the kind of value its keyframe holds"
      (is (= [:soft :hard] (mapv :look (frames (edit {:param-key :look :fx/event :hard}) 0))))
      (is (= {} (edit {:param-key :look :fx/event (ActionEvent.)})) "but never an ActionEvent")
      (is (= [0.8 1.5 0.5] (mapv :x (frames (edit {:effect-path [1] :keyframe-idx 0 :param-key :x :value 0.8}) 1)))
          "a number where the keyframe holds one")
      (is (= {} (edit {:effect-path [1] :keyframe-idx 0 :param-key :x :value :fast}))))))

(def ^:private panel-frames
  [{:position 0.0 :params {:amount 0.2} :interpolation :linear}
   {:position 0.5 :params {:amount 0.5} :interpolation :step}
   {:position 1.0 :params {:amount 0.9} :interpolation :exp-decay}])

(def ^:private panel-effect
  {:id #uuid "88888888-8888-8888-8888-888888888888" :effect-id :intensity :enabled? true :params {:amount 1.0}
   :keyframe-modulator {:enabled? true :driver :time :period 4.0 :keyframes panel-frames}})

(def ^:private panel-targets
  [[{:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]}
    [:chains :effect-chains (tg/fid 0 0) :items 0 :keyframe-modulator :keyframes]]
   [{:domain :cue-chains :entity-key (tg/cid 2 1) :effect-path [0 :effects 0]}
    [:chains :cue-chains (tg/cid 2 1) :items 0 :effects 0 :keyframe-modulator :keyframes]]])

(defn- panel-state
  []
  (-> (domains/build-initial-state)
      (tg/with-fx [0 0] {:active? false :items [panel-effect]})
      (tg/with-cue [2 1] {:name "Cue" :items [{:id #uuid "99999999-9999-9999-9999-999999999999" :type :preset
                                      :preset-id :circle :enabled? true :params {} :effects [panel-effect]}]})
      history/mark-clean))

(defn- pipeline
  [state event]
  (let [effects (events/handle-event-pipeline (assoc event :state state))]
    [effects (or (:state effects) state)]))

(deftest reset-params-sets-the-addressed-keyframe-in-one-step-test
  (doseq [[address frames-path] panel-targets
          :let [before (panel-state)
                reset (fn [idx] (second (pipeline before (merge {:event/type :keyframe/reset-params :keyframe-idx idx
                                                                 :defaults-map {:amount 0.25 :other 0.5}}
                                                                address))))
                after (reset 1)
                params-path (into (vec frames-path) [1 :params])]]
    (testing (str "the effect in " (:domain address))
      (is (= (update-in before params-path merge {:amount 0.25 :other 0.5})
             (assoc before :chains (:chains after)))
          "its params, no other keyframe's and not the base's")
      (is (= 1 (count (get-in after [:history :undo-stack]))))
      (is (= (:chains before) (:chains (reset 9))) "no such keyframe: nothing"))))

(deftest keyframe-control-payloads-update-only-the-addressed-leaf-test
  (let [value {:event/type :keyframe/update-param :keyframe-idx 1 :param-key :amount :value :fx/event :fx/event 0.6}
        interp {:event/type :keyframe/set-interpolation :keyframe-idx 1 :interpolation :fx/event :fx/event :exp-grow}]
    (doseq [[address frames-path] panel-targets
            :let [before (panel-state)
                  undo-depth #(count (get-in % [:history :undo-stack]))
                  edit (fn [state event] (pipeline state (merge event address)))]]
      (testing (str "the effect in " (:domain address))
        (testing "an accepted edit: one leaf, one undo step"
          (doseq [[event leaf expected] [[value [:params :amount] 0.6]
                                         [(assoc value :fx/event 0.0) [:params :amount] 0.0]
                                         [interp [:interpolation] :exp-grow]]
                  :let [[effects after] (edit before event)]]
            (is (= (assoc-in (:chains before) (into (vec (rest frames-path)) (cons 1 leaf)) expected)
                   (:chains after))
                (pr-str event))
            (is (= 1 (undo-depth after)) (pr-str event))
            (is (true? (get-in after [:project :dirty?])) (pr-str event))
            (is (nil? (:dispatch effects)) "no follow-up event")
            (is (= (:chains before) (:chains (second (pipeline after {:event/type :edit/undo}))))
                (str "Undo takes back " (pr-str event)))))
        (testing "each of the five modes"
          (let [states (reductions (fn [state mode] (second (edit state (assoc interp :fx/event mode))))
                                   before [:linear :exp-decay :exp-grow :ease-in-out :step])]
            (is (= [:step :linear :exp-decay :exp-grow :ease-in-out :step]
                   (map #(get-in % (conj frames-path 1 :interpolation)) states)))
            (is (= [0 1 2 3 4 5] (map undo-depth states)))
            (is (= (mapv :params panel-frames) (mapv :params (get-in (last states) frames-path))) "params stay")))
        (testing "nothing changes, and Undo and Redo stay, for"
          (let [[_ with-redo] (edit before value)
                [_ with-redo] (pipeline with-redo {:event/type :edit/undo})
                frame-1 {:keyframe-idx 1}]
            (is (= [0 1] [(undo-depth with-redo) (count (get-in with-redo [:history :redo-stack]))]))
            (doseq [[what event] (concat
                                  [["an unknown mode" (assoc interp :fx/event :unknown)]
                                   ["no mode" (assoc interp :fx/event nil)]
                                   ["a mode that isn't a keyword" (assoc interp :fx/event "linear")]
                                   ["the mode it has" (assoc interp :fx/event :step)]
                                   ["the amount it has" (assoc value :fx/event 0.5)]
                                   ["no amount" (assoc value :fx/event nil)]]
                                  (for [event [value interp]
                                        [what index] [["index -1" (assoc frame-1 :keyframe-idx -1)]
                                                      ["no index" (dissoc frame-1 :keyframe-idx)]
                                                      ["index 3 of three frames" (assoc frame-1 :keyframe-idx 3)]
                                                      ["index 1.0" (assoc frame-1 :keyframe-idx 1.0)]]]
                                    [(str what ", " (name (:event/type event)))
                                     (merge (dissoc event :keyframe-idx) index)])
                                  (for [event [value interp]
                                        [what target] [["no effect there" {:effect-path [5]}]
                                                       ["no such cell" {:entity-key [7 7]}]]]
                                    [(str what ", " (name (:event/type event))) (merge event target)]))
                    :let [[effects after] (pipeline with-redo (merge address event))]]
              (testing what
                (is (nil? (:state effects)) "no commit")
                (is (identical? with-redo after))))))))))

(defn- selected-in
  [state domain effect-id]
  (get-in state (conj (:ui-path (chain-paths/chain-config domain nil)) :selected-keyframes effect-id)))

(deftest which-keyframe-is-selected-is-no-part-of-the-show-test
  (let [effect-id (:id panel-effect)
        fx-address (assoc (first (first panel-targets)) :effect-instance-id effect-id)
        cue-address (assoc (first (second panel-targets)) :effect-instance-id effect-id
                           :owner-id #uuid "99999999-9999-9999-9999-999999999999")
        run (fn [state event] (second (pipeline state event)))
        select (fn [state address idx] (run state (merge address {:event/type :keyframe/select :keyframe-idx idx})))
        undo-depth #(count (get-in % [:history :undo-stack]))
        clean (panel-state)]
    (testing "a pick: no change to the show, no undo step, not unsaved, not in the file"
      (let [picked (select clean fx-address 2)]
        (is (= 2 (selected-in picked :effect-chains effect-id)))
        (is (identical? (:chains clean) (:chains picked)))
        (is (= [0 false] [(undo-depth picked) (get-in picked [:project :dirty?])]))
        (is (= (persistent/project-files clean) (persistent/project-files picked)))))
    (testing "two editors, each its own effect's"
      (let [both (-> clean (select fx-address 2) (select cue-address 1))]
        (is (= 2 (selected-in both :effect-chains effect-id)))
        (is (= 1 (selected-in both :cue-chains effect-id)) "though a copy holds the same id")))
    (testing "Undo and Redo of an added keyframe: each state's own pick"
      (let [added (run clean (merge fx-address {:event/type :keyframe/add :position 0.75}))
            undone (run added {:event/type :edit/undo})
            redone (run undone {:event/type :edit/redo})]
        (is (= [2 nil 2] (mapv #(get-in % (conj selections-path effect-id)) [added undone redone])))
        (is (= (:chains clean) (:chains undone)))
        (is (= (:chains added) (:chains redone)))))
    (testing "a pasted copy starts at its first keyframe; the original keeps its pick"
      (let [pasted (-> (select clean fx-address 2)
                       (run {:event/type :effects/copy-cell :col 0 :row 0})
                       (run {:event/type :effects/paste-cell :col 1 :row 0}))
            copy (first (:items (grid/chain-at pasted :effects [1 0])))]
        (is (= (:keyframe-modulator panel-effect) (:keyframe-modulator copy)))
        (is (not= effect-id (:id copy)))
        (is (= {effect-id 2} (get-in pasted selections-path)))))
    (testing "New and Open start without"
      (let [picked (select clean fx-address 2)
            files (persistent/project-files picked)]
        (doseq [[what after] [["New" (run picked {:event/type :file/new-project})]
                              ["Open" (persistent/apply-loaded-project picked files "/x.zip")]]]
          (is (nil? (get-in after selections-path)) what))))
    (testing "a pick for an effect that is gone changes nothing"
      (is (identical? clean (select clean (assoc fx-address :effect-instance-id (random-uuid)) 1))))))

(deftest undo-and-redo-select-what-was-selected-test
  (let [id (:id panel-effect)
        other-id #uuid "88888888-8888-8888-8888-000000000002"
        address (assoc (first (first panel-targets)) :effect-instance-id id)
        other (assoc address :effect-path [1] :effect-instance-id other-id)
        run (fn [state event] (second (pipeline state event)))
        press (random-uuid)
        tagged #(assoc % :history/gesture-id press)
        select (fn [idx] (assoc address :event/type :keyframe/select :keyframe-idx idx))
        undo {:event/type :edit/undo}
        redo {:event/type :edit/redo}
        start (-> (panel-state)
                  (tg/with-fx [0 0] {:active? false :items [panel-effect (assoc panel-effect :id other-id)]})
                  history/mark-clean)
        picked (fn [state effect-id]
                 (let [kfs (:keyframes (:keyframe-modulator (first (filter #(= effect-id (:id %))
                                                                           (:items (grid/chain-at state :effects [0 0]))))))]
                   (get-in kfs [(kf/selected-index kfs (get-in state (conj selections-path effect-id))) :position])))
        drag-first [(tagged {:event/type :history/begin-transaction :label "Canvas Edit"})
                    (tagged (select 0))
                    (tagged (assoc address :event/type :keyframe/move :keyframe (first panel-frames) :new-position 0.75))
                    (tagged {:event/type :history/commit-transaction})]
        delete-first (assoc address :event/type :keyframe/delete :keyframe-idx 0)]
    (doseq [[what edits edited undone] [["the 0 % one dragged to 75 %" drag-first 0.75 0.0]
                                        ["the 0 % one dragged, 100 % selected until its press" (into [(select 2)] drag-first) 0.75 0.0]
                                        ["0 % deleted, 100 % selected" [(select 2) delete-first] 1.0 1.0]
                                        ["one added at 25 %, 50 % selected"
                                         [(select 1) (assoc address :event/type :keyframe/add :position 0.25)] 0.25 0.5]]]
      (testing what
        (let [states (reductions run (reduce run start edits) [undo redo undo])]
          (is (= [edited undone edited undone] (mapv #(picked % id) states)))
          (is (= [1 0 1 0] (mapv #(count (get-in % [:history :undo-stack])) states)))
          (is (= [true false true false] (mapv #(get-in % [:project :dirty?]) states))))))
    (testing "an aborted drag selects what was selected at its press"
      (let [aborted (-> (reduce run start (pop drag-first))
                        (run (tagged {:event/type :history/abort-transaction})))]
        (is (= 0.0 (picked aborted id)))))
    (testing "a pick on another effect after the edit stays"
      (let [states (reductions run (reduce run start [(select 2) delete-first
                                                      (assoc other :event/type :keyframe/select :keyframe-idx 1)])
                               [undo redo])]
        (is (= [1.0 1.0 1.0] (mapv #(picked % id) states)))
        (is (= [0.5 0.5 0.5] (mapv #(picked % other-id) states)))))
    (testing "an undo of something unrelated moves no pick"
      (doseq [[what edit] [["another effect's keyframe" (assoc other :event/type :keyframe/add :position 0.25)]
                           ["the effect's own Period" (assoc address :event/type :keyframe/update-setting
                                                             :setting-key :period :fx/event 8.0)]]]
        (let [states (reductions run (reduce run start [(select 1) edit (select 2)]) [undo redo])]
          (is (= 1 (count (get-in (first states) [:history :undo-stack]))) what)
          (is (= [1.0 1.0 1.0] (mapv #(picked % id) states)) what))))))

(deftest undo-in-a-timeline-selects-what-was-selected-test
  (let [show #uuid "77777777-7777-7777-7777-000000000001"
        clip #uuid "77777777-7777-7777-7777-000000000002"
        track #uuid "77777777-7777-7777-7777-000000000003"
        run (fn [state event] (second (pipeline state event)))
        start (-> (panel-state)
                  (assoc-in [:chains :shows show] {:editor-type :timeline
                                                   :tracks [{:id track :name "Track" :effects [(assoc panel-effect :id track)]}]
                                                   :items [{:id clip :type :preset :preset-id :circle :enabled? true :track-id track
                                                            :timeline/start 0.0 :timeline/duration 4.0 :effects [panel-effect]}]})
                  history/mark-clean)]
    (doseq [[domain owner effect-id] [[:timeline-items clip (:id panel-effect)] [:timeline-tracks track track]]]
      (testing domain
        (let [address {:domain domain :entity-key [:show show] :owner-id owner :effect-path [0 :effects 0]
                       :effect-instance-id effect-id}
              states (reductions run start [(assoc address :event/type :keyframe/select :keyframe-idx 2)
                                            (assoc address :event/type :keyframe/delete :keyframe-idx 0)
                                            {:event/type :edit/undo}
                                            {:event/type :edit/redo}])]
          (is (= [nil 2 1 2 1] (mapv #(selected-in % domain effect-id) states))))))))

(deftest keyframes-made-again-start-at-the-first-test
  (let [state (-> (make-test-state [(assoc sample-effect-with-keyframes :keyframe-modulator nil)])
                  (with-selected 1))]
    (is (= 0 (selected-of (keyframe/handle-toggle-enabled state sample-config [0] true))))))

(deftest handle-dispatch-test
  (testing "Dispatches :keyframe/toggle-enabled"
    (let [state (make-test-state [sample-effect])
          event {:event/type :keyframe/toggle-enabled
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :enabled? true
                 :state state}
          result (keyframe/handle event)]
      (is (some? (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :keyframe-modulator))))))
  
  (testing "Dispatches :keyframe/select"
    (let [state (make-test-state [sample-effect-with-keyframes])
          event {:event/type :keyframe/select
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :keyframe-idx 2
                 :state state}
          result (keyframe/handle event)]
      (is (= 2 (selected-of (:state result))))))
  
  (testing "Dispatches :keyframe/add"
    (let [state (make-test-state [sample-effect-with-keyframes])
          event {:event/type :keyframe/add
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :position 0.25
                 :state state}
          result (keyframe/handle event)
          kf-mod (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :keyframe-modulator))]
      (is (= 4 (count (:keyframes kf-mod))))))
  
  (testing "Dispatches :keyframe/move"
    (let [state (make-test-state [sample-effect-with-keyframes])
          event {:event/type :keyframe/move
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :keyframe-idx 1
                 :new-position 0.75
                 :state state}
          result (keyframe/handle event)
          kf-mod (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :keyframe-modulator))
          positions (mapv :position (:keyframes kf-mod))]
      (is (= [0.0 0.75 1.0] positions))))
  
  (testing "Dispatches :keyframe/delete"
    (let [state (make-test-state [sample-effect-with-keyframes])
          event {:event/type :keyframe/delete
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :keyframe-idx 1
                 :state state}
          result (keyframe/handle event)
          kf-mod (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :keyframe-modulator))]
      (is (= 2 (count (:keyframes kf-mod))))))
  
  (testing "Dispatches :keyframe/update-param"
    (let [state (make-test-state [sample-effect-with-keyframes])
          event {:event/type :keyframe/update-param
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :keyframe-idx 0
                 :param-key :x
                 :value 0.9
                 :state state}
          result (keyframe/handle event)
          kf-mod (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :keyframe-modulator))]
      (is (= 0.9 (get-in kf-mod [:keyframes 0 :params :x])))))
  
  (testing "Unknown event type returns empty map"
    (let [event {:event/type :keyframe/unknown-type
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :state {}}
          result (keyframe/handle event)]
      (is (= {} result)))))

(deftest handle-set-interpolation-test
  (testing "Sets interpolation mode on keyframe"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-set-interpolation state sample-config [0] 0 :exp-decay)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          first-kf (first (:keyframes kf-mod))]
      (is (= :exp-decay (:interpolation first-kf)))))
  
  (testing "Invalid keyframe index returns unchanged state"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-set-interpolation state sample-config [0] 10 :exp-decay)]
      (is (= state result))))
  
  (testing "Marks project dirty"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-set-interpolation state sample-config [0] 0 :step)]
      (is (history/derive-dirty state result)))))

(deftest add-on-the-curve-plays-the-same-test
  (let [km (fn [mode] {:enabled? true :driver :time :period 4.0 :edge-behavior :clamp
                       :keyframes [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.0} :interpolation mode}
                                   {:position 0.5 :params {:x-scale 3.0 :y-scale -1.0} :interpolation :exp-decay}
                                   {:position 1.0 :params {:x-scale 0.0 :y-scale 1.0} :interpolation :linear}]})
        added (fn [mode event]
                (let [s (make-test-state [{:id (random-uuid) :effect-id :scale :enabled? true :params {} :keyframe-modulator (km mode)}])
                      s' (:state (keyframe/handle (merge {:event/type :keyframe/add :domain :effect-chains :entity-key (tg/fid 0 0)
                                                          :effect-path [0] :state s} event)))]
                  (get-in s' (tg/fx-path s' [0 0] :items 0 :keyframe-modulator))))]
    (is (= {:position 0.25 :params {:x-scale 2.0 :y-scale 0.0} :interpolation :linear}
           (get-in (added :linear {:position 0.25}) [:keyframes 1])))
    (doseq [mode [:linear :step]
            p (range 0.0 1.0 0.01)]
      (is (every? true? (map (fn [[_ a] [_ b]] (< (abs (- (double a) (double b))) 1e-9))
                             (kf/params-at (km mode) p) (kf/params-at (added mode {:position 0.25}) p)))
          (str mode " at " p)))
    (testing "with a value, that parameter's own"
      (is (= {:x-scale -2.0 :y-scale 0.0} (get-in (added :linear {:position 0.25 :param-key :x-scale :value -2.0}) [:keyframes 1 :params]))))))

(deftest move-with-a-value-test
  (let [b {:position 0.5 :params {:x-scale 3.0 :y-scale -1.0} :interpolation :exp-decay}
        s (make-test-state [{:id (:id sample-effect-with-keyframes) :effect-id :scale :enabled? true :params {}
                             :keyframe-modulator {:enabled? true :keyframes [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.0}} b
                                                                             {:position 0.6 :params {:x-scale 0.0 :y-scale 1.0}}]}}])
        move (fn [event]
               (let [s' (:state (keyframe/handle (merge {:event/type :keyframe/move :domain :effect-chains :entity-key (tg/fid 0 0)
                                                         :effect-path [0] :state s :keyframe b :new-position 0.75} event)))]
                 [(get-in s' (tg/fx-path s' [0 0] :items 0 :keyframe-modulator :keyframes)) (selected-of s')]))]
    (is (= [{:position 0.75 :params {:x-scale 2.0 :y-scale -1.0} :interpolation :exp-decay} 2]
           (let [[kfs idx] (move {:param-key :x-scale :value 2.0})] [(peek kfs) idx])))
    (is (identical? (:params b) (:params (peek (first (move {}))))) "sideways only: its values untouched")
    (is (= [0.0 0.5 0.6] (mapv :position (first (move {:keyframe {:position 0.9} :param-key :x-scale :value 2.0}))))
        "a keyframe that is gone: nothing moves")))

(deftest handle-add-keyframe-with-interpolation-test
  (testing "New keyframes have default :interpolation :linear"
    (let [state (make-test-state [sample-effect-with-keyframes])
          result (keyframe/handle-add-keyframe state sample-config [0] 0.25 nil)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          new-kf (u/seek #(= 0.25 (:position %)) (:keyframes kf-mod))]
      (is (= :linear (:interpolation new-kf))))))

(deftest create-default-keyframes-with-interpolation-test
  (testing "Default keyframes have :interpolation :linear"
    (let [state (make-test-state [sample-effect])
          result (keyframe/handle-toggle-enabled state sample-config [0] true)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :keyframe-modulator))
          keyframes (:keyframes kf-mod)]
      (is (every? #(= :linear (:interpolation %)) keyframes)))))

(deftest handle-dispatch-set-interpolation-test
  (testing "Dispatches :keyframe/set-interpolation"
    (let [state (make-test-state [sample-effect-with-keyframes])
          event {:event/type :keyframe/set-interpolation
                 :domain :effect-chains
                 :entity-key (tg/fid 0 0)
                 :effect-path [0]
                 :keyframe-idx 1
                 :interpolation :exp-grow
                 :state state}
          result (keyframe/handle event)
          kf-mod (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :keyframe-modulator))
          second-kf (nth (:keyframes kf-mod) 1)]
      (is (= :exp-grow (:interpolation second-kf))))))

(deftest nested-effect-path-test
  (testing "Works with nested effect paths in groups"
    (let [grouped-effect {:type :group
                          :id #uuid "33333333-3333-3333-3333-333333333333"
                          :name "Test Group"
                          :enabled? true
                          :items [sample-effect]}
          state (make-test-state [grouped-effect])
          result (keyframe/handle-toggle-enabled state sample-config [0 :items 0] true)
          kf-mod (get-in result (tg/fx-path result [0 0] :items 0 :items 0 :keyframe-modulator))]
      (is (some? kf-mod) "Should create keyframe modulator in nested effect")
      (is (true? (:enabled? kf-mod))))))

(deftest update-keyframe-color-param-takes-a-plain-colour-test
  (let [white {:red 1.0 :green 1.0 :blue 1.0}
        effect {:id #uuid "44444444-4444-4444-4444-444444444444" :effect-id :set-color :enabled? true :params white
                :keyframe-modulator {:enabled? true
                                     :keyframes [{:position 0.0 :params white} {:position 1.0 :params white}]}}
        state (make-test-state [effect])
        event (fn [& {:as more}]
                (merge {:event/type :keyframe/update-color-param :domain :effect-chains :entity-key (tg/fid 0 0)
                        :effect-instance-id (:id effect) :keyframe-idx 1 :state state}
                       more))
        frames #(mapv (fn [kf] (select-keys (:params kf) [:red :green :blue]))
                      (get-in % [:state :chains :effect-chains (tg/fid 0 0) :items 0 :keyframe-modulator :keyframes]))]
    (testing "the selected keyframe takes the colour; the effect's own stays"
      (let [result (keyframe/handle (event :color [0.0 0.5 1.0]))]
        (is (= [white {:red 0.0 :green 0.5 :blue 1.0}] (frames result)))
        (is (= white (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0 :params))))))
    (testing "anything but a colour, no such keyframe, or the colour it has: nothing ({})"
      (doseq [more [{:fx/event (ActionEvent.)} {:color nil} {:color [0.1 0.2]} {:color "red"}
                    {:color [0.0 0.5 1.0] :keyframe-idx 5} {:color [0.0 0.5 1.0] :keyframe-idx nil}
                    {:color [1.0 1.0 1.0]}]]
        (is (= {} (keyframe/handle (merge (event) more))) (pr-str (dissoc more :fx/event)))))))

(deftest update-param-rounds-an-int-param-test
  (let [effect {:id #uuid "55555555-0000-0000-0000-0000000000e1" :effect-id :decimate :enabled? true
                :params {:kpps 25 :fps 30}
                :keyframe-modulator {:enabled? true
                                     :keyframes [{:position 0.0 :params {:kpps 20 :fps 30}}
                                                 {:position 1.0 :params {:kpps 40 :fps 30}}]}}
        edit (fn [v] (keyframe/handle {:event/type :keyframe/update-param :domain :effect-chains :entity-key (tg/fid 0 0)
                                       :effect-path [0] :keyframe-idx 1 :param-key :kpps :fx/event v
                                       :state (make-test-state [effect])}))
        kpps #(get-in % [:state :chains :effect-chains (tg/fid 0 0) :items 0 :keyframe-modulator :keyframes 1 :params :kpps])]
    (is (= 26 (kpps (edit 25.6))))
    (is (instance? Long (kpps (edit 25.6))) "a long, not 26.0")
    (is (= {} (edit 40.2)) "40, the 40 it has: nothing")))

(defn- kf-state
  [positions]
  (make-test-state [(assoc-in sample-effect-with-keyframes [:keyframe-modulator :keyframes]
                              (mapv (fn [p] {:position p :params {:x p :y p}}) positions))]))

(defn- moved-positions
  [state event]
  (->> (keyframe/handle (merge {:event/type :keyframe/move :domain :effect-chains :entity-key (tg/fid 0 0)
                                :effect-path [0] :state state}
                               event))
       :state :chains :effect-chains (#(get % (tg/fid 0 0))) :items first :keyframe-modulator :keyframes
       (mapv :position)))

(deftest move-by-value-test
  (let [s (kf-state [0.0 0.4 0.6 1.0])
        kf-04 {:position 0.4 :params {:x 0.4 :y 0.4}}]
    (testing "the keyframe named by its value moves, wherever it sorts to"
      (is (= [0.0 0.6 0.7 1.0] (moved-positions s {:keyframe kf-04 :new-position 0.7})))
      (is (= [0.0 0.6 0.7 1.0] (moved-positions s {:keyframe kf-04 :keyframe-idx 1 :new-position 0.7}))
          "the value wins over an index"))
    (testing "a drag that crossed #2 inside one pulse moves #1, not the keyframe at 0.6"
      (let [after (:state (keyframe/handle {:event/type :keyframe/move :domain :effect-chains :entity-key (tg/fid 0 0)
                                            :effect-path [0] :state s :keyframe kf-04 :new-position 0.7}))]
        (is (= {:position 0.6 :params {:x 0.6 :y 0.6}}
               (get-in after (tg/fx-path after [0 0] :items 0 :keyframe-modulator :keyframes 1))))))
    (testing "applied twice (the live gap at release): the second finds no keyframe at 0.4 and changes nothing"
      (let [once (:state (keyframe/handle {:event/type :keyframe/move :domain :effect-chains :entity-key (tg/fid 0 0)
                                           :effect-path [0] :state s :keyframe kf-04 :new-position 0.7}))]
        (is (= [0.0 0.6 0.7 1.0] (moved-positions once {:keyframe kf-04 :new-position 0.7})))))
    (testing "without :keyframe, the index, as before"
      (is (= [0.0 0.6 0.8 1.0] (moved-positions s {:keyframe-idx 1 :new-position 0.8}))))))
