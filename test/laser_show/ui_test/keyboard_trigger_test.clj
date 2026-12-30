(ns ^:os-specific laser-show.ui-test.keyboard-trigger-test
  "Keyboard triggers through the mounted app: JavaFX focus and accelerators,
   the input router and mapper, and the actions the musician actually plays."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.events.helpers :as h]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [com.sun.javafx.stage WindowHelper]
           [com.sun.javafx.tk FocusCause]
           [javafx.event Event]
           [javafx.scene.control ComboBox]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.stage WindowEvent]
           [org.testfx.api FxRobot]))

(defn- at [& path] (get-in (state/get-raw-state) path))
(defn- learning-target [] (:target (learn-attempt/binding-attempt (state/get-raw-state))))

(defn- start-learn!
  [target-action & {:as opts}]
  (events/dispatch! (merge {:event/type :input/start-learn :target-action target-action
                            :document-id (h/document-id (state/get-raw-state))}
                           opts)))

(def ^:dynamic ^:private *key-edges* nil)

(defn- with-input-mapper [test]
  (let [edges (atom [])]
    (input-mapper/set-dispatch-fn! events/dispatch!)
    (input-mapper/start-mapper!)
    (router/register-global-handler! ::key-edges #(when (= :keyboard (:source %)) (swap! edges conj [(:id %) (:state %)])))
    (try
      (binding [*key-edges* edges] (test))
      (finally
        (when (learning-target)
          (events/dispatch! (merge {:event/type :input/cancel-learn}
                                   (select-keys (learn-attempt/active-learn (state/get-raw-state)) [:learn-id :document-id])))
          (events/flush!))
        (router/unregister-handler! ::key-edges)
        (input-mapper/stop-mapper!)
        (input-mapper/set-dispatch-fn! nil)))))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app with-input-mapper)

(defn- cue [cell] (at :playback :active-cues (tg/k cell)))
(defn- playing? [] (true? (at :playback :playing?)))
(defn- binding-path [id] [:config :input :trigger-map {:source :keyboard :id id}])
(defn- binding-for [id] (get-in (state/get-raw-state) (binding-path id)))
(defn- bind! [id action] (events/write-state! assoc-in (binding-path id) action))
(defn- main-robot! [] (ui/focus! (ui/robot) "#main-layout"))

(defn- fire-key!
  [selector event-type code & {:keys [alt?]}]
  (let [node (ui/query selector)]
    (ui/on-fx-thread #(Event/fireEvent node (KeyEvent. event-type "" "" code false false (boolean alt?) false))))
  (ui/sync-fx!))

(defn- while-held!
  [^FxRobot robot code f]
  (let [codes (into-array KeyCode [code])]
    (.press robot codes)
    (try
      (ui/sync-fx!)
      (f)
      (finally
        (.release robot codes)
        (ui/sync-fx!)))))

(deftest bound-key-triggers-its-cue-test
  (bind! :digit1 {:type :trigger-cue :target (tg/ck 0 0)})
  (ui/press! (main-robot!) KeyCode/DIGIT1)
  (ui/wait-for! #(some? (cue [0 0])))
  (is (= [[:digit1 :pressed] [:digit1 :released]] @*key-edges*)))

(deftest momentary-binding-releases-on-key-up-test
  (bind! :h {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
  (while-held! (main-robot!) KeyCode/H
               #(ui/wait-for! (fn [] (some? (cue [0 0])))))
  (ui/wait-for! #(nil? (cue [0 0])))
  (is (= [[:h :pressed] [:h :released]] @*key-edges*)))

(deftest releasing-a-rebound-key-stops-only-its-original-cue-test
  (let [robot (main-robot!)
        momentary (fn [cell] {:type :trigger-cue :target (tg/k cell) :behavior :momentary})]
    (bind! :h (momentary [0 0]))
    (events/dispatch! {:event/type :grid/activate-key :key (tg/ck 1 0)})
    (ui/wait-for! #(some? (cue [1 0])))
    (let [other-run (cue [1 0])]
      (while-held! robot KeyCode/H (fn []
                                     (ui/wait-for! #(some? (cue [0 0])))
                                     (bind! :h (momentary [1 0]))))
      (ui/wait-for! #(nil? (cue [0 0])))
      (is (= other-run (cue [1 0])) "the release belongs to the original press"))))

(deftest bound-key-holds-and-releases-a-vibe-role-test
  (bind! :j {:type :vibe :role :hit})
  (while-held! (main-robot!) KeyCode/J
               (fn []
                 (ui/wait-for! #(= :input (at :vibe-runtime :held :hit :src)))
                 (is (true? (:hold? (cue (at :vibe-runtime :voices :hit :cell)))))))
  (ui/wait-for! #(nil? (at :vibe-runtime :held :hit)))
  (is (= [[:j :pressed] [:j :released]] @*key-edges*)))

(deftest unbound-key-passes-through-test
  (let [robot (main-robot!)]
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! playing?)
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(not (playing?)))
    (is (empty? @*key-edges*) "unbound Space reaches Play/Stop without entering the router")))

(deftest bound-space-overrides-play-stop-test
  (bind! :space {:type :zone-step})
  (ui/press! (main-robot!) KeyCode/SPACE)
  (ui/wait-for! #(= 1 (at :playback :pulses :zone-step :id)))
  (is (events/flush!))
  (is (not (playing?)) "the same Space did not run Play"))

(deftest text-field-focus-blocks-triggers-test
  (bind! :digit1 {:type :trigger-cue :target (tg/ck 0 0)})
  (let [robot (ui/robot)]
    (ui/focus! robot "#bpm-input")
    (ui/fill! robot "#bpm-input" "12")
    (ui/press! robot KeyCode/DIGIT1)
    (ui/assert-text! "#bpm-input" "121")
    (is (events/flush!))
    (is (nil? (cue [0 0])))
    (is (empty? @*key-edges*))))

(deftest escape-always-stops-test
  (bind! :escape {:type :trigger-cue :target (tg/ck 0 0)})
  (let [robot (ui/robot)
        dark? #(true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?]))]
    (doseq [selector ["#main-layout" "#bpm-input"]]
      (testing selector
        (events/write-state! assoc-in [:vibe-runtime :blackout?] false)
        (events/dispatch! {:event/type :transport/play})
        (ui/wait-for! playing?)
        (ui/focus! robot selector)
        (ui/press! robot KeyCode/ESCAPE)
        (ui/wait-for! #(and (dark?) (not (playing?))))
        (is (ui/on-fx-thread #(.isFocused ^javafx.scene.Node (ui/query selector))) "the focus stays")
        (is (nil? (cue [0 0])))
        (is (empty? @*key-edges*))))))

(deftest repeated-press-emits-one-trigger-test
  (bind! :space {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
  (let [robot (main-robot!)]
    (fire-key! "#main-layout" KeyEvent/KEY_PRESSED KeyCode/SPACE)
    (ui/wait-for! #(some? (cue [0 0])))
    (let [first-run (cue [0 0])]
      (fire-key! "#main-layout" KeyEvent/KEY_PRESSED KeyCode/SPACE)
      (is (events/flush!))
      (is (= [[:space :pressed]] @*key-edges*) "the OS's second down was not routed")
      (is (= first-run (cue [0 0])) "the cue didn't restart")
      (is (playing?) "the repeat didn't leak through to Stop either"))
    (fire-key! "#main-layout" KeyEvent/KEY_RELEASED KeyCode/SPACE)
    (ui/wait-for! #(nil? (cue [0 0])))
    (ui/press! robot KeyCode/SPACE)
    (is (= [[:space :pressed] [:space :released] [:space :pressed] [:space :released]] @*key-edges*)
        "a new physical press works again")))

(deftest focus-loss-releases-held-keys-test
  (bind! :h {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
  (bind! :j {:type :vibe :role :hit})
  (events/write-state! assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 1 0)])
  (main-robot!)
  (let [window (ui/main-window)
        focus! (fn [gained?]
                 (ui/on-fx-thread #(.changedFocused (WindowHelper/getPeerListener window) gained?
                                                    (if gained? FocusCause/ACTIVATED FocusCause/DEACTIVATED)))
                 (ui/sync-fx!))]
    (focus! true)
    (try
      (fire-key! "#main-layout" KeyEvent/KEY_PRESSED KeyCode/H)
      (fire-key! "#main-layout" KeyEvent/KEY_PRESSED KeyCode/J)
      (ui/wait-for! #(and (some? (cue [0 0])) (= :input (at :vibe-runtime :held :hit :src))))
      (focus! false)
      (is (false? (ui/on-fx-thread #(.isFocused window))))
      (ui/wait-for! #(and (nil? (cue [0 0])) (nil? (at :vibe-runtime :held :hit))))
      (finally (focus! true)))
    (doseq [code [KeyCode/H KeyCode/J]] (fire-key! "#main-layout" KeyEvent/KEY_RELEASED code))
    (is (= {[:h :pressed] 1 [:j :pressed] 1 [:h :released] 1 [:j :released] 1}
           (frequencies @*key-edges*)))))

(deftest learn-captures-a-key-without-firing-the-old-binding-test
  (let [robot (ui/robot)
        target {:type :trigger-cue :target (tg/ck 1 0)}
        momentary (assoc target :behavior :momentary)]
    (bind! :j {:type :trigger-cue :target (tg/ck 0 0)})
    (events/dispatch! {:event/type :grid/activate-key :key (tg/ck 1 0)})
    (ui/wait-for! #(some? (cue [1 0])))
    (let [already-playing (cue [1 0])]
      (events/dispatch! {:event/type :ui/open-dialog :dialog-id :trigger-editor
                         :data {:col 1 :row 0 :cell-mode :cue :behavior :momentary}})
      (ui/click! robot "#trigger-learn-button")
      (ui/wait-for! #(= target (learning-target)))
      (ui/focus! robot "#trigger-editor-dialog")
      (while-held! robot KeyCode/J
                   (fn []
                     (ui/wait-for! #(= momentary (binding-for :j)))
                     (fire-key! "#trigger-editor-dialog" KeyEvent/KEY_PRESSED KeyCode/J)))
      (is (events/flush!))
      (is (= [[:j :pressed]] @*key-edges*) "neither its repeat nor its release belongs to the new binding")
      (is (nil? (cue [0 0])) "learning didn't fire the old binding")
      (is (= already-playing (cue [1 0])) "the new momentary binding didn't restart or release an independent run")
      (while-held! robot KeyCode/J
                   #(ui/wait-for! (fn [] (and (some? (cue [1 0])) (not= already-playing (cue [1 0]))))))
      (ui/wait-for! #(nil? (cue [1 0]))))))

(deftest escape-cancels-learn-test
  (let [robot (main-robot!)
        target {:type :trigger-cue :target (tg/ck 0 0)}]
    (events/dispatch! {:event/type :transport/play})
    (start-learn! target)
    (ui/wait-for! #(and (playing?) (= target (learning-target))))
    (while-held! robot KeyCode/ESCAPE
                 (fn []
                   (ui/wait-for! #(nil? (learning-target)))
                   (fire-key! "#main-layout" KeyEvent/KEY_PRESSED KeyCode/ESCAPE)))
    (is (events/flush!))
    (is (playing?) "Escape cancels only the learn, however long it is held (dark-means-dark R5)")
    (is (not (true? (at :vibe-runtime :blackout?))) "and turns no BLACKOUT on")
    (is (nil? (binding-for :escape)))
    (is (empty? @*key-edges*) "without becoming a trigger")
    (testing "the next Escape is BLACKOUT"
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! #(and (true? (at :vibe-runtime :blackout?)) (not (playing?)))))))

(deftest learn-captures-unbound-space-instead-of-play-test
  (let [robot (main-robot!)
        target {:type :vibe :role :hit}]
    (start-learn! target)
    (ui/wait-for! #(= target (learning-target)))
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(= target (binding-for :space)))
    (is (events/flush!))
    (is (not (playing?)) "learning Space didn't run Play")
    (is (= [[:space :pressed]] @*key-edges*))))

(deftest fader-learn-leaves-keys-alone-test
  (let [robot (main-robot!)
        fader {:type :macro :slot :slider-1}]
    (bind! :space {:type :trigger-cue :target (tg/ck 0 0)})
    (start-learn! fader :capture :continuous)
    (ui/wait-for! #(= fader (learning-target)))
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! playing?)
    (is (events/flush!))
    (is (nil? (cue [0 0])) "this was the Play shortcut")
    (is (= fader (learning-target)) "a fader movement is still needed")
    (is (empty? @*key-edges*))))

(deftest bound-key-works-in-the-timeline-window-test
  (bind! :k {:type :trigger-cue :behavior :momentary :target (tg/ck 1 0)})
  (show-editor/new-show-from-cue! 0 0)
  (let [robot (ui/focus! (ui/robot) "#timeline-canvas")]
    (while-held! robot KeyCode/K
                 (fn []
                   (ui/wait-for! #(some? (cue [1 0])))
                   (testing "closing the editor releases the hold before any physical key up"
                     (let [canvas (ui/query "#timeline-canvas")]
                       (ui/on-fx-thread #(let [stage (.getWindow (.getScene canvas))]
                                           (Event/fireEvent stage (WindowEvent. stage WindowEvent/WINDOW_CLOSE_REQUEST)))))
                     (ui/wait-for! #(not (ui/visible? "#timeline-canvas")))
                     (ui/wait-for! #(nil? (cue [1 0])))
                     (ui/focus! robot "#main-layout"))))
    (is (= [[:k :pressed] [:k :released]] @*key-edges*) "the late up in the main window didn't release it twice")))

(deftest timeline-window-keeps-its-own-space-test
  (bind! :space {:type :trigger-cue :target (tg/ck 1 0)})
  (let [id (show-editor/new-show-from-cue! 0 0)
        robot (ui/focus! (ui/robot) "#timeline-readout")]
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(some? (cue (shows/play-key id))))
    (is (nil? (cue [1 0])))
    (is (nil? (cue [0 0])) "nor the cell it was copied from")
    (testing "a focused button doesn't take it, and a key repeat isn't a second press"
      (let [tempo #(at :chains :shows id :timeline/tempo-bpm)
            locked (tempo)]
        (ui/focus! robot "#timeline-tempo-lock-button")
        (while-held! robot KeyCode/SPACE
                     (fn []
                       (ui/wait-for! #(nil? (cue (shows/play-key id))))
                       (fire-key! "#timeline-tempo-lock-button" KeyEvent/KEY_PRESSED KeyCode/SPACE)
                       (is (events/flush!))
                       (is (nil? (cue (shows/play-key id))))))
        (is (events/flush!))
        (is (= locked (tempo)) "the tempo lock stays")))
    (testing "the canvas has its own, and a repeat isn't a second press there either"
      (ui/focus! robot "#timeline-canvas")
      (while-held! robot KeyCode/SPACE
                   (fn []
                     (ui/wait-for! #(some? (cue (shows/play-key id))))
                     (fire-key! "#timeline-canvas" KeyEvent/KEY_PRESSED KeyCode/SPACE)
                     (is (events/flush!))
                     (is (some? (cue (shows/play-key id))) "still playing")))
      (ui/press! robot KeyCode/SPACE)
      (ui/wait-for! #(nil? (cue (shows/play-key id)))))
    (testing "an open list keeps it"
      (ui/focus! robot "#timeline-tc-fps")
      (let [^ComboBox combo (ui/query "#timeline-tc-fps")
            open? #(ui/on-fx-thread (fn [] (.isShowing combo)))]
        (ui/on-fx-thread #(.show combo))
        (ui/wait-for! open?)
        (ui/press! robot KeyCode/SPACE)
        (is (events/flush!))
        (is (nil? (cue (shows/play-key id))))
        (ui/on-fx-thread #(.hide combo))))
    (is (empty? @*key-edges*))))

(deftest focused-step-grid-keeps-its-space-test
  (bind! :space {:type :trigger-cue :target (tg/ck 1 0)})
  (events/dispatch! {:event/type :target-steps/add :cue-key (tg/ck 0 0)})
  (let [robot (ui/focus! (ui/robot) "#step-grid-body")
        first-step #(at :chains :cue-chains (tg/cid 0 0) :target-steps :steps 0)]
    (ui/wait-for! #(= [:auto/left] (first-step)))
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(= [] (first-step)))
    (is (nil? (cue [1 0])))
    (is (empty? @*key-edges*) "Space toggled the grid cell without reaching the router")
    (testing "elsewhere in the very same window, the binding works"
      (ui/focus! robot "#step-grid-now")
      (ui/press! robot KeyCode/SPACE)
      (ui/wait-for! #(some? (cue [1 0])))
      (is (= [] (first-step))))))

(deftest modal-windows-do-not-play-cues-test
  (bind! :j {:type :trigger-cue :target (tg/ck 0 0)})
  (let [robot (ui/robot)]
    (doseq [[id data selector] [[:confirm {:title "Rename A1?"} "#confirm-title"]
                                [:unsaved-confirm {:pending {:event/type :file/new-project}} "#unsaved-message"]
                                [:rig-report {:mode :report :file "friday.zip" :hardware {} :chains {} :pins {}} "#rig-report-title"]
                                [:about {} "#about-title"]]]
      (testing (name id)
        (events/write-state! update-in [:ui :dialogs id] merge data {:open? true})
        (ui/focus! robot selector)
        (ui/press! robot KeyCode/J)
        (ui/press! robot KeyCode/ESCAPE)
        (ui/wait-for! #(not (ui/visible? selector)))
        (is (events/flush!))
        (is (nil? (cue [0 0])))
        (is (empty? @*key-edges*) "the modal's Escape worked and its J reached no trigger")))))

(deftest command-modifier-is-reserved-but-shift-plays-the-bound-key-test
  (let [robot (main-robot!)]
    (bind! :b {:type :zone-step})
    (ui/assert-visible! "#preview-panel")
    (ui/press! robot KeyCode/SHORTCUT KeyCode/ALT KeyCode/B)
    (ui/wait-for! #(not (ui/visible? "#preview-panel")))
    (is (nil? (at :playback :pulses :zone-step)) "Shortcut+Alt+B toggled the preview instead of stepping")
    (is (empty? @*key-edges*))
    (ui/press! robot KeyCode/SHIFT KeyCode/B)
    (ui/wait-for! #(= 1 (at :playback :pulses :zone-step :id)))
    (is (= [[:b :pressed] [:b :released]] @*key-edges*) "Shift+B still plays the B binding")))

(deftest disabling-keyboard-triggers-restores-the-command-test
  (let [robot (main-robot!)
        enabled? #(at :backend :input :keyboard :enabled?)]
    (bind! :space {:type :trigger-cue :target (tg/ck 0 0)})
    (events/dispatch! {:event/type :input/keyboard-disable})
    (ui/wait-for! #(false? (enabled?)))
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! playing?)
    (is (nil? (cue [0 0])) "the binding was bypassed, but Play worked")
    (is (empty? @*key-edges*))
    (events/dispatch! {:event/type :input/keyboard-enable})
    (ui/wait-for! enabled?)
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(some? (cue [0 0])))
    (is (= [[:space :pressed] [:space :released]] @*key-edges*) "the saved binding works again")))

(deftest existing-holds-release-after-context-changes-test
  (let [robot (main-robot!)
        active? #(some? (cue [0 0]))]
    (bind! :h {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
    (testing "the user moved to a text field before lifting the key"
      (while-held! robot KeyCode/H (fn [] (ui/wait-for! active?) (ui/focus! robot "#bpm-input")))
      (ui/wait-for! #(not (active?))))
    (testing "the user is holding Alt when the key comes up"
      (ui/focus! robot "#main-layout")
      (fire-key! "#main-layout" KeyEvent/KEY_PRESSED KeyCode/H)
      (ui/wait-for! active?)
      (fire-key! "#main-layout" KeyEvent/KEY_RELEASED KeyCode/H :alt? true)
      (ui/wait-for! #(not (active?))))
    (testing "the keyboard was disabled during the hold"
      (while-held! robot KeyCode/H
                   (fn []
                     (ui/wait-for! active?)
                     (events/dispatch! {:event/type :input/keyboard-disable})
                     (ui/wait-for! #(false? (at :backend :input :keyboard :enabled?)))))
      (ui/wait-for! #(not (active?))))
    (is (= (take 6 (cycle [[:h :pressed] [:h :released]])) @*key-edges*))))

(deftest editor-shortcut-beats-a-learned-key-test
  (bind! :a {:type :trigger-cue :target (tg/ck 1 0)})
  (show-editor/new-show-from-cue! 0 0)
  (ui/wait-for! show-editor/editor-shown?)
  (let [sid (show-editor/dialog-show)
        robot (ui/focus! (ui/robot) "#timeline-canvas")]
    (ui/press! robot KeyCode/A)
    (ui/wait-for! #(true? (get-in (state/get-raw-state) [:ui :timeline-editor sid :automation-mode?])))
    (is (nil? (cue [1 0])) "A toggled Automation Mode instead of firing the learned cue")))
