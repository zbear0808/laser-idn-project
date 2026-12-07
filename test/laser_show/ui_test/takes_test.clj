(ns laser-show.ui-test.takes-test
  "Take lanes in the timeline editor (plans/2026-12-02-performance-recording/
   03-takes-and-comping.md §9 T2): a show copied from the cue at [0 0], its
   main lane emptied and given three takes by model/add-take, each a replace
   pass of one clip: Take 1's at beat 1, Take 2's at 3, Take 3's at 5 (its
   copy on the main lane). 50 px a beat, no scroll."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.input KeyCode MouseButton]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private !ctx
  "{:show :track :takes [k1 k2 k3] :items [a b c]} of the test's show."
  (atom nil))

(defn- show-path [& ks] (into (shows/show-path (:show @!ctx)) ks))

(defn- ui-path [& ks] (into [:ui :timeline-editor (:show @!ctx)] ks))

(defn- cue [] (get-in (state/get-raw-state) (show-path)))

(defn- items [] (:items (cue)))

(defn- track [] (model/find-track (:tracks (cue)) (:track @!ctx)))

(defn- take-ids [] (mapv :id (:takes (track))))

(defn- k [i] (nth (:takes @!ctx) i))

(defn- item-id [i] (nth (:items @!ctx) i))

(defn- main-sources
  "The :take/source item ids of the main lane's copies, as a set."
  []
  (into #{} (keep #(get-in % [:take/source :item-id])) (remove :take-id (items))))

(defn- ui-state [k] (get-in (state/get-raw-state) (ui-path k)))

(defn- setup-takes!
  "Open the editor on a new show with three takes on its first track,
   lanes shown when shown?."
  [shown?]
  (let [show (show-editor/new-show-from-cue! 0 0)
        _ (ui/wait-for! show-editor/editor-shown?)
        t (:id (model/first-leaf-track (get-in (state/get-raw-state) (conj (shows/show-path show) :tracks))))
        ks [(random-uuid) (random-uuid) (random-uuid)]
        ids [(random-uuid) (random-uuid) (random-uuid)]
        clip (fn [id s] {:id id :type :preset :preset-id :square :enabled? true :effects []
                         :timeline/start s :timeline/duration 1.0})]
    (reset! !ctx {:show show :track t :takes ks :items ids})
    (events/write-state! update-in (shows/show-path show)
                         (fn [c]
                           (cond-> (reduce (fn [c [kid id s]] (model/add-take c t {:id kid :span [0.0 8.0] :items [(clip id s)]}))
                                           (assoc c :items [])
                                           (map vector ks ids [1.0 3.0 5.0]))
                             shown? (model/apply-op {:op :show-takes :track-id t :shown? true}))))
    (ui/wait-for! #(= ks (take-ids)))
    (ui/assert-visible! "#timeline-lanes")))

(defn- row-center-y
  "Canvas y of the middle of the first row (pred row)."
  [pred]
  (let [c (cue)
        r (first (filter pred (layout/rows (:tracks c) (:items c))))]
    (+ 36 (:y r) (/ (:h r) 2.0))))

(defn- lane-y [i] (row-center-y #(= (k i) (:take-id %))))

(defn- track-y [] (row-center-y #(= (:track @!ctx) (:id %))))

(defn- track-index [] (:index (first (filter #(= (:track @!ctx) (:id %)) (layout/rows (:tracks (cue)) [])))))

(defn- x-of [beat] (+ 1.0 (* 50.0 (double beat))))

(defn- push! [robot & codes]
  (.push ^org.testfx.api.FxRobot robot ^"[Ljavafx.scene.input.KeyCode;" (into-array KeyCode codes))
  (ui/sync-fx!))

(defn- lane-header [i] (str "#timeline-take-header-" (track-index) "-" i))

(deftest show-take-lanes-test
  (let [robot (ui/robot)]
    (setup-takes! false)
    (let [toggle (str "#timeline-track-takes-" (track-index))]
      (is (nil? (ui/query (lane-header 0))) "hidden: no lane rows")
      (ui/click! robot toggle)
      (ui/wait-for! #(true? (:takes-shown? (track))))
      (ui/wait-for! #(some? (ui/query (lane-header 2))))
      (is (= ["Take 1" "Take 2" "Take 3"]
             (mapv #(ui/on-fx-thread (fn [] (.getText ^javafx.scene.control.Label
                                                      (.lookup ^javafx.scene.Node (ui/query (lane-header %)) ".tl-header-name"))))
                   [0 1 2])))
      (is (some? (ui/query (str "#timeline-track-header-" (track-index)))) "the track row keeps its id")
      (ui/click! robot toggle)
      (ui/wait-for! #(nil? (:takes-shown? (track))))
      (ui/wait-for! #(nil? (ui/query (lane-header 0)))))))

(deftest rename-take-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (ui/wait-for! #(some? (ui/query (lane-header 1))))
    (.doubleClickOn ^org.testfx.api.FxRobotInterface robot ^javafx.scene.Node (ui/query (lane-header 1))
                    (into-array MouseButton [MouseButton/PRIMARY]))
    (ui/wait-for! #(some? (ui/query "#timeline-take-rename")))
    (ui/fill! robot "#timeline-take-rename" "Verse")
    (ui/submit! robot "#timeline-take-rename")
    (ui/wait-for! #(= "Verse" (:name (second (:takes (track))))))
    (ui/wait-for! #(nil? (ui/query "#timeline-take-rename")))
    (is (= "Rename Take" (:description (peek (get-in (state/get-raw-state) [:history :undo-stack])))))))

(deftest audition-take-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (let [button (str "#timeline-take-audition-" (track-index) "-1")]
      (ui/click! robot button)
      (ui/wait-for! #(= {(:track @!ctx) (k 1)} (ui-state :audition)))
      (is (= {(:track @!ctx) (k 1)} (shows/audition-at (state/get-raw-state) (shows/play-key (:show @!ctx))))
          "the render reads it while the editor shows the show")
      (ui/wait-for! #(ui/selected? button))
      (ui/click! robot button)
      (ui/wait-for! #(= {} (ui-state :audition))))))

(deftest ^:os-specific drag-range-then-enter-comps-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (ui/focus! robot "#timeline-canvas")
    ;; On Take 1's lane, beats 0.5 to 2.5
    (ui/drag-by! robot "#timeline-canvas" (x-of 0.5) (lane-y 0) 100 0 {:steps 5})
    (ui/wait-for! #(= {:track-id (:track @!ctx) :take-id (k 0) :start 0.5 :end 2.5} (ui-state :range)))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/ENTER)
    (ui/wait-for! #(contains? (main-sources) (item-id 0)))
    (is (= #{(item-id 0) (item-id 2)} (main-sources)) "Take 1's clip joins Take 3's, outside the range")
    (is (= "Comp Take 1" (:description (peek (get-in (state/get-raw-state) [:history :undo-stack])))))))

(deftest ^:os-specific shortcut-down-swaps-the-take-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (events/dispatch! {:event/type :timeline/select-range :show-id (:show @!ctx)
                       :track-id (:track @!ctx) :take-id (k 0) :start 0.0 :end 8.0})
    (ui/wait-for! #(= (k 0) (:take-id (ui-state :range))))
    (ui/focus! robot "#timeline-canvas")
    (push! robot KeyCode/SHORTCUT KeyCode/DOWN)
    (ui/wait-for! #(= #{(item-id 1)} (main-sources)))
    (is (= (k 1) (:take-id (ui-state :range))) "the range moves to Take 2")
    (push! robot KeyCode/SHORTCUT KeyCode/UP)
    (ui/wait-for! #(= #{(item-id 0)} (main-sources)))
    (is (= (k 0) (:take-id (ui-state :range))))))

(deftest ^:os-specific click-a-lane-comps-into-the-main-range-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (events/dispatch! {:event/type :timeline/select-range :show-id (:show @!ctx)
                       :track-id (:track @!ctx) :take-id nil :start 0.0 :end 4.0})
    (ui/wait-for! #(some? (ui-state :range)))
    ;; A click on Take 2's lane, off its clip
    (ui/drag-by! robot "#timeline-canvas" (x-of 7.0) (lane-y 1) 0 0)
    (ui/wait-for! #(contains? (main-sources) (item-id 1)))
    (is (= #{(item-id 1) (item-id 2)} (main-sources)))
    (is (some? (ui-state :range)) "the main lane's range stays")
    ;; A click on Take 1's clip (beats 1 to 2) comps Take 1 the same way
    (ui/drag-by! robot "#timeline-canvas" (x-of 1.5) (lane-y 0) 0 0)
    (ui/wait-for! #(contains? (main-sources) (item-id 0)))
    (is (= #{(item-id 0) (item-id 2)} (main-sources)))
    (is (some? (ui-state :range)) "a click on a clip keeps the range too"))
  (testing "with no main-lane range, a lane click moves the cursor"
    (let [robot (ui/robot)]
      (events/dispatch! {:event/type :timeline/clear-selection :show-id (:show @!ctx)})
      (ui/wait-for! #(nil? (ui-state :range)))
      (ui/drag-by! robot "#timeline-canvas" (x-of 7.0) (lane-y 1) 0 0)
      (ui/wait-for! #(= 7.0 (ui-state :cursor-beat))))))

(defn- lane-menu-item!
  "Fire the item text of lane i's header menu."
  [i text]
  (let [^javafx.scene.control.Label header (ui/query (lane-header i))]
    (ui/on-fx-thread
     #(let [item (some (fn [^javafx.scene.control.MenuItem m] (when (= text (.getText m)) m))
                       (.getItems (.getContextMenu header)))]
        (.fire ^javafx.scene.control.MenuItem item)))
    (ui/sync-fx!)))

(deftest lane-menu-take-edits-test
  (setup-takes! true)
  (ui/wait-for! #(some? (ui/query (lane-header 2))))
  (testing "Insert Take Lane: an empty Take 4 just below"
    (lane-menu-item! 0 "Insert Take Lane")
    (ui/wait-for! #(= 4 (count (take-ids))))
    (is (= ["Take 1" "Take 4" "Take 2" "Take 3"] (mapv :name (:takes (track))))))
  (testing "Duplicate"
    (lane-menu-item! 2 "Duplicate")
    (ui/wait-for! #(= 5 (count (take-ids))))
    (is (= "Take 5" (:name (nth (:takes (track)) 3)))))
  (testing "Move Down"
    (ui/wait-for! #(some? (ui/query (lane-header 4))))
    (lane-menu-item! 0 "Move Down")
    (ui/wait-for! #(= "Take 1" (:name (second (:takes (track))))))
    (is (= "Take 4" (:name (first (:takes (track)))))))
  (testing "Delete Take takes its items with it"
    (lane-menu-item! 1 "Delete Take")
    (ui/wait-for! #(= 4 (count (take-ids))))
    (is (not-any? #(= (item-id 0) (:id %)) (items)))
    (is (not-any? #{(k 0)} (take-ids)))))

(deftest ^:os-specific shortcut-e-splits-at-the-cursor-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (let [copy-id (some #(when (= (item-id 2) (get-in % [:take/source :item-id])) (:id %)) (items))]
      (events/dispatch! {:event/type :timeline/select-items :show-id (:show @!ctx) :ids [copy-id] :mode :replace})
      (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id (:show @!ctx) :beat 5.5})
      (ui/wait-for! #(and (= 5.5 (ui-state :cursor-beat)) (= #{copy-id} (ui-state :selection))))
      (ui/focus! robot "#timeline-canvas")
      (push! robot KeyCode/SHORTCUT KeyCode/E)
      (ui/wait-for! #(= 2 (count (filter (fn [i] (= (item-id 2) (get-in i [:take/source :item-id]))) (items)))))
      (is (= [[5.0 0.5] [5.5 0.5]]
             (sort (keep #(when (= (item-id 2) (get-in % [:take/source :item-id]))
                            [(:timeline/start %) (:timeline/duration %)])
                         (items))))
          "two halves at the cursor, both still from Take 3")
      (is (= "Split Clip" (:description (peek (get-in (state/get-raw-state) [:history :undo-stack]))))))))

(deftest ^:os-specific drag-clip-between-lanes-test
  (let [robot (ui/robot)]
    (setup-takes! true)
    (let [dy (- (lane-y 1) (lane-y 0))]
      ;; Take 1's clip, beats 1 to 2, down onto Take 2's lane
      (ui/drag-by! robot "#timeline-canvas" (x-of 1.5) (lane-y 0) 0 dy {:steps 5})
      (ui/wait-for! #(= (k 1) (:take-id (some (fn [i] (when (= (item-id 0) (:id i)) i)) (items)))))
      (is (= 1.0 (:timeline/start (some #(when (= (item-id 0) (:id %)) %) (items)))) "in place")
      (ui/drag-by! robot "#timeline-canvas" (x-of 1.5) (lane-y 1) 0 (- (track-y) (lane-y 1)) {:steps 5})
      (ui/wait-for! #(nil? (:take-id (some (fn [i] (when (= (item-id 0) (:id i)) i)) (items)))))
      (is (= (:track @!ctx) (:track-id (some #(when (= (item-id 0) (:id %)) %) (items)))) "back to the main lane"))))

(deftest ^:os-specific select-all-leaves-hidden-lanes-test
  (let [robot (ui/robot)
        lane-ids #(set (keep (fn [i] (when (:take-id i) (:id i))) (items)))]
    (setup-takes! true)
    (ui/focus! robot "#timeline-canvas")
    (push! robot KeyCode/SHORTCUT KeyCode/A)
    (ui/wait-for! #(= (set (map :id (items))) (ui-state :selection)))
    (is (every? (ui-state :selection) (lane-ids)) "shown lanes' items are selected")
    (events/dispatch! {:event/type :timeline/apply-op :show-id (:show @!ctx)
                       :op {:op :show-takes :track-id (:track @!ctx) :shown? false}})
    (ui/wait-for! #(not-any? (lane-ids) (ui-state :selection)))
    (ui/focus! robot "#timeline-canvas")
    (push! robot KeyCode/SHORTCUT KeyCode/A)
    (ui/sync-fx!)
    (ui/wait-for! #(seq (ui-state :selection)))
    (is (not-any? (lane-ids) (ui-state :selection)) "hidden lanes' items aren't")
    (ui/press! robot KeyCode/DELETE)
    (ui/wait-for! #(empty? (remove :take-id (items))))
    (is (= 3 (count (lane-ids))) "every lane item stays")))

(deftest press-mark-selects-and-deletes-test
  (let [robot (ui/robot)
        press-id (random-uuid)]
    (setup-takes! true)
    (events/write-state! update-in (show-path :items) conj
                         {:id press-id :type :press :role :hit :track-id (:track @!ctx)
                          :timeline/start 10.0 :timeline/duration 0.4})
    (ui/wait-for! #(some (fn [i] (= press-id (:id i))) (items)))
    (ui/drag-by! robot "#timeline-canvas" (* 50.0 10.0) (track-y) 0 0)
    (ui/wait-for! #(= #{press-id} (ui-state :selection)))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/DELETE)
    (ui/wait-for! #(not-any? (fn [i] (= press-id (:id i))) (items)))))

(defn- takes-clip-menu
  ^javafx.scene.control.ContextMenu []
  (ui/on-fx-thread
   #(some (fn [^javafx.stage.Window w]
            (when (and (instance? javafx.scene.control.ContextMenu w) (.isShowing w)
                       (= "timeline-clip-menu" (.getId ^javafx.scene.control.ContextMenu w)))
              w))
          (vec (javafx.stage.Window/getWindows)))))

(defn- takes-right-click!
  "A secondary press, the menu asked for and the release at canvas x, y."
  [x y]
  (let [^javafx.scene.Node canvas (first (ui/query-all "#timeline-canvas"))]
    (doseq [step [:press :menu :release]]
      (ui/on-fx-thread
       #(let [screen (.localToScreen canvas (double x) (double y))
              scene (.localToScene canvas (double x) (double y))
              [x y sx sy] [(.getX scene) (.getY scene) (.getX screen) (.getY screen)]]
          (javafx.event.Event/fireEvent
           canvas
           (if (= :menu step)
             (javafx.scene.input.ContextMenuEvent. javafx.scene.input.ContextMenuEvent/CONTEXT_MENU_REQUESTED
                                                   x y sx sy false nil)
             (javafx.scene.input.MouseEvent. (if (= :press step)
                                               javafx.scene.input.MouseEvent/MOUSE_PRESSED
                                               javafx.scene.input.MouseEvent/MOUSE_RELEASED)
                                             x y sx sy MouseButton/SECONDARY 1
                                             false false false false
                                             false false (= :press step)
                                             false false true nil)))))
      (ui/sync-fx!))))

(defn- fire-takes-menu-item! [id]
  (ui/wait-for! #(some? (takes-clip-menu)))
  (let [menu (takes-clip-menu)
        item (ui/on-fx-thread #(some (fn [^javafx.scene.control.MenuItem m] (when (= id (.getId m)) m)) (.getItems menu)))]
    (is (some? item) (str id " is in the clip menu"))
    (ui/on-fx-thread #(do (.fire ^javafx.scene.control.MenuItem item) (.hide menu)))
    (ui/sync-fx!)))

(deftest clip-menu-split-and-copy-to-main-lane-test
  (setup-takes! true)
  (testing "Copy to Main Lane on a lane clip comps its extent"
    (takes-right-click! (x-of 3.5) (lane-y 1))
    (fire-takes-menu-item! "timeline-clip-copy-to-main")
    (ui/wait-for! #(contains? (main-sources) (item-id 1)))
    (is (= #{(item-id 1) (item-id 2)} (main-sources))))
  (testing "a main-lane clip has no Copy to Main Lane; Split at Cursor splits it"
    (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id (:show @!ctx) :beat 3.5})
    (ui/wait-for! #(= 3.5 (ui-state :cursor-beat)))
    (takes-right-click! (x-of 3.25) (track-y))
    (ui/wait-for! #(some? (takes-clip-menu)))
    (is (nil? (ui/on-fx-thread #(some (fn [^javafx.scene.control.MenuItem m] (when (= "timeline-clip-copy-to-main" (.getId m)) m))
                                       (.getItems (takes-clip-menu))))))
    (fire-takes-menu-item! "timeline-clip-split")
    (ui/wait-for! #(= 2 (count (filter (fn [i] (= (item-id 1) (get-in i [:take/source :item-id]))) (items)))))))
