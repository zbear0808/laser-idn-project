(ns laser-show.ui-test.problems-test
  "The status band's problems list: a failure stays in it after its notice goes, a laser's
   row is there while it fails, and each row's buttons go where it is fixed."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.input KeyCode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- fail-to-open! [n]
  (events/dispatch! {:event/type :file/project-load-failed :file-path (str "/nowhere/" n) :reason "it isn't there"}))

(defn- rig!
  [b-status]
  (events/write-state!
   #(-> %
        (assoc :projectors (into {} (for [[id n host] [[:a "Laser L" "10.0.0.4"] [:b "Laser R" "10.0.0.5"]]]
                                      [id {:name n :host host :port 7255 :enabled? true
                                           :safety {:limit [-0.9 -0.9 0.9 0.9] :blocked []}}])))
        (assoc-in [:backend :streaming :running?] true)
        (assoc-in [:backend :streaming :status]
                  {:engines 2 :wanted 2 :pending? false :projectors {:a {:state :streaming :fps 60.0} :b b-status}}))))

(defn- open-list! [robot node-id]
  (ui/click! robot "#problems-chip")
  (ui/wait-for! #(some? (ui/query node-id))))

(deftest failed-open-stays-in-the-problems-list-test
  (let [robot (ui/robot)
        kept #(mapv :id (get-in (state/get-raw-state) [:ui :problems :stored]))]
    (ui/assert-text! "#problems-chip" "No problems")
    (fail-to-open! "friday.zip")
    (ui/assert-text! "#problems-chip" "1 problem")
    (ui/assert-text! "#status-notice-text" "Could not open friday.zip: it isn't there")
    (ui/click! robot "#status-notice")
    (ui/wait-for! #(nil? (ui/query "#status-notice")))
    (is (ui/has-style-class? "#problems-chip" "status-band-fault"))
    (testing "its row, after the notice went"
      (open-list! robot "#problem-open-nowhere-friday-zip")
      (is (some #{"Could not open friday.zip: it isn't there"} (ui/texts "#problem-open-nowhere-friday-zip .problem-text")))
      (ui/click! robot "#problem-open-nowhere-friday-zip-dismiss")
      (ui/wait-for! #(= [] (kept)))
      (ui/assert-text! "#problems-chip" "No problems"))
    (testing "Clear all"
      (run! fail-to-open! ["a.zip" "b.zip" "a.zip"])
      (ui/assert-text! "#problems-chip" "2 problems")
      (open-list! robot "#problems-clear")
      (ui/click! robot "#problems-clear")
      (ui/wait-for! #(= [] (kept))))))

(deftest a-live-row-goes-when-the-laser-streams-test
  (let [robot (ui/robot)]
    (rig! {:state :error :error "java.net.NoRouteToHostException: No route to host"
           :cause {:class "java.net.NoRouteToHostException" :message "No route to host"}})
    (ui/assert-text! "#problems-chip" "1 problem")
    (open-list! robot "#problem-laser-b-error")
    (is (= ["Laser R: 10.0.0.5 doesn't answer"] (ui/texts "#problem-laser-b-error .problem-text")))
    (is (str/includes? (first (ui/texts "#problem-laser-b-error .problem-more")) "NoRouteToHostException") "the raw text under it")
    (is (nil? (ui/query "#problem-laser-b-error-dismiss")) "it can't be dismissed")
    (rig! {:state :streaming :fps 60.0})
    (ui/wait-for! #(nil? (ui/query "#problem-laser-b-error")))
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(= ["Laser Show"] (ui/window-titles)))
    (ui/assert-text! "#problems-chip" "No problems")))

(deftest row-actions-open-the-card-and-turn-off-test
  (let [robot (ui/robot)]
    (rig! {:state :error :error "gone"})
    (open-list! robot "#problem-laser-b-error-open-card")
    (ui/click! robot "#problem-laser-b-error-open-card")
    (ui/wait-for! #(= [:projectors :b] ((juxt (comp :active-tab :ui) (comp :active-projector :projector-ui)) (state/get-raw-state))))
    (ui/wait-for! #(nil? (ui/query "#problem-laser-b-error")))
    (open-list! robot "#problem-laser-b-error-turn-off")
    (ui/click! robot "#problem-laser-b-error-turn-off")
    (ui/wait-for! #(false? (get-in (state/get-raw-state) [:projectors :b :enabled?])))))

(deftest ^:os-specific notice-keeps-its-width-at-1280x800-test
  (ui/set-size! (ui/main-window) 1280 800)
  (rig! {:state :error :error "gone"})
  (fail-to-open! "a show with quite a long name, as shows have after a tour.zip")
  (ui/wait-for! #(some? (ui/query "#status-notice-text")))
  (is (ui/wait-for! #(<= 360 (ui/on-fx-thread (fn [] (.getWidth ^javafx.scene.control.Label (ui/query "#status-notice-text")))))))
  (fail-to-open! "a.zip")
  (ui/assert-text! "#status-notice-text" "Could not open a.zip: it isn't there")
  (ui/wait-for! #(= "Could not open a.zip: it isn't there" (ui/shown-text (ui/query "#status-notice-text")))))
