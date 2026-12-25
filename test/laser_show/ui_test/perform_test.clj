(ns laser-show.ui-test.perform-test
  "The Perform tab: pads by mouse, touch or a learned control, the vibe strip, the
   banner, learning, a hold ending on focus loss, the meters, and safety (the show lock,
   NO OUTPUT, audience marks, a stuck pad), and the STEP pad. The pads leave out the headless robot's
   synthesized mouse events, so they are pressed with ui/press-node! and
   ui/release-node!."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.css.theme :as theme]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.events.core :as events]
            [laser-show.input.events :as input-events]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.model :as model]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.views.components.step-pad :as step-pad])
  (:import [com.sun.javafx.stage WindowHelper]
           [com.sun.javafx.tk.quantum WindowStage]
           [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control ProgressBar]
           [javafx.scene.input MouseButton MouseEvent TouchEvent TouchPoint TouchPoint$State]
           [javafx.scene.control Labeled]
           [javafx.scene.layout BackgroundFill Region]
           [javafx.scene.paint Color]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app fixtures/with-input-mapper)

(def ^:private starter-names
  {(tg/ck 0 0) "Circle" (tg/ck 1 0) "Square" (tg/ck 2 0) "Triangle" (tg/ck 3 0) "Star"})

(defn- rt [& ks] (get-in (state/get-raw-state) (into [:vibe-runtime] ks)))
(defn- intent [cell] (get-in (state/get-raw-state) [:playback :active-cues (tg/k cell)]))

(defn- open-perform! [robot]
  (ui/click! robot "#perform-tab")
  (ui/wait-for! #(= :perform (get-in (state/get-raw-state) [:ui :active-tab])))
  (ui/assert-visible! "#vibe-pad-row"))

(deftest perform-beat-squares-follow-the-clock-test
  (open-perform! (ui/robot))
  (let [t0 (System/nanoTime)
        active #(set (keep (fn [i] (when (ui/has-style-class? (str "#vibe-beat-" i) "beat-active") i)) (range 4)))]
    (show-clock/tick! t0)
    (ui/wait-for! #(= #{0} (active)))
    (doseq [[ms beat] [[600 1] [1600 3] [2100 0]]]
      (show-clock/tick! (+ t0 (* ms 1000000)))
      (ui/wait-for! #(= #{beat} (active)))
      (is (= #{beat} (active)) (str (/ ms 500.0) " beats at 120 BPM")))
    (is (nil? (get-in (state/get-raw-state) [:timing :beat-index])) "the beat never goes through app state")))

(defn- bind! [n role]
  (events/write-state! assoc-in [:config :input :trigger-map {:source :midi :channel 0 :note n}] {:type :vibe :role role}))

(defn- fire!
  [selector & evs]
  (let [^Node node (ui/query selector)]
    (ui/on-fx-thread #(doseq [e evs] (Event/fireEvent node e))))
  (ui/sync-fx!))

(defn- mouse
  [type & {:keys [button synthesized?] :or {button MouseButton/PRIMARY}}]
  (MouseEvent. type 60.0 60.0 60.0 60.0 button 1 false false false false
               (and (= MouseEvent/MOUSE_PRESSED type) (= MouseButton/PRIMARY button)) false
               (and (= MouseEvent/MOUSE_PRESSED type) (= MouseButton/SECONDARY button))
               (boolean synthesized?) false true nil))

(defn- touch [type id point-state]
  (let [point (TouchPoint. (int id) point-state 60.0 60.0 60.0 60.0 nil nil)]
    (TouchEvent. type point [point] 1 false false false false)))

(defn- notify-focus!
  [gained?]
  (ui/on-fx-thread
   #(let [glass (.getPlatformWindow ^WindowStage (WindowHelper/getPeer (ui/main-window)))
          notify (doto (.getDeclaredMethod com.sun.glass.ui.Window "notifyFocus" (into-array Class [Integer/TYPE]))
                   (.setAccessible true))]
      (.invoke notify glass (object-array [(int (if gained?
                                                  com.sun.glass.events.WindowEvent/FOCUS_GAINED
                                                  com.sun.glass.events.WindowEvent/FOCUS_LOST))]))))
  (ui/sync-fx!))

(deftest perform-tab-shows-five-pads-test
  (let [robot (ui/robot)]
    (open-perform! robot)
    (ui/assert-count! ".vibe-pad" 5)
    (doseq [role ["hit" "accent" "flash" "vibe" "blackout"]]
      (ui/assert-visible! (str "#vibe-pad-" role)))
    (ui/assert-text! "#vibe-header-name" "SHAPES")
    (is (nil? (ui/query "#vibe-header-energy")) "no energy dots")
    (is (nil? (ui/query "#vibe-output")) "the toolbar says whether it streams")
    (is (not (ui/visible? "#vibe-midi")) "nothing learned from MIDI, no controller: no MIDI line")
    (is (not (ui/visible? "#re-enable-automation")) "nothing overridden: no Back to show")
    (is (ui/has-style-class? "#vibe-chip-vibe-1" "vibe-chip-current"))
    (ui/assert-visible! "#vibe-chip-vibe-2")
    (ui/assert-text! "#vibe-pad-vibe-now" "→ Lines")
    (ui/assert-text! "#vibe-pad-hit-now" "–")
    (is (not (ui/visible? "#vibe-pad-hit-keys")) "no hint on a pad with no control")
    (ui/assert-count! ".vibe-pad-keys" 5)
    (ui/assert-text! "#vibe-learn-hint" "Right-click a pad or fader to learn a control")
    (ui/assert-visible! "#vibe-learn-all")
    (is (not (ui/visible? "#vibe-banner")))
    (ui/assert-visible! "#preview-panel")
    (is (not-any? #(.isFocusTraversable ^Node %) (ui/query-all ".vibe-pad"))
        "Space or Enter can never press a pad")))

(deftest hit-pad-hold-plays-then-release-cuts-test
  (let [robot (ui/robot)]
    (open-perform! robot)
    (ui/press-node! robot "#vibe-pad-hit")
    (ui/wait-for! #(some? (rt :voices :hit)))
    (let [{:keys [cell run]} (rt :voices :hit)]
      (is (= {:run run :decay-beats 1.0 :hold? true} (intent cell)))
      (is (= :pad (rt :held :hit :src)))
      (ui/wait-for! #(ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held"))
      (ui/assert-text! "#vibe-pad-hit-now" (starter-names cell))
      (Thread/sleep 400)
      (ui/release-node! robot "#vibe-pad-hit")
      (ui/wait-for! #(nil? (intent cell)))
      (is (nil? (rt :held :hit)) "held past the quick-tap time: cut on release")
      (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held")))
      (ui/assert-text! "#vibe-pad-hit-now" "–"))))

(deftest hit-pad-quick-click-leaves-a-decay-test
  (let [robot (ui/robot)]
    (events/write-state! assoc-in [:config :vibes :settings :quick-tap-ms] 2000)
    (open-perform! robot)
    (ui/mouse-click! robot "#vibe-pad-hit")
    (ui/wait-for! #(and (some? (rt :voices :hit)) (nil? (rt :held :hit))))
    (let [{:keys [cell run]} (rt :voices :hit)]
      (is (= {:run run :decay-beats 1.0 :hold? false} (intent cell))
          "no show clock runs here, so the decay waits for its ticks")
      (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held")))
      (ui/assert-text! "#vibe-pad-hit-now" (starter-names cell)))))

(deftest default-show-hit-plays-a-ring-with-its-effects-test
  (let [robot (ui/robot)
        lit (fn [] (let [s (state/get-raw-state)]
                     (into #{} (comp (filter :active?) (map :name)) (vals (get-in s [:chains :effect-chains])))))]
    (events/write-state! persistent/default-show-state)
    (open-perform! robot)
    (ui/wait-for! #(= ["Blank" "Shapes" "Rings" "Lines"] (mapv (fn [chip] (first (str/split chip #"  · "))) (ui/texts "#vibe-strip .button"))))
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-3})
    (ui/wait-for! #(= #{"Master" "Hue Scroll" "Throb"} (lit)))
    (ui/press-node! robot "#vibe-pad-hit")
    (ui/wait-for! #(some? (rt :voices :hit)))
    (is (= 2 (second (tg/->slot (rt :voices :hit :cell)))) "a cue of the third row, the rings")
    (ui/release-node! robot "#vibe-pad-hit")
    (ui/wait-for! #(nil? (rt :held :hit)))
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
    (ui/wait-for! #(= #{"Master" "Red" "Rock"} (lit)))))

(deftest hit-pad-touch-presses-once-test
  (testing "one finger: its touch events press and release, the mouse events JavaFX makes from it don't"
    (let [robot (ui/robot)]
      (open-perform! robot)
      (fire! "#vibe-pad-hit"
             (touch TouchEvent/TOUCH_PRESSED 1 TouchPoint$State/PRESSED)
             (mouse MouseEvent/MOUSE_PRESSED :synthesized? true))
      (ui/wait-for! #(= :pad (rt :held :hit :src)))
      (fire! "#vibe-pad-hit"
             (touch TouchEvent/TOUCH_RELEASED 1 TouchPoint$State/RELEASED)
             (mouse MouseEvent/MOUSE_RELEASED :synthesized? true)
             (mouse MouseEvent/MOUSE_CLICKED :synthesized? true))
      (ui/wait-for! #(nil? (rt :held :hit)))
      (is (events/flush!))
      (is (= 1 (rt :started)) "one cue picked"))))

(defn- vibe-setting [k] (k (library/settings (state/get-raw-state))))

(defn- taps-stay-taps!
  []
  (events/write-state! assoc-in [:config :vibes :settings :lock-hold-ms] 60000))

(deftest vibe-pad-tap-switches-and-long-press-locks-test
  (let [robot (ui/robot)
        lock-ms (vibe-setting :lock-hold-ms)]
    (taps-stay-taps!)
    (open-perform! robot)
    (ui/mouse-click! robot "#vibe-pad-vibe")
    (ui/wait-for! #(= :vibe-2 (rt :current)))
    (ui/assert-text! "#vibe-header-name" "LINES")
    (ui/wait-for! #(ui/has-style-class? "#vibe-chip-vibe-2" "vibe-chip-current"))
    (ui/assert-text! "#vibe-pad-vibe-now" "→ Shapes")
    (is (not= :locked (rt :rotation)))
    (testing "a long press locks the rotation and keeps the vibe"
      (events/write-state! assoc-in [:config :vibes :settings :lock-hold-ms] lock-ms)
      (ui/press-node! robot "#vibe-pad-vibe")
      (ui/wait-for! #(some? (rt :held :vibe)))
      (Thread/sleep (+ lock-ms 200))
      (ui/release-node! robot "#vibe-pad-vibe")
      (ui/wait-for! #(= :locked (rt :rotation)))
      (is (= :vibe-2 (rt :current)))
      (ui/assert-visible! "#vibe-header-locked")
      (ui/assert-text! "#vibe-pad-vibe-badge" "LOCKED"))))

(deftest blackout-pad-shows-banner-until-something-starts-test
  (let [robot (ui/robot)]
    (open-perform! robot)
    (events/dispatch! {:event/type :grid/activate-key :key (tg/ck 0 0)})
    (ui/wait-for! #(true? (get-in (state/get-raw-state) [:playback :playing?])))
    (ui/mouse-click! robot "#vibe-pad-blackout")
    (ui/wait-for! #(true? (rt :blackout?)))
    (ui/assert-visible! "#vibe-banner")
    (ui/assert-text! "#vibe-banner" "BLACKOUT · 1 cue held · Space brings them back")
    (ui/wait-for! #(ui/has-style-class? "#vibe-pad-blackout" "vibe-pad-on"))
    (ui/assert-text! "#vibe-pad-blackout-now" "ON")
    (doseq [role ["hit" "accent" "flash" "vibe" "blackout"]]
      (is (not (ui/has-style-class? (str "#vibe-pad-" role) "vibe-pad-dim")) role))
    (testing "a second press: still dark"
      (ui/mouse-click! robot "#vibe-pad-blackout")
      (is (events/flush!))
      (is (true? (rt :blackout?)))
      (is (false? (get-in (state/get-raw-state) [:playback :playing?]))))
    (testing "Play: the banner goes, and the pad is off"
      (events/dispatch! {:event/type :transport/play})
      (ui/wait-for! #(false? (rt :blackout?)))
      (ui/wait-for! #(not (ui/visible? "#vibe-banner")))
      (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-blackout" "vibe-pad-on"))))))

(deftest estop-dims-every-pad-test
  (let [robot (ui/robot)]
    (open-perform! robot)
    (events/dispatch! {:event/type :vibe/estop-on})
    (ui/wait-for! #(true? (rt :estop?)))
    (ui/assert-text! "#vibe-banner" "E-STOP · hold E-STOP 1 s to clear it")
    (doseq [role ["hit" "accent" "flash" "vibe" "blackout"]]
      (ui/wait-for! #(ui/has-style-class? (str "#vibe-pad-" role) "vibe-pad-dim")))))

(deftest learn-binds-a-role-to-a-note-test
  (let [robot (ui/robot)
        note-key {:source :midi :channel 0 :note 36}]
    (open-perform! robot)
    (testing "a right-click presses nothing"
      (fire! "#vibe-pad-hit"
             (mouse MouseEvent/MOUSE_PRESSED :button MouseButton/SECONDARY)
             (mouse MouseEvent/MOUSE_RELEASED :button MouseButton/SECONDARY))
      (is (events/flush!))
      (is (empty? (rt :held)))
      (is (zero? (rt :started))))
    (ui/right-click-node! robot (ui/query "#vibe-pad-hit"))
    (ui/click! robot "#vibe-pad-hit-learn")
    (ui/wait-for! #(= {:type :vibe :role :hit} (:target (learn-attempt/binding-attempt (state/get-raw-state)))))
    (ui/assert-text! "#vibe-pad-hit-badge" "LEARN")
    (ui/assert-text! "#vibe-learn-prompt" "Press the key for HIT")
    (is (ui/has-style-class? "#vibe-pad-hit" "vibe-pad-learning"))
    (is (empty? (rt :held)) "the menu pressed nothing")
    (router/dispatch! (fixtures/note :note-on 36))
    (ui/wait-for! #(= {:type :vibe :role :hit} (get-in (state/get-raw-state) [:config :input :trigger-map note-key])))
    (ui/assert-text! "#vibe-pad-hit-keys" "MIDI Ch 1 Note 36")
    (ui/wait-for! #(not (ui/visible? "#vibe-pad-hit-badge")))
    (is (not (ui/visible? "#vibe-learn-prompt")))
    (router/dispatch! (fixtures/note :note-off 36))))

(deftest a-learned-note-plays-through-the-mapper-test
  (let [robot (ui/robot)]
    (bind! 36 :hit)
    (open-perform! robot)
    (ui/assert-text! "#vibe-pad-hit-keys" "MIDI Ch 1 Note 36")
    (router/dispatch! (fixtures/note :note-on 36))
    (ui/wait-for! #(= :input (rt :held :hit :src)))
    (is (some? (intent (rt :voices :hit :cell))))
    (ui/wait-for! #(ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held"))
    (router/dispatch! (fixtures/note :note-off 36))
    (ui/wait-for! #(nil? (rt :held :hit)))
    (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held")))))

(deftest strip-chip-click-selects-test
  (let [robot (ui/robot)]
    (open-perform! robot)
    (ui/click! robot "#vibe-chip-vibe-2")
    (ui/wait-for! #(= :vibe-2 (rt :current)))
    (ui/assert-text! "#vibe-header-name" "LINES")
    (ui/wait-for! #(ui/has-style-class? "#vibe-chip-vibe-2" "vibe-chip-current"))
    (is (not (ui/has-style-class? "#vibe-chip-vibe-1" "vibe-chip-current")))))

(deftest pad-hold-ends-when-the-window-loses-focus-test
  (let [robot (ui/robot)]
    (bind! 36 :hit)
    (bind! 37 :accent)
    (open-perform! robot)
    (notify-focus! true)
    (ui/press-node! robot "#vibe-pad-hit")
    (router/dispatch! (fixtures/note :note-on 37))
    (ui/wait-for! #(and (= :pad (rt :held :hit :src)) (= :input (rt :held :accent :src))))
    (notify-focus! false)
    (is (false? (.isFocused (ui/main-window))))
    (ui/wait-for! #(nil? (rt :held :hit)))
    (is (= :input (rt :held :accent :src)) "a MIDI hold doesn't end on focus loss")
    (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held")))
    (is (ui/has-style-class? "#vibe-pad-accent" "vibe-pad-held"))
    (testing "the mouse's late release doesn't let go of a key's hold"
      (router/dispatch! (fixtures/note :note-on 36))
      (ui/wait-for! #(= :input (rt :held :hit :src)))
      (ui/release-node! robot "#vibe-pad-hit")
      (is (events/flush!))
      (is (= :input (rt :held :hit :src))))
    (router/dispatch! (fixtures/note :note-off 36))
    (router/dispatch! (fixtures/note :note-off 37))
    (ui/wait-for! #(empty? (rt :held)))))

(defn- vibe-runtime! [m]
  (events/write-state! update :vibe-runtime merge m))

(defn- countdown-opacity []
  (let [^Node n (first (ui/query-all "#vibe-countdown"))]
    (ui/on-fx-thread #(.getOpacity n))))

(deftest auto-switch-and-countdown-test
  (let [robot (ui/robot)]
    (open-perform! robot)
    (is (not (ui/selected? "#vibe-auto")) "off in a new project (V4 A)")
    (is (not (ui/visible? "#vibe-countdown")))
    (ui/click! robot "#vibe-auto")
    (ui/wait-for! #(true? (rt :auto?)))
    (ui/assert-selected! "#vibe-auto")
    (ui/assert-visible! "#vibe-countdown")
    (ui/assert-text! "#vibe-countdown" "ACTIVE 0:00 / 0:45")
    (testing "it counts the vibe's time"
      (let [entered-at (- (System/currentTimeMillis) 31500)
            shown-secs #(some->> (ui/node-text "#vibe-countdown") (re-matches #"ACTIVE 0:(\d\d) / 0:45") second parse-long)]
        (vibe-runtime! {:current :vibe-1 :entered-at entered-at})
        (ui/wait-for! #(when-let [s (shown-secs)]
                         (<= 31 s (quot (- (System/currentTimeMillis) entered-at) 1000))))))
    (testing "a session's choice: no undo step, nothing unsaved"
      (is (empty? (get-in (state/get-raw-state) [:history :undo-stack])))
      (is (false? (get-in (state/get-raw-state) [:project :dirty?]))))
    (testing "locked, there is nothing to count"
      (vibe-runtime! {:rotation :locked})
      (ui/wait-for! #(not (ui/visible? "#vibe-countdown")))
      (vibe-runtime! {:rotation :active})
      (ui/assert-visible! "#vibe-countdown"))
    (ui/click! robot "#vibe-auto")
    (ui/wait-for! #(false? (rt :auto?)))
    (ui/wait-for! #(not (ui/visible? "#vibe-countdown")))
    (is (not (ui/selected? "#vibe-auto")))))

(deftest armed-state-shows-the-next-vibe-test
  (let [robot (ui/robot)
        t0 (System/nanoTime)
        tick! #(show-clock/tick! (+ t0 (* % 1000000)))
        now #(System/currentTimeMillis)]
    (open-perform! robot)
    (ui/click! robot "#vibe-auto")
    (ui/wait-for! #(true? (rt :auto?)))
    (testing "Shapes has played its 45 s: the show clock arms it, and the countdown says what comes next"
      (vibe-runtime! {:current :vibe-1 :entered-at (- (now) 46000) :last-hit-at (now)})
      (tick! 0)
      (ui/wait-for! #(= :armed (rt :rotation)))
      (ui/assert-text! "#vibe-countdown" "ARMED → next: Lines")
      (is (ui/has-style-class? "#vibe-countdown" "vibe-countdown-armed"))
      (is (<= 0.35 (countdown-opacity) 1.0) "it pulses")
      (is (= :vibe-1 (rt :current)) "a HIT a moment ago: no gap yet"))
    (testing "at a phrase gap the vibe changes, and its time starts again"
      (vibe-runtime! {:last-hit-at (- (now) 5000)})
      (tick! 17)
      (ui/wait-for! #(= :vibe-2 (rt :current)))
      (ui/assert-text! "#vibe-header-name" "LINES")
      (ui/wait-for! #(= "ACTIVE 0:00 / 0:45" (ui/node-text "#vibe-countdown")))
      (is (not (ui/has-style-class? "#vibe-countdown" "vibe-countdown-armed")))
      (is (= 1.0 (countdown-opacity))))))

(defn- opacity [selector]
  (let [^Node n (first (ui/query-all selector))]
    (ui/on-fx-thread #(.getOpacity n))))

(defn- pulse [role] (get-in (state/get-raw-state) [:playback :pulses role]))

(deftest pad-pulse-bar-flashes-on-a-press-test
  (let [robot (ui/robot)
        t0 (System/nanoTime)
        tick! #(show-clock/tick! (+ t0 (* % 1000000)))]
    (taps-stay-taps!)
    (open-perform! robot)
    (tick! 0)
    (is (= 0.0 (opacity "#vibe-pad-hit-pulse")) "dark before any press")
    (ui/mouse-click! robot "#vibe-pad-hit")
    (ui/wait-for! #(= {:id 1 :held? false} (pulse :hit)))
    (tick! 17)
    (ui/wait-for! #(= 1.0 (opacity "#vibe-pad-hit-pulse")))
    (is (= 0.0 (opacity "#vibe-pad-accent-pulse")) "only its own pad's")
    (is (= 0.0 (opacity "#vibe-header-flash")) "a press isn't a vibe change")
    (tick! 142)
    (ui/wait-for! #(< 0.45 (opacity "#vibe-pad-hit-pulse") 0.55))
    (tick! 267)
    (ui/wait-for! #(= 0.0 (opacity "#vibe-pad-hit-pulse")))
    (is (= 0.0 (opacity "#vibe-pad-hit-pulse")) "gone half a beat after the press")
    (testing "a vibe change flashes the header, and VIBE's bar"
      (ui/mouse-click! robot "#vibe-pad-vibe")
      (ui/wait-for! #(= {:id 1} (pulse :vibe)))
      (tick! 300)
      (ui/wait-for! #(= 1.0 (opacity "#vibe-header-flash")))
      (is (= 1.0 (opacity "#vibe-pad-vibe-pulse"))))))

(deftest pad-names-its-reactions-test
  (let [robot (ui/robot)]
    (doseq [kind [:punch-size :step-colour :fade-in]]
      (events/dispatch! {:event/type :vibe/add-reaction :vibe :vibe-1 :kind kind}))
    (ui/wait-for! #(= 3 (count (get-in (state/get-raw-state) [:config :vibes :library :vibe-1 :fx]))))
    (open-perform! robot)
    (ui/assert-text! "#vibe-pad-hit-reactions" "Punch size · Step colour")
    (ui/assert-visible! "#vibe-pad-hit-reactions")
    (ui/assert-text! "#vibe-pad-vibe-reactions" "Fade in")
    (is (not (ui/visible? "#vibe-pad-accent-reactions")) "ACCENT has none")
    (testing "another vibe: its own"
      (ui/click! robot "#vibe-chip-vibe-2")
      (ui/wait-for! #(not (ui/visible? "#vibe-pad-hit-reactions"))))))

(deftest effects-only-pad-says-so-test
  (let [robot (ui/robot)]
    (events/write-state! assoc-in [:config :vibes :library :vibe-1 :accent :cells] [])
    (events/dispatch! {:event/type :vibe/add-reaction :vibe :vibe-1 :kind :scatter})
    (ui/wait-for! #(seq (get-in (state/get-raw-state) [:config :vibes :library :vibe-1 :fx])))
    (open-perform! robot)
    (ui/assert-text! "#vibe-pad-accent-now" "Effects only")
    (ui/assert-text! "#vibe-pad-accent-reactions" "Scatter")
    (ui/press-node! robot "#vibe-pad-accent")
    (ui/wait-for! #(= {:id 1 :held? true :src :pad} (pulse :accent)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-pad-accent" "vibe-pad-held"))
    (is (empty? (get-in (state/get-raw-state) [:playback :active-cues])) "it plays no cue")
    (is (true? (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [1 3] :active?))) "the vibe's reactions are on (the Master has [0 3])")
    (ui/assert-text! "#vibe-pad-accent-now" "Effects only")
    (ui/release-node! robot "#vibe-pad-accent")
    (ui/wait-for! #(= {:id 1 :held? false} (pulse :accent)))
    (is (= {:id 1 :held? false} (pulse :accent)) "the pad's release lets go of the pulse")
    (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-accent" "vibe-pad-held")))
    (testing "a role with neither cues nor reactions says it has nothing to play"
      (events/write-state! assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])
      (ui/mouse-click! robot "#vibe-pad-hit")
      (ui/assert-text! "#vibe-pad-hit-now" "Nothing to play"))))

(defn- progress [selector]
  (let [^ProgressBar bar (first (ui/query-all selector))]
    (ui/on-fx-thread #(.getProgress bar))))

(defn- meter-ticks
  []
  (let [t0 (System/nanoTime)
        n (atom 0)]
    #(show-clock/tick! (+ t0 (* (swap! n inc) 17 1000000)))))

(deftest meters-follow-the-store-and-say-not-wired-test
  (let [robot (ui/robot)
        tick! (meter-ticks)
        controls {:slider-1 1 :slider-2 2}
        fader! (fn [slot v]
                 (router/dispatch! (input-events/control-change :midi 0 (controls slot) v))
                 (tick!))]
    (try
      (store/clear-continuous-values!)
      (events/write-state! assoc-in [:config :input :macro-map] {[:midi 0 1] :slider-1 [:midi 0 2] :slider-2})
      (open-perform! robot)
      (tick!)
      (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity –")
      (ui/assert-text! "#vibe-meter-slider-2-text" "Morph – · not wired")
      (is (ui/has-style-class? "#vibe-meter-slider-2" "vibe-meter-off") "dimmed, and says so")
      (is (not (ui/has-style-class? "#vibe-meter-slider-1" "vibe-meter-off")) "a new project's Master wires Intensity")
      (testing "a learned control's value, through the input mapper, drawn from the next tick"
        (fader! :slider-1 0.45)
        (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity 45 %")
        (is (< (Math/abs (- 0.45 (progress "#vibe-meter-slider-1-bar"))) 1e-9))
        (fader! :slider-1 0.0)
        (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity 0 %")
        (is (= 0.0 (progress "#vibe-meter-slider-1-bar")) "dark, and Perform says so"))
      (testing "a Morph in the vibe that plays wires fader 2"
        (events/dispatch! {:event/type :vibe/add-morph :vibe :vibe-1 :kind :size})
        (ui/wait-for! #(not (ui/has-style-class? "#vibe-meter-slider-2" "vibe-meter-off")))
        (ui/assert-text! "#vibe-meter-slider-2-text" "Morph –")
        (fader! :slider-2 1.0)
        (ui/assert-text! "#vibe-meter-slider-2-text" "Morph 100 %"))
      (testing "in a vibe that doesn't, it does nothing, and the meter says so"
        (ui/click! robot "#vibe-chip-vibe-2")
        (ui/wait-for! #(= :vibe-2 (rt :current)))
        (ui/wait-for! #(ui/has-style-class? "#vibe-meter-slider-2" "vibe-meter-off"))
        (ui/assert-text! "#vibe-meter-slider-2-text" "Morph 100 % · not wired"))
      (finally
        (store/clear-continuous-values!)))))

(defn- pc-bar-fills-meter?
  [slot]
  (let [^Region meter (ui/query (str "#vibe-meter-" (name slot)))
        ^Region bar (ui/query (str "#vibe-meter-" (name slot) "-bar"))]
    (ui/on-fx-thread #(let [inner (- (.getWidth meter) (.snappedLeftInset meter) (.snappedRightInset meter))]
                        (and (< 100.0 inner) (< (Math/abs (- inner (.getWidth bar))) 1.0))))))

(deftest meter-bar-fills-its-width-without-a-clock-test
  (testing "no show clock ticks: the bar follows the meter's width by layout alone"
    (open-perform! (ui/robot))
    (ui/set-size! (ui/main-window) 1200 800)
    (ui/wait-for! #(and (pc-bar-fills-meter? :slider-1) (pc-bar-fills-meter? :slider-2)))
    (ui/set-size! (ui/main-window) 1500 800)
    (ui/wait-for! #(and (pc-bar-fills-meter? :slider-1) (pc-bar-fills-meter? :slider-2)))
    (testing "learning: only its border's colour changes, so the bar keeps its width"
      (let [width #(ui/on-fx-thread (fn [] (.getWidth ^Region (ui/query "#vibe-meter-slider-1-bar"))))
            before (width)]
        (events/dispatch! {:event/type :input/start-learn :target-action {:type :macro :slot :slider-1} :capture :continuous
                           :document-id (get-in (state/get-raw-state) [:project :document-id])})
        (ui/wait-for! #(ui/has-style-class? "#vibe-meter-slider-1" "vibe-meter-learning"))
        (ui/sync-fx!)
        (is (= before (width)))))))

(deftest meters-say-a-dash-for-an-unbound-slot-test
  (let [robot (ui/robot)
        tick! (meter-ticks)]
    (try
      (store/clear-continuous-values!)
      (events/write-state! assoc-in [:config :input :macro-map] {[:midi 0 7] :slider-1})
      (open-perform! robot)
      (router/dispatch! (input-events/control-change :midi 0 7 0.3))
      (tick!)
      (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity 30 %")
      (testing "Cleared: the meter says – (the Master is at its default), though the control keeps its value"
        (events/dispatch! {:event/type :vibe/clear-control :slot :slider-1})
        (ui/wait-for! #(empty? (get-in (state/get-raw-state) [:config :input :macro-map])))
        (tick!)
        (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity –")
        (is (= 0.0 (progress "#vibe-meter-slider-1-bar")))
        (is (= 0.3 (store/get-continuous-value [:midi 0 7] nil))))
      (testing "and for a slot nothing was ever learned for, whatever the store holds"
        (store/set-continuous-value! [:macro :slider-2] 0.9)
        (tick!)
        (ui/assert-text! "#vibe-meter-slider-2-text" "Morph – · not wired"))
      (finally
        (store/clear-continuous-values!)))))

(deftest show-lock-switch-blocks-a-cell-move-test
  (let [robot (ui/robot)
        move {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 5 :to-row 2}
        cue-at #(get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) %))]
    (events/write-state! assoc-in [:config :vibes :settings :quick-tap-ms] 2000)
    (open-perform! robot)
    (is (not (ui/selected? "#vibe-show-lock")) "unlocked in a new project")
    (ui/click! robot "#vibe-show-lock")
    (ui/wait-for! #(true? (get-in (state/get-raw-state) [:ui :show-lock?])))
    (ui/assert-selected! "#vibe-show-lock")
    (testing "a drag's drop on the grid is refused, and the header says so"
      (events/dispatch! move)
      (ui/assert-text! "#vibe-lock-notice" "Move Cell refused")
      (is (some? (cue-at [0 0])) "the cell stays where it was")
      (is (nil? (cue-at [5 2])))
      (is (empty? (get-in (state/get-raw-state) [:history :undo-stack])) "and no undo step"))
    (testing "the pads still play"
      (ui/mouse-click! robot "#vibe-pad-hit")
      (ui/wait-for! #(some? (rt :voices :hit))))
    (testing "unlocked: the notice goes, and the move works again"
      (ui/click! robot "#vibe-show-lock")
      (ui/wait-for! #(false? (get-in (state/get-raw-state) [:ui :show-lock?])))
      (ui/wait-for! #(not (ui/visible? "#vibe-lock-notice")))
      (events/dispatch! move)
      (ui/wait-for! #(some? (cue-at [5 2]))))))

(deftest band-says-no-output-on-perform-test
  (let [robot (ui/robot)]
    (events/write-state! #(-> %
                              (assoc-in [:config :vibes :settings :quick-tap-ms] 2000)
                              (assoc :projectors {:a {:name "Laser L" :host "10.0.0.9" :enabled? false}})))
    (open-perform! robot)
    (ui/assert-text! "#status-band-word" "LASERS OFF")
    (is (ui/has-style-class? "#status-band" "status-band-large") "read from two metres")
    (ui/mouse-click! robot "#vibe-pad-hit")
    (ui/wait-for! #(some? (rt :voices :hit)))
    (ui/assert-text! "#status-band-word" "NO OUTPUT")
    (ui/assert-text! "#status-band-text" "A cue plays, but Stream is off")
    (is (some? (intent (rt :voices :hit :cell))) "the press plays, into nothing")
    (try
      (testing "Stream with no projector enabled"
        (ui/click! robot "#stream-btn")
        (ui/assert-text! "#streaming-status-label" "No projectors enabled")
        (ui/assert-text! "#status-band-text" "A cue plays, but no laser is On"))
      (ui/click! robot "#stream-btn")
      (ui/assert-text! "#streaming-status-label" "Not streaming")
      (ui/assert-text! "#status-band-text" "A cue plays, but Stream is off")
      (finally
        (output-runtime/drain! 2000)))))

(deftest audience-indicators-follow-the-checkbox-test
  (let [robot (ui/robot)
        allowed? #(get-in (state/get-raw-state) [:config :vibes :library :vibe-1 :allow-audience?])
        with-ids (fn [items] (mapv #(assoc % :id (random-uuid)) items))
        steps {:rows [:auto.laser/main :balcony] :steps [[:auto.laser/main] [:balcony]] :rate 1.0 :offset 0.0
               :step-on :clock :clock :cue :restart-on :own}]
    (events/write-state! #(-> %
                              (assoc-in [:rig :order] [:main :aud])
                              (assoc :projectors {:main {:name "Main" :host "10.0.0.1" :enabled? true :zone-groups []}
                                                  :aud {:name "Aud" :host "10.0.0.2" :enabled? false :exclude-from-all? true
                                                        :tags #{:crowd-scanning} :zone-groups [:balcony]}})
                              (assoc-in [:zone-groups :balcony] {:id :balcony :name "Balcony" :color "#123456"})
                              (tg/with-cue [0 0] {:items (with-ids [{:type :preset :preset-id :circle}])
                                                  :target-steps steps})
                              (tg/with-fx [1 3] (update (reactions/reaction-cell :energy-size "Shapes") :items with-ids))
                              (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 0 0)])
                              (assoc-in [:config :vibes :library :vibe-1 :fx] [(tg/fk 1 3)])))
    (fixtures/open-vibes! robot)
    (ui/assert-text! "#vibe-pick-0-0-roles" "audience")
    (open-perform! robot)
    (ui/assert-text! "#vibe-pad-hit-now" "Effects only")
    (ui/assert-text! "#vibe-pad-hit-reactions" "Energy size")
    (is (not (ui/visible? "#vibe-pad-hit-audience")) "Shapes never plays its cue: no badge")
    (is (not (ui/visible? "#vibe-header-audience")))
    (testing "Allow audience cues ticked: the picker's block goes; Perform marks HIT, and it plays a cue again"
      (fixtures/open-vibes! robot)
      (ui/click! robot "#vibe-allow-audience")
      (ui/wait-for! #(true? (allowed?)))
      (ui/assert-text! "#vibe-pick-0-0-roles" "")
      (is (not (ui/has-style-class? "#vibe-pick-0-0-roles" "vibe-pick-blocked")))
      (open-perform! robot)
      (ui/assert-visible! "#vibe-pad-hit-audience")
      (ui/assert-text! "#vibe-pad-hit-audience" "AUDIENCE")
      (ui/assert-visible! "#vibe-header-audience")
      (ui/assert-text! "#vibe-header-audience" "AUDIENCE ALLOWED")
      (ui/assert-text! "#vibe-pad-hit-now" "–"))
    (testing "unticked: as it was"
      (fixtures/open-vibes! robot)
      (ui/click! robot "#vibe-allow-audience")
      (ui/wait-for! #(false? (allowed?)))
      (ui/assert-text! "#vibe-pick-0-0-roles" "audience")
      (open-perform! robot)
      (ui/assert-text! "#vibe-pad-hit-now" "Effects only")
      (is (not (ui/visible? "#vibe-pad-hit-audience")))
      (is (not (ui/visible? "#vibe-header-audience"))))))

(deftest stuck-pad-shows-its-problem-test
  (let [robot (ui/robot)]
    (events/write-state! assoc-in [:config :vibes :settings :max-hold-secs] 0.5)
    (open-perform! robot)
    (ui/press-node! robot "#vibe-pad-hit")
    (ui/wait-for! #(= :pad (rt :held :hit :src)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held"))
    (show-clock/tick! (System/nanoTime))
    (Thread/sleep 600)
    (show-clock/tick! (System/nanoTime))
    (ui/wait-for! #(= {:role :hit :why :stuck-key} (rt :problem)))
    (is (nil? (rt :held :hit)) "the show clock's watchdog let go of it")
    (ui/assert-text! "#vibe-pad-hit-now" "Stuck key released")
    (ui/wait-for! #(not (ui/has-style-class? "#vibe-pad-hit" "vibe-pad-held")))
    (testing "the mouse's late release changes nothing"
      (ui/release-node! robot "#vibe-pad-hit")
      (is (events/flush!))
      (is (= {:role :hit :why :stuck-key} (rt :problem))))
    (testing "the next good press clears it"
      (events/write-state! assoc-in [:config :vibes :settings :quick-tap-ms] 2000)
      (ui/mouse-click! robot "#vibe-pad-hit")
      (ui/wait-for! #(nil? (rt :problem)))
      (ui/wait-for! #(not= "Stuck key released" (ui/node-text "#vibe-pad-hit-now"))))))

(defn- back-to-show-fills
  []
  (let [^Region button (ui/query "#re-enable-automation")]
    (ui/on-fx-thread #(do (.applyCss button)
                          (mapv (fn [^BackgroundFill f] (str (.getFill f))) (some-> button .getBackground .getFills))))))

(defn- back-to-show-text-fill
  []
  (let [^Labeled button (ui/query "#re-enable-automation")]
    (ui/on-fx-thread #(do (.applyCss button) (str (.getTextFill button))))))

(deftest re-enable-automation-button-test
  (testing "a FLASH press while a show plays its recorded look lights Back to show; a click puts the show's look back"
    (let [robot (ui/robot)
          tick! (meter-ticks)
          show-id #uuid "00000000-0000-4000-8000-0000000005f1"
          show (model/normalize-timeline-cue
                (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn")))
          overridden? #(seq (get-in (state/get-raw-state) [:playback :automation]))]
      (events/write-state! assoc-in [:chains :shows show-id] show)
      (events/dispatch! {:event/type :timeline/play :show-id show-id})
      (open-perform! robot)
      (dotimes [_ 3] (tick!))
      (is (not (ui/visible? "#re-enable-automation")) "nothing handed back yet: hidden")
      (ui/press-node! robot "#vibe-pad-flash")
      (ui/release-node! robot "#vibe-pad-flash")
      (ui/wait-for! #(do (tick!) (overridden?)))
      (ui/wait-for! #(ui/visible? "#re-enable-automation"))
      (ui/assert-text! "#re-enable-automation" "Back to show")
      (is (ui/enabled? "#re-enable-automation"))
      (is (= [(str (Color/web (:orange theme/base-colors)))] (back-to-show-fills)) "lit orange")
      (is (= (str (Color/web (:bg-base theme/base-colors))) (back-to-show-text-fill))
          "its text dark on the orange, readable from two metres, as an armed track's on red")
      (ui/click! robot "#re-enable-automation")
      (ui/wait-for! #(do (tick!) (not (overridden?))))
      (ui/wait-for! #(not (ui/visible? "#re-enable-automation"))))))

(deftest meter-says-the-show-value-test
  (testing "while a playing show's curve drives fader 1, its meter says the show's value; a fader move hands it back"
    (let [robot (ui/robot)
          tick! (meter-ticks)
          show-id #uuid "00000000-0000-4000-8000-0000000005f1"
          show (-> (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn"))
                   (update :items (fn [items] (mapv #(cond-> % (= :a1 (:id %)) (assoc :points [[0.0 0.75]])) items)))
                   model/normalize-timeline-cue)
          fader! (fn [v]
                   (router/dispatch! (input-events/control-change :midi 0 1 v))
                   (tick!))]
      (try
        (store/clear-continuous-values!)
        (events/write-state! assoc-in [:config :input :macro-map] {[:midi 0 1] :slider-1})
        (events/write-state! assoc-in [:chains :shows show-id] show)
        (open-perform! robot)
        (fader! 0.45)
        (events/dispatch! {:event/type :timeline/play :show-id show-id})
        (ui/wait-for! #(do (tick!) (some? (get-in (show-time/latest) [:automation :slider-1]))))
        (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity 45 % · show 75 %")
        (is (< (Math/abs (- 0.45 (progress "#vibe-meter-slider-1-bar"))) 1e-9) "the bar is the live fader's")
        (fader! 0.6)
        (ui/wait-for! #(do (tick!) (seq (get-in (state/get-raw-state) [:playback :automation]))))
        (ui/assert-text! "#vibe-meter-slider-1-text" "Intensity 60 %")
        (ui/wait-for! #(ui/visible? "#re-enable-automation"))
        (finally
          (store/clear-continuous-values!))))))

(deftest step-pad-steps-a-cue-test
  (let [robot (ui/robot)
        step #(get-in (show-time/latest) [:target-steps (tg/ck 0 0)])]
    (events/write-state! tg/assoc-cue-in [0 0] [:target-steps]
                         {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]
                          :rate 1.0 :offset 0.0 :step-on :zone-step :clock :cue :restart-on :own})
    (open-perform! robot)
    (ui/wait-for! #(ui/visible? "#step-pad"))
    (is (= (step-pad/tooltip nil) (ui/tooltip-text "#step-pad")))
    (ui/assert-text! "#step-pad-count" "0")
    (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
    (ui/wait-for! #(some? (intent [0 0])))
    (fixtures/with-clock
     (fn [_]
       (testing "the cue plays its steps at step 0 before a press"
         (ui/wait-for! #(= 0 (step))))
       (ui/press-node! robot "#step-pad")
       (ui/release-node! robot "#step-pad")
       (ui/wait-for! #(= 1 (get-in (state/get-raw-state) [:playback :pulses :zone-step :id])))
       (testing "the clock stamps the press: the count, and the cue's next step"
         (ui/wait-for! #(= "1" (ui/node-text "#step-pad-count")))
         (ui/wait-for! #(= 1 (step))))
       (ui/press-node! robot "#step-pad")
       (ui/release-node! robot "#step-pad")
       (ui/wait-for! #(= 2 (step)))
       (ui/wait-for! #(= "2" (ui/node-text "#step-pad-count")))))))
