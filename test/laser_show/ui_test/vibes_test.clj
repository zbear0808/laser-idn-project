(ns laser-show.ui-test.vibes-test
  "The Vibes tab: the vibes, the editor and picker, Make from rows, Learn all, fader
   learning and buttons, deleting the playing vibe and undoing it, and the tap menus
   (the other tabs' look is vibes-desc-test's). The picker's cells take the robot's
   clicks."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.events :as input-events]
            [laser-show.input.learn :as learn]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.tabs.vibes :as vibes-tab])
  (:import [javafx.scene Node]
           [javafx.scene.control Labeled]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app fixtures/with-input-mapper)

(defn- vibes [& ks] (get-in (state/get-raw-state) (into [:config :vibes] ks)))
(defn- rt [& ks] (get-in (state/get-raw-state) (into [:vibe-runtime] ks)))
(defn- edited [] (get-in (state/get-raw-state) [:ui :vibes :selected]))
(defn- undo-stack [] (get-in (state/get-raw-state) [:history :undo-stack]))
(defn- undo-label [] (:description (peek (undo-stack))))
(defn- learning-target [] (:target (learn-attempt/binding-attempt (state/get-raw-state))))
(defn- fx-on? [cell] (true? (get-in (state/get-raw-state) [:chains :effect-chains cell :active?])))

(defn- with-effect-cell
  [cell]
  (events/write-state! assoc-in [:chains :effect-chains cell]
                       {:active? false :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}]}))

(defn- note-key [n] {:source :midi :channel 0 :note n})

(deftest vibes-tab-shows-the-vibes-and-edits-the-first-test
  (let [robot (ui/robot)]
    (is (= ["Grid" "Vibes" "Perform" "Shows" "Effects" "Projectors" "Zone Groups" "Settings"]
           (mapv #(.getText ^Labeled %) (ui/children ".tab-header")))
        "Grid, Vibes, Perform, Shows, then the rest")
    (fixtures/open-vibes! robot)
    (is (= ["#vibe-card-vibe-1" "#vibe-card-vibe-2"] (mapv #(str "#" (.getId ^Node %)) (ui/query-all ".vibe-card"))))
    (is (ui/has-style-class? "#vibe-card-vibe-1" "vibe-card-selected") "nothing selected yet: the first")
    (ui/assert-text! "#vibe-name-field" "Shapes")
    (is (= ["HIT 4" "ACCENT 1" "FLASH A7" "BACKGROUND –"] (ui/texts ".vibe-slot")) "four tabs, named after the pads")
    (ui/wait-for! #(ui/has-style-class? "#vibe-tab-hit" "vibe-slot-active"))
    (ui/assert-count! ".vibe-pick" 32)
    (is (= #{"#vibe-pick-0-0" "#vibe-pick-1-0" "#vibe-pick-2-0" "#vibe-pick-3-0"}
           (set (map #(str "#" (.getId ^Node %)) (ui/query-all ".vibe-pick-in"))))
        "Shapes' HIT pool is in")
    (ui/assert-text! "#vibe-pick-2-0-pos" "3")
    (is (not (ui/visible? "#preview-panel")) "no preview beside the Vibes tab: the editor and the picker need the width")
    (is (= (mapv (fn [{:keys [text done?]}] (str (if done? "✓ " "○ ") text)) (library/checklist (state/get-raw-state)))
           (ui/texts ".vibe-check"))
        "each step of vibes.library/checklist, ticked when done")
    (is (= (mapv :text (library/lint (state/get-raw-state))) (ui/texts ".vibe-lint-row")) "a row for each of vibes.library/lint's")
    (is (nil? (ui/query "#vibe-rules")) "no rules of thumb")))

(deftest checklist-and-lint-hide-when-done-test
  (let [robot (ui/robot)]
    (fixtures/open-vibes! robot)
    (ui/assert-visible! "#vibe-checklist")
    (events/write-state! assoc-in [:config :input :trigger-map]
                         (into {} (map-indexed (fn [i role] [(note-key (+ 36 i)) {:type :vibe :role role}])) library/roles))
    (ui/wait-for! #(not (ui/visible? "#vibe-checklist")))
    (is (every? :done? (library/checklist (state/get-raw-state))))
    (testing "the lint, while it has a row, then not"
      (is (= [] (library/lint (state/get-raw-state))) "the starter show with its five controls: nothing to fix")
      (ui/wait-for! #(not (ui/visible? "#vibe-lint")))
      (events/write-state! update-in [:config :vibes :library :vibe-1 :hit :cells] conj [0 2])
      (ui/wait-for! #(ui/visible? "#vibe-lint"))
      (ui/wait-for! #(= (mapv :text (library/lint (state/get-raw-state))) (ui/texts ".vibe-lint-row")))
      (events/write-state! update-in [:config :vibes :library :vibe-1 :hit :cells] pop)
      (ui/wait-for! #(not (ui/visible? "#vibe-lint"))))))

(deftest new-vibe-is-selected-test
  (let [robot (ui/robot)]
    (fixtures/open-vibes! robot)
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
    (testing "colour"
      (ui/click! robot "#vibe-color-3")
      (ui/wait-for! #(= "#1ABC9C" (vibes :library :vibe-3 :color)))
      (is (nil? (vibes :library :vibe-3 :energy)) "a vibe has no energy")
      (is (= "Change Vibe" (undo-label))))))

(deftest clicking-picker-cells-fills-the-hit-pool-test
  (let [robot (ui/robot)
        hit #(vibes :library :vibe-3 :hit :cells)]
    (fixtures/open-vibes! robot)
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
      (ui/click! robot "#vibe-tab-background")
      (ui/wait-for! #(ui/has-style-class? "#vibe-tab-background" "vibe-slot-active"))
      (ui/wait-for! #(ui/has-style-class? "#vibe-slot-bed" "vibe-option-active"))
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
    (fixtures/open-vibes! robot)
    (ui/click! robot "#vibe-tab-background")
    (ui/click! robot "#vibe-slot-fx")
    (ui/wait-for! #(ui/has-style-class? "#vibe-slot-fx" "vibe-option-active"))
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
    (fixtures/open-vibes! robot)
    (is (= ["One vibe per grid row"] (ui/menu-texts "#vibe-add")) "New vibe's arrow: its one item")
    (is (empty? (ui/query-all "#vibe-duplicate")) "no list buttons but New vibe")
    (ui/fire-menu-item! "#vibe-add" {:id "vibe-make-from-rows"})
    (ui/wait-for! #(= [:vibe-1 :vibe-2 :vibe-3] (vibes :order)))
    (is (= ["Row A" (mapv #(vector % 0) (range 8))]
           ((juxt :name (comp :cells :hit)) (vibes :library :vibe-3))))
    (is (= "Make Vibes From Rows" (undo-label)))
    (ui/wait-for! #(ui/has-style-class? "#vibe-card-vibe-3" "vibe-card-selected"))
    (ui/assert-text! "#vibe-name-field" "Row A")
    (testing "again: the row is a pool already, so nothing changes"
      (let [steps (count (undo-stack))
            before (vibes)]
        (ui/fire-menu-item! "#vibe-add" {:id "vibe-make-from-rows"})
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
                       (router/dispatch! (fixtures/note :note-on (+ 36 i)))
                       (ui/wait-for! #(= {:type :vibe :role role}
                                         (get-in (state/get-raw-state) [:config :input :trigger-map (note-key (+ 36 i))])))
                       (router/dispatch! (fixtures/note :note-off (+ 36 i))))
                     (ui/wait-for! #(nil? (learning-target)))
                     (is (events/flush!)))]
    (fixtures/open-vibes! robot)
    (learn-all!)
    (is (nil? (learn-attempt/active-learn (state/get-raw-state))) "invariant 8: it ends, nothing left learning")
    (is (nil? (router/learn-listener-id)) "and no listener")
    (ui/wait-for! #(not (ui/visible? "#vibe-wizard-status")))
    (ui/assert-text! "#vibe-control-hit-keys" "MIDI Ch 1 Note 36")
    (ui/assert-text! "#vibe-control-blackout-keys" "MIDI Ch 1 Note 40")
    (ui/assert-text! "#vibe-check-controls" "✓ Learn the five controls on Perform (5 of 5)")
    (testing "again with the same keys: each binds as before, and no press plays its old role (K-15)"
      (learn-all!)
      (is (= 5 (count (get-in (state/get-raw-state) [:config :input :trigger-map]))))
      (is (empty? (rt :held)))
      (is (zero? (rt :started)) "no HIT, ACCENT or FLASH played")
      (is (false? (rt :blackout?)) "BLACKOUT's own key didn't black the room out"))))

(deftest old-learn-callback-cannot-disarm-next-step-test
  (let [robot (ui/robot)
        entered (promise)
        resume (promise)
        deliveries (atom 0)
        deliver-capture learn/deliver-capture!
        attempt #(learn-attempt/active-learn (state/get-raw-state))
        status #(ui/node-text "#vibe-wizard-status")
        press! (fn [n]
                 (router/dispatch! (fixtures/note :note-on n))
                 (router/dispatch! (fixtures/note :note-off n)))]
    (with-redefs [learn/deliver-capture! (fn [gate event]
                                           (deliver-capture gate event)
                                           (when (= 1 (swap! deliveries inc))
                                             (deliver entered true)
                                             (deref resume 5000 nil)))]
      (try
        (fixtures/open-vibes! robot)
        (ui/click! robot "#vibe-learn-all")
        (ui/wait-for! #(and (= {:type :vibe :role :hit} (learning-target))
                            (= (:learn-id (attempt)) (router/learn-listener-id))))
        (let [hit-attempt (:learn-id (attempt))
              input-thread (future (router/dispatch! (fixtures/note :note-on 36)))]
          (is (deref entered 2000 false) "HIT's callback delivered, and is held before it returns")
          (ui/wait-for! #(and (= {:type :vibe :role :accent} (learning-target))
                              (= (:learn-id (attempt)) (router/learn-listener-id))))
          (let [accent-attempt (:learn-id (attempt))]
            (is (not= hit-attempt accent-attempt))
            (deliver resume true)
            (is (deref input-thread 2000 false) "HIT's callback returned")
            (router/dispatch! (fixtures/note :note-off 36))
            (is (events/flush!))
            (is (= accent-attempt (router/learn-listener-id)) "ACCENT's listener survives HIT's callback")
            (ui/assert-text! "#vibe-wizard-status" "Press the key for ACCENT (2 of 5)")
            (testing "36 again: HIT's already, the same step waits again, as an attempt of its own"
              (press! 36)
              (ui/wait-for! #(= "Press the key for ACCENT (2 of 5) · that key is HIT's already" (status)))
              (is (= :hit (get-in (attempt) [:wizard :refused])))
              (is (not= accent-attempt (:learn-id (attempt))))
              (is (= (:learn-id (attempt)) (router/learn-listener-id)))
              (is (= {(note-key 36) {:type :vibe :role :hit}} (get-in (state/get-raw-state) [:config :input :trigger-map])) "no edit")
              (is (= 1 (count (undo-stack)))))
            (testing "37 binds ACCENT and FLASH's step listens"
              (press! 37)
              (ui/wait-for! #(and (= {:type :vibe :role :flash} (learning-target))
                                  (= (:learn-id (attempt)) (router/learn-listener-id))))
              (is (= {:type :vibe :role :accent} (get-in (state/get-raw-state) [:config :input :trigger-map (note-key 37)])))
              (ui/assert-text! "#vibe-wizard-status" "Press the key for FLASH (3 of 5)"))
            (doseq [[n role] [[38 :flash] [39 :vibe] [40 :blackout]]]
              (ui/wait-for! #(= {:type :vibe :role role} (learning-target)))
              (press! n)
              (ui/wait-for! #(= {:type :vibe :role role} (get-in (state/get-raw-state) [:config :input :trigger-map (note-key n)]))))
            (ui/wait-for! #(nil? (attempt)))
            (is (events/flush!))
            (is (nil? (router/learn-listener-id)) "no listener left")
            (is (= (zipmap (map note-key [36 37 38 39 40]) (map #(hash-map :type :vibe :role %) [:hit :accent :flash :vibe :blackout]))
                   (get-in (state/get-raw-state) [:config :input :trigger-map])))
            (is (= (repeat 5 "Learn Control") (map :description (undo-stack))) "five changed bindings, five steps")
            (is (empty? (rt :held)))
            (is (zero? (rt :started)) "no learning press played a role")
            (ui/wait-for! #(not (ui/visible? "#vibe-wizard-status")))))
        (finally
          (deliver resume true))))))

(deftest learn-a-fader-binds-a-slot-test
  (let [robot (ui/robot)
        cc! (fn [control & vs] (doseq [v vs] (router/dispatch! (input-events/control-change :midi 0 control v))))
        macro-map #(get-in (state/get-raw-state) [:config :input :macro-map])
        learning-slider-1? #(= {:type :macro :slot :slider-1} (learning-target))]
    (try
      (store/clear-continuous-values!)
      (fixtures/open-vibes! robot)
      (ui/assert-count! ".vibe-fader" 2)
      (ui/assert-text! "#vibe-control-slider-1-keys" "Not learned")
      (ui/assert-disabled! "#vibe-control-slider-1-clear")
      (ui/click! robot "#vibe-control-slider-1-learn")
      (ui/wait-for! learning-slider-1?)
      (ui/assert-text! "#vibe-control-slider-1-keys" "Move a fader…")
      (ui/assert-text! "#vibe-control-slider-1-learn" "Cancel")
      (testing "invariants 8 and 9: a note, and a fader's wiggle, bind nothing"
        (router/dispatch! (fixtures/note :note-on 36))
        (router/dispatch! (fixtures/note :note-off 36))
        (cc! 7 0.50 0.52)
        (is (events/flush!))
        (is (learning-slider-1?) "still waiting")
        (is (empty? (macro-map)))
        (is (empty? (get-in (state/get-raw-state) [:config :input :trigger-map]))))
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
    (fixtures/open-vibes! robot)
    (ui/assert-visible! "#vibe-add-master")
    (ui/assert-disabled! "#vibe-add-master")
    (is (= "Master" (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :name])) "a new project has its Master already")
    (ui/assert-text! "#vibe-add-morph" "Add Morph to Shapes")
    (ui/click! robot "#vibe-add-morph")
    (ui/click! robot "#vibe-add-morph-size")
    (ui/wait-for! #(= [[1 3]] (vibes :library :vibe-1 :fx)))
    (is (= "Shapes · Morph: Size" (get-in (state/get-raw-state) [:chains :effect-chains [1 3] :name])))
    (is (= "Add Morph" (undo-label)))
    (testing "the Master gone, Add master intensity puts one back"
      (events/write-state! update-in [:chains :effect-chains] dissoc [0 3])
      (ui/assert-enabled! "#vibe-add-master")
      (ui/click! robot "#vibe-add-master")
      (ui/wait-for! #(= "Master" (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :name])))
      (is (true? (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :active?])))
      (is (= "Add Master Intensity" (undo-label)))
      (ui/assert-disabled! "#vibe-add-master"))))

(deftest deleting-the-current-vibe-keeps-perform-working-test
  (let [robot (ui/robot)]
    (with-effect-cell [0 3])
    (events/write-state! assoc-in [:config :vibes :library :vibe-1 :fx] [[0 3]])
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
    (ui/wait-for! #(fx-on? [0 3]))
    (fixtures/open-vibes! robot)
    (ui/fire-menu-item! "#vibe-card-vibe-1" {:id "vibe-card-vibe-1-delete"})
    (ui/wait-for! #(= [:vibe-2] (vibes :order)))
    (is (= "Delete Vibe" (undo-label)))
    (ui/wait-for! #(= :vibe-2 (rt :current)))
    (is (not (fx-on? [0 3])) "the vibe that played left its look")
    (ui/assert-text! "#vibe-name-field" "Lines")
    (ui/click! robot "#perform-tab")
    (ui/assert-text! "#vibe-header-name" "LINES")
    (events/write-state! assoc-in [:config :vibes :settings :quick-tap-ms] 2000)
    (ui/mouse-click! robot "#vibe-pad-hit")
    (ui/wait-for! #(#{[5 0] [7 0]} (rt :voices :hit :cell)))))

(defn- vc-card-item-disabled?
  [card item]
  (let [item (ui/menu-item (str "#vibe-card-" card) {:id (str "vibe-card-" card "-" item)})]
    (ui/on-fx-thread #(.isDisable item))))

(deftest card-menu-duplicates-and-moves-test
  (let [robot (ui/robot)]
    (fixtures/open-vibes! robot)
    (is (= ["Duplicate" "Move up" "Move down" "Delete"] (ui/menu-texts "#vibe-card-vibe-1")))
    (ui/fire-menu-item! "#vibe-card-vibe-1" {:id "vibe-card-vibe-1-duplicate"})
    (ui/wait-for! #(= [:vibe-1 :vibe-3 :vibe-2] (vibes :order)))
    (is (= "Duplicate Vibe" (undo-label)))
    (ui/wait-for! #(= :vibe-3 (edited)))
    (ui/assert-text! "#vibe-name-field" "Shapes copy")
    (ui/wait-for! #(and (vc-card-item-disabled? "vibe-1" "up") (not (vc-card-item-disabled? "vibe-1" "down"))))
    (ui/wait-for! #(not-any? (partial vc-card-item-disabled? "vibe-3") ["up" "down"]))
    (ui/wait-for! #(vc-card-item-disabled? "vibe-2" "down"))
    (testing "the middle card up, then down: each move goes from where it is now"
      (ui/fire-menu-item! "#vibe-card-vibe-3" {:id "vibe-card-vibe-3-up"})
      (ui/wait-for! #(= [:vibe-3 :vibe-1 :vibe-2] (vibes :order)))
      (is (= "Reorder Vibes" (undo-label)))
      (ui/wait-for! #(vc-card-item-disabled? "vibe-3" "up"))
      (ui/fire-menu-item! "#vibe-card-vibe-3" {:id "vibe-card-vibe-3-down"})
      (ui/wait-for! #(= [:vibe-1 :vibe-3 :vibe-2] (vibes :order)))
      (ui/wait-for! #(not (vc-card-item-disabled? "vibe-3" "up")))
      (ui/fire-menu-item! "#vibe-card-vibe-3" {:id "vibe-card-vibe-3-down"})
      (ui/wait-for! #(= [:vibe-1 :vibe-2 :vibe-3] (vibes :order)))
      (ui/wait-for! #(vc-card-item-disabled? "vibe-3" "down")))))

(deftest undo-restores-a-deleted-vibe-test
  (let [robot (ui/robot)
        before (vibes)]
    (fixtures/open-vibes! robot)
    (ui/click! robot "#vibe-card-vibe-2")
    (ui/wait-for! #(= :vibe-2 (edited)))
    (ui/right-click-node! robot (ui/query "#vibe-card-vibe-2"))
    (ui/fire-context-menu-item! {:id "vibe-card-vibe-2-delete"})
    (ui/wait-for! #(= [:vibe-1] (vibes :order)))
    (ui/wait-for! #(empty? (ui/query-all "#vibe-card-vibe-2")))
    (ui/assert-text! "#vibe-name-field" "Shapes")
    (events/dispatch! {:event/type :edit/undo})
    (ui/wait-for! #(= before (vibes)))
    (ui/assert-visible! "#vibe-card-vibe-2")
    (is (false? (get-in (state/get-raw-state) [:project :dirty?])) "deleted and put back: as saved")))

(defn- tap-menu-texts
  [roles hints]
  (into []
        (mapcat (fn [role]
                  (let [{:keys [header entries]} (vibes-tab/tap-menu-section role hints)]
                    (cons header (map :text entries)))))
        roles))

(defn- no-laser-hint
  []
  (let [s (state/get-raw-state)]
    (reactions/zone-hint s (library/audience-groups s) :zone-hop)))

(defn- lint-texts [] (mapv :text (library/lint (state/get-raw-state))))

(deftest tap-reaction-menu-adds-a-cell-to-the-vibe-test
  (let [robot (ui/robot)
        fx #(vibes :library :vibe-1 :fx)]
    (events/write-state! assoc-in [:config :input :trigger-map (note-key 37)] {:type :vibe :role :accent})
    (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
    (ui/wait-for! #(= :vibe-1 (rt :current)))
    (fixtures/open-vibes! robot)
    (ui/assert-text! "#vibe-reactions-hit" "none yet")
    (is (some? (no-laser-hint)) "the starter show has no laser")
    (is (= (tap-menu-texts [:hit :any] {:zone-hop (no-laser-hint)}) (ui/menu-texts "#vibe-tap-menu-hit"))
        "HIT's templates, and the one that follows any of the three (the hop with its hint)")
    (ui/click! robot "#vibe-tap-menu-hit")
    (ui/click! robot "#vibe-tap-punch-size")
    (ui/wait-for! #(= [[1 3]] (fx)))
    (is (= (:name (reactions/reaction-cell :punch-size "Shapes")) (get-in (state/get-raw-state) [:chains :effect-chains [1 3] :name]))
        "the first empty effect cell")
    (ui/wait-for! #(fx-on? [1 3]))
    (is (fx-on? [1 3]) "Shapes plays: on at once")
    (is (= "Add Tap Reaction" (undo-label)))
    (ui/assert-text! "#vibe-reactions-hit" "Punch size")
    (ui/assert-text! "#vibe-tab-background" "BACKGROUND 1 fx")
    (testing "FLASH's: the Strobe goes into the flash effects, off until FLASH is held"
      (ui/click! robot "#vibe-tab-flash")
      (ui/wait-for! #(ui/has-style-class? "#vibe-tab-flash" "vibe-slot-active"))
      (ui/assert-text! "#vibe-reactions-flash" "none yet")
      (ui/click! robot "#vibe-tap-menu-flash")
      (ui/click! robot "#vibe-tap-strobe")
      (ui/wait-for! #(= [[2 3]] (vibes :library :vibe-1 :flash :fx)))
      (is (not (fx-on? [2 3])))
      (ui/assert-text! "#vibe-reactions-flash" "Strobe")
      (ui/assert-text! "#vibe-tab-flash" "FLASH A7 + 1 fx"))
    (testing "VIBE's, on the BACKGROUND tab"
      (ui/wait-for! #(nil? (ui/query "#vibe-tap-menu-vibe")))
      (ui/click! robot "#vibe-tab-background")
      (ui/wait-for! #(some? (ui/query "#vibe-tap-menu-vibe")))
      (is (= (tap-menu-texts [:vibe] {}) (ui/menu-texts "#vibe-tap-menu-vibe")))
      (ui/click! robot "#vibe-tap-menu-vibe")
      (ui/click! robot "#vibe-tap-fade-in")
      (ui/wait-for! #(= [[1 3] [3 3]] (fx)))
      (ui/assert-text! "#vibe-reactions-vibe" "Fade in"))
    (testing "the lint names a reaction whose control has no key yet (ACCENT has one)"
      (ui/wait-for! #(let [rows (lint-texts)]
                       (and (some (fn [t] (str/includes? t "Punch size")) rows) (= rows (ui/texts ".vibe-lint-row"))))))))

(defn- greyed?
  [selector id]
  (let [item (ui/menu-item selector {:id id})]
    (ui/on-fx-thread #(.isDisable item))))

(deftest zone-reactions-in-the-tap-menus-test
  (testing "vibe Phase 8b (plans/2026-11-19-zones/11@e842569c §12): the four zone reactions, under their roles"
    (let [robot (ui/robot)]
      (events/dispatch! {:event/type :vibe/select :vibe :vibe-1})
      (ui/wait-for! #(= :vibe-1 (rt :current)))
      (fixtures/open-vibes! robot)
      (testing "no laser yet: the hop is greyed, and says what it needs"
        (is (greyed? "#vibe-tap-menu-hit" "vibe-tap-zone-hop"))
        (is (not (greyed? "#vibe-tap-menu-hit" "vibe-tap-punch-size"))))
      (events/write-state! assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :zone-groups []}
                                              :p2 {:name "Laser 2" :host "10.0.0.2" :enabled? true :zone-groups []}})
      (ui/wait-for! #(not (greyed? "#vibe-tap-menu-hit" "vibe-tap-zone-hop")))
      (is (some #{(:menu (reactions/template :zone-hop))} (ui/menu-texts "#vibe-tap-menu-hit"))
          "two lasers: the hop, with no hint")
      (testing "ACCENT's: Zone swap makes \"Shapes · Zone swap\", in the FX set, on at once"
        (ui/click! robot "#vibe-tab-accent")
        (ui/wait-for! #(ui/has-style-class? "#vibe-tab-accent" "vibe-slot-active"))
        (is (= (tap-menu-texts [:accent :any] {}) (ui/menu-texts "#vibe-tap-menu-accent")))
        (ui/click! robot "#vibe-tap-menu-accent")
        (ui/click! robot "#vibe-tap-zone-swap")
        (ui/wait-for! #(= [[1 3]] (vibes :library :vibe-1 :fx)))
        (is (= (:name (reactions/reaction-cell :zone-swap "Shapes")) (get-in (state/get-raw-state) [:chains :effect-chains [1 3] :name])))
        (is (= [:zone-pattern] (mapv :effect-id (get-in (state/get-raw-state) [:chains :effect-chains [1 3] :items]))))
        (ui/wait-for! #(fx-on? [1 3]))
        (is (= "Add Tap Reaction" (undo-label)))
        (ui/assert-text! "#vibe-reactions-accent" "Zone swap"))
      (testing "FLASH's: the chase goes into the flash effects, off until FLASH is held"
        (ui/click! robot "#vibe-tab-flash")
        (ui/wait-for! #(ui/has-style-class? "#vibe-tab-flash" "vibe-slot-active"))
        (is (= (tap-menu-texts [:flash :any] {}) (ui/menu-texts "#vibe-tap-menu-flash")))
        (ui/click! robot "#vibe-tap-menu-flash")
        (ui/click! robot "#vibe-tap-zone-chase")
        (ui/wait-for! #(= [[2 3]] (vibes :library :vibe-1 :flash :fx)))
        (is (not (fx-on? [2 3])))
        (ui/assert-text! "#vibe-reactions-flash" "Zone chase")))))

(deftest locked-vibe-options-and-name-show-applied-values-test
  (let [robot (ui/robot)
        shapes #(vibes :library :vibe-1)]
    (fixtures/open-vibes! robot)
    (ui/assert-text! "#vibe-name-field" "Shapes")
    (show-lock/lock! true)
    (let [depth (count (undo-stack))]
      (testing "another name"
        (ui/fill! robot "#vibe-name-field" "Warm-up")
        (show-lock/attempt! :vibe/rename #(ui/submit! robot "#vibe-name-field"))
        (is (= "Shapes" (:name (shapes))))
        (ui/assert-text! "#vibe-name-field" "Shapes"))
      (testing "In order: the box shows the stored order again"
        (is (not (ui/selected? "#vibe-in-order")))
        (show-lock/attempt! :vibe/set-option #(ui/click! robot "#vibe-in-order"))
        (ui/wait-for! #(not (ui/selected? "#vibe-in-order")))
        (is (= :shuffle (get-in (shapes) [:hit :select]))))
      (testing "the Plays menu: while held is refused, and it still plays for 1 beat"
        (show-lock/attempt! :vibe/set-length #(ui/fire-menu-item! "#vibe-length" {:id "vibe-length-gate"}))
        (ui/wait-for! #(= "for 1 beat" (ui/node-text "#vibe-length")))
        (is (= {:mode :decay :beats 1.0} (select-keys (:hit (shapes)) [:mode :beats]))))
      (is (= depth (count (undo-stack))) "no undo step"))
    (show-lock/lock! false)
    (testing "the name it has, spelled otherwise: no notice, and the stored spelling"
      (let [before (show-lock/notice-id)
            depth (count (undo-stack))]
        (ui/fill! robot "#vibe-name-field" " Shapes ")
        (ui/submit! robot "#vibe-name-field")
        (is (events/flush!))
        (ui/wait-for! #(= "Shapes" (ui/node-text "#vibe-name-field")))
        (ui/focus! robot "#vibe-add")
        (is (events/flush!))
        (is (= "Shapes" (ui/node-text "#vibe-name-field")) "and leaving the field sends nothing")
        (is (= "Shapes" (:name (shapes))))
        (is (contains? #{before nil} (show-lock/notice-id))
            "no new notice: the one before may have timed out on a slow runner (CI 47924087681)")
        (is (= depth (count (undo-stack))))))))

(deftest applied-boxes-go-with-their-node-test
  (let [robot (ui/robot)]
    (fixtures/open-vibes! robot)
    (ui/click! robot "#vibe-tab-flash")
    (ui/wait-for! #(some? (ui/query "#vibe-solo")))
    (let [with-solo (applied-value/attached-count)]
      (ui/click! robot "#vibe-tab-background")
      (ui/wait-for! #(nil? (ui/query "#vibe-solo")))
      (is (= (dec with-solo) (applied-value/attached-count)))
      (ui/click! robot "#vibe-card-vibe-2")
      (ui/assert-text! "#vibe-name-field" "Lines")
      (is (= (dec with-solo) (applied-value/attached-count)) "Allow audience: one box, Lines'"))))

(deftest length-menu-sets-mode-and-beats-test
  (let [robot (ui/robot)
        hit #(select-keys (vibes :library :vibe-1 :hit) [:mode :beats :select])]
    (fixtures/open-vibes! robot)
    (ui/assert-text! "#vibe-length" "for 1 beat")
    (is (= ["for ½ beat" "for 1 beat" "for 2 beats" "for 4 beats" "for 8 beats" "while held" "until the next press"]
           (ui/menu-texts "#vibe-length")))
    (ui/fire-menu-item! "#vibe-length" {:id "vibe-length-2"})
    (ui/wait-for! #(= {:mode :decay :beats 2.0 :select :shuffle} (hit)))
    (is (= "Change Vibe Option" (undo-label)))
    (ui/assert-text! "#vibe-length" "for 2 beats")
    (ui/fire-menu-item! "#vibe-length" {:id "vibe-length-half"})
    (ui/wait-for! #(= {:mode :decay :beats 0.5 :select :shuffle} (hit)))
    (ui/assert-text! "#vibe-length" "for ½ beat")
    (ui/fire-menu-item! "#vibe-length" {:id "vibe-length-gate"})
    (ui/wait-for! #(= {:mode :gate :beats 0.5 :select :shuffle} (hit)))
    (ui/assert-text! "#vibe-length" "while held")
    (testing "In order"
      (is (not (ui/selected? "#vibe-in-order")))
      (ui/click! robot "#vibe-in-order")
      (ui/wait-for! #(= :sequence (:select (hit))))
      (ui/wait-for! #(ui/selected? "#vibe-in-order")))
    (testing "ACCENT's are its own"
      (ui/click! robot "#vibe-tab-accent")
      (ui/wait-for! #(= "for 2 beats" (ui/node-text "#vibe-length")))
      (ui/fire-menu-item! "#vibe-length" {:id "vibe-length-sustain"})
      (ui/wait-for! #(= :sustain (vibes :library :vibe-1 :accent :mode)))
      (is (= :gate (:mode (hit)))))))

(deftest flash-tab-switches-cue-and-effects-test
  (let [robot (ui/robot)]
    (fixtures/open-vibes! robot)
    (is (nil? (ui/query "#vibe-slot-flash-cue")) "HIT has no switch")
    (ui/click! robot "#vibe-tab-flash")
    (ui/wait-for! #(= :flash-cue (get-in (state/get-raw-state) [:ui :vibes :slot])))
    (ui/wait-for! #(ui/has-style-class? "#vibe-slot-flash-cue" "vibe-option-active"))
    (ui/assert-count! ".vibe-pick" 32)
    (ui/click! robot "#vibe-slot-flash-fx")
    (ui/wait-for! #(= :flash-fx (get-in (state/get-raw-state) [:ui :vibes :slot])))
    (ui/wait-for! #(= 32 (count (ui/query-all ".vibe-pick-fx"))))
    (ui/wait-for! #(ui/has-style-class? "#vibe-tab-flash" "vibe-slot-active"))
    (testing "from another tab, FLASH opens on the cue it has"
      (ui/click! robot "#vibe-tab-hit")
      (ui/wait-for! #(= :hit (get-in (state/get-raw-state) [:ui :vibes :slot])))
      (ui/click! robot "#vibe-tab-flash")
      (ui/wait-for! #(= :flash-cue (get-in (state/get-raw-state) [:ui :vibes :slot])))
      (ui/wait-for! #(ui/has-style-class? "#vibe-slot-flash-cue" "vibe-option-active")))
    (testing "BACKGROUND: the bed, then its effects"
      (ui/click! robot "#vibe-tab-background")
      (ui/wait-for! #(= :bed (get-in (state/get-raw-state) [:ui :vibes :slot])))
      (ui/click! robot "#vibe-slot-fx")
      (ui/wait-for! #(= :fx (get-in (state/get-raw-state) [:ui :vibes :slot]))))))
