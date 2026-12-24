(ns laser-show.ui-test.rig-strip-test
  "The rig strip on the Projectors tab: a card
   per output in rig order, its On box, reordering by drag and drop, by ◀ ▶
   and by Alt+← / Alt+→, the group rows under the cards and the audience
   offer in the inspector."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.projector :as projector-handlers]
            [laser-show.idn.hello :as hello]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control ComboBox Slider TextField]
           [javafx.scene.input ClipboardContent KeyCode KeyEvent TransferMode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- device
  [address unit-id & service-ids]
  {:address address :host-name "DAC" :unit-id unit-id :port 7255 :status {} :protocol-version {:major 1 :minor 0}
   :services (mapv (fn [s] {:service-id s :name (str "Head " s)}) service-ids) :relays []})

(defn- with-lasers!
  []
  (events/write-state! assoc :projectors
                       (into {} (for [[id n] [[:a 1] [:b 2] [:c 3]]]
                                  [id {:name (str "Laser " (str/upper-case (name id))) :host (str "10.0.0." n) :port 7255
                                       :service-id 1 :enabled? true :zone-groups [] :exclude-from-all? false
                                       :output-config {:color-bit-depth 8 :xy-bit-depth 16}}]))))

(defn- sbd-turn-on-anyway!
  [robot title]
  (ui/wait-for! #(some #{title} (ui/window-titles)))
  (ui/click! robot "#confirm-ok"))

(defn- shown-order
  []
  (->> (ui/query-all ".rig-card")
       (map (fn [^Node n] [(first (ui/scene-bounds n)) (str/replace-first (ui/on-fx-thread #(.getId n)) "rig-card-" "")]))
       (sort-by first)
       (mapv (comp keyword second))))

(defn- order [] (get-in (state/get-raw-state) [:rig :order]))

(defn- key-press!
  [code & {:keys [alt?]}]
  (let [strip (ui/query "#rig-strip")]
    (ui/on-fx-thread #(Event/fireEvent strip (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false false (boolean alt?) false)))
    (ui/sync-fx!)))

(defn- shown
  [selector]
  (when-let [node (ui/query selector)]
    (ui/on-fx-thread #(condp instance? node
                        ComboBox (.getValue ^ComboBox node)
                        Slider (.getValue ^Slider node)
                        TextField (.getText ^TextField node)))))

(deftest ^:os-specific scan-shows-a-card-per-output-in-ip-order-test
  (let [robot (ui/robot)]
    (events/dispatch! {:event/type :projectors/scan-complete
                       :devices [(device "10.0.0.10" "AA" 1) (device "10.0.0.9" "BB" 1 2) (device "10.0.0.2" "CC" 1)]})
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= [:projector-10-0-0-2-1 :projector-10-0-0-9-1 :projector-10-0-0-9-2 :projector-10-0-0-10-1]
                      (shown-order)))
    (ui/assert-text! "#rig-card-number-projector-10-0-0-2-1" "–")
    (ui/assert-text! "#rig-header-count" "Tick On on a card to send it output.")
    (is (nil? (ui/query "#discovered-device-10-0-0-9")) "no device list any more: every output is a card")))

(deftest card-on-box-enables-the-output-test
  (let [robot (ui/robot)
        enabled? #(get-in (state/get-raw-state) [:projectors % :enabled?])]
    (events/dispatch! {:event/type :projectors/scan-complete :devices [(device "10.0.0.5" "AA" 1 2)]})
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#rig-card-enable-projector-10-0-0-5-1")))
    (is (false? (enabled? :projector-10-0-0-5-1)) "a found output starts off")
    (ui/check! robot "#rig-card-enable-projector-10-0-0-5-1")
    (sbd-turn-on-anyway! robot "Turn on Head 1?")
    (ui/wait-for! #(true? (enabled? :projector-10-0-0-5-1)))
    (ui/assert-text! "#rig-card-number-projector-10-0-0-5-1" "1")
    (ui/assert-text! "#rig-header-count" "2 outputs · 1 on")
    (is (false? (enabled? :projector-10-0-0-5-2)) "the other output is untouched")
    (ui/uncheck! robot "#rig-card-enable-projector-10-0-0-5-1")
    (ui/wait-for! #(false? (enabled? :projector-10-0-0-5-1)))
    (ui/assert-text! "#rig-card-number-projector-10-0-0-5-1" "–")))

(deftest no-output-device-gets-a-card-test
  (let [robot (ui/robot)]
    (events/dispatch! {:event/type :projectors/scan-complete :devices [(device "10.0.0.7" "AA")]})
    (ui/click! robot "#projectors-tab")
    (ui/assert-visible! "#rig-card-projector-10-0-0-7-0")
    (ui/check! robot "#rig-card-enable-projector-10-0-0-7-0")
    (sbd-turn-on-anyway! robot "Turn on DAC?")
    (ui/wait-for! #(true? (get-in (state/get-raw-state) [:projectors :projector-10-0-0-7-0 :enabled?])))))

(deftest first-on-asks-and-keeps-the-whole-range-test
  (let [robot (ui/robot)
        p #(get-in (state/get-raw-state) [:projectors :projector-10-0-0-5-1])]
    (events/dispatch! {:event/type :projectors/scan-complete :devices [(device "10.0.0.5" "AA" 1)]})
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#rig-card-enable-projector-10-0-0-5-1")))
    (ui/check! robot "#rig-card-enable-projector-10-0-0-5-1")
    (ui/wait-for! #(some #{"Turn on Head 1?"} (ui/window-titles)))
    (ui/assert-text! "#confirm-ok" "Turn on")
    (testing "Cancel leaves it off, selected, with its SAFETY ZONE saying so"
      (ui/click! robot "#confirm-cancel")
      (ui/wait-for! #(not (some #{"Turn on Head 1?"} (ui/window-titles))))
      (is (false? (:enabled? (p))))
      (ui/wait-for! #(not (ui/selected? "#rig-card-enable-projector-10-0-0-5-1")))
      (ui/wait-for! #(= :projector-10-0-0-5-1 (get-in (state/get-raw-state) [:projector-ui :active-projector])))
      (ui/wait-for! #(some? (ui/query "#safety-never-set")))
      (ui/assert-text! "#safety-never-set" "Never set: it can draw anywhere it can reach."))
    (testing "Turn on: on, the whole range kept as its zone, and the line goes"
      (ui/check! robot "#rig-card-enable-projector-10-0-0-5-1")
      (sbd-turn-on-anyway! robot "Turn on Head 1?")
      (ui/wait-for! #(true? (:enabled? (p))))
      (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (:safety (p))))
      (ui/wait-for! #(nil? (ui/query "#safety-never-set"))))))

(deftest ^:os-specific drop-a-card-before-another-test
  (let [robot (ui/robot)
        width (fn [^Node n] (let [[x0 _ x1 _] (ui/scene-bounds n)] (- x1 x0)))
        drop! (fn [id onto x & opts]
                (apply ui/fire-drop! (ui/query (str "#rig-card-" (name onto))) (dd/drag-content :rig-card {:projector-id id})
                       x 20 :mode TransferMode/MOVE opts))]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= [:a :b :c] (shown-order)))
    (testing "on the left half of a card: before it"
      (is (:completed? (drop! :c :a 5)))
      (ui/wait-for! #(= [:c :a :b] (shown-order)))
      (is (= [:c :a :b] (order)) "the whole order is written"))
    (testing "on the right half: after it"
      (drop! :c :b (- (width (ui/query "#rig-card-b")) 5))
      (ui/wait-for! #(= [:a :b :c] (shown-order))))
    (testing "while it is over a card, a bar shows where it would land, and goes when it leaves"
      (drop! :a :c 5 :drop? false :exit? false)
      (ui/wait-for! #(= {:projector-id :c :side :before} (get-in (state/get-raw-state) [:rig-ui :drop])))
      (ui/assert-visible! "#rig-drop-bar-before-c")
      (drop! :a :c 5 :drop? false)
      (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:rig-ui :drop])))
      (is (= [:a :b :c] (order)) "nothing moved"))
    (testing "its own drag with the content hidden at the target: the card that started it"
      (let [hidden (doto (ClipboardContent.) (.put (key (first (dd/drag-content :rig-card {}))) nil))
            c (ui/query "#rig-card-c")
            scene (ui/on-fx-thread #(.getScene ^Node c))
            kept? #(ui/on-fx-thread (fn [] (.containsKey (.getProperties scene) ::dd/active-drag)))]
        (with-redefs-fn {#'dd/open-dragboard! (fn [_ modes] (ui/test-dragboard {} modes))}
          #(ui/fire-drag-detected! c))
        (is (kept?))
        (is (:completed? (ui/fire-drop! (ui/query "#rig-card-a") hidden 5 20 :mode TransferMode/MOVE :gesture-source c)))
        (ui/wait-for! #(= [:c :a :b] (shown-order)))
        (is (= [:c :a :b] (order)))
        (ui/fire-drag-done! c TransferMode/MOVE)
        (is (not (kept?)) "its done ends it")
        (testing "; then a hidden drop after :b, with no origin, may show the bar but doesn't land"
          (let [b (ui/query "#rig-card-b")
                right (- (width b) 5)]
            (is (:accepted? (ui/fire-drop! b hidden right 20 :mode TransferMode/MOVE :drop? false :exit? false)))
            (ui/wait-for! #(= {:projector-id :b :side :after} (get-in (state/get-raw-state) [:rig-ui :drop])))
            (is (= {:accepted? true :completed? false} (ui/fire-drop! b hidden right 20 :mode TransferMode/MOVE)))
            (is (= {:accepted? true :completed? false}
                   (ui/fire-drop! b hidden right 20 :mode TransferMode/MOVE :gesture-source c))
                "nor from the card whose drag is done")
            (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:rig-ui :drop])))
            (is (events/flush!))
            (is (= [:c :a :b] (order)) "nothing moved")))))))

(deftest ^:os-specific alt-arrow-moves-the-selected-card-test
  (let [robot (ui/robot)
        selected #(get-in (state/get-raw-state) [:projector-ui :active-projector])]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#rig-card-a")
    (ui/wait-for! #(= :a (selected)))
    (ui/wait-for! #(ui/on-fx-thread (fn [] (identical? (ui/query "#rig-strip")
                                                       (some-> ^Node (ui/query "#rig-strip") .getScene .getFocusOwner)))))
    (ui/assert-text! "#projector-config-title" "Laser A")
    (testing "→ alone moves the selection"
      (key-press! KeyCode/RIGHT)
      (ui/wait-for! #(= :b (selected)))
      (ui/assert-text! "#projector-config-title" "Laser B"))
    (testing "Alt+→ moves the card"
      (key-press! KeyCode/RIGHT :alt? true)
      (ui/wait-for! #(= [:a :c :b] (shown-order)))
      (is (= :b (selected)) "and it stays selected"))
    (testing "Alt+← moves it back, ← moves the selection"
      (key-press! KeyCode/LEFT :alt? true)
      (ui/wait-for! #(= [:a :b :c] (shown-order)))
      (key-press! KeyCode/LEFT)
      (ui/wait-for! #(= :a (selected))))
    (testing "at the left end, Alt+← does nothing"
      (key-press! KeyCode/LEFT :alt? true)
      (ui/sync-fx!)
      (is (= [:a :b :c] (shown-order))))))

(deftest ^:os-specific move-buttons-follow-the-ends-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/assert-disabled! "#rig-move-left-button")
    (ui/assert-disabled! "#rig-move-right-button")
    (events/dispatch! {:event/type :projectors/select-projector :projector-id :a})
    (ui/wait-for! #(ui/enabled? "#rig-move-right-button"))
    (ui/assert-disabled! "#rig-move-left-button")
    (ui/click! robot "#rig-move-right-button")
    (ui/wait-for! #(= [:b :a :c] (shown-order)))
    (ui/wait-for! #(ui/enabled? "#rig-move-left-button"))
    (events/dispatch! {:event/type :projectors/select-projector :projector-id :c})
    (ui/wait-for! #(not (ui/enabled? "#rig-move-right-button")))
    (ui/assert-enabled! "#rig-move-left-button")))

(defn- mark [row id] (ui/node-text (str "#rig-cell-" row "-" (name id))))

(deftest ^:os-specific rows-follow-the-order-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "◧" (mark "auto-left" :b)))
    (is (= ["■" "◧" "·"] (mapv #(mark "auto-left" %) [:a :b :c])) "three lasers: the middle one is split")
    (is (= ["·" "◨" "■"] (mapv #(mark "auto-right" %) [:a :b :c])))
    (is (= ["·" "■" "·"] (mapv #(mark "auto-center" %) [:a :b :c])))
    (is (= ["■" "·" "■"] (mapv #(mark "auto-odd" %) [:a :b :c])))
    (is (= ["■" "■" "■"] (mapv #(mark "all" %) [:a :b :c])))
    (is (= ["■" "■" "■"] (mapv #(mark "each-laser" %) [:a :b :c])))
    (testing "a card moved: the rows follow"
      (events/dispatch! {:event/type :rig/move-projector :projector-id :c :target :a :side :before})
      (ui/wait-for! #(= [:c :a :b] (shown-order)))
      (ui/wait-for! #(= ["■" "◧" "·"] (mapv (fn [id] (mark "auto-left" id)) [:c :a :b]))))
    (testing "a laser turned off: – in its column, and the others fold without it"
      (ui/uncheck! robot "#rig-card-enable-a")
      (ui/wait-for! #(= "–" (mark "auto-left" :a)))
      (is (= ["■" "–" "·"] (mapv #(mark "auto-left" %) [:c :a :b])) "two lasers: no middle")
      (is (= "–" (ui/node-text "#rig-card-number-a"))))))

(deftest middle-laser-choice-changes-the-rows-test
  (let [robot (ui/robot)
        rig #(get-in (state/get-raw-state) [:rig %])]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "◧" (mark "auto-left" :b)))
    (ui/assert-enabled! "#rig-middle-choice")
    (ui/select! robot "#rig-middle-choice" ":both")
    (ui/wait-for! #(= :both (rig :middle)))
    (ui/wait-for! #(= ["■" "■"] [(mark "auto-left" :b) (mark "auto-right" :b)]))
    (ui/select! robot "#rig-middle-choice" ":left")
    (ui/wait-for! #(= ["■" "·"] [(mark "auto-left" :b) (mark "auto-right" :b)]))
    (testing "the split width is on while the middle is split or in both"
      (ui/assert-disabled! "#rig-split-width-slider")
      (ui/select! robot "#rig-middle-choice" ":split")
      (ui/wait-for! #(ui/enabled? "#rig-split-width-slider"))
      (ui/slide! robot "#rig-split-width-slider" 0.6)
      (ui/wait-for! #(= 0.6 (rig :split-width)))
      (ui/assert-text! "#rig-split-width-label" "60%"))
    (testing "with an even count there is no middle laser"
      (ui/uncheck! robot "#rig-card-enable-c")
      (ui/wait-for! #(not (ui/enabled? "#rig-middle-choice")))
      (ui/assert-text! "#rig-middle-hint" "Used with 3, 5, 7… lasers")
      (ui/assert-disabled! "#rig-split-width-slider"))))

(deftest custom-row-toggles-membership-test
  (let [robot (ui/robot)
        groups #(get-in (state/get-raw-state) [:projectors % :zone-groups])]
    (with-lasers!)
    (events/write-state! assoc-in [:projectors :c :enabled?] false)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "□" (mark "graphics" :a)))
    (ui/scroll-into-view! "#rig-cell-graphics-a")
    (ui/click! robot "#rig-cell-graphics-a")
    (ui/wait-for! #(= [:graphics] (groups :a)))
    (ui/wait-for! #(= "■" (mark "graphics" :a)))
    (testing "a laser that is off can be put in a group too"
      (ui/click! robot "#rig-cell-graphics-c")
      (ui/wait-for! #(= [:graphics] (groups :c))))
    (ui/click! robot "#rig-cell-graphics-a")
    (ui/wait-for! #(= [] (groups :a)))
    (ui/wait-for! #(= "□" (mark "graphics" :a)))
    (testing "+ Group opens the New Zone Group dialog"
      (ui/scroll-into-view! "#rig-add-group-button")
      (ui/click! robot "#rig-add-group-button")
      (ui/wait-for! #(some #{"New Zone Group"} (ui/window-titles))))))

(deftest all-row-click-excludes-test
  (let [robot (ui/robot)
        excluded? #(get-in (state/get-raw-state) [:projectors % :exclude-from-all?])]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "■" (mark "all" :b)))
    (ui/scroll-into-view! "#rig-cell-all-b")
    (ui/click! robot "#rig-cell-all-b")
    (ui/wait-for! #(true? (excluded? :b)))
    (ui/wait-for! #(= "×" (mark "all" :b)))
    (is (= "–" (ui/node-text "#rig-card-number-b")) "no place among the lasers in All")
    (is (= ["■" "×" "·"] (mapv #(mark "auto-left" %) [:a :b :c])) "the other two fold without it")
    (is (= "■" (mark "each-laser" :b)) "it keeps its own group")
    (ui/click! robot "#rig-cell-all-b")
    (ui/wait-for! #(false? (excluded? :b)))
    (ui/wait-for! #(= "◧" (mark "auto-left" :b)))))

(deftest row-name-opens-the-group-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/scroll-into-view! "#rig-row-auto-left")
    (ui/click! robot "#rig-row-auto-left")
    (ui/wait-for! #(= :zones (get-in (state/get-raw-state) [:ui :active-tab])))
    (is (= :auto/left (get-in (state/get-raw-state) [:zone-group-ui :selected-group])))))

(deftest audience-tag-offers-exclude-from-all-test
  (let [robot (ui/robot)
        projector #(get-in (state/get-raw-state) [:projectors :b])]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#rig-card-b")
    (ui/wait-for! #(some? (ui/query "#projector-identity-label")))
    (ui/assert-text! "#projector-identity-label"
                     "Identity: IP 10.0.0.2 · output 1 (the device sends no unit id, so a new address makes it a new laser)")
    (is (nil? (ui/query "#projector-audience-in-all")))
    (testing "Scans the audience, while in All: an amber line offers to exclude it, and nothing happens by itself"
      (ui/check! robot "#projector-tag-crowd-scanning")
      (ui/wait-for! #(= #{:crowd-scanning} (:tags (projector))))
      (ui/wait-for! #(some? (ui/query "#projector-audience-in-all")))
      (ui/assert-text! "#projector-audience-in-all" "This laser is in All, so that's every cue that plays on All.")
      (is (not (:exclude-from-all? (projector)))))
    (testing "Exclude from All, from the offer"
      (ui/click! robot "#projector-audience-exclude-button")
      (ui/wait-for! #(true? (:exclude-from-all? (projector))))
      (ui/wait-for! #(nil? (ui/query "#projector-audience-in-all")))
      (ui/wait-for! #(ui/selected? "#projector-exclude-from-all"))
      (ui/wait-for! #(= "×" (mark "all" :b))))
    (testing "and back in All from its box: the offer comes back"
      (ui/uncheck! robot "#projector-exclude-from-all")
      (ui/wait-for! #(false? (:exclude-from-all? (projector))))
      (ui/wait-for! #(some? (ui/query "#projector-audience-in-all"))))
    (testing "the box and the Crowd Scanning row are one switch"
      (is (some #{:crowd} (:zone-groups (projector))))
      (ui/wait-for! #(= "■" (mark "crowd" :b))))
    (testing "Graphics is the Graphics group's switch: it puts b in the group too"
      (ui/check! robot "#projector-tag-graphics")
      (ui/wait-for! #(= #{:crowd-scanning :graphics} (:tags (projector))))
      (is (some #{:graphics} (:zone-groups (projector))))
      (ui/wait-for! #(= "■" (mark "graphics" :b))))))

(deftest group-only-audience-laser-gets-the-offer-test
  (let [robot (ui/robot)
        projector #(get-in (state/get-raw-state) [:projectors :b])]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#rig-card-b")
    (ui/wait-for! #(some? (ui/query "#projector-identity-label")))
    (is (nil? (ui/query "#projector-audience-in-all")))
    (testing "in Crowd Scanning without the box, it is an audience laser: the offer shows"
      (ui/scroll-into-view! "#rig-cell-crowd-b")
      (ui/click! robot "#rig-cell-crowd-b")
      (ui/wait-for! #(some #{:crowd} (:zone-groups (projector))))
      (ui/wait-for! #(some? (ui/query "#projector-audience-in-all")))
      (ui/wait-for! #(ui/selected? "#projector-tag-crowd-scanning"))
      (is (= #{:crowd-scanning} (:tags (projector))) "the row is the box's switch: both keys set"))
    (testing "and its Exclude from All excludes it"
      (ui/scroll-into-view! "#projector-audience-exclude-button")
      (ui/click! robot "#projector-audience-exclude-button")
      (ui/wait-for! #(true? (:exclude-from-all? (projector))))
      (ui/wait-for! #(nil? (ui/query "#projector-audience-in-all"))))))

(deftest check-rig-lists-and-fixes-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (events/write-state! #(-> %
                              (update :projectors update-vals (fn [p] (assoc p :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []})))
                              (assoc-in [:projectors :b :tags] #{:crowd-scanning})
                              (assoc-in [:projectors :b :zone-groups] [:crowd])
                              (assoc-in [:projectors :c :tags] #{:graphics})))
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "Check rig (3)" (ui/node-text "#rig-check-button")))
    (is (nil? (ui/query "#rig-check-panel")) "closed until asked")
    (ui/click! robot "#rig-check-button")
    (ui/wait-for! #(some? (ui/query "#rig-check-panel")))
    (ui/assert-text! "#rig-check-title" "RIG CHECK · 3 things to look at")
    (ui/assert-text! "#rig-check-row-audience-in-all-b"
                     "Laser B scans the audience and is in All: every cue on All, Left, Right, Odd and Even reaches it.")
    (testing "a row's fix applies, and the row goes"
      (ui/click! robot "#rig-check-fix-audience-in-all-b-0")
      (ui/wait-for! #(true? (get-in (state/get-raw-state) [:projectors :b :exclude-from-all?])))
      (ui/wait-for! #(nil? (ui/query "#rig-check-row-audience-in-all-b")))
      (ui/wait-for! #(= "Check rig (2)" (ui/node-text "#rig-check-button"))))
    (testing "Go there selects the laser"
      (ui/click! robot "#rig-check-fix-audience-not-looked-at-b-0")
      (ui/wait-for! #(= :b (get-in (state/get-raw-state) [:projector-ui :active-projector]))))
    (testing "Close"
      (ui/click! robot "#rig-check-close")
      (ui/wait-for! #(nil? (ui/query "#rig-check-panel"))))))

(deftest check-rig-warns-of-a-shared-output-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (events/write-state! #(-> %
                              (update :projectors update-vals (fn [p] (assoc p :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []})))
                              (assoc-in [:projectors :b :host] "10.0.0.1")))
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(= "Check rig (1)" (ui/node-text "#rig-check-button")))
    (ui/click! robot "#rig-check-button")
    (ui/wait-for! #(some? (ui/query "#rig-check-row-shared-output-a")))
    (ui/assert-text! "#rig-check-row-shared-output-a"
                     "Laser A and Laser B both drive 10.0.0.1 output 1: each one's safety zone limits only its own picture.")
    (ui/assert-text! "#rig-check-fix-shared-output-a-1" "Turn Laser B off")
    (ui/click! robot "#rig-check-fix-shared-output-a-1")
    (ui/wait-for! #(false? (get-in (state/get-raw-state) [:projectors :b :enabled?])))
    (ui/wait-for! #(nil? (ui/query "#rig-check-row-shared-output-a")))
    (ui/wait-for! #(= "Check rig" (ui/node-text "#rig-check-button")))))

(deftest card-menu-turns-on-every-output-test
  (let [robot (ui/robot)
        enabled? #(get-in (state/get-raw-state) [:projectors % :enabled?])]
    (events/dispatch! {:event/type :projectors/scan-complete :devices [(device "10.0.0.5" "AA" 1 2) (device "10.0.0.6" "BB" 1)]})
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#rig-card-projector-10-0-0-5-1")))
    (ui/right-click-node! robot (ui/query "#rig-card-projector-10-0-0-5-1"))
    (ui/wait-for! #(some? (ui/query "#rig-card-identify-projector-10-0-0-5-1")))
    (ui/click! robot "#rig-card-enable-all-projector-10-0-0-5-1")
    (sbd-turn-on-anyway! robot "Turn on 2 outputs of 10.0.0.5?")
    (ui/wait-for! #(and (true? (enabled? :projector-10-0-0-5-1)) (true? (enabled? :projector-10-0-0-5-2))))
    (is (false? (enabled? :projector-10-0-0-6-1)) "another device's output stays off")
    (testing "a card of a device with one output has no such item"
      (ui/right-click-node! robot (ui/query "#rig-card-projector-10-0-0-6-1"))
      (ui/wait-for! #(some? (ui/query "#rig-card-identify-projector-10-0-0-6-1")))
      (is (nil? (ui/query "#rig-card-enable-all-projector-10-0-0-6-1")))
      (ui/press! robot KeyCode/ESCAPE))))

(deftest arrows-reach-the-strip-from-its-own-controls-test
  (let [robot (ui/robot)
        selected #(get-in (state/get-raw-state) [:projector-ui :active-projector])
        focus-owner-id #(ui/on-fx-thread (fn [] (some-> ^Node (ui/query "#rig-strip") .getScene .getFocusOwner .getId)))]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#rig-card-a")
    (ui/wait-for! #(= :a (selected)))
    (ui/wait-for! #(= "rig-strip" (focus-owner-id)))
    (ui/press! robot KeyCode/RIGHT)
    (ui/wait-for! #(= :b (selected)))
    (doseq [[sel expected] [["#rig-card-enable-b" :c] ["#rig-move-left-button" :b]]]
      (testing (str "with the focus on " sel)
        (ui/focus! robot sel)
        (ui/wait-for! #(= (subs sel 1) (focus-owner-id)))
        (ui/press! robot (if (= :c expected) KeyCode/RIGHT KeyCode/LEFT))
        (ui/wait-for! #(= expected (selected)))))
    (is (every? #(get-in (state/get-raw-state) [:projectors % :enabled?]) [:a :b :c]) "no On box changed")))

(deftest locked-on-box-shows-the-applied-value-test
  (let [robot (ui/robot)
        enabled? #(get-in (state/get-raw-state) [:projectors :a :enabled?])]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#rig-card-a")
    (ui/wait-for! #(= :a (get-in (state/get-raw-state) [:projector-ui :active-projector])))
    (show-lock/lock! true)
    (let [depth (fixtures/undo-depth)
          before (show-lock/notice-id)
          _ (ui/click! robot "#rig-card-enable-a")
          id (show-lock/refused! before :projectors/set-enabled)]
      (is (= {:text "Turn Projector On or Off refused" :event :projectors/set-enabled}
             (get-in (state/get-raw-state) [:ui :show-lock-notice])))
      (ui/assert-text! "#status-notice-text" "Show lock is on: Turn Projector On or Off refused. Unlock it on the Perform tab")
      (is (true? (enabled?)) "the laser stays on")
      (ui/wait-for! #(true? (ui/ticked "#rig-card-enable-a")))
      (is (true? (ui/ticked "#rig-card-enable-a")) "and its box says so")
      (is (events/flush!))
      (is (= id (show-lock/notice-id)) "showing what applies sent nothing: no second notice")
      (is (true? (enabled?)))
      (is (= depth (fixtures/undo-depth)) "no undo step"))
    (testing "unlocked, the same click turns it off"
      (show-lock/lock! false)
      (let [depth (fixtures/undo-depth)]
        (ui/click! robot "#rig-card-enable-a")
        (ui/wait-for! #(false? (enabled?)))
        (ui/wait-for! #(false? (ui/ticked "#rig-card-enable-a")))
        (is (= (inc depth) (fixtures/undo-depth)) "one undo step")
        (is (not (get-in (state/get-raw-state) [:project :dirty?])) "a rig edit: the show is still saved")))))

(deftest late-accepted-on-edit-wins-after-native-settle-test
  (let [robot (ui/robot)
        enabled? #(get-in (state/get-raw-state) [:projectors :a :enabled?])
        entered (promise)
        release (promise)
        calls (atom 0)
        handle projector-handlers/handle]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(true? (ui/ticked "#rig-card-enable-a")))
    (let [depth (fixtures/undo-depth)
          notice (get-in (state/get-raw-state) [:ui :notice])]
      (with-redefs [projector-handlers/handle (fn [event]
                                                (when (= :projectors/set-enabled (:event/type event))
                                                  (swap! calls inc)
                                                  (deliver entered true)
                                                  (deref release 5000 nil))
                                                (handle event))]
        (try
          (ui/click! robot "#rig-card-enable-a")
          (is (deref entered 3000 false) "the setter has the edit")
          (ui/wait-for! #(true? (ui/ticked "#rig-card-enable-a")))
          (is (true? (enabled?)) "held: on, and the box shows what applies")
          (finally
            (deliver release true)))
        (ui/wait-for! #(false? (enabled?)))
        (ui/wait-for! #(false? (ui/ticked "#rig-card-enable-a")))
        (is (events/flush!))
        (is (= 1 @calls) "one setter: showing what applied sent nothing")
        (is (= (inc depth) (fixtures/undo-depth)) "one undo step")
        (is (= notice (get-in (state/get-raw-state) [:ui :notice])) "no warning")))))

(deftest locked-inspector-and-rig-settings-show-applied-values-test
  (let [robot (ui/robot)
        projector #(get-in (state/get-raw-state) [:projectors %])]
    (with-lasers!)
    (events/write-state! #(-> %
                              (assoc-in [:projectors :a :tags] #{:crowd-scanning})
                              (assoc-in [:projectors :b :tags] #{:crowd-scanning :graphics})
                              (assoc-in [:projector-ui :active-projector] :a)))
    (ui/click! robot "#projectors-tab")
    (ui/assert-text! "#projector-config-title" "Laser A")
    (ui/wait-for! #(some? (ui/query "#projector-audience-in-all")))
    (show-lock/lock! true)
    (let [depth (fixtures/undo-depth)]
      (testing "the name, as it is typed"
        (show-lock/attempt! :projectors/update-settings
                            #(do (ui/focus! robot "#projector-name-field")
                                 (.write robot "!")
                                 (ui/sync-fx!)))
        (is (= "Laser A" (:name (projector :a))))
        (ui/wait-for! #(= "Laser A" (shown "#projector-name-field")))
        (ui/assert-text! "#projector-config-title" "Laser A"))
      (testing "another laser picked before the box shows what applies: that laser's"
        (let [controls (applied-value/attached-count)]
          (show-lock/attempt! :projectors/set-tag #(ui/click! robot "#projector-tag-crowd-scanning"))
          (events/dispatch! {:event/type :projectors/select-projector :projector-id :b})
          (ui/assert-text! "#projector-config-title" "Laser B")
          (ui/wait-for! #(true? (ui/ticked "#projector-tag-crowd-scanning")))
          (is (= controls (applied-value/attached-count)) "the same boxes, bound to Laser B"))
        (Thread/sleep (+ applied-value/settle-ms 100))
        (is (true? (ui/ticked "#projector-tag-crowd-scanning")) "Laser B's, after Laser A's wait too")
        (is (true? (ui/ticked "#projector-tag-graphics")))
        (is (= #{:crowd-scanning} (:tags (projector :a))))
        (is (= #{:crowd-scanning :graphics} (:tags (projector :b)))))
      (is (= depth (fixtures/undo-depth)) "no undo step"))))

(deftest an-empty-scan-says-what-to-check-test
  (let [robot (ui/robot)]
    (ui/click! robot "#projectors-tab")
    (ui/assert-text! "#rig-empty-title" "No lasers yet")
    (ui/assert-no-node! "#rig-middle-choice")
    (events/dispatch! {:event/type :projectors/scan-complete :devices [] :warnings [] :timeout-ms 3000
                       :networks [{:name "en0" :up? true :loopback? false :broadcasts ["192.168.1.255"]}]})
    (ui/wait-for! #(str/starts-with? (str (ui/node-text "#rig-empty-title")) "No laser answered the scan at "))
    (is (str/includes? (ui/node-text "#rig-empty-line-1") "(en0)") "it names the networks this computer is on")
    (is (not (ui/visible? "#rig-header-count")) "the panel says it all")
    (doseq [[button text] [["#projectors-scan-button" "Scan"] ["#projectors-add-manual-button" "Add Manual..."]
                           ["#rig-check-button" "Check rig"]]]
      (is (= text (ui/shown-text (ui/query button))) "whole, not cut to …"))
    (events/dispatch! {:event/type :projectors/scan-complete :devices [(device "10.0.0.5" "AA" 1)] :warnings []
                       :timeout-ms 3000 :networks []})
    (ui/wait-for! #(str/includes? (str (ui/node-text "#rig-header-scan")) "found 1 output, 1 new: it's Off until you tick On."))
    (ui/assert-no-node! "#rig-empty")
    (ui/assert-text! "#rig-header-count" "Tick On on a card to send it output.")))

(deftest add-manual-says-whether-it-answers-test
  (let [robot (ui/robot)
        fake (dac/start! {:name "StageMate Truss"})]
    (try
      (ui/click! robot "#projectors-tab")
      (ui/click! robot "#projectors-add-manual-button")
      (ui/wait-for! #(ui/window-showing? "Add Projector"))
      (ui/fill! robot "#add-projector-host-field" "127.0.0.1")
      (ui/fill! robot "#add-projector-port-field" (str (:port fake)))
      (ui/wait-for! #(= (str (:port fake)) (get-in (state/get-raw-state) [:ui :dialogs :add-projector-manual :port])))
      (ui/click! robot "#add-projector-confirm-button")
      (let [added #(some (fn [[id p]] (when (= "127.0.0.1" (:host p)) id)) (:projectors (state/get-raw-state)))
            _ (ui/wait-for! added)
            id (added)
            status (str "#projector-status-" (name id))]
        (ui/wait-for! 5000 #(= "Answers · StageMate Truss" (ui/node-text status)))
        (is (str/includes? (ui/tooltip-text status) "127.0.0.1 answered an IDN-Hello check"))
        (is (= [0x10 0x12] (mapv :cmd @(:hellos fake))) "one scan request, then one service map request: never more")
        (is (empty? @(:received fake)) "nothing but Hello: no stream"))
      (finally (dac/stop! fake)))))

(deftest a-broadcast-host-is-kept-and-warned-about-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (events/write-state! update :projectors update-vals (fn [p] (assoc p :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []})))
    (events/write-state! assoc-in [:projector-ui :active-projector] :a)
    (ui/click! robot "#projectors-tab")
    (ui/assert-text! "#projector-host-field" "10.0.0.1")
    (ui/fill! robot "#projector-host-field" "239.255.0.1")
    (with-redefs [hello/check-unit (fn [host _ _] {:state :silent :address host})]
      (ui/submit! robot "#projector-host-field")
      (ui/assert-text! "#projector-status-a" "239.255.0.1 is a multicast address"))
    (is (= "239.255.0.1 is a multicast address: every unit that takes its packets draws this laser's picture, whatever that unit's own zone says."
           (ui/tooltip-text "#projector-status-a")))
    (ui/assert-text! "#projector-host-field" "239.255.0.1")
    (is (= "239.255.0.1" (get-in (state/get-raw-state) [:projectors :a :host])))
    (testing "Check rig has a row, and turning the laser off takes it away"
      (ui/wait-for! #(= "Check rig (1)" (ui/node-text "#rig-check-button")))
      (ui/click! robot "#rig-check-button")
      (ui/assert-text! "#rig-check-row-shared-address-a"
                       "Laser A sends to 239.255.0.1, a multicast address: every unit that takes its packets draws Laser A's picture, whatever that unit's own zone says.")
      (ui/click! robot "#rig-check-fix-shared-address-a-0")
      (ui/wait-for! #(nil? (ui/query "#rig-check-row-shared-address-a"))))))

(deftest check-address-menu-item-test
  (let [robot (ui/robot)
        silent (dac/start! {:respond? false})]
    (try
      (events/write-state! assoc :projectors {:p {:name "Truss" :host "127.0.0.1" :port (:port silent) :service-id 1
                                                  :enabled? false :zone-groups [] :exclude-from-all? false
                                                  :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
      (ui/click! robot "#projectors-tab")
      (ui/wait-for! #(some? (ui/query "#rig-card-p")))
      (ui/right-click-node! robot (ui/query "#rig-card-p"))
      (ui/wait-for! #(some? (ui/query "#rig-card-check-p")))
      (ui/click! robot "#rig-card-check-p")
      (ui/wait-for! 5000 #(= "No answer from 127.0.0.1" (ui/node-text "#projector-status-p")))
      (is (false? (get-in (state/get-raw-state) [:projectors :p :enabled?])) "a check never turns a laser on")
      (finally (dac/stop! silent)))))
