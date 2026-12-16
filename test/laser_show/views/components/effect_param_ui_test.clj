(ns laser-show.views.components.effect-param-ui-test
  "An effect's visual editor's edits land where it shows them: the base params, or the
   selected keyframe's while keyframes are on. Its canvas is called as
   interactive-canvas would, and each checkbox's event, then the :dispatch runs through
   the event pipeline."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.walk :as cwalk]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.views.components.effect-param-ui :as effect-param-ui]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.visual-editors.custom-param-renderers :as renderers]
            [laser-show.views.components.visual-editors.bend-canvas :as bend-canvas]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.rotate-canvas :as rotate-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas])
  (:import [javafx.scene.input KeyCode MouseButton]))

(def ^:private fx-id #uuid "00000000-0000-0000-0000-0000000000e1")

(defn- with-effect
  [effect]
  (-> (domains/build-initial-state)
      (assoc-in [:chains :effect-chains [0 0]] {:active? true :items [(assoc effect :id fx-id :enabled? true)]})
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
      (history/mark-clean)))

(defn- stored-effect [state] (get-in state [:chains :effect-chains [0 0] :items 0]))

(defn- run-event
  [state event]
  (:state (events/handle-event-pipeline (assoc event :state state :time 1000)) state))

(defn- editor
  [state]
  (let [effect (stored-effect state)]
    (param-editor/effect-parameter-editor {:domain :effect-chains :entity-key [0 0] :effect-path [0]
                                           :effect effect :effect-def (effects/get-effect (:effect-id effect))
                                           :dialog-data {} :size :full})))

(def ^:private expanded
  #{effect-param-ui/custom-param-renderer renderers/scale-visual-editor renderers/rotate-visual-editor
    renderers/bend-visual-editor})

(defn- descs
  [description]
  (let [found (atom [])]
    (cwalk/prewalk (fn [x]
                     (if (and (map? x) (:fx/type x))
                       (do (swap! found conj x)
                           (if (expanded (:fx/type x)) ((:fx/type x) (dissoc x :fx/type)) x))
                       x))
                   description)
    @found))

(defn- desc-of
  [state pred]
  (first (filter pred (descs (editor state)))))

(defn- canvas-opts
  [state canvas-type]
  (let [props (desc-of state #(= canvas-type (:fx/type %)))]
    (with-redefs [ci/interactive-canvas identity]
      (canvas-type (dissoc props :fx/type)))))

(defn- check-box
  [state style-class]
  (desc-of state #(and (= :check-box (:fx/type %)) (some #{style-class} (:style-class %)))))

(defn- press
  [state canvas-type button [x y]]
  (let [{:keys [on-press value]} (canvas-opts state canvas-type)]
    (run-event state (:dispatch (on-press x y button value {})))))

(defn- drag
  [state canvas-type from [x y]]
  (let [{:keys [on-press on-drag value]} (canvas-opts state canvas-type)
        pressed (on-press (first from) (second from) MouseButton/PRIMARY value {})
        dragged (on-drag x y value (merge {:dragging? true :drag-id (:drag-id pressed)} (:drag-updates pressed)))]
    (run-event state (:dispatch dragged))))

(def ^:private keyframed
  {:enabled? true :period 4.0 :time-unit :beats :loop-mode :loop :selected-keyframe 1
   :keyframes [{:position 0.0 :interpolation :linear :params {:x-scale 1.0 :y-scale 1.0}}
               {:position 1.0 :interpolation :linear :params {:x-scale 2.0 :y-scale 0.5}}]})

(deftest scale-editor-edits-land-where-it-shows-them-test
  (testing "the Uniform checkbox sets only :uniform?"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.5 :y-scale 0.5 :uniform? false}})
          after (run-event s (:on-selected-changed (check-box s "scale-uniform-checkbox")))]
      (is (= {:x-scale 1.5 :y-scale 0.5 :uniform? true} (:params (stored-effect after))))))
  (testing "the Smart Scale checkbox sets only :smart?"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.5 :y-scale 0.5 :smart? false}})
          after (run-event s (:on-selected-changed (check-box s "scale-smart-checkbox")))]
      (is (= {:x-scale 1.5 :y-scale 0.5 :smart? true} (:params (stored-effect after))))))
  (testing "under Uniform the canvas shows Y as X, and a drag sets both to one scale"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.0 :y-scale 0.5 :uniform? true}})
          after (drag s scale-canvas/scale-canvas [184 140] [250 140])]
      (is (= {:x 1.0 :y 1.0} (:value (canvas-opts s scale-canvas/scale-canvas))))
      (is (= [2.5 2.5] ((juxt :x-scale :y-scale) (:params (stored-effect after)))))))
  (testing "with keyframes on, the Smart Scale checkbox sets the selected keyframe's"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0} :keyframe-modulator keyframed})
          after (run-event s (:on-selected-changed (check-box s "scale-smart-checkbox")))]
      (is (= [nil true] (mapv #(get-in % [:params :smart?]) (get-in (stored-effect after) [:keyframe-modulator :keyframes]))))))
  (testing "each handle scales out on its own side, and mirrors only past the centre"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0}})
          scales #((juxt :x-scale :y-scale) (:params (stored-effect %)))]
      (is (= [2.0 1.0] (scales (drag s scale-canvas/scale-canvas [96 140] [52 140]))) "the left handle, dragged left")
      (is (= [1.0 2.0] (scales (drag s scale-canvas/scale-canvas [140 184] [140 228]))) "the bottom one, dragged down")
      (is (= [2.0 2.0] (scales (drag s scale-canvas/scale-canvas [96 184] [52 228]))) "the bottom-left corner")
      (is (= [-1.0 1.0] (scales (drag s scale-canvas/scale-canvas [96 140] [184 140]))) "the left handle, past the centre")))
  (testing "a drag with keyframes on moves the selected keyframe, not the base params"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0} :keyframe-modulator keyframed})
          after (drag s scale-canvas/scale-canvas [228 140] [250 140])]
      (is (= {:x-scale 1.0 :y-scale 1.0} (:params (stored-effect after))))
      (is (= {:x-scale 2.5 :y-scale 0.5} (get-in (stored-effect after) [:keyframe-modulator :keyframes 1 :params]))
          "its right handle, at keyframe 2's 2.0, dragged to 2.5")))
  (testing "a right-click puts the scale back at 1"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.5 :y-scale 0.5}})
          after (press s scale-canvas/scale-canvas MouseButton/SECONDARY [140 140])]
      (is (= [1.0 1.0] ((juxt :x-scale :y-scale) (:params (stored-effect after)))))))
  (testing "and with keyframes on, the selected keyframe's"
    (let [s (with-effect {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0} :keyframe-modulator keyframed})
          after (press s scale-canvas/scale-canvas MouseButton/SECONDARY [140 140])]
      (is (= {:x-scale 1.0 :y-scale 1.0} (get-in (stored-effect after) [:keyframe-modulator :keyframes 1 :params]))))))

(deftest rotation-right-click-resets-the-angle-test
  (let [s (with-effect {:effect-id :rotation :params {:angle 45.0}})
        after (press s rotate-canvas/rotate-canvas MouseButton/SECONDARY [140 140])]
    (is (= 0.0 (get-in (stored-effect after) [:params :angle]))))
  (let [s (with-effect {:effect-id :rotation :params {:angle 0.0}
                        :keyframe-modulator (assoc keyframed :keyframes [{:position 0.0 :params {:angle 10.0}}
                                                                         {:position 1.0 :params {:angle 90.0}}])})
        after (press s rotate-canvas/rotate-canvas MouseButton/SECONDARY [140 140])]
    (is (= [10.0 0.0] (mapv #(get-in % [:params :angle]) (get-in (stored-effect after) [:keyframe-modulator :keyframes])))
        "the selected keyframe's, with keyframes on")))

(def ^:private bend-px-per-unit (/ 140.0 1.3))

(defn- bend-px
  [[wx wy]]
  [(+ 140.0 (* wx bend-px-per-unit)) (- 140.0 (* wy bend-px-per-unit))])

(defn- bend-params-near?
  [expected actual]
  (every? (fn [[k v]] (< (Math/abs (- (double v) (double (get actual k)))) 1e-9)) expected))

(deftest bend-editor-edits-land-where-it-shows-them-test
  (let [flat (with-effect {:effect-id :bend :params {:amount 0.0 :squareness 0.0}})]
    (testing "the middle, dragged up, sets Amount; a shoulder, dragged out, Squareness"
      (is (bend-params-near? {:amount 0.5 :squareness 0.0}
                             (:params (stored-effect (drag flat bend-canvas/bend-canvas (bend-px [0.0 0.0]) (bend-px [0.3 0.5]))))))
      (is (bend-params-near? {:amount 0.0 :squareness 1.0}
                             (:params (stored-effect (drag flat bend-canvas/bend-canvas (bend-px [0.5 0.0]) (bend-px [0.6875 0.4])))))
          "x' = 0.5 + 0.1875 at squareness 1: the shoulder stays on the line")
      (is (bend-params-near? {:amount 0.0 :squareness -1.0}
                             (:params (stored-effect (drag flat bend-canvas/bend-canvas (bend-px [-0.5 0.0]) (bend-px [-0.1 0.0])))))
          "the left shoulder dragged in, past where -1 puts it: -1"))
    (testing "the arrows nudge Amount up and down, Squareness left and right"
      (let [{:keys [on-key value]} (canvas-opts flat bend-canvas/bend-canvas)]
        (is (bend-params-near? {:amount 0.05 :squareness 0.0}
                               (:params (stored-effect (run-event flat (:dispatch (on-key KeyCode/UP false value {})))))))
        (is (bend-params-near? {:amount 0.0 :squareness -0.25}
                               (:params (stored-effect (run-event flat (:dispatch (on-key KeyCode/LEFT true value {})))))))))
    (testing "a right-click puts both back at 0"
      (let [bent (with-effect {:effect-id :bend :params {:amount 0.75 :squareness 0.25}})]
        (is (= {:amount 0.0 :squareness 0.0}
               (:params (stored-effect (press bent bend-canvas/bend-canvas MouseButton/SECONDARY [140 140]))))))))
  (testing "with keyframes on, the selected keyframe's"
    (let [s (with-effect {:effect-id :bend :params {:amount 0.0 :squareness 0.0}
                          :keyframe-modulator (assoc keyframed :keyframes [{:position 0.0 :params {:amount 0.0 :squareness 0.0}}
                                                                           {:position 1.0 :params {:amount 0.5 :squareness 0.0}}])})
          after (drag s bend-canvas/bend-canvas (bend-px [0.0 0.5]) (bend-px [0.0 -0.75]))]
      (is (= {:amount 0.0 :squareness 0.0} (:params (stored-effect after))))
      (is (bend-params-near? {:amount -0.75 :squareness 0.0}
                             (get-in (stored-effect after) [:keyframe-modulator :keyframes 1 :params]))))))
