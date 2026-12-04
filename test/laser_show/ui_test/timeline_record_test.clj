(ns laser-show.ui-test.timeline-record-test
  "Record in the timeline editor (performance recording PR-R, 02-record.md
   §8 R1.5): Add performance tracks, Arm, Record and its count-in, a pass
   written as a take, ● REC on the Perform tab, learning Record's control,
   the mark on a recorded clip that now reaches the audience, F9, and
   Capture (R2): its button and learning its control."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.subs :as subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control MenuButton MenuItem]
           [javafx.scene.input KeyCode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- tr-state [] (state/get-raw-state))

(defn- tr-open!
  "A new show copied from the starter cue at [0 0], its editor open: its id."
  []
  (let [id (show-editor/new-show-from-cue! 0 0)]
    (ui/wait-for! show-editor/editor-shown?)
    (ui/assert-visible! "#timeline-lanes")
    id))

(defn- tr-fire-record-item! [id]
  (let [^MenuButton menu (ui/query "#timeline-record-menu")
        ^MenuItem item (ui/on-fx-thread #(some (fn [^MenuItem i] (when (= id (.getId i)) i)) (.getItems menu)))]
    (is (some? item) id)
    (ui/on-fx-thread #(.fire item))))

(defn- tr-add-tracks! [show-id]
  (tr-fire-record-item! "timeline-record-add-tracks")
  (ui/wait-for! #(= 5 (count (get-in (tr-state) [:recording :armed show-id])))))

(defn- tr-track [show-id name]
  (some #(when (= name (:name %)) %)
        (tree-seq #(= :group (:type %)) :items {:type :group :items (get-in (tr-state) (conj (shows/show-path show-id) :tracks))})))

(deftest record-button-records-a-pass-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (ui/assert-disabled! "#timeline-record")
    (tr-add-tracks! show-id)
    (events/dispatch! {:event/type :recording/set-option :key :count-in :value 0})
    (fixtures/with-clock
      (fn [_]
        (ui/wait-for! #(ui/enabled? "#timeline-record"))
        (ui/click! robot "#timeline-record")
        (ui/wait-for! #(some? (get-in (tr-state) [:recording :session])))
        (ui/wait-for! 8000 #(some? (:current (:recording (show-time/latest)))))
        (events/dispatch! {:event/type :vibe/press :role :hit :src :pad})
        (ui/wait-for! #(some (comp #{:press} :kind) (get-in (tr-state) [:recording :log])))
        (Thread/sleep 300)
        (events/dispatch! {:event/type :vibe/release :role :hit :src :pad})
        (Thread/sleep 300)
        (ui/click! robot "#timeline-record")
        (ui/wait-for! 8000 #(nil? (get-in (tr-state) [:recording :session])))))
    (let [hit (tr-track show-id "HIT")
          items (get-in (tr-state) (conj (shows/show-path show-id) :items))]
      (is (= ["Take 1"] (mapv :name (:takes hit))))
      (is (some #(and (= (:id hit) (:track-id %)) (= :press (:type %)) (nil? (:take-id %))) items) "the press, copied to the main lane")
      (is (some #(and (= (:id hit) (:track-id %)) (= :group (:type %)) (:take-id %)) items) "the HIT's cue as a voice clip")
      (is (= "Record Take 1" (:description (peek (get-in (tr-state) [:history :undo-stack]))))))))

(deftest arm-needs-an-input-test
  (let [robot (ui/robot)
        show-id (tr-open!)
        arms (fn [] (ui/query-all ".tl-arm"))
        steps #(count (get-in (tr-state) [:history :undo-stack]))]
    (ui/wait-for! #(seq (arms)))
    (is (every? #(.isDisabled ^javafx.scene.Node %) (arms)) "no track records anything yet: Arm is disabled")
    (tr-add-tracks! show-id)
    (let [n (steps)]
    (ui/wait-for! #(some (fn [^javafx.scene.Node n] (not (.isDisabled n))) (arms)))
    (let [arm (first (remove #(.isDisabled ^javafx.scene.Node %) (arms)))
          before (get-in (tr-state) [:recording :armed show-id])]
      (ui/click-node! robot arm)
      (ui/wait-for! #(= (dec (count before)) (count (get-in (tr-state) [:recording :armed show-id]))))
      (is (= n (steps)) "Arm is no undo step")))
    (events/dispatch! {:event/type :recording/toggle :show-id show-id})
    (ui/wait-for! #(some? (get-in (tr-state) [:recording :session])))
    (ui/wait-for! #(every? (fn [^javafx.scene.Node a] (.isDisabled a)) (arms)))
    (is (every? #(.isDisabled ^javafx.scene.Node %) (arms)) "while a session records the show, every Arm is disabled")))

(defn- tr-row-index
  "The header row index of the track named name."
  [show-id name]
  (let [show (get-in (tr-state) (shows/show-path show-id))]
    (first (keep-indexed (fn [i r] (when (= name (get-in r [:track :name])) i)) (layout/rows (:tracks show) (:items show))))))

(deftest records-menu-sets-the-input-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        idx (tr-row-index show-id "HIT")
        ^javafx.scene.control.Labeled header (ui/query (str "#timeline-track-header-" idx))
        item-id (str "timeline-track-records-" idx "-accent")
        find-item #(ui/on-fx-thread
                    (fn [] (some (fn [^MenuItem i] (when (= item-id (.getId i)) i))
                                 (mapcat (fn [^MenuItem m] (when (instance? javafx.scene.control.Menu m) (.getItems ^javafx.scene.control.Menu m)))
                                         (.getItems (.getContextMenu header))))))]
    (ui/wait-for! #(some? (find-item)))
    (ui/on-fx-thread #(.fire ^MenuItem (find-item)))
    (ui/wait-for! #(= #{:hit :accent} (get-in (tr-track show-id "HIT") [:record :input])))
    (is (= "Set Track Input" (:description (peek (get-in (tr-state) [:history :undo-stack])))))))

(deftest count-in-readout-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (tr-add-tracks! show-id)
    (events/dispatch! {:event/type :recording/set-option :key :count-in :value 4})
    (show-time/set-clock-running! true)
    (try
     (fixtures/with-clock
      (fn [_]
        (ui/wait-for! #(ui/enabled? "#timeline-record"))
        (ui/click! robot "#timeline-record")
        (ui/wait-for! #(= :count-in (:state (:recording (show-time/latest)))))
        (ui/wait-for! #(str/starts-with? (str (ui/node-text "#timeline-readout")) "-"))
        (is (ui/has-style-class? "#timeline-record" "tl-record-count-in"))
        (ui/click! robot "#timeline-record")
        (ui/wait-for! 8000 #(nil? (get-in (tr-state) [:recording :session])))
        (is (nil? (get-in (tr-state) [:playback :active-cues (shows/play-key show-id)])) "cancelled: nothing starts at G")))
     (finally (show-time/set-clock-running! false)))))

(deftest perform-tab-shows-rec-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (tr-add-tracks! show-id)
    (events/dispatch! {:event/type :recording/set-option :key :count-in :value 0})
    (events/dispatch! {:event/type :recording/toggle :show-id show-id})
    (ui/wait-for! #(some? (get-in (tr-state) [:recording :session])))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :timeline-cue-editor})
    (ui/wait-for! #(not (show-editor/editor-shown?)))
    (ui/click! robot "#perform-tab")
    (ui/wait-for! #(= :perform (get-in (tr-state) [:ui :active-tab])))
    (ui/wait-for! #(and (ui/visible? "#vibe-rec") (str/includes? (str (ui/node-text "#vibe-rec")) "REC")))
    (is (str/includes? (ui/node-text "#vibe-rec") (shows/title (get-in (tr-state) (shows/show-path show-id)))))))

(deftest learn-record-control-test
  (let [show-id (tr-open!)]
    (is (some? show-id))
    (tr-fire-record-item! "timeline-record-learn")
    (ui/wait-for! #(= {:type :record} (get-in (tr-state) [:ui :input-learn :active :target-action])))
    (let [^MenuButton menu (ui/query "#timeline-record-menu")]
      (is (ui/on-fx-thread #(some (fn [^MenuItem i] (and (= "timeline-record-clear" (.getId i)) (.isDisable i))) (.getItems menu)))
          "nothing learned yet: nothing to clear"))))

(deftest audience-mark-test
  (let [show-id (tr-open!)
        track (:id (first (filter model/leaf-track? (tree-seq #(= :group (:type %)) :items
                                                             {:type :group :items (get-in (tr-state) (conj (shows/show-path show-id) :tracks))}))))
        clip {:id #uuid "00000000-0000-4000-8000-00000000c10d" :type :group :enabled? true :name "Shapes · Cue 1.1"
              :target :crowd :track-id track :timeline/start 0.0 :timeline/duration 2.0
              :items [{:id #uuid "00000000-0000-4000-8000-00000000c10e" :type :preset :preset-id :circle :enabled? true}]
              :recorded {:role :hit :voice :hit :cell [0 0] :vibe :vibe-1 :session :s :pass 1 :allow-audience? false}}]
    (events/write-state! update-in (conj (shows/show-path show-id) :items) conj clip)
    (let [ids #(subs/audience-clip-ids (tr-state) (get-in (tr-state) (conj (shows/show-path show-id) :items)))
          canvas-ids #(ui/on-fx-thread
                       (fn [] (get-in (.get (.getProperties ^javafx.scene.Node (ui/query "#timeline-canvas"))
                                            :laser-show.views.components.visual-editors.canvas-interaction/props)
                                      [:value :audience-ids])))]
      (ui/wait-for! #(contains? (canvas-ids) (:id clip)))
      (is (= #{(:id clip)} (ids) (canvas-ids))
          "a recorded clip whose vibe kept to the lasers but whose target now reaches the crowd is marked (Q-R9), on the lanes canvas"))))

(deftest ^:os-specific f9-records-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (tr-add-tracks! show-id)
    (ui/focus! robot "#timeline-canvas")
    (.push ^org.testfx.api.FxRobot robot ^"[Ljavafx.scene.input.KeyCode;" (into-array KeyCode [KeyCode/F9]))
    (ui/sync-fx!)
    (ui/wait-for! #(= show-id (get-in (tr-state) [:recording :session :show-id])))))

(deftest capture-button-keeps-what-was-played-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (ui/assert-disabled! "#timeline-record-capture")
    (tr-add-tracks! show-id)
    (fixtures/with-clock
      (fn [_]
        (ui/wait-for! #(ui/enabled? "#timeline-record-capture"))
        (events/dispatch! {:event/type :vibe/press :role :hit :src :pad})
        (Thread/sleep 200)
        (events/dispatch! {:event/type :vibe/release :role :hit :src :pad})
        (ui/wait-for! #(let [log (get-in (tr-state) [:recording :log])]
                         (and (seq log) (every? (fn [e] (contains? (get-in @show-time/!runtime [:capture :stamps]) (:seq e))) log))))
        (ui/click! robot "#timeline-record-capture")
        (ui/wait-for! #(seq (:takes (tr-track show-id "HIT"))))))
    (let [hit (tr-track show-id "HIT")
          items (get-in (tr-state) (conj (shows/show-path show-id) :items))]
      (is (= ["Capture"] (mapv :name (:takes hit))))
      (is (some #(and (= (:id hit) (:track-id %)) (= :press (:type %)) (nil? (:take-id %))) items) "the press, on the main lane")
      (is (nil? (get-in (tr-state) [:playback :active-cues [:show show-id]])) "the show wasn't started")
      (is (nil? (get-in (tr-state) [:recording :session])) "no session")
      (is (= "Capture" (:description (peek (get-in (tr-state) [:history :undo-stack]))))))))

(deftest learn-capture-control-test
  (tr-open!)
  (tr-fire-record-item! "timeline-record-capture-learn")
  (ui/wait-for! #(= {:type :capture} (get-in (tr-state) [:ui :input-learn :active :target-action])))
  (let [^MenuButton menu (ui/query "#timeline-record-menu")]
    (is (ui/on-fx-thread #(some (fn [^MenuItem i] (and (= "timeline-record-capture-clear" (.getId i)) (.isDisable i))) (.getItems menu)))
        "nothing learned yet: nothing to clear")))
