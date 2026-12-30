(ns laser-show.ui-test.timeline-record-test
  "Record in the timeline editor: performance tracks, Arm, Record and its count-in, a
   pass written as a take, the overlay, ● REC on Perform, learning Record and Capture,
   the audience mark and F9 (the disabled texts are recording-test's)."
  (:require [laser-show.test-support.grid :as tg]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.css.theme :as theme]
            [laser-show.events.core :as events]
            [laser-show.input.store :as store]
            [laser-show.state.core :as state]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.recording-takes :as recording-takes]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.timeline.recording :as rec-view])
  (:import [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.control Control Labeled MenuButton MenuItem]
           [javafx.scene.input KeyCode MouseEvent]
           [javafx.scene.paint Color]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- tr-state [] (state/get-raw-state))

(defn- tr-open!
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
        (ui/wait-for! #(some (comp #{:release} :kind) (get-in (tr-state) [:recording :log])))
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

(defn- tr-records-item
  [idx role]
  (let [^javafx.scene.control.Labeled header (ui/query (str "#timeline-track-header-" idx))
        item-id (str "timeline-track-records-" idx "-" (name role))]
    (ui/on-fx-thread
     (fn [] (some (fn [^MenuItem i] (when (= item-id (.getId i)) i))
                  (mapcat (fn [^MenuItem m] (when (instance? javafx.scene.control.Menu m) (.getItems ^javafx.scene.control.Menu m)))
                          (some-> header .getContextMenu .getItems)))))))

(deftest records-fader-1-records-its-curve-test
  (let [robot (ui/robot)
        show-id (tr-open!)
        {track-id :id track-name :name} (first (filter model/leaf-track?
                                                       (tree-seq #(= :group (:type %)) :items
                                                                 {:type :group :items (get-in (tr-state) (conj (shows/show-path show-id) :tracks))})))
        idx (tr-row-index show-id track-name)
        arm (str "#timeline-track-arm-" idx)]
    (testing "Records ▸ lists Fader 1 and Fader 2 after Look"
      (ui/wait-for! #(some? (tr-records-item idx :fader-1)))
      (is (some? (tr-records-item idx :fader-2))))
    (ui/on-fx-thread #(.fire ^MenuItem (tr-records-item idx :fader-1)))
    (ui/wait-for! #(= #{:fader-1} (get-in (tr-track show-id track-name) [:record :input])))
    (testing "Arm is enabled with only a fader as the track's input"
      (ui/wait-for! #(ui/enabled? arm))
      (ui/click! robot arm)
      (ui/wait-for! #(contains? (get-in (tr-state) [:recording :armed show-id]) track-id)))
    (events/dispatch! {:event/type :recording/set-option :key :count-in :value 0})
    (store/clear-continuous-values!)
    (events/write-state! assoc-in [:config :input :macro-map] {[:midi 0 7] :slider-1})
    (store/set-continuous-value! [:midi 0 7] 0.25)
    (try
      (fixtures/with-clock
       (fn [_]
         (events/dispatch! {:event/type :recording/toggle :show-id show-id})
         (ui/wait-for! 8000 #(some? (:current (:recording (show-time/latest)))))
         (doseq [v [0.9 0.1 0.6]]
           (Thread/sleep 250)
           (store/set-continuous-value! [:midi 0 7] v))
         (Thread/sleep 250)
         (events/dispatch! {:event/type :recording/toggle :show-id show-id})
         (ui/wait-for! 8000 #(nil? (get-in (tr-state) [:recording :session])))))
      (finally (store/clear-continuous-values!)))
    (testing "the pass wrote fader 1's curve onto Master automation"
      (let [pts (get-in (tr-state) (conj (shows/show-path show-id) :master :automation :slider-1))]
        (is (seq pts))
        (is (some #(< 0.85 (double (second %)) 0.95) pts) "the fader's peak, 0.9, which thinning keeps")
        (is (some #(< 0.05 (double (second %)) 0.15) pts) "and its trough, 0.1")))))

(defn- tr-pseudo?
  [selector pseudo]
  (ui/on-fx-thread #(boolean (some-> ^Node (ui/query selector) .getPseudoClassStates
                                     (.contains (PseudoClass/getPseudoClass pseudo))))))

(defn- tr-text-fill
  [selector]
  (ui/on-fx-thread #(str (.getTextFill ^Labeled (ui/query selector)))))

(defn- tr-theme-fill
  [k]
  (str (Color/web (get theme/base-colors k))))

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
        (ui/wait-for! #(tr-pseudo? "#timeline-record" "count-in"))
        (ui/click! robot "#timeline-record")
        (ui/wait-for! 8000 #(nil? (get-in (tr-state) [:recording :session])))
        (is (nil? (get-in (tr-state) [:playback :active-cues (shows/play-key show-id)])) "cancelled: nothing starts at G")))
     (finally (show-time/set-clock-running! false)))))

(defn- tr-session!
  [show-id extra]
  (let [state (tr-state)
        sid (random-uuid)]
    (events/write-state! assoc-in [:recording :session]
                         (merge {:id sid :show-id show-id :key (shows/play-key show-id) :mode :replace
                                 :routes (recording/routes (get-in state (shows/show-path show-id))
                                                           (get-in state [:recording :armed show-id]))
                                 :open {} :open-press {} :dark? false :look {} :live {} :next-pass 1
                                 :start {:mode :stopped}}
                                extra))
    sid))

(defn- tr-tick!
  ([show-id beat rec] (tr-tick! show-id beat rec (+ (System/nanoTime) 10000000000)))
  ([show-id beat rec at-ns]
   (show-time/publish! (cond-> {:at-ns at-ns :playing? true :cues []
                                :positions (if beat {(shows/play-key show-id) beat} {})}
                         rec (assoc :recording rec)))))

(defn- tr-tooltip
  [selector]
  (ui/on-fx-thread #(some-> ^Control (ui/query selector) .getTooltip .getText)))

(deftest record-button-blinks-in-the-count-in-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        sid (tr-session! show-id {:start {:mode :stopped :at-global-beat 68.0}})
        k (shows/play-key show-id)
        counting (fn counting
                   ([global-beats] (counting global-beats (+ (System/nanoTime) 10000000000)))
                   ([global-beats at-ns]
                    (tr-tick! show-id nil {:session sid :key k :state :count-in :count-in-at 68.0
                                           :global-beats global-beats} at-ns)))
        lit (tr-theme-fill :orange)
        unlit (tr-theme-fill :text-muted)]
    (ui/wait-for! #(ui/has-style-class? "#timeline-record" "tl-record-on"))
    (testing "before the clock's first tick of the session: steady orange"
      (ui/wait-for! #(tr-pseudo? "#timeline-record" "count-in"))
      (is (not (tr-pseudo? "#timeline-record" "blink")))
      (ui/wait-for! #(= lit (tr-text-fill "#timeline-record"))))
    (testing "in the count-in, lit on each beat's first half, from the tick's beats"
      (counting 63.7)
      (ui/wait-for! #(tr-pseudo? "#timeline-record" "blink"))
      (ui/wait-for! #(= unlit (tr-text-fill "#timeline-record")))
      (counting 64.1)
      (ui/wait-for! #(not (tr-pseudo? "#timeline-record" "blink")))
      (ui/wait-for! #(= lit (tr-text-fill "#timeline-record")))
      (counting 64.6)
      (ui/wait-for! #(tr-pseudo? "#timeline-record" "blink")))
    (testing "with no fresh tick: steady orange"
      (counting 64.6 (- (System/nanoTime) 1000000000))
      (ui/wait-for! #(not (tr-pseudo? "#timeline-record" "blink")))
      (is (tr-pseudo? "#timeline-record" "count-in"))
      (ui/wait-for! #(= lit (tr-text-fill "#timeline-record"))))
    (testing "once the pass records: red, though the session still names its count-in's beat"
      (tr-tick! show-id 16.1 {:session sid :key k :state :recording :count-in-at 68.0 :current 1
                              :passes {1 {:start 16.0 :start-ms 0.0 :stamps {} :offsets {}}}})
      (ui/wait-for! #(not (tr-pseudo? "#timeline-record" "count-in")))
      (is (not (tr-pseudo? "#timeline-record" "blink")))
      (ui/wait-for! #(= (tr-theme-fill :red) (tr-text-fill "#timeline-record"))))))

(deftest readout-counts-in-only-for-app-states-session-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        sid (tr-session! show-id {:start {:mode :stopped :at-global-beat 68.0}})
        counting (fn [session at] (tr-tick! show-id nil {:session session :key (shows/play-key show-id) :state :count-in
                                                          :count-in-at at :global-beats 64.5}))
        counts-in? #(str/starts-with? (str (ui/node-text "#timeline-readout")) "-")]
    (counting sid 68.0)
    (ui/wait-for! #(= "-0.4" (ui/node-text "#timeline-readout")))
    (testing "a stale tick names a session app state has dropped: the position, as the ● and ● REC show"
      (events/write-state! assoc-in [:recording :session] nil)
      (counting sid 68.0)
      (ui/wait-for! #(not (counts-in?)))
      (is (not (tr-pseudo? "#timeline-record" "count-in"))))))

(defn- tr-shown
  []
  (ui/on-fx-thread #(.get (.getProperties ^Node (ui/query "#timeline-record-overlay"))
                          :laser-show.views.components.visual-editors.timeline.recording/shown)))

(defn- tr-hit-log
  [ended?]
  (cond-> [{:seq 1 :t 0 :kind :press :role :hit :src :pad}
           (assoc (recording/voice-entry (tr-state) :hit {:cell (tg/ck 0 0) :run :r1 :mode :decay}) :seq 2 :t 0 :cause 1)]
    ended? (into [{:seq 3 :t 0 :kind :release :role :hit} {:seq 4 :t 0 :kind :voice-end :run :r1}])))

(deftest overlay-draws-each-clip-as-it-grows-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        _ (events/write-state! assoc-in [:recording :log] (tr-hit-log false))
        sid (tr-session! show-id {:live {:r1 [0 0]}})
        rec (fn [stamps] {:session sid :key (shows/play-key show-id) :current 1 :state :recording
                          :stamped-to (reduce max 0 (keys stamps))
                          :passes {1 {:start 0.5 :start-ms 0.0 :stamps stamps :offsets {}}}})
        spans #(mapcat :spans (tr-shown))
        hit-clip (fn [] (some #(when (and (= :group (:type %)) (= :hit (:role %))) %) (spans)))]
    (tr-tick! show-id 1.5 (rec {1 0.5 2 0.5}))
    (ui/wait-for! #(some? (hit-clip)))
    (is (= [0.5 1.0 true] ((juxt :timeline/start :timeline/duration :open?) (hit-clip))) "from its press's stamp to the playhead")
    (is (some #(= [:press :hit 0.5] ((juxt :type :role :timeline/start) %)) (spans)) "its press, a tick at its stamp")
    (tr-tick! show-id 2.5 (rec {1 0.5 2 0.5}))
    (ui/wait-for! #(= 2.0 (:timeline/duration (hit-clip))))
    (testing "its decay's end closes it where the clock stamped it"
      (events/write-state! assoc-in [:recording :log] (tr-hit-log true))
      (tr-tick! show-id 3.0 (rec {1 0.5 2 0.5 3 0.62 4 1.536}))
      (ui/wait-for! #(not (:open? (hit-clip))))
      (is (= [0.5 (- 1.536 0.5)] ((juxt :timeline/start :timeline/duration) (hit-clip)))))
    (testing "nothing for another show's session"
      (events/write-state! assoc-in [:recording :session :show-id] (random-uuid))
      (ui/wait-for! #(empty? (spans))))))

(defn- tr-pixels
  [selector]
  (let [px (ui/node-pixels selector)]
    [(:width (meta px)) px]))

(defn- tr-channel-gap
  ^long [^long a ^long b]
  (reduce max 0 (map (fn [shift] (Math/abs (- (bit-and (bit-shift-right a shift) 0xff) (bit-and (bit-shift-right b shift) 0xff))))
                     [0 8 16 24])))

(defn- tr-gaps
  [[w pa] [_ pb] top bottom]
  (for [y (range top bottom) x (range w)
        :let [i (+ (* (long y) (long w)) (long x))]]
    [x y (tr-channel-gap (pa i) (pb i))]))

(defn- tr-in?
  [[rx ry rw rh] x y]
  (and (<= (double rx) (double x)) (< (double x) (+ (double rx) (double rw)))
       (<= (double ry) (double y)) (< (double y) (+ (double ry) (double rh)))))

(defn- tr-drawn-then-written
  [show-id sid report n]
  (let [show (get-in (tr-state) (shows/show-path show-id))
        rows (layout/rows (:tracks show) (:items show))
        hit (:id (tr-track show-id "HIT"))
        top (+ (:ruler-h layout/metrics) (long (:y (some #(when (= :folder (:kind %)) %) rows))))
        bottom (let [r (some #(when (= hit (:id %)) %) rows)] (+ (:ruler-h layout/metrics) (long (:y r)) (long (:h r))))
        lanes #(:value (ui/on-fx-thread (fn [] (.get (.getProperties ^Node (ui/query "#timeline-canvas"))
                                                    :laser-show.views.components.visual-editors.canvas-interaction/props))))]
    (tr-tick! show-id 2.0 nil)
    (ui/sync-fx!)
    (let [blank (tr-pixels "#timeline-lanes")
          _ (tr-tick! show-id 2.0 {:session sid :key (shows/play-key show-id) :current nil :state :waiting
                                   :stamped-to (reduce max 0 (keys (:stamps report))) :passes {} :reports {1 report}})
          _ (ui/wait-for! #(= n (count (mapcat :spans (tr-shown)))))
          _ (ui/sync-fx!)
          before (tr-pixels "#timeline-lanes")]
      (events/write-state! (fn [s] (:state (recording-takes/write-pass s report))))
      (tr-tick! show-id 2.0 nil)
      (ui/wait-for! #(some :take/source (get-in (lanes) [:cue :items])))
      (ui/wait-for! #(not (ui/visible? "#timeline-record-overlay")))
      (ui/sync-fx!)
      {:blank blank :before before :after (tr-pixels "#timeline-lanes") :top top :bottom bottom :lanes (lanes)})))

(defn- tr-written-rect
  [{:keys [view rows cue]} track-id type]
  (layout/clip-rect view
                    (some #(when (and (= :track (:kind %)) (= track-id (:id %))) %) rows)
                    (some #(when (and (= track-id (:track-id %)) (= type (:type %)) (:take/source %)) %) (:items cue))))

(defn- tr-label-rect
  [[x y w h]]
  [(+ (double x) 4.0) y (- (double w) 8.0) h])

(defn- tr-same-once-written
  [{:keys [blank before after top bottom]} {:keys [drawn loose]} what]
  (let [bound (fn [x y] (if (some #(tr-in? % x y) loose) 2 1))
        over (filterv (fn [[x y gap]] (> (long gap) (long (bound x y)))) (tr-gaps before after top bottom))]
    (is (< top bottom))
    (is (some (fn [[x y gap]] (and (pos? (long gap)) (tr-in? drawn x y))) (tr-gaps blank before top bottom))
        "the overlay draws the closed pass, not yet written, where its write lays it")
    (is (= (first before) (first after)))
    (is (empty? over)
        (str what " look the same once written: " (count over) " pixels differ by more, by up to "
             (reduce max 0 (map peek over)) ", first [x y gap] " (pr-str (take 3 over))))))

(defn- tr-hit-pass-looks-as-drawn
  [muted? what]
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        hit (:id (tr-track show-id "HIT"))
        _ (events/write-state! assoc-in (conj (shows/show-path show-id) :timeline/length) 32.0)
        _ (when muted?
            (events/write-state! update-in (shows/show-path show-id) model/apply-op {:op :set-track-muted :track-id hit :muted? true}))
        _ (events/write-state! assoc-in [:recording :log] (tr-hit-log true))
        sid (tr-session! show-id {:mode :overdub :stop {:t 0 :why :stop}})
        report {:event/type :recording/pass-ended :session sid :show-id show-id :pass 1 :span [0.5 2.0]
                :loop? false :ended :stop :last? true :stamps {1 0.5 2 0.5 3 0.62 4 1.536}
                :offsets {} :beat-offset 0.0 :samples {}}
        pixels (tr-drawn-then-written show-id sid report 2)
        label (tr-label-rect (tr-written-rect (:lanes pixels) hit :group))]
    (tr-same-once-written pixels {:drawn label :loose [label]} what)))

(deftest ^:os-specific a-written-pass-looks-as-it-was-drawn-test
  (tr-hit-pass-looks-as-drawn false "the HIT row and its folder's summary bars"))

(deftest ^:os-specific a-muted-tracks-pass-looks-as-it-was-drawn-test
  (testing "the overlay dims a muted track's items, as the lanes do"
    (tr-hit-pass-looks-as-drawn true "the muted HIT row and its folder's summary bars")))

(defn- tr-fader-track!
  [show-id]
  (let [hit (:id (tr-track show-id "HIT"))]
    (events/write-state! update-in (shows/show-path show-id) model/apply-op {:op :set-track-input :track-id hit :roles #{:fader-1}})
    hit))

(deftest overlay-draws-a-fader-as-it-records-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        _ (tr-fader-track! show-id)
        sid (tr-session! show-id {})
        rec (fn [samples] {:session sid :key (shows/play-key show-id) :current 1 :state :recording :stamped-to 0
                           :passes {1 {:start 0.5 :start-ms 0.0 :stamps {} :offsets {} :samples samples}}})
        curve (fn [] (some #(when (= :automation (:type %)) %) (mapcat :spans (tr-shown))))]
    (tr-tick! show-id 2.0 (rec {:slider-1 [[0.5 0.2] [1.0 0.9] [1.5 0.3]]}))
    (ui/wait-for! #(some? (curve)))
    (is (= [:slider-1 :fader-1 "Intensity" 0.5 1.5 true [[0.0 0.2] [0.5 0.9] [1.0 0.3]]]
           ((juxt :slot :role :name :timeline/start :timeline/duration :open? :points) (curve)))
        "fader 1's curve from the pass's start to the playhead, its points the pass's samples")
    (tr-tick! show-id 3.0 (rec {:slider-1 [[0.5 0.2] [1.0 0.9] [1.5 0.3] [2.5 0.6]]}))
    (ui/wait-for! #(= 2.5 (:timeline/duration (curve))))
    (is (= [2.0 0.6] (peek (:points (curve)))) "it grows with the samples")
    (testing "nothing while the fader hasn't moved: the write makes no curve of it"
      (tr-tick! show-id 3.5 (rec {:slider-1 [[0.5 0.4]]}))
      (ui/wait-for! #(nil? (curve))))))

(deftest overlay-draws-a-fader-on-its-master-lane-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        _ (tr-fader-track! show-id)
        _ (events/dispatch! {:event/type :timeline/show-master-lane :show-id show-id :slot :slider-1})
        _ (ui/wait-for! #(some? (ui/query "#timeline-lane-kind-envelope-master-slider-1")))
        sid (tr-session! show-id {})
        rec (fn [samples] {:session sid :key (shows/play-key show-id) :current 1 :state :recording :stamped-to 0
                           :passes {1 {:start 0.5 :start-ms 0.0 :stamps {} :offsets {} :samples samples}}})
        run (fn [] (some #(when (= :slider-1 (:param %)) %) (mapcat :runs (tr-shown))))
        spans (fn [] (filter #(= :automation (:type %)) (mapcat :spans (tr-shown))))
        x (fn [beat] (layout/beat->x (:view (ui/on-fx-thread #(.getUserData ^Node (ui/query "#timeline-record-overlay")))) beat))]
    (tr-tick! show-id 2.0 (rec {:slider-1 [[0.5 0.2] [1.0 0.9] [1.5 0.3]]}))
    (ui/wait-for! #(some? (run)))
    (let [{:keys [lane n from to]} (run)]
      (is (= [[:master-envelope :slider-1] 4] [lane n]))
      (is (= [(x 0.5) (x 2.0)] [(first from) (first to)]) "from the pass's start, held to the playhead")
      (is (< (double (second to)) (double (second from))) "0.3 above 0.2"))
    (is (empty? (spans)) "and not on the armed track too")
    (testing "the lane hidden: on the armed track"
      (events/dispatch! {:event/type :timeline/hide-master-lane :show-id show-id :slot :slider-1})
      (ui/wait-for! #(seq (spans)))
      (is (nil? (run))))))

(deftest ^:os-specific a-written-fader-writes-master-automation-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        _ (events/write-state! assoc-in (conj (shows/show-path show-id) :timeline/length) 32.0)
        _ (tr-fader-track! show-id)
        sid (tr-session! show-id {:mode :overdub :stop {:t 0 :why :stop}})
        report {:event/type :recording/pass-ended :session sid :show-id show-id :pass 1 :span [0.5 2.0]
                :loop? false :ended :stop :last? true :stamps {} :offsets {} :beat-offset 0.0
                :samples {:slider-1 [[0.5 0.2] [1.0 0.9] [1.5 0.3] [2.0 0.3]]}}]
    (events/dispatch! report)
    (ui/wait-for! #(seq (get-in (tr-state) (conj (shows/show-path show-id) :master :automation :slider-1))))
    (let [pts (get-in (tr-state) (conj (shows/show-path show-id) :master :automation :slider-1))]
      (is (= [[0.5 0.2] [1.0 0.9] [1.5 0.3] [2.0 0.3]] pts)))))

(defn- tr-saved-states
  [^javafx.scene.canvas.Canvas canvas]
  (ui/on-fx-thread
   #(let [field (doto (.getDeclaredField javafx.scene.canvas.GraphicsContext "stateStack") (.setAccessible true))]
      (.size ^java.util.Collection (.get field (.getGraphicsContext2D canvas))))))

(deftest overlay-restores-its-clip-when-a-draw-throws-test
  (let [show-id (tr-open!)
        _ (tr-add-tracks! show-id)
        _ (events/write-state! assoc-in [:recording :log] (tr-hit-log true))
        sid (tr-session! show-id {})
        session (get-in (tr-state) [:recording :session])
        rec {:session sid :key (shows/play-key show-id) :current 1 :state :recording :stamped-to 4
             :passes {1 {:start 0.5 :start-ms 0.0 :stamps {1 0.5 2 0.5 3 0.62 4 1.536} :offsets {}}}}
        [_ passes] (recording-takes/draw-passes nil {:session session :log (get-in (tr-state) [:recording :log]) :written #{}} rec 2.0)
        hit (:id (tr-track show-id "HIT"))
        row {:id hit :kind :track :y 0 :h 36}
        data {:session session :mode :replace :view {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 400.0 :height 200.0}
              :targets [{:row row :roles #{:hit} :opts {:color "not a colour" :dimmed? false}}]}
        canvas (ui/on-fx-thread #(javafx.scene.canvas.Canvas. 400.0 200.0))
        draw! #(ui/on-fx-thread
                (fn [] (try (#'rec-view/draw-passes! canvas data passes {})
                            :drew
                            (catch IllegalArgumentException _ :threw))))]
    (is (= [:threw :threw :threw] (repeatedly 3 draw!)))
    (is (zero? (long (tr-saved-states canvas))) "each throw still restored the clip it opened")))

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

(deftest perform-tab-counts-in-then-records-test
  (let [show-id (tr-open!)
        rec-text #(let [labels (ui/query-all "#vibe-rec")]
                    (ui/on-fx-thread (fn [] (str (some-> ^Labeled (first labels) .getText)))))]
    (tr-add-tracks! show-id)
    (events/dispatch! {:event/type :recording/set-option :key :count-in :value 1})
    (events/dispatch! {:event/type :ui/set-active-tab :tab-id :perform})
    (ui/wait-for! #(ui/visible? "#vibe-header"))
    (show-time/set-clock-running! true)
    (try
      (fixtures/with-clock
       (fn [_]
         (events/dispatch! {:event/type :recording/toggle :show-id show-id})
         (testing "from a stop, with the clock running: ● COUNT-IN on the Perform tab while the tick counts in, the ● orange"
           (ui/wait-for! #(= :count-in (:state (:recording (show-time/latest)))))
           (ui/wait-for! #(str/starts-with? (rec-text) "● COUNT-IN · "))
           (ui/wait-for! #(tr-pseudo? "#timeline-record" "count-in")))
         (testing "then ● REC once the tick's pass records, and the ● red, though the session keeps its count-in's beat"
           (ui/wait-for! 10000 #(= :recording (:state (:recording (show-time/latest)))))
           (is (some? (get-in (tr-state) [:recording :session :start :at-global-beat])))
           (ui/wait-for! #(str/starts-with? (rec-text) "● REC · "))
           (ui/wait-for! #(not (tr-pseudo? "#timeline-record" "count-in")))
           (is (str/includes? (rec-text) (shows/title (get-in (tr-state) (shows/show-path show-id))))))
         (events/dispatch! {:event/type :recording/toggle :show-id show-id})
         (ui/wait-for! 8000 #(nil? (get-in (tr-state) [:recording :session])))))
      (finally (show-time/set-clock-running! false)))))

(deftest learn-record-control-test
  (let [show-id (tr-open!)]
    (is (some? show-id))
    (tr-fire-record-item! "timeline-record-learn")
    (ui/wait-for! #(= {:type :record} (get-in (tr-state) [:ui :input-learn :active :target-action])))
    (let [^MenuButton menu (ui/query "#timeline-record-menu")]
      (is (ui/on-fx-thread #(some (fn [^MenuItem i] (and (= "timeline-record-clear" (.getId i)) (.isDisable i))) (.getItems menu)))
          "nothing learned yet: nothing to clear"))
    (ui/wait-for! #(ui/on-fx-thread (fn [] (some (fn [^MenuItem i] (and (= "timeline-record-cancel-learn" (.getId i)) (not (.isDisable i))))
                                                 (.getItems ^MenuButton (ui/query "#timeline-record-menu"))))))
    (tr-fire-record-item! "timeline-record-cancel-learn")
    (ui/wait-for! #(nil? (get-in (tr-state) [:ui :input-learn :active])))))

(deftest audience-mark-test
  (let [show-id (tr-open!)
        track (:id (first (filter model/leaf-track? (tree-seq #(= :group (:type %)) :items
                                                             {:type :group :items (get-in (tr-state) (conj (shows/show-path show-id) :tracks))}))))
        clip {:id #uuid "00000000-0000-4000-8000-00000000c10d" :type :group :enabled? true :name "Shapes · Cue 1.1"
              :target :crowd :track-id track :timeline/start 0.0 :timeline/duration 2.0
              :items [{:id #uuid "00000000-0000-4000-8000-00000000c10e" :type :preset :preset-id :circle :enabled? true}]
              :recorded {:role :hit :voice :hit :cell (tg/ck 0 0) :vibe :vibe-1 :session :s :pass 1 :allow-audience? false}}]
    (events/write-state! update-in (conj (shows/show-path show-id) :items) conj clip)
    (let [ids #(timeline-subs/audience-clip-ids (tr-state) (get-in (tr-state) (conj (shows/show-path show-id) :items)))
          canvas-ids #(ui/on-fx-thread
                       (fn [] (get-in (.get (.getProperties ^javafx.scene.Node (ui/query "#timeline-canvas"))
                                            :laser-show.views.components.visual-editors.canvas-interaction/props)
                                      [:value :audience-ids])))]
      (ui/wait-for! #(contains? (canvas-ids) (:id clip)))
      (is (= #{(:id clip)} (ids) (canvas-ids))
          "a recorded clip whose vibe kept to the lasers but whose target now reaches the crowd is marked, on the lanes canvas"))))

(deftest ^:os-specific f9-records-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (tr-add-tracks! show-id)
    (ui/focus! robot "#timeline-length")
    (ui/fill! robot "#timeline-length" "48")
    (ui/press! robot KeyCode/F9)
    (ui/wait-for! #(= show-id (get-in (tr-state) [:recording :session :show-id])))
    (testing "the canvas takes the keyboard, the number half typed applied"
      (let [canvas (ui/first-node "#timeline-canvas")]
        (ui/wait-for! #(ui/on-fx-thread (fn [] (identical? canvas (.getFocusOwner (.getScene canvas)))))))
      (ui/wait-for! #(= 48.0 (get-in (tr-state) (conj (shows/show-path show-id) :timeline/length)))))))

(deftest capture-button-keeps-what-was-played-test
  (let [robot (ui/robot)
        show-id (tr-open!)]
    (ui/assert-disabled! "#timeline-record-capture")
    (tr-add-tracks! show-id)
    (fixtures/with-clock
      (fn [_]
        (ui/wait-for! #(ui/enabled? "#timeline-record-capture"))
        (is (str/includes? (str (tr-tooltip "#timeline-record-capture")) "the look and the faders only Record takes")
            "it keeps the pads, not the look or the faders: the always-on log holds neither")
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

(def ^:private tr-auto-show-id #uuid "00000000-0000-4000-8000-00000000a601")
(def ^:private tr-t1 #uuid "00000000-0000-4000-8000-00000000a6f1")
(def ^:private tr-e8 #uuid "00000000-0000-4000-8000-00000000a6e8")
(def ^:private tr-e1 #uuid "00000000-0000-4000-8000-00000000a6e1")

(def ^:private tr-auto-show
  (model/normalize-timeline-cue
   {:name "Automation" :editor-type :timeline :timeline/length 16.0
    :tracks [{:id tr-t1 :type :track :name "Track 1"
              :effects [{:id tr-e8 :effect-id :saturation :enabled? true :params {:amount 1.0}
                         :automation {:amount [[0.0 0.25] [16.0 0.75]]}}]}
             {:id :t2 :type :track :name "Track 2"}]
    :items [{:id :c1 :type :preset :preset-id :circle :track-id tr-t1 :enabled? true :params {}
             :timeline/start 0.0 :timeline/duration 16.0 :effects []}
            {:id :c2 :type :preset :preset-id :circle :track-id :t2 :enabled? true :params {}
             :timeline/start 4.0 :timeline/duration 4.0
             :effects [{:id tr-e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0 :uniform? false}
                        :automation {:x-scale [[0.0 0.55]]}}]}]}))

(defn- tr-amount-pts []
  (get-in (tr-state) (conj (shows/show-path tr-auto-show-id) :tracks 0 :effects 0 :automation :amount)))

(deftest overlay-draws-a-touch-as-it-records-test
  (let [_ (show-editor/open-show! tr-auto-show-id tr-auto-show)
        _ (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id tr-auto-show-id})
        _ (ui/wait-for! #(true? (get-in (tr-state) [:ui :timeline-editor tr-auto-show-id :automation-mode?])))
        sid (tr-session! tr-auto-show-id {})
        rec (fn [runs] {:session sid :key (shows/play-key tr-auto-show-id) :current 1 :state :recording :stamped-to 0
                        :passes {1 {:start 0.5 :start-ms 0.0 :stamps {} :offsets {} :samples {}}}
                        :param {:runs runs}})
        amount (fn [points] {[tr-e8 :amount] [{:from 1.0 :points points :open? true}]})
        runs (fn [] (mapcat :runs (tr-shown)))
        x (fn [beat] (layout/beat->x (:view (ui/on-fx-thread #(.getUserData ^Node (ui/query "#timeline-record-overlay")))) beat))]
    (tr-tick! tr-auto-show-id 2.0 (rec (amount [[1.0 0.25] [1.5 0.5]])))
    (ui/wait-for! #(seq (runs)))
    (let [[{:keys [lane param n]}] (runs)]
      (is (= [[:track-envelope tr-t1 tr-e8 :amount] [tr-e8 :amount]] [lane param]) "on its inline track envelope lane")
      (is (= 2 n)))
    (tr-tick! tr-auto-show-id 2.5 (rec (amount [[1.0 0.25] [1.5 0.5] [2.0 0.9]])))
    (ui/wait-for! #(= 3 (:n (first (runs)))))
    (let [{[x0 y0] :from [x2 y2] :to} (first (runs))]
      (is (< x0 x2) "it grows with the samples")
      (is (< y2 y0) "a higher value higher up"))
    (testing "a typed value's one point is drawn, as a dot"
      (tr-tick! tr-auto-show-id 3.0 (rec (amount [[2.5 0.4]])))
      (ui/wait-for! #(= 1 (:n (first (runs))))))
    (testing "on a clip's open envelope row, the move is drawn inside the clip only, as it will be written"
      (events/write-state! update-in [:ui :timeline-editor tr-auto-show-id] assoc :open-clips {:t2 :c2} :open-effects #{tr-e1})
      (tr-tick! tr-auto-show-id 10.0 (rec {[tr-e1 :x-scale] [{:from 1.0 :points [[2.0 0.6] [10.0 0.7]] :open? true}]}))
      (ui/wait-for! #(= [:envelope :c2 tr-e1 :x-scale] (:lane (first (runs)))))
      (is (= [(x 4.0) (x 8.0)] (:clip (first (runs)))) "c2's span, [4, 8)"))))

(deftest ^:os-specific recording-a-slider-move-writes-its-curve-test
  (let [robot (ui/robot)]
    (show-editor/open-show! tr-auto-show-id tr-auto-show)
    (ui/assert-visible! "#timeline-lanes")
    (events/dispatch! {:event/type :recording/set-option :key :count-in :value 0})
    (ui/wait-for! #(not (ui/enabled? "#timeline-record")))
    (ui/click! robot "#timeline-automation-arm")
    (ui/wait-for! #(true? (get-in (tr-state) [:recording :settings :automation-arm?])))
    (ui/wait-for! #(ui/enabled? "#timeline-record"))
    (events/dispatch! {:event/type :timeline/select-track :show-id tr-auto-show-id :track-id tr-t1})
    (ui/wait-for! #(some? (ui/query "#param-amount-slider")))
    (fixtures/with-clock
      (fn [_]
        (ui/click! robot "#timeline-record")
        (ui/wait-for! 8000 #(some? (:current (:recording (show-time/latest)))))
        (let [^javafx.scene.control.Slider slider (ui/query "#param-amount-slider")]
          (ui/fire-mouse-at! slider MouseEvent/MOUSE_PRESSED 5 5)
          (doseq [v [0.6 1.2 1.8]]
            (Thread/sleep 250)
            (ui/on-fx-thread #(.setValue slider (double v))))
          (Thread/sleep 250)
          (ui/fire-mouse-at! slider MouseEvent/MOUSE_RELEASED 5 5))
        (ui/wait-for! #(nil? (get-in (tr-state) [:history :transaction])))
        (Thread/sleep 250)
        (ui/click! robot "#timeline-record")
        (ui/wait-for! 8000 #(nil? (get-in (tr-state) [:recording :session])))))
    (let [pts (tr-amount-pts)]
      (is (some #(= 0.9 (second %)) pts) "the slider's 1.8 of 0..2, written inline on track 1")
      (is (= [0.0 0.25] (first pts)) "nothing before the touch changed")
      (is (= [16.0 0.75] (peek pts)) "nor after it"))
    (is (nil? (get-in (tr-state) (conj (shows/show-path tr-auto-show-id) :tracks 0 :effects 0 :automation-off)))
        "recorded, not overridden")
    (is (= ["Record Automation"] (mapv :description (get-in (tr-state) [:history :undo-stack])))
        "one recording, one undo step: the press's moves are in it, as Live's")
    (is (not-any? :take-id (get-in (tr-state) (conj (shows/show-path tr-auto-show-id) :items))) "no take")))
