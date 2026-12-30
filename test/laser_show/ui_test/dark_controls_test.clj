(ns laser-show.ui-test.dark-controls-test
  "Stop, E-STOP and BLACKOUT through the controls a performer uses:
   what a start lights after Stop and
   after BLACKOUT, that nothing lights during E-STOP, the toolbar's E-STOP and
   BLACKOUT on every tab, E-STOP's hold, and Escape."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.events.core :as events]
            [laser-show.events.helpers :as h]
            [laser-show.common.notice :as notice]
            [laser-show.state.core :as state]
            [laser-show.state.grid :as grid-layout]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.root :as root])
  (:import [com.sun.javafx.stage WindowHelper]
           [com.sun.javafx.tk FocusCause]
           [javafx.collections FXCollections]
           [javafx.event Event]
           [javafx.scene Node Scene]
           [javafx.scene.control Button CheckBox ColorPicker ComboBox MenuButton ScrollPane Slider Spinner Tab TabPane TableColumn
            TableView TextArea TextField TitledPane ToggleButton Tooltip]
           [javafx.scene.input KeyCode KeyEvent MouseEvent]
           [javafx.scene.layout Pane VBox]
           [javafx.scene.robot Robot]
           [javafx.stage Stage]
           [org.testfx.api FxRobot]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- dark-controls-playing? [] (true? (get-in (state/get-raw-state) [:playback :playing?])))
(defn- dark-controls-cues
  []
  (let [s (state/get-raw-state)]
    (set (keep #(grid-layout/slot-of s %) (keys (get-in s [:playback :active-cues]))))))
(defn- dark-controls-estop? [] (true? (get-in (state/get-raw-state) [:vibe-runtime :estop?])))
(defn- dark-controls-blackout? [] (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?])))

(deftest start-after-stop-plays-alone-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/click! robot "#grid-cell-1-0")
    (ui/wait-for! #(= #{[0 0] [1 0]} (dark-controls-cues)))
    (events/dispatch! {:event/type :transport/stop})
    (ui/wait-for! #(not (dark-controls-playing?)))
    (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-0" "grid-cell-held"))
    (testing "a cell started after Stop plays alone: the held cues are let go (R3)"
      (ui/click! robot "#grid-cell-2-0")
      (ui/wait-for! #(and (dark-controls-playing?) (= #{[2 0]} (dark-controls-cues))))
      (ui/wait-for! #(ui/has-style-class? "#grid-cell-2-0" "grid-cell-active"))
      (ui/wait-for! #(not-any? (fn [cell] (or (ui/has-style-class? cell "grid-cell-held")
                                              (ui/has-style-class? cell "grid-cell-active")))
                               ["#grid-cell-0-0" "#grid-cell-1-0"]))
      (ui/wait-for! #(not (ui/visible? "#output-held-chip"))))))

(deftest grid-click-during-estop-waits-held-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (events/dispatch! {:event/type :vibe/press :role :estop :src :pad})
    (ui/wait-for! #(and (dark-controls-estop?) (empty? (dark-controls-cues))))
    (testing "a click during E-STOP joins the held cues, and nothing lights (R8)"
      (ui/click! robot "#grid-cell-1-0")
      (ui/wait-for! #(= #{[1 0]} (dark-controls-cues)))
      (is (not (dark-controls-playing?)))
      (ui/wait-for! #(ui/has-style-class? "#grid-cell-1-0" "grid-cell-held")))
    (testing "Play is refused, with the notice (R9)"
      (events/dispatch! {:event/type :transport/play})
      (ui/wait-for! #(= notice/estop-hint (get-in (state/get-raw-state) [:ui :notice :text])))
      (is (not (dark-controls-playing?)))
      (is (dark-controls-estop?)))))

(defn- dark-controls-hold!
  [robot ms]
  (ui/press-node! robot "#estop-btn")
  (let [kept? (ui/holds-for! ms dark-controls-estop?)]
    (ui/release-node! robot "#estop-btn")
    kept?))

(deftest toolbar-estop-goes-dark-on-every-tab-test
  (let [robot (ui/robot)]
    (doseq [{:keys [id]} root/main-tabs]
      (testing (name id)
        (events/write-state! assoc-in [:vibe-runtime :estop?] false)
        (events/dispatch! {:event/type :ui/set-active-tab :tab-id id})
        (events/dispatch! {:event/type :grid/activate-key :key (tg/ck 0 0)})
        (ui/wait-for! #(and (dark-controls-playing?) (= id (get-in (state/get-raw-state) [:ui :active-tab]))))
        (ui/assert-text! "#estop-btn" "E-STOP")
        (ui/mouse-click! robot "#estop-btn")
        (ui/wait-for! #(and (dark-controls-estop?) (not (dark-controls-playing?)) (empty? (dark-controls-cues))))
        (ui/assert-text! "#estop-btn" "E-STOP ON · hold 1 s")
        (ui/wait-for! #(ui/has-style-class? "#estop-btn" "estop-btn-on"))
        (ui/assert-text! "#output-held-chip" "E-STOP")))))

(deftest toolbar-blackout-goes-dark-on-every-tab-test
  (let [robot (ui/robot)]
    (doseq [{:keys [id]} root/main-tabs]
      (testing (name id)
        (events/dispatch! {:event/type :ui/set-active-tab :tab-id id})
        (events/dispatch! {:event/type :grid/activate-key :key (tg/ck 0 0)})
        (ui/wait-for! #(and (dark-controls-playing?) (= id (get-in (state/get-raw-state) [:ui :active-tab]))))
        (ui/wait-for! #(not (ui/has-style-class? "#blackout-btn" "blackout-btn-on")))
        (ui/mouse-click! robot "#blackout-btn")
        (ui/wait-for! #(and (dark-controls-blackout?) (not (dark-controls-playing?))))
        (ui/wait-for! #(ui/has-style-class? "#blackout-btn" "blackout-btn-on"))
        (ui/assert-text! "#output-held-chip" "BLACKOUT · 1 cue held")
        (events/dispatch! {:event/type :transport/play})
        (ui/wait-for! #(and (dark-controls-playing?) (not (dark-controls-blackout?))))
        (events/write-state! update :playback assoc :active-cues {} :playing? false)))))

(deftest blackout-stays-dark-until-something-starts-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (ui/mouse-click! robot "#blackout-btn")
    (ui/wait-for! #(and (dark-controls-blackout?) (not (dark-controls-playing?))))
    (testing "a second press: still dark"
      (ui/mouse-click! robot "#blackout-btn")
      (is (events/flush!))
      (is (ui/holds-for! 300 #(and (dark-controls-blackout?) (not (dark-controls-playing?)))))
      (is (= #{[0 0]} (dark-controls-cues)) "the cue is held"))
    (testing "a cell started after it brings the held cue back with it, and BLACKOUT is over"
      (ui/click! robot "#grid-cell-1-0")
      (ui/wait-for! #(and (dark-controls-playing?) (= #{[0 0] [1 0]} (dark-controls-cues))))
      (ui/wait-for! #(not (dark-controls-blackout?)))
      (ui/wait-for! #(not (ui/has-style-class? "#blackout-btn" "blackout-btn-on"))))))

(deftest toolbar-estop-hold-clears-it-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (ui/mouse-click! robot "#estop-btn")
    (ui/wait-for! dark-controls-estop?)
    (testing "a 0.3 s press: still on, and the notice says how"
      (is (dark-controls-hold! robot 300))
      (ui/wait-for! #(= notice/estop-hint (get-in (state/get-raw-state) [:ui :notice :text])))
      (is (events/flush!))
      (is (dark-controls-estop?))
      (is (not (dark-controls-playing?))))
    (testing "held 1.2 s, the hold bar shows; the release clears it and brings nothing back"
      (ui/press-node! robot "#estop-btn")
      (ui/wait-for! #(ui/visible? "#estop-hold-bar"))
      (ui/wait-for! #(ui/has-style-class? "#estop-btn" "estop-btn-held"))
      (is (ui/holds-for! 1200 #(and (dark-controls-estop?) (not (dark-controls-playing?)))))
      (ui/release-node! robot "#estop-btn")
      (ui/wait-for! #(not (dark-controls-estop?)))
      (is (events/flush!))
      (is (not (dark-controls-playing?)))
      (is (= #{} (dark-controls-cues)) "every cue was let go")
      (ui/assert-text! "#estop-btn" "E-STOP")
      (ui/wait-for! #(not (ui/visible? "#estop-hold-bar"))))))

(deftest focus-loss-during-the-hold-never-clears-test
  (let [robot (ui/robot)]
    (ui/mouse-click! robot "#estop-btn")
    (ui/wait-for! dark-controls-estop?)
    (ui/press-node! robot "#estop-btn")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) [:vibe-runtime :held :estop])))
    (events/dispatch! {:event/type :trigger/window-focus :fx/event false})
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:vibe-runtime :held :estop])))
    (is (ui/holds-for! 1100 dark-controls-estop?))
    (ui/release-node! robot "#estop-btn")
    (is (events/flush!))
    (is (dark-controls-estop?) "the hold went with the focus: its release clears nothing")
    (testing "in the timeline editor too"
      (show-editor/new-show-from-cue! 0 0)
      (let [stage (ui/stage-titled "Timeline Editor")
            focus! (fn [gained?]
                     (ui/on-fx-thread #(.changedFocused (WindowHelper/getPeerListener stage) gained?
                                                        (if gained? FocusCause/ACTIVATED FocusCause/DEACTIVATED)))
                     (ui/sync-fx!))]
        (focus! true)
        (ui/press-node! robot "#timeline-estop-btn")
        (ui/wait-for! #(some? (get-in (state/get-raw-state) [:vibe-runtime :held :estop])))
        (focus! false)
        (is (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:vibe-runtime :held :estop]))))
        (ui/release-node! robot "#timeline-estop-btn")
        (is (events/flush!))
        (is (dark-controls-estop?))))))

(deftest ^:os-specific escape-turns-blackout-on-test
  (let [robot (ui/robot)]
    (testing "with nothing playing, and again"
      (ui/focus! robot "#main-layout")
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! dark-controls-blackout?)
      (ui/press! robot KeyCode/ESCAPE)
      (is (events/flush!))
      (is (ui/holds-for! 200 dark-controls-blackout?)))
    (testing "while playing"
      (ui/click! robot "#grid-cell-0-0")
      (ui/wait-for! #(and (dark-controls-playing?) (not (dark-controls-blackout?))))
      (ui/focus! robot "#main-layout")
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! #(and (dark-controls-blackout?) (not (dark-controls-playing?))))
      (is (not (dark-controls-estop?)))
      (is (= #{[0 0]} (dark-controls-cues)) "the cue is held"))))

(def ^:private dark-controls-windows
  [["Cue Chain Editor" :cue-chain-editor {:event/type :cue-chain/open-editor :col 0 :row 0}]
   ["Effects Chain" :effect-chain-editor {:event/type :effect-chain/open-editor :col 0 :row 0}]
   ["Steps" :step-grid-editor {:event/type :target-steps/add :cue-key (tg/ck 0 0)}]
   ["Reroute" :reroute-editor {:event/type :ui/open-dialog :dialog-id :reroute-editor :data {:cue-key (tg/ck 0 0)}}]
   ["Controls" :trigger-editor {:event/type :ui/open-dialog :dialog-id :trigger-editor :data {:col 0 :row 0 :cell-mode :cue}}]
   ["Timeline Editor" :timeline-cue-editor {:event/type :shows/new-from-cue :col 0 :row 0}]])

(deftest ^:os-specific escape-blacks-out-in-every-window-test
  (let [robot (ui/robot)
        lit! #(do (events/write-state! assoc-in [:vibe-runtime :blackout?] false)
                  (dark-latch/release! (dark-latch/generation)))]
    (doseq [[title dialog-id open] dark-controls-windows]
      (testing title
        (events/dispatch! open)
        (ui/wait-for! #(some? (ui/stage-titled title)))
        (let [stage (ui/stage-titled title)
              root (ui/on-fx-thread #(.getRoot (.getScene stage)))
              tip (ui/on-fx-thread #(Tooltip. "resting on a button"))]
          (ui/on-fx-thread #(do (.toFront stage) (.requestFocus stage)))
          (when (= :cue-chain-editor dialog-id)
            (testing "an open list's Escape closes it and does no more"
              (let [^ComboBox combo (ui/first-node "#cue-trigger-mode")
                    open? #(ui/on-fx-thread (fn [] (.isShowing combo)))]
                (ui/focus! robot "#cue-trigger-mode")
                (lit!)
                (ui/on-fx-thread #(.show combo))
                (ui/wait-for! open?)
                (ui/press! robot KeyCode/ESCAPE)
                (ui/wait-for! #(not (open?)))
                (is (events/flush!))
                (is (not (or (dark-controls-blackout?) (dark-latch/engaged?)))))))
          (ui/on-fx-thread #(.requestFocus root))
          (ui/wait-for! #(ui/on-fx-thread (fn [] (and (.isFocused stage) (identical? root (.getFocusOwner (.getScene root)))))))
          (lit!)
          (ui/on-fx-thread #(.show tip stage))
          (ui/wait-for! #(ui/on-fx-thread (fn [] (.isShowing tip))))
          (ui/press! robot KeyCode/ESCAPE)
          (is (dark-latch/engaged?) "latched at the key press, a tooltip showing")
          (is (not (ui/on-fx-thread #(.isShowing tip))) "which goes")
          (ui/wait-for! dark-controls-blackout?)
          (is (ui/on-fx-thread #(.isShowing stage)) "and the window stays open")
          (events/dispatch! {:event/type :ui/close-dialog :dialog-id dialog-id})
          (ui/wait-for! #(nil? (ui/stage-titled title))))))
    (dark-latch/release! (dark-latch/generation))))

(defn- unfocus!
  [^Scene scene]
  (let [set-owner (doto (.getDeclaredMethod Scene "setFocusOwner" (into-array Class [Node Boolean/TYPE])) (.setAccessible true))]
    (.invoke set-owner scene (object-array [nil false]))))

(defn- added-controls
  []
  (let [items (fn [] (FXCollections/observableArrayList ^java.util.Collection ["a" "b"]))]
    {:combo (doto (ComboBox. (items)) (-> .getSelectionModel .selectFirst))
     :typing-combo (doto (ComboBox. (items)) (.setEditable true))
     :picker (ColorPicker.)
     :spinner (Spinner. 0 10 1)
     :typing-spinner (doto (Spinner. 0 10 1) (.setEditable true))
     :text (TextField. "text")
     :area (TextArea. "text")
     :button (Button. "b")
     :toggle (ToggleButton. "t")
     :check (CheckBox. "c")
     :slider (Slider.)
     :table (doto (TableView. (items)) (-> .getColumns (.add (TableColumn. "col"))))
     :tabs (TabPane. (into-array Tab [(Tab. "one") (Tab. "two")]))
     :titled (TitledPane. "more" (Button. "in"))
     :scroll (ScrollPane. (Button. "in"))}))

(defn- dark-controls-select-two-clips!
  []
  (events/dispatch! {:event/type :ui/show-panel :panel :timeline/preset})
  (doseq [size [0.3 0.9]]
    (events/dispatch! {:event/type :timeline/add-preset-to-track :item-id :square :start (* 100.0 size) :params {:size size}}))
  (events/flush!)
  (let [state (state/get-raw-state)
        items (get-in state [:chains :shows (get-in state [:ui :dialogs :timeline-cue-editor :show-id]) :items])]
    (events/dispatch! {:event/type :timeline/select-items :ids (map :id (filter #(= :square (:preset-id %)) items))})))

(def ^:private dark-controls-focus-rows
  [{:window "Laser Show" :own ["#main-layout" "#bpm-input" "#preview-layout-selector"] :menu-bar "#transport-menu"}
   {:window "Laser Show" :tab :vibes :menus ["#vibe-add"]}
   {:window "Laser Show" :tab :shows :own ["#shows-table"]}
   {:window "Laser Show" :tab :projectors :own ["#safety-canvas" "#list-editor-projector-effects-a"]
    :menus ["#projector-add-effect-menu" "#safety-copy-menu"]}
   {:window "Laser Show" :tab :settings :own ["#keyboard-enabled" "#midi-clock-input"]}
   {:window "Effects Chain" :open {:event/type :effect-chain/open-editor :col 0 :row 0}
    :own ["#set-color-picker" "#keyframe-param" "#keyframe-enabled" "#list-editor-effect-chain-0-0"]}
   {:window "Timeline Editor" :open {:event/type :shows/new-from-cue :col 0 :row 0}
    :own ["#timeline-canvas" "#timeline-tc-fps" "#timeline-tempo-lock-button"] :menus ["#timeline-quantize-menu"]
    :boxes ["#timeline-length" "#timeline-loop-range"]
    :menu-box ["#timeline-overflow" "#timeline-overflow-loop-range-field"] :not-added [:text :area :typing-spinner]}
   {:window "Timeline Editor" :open {:event/type :shows/new-from-cue :col 0 :row 0}
    :then dark-controls-select-two-clips!
    :cancels {"#timeline-clips-color" 1 "#param-size-slider" 1 "#timeline-clips-length" 2 "#param-size-field" 2}}])

(def ^:private dark-controls-effect #uuid "00000000-0000-0000-0000-0000000000e1")

(def ^:private dark-controls-lit-show
  #(-> %
       (assoc-in [:chains :projector-effects :a :items]
                 [{:id dark-controls-effect :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}}])
       (assoc :projectors (into {} (for [id [:a :b]]
                                     [id {:name (name id) :host "127.0.0.1" :port 7255 :service-id 1 :enabled? true
                                          :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}])))
       (assoc-in [:projector-ui :active-projector] :a)
       (tg/with-fx [0 0] {:active? false
                          :items [{:id (random-uuid) :effect-id :set-color :enabled? true :params {:red 1.0 :green 1.0 :blue 1.0}
                                   :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                                        :keyframes [{:position 0.0 :params {:red 1.0 :green 1.0 :blue 1.0}}]}}]})))

(deftest ^:os-specific escape-blacks-out-from-every-focus-owner-test
  (let [robot (ui/robot)
        ^Robot keyboard (ui/on-fx-thread #(Robot.))
        down! #(do (ui/on-fx-thread (fn [] (.keyPress keyboard KeyCode/ESCAPE))) (ui/sync-fx!) (is (events/flush!)))
        up! #(do (ui/on-fx-thread (fn [] (.keyRelease keyboard KeyCode/ESCAPE))) (ui/sync-fx!))
        lit! #(do (events/write-state! update :vibe-runtime assoc :blackout? false :estop? false)
                  (dark-latch/release! (dark-latch/generation)))
        dark (fn [] [(dark-latch/engaged?) (dark-controls-blackout?)])
        in-window (fn [^Stage stage selector] (ui/on-fx-thread #(.lookup (.getRoot (.getScene stage)) selector)))
        goes-dark! (fn [label]
                     (lit!)
                     (down!)
                     (is (= [true true] (dark)) (str label ": one press"))
                     (lit!)
                     (down!)
                     (is (= [false false] (dark)) (str label ": held down, nothing more"))
                     (up!))
        focus! (fn [^Stage stage ^Node node]
                 (ui/on-fx-thread #(do (.toFront stage) (.requestFocus stage) (.requestFocus node)))
                 (ui/wait-for! #(ui/on-fx-thread (fn [] (and (.isFocused stage) (identical? node (.getFocusOwner (.getScene stage))))))))]
    (events/write-state! dark-controls-lit-show)
    (doseq [{:keys [window tab open then own menus menu-bar boxes menu-box cancels not-added]} dark-controls-focus-rows]
      (when tab (events/dispatch! {:event/type :ui/set-active-tab :tab-id tab}))
      (when open (events/dispatch! open))
      (when then
        (ui/wait-for! #(some? (ui/stage-titled window)))
        (then))
      (ui/wait-for! #(and (some? (ui/stage-titled window)) (every? (partial in-window (ui/stage-titled window)) (concat own menus (keys cancels)))))
      (let [stage (ui/stage-titled window)]
        (testing (str window (some->> tab name (str ", ")))
          (doseq [selector own]
            (when (= selector "#list-editor-effect-chain-0-0")
              (events/write-state! assoc-in [:list-ui [:effect-chain 0 0]] {}))
            (focus! stage (in-window stage selector))
            (goes-dark! selector))
          (doseq [selector menus
                  :let [^MenuButton button (in-window stage selector)]]
            (ui/on-fx-thread #(do (.toFront stage) (.requestFocus stage)))
            (ui/wait-for! #(ui/on-fx-thread (fn [] (not (.isDisabled button)))))
            (ui/scroll-into-view! selector)
            (ui/on-fx-thread #(do (when (.isFocusTraversable button) (.requestFocus button)) (.show button)))
            (ui/wait-for! #(ui/on-fx-thread (fn [] (.isShowing button))))
            (lit!)
            (down!)
            (up!)
            (is (= [false false] (dark)) (str selector ": its open menu keeps the key"))
            (is (not (ui/on-fx-thread #(.isShowing button))) selector)
            (goes-dark! (str selector ", used and closed")))
          (doseq [selector boxes]
            (focus! stage (in-window stage selector))
            (lit!)
            (down!)
            (up!)
            (is (= [false false] (dark)) (str selector ": the first press leaves the box"))
            (goes-dark! (str selector ", left")))
          (when-let [[menu box] menu-box]
            (ui/set-size! stage 580 700)
            (let [^MenuButton button (in-window stage menu)]
              (ui/on-fx-thread #(.show button))
              (ui/wait-for! #(ui/visible? box))
              (ui/on-fx-thread #(.requestFocus ^Node (ui/query box)))
              (lit!)
              (down!)
              (up!)
              (is (= [false false] (dark)) (str box ": its open menu keeps the key"))
              (is (not (ui/on-fx-thread #(.isShowing button))) box)
              (goes-dark! (str box ", its menu closed"))))
          (doseq [[selector presses] cancels]
            (then)
            (ui/wait-for! #(some? (in-window stage selector)))
            (focus! stage (in-window stage selector))
            (lit!)
            (dotimes [_ presses]
              (down!)
              (up!))
            (is (= [false false] (dark)) (str selector ": Escape leaves a box, then the selection"))
            (goes-dark! (str selector ", nothing selected")))
          (when menu-bar
            (let [^MenuButton button (in-window stage menu-bar)
                  open? #(ui/on-fx-thread (fn [] (.isShowing button)))]
              (focus! stage (in-window stage (first own)))
              (ui/click-node! robot button)
              (ui/wait-for! open?)
              (lit!)
              (down!)
              (up!)
              (is (= [false false] (dark)) "the menu bar's open menu keeps the key")
              (is (not (open?)))
              (goes-dark! "that menu closed by Escape")
              (dotimes [_ 2] (ui/click-node! robot button))
              (is (not (open?)))
              (goes-dark! "that menu opened and shut by a click")
              (ui/press! robot KeyCode/F10)
              (goes-dark! "the menu bar chosen with F10")))
          (when (= :projectors tab)
            (let [chosen [:list-ui [:projector-effects :a] :selected-ids]]
              (events/write-state! assoc-in chosen #{dark-controls-effect})
              (focus! stage (in-window stage "#list-editor-projector-effects-a"))
              (ui/press! robot KeyCode/F10)
              (lit!)
              (down!)
              (up!)
              (is (= [false false] (dark)) "the menu bar chosen and an effect selected: deselects only")
              (is (empty? (get-in (state/get-raw-state) chosen)))
              (goes-dark! "and the next one")))
          (when-not (or tab then)
            (let [controls (ui/on-fx-thread added-controls)
                  ^Pane root (ui/on-fx-thread #(.getRoot (.getScene stage)))
                  box (ui/on-fx-thread #(doto (VBox. ^"[Ljavafx.scene.Node;" (into-array Node (vals controls))) (.setMaxHeight 80.0)))]
              (ui/on-fx-thread #(.add (.getChildren root) box))
              (doseq [[kind control] (apply dissoc controls not-added)]
                (focus! stage control)
                (goes-dark! kind))
              (ui/on-fx-thread #(unfocus! (.getScene stage)))
              (goes-dark! "nothing focused")
              (let [^ColorPicker picker (:picker controls)
                    open? #(ui/on-fx-thread (fn [] (.isShowing picker)))
                    show! #(do (lit!) (ui/on-fx-thread (fn [] (.show picker))) (ui/wait-for! open?))]
                (doseq [owner [picker root]]
                  (focus! stage owner)
                  (show!)
                  (down!)
                  (up!)
                  (is (= [false false] (dark)) (str "a palette open, " (if (= owner picker) "its picker" "the window") " focused: closes it only"))
                  (is (not (open?))))
                (when-let [button (or (in-window stage "#estop-btn") (in-window stage "#timeline-estop-btn"))]
                  (show!)
                  (ui/on-fx-thread #(let [b (.getBoundsInLocal ^Node button)]
                                      (ui/fire-mouse-at! button MouseEvent/MOUSE_PRESSED (/ (.getWidth b) 2) (/ (.getHeight b) 2))))
                  (is (ui/wait-for! dark-controls-estop?) "a click that closes a palette reaches E-STOP under it")
                  (is (not (open?)))
                  (lit!)))
              (ui/on-fx-thread #(.remove (.getChildren root) box))))))
      (when open
        (events/dispatch! {:event/type :ui/close-dialog
                           :dialog-id (if (= "Effects Chain" window) :effect-chain-editor :timeline-cue-editor)})
        (ui/wait-for! #(nil? (ui/stage-titled window)))))
    (lit!)))

(deftest ^:os-specific escape-during-a-learn-only-cancels-it-test
  (fixtures/with-input-mapper
   (fn []
     (let [robot (ui/robot)
           learning #(get-in (state/get-raw-state) [:ui :input-learn :active])]
       (ui/click! robot "#grid-cell-0-0")
       (ui/wait-for! dark-controls-playing?)
       (events/dispatch! {:event/type :input/start-learn :target-action {:type :trigger-cue :target (tg/ck 1 0)}
                          :document-id (h/document-id (state/get-raw-state))})
       (ui/wait-for! #(some? (learning)))
       (ui/focus! robot "#main-layout")
       (.press ^FxRobot robot (into-array KeyCode [KeyCode/ESCAPE]))
       (ui/wait-for! #(nil? (learning)))
       (ui/on-fx-thread #(Event/fireEvent (ui/first-node "#main-layout")
                                          (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/ESCAPE false false false false)))
       (.release ^FxRobot robot (into-array KeyCode [KeyCode/ESCAPE]))
       (is (events/flush!))
       (is (dark-controls-playing?) "the learn is cancelled and nothing else, however long the key is held")
       (is (not (dark-controls-blackout?)))
       (testing "the next Escape is BLACKOUT"
         (ui/press! robot KeyCode/ESCAPE)
         (ui/wait-for! #(and (dark-controls-blackout?) (not (dark-controls-playing?)))))))))
