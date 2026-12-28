(ns laser-show.ui-test.modulator-editor-test
  "The modulator editor: the press types and calibration's lack of them, the Fader,
   typed numbers, the keyframe Value and Interp controls, each slider drag one
   undo step, ∿ queued behind a reorder, :int fields, the types as published, a wave's
   Spread and Across, a keyframe animation's settings, driver by driver, and what
   Retrigger restarts."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.registries :as registries]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.keyframe :as keyframe]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.keyframe-lane :as lane]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.modulator-param-control :as mod-param]
            [laser-show.views.components.parameter-controls :as param-controls])
  (:import [javafx.event Event]
           [javafx.scene Scene]
           [javafx.scene.control Button CheckBox ComboBox Label Slider Spinner TextField ToggleButton]
           [javafx.scene.input KeyCode KeyEvent MouseEvent]
           [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- amount
  []
  (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :params :amount)))

(defn- open-amount-editor!
  [modulator]
  (events/write-state! tg/with-fx [0 0] {:active? false
                                         :items [{:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount modulator}}]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(= (:type modulator) (:id (some-> ^ComboBox (first (ui/query-all "#modulator-type-amount")) .getValue)))))

(defn- items [selector]
  (let [^ComboBox combo (ui/first-node selector)]
    (ui/on-fx-thread #(vec (.getItems combo)))))

(defn- choose!
  [selector value]
  (let [^ComboBox combo (ui/first-node selector)]
    (ui/on-fx-thread #(.select (.getSelectionModel combo) value)))
  (ui/sync-fx!))

(def ^:private pulse-types #{:envelope :step :energy})

(deftest immediate-undo-of-modulate-restores-keyframe-editor-test
  (let [config {:type :triangle :active? true :period 7.0 :min 0.2 :max 0.8 :value 0.6}
        enable-keyframes ".keyframe-panel-header .check-box"]
    (open-amount-editor! config)
    (ui/click! (ui/robot) "#modulate-amount")
    (ui/wait-for! #(and (= (assoc config :active? false) (amount)) (not (ui/selected? "#modulate-amount"))))
    (ui/on-fx-thread
     #(let [keyframes (ui/first-node enable-keyframes)
            modulate (ui/first-node "#modulate-amount")]
        (.fire ^CheckBox keyframes)
        (.fire ^ToggleButton modulate)
        (events/dispatch! {:event/type :edit/undo})))
    (is (ui/wait-for! #(and (ui/selected? enable-keyframes) (nil? (ui/first-node "#modulator-type-amount"))
                            (= (assoc config :active? false) (amount))))
        "Undo returns the editor to keyframes")
    (events/dispatch! {:event/type :edit/redo})
    (is (ui/wait-for! #(and (not (ui/selected? enable-keyframes)) (ui/selected? "#modulate-amount")
                            (= "△ Triangle" (ui/combo-text "#modulator-type-amount")) (= config (amount))))
        "Redo restores the stored modulator and its controls")))

(deftest new-keyframes-show-normalize-as-they-play-test
  (events/write-state! tg/with-fx [0 0] {:active? false
                                         :items [{:id (random-uuid) :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}}]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (ui/first-node ".keyframe-panel-header .check-box")))
  (ui/on-fx-thread #(.fire ^CheckBox (ui/first-node ".keyframe-panel-header .check-box")))
  (ui/wait-for! #(some? (ui/first-node "#keyframe-driver")))
  (choose! "#keyframe-driver" :radial)
  (is (ui/wait-for! #(and (some? (ui/first-node "#keyframe-normalize")) (ui/selected? "#keyframe-normalize")))
      "a new animation on the Radial driver shows Normalize ticked, as it plays")
  (is (true? (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :keyframe-modulator :normalize?)))))

(deftest modulate-queued-behind-a-reorder-turns-on-its-own-effect-test
  (let [a (random-uuid)
        b (random-uuid)
        intensity (fn [id] {:id id :effect-id :intensity :enabled? true :params {:amount 1.0}})
        cell-items #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items))
        amount-of (fn [id] (some #(when (= id (:id %)) (get-in % [:params :amount])) (cell-items)))]
    (events/write-state! #(-> %
                              (tg/with-fx [0 0] {:active? false :items [(intensity a) (intensity b)]})
                              (assoc-in [:list-ui [:effect-chain 0 0]] {:selected-ids #{a} :last-selected-id a})))
    (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#modulate-amount")))
    (ui/on-fx-thread #(do (events/dispatch! {:event/type :chain/set-items :domain :effect-chains :entity-key (tg/fid 0 0)
                                             :items [(intensity b) (intensity a)]})
                          (.fire ^ToggleButton (ui/first-node "#modulate-amount"))))
    (is (ui/wait-for! #(reg/active-modulator? (amount-of a))) "A's Amount is modulated, A now second")
    (is (= [b a] (mapv :id (cell-items))))
    (is (= 1.0 (amount-of b)) "B's, in A's old place, stays")
    (is (ui/wait-for! #(ui/selected? "#modulate-amount")) "and A's editor shows it on")))

(deftest pulse-types-are-in-the-dropdown-test
  (open-amount-editor! {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0})
  (let [types (items "#modulator-type-amount")]
    (is (every? (set (map :id types)) [:envelope :step :energy :sine :decay :midi]))
    (is (= pulse-types (set (map :id (filter #(= :pulse (:category %)) types)))))
    (choose! "#modulator-type-amount" (first (filter #(= :envelope (:id %)) types))))
  (ui/wait-for! #(= :envelope (:type (amount))))
  (is (= :hit (:source (amount))) "an Envelope follows HIT until told otherwise")
  (ui/wait-for! #(= "HIT" (ui/combo-text "#modulator-amount-source")))
  (ui/wait-for! #(= "⋀ Envelope" (ui/combo-text "#modulator-type-amount"))))

(deftest source-choice-shows-its-labels-test
  (open-amount-editor! {:type :envelope :active? true :source :hit :min 1.0 :max 1.25
                        :attack 0.0 :release 0.5 :curve :exp :hold? false})
  (ui/wait-for! #(= "HIT" (ui/combo-text "#modulator-amount-source")))
  (is (= [:hit :accent :flash :vibe :any :cue :zone-step] (items "#modulator-amount-source"))
      "the Zone step key is one more source")
  (choose! "#modulator-amount-source" :vibe)
  (ui/wait-for! #(= :vibe (:source (amount))))
  (ui/wait-for! #(= "Vibe change" (ui/combo-text "#modulator-amount-source")))
  (choose! "#modulator-amount-source" :any)
  (ui/wait-for! #(= "HIT, ACCENT or FLASH" (ui/combo-text "#modulator-amount-source")))
  (testing "a wave's Restart on, in the same words"
    (open-amount-editor! {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0})
    (ui/wait-for! #(= "Its cue's start" (ui/combo-text "#modulator-amount-restart-on")))
    (choose! "#modulator-amount-restart-on" :cue)
    (ui/wait-for! #(= :cue (:restart-on (amount))))
    (ui/wait-for! #(= "Any cue start" (ui/combo-text "#modulator-amount-restart-on")))))

(deftest step-palette-field-test
  (let [robot (ui/robot)]
    (open-amount-editor! {:type :step :active? true :source :hit :min 0.0 :max 1.0 :steps 4 :values []})
    (ui/wait-for! #(some? (ui/first-node "#modulator-amount-values")))
    (ui/fill! robot "#modulator-amount-values" "0.2, 0.5 1 x")
    (ui/submit! robot "#modulator-amount-values")
    (ui/wait-for! #(= [0.2 0.5 1.0] (:values (amount))))
    (ui/wait-for! #(= "0.2 0.5 1" (ui/on-fx-thread (fn [] (.getText ^javafx.scene.control.TextField (ui/first-node "#modulator-amount-values"))))))
    (ui/fill! robot "#modulator-amount-values" "")
    (ui/submit! robot "#modulator-amount-values")
    (ui/wait-for! #(= [] (:values (amount))))))

(def ^:private amount-field "#param-amount-field")
(def ^:private amount-slider "#param-amount-slider")

(defn- open-effect-editor!
  [effect]
  (events/write-state! tg/with-fx [0 0] {:active? false :items [effect]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (ui/first-node amount-field))))

(defn- press-slide!
  [selector v]
  (let [^Slider slider (ui/first-node selector)]
    (ui/fire-mouse-at! slider MouseEvent/MOUSE_PRESSED 5 5)
    (ui/on-fx-thread #(.setValue slider (double v)))
    (ui/fire-mouse-at! slider MouseEvent/MOUSE_RELEASED 5 5)))

(defn- field-text
  []
  (let [^TextField field (ui/first-node amount-field)]
    (ui/on-fx-thread #(.getText field))))

(defn- enter!
  [robot text]
  (ui/fill! robot amount-field text)
  (ui/submit! robot amount-field))

(defn- refuses-bad-text!
  [robot text shown stored]
  (let [before (stored)]
    (enter! robot text)
    (is (ui/wait-for! #(= shown (field-text))) (str (pr-str text) " is put back"))
    (events/flush!)
    (is (= before (stored)) (str (pr-str text) " changes nothing"))))

(deftest inactive-modulator-field-stores-a-typed-number-test
  (let [robot (ui/robot)
        config {:type :sine :active? false :value 0.2 :min 0.0 :max 1.0 :period 1.0}]
    (open-effect-editor! {:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount config}})
    (is (= "0.20" (field-text)))
    (enter! robot "0.42")
    (is (ui/wait-for! #(and (= (assoc config :value 0.42) (amount)) (= "0.42" (field-text))))
        "Enter stores the number in the modulator that is off, which keeps its settings")
    (enter! robot "9")
    (is (ui/wait-for! #(and (= (assoc config :value 3.0) (amount)) (= "3.00" (field-text))))
        "clamped to Amount's Max")
    (enter! robot "12")
    (is (ui/wait-for! #(= "3.00" (field-text))) "the Max again: no change to show, so the field shows it again")
    (refuses-bad-text! robot "abc" "3.00" amount)
    (testing "one Undo takes back one typed number"
      (events/dispatch! {:event/type :edit/undo})
      (is (ui/wait-for! #(and (= (assoc config :value 0.42) (amount)) (= "0.42" (field-text))))))
    (testing "the slider's drag still sets it"
      (press-slide! amount-slider 0.5)
      (is (ui/wait-for! #(and (= (assoc config :value 0.5) (amount)) (= "0.50" (field-text))))))))

(defn- me-drag!
  [selector values]
  (let [^Slider slider (ui/first-node selector)]
    (ui/fire-mouse-at! slider MouseEvent/MOUSE_PRESSED 5 5)
    (doseq [v values]
      (ui/on-fx-thread #(.setValue slider (double v)))
      (ui/sync-fx!))
    (ui/fire-mouse-at! slider MouseEvent/MOUSE_RELEASED 5 5)))

(defn- me-new-labels [before]
  (subvec (mapv :description (get-in (state/get-raw-state) [:history :undo-stack])) before))

(deftest a-modulatable-slider-drag-is-one-step-test
  (doseq [[why params extra stored]
          [["the grid's effect editor" {:amount 1.0} {} #(:amount (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :params)))]
           ["an inactive modulator's value" {:amount {:type :sine :active? false :value 0.2 :min 0.0 :max 1.0 :period 1.0}} {}
            #(:value (amount))]
           ["a keyframe's value" {:amount 1.0}
            {:keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                  :keyframes [{:position 0.0 :params {:amount 0.3}} {:position 1.0 :params {:amount 0.9}}]}}
            #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :keyframe-modulator :keyframes 0 :params :amount))]]]
    (testing why
      (open-effect-editor! (merge {:id (random-uuid) :effect-id :intensity :enabled? true :params params} extra))
      (let [before (count (get-in (state/get-raw-state) [:history :undo-stack]))]
        (me-drag! amount-slider [0.6 1.2 1.8])
        (is (ui/wait-for! #(= 1.8 (stored))) "the drag's last value")
        (is (ui/wait-for! #(= ["Adjust Amount"] (me-new-labels before))) "one press, one undo step")))))

(deftest keyframe-field-stores-a-typed-number-test
  (let [robot (ui/robot)
        effect (fn [] (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0)))
        frames (fn [] (mapv (comp :amount :params) (get-in (effect) [:keyframe-modulator :keyframes])))]
    (open-effect-editor! {:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                          :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats
                                               :loop-mode :loop
                                               :keyframes [{:position 0.0 :params {:amount 0.3}}
                                                           {:position 1.0 :params {:amount 0.9}}]}})
    (fixtures/select-keyframe! (:id (effect)) 1)
    (is (ui/wait-for! #(= "0.90" (field-text))) "the selected keyframe's Amount")
    (enter! robot "0.42")
    (is (ui/wait-for! #(and (= [0.3 0.42] (frames)) (= "0.42" (field-text))))
        "Enter stores the number in the selected keyframe")
    (is (= 1.0 (amount)) "the effect's own Amount stays")
    (enter! robot "-2")
    (is (ui/wait-for! #(and (= [0.3 0.0] (frames)) (= "0.00" (field-text)))) "clamped to Amount's Min")
    (refuses-bad-text! robot "NaN" "0.00" frames)
    (testing "the slider's drag still sets it"
      (press-slide! amount-slider 1.5)
      (is (ui/wait-for! #(and (= [0.3 1.5] (frames)) (= "1.50" (field-text))))))))

(def ^:private kf-actions
  ".keyframe-panel-actions")

(defn- in-actions [selector] (str kf-actions " " selector))

(defn- open-keyframed!
  [effect]
  (events/write-state! #(-> %
                            (tg/with-fx [0 0] {:active? false :items [effect]})
                            (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
                            history/mark-clean))
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (ui/first-node kf-actions))))

(defn- cell-effect [] (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0)))
(defn- frames [] (get-in (cell-effect) [:keyframe-modulator :keyframes]))
(defn- dirty? [] (get-in (state/get-raw-state) [:project :dirty?]))

(defn- selection-text
  []
  (let [^Label label (ui/first-node (in-actions ".label-secondary"))]
    (ui/on-fx-thread #(.getText label))))

(defn- spinner-value [selector]
  (let [^Spinner spinner (ui/first-node selector)]
    (ui/on-fx-thread #(.getValue spinner))))

(defn- text-of [selector]
  (let [^TextField field (ui/first-node selector)]
    (ui/on-fx-thread #(.getText field))))

(defn- slider-value [selector]
  (let [^Slider slider (ui/first-node selector)]
    (ui/on-fx-thread #(.getValue slider))))

(defn- with-keyframe-edits
  [f]
  (let [handle keyframe/handle
        edits (atom [])]
    (with-redefs [keyframe/handle (fn [event]
                                    (when (#{:keyframe/update-param :keyframe/set-interpolation}
                                           (:event/type event))
                                      (swap! edits conj (dissoc event :state :time)))
                                    (handle event))]
      (f edits))))

(defn- address
  [edit]
  (select-keys edit [:event/type :domain :entity-key :effect-path :keyframe-idx :param-key]))

(deftest keyframe-value-spinner-follows-selected-frame-test
  (doseq [{:keys [what effect param before after field]}
          [{:what "a :float: Intensity's Amount"
            :effect {:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                     :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                          :keyframes [{:position 0.0 :params {:amount 0.2} :interpolation :linear}
                                                      {:position 0.5 :params {:amount 0.5} :interpolation :linear}
                                                      {:position 1.0 :params {:amount 0.9} :interpolation :linear}]}}
            :param :amount :before 0.5 :after 0.6 :field "0.60"}
           {:what "an :int: Decimate's scan rate steps to 26, never 25.1"
            :effect {:id (random-uuid) :effect-id :decimate :enabled? true :params {:kpps 25 :fps 30}
                     :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                          :keyframes [{:position 0.0 :params {:kpps 20 :fps 30} :interpolation :linear}
                                                      {:position 0.5 :params {:kpps 25 :fps 30} :interpolation :linear}
                                                      {:position 1.0 :params {:kpps 40 :fps 30} :interpolation :linear}]}}
            :param :kpps :before 25 :after 26 :field "26"}]]
    (testing what
      (with-keyframe-edits
        (fn [edits]
          (let [spinner (in-actions "#keyframe-value")
                values #(mapv (comp param :params) (frames))
                [first-value _ last-value] (mapv (comp param :params) (get-in effect [:keyframe-modulator :keyframes]))]
            (open-keyframed! effect)
            (is (ui/wait-for! #(= "Selected: Keyframe 1 @ 0%" (selection-text))))
            (testing "the middle keyframe, selected on the timeline"
              (lane/select! 0.5)
              (is (ui/wait-for! #(and (= "Selected: Keyframe 2 @ 50%" (selection-text)) (= before (spinner-value spinner)))))
              (events/flush!)
              (is (zero? (fixtures/undo-depth)) "selecting adds no history"))
            (let [^Spinner s (ui/first-node spinner)]
              (ui/on-fx-thread #(.increment s)))
            (is (ui/wait-for! #(and (= [first-value after last-value] (values)) (= after (spinner-value spinner))
                                    (= field (text-of (str "#param-" (name param) "-field")))))
                "one step: the keyframe, and the parameter's own field")
            (is (= (integer? after) (integer? (get-in (frames) [1 :params param]))) "an :int stays whole")
            (is (== after (slider-value (str "#param-" (name param) "-slider"))) "and its slider")
            (is (= (:params effect) (:params (cell-effect))) "the effect's own values stay")
            (is (= 4.0 (get-in (cell-effect) [:keyframe-modulator :period])) "and Period")
            (is (= 1 (fixtures/undo-depth)))
            (testing "Undo once, then Redo"
              (events/dispatch! {:event/type :edit/undo})
              (is (ui/wait-for! #(and (= [first-value before last-value] (values)) (= before (spinner-value spinner))
                                      (false? (dirty?)))))
              (events/dispatch! {:event/type :edit/redo})
              (is (ui/wait-for! #(and (= [first-value after last-value] (values)) (= after (spinner-value spinner))
                                      (= "Selected: Keyframe 2 @ 50%" (selection-text))))))
            (events/flush!)
            (is (= [{:event/type :keyframe/update-param :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                     :keyframe-idx 1 :param-key param}]
                   (mapv address @edits))
                "one edit for the step, none for mounting, selecting, Undo or Redo")
            (is (= after (:value (first @edits))))))))))

(deftest keyframe-interp-choice-refreshes-on-undo-test
  (with-keyframe-edits
    (fn [edits]
      (let [interp (in-actions "#keyframe-interp")
            modes #(mapv :interpolation (frames))]
        (open-keyframed! {:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                          :keyframe-modulator {:enabled? true :driver :pos-x :edge-behavior :clamp
                                               :keyframes [{:position 0.0 :params {:amount 0.2} :interpolation :linear}
                                                           {:position 0.5 :params {:amount 0.5} :interpolation :linear}
                                                           {:position 1.0 :params {:amount 0.9} :interpolation :exp-decay}]}})
        (fixtures/select-keyframe! (:id (cell-effect)) 1)
        (is (ui/wait-for! #(and (= "Selected: Keyframe 2 @ 50%" (selection-text)) (= "Linear" (ui/combo-text interp)))))
        (choose! interp :exp-grow)
        (is (ui/wait-for! #(and (= [:linear :exp-grow :exp-decay] (modes)) (= "Ease In" (ui/combo-text interp))))
            "only the selected keyframe's mode")
        (is (= [0.2 0.5 0.9] (mapv (comp :amount :params) (frames))) "its values stay")
        (is (= 1 (fixtures/undo-depth)))
        (testing "Undo once, then Redo"
          (events/dispatch! {:event/type :edit/undo})
          (is (ui/wait-for! #(and (= [:linear :linear :exp-decay] (modes)) (= "Linear" (ui/combo-text interp)))))
          (events/dispatch! {:event/type :edit/redo})
          (is (ui/wait-for! #(and (= [:linear :exp-grow :exp-decay] (modes)) (= "Ease In" (ui/combo-text interp))))))
        (events/flush!)
        (is (= [{:event/type :keyframe/set-interpolation :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                 :keyframe-idx 1}]
               (mapv #(dissoc (address %) :param-key) @edits))
            "one edit for the choice, none for mounting, Undo or Redo")
        (is (= :exp-grow (:interpolation (first @edits))))
        (testing "Ease In-Out is offered"
          (choose! interp :ease-in-out)
          (is (ui/wait-for! #(and (= [:linear :ease-in-out :exp-decay] (modes)) (= "Ease In-Out" (ui/combo-text interp))))))))))

(defn- shows-keyframe?
  [n percent value]
  (ui/wait-for! #(and (= (str "Selected: Keyframe " n " @ " percent "%") (selection-text)) (= value (field-text)))))

(defn- three-keyframes
  [id [a b c]]
  {:id id :effect-id :intensity :enabled? true :params {:amount 1.0}
   :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                        :keyframes [{:position 0.0 :params {:amount a} :interpolation :linear}
                                    {:position 0.5 :params {:amount b} :interpolation :linear}
                                    {:position 1.0 :params {:amount c} :interpolation :linear}]}})

(deftest keyframe-timeline-selects-adds-and-deletes-test
  (let [positions #(mapv :position (frames))]
    (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
    (is (shows-keyframe? 1 0 "0.20") "the first, before any click")
    (testing "a click selects, and the show stays saved"
      (lane/select! 1.0)
      (is (shows-keyframe? 3 100 "0.90"))
      (events/flush!)
      (is (= [0 false] [(fixtures/undo-depth) (dirty?)])))
    (testing "the selected keyframe deleted: the new last"
      (lane/delete! 1.0)
      (is (shows-keyframe? 2 50 "0.50"))
      (is (= [0.0 0.5] (positions))))
    (testing "Undo brings it back, selected; Redo takes both away"
      (events/dispatch! {:event/type :edit/undo})
      (is (shows-keyframe? 3 100 "0.90"))
      (is (= [0.0 0.5 1.0] (positions)))
      (events/dispatch! {:event/type :edit/redo})
      (is (shows-keyframe? 2 50 "0.50"))
      (events/dispatch! {:event/type :edit/undo})
      (is (shows-keyframe? 3 100 "0.90")))
    (testing "a click on empty space adds a keyframe and selects it; its Undo selects the one before it was added"
      (lane/add! 0.75)
      (is (ui/wait-for! #(= "Selected: Keyframe 3 @ 75%" (selection-text))))
      (lane/select! 1.0)
      (is (shows-keyframe? 4 100 "0.90"))
      (events/dispatch! {:event/type :edit/undo})
      (is (ui/wait-for! #(= [0.0 0.5 1.0] (positions))))
      (is (shows-keyframe? 3 100 "0.90")))
    (testing "what is edited is what is shown"
      (enter! (ui/robot) "0.7")
      (is (ui/wait-for! #(= [0.2 0.5 0.7] (mapv (comp :amount :params) (frames))))))))

(deftest a-dragged-keyframe-is-the-selected-one-test
  (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
  (lane/select! 1.0)
  (is (shows-keyframe? 3 100 "0.90"))
  (lane/drag! 0.0 0.75)
  (is (shows-keyframe? 2 75 "0.20") "past the one at 50%, it is the second now")
  (is (= [0.5 0.2 0.9] (mapv (comp :amount :params) (frames))))
  (testing "Undo: the dragged one still, back at 0%, so what is typed next is its own"
    (events/dispatch! {:event/type :edit/undo})
    (is (shows-keyframe? 1 0 "0.20"))
    (enter! (ui/robot) "0.7")
    (is (ui/wait-for! #(= [0.7 0.5 0.9] (mapv (comp :amount :params) (frames)))))))

(defn- modulator-setting
  [k]
  (get-in (cell-effect) [:keyframe-modulator k]))

(def ^:private setting-ids
  ["#keyframe-period" "#keyframe-time-unit" "#keyframe-loop-mode" "#keyframe-restart-on" "#keyframe-edge"
   "#keyframe-repeats" "#keyframe-scroll" "#keyframe-normalize" "#keyframe-moves"])

(defn- shown-settings []
  (into #{} (filter ui/visible?) setting-ids))

(deftest a-spatial-animation-turns-off-test
  (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
  (is (ui/wait-for! #(ui/selected? "#keyframe-enabled")) "on Time, ticked")
  (choose! "#keyframe-driver" :pos-x)
  (is (ui/wait-for! #(and (= :pos-x (modulator-setting :driver)) (ui/selected? "#keyframe-enabled"))) "on Position X too")
  (ui/on-fx-thread #(.fire ^CheckBox (ui/first-node "#keyframe-enabled")))
  (is (ui/wait-for! #(and (false? (modulator-setting :enabled?)) (nil? (ui/first-node "#keyframe-driver")))))
  (is (= [0.0 0.5 1.0] (mapv :position (frames))) "its keyframes stay"))

(defn- two-parameters
  []
  {:id (random-uuid) :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
   :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop :edge-behavior :clamp
                        :keyframes [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.0} :interpolation :linear}
                                    {:position 0.5 :params {:x-scale 3.0 :y-scale 1.0} :interpolation :linear}
                                    {:position 1.0 :params {:x-scale 1.0 :y-scale 1.0} :interpolation :linear}]}})

(deftest the-lane-shows-the-picked-parameter-test
  (open-keyframed! (two-parameters))
  (is (ui/wait-for! #(= "● X Scale" (ui/combo-text "#keyframe-param"))) "the first, and it moves")
  (lane/select! 0.5)
  (is (ui/wait-for! #(= 3.0 (spinner-value (in-actions "#keyframe-value")))))
  (choose! "#keyframe-param" :y-scale)
  (is (ui/wait-for! #(and (= "Y Scale" (ui/combo-text "#keyframe-param")) (= 1.0 (spinner-value (in-actions "#keyframe-value")))))
      "Value is the shown parameter's")
  (events/flush!)
  (is (= [0 false] [(fixtures/undo-depth) (dirty?)]) "what the lane shows is no edit")
  (let [^Spinner s (ui/first-node (in-actions "#keyframe-value"))]
    (ui/on-fx-thread #(.increment s)))
  (is (ui/wait-for! #(= [3.0 1.1] ((juxt :x-scale :y-scale) (get-in (frames) [1 :params]))))))

(deftest a-press-that-selects-another-keyframe-goes-on-test
  (let [positions #(mapv :position (frames))]
    (open-keyframed! (two-parameters))
    (is (ui/wait-for! #(= "Selected: Keyframe 1 @ 0%" (selection-text))))
    (testing "a drag of one that wasn't selected"
      (lane/hold! 0.5)
      (is (ui/wait-for! #(= "Selected: Keyframe 2 @ 50%" (selection-text))))
      (lane/drag-on! 0.75)
      (is (ui/wait-for! #(= [0.0 0.75 1.0] (positions))))
      (is (= 1 (fixtures/undo-depth))))
    (testing "Delete, pressed where the focus is, deletes it and not the effect"
      (lane/select! 0.0)
      (is (ui/wait-for! #(= "Selected: Keyframe 1 @ 0%" (selection-text))))
      (lane/select! 0.75)
      (is (ui/wait-for! #(= "Selected: Keyframe 2 @ 75%" (selection-text))))
      (is (lane/focused?))
      (lane/key! KeyCode/DELETE)
      (is (ui/wait-for! #(= [0.0 1.0] (positions))))
      (is (= :scale (:effect-id (cell-effect)))))))

(deftest a-value-drag-sets-the-shown-parameter-test
  (open-keyframed! (two-parameters))
  (is (ui/wait-for! #(= "● X Scale" (ui/combo-text "#keyframe-param"))))
  (lane/drag-value! 0.5 3.0 -2.0 [-5.0 5.0])
  (is (ui/wait-for! #(< (abs (- -2.0 (get-in (frames) [1 :params :x-scale]))) 0.1)))
  (is (= [0.5 1.0] ((juxt :position (comp :y-scale :params)) (second (frames)))) "its time and Y Scale stay")
  (is (= 1 (fixtures/undo-depth))))

(deftest a-keyframe-holding-no-number-still-shows-test
  (doseq [bad ["abc" ##NaN {:type :sine} true]]
    (open-keyframed! (assoc-in (two-parameters) [:keyframe-modulator :keyframes 1 :params :x-scale] bad))
    (is (ui/wait-for! #(some? (ui/first-node "#keyframe-lane"))) (pr-str bad))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
    (ui/wait-for! #(nil? (ui/first-node kf-actions)))))

(deftest ^:os-specific the-lane-menu-and-keys-test
  (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
  (is (some? (ui/fire-menu-item! (lane/menu! 0.5) {:id "keyframe-menu-step"})))
  (is (ui/wait-for! #(= [:linear :step :linear] (mapv :interpolation (frames)))))
  (is (shows-keyframe? 2 50 "0.50") "the one clicked is selected")
  (lane/key! KeyCode/RIGHT)
  (is (ui/wait-for! #(= [0.0 0.5625 1.0] (mapv :position (frames)))) "a grid line on")
  (is (some? (ui/fire-menu-item! (lane/menu! 0.25) {:id "keyframe-menu-add"})))
  (is (ui/wait-for! #(= [0.0 0.25 0.5625 1.0] (mapv :position (frames)))))
  (is (some? (ui/fire-menu-item! (lane/menu! 0.25) {:id "keyframe-menu-delete"})))
  (is (ui/wait-for! #(= [0.0 0.5625 1.0] (mapv :position (frames)))))
  (is (= 4 (fixtures/undo-depth)) "one step each"))

(deftest each-driver-shows-its-own-settings-test
  (let [time-settings #{"#keyframe-period" "#keyframe-time-unit" "#keyframe-loop-mode" "#keyframe-restart-on" "#keyframe-edge"}
        spatial-settings #{"#keyframe-edge" "#keyframe-repeats" "#keyframe-scroll" "#keyframe-moves"}]
    (open-keyframed! (update (three-keyframes (random-uuid) [0.2 0.5 0.9]) :keyframe-modulator
                             assoc :edge-behavior :clamp :normalize? true))
    (is (= [:time :point-index :pos-x :pos-y :radial] (items "#keyframe-driver")))
    (is (ui/wait-for! #(and (= "Time" (ui/combo-text "#keyframe-driver")) (= time-settings (shown-settings)))))
    (doseq [[driver label settings] [[:point-index "Point Index" spatial-settings]
                                     [:pos-x "Position X" spatial-settings]
                                     [:pos-y "Position Y" spatial-settings]
                                     [:radial "Radial" (conj spatial-settings "#keyframe-normalize")]
                                     [:time "Time" time-settings]]]
      (testing label
        (choose! "#keyframe-driver" driver)
        (is (ui/wait-for! #(and (= driver (modulator-setting :driver)) (= label (ui/combo-text "#keyframe-driver"))
                                (= settings (shown-settings)))))))
    (is (= [0.2 0.5 0.9] (mapv (comp :amount :params) (frames))) "the keyframes stay")
    (testing "a click on Normalize"
      (choose! "#keyframe-driver" :radial)
      (ui/wait-for! #(ui/selected? "#keyframe-normalize"))
      (ui/click! (ui/robot) "#keyframe-normalize")
      (is (ui/wait-for! #(and (false? (modulator-setting :normalize?)) (not (ui/selected? "#keyframe-normalize")))))
      (ui/click! (ui/robot) "#keyframe-normalize")
      (is (ui/wait-for! #(and (true? (modulator-setting :normalize?)) (ui/selected? "#keyframe-normalize")))))))

(deftest period-unit-and-loop-are-stored-test
  (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
  (let [shown (fn [] [(spinner-value "#keyframe-period") (ui/combo-text "#keyframe-time-unit")
                      (ui/combo-text "#keyframe-loop-mode")])
        stored (fn [] (mapv modulator-setting [:period :time-unit :loop-mode]))
        ^Spinner period (ui/first-node "#keyframe-period")]
    (is (ui/wait-for! #(= [4.0 "beats" "loop"] (shown))))
    (ui/on-fx-thread #(.increment period))
    (is (ui/wait-for! #(= [[4.25 :beats :loop] [4.25 "beats" "loop"]] [(stored) (shown)])) "a step of Period is a quarter")
    (choose! "#keyframe-time-unit" :seconds)
    (is (ui/wait-for! #(= [[4.25 :seconds :loop] [4.25 "seconds" "loop"]] [(stored) (shown)])))
    (choose! "#keyframe-loop-mode" :once)
    (is (ui/wait-for! #(= [[4.25 :seconds :once] [4.25 "seconds" "once"]] [(stored) (shown)])))
    (is (= 3 (fixtures/undo-depth)) "each its own undo step")
    (dotimes [_ 3] (events/dispatch! {:event/type :edit/undo}))
    (is (ui/wait-for! #(= [[4.0 :beats :loop] [4.0 "beats" "loop"]] [(stored) (shown)])) "undone, shown as stored")))

(deftest edge-choice-is-stored-test
  (open-keyframed! (update (three-keyframes (random-uuid) [0.2 0.5 0.9]) :keyframe-modulator
                           assoc :driver :pos-x :edge-behavior :clamp))
  (is (= [:clamp :wrap] (items "#keyframe-edge")))
  (is (ui/wait-for! #(= "Clamp" (ui/combo-text "#keyframe-edge"))))
  (choose! "#keyframe-edge" :wrap)
  (is (ui/wait-for! #(and (= :wrap (modulator-setting :edge-behavior)) (= "Wrap" (ui/combo-text "#keyframe-edge")))))
  (events/dispatch! {:event/type :edit/undo})
  (is (ui/wait-for! #(and (= :clamp (modulator-setting :edge-behavior)) (= "Clamp" (ui/combo-text "#keyframe-edge"))))))

(deftest hovering-a-keyframe-names-it-test
  (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
  (is (shows-keyframe? 1 0 "0.20"))
  (is (= ["50%"] (distinct (lane/positions-named #(lane/hover! 0.5)))))
  (is (lane/grabbable?))
  (testing "between two keyframes: nothing to name or pick up"
    (is (= [] (lane/positions-named #(lane/hover! 0.75))))
    (is (not (lane/grabbable?))))
  (testing "off the canvas"
    (lane/hover! 1.0)
    (is (= [] (lane/positions-named lane/leave!))))
  (events/flush!)
  (is (= "Selected: Keyframe 1 @ 0%" (selection-text)) "hovering selects nothing")
  (is (= [0 false] [(fixtures/undo-depth) (dirty?)])))

(deftest a-keyframe-drag-is-one-undo-step-test
  (open-keyframed! (three-keyframes (random-uuid) [0.2 0.5 0.9]))
  (let [before (frames)
        settled? (fn [positions labels]
                   (and (= positions (mapv :position (frames))) (= labels (fixtures/undo-labels))))]
    (lane/drag! 0.5 0.6 0.7 0.75)
    (is (ui/wait-for! #(settled? [0.0 0.75 1.0] [lane/drag-label])) "three moves of the mouse, one step")
    (is (= (assoc-in before [1 :position] 0.75) (frames)) "only its position changes")
    (is (true? (dirty?)))
    (events/dispatch! {:event/type :edit/undo})
    (is (ui/wait-for! #(settled? [0.0 0.5 1.0] [])))
    (is (= [before false] [(frames) (dirty?)]))
    (events/dispatch! {:event/type :edit/redo})
    (is (ui/wait-for! #(settled? [0.0 0.75 1.0] [lane/drag-label])))))

(deftest each-effect-and-each-editor-keeps-its-own-selected-keyframe-test
  (let [[a b c p] (repeatedly random-uuid)
        show-effect! (fn [id] (events/dispatch! {:event/type :list/select-item :component-id [:effect-chain 0 0]
                                                 :item-id id :mode :single}))
        close! (fn [dialog]
                 (events/dispatch! {:event/type :ui/close-dialog :dialog-id dialog})
                 (ui/wait-for! #(nil? (ui/first-node kf-actions))))]
    (events/write-state! #(-> %
                              (tg/with-fx [0 0] {:active? false :items [(three-keyframes a [0.1 0.2 0.3]) (three-keyframes b [0.4 0.5 0.6])]})
                              (tg/with-cue [0 0] {:items [{:id p :type :preset :preset-id :circle :enabled? true
                                                           :effects [(three-keyframes c [0.7 0.8 0.9])]}]})
                              (assoc-in [:list-ui [:effect-chain 0 0]] {:selected-ids #{a} :last-selected-id a})))
    (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node kf-actions)))
    (testing "two effects of one chain"
      (lane/select! 1.0)
      (is (shows-keyframe? 3 100 "0.30"))
      (show-effect! b)
      (is (shows-keyframe? 1 0 "0.40"))
      (lane/select! 0.5)
      (is (shows-keyframe? 2 50 "0.50"))
      (show-effect! a)
      (is (shows-keyframe? 3 100 "0.30")))
    (testing "a cue's effect, in the Cue Chain Editor"
      (close! :effect-chain-editor)
      (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
      (ui/click! (ui/robot) "#list-editor-item-effects-0-0 .chain-item")
      (is (shows-keyframe? 1 0 "0.70"))
      (lane/select! 0.5)
      (is (shows-keyframe? 2 50 "0.80")))
    (testing "closed and opened again, the first editor shows what it did"
      (close! :cue-chain-editor)
      (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
      (is (shows-keyframe? 3 100 "0.30")))))

(defn- context-opts
  []
  {:fx/context (fx/create-context (state/get-raw-state) state/cache-factory)
   :fx.opt/type->lifecycle #(or (fx/keyword->lifecycle %) (fx/fn->lifecycle-with-context %))
   :fx.opt/map-event-handler (fn [_])})

(defn- mount!
  ^Stage [domain]
  (let [opts (context-opts)
        stage (ui/on-fx-thread
               #(let [component (fx/create-component
                                 {:fx/type mod-param/modulator-param-control :label-width 80
                                  :param-key :amount
                                  :param-spec {:key :amount :label "Amount" :type :float :min 0.0 :max 3.0 :default 1.0}
                                  :current-value {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0}
                                  :on-change-event {:event/type :chain/update-param :domain domain :entity-key :p1 :effect-path [0]}
                                  :on-text-event {:event/type :chain/update-param-from-text :domain domain :entity-key :p1 :effect-path [0]}
                                  :modulator-event-base {:domain domain :entity-key :p1 :effect-path [0]}}
                                 opts)]
                  (doto (Stage.)
                    (.setScene (Scene. (fx/instance component) 500 400))
                    (.show))))]
    (ui/wait-for! #(some? (ui/first-node "#modulator-type-amount")))
    stage))

(deftest calibration-editor-hides-pulse-types-test
  (testing "the projector tab's calibration editor shows no modulators today (param-controls-list), so the
            control is mounted as its editor would show it: domain :projector-effects"
    (let [stage (mount! :projector-effects)]
      (try
        (let [types (set (map :id (items "#modulator-type-amount")))]
          (is (seq types))
          (is (not-any? pulse-types types) "no Envelope, Step or Energy")
          (is (contains? types :sine))
          (is (nil? (ui/first-node "#modulator-amount-restart-on")) "and no Restart on: calibration never sees a press")
          (is (some? (ui/first-node "#modulator-amount-period"))))
        (finally (ui/on-fx-thread #(.close stage)))))
    (testing "the same control in an effect chain's editor offers them"
      (let [stage (mount! :effect-chains)]
        (try
          (is (every? (set (map :id (items "#modulator-type-amount"))) pulse-types))
          (is (some? (ui/first-node "#modulator-amount-restart-on")))
          (finally (ui/on-fx-thread #(.close stage))))))))

(deftest keyframe-restart-on-combo-test
  (testing "a time-driven keyframe animation restarts on a press, chosen in its settings row"
      (events/write-state! tg/with-fx [0 0] {:active? false
                                             :items [{:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                                                      :keyframe-modulator {:enabled? true :driver :time :period 2.0 :time-unit :beats
                                                                           :loop-mode :once
                                                                           :keyframes [{:position 0.0 :params {:amount 0.0}}
                                                                                       {:position 1.0 :params {:amount 1.0}}]}}]})
    (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(= "Its cue's start" (ui/combo-text "#keyframe-restart-on")))
    (choose! "#keyframe-restart-on" :accent)
    (ui/wait-for! #(= :accent (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :keyframe-modulator :restart-on))))
    (ui/wait-for! #(= "ACCENT" (ui/combo-text "#keyframe-restart-on")))))

(deftest fader-type-follows-a-slot-test
  (testing "the Fader: on any parameter, it follows fader 1 until told otherwise"
    (open-amount-editor! {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0})
    (choose! "#modulator-type-amount" (first (filter #(= :macro (:id %)) (items "#modulator-type-amount"))))
    (ui/wait-for! #(= :macro (:type (amount))))
    (is (= {:slot :slider-1 :default 0.0 :min 0.0 :max 1.0} (select-keys (amount) [:slot :default :min :max])))
    (ui/wait-for! #(= "Fader" (ui/combo-text "#modulator-type-amount")))
    (ui/wait-for! #(= "1: Intensity" (ui/combo-text "#modulator-amount-slot")))
    (is (= [:slider-1 :slider-2] (items "#modulator-amount-slot")))
    (choose! "#modulator-amount-slot" :slider-2)
    (ui/wait-for! #(= :slider-2 (:slot (amount))))
    (ui/wait-for! #(= "2: Morph" (ui/combo-text "#modulator-amount-slot")))))

(deftest modulator-controls-follow-the-published-types-test
  (let [triangle (reg/get-modulator :triangle)
        period-max #(let [^Slider s (ui/first-node "#modulator-amount-period")] (ui/on-fx-thread (fn [] (.getMax s))))]
    (open-amount-editor! {:type :triangle :active? true :period 7.0 :min 0.2 :max 0.8})
    (is (= "△ Triangle" (ui/combo-text "#modulator-type-amount")))
    (is (== 16.0 (period-max)))
    (let [cell (ui/combo-cell "#modulator-type-amount")]
      (events/dispatch! {:event/type :timing/set-bpm :bpm 141.0})
      (ui/wait-for! #(str/includes? (.getText ^TextField (ui/first-node "#bpm-input")) "141"))
      (is (identical? cell (ui/combo-cell "#modulator-type-amount")) "a state change keeps its cell"))
    (try
      (reg/register-modulator! (assoc triangle
                                      :name "Ramp"
                                      :params (mapv #(cond-> % (= :period (:key %)) (assoc :max 32.0)) (:params triangle))))
      (events/dispatch! (registries/published-event))
      (is (ui/wait-for! #(= "△ Ramp" (ui/combo-text "#modulator-type-amount"))) "the dropdown shows the type as published")
      (is (some #(= "Ramp" (:name %)) (items "#modulator-type-amount")) "among its choices")
      (is (ui/wait-for! #(== 32.0 (period-max))) "and its fields as published")
      (finally
        (reg/register-modulator! triangle)
        (events/dispatch! (registries/published-event))))
    (is (ui/wait-for! #(and (= "△ Triangle" (ui/combo-text "#modulator-type-amount")) (== 16.0 (period-max))))
        "put back, and published: as before")))

(defn- mount-desc!
  [desc]
  (ui/on-fx-thread
   #(let [opts (context-opts)
          component (atom (fx/create-component desc opts))
          stage (doto (Stage.)
                  (.setScene (Scene. (fx/instance @component) 500 300))
                  (.show))]
      [stage (fn [desc] (ui/on-fx-thread (fn [] (swap! component fx/advance-component desc opts))))])))

(defn- sliders-in [^Stage stage]
  (ui/on-fx-thread #(vec (.lookupAll (.getRoot (.getScene stage)) ".slider"))))

(defn- fire-track!
  [slider event-type fraction]
  (ui/fire-slider-track! slider event-type fraction)
  (ui/sync-fx!))

(defn- drag-track! [slider fractions]
  (fire-track! slider MouseEvent/MOUSE_PRESSED (first fractions))
  (doseq [f (rest fractions)] (fire-track! slider MouseEvent/MOUSE_DRAGGED f)))

(defn- settled? [n] (and (nil? (get-in (state/get-raw-state) [:history :transaction])) (= n (count (fixtures/undo-labels)))))

(defn- open-press [] (get-in (state/get-raw-state) [:history :transaction :gesture-id]))

(deftest continuous-sliders-own-their-value-events-test
  (let [spec {:key :amount :label "Amount" :type :float :min 0.0 :max 3.0 :default 1.0}
        amount-of (fn [cell] (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) cell :items 0 :params :amount)))
        slider (fn [cell & {:keys [param-key value] :or {param-key :amount value 1.0}}]
                 {:fx/type param-controls/param-slider :label-width 80
                  :param-key param-key :param-spec (assoc spec :key param-key :label (str/capitalize (name param-key)))
                  :current-value value
                  :on-change-event {:event/type :chain/update-param :domain :effect-chains :entity-key (apply tg/fid cell) :effect-path [0]}
                  :on-text-event {:event/type :chain/update-param-from-text :domain :effect-chains :entity-key (apply tg/fid cell) :effect-path [0]}})
        two (fn [& a-opts] {:fx/type :v-box :children [(apply slider [0 0] a-opts) (slider [1 0])]})]
    (events/write-state! #(-> %
                              (tg/with-fx [0 0] {:active? false :items [{:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}}]})
                              (tg/with-fx [1 0] {:active? false :items [{:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}}]})))
    (testing "two sliders with the same parameter key, on two cells"
      (let [[stage render!] (mount-desc! (two))]
        (try
          (let [[a b] (sliders-in stage)]
            (testing "a press, its drag and its release: one step, from its first value to its last"
              (drag-track! a [0.2 0.4 0.6])
              (fire-track! a MouseEvent/MOUSE_RELEASED 0.6)
              (ui/wait-for! #(settled? 1))
              (is (< 1.5 (amount-of [0 0]) 2.1) "the last value: 0.6 of 0 to 3")
              (is (= ["Adjust Amount"] (fixtures/undo-labels))))
            (testing "a key after the release is a step of its own"
              (ui/on-fx-thread #(Event/fireEvent a (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/LEFT false false false false)))
              (ui/wait-for! #(settled? 2))
              (is (= ["Adjust Amount" "Update param"] (fixtures/undo-labels))))
            (testing "a press never released, then a press on the other slider: each its own step"
              (drag-track! a [0.9 0.8])
              (ui/wait-for! #(some? (get-in (state/get-raw-state) [:history :transaction])))
              (drag-track! b [0.1 0.3])
              (fire-track! b MouseEvent/MOUSE_RELEASED 0.3)
              (ui/wait-for! #(settled? 4))
              (is (= ["Adjust Amount" "Update param" "Adjust Amount" "Adjust Amount"] (fixtures/undo-labels)))
              (is (< 2.2 (amount-of [0 0])) "the first slider's last value stays")
              (is (< 0.6 (amount-of [1 0]) 1.0) "the second's own"))
            (testing "the first slider's release, late, ends nothing"
              (fire-track! a MouseEvent/MOUSE_RELEASED 0.8)
              (events/flush!)
              (is (settled? 4)))
            (testing "Undo takes the presses back one at a time"
              (events/dispatch! {:event/type :edit/undo})
              (ui/wait-for! #(= 1.0 (amount-of [1 0])))
              (is (< 2.2 (amount-of [0 0]))))
            (testing "the model's value coming back mid-press is no edit; the press's own last value stays"
              (let [sent (atom [])]
                (fixtures/record-dispatches!
                 sent
                 #(do
                    (drag-track! a [0.5])
                    (ui/wait-for! (fn [] (some? (open-press))))
                    (reset! sent [])
                    (render! (two :value 2.9))
                    (ui/wait-for! (fn [] (ui/on-fx-thread (fn [] (= 2.9 (.getValue ^Slider a))))))
                    (is (= [] @sent) "the slider showed it, and sent nothing")
                    (fire-track! a MouseEvent/MOUSE_DRAGGED 0.4)
                    (fire-track! a MouseEvent/MOUSE_RELEASED 0.4)))
                (ui/wait-for! #(settled? 4))
                (is (< 0.8 (amount-of [0 0]) 1.5) "0.4 of 0 to 3, not the 2.9 that came back")))
            (testing "rendered for another control mid-press: the press ends, the rest of its drag sends nothing"
              (let [sent (atom [])]
                (fixtures/record-dispatches!
                 sent
                 #(do
                    (drag-track! a [0.1])
                    (ui/wait-for! (fn [] (some? (open-press))))
                    (reset! sent [])
                    (render! (two :param-key :size :value 2.9))
                    (fire-track! a MouseEvent/MOUSE_DRAGGED 0.7)
                    (fire-track! a MouseEvent/MOUSE_RELEASED 0.7)))
                (events/flush!)
                (is (= [:history/commit-transaction] (mapv :event/type @sent)) "its end, and nothing more")
                (ui/wait-for! #(settled? 5))
                (is (= "Adjust Amount" (peek (fixtures/undo-labels))))
                (is (< 0.1 (amount-of [0 0]) 0.6) "what it sent before stays")
                (is (nil? (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :params :size)))
                    "the control it stands for now got nothing"))))
          (finally (ui/on-fx-thread #(.close stage))))))
    (testing "a modulator's field: each of its edits carries the press's id, so the drag is one step"
      (let [config {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0}
            _ (events/write-state! assoc-in [:chains :effect-chains (tg/fid 0 0) :items 0 :params :amount] config)
            id (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :id))
            before (count (fixtures/undo-labels))
            [stage _] (mount-desc! {:fx/type mod-param/modulator-param-control :label-width 80
                                    :param-key :amount :param-spec spec :current-value config
                                    :on-change-event {:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]}
                                    :on-text-event {:event/type :chain/update-param-from-text :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]}
                                    :modulator-event-base {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                                                           :effect-instance-id id}})]
        (try
          (let [period (ui/on-fx-thread #(.lookup (.getRoot (.getScene stage)) "#modulator-amount-period"))]
            (drag-track! period [0.2 0.5 0.7])
            (fire-track! period MouseEvent/MOUSE_RELEASED 0.7)
            (ui/wait-for! #(settled? (inc before)))
            (is (not= 1.0 (:period (amount-of [0 0]))) "the period moved")
            (is (= "Adjust Period" (peek (fixtures/undo-labels))) "one step for the whole drag"))
          (finally (ui/on-fx-thread #(.close stage))))))))

(deftest modulator-fields-store-what-is-typed-test
  (let [robot (ui/robot)
        config {:type :triangle :active? true :period 7.0 :min 0.2 :max 0.8}
        field "#modulator-amount-min-field"]
    (open-amount-editor! config)
    (ui/wait-for! #(some? (ui/first-node field)))
    (is (= "0.20" (text-of field)))
    (ui/fill! robot field "0.35")
    (ui/submit! robot field)
    (is (ui/wait-for! #(and (= (assoc config :min 0.35) (amount)) (= "0.35" (text-of field))
                            (== 0.35 (slider-value "#modulator-amount-min"))))
        "Enter stores the typed number, in Min only, and the slider shows it")
    (ui/fill! robot field "abc")
    (ui/submit! robot field)
    (is (ui/wait-for! #(= "0.35" (text-of field))) "text that isn't a number is put back")
    (events/flush!)
    (is (= (assoc config :min 0.35) (amount)) "and changes nothing")
    (testing "a text field: an OSC modulator's path"
      (open-amount-editor! {:type :osc :active? true :path "/control" :min 0.0 :max 1.0})
      (ui/fill! robot "#modulator-amount-path" "/fader/1")
      (ui/submit! robot "#modulator-amount-path")
      (is (ui/wait-for! #(and (= "/fader/1" (:path (amount))) (= "/fader/1" (text-of "#modulator-amount-path"))))))))

(deftest int-fields-show-and-store-whole-numbers-test
  (let [robot (ui/robot)
        config {:type :step :active? true :source :hit :min 0.0 :max 1.0 :steps 4 :order :up :values []}
        slider "#modulator-amount-steps"
        field "#modulator-amount-steps-field"]
    (open-amount-editor! config)
    (ui/wait-for! #(and (some? (ui/first-node slider)) (some? (ui/first-node field))))
    (is (= "4" (text-of field)))
    (testing "a click on the slider's track, 0.37 of the way along 2 to 16 (7.18)"
      (let [s (ui/first-node slider)]
        (ui/on-fx-thread #(ui/click-slider-track! s 0.37)))
      (is (ui/wait-for! #(let [steps (:steps (amount))]
                           (and (integer? steps) (not= 4 steps)
                                (= (str steps) (text-of field))
                                (== steps (slider-value slider)))))
          "a whole number, stored and shown by the field and the slider")
      (is (= (dissoc config :steps) (dissoc (amount) :steps)) "the rest of the Step stays"))
    (testing "a typed 6.6"
      (ui/fill! robot field "6.6")
      (ui/submit! robot field)
      (is (ui/wait-for! #(and (= 7 (:steps (amount))) (= "7" (text-of field)) (== 7.0 (slider-value slider))))))))

(deftest int-param-sliders-store-whole-numbers-test
  (let [param-of (fn [k] (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :params k)))
        sent-values (fn [sent k] (keep #(when (= k (:param-key %)) (:fx/event %)) @sent))
        whole? integer?
        value-of (fn [^Slider s] (ui/on-fx-thread #(.getValue s)))
        right-key! (fn [^Slider s] (ui/on-fx-thread #(Event/fireEvent s (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/RIGHT
                                                                                     false false false false))))]
    (events/write-state! tg/with-fx [0 0] {:active? false :items [{:id (random-uuid) :effect-id :decimate :enabled? true :params {:kpps 25 :fps 30}}]})
    (testing "the effect chain editor's Scan rate slider"
      (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
      (ui/wait-for! #(some? (ui/first-node "#param-kpps-slider")))
      (let [s (ui/first-node "#param-kpps-slider")
            sent (atom [])]
        (fixtures/record-dispatches! sent #(drag-track! s [0.37 0.52]))
        (is (some (complement whole?) (sent-values sent :kpps)) "mid-drag the slider sends a fraction")
        (is (ui/wait-for! #(let [v (param-of :kpps)] (and (whole? v) (== v (Math/round (double (last (sent-values sent :kpps))))))))
            "stored as the whole number nearest it")
        (fire-track! s MouseEvent/MOUSE_RELEASED 0.52)
        (is (ui/wait-for! #(let [v (param-of :kpps)]
                             (and (whole? v) (== v (value-of s)) (= (str v) (text-of "#param-kpps-field")))))
            "released: a whole number on the slider, in its field and stored")
        (let [before (param-of :kpps)]
          (right-key! s)
          (is (ui/wait-for! #(= (inc before) (param-of :kpps))) "an arrow key moves it by one"))))
    (testing "a parameter list's slider (param-slider, one press)"
      (let [id (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :id))
            address {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0] :effect-instance-id id}
            desc (fn [] {:fx/type param-controls/param-slider :label-width 80
                         :param-key :fps
                         :param-spec {:key :fps :label "Target fps" :type :int :default 30 :min 5 :max 120}
                         :current-value (param-of :fps)
                         :on-change-event (assoc address :event/type :chain/update-param)
                         :on-text-event (assoc address :event/type :chain/update-param-from-text)})
            [stage render!] (mount-desc! (desc))
            sent (atom [])]
        (try
          (let [s (ui/on-fx-thread #(.lookup (.getRoot (.getScene ^Stage stage)) "#param-fps-slider"))]
            (fixtures/record-dispatches! sent #(drag-track! s [0.2 0.61]))
            (is (some (complement whole?) (sent-values sent :fps)) "mid-drag the slider sends a fraction")
            (is (ui/wait-for! #(let [v (param-of :fps)] (and (whole? v) (== v (Math/round (double (last (sent-values sent :fps))))))))
                "stored as the whole number nearest it")
            (fixtures/record-dispatches! sent #(fire-track! s MouseEvent/MOUSE_RELEASED 0.61))
            (is (ui/wait-for! #(let [v (double (last (sent-values sent :fps)))]
                                 (and (nil? (open-press)) (== v (Math/rint v)) (== v (param-of :fps)))))
                "released: one press ended, and the whole number the slider stopped on is stored")
            (render! (desc))
            (is (ui/wait-for! #(== (param-of :fps) (value-of s))) "and shown, rendered again as the app does")
            (let [before (param-of :fps)]
              (right-key! s)
              (is (ui/wait-for! #(= (inc before) (param-of :fps))) "an arrow key moves it by one")))
          (finally (ui/on-fx-thread #(.close ^Stage stage))))))))

(deftest spread-and-across-show-for-waves-test
  (open-amount-editor! {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0})
  (is (ui/wait-for! #(some? (ui/first-node "#modulator-amount-spread"))) "a Sine has Spread")
  (is (nil? (ui/first-node "#modulator-amount-across")) "and no Across while Spread is 0")
  (let [robot (ui/robot)]
    (ui/fill! robot "#modulator-amount-spread-field" "1")
    (ui/submit! robot "#modulator-amount-spread-field"))
  (is (ui/wait-for! #(== 1.0 (:spread (amount)))) "typed into the field, stored on the modulator")
  (is (ui/wait-for! #(= "Points" (ui/combo-text "#modulator-amount-across"))) "Across shows once it spreads, on Points")
  (choose! "#modulator-amount-across" :angle)
  (is (ui/wait-for! #(= :angle (:across (amount)))))
  (testing "a Random has neither"
    (open-amount-editor! {:type :random :active? true :min 0.0 :max 1.0 :period 1.0})
    (ui/wait-for! #(some? (ui/first-node "#modulator-amount-period")))
    (is (nil? (ui/first-node "#modulator-amount-spread")))))

(deftest moves-shows-for-a-spatial-driver-test
  (events/write-state! tg/with-fx [0 0]
                       {:active? false
                        :items [{:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                                 :keyframe-modulator {:enabled? true :driver :point-index :period 2.0 :time-unit :beats
                                                      :loop-mode :loop :edge-behavior :clamp :normalize? true
                                                      :keyframes [{:position 0.0 :params {:amount 0.0}}
                                                                  {:position 1.0 :params {:amount 1.0}}]}}]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (is (ui/wait-for! #(= "Still" (ui/combo-text "#keyframe-moves"))) "a saved animation without Moves shows Still")
  (is (nil? (ui/first-node "#keyframe-period")) "and no Period while it stays still")
  (choose! "#keyframe-moves" :forward)
  (is (ui/wait-for! #(= :forward (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :keyframe-modulator :moves)))))
  (is (ui/wait-for! #(and (= "Forward" (ui/combo-text "#keyframe-moves")) (some? (ui/first-node "#keyframe-period"))))
      "moving, its Period and Unit show"))

(deftest repeats-and-scroll-show-for-a-spatial-driver-test
  (events/write-state! tg/with-fx [0 0]
                       {:active? false
                        :items [{:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                                 :keyframe-modulator {:enabled? true :driver :point-index :period 2.0 :time-unit :beats
                                                      :loop-mode :loop :edge-behavior :clamp :normalize? true
                                                      :repeats 1.0 :scroll 0.0
                                                      :keyframes [{:position 0.0 :params {:amount 0.0}}
                                                                  {:position 1.0 :params {:amount 1.0}}]}}]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (is (ui/wait-for! #(= 1.0 (spinner-value "#keyframe-repeats"))))
  (is (= 0.0 (spinner-value "#keyframe-scroll")))
  (is (nil? (ui/first-node "#keyframe-time-unit")) "no Unit while it stays still")
  (let [setting #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :keyframe-modulator %))
        ^Spinner repeats (ui/first-node "#keyframe-repeats")
        ^Spinner scroll (ui/first-node "#keyframe-scroll")]
    (ui/on-fx-thread #(.increment repeats))
    (is (ui/wait-for! #(== 1.25 (setting :repeats))) "a step of Repeats is stored")
    (ui/on-fx-thread #(.decrement scroll))
    (is (ui/wait-for! #(== -0.05 (setting :scroll))) "and of Scroll, down past 0")
    (is (ui/wait-for! #(some? (ui/first-node "#keyframe-time-unit"))) "scrolling, its Unit shows")))

(deftest a-knob-on-max-follows-the-cc-test
  (open-amount-editor! {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0})
  (ui/wait-for! #(some? (ui/first-node "#mod-knob-amount-max")))
  (is (nil? (ui/first-node "#mod-knob-amount-period")) "Period takes no knob")
  (ui/click! (ui/robot) "#mod-knob-amount-max")
  (is (ui/wait-for! #(= {:type :midi :min 0.0 :max 3.0} (select-keys (:max (amount)) [:type :min :max])))
      "Max follows a MIDI CC over Amount's range, 0 to 3")
  (is (ui/wait-for! #(= "🎹 MIDI CC" (ui/combo-text "#modulator-type-amount-max"))))
  (is (every? #(#{:external :wave} (:category %)) (items "#modulator-type-amount-max")) "a knob, a MIDI CC, OSC or Fader, or a time wave")
  (is (= "∿ Sine" (ui/combo-text "#modulator-type-amount")) "the wave stays a Sine")
  (let [robot (ui/robot)]
    (ui/fill! robot "#modulator-amount-max-cc-field" "21")
    (ui/submit! robot "#modulator-amount-max-cc-field"))
  (is (ui/wait-for! #(= 21 (:cc (:max (amount))))) "the knob's CC, typed")
  (is (= 0.0 (:min (amount))) "and the wave's own Min stays")
  (choose! "#modulator-type-amount-max" (first (filter #(= :macro (:id %)) (items "#modulator-type-amount-max"))))
  (is (ui/wait-for! #(= :macro (:type (:max (amount))))))
  (ui/click! (ui/robot) "#mod-knob-amount-max")
  (is (ui/wait-for! #(number? (:max (amount)))) "off again: a number, the knob's static value"))

(deftest a-wave-on-max-follows-the-beat-test
  (open-amount-editor! {:type :sine :active? true :min 0.0 :max {:type :midi :active? true :channel 1 :cc 21 :min 0.0 :max 3.0} :period 1.0})
  (ui/wait-for! #(some? (ui/first-node "#modulator-type-amount-max")))
  (is (= #{:external :wave} (set (map :category (items "#modulator-type-amount-max")))) "a knob or a time wave")
  (choose! "#modulator-type-amount-max" (first (filter #(= :triangle (:id %)) (items "#modulator-type-amount-max"))))
  (is (ui/wait-for! #(= {:type :triangle :min 0.0 :max 3.0} (select-keys (:max (amount)) [:type :min :max])))
      "Max follows a Triangle over the knob's range")
  (is (ui/wait-for! #(= "△ Triangle" (ui/combo-text "#modulator-type-amount-max"))))
  (is (ui/wait-for! #(some? (ui/first-node "#modulator-amount-max-period"))) "with its own Period")
  (is (ui/wait-for! #(nil? (ui/first-node "#modulator-amount-max-spread"))) "and no Spread: a setting's wave doesn't spread")
  (is (ui/wait-for! #(= 1 (count (ui/query-all "#mod-knob-amount-phase"))))
      "nor a knob of its own: the one Phase ∿ is the outer Sine's (a nested one would take the same id)")
  (let [robot (ui/robot)]
    (ui/fill! robot "#modulator-amount-max-period-field" "4")
    (ui/submit! robot "#modulator-amount-max-period-field"))
  (is (ui/wait-for! #(== 4.0 (:period (:max (amount))))) "its Period, typed")
  (is (== 1.0 (:period (amount))) "the outer wave's Period stays"))

(deftest across-shows-when-spread-follows-a-knob-test
  (open-amount-editor! {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0
                        :spread {:type :midi :active? true :channel 1 :cc 5 :min -8.0 :max 8.0}})
  (is (ui/wait-for! #(some? (ui/first-node "#modulator-type-amount-spread"))) "Spread follows its knob")
  (is (ui/wait-for! #(= "Points" (ui/combo-text "#modulator-amount-across"))) "and Across shows, to choose where it spreads"))

(defn- retrigger-button []
  (let [^Button b (ui/first-node "#retrigger-amount")]
    (when b (ui/on-fx-thread #(.getText b)))))

(deftest retrigger-says-and-restarts-what-the-editor-edits-test
  (let [wave {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0}
        playback (fn [] (:playback (state/get-raw-state)))
        seek (fn [slot] (get-in (playback) [:active-cues (tg/ck (first slot) (second slot)) :seek]))]
    (testing "a cue's own effect: that cue"
      (events/write-state! #(-> %
                                (tg/with-cue [0 0] {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true
                                                             :effects [{:id (random-uuid) :effect-id :intensity :enabled? true
                                                                        :params {:amount wave}}]}]})
                                (tg/with-cue [1 0] {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []}]})))
      (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
      (events/dispatch! {:event/type :grid/trigger-cell :col 1 :row 0})
      (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
      (ui/click! (ui/robot) "#list-editor-item-effects-0-0 .chain-item")
      (is (ui/wait-for! #(= "⟲ Retrigger" (retrigger-button))))
      (ui/click! (ui/robot) "#retrigger-amount")
      (is (ui/wait-for! #(some? (seek [0 0]))) "its own cue restarts")
      (is (nil? (seek [1 0])))
      (is (nil? (get-in (playback) [:requests :restart])) "and nothing else")
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
      (is (ui/wait-for! #(nil? (retrigger-button)))))
    (testing "an effect cell's: everything, and it says so"
      (open-amount-editor! wave)
      (is (ui/wait-for! #(= "⟲ Restart all" (retrigger-button))))
      (ui/click! (ui/robot) "#retrigger-amount")
      (is (ui/wait-for! #(some? (get-in (playback) [:requests :restart :id])))))))
