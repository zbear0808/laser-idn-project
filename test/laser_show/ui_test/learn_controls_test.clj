(ns laser-show.ui-test.learn-controls-test
  "Learn Control… on the Shows row menu (a show's :toggle-show) and on the
   toolbar's Stop (:stop-all): the learn waits with a prompt, a MIDI note
   from a named input binds, the bound control is named with its input, it plays the action, and Clear
   unbinds it."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control Button MenuItem]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app fixtures/with-input-mapper)

(def ^:private headliner #uuid "00000000-0000-0000-0000-0000000000c1")

(def ^:private lc-device "APC40 mkII")

(def ^:private k36 {:source :midi :device lc-device :channel 0 :note 36})

(defn- lc-note [type n] (assoc (fixtures/note type n) :device lc-device))

(defn- lc-state [] (state/get-raw-state))

(defn- lc-learning [] (:target (learn-attempt/binding-attempt (lc-state))))

(defn- lc-tap! [n]
  (router/dispatch! (lc-note :note-on n))
  (router/dispatch! (lc-note :note-off n)))

(defn- lc-menu-item
  ^MenuItem [id]
  (ui/wait-for! #(some? (ui/showing-context-menu)))
  (ui/menu-item (ui/showing-context-menu) {:id id}))

(defn- lc-item-text [id] (let [item (lc-menu-item id)] (ui/on-fx-thread #(some-> item .getText))))

(defn- lc-item-disabled? [id] (let [item (lc-menu-item id)] (ui/on-fx-thread #(some-> item .isDisable))))

(defn- lc-tooltip [selector]
  (let [^Button button (ui/query selector)]
    (ui/on-fx-thread #(some-> button .getTooltip .getText))))

(defn- lc-show-playing? []
  (some? (get-in (lc-state) [:playback :active-cues (shows/play-key headliner)])))

(deftest shows-row-learns-a-control-test
  (let [robot (ui/robot)
        row-cell (str "#shows-cell-title-" headliner)
        target {:type :toggle-show :target (shows/play-key headliner)}]
    (ui/click! robot "#shows-tab")
    (ui/wait-for! #(= :shows (get-in (lc-state) [:ui :active-tab])))
    (events/write-state! assoc-in [:chains :shows]
                         {headliner {:name "Headliner" :editor-type :timeline :tracks [] :items []}})
    (ui/wait-for! #(ui/visible? row-cell))
    (ui/right-click-node! robot (ui/query row-cell))
    (testing "nothing learned yet: nothing to clear or cancel"
      (ui/wait-for! #(lc-item-disabled? (str "shows-row-" headliner "-clear")))
      (ui/wait-for! #(lc-item-disabled? (str "shows-row-" headliner "-cancel-learn"))))
    (ui/fire-context-menu-item! {:id (str "shows-row-" headliner "-learn")})
    (ui/wait-for! #(= target (lc-learning)))
    (ui/assert-text! (str "#shows-learn-" headliner) "LEARN")
    (is (not (lc-show-playing?)) "the menu played nothing")
    (router/dispatch! (lc-note :note-on 36))
    (ui/wait-for! #(= target (get-in (lc-state) [:config :input :trigger-map k36])))
    (ui/wait-for! #(empty? (ui/query-all (str "#shows-learn-" headliner))))
    (router/dispatch! (lc-note :note-off 36))
    (testing "the note starts the show, and again stops it"
      (lc-tap! 36)
      (ui/wait-for! lc-show-playing?)
      (lc-tap! 36)
      (ui/wait-for! #(not (lc-show-playing?))))
    (testing "the row menu names the control, and Clear unbinds it"
      (ui/right-click-node! robot (ui/query row-cell))
      (ui/wait-for! #(= "Clear Control (APC40 mkII · Ch 1 Note 36)" (lc-item-text (str "shows-row-" headliner "-clear"))))
      (ui/fire-context-menu-item! {:id (str "shows-row-" headliner "-clear")})
      (ui/wait-for! #(nil? (get-in (lc-state) [:config :input :trigger-map k36]))))
    (testing "Cancel ends a learn that waits"
      (ui/right-click-node! robot (ui/query row-cell))
      (ui/fire-context-menu-item! {:id (str "shows-row-" headliner "-learn")})
      (ui/wait-for! #(= target (lc-learning)))
      (ui/right-click-node! robot (ui/query row-cell))
      (ui/fire-context-menu-item! {:id (str "shows-row-" headliner "-cancel-learn")})
      (ui/wait-for! #(nil? (lc-learning))))
    (ui/hide-context-menus!)))

(deftest stop-button-learns-a-control-test
  (let [robot (ui/robot)
        playing? #(true? (get-in (lc-state) [:playback :playing?]))]
    (ui/right-click-node! robot (ui/query "#play-btn"))
    (testing "nothing learned yet: nothing to clear or cancel"
      (ui/wait-for! #(lc-item-disabled? "transport-stop-clear"))
      (ui/wait-for! #(lc-item-disabled? "transport-stop-cancel-learn")))
    (ui/fire-context-menu-item! {:id "transport-stop-learn"})
    (ui/wait-for! #(= {:type :stop-all} (lc-learning)))
    (ui/assert-text! "#transport-learn-prompt" "Press the control for Stop")
    (is (not (playing?)) "the menu played nothing")
    (router/dispatch! (lc-note :note-on 36))
    (ui/wait-for! #(= {:type :stop-all} (get-in (lc-state) [:config :input :trigger-map k36])))
    (ui/wait-for! #(not (ui/visible? "#transport-learn-prompt")))
    (router/dispatch! (lc-note :note-off 36))
    (testing "the tooltip names the control"
      (ui/wait-for! #(str/includes? (str (lc-tooltip "#play-btn")) "Stop control: APC40 mkII · Ch 1 Note 36")))
    (testing "the note stops the transport"
      (ui/click! robot "#play-btn")
      (ui/wait-for! playing?)
      (ui/wait-for! #(str/includes? (str (lc-tooltip "#stop-btn")) "Stop control: APC40 mkII · Ch 1 Note 36"))
      (lc-tap! 36)
      (ui/wait-for! #(not (playing?))))
    (testing "the menu names the control, and Clear unbinds it"
      (ui/right-click-node! robot (ui/query "#play-btn"))
      (ui/wait-for! #(= "Clear Stop Control (APC40 mkII · Ch 1 Note 36)" (lc-item-text "transport-stop-clear")))
      (ui/fire-context-menu-item! {:id "transport-stop-clear"})
      (ui/wait-for! #(nil? (get-in (lc-state) [:config :input :trigger-map k36])))
      (ui/wait-for! #(= "Play · Space" (lc-tooltip "#play-btn"))))
    (testing "Cancel ends a learn that waits"
      (ui/right-click-node! robot (ui/query "#play-btn"))
      (ui/fire-context-menu-item! {:id "transport-stop-learn"})
      (ui/wait-for! #(= {:type :stop-all} (lc-learning)))
      (ui/right-click-node! robot (ui/query "#play-btn"))
      (ui/fire-context-menu-item! {:id "transport-stop-cancel-learn"})
      (ui/wait-for! #(nil? (lc-learning)))
      (ui/wait-for! #(not (ui/visible? "#transport-learn-prompt"))))
    (ui/hide-context-menus!)))
