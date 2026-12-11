(ns laser-show.ui-test.compact-editors-test
  "The visual editors are compact unless their host gives :size :full, which
   only a host whose full editor fits its default size does (the pattern
   window). Each effect with a visual editor shows its whole editor in each
   host that offers it: a timeline track's card, the cue chain and effect
   chain editors, the pattern window and the projectors tab
   (plans/2026-12-09-timeline-ui/compact-editors-as-built.md@21f122b7). With
   LASER_SHOW_VISUAL=1 it also writes PNGs to test-output/compact-editors/."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.events.core :as events]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.core :as state]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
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
       (remove :hidden?)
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
    (when-not (get-in (state/get-raw-state) [:ui :timeline-prefs :inspector-open?])
      (events/dispatch! {:event/type :timeline/toggle-inspector}))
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

(deftest compact-editors-keep-their-main-gesture-test
  (let [[show-id track-id] (open-show-with-track!)
        cases [[:set-hue [0.5 0.2] [0.75 0.2] #(near? 270.0 (:hue %))]
               [:hue-shift [0.5 0.5] [0.25 0.5] #(near? 90.0 (:degrees %))]
               [:rotation [0.5 0.5] [0.5 0.25] #(near? 90.0 (:angle %))]
               [:translate [0.5 0.5] [0.75 0.5] #(and (near? 1.0 (:x %)) (near? 0.0 (:y %)))]
               [:scale [full-scale-r-handle 0.5] [0.75 0.5] full-scale-at-three-quarters?]
               [:smart-size [full-scale-r-handle 0.5] [0.75 0.5] full-scale-at-three-quarters?]]]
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
                  (.lookup root "#set-color-swatch")
                  (.lookup root "#zone-pattern-visual")
                  (.lookup root "#map-cycle-visual"))]
    (loop [^Node n start]
      (cond (nil? n) nil
            (some boxes (.getStyleClass n)) n
            (#{"zone-pattern-visual" "map-cycle-visual"} (.getId n)) n
            :else (recur (.getParent n))))))

(defn- open-cue-chain-on!
  [effect]
  (let [[item-id fx-id] (repeatedly 2 random-uuid)]
    (events/write-state! #(-> %
                              (assoc-in [:chains :cue-chains [0 0]]
                                        {:items [{:type :preset :id item-id :preset-id :circle :enabled? true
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
        :rows-spacing (when (instance? VBox editor) (.getSpacing ^VBox editor))
        :tooltip (some-> (canvas-tooltip-owner root) .getTooltip .getText)
        :spare (when (and b viewport) (+ (- (:y1 viewport) (:y1 b)) (room-below sp)))
        :in-view? (boolean (and b viewport (within? b viewport)
                                (<= (required-spare-px) (+ (- (:y1 viewport) (:y1 b)) (room-below sp)))))}))))

(defn- effect-instance
  [id]
  {:id (random-uuid) :effect-id id :enabled? true :params (effects/get-default-params id)})

(defn- open-effect-chain-on!
  [e]
  (events/write-state! assoc-in [:chains :effect-chains [0 0]] {:active? false :items [(effect-instance (:id e))]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some-> (window-root "Effects Chain") host-editor))
  (ui/sync-fx!)
  (window-root "Effects Chain"))

(defn- open-pattern-window-on!
  [e]
  (events/write-state! assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                       [(assoc (effect-instance (:id e)) :params
                               (if (= :zone-pattern (:id e))
                                 (:params (zone-patterns/preset-instance :chase :cue))
                                 (effects/get-default-params (:id e))))])
  (events/dispatch! {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}})
  (ui/wait-for! #(some-> (window-root "Zone Pattern") host-editor))
  (window-root "Zone Pattern"))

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
  (doseq [d [:cue-chain-editor :effect-chain-editor :zone-pattern-editor :timeline-cue-editor]]
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id d}))
  (events/flush!))

(defn- host-editor-sized?
  [e]
  (not (#{:zone-pattern :map-cycle} (get-in e [:ui-hints :renderer]))))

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
    :effects #(concat (timeline-visual-effects) (map effects/get-effect [:zone-pattern :zone-map-cycle]))
    :open open-effect-chain-on!}
   {:host "pattern-window" :size :full
    :effects #(map effects/get-effect [:zone-pattern :zone-map-cycle])
    :open open-pattern-window-on!}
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
        (if (host-editor-sized? e)
          (is (= (= :compact size) (:compact? r)) (str name " in " host " is " (if (:compact? r) "compact" "full")))
          (is (= (if (= :compact size) 4.0 8.0) (:rows-spacing r)) (str name " in " host ": its rows' spacing")))
        (when (and (host-editor-sized? e) (= :compact size))
          (is (seq (:tooltip r)) (str name " in " host ": its hint, as a tooltip")))
        (when (and (= "projectors-tab" host) (= :corner-pin id))
          (is (= "Drag corners to adjust output geometry" (:tooltip r)) "the tab's own hint"))
        (when-not (= "projectors-tab" host)
          (is (= (= :full size) (:title? r) (:keyframe-header? r))
              (str name " in " host ": the PARAMETERS title and KEYFRAME ANIMATION header only at full size " r)))
        (close-dialogs!)))))
