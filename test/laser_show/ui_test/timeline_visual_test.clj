(ns laser-show.ui-test.timeline-visual-test
  "Opt-in screenshots of the timeline editor, skipped unless LASER_SHOW_VISUAL=1 (clj
   -M:test-ui:<platform>:test-ui-headless timeline-screenshot): PNGs in
   test-output/timeline/ to review; it asserts nothing about pixels."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.input.mtc :as mtc]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.timeline.model :as model]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.application Platform]
           [javafx.stage Stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private out-dir "test-output/timeline/")

(defn- enabled? [] (= "1" (System/getenv "LASER_SHOW_VISUAL")))

(defn- resize-editor! [w h]
  (let [done (promise)]
    (Platform/runLater
     (fn []
       (doseq [^Window win (Window/getWindows)]
         (when (and (instance? Stage win) (some-> (.getTitle ^Stage win) (.startsWith "Timeline")))
           (.setWidth win (double w))
           (.setHeight win (double h))))
       (deliver done true)))
    @done
    (ui/sync-fx!)))

(def ^:private !show (atom nil))

(defn- cue [] (get-in (state/get-raw-state) [:chains :shows @!show]))

(defn- open-new-show!
  []
  (let [ids #(set (keys (get-in (state/get-raw-state) [:chains :shows])))
        before (ids)]
    (events/dispatch! {:event/type :shows/create})
    (ui/wait-for! #(seq (remove before (ids))))
    (reset! !show (first (remove before (ids))))
    (events/dispatch! {:event/type :shows/open-editor :show-id @!show})))

(defn- leaf-ids []
  (->> (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks (cue))})
       (filter #(= :track (:type %)))
       (map :id)))

(defn- shot! [name]
  (Thread/sleep 300)
  (ui/sync-fx!)
  (ui/screenshot! ".dialog-content" (str out-dir name ".png")))

(deftest ^:visual timeline-screenshot-baseline
  (if-not (enabled?)
    (is true "skipped: set LASER_SHOW_VISUAL=1 to take the screenshots")
    (do
      (open-new-show!)
      (ui/wait-for! #(some (fn [t] (and t (.startsWith ^String t "Timeline Editor"))) (ui/window-titles)))
      (resize-editor! 1400 820)
      (shot! "01-empty")
      (dotimes [_ 2] (events/dispatch! {:event/type :timeline/add-track :show-id @!show}))
      (ui/wait-for! #(= 3 (count (leaf-ids))))
      (let [[t1 t2 t3] (leaf-ids)]
        (doseq [[track preset start] [[t1 :circle 0.0] [t1 :star 2.0] [t1 :square 8.0]
                                      [t2 :line 4.0] [t2 :spiral 12.0]
                                      [t3 :triangle 0.0] [t3 :wave 6.0]]]
          (events/dispatch! {:event/type :timeline/add-preset-to-track :show-id @!show
                             :item-id preset :track-id track :start start}))
        (ui/wait-for! #(= 7 (count (:items (cue)))))
        (events/dispatch! {:event/type :timeline/apply-op :show-id @!show :op {:op :set-track-muted :track-id t3 :muted? true}})
        (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id @!show :beat 10.0})
        (events/dispatch! {:event/type :timeline/toggle-loop :show-id @!show})
        (events/dispatch! {:event/type :timeline/select-track :show-id @!show :track-id t2})
        (ui/wait-for! #(true? (get-in (cue) [:loop :enabled?])))
        (shot! "02-content")
        (events/write-state! assoc-in [:playback :active-cues [:show @!show]] {:run (random-uuid) :timeline? true})
        (show-time/publish! {:at-ns (System/nanoTime) :playing? true :cues [] :positions {[:show @!show] 6.0}})
        (ui/wait-for! #(= "2.3.1" (ui/node-text "#timeline-readout")))
        (shot! "03-playing")
        (events/write-state! update-in [:playback :active-cues] dissoc [:show @!show])
        (show-time/publish! {:at-ns (System/nanoTime) :playing? false :cues [] :positions {}})
        (when-not (get-in (state/get-raw-state) [:ui :timeline-prefs :add-panel :open?])
          (ui/click! (ui/robot) "#timeline-add-content"))
        (shot! "04-drawer")
        (events/dispatch! {:event/type :timeline/toggle-loop :show-id @!show})
        (events/dispatch! {:event/type :timeline/apply-op :show-id @!show :op {:op :set-tempo :bpm 120.0}})
        (ui/wait-for! #(false? (get-in (cue) [:loop :enabled?])))
        (shot! "05-end-marker")
        (events/dispatch! {:event/type :timeline/set-ruler-mode :mode :time})
        (shot! "06-time-ruler")
        (events/dispatch! {:event/type :timeline/clear-selection :show-id @!show})
        (events/dispatch! {:event/type :timeline/select-track :show-id @!show :track-id nil})
        (events/dispatch! {:event/type :timeline/apply-op :show-id @!show :op {:op :set-chase :source :mtc}})
        (ui/wait-for! #(= :mtc (:timeline/chase (cue))))
        (mtc/reset-decoder!)
        (doseq [b [0x00 0x10 0x21 0x30 0x40 0x50 0x60 0x72]]
          (mtc/on-quarter-frame! b))
        (show-clock/tick! (System/nanoTime))
        (ui/wait-for! #(ui/visible? "#timeline-mtc-rate-warning"))
        (shot! "07-mtc-chase")
        (mtc/reset-decoder!)
        (events/dispatch! {:event/type :timeline/apply-op :show-id @!show :op {:op :set-chase :source nil}})
        (let [circle (:id (first (:items (cue))))
              fx-def effects/get-effect]
          (events/dispatch! {:event/type :timeline/select-items :show-id @!show :ids #{circle}})
          (doseq [e [:scale :rotation]]
            (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id @!show
                               :item-id e :item (fx-def e) :target-item-id circle}))
          (ui/wait-for! #(= 2 (count (:effects (first (:items (cue)))))))
          (shot! "08-clip-effects")
          (events/dispatch! {:event/type :timeline/clear-selection :show-id @!show})
          (events/dispatch! {:event/type :timeline/select-track :show-id @!show :track-id t1})
          (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id @!show
                             :item-id :scale :item (fx-def :scale) :target-track-id t1})
          (ui/wait-for! #(ui/visible? ".tl-device"))
          (shot! "09-track-effects"))))))

(def ^:private lanes-show
  (model/normalize-timeline-cue
   {:name "Lanes" :editor-type :timeline :timeline/length 16.0
    :tracks [{:id :f :type :group :name "Folder" :collapsed? false
              :effects [{:id :fe :effect-id :set-hue :enabled? true :params {:hue 0.0}
                         :automation {:hue [[0.0 0.2] [12.0 0.8]]}}]
              :items [{:id :t :type :track :name "Track"
                       :effects [{:id :g :type :group :enabled? true
                                  :items [{:id :te :effect-id :scale :enabled? true :params {:x-scale 1.0}
                                           :automation {:x-scale [[0.0 0.5] [8.0 0.8 0.5] [16.0 0.5]]}}]}]}]}]
    :items [{:id :c :type :preset :preset-id :circle :track-id :t :enabled? true :params {} :effects []
             :timeline/start 4.0 :timeline/duration 8.0}]
    :master {:automation {:slider-1 [[0.0 1.0] [8.0 0.4] [16.0 1.0]]}}}))

(deftest ^:visual timeline-screenshot-lanes
  (if-not (enabled?)
    (is true "skipped: set LASER_SHOW_VISUAL=1 to take the screenshots")
    (let [id (random-uuid)]
      (show-editor/open-show! id lanes-show)
      (resize-editor! 1400 900)
      (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id id})
      (ui/wait-for! #(some? (ui/query "#timeline-lane-kind-envelope-master-slider-1")))
      (shot! "10-lanes"))))
