(ns laser-show.ui-test.compact-editors-test
  "The visual editors are compact in every host, and each shows whole there. LASER_SHOW_VISUAL=1 also writes PNGs to
   test-output/compact-editors/."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control Control Labeled ScrollPane]
           [javafx.scene.input MouseEvent]
           [javafx.scene.layout Region VBox]
           [javafx.stage Stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private out-dir "test-output/compact-editors/")

(defn- visual? [] (= "1" (System/getenv "LASER_SHOW_VISUAL")))

(defn- timeline-visual-effects
  []
  (->> (effects/list-effects)
       (filter #(get-in % [:ui-hints :renderer]))
       (remove #(= :calibration (:category %)))
       (filter #(or (nil? (:scope %)) (contains? (:scope %) :item)))
       (sort-by :id)))

(defn- size-editor!
  [w h]
  (ui/on-fx-thread
   #(doseq [^Window win (Window/getWindows)]
      (when (and (instance? Stage win) (some-> (.getTitle ^Stage win) (.startsWith "Timeline")))
        (doto win (.setX 0.0) (.setY 0.0) (.setWidth (double w)) (.setHeight (double h))))))
  (ui/sync-fx!))

(defn- open-show-with-track!
  []
  (let [id (show-editor/new-show-from-cue! 0 0)
        track-id (:id (model/first-leaf-track (get-in (state/get-raw-state) (conj (shows/show-path id) :tracks))))]
    (size-editor! 1200 900)
    (when-not (ui/panel-shown? :timeline/detail)
      (events/dispatch! {:event/type :ui/toggle-panel :place :timeline-cue-editor :slot :bottom}))
    (events/dispatch! {:event/type :timeline/select-track :show-id id :track-id track-id})
    [id track-id]))

(defn- set-track-effects!
  [show-id track-id fx]
  (events/write-state! update-in (conj (shows/show-path show-id) :tracks)
                       (fn [tracks] (assoc-in (vec tracks) (conj (chains/find-path-by-id tracks track-id) :effects) fx))))

(defn- card ^Parent [] (ui/query ".tl-device"))

(defn- bounds-in-scene
  [^Node n]
  (let [b (.localToScene n (.getBoundsInLocal n))]
    {:x0 (.getMinX b) :y0 (.getMinY b) :x1 (.getMaxX b) :y1 (.getMaxY b)}))

(defn- within?
  [inner outer]
  (and (>= (+ (:x0 inner) 0.5) (:x0 outer)) (<= (- (:x1 inner) 0.5) (:x1 outer))
       (>= (+ (:y0 inner) 0.5) (:y0 outer)) (<= (- (:y1 inner) 0.5) (:y1 outer))))

(def ^:private reference-platform-spare-px
  12.0)

(defn- on-reference-platform? []
  (.contains (.toLowerCase (System/getProperty "os.name" "")) "mac"))

(defn- required-spare-px []
  (if (on-reference-platform?) reference-platform-spare-px 0.0))


(defn- fit-report
  []
  (ui/on-fx-thread
   (fn []
     (let [c (card)
           ^ScrollPane sp (.lookup c ".scroll-pane-base")
           viewport (bounds-in-scene (.lookup sp ".viewport"))
           editor (some-> (.lookup c ".visual-editor-compact") bounds-in-scene)
           canvases (mapv bounds-in-scene (.lookupAll c "Canvas"))]
       {:card (bounds-in-scene c)
        :viewport viewport
        :editor editor
        :canvases canvases
        :editor-shown? (boolean (and editor (within? editor viewport)))
        :canvases-shown? (every? #(within? % viewport) canvases)}))))

(defn- settled
  [report ok?]
  (try (ui/wait-for! #(ok? (report)))
       (catch clojure.lang.ExceptionInfo _ nil))
  (report))

(defn- shot! [n] (when (visual?) (ui/screenshot! ".tl-device" (str out-dir n ".png"))))

(deftest every-visual-editor-fits-its-timeline-card-test
  (let [[show-id track-id] (open-show-with-track!)]
    (doseq [{:keys [id name] :as e} (timeline-visual-effects)]
      (testing (str name " on a track")
        (set-track-effects! show-id track-id [])
        (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id show-id
                           :item-id id :item e :target-track-id track-id})
        (ui/wait-for! #(= name (ui/node-text "#timeline-device-name-0")))
        (ui/wait-for! #(some? (some-> (card) (.lookup ".scroll-pane-base"))))
        (let [r (settled fit-report (every-pred :editor-shown? :canvases-shown?))]
          (shot! (clojure.core/name id))
          (is (:editor-shown? r) (str name ": its compact editor isn't all in view in its card " r))
          (is (:canvases-shown? r) (str name ": a canvas isn't all in view in its card " r)))))))

(defn- track-params
  [show-id track-id]
  (-> (get-in (state/get-raw-state) (conj (shows/show-path show-id) :tracks))
      (model/find-track track-id)
      :effects first :params))

(defn- gesture!
  [[x0 y0] [x1 y1]]
  (let [canvas (ui/on-fx-thread #(.lookup (card) "Canvas"))
        size (ui/on-fx-thread #(let [b (.getLayoutBounds ^Node canvas)] [(.getWidth b) (.getHeight b)]))
        at (fn [[fx fy]] [(* fx (first size)) (* fy (second size))])
        [px py] (at [x0 y0])
        [qx qy] (at [x1 y1])]
    (ui/fire-mouse-at! canvas MouseEvent/MOUSE_PRESSED px py)
    (ui/fire-mouse-at! canvas MouseEvent/MOUSE_DRAGGED qx qy)
    (ui/fire-mouse-at! canvas MouseEvent/MOUSE_RELEASED qx qy)
    (ui/sync-fx!)))

(defn- near? [a b] (< (Math/abs (- (double a) (double b))) 1.0e-6))

(def ^:private full-scale-reach
  (- 0.5 (/ 30.0 280.0)))

(def ^:private full-scale-r-handle
  (+ 0.5 (* 0.4 full-scale-reach)))

(defn- full-scale-at-three-quarters?
  [params]
  (and (near? (/ 0.25 (* 0.4 full-scale-reach)) (:x-scale params))
       (near? 1.0 (:y-scale params))))

(def ^:private compact-warp-unit
  (/ (- 52.0 10.0) 1.1))

(defn- compact-warp-at
  [x y]
  [(/ (+ 58.0 (* x compact-warp-unit)) 116.0) (/ (- 52.0 (* y compact-warp-unit)) 116.0)])

(defn- compact-spatial-at
  [x y]
  (mapv #(/ % 116.0)
        (spatial-canvas/world-to-canvas x y 116.0 116.0 {:x-min -2.0 :x-max 2.0 :y-min -2.0 :y-max 2.0})))

(def ^:private compact-strip-share
  (/ 210.0 264.0))

(deftest compact-editors-keep-their-main-gesture-test
  (let [[show-id track-id] (open-show-with-track!)
        cases [[:set-hue [0.5 0.2] [0.75 0.2] #(near? 270.0 (:hue %))]
               [:hue-shift [0.5 0.5] [(- 0.5 (* 0.25 compact-strip-share)) 0.5] #(near? 90.0 (:degrees %))]
               [:rotation [0.5 0.5] [0.5 0.25] #(near? 90.0 (:angle %))]
               [:translate (compact-spatial-at 0.0 0.0) (compact-spatial-at 1.0 0.0) #(and (near? 1.0 (:x %)) (near? 0.0 (:y %)))]
               [:scale [full-scale-r-handle 0.5] [0.75 0.5] full-scale-at-three-quarters?]
               [:warp (compact-warp-at (/ 1.0 3.0) (/ -1.0 3.0)) (compact-warp-at 0.75 0.0)
                #(and (near? 0.75 (:x-2-1 %)) (near? 0.0 (:y-2-1 %)) (near? (/ 1.0 3.0) (:x-2-2 %)))]
               [:clip (compact-spatial-at 1.0 1.0) (compact-spatial-at 0.5 0.5) #(and (near? 0.5 (:x-max %)) (near? 0.5 (:y-max %)) (near? -1.0 (:x-min %)))]]]
    (doseq [[id from to ok?] cases
            :let [e (effects/get-effect id)]]
      (testing (:name e)
        (set-track-effects! show-id track-id [])
        (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id show-id
                           :item-id id :item e :target-track-id track-id})
        (ui/wait-for! #(some? (some-> (card) (.lookup ".visual-editor-compact"))))
        (gesture! from to)
        (is (ui/wait-for! #(ok? (track-params show-id track-id)))
            (str (:name e) " params after the gesture: " (track-params show-id track-id)))))))

(defn- window-root
  ^Parent [title-part]
  (some (fn [^Window w]
          (when (and (instance? Stage w) (some-> (.getTitle ^Stage w) (.contains ^String title-part)))
            (.getRoot (.getScene w))))
        (Window/getWindows)))

(defn- host-editor
  ^Node [^Parent root]
  (let [boxes #{"visual-editor" "card"}
        start (or (some #(when (not= "safety-canvas" (.getId ^Node %)) %) (.lookupAll root "Canvas"))
                  (.lookup root "#set-color-swatch"))]
    (loop [^Node n start]
      (cond (nil? n) nil
            (some boxes (.getStyleClass n)) n
            :else (recur (.getParent n))))))

(defn- open-cue-chain-on!
  [effect]
  (let [[item-id fx-id] (repeatedly 2 random-uuid)]
    (events/write-state! #(-> %
                              (tg/with-cue [0 0] {:items [{:type :preset :id item-id :preset-id :circle :enabled? true
                                                  :params {:radius 0.5 :num-points 64}
                                                  :effects [{:id fx-id :effect-id (:id effect) :enabled? true
                                                             :params (effects/get-default-params (:id effect))}]}]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{item-id} :last-selected-id item-id})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (events/dispatch! {:event/type :list/select-item :component-id [:item-effects 0 0] :item-id fx-id :mode :single})
    (ui/wait-for! #(some-> (window-root "Cue Chain") host-editor))))

(deftest compact-keyframes-fit-the-card-width-test
  (let [[show-id track-id] (open-show-with-track!)
        e (effects/get-effect :rotation)]
    (set-track-effects! show-id track-id [])
    (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id show-id
                       :item-id :rotation :item e :target-track-id track-id})
    (ui/wait-for! #(some? (some-> (card) (.lookup "#keyframe-enabled"))))
    (ui/click! (ui/robot) "#keyframe-enabled")
    (ui/wait-for! #(some? (some-> (card) (.lookup "#keyframe-period"))))
    (let [within-width? (fn [{:keys [viewport canvases]}]
                          (every? (fn [{:keys [x0 x1]}] (and (>= (+ x0 0.5) (:x0 viewport)) (<= (- x1 0.5) (:x1 viewport))))
                                  canvases))
          no-sideways? #(ui/on-fx-thread (fn [] (let [^ScrollPane sp (.lookup (card) ".scroll-pane-base")]
                                                   (<= (.getWidth (.getLayoutBounds (.getContent sp)))
                                                       (+ 0.5 (.getWidth (.getViewportBounds sp)))))))
          r (settled fit-report #(and (within-width? %) (no-sideways?)))]
      (shot! "rotation-keyframes")
      (is (within-width? r) (str "a canvas is wider than its card " r))
      (is (no-sideways?) "the card scrolls sideways"))))

(deftest the-keyframe-lane-shows-in-its-card-without-scrolling-test
  (let [[show-id track-id] (open-show-with-track!)]
    (set-track-effects! show-id track-id
                        [{:id (random-uuid) :effect-id :rotation :enabled? true :params {:angle 0.0}
                          :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop :edge-behavior :clamp
                                               :keyframes [{:position 0.0 :params {:angle 0.0}} {:position 1.0 :params {:angle 90.0}}]}}])
    (ui/wait-for! #(some? (some-> (card) (.lookup "#keyframe-lane"))))
    (is (ui/wait-for! #(ui/on-fx-thread
                        (fn [] (let [lane (.lookup (card) "#keyframe-lane")
                                     pane (.lookup (card) ".scroll-pane-base")
                                     in-scene (fn [^Node n] (.localToScene n (.getLayoutBounds n)))]
                                 (<= (.getMaxY (in-scene lane)) (.getMaxY (in-scene pane))))))))))

(defn- enclosing-scroll-pane
  ^ScrollPane [^Node n]
  (loop [^Node p (.getParent n)]
    (cond (nil? p) nil
          (instance? ScrollPane p) p
          :else (recur (.getParent p)))))

(defn- canvas-tooltip-owner
  ^Control [^Parent root]
  (if-let [picker (.lookup root "#set-color-picker")]
    picker
    (loop [^Node n (some #(when (not= "safety-canvas" (.getId ^Node %)) %) (.lookupAll root "Canvas"))]
      (cond (nil? n) nil
            (and (instance? Control n) (.getTooltip ^Control n)) n
            :else (recur (.getParent n))))))

(defn- room-below
  [^Node pane]
  (loop [^Node c pane
         room 0.0]
    (let [p (.getParent c)]
      (if (or (nil? p) (instance? ScrollPane p) (not (instance? Region p)))
        room
        (let [^Region p p
              inner-bottom (- (.getHeight p) (.getBottom (.getInsets p)))
              below (if (instance? VBox p)
                      (reduce max 0.0 (map (fn [^Node k] (.getMaxY (.getBoundsInParent k))) (.getChildrenUnmodifiable p)))
                      (.getMaxY (.getBoundsInParent c)))]
          (recur p (+ room (max 0.0 (- inner-bottom below)))))))))

(defn- host-report
  [^Parent root]
  (ui/on-fx-thread
   (fn []
     (let [editor (host-editor root)
           sp (some-> editor enclosing-scroll-pane)
           viewport (some-> sp (.lookup ".viewport") bounds-in-scene)
           b (some-> editor bounds-in-scene)
           texts (into #{} (keep #(when (instance? Labeled %) (.getText ^Labeled %))) (.lookupAll root "Label"))]
       {:editor b
        :viewport viewport
        :compact? (some? (.lookup root ".visual-editor-compact"))
        :title? (boolean (some #(and % (.startsWith ^String % "PARAMETERS:")) texts))
        :keyframe-header? (contains? texts "KEYFRAME ANIMATION")
        :tooltip (some-> (canvas-tooltip-owner root) .getTooltip .getText)
        :spare (when (and b viewport) (+ (- (:y1 viewport) (:y1 b)) (room-below sp)))
        :in-view? (boolean (and b viewport (within? b viewport)
                                (<= (required-spare-px) (+ (- (:y1 viewport) (:y1 b)) (room-below sp)))))}))))

(defn- effect-instance
  [id]
  {:id (random-uuid) :effect-id id :enabled? true :params (effects/get-default-params id)})

(defn- open-effect-chain-on!
  [e]
  (events/write-state! tg/with-fx [0 0] {:active? false :items [(effect-instance (:id e))]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some-> (window-root "Effects Chain") host-editor))
  (ui/sync-fx!)
  (window-root "Effects Chain"))

(defn- open-projector-on!
  [e]
  (let [fx (effect-instance (:id e))]
    (events/write-state! #(-> %
                              (assoc :projectors {:a {:name "Laser A" :host "10.0.0.1" :port 7255 :service-id 1
                                                      :enabled? true :zone-groups [] :exclude-from-all? false
                                                      :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
                              (assoc-in [:projector-ui :active-projector] :a)
                              (assoc-in [:chains :projector-effects :a :items] [fx])
                              (assoc-in [:list-ui [:projector-effects :a]] {:selected-ids #{(:id fx)} :last-selected-id (:id fx)})))
    (events/dispatch! {:event/type :ui/set-active-tab :tab-id :projectors})
    (let [column #(some-> (ui/main-window) .getScene .getRoot (.lookup "#projector-column-right"))]
      (ui/wait-for! #(some-> (column) host-editor))
      (column))))

(defn- close-dialogs! []
  (doseq [d [:cue-chain-editor :effect-chain-editor :timeline-cue-editor]]
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id d}))
  (events/flush!))

(def ^:private hosts
  [{:host "timeline-card" :size :compact
    :effects timeline-visual-effects
    :open (fn [e] (let [[show-id track-id] (open-show-with-track!)]
                    (set-track-effects! show-id track-id [])
                    (events/dispatch! {:event/type :timeline/add-effect-to-item :show-id show-id
                                       :item-id (:id e) :item e :target-track-id track-id})
                    (ui/wait-for! #(some-> (card) host-editor))
                    (card)))}
   {:host "cue-chain-editor" :size :compact
    :effects timeline-visual-effects
    :open (fn [e] (open-cue-chain-on! e) (window-root "Cue Chain"))}
   {:host "effect-chain-editor" :size :compact
    :effects timeline-visual-effects
    :open open-effect-chain-on!}
   {:host "projectors-tab" :size :compact
    :effects #(map effects/get-effect [:corner-pin :rgb-curves])
    :open open-projector-on!}])

(deftest ^:os-specific every-host-shows-its-whole-editor-at-its-default-size-test
  (doseq [{:keys [host size effects open]} hosts
          {:keys [id name] :as e} (effects)]
    (testing (str name " in " host)
      (let [root (open e)
            r (settled #(host-report root)
                       (fn [r] (and (:in-view? r)
                                    (= (= :full size) (:title? r) (:keyframe-header? r)))))]
        (when (visual?)
          (ui/screenshot! nil (str out-dir "hosts/" host "/" (clojure.core/name id) ".png")))
        (is (:in-view? r) (str name " in " host " doesn't leave " (required-spare-px) " px spare: " r))
        (is (= (= :compact size) (:compact? r)) (str name " in " host " is " (if (:compact? r) "compact" "full")))
        (when (= :compact size)
          (is (seq (:tooltip r)) (str name " in " host ": its hint, as a tooltip")))
        (when (and (= "projectors-tab" host) (= :corner-pin id))
          (is (= "Drag corners to adjust output geometry" (:tooltip r)) "the tab's own hint"))
        (when-not (= "projectors-tab" host)
          (is (= (= :full size) (:title? r) (:keyframe-header? r))
              (str name " in " host ": the PARAMETERS title and KEYFRAME ANIMATION header only at full size " r)))
        (close-dialogs!)))))

(deftest each-timeline-card-keeps-its-own-selected-keyframe-test
  (let [[show-id track-id] (open-show-with-track!)
        keyframed (fn [amounts]
                    {:id (random-uuid) :effect-id :intensity :enabled? true :params {:amount 1.0}
                     :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                          :keyframes (mapv (fn [p v] {:position p :params {:amount v} :interpolation :linear})
                                                           [0.0 0.5 1.0] amounts)}})
        labels #(ui/texts ".tl-device .keyframe-panel-actions .label-secondary")
        amounts (fn [] (mapv #(mapv (comp :amount :params) (get-in % [:keyframe-modulator :keyframes]))
                             (:effects (model/find-track (get-in (state/get-raw-state) (conj (shows/show-path show-id) :tracks))
                                                         track-id))))]
    (set-track-effects! show-id track-id [(keyframed [0.1 0.2 0.3]) (keyframed [0.4 0.5 0.6])])
    (is (ui/wait-for! #(= ["Selected: Keyframe 1 @ 0%" "Selected: Keyframe 1 @ 0%"] (labels))))
    (let [^Node canvas (second (ui/query-all "#keyframe-lane"))
          middle (ui/on-fx-thread #(/ (.getWidth (.getLayoutBounds canvas)) 2.0))]
      (ui/fire-mouse-at! canvas MouseEvent/MOUSE_PRESSED middle 100.0)
      (ui/fire-mouse-at! canvas MouseEvent/MOUSE_RELEASED middle 100.0))
    (is (ui/wait-for! #(= ["Selected: Keyframe 1 @ 0%" "Selected: Keyframe 2 @ 50%"] (labels)))
        "the second card's, not the first's")
    (is (= [[0.1 0.2 0.3] [0.4 0.5 0.6]] (amounts)))))
