(ns laser-show.ui-test.keyframe-visual-test
  "Opt-in screenshots of the keyframe editor in its hosts, skipped unless
   LASER_SHOW_VISUAL=1 (clj -M:test-ui:<platform>:test-ui-headless keyframe-screenshot):
   PNGs in test-output/keyframes/ to review; it asserts nothing about pixels."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.events.core :as events]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.model :as model]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.keyframe-lane :as lane]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private out-dir "test-output/keyframes/")

(defn- enabled? [] (= "1" (System/getenv "LASER_SHOW_VISUAL")))

(defn- shot! [name]
  (Thread/sleep 300)
  (ui/sync-fx!)
  (ui/screenshot! ".dialog-content" (str out-dir name ".png")))

(defn- keyframed
  [effect-id settings frames]
  (let [params (effects/get-default-params effect-id)]
    {:id (random-uuid) :effect-id effect-id :enabled? true :params params
     :keyframe-modulator (merge {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                 :edge-behavior :clamp :normalize? true :repeats 1.0 :scroll 0.0
                                 :keyframes (mapv (fn [[position changed interpolation]]
                                                    {:position position :params (merge params changed)
                                                     :interpolation interpolation})
                                                  frames)}
                                settings)}))

(defn- scale
  [settings]
  (keyframed :scale settings [[0.0 {:x-scale 1.0 :y-scale 1.0} :linear]
                              [0.5 {:x-scale 3.0 :y-scale -1.0} :exp-decay]
                              [1.0 {:x-scale 0.0 :y-scale 1.0} :step]]))

(defn- warp-effect []
  (let [params (effects/get-default-params :warp)
        moved (fn [by] (into {} (map-indexed (fn [i [k v]] [k (+ v (* by (Math/sin i)))])) (sort-by key params)))]
    (keyframed :warp {} [[0.0 {} :ease-in-out]
                         [0.4 (moved 0.4) :exp-grow]
                         [1.0 (moved -0.2) :linear]])))

(defn- hue []
  (keyframed :set-hue {:loop-mode :once :edge-behavior :wrap}
             [[0.1 {:hue 30.0} :linear]
              [0.6 {:hue 300.0} :ease-in-out]
              [0.9 {:hue 120.0} :linear]]))

(defn- colours
  [settings]
  (keyframed :set-color settings [[0.0 {:red 1.0 :green 0.0 :blue 0.0} :linear]
                                  [0.35 {:red 0.0 :green 0.0 :blue 1.0} :ease-in-out]
                                  [0.7 {:red 1.0 :green 0.9 :blue 0.0} :step]
                                  [1.0 {:red 0.0 :green 1.0 :blue 0.4} :linear]]))

(defn- wait-for-panel! []
  (ui/wait-for! #(some? (ui/query ".keyframe-panel-actions"))))

(defn- close! [dialog-id]
  (events/dispatch! {:event/type :ui/close-dialog :dialog-id dialog-id})
  (ui/wait-for! #(nil? (ui/first-node ".keyframe-panel-actions"))))

(defn- in-effect-editor!
  [effect f]
  (events/write-state! tg/with-fx [0 0] {:active? false :items [effect]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (wait-for-panel!)
  (fixtures/select-keyframe! (:id effect) 1)
  (ui/wait-for! #(some (fn [text] (.startsWith ^String text "Selected: Keyframe 2")) (ui/texts ".keyframe-panel .label-secondary")))
  (f)
  (close! :effect-chain-editor))

(defn- open-cue-editor!
  [effect]
  (let [item-id (random-uuid)]
    (events/write-state! #(-> %
                              (tg/with-cue [0 0] {:items [{:type :preset :id item-id :preset-id :circle :enabled? true
                                                           :params {:radius 0.5 :num-points 64} :effects [effect]}]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{item-id} :last-selected-id item-id})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (events/dispatch! {:event/type :list/select-item :component-id [:item-effects 0 0] :item-id (:id effect) :mode :single})
    (wait-for-panel!)))

(defn- show-with
  [effect]
  (let [period (get-in effect [:keyframe-modulator :period])
        curves (:automation (:effect (keyframe-curves/converted effect period 120.0)))]
    (model/normalize-timeline-cue
     {:name "Keyframes" :editor-type :timeline :timeline/length (* 2.0 period)
      :tracks [{:id :t :type :track :name "Track" :effects [(assoc effect :automation curves)]}]
      :items [{:id :c :type :preset :preset-id :circle :track-id :t :enabled? true :params {} :effects []
               :timeline/start 0.0 :timeline/duration period}]})))

(defn- open-timeline-card!
  [effect]
  (let [id (show-editor/open-show! (random-uuid) (show-with effect))]
    (ui/set-size! (ui/stage-titled "Timeline") 1400 900)
    (when-not (ui/panel-shown? :timeline/detail)
      (events/dispatch! {:event/type :ui/toggle-panel :place :timeline-cue-editor :slot :bottom}))
    (events/dispatch! {:event/type :timeline/select-track :show-id id :track-id :t})
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id id})
    (events/dispatch! {:event/type :timeline/show-lane :show-id id :owner-id :t :effect-id (:id effect) :param-key :x-scale})
    (wait-for-panel!)))

(defn- open-pose-lane!
  [effect]
  (let [clip {:id :c :type :preset :preset-id :circle :track-id :t :enabled? true :params {}
              :timeline/start 1.0 :timeline/duration 10.0 :effects [effect]}
        id (show-editor/open-show! (random-uuid)
                                   (model/normalize-timeline-cue
                                    {:name "Colours" :editor-type :timeline :timeline/length 16.0
                                     :tracks [{:id :t :type :track :name "Track" :effects []}]
                                     :items [clip]}))]
    (ui/set-size! (ui/stage-titled "Timeline") 1400 900)
    (when-not (ui/panel-shown? :timeline/detail)
      (events/dispatch! {:event/type :ui/toggle-panel :place :timeline-cue-editor :slot :bottom}))
    (events/dispatch! {:event/type :timeline/select-items :show-id id :ids [:c] :mode :replace})
    (events/dispatch! {:event/type :timeline/toggle-clip-effects :show-id id :clip-id :c})
    (ui/wait-for! #(some? (ui/query (str "#timeline-effect-row-open-" (:id effect)))))
    (when-not (ui/query (str "#timeline-pose-lane-" (:id effect)))
      (events/dispatch! {:event/type :timeline/toggle-effect-row :show-id id :node-id (:id effect)}))
    (ui/wait-for! #(some? (ui/query (str "#timeline-pose-lane-" (:id effect)))))))

(defn- open-colour-lanes! []
  (let [hue (random-uuid)
        channels (random-uuid)
        amount (random-uuid)
        effect (fn [id effect-id params automation] {:id id :effect-id effect-id :enabled? true :params params :automation automation})
        clip {:id :c :type :preset :preset-id :circle :track-id :t :enabled? true :params {}
              :timeline/start 1.0 :timeline/duration 14.0
              :effects [(effect hue :set-hue {:hue 0.0} {:hue [[0.0 0.0] [5.0 0.9 :ease-in-out] [9.0 0.35] [11.0 0.35] [11.0 0.7] [14.0 0.7]]})
                        (effect channels :set-color {:red 1.0 :green 1.0 :blue 1.0} {:blue [[0.0 1.0] [7.0 0.1] [14.0 1.0]]})
                        (effect amount :hue-shift {:degrees {:type :sine :active? true :min -180.0 :max 180.0 :period 4.0}} nil)]}
        id (show-editor/open-show! (random-uuid)
                                   (model/normalize-timeline-cue
                                    {:name "Colour lanes" :editor-type :timeline :timeline/length 16.0
                                     :tracks [{:id :t :type :track :name "Track" :effects []}]
                                     :items [clip]}))]
    (events/dispatch! {:event/type :timeline/toggle-clip-effects :show-id id :clip-id :c})
    (doseq [effect-id [hue channels amount]]
      (ui/wait-for! #(some? (ui/query (str "#timeline-effect-row-open-" effect-id))))
      (events/dispatch! {:event/type :timeline/toggle-effect-row :show-id id :node-id effect-id}))
    (ui/wait-for! #(some? (ui/query (str "#timeline-wave-lane-" amount "-degrees"))))))

(deftest ^:visual keyframe-screenshot-tour
  (if-not (enabled?)
    (is true "skipped: set LASER_SHOW_VISUAL=1 to take the screenshots")
    (do
      (in-effect-editor! (scale {}) #(shot! "01-effect-editor-time"))
      (in-effect-editor! (scale {:driver :radial :moves :forward}) #(shot! "02-effect-editor-radial"))
      (open-cue-editor! (scale {}))
      (shot! "03-cue-editor")
      (ui/set-size! (ui/stage-titled "Cue Chain Editor") 960 640)
      (shot! "08-narrow")
      (close! :cue-chain-editor)
      (in-effect-editor! (warp-effect) #(shot! "05-warp"))
      (in-effect-editor! (hue) #(shot! "06-hue-once-wrap"))
      (in-effect-editor! (scale {}) (fn []
                                      (lane/hold! 0.5 0.55 0.65)
                                      (shot! "07-drag")
                                      (lane/release! 0.65)))
      (in-effect-editor! (colours {}) #(shot! "09-colours"))
      (in-effect-editor! (colours {:driver :pos-x :edge-behavior :wrap}) #(shot! "10-colours-across-the-shape"))
      (open-timeline-card! (scale {}))
      (shot! "04-timeline-card")
      (open-pose-lane! (colours {}))
      (shot! "11-colour-pose-lane")
      (open-colour-lanes!)
      (shot! "12-colour-lanes"))))
