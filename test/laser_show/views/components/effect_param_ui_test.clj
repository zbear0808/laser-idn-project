(ns laser-show.views.components.effect-param-ui-test
  "An effect's visual editor's edits land where it shows them: the base params, or the
   selected keyframe's while keyframes are on. Its canvas is called as
   interactive-canvas would, and each checkbox's event, then the :dispatch runs through
   the event pipeline."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.walk :as cwalk]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.warp :as warp]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.effect-param-ui :as effect-param-ui]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.visual-editors.custom-param-renderers :as renderers]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.rotate-canvas :as rotate-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]
            [laser-show.views.components.visual-editors.warp-canvas :as warp-canvas])
  (:import [javafx.scene.input KeyCode MouseButton]))

(def ^:private fx-id #uuid "00000000-0000-0000-0000-0000000000e1")

(defn- with-effect
  [effect]
  (-> (domains/build-initial-state)
      (tg/with-fx [0 0] {:active? true :items [(assoc effect :id fx-id :enabled? true)]})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-keyframes] {fx-id 1})
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
      (history/mark-clean)))

(defn- stored-effect [state] (get-in state (tg/fx-path state [0 0] :items 0)))

(defn- run-event
  [state event]
  (:state (events/handle-event-pipeline (assoc event :state state :time 1000)) state))

(defn- editor
  [state]
  (let [effect (stored-effect state)]
    (param-editor/effect-parameter-editor {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                                           :effect effect :effect-def (effects/get-effect (:effect-id effect))
                                           :effect-ui (get-in state [:ui :dialogs :effect-chain-editor]) :size :full})))

(def ^:private expanded
  #{effect-param-ui/custom-param-renderer renderers/scale-visual-editor renderers/rotate-visual-editor
    renderers/warp-visual-editor renderers/clip-visual-editor})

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
  {:enabled? true :period 4.0 :time-unit :beats :loop-mode :loop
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

(defn- warp-px
  [reach [wx wy]]
  (let [k (/ 124.0 reach)]
    [(+ 140.0 (* wx k)) (- 134.0 (* wy k))]))

(defn- warp-params-near?
  [changed actual]
  (every? (fn [[k v]] (< (abs (- (double v) (double (get actual k)))) 1e-9)) (merge warp/handle-identity changed)))

(deftest warp-editor-edits-land-where-it-shows-them-test
  (let [warp-with #(with-effect {:effect-id :warp :params (merge warp/handle-identity %)})
        params #(:params (stored-effect %))
        at-rest (warp-with {})
        third (/ 1.0 3.0)]
    (testing "a handle, dragged, sets its two params"
      (is (warp-params-near? {:x-2-1 0.5 :y-2-1 0.25}
                             (params (drag at-rest warp-canvas/warp-canvas (warp-px 1.1 [third (- third)]) (warp-px 1.1 [0.5 0.25]))))))
    (testing "with a handle far out, the view reaches it, and a press picks it there"
      (is (warp-params-near? {:x-0-3 -1.5 :y-0-3 0.5}
                             (params (drag (warp-with {:x-0-3 -2.0 :y-0-3 1.0}) warp-canvas/warp-canvas
                                           (warp-px 2.0 [-2.0 1.0]) (warp-px 2.0 [-1.5 0.5]))))))
    (testing "Tab picks the next handle and Shift+Tab the one before; the arrows nudge it, further with Shift"
      (let [{:keys [on-key value initial-drag-state]} (canvas-opts at-rest warp-canvas/warp-canvas)
            tab (fn [shift?] (:drag-updates (on-key KeyCode/TAB shift? value initial-drag-state)))
            nudged (fn [code shift? info] (params (run-event at-rest (:dispatch (on-key code shift? value info)))))]
        (is (warp-params-near? {:x-0-0 -0.995} (nudged KeyCode/RIGHT false initial-drag-state)))
        (is (warp-params-near? {:y-1-0 -1.02} (nudged KeyCode/DOWN true (tab false))))
        (is (warp-params-near? {:x-3-3 0.995} (nudged KeyCode/LEFT false (tab true))))
        (is (nil? (on-key KeyCode/A false value initial-drag-state)))))
    (testing "a right-click puts the handle under it at rest, and on the empty field does nothing"
      (let [moved (warp-with {:x-1-1 0.0 :y-1-1 0.0 :x-3-3 0.75})
            {:keys [on-press value]} (canvas-opts moved warp-canvas/warp-canvas)]
        (is (warp-params-near? {:x-3-3 0.75}
                               (params (press moved warp-canvas/warp-canvas MouseButton/SECONDARY (warp-px 1.1 [0.0 0.0])))))
        (let [[x y] (warp-px 1.1 [-0.66 -0.66])]
          (is (nil? (on-press x y MouseButton/SECONDARY value {}))))))
    (testing "Reset puts every handle at rest"
      (let [moved (warp-with {:x-1-1 0.0 :y-3-3 2.0})]
        (is (= warp/handle-identity
               (params (run-event moved (:on-action (desc-of moved #(= "warp-reset" (:id %))))))))))
    (testing "a param missing, not a number or past its range shows where the effect plays it"
      (is (= (assoc warp/handle-identity :x-3-3 2.0)
             (:value (canvas-opts (with-effect {:effect-id :warp :params {:x-0-0 ##NaN :y-1-1 "0.5" :x-3-3 9.0}})
                                  warp-canvas/warp-canvas))))))
  (testing "with keyframes on, the selected keyframe's"
    (let [s (with-effect {:effect-id :warp :params warp/handle-identity
                          :keyframe-modulator (assoc keyframed :keyframes [{:position 0.0 :params warp/handle-identity}
                                                                           {:position 1.0 :params (assoc warp/handle-identity :y-0-0 -0.5)}])})
          after (drag s warp-canvas/warp-canvas (warp-px 1.1 [-1.0 -0.5]) (warp-px 1.1 [-0.75 0.0]))]
      (is (= warp/handle-identity (:params (stored-effect after))))
      (is (= warp/handle-identity (get-in (stored-effect after) [:keyframe-modulator :keyframes 0 :params])))
      (is (warp-params-near? {:x-0-0 -0.75 :y-0-0 0.0}
                             (get-in (stored-effect after) [:keyframe-modulator :keyframes 1 :params]))))))

(defn- clip-px
  [[wx wy]]
  (spatial-canvas/world-to-canvas wx wy 280.0 280.0 {:x-min -2.0 :x-max 2.0 :y-min -2.0 :y-max 2.0}))

(defn- clip-chip
  [state id]
  (desc-of state #(and (= :button (:fx/type %)) (= id (:id %)))))

(deftest clip-editor-edits-land-where-it-shows-them-test
  (let [s (with-effect {:effect-id :clip :params {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0 :mode :inside}})]
    (testing "its corners are the rectangle's, on a canvas spanning -2..2"
      (is (= [{:id :min :x -1.0 :y -1.0} {:id :max :x 1.0 :y 1.0}]
             (mapv #(select-keys % [:id :x :y]) (:value (canvas-opts s spatial-canvas/spatial-canvas))))))
    (testing "the max corner, dragged, sets X Max and Y Max; the min corner X Min and Y Min"
      (is (= {:x-min -1.0 :x-max 0.5 :y-min -1.0 :y-max 0.25 :mode :inside}
             (:params (stored-effect (drag s spatial-canvas/spatial-canvas (clip-px [1.0 1.0]) (clip-px [0.5 0.25]))))))
      (is (= {:x-min -0.5 :x-max 1.0 :y-min -0.75 :y-max 1.0 :mode :inside}
             (:params (stored-effect (drag s spatial-canvas/spatial-canvas (clip-px [-1.0 -1.0]) (clip-px [-0.5 -0.75])))))))
    (testing "the Outside chip sets only :mode, and shows it chosen"
      (let [after (run-event s (:on-action (clip-chip s "clip-mode-outside")))]
        (is (= {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0 :mode :outside} (:params (stored-effect after))))
        (is (= ["button" "quiet" "compact" "on"] (:style-class (clip-chip after "clip-mode-outside"))))
        (is (= ["button" "quiet" "compact"] (:style-class (clip-chip after "clip-mode-inside")))))))
  (testing "a bound past its range shows where the effect plays it, at its end"
    (is (= [{:id :min :x -2.0 :y -1.0} {:id :max :x 2.0 :y 1.0}]
           (mapv #(select-keys % [:id :x :y])
                 (:value (canvas-opts (with-effect {:effect-id :clip :params {:x-min -9.0 :x-max 7.0}})
                                      spatial-canvas/spatial-canvas))))))
  (testing "with keyframes on, a drag and the chips set the selected keyframe's"
    (let [s (with-effect {:effect-id :clip :params {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}
                          :keyframe-modulator (assoc keyframed :keyframes [{:position 0.0 :params {:x-max 1.0 :y-max 1.0}}
                                                                           {:position 1.0 :params {:x-max 0.5 :y-max 0.5}}])})
          dragged (drag s spatial-canvas/spatial-canvas (clip-px [0.5 0.5]) (clip-px [0.25 0.75]))
          chosen (run-event s (:on-action (clip-chip s "clip-mode-outside")))]
      (is (= {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0} (:params (stored-effect dragged))))
      (is (= {:x-max 0.25 :y-max 0.75} (get-in (stored-effect dragged) [:keyframe-modulator :keyframes 1 :params])))
      (is (= :outside (get-in (stored-effect chosen) [:keyframe-modulator :keyframes 1 :params :mode]))))))

(deftest every-edit-of-a-shared-card-names-the-other-clips-effects-test
  (let [ctx (desc/context (desc/starter-state))
        others [{:owner-id :b :effect-instance-id :fx-b}]
        edits (fn [effect ui-mode]
                (filter #(some-> % :event/type namespace #{"chain" "modulator" "keyframe"})
                        (desc/descs (with-redefs [ci/live-readout (constantly nil)] (desc/render ctx (param-editor/effect-parameter-editor
                                                      {:domain :timeline-items :entity-key [:show fx-id] :item-path [0] :effect-path [0]
                                                       :owner-id :a :effect effect :effect-def (effects/get-effect (:effect-id effect))
                                                       :effect-ui {:ui-modes {fx-id ui-mode}} :shared-with others}))))))]
    (doseq [{:keys [id]} (remove #(= :calibration (:category %)) (effects/list-effects))
            :let [params (effects/get-default-params id)
                  number (first (keys (effects/number-specs id)))]
            [why effect mode] [["visual" params :visual] ["numeric" params :numeric]
                               ["modulated" (cond-> params number (assoc number {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0})) :visual]]
            :let [found (edits {:id fx-id :effect-id id :enabled? true :params effect} mode)]]
      (is (= [] (remove #(= others (:shared-with %)) found)) (str id ", " why))
      (is (not-any? #(= "keyframe" (namespace (:event/type %))) found) (str id ", " why)))
    (is (seq (edits {:id fx-id :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}} :numeric)))))
