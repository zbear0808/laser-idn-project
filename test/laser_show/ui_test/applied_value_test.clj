(ns laser-show.ui-test.applied-value-test
  "The applied-value adapter on each control it takes: a change sent once, the value
   that applies shown settle-ms after a refused one, nothing sent by showing it or a
   render; on a number-spinner, typed into too, every other control kind and a gesture/slider. Which views wrap
   which controls is applied-controls-test's."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.number-spinner :as number-spinner]
            [laser-show.views.keys :as keys])
  (:import [javafx.scene Node Scene]
           [javafx.scene.control CheckBox CheckMenuItem ChoiceBox ColorPicker ComboBox MenuButton MenuItem RadioMenuItem
            Slider Spinner TextInputControl ToggleButton]
           [javafx.scene.input KeyCode MouseEvent]
           [javafx.scene.layout StackPane]
           [javafx.scene.paint Color]
           [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- spinner
  [address value limits]
  (assoc limits
         :fx/type number-spinner/number-spinner
         :id "applied-spinner"
         :address address
         :value value
         :pref-width 80
         :on-change (fn [v] {:event/type :test/set-count :value v})))

(def ^:private ui-b-witness
  {:fx/type applied-value/applied-control
   :property :selected
   :address [:test :witness]
   :value false
   :on-change (fn [v] {:event/type :test/witness :value v})
   :desc {:fx/type :check-box :id "applied-witness" :text "Witness"}})

(defn- ui-b-witness-reverts?
  [root]
  (let [^CheckBox box (ui/on-fx-thread #(.lookup ^Node root "#applied-witness"))]
    (ui/on-fx-thread #(.fire box))
    (ui/wait-for! #(not (ui/on-fx-thread (fn [] (.isSelected box)))))))

(def ^:private whole {:min 0 :max 10 :step 1 :whole? true})
(def ^:private halves {:min 0.0 :max 10.0 :step 0.5 :whole? false})
(def ^:private period {:min 0.25 :max 64.0 :step 0.25 :whole? false})

(def ^:private spinner-editor "#applied-spinner .text-field")

(deftest spinner-shows-the-applied-value-test
  (let [sent (atom [])
        steps #(mapv :value (filter (fn [e] (= :test/set-count (:event/type e))) @sent))
        attached (applied-value/attached-count)
        component (volatile! nil)
        render-at! (fn [address value limits]
                     (let [desc {:fx/type :h-box :children [(spinner address value limits) ui-b-witness]}]
                       (ui/on-fx-thread #(vswap! component (fn [c] (if c (fx/advance-component c desc) (fx/create-component desc))))))
                     (ui/sync-fx!))
        render! (partial render-at! [:test :count])]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (render! 3 whole)
      (let [^Node root (fx/instance @component)
            ^Spinner node (ui/on-fx-thread #(.lookup root "#applied-spinner"))
            stage (ui/on-fx-thread #(doto (Stage.)
                                      (.setScene (Scene. (StackPane. (into-array Node [root])) 200 80))
                                      (.show)))
            shown #(ui/on-fx-thread (fn [] (.getValue node)))
            step! (fn [n] (ui/on-fx-thread #(if (pos? n) (.increment node (int n)) (.decrement node (int (- n))))))]
        (try
          (is (= 3 (shown)) "the value that applies, in its value factory")
          (is (= (+ 2 attached) (applied-value/attached-count)))
          (testing "a step that doesn't apply: sent once, then the value that applies"
            (step! 1)
            (is (= [4] (steps)))
            (is (ui/wait-for! #(= 3 (shown))))
            (is (= [4] (steps)) "showing what applies sent nothing"))
          (testing "one that applies stays: a witness edited after it went back, so its wait is over"
            (step! 1)
            (render! 4 whole)
            (is (ui-b-witness-reverts? root))
            (is (= 4 (shown)))
            (is (= [4 4] (steps)) "the render sent nothing"))
          (testing "a step back to a value rendered before is sent too"
            (step! -1)
            (is (= [4 4 3] (steps)))
            (is (ui/wait-for! #(= 4 (shown)))))
          (testing "from whole numbers to decimals: steps are still sent, and the value that applies comes back as its number"
            (render! 4.0 halves)
            (is (= 4.0 (shown)))
            (step! 1)
            (is (= [4 4 3 4.5] (steps)))
            (is (ui/wait-for! #(= 4.0 (shown))))
            (is (instance? Double (shown))))
          (let [robot (ui/robot)
                leave! #(ui/focus! robot "#applied-witness")
                enter! #(ui/press! robot KeyCode/ENTER)
                text #(ui/node-text spinner-editor)]
            (doseq [[value typed how commit! expected] [[4.0 "100" "Enter" enter! [64.0]]
                                                        [4.0 "abc" "Enter" enter! []]
                                                        [4.0 "0.5" "leaving" leave! [0.5]]
                                                        [1.3333 "1.33" "leaving" leave! []]]]
              (testing (str (pr-str typed) " over " value ", then " how)
                (render! value period)
                (let [before (text)]
                  (reset! sent [])
                  (ui/focus! robot "#applied-spinner")
                  (ui/fill! robot spinner-editor typed)
                  (commit!)
                  (leave!)
                  (is (= expected (steps)))
                  (is (ui/wait-for! #(= before (text))) "what applies again: nothing here applies an edit"))))
            (testing "arrows faster than the app renders lose no decimals and add no edit"
              (render! 1.3333 period)
              (reset! sent [])
              (ui/on-fx-thread #(do (.increment node) (.increment node)))
              (is (= [1.5833 1.8333] (steps)))
              (is (ui/wait-for! #(= "1.33" (text)))))
            (testing "half-typed text doesn't land on the next thing the spinner stands for"
              (render! 4.0 period)
              (reset! sent [])
              (ui/focus! robot "#applied-spinner")
              (ui/fill! robot spinner-editor "8")
              (render-at! [:test :other] 4.0 period)
              (is (= "4" (text)))
              (leave!)
              (is (= [] (steps))))
            (testing "Undo is the app's, and the field's own while something is half typed"
              (reset! sent [])
              (ui/focus! robot "#applied-spinner")
              (ui/press! robot KeyCode/SHORTCUT KeyCode/Z)
              (is (= [{:event/type :edit/undo}] @sent))
              (ui/fill! robot spinner-editor "8")
              (ui/press! robot KeyCode/SHORTCUT KeyCode/Z)
              (is (= [{:event/type :edit/undo}] @sent)))
            (testing "in a window with a home, Enter applies and goes there, and Escape puts the text back and goes there"
              (let [witness (ui/on-fx-thread #(.lookup root "#applied-witness"))]
                (ui/on-fx-thread #(keys/set-home! witness))
                (doseq [[key expected] [[KeyCode/ENTER [8.0]] [KeyCode/ESCAPE []]]]
                  (leave!)
                  (render-at! [:test key] 4.0 period)
                  (reset! sent [])
                  (ui/focus! robot "#applied-spinner")
                  (ui/fill! robot spinner-editor "8")
                  (ui/press! robot key)
                  (is (ui/wait-for! #(ui/on-fx-thread (fn [] (.isFocused ^Node witness)))) (str key))
                  (is (= expected (steps)) (str key))
                  (is (ui/wait-for! #(= "4" (text))) (str key))))))
          (finally
            (ui/on-fx-thread #(do (.close ^Stage stage)
                                  (fx/delete-component @component)))))
        (is (= attached (applied-value/attached-count)) "its listener and timer went with it")))))

(def ^:private kinds
  [{:kind :check-box :property :selected :before false :after true
    :desc {:fx/type :check-box :text "Box"}}
   {:kind :radio-button :property :selected :before false :after true
    :desc {:fx/type :radio-button :text "Radio"}}
   {:kind :toggle-button :property :selected :before false :after true
    :desc {:fx/type :toggle-button :text "Toggle"}}
   {:kind :check-menu-item :property :selected :before false :after true :menu? true
    :desc {:fx/type :check-menu-item :text "Check item"}}
   {:kind :radio-menu-item :property :selected :before false :after true :menu? true
    :desc {:fx/type :radio-menu-item :text "Radio item"}}
   {:kind :combo-box :property :value :before :a :after :b
    :desc {:fx/type :combo-box :items [:a :b]}}
   {:kind :choice-box :property :value :before :a :after :b
    :desc {:fx/type :choice-box :items [:a :b]}}
   {:kind :slider :property :value :before 1.0 :after 4.0
    :desc {:fx/type :slider :min 0.0 :max 10.0}}
   {:kind :text-field :property :text :before "Shapes" :after "Shapes!"
    :desc {:fx/type :text-field}}
   {:kind :color-picker :property :value :before Color/RED :after Color/BLUE :sends-its-own? true
    :desc {:fx/type :color-picker}}])

(defn- ui-b-kind-id [kind] (str "applied-" (name kind)))

(defn- ui-b-control
  [{:keys [kind property desc sends-its-own?]} value]
  (cond-> {:fx/type applied-value/applied-control
           :property property
           :address [:test kind]
           :value value
           :desc (assoc desc :id (ui-b-kind-id kind))}
    (not sends-its-own?) (assoc :on-change (fn [v] {:event/type :test/set :kind kind :value v}))))

(defn- ui-b-controls
  [values]
  {:fx/type :v-box
   :children (into [{:fx/type :menu-button
                     :id "applied-menu"
                     :text "Menu"
                     :items (for [k kinds :when (:menu? k)] (ui-b-control k (values (:kind k))))}]
                   (concat (for [k kinds :when (not (:menu? k))] (ui-b-control k (values (:kind k))))
                           [ui-b-witness]))})

(defn- ui-b-owner
  [root {:keys [kind menu?]}]
  (let [id (ui-b-kind-id kind)]
    (if menu?
      (some (fn [^MenuItem i] (when (= id (.getId i)) i)) (.getItems ^MenuButton (.lookup ^Node root "#applied-menu")))
      (.lookup ^Node root (str "#" id)))))

(defn- ui-b-shown
  [owner property]
  (ui/on-fx-thread
   #(case property
      :selected (condp instance? owner
                  CheckMenuItem (.isSelected ^CheckMenuItem owner)
                  RadioMenuItem (.isSelected ^RadioMenuItem owner)
                  ToggleButton (.isSelected ^ToggleButton owner)
                  CheckBox (.isSelected ^CheckBox owner))
      :value (condp instance? owner
               ComboBox (.getValue ^ComboBox owner)
               ChoiceBox (.getValue ^ChoiceBox owner)
               Slider (.getValue ^Slider owner)
               ColorPicker (.getValue ^ColorPicker owner))
      :text (.getText ^TextInputControl owner))))

(defn- ui-b-edit!
  [owner value]
  (ui/on-fx-thread
   #(condp instance? owner
      CheckBox (.fire ^CheckBox owner)
      ToggleButton (.fire ^ToggleButton owner)
      CheckMenuItem (.setSelected ^CheckMenuItem owner (boolean value))
      RadioMenuItem (.setSelected ^RadioMenuItem owner (boolean value))
      ComboBox (.select (.getSelectionModel ^ComboBox owner) value)
      ChoiceBox (.setValue ^ChoiceBox owner value)
      Slider (.setValue ^Slider owner (double value))
      ColorPicker (.setValue ^ColorPicker owner value)
      TextInputControl (.appendText ^TextInputControl owner (subs (str value) (count (.getText ^TextInputControl owner)))))))

(deftest each-control-kind-shows-the-applied-value-test
  (let [sent (atom [])
        sends (fn [kind] (mapv :value (filter #(= kind (:kind %)) @sent)))
        before (into {} (map (juxt :kind :before)) kinds)
        after (into {} (map (juxt :kind :after)) kinds)
        attached (applied-value/attached-count)
        component (volatile! nil)
        render! (fn [values]
                  (ui/on-fx-thread #(vswap! component (fn [c] (if c
                                                                (fx/advance-component c (ui-b-controls values))
                                                                (fx/create-component (ui-b-controls values))))))
                  (ui/sync-fx!))]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (render! before)
      (let [root (fx/instance @component)
            stage (ui/on-fx-thread #(doto (Stage.)
                                      (.setScene (Scene. (StackPane. (into-array Node [root])) 300 400))
                                      (.show)))
            owners (into {} (map (juxt :kind #(ui/on-fx-thread (fn [] (ui-b-owner root %))))) kinds)
            shown (fn [{:keys [kind property]}] (ui-b-shown (owners kind) property))]
        (try
          (is (= (+ attached (count kinds) 1) (applied-value/attached-count)))
          (testing "each shows the value that applies"
            (doseq [k kinds]
              (is (= (:before k) (shown k)) (name (:kind k)))))
          (testing "an edit that doesn't apply: sent once, then the value that applies, which sends nothing"
            (doseq [{:keys [kind]} kinds]
              (ui-b-edit! (owners kind) (after kind)))
            (doseq [{:keys [kind sends-its-own?]} kinds]
              (is (= (if sends-its-own? [] [(after kind)]) (sends kind)) (name kind)))
            (is (ui/wait-for! #(every? (fn [k] (= (:before k) (shown k))) kinds))
                (pr-str (mapv (juxt :kind shown) kinds)))
            (doseq [{:keys [kind sends-its-own?]} kinds]
              (is (= (if sends-its-own? [] [(after kind)]) (sends kind)) (str (name kind) ": showing what applies sent nothing"))))
          (testing "one that applies stays, and its render sends nothing: a witness edited after them went back, so their waits are over"
            (reset! sent [])
            (doseq [{:keys [kind]} kinds]
              (ui-b-edit! (owners kind) (after kind)))
            (render! after)
            (is (ui-b-witness-reverts? root))
            (doseq [{:keys [kind sends-its-own?] :as k} kinds]
              (is (= (after kind) (shown k)) (name kind))
              (is (= (if sends-its-own? [] [(after kind)]) (sends kind)) (name kind))))
          (finally
            (ui/on-fx-thread #(do (.close ^Stage stage)
                                  (fx/delete-component @component)))))
        (is (= attached (applied-value/attached-count)) "their listeners and timers went with them")))))

(defn- ui-b-gesture-slider
  [value]
  {:fx/type applied-value/applied-control
   :property :value
   :address [:test :level]
   :value value
   :desc {:fx/type gesture/slider
          :id "applied-gesture-slider"
          :min 0.0
          :max 10.0
          :pref-width 200
          :gesture {:label "Adjust level" :source-id [:test :level]
                    :on-value-changed {:event/type :test/set-level}}}})

(deftest gesture-slider-shows-the-applied-value-after-its-press-test
  (let [sent (atom [])
        levels #(mapv :fx/event (filter (fn [e] (= :test/set-level (:event/type e))) @sent))
        types #(into [] (comp (map :event/type) (remove #{:test/witness})) @sent)
        component (volatile! nil)]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (ui/on-fx-thread #(vreset! component (fx/create-component {:fx/type :v-box
                                                                 :children [(ui-b-gesture-slider 2.0) ui-b-witness]})))
      (let [^Node root (fx/instance @component)
            ^Slider slider (ui/on-fx-thread #(.lookup root "#applied-gesture-slider"))
            stage (ui/on-fx-thread #(doto (Stage.)
                                      (.setScene (Scene. (StackPane. (into-array Node [root])) 300 80))
                                      (.show)))
            shown #(ui/on-fx-thread (fn [] (.getValue slider)))]
        (try
          (is (== 2.0 (shown)))
          (testing "while pressed, the slider keeps what the user drags to, past settle-ms: an unpressed witness edited after it went back"
            (ui/fire-mouse-at! slider MouseEvent/MOUSE_PRESSED 5 5)
            (ui/on-fx-thread #(.setValue slider 6.0))
            (is (ui-b-witness-reverts? root))
            (is (== 6.0 (shown)))
            (is (= [6.0] (levels)) "the slider sends its own edit, once"))
          (testing "released, the press ends, and settle-ms later it shows what applies"
            (ui/fire-mouse-at! slider MouseEvent/MOUSE_RELEASED 5 5)
            (is (ui/wait-for! #(== 2.0 (shown))))
            (is (= [:history/begin-transaction :test/set-level :history/commit-transaction] (types))
                "showing what applies sent nothing"))
          (finally
            (ui/on-fx-thread #(do (.close ^Stage stage)
                                  (fx/delete-component @component)))))))))
