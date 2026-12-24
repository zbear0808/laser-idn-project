(ns laser-show.ui-test.toolbar-test
  "Toolbar: transport, BPM input, trigger mode, tap tempo, the beat
   indicator and the streaming status."
  (:require [beat-carabiner.core :as bc]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.events.core :as events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control Labeled TextInputControl]
           [javafx.scene.input KeyCode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(deftest the-toolbar-has-retrigger-and-no-play-button-test
  (let [robot (ui/robot)]
    (ui/assert-no-node! "#play-btn")
    (ui/assert-no-node! "#stop-btn")
    (ui/assert-count! "#retrigger-btn" 1)
    (ui/click! robot "#retrigger-btn")
    (ui/sync-fx!)
    (is (not (get-in (state/get-raw-state) [:playback :playing?])))))

(defn- click-then-rest!
  [robot selector]
  (ui/click! robot selector)
  (ui/hover! robot "#status-bar"))

(deftest stop-shows-output-off-and-held-cells-test
  (let [robot (ui/robot)
        cells ["#grid-cell-0-0" "#grid-cell-1-0"]
        all-have? (fn [style-class] (every? #(ui/has-style-class? % style-class) cells))
        none-has? (fn [style-class] (not-any? #(ui/has-style-class? % style-class) cells))
        playing? #(get-in (state/get-raw-state) [:playback :playing?])]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-0" "grid-cell-active"))
    (ui/click! robot "#grid-cell-1-0")
    (ui/wait-for! #(all-have? "grid-cell-active"))
    (is (not (ui/visible? "#output-held-chip")))
    (events/dispatch! {:event/type :transport/stop})
    (ui/wait-for! #(false? (playing?)))
    (testing "Stop holds the cues in play, and the toolbar says so"
      (ui/assert-visible! "#output-held-chip")
      (ui/assert-text! "#output-held-chip" "STOPPED · 2 cues held")
      (ui/wait-for! #(all-have? "grid-cell-held"))
      (is (none-has? "grid-cell-active") "held cells don't look like they play"))
    (testing "Play brings them back"
      (events/dispatch! {:event/type :transport/play})
      (ui/wait-for! #(true? (playing?)))
      (ui/wait-for! #(all-have? "grid-cell-active"))
      (is (none-has? "grid-cell-held"))
      (ui/wait-for! #(not (ui/visible? "#output-held-chip"))))
    (testing "with nothing in play, no chip"
      (ui/click! robot "#grid-cell-0-0")
      (ui/click! robot "#grid-cell-1-0")
      (ui/wait-for! #(false? (playing?)))
      (is (not (ui/visible? "#output-held-chip"))))))

(deftest a-state-change-keeps-the-trigger-combos-cell-test
  (ui/wait-for! #(= "Default" (ui/combo-text "#trigger-mode-selector")))
  (let [cell (ui/combo-cell "#trigger-mode-selector")]
    (events/dispatch! {:event/type :timing/set-bpm :bpm 141.0})
    (ui/wait-for! #(str/includes? (ui/node-text "#bpm-input") "141"))
    (is (identical? cell (ui/combo-cell "#trigger-mode-selector")))
    (events/dispatch! {:event/type :timing/set-global-trigger-mode :fx/event {:id :retrigger}})
    (is (ui/wait-for! #(= "Retrigger" (ui/combo-text "#trigger-mode-selector"))))
    (is (identical? cell (ui/combo-cell "#trigger-mode-selector")))))

(deftest bpm-input-commits-valid-value
  (let [robot (ui/robot)]
    (ui/fill! robot "#bpm-input" "140")
    (ui/submit! robot "#bpm-input")
    (ui/wait-for! #(= 140.0 (get-in (state/get-raw-state) [:timing :bpm])))
    (ui/assert-text! "#bpm-input" "140.0")))

(deftest toolbar-and-settings-follow-a-steady-link-tempo-test
  (let [robot (ui/robot)]
    (ui/assert-enabled! "#link-sync-btn")
    (is (= "Carabiner not connected — click to connect" (ui/tooltip-text "#link-sync-btn")))
    (events/dispatch! {:event/type :timing/carabiner-connected :connected? true})
    (try
      (events/dispatch! {:event/type :timing/link-bpm-changed :bpm 128.0})
      (ui/assert-enabled! "#link-sync-btn")
      (ui/click! robot "#link-sync-btn")
      (ui/wait-for! #(true? (get-in (state/get-raw-state) [:backend :link :link-enabled?])))
      (ui/assert-text! "#bpm-input" "120.0")
      (ui/click! robot "#link-sync-btn")
      (ui/assert-text! "#bpm-input" "128.0")
      (ui/click! robot "#settings-tab")
      (ui/assert-selected! "#link-sync-bpm")
      (ui/uncheck! robot "#link-sync-bpm")
      (events/dispatch! {:event/type :timing/link-bpm-changed :bpm 135.0})
      (is (events/flush!))
      (ui/assert-text! "#bpm-input" "128.0")
      (ui/check! robot "#link-sync-bpm")
      (ui/assert-text! "#bpm-input" "135.0")
      (ui/click! robot "#link-sync-btn")
      (ui/wait-for! #(not (ui/selected? "#link-sync-bpm")))
      (is (true? (get-in (state/get-raw-state) [:backend :link :link-enabled?]))
          "stop following tempo without turning off Link")
      (finally
        (events/dispatch! {:event/type :timing/carabiner-connected :connected? false})
        (events/flush!)))))

(deftest a-dropped-carabiner-connection-shows-disconnected-test
  (input-fixtures/with-carabiner {:status {:link-bpm 128.0 :link-peers 1}}
    (fn [carabiner]
      (let [robot (ui/robot)
            link #(get-in (state/get-raw-state) [:backend :link])]
        (events/dispatch! {:event/type :timing/carabiner-auto-connect})
        (ui/assert-enabled! "#link-sync-btn")
        (click-then-rest! robot "#link-sync-btn")
        (ui/wait-for! #(true? (:link-enabled? (link))))
        (click-then-rest! robot "#link-sync-btn")
        (ui/assert-text! "#bpm-input" "128.0")
        (is (ui/has-style-class? "#link-sync-btn" "transport-btn-active"))
        (input-fixtures/drop-carabiner! carabiner)
        (ui/wait-for! #(= "Carabiner not connected — click to connect" (ui/tooltip-text "#link-sync-btn")))
        (ui/assert-enabled! "#link-sync-btn")
        (is (not (ui/has-style-class? "#link-sync-btn" "transport-btn-active")) "no longer shown following Link")
        (is (= {:carabiner-connected? false :link-enabled? false :link-bpm nil :link-peers 0}
               (select-keys (link) [:carabiner-connected? :link-enabled? :link-bpm :link-peers])))
        (ui/assert-text! "#bpm-input" "128.0")
        (ui/click! robot "#settings-tab")
        (ui/assert-text! "#carabiner-status" "Disconnected")
        (testing "Connect, on the Link card: connected again; Link can be enabled again and follows the tempo"
          (swap! carabiner assoc-in [:status :link-bpm] 131.0)
          (ui/assert-text! "#carabiner-connect-button" "Connect Carabiner")
          (ui/scroll-into-view! "#carabiner-connect-button")
          (ui/click! robot "#carabiner-connect-button")
          (ui/assert-text! "#carabiner-status" "Connected")
          (ui/wait-for! #(nil? (ui/query "#carabiner-connect-button")))
          (ui/assert-enabled! "#link-sync-btn")
          (click-then-rest! robot "#link-sync-btn")
          (ui/assert-text! "#bpm-input" "131.0")
          (is (= 2 (input-fixtures/carabiner-calls carabiner :connect))))))))

(deftest the-toolbars-link-button-connects-carabiner-test
  (input-fixtures/with-carabiner {:status {:link-bpm 128.0 :link-peers 1}}
    (fn [carabiner]
      (let [robot (ui/robot)
            link #(get-in (state/get-raw-state) [:backend :link])]
        (ui/assert-enabled! "#link-sync-btn")
        (is (= "Carabiner not connected — click to connect" (ui/tooltip-text "#link-sync-btn")))
        (click-then-rest! robot "#link-sync-btn")
        (ui/wait-for! #(true? (:carabiner-connected? (link))))
        (ui/wait-for! #(= "Carabiner ready - Click to enable Link" (ui/tooltip-text "#link-sync-btn")))
        (is (false? (:link-enabled? (link))) "connected; enabling Link is the next click's")
        (is (= 1 (input-fixtures/carabiner-calls carabiner :connect)))))))

(deftest a-connect-says-it-waits-test
  (input-fixtures/with-carabiner {:status {:link-bpm 128.0 :link-peers 1}}
    (fn [carabiner]
      (let [robot (ui/robot)
            gate (promise)
            connect bc/connect]
        (with-redefs [bc/connect (fn [] (deref gate 5000 nil) (connect))]
          (try
            (ui/click! robot "#settings-tab")
            (ui/scroll-into-view! "#carabiner-connect-button")
            (ui/click! robot "#carabiner-connect-button")
            (ui/assert-text! "#carabiner-connect-button" "Connecting…")
            (ui/assert-disabled! "#carabiner-connect-button")
            (ui/assert-disabled! "#link-sync-btn")
            (is (= "Connecting to Carabiner…" (ui/tooltip-text "#link-sync-btn")) "nothing to click twice")
            (deliver gate true)
            (ui/assert-text! "#carabiner-status" "Connected")
            (is (= 1 (input-fixtures/carabiner-calls carabiner :connect)))
            (finally (deliver gate true))))))))

(deftest a-connect-that-fails-says-so-test
  (input-fixtures/with-carabiner {:refuse? true}
    (fn [carabiner]
      (let [robot (ui/robot)]
        (ui/click! robot "#settings-tab")
        (ui/scroll-into-view! "#carabiner-connect-button")
        (ui/click! robot "#carabiner-connect-button")
        (ui/assert-text! "#status-notice-text" "Could not connect to Carabiner")
        (ui/assert-text! "#carabiner-status" "Disconnected")
        (ui/assert-text! "#carabiner-connect-button" "Connect Carabiner")
        (ui/assert-enabled! "#carabiner-connect-button")
        (is (= 1 (input-fixtures/carabiner-calls carabiner :connect)))))))

(deftest bpm-commits-on-focus-loss-test
  (let [robot (ui/robot)
        bpm #(get-in (state/get-raw-state) [:timing :bpm])
        leave! #(ui/focus! robot "#trigger-mode-selector")]
    (testing "typing alone changes nothing; leaving the field sets it, as Enter does"
      (ui/fill! robot "#bpm-input" "128")
      (ui/sync-fx!)
      (is (= 120.0 (bpm)))
      (leave!)
      (ui/wait-for! #(= 128.0 (bpm)))
      (ui/assert-text! "#bpm-input" "128.0"))
    (testing "text that is no BPM puts the BPM back"
      (ui/fill! robot "#bpm-input" "-90")
      (leave!)
      (ui/assert-text! "#bpm-input" "128.0")
      (is (= 128.0 (bpm))))
    (testing "passing through the field without typing leaves the BPM as it is, not as it shows"
      (events/dispatch! {:event/type :timing/set-bpm :bpm 123.456})
      (ui/assert-text! "#bpm-input" "123.5")
      (ui/focus! robot "#bpm-input")
      (leave!)
      (ui/sync-fx!)
      (is (= 123.456 (bpm))))))

(deftest tap-tempo-button-records-taps
  (let [robot (ui/robot)
        taps #(get-in (state/get-raw-state) [:timing :tap :taps])]
    (dotimes [_ 3]
      (let [before (taps)]
        (Thread/sleep 150)
        (ui/click! robot "#tap-tempo-btn")
        (ui/wait-for! #(not= before (taps)))))
    (let [kept (taps)]
      (is (<= 1 (count kept) 3))
      (is (every? #(<= 100 % 1500) (map - (rest kept) kept)) "kept taps are 100 ms to 1.5 s apart"))))

(deftest tap-and-the-bpm-field-are-off-while-the-app-follows-links-tempo-test
  (let [robot (ui/robot)
        timing #(select-keys (:timing (state/get-raw-state)) [:bpm :tap])]
    (events/dispatch! {:event/type :timing/carabiner-connected :connected? true})
    (try
      (events/dispatch! {:event/type :timing/link-bpm-changed :bpm 128.0})
      (ui/click! robot "#link-sync-btn")
      (ui/wait-for! #(true? (get-in (state/get-raw-state) [:backend :link :link-enabled?])))
      (ui/assert-enabled! "#tap-tempo-btn")
      (ui/assert-enabled! "#bpm-input")
      (ui/click! robot "#link-sync-btn")
      (ui/assert-text! "#bpm-input" "128.0")
      (ui/assert-disabled! "#tap-tempo-btn")
      (ui/assert-disabled! "#bpm-input")
      (let [before (timing)]
        (events/dispatch! {:event/type :timing/tap-tempo})
        (is (events/flush!))
        (is (= before (timing)) "a tap from a key or a mapped control changes nothing"))
      (ui/click! robot "#link-sync-btn")
      (ui/assert-enabled! "#tap-tempo-btn")
      (ui/assert-enabled! "#bpm-input")
      (finally
        (events/dispatch! {:event/type :timing/carabiner-connected :connected? false})
        (events/flush!)))))

(deftest tap-and-the-bpm-field-are-off-while-the-app-follows-midi-clock-test
  (ui/assert-enabled! "#tap-tempo-btn")
  (ui/assert-enabled! "#bpm-input")
  (events/write-state! assoc-in [:config :midi :clock-follow?] true)
  (ui/assert-disabled! "#tap-tempo-btn")
  (ui/assert-disabled! "#bpm-input")
  (events/write-state! assoc-in [:config :midi :clock-follow?] false)
  (ui/assert-enabled! "#tap-tempo-btn")
  (ui/assert-enabled! "#bpm-input"))

(deftest beat-indicator-moves-on-each-beat-test
  (let [t0 (System/nanoTime)
        tick! #(show-clock/tick! (+ t0 (* % 1000000)))
        active #(set (keep (fn [i] (when (ui/has-style-class? (str "#beat-square-" i) "beat-active") i))
                           (range 4)))]
    (tick! 0)
    (ui/wait-for! #(= #{0} (active)))
    (doseq [[ms beat] [[600 1] [1100 2] [1600 3] [2100 0]]]
      (tick! ms)
      (ui/wait-for! #(= #{beat} (active)))
      (is (= #{beat} (active)) (str (/ ms 500.0) " beats at 120 BPM")))))

(defn- playing? [] (true? (get-in (state/get-raw-state) [:playback :playing?])))

(defn- focus-owner []
  (ui/on-fx-thread #(.getFocusOwner (.getScene (ui/main-window)))))

(defn- focus-desc []
  (let [o (focus-owner)]
    (ui/on-fx-thread #(when o (str (.getSimpleName (class o)) (some->> (.getId ^javafx.scene.Node o) (str "#")))))))

(defn- space-toggles-play!
  [robot what]
  (testing (str "after " what ", Space plays and stops")
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! playing?)
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(not (playing?)))))

(deftest space-plays-at-startup-test
  (let [robot (ui/robot)]
    (is (not (instance? TextInputControl (focus-owner)))
        (str "the window starts with the focus off the text fields, on " (focus-desc)))
    (space-toggles-play! robot "start-up")))

(deftest space-plays-after-clicking-tap-test
  (let [robot (ui/robot)
        taps #(count (get-in (state/get-raw-state) [:timing :tap :taps]))]
    (ui/click! robot "#tap-tempo-btn")
    (ui/wait-for! #(= 1 (taps)))
    (is (not= "Button#tap-tempo-btn" (focus-desc)) "TAP doesn't take the focus")
    (space-toggles-play! robot "a click on TAP")
    (is (= 1 (taps)) "Space doesn't tap")))

(deftest space-plays-after-clicking-a-tab-or-the-trigger-mode-combo-test
  (let [robot (ui/robot)
        active-tab #(get-in (state/get-raw-state) [:ui :active-tab])]
    (doseq [[tab id] [["#perform-tab" :perform] ["#grid-tab" :grid]]]
      (ui/click! robot tab)
      (ui/wait-for! #(= id (active-tab)))
      (is (not= (str "Button" tab) (focus-desc)) (str tab " doesn't take the focus"))
      (space-toggles-play! robot (str "a click on " tab)))
    (testing "the trigger-mode combo: pick Toggle from its list"
      (ui/click! robot "#trigger-mode-selector")
      (ui/wait-for! #(some (fn [n] (= "Toggle" (ui/on-fx-thread (fn [] (.getText ^Labeled n)))))
                           (ui/query-all ".list-cell")))
      (ui/click-node! robot (some (fn [n] (when (= "Toggle" (ui/on-fx-thread (fn [] (.getText ^Labeled n)))) n))
                                  (ui/query-all ".list-cell")))
      (ui/wait-for! #(= :toggle (get-in (state/get-raw-state) [:config :cue :trigger-mode])))
      (is (not= "ComboBox#trigger-mode-selector" (focus-desc)) "the combo doesn't take the focus"))
    (space-toggles-play! robot "a pick from the trigger-mode combo")
    (testing "and the other toolbar buttons"
      (doseq [sel ["#retrigger-btn" "#stream-btn"]]
        (is (not (ui/on-fx-thread #(.isFocusTraversable ^javafx.scene.Node (ui/query sel)))) sel)))))

(deftest single-keys-stay-in-the-bpm-field-test
  (let [robot (ui/robot)
        restart #(get-in (state/get-raw-state) [:playback :requests :restart :id])]
    (ui/focus! robot "#bpm-input")
    (ui/press! robot KeyCode/SPACE)
    (is (events/flush!))
    (is (not (playing?)) "Space types into the field")
    (events/write-state! #(-> % (assoc-in [:playback :playing?] true) (assoc-in [:grid :selected-cell] [0 0])))
    (let [before (restart)
          items (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items))]
      (ui/press! robot KeyCode/R)
      (ui/press! robot KeyCode/DELETE)
      (is (events/flush!))
      (is (= before (restart)) "R doesn't retrigger")
      (is (= items (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items))) "Delete doesn't clear the cell")
      (is (instance? TextInputControl (focus-owner))))))

(deftest escape-in-the-bpm-field-turns-estop-on-test
  (let [robot (ui/robot)]
    (ui/focus! robot "#bpm-input")
    (events/write-state! assoc-in [:playback :playing?] true)
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(and (not (playing?)) (true? (get-in (state/get-raw-state) [:vibe-runtime :estop?]))))
    (is (= "TextField#bpm-input" (focus-desc)) "the focus stays in the field")))

(deftest a-click-off-the-bpm-field-applies-it-test
  (let [robot (ui/robot)
        bpm #(get-in (state/get-raw-state) [:timing :bpm])]
    (doseq [[sel typed] [["#grid-tab" "128"] ["#perform-tab" "131"] ["#tap-tempo-btn" "126"]]]
      (testing (str "a click on " sel)
        (ui/type! robot "#bpm-input" typed)
        (ui/sync-fx!)
        (is (= "TextField#bpm-input" (focus-desc)))
        (ui/click! robot sel)
        (ui/wait-for! #(not (instance? TextInputControl (focus-owner))))
        (when-not (= sel "#tap-tempo-btn")
          (ui/wait-for! #(= (parse-double typed) (bpm))))
        (space-toggles-play! robot (str "typing " typed " and a click on " sel))))
    (testing "a click in the field keeps the focus there"
      (ui/type! robot "#bpm-input" "140")
      (ui/click! robot "#bpm-input")
      (ui/sync-fx!)
      (is (= "TextField#bpm-input" (focus-desc)))
      (is (= "140" (ui/node-text "#bpm-input"))))))

(defn- toolbar-dark-while-busy!
  [robot button flag]
  (let [fake (dac/start!)
        busy (promise)
        gate (promise)
        lit? #(seq (:samples %))
        on? #(true? (get-in (state/get-raw-state) [:vibe-runtime flag]))]
    (try
      (events/write-state! #(-> %
                                (assoc :projectors {:a {:name "Fake" :host "127.0.0.1" :port (:port fake) :service-id 1
                                                        :enabled? true :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
                                (tg/with-cue [0 0] {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []}]})))
      (show-clock/start!)
      (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
      (ui/click! robot "#stream-btn")
      (is (dac/wait-for! #(some lit? (dac/frames fake)) 5000) "the circle reaches the DAC")
      (events/dispatch! {:event/type :dev/write-state :f (fn [s] (deliver busy true) @gate s) :args []})
      (is (deref busy 2000 false) "the event thread is busy")
      (ui/mouse-click! robot button)
      (let [clicked (System/nanoTime)
            after #(dac/frames fake :since-ns (+ clicked 34000000))]
        (is (true? (dark-latch/engaged?)) "latched on the FX thread, by the press itself")
        (is (dac/wait-for! #(<= 3 (count (after))) 2000))
        (is (not-any? lit? (after)) "dark from two intervals after the press")
        (is (not (on?)) "while the event thread hasn't handled the press")
        (is (not (realized? gate))))
      (deliver gate true)
      (ui/wait-for! on?)
      (when (= :blackout? flag)
        (testing "the show clock releases BLACKOUT's latch once it has drawn the dark, and Play lights again"
          (ui/wait-for! #(not (dark-latch/engaged?)))
          (let [t (System/nanoTime)]
            (events/dispatch! {:event/type :transport/play})
            (is (dac/wait-for! #(some lit? (dac/frames fake :since-ns t)) 5000)))))
      (finally
        (deliver gate true)
        (output-runtime/drain! 2000)
        (dac/stop! fake)))))

(deftest estop-darkens-the-engines-while-the-event-thread-is-busy-test
  (toolbar-dark-while-busy! (ui/robot) "#estop-btn" :estop?))

(deftest blackout-darkens-the-engines-while-the-event-thread-is-busy-test
  (toolbar-dark-while-busy! (ui/robot) "#blackout-btn" :blackout?))
