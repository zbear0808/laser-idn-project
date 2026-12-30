(ns laser-show.ui-test.color-picker-test
  "The colour pickers: a pick sends :color [r g b] as plain data, stored on the effect
   it names (in the selected keyframe while keyframes are on), one undo step; a refused
   pick shows what applies; an open palette's colour is a preview; an off modulator
   shows its static value."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.walk :as cwalk]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.chain.params :as params]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.parameter-controls :as param-controls])
  (:import [javafx.event ActionEvent]
           [javafx.scene Node Scene]
           [javafx.scene.control ColorPicker]
           [javafx.scene.layout StackPane]
           [javafx.scene.paint Color]
           [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- shown
  ^Color [^ColorPicker picker]
  (ui/on-fx-thread #(.getValue picker)))

(defn- java-objects
  [x]
  (let [found (atom [])]
    (cwalk/postwalk #(do (when (and (some? %) (.startsWith (.getName (class %)) "javafx.")) (swap! found conj %)) %) x)
    @found))

(def ^:private white {:red 1.0 :green 1.0 :blue 1.0})

(deftest picker-sends-a-plain-colour-and-shows-what-applies-test
  (let [sent (atom [])
        attached (applied-value/attached-count)
        template {:event/type :test/set-color :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]}
        desc {:fx/type param-controls/color-picker :id "test-picker" :current-params white :event template}]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (let [component (ui/on-fx-thread #(fx/create-component desc))
            ^ColorPicker picker (fx/instance component)
            stage (ui/on-fx-thread #(doto (Stage.)
                                      (.setScene (Scene. (StackPane. (into-array Node [picker])) 300 200))
                                      (.show)))]
        (try
          (is (= Color/WHITE (shown picker)) "the colour that applies")
          (is (= (inc attached) (applied-value/attached-count)))
          (testing "a pick: its colour, once, as plain data; then, as nothing applied it, the colour that applies"
            (ui/on-fx-thread #(ui/pick-color! picker Color/RED))
            (is (= [(assoc template :color [1.0 0.0 0.0])] @sent))
            (is (empty? (java-objects @sent)))
            (is (ui/wait-for! #(= Color/WHITE (shown picker)))))
          (testing "a colour shown while its popup is open is a preview: not sent, and kept until it closes"
            (reset! sent [])
            (ui/on-fx-thread #(do (.show picker) (.setValue picker Color/BLUE)))
            (Thread/sleep (+ applied-value/settle-ms 200))
            (is (= Color/BLUE (shown picker)) "not put back while it is open")
            (is (= [] @sent))
            (ui/on-fx-thread #(do (.fireEvent picker (ActionEvent.)) (.hide picker)))
            (is (= [(assoc template :color [0.0 0.0 1.0])] @sent) "its colour, once")
            (is (ui/wait-for! #(= Color/WHITE (shown picker))) "then, closed, the colour that applies"))
          (finally
            (ui/on-fx-thread #(do (.close ^Stage stage)
                                  (fx/delete-component component)))))
        (is (= attached (applied-value/attached-count)) "its listener and timer went with it")))))

(defn- picker
  ^ColorPicker []
  (first (ui/query-all "#set-color-picker")))

(defn- effect [] (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0)))
(defn- stored [] (select-keys (:params (effect)) [:red :green :blue]))
(defn- open-set-color!
  [fx]
  (events/write-state! tg/with-fx [0 0] {:active? false :items [fx]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (picker))))

(deftest set-color-picker-stores-a-plain-colour-test
  (open-set-color! {:id (random-uuid) :effect-id :set-color :enabled? true :params white})
  (is (= Color/WHITE (shown (picker))))
  (let [sent (atom [])
        dispatch events/dispatch!
        before (fixtures/undo-depth)]
    (with-redefs [events/dispatch! (fn [e] (swap! sent conj e) (dispatch e))]
      (ui/on-fx-thread #(ui/pick-color! (picker) Color/RED))
      (is (ui/wait-for! #(and (= {:red 1.0 :green 0.0 :blue 0.0} (stored)) (= Color/RED (shown (picker)))))
          "the colour, stored and shown"))
    (let [edits (filter :color @sent)]
      (is (= [[1.0 0.0 0.0]] (map :color edits)) "one edit, the colour as plain data")
      (is (empty? (java-objects edits)) "no JavaFX object in it"))
    (is (= (inc before) (fixtures/undo-depth)) "one undo step")
    (testing "Undo shows the colour before"
      (events/dispatch! {:event/type :edit/undo})
      (is (ui/wait-for! #(and (= white (stored)) (= Color/WHITE (shown (picker)))))))))

(deftest set-color-editor-shows-a-modulator-that-is-off-test
  (open-set-color! {:id (random-uuid) :effect-id :set-color :enabled? true
                    :params {:red {:type :sine :active? false :min 0.0 :max 1.0 :period 1.0 :value 0.25}
                             :green 1.0 :blue 1.0}})
  (let [swatch-style #(let [^Node n (first (ui/query-all "#set-color-swatch"))] (ui/on-fx-thread (fn [] (.getStyle n))))]
    (is (ui/wait-for! #(.contains ^String (swatch-style) "rgb(63,255,255)")))
    (is (= [0.25 1.0 1.0] (let [c (shown (picker))] [(.getRed c) (.getGreen c) (.getBlue c)])))))

(deftest set-color-picker-edits-the-selected-keyframe-test
  (let [frames #(mapv (fn [kf] (select-keys (:params kf) [:red :green :blue])) (get-in (effect) [:keyframe-modulator :keyframes]))]
    (open-set-color! {:id (random-uuid) :effect-id :set-color :enabled? true :params white
                      :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                           :keyframes [{:position 0.0 :params white} {:position 1.0 :params white}]}})
    (fixtures/select-keyframe! (:id (effect)) 1)
    (is (ui/wait-for! #(= "Selected: Keyframe 2 @ 100%" (ui/node-text ".keyframe-panel-actions .label-secondary"))))
    (ui/on-fx-thread #(ui/pick-color! (picker) Color/LIME))
    (is (ui/wait-for! #(and (= [white {:red 0.0 :green 1.0 :blue 0.0}] (frames)) (= Color/LIME (shown (picker)))))
        "the selected keyframe's colour")
    (is (= white (stored)) "the effect's own colour stays")
    (testing "and the keyframe panel's picker, beside the lane that shows the colours"
      (is (= "● Color" (ui/combo-text "#keyframe-param")))
      (is (nil? (ui/query "#keyframe-value")))
      (ui/on-fx-thread #(ui/pick-color! (first (ui/query-all "#keyframe-color")) Color/BLUE))
      (is (ui/wait-for! #(and (= [white {:red 0.0 :green 0.0 :blue 1.0}] (frames)) (= Color/BLUE (shown (picker)))))))))

(deftest unapplied-pick-shows-the-colour-that-applies-test
  (open-set-color! {:id (random-uuid) :effect-id :set-color :enabled? true :params white})
  (with-redefs [params/handle-update-color-param (fn [state _config _event] state)]
    (ui/on-fx-thread #(ui/pick-color! (picker) Color/BLUE))
    (events/flush!)
    (is (ui/wait-for! #(= Color/WHITE (shown (picker)))) "the colour that applies again")
    (is (= white (stored)))))

(deftest pick-queued-behind-a-reorder-colours-its-own-effect-test
  (doseq [[what keyframes] [["the effect's own colour" nil]
                            ["the selected keyframe's" {:enabled? true :driver :time :period 4.0 :time-unit :beats
                                                        :loop-mode :loop
                                                        :keyframes [{:position 0.0 :params white} {:position 1.0 :params white}]}]]]
    (testing what
      (let [a (random-uuid)
            b (random-uuid)
            set-color (fn [id] (cond-> {:id id :effect-id :set-color :enabled? true :params white}
                                 keyframes (assoc :keyframe-modulator keyframes)))
            items #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items))
            colour-of (fn [id] (let [fx (some #(when (= id (:id %)) %) (items))]
                                 (select-keys (if keyframes (get-in fx [:keyframe-modulator :keyframes 1 :params]) (:params fx))
                                              [:red :green :blue])))]
        (events/write-state! #(-> %
                                  (tg/with-fx [0 0] {:active? false :items [(set-color a) (set-color b)]})
                                  (assoc-in [:list-ui [:effect-chain 0 0]] {:selected-ids #{a} :last-selected-id a})))
        (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
        (ui/wait-for! #(some? (picker)))
        (when keyframes
          (fixtures/select-keyframe! a 1)
          (is (ui/wait-for! #(= "Selected: Keyframe 2 @ 100%" (ui/node-text ".keyframe-panel-actions .label-secondary")))))
        (ui/on-fx-thread #(do (events/dispatch! {:event/type :chain/set-items :domain :effect-chains :entity-key (tg/fid 0 0)
                                                 :items [(set-color b) (set-color a)]})
                              (ui/pick-color! (picker) Color/RED)))
        (is (ui/wait-for! #(= {:red 1.0 :green 0.0 :blue 0.0} (colour-of a))) "A's colour, A now second")
        (is (= [b a] (mapv :id (items))))
        (is (= white (colour-of b)) "B's, in A's old place, stays")
        (is (ui/wait-for! #(= Color/RED (shown (picker)))) "and A's editor shows it")
        (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
        (ui/wait-for! #(nil? (picker)))))))
