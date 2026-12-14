(ns laser-show.ui-test.dark-controls-test
  "Stop and BLACKOUT through the controls a performer uses
   (plans/2026-12-03-dark-means-dark): what a start lights after Stop, that
   nothing lights during BLACKOUT, the toolbar's BLACKOUT on every tab and its
   hold, and Escape."
  (:require [laser-show.state.grid :as grid-layout]
            [laser-show.test-support.grid :as tg] [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.helpers :as h]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.root :as root])
  (:import [javafx.scene.input KeyCode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- dark-controls-playing? [] (true? (get-in (state/get-raw-state) [:playback :playing?])))
(defn- dark-controls-cues
  []
  (let [s (state/get-raw-state)]
    (set (keep #(grid-layout/slot-of s %) (keys (get-in s [:playback :active-cues]))))))
(defn- dark-controls-dark? [] (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?])))

(deftest start-after-stop-plays-alone-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/click! robot "#grid-cell-1-0")
    (ui/wait-for! #(= #{[0 0] [1 0]} (dark-controls-cues)))
    (ui/click! robot "#stop-btn")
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

(deftest grid-click-during-blackout-waits-held-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (events/dispatch! {:event/type :vibe/press :role :blackout :src :pad})
    (ui/wait-for! dark-controls-dark?)
    (testing "a click during BLACKOUT joins the held cues, and nothing lights (R8)"
      (ui/click! robot "#grid-cell-1-0")
      (ui/wait-for! #(= #{[0 0] [1 0]} (dark-controls-cues)))
      (is (not (dark-controls-playing?)))
      (ui/wait-for! #(every? (fn [cell] (ui/has-style-class? cell "grid-cell-held")) ["#grid-cell-0-0" "#grid-cell-1-0"])))
    (testing "Play is refused, with the notice (R9)"
      (ui/click! robot "#play-btn")
      (ui/wait-for! #(= h/blackout-hint (get-in (state/get-raw-state) [:ui :notice :text])))
      (is (not (dark-controls-playing?)))
      (is (dark-controls-dark?)))))

(defn- dark-controls-hold!
  [robot ms]
  (ui/press-node! robot "#blackout-btn")
  (let [kept-dark? (ui/holds-for! ms dark-controls-dark?)]
    (ui/release-node! robot "#blackout-btn")
    kept-dark?))

(deftest toolbar-blackout-goes-dark-on-every-tab-test
  (let [robot (ui/robot)]
    (doseq [{:keys [id]} root/main-tabs]
      (testing (name id)
        (events/write-state! assoc-in [:vibe-runtime :blackout?] false)
        (events/dispatch! {:event/type :ui/set-active-tab :tab-id id})
        (events/dispatch! {:event/type :grid/activate-key :key (tg/ck 0 0)})
        (ui/wait-for! #(and (dark-controls-playing?) (= id (get-in (state/get-raw-state) [:ui :active-tab]))))
        (ui/assert-text! "#blackout-btn" "BLACKOUT")
        (ui/mouse-click! robot "#blackout-btn")
        (ui/wait-for! #(and (dark-controls-dark?) (not (dark-controls-playing?))))
        (ui/assert-text! "#blackout-btn" "BLACKOUT ON · hold 1 s")
        (ui/wait-for! #(ui/has-style-class? "#blackout-btn" "blackout-btn-on"))
        (ui/assert-text! "#output-held-chip" "BLACKOUT · 1 cue held")))))

(deftest toolbar-blackout-hold-brings-the-light-back-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (ui/mouse-click! robot "#blackout-btn")
    (ui/wait-for! dark-controls-dark?)
    (testing "a 0.3 s press: still dark, and the notice says how"
      (is (dark-controls-hold! robot 300))
      (ui/wait-for! #(= h/blackout-hint (get-in (state/get-raw-state) [:ui :notice :text])))
      (is (events/flush!))
      (is (dark-controls-dark?))
      (is (not (dark-controls-playing?))))
    (testing "held 1.2 s, the hold bar shows and nothing lights until the release"
      (ui/press-node! robot "#blackout-btn")
      (ui/wait-for! #(ui/visible? "#blackout-hold-bar"))
      (ui/wait-for! #(ui/has-style-class? "#blackout-btn" "blackout-btn-held"))
      (is (ui/holds-for! 1200 #(and (dark-controls-dark?) (not (dark-controls-playing?)))))
      (ui/release-node! robot "#blackout-btn")
      (ui/wait-for! #(and (not (dark-controls-dark?)) (dark-controls-playing?)))
      (is (= #{[0 0]} (dark-controls-cues)) "the held cue comes back")
      (ui/assert-text! "#blackout-btn" "BLACKOUT")
      (ui/wait-for! #(not (ui/visible? "#blackout-hold-bar"))))))

(deftest focus-loss-during-the-hold-never-restores-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (ui/mouse-click! robot "#blackout-btn")
    (ui/wait-for! dark-controls-dark?)
    (ui/press-node! robot "#blackout-btn")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) [:vibe-runtime :held :blackout])))
    (events/dispatch! {:event/type :vibe/window-focus :fx/event false})
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:vibe-runtime :held :blackout])))
    (is (ui/holds-for! 1100 dark-controls-dark?))
    (ui/release-node! robot "#blackout-btn")
    (is (events/flush!))
    (is (dark-controls-dark?) "the hold went with the focus: its release brings nothing back")
    (is (not (dark-controls-playing?)))))

(deftest ^:os-specific escape-turns-blackout-on-test
  (let [robot (ui/robot)]
    (testing "with nothing playing"
      (ui/focus! robot "#main-layout")
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! dark-controls-dark?))
    (testing "and never off"
      (ui/press! robot KeyCode/ESCAPE)
      (is (events/flush!))
      (is (ui/holds-for! 200 dark-controls-dark?)))
    (testing "while playing"
      (events/write-state! assoc-in [:vibe-runtime :blackout?] false)
      (ui/click! robot "#grid-cell-0-0")
      (ui/wait-for! dark-controls-playing?)
      (ui/focus! robot "#main-layout")
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! #(and (dark-controls-dark?) (not (dark-controls-playing?))))
      (is (= #{[0 0]} (dark-controls-cues)) "the cue is held"))))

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
       (ui/press! robot KeyCode/ESCAPE)
       (ui/wait-for! #(nil? (learning)))
       (is (events/flush!))
       (is (dark-controls-playing?) "the learn is cancelled and nothing else")
       (is (not (dark-controls-dark?)))
       (testing "the next Escape is BLACKOUT"
         (ui/press! robot KeyCode/ESCAPE)
         (ui/wait-for! #(and (dark-controls-dark?) (not (dark-controls-playing?)))))))))
