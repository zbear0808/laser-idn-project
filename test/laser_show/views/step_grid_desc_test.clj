(ns laser-show.views.step-grid-desc-test
  "What the steps window says for a state, as descriptions
   (test-support.desc): each row's name, the guard while the show lock is on,
   the warnings and the fold. Clicking, dragging and typing steps is
   laser-show.ui-test.step-grid-test's."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.modulator-param-control :as mod-param]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.grid-cell :as grid-cell]
            [laser-show.views.dialogs.step-grid-editor :as step-grid-dialog])
  (:import [javafx.scene.input MouseButton MouseEvent]
           [javafx.scene.layout Region]))

(defn- steps-path [& ks] (into [:chains :cue-chains (tg/cid 0 0) :target-steps] ks))

(defn- steps-on-a1
  [rows]
  (-> (desc/starter-state)
      (tg/assoc-cue-in [0 0] [:name] "Beams")
      (desc/run {:event/type :target-steps/add :cue-key (tg/ck 0 0)})
      (assoc-in (steps-path :rows) rows)))

(defn- step-grid-window
  [state]
  (desc/render (desc/context state) {:fx/type step-grid-dialog/step-grid-editor-dialog}))

(defn- row-texts
  [tree n]
  (mapv #(:text (desc/by-id tree (str "step-row-" %))) (range n)))

(defn- disables-the-body?
  [tree]
  (boolean (some #(and (true? (:disable %)) (desc/by-id (dissoc % :disable) "step-grid-body")) (desc/descs tree))))

(defn- hints
  [tree]
  (into [] (keep :text) (desc/with-class tree "hint")))

(def ^:private three-lasers
  (into {} (for [k (range 1 4)]
             [(keyword (str "p" k)) {:name (str "Laser " k) :host (str "10.0.0." k) :enabled? true :zone-groups []}])))

(deftest rows-say-their-names-test
  (let [s0 (steps-on-a1 [:auto/left :auto/right :auto/center])
        tree (step-grid-window s0)]
    (is (= "Steps — Cue A1 \"Beams\"" (some :title (desc/descs tree))))
    (is (= ["Left" "Right" "Center"] (row-texts tree 3)))
    (is (false? (disables-the-body? tree)))
    (is (nil? (desc/by-id tree "step-grid-guard")))
    (is (empty? (desc/components tree mod-param/modulatable-param-control)) "plain settings: no ∿")
    (is (= 5 (count (desc/components tree param-controls/param-control))) "Rate, Step on, Offset, Count from, Restart on")
    (testing "while the show lock is on, the grid is greyed out and says why"
      (let [tree (step-grid-window (assoc-in s0 [:ui :show-lock?] true))]
        (is (= "The show lock is on. Unlock it on the Perform tab to edit these steps." (:text (desc/by-id tree "step-grid-guard"))))
        (is (true? (disables-the-body? tree)))))
    (testing "a row whose group is gone: a warning (target-steps/warnings)"
      (let [tree (step-grid-window (assoc-in s0 (steps-path :rows) [:auto/left :group/gone]))]
        (is (= "These steps list Gone, which no longer exists" (:text (desc/by-id tree "step-grid-warning-0"))))))
    (testing "the rate's words, at each rate"
      (doseq [[rate words] [[0.5 "1 every 2 beats"] [0.25 "1 every 4 beats"] [2.0 "2 a beat"]]]
        (is (= [words] (hints (step-grid-window (assoc-in s0 (steps-path :rate) rate)))) (str "rate " rate))))
    (testing "the fold says where the rows go on this rig, and asks for the rows it shows, the same after each rate"
      (let [rows (atom [])
            sub-ctx fx/sub-ctx
            s (-> s0
                  (assoc :projectors three-lasers)
                  (assoc-in (steps-path :rows) [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3]))]
        (with-redefs [fx/sub-ctx (fn [context f & args]
                                   (when (= f routing-subs/steps-fold) (swap! rows conj (first args)))
                                   (apply sub-ctx context f args))]
          (let [tree (step-grid-window s)]
            (is (= "This rig (3 lasers): Laser 1 is Laser 1; Laser 2 Laser 2; Laser 3 Laser 3."
                   (:text (desc/by-id tree "step-grid-fold"))))
            (is (= ["Laser 1" "Laser 2" "Laser 3"] (row-texts tree 3))))
          (doseq [rate [0.5 0.25 2.0]]
            (step-grid-window (assoc-in s (steps-path :rate) rate))))
        (is (<= 4 (count @rows)) "the window, at each rate")
        (is (= #{[:auto.laser/p1 :auto.laser/p2 :auto.laser/p3]} (set @rows)) "the rows: never the steps")
        (is (every? vector? @rows))))))

(deftest row-menus-mark-the-audience-test
  (with-redefs [vibe-subs/vibe-audience-groups (constantly #{:auto/center})]
    (let [tree (step-grid-window (steps-on-a1 [:auto/left :auto/right]))
          change (some #(when (= "Change" (:text %)) %) (get-in (desc/by-id tree "step-row-0") [:context-menu :items]))
          add (:items (desc/by-id tree "step-grid-add-row"))
          center (fn [items] (some #(when (re-find #"Center" (str (:text %))) %) items))]
      (is (= "   Center · audience" (:text (center (:items change)))) "Change ▸, as the Target menu marks it")
      (is (= ["menu-item" "target-menu-audience"] (:style-class (center (:items change)))))
      (is (= "   Center · audience" (:text (center add))) "+ Row's menu too")
      (is (= "✓ Right" (:text (some #(when (re-find #"Right" (str (:text %))) %) add))) "a row already: ticked, no mark"))))

(deftest start-from-buttons-send-their-pattern-test
  (let [tree (step-grid-window (steps-on-a1 [:auto/left :auto/right]))]
    (is (= [[:step-grid/start-from :chase] [:step-grid/start-from :center-out] [:step-grid/clear nil]]
           (map #((juxt :event/type :style) (:on-action (desc/by-id tree %)))
                ["step-grid-start-chase" "step-grid-start-center-out" "step-grid-clear"])))))

(deftest a-cue-without-steps-says-so-test
  (let [s (-> (steps-on-a1 [:auto/left :auto/right])
              (tg/update-cue-in [0 0] [] dissoc :target-steps))
        tree (step-grid-window s)]
    (is (= "This cue has no steps." (:text (desc/by-id tree "step-grid-missing"))))
    (is (nil? (desc/by-id tree "step-grid-body")))
    (is (some? (desc/by-id tree "step-grid-close")))))

(defn- badge-click
  [button]
  (let [badge (doto (Region.) (.setUserData (tg/ck 0 0)))]
    (.copyFor (MouseEvent. MouseEvent/MOUSE_CLICKED 1.0 2.0 1.0 2.0 button (int 1)
                           false false false false (= button MouseButton/PRIMARY) false (= button MouseButton/SECONDARY)
                           true false true nil)
              badge badge)))

(deftest the-steps-badge-takes-only-its-left-click-test
  (let [sent (atom [])]
    (with-redefs [events/dispatch! #(swap! sent conj %)]
      (let [left (badge-click MouseButton/PRIMARY)
            right (badge-click MouseButton/SECONDARY)]
        (#'grid-cell/open-steps! left)
        (#'grid-cell/open-steps! right)
        (is (.isConsumed ^MouseEvent left) "a left click opens the steps and goes no further")
        (is (= [{:event/type :step-grid/open :cue-key (tg/ck 0 0)}] @sent) "only the left click opens them")
        (is (not (.isConsumed ^MouseEvent right)) "a right click goes on to the cell")))))
