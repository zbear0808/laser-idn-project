(ns laser-show.ui-test.zone-groups-tab-test
  "The Zone Groups tab, group first (plans/2026-11-19-zones/04@e842569c §7): All,
   the automatic groups, each laser and yours in its list; the selected
   group's lasers in rig order, ticked for your groups, explained for the
   automatic ones; the same membership as the rows under the cards on the
   Projectors tab."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- with-rig!
  []
  (events/write-state! #(-> %
                            (assoc :projectors
                                   (into {} (for [[id n] [[:a 1] [:b 2] [:c 3]]]
                                              [id {:name (str "Laser " (str/upper-case (name id))) :host (str "10.0.0." n)
                                                   :port 7255 :service-id 1 :enabled? true :exclude-from-all? false
                                                   :zone-groups (if (= :b id) [:graphics] [])
                                                   :output-config {:color-bit-depth 8 :xy-bit-depth 16}}])))
                            (assoc-in [:zone-groups :group-balcony] {:id :group-balcony :name "Balcony" :description ""
                                                                     :color "#123456"}))))

(defn- top-to-bottom
  [selector prefix]
  (->> (ui/query-all selector)
       (map (fn [^Node n] [(second (ui/scene-bounds n)) (str/replace-first (ui/on-fx-thread #(.getId n)) prefix "")]))
       (sort-by first)
       (mapv second)))

(defn- left-to-right [selector prefix]
  (->> (ui/query-all selector)
       (map (fn [^Node n] [(first (ui/scene-bounds n)) (str/replace-first (ui/on-fx-thread #(.getId n)) prefix "")]))
       (sort-by first)
       (mapv second)))

(defn- groups [id] (get-in (state/get-raw-state) [:projectors id :zone-groups]))

(deftest ^:os-specific list-has-all-automatic-lasers-and-yours-test
  (let [robot (ui/robot)]
    (with-rig!)
    (ui/click! robot "#zones-tab")
    (ui/assert-text! "#zones-subtitle"
                     "Groups are where cues draw. All and the automatic groups follow the order on the Projectors tab.")
    (ui/wait-for! #(= ["all" "auto-left" "auto-right" "auto-center" "auto-odd" "auto-even"
                       "auto-laser-a" "auto-laser-b" "auto-laser-c"
                       "group-balcony" "crowd" "graphics"]
                      (top-to-bottom ".zone-group-item" "zone-group-item-")))
    (testing "each says how many lasers it reaches"
      (is (= ["3" "2" "2" "1" "2" "1" "1" "0" "1"]
             (mapv #(ui/node-text (str "#zone-group-count-" %))
                   ["all" "auto-left" "auto-right" "auto-center" "auto-odd" "auto-even" "auto-laser-a" "group-balcony" "graphics"]))))
    (ui/assert-visible! "#zone-groups-add-button")))

(deftest automatic-group-is-read-only-and-explained-test
  (let [robot (ui/robot)]
    (with-rig!)
    (ui/click! robot "#zones-tab")
    (ui/scroll-into-view! "#zone-group-item-auto-left")
    (ui/click! robot "#zone-group-item-auto-left")
    (ui/wait-for! #(some? (ui/query "#zone-group-explanation")))
    (ui/assert-text! "#zone-group-explanation"
                     "The left half of the rig. The middle laser, Laser B, is split: its left half is in Left.")
    (ui/assert-text! "#zone-group-members-title" "LASERS IN LEFT")
    (is (= ["■" "◧" "·"] (mapv #(ui/node-text (str "#zone-mark-" %)) ["a" "b" "c"])) "the same marks as the rows")
    (is (nil? (ui/query "#zone-output-a .check-box")) "no boxes: it follows the order")
    (ui/assert-text! "#zone-group-cannot-delete" "Automatic: can't be renamed or deleted.")
    (is (nil? (ui/query "#zone-group-edit-button")))
    (is (nil? (ui/query "#zone-group-delete-button")))
    (ui/click! robot "#zone-output-a")
    (ui/sync-fx!)
    (is (= [] (groups :a)) "a click changes nothing")
    (testing "the link to the Projectors tab, to change the order or the middle laser"
      (ui/click! robot "#zone-group-projectors-link")
      (ui/wait-for! #(= :projectors (get-in (state/get-raw-state) [:ui :active-tab]))))))

(deftest ^:os-specific custom-group-boxes-toggle-in-rig-order-test
  (let [robot (ui/robot)]
    (with-rig!)
    (events/write-state! assoc-in [:rig :order] [:c :a :b])
    (ui/click! robot "#zones-tab")
    (ui/scroll-into-view! "#zone-group-item-graphics")
    (ui/click! robot "#zone-group-item-graphics")
    (ui/wait-for! #(= ["c" "a" "b"] (left-to-right ".zone-output" "zone-output-")))
    (ui/assert-text! "#zone-group-explanation"
                     "Click a laser to add it to Graphics or take it out. The boxes under the cards on the Projectors tab are the same ones.")
    (is (ui/selected? "#zone-output-b .check-box"))
    (ui/click! robot "#zone-output-a .check-box")
    (ui/wait-for! #(= [:graphics] (groups :a)))
    (ui/click! robot "#zone-output-b .label-bold")
    (ui/wait-for! #(= [] (groups :b)))
    (testing "in All, a click keeps a laser out of All or puts it back"
      (ui/scroll-into-view! "#zone-group-item-all")
    (ui/click! robot "#zone-group-item-all")
      (ui/wait-for! #(ui/selected? "#zone-output-a .check-box"))
      (ui/click! robot "#zone-output-a .check-box")
      (ui/wait-for! #(true? (get-in (state/get-raw-state) [:projectors :a :exclude-from-all?])))
      (ui/wait-for! #(= "×" (ui/node-text "#zone-mark-a"))))))

(deftest both-tabs-show-the-same-membership-test
  (let [robot (ui/robot)]
    (with-rig!)
    (ui/click! robot "#projectors-tab")
    (ui/scroll-into-view! "#rig-cell-graphics-a")
    (ui/click! robot "#rig-cell-graphics-a")
    (ui/wait-for! #(= [:graphics] (groups :a)))
    (ui/click! robot "#zones-tab")
    (ui/scroll-into-view! "#zone-group-item-graphics")
    (ui/click! robot "#zone-group-item-graphics")
    (ui/wait-for! #(ui/selected? "#zone-output-a .check-box"))
    (ui/click! robot "#zone-output-a .check-box")
    (ui/wait-for! #(= [] (groups :a)))
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "□" (ui/node-text "#rig-cell-graphics-a")))))

(deftest locked-member-boxes-reflect-the-rig-test
  (let [robot (ui/robot)
        undo-depth #(count (get-in (state/get-raw-state) [:history :undo-stack]))]
    (with-rig!)
    (ui/click! robot "#zones-tab")
    (ui/scroll-into-view! "#zone-group-item-group-balcony")
    (ui/click! robot "#zone-group-item-group-balcony")
    (ui/wait-for! #(false? (ui/ticked "#zone-output-a .check-box")))
    (show-lock/lock! true)
    (let [depth (undo-depth)]
      (testing "your group: a laser's box, and a click on a laser's row"
        (show-lock/attempt! :projectors/toggle-zone-group #(ui/click! robot "#zone-output-a .check-box"))
        (is (= [] (groups :a)))
        (ui/wait-for! #(false? (ui/ticked "#zone-output-a .check-box")))
        (show-lock/attempt! :projectors/toggle-zone-group #(ui/click! robot "#zone-output-b .label-bold"))
        (is (= [:graphics] (groups :b)))
        (is (false? (ui/ticked "#zone-output-b .check-box"))))
      (is (= depth (undo-depth)) "no undo step"))))

(deftest crowd-scanning-is-built-in-test
  (let [robot (ui/robot)]
    (with-rig!)
    (events/write-state! update-in [:projectors :c] assoc :tags #{:crowd-scanning} :zone-groups [:crowd])
    (ui/click! robot "#zones-tab")
    (events/dispatch! {:event/type :zone-groups/select :group-id :crowd})
    (ui/wait-for! #(some? (ui/query "#zone-group-built-in")))
    (ui/assert-text! "#zone-group-kind" "built in")
    (ui/assert-text! "#zone-group-description"
                     (str "Every laser set to Scans the audience: Laser C. Vibes keep every cue that reaches one of them "
                          "out of their picks unless the vibe allows the audience."))
    (ui/assert-text! "#zone-group-built-in" "Built in: can't be deleted. Tick a laser here, or Scans the audience on its card.")
    (is (nil? (ui/query "#zone-group-delete-button")) "no Delete…")
    (ui/assert-visible! "#zone-group-edit-button")
    (testing "Graphics can still be deleted"
      (events/dispatch! {:event/type :zone-groups/select :group-id :graphics})
      (ui/wait-for! #(some? (ui/query "#zone-group-delete-button"))))))
