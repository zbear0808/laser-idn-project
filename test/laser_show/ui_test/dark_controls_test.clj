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
           [javafx.event Event]
           [javafx.scene.control ColorPicker ComboBox MenuButton Tooltip]
           [javafx.scene.input KeyCode KeyEvent]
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
      (is (= #{[0 0]} (dark-controls-cues)) "the cue is held"))
    (testing "after a menu button's menu"
      (events/write-state! #(-> %
                                (assoc :projectors (into {} (for [id [:a :b]]
                                                              [id {:name (name id) :host "127.0.0.1" :port 7255 :service-id 1 :enabled? true
                                                                   :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}])))
                                (assoc-in [:projector-ui :active-projector] :a)))
      (ui/click! robot "#projectors-tab")
      (doseq [selector ["#projector-add-effect-menu" "#safety-copy-menu"]]
        (testing selector
          (ui/wait-for! #(ui/enabled? selector))
          (ui/scroll-into-view! selector)
          (let [^MenuButton button (ui/query selector)
                open? #(ui/on-fx-thread (fn [] (.isShowing button)))]
            (ui/click! robot selector)
            (ui/wait-for! open?)
            (ui/press! robot KeyCode/ESCAPE)
            (ui/wait-for! #(not (open?)))
            (events/write-state! assoc-in [:vibe-runtime :blackout?] false)
            (ui/press! robot KeyCode/ESCAPE)
            (is (ui/wait-for! dark-controls-blackout?))))))))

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
    (events/write-state! tg/with-fx [0 0] {:active? false :items [{:id (random-uuid) :effect-id :set-color :enabled? true
                                                                   :params {:red 1.0 :green 1.0 :blue 1.0}}]})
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
          (when (= :effect-chain-editor dialog-id)
            (testing "an open colour palette's too"
              (let [^ColorPicker picker (ui/first-node "#set-color-picker")
                    open? #(ui/on-fx-thread (fn [] (.isShowing picker)))]
                (ui/focus! robot "#set-color-picker")
                (lit!)
                (dotimes [_ 2]
                  (ui/on-fx-thread #(.show picker))
                  (ui/wait-for! open?)
                  (ui/press! robot KeyCode/ESCAPE)
                  (ui/wait-for! #(not (open?)))
                  (is (events/flush!))
                  (is (not (or (dark-controls-blackout?) (dark-latch/engaged?))))))))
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
