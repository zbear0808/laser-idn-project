(ns laser-show.ui-test.vibes-test
  "The Vibes tab: the vibes, the editor and its picker, Make from rows,
   Learn all, learning a fader and the faders' buttons, deleting the vibe
   that plays and undoing a delete, and the tap reaction menus. And the
   Grid and Effects tabs stay as they were (V8 B: the vibe stuff has its own
   tabs), with cells that are in vibes.

   The picker's cells are grid cells (views/components/grid_cell.clj
   generic-grid-cell), whose plain click handler takes the robot's clicks."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.input-mapper :as input-mapper]
            [laser-show.input.events :as input-events]
            [laser-show.input.learn :as learn]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as input-router]
            [laser-show.input.store :as store]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.vibes.faders :as faders]
            [laser-show.views.components.applied-value :as applied-value])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control CheckBox Labeled MenuButton MenuItem]))

(defn- with-input-mapper
  "start-test! doesn't start the input mapper (app.clj:252); Learn all's
   notes go through it, as a controller's do."
  [tests]
  (input-mapper/set-dispatch-fn! events/dispatch!)
  (input-mapper/start-mapper!)
  (try
    (tests)
    (finally
      (input-mapper/stop-mapper!)
      (input-mapper/set-dispatch-fn! nil))))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app with-input-mapper)

(defn- app-state [] (state/get-raw-state))
(defn- vibes [& ks] (get-in (app-state) (into [:config :vibes] ks)))
(defn- rt [& ks] (get-in (app-state) (into [:vibe-runtime] ks)))
(defn- edited [] (get-in (app-state) [:ui :vibes :selected]))
(defn- undo-stack [] (get-in (app-state) [:history :undo-stack]))
(defn- undo-label [] (:description (peek (undo-stack))))
(defn- learning-target [] (learn-attempt/learning-target (app-state)))
(defn- fx-on? [cell] (true? (get-in (app-state) [:chains :effect-chains cell :active?])))

(defn- open-vibes! [robot]
  (ui/click! robot "#vibes-tab")
  (ui/wait-for! #(= :vibes (get-in (app-state) [:ui :active-tab])))
  (ui/assert-visible! "#vibe-editor"))

(defn- texts
  "The texts of the nodes matching selector, in scene order."
  [selector]
  (mapv #(.getText ^Labeled %) (ui/query-all selector)))

(defn- with-effect-cell
  "The app with an effect cell at cell, off."
  [cell]
  (events/write-state! assoc-in [:chains :effect-chains cell]
                       {:active? false :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}]}))

(defn- note [type n]
  {:type type :source :midi :channel 0 :note n :velocity (if (= :note-on type) 1.0 0.0)
   :timestamp (System/currentTimeMillis)})

(defn- note-key [n] {:source :midi :channel 0 :note n})


(deftest vibes-tab-shows-the-vibes-and-edits-the-first-test
  (let [robot (ui/robot)]
    (is (= ["Grid" "Vibes" "Perform" "Shows" "Effects" "Projectors" "Zone Groups" "Settings"]
           (mapv #(.getText ^Labeled %) (ui/children ".tab-header")))
        "Grid, Vibes, Perform, Shows, then the rest")
    (open-vibes! robot)
    (is (= ["#vibe-card-vibe-1" "#vibe-card-vibe-2"] (mapv #(str "#" (.getId ^Node %)) (ui/query-all ".vibe-card"))))
    (is (ui/has-style-class? "#vibe-card-vibe-1" "vibe-card-selected") "nothing selected yet: the first")
    (ui/assert-text! "#vibe-name-field" "Shapes")
    (is (ui/has-style-class? "#vibe-slot-hit" "vibe-slot-active"))
    (ui/assert-count! ".vibe-pick" 32)
    (is (= #{"#vibe-pick-0-0" "#vibe-pick-1-0" "#vibe-pick-2-0" "#vibe-pick-3-0"}
           (set (map #(str "#" (.getId ^Node %)) (ui/query-all ".vibe-pick-in"))))
        "Shapes' HIT pool is in")
    (ui/assert-text! "#vibe-pick-2-0-pos" "3")
    (is (not (ui/visible? "#preview-panel")) "no preview beside the Vibes tab: the editor and the picker need the width")
    (is (= ["✓ Make cues on the Grid tab" "✓ Add a vibe" "✓ Put HIT cues in every vibe" "○ Learn the five controls (0 of 5)"]
           (texts ".vibe-check")))
    (is (= ["0 of 5 controls learned"] (texts ".vibe-lint-row")))
    (ui/assert-visible! "#vibe-rules")
    (ui/assert-count! ".vibe-control" 5)))

(deftest new-vibe-is-selected-test
  (let [robot (ui/robot)]
    (open-vibes! robot)
    (ui/click! robot "#vibe-add")
    (ui/wait-for! #(= [:vibe-1 :vibe-2 :vibe-3] (vibes :order)))
    (ui/wait-for! #(= :vibe-3 (edited)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-card-vibe-3" "vibe-card-selected"))
    (is (not (ui/has-style-class? "#vibe-card-vibe-1" "vibe-card-selected")))
    (ui/assert-text! "#vibe-name-field" "Vibe 3")
    (is (= "Add Vibe" (undo-label)))
    (is (empty? (ui/query-all ".vibe-pick-in")) "a new vibe has nothing in HIT")
    (testing "renamed with Enter"
      (ui/fill! robot "#vibe-name-field" "Warm-up")
      (ui/submit! robot "#vibe-name-field")
      (ui/wait-for! #(= "Warm-up" (vibes :library :vibe-3 :name)))
      (ui/wait-for! #(str/includes? (ui/node-text "#vibe-card-vibe-3") "Warm-up"))
      (is (= "Rename Vibe" (undo-label))))
    (testing "colour and energy"
      (ui/click! robot "#vibe-color-3")
      (ui/wait-for! #(= "#1ABC9C" (vibes :library :vibe-3 :color)))
      (ui/click! robot "#vibe-energy-4")
      (ui/wait-for! #(= 4 (vibes :library :vibe-3 :energy)))
      (is (= "Change Vibe" (undo-label))))))

(deftest clicking-picker-cells-fills-the-hit-pool-test
  (let [robot (ui/robot)
        hit #(vibes :library :vibe-3 :hit :cells)]
    (open-vibes! robot)
    (ui/click! robot "#vibe-add")
    (ui/wait-for! #(= :vibe-3 (edited)))
    (ui/click! robot "#pick-cell-5-0")
    (ui/wait-for! #(= [[5 0]] (hit)))
    (ui/click! robot "#pick-cell-2-0")
    (ui/wait-for! #(= [[5 0] [2 0]] (hit)))
    (is (= [[5 0] [2 0]] (hit)) "a pool's order is the order of the clicks")
    (is (= "Edit Vibe Cues" (undo-label)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-pick-2-0" "vibe-pick-in"))
    (ui/assert-text! "#vibe-pick-2-0-pos" "2")
    (testing "a click on a cell in the pool takes it out"
      (ui/click! robot "#pick-cell-5-0")
      (ui/wait-for! #(= [[2 0]] (hit)))
      (ui/wait-for! #(not (ui/has-style-class? "#vibe-pick-5-0" "vibe-pick-in"))))
    (testing "an empty cell isn't put in"
      (let [steps (count (undo-stack))]
        (ui/click! robot "#pick-cell-0-2")
        (is (events/flush!))
        (is (= [[2 0]] (hit)))
        (is (= steps (count (undo-stack))))))
    (testing "the BED slot holds one cell; HIT's cells say they are HIT's"
      (ui/click! robot "#vibe-slot-bed")
      (ui/wait-for! #(ui/has-style-class? "#vibe-slot-bed" "vibe-slot-active"))
      (ui/assert-text! "#vibe-pick-2-0-roles" "HIT")
      (ui/click! robot "#pick-cell-1-0")
      (ui/wait-for! #(= [1 0] (vibes :library :vibe-3 :bed)))
      (ui/click! robot "#pick-cell-3-0")
      (ui/wait-for! #(= [3 0] (vibes :library :vibe-3 :bed)))
      (ui/wait-for! #(= #{"#vibe-pick-3-0"} (set (map (fn [n] (str "#" (.getId ^Node n))) (ui/query-all ".vibe-pick-in"))))))))

(deftest fx-picker-switches-the-playing-vibes-effects-test
  (let [robot (ui/robot)]
    (with-effect-cell [0 0])
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
    (ui/wait-for! #(= :vibe-1 (rt :current)))
    (open-vibes! robot)
    (ui/click! robot "#vibe-slot-fx")
    (ui/wait-for! #(ui/has-style-class? "#vibe-slot-fx" "vibe-slot-active"))
    (ui/assert-count! ".vibe-pick-fx" 32)
    (ui/click! robot "#pick-fx-cell-0-0")
    (ui/wait-for! #(= [[0 0]] (vibes :library :vibe-1 :fx)))
    (ui/wait-for! #(fx-on? [0 0]))
    (is (= "Edit Vibe Effects" (undo-label)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-pick-fx-0-0" "vibe-pick-in"))
    (testing "Shapes plays: out of its FX set, the cell goes off at once"
      (ui/click! robot "#pick-fx-cell-0-0")
      (ui/wait-for! #(= [] (vibes :library :vibe-1 :fx)))
      (ui/wait-for! #(not (fx-on? [0 0]))))))

(deftest make-from-rows-button-test
  (let [robot (ui/robot)]
    (open-vibes! robot)
    (ui/click! robot "#vibe-make-from-rows")
    (ui/wait-for! #(= [:vibe-1 :vibe-2 :vibe-3] (vibes :order)))
    (is (= ["Row A" (mapv #(vector % 0) (range 8))]
           ((juxt :name (comp :cells :hit)) (vibes :library :vibe-3))))
    (is (= "Make Vibes From Rows" (undo-label)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-card-vibe-3" "vibe-card-selected"))
    (ui/assert-text! "#vibe-name-field" "Row A")
    (testing "again: the row is a pool already, so nothing changes"
      (let [steps (count (undo-stack))
            before (vibes)]
        (ui/click! robot "#vibe-make-from-rows")
        (is (events/flush!))
        (is (= before (vibes)))
        (is (= steps (count (undo-stack))))))))

(deftest learn-all-binds-five-roles-in-order-test
  (let [robot (ui/robot)
        roles [:hit :accent :flash :vibe :blackout]
        learn-all! (fn []
                     (ui/click! robot "#vibe-learn-all")
                     (doseq [[i role] (map-indexed vector roles)]
                       (ui/wait-for! #(= {:type :vibe :role role} (learning-target)))
                       (ui/assert-text! "#vibe-wizard-status"
                                        (str "Press the key for " (str/upper-case (name role)) " (" (inc i) " of 5)"))
                       (input-router/dispatch! (note :note-on (+ 36 i)))
                       (ui/wait-for! #(= {:type :vibe :role role}
                                         (get-in (app-state) [:config :input :trigger-map (note-key (+ 36 i))])))
                       (input-router/dispatch! (note :note-off (+ 36 i))))
                     (ui/wait-for! #(nil? (learning-target)))
                     (is (events/flush!)))]
    (open-vibes! robot)
    (learn-all!)
    (is (nil? (learn-attempt/active-learn (app-state))) "invariant 8: it ends, nothing left learning")
    (is (nil? (input-router/learn-listener-id)) "and no listener")
    (ui/wait-for! #(not (ui/visible? "#vibe-wizard-status")))
    (ui/assert-text! "#vibe-control-hit-keys" "MIDI Ch 1 Note 36")
    (ui/assert-text! "#vibe-control-blackout-keys" "MIDI Ch 1 Note 40")
    (ui/assert-text! "#vibe-check-controls" "✓ Learn the five controls (5 of 5)")
    (testing "again with the same keys: each binds as before, and no press plays its old role (K-15)"
      (learn-all!)
      (is (= 5 (count (get-in (app-state) [:config :input :trigger-map]))))
      (is (empty? (rt :held)))
      (is (zero? (rt :started)) "no HIT, ACCENT or FLASH played")
      (is (false? (rt :blackout?)) "BLACKOUT's own key didn't black the room out"))))

(deftest old-learn-callback-cannot-disarm-next-step-test
  ;; Case 2 (reactivity plan 24 §7): before, HIT's router callback
  ;; delivered, then unregistered the one shared key, so once Learn all had
  ;; begun ACCENT's learn, the late unregister took ACCENT's listener away:
  ;; the wizard waited for ACCENT with no listener
  (let [robot (ui/robot)
        entered (promise)
        resume (promise)
        deliveries (atom 0)
        deliver-capture learn/deliver-capture!
        attempt #(learn-attempt/active-learn (app-state))
        status #(ui/node-text "#vibe-wizard-status")
        press! (fn [n]
                 (input-router/dispatch! (note :note-on n))
                 (input-router/dispatch! (note :note-off n)))]
    (with-redefs [learn/deliver-capture! (fn [gate event]
                                           (deliver-capture gate event)
                                           ;; HIT's callback: delivered, not returned yet
                                           (when (= 1 (swap! deliveries inc))
                                             (deliver entered true)
                                             (deref resume 5000 nil)))]
      (try
        (open-vibes! robot)
        (ui/click! robot "#vibe-learn-all")
        (ui/wait-for! #(and (= {:type :vibe :role :hit} (learning-target))
                            (= (:learn-id (attempt)) (input-router/learn-listener-id))))
        (let [hit-attempt (:learn-id (attempt))
              ;; A controller's thread: its note 36 goes to HIT's listener
              input-thread (future (input-router/dispatch! (note :note-on 36)))]
          (is (deref entered 2000 false) "HIT's callback delivered, and is held before it returns")
          (ui/wait-for! #(and (= {:type :vibe :role :accent} (learning-target))
                              (= (:learn-id (attempt)) (input-router/learn-listener-id))))
          (let [accent-attempt (:learn-id (attempt))]
            (is (not= hit-attempt accent-attempt))
            (deliver resume true)
            (is (deref input-thread 2000 false) "HIT's callback returned")
            (input-router/dispatch! (note :note-off 36))
            (is (events/flush!))
            (is (= accent-attempt (input-router/learn-listener-id)) "ACCENT's listener survives HIT's callback")
            (ui/assert-text! "#vibe-wizard-status" "Press the key for ACCENT (2 of 5)")
            (testing "36 again: HIT's already, the same step waits again, as an attempt of its own"
              (press! 36)
              (ui/wait-for! #(= "Press the key for ACCENT (2 of 5) · that key is HIT's already" (status)))
              (is (= :hit (get-in (attempt) [:wizard :refused])))
              (is (not= accent-attempt (:learn-id (attempt))))
              (is (= (:learn-id (attempt)) (input-router/learn-listener-id)))
              (is (= {(note-key 36) {:type :vibe :role :hit}} (get-in (app-state) [:config :input :trigger-map])) "no edit")
              (is (= 1 (count (undo-stack)))))
            (testing "37 binds ACCENT and FLASH's step listens"
              (press! 37)
              (ui/wait-for! #(and (= {:type :vibe :role :flash} (learning-target))
                                  (= (:learn-id (attempt)) (input-router/learn-listener-id))))
              (is (= {:type :vibe :role :accent} (get-in (app-state) [:config :input :trigger-map (note-key 37)])))
              (ui/assert-text! "#vibe-wizard-status" "Press the key for FLASH (3 of 5)"))
            (doseq [[n role] [[38 :flash] [39 :vibe] [40 :blackout]]]
              (ui/wait-for! #(= {:type :vibe :role role} (learning-target)))
              (press! n)
              (ui/wait-for! #(= {:type :vibe :role role} (get-in (app-state) [:config :input :trigger-map (note-key n)]))))
            (ui/wait-for! #(nil? (attempt)))
            (is (events/flush!))
            (is (nil? (input-router/learn-listener-id)) "no listener left")
            (is (= (zipmap (map note-key [36 37 38 39 40]) (map #(hash-map :type :vibe :role %) [:hit :accent :flash :vibe :blackout]))
                   (get-in (app-state) [:config :input :trigger-map])))
            (is (= (repeat 5 "Learn Trigger") (map :description (undo-stack))) "five changed bindings, five steps")
            (is (empty? (rt :held)))
            (is (zero? (rt :started)) "no learning press played a role")
            (ui/wait-for! #(not (ui/visible? "#vibe-wizard-status")))))
        (finally
          (deliver resume true))))))

(deftest learn-a-fader-binds-a-slot-test
  (let [robot (ui/robot)
        cc! (fn [control & vs] (doseq [v vs] (input-router/dispatch! (input-events/control-change :midi 0 control v))))
        macro-map #(get-in (app-state) [:config :input :macro-map])
        learning-slider-1? #(= {:type :macro :slot :slider-1} (learning-target))]
    (try
      (store/clear-continuous-values!)
      (open-vibes! robot)
      (ui/assert-count! ".vibe-fader" 2)
      (ui/assert-text! "#vibe-control-slider-1-keys" "Not learned")
      (ui/assert-disabled! "#vibe-control-slider-1-clear")
      (ui/click! robot "#vibe-control-slider-1-learn")
      (ui/wait-for! learning-slider-1?)
      (ui/assert-text! "#vibe-control-slider-1-keys" "Move a fader…")
      (ui/assert-text! "#vibe-control-slider-1-learn" "Cancel")
      (testing "invariants 8 and 9: a note, and a fader's wiggle, bind nothing"
        (input-router/dispatch! (note :note-on 36))
        (input-router/dispatch! (note :note-off 36))
        (cc! 7 0.50 0.52)
        (is (events/flush!))
        (is (learning-slider-1?) "still waiting")
        (is (empty? (macro-map)))
        (is (empty? (get-in (app-state) [:config :input :trigger-map]))))
      (cc! 1 0.10 0.31)
      (ui/wait-for! #(= {[:midi 0 1] :slider-1} (macro-map)))
      (ui/assert-text! "#vibe-control-slider-1-keys" "MIDI Ch 1 CC 1")
      (ui/wait-for! #(nil? (learning-target)))
      (is (= "Learn Fader" (undo-label)))
      (testing "the fader is where the learn left it, at once (05 §11), and follows the control through the mapper"
        (is (= {:slider-1 0.31} (faders/fader-values (store/get-all-continuous-values) (macro-map))))
        (cc! 1 0.4)
        (is (= {:slider-1 0.4} (faders/fader-values (store/get-all-continuous-values) (macro-map)))))
      (testing "learned again on another fader: the slot moves to it"
        (ui/click! robot "#vibe-control-slider-1-learn")
        (ui/wait-for! learning-slider-1?)
        (cc! 9 0.9 0.5)
        (ui/wait-for! #(= {[:midi 0 9] :slider-1} (macro-map)))
        (ui/assert-text! "#vibe-control-slider-1-keys" "MIDI Ch 1 CC 9")
        (is (= {:slider-1 0.5} (faders/fader-values (store/get-all-continuous-values) (macro-map)))))
      (testing "Clear"
        (ui/click! robot "#vibe-control-slider-1-clear")
        (ui/wait-for! #(empty? (macro-map)))
        (ui/assert-text! "#vibe-control-slider-1-keys" "Not learned")
        (is (= "Clear Control" (undo-label))))
      (finally
        (store/clear-continuous-values!)))))

(deftest fader-buttons-add-the-master-and-a-morph-test
  (let [robot (ui/robot)]
    (open-vibes! robot)
    (ui/assert-visible! "#vibe-add-master")
    (ui/assert-disabled! "#vibe-add-master")
    (is (= "Master" (get-in (app-state) [:chains :effect-chains [0 3] :name])) "a new project has its Master already")
    (ui/assert-text! "#vibe-add-morph" "Add Morph to Shapes")
    (ui/click! robot "#vibe-add-morph")
    (ui/click! robot "#vibe-add-morph-size")
    (ui/wait-for! #(= [[1 3]] (vibes :library :vibe-1 :fx)))
    (is (= "Shapes · Morph: Size" (get-in (app-state) [:chains :effect-chains [1 3] :name])))
    (is (= "Add Morph" (undo-label)))
    (testing "the Master gone, Add master intensity puts one back"
      (events/write-state! update-in [:chains :effect-chains] dissoc [0 3])
      (ui/assert-enabled! "#vibe-add-master")
      (ui/click! robot "#vibe-add-master")
      (ui/wait-for! #(= "Master" (get-in (app-state) [:chains :effect-chains [0 3] :name])))
      (is (true? (get-in (app-state) [:chains :effect-chains [0 3] :active?])))
      (is (= "Add Master Intensity" (undo-label)))
      (ui/assert-disabled! "#vibe-add-master"))))

(deftest deleting-the-current-vibe-keeps-perform-working-test
  (let [robot (ui/robot)]
    (with-effect-cell [0 3])
    (events/write-state! assoc-in [:config :vibes :library :vibe-1 :fx] [[0 3]])
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
    (ui/wait-for! #(fx-on? [0 3]))
    (open-vibes! robot)
    (ui/click! robot "#vibe-delete")
    (ui/wait-for! #(= [:vibe-2] (vibes :order)))
    (is (= "Delete Vibe" (undo-label)))
    (ui/wait-for! #(= :vibe-2 (rt :current)))
    (is (not (fx-on? [0 3])) "the vibe that played left its look")
    (ui/assert-text! "#vibe-name-field" "Lines")
    (ui/click! robot "#perform-tab")
    (ui/assert-text! "#vibe-header-name" "LINES")
    ;; A busy machine can't stretch the click into a hold, which cuts the cue
    (events/write-state! assoc-in [:config :vibes :settings :quick-tap-ms] 2000)
    (ui/mouse-click! robot "#vibe-pad-hit")
    (ui/wait-for! #(#{[5 0] [7 0]} (rt :voices :hit :cell)))))

(deftest undo-restores-a-deleted-vibe-test
  (let [robot (ui/robot)
        before (vibes)]
    (open-vibes! robot)
    (ui/click! robot "#vibe-card-vibe-2")
    (ui/wait-for! #(= :vibe-2 (edited)))
    (ui/click! robot "#vibe-delete")
    (ui/wait-for! #(= [:vibe-1] (vibes :order)))
    (ui/wait-for! #(empty? (ui/query-all "#vibe-card-vibe-2")))
    (ui/assert-text! "#vibe-name-field" "Shapes")
    (events/dispatch! {:event/type :edit/undo})
    (ui/wait-for! #(= before (vibes)))
    (ui/assert-visible! "#vibe-card-vibe-2")
    (is (false? (get-in (app-state) [:project :dirty?])) "deleted and put back: as saved")))

(defn- menu-button-texts
  "The texts of the items of the menu button found by selector, separators
   left out."
  [selector]
  (let [^MenuButton menu (first (ui/query-all selector))]
    (ui/on-fx-thread #(into [] (keep (fn [^MenuItem item] (.getText item))) (.getItems menu)))))

(deftest tap-reaction-menu-adds-a-cell-to-the-vibe-test
  (let [robot (ui/robot)
        fx #(vibes :library :vibe-1 :fx)]
    (events/write-state! assoc-in [:config :input :trigger-map (note-key 37)] {:type :vibe :role :accent})
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
    (ui/wait-for! #(= :vibe-1 (rt :current)))
    (open-vibes! robot)
    (ui/assert-text! "#vibe-reactions-hit" "none yet")
    (is (= ["HIT" "Punch: size" "Pump: brightness (35 % between hits)" "Step: colour" "Step: spin"
            "Zone hop: next zone (one zone at a time) — needs a laser that's on and in All (Projectors tab)"
            "HIT, ACCENT or FLASH" "Energy: size"]
           (menu-button-texts "#vibe-tap-menu-hit"))
        "HIT's templates, and the one that follows any of the three (the hop greyed: the starter show has no laser)")
    (ui/click! robot "#vibe-tap-menu-hit")
    (ui/click! robot "#vibe-tap-punch-size")
    ;; A new project's Master holds [0 3] (05 §7), so the first empty cell is [1 3]
    (ui/wait-for! #(= [[1 3]] (fx)))
    (is (= "Shapes · Punch size" (get-in (app-state) [:chains :effect-chains [1 3] :name])) "the first empty effect cell")
    (ui/wait-for! #(fx-on? [1 3]))
    (is (fx-on? [1 3]) "Shapes plays: on at once")
    (is (= "Add Tap Reaction" (undo-label)))
    (ui/assert-text! "#vibe-reactions-hit" "Punch size")
    (ui/assert-text! "#vibe-slot-fx" "FX set  1")
    (testing "FLASH's: the Strobe goes into the flash effects, off until FLASH is held"
      (ui/click! robot "#vibe-slot-flash-cue")
      (ui/wait-for! #(ui/has-style-class? "#vibe-slot-flash-cue" "vibe-slot-active"))
      (ui/assert-text! "#vibe-reactions-flash" "none yet")
      (ui/click! robot "#vibe-tap-menu-flash")
      (ui/click! robot "#vibe-tap-strobe")
      (ui/wait-for! #(= [[2 3]] (vibes :library :vibe-1 :flash :fx)))
      (is (not (fx-on? [2 3])))
      (ui/assert-text! "#vibe-reactions-flash" "Strobe"))
    (testing "VIBE's, beside the name"
      (is (= ["VIBE" "Fade in"] (menu-button-texts "#vibe-tap-menu-vibe")))
      (ui/click! robot "#vibe-tap-menu-vibe")
      (ui/click! robot "#vibe-tap-fade-in")
      (ui/wait-for! #(= [[1 3] [3 3]] (fx)))
      (ui/assert-text! "#vibe-reactions-vibe" "Fade in"))
    (testing "the lint names a reaction whose control has no key yet (ACCENT has one)"
      (ui/wait-for! #(some #{"Shapes · Punch size listens to HIT, which has no key yet"} (texts ".vibe-lint-row"))))))

(defn- greyed?
  "Is the item with id of the menu button found by selector greyed out?"
  [selector id]
  (let [^MenuButton menu (first (ui/query-all selector))]
    (ui/on-fx-thread #(.isDisable ^MenuItem (some (fn [^MenuItem item] (when (= id (.getId item)) item)) (.getItems menu))))))

(deftest zone-reactions-in-the-tap-menus-test
  (testing "vibe Phase 8b (plans/2026-11-19-zones/11 §12): the four zone reactions, under their roles"
    (let [robot (ui/robot)]
      (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
      (ui/wait-for! #(= :vibe-1 (rt :current)))
      (open-vibes! robot)
      (testing "no laser yet: the hop is greyed, and says what it needs"
        (is (greyed? "#vibe-tap-menu-hit" "vibe-tap-zone-hop"))
        (is (not (greyed? "#vibe-tap-menu-hit" "vibe-tap-punch-size"))))
      (events/write-state! assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :zone-groups []}
                                              :p2 {:name "Laser 2" :host "10.0.0.2" :enabled? true :zone-groups []}})
      (ui/wait-for! #(not (greyed? "#vibe-tap-menu-hit" "vibe-tap-zone-hop")))
      (is (some #{"Zone hop: next zone (one zone at a time)"} (menu-button-texts "#vibe-tap-menu-hit"))
          "two lasers: the hop, with no hint")
      (testing "ACCENT's: Zone swap makes \"Shapes · Zone swap\", in the FX set, on at once"
        (ui/click! robot "#vibe-slot-accent")
        (ui/wait-for! #(ui/has-style-class? "#vibe-slot-accent" "vibe-slot-active"))
        (is (= ["ACCENT" "Flip" "Scatter: position" "Zone swap" "Zone shift: next zone" "HIT, ACCENT or FLASH" "Energy: size"]
               (menu-button-texts "#vibe-tap-menu-accent")))
        (ui/click! robot "#vibe-tap-menu-accent")
        (ui/click! robot "#vibe-tap-zone-swap")
        ;; A new project's Master holds [0 3] (05 §7), so the first empty cell is [1 3]
        (ui/wait-for! #(= [[1 3]] (vibes :library :vibe-1 :fx)))
        (is (= "Shapes · Zone swap" (get-in (app-state) [:chains :effect-chains [1 3] :name])))
        (is (= [:zone-pattern] (mapv :effect-id (get-in (app-state) [:chains :effect-chains [1 3] :items]))))
        (ui/wait-for! #(fx-on? [1 3]))
        (is (= "Add Tap Reaction" (undo-label)))
        (ui/assert-text! "#vibe-reactions-accent" "Zone swap"))
      (testing "FLASH's: the chase goes into the flash effects, off until FLASH is held"
        (ui/click! robot "#vibe-slot-flash-cue")
        (ui/wait-for! #(ui/has-style-class? "#vibe-slot-flash-cue" "vibe-slot-active"))
        (is (= ["FLASH" "Swell while held" "Strobe while held" "Zone chase while held" "HIT, ACCENT or FLASH" "Energy: size"]
               (menu-button-texts "#vibe-tap-menu-flash")))
        (ui/click! robot "#vibe-tap-menu-flash")
        (ui/click! robot "#vibe-tap-zone-chase")
        (ui/wait-for! #(= [[2 3]] (vibes :library :vibe-1 :flash :fx)))
        (is (not (fx-on? [2 3])))
        (ui/assert-text! "#vibe-reactions-flash" "Zone chase")))))


;; V8 B: nothing vibe-related on the Grid tab or the Effects tab

(defn- style-classes-under
  "Every style class of node and the nodes under it."
  [^Node node]
  (ui/on-fx-thread
   #(letfn [(walk [^Node n]
              (concat (.getStyleClass n)
                      (when (instance? Parent n)
                        (mapcat walk (.getChildrenUnmodifiable ^Parent n)))))]
      (vec (walk node)))))

(defn- menu-texts
  "The texts of the menu of the grid cell found by selector (on the label
   that holds it), separators left out."
  [selector]
  (let [cell (first (ui/query-all selector))]
    (ui/on-fx-thread #(->> (.getItems (.getContextMenu ^Labeled (.getParent cell)))
                           (keep (fn [^MenuItem item] (.getText item)))
                           vec))))

(deftest grid-and-effects-tabs-show-no-vibe-marks-test
  (let [robot (ui/robot)
        vibe-text? #(re-find #"(?i)vibe|\bHIT\b|ACCENT|FLASH|\bBED\b|Shapes|Lines" %)]
    (with-effect-cell [1 0])
    (events/write-state! assoc-in [:config :vibes :library :vibe-1 :fx] [[1 0]])
    (events/write-state! assoc-in [:config :vibes :library :vibe-1 :bed] [0 1])
    (testing "the Grid tab: cells in vibes (A1 in Shapes' HIT, A7 its FLASH cue, A5 in both vibes) look and read as any cell"
      (ui/assert-visible! "#grid-cell-0-0")
      (is (not-any? #(str/starts-with? % "vibe") (style-classes-under (first (ui/query-all "#main-layout"))))
          "no vibe class anywhere in the window")
      (doseq [cell ["#grid-cell-0-0" "#grid-cell-6-0" "#grid-cell-4-0" "#grid-cell-0-1"]]
        (is (not-any? vibe-text? (menu-texts cell)) (str cell "'s menu"))
        (is (not-any? vibe-text? (texts (str cell " .label"))) (str cell "'s labels"))))
    (testing "the Effects tab: an effect cell in Shapes' FX set too"
      (ui/click! robot "#effects-tab")
      (ui/assert-visible! "#effects-cell-1-0")
      (is (not-any? #(str/starts-with? % "vibe") (style-classes-under (first (ui/query-all "#main-layout")))))
      (is (not-any? vibe-text? (menu-texts "#effects-cell-1-0")))
      (is (not-any? vibe-text? (texts "#effects-cell-1-0 .label"))))))


;; The lint badge (plans/2026-11-18-vibe-mode/07@f4139d43)

(deftest vibes-tab-label-counts-lint-errors-test
  (let [robot (ui/robot)
        tab-text #(.getText ^Labeled (first (ui/query-all "#vibes-tab")))]
    (ui/wait-for! #(= "Vibes" (tab-text)))
    (events/write-state! assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])
    (ui/wait-for! #(= "Vibes ⚠ 1" (tab-text)))
    (open-vibes! robot)
    (is (some #(re-find #"HIT does nothing" %) (texts ".vibe-lint-row")) "the error the badge counts")
    (events/dispatch! {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :hit :cell [0 0]})
    (ui/wait-for! #(= "Vibes" (tab-text)))))


;; A refused edit (plans/2026-11-23-cljfx-reactivity/13@385b6bac): the control shows
;; what applies

(defn- notice-id [] (get-in (app-state) [:ui :notice :id]))

(defn- ticked
  "Whether the check box selector finds is ticked, on the FX thread; nil
   when there is none (ui/selected? says false for a missing node too)."
  [selector]
  (when-let [box (ui/query selector)]
    (ui/on-fx-thread #(.isSelected ^CheckBox box))))

(defn- attempt!
  "(act!), then wait for the show lock's new refusal of an event of type."
  [type act!]
  (let [before (notice-id)]
    (act!)
    (ui/wait-for! #(and (some? (notice-id)) (not= before (notice-id))
                        (= type (get-in (app-state) [:ui :show-lock-notice :event]))))))

(deftest locked-vibe-options-and-name-show-applied-values-test
  (let [robot (ui/robot)
        shapes #(vibes :library :vibe-1)
        lock! (fn [locked?]
                (events/dispatch! {:event/type :vibe/set-show-lock :locked? locked?})
                (ui/wait-for! #(= locked? (true? (get-in (app-state) [:ui :show-lock?])))))]
    (open-vibes! robot)
    (ui/assert-text! "#vibe-name-field" "Shapes")
    (lock! true)
    (let [depth (count (undo-stack))]
      (testing "Allow audience cells"
        (attempt! :vibe/set-option #(ui/click! robot "#vibe-allow-audience"))
        (is (false? (:allow-audience? (shapes))))
        (ui/wait-for! #(false? (ticked "#vibe-allow-audience"))))
      (doseq [slot [:flash-cue :flash-fx]]
        (testing (str "Solo, on " (name slot))
          (ui/click! robot (str "#vibe-slot-" (name slot)))
          (ui/wait-for! #(= slot (get-in (app-state) [:ui :vibes :slot])))
          (ui/wait-for! #(true? (ticked "#vibe-solo")))
          (attempt! :vibe/set-option #(ui/click! robot "#vibe-solo"))
          (is (true? (get-in (shapes) [:flash :solo?])))
          (ui/wait-for! #(true? (ticked "#vibe-solo")))))
      (testing "another name"
        (ui/fill! robot "#vibe-name-field" "Warm-up")
        (attempt! :vibe/rename #(ui/submit! robot "#vibe-name-field"))
        (is (= "Shapes" (:name (shapes))))
        (ui/assert-text! "#vibe-name-field" "Shapes"))
      (is (= depth (count (undo-stack))) "no undo step"))
    (testing "unlocked, the boxes take real clicks"
      (lock! false)
      (ui/click! robot "#vibe-allow-audience")
      (ui/wait-for! #(true? (:allow-audience? (shapes))))
      (ui/wait-for! #(true? (ticked "#vibe-allow-audience")))
      (ui/click! robot "#vibe-solo")
      (ui/wait-for! #(false? (get-in (shapes) [:flash :solo?])))
      (ui/wait-for! #(false? (ticked "#vibe-solo"))))
    (testing "the name it has, spelled otherwise: no notice, and the stored spelling"
      (let [before (notice-id)
            depth (count (undo-stack))]
        (ui/fill! robot "#vibe-name-field" " Shapes ")
        (ui/submit! robot "#vibe-name-field")
        (is (events/flush!))
        (ui/wait-for! #(= "Shapes" (ui/node-text "#vibe-name-field")))
        (ui/focus! robot "#vibe-add")
        (is (events/flush!))
        (is (= "Shapes" (ui/node-text "#vibe-name-field")) "and leaving the field sends nothing")
        (is (= "Shapes" (:name (shapes))))
        (is (= before (notice-id)))
        (is (= depth (count (undo-stack))))))))

(deftest applied-boxes-go-with-their-node-test
  ;; A box's listener and timer belong to its node: Solo's go with its slot,
  ;; and another vibe's box replaces the last one's
  (let [robot (ui/robot)]
    (open-vibes! robot)
    (ui/click! robot "#vibe-slot-flash-cue")
    (ui/wait-for! #(some? (ui/query "#vibe-solo")))
    (let [with-solo (applied-value/attached-count)]
      (ui/click! robot "#vibe-slot-hit")
      (ui/wait-for! #(nil? (ui/query "#vibe-solo")))
      (is (= (dec with-solo) (applied-value/attached-count)))
      (ui/click! robot "#vibe-card-vibe-2")
      (ui/assert-text! "#vibe-name-field" "Lines")
      (is (= (dec with-solo) (applied-value/attached-count)) "Allow audience: one box, Lines'"))))
