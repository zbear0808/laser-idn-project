(ns laser-show.ui-test.keys-test
  "laser-show.views.keys: typing, focus inside a node, and the keys an editor
   claims for its focused descendants. Needs the toolkit but no app."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.hue-canvas :as hue-canvas]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]
            [laser-show.views.keys :as keys])
  (:import [javafx.event Event EventHandler]
           [javafx.scene Node Scene]
           [javafx.scene.control Button CheckBox ComboBox Label Spinner TextArea TextField]
           [javafx.scene.input KeyCode KeyEvent MouseEvent]
           [javafx.scene.layout HBox VBox]
           [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)

(defn- key-on
  ^KeyEvent [target]
  (KeyEvent. nil target KeyEvent/KEY_PRESSED "" "" KeyCode/DELETE false false false false))

(defn- typing? [make]
  (ui/on-fx-thread #(keys/typing-target? (key-on (make)))))

(deftest ^:os-specific typing-target-detects-text-inputs-test
  (testing "text inputs, and editable combos and spinners, take the keys"
    (doseq [[what make] [["a text field" #(TextField.)]
                         ["a text area" #(TextArea.)]
                         ["an editable combo" #(doto (ComboBox.) (.setEditable true))]
                         ["an editable spinner" #(doto (Spinner. 0 10 1) (.setEditable true))]
                         ["an editable combo's editor" #(.getEditor (doto (ComboBox.) (.setEditable true)))]
                         ["an editable spinner's editor" #(.getEditor (doto (Spinner. 0 10 1) (.setEditable true)))]]]
      (is (typing? make) what)))
  (testing "buttons, boxes, a combo or spinner you can't type in, and panes don't"
    (doseq [[what make] [["a button" #(Button.)]
                         ["a check box" #(CheckBox.)]
                         ["a combo" #(ComboBox.)]
                         ["a spinner" #(Spinner. 0 10 1)]
                         ["a pane" #(VBox.)]
                         ["no target" (constantly nil)]]]
      (is (not (typing? make)) what))))

(deftest ^:os-specific focus-within-is-true-for-descendants-test
  (let [nodes (ui/on-fx-thread
               (fn []
                 (let [button (Button. "b")
                       field (TextField.)
                       list-node (doto (VBox. (into-array Node [(HBox. (into-array Node [button field]))]))
                                   (.setFocusTraversable true))
                       other (Button. "other")
                       stage (doto (Stage.)
                               (.setScene (Scene. (VBox. (into-array Node [list-node other])) 200 200))
                               (.show)
                               (.requestFocus))]
                   {:stage stage :button button :field field :list-node list-node :other other})))
        {:keys [stage list-node]} nodes
        focus! (fn [k]
                 (let [^Node n (get nodes k)]
                   (ui/on-fx-thread #(.requestFocus n))
                   (ui/wait-for! #(ui/on-fx-thread (fn [] (.isFocused n))))))
        within? #(ui/on-fx-thread (fn [] (keys/focus-within? list-node)))
        list-target? (fn [k] (ui/on-fx-thread #(keys/list-key-target? list-node (key-on (get nodes k)))))]
    (try
      (focus! :button)
      (is (within?) "a button inside")
      (is (not (ui/on-fx-thread #(.isFocused ^Node list-node))) "which isFocused doesn't see")
      (is (list-target? :button))
      (focus! :list-node)
      (is (within?) "the node itself")
      (is (list-target? :list-node))
      (focus! :field)
      (is (within?) "a text field inside")
      (is (not (list-target? :field)) "but its keys are the field's")
      (focus! :other)
      (is (not (within?)) "a node outside")
      (is (not (list-target? :other)))
      (is (not (ui/on-fx-thread #(keys/focus-within? nil))) "no node")
      (finally
        (ui/on-fx-thread #(.hide ^Stage stage))))))

(deftest ^:os-specific a-click-leaves-an-editable-spinner-test
  (let [[label spinner layout stage]
        (ui/on-fx-thread
         (fn []
           (let [label (Label. "nothing")
                 spinner (doto (Spinner. 0 10 1) (.setEditable true))
                 layout (doto (VBox. (into-array Node [spinner label]))
                          (.addEventFilter MouseEvent/ANY (reify EventHandler (handle [_ e] (keys/leave-text-field-on-click e)))))]
             [label spinner layout (doto (Stage.) (.setScene (Scene. layout 200 200)) (.show) (.requestFocus))])))
        owner #(ui/on-fx-thread (fn [] (.getFocusOwner (.getScene ^Node layout))))]
    (try
      (ui/on-fx-thread #(.requestFocus ^Node spinner))
      (ui/wait-for! #(identical? spinner (owner)))
      (ui/fire-mouse-at! label MouseEvent/MOUSE_PRESSED 1.0 1.0)
      (is (identical? layout (owner)) "to the layout, in a window with no home")
      (finally
        (ui/on-fx-thread #(.hide ^Stage stage))))))

(deftest ^:os-specific a-removed-owners-focus-goes-home-in-a-replaced-layout-test
  (let [[home gone layout ^Scene scene ^Stage stage]
        (ui/on-fx-thread
         (fn []
           (let [old (VBox.)
                 home (doto (Button. "home") (.setFocusTraversable false))
                 gone (TextField.)
                 layout (VBox. (into-array Node [home gone (Button. "next")]))
                 scene (Scene. old 200 200)
                 stage (doto (Stage.) (.setScene scene) (.show) (.requestFocus))]
             (keys/take-focus-from-removed-owners! old)
             (.setRoot scene layout)
             (keys/set-home! home)
             (.requestFocus gone)
             [home gone layout scene stage])))]
    (try
      (ui/on-fx-thread #(.remove (.getChildren ^VBox layout) gone))
      (is (ui/wait-for! #(ui/on-fx-thread (fn [] (identical? home (.getFocusOwner scene))))))
      (finally
        (ui/on-fx-thread #(.hide stage))))))

(deftest ^:os-specific claims-follow-only-the-focus-owners-ancestors-test
  (let [[editor child sibling]
        (ui/on-fx-thread
         (fn []
           (let [child (Button.)
                 editor (VBox. (into-array Node [(HBox. (into-array Node [child]))]))
                 sibling (Button.)
                 dialog (VBox. (into-array Node [editor sibling]))]
             (keys/claim-keys! dialog #{:space})
             (keys/claim-keys! editor #{:left :right})
             (keys/claim-keys! editor #{:right :back_space})
             [editor child sibling])))
        claims (fn [node]
                 (ui/on-fx-thread #(into #{} (filter (partial keys/claims? node))
                                         [:space :left :right :back_space :a])))]
    (is (= #{:space :left :right :back_space} (claims editor) (claims child))
        "nested controls inherit both the editor's declarations and the window's")
    (is (= #{:space} (claims sibling)) "a different part of the window has only the window's key")
    (is (empty? (claims nil)) "no focus owner")))

(defn- canvas-claims [component]
  (let [node (fx/instance component)]
    (into #{} (filter (partial keys/claims? node)) [:left :right :up :down :tab :space])))

(deftest ^:os-specific hue-arrows-follow-editability-without-replacing-the-canvas-test
  (let [desc {:fx/type hue-canvas/hue-canvas :hue 0.0 :on-hue-change {:event/type :chain/update-param}}
        [before during after same-node?]
        (ui/on-fx-thread
         #(let [editable (fx/create-component desc)
                before (canvas-claims editable)
                read-only (fx/advance-component editable (dissoc desc :on-hue-change))
                during (canvas-claims read-only)
                restored (fx/advance-component read-only desc)]
            (try
              [before during (canvas-claims restored) (identical? (fx/instance editable) (fx/instance restored))]
              (finally (fx/delete-component restored)))))]
    (is (= #{:left :right} before after))
    (is (empty? during) "a modulated hue hands the arrows back to keyboard triggers")
    (is same-node? "keeps the same canvas")))

(deftest ^:os-specific spatial-point-editing-keeps-tab-and-the-four-arrows-test
  (let [desc {:fx/type spatial-canvas/spatial-canvas
              :width 300 :height 300
              :bounds {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}
              :points [{:id :center :x 0.0 :y 0.0 :color "white"}]
              :on-point-drag {:event/type :chain/update-spatial-params}}
        [before after] (ui/on-fx-thread
                        #(let [editable (fx/create-component desc)
                               before (canvas-claims editable)
                               view-only (fx/advance-component editable (dissoc desc :on-point-drag))]
                           (try
                             [before (canvas-claims view-only)]
                             (finally (fx/delete-component view-only)))))]
    (is (= #{:left :right :up :down :tab} before))
    (is (= #{:tab} after) "points can still be selected, but can't be nudged")))

(deftest ^:os-specific spatial-arrows-move-the-selected-point-test
  (let [sent (atom [])
        press (fn [code]
                (reset! sent [])
                (ui/on-fx-thread
                 #(let [component (fx/create-component
                                   {:fx/type spatial-canvas/spatial-canvas
                                    :width 300 :height 300
                                    :bounds {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}
                                    :points [{:id :center :x 0.0 :y 0.0 :color "white"}]
                                    :on-point-drag {:event/type :chain/update-spatial-params}})]
                    (try
                      (Event/fireEvent (fx/instance component)
                                       (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false false false false))
                      (finally (fx/delete-component component)))))
                (map (juxt :x :y) @sent))]
    (with-redefs [events/dispatch! #(swap! sent conj %)]
      (is (= [[0.005 0.0]] (press KeyCode/RIGHT)))
      (is (= [[-0.005 0.0]] (press KeyCode/LEFT)))
      (is (= [[0.0 0.005]] (press KeyCode/UP)))
      (is (= [[0.0 -0.005]] (press KeyCode/DOWN))))))
