(ns laser-show.ui-test.timeline-editor-test
  "Timeline editor window on a show copied from the cue at [0 0] (New Show
   from Cue): track, content and loop controls, canvas clicks and the Delete
   key, drags from the browser, and the footer and the placeholder while the
   show is gone."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging :as log]
            [laser-show.animation.show-time :as show-time]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.input.mtc :as mtc]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.extractors :as ex]
            [laser-show.state.history :as history]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.list-dnd :as list-dnd]
            [laser-show.views.components.preview :as preview]
            [laser-show.views.keys :as keys])
  (:import [javafx.scene.input KeyCode MouseButton]
           [javafx.stage Stage Window]
           [org.testfx.api FxRobotInterface]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- canvas-has-keyboard?
  []
  (let [canvas (ui/first-node "#timeline-canvas")]
    (ui/on-fx-thread #(identical? canvas (.getFocusOwner (.getScene canvas))))))

(defn- tick-clock!
  []
  (show-clock/tick! (System/nanoTime)))

(defn- position
  [k]
  (get (show-time/positions @show-time/!runtime) k))

(def ^:private !show
  (atom nil))

(defn- sid [] @!show)

(defn- show-path [& ks] (into (shows/show-path (sid)) ks))

(defn- ui-path [& ks] (into [:ui :timeline-editor (sid)] ks))

(defn- play-key [] (shows/play-key (sid)))

(defn- play-path [& ks] (into [:playback :active-cues (play-key)] ks))

(defn- tracks-list-id
  ([] (tracks-list-id (sid)))
  ([id] [:timeline-tracks id]))

(def ^:private dialog-show show-editor/dialog-show)

(def ^:private editor-shown? show-editor/editor-shown?)

(def ^:private new-show-from-cue! show-editor/new-show-from-cue!)

(def ^:private roomy-editor-width 1600.0)

(def ^:private roomy-zoom 50.0)

(defn- roomy-editor!
  []
  (let [^Stage stage (ui/on-fx-thread
                      #(some (fn [^Window w]
                               (when (and (instance? Stage w) (.isShowing w)
                                          (str/starts-with? (str (.getTitle ^Stage w)) "Timeline Editor"))
                                 w))
                             (Window/getWindows)))]
    (ui/set-size! stage roomy-editor-width (ui/on-fx-thread #(.getHeight stage)))
    (ui/wait-for! #(= roomy-editor-width (ui/on-fx-thread (fn [] (.getWidth stage)))))))

(defn- open-timeline!
  []
  (reset! !show (new-show-from-cue! 0 0))
  (ui/wait-for! editor-shown?)
  (roomy-editor!)
  (ui/assert-visible! "#timeline-lanes"))

(defn- reopen-timeline!
  []
  (events/dispatch! {:event/type :shows/open-editor :show-id (sid)})
  (ui/wait-for! editor-shown?)
  (roomy-editor!)
  (ui/assert-visible! "#timeline-lanes"))

(defn- close-timeline! []
  (events/dispatch! {:event/type :ui/close-dialog :dialog-id :timeline-cue-editor})
  (ui/wait-for! #(not (get-in (state/get-raw-state) [:ui :dialogs :timeline-cue-editor :open?]))))

(deftest timeline-editor-controls-and-canvas-respond-to-clicks
  (let [robot (ui/robot)]
    (open-timeline!)
    (ui/click! robot "#timeline-panel-toggle-left")
    (ui/wait-for! #(true? (ui/panel-shown? :timeline/browser)))
    (ui/click! robot ".timeline-canvas")
    (is (some? (ui/query ".timeline-canvas")))))

(deftest timeline-delete-key-removes-selected-clip
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [items-path (show-path :items)
          count-before (count (get-in (state/get-raw-state) items-path))]
      (events/dispatch! {:event/type :timeline/add-preset-to-track
                         :show-id (sid) :item-id :square})
      (ui/wait-for! #(and (= (inc count-before)
                             (count (get-in (state/get-raw-state) items-path)))
                          (seq (get-in (state/get-raw-state) (ui-path :selection)))))
      (let [added-id (first (get-in (state/get-raw-state) (ui-path :selection)))]
        (ui/focus! robot "#timeline-canvas")
        (let [canvas (ui/query "#timeline-canvas")
              claims? (fn [id] (ui/on-fx-thread #(keys/claims? (.getFocusOwner (.getScene canvas)) id)))]
          (is (every? claims? [:left :right :delete :back_space :space :escape :enter])
              "Enter comps a lane's range")
          (is (not-any? claims? [:up :down]) "only horizontal nudges")
          (is (every? claims? [:a :d]) "Automation Mode and Duplicate chord"))
        (ui/press! robot javafx.scene.input.KeyCode/DELETE)
        (ui/wait-for! #(= count-before (count (get-in (state/get-raw-state) items-path))))
        (is (not-any? #(= added-id (:id %)) (get-in (state/get-raw-state) items-path)))
        (is (empty? (get-in (state/get-raw-state) (ui-path :selection))))))))

(deftest ^:os-specific select-all-leaves-lane-items-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [track-id (:id (model/first-leaf-track (get-in (state/get-raw-state) (show-path :tracks))))
          take-id (random-uuid)]
      (events/write-state! update-in (show-path) model/apply-op
                           {:op :add-take :track-id track-id
                            :take {:id take-id :span [0.0 8.0] :mode :overdub
                                   :items [{:id (random-uuid) :type :preset :preset-id :square :enabled? true :effects []
                                            :timeline/start 1.0 :timeline/duration 2.0}]}})
      (let [lane-items #(filterv :take-id (get-in (state/get-raw-state) (show-path :items)))
            before (lane-items)]
        (is (seq before))
        (ui/focus! robot "#timeline-canvas")
        (.push ^org.testfx.api.FxRobot robot (into-array javafx.scene.input.KeyCode
                                                         [javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/A]))
        (ui/sync-fx!)
        (ui/wait-for! #(seq (get-in (state/get-raw-state) (ui-path :selection))))
        (is (not-any? (set (map :id before)) (get-in (state/get-raw-state) (ui-path :selection))) "no lane item selected")
        (ui/press! robot javafx.scene.input.KeyCode/DELETE)
        (ui/wait-for! #(empty? (remove :take-id (get-in (state/get-raw-state) (show-path :items)))))
        (is (= before (lane-items)) "every lane item stays")
        (is (some #(= take-id (:id %))
                  (:takes (model/find-track (get-in (state/get-raw-state) (show-path :tracks)) track-id)))
            "and its take")))))

(defn- slider-value []
  (.getValue ^javafx.scene.control.Slider (ui/query "#timeline-zoom-slider")))

(deftest timeline-zoom-buttons-change-zoom
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [before (slider-value)]
      (ui/click! robot "#timeline-zoom-in")
      (ui/wait-for! #(> (slider-value) before))
      (ui/click! robot "#timeline-zoom-out")
      (ui/click! robot "#timeline-zoom-out")
      (ui/wait-for! #(< (slider-value) before))
      (is (< (slider-value) before)))))

(defn- snap-combo-shows []
  (ui/on-fx-thread
   (fn [] (let [^javafx.scene.control.ComboBox combo (ui/query "#timeline-snap-value")]
            [(.getText ^javafx.scene.control.Labeled
                       (.getDisplayNode ^javafx.scene.control.skin.ComboBoxListViewSkin (.getSkin combo)))
             (.getSelectedIndex (.getSelectionModel combo))]))))

(defn- snap-combo-item [i]
  (ui/on-fx-thread
   (fn [] (nth (vec (.getItems ^javafx.scene.control.ComboBox (ui/query "#timeline-snap-value"))) i nil))))

(deftest timeline-snap-toggle-flips-both-ways
  (let [robot (ui/robot)
        snap-path [:ui :timeline-prefs :snap :enabled?]
        snap-on? #(not (false? (get-in (state/get-raw-state) snap-path)))]
    (open-timeline!)
    (is (snap-on?))
    (ui/click! robot "#timeline-snap-toggle")
    (ui/wait-for! #(not (snap-on?)))
    (ui/click! robot "#timeline-snap-toggle")
    (ui/wait-for! snap-on?)
    (is (snap-on?))
    (testing "the grid's combo sets the value, and shows it by name"
      (let [steps (fixtures/undo-depth)]
        (ui/select! robot "#timeline-snap-value" (str ["1/8" 0.5]))
        (ui/wait-for! #(= 0.5 (get-in (state/get-raw-state) [:ui :timeline-prefs :snap :value])))
        (ui/wait-for! #(= ["1/8" 3] (snap-combo-shows)))
        (is (snap-on?) "the magnet stays on")
        (is (= steps (fixtures/undo-depth)) "a preference: no undo step")))))

(deftest snap-combo-highlights-what-it-shows-after-a-tempo-change-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (events/dispatch! {:event/type :timing/set-bpm :bpm 120.0})
    (ui/click! robot "#timeline-ruler-time")
    (ui/wait-for! #(= :time (get-in (state/get-raw-state) [:ui :timeline-prefs :ruler-mode])))
    (events/dispatch! {:event/type :timeline/set-snap :value 2.0})
    (ui/wait-for! #(= ["1 s" 2] (snap-combo-shows)))
    (testing "at 60 BPM two beats are no option of the grid's: listed after them, highlighted and shown"
      (events/dispatch! {:event/type :timing/set-bpm :bpm 60.0})
      (ui/wait-for! #(= "2.00" (first (snap-combo-shows))))
      (ui/wait-for! #(= ["2.00" 4] (snap-combo-shows)))
      (is (= ["2.00" 2.0] (snap-combo-item 4)))
      (events/dispatch! {:event/type :timing/set-bpm :bpm 90.0})
      (ui/wait-for! #(= ["1 s" 1.5] (snap-combo-item 2)))
      (is (= ["2.00" 4] (snap-combo-shows)) "and at 90 BPM"))
    (testing "back at 120 BPM, 1 s again"
      (events/dispatch! {:event/type :timing/set-bpm :bpm 120.0})
      (ui/wait-for! #(= "1 s" (first (snap-combo-shows))))
      (is (= ["1 s" 2] (snap-combo-shows))))
    (is (= 2.0 (get-in (state/get-raw-state) [:ui :timeline-prefs :snap :value])) "the value stays")))

(deftest timeline-open-does-not-convert-twice
  (open-timeline!)
  (let [after-first (get-in (state/get-raw-state) (show-path))]
    (is (= :timeline (:editor-type after-first)))
    (close-timeline!)
    (reopen-timeline!)
    (is (= after-first (get-in (state/get-raw-state) (show-path))))))

(deftest empty-timeline-opens-the-browser-test
  (let [browser-open? #(ui/panel-shown? :timeline/browser)]
    (testing "a cue with clips: the browser stays closed, as it starts"
      (open-timeline!)
      (is (false? (browser-open?)))
      (is (not (ui/visible? "#timeline-browser")))
      (close-timeline!))
    (testing "a new, empty show has no clips: the browser opens, so the hint's browser is there"
      (let [ids #(set (keys (get-in (state/get-raw-state) [:chains :shows])))
            before (ids)]
        (events/dispatch! {:event/type :shows/create})
        (ui/wait-for! #(seq (remove before (ids))))
        (reset! !show (first (remove before (ids))))
        (events/dispatch! {:event/type :shows/open-editor :show-id (sid)})
        (ui/wait-for! editor-shown?)
        (ui/wait-for! #(ui/visible? "#timeline-browser"))
        (is (empty? (get-in (state/get-raw-state) (show-path :items))))
        (is (true? (browser-open?)))))))

(deftest timeline-inspector-shows-folder-properties
  (let [robot (ui/robot)]
    (open-timeline!)
    (ui/click! robot "#timeline-panel-toggle-left")
    (ui/wait-for! #(true? (ui/panel-shown? :timeline/browser)))
    (let [folder (first (filter #(= :group (:type %))
                                (get-in (state/get-raw-state) (show-path :tracks))))]
      (is (some? folder) "conversion creates a zone folder")
      (events/dispatch! {:event/type :timeline/select-track :show-id (sid) :track-id (:id folder)})
      (ui/wait-for! #(= "FOLDER PROPERTIES" (ui/node-text "#timeline-inspector-title")))
      (is (= "FOLDER PROPERTIES" (ui/node-text "#timeline-inspector-title"))))))

(defn- add-clip-at-zero!
  []
  (let [items-path (show-path :items)
        before (count (get-in (state/get-raw-state) items-path))]
    (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id (sid) :beat 0.0})
    (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id (sid) :item-id :square :start 0.0})
    (ui/wait-for! #(= (inc before) (count (get-in (state/get-raw-state) items-path))))
    (:id (last (get-in (state/get-raw-state) items-path)))))

(deftest ^:os-specific timeline-click-leaves-no-open-undo-transaction
  (let [robot (ui/robot)]
    (open-timeline!)
    (add-clip-at-zero!)
    (ui/drag-by! robot "#timeline-canvas" 100 (+ 36 27 18) 0 0)
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:history :transaction])))
    (is (nil? (get-in (state/get-raw-state) [:history :transaction])))))

(defn- clip-start [id]
  (some #(when (= id (:id %)) (:timeline/start %))
        (get-in (state/get-raw-state) (show-path :items))))

(def ^:private first-track-y
  (+ 36 27 8))

(deftest ^:os-specific timeline-drag-clip-commits-once
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [id (add-clip-at-zero!)
          before (fixtures/undo-depth)]
      (ui/drag-by! robot "#timeline-canvas" 100 first-track-y 100 0 {:steps 6})
      (ui/wait-for! #(= 2.0 (clip-start id)))
      (is (= 2.0 (clip-start id)))
      (is (= (inc before) (fixtures/undo-depth)) "one undo entry for the whole drag"))))

(deftest ^:os-specific timeline-escape-cancels-drag
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [id (add-clip-at-zero!)
          before (fixtures/undo-depth)]
      (ui/focus! robot "#timeline-canvas")
      (ui/drag-by! robot "#timeline-canvas" 100 first-track-y 100 0 {:hold? true})
      (ui/press! robot javafx.scene.input.KeyCode/ESCAPE)
      (ui/release! robot)
      (ui/sync-fx!)
      (is (= 0.0 (clip-start id)) "the clip didn't move")
      (is (= before (fixtures/undo-depth)) "nothing was committed")
      (testing "two Escapes before the first one's clear has run: the second is BLACKOUT"
        (let [sent (atom [])]
          (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids [id] :mode :replace})
          (ui/wait-for! #(= #{id} (get-in (state/get-raw-state) (ui-path :selection))))
          (ui/focus! robot "#timeline-canvas")
          (with-redefs [events/dispatch! #(swap! sent conj %)]
            (ui/press! robot KeyCode/ESCAPE)
            (ui/press! robot KeyCode/ESCAPE))
          (is (= [{:event/type :timeline/clear-selection :show-id (sid)} {:event/type :vibe/press :role :blackout}] @sent))))
      (testing "a picked point's Escape only drops it, also one that an undo after a BLACKOUT brings back"
        (let [state! (fn [] (get-in (state/get-raw-state) (ui-path :auto-point)))
              dark? #(true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?]))
              escape! (fn []
                        (events/write-state! assoc-in [:vibe-runtime :blackout?] false)
                        (ui/press! robot KeyCode/ESCAPE)
                        (is (events/flush!))
                        [(some? (state!)) (dark?)])
              fx-id (random-uuid)
              lane [:envelope id fx-id :x-scale]
              pick! #(do (events/dispatch! {:event/type :timeline/select-point :show-id (sid) :lane lane :beat 0.0 :index 0})
                         (is (events/flush!))
                         (is (some? (state!)) "picked"))]
          (events/write-state! update-in (show-path :items)
                               (partial mapv #(cond-> % (= id (:id %)) (assoc :effects [{:id fx-id :effect-id :scale :enabled? true
                                                                                         :params {:x-scale 1.0 :y-scale 1.0}
                                                                                         :automation {:x-scale [[0.0 0.6] [2.0 0.5]]}}]))))
          (events/dispatch! {:event/type :timeline/edit-envelope :show-id (sid) :clip-id id :effect-instance-id fx-id :param-key :x-scale})
          (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
          (is (events/flush!))
          (ui/focus! robot "#timeline-canvas")
          (pick!)
          (is (= [false false] (escape!)))
          (pick!)
          (events/dispatch! {:event/type :timeline/delete-point :show-id (sid)})
          (is (events/flush!))
          (is (true? (second (escape!))) "the point gone: BLACKOUT")
          (events/dispatch! {:event/type :edit/undo})
          (is (events/flush!))
          (is (some? (state!)) "back, and picked")
          (is (= [false false] (escape!))))))))

(defn- previewed-cue
  []
  (ui/on-fx-thread
   #(let [^javafx.scene.Node canvas (ui/query "#timeline-canvas")]
      (some-> canvas .getUserData :interaction deref :preview-value :cue))))

(deftest ^:os-specific timeline-end-marker-drawn-in-trims-the-loop
  (let [robot (ui/robot)
        span (fn [cue] [(:timeline/length cue) (:loop cue)])
        committed #(span (get-in (state/get-raw-state) (show-path)))
        as-set [4.0 {:enabled? false :start 1.0 :duration 3.0}]
        trimmed [3.0 {:enabled? false :start 1.0 :duration 2.0}]]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/apply-op :show-id (sid) :op {:op :set-loop :enabled? false :start 1.0 :duration 3.0}})
    (events/dispatch! {:event/type :timeline/apply-op :show-id (sid) :op {:op :set-length :beats 4.0}})
    (ui/wait-for! #(= as-set (committed)))
    (let [before (fixtures/undo-depth)]
      (ui/drag-by! robot "#timeline-canvas" 200 12 -50 0 {:steps 5 :hold? true})
      (testing "while dragging, the preview ends the loop at the new end"
        (ui/wait-for! #(= trimmed (some-> (previewed-cue) span)))
        (is (= trimmed (some-> (previewed-cue) span)))
        (is (= as-set (committed)) "nothing committed yet"))
      (ui/release! robot)
      (testing "released, the show and its loop end at 3, in one undo step"
        (ui/wait-for! #(= trimmed (committed)))
        (is (= trimmed (committed)))
        (is (= (inc before) (fixtures/undo-depth))))
      (testing "one Undo puts both back"
        (events/dispatch! {:event/type :edit/undo})
        (ui/wait-for! #(= as-set (committed)))
        (is (= as-set (committed)))))))

(defn- scene-min-y ^double [^javafx.scene.Node n]
  (.getMinY (.localToScene n (.getBoundsInLocal n))))

(deftest timeline-headers-align-with-lanes
  (let [robot (ui/robot)
        tracks-path #(show-path :tracks)
        cue #(get-in (state/get-raw-state) (show-path))
        header-id (fn [r] (if (= :take (:kind r))
                            (str "#timeline-take-header-" (:index r) "-" (:lane r))
                            (str "#timeline-track-header-" (:index r))))]
    (open-timeline!)
    (dotimes [_ 24] (events/dispatch! {:event/type :timeline/add-track :show-id (sid)}))
    (ui/wait-for! #(<= 26 (count (layout/rows (get-in (state/get-raw-state) (tracks-path)) []))))
    (let [check! (fn [scroll-y]
                   (let [rows (layout/rows (:tracks (cue)) (:items (cue)))
                         canvas (ui/query "#timeline-canvas")
                         canvas-top (scene-min-y canvas)]
                     (doseq [r rows
                             :let [header (ui/query (header-id r))
                                   lane-y (+ canvas-top 36 (- (:y r) scroll-y))]
                             :when (< -1 (- (:y r) scroll-y) 300)]
                       (is (some? header) (header-id r))
                       (when header
                         (is (< (Math/abs (- (scene-min-y header) lane-y)) 1.01)
                             (str (header-id r) " at scroll " scroll-y))))))
          scroll! (fn [v]
                    (.interact robot (reify Runnable
                                       (run [_] (.setValue ^javafx.scene.control.ScrollBar (ui/query "#timeline-vscroll") v))))
                    (ui/wait-for! #(< (Math/abs (- v (.getValue ^javafx.scene.control.ScrollBar (ui/query "#timeline-vscroll")))) 0.01))
                    (ui/sync-fx!))]
      (check! 0.0)
      (scroll! 100.0)
      (check! 100.0)
      (testing "with take lanes shown under the first track: track rows keep their ids"
        (let [t (:id (model/first-leaf-track (:tracks (cue))))]
          (events/write-state! update-in (show-path) model/apply-op {:op :add-take :track-id t :take {:id (random-uuid) :span [0.0 8.0] :mode :overdub :items []}})
          (events/write-state! update-in (show-path) model/apply-op {:op :add-take :track-id t :take {:id (random-uuid) :span [0.0 8.0] :mode :overdub :items []}})
          (events/dispatch! {:event/type :timeline/apply-op :show-id (sid) :op {:op :show-takes :track-id t :shown? true}})
          (ui/wait-for! #(some? (ui/query "#timeline-take-header-1-1")))
          (scroll! 0.0)
          (check! 0.0)
          (scroll! 100.0)
          (check! 100.0))))))

(deftest timeline-scrollbar-does-not-snap-back
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [^javafx.scene.control.ScrollBar bar (ui/query "#timeline-hscroll")
          target (/ (.getMax bar) 2.0)]
      (is (pos? (.getMax bar)) "there's something to scroll")
      (.interact robot (reify Runnable (run [_] (.setValue bar target))))
      (dotimes [_ 3] (ui/sync-fx!))
      (Thread/sleep 200)
      (ui/sync-fx!)
      (is (< (Math/abs (- target (.getValue ^javafx.scene.control.ScrollBar (ui/query "#timeline-hscroll")))) 1e-6)))))

(deftest ^:os-specific timeline-long-show-reachable
  (let [robot (ui/robot)
        items-path #(show-path :items)
        start 300.0]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id (sid) :item-id :square :start start})
    (ui/wait-for! #(some (fn [c] (= start (:timeline/start c))) (get-in (state/get-raw-state) (items-path))))
    (let [id (:id (first (filter #(= start (:timeline/start %)) (get-in (state/get-raw-state) (items-path)))))]
      (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
      (ui/wait-for! #(empty? (get-in (state/get-raw-state) (ui-path :selection))))
      (ui/click! robot "#timeline-zoom-fit")
      (ui/sync-fx!)
      (let [canvas (ui/query "#timeline-canvas")
            width (.getWidth ^javafx.scene.canvas.Canvas canvas)
            beats (layout/content-beats (get-in (state/get-raw-state) (show-path)))
            zoom (/ width beats)
            x (+ (* start zoom) 1 (/ (* 4 zoom) 2))]
        (is (> zoom 2.0) "fits without hitting the minimum zoom")
        (ui/drag-by! robot "#timeline-canvas" x first-track-y 0 0)
        (ui/wait-for! #(= #{id} (get-in (state/get-raw-state) (ui-path :selection))))
        (is (= #{id} (get-in (state/get-raw-state) (ui-path :selection))))))))

(deftest timeline-play-button-starts-from-cursor
  (let [robot (ui/robot)
        timing-path #(play-path)]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/seek :show-id (sid) :beat 6.0})
    (ui/wait-for! #(= 6.0 (get-in (state/get-raw-state) (ui-path :cursor-beat))))
    (ui/click! robot "#timeline-play")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) (timing-path))))
    (tick-clock!)
    (Thread/sleep 50)
    (tick-clock!)
    (is (>= (position (play-key)) 6.0))
    (testing "the play button becomes pause, and pause freezes the cue"
      (ui/click! robot "#timeline-play")
      (ui/wait-for! #(true? (get-in (state/get-raw-state) (conj (timing-path) :paused?)))))
    (testing "stop deactivates it and keeps the cursor"
      (ui/click! robot "#timeline-stop")
      (ui/wait-for! #(nil? (get-in (state/get-raw-state) (timing-path))))
      (is (= 6.0 (get-in (state/get-raw-state) (ui-path :cursor-beat)))))))

(deftest timeline-ruler-drag-moves-the-show-as-it-goes
  (let [robot (ui/robot)
        paused? #(get-in (state/get-raw-state) (play-path :paused?))
        cursor #(get-in (state/get-raw-state) (ui-path :cursor-beat))]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/play :show-id (sid)})
    (events/dispatch! {:event/type :timeline/toggle-play :show-id (sid)})
    (ui/wait-for! paused?)
    (tick-clock!)
    (ui/drag-by! robot "#timeline-canvas" 50 10 100 0 {:hold? true})
    (tick-clock!)
    (is (= 3.0 (position (play-key))) "the show is where the pointer is")
    (is (= 1.0 (cursor)) "the press moved the cursor; the drag writes no state")
    (ui/release! robot)
    (ui/wait-for! #(= 3.0 (cursor)))
    (tick-clock!)
    (is (= 3.0 (position (play-key))))))

(deftest timeline-readout-follows-the-clock-test
  (let [robot (ui/robot)
        t0 (System/nanoTime)
        tick! #(show-clock/tick! (+ t0 (* % 1000000)))
        readout #(ui/node-text "#timeline-readout")]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/apply-op :show-id (sid) :op {:op :set-length :beats 64.0}})
    (ui/wait-for! #(= "1.1.1" (readout)))
    (ui/click! robot "#timeline-play")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) (play-path))))
    (tick! 0)
    (doseq [[ms text] [[600 "1.2.1"] [1100 "1.3.1"]]]
      (tick! ms)
      (ui/wait-for! #(= text (readout)))
      (is (= text (readout)) (str (/ ms 500.0) " beats from the cursor at 120 BPM")))
    (testing "stopped: the cursor's position again"
      (ui/click! robot "#timeline-stop")
      (ui/wait-for! #(nil? (get-in (state/get-raw-state) (play-path))))
      (tick! 1200)
      (ui/wait-for! #(= "1.1.1" (readout))))))

(deftest preview-pane-draws-the-show-test
  (let [robot (ui/robot)
        pane #(str "#editor-preview-canvas-" %)
        brightest (fn [argb] (max (bit-and argb 0xFF) (bit-and (bit-shift-right argb 8) 0xFF) (bit-and (bit-shift-right argb 16) 0xFF)))
        lit #(count (filter (fn [argb] (> (brightest argb) 100)) (ui/node-pixels (pane %))))
        message (fn [i] (ui/on-fx-thread #(.getAccessibleText ^javafx.scene.Node (ui/query (pane i)))))
        left-edge (fn [i]
                    (let [pixels (ui/node-pixels (pane i))]
                      (apply max (map brightest (mapcat #(take 3 %) (partition (:width (meta pixels)) pixels))))))
        caption #(ui/node-text "#editor-preview-caption")
        playback #(:playback (state/get-raw-state))
        cursor! (fn [beat] (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id (sid) :beat beat}))]
    (open-timeline!)
    (ui/wait-for! #(some? (ui/query (pane 0))))
    (fixtures/with-clock
      (fn [_]
        (testing "stopped, it draws the moment at the cursor and plays nothing"
          (let [before (playback)]
            (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
            (cursor! 1.0)
            (ui/wait-for! #(= "1.2.1 · not sent" (caption)))
            (ui/wait-for! #(pos? (lit 0)))
            (cursor! 1000.0)
            (ui/wait-for! #(= "Nothing here" (message 0)))
            (is (= before (playback)))
            (cursor! 1.0)
            (ui/wait-for! #(pos? (lit 0)))))
        (testing "a pane that throws says so, and the others draw on"
          (let [cell-points preview/cell-points]
            (with-redefs [preview/cell-points (fn [shown cell] (if (= :auto/left (:target cell)) (throw (ex-info "one pane" {})) (cell-points shown cell)))]
              (ui/wait-for! #(= "Can't draw this moment" (message 1)))
              (ui/wait-for! #(= "Nothing aimed at Right" (message 2)))
              (cursor! 1000.0)
              (ui/wait-for! #(= "Nothing here" (message 2)))
              (cursor! 1.0))))
        (ui/click! robot "#timeline-play")
        (ui/wait-for! #(= "Playing" (caption)))
        (ui/wait-for! #(pos? (lit 0)))
        (ui/wait-for! #(= "Nothing aimed at Left" (message 1)))
        (is (< (left-edge 1) 50) "the words fit the small pane, clear of its edge")))
    (testing "hidden, it has no canvas to draw"
      (ui/click! robot "#timeline-panel-toggle-right")
      (ui/wait-for! #(nil? (ui/query (pane 0)))))))

(deftest timeline-ruler-time-mode-shows-timecode
  (let [robot (ui/robot)]
    (open-timeline!)
    (is (re-matches #"≈00:00:00:00" (ui/node-text "#timeline-readout-tc"))
        "without a locked tempo the timecode is an estimate")
    (ui/click! robot "#timeline-ruler-time")
    (ui/wait-for! #(= :time (get-in (state/get-raw-state) [:ui :timeline-prefs :ruler-mode])))
    (ui/click! robot "#timeline-tempo-lock")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) (show-path :timeline/tempo-bpm))))
    (events/dispatch! {:event/type :timeline/seek :show-id (sid) :beat 4.0})
    (ui/wait-for! #(= "00:00:02:00" (ui/node-text "#timeline-readout-tc")))
    (is (= "00:00:02:00" (ui/node-text "#timeline-readout-tc")))))

(deftest timeline-follows-midi-timecode
  (let [robot (ui/robot)
        timing-path #(play-path)
        tick! tick-clock!]
    (mtc/reset-decoder!)
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/apply-op :show-id (sid) :op {:op :set-length :beats 64.0}})
    (ui/click! robot "#timeline-tempo-lock")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) (show-path :timeline/tempo-bpm))))
    (ui/click! robot "#timeline-chase-mtc")
    (ui/wait-for! #(= :mtc (get-in (state/get-raw-state) (show-path :timeline/chase))))
    (ui/wait-for! #(ui/visible? "#timeline-mtc-chip"))
    (tick!)
    (ui/wait-for! #(= "MTC —" (ui/node-text "#timeline-mtc-chip")))
    (is (not (ui/enabled? "#timeline-play")) "the timecode drives the transport")
    (testing "running timecode starts the timeline at its position"
      (doseq [b [0x00 0x10 0x21 0x30 0x40 0x50 0x60 0x72]]
        (mtc/on-quarter-frame! b))
      (tick!)
      (ui/wait-for! #(some? (get-in (state/get-raw-state) (timing-path))))
      (ui/wait-for! #(some? (position (play-key))))
      (is (< 2.0 (position (play-key)) 2.3) "1.07 s at 120 BPM")
      (ui/wait-for! #(re-matches #"MTC 00:00:01:\d\d" (ui/node-text "#timeline-mtc-chip")))
      (is (ui/has-style-class? "#timeline-mtc-chip" "running"))
      (ui/wait-for! #(ui/visible? "#timeline-mtc-rate-warning"))
      (is (= "Incoming 25 fps, timeline set to 30 fps" (ui/node-text "#timeline-mtc-rate-warning"))))
    (testing "no more timecode: the timeline stops"
      (mtc/reset-decoder!)
      (tick!)
      (ui/wait-for! #(nil? (get-in (state/get-raw-state) (timing-path))))
      (ui/wait-for! #(= "MTC —" (ui/node-text "#timeline-mtc-chip"))))
    (mtc/reset-decoder!)))

(defn- click-bank-button! [robot text]
  (ui/wait-for! #(some? (ui/bank-button text)))
  (ui/scroll-into-view! (str "#" (.getId ^javafx.scene.Node (ui/bank-button text))))
  (.doubleClickOn ^FxRobotInterface robot ^javafx.scene.Node (ui/bank-button text) (into-array MouseButton [MouseButton/PRIMARY]))
  (ui/sync-fx!))

(deftest timeline-effects-from-browser-show-in-detail-panel
  (let [robot (ui/robot)
        cue-path #(show-path)
        clip-fx (fn [id] (:effects (first (filter #(= id (:id %)) (get-in (state/get-raw-state) (conj (cue-path) :items))))))]
    (open-timeline!)
    (when-not (ui/panel-shown? :timeline/browser)
      (ui/click! robot "#timeline-panel-toggle-left"))
    (ui/wait-for! #(ui/visible? "#timeline-browser"))
    (let [clip-id (add-clip-at-zero!)]
      (ui/wait-for! #(= "Adds to Square · or drag onto a clip or track" (ui/node-text "#timeline-browser-effect-hint")))
      (testing "clicking an effect in the browser adds it to the selected clip"
        (ui/click! robot "#timeline-browser-cat-effects")
        (click-bank-button! robot "Scale")
        (ui/wait-for! #(= [:scale] (mapv :effect-id (clip-fx clip-id))))
        (ui/wait-for! #(= "Scale" (ui/node-text "#timeline-device-name-0"))))
      (testing "the card's switch turns it off, in one undo step"
        (let [steps (fixtures/undo-depth)]
          (ui/click! robot "#timeline-device-enabled-0")
          (ui/wait-for! #(false? (:enabled? (first (clip-fx clip-id)))))
          (is (events/flush!))
          (is (= (inc steps) (fixtures/undo-depth)))))
      (testing "and its x removes it"
        (ui/click! robot "#timeline-device-remove-0")
        (ui/wait-for! #(empty? (clip-fx clip-id))))
      (testing "with several clips selected, each gets it"
        (let [other-id (some #(when (not= clip-id (:id %)) (:id %)) (get-in (state/get-raw-state) (conj (cue-path) :items)))]
          (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids [clip-id other-id] :mode :replace})
          (ui/wait-for! #(= "Adds to 2 clips · or drag onto a clip or track" (ui/node-text "#timeline-browser-effect-hint")))
          (ui/focus! robot "#timeline-browser-item-effect-scale")
          (ui/press! robot KeyCode/ENTER)
          (ui/wait-for! #(= [:scale :scale] (map (comp :effect-id last clip-fx) [clip-id other-id])))
          (is (= "Add Effect to 2 Clips" (history/undo-label (:history (state/get-raw-state))))))))
    (testing "with a track selected, effects go to the track"
      (let [track-id (:id (model/first-leaf-track (get-in (state/get-raw-state) (conj (cue-path) :tracks))))]
        (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
        (events/dispatch! {:event/type :timeline/select-track :show-id (sid) :track-id track-id})
        (ui/wait-for! #(= "TRACK PROPERTIES" (ui/node-text "#timeline-inspector-title")))
        (click-bank-button! robot "Rotation")
        (ui/wait-for! #(= [:rotation] (mapv :effect-id (:effects (model/find-track (get-in (state/get-raw-state) (conj (cue-path) :tracks)) track-id)))))
        (is (= "Rotation" (ui/node-text "#timeline-device-name-0")))))))

(defn- folded-card? [i] (ui/visible? (str ".tl-device-folded #timeline-device-fold-" i)))

(defn- fold-toggled! [i folded?]
  (ui/fire-double-click! (ui/query (str "#timeline-device-name-" i)))
  (ui/wait-for! #(= folded? (folded-card? i))))

(deftest effect-cards-fold-test
  (let [^FxRobotInterface robot (ui/robot)
        clip-fx (fn [id] (:effects (first (filter #(= id (:id %)) (get-in (state/get-raw-state) (show-path :items))))))
        select! (fn [id] (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids [id] :mode :replace}))
        primary (into-array MouseButton [MouseButton/PRIMARY])]
    (open-timeline!)
    (let [clip-id (add-clip-at-zero!)
          other-id (some #(when (not= clip-id (:id %)) (:id %)) (get-in (state/get-raw-state) (show-path :items)))]
      (doseq [e [:scale :rotation]]
        (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id (sid) :item-id e :target-item-ids #{clip-id}}))
      (ui/wait-for! #(= 2 (count (ui/query-all ".tl-device"))))
      (let [steps (fixtures/undo-depth)]
        (testing "a double-click on the header folds the card, and stays so through another selection"
          (fold-toggled! 0 true)
          (is (= [36.0 320.0] (mapv #(ui/on-fx-thread (fn [] (.getWidth ^javafx.scene.layout.Region %))) (ui/query-all ".tl-device"))))
          (select! other-id)
          (ui/wait-for! #(empty? (ui/query-all ".tl-device")))
          (select! clip-id)
          (ui/wait-for! #(folded-card? 0))
          (is (= [36.0 "Scale"] [(ui/on-fx-thread #(.getWidth ^javafx.scene.layout.Region (first (ui/query-all ".tl-device")))) (ui/node-text "#timeline-device-name-0")])))
        (testing "it's no undo step; its switch works folded, and is one"
          (is (events/flush!))
          (is (= steps (fixtures/undo-depth)))
          (ui/click! robot "#timeline-device-enabled-0")
          (ui/wait-for! #(false? (:enabled? (first (clip-fx clip-id)))))
          (is (events/flush!))
          (is (= [true (inc steps)] [(folded-card? 0) (fixtures/undo-depth)])))
        (testing "its chevron opens it"
          (ui/click! robot "#timeline-device-fold-0")
          (ui/wait-for! #(not (folded-card? 0)))))
      (testing "quick clicks on the header's buttons don't fold it, one that has just gone grey included"
        (doseq [selector ["#timeline-device-right-0" "#timeline-device-left-0"]]
          (.doubleClickOn robot (ui/query selector) primary)
          (ui/sync-fx!)
          (is (events/flush!))
          (ui/sync-fx!)
          (is (not-any? folded-card? [0 1]) selector)))
      (testing "Fold all, offered while any is open, then Unfold all"
        (fold-toggled! 1 true)
        (doseq [[text folded?] [["Fold all" true] ["Unfold all" false]]]
          (ui/assert-text! "#timeline-device-fold-all" text)
          (ui/click! robot "#timeline-device-fold-all")
          (ui/wait-for! #(= [folded? folded?] (mapv folded-card? [0 1])))))
      (testing "one card alone has no Fold all"
        (ui/click! robot "#timeline-device-remove-1")
        (ui/wait-for! #(nil? (ui/query "#timeline-device-fold-all")))))))

(deftest an-effect-on-several-clips-is-edited-once-test
  (let [robot (ui/robot)
        fxs (fn [] (mapv #(first (:effects %)) (get-in (state/get-raw-state) (show-path :items))))
        angles (fn [] (mapv #(get-in % [:params :angle]) (fxs)))
        steps (fn [] (events/flush!) (fixtures/undo-depth))]
    (open-timeline!)
    (add-clip-at-zero!)
    (let [ids (mapv :id (get-in (state/get-raw-state) (show-path :items)))]
      (is (= 2 (count ids)))
      (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids ids :mode :replace})
      (ui/wait-for! #(str/starts-with? (ui/node-text "#timeline-device-hint") "No effect is on all 2 clips"))
      (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id (sid) :item-id :rotation :target-item-ids (set ids)})
      (ui/wait-for! #(= ["EFFECTS · 2 clips" "Rotation"] (map ui/node-text ["#timeline-device-title" "#timeline-device-name-0"])))
      (is (every? #(nil? (ui/query %)) ["#timeline-device-automate-0" "#timeline-device-write-0" "#timeline-device-right-0" "#keyframe-enabled"]))
      (testing "a value typed once goes on both, in one step"
        (let [before (steps)
              was (angles)]
          (events/dispatch! {:event/type :chain/set-ui-mode :domain :timeline-items :entity-key (play-key)
                             :effect-instance-id (:id (first (fxs))) :owner-id (first ids) :mode :numeric})
          (ui/fill! robot "#param-angle-field" "90")
          (ui/submit! robot "#param-angle-field")
          (ui/wait-for! #(= [90.0 90.0] (angles)))
          (is (= (inc before) (steps)))
          (events/dispatch! {:event/type :edit/undo})
          (ui/wait-for! #(= was (angles)))))
      (testing "set differently, it keeps its switch and ✕ only"
        (events/write-state! assoc-in (show-path :items 1 :effects 0 :params :angle) 45.0)
        (ui/wait-for! #(ui/visible? "#timeline-device-differs-0"))
        (ui/click! robot "#timeline-device-enabled-0")
        (ui/wait-for! #(= [false false] (mapv :enabled? (fxs))))
        (ui/click! robot "#timeline-device-remove-0")
        (ui/wait-for! #(= [nil nil] (fxs)))
        (is (= "Remove Effect from 2 Clips" (history/undo-label (:history (state/get-raw-state)))))))))

(defn- canvas-width []
  (.getWidth ^javafx.scene.canvas.Canvas (ui/query "#timeline-canvas")))

(defn- detail-height []
  (.getHeight ^javafx.scene.layout.Region (ui/query "#timeline-detail")))

(defn- near? [a b] (< (Math/abs (- (double a) (double b))) 1.0))

(defn- switch-show!
  [col row]
  (new-show-from-cue! col row))

(defn- drag-detail-up!
  [px & opts]
  (apply ui/fire-drag! (ui/query "#resize-timeline-detail") 0 (- px) opts))

(deftest ^:os-specific timeline-detail-height-survives-reopen
  (let [robot (ui/robot)]
    (open-timeline!)
    (ui/wait-for! #(near? 300.0 (detail-height)))
    (let [release! (drag-detail-up! 80 :hold? true)]
      (testing "the drag previews locally and commits nothing yet"
        (ui/wait-for! #(near? 380.0 (detail-height)))
        (is (nil? (ui/panel-size :timeline/detail))))
      (release!))
    (testing "the release commits the height"
      (ui/wait-for! #(some-> (ui/panel-size :timeline/detail) (near? 380.0)))
      (is (near? 380.0 (detail-height))))
    (close-timeline!)
    (reopen-timeline!)
    (ui/wait-for! #(near? 380.0 (detail-height)))
    (is (near? 380.0 (detail-height)) "reopening keeps the height")
    (testing "a real mouse finds the edge: 2 px steps keep it under the pointer"
      (ui/drag-by! robot "#resize-timeline-detail" 300 2 0 -20 {:steps 10})
      (ui/wait-for! #(some-> (ui/panel-size :timeline/detail) (near? 400.0)))
      (is (near? 400.0 (detail-height))))))

(deftest ^:os-specific timeline-cell-switch-keeps-detail-height
  (let [robot (ui/robot)]
    (open-timeline!)
    (ui/wait-for! #(pos? (canvas-width)))
    (let [initial (slider-value)]
      (drag-detail-up! 80)
      (ui/wait-for! #(some-> (ui/panel-size :timeline/detail) (near? 380.0)))
      (ui/click! robot "#timeline-zoom-in")
      (ui/wait-for! #(> (slider-value) initial))
      (switch-show! 1 0)
      (ui/wait-for! #(< (Math/abs (- (slider-value) initial)) 1e-6))
      (dotimes [_ 3] (ui/sync-fx!))
      (is (near? 380.0 (detail-height)) "the panel keeps its height")
      (is (pos? (canvas-width)) "and the lanes are still drawn"))))

(defn- bank-content [kind id category]
  (dd/drag-content :bank-item {:kind kind :id id :category category}))

(defn- items [] (get-in (state/get-raw-state) (show-path :items)))

(defn- tracks [] (get-in (state/get-raw-state) (show-path :tracks)))

(defn- first-leaf-id [] (:id (model/first-leaf-track (tracks))))

(defn- canvas-drop-preview []
  (:drop-preview @(:interaction (.getUserData ^javafx.scene.Node (ui/query "#timeline-canvas")))))

(defn- pseudo-class? [^javafx.scene.Node node pc]
  (.contains (.getPseudoClassStates node) (javafx.css.PseudoClass/getPseudoClass pc)))

(defn- undo-label [] (history/undo-label (:history (state/get-raw-state))))

(defn- open-browser! [robot]
  (when-not (ui/panel-shown? :timeline/browser)
    (ui/click! robot "#timeline-panel-toggle-left"))
  (ui/wait-for! #(ui/visible? "#timeline-browser")))

(deftest ^:os-specific timeline-drag-preset-into-lane
  (let [robot (ui/robot)]
    (open-timeline!)
    (open-browser! robot)
    (ui/wait-for! #(pos? (canvas-width)))
    (let [canvas (ui/query "#timeline-canvas")
          square (bank-content :preset :square :geometric)
          track (first-leaf-id)
          undo-before (fixtures/undo-depth)]
      (testing "hovering shows a ghost where the clip will go"
        (is (:accepted? (ui/fire-drop! canvas square 863 first-track-y :drop? false :exit? false)))
        (is (= {:ghost {:row-id track :start 17.25 :length 4.0}} (canvas-drop-preview))))
      (testing "the drop adds one clip at the snapped beat, as one undo step"
        (ui/focus! robot "#timeline-length")
        (is (:completed? (ui/fire-drop! canvas square 863 first-track-y)))
        (is (canvas-has-keyboard?) "Delete and Ctrl+D reach the new clip")
        (ui/wait-for! #(some (fn [c] (and (= :square (:preset-id c)) (= track (:track-id c)) (= 17.25 (:timeline/start c)))) (items)))
        (let [clip (last (items))]
          (is (= [:square track 17.25] [(:preset-id clip) (:track-id clip) (:timeline/start clip)]))
          (is (= #{(:id clip)} (get-in (state/get-raw-state) (ui-path :selection)))))
        (is (= (inc undo-before) (fixtures/undo-depth)))
        (is (= "Add Clip" (undo-label)))
        (is (nil? (canvas-drop-preview)) "the ghost is gone"))
        (let [after-drop (count (items))]
          (testing "the ruler, foreign text and other drag types are refused"
            (is (not (:accepted? (ui/fire-drop! canvas square 150 20))))
            (is (not (:accepted? (ui/fire-drop! canvas (doto (javafx.scene.input.ClipboardContent.) (.putString "square"))
                                                863 first-track-y))))
            (is (not (:accepted? (ui/fire-drop! canvas (dd/drag-content :grid-cell {:col 0 :row 0}) 863 first-track-y))))
            (ui/sync-fx!)
            (is (= after-drop (count (items)))))
          (testing "a bank click after a drop still adds exactly one clip"
            (let [cursor (get-in (state/get-raw-state) (ui-path :cursor-beat))]
              (click-bank-button! robot "Square")
              (ui/wait-for! #(some (fn [c] (and (= :square (:preset-id c)) (= cursor (:timeline/start c)))) (items)))
              (Thread/sleep 100)
              (ui/sync-fx!)
              (is (= 1 (count (filter #(and (= :square (:preset-id %)) (= cursor (:timeline/start %))) (items)))))))))))

(deftest ^:os-specific timeline-drag-under-the-tracks-makes-a-track-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [id (add-clip-at-zero!)
          n-tracks (count (tracks))
          undo-before (fixtures/undo-depth)
          canvas (ui/query "#timeline-canvas")
          open-y (+ first-track-y 80)
          on-last? (fn [n clip?] (and (= n (count (tracks)))
                                      (some #(and (clip? %) (= (:id (last (tracks))) (:track-id %))) (items))))]
      (testing "a clip dragged there moves to a new track, as one undo step"
        (ui/drag-by! robot "#timeline-canvas" 100 first-track-y 100 80 {:steps 6})
        (ui/wait-for! #(on-last? (inc n-tracks) (fn [c] (= id (:id c)))))
        (is (= 2.0 (clip-start id)))
        (is (= (inc undo-before) (fixtures/undo-depth)))
        (is (= "Move Clip to New Track" (undo-label)))
        (is (= #{(:id (last (tracks)))}
               (get-in (state/get-raw-state) [:list-ui (tracks-list-id) :selected-ids]))))
      (testing "a preset dropped there starts another"
        (let [square (bank-content :preset :square :geometric)
              y (+ open-y 50)]
          (is (:accepted? (ui/fire-drop! canvas square 413 y :drop? false :exit? false)))
          (is (= {:ghost {:new-track? true :start 8.25 :length 4.0}} (canvas-drop-preview)))
          (is (:completed? (ui/fire-drop! canvas square 413 y)))
          (ui/wait-for! #(on-last? (+ 2 n-tracks) (fn [c] (= 8.25 (:timeline/start c)))))
          (is (= (+ 2 undo-before) (fixtures/undo-depth))))))))

(defn- effect-ids [entity] (mapv :effect-id (:effects entity)))

(defn- clip-by-id [id] (some #(when (= id (:id %)) %) (items)))

(deftest ^:os-specific timeline-drag-effect-onto-header-and-chain
  (let [robot (ui/robot)
        scale (bank-content :effect :scale :shape)
        rotation (bank-content :effect :rotation :shape)]
    (open-timeline!)
    (open-browser! robot)
    (ui/wait-for! #(pos? (canvas-width)))
    (let [clip-id (add-clip-at-zero!)]
      (ui/wait-for! #(ui/visible? "#timeline-device-hint"))
      (testing "an empty chain takes a drop, and highlights its hint while hovering"
        (is (:accepted? (ui/fire-drop! (ui/query "#timeline-device-chain") scale 100 60 :drop? false :exit? false)))
        (is (pseudo-class? (ui/query "#timeline-device-hint") "drop-target"))
        (is (:completed? (ui/fire-drop! (ui/query "#timeline-device-chain") scale 100 60)))
        (ui/wait-for! #(= [:scale] (effect-ids (clip-by-id clip-id))))
        (ui/wait-for! #(= "Scale" (ui/node-text "#timeline-device-name-0"))))
      (testing "a drop on the left half of a card inserts before it"
        (let [card (first (ui/query-all ".tl-device"))]
          (is (:accepted? (ui/fire-drop! card rotation 20 20 :drop? false :exit? false)))
          (is (pseudo-class? card "drop-before"))
          (ui/fire-drop! (ui/query "#timeline-device-chain") rotation 5 5 :drop? false)
          (is (not (pseudo-class? card "drop-before")) "leaving the chain clears the line")
          (is (:completed? (ui/fire-drop! card rotation 20 20)))
          (ui/wait-for! #(= [:rotation :scale] (effect-ids (clip-by-id clip-id))))
          (is (= "Add Effect" (undo-label)))))
      (testing "the right half of the last card: after it"
        (ui/wait-for! #(= 2 (count (ui/query-all ".tl-device"))))
        (let [card (last (ui/query-all ".tl-device"))]
          (ui/fire-drop! card scale 300 20 :drop? false :exit? false)
          (is (pseudo-class? card "drop-after"))
          (ui/fire-drop! card scale 300 20 :drop? false))))
    (testing "a header drop puts it on the track and selects the track"
      (let [track (first-leaf-id)
            header (ui/query "#timeline-track-header-1")]
        (is (:accepted? (ui/fire-drop! header scale 100 10 :drop? false :exit? false)))
        (is (pseudo-class? header "drop-target"))
        (is (:completed? (ui/fire-drop! header scale 100 10)))
        (ui/wait-for! #(= [:scale] (effect-ids (model/find-track (tracks) track))))
        (is (not (pseudo-class? header "drop-target")))
        (ui/wait-for! #(= #{track} (get-in (state/get-raw-state) [:list-ui (tracks-list-id) :selected-ids])))
        (is (empty? (get-in (state/get-raw-state) (ui-path :selection))))
        (ui/wait-for! #(= "TRACK PROPERTIES" (ui/node-text "#timeline-inspector-title")))))
    (testing "zone effects don't go on tracks"
      (is (not (:accepted? (ui/fire-drop! (ui/query "#timeline-track-header-1")
                                          (bank-content :effect :reroute :zone) 100 10)))))
    (testing "an effect dropped on a clip in the lanes goes on the clip and selects it"
      (let [fx-count (fn [] (into {} (map (juxt :id #(count (:effects %)))) (items)))
            before (fx-count)]
        (is (:completed? (ui/fire-drop! (ui/query "#timeline-canvas") scale 100 first-track-y)))
        (ui/wait-for! #(= 1 (count (get-in (state/get-raw-state) (ui-path :selection)))))
        (let [id (first (get-in (state/get-raw-state) (ui-path :selection)))]
          (ui/wait-for! #(= (assoc before id (inc (before id))) (fx-count))))))))

(deftest ^:os-specific timeline-real-drag-from-browser
  (if (ui/headless?)
    (log/info "Skipping timeline-real-drag-from-browser: the headless glass platform can't run a real drag-and-drop (windowed only)")
    (let [robot (ui/robot)]
      (open-timeline!)
      (open-browser! robot)
      (ui/wait-for! #(pos? (canvas-width)))
      (let [before (count (items))
            button #(ui/bank-button "Square")]
        (ui/wait-for! #(some? (button)))
        (ui/drag-node-to! robot (button) (ui/query "#timeline-canvas") 863 first-track-y)
        (ui/wait-for! 5000 #(= (inc before) (count (items))))
        (is (= 17.25 (:timeline/start (last (items)))))
        (is (not (.isArmed ^javafx.scene.control.ButtonBase (button))) "the button isn't left armed")
        (testing "a click right after the drag adds exactly one clip"
          (click-bank-button! robot "Square")
          (ui/wait-for! #(= (+ 2 before) (count (items))))
          (Thread/sleep 200)
          (ui/sync-fx!)
          (is (= (+ 2 before) (count (items)))))))))

(defn- hidden-bank
  []
  (doto (javafx.scene.input.ClipboardContent.)
    (.put (key (first (bank-content :effect :scale :shape))) nil)))

(defn- start-bank-drag!
  [button]
  (with-redefs-fn {#'dd/open-dragboard! (fn [_ modes] (ui/test-dragboard {} modes))}
    #(ui/fire-drag-detected! button)))

(deftest ^:os-specific hidden-bank-preview-follows-the-gesture-source-test
  (let [robot (ui/robot)
        hidden (hidden-bank)]
    (open-timeline!)
    (open-browser! robot)
    (ui/wait-for! #(pos? (canvas-width)))
    (let [clip-id (add-clip-at-zero!)]
      (ui/wait-for! #(ui/visible? "#timeline-device-hint"))
      (ui/click! robot "#timeline-browser-cat-effects")
      (ui/wait-for! #(some? (ui/bank-button "Scale")))
      (let [scale (ui/bank-button "Scale")
            scene (ui/on-fx-thread #(.getScene ^javafx.scene.Node scale))
            canvas #(ui/query "#timeline-canvas")
            header #(ui/query "#timeline-track-header-1")
            chain #(ui/query "#timeline-device-chain")
            marked? #(boolean (or (some-> (ui/query "#timeline-device-hint") (pseudo-class? "drop-target"))
                                  (some (fn [card] (or (pseudo-class? card "drop-before") (pseudo-class? card "drop-after")))
                                        (ui/query-all ".tl-device"))))
            over! (fn [target x y] (ui/fire-drop! (target) hidden x y :drop? false :exit? false :gesture-source scale))
            leave! (fn [target x y] (ui/fire-drop! (target) hidden x y :drop? false :gesture-source scale))
            drop! (fn [target x y & opts] (apply ui/fire-drop! (target) hidden x y opts))
            doc #(vector (items) (tracks) (fixtures/undo-depth))
            before (doc)]
        (start-bank-drag! scale)
        (is (fixtures/drag-kept? scene) "the button's drag, kept on its window's scene")
        (testing "over the lanes, the clip under the pointer is marked; leaving clears the mark, not the drag"
          (is (:accepted? (over! canvas 100 first-track-y)))
          (is (= {:highlight-clips #{clip-id}} (canvas-drop-preview)))
          (leave! canvas 100 first-track-y)
          (is (nil? (canvas-drop-preview)))
          (is (fixtures/drag-kept? scene)))
        (testing "over a track header: that header, until the drag leaves it"
          (is (:accepted? (over! header 100 10)))
          (is (pseudo-class? (header) "drop-target"))
          (leave! header 100 10)
          (is (not (pseudo-class? (header) "drop-target"))))
        (testing "over the selected clip's device chain: where it would go; the drop adds once"
          (is (:accepted? (over! chain 100 60)))
          (is (marked?) "the empty chain's hint")
          (is (= before (doc)) "no edit while it hovers")
          (is (:completed? (drop! chain 100 60 :gesture-source scale)))
          (ui/wait-for! #(= [:scale] (effect-ids (clip-by-id clip-id))))
          (is (= (inc (peek before)) (fixtures/undo-depth)) "one undo step")
          (is (not (marked?)) "and no mark left"))
        (testing "the button's done ends its drag, the button unarmed; the next click adds once"
          (ui/fire-drag-done! scale javafx.scene.input.TransferMode/COPY)
          (is (not (fixtures/drag-kept? scene)))
          (is (not (.isArmed ^javafx.scene.control.ButtonBase scale)))
          (click-bank-button! robot "Scale")
          (ui/wait-for! #(= [:scale :scale] (effect-ids (clip-by-id clip-id))))
          (Thread/sleep 100)
          (ui/sync-fx!)
          (is (= [:scale :scale] (effect-ids (clip-by-id clip-id)))))
        (testing "after that, the hidden board has no source: no target offers to take it"
          (let [then (doc)]
            (is (not (:accepted? (drop! canvas 100 first-track-y :gesture-source scale))))
            (is (nil? (canvas-drop-preview)))
            (is (not (:accepted? (drop! header 100 10 :gesture-source scale))))
            (is (not (:accepted? (drop! chain 100 60 :gesture-source scale))))
            (is (= then (doc)))))
        (testing "a readable board needs no source"
          (is (:completed? (ui/fire-drop! (canvas) (bank-content :effect :rotation :shape) 100 first-track-y)))
          (ui/wait-for! #(= [:scale :scale :rotation] (effect-ids (clip-by-id clip-id)))))))))

(deftest ^:os-specific timeline-track-reorder-survives-bank-drop-targets
  (open-timeline!)
  (events/dispatch! {:event/type :timeline/add-track :show-id (sid)})
  (ui/wait-for! #(= 2 (count (tracks))))
  (ui/wait-for! #(some? (ui/query "#timeline-track-header-2")))
  (let [moved (:id (last (tracks)))
        before (vec (tracks))]
    (testing "a bank drop on a header is the header's alone: list-dnd ignores it"
      (let [undo-before (fixtures/undo-depth)]
        (is (:completed? (ui/fire-drop! (ui/query "#timeline-track-header-0")
                                        (bank-content :effect :scale :shape) 100 2)))
        (ui/wait-for! #(= [:scale] (effect-ids (first (tracks)))))
        (is (= (map :id before) (map :id (tracks))) "no reorder")
        (is (= (inc undo-before) (fixtures/undo-depth)))))
    (testing "a list drag (the app's format, MOVE) still reorders the tracks"
      (events/dispatch! {:event/type :list/start-drag :component-id (tracks-list-id)
                         :item-id moved :items-path (show-path :tracks)})
      (ui/wait-for! #(seq (get-in (state/get-raw-state) [:list-ui (tracks-list-id) :dragging-ids])))
      (is (:completed? (ui/fire-drop! (ui/query "#timeline-track-header-0")
                                      (list-dnd/drag-content (tracks-list-id) moved)
                                      100 2 :mode javafx.scene.input.TransferMode/MOVE)))
      (ui/wait-for! #(= moved (:id (first (tracks)))))
      (is (= 2 (count (tracks)))))))

(deftest ^:os-specific track-drop-on-the-column-reorders-the-cell-shown-test
  (let [tracks-of #(get-in (state/get-raw-state) (conj (shows/show-path %) :tracks))
        column #(some-> ^javafx.scene.Node (ui/query "#timeline-track-header-0") .getParent .getParent)]
    (open-timeline!)
    (ui/wait-for! #(some? (column)))
    (let [pane (column)
          first-show (sid)
          first-tracks (tracks-of first-show)
          other (switch-show! 1 0)]
      (events/dispatch! {:event/type :timeline/add-track :show-id other})
      (ui/wait-for! #(= 2 (count (tracks-of other))))
      (is (identical? pane (column)) "the same column shows the other show's tracks")
      (let [[t1 t2] (map :id (tracks-of other))]
        (events/dispatch! {:event/type :list/start-drag :component-id (tracks-list-id other)
                           :item-id t1 :items-path (conj (shows/show-path other) :tracks)})
        (ui/wait-for! #(seq (get-in (state/get-raw-state) [:list-ui (tracks-list-id other) :dragging-ids])))
        (is (:completed? (ui/fire-drop! pane
                                        (list-dnd/drag-content (tracks-list-id other) t1)
                                        20 5 :mode javafx.scene.input.TransferMode/MOVE)))
        (ui/wait-for! #(= [t2 t1] (map :id (tracks-of other))))
        (is (= first-tracks (tracks-of first-show)) "the first show's tracks are as they were")))))

(deftest ^:os-specific a-text-drag-from-another-app-is-refused-by-a-track-header-test
  (open-timeline!)
  (events/dispatch! {:event/type :timeline/add-track :show-id (sid)})
  (ui/wait-for! #(= 2 (count (tracks))))
  (ui/wait-for! #(some? (ui/query "#timeline-track-header-2")))
  (let [before (tracks)
        text (doto (javafx.scene.input.ClipboardContent.) (.putString "a line from a text editor"))
        header (ui/query "#timeline-track-header-2")
        column (some-> ^javafx.scene.Node (ui/query "#timeline-track-header-0") .getParent .getParent)]
    (testing "over a track's header"
      (is (= {:accepted? false :completed? false}
             (ui/fire-drop! header text 100 2 :mode javafx.scene.input.TransferMode/MOVE))))
    (testing "over the column, below the tracks"
      (is (= {:accepted? false :completed? false}
             (ui/fire-drop! column text 20 5 :mode javafx.scene.input.TransferMode/MOVE))))
    (is (events/flush!))
    (is (= before (tracks)) "no track moved")
    (is (empty? (get-in (state/get-raw-state) [:list-ui (tracks-list-id) :dragging-ids])))))

(deftest escape-cancels-a-track-rename-test
  (let [robot (ui/robot)
        track-name #(:name (first (get-in (state/get-raw-state) (show-path :tracks))))]
    (open-timeline!)
    (ui/wait-for! #(some? (ui/query "#timeline-track-header-0")))
    (let [before (track-name)]
      (.doubleClickOn ^org.testfx.api.FxRobotInterface robot ^javafx.scene.Node (ui/query "#timeline-track-header-0")
                      (into-array javafx.scene.input.MouseButton [javafx.scene.input.MouseButton/PRIMARY]))
      (ui/wait-for! #(some? (ui/query "#timeline-track-rename")))
      (ui/type! robot "#timeline-track-rename" "Lead")
      (ui/press! robot javafx.scene.input.KeyCode/BACK_SPACE)
      (ui/wait-for! #(= "Lea" (ui/node-text "#timeline-track-rename")))
      (ui/press! robot javafx.scene.input.KeyCode/DELETE)
      (ui/press! robot javafx.scene.input.KeyCode/ESCAPE)
      (ui/wait-for! #(nil? (ui/query "#timeline-track-rename")))
      (is (events/flush!))
      (is (= before (track-name)) "the blur after Esc commits nothing")
      (ui/wait-for! canvas-has-keyboard?)
      (is (some? (ui/query "#timeline-track-header-0")) "no track deleted"))))

(defn- rename-field-ready?
  [selector]
  (let [^javafx.scene.control.TextField f (ui/query selector)]
    (ui/on-fx-thread #(and (some? f) (.isFocused f) (seq (.getText f)) (= (.getText f) (.getSelectedText f))))))

(deftest a-track-rename-takes-the-focus-and-commits-on-blur-test
  (let [robot (ui/robot)
        track-name #(:name (first (get-in (state/get-raw-state) (show-path :tracks))))]
    (open-timeline!)
    (ui/wait-for! #(some? (ui/query "#timeline-track-header-0")))
    (.doubleClickOn ^org.testfx.api.FxRobotInterface robot ^javafx.scene.Node (ui/query "#timeline-track-header-0")
                    (into-array javafx.scene.input.MouseButton [javafx.scene.input.MouseButton/PRIMARY]))
    (ui/wait-for! #(some? (ui/query "#timeline-track-rename")))
    (testing "the field has the focus, its text all selected"
      (ui/wait-for! #(rename-field-ready? "#timeline-track-rename")))
    (testing "typing replaces the name, and focus moving away commits it"
      (.write robot "Lead")
      (ui/wait-for! #(= "Lead" (ui/node-text "#timeline-track-rename")))
      (let [^javafx.scene.Node canvas (ui/query "#timeline-canvas")]
        (ui/on-fx-thread #(.requestFocus canvas)))
      (ui/wait-for! #(= "Lead" (track-name)))
      (ui/wait-for! #(nil? (ui/query "#timeline-track-rename")))
      (is (= "Rename Track" (:description (peek (get-in (state/get-raw-state) [:history :undo-stack]))))))))

(deftest deleted-show-shows-placeholder-test
  (open-timeline!)
  (is (ui/window-showing? "Timeline Editor - Untitled") "a cue with no name makes an Untitled show")
  (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id (sid) :beat 4.0})
  (ui/wait-for! #(= "2.1.1" (ui/node-text "#timeline-readout")))
  (testing "undoing New Show from Cue takes the show away: the window stays, with a placeholder"
    (is (= "New Show from Cue" (undo-label)))
    (events/dispatch! {:event/type :edit/undo})
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) (show-path))))
    (ui/wait-for! #(ui/visible? "#timeline-show-gone"))
    (is (= "This show is no longer in the library." (ui/node-text "#timeline-show-gone")))
    (ui/wait-for! #(ui/window-showing? "Timeline Editor - (deleted)"))
    (is (nil? (ui/query "#timeline-lanes")) "no editor for a show that isn't there")
    (is (= (sid) (dialog-show)) "the dialog still names the show"))
  (testing "redo brings it back in the same window, at the same cursor"
    (events/dispatch! {:event/type :edit/redo})
    (ui/wait-for! #(some? (get-in (state/get-raw-state) (show-path))))
    (ui/wait-for! #(ui/visible? "#timeline-lanes"))
    (is (nil? (ui/query "#timeline-show-gone")))
    (ui/wait-for! #(ui/window-showing? "Timeline Editor - Untitled"))
    (is (= 4.0 (get-in (state/get-raw-state) (ui-path :cursor-beat))))
    (ui/wait-for! #(= "2.1.1" (ui/node-text "#timeline-readout")))))

(defn- labeled-texts
  [selector]
  (ui/on-fx-thread #(into [] (keep (fn [n] (when (instance? javafx.scene.control.Labeled n)
                                             (.getText ^javafx.scene.control.Labeled n))))
                          (ui/query-all selector))))

(defn- fire-chip-item!
  [selector text]
  (let [^javafx.scene.control.MenuButton chip (ui/query selector)
        items (ui/on-fx-thread #(vec (.getItems chip)))
        text-of (fn [^javafx.scene.control.MenuItem i]
                  (str/trim (str/replace (str (ui/on-fx-thread #(.getText i))) #"^✓ " "")))
        item (some #(when (= text (text-of %)) %) items)]
    (is (some? item) (str "an item " (pr-str text) " in " (mapv text-of items)))
    (when item
      (ui/on-fx-thread #(.fire ^javafx.scene.control.MenuItem item))
      (ui/sync-fx!))))

(deftest footer-target-and-steps-on-a-show-test
  (open-timeline!)
  (events/write-state! #(-> %
                            (assoc-in [:grid :column-targets] {0 :auto/left})
                            (assoc-in [:config :default-target] :graphics)))
  (testing "Target: a show has no column, so Inherit is the show default"
    (ui/wait-for! #(some? (ui/query "#target-chip-cue")))
    (ui/wait-for! #(= "(Graphics)" (ui/node-text "#target-chip-cue")))
    (ui/assert-text! "#target-from-cue" "from the show default"))
  (testing "no Pattern chip: a show's steps are its Target menu's"
    (is (nil? (ui/query "#pattern-chip-cue"))))
  (testing "no trigger mode and no way to the cue chain editor"
    (let [texts (into [] (mapcat #(labeled-texts (str ".dialog-footer " %)))
                      [".label" ".button"])]
      (is (some #{"Close"} texts))
      (is (not-any? #(and % (str/starts-with? % "Trigger")) texts))
      (is (not-any? #{"Open in Cue Chain Editor"} texts))))
  (testing "choosing a Target sets the show's own, as one undo step"
    (fire-chip-item! "#target-chip-cue" "Right")
    (ui/wait-for! #(= :auto/right (get-in (state/get-raw-state) (show-path :target))))
    (ui/wait-for! #(= "Right" (ui/node-text "#target-chip-cue")))
    (is (empty? (ui/query-all "#target-from-cue")) "the show's own: no from")
    (is (= "Change Show Target" (undo-label))))
  (testing "Inherit takes it away again"
    (fire-chip-item! "#target-chip-cue" "Inherit (Graphics · from the show default)")
    (ui/wait-for! #(not (contains? (get-in (state/get-raw-state) (show-path)) :target)))
    (ui/wait-for! #(= "(Graphics)" (ui/node-text "#target-chip-cue"))))
  (testing "Steps… gives the show steps, and opens them in their window"
    (fire-chip-item! "#target-chip-cue" "Steps…")
    (ui/wait-for! #(some? (get-in (state/get-raw-state) (show-path :target-steps))))
    (is (= [:auto/left :auto/right] (get-in (state/get-raw-state) (show-path :target-steps :rows))))
    (is (= "Add Steps" (undo-label)))
    (ui/wait-for! #(ui/window-showing? "Steps — Show \"Untitled\""))
    (ui/wait-for! #(some? (ui/query "#step-grid-body")))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :step-grid-editor})
    (ui/wait-for! #(not (ui/window-showing? "Steps — Show \"Untitled\"")))
    (ui/wait-for! #(= "Steps · 8 · Left Right · 2 a beat" (ui/node-text "#target-chip-cue")))
    (is (empty? (ui/query-all "#target-from-cue")) "steps are the show's own: no from")))

(deftest name-field-renames-the-show-test
  (open-timeline!)
  (events/dispatch! {:event/type :timeline/set-name :show-id (sid) :name "One More Time"})
  (ui/wait-for! #(= "One More Time" (get-in (state/get-raw-state) (show-path :name))))
  (ui/wait-for! #(ui/window-showing? "Timeline Editor - One More Time"))
  (ui/assert-text! ".dialog-name-label" "One More Time")
  (is (every? string? (ui/on-fx-thread #(vec (.getStyleClass (ui/query ".dialog-name-label")))))
      "the dev renderer only accepts strings as style classes")
  (is (= "Rename Show" (undo-label))))

(deftest inspector-chase-refused-snaps-back-test
  (let [robot (ui/robot)
        chase #(get-in (state/get-raw-state) (show-path :timeline/chase))]
    (open-timeline!)
    (testing "an unlocked show: the reason it can't follow"
      (ui/wait-for! #(ui/visible? "#timeline-tc-problem"))
      (is (= "Lock the tempo to follow timecode." (ui/node-text "#timeline-tc-problem")))
      (is (ui/selected? "#timeline-chase-off")))
    (testing "MTC refused: the notice, and Off selected again"
      (ui/click! robot "#timeline-chase-mtc")
      (ui/wait-for! #(some-> (get-in (state/get-raw-state) [:ui :notice :text]) str/lower-case (.contains "needs a bpm")))
      (Thread/sleep 400)
      (ui/wait-for! #(not (ui/selected? "#timeline-chase-mtc")))
      (is (ui/selected? "#timeline-chase-off"))
      (is (nil? (chase)))
      (is (ui/visible? "#timeline-tc-problem")))
    (testing "Off clicked while selected: no edit, it stays selected"
      (ui/click! robot "#timeline-chase-off")
      (ui/wait-for! #(ui/selected? "#timeline-chase-off"))
      (is (nil? (chase))))
    (testing "locked: MTC goes on, the reason goes, and Off turns it off"
      (ui/click! robot "#timeline-tempo-lock")
      (ui/wait-for! #(some? (get-in (state/get-raw-state) (show-path :timeline/tempo-bpm))))
      (ui/wait-for! #(not (ui/visible? "#timeline-tc-problem")))
      (let [steps #(count (get-in (state/get-raw-state) [:history :undo-stack]))
            before (steps)]
        (ui/click! robot "#timeline-chase-mtc")
        (ui/wait-for! #(= :mtc (chase)))
        (ui/wait-for! #(and (ui/selected? "#timeline-chase-mtc") (not (ui/selected? "#timeline-chase-off"))))
        (is (= (inc before) (steps)) "one undo step")
        (ui/click! robot "#timeline-chase-off")
        (ui/wait-for! #(nil? (chase)))
        (ui/wait-for! #(and (ui/selected? "#timeline-chase-off") (not (ui/selected? "#timeline-chase-mtc"))))
        (is (= (+ 2 before) (steps)) "and one more")))
    (testing "CDJ refused (no track): Off selected again"
      (ui/click! robot "#timeline-chase-djlink")
      (Thread/sleep 400)
      (ui/wait-for! #(not (ui/selected? "#timeline-chase-djlink")))
      (is (ui/selected? "#timeline-chase-off"))
      (is (nil? (chase))))))

(deftest inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test
  (let [robot (ui/robot)
        show #(get-in (state/get-raw-state) (show-path %))
        enter! (fn [selector text]
                 (ui/focus! robot selector)
                 (ui/fill! robot selector text)
                 (ui/press! robot javafx.scene.input.KeyCode/TAB))]
    (open-timeline!)
    (testing "the show's length: NaN is put back; a number applies on Tab alone"
      (ui/wait-for! #(some? (ui/query "#timeline-length")))
      (let [shown (ui/node-text "#timeline-length")]
        (enter! "#timeline-length" "NaN")
        (ui/assert-text! "#timeline-length" shown)
        (is (events/flush!))
        (is (nil? (show :timeline/length)))
        (enter! "#timeline-length" "24")
        (ui/wait-for! #(= 24.0 (show :timeline/length)))
        (ui/assert-text! "#timeline-length" "24.00")))
    (testing "Enter, Escape and a click off the box give the timeline the keyboard back"
      (doseq [[how typed leave! length text]
              [["Enter applies it, once" "28" #(ui/press! robot KeyCode/ENTER) 28.0 "28.00"]
               ["Enter puts a refusal back" "NaN" #(ui/press! robot KeyCode/ENTER) 28.0 "28.00"]
               ["Escape puts the old number back" "32" #(ui/press! robot KeyCode/ESCAPE) 28.0 "28.00"]
               ["a click on the toolbar applies it" "36" #(ui/click! robot "#timeline-follow-toggle") 36.0 "36.00"]]
              :let [steps (fixtures/undo-depth)
                    before (show :timeline/length)]]
        (testing how
          (ui/focus! robot "#timeline-length")
          (ui/fill! robot "#timeline-length" typed)
          (leave!)
          (ui/wait-for! canvas-has-keyboard?)
          (ui/wait-for! #(= length (show :timeline/length)))
          (ui/assert-text! "#timeline-length" text)
          (is (events/flush!))
          (is (= (cond-> steps (not= before length) inc) (fixtures/undo-depth)))
          (is (not (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?])))))))
    (testing "the frame rate combo: a pick applies as one undo step"
      (let [steps (fixtures/undo-depth)]
        (ui/select! robot "#timeline-tc-fps" "25")
        (ui/wait-for! #(= 25 (show :timeline/tc-fps)))
        (is (events/flush!))
        (is (= (inc steps) (fixtures/undo-depth)))))))

(defn- add-clip-at-1-1!
  []
  (events/dispatch! {:event/type :timeline/set-snap :enabled? false})
  (let [items-path (show-path :items)]
    (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id (sid) :item-id :square :start 1.1})
    (ui/wait-for! #(when-let [id (first (get-in (state/get-raw-state) (ui-path :selection)))]
                     (some (fn [c] (and (= id (:id c)) (= 1.1 (:timeline/start c))))
                           (get-in (state/get-raw-state) items-path))))
    (let [id (first (get-in (state/get-raw-state) (ui-path :selection)))]
      (is (= 1.1 (clip-start id)))
      id)))

(defn- push-keys! [robot & codes]
  (.push ^org.testfx.api.FxRobot robot
         ^"[Ljavafx.scene.input.KeyCode;" (into-array javafx.scene.input.KeyCode codes))
  (ui/sync-fx!))

(defn- quantize-item
  ^javafx.scene.control.MenuItem [id]
  (let [^javafx.scene.control.MenuButton menu (ui/query "#timeline-quantize-menu")]
    (ui/on-fx-thread #(some (fn [^javafx.scene.control.MenuItem item] (when (= id (.getId item)) item))
                            (.getItems menu)))))

(defn- fire-quantize-item! [id]
  (let [item (quantize-item id)]
    (ui/on-fx-thread #(.fire item))))

(defn- quantize-stage
  ^javafx.stage.Stage []
  (ui/on-fx-thread
   #(some (fn [^javafx.stage.Window w]
            (when (and (instance? javafx.stage.Stage w) (.isShowing w)
                       (= "Quantize Settings" (.getTitle ^javafx.stage.Stage w)))
              w))
          (vec (javafx.stage.Window/getWindows)))))

(defn- quantize-prefs []
  (get-in (state/get-raw-state) [:ui :timeline-prefs :quantize]))

(deftest ^:os-specific shortcut-u-quantizes-the-selection-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [id (add-clip-at-1-1!)]
      (ui/focus! robot "#timeline-canvas")
      (push-keys! robot javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/U)
      (ui/wait-for! #(= 1.0 (clip-start id)))
      (is (= 1.0 (clip-start id)) "the current grid is the snap value, 1/16, though the magnet is off")
      (is (= "Quantize Clip" (:description (peek (get-in (state/get-raw-state) [:history :undo-stack])))))
      (let [canvas (ui/query "#timeline-canvas")]
        (is (ui/on-fx-thread #(keys/claims? (.getFocusOwner (.getScene canvas)) :u))
            "bare U folds/unfolds the selected track")))))

(deftest ^:os-specific shortcut-shift-u-opens-quantize-settings-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (add-clip-at-1-1!)
    (ui/focus! robot "#timeline-canvas")
    (push-keys! robot javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/SHIFT javafx.scene.input.KeyCode/U)
    (ui/wait-for! #(some? (quantize-stage)))
    (is (= javafx.stage.Modality/NONE (ui/on-fx-thread #(.getModality (quantize-stage))))
        "non-modal: the main window and the keyboard's bindings stay live")
    (is (true? (get-in (state/get-raw-state) [:ui :dialogs :quantize-settings :open?])))))

(deftest quantize-settings-dialog-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [id (add-clip-at-1-1!)]
      (fire-quantize-item! "timeline-quantize-settings")
      (ui/wait-for! #(some? (quantize-stage)))
      (ui/select! robot "#quantize-grid" "1.0")
      (ui/wait-for! #(= 1.0 (:grid (quantize-prefs))))
      (ui/check! robot "#quantize-end")
      (ui/wait-for! #(true? (:ends? (quantize-prefs))))
      (ui/slide! robot "#quantize-amount" 0.5)
      (ui/wait-for! #(= 0.5 (:amount (quantize-prefs))))
      (ui/assert-text! "#quantize-amount-value" "50 %")
      (is (true? (:starts? (quantize-prefs))) "Start stays on")
      (testing "Quantize needs Start or End, and a selection"
        (ui/wait-for! #(ui/enabled? "#quantize-apply"))
        (ui/uncheck! robot "#quantize-start")
        (ui/uncheck! robot "#quantize-end")
        (ui/wait-for! #(not (ui/enabled? "#quantize-apply")))
        (ui/check! robot "#quantize-start")
        (ui/wait-for! #(ui/enabled? "#quantize-apply"))
        (ui/check! robot "#quantize-end")
        (ui/wait-for! #(:ends? (quantize-prefs)))
        (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
        (ui/wait-for! #(not (ui/enabled? "#quantize-apply")))
        (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids [id] :mode :replace})
        (ui/wait-for! #(ui/enabled? "#quantize-apply")))
      (ui/click! robot "#quantize-apply")
      (ui/wait-for! #(= 1.05 (clip-start id)))
      (let [clip (some #(when (= id (:id %)) %) (get-in (state/get-raw-state) (show-path :items)))]
        (is (< (Math/abs (- 1.05 (:timeline/start clip))) 1e-9))
        (is (< (Math/abs (- 5.05 (+ (:timeline/start clip) (:timeline/duration clip)))) 1e-9)))
      (ui/wait-for! #(nil? (quantize-stage)))
      (is (false? (get-in (state/get-raw-state) [:ui :dialogs :quantize-settings :open?]))))))

(deftest quantize-menu-needs-a-selection-test
  (open-timeline!)
  (let [id (add-clip-at-1-1!)
        disabled? #(ui/on-fx-thread (fn [] (.isDisable (quantize-item "timeline-quantize"))))]
    (ui/wait-for! #(not (disabled?)))
    (is (false? (disabled?)))
    (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
    (ui/wait-for! disabled?)
    (is (false? (ui/on-fx-thread #(.isDisable (quantize-item "timeline-quantize-settings"))))
        "the settings open with nothing selected")
    (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids [id] :mode :replace})
    (ui/wait-for! #(not (disabled?)))))

(defn- clip-menu
  ^javafx.scene.control.ContextMenu []
  (ui/showing-context-menu "timeline-clip-menu"))

(defn- fire-clip-menu-item! [id]
  (is (some? (ui/fire-menu-item! (clip-menu) {:id id})) (str id " is in the clip menu")))

(defn- close-clip-menu! []
  (when-let [menu (clip-menu)]
    (ui/on-fx-thread #(.hide menu)))
  (ui/wait-for! #(nil? (clip-menu))))

(def ^:private fire-at-canvas! show-editor/fire-at-canvas!)

(defn- selection []
  (get-in (state/get-raw-state) (ui-path :selection)))

(defn- open-transaction []
  (get-in (state/get-raw-state) [:history :transaction]))

(def ^:private right-click
  [javafx.scene.input.MouseButton/SECONDARY false])

(def ^:private control-click
  [javafx.scene.input.MouseButton/PRIMARY true])

(deftest ^:os-specific clip-menu-selects-then-quantizes-test
  (open-timeline!)
  (doseq [[label [button ctrl?]] [["the secondary button" right-click]
                                  ["a Control-held primary press" control-click]]]
    (testing label
      (let [id (add-clip-at-1-1!)]
        (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
        (ui/wait-for! #(empty? (selection)))
        (fire-at-canvas! 150 first-track-y button ctrl? [:press :menu])
        (ui/wait-for! #(some? (clip-menu)))
        (ui/wait-for! #(= #{id} (set (selection))))
        (is (= #{id} (set (selection))) "the clip is selected before the menu is used (B1)")
        (fire-at-canvas! 150 first-track-y button ctrl? [:release])
        (fire-clip-menu-item! "timeline-clip-quantize")
        (ui/wait-for! #(= 1.0 (clip-start id)))
        (is (= 1.0 (clip-start id)))
        (is (= #{id} (set (selection))) "the release after the menu changes nothing")
        (ui/wait-for! #(nil? (open-transaction)))
        (is (nil? (open-transaction)))
        (events/dispatch! {:event/type :timeline/delete-selection :show-id (sid)})
        (ui/wait-for! #(nil? (clip-start id)))))))

(deftest ^:os-specific clip-menu-keeps-the-selection-it-is-in-test
  (open-timeline!)
  (let [a (add-clip-at-1-1!)
        items-path (show-path :items)
        _ (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id (sid) :item-id :square :start 6.0})
        _ (ui/wait-for! #(when-let [id (first (get-in (state/get-raw-state) (ui-path :selection)))]
                           (some (fn [c] (and (= id (:id c)) (= 6.0 (:timeline/start c))))
                                 (get-in (state/get-raw-state) items-path))))
        b (first (get-in (state/get-raw-state) (ui-path :selection)))
        asks (cond-> [right-click]
               (= "Mac OS X" (System/getProperty "os.name")) (conj control-click))]
    (is (= 6.0 (clip-start b)))
    (doseq [[button ctrl?] asks]
      (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids [a b] :mode :replace})
      (ui/wait-for! #(= #{a b} (set (selection))))
      (fire-at-canvas! 400 first-track-y button ctrl? [:press :menu :release])
      (ui/wait-for! #(some? (clip-menu)))
      (is (events/flush!))
      (is (= #{a b} (set (selection))) "a menu in the selection keeps it")
      (ui/wait-for! #(nil? (open-transaction)))
      (is (nil? (open-transaction)))
      (close-clip-menu!))
    (fire-at-canvas! 400 first-track-y (first right-click) false [:press :menu :release])
    (ui/wait-for! #(some? (clip-menu)))
    (fire-clip-menu-item! "timeline-clip-delete")
    (ui/wait-for! #(and (nil? (clip-start a)) (nil? (clip-start b))))
    (is (and (nil? (clip-start a)) (nil? (clip-start b))) "Delete deletes the whole selection")
    (ui/wait-for! #(nil? (open-transaction)))
    (is (nil? (open-transaction)))))

(deftest ruler-menu-inserts-silence-test
  (open-timeline!)
  (let [id (add-clip-at-1-1!)
        was (clip-start id)
        track (some #(when (= id (:id %)) (:track-id %)) (get-in (state/get-raw-state) (show-path :items)))]
    (events/dispatch! {:event/type :timeline/select-time :show-id (sid) :from 0.0 :to 4.0 :lanes [{:track track}]})
    (ui/wait-for! #(= 4.0 (get-in (state/get-raw-state) (ui-path :time-selection :to))))
    (ui/sync-fx!)
    (fire-at-canvas! 150 10 (first right-click) false [:press :menu :release])
    (ui/wait-for! #(some? (ui/showing-context-menu "timeline-time-menu")))
    (is (some? (ui/fire-menu-item! (ui/showing-context-menu "timeline-time-menu") {:id "timeline-time-insert"})))
    (ui/wait-for! #(= (+ 4.0 was) (clip-start id)))
    (is (= (+ 4.0 was) (clip-start id)) "the clip moved by the four beats selected")))

(defn- record-quantization-items
  []
  (let [^javafx.scene.control.Menu menu (quantize-item "timeline-record-quantization")]
    (ui/on-fx-thread #(into {} (map (fn [^javafx.scene.control.MenuItem m] [(.getId m) m])) (.getItems menu)))))

(deftest record-quantization-menu-sets-the-pref-test
  (open-timeline!)
  (let [record #(get-in (state/get-raw-state) [:ui :timeline-prefs :quantize :record])
        selected (fn [] (ui/on-fx-thread
                         #(set (keep (fn [[id ^javafx.scene.control.RadioMenuItem m]] (when (.isSelected m) id))
                                     (record-quantization-items)))))
        fire! (fn [id] (let [^javafx.scene.control.MenuItem m (get (record-quantization-items) id)]
                         (ui/on-fx-thread #(.fire m))))]
    (is (= ["timeline-record-quantization-off" "timeline-record-quantization-1-4" "timeline-record-quantization-1-8"
            "timeline-record-quantization-1-8T" "timeline-record-quantization-1-16" "timeline-record-quantization-1-16T"
            "timeline-record-quantization-1-32"]
           (ui/on-fx-thread #(mapv (fn [^javafx.scene.control.MenuItem m] (.getId m))
                                   (.getItems ^javafx.scene.control.Menu (quantize-item "timeline-record-quantization"))))))
    (is (nil? (record)) "off to begin with")
    (ui/wait-for! #(= #{"timeline-record-quantization-off"} (selected)))
    (fire! "timeline-record-quantization-1-16")
    (ui/wait-for! #(= 0.25 (record)))
    (ui/wait-for! #(= #{"timeline-record-quantization-1-16"} (selected)))
    (fire! "timeline-record-quantization-1-8T")
    (ui/wait-for! #(< (Math/abs (- (/ 1.0 3) (double (or (record) 0.0)))) 1e-9))
    (fire! "timeline-record-quantization-off")
    (ui/wait-for! #(nil? (record)))
    (ui/wait-for! #(= #{"timeline-record-quantization-off"} (selected)))
    (is (= :current (get-in (state/get-raw-state) [:ui :timeline-prefs :quantize :grid])) "Quantize's own grid stays")))

(defn- ilda-clip [] (first (filter #(= :ilda (:preset-id %)) (items))))

(deftest ilda-timeline-import-test
  (let [path (.getAbsolutePath (java.io.File. "test-resources/ilda-files/GHOST.ild"))
        robot (ui/robot)]
    (with-redefs [events/effects (merge events/effects
                                        {:fx/show-file-chooser (fn [opts dispatch]
                                                                 (dispatch (assoc (:on-result opts) :file-path path)))})]
      (app/start-test!))
    (ui/sync-fx!)
    (open-timeline!)
    (events/dispatch! {:event/type :ui/show-panel :panel :timeline/preset})
    (open-browser! robot)
    (ui/click! robot "#timeline-browser-cat-ilda")
    (ui/click! robot "#ilda-import")
    (testing "the file is a clip on the insert track, one play of it long"
      (is (ui/wait-for! #(some? (ilda-clip))))
      (let [state (state/get-raw-state)
            bpm (playback/cue-bpm (shows/show-at state (sid)) (ex/bpm state))
            clip (ilda-clip)]
        (is (= "GHOST.ild" (get-in clip [:params :file :name])))
        (is (< (Math/abs (- (* (/ 916.0 30.0) (/ (double bpm) 60.0)) (double (:timeline/duration clip)))) 1.0e-6))))
    (testing "the clip inspector edits its timing, as one undo step"
      (ui/assert-text! "#ilda-file-label" "GHOST.ild · 916 frames")
      (ui/on-fx-thread #(.setValue ^javafx.scene.control.ComboBox (ui/query "#param-timing-choice") :beats))
      (is (ui/wait-for! #(= :beats (get-in (ilda-clip) [:params :timing]))))
      (is (= "Edit Clip" (undo-label)))
      (events/dispatch! {:event/type :edit/undo})
      (is (ui/wait-for! #(= :fps (get-in (ilda-clip) [:params :timing])))))
    (testing "the show's file is a button of the bank now, and a drag source"
      (ui/wait-for! #(some? (ui/bank-button "GHOST.ild")))
      (is (some? (.getOnDragDetected ^javafx.scene.Node (ui/bank-button "GHOST.ild")))))))

(defn- text-clip [] (first (filter #(= :text (:preset-id %)) (items))))

(deftest text-clip-edit-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (open-browser! robot)
    (ui/click! robot "#timeline-browser-cat-text")
    (click-bank-button! robot "Text")
    (testing "the Text tab adds a Text clip, its settings folded under its Start"
      (is (ui/wait-for! #(some? (text-clip))))
      (ui/assert-visible! "#timeline-clip-start")
      (ui/assert-text! "#timeline-preset-fold" "Text settings")
      (is (nil? (ui/query "#param-text-text"))))
    (testing "the fold opens them and leaves the keyboard on the lanes"
      (ui/focus! robot "#timeline-canvas")
      (ui/click! robot "#timeline-preset-fold")
      (ui/assert-text! "#param-text-text" "LASER")
      (is (canvas-has-keyboard?)))
    (testing "typed text and Enter set it, as one undo step, and the clip is named by it"
      (ui/type! robot "#param-text-text" "DROP")
      (.push robot ^"[Ljavafx.scene.input.KeyCode;" (into-array javafx.scene.input.KeyCode [javafx.scene.input.KeyCode/ENTER]))
      (is (ui/wait-for! #(= "DROP" (get-in (text-clip) [:params :text]))))
      (is (= "Edit Clip" (undo-label)))
      (is (ui/wait-for! #(some #{"“DROP”"} (map (fn [l] (.getText ^javafx.scene.control.Labeled l)) (ui/query-all ".tl-inspector-name"))))
          "the inspector names the clip by it")
      (events/dispatch! {:event/type :edit/undo})
      (is (ui/wait-for! #(= "LASER" (get-in (text-clip) [:params :text])))))
    (testing "and shuts them"
      (ui/click! robot "#timeline-preset-fold")
      (is (ui/wait-for! #(nil? (ui/query "#param-text-text"))))
      (ui/assert-visible! "#timeline-clip-start"))))

(deftest recolour-several-clips-test
  (let [robot (ui/robot)
        picker (fn ^javafx.scene.control.ColorPicker [] (ui/query "#timeline-clips-color"))
        shown #(ui/on-fx-thread (fn [] (.getValue ^javafx.scene.control.ColorPicker (picker))))
        mixed? #(let [^javafx.scene.paint.Color c (shown)]
                  (and (.isOpaque c) (not-any? #{c} [javafx.scene.paint.Color/RED javafx.scene.paint.Color/BLUE
                                                     javafx.scene.paint.Color/BLACK javafx.scene.paint.Color/WHITE])))
        clips #(filterv (comp #{:square} :preset-id) (items))
        colours #(mapv (comp (juxt :red :green :blue) :params) (clips))
        red [1.0 0.0 0.0]
        blue [0.0 0.0 1.0]]
    (open-timeline!)
    (doseq [colour [red blue]]
      (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id (sid) :item-id :square
                         :params (assoc (zipmap [:red :green :blue] colour) :size (if (= red colour) 0.3 0.6))}))
    (ui/wait-for! #(= [red blue] (colours)))
    (events/dispatch! {:event/type :ui/show-panel :panel :timeline/preset})
    (events/dispatch! {:event/type :timeline/select-items :show-id (sid) :ids (mapv :id (clips))})
    (testing "two clips that differ say so"
      (is (ui/wait-for! #(some? (picker))))
      (is (mixed?) "no palette colour, and opaque, so Custom Color shows what it mixes")
      (ui/assert-text! "#param-size-field" "Mixed"))
    (testing "the first one's own colour, picked, reaches both in one undo step"
      (ui/on-fx-thread #(ui/pick-color! (picker) javafx.scene.paint.Color/RED))
      (is (ui/wait-for! #(= [red red] (colours))))
      (is (= "Edit 2 Clips" (undo-label)))
      (is (ui/wait-for! #(= javafx.scene.paint.Color/RED (shown))))
      (events/dispatch! {:event/type :edit/undo})
      (is (ui/wait-for! #(= [red blue] (colours))))
      (is (ui/wait-for! mixed?))
      (is (events/flush!))
      (is (= [red blue] (colours)) "showing it as mixed again sends nothing"))
    (testing "a typed setting too"
      (ui/scroll-into-view! "#param-size-field")
      (ui/type! robot "#param-size-field" "0.45")
      (ui/press! robot KeyCode/ENTER)
      (is (ui/wait-for! #(= [0.45 0.45] (mapv (comp :size :params) (clips)))))
      (ui/assert-text! "#param-size-field" "0.45"))))

(deftest track-list-opens-its-clips-test
  (let [robot (ui/robot)
        selection #(get-in (state/get-raw-state) (ui-path :selection))
        track-id (fn [] (:id (model/first-leaf-track (get-in (state/get-raw-state) (show-path :tracks)))))]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id (sid) :item-id :square :track-id (track-id) :start 200.0})
    (ui/wait-for! #(seq (selection)))
    (let [far (first (selection))
          row (str "#timeline-content-" far)
          shown-from #(ui/on-fx-thread (fn [] (.getValue ^javafx.scene.control.ScrollBar (ui/query "#timeline-hscroll"))))
          list-title (fn [] (ui/node-text "#timeline-contents-title"))]
      (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
      (events/dispatch! {:event/type :timeline/select-track :show-id (sid) :track-id (track-id)})
      (is (ui/wait-for! #(some? (ui/query row))) "the track lists its clips")
      (ui/focus! robot "#timeline-canvas")
      (is (zero? (double (shown-from))))
      (let [undos (fixtures/undo-depth)
            listed (list-title)]
        (ui/scroll-into-view! row)
        (ui/click! robot row)
        (testing "a click selects the clip and scrolls to it, the keyboard still the lanes'"
          (is (ui/wait-for! #(= #{far} (selection))))
          (ui/assert-visible! "#timeline-clip-start")
          (is (ui/wait-for! #(< 150.0 (double (shown-from)) 200.0)))
          (is (canvas-has-keyboard?))
          (is (events/flush!))
          (is (= undos (fixtures/undo-depth)) "nothing to undo"))
        (testing "Escape is back at the list"
          (ui/press! robot KeyCode/ESCAPE)
          (is (ui/wait-for! #(= listed (list-title))))
          (is (empty? (selection))))))))

(deftest grid-cue-lists-its-presets-test
  (let [robot (ui/robot)
        inner (fn [] (first (:items (first (filter #(= :group (:type %)) (items))))))
        cue-id (first (keys (get-in (state/get-raw-state) [:chains :cue-chains])))]
    (open-timeline!)
    (events/dispatch! {:event/type :timeline/add-grid-cue-to-track :show-id (sid) :item-id cue-id
                       :track-id (:id (model/first-leaf-track (get-in (state/get-raw-state) (show-path :tracks))))})
    (ui/wait-for! #(some? (inner)))
    (let [row (str "#timeline-content-" (:id (inner)))]
      (is (ui/wait-for! #(some? (ui/query row))))
      (is (nil? (ui/query "#timeline-inspector .param-section, #param-color-picker")) "shut")
      (ui/scroll-into-view! row)
      (ui/click! robot row)
      (is (ui/wait-for! #(some? (ui/query "#param-color-picker"))) "its settings open under it")
      (ui/on-fx-thread #(ui/pick-color! (ui/query "#param-color-picker") javafx.scene.paint.Color/RED))
      (is (ui/wait-for! #(= [1.0 0.0 0.0] ((juxt :red :green :blue) (:params (inner))))))
      (ui/click! robot row)
      (is (ui/wait-for! #(nil? (ui/query "#param-color-picker"))) "a second click shuts them"))))

(deftest split-at-the-clicked-point-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [{:keys [id] start :timeline/start length :timeline/duration} (first (items))
          end (+ (double start) (double length))
          before (count (items))
          at (+ (double start) 1.5)
          body-y (+ first-track-y 20)]
      (ui/drag-by! robot "#timeline-canvas" (* roomy-zoom at) body-y 0 0)
      (ui/wait-for! #(= at (get-in (state/get-raw-state) (ui-path :cursor-beat))))
      (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/E)
      (ui/wait-for! #(= (inc before) (count (items))))
      (is (= #{[start at] [at end]}
             (into #{} (comp (filter #(or (= id (:id %)) (= at (:timeline/start %))))
                             (map (juxt :timeline/start model/clip-end)))
                   (items)))
          "cut where the click was"))))

(deftest copy-paste-clip-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [c0 (first (items))
          t1 (:track-id c0)
          paste-at (+ (double (:timeline/start c0)) (double (:timeline/duration c0)) 4.0)
          before (count (items))]
      (events/dispatch! {:event/type :timeline/select-time :show-id (sid)
                         :from (:timeline/start c0) :to (+ (:timeline/start c0) (:timeline/duration c0))
                         :lanes [{:track t1 :take nil}]})
      (ui/wait-for! #(some? (get-in (state/get-raw-state) [:ui :timeline-editor (sid) :time-selection])))
      (ui/focus! robot "#timeline-canvas")
      (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/C)
      (ui/wait-for! #(some? (get-in (state/get-raw-state) [:ui :clipboard])))
      (events/dispatch! {:event/type :timeline/clear-selection :show-id (sid)})
      (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id (sid) :beat paste-at})
      (ui/wait-for! #(= paste-at (get-in (state/get-raw-state) [:ui :timeline-editor (sid) :cursor-beat])))
      (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/V)
      (ui/wait-for! #(= (inc before) (count (items)))))))

(deftest save-from-the-editor-window-test
  (let [robot (ui/robot)
        saved (atom false)]
    (with-redefs [events/effects (assoc events/effects :fx/show-file-chooser (fn [_ _] (reset! saved true)))]
      (app/start-test!)
      (ui/sync-fx!)
      (open-timeline!)
      (ui/focus! robot "#timeline-canvas")
      (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/S)
      (is (ui/wait-for! #(true? @saved))))))

(deftest browser-opens-with-its-key-and-drags-test
  (let [robot (ui/robot)]
    (open-timeline!)
    (let [initially (ui/panel-shown? :timeline/browser)]
      (ui/focus! robot "#timeline-canvas")
      (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/ALT javafx.scene.input.KeyCode/B)
      (ui/wait-for! #(= (not initially) (ui/panel-shown? :timeline/browser)))
      (when initially
        (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/ALT javafx.scene.input.KeyCode/B)
        (ui/wait-for! #(true? (ui/panel-shown? :timeline/browser))))
      (ui/wait-for! #(some? (ui/query "#timeline-browser-search")))
      (ui/wait-for! #(some? (ui/bank-button "Circle")))
      (ui/wait-for! #(pos? (canvas-width)))
      (let [circle (ui/bank-button "Circle")
            added #(clip-by-id (first (get-in (state/get-raw-state) (ui-path :selection))))]
        (start-bank-drag! circle)
        (is (:completed? (ui/fire-drop! (ui/query "#timeline-canvas") (bank-content :preset :circle :geometric) 863 first-track-y
                                        :gesture-source circle)))
        (ui/wait-for! #(= 17.25 (:timeline/start (added))))
        (is (= :circle (:preset-id (added))) "dropped where the pointer was")
        (ui/fire-drag-done! circle javafx.scene.input.TransferMode/COPY))
      (doseq [code [KeyCode/ENTER KeyCode/ESCAPE]]
        (ui/fill! robot "#timeline-browser-search" "circ")
        (ui/press! robot code)
        (ui/wait-for! canvas-has-keyboard?)
        (is (= "circ" (ui/node-text "#timeline-browser-search")) (str code " leaves the search box and its text"))))))

(deftest browser-plays-without-adding-test
  (let [robot (ui/robot)
        playing #(get-in (state/get-raw-state) [:ui :browser :playing :name])]
    (open-timeline!)
    (open-browser! robot)
    (ui/click! robot "#timeline-browser-cat-presets")
    (let [before (items)
          circle "#timeline-browser-item-preset-circle"]
      (testing "a click selects, and adds nothing"
        (ui/click! robot circle)
        (ui/wait-for! #(ui/has-style-class? circle "tl-browser-item-selected"))
        (is (= before (items))))
      (testing "Shift+Enter plays it on screen, down and Shift+Enter the next, Esc stops"
        (ui/press! robot KeyCode/SHIFT KeyCode/ENTER)
        (ui/wait-for! #(= "Circle" (playing)))
        (ui/wait-for! #(ui/visible? "#timeline-browser-player"))
        (ui/press! robot KeyCode/DOWN)
        (ui/press! robot KeyCode/SHIFT KeyCode/ENTER)
        (ui/wait-for! #(and (playing) (not= "Circle" (playing))))
        (ui/press! robot KeyCode/ESCAPE)
        (ui/wait-for! #(nil? (playing)))
        (is (= before (items))))
      (testing "Enter adds it"
        (ui/press! robot KeyCode/ENTER)
        (ui/wait-for! #(= (inc (count before)) (count (items)))))
      (testing "closing the editor stops what plays"
        (ui/press! robot KeyCode/SHIFT KeyCode/ENTER)
        (ui/wait-for! playing)
        (events/dispatch! {:event/type :ui/close-dialog :dialog-id :timeline-cue-editor})
        (ui/wait-for! #(nil? (playing)))))))
