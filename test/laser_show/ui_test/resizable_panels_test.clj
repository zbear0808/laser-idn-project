(ns ^:os-specific laser-show.ui-test.resizable-panels-test
  "The side panels: dragged, put back with a double-click, hidden and shown by
   their edge, buttons and shortcuts, and the slide between."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.panels :as panels]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.side-panel :as side-panel])
  (:import [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.scene.layout Region]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- edge-of [id] (str "#resize-" (namespace id) "-" (name id)))

(defn- pane-of ^Region [id] (ui/on-fx-thread #(some-> ^Node (ui/query (edge-of id)) .getParent)))

(defn- holder ^Region [id side]
  (ui/on-fx-thread #(let [children (.getChildrenUnmodifiable (pane-of id))]
                      (.get children (if (#{:left :top} side) 0 2)))))

(defn- px [id side]
  (let [^Region node (holder id side)]
    (ui/on-fx-thread #(if (#{:left :right} side) (.getWidth node) (.getHeight node)))))

(defn- near? [a b] (< (Math/abs (- (double a) (double b))) 1.5))

(defn- at-rest? [id] (ui/on-fx-thread #(not (side-panel/sliding? (pane-of id)))))

(defn- drag! [id side px & more]
  (let [towards (if (#{:left :top} side) px (- px))]
    (apply ui/fire-drag! (ui/query (edge-of id))
           (if (#{:left :right} side) towards 0) (if (#{:left :right} side) 0 towards) more)))

(defn- size-window! [w h]
  (ui/set-size! (ui/main-window) w h)
  (ui/wait-for! #(ui/on-fx-thread (fn [] (== w (.getWidth (.getScene (ui/main-window)))))))
  (ui/sync-fx!))

(defn- open-tab! [tab]
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id tab})
  (ui/wait-for! #(= tab (get-in (state/get-raw-state) [:ui :active-tab])))
  (ui/sync-fx!))

(defn- with-laser! []
  (events/write-state! #(-> %
                            (assoc :projectors {:a {:name "Laser A" :host "10.0.0.1" :port 7255 :service-id 1 :enabled? true
                                                    :zone-groups [] :exclude-from-all? false
                                                    :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
                            (assoc-in [:projector-ui :active-projector] :a))))

(defn- open-cell-editor! [dialog-id]
  (events/dispatch! {:event/type :ui/open-dialog :dialog-id dialog-id :data {:col 0 :row 0 :key (tg/ck 0 0)}}))

(deftest every-edge-drags-stays-and-resets-test
  (with-laser!)
  (size-window! 1280 900)
  (doseq [[open! panels] [[#(open-tab! :grid) [[:main/preview :right]]]
                          [#(open-tab! :zones) [[:zones/groups :left] [:zones/details :right]]]
                          [#(open-tab! :vibes) [[:vibes/list :left]]]
                          [#(open-tab! :projectors) [[:projectors/settings :left] [:projectors/calibration :left]]]]]
    (open!)
    (doseq [[id side] panels
            :let [{:keys [unit default]} (panels/specs id)
                  in-px #(if (= :fraction unit) (* (double %) (ui/on-fx-thread (fn [] (.getWidth (pane-of id))))) %)
                  default #(in-px default)]]
      (testing (str id)
        (ui/wait-for! #(some? (ui/query (edge-of id))))
        (ui/wait-for! #(near? (default) (px id side)))
        (let [release! (drag! id side 40 :hold? true)]
          (ui/wait-for! #(near? (+ (default) 40) (px id side)))
          (is (nil? (ui/panel-size id)) "nothing kept while the mouse holds it")
          (release!))
        (ui/wait-for! #(some-> (ui/panel-size id) in-px (near? (+ (default) 40))))
        (open-tab! :settings)
        (open!)
        (ui/wait-for! #(some? (ui/query (edge-of id))))
        (ui/wait-for! #(near? (+ (default) 40) (px id side)))
        (ui/fire-double-click! (ui/query (edge-of id)))
        (ui/wait-for! #(nil? (ui/panel-size id)))
        (ui/wait-for! #(near? (default) (px id side))))))
  (is (false? (get-in (state/get-raw-state) [:project :dirty?])) "and the show isn't unsaved"))

(deftest a-small-window-squeezes-a-panel-and-gives-it-back-test
  (open-tab! :zones)
  (size-window! 1280 900)
  (drag! :zones/groups :left 170)
  (ui/wait-for! #(near? 400 (px :zones/groups :left)))
  (size-window! 780 700)
  (ui/wait-for! #(< (px :zones/groups :left) 370))
  (size-window! 1280 900)
  (ui/wait-for! #(near? 400 (px :zones/groups :left)))
  (is (near? 400 (ui/panel-size :zones/groups))))

(deftest the-preview-makes-room-for-the-file-browser-test
  (size-window! 1000 700)
  (let [grid-right #(nth (ui/scene-bounds (ui/query "#browser-toggle")) 2)
        preview-left #(first (ui/scene-bounds (ui/query "#resize-main-preview")))]
    (events/dispatch! {:event/type :ui/toggle-panel :place :main :slot :left})
    (ui/wait-for! #(and (ui/panel-shown? :main/files) (at-rest? :main/files) (ui/visible? "#browser")))
    (ui/wait-for! #(<= (grid-right) (preview-left)))
    (is (<= (grid-right) (preview-left)) "the grid isn't under the preview")))

(deftest hide-and-show-test
  (let [robot (ui/robot)]
    (open-tab! :zones)
    (size-window! 1280 900)
    (testing "the button slides it out, its content goes, and back in at the size it had"
      (drag! :zones/groups :left 40)
      (ui/wait-for! #(near? 270 (or (ui/panel-size :zones/groups) 0)))
      (ui/click! robot "#panel-toggle-left")
      (ui/wait-for! #(and (not (ui/panel-shown? :zones/groups)) (at-rest? :zones/groups)
                          (ui/on-fx-thread (fn [] (not (.isVisible (holder :zones/groups :left)))))))
      (ui/wait-for! #(empty? (ui/on-fx-thread (fn [] (vec (.getChildrenUnmodifiable (holder :zones/groups :left)))))))
      (ui/click! robot "#panel-toggle-left")
      (ui/wait-for! #(and (ui/panel-shown? :zones/groups) (at-rest? :zones/groups)))
      (ui/wait-for! #(seq (ui/on-fx-thread (fn [] (vec (.getChildrenUnmodifiable (holder :zones/groups :left)))))))
      (is (near? 270 (px :zones/groups :left))))
    (testing "dragged far under its smallest it hides, and dragged back in the same drag it doesn't"
      (let [release! (drag! :zones/details :right -200 :hold? true)]
        (ui/wait-for! #(ui/on-fx-thread (fn [] (not (.isVisible (holder :zones/details :right))))))
        (is (ui/panel-shown? :zones/details) "not until it is let go")
        (release!))
      (ui/wait-for! #(not (ui/panel-shown? :zones/details)))
      (is (nil? (ui/panel-size :zones/details)))
      (events/dispatch! {:event/type :ui/toggle-panel :place :main :slot :right})
      (ui/wait-for! #(near? 260 (px :zones/details :right))))
    (testing "a second press halfway turns it round"
      (dotimes [_ 2] (events/dispatch! {:event/type :ui/toggle-panel :place :main :slot :left}))
      (ui/wait-for! #(and (ui/panel-shown? :zones/groups) (at-rest? :zones/groups)
                          (ui/on-fx-thread (fn [] (.isVisible (holder :zones/groups :left)))))))
    (testing "hidden by its key in the middle of a drag, it stays hidden, its size as it was"
      (let [size (ui/panel-size :zones/groups)
            release! (drag! :zones/groups :left 30 :hold? true)]
        (events/dispatch! {:event/type :ui/toggle-panel :place :main :slot :left})
        (ui/wait-for! #(and (not (ui/panel-shown? :zones/groups)) (at-rest? :zones/groups)))
        (release!)
        (events/flush!)
        (ui/wait-for! #(ui/on-fx-thread (fn [] (not (.isVisible (holder :zones/groups :left))))))
        (is (= size (ui/panel-size :zones/groups)))))
    (testing "a hidden preview draws nothing"
      (open-tab! :grid)
      (ui/wait-for! #(some? (ui/query "#preview-canvas-0")))
      (ui/click! robot "#panel-toggle-right")
      (ui/wait-for! #(nil? (ui/query "#preview-canvas-0"))))))

(defn- press-keys!
  [^Node node ^KeyCode code alt?]
  (let [mac? (= KeyCode/COMMAND (ui/shortcut-key-code))]
    (ui/on-fx-thread #(Event/fireEvent node (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false (not mac?) (boolean alt?) mac?)))
    (ui/sync-fx!)))

(deftest shortcuts-test
  (with-laser!)
  (events/write-state! assoc-in [:config :input :trigger-map :keyboard :b] {:type :blackout-toggle})
  (let [toggles! (fn [node code alt? id]
                   (let [was (ui/panel-shown? id)]
                     (press-keys! (node) code alt?)
                     (ui/wait-for! #(= (not was) (ui/panel-shown? id)))
                     (press-keys! (node) code alt?)
                     (ui/wait-for! #(= was (ui/panel-shown? id)))))
        main #(first (ui/query-all "#main-layout"))]
    (doseq [[tab code alt? id] [[:zones KeyCode/B false :zones/groups]
                                [:zones KeyCode/B true :zones/details]
                                [:projectors KeyCode/J false :projectors/inspector]
                                [:projectors KeyCode/B false :projectors/settings]
                                [:vibes KeyCode/B false :vibes/list]
                                [:grid KeyCode/B true :main/preview]
                                [:grid KeyCode/B false :main/files]
                                [:effects KeyCode/B false :main/files]]]
      (testing (str tab " " id)
        (open-tab! tab)
        (toggles! main code alt? id)))
    (testing "with a text field focused"
      (open-tab! :projectors)
      (ui/focus! (ui/robot) "#bpm-input")
      (toggles! #(ui/query "#bpm-input") KeyCode/B false :projectors/settings))
    (testing "in the editors"
      (open-cell-editor! :cue-chain-editor)
      (ui/wait-for! #(some? (ui/query "#cue-chain-close")))
      (toggles! #(ui/query "#cue-chain-close") KeyCode/B false :cue-chain/chain)
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
      (open-cell-editor! :effect-chain-editor)
      (ui/wait-for! #(some? (ui/query "#effect-chain-close")))
      (toggles! #(ui/query "#effect-chain-close") KeyCode/B false :effect-chain/chain)
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor}))
    (testing "in the timeline editor, its lanes focused and a clip copied: the preview, and nothing is pasted"
      (let [id (show-editor/new-show-from-cue! 0 0)
            items #(get-in (state/get-raw-state) (conj (shows/show-path id) :items))
            before (items)]
        (events/write-state! assoc-in [:ui :timeline-editor id :selection] (into #{} (map :id) before))
        (events/dispatch! {:event/type :timeline/copy-region :show-id id})
        (ui/wait-for! #(some? (get-in (state/get-raw-state) [:ui :clipboard])))
        (ui/focus! (ui/robot) "#timeline-canvas")
        (toggles! #(ui/query "#timeline-canvas") KeyCode/V true :timeline/preview)
        (is (= before (items)))))))
