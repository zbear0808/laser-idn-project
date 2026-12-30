(ns laser-show.ui-test.canvas-interaction-test
  "The shared interactive canvas (views/components/visual_editors/
   canvas_interaction.clj): its keys reach :on-key, and it lets the scroll
   wheel go on to its parent, as the timeline's lanes pane takes it."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas])
  (:import [javafx.animation AnimationTimer]
           [javafx.event Event EventHandler]
           [javafx.scene Node Scene]
           [javafx.scene.control Labeled]
           [javafx.scene.canvas Canvas]
           [javafx.scene.input KeyCode KeyEvent MouseButton MouseEvent ScrollEvent ScrollEvent$HorizontalTextScrollUnits
            ScrollEvent$VerticalTextScrollUnits]
           [javafx.scene.layout Pane StackPane]
           [javafx.stage Stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- wheel
  ^ScrollEvent [x y dy]
  (ScrollEvent. ScrollEvent/SCROLL x y x y false false false false false false 0.0 dy 0.0 dy
                ScrollEvent$HorizontalTextScrollUnits/NONE 0.0 ScrollEvent$VerticalTextScrollUnits/NONE 0.0 0 nil))

(defn- with-canvas
  [desc passed-up f]
  (let [component (ui/on-fx-thread #(fx/create-component desc))
        ^Canvas canvas (fx/instance component)
        pane (ui/on-fx-thread #(doto (StackPane. (into-array Node [canvas]))
                                 (.addEventHandler ScrollEvent/SCROLL
                                                   (reify EventHandler (handle [_ _] (swap! passed-up inc))))))
        stage (ui/on-fx-thread #(doto (Stage.) (.setScene (Scene. pane 300 200)) (.show)))]
    (try
      (f canvas)
      (finally
        (ui/on-fx-thread #(do (.close ^Stage stage)
                              (fx/delete-component component)))))))

(def ^:private canvas-desc
  {:fx/type ci/interactive-canvas
   :id "scroll-canvas" :cursor "default" :width 200 :height 100 :value 3
   :render! (fn [_canvas _value _drag])})

(deftest keys-reach-the-canvas-and-the-wheel-its-parent-test
  (let [sent (atom [])
        passed-up (atom 0)]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (with-canvas
        (assoc canvas-desc
               :on-key (fn [code _shift? value _drag]
                         {:dispatch {:event/type :test/key :code code :value value}}))
        passed-up
        (fn [^Canvas canvas]
          (testing "its keys reach :on-key"
            (ui/on-fx-thread #(Event/fireEvent canvas (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/LEFT false false false false)))
            (is (= [{:event/type :test/key :code KeyCode/LEFT :value 3}] (map #(dissoc % :history/coalesce-key) @sent))))
          (testing "a plain arrow's edit joins the undo step of the one before; with Alt it is its own"
            (reset! sent [])
            (ui/on-fx-thread #(doseq [alt? [false false true]]
                                (Event/fireEvent canvas (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/LEFT false false alt? false))))
            (let [[a b with-alt] (map :history/coalesce-key @sent)]
              (is (some? a))
              (is (= a b))
              (is (nil? with-alt))))
          (testing "a wheel turn over it goes on to its parent"
            (reset! sent [])
            (ui/on-fx-thread #(Event/fireEvent canvas (wheel 150.0 100.0 -40.0)))
            (is (= 1 @passed-up))
            (is (= [] @sent))))))))

(defn- mouse
  ^MouseEvent [type x y]
  (MouseEvent. type x y x y MouseButton/PRIMARY 1 false false false false true false false true false false nil))

(defn- fire! [^Canvas canvas ^Event e]
  (ui/on-fx-thread #(Event/fireEvent canvas e)))

(defn- counting-desc
  [draws draw-key value]
  (cond-> {:fx/type ci/interactive-canvas
           :id "draw-canvas" :cursor "default" :width 200 :height 100 :value value
           :render! (fn [_canvas v drag] (swap! draws conj [v (:dragging? drag)]))
           :on-press (fn [_x _y _button _value _drag] {:drag-start true})
           :on-drag (fn [x _y _value _drag] {:preview-value (long x)})}
    draw-key (assoc :draw-key draw-key)))

(defn- with-component
  [desc f]
  (let [component (atom (ui/on-fx-thread #(fx/create-component desc)))
        ^Canvas canvas (fx/instance @component)
        stage (ui/on-fx-thread #(doto (Stage.) (.setScene (Scene. (Pane. (into-array Node [canvas])) 300 200)) (.show)))
        advance! (fn [desc] (ui/on-fx-thread #(swap! component fx/advance-component desc)))]
    (try
      (f canvas advance!)
      (finally
        (ui/on-fx-thread #(do (.close ^Stage stage)
                              (fx/delete-component @component)))))))

(deftest one-draw-per-change-test
  (let [draws (atom [])]
    (with-redefs [events/dispatch! (fn [_])]
      (with-component (counting-desc draws [:a] 1)
        (fn [canvas advance!]
          (is (= [[1 false]] @draws) "drawn once when made")
          (testing "a render with nothing new for the canvas draws nothing"
            (advance! (counting-desc draws [:a] 1))
            (is (= 1 (count @draws))))
          (testing "a drag draws its preview once; the render that brings the same value draws nothing more"
            (fire! canvas (mouse MouseEvent/MOUSE_PRESSED 10.0 10.0))
            (fire! canvas (mouse MouseEvent/MOUSE_DRAGGED 40.0 10.0))
            (is (= [[1 true] [40 true]] (subvec @draws 1)))
            (advance! (counting-desc draws [:a] 40))
            (is (= 3 (count @draws)))))))))

(deftest a-prop-change-redraws-test
  (let [draws (atom [])]
    (with-component (counting-desc draws [:a] 1)
      (fn [_canvas advance!]
        (testing "a prop the draw reads changes, its value doesn't: it redraws"
          (advance! (counting-desc draws [:b] 1))
          (is (= 2 (count @draws))))
        (testing "the value changes: it redraws"
          (advance! (counting-desc draws [:b] 2))
          (is (= [2 false] (last @draws))))))))

(deftest a-canvas-without-a-draw-key-draws-on-every-render-test
  (let [draws (atom [])]
    (with-component (counting-desc draws nil 1)
      (fn [_canvas advance!]
        (advance! (counting-desc draws nil 1))
        (is (= 2 (count @draws)) "it can't know what its draw reads, so it never skips")))))

(defn- pumped-desc
  [extra]
  (merge {:fx/type ci/interactive-canvas :id "pump-canvas" :cursor "default" :width 200 :height 100 :value 0 :pump? true
          :render! (fn [_canvas _value _drag])
          :on-press (fn [_x _y _button _value _drag] {:drag-start true})
          :on-drag (fn [x _y _value _drag] {:dispatch {:event/type :test/drag :x (long x)} :preview-value (long x)})
          :on-key (fn [code _shift? value _drag]
                    (cond
                      (= code KeyCode/ESCAPE) {:cancel-drag? true :consumed? true}
                      (= code KeyCode/RIGHT) {:dispatch {:event/type :test/key :from value} :consumed? true}))}
         extra))

(defn- key-press ^KeyEvent [code]
  (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false false false false))

(defn- with-pumped
  [extra f]
  (let [sent (atom [])]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (with-component (pumped-desc extra)
        (fn [^Canvas canvas _advance!]
          (f canvas sent (fn [& events] (ui/on-fx-thread #(doseq [^Event e events] (Event/fireEvent canvas e))))))))))

(defn- drags [sent] (filterv #(= :test/drag (:event/type %)) @sent))

(defn- types [sent] (mapv :event/type @sent))

(defn- pulse! []
  (let [p (promise)
        timer (proxy [AnimationTimer] [] (handle [_] (deliver p true) (.stop ^AnimationTimer this)))]
    (ui/on-fx-thread #(.start timer))
    (deref p 2000 false)
    (ui/sync-fx!)))

(deftest drag-sends-at-most-once-per-pulse-test
  (with-pumped {}
    (fn [^Canvas canvas sent fire!]
      (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
      (is (= [] (ui/on-fx-thread #(do (doseq [x (range 10 20)]
                                        (Event/fireEvent canvas (mouse MouseEvent/MOUSE_DRAGGED (double x) 5.0)))
                                      (drags sent))))
          "ten drags inside one pulse: nothing sent yet")
      (ui/wait-for! #(seq (drags sent)))
      (pulse!)
      (let [[d :as ds] (drags sent)]
        (is (= 1 (count ds)) "one event for the pulse")
        (is (= 19 (:x d)) "the newest")
        (is (= :drag (:interaction/type d)))
        (is (some? (:history/gesture-id d)) "tagged with the press"))
      (testing "release sends what is pending, then commits"
        (reset! sent [])
        (fire! (mouse MouseEvent/MOUSE_DRAGGED 30.0 5.0) (mouse MouseEvent/MOUSE_DRAGGED 31.0 5.0)
               (mouse MouseEvent/MOUSE_RELEASED 31.0 5.0))
        (is (= [:test/drag :history/commit-transaction] (types sent)))
        (is (= 31 (:x (first @sent))))))))

(deftest escape-drops-the-pending-drag-test
  (with-pumped {}
    (fn [_canvas sent fire!]
      (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
      (reset! sent [])
      (fire! (mouse MouseEvent/MOUSE_DRAGGED 40.0 5.0) (key-press KeyCode/ESCAPE))
      (pulse!)
      (is (= [:history/abort-transaction] (types sent)) "the drag is never sent"))))

(deftest window-blur-commits-the-last-drag-test
  (with-pumped {}
    (fn [canvas sent fire!]
      (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
      (reset! sent [])
      (fire! (mouse MouseEvent/MOUSE_DRAGGED 50.0 5.0))
      (ui/on-fx-thread #(gesture/finish! canvas nil :window-blur))
      (is (= [:test/drag :history/commit-transaction] (types sent)) "the value it showed, then the commit")
      (is (= 50 (:x (first @sent)))))))

(deftest the-pump-stops-with-the-press-test
  (ui/wait-for! #(zero? (ci/running-pumps)))
  (doseq [[why end!] [["release" (fn [_canvas fire!] (fire! (mouse MouseEvent/MOUSE_RELEASED 9.0 5.0)))]
                      ["Esc" (fn [_canvas fire!] (fire! (key-press KeyCode/ESCAPE)))]
                      ["window blur" (fn [canvas _fire!] (ui/on-fx-thread #(gesture/finish! canvas nil :window-blur)))]]]
    (with-pumped {}
      (fn [canvas _sent fire!]
        (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
        (is (= 1 (ci/running-pumps)) (str why ": running while pressed"))
        (end! canvas fire!)
        (ui/wait-for! #(zero? (ci/running-pumps)))
        (is (zero? (ci/running-pumps)) (str why ": stopped once nothing is left to settle")))))
  (testing "and when the canvas goes mid-press"
    (with-pumped {}
      (fn [_canvas _sent fire!]
        (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))))
    (ui/wait-for! #(zero? (ci/running-pumps)))
    (is (zero? (ci/running-pumps)))))

(deftest a-drag-without-dispatch-keeps-the-pending-test
  (with-pumped {:on-drag (fn [x _y _value _drag]
                           (cond-> {:preview-value (long x)}
                             (< x 100) (assoc :dispatch {:event/type :test/drag :x (long x)})))}
    (fn [_canvas sent fire!]
      (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
      (fire! (mouse MouseEvent/MOUSE_DRAGGED 20.0 5.0) (mouse MouseEvent/MOUSE_DRAGGED 150.0 5.0))
      (ui/wait-for! #(seq (drags sent)))
      (is (= [20] (map :x (drags sent)))))))

(deftest an-arrow-key-sends-the-pending-first-test
  (with-pumped {}
    (fn [_canvas sent fire!]
      (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
      (reset! sent [])
      (fire! (mouse MouseEvent/MOUSE_DRAGGED 60.0 5.0) (key-press KeyCode/RIGHT))
      (is (= [:test/drag :test/key] (types sent)))
      (is (= 60 (:from (second @sent))) "the key steps from the value the drag shows, not the props'"))))

(deftest a-long-drag-keeps-its-gesture-open-test
  (with-redefs-fn {#'ci/keep-open-ns 30000000}
    (fn []
      (with-pumped {}
        (fn [_canvas sent fire!]
          (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
          (dotimes [i 12]
            (fire! (mouse MouseEvent/MOUSE_DRAGGED (double (+ 10 i)) 5.0))
            (pulse!))
          (let [kept (filter #(= :history/keep-gesture-open (:event/type %)) @sent)
                begun (first (filter #(= :history/begin-transaction (:event/type %)) @sent))]
            (is (seq kept) "the moving drag renews its press")
            (is (every? #(= (:history/gesture-id begun) (:history/gesture-id %)) kept))))))))

(deftest without-pump-every-drag-dispatches-test
  (with-pumped {:pump? false}
    (fn [_canvas sent fire!]
      (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
      (apply fire! (map #(mouse MouseEvent/MOUSE_DRAGGED (double %) 5.0) (range 10 20)))
      (is (= 10 (count (drags sent))) "as the safety editor's canvas does: one event per drag"))))

(def ^:private dial-fx #uuid "00000000-0000-0000-0000-0000000000d1")

(defn- angle [] (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :items 0 :params :angle)))

(defn- the-dial
  []
  (ui/on-fx-thread
   #(first (for [^Window w (Window/getWindows)
                 :when (and (instance? Stage w) (some-> ^Stage w .getTitle (.startsWith "Effects Chain")))
                 ^Canvas n (.lookupAll (.getRoot (.getScene w)) "Canvas")
                 :when (= (.getWidth n) (.getHeight n))]
             n))))

(defn- open-square-editor!
  [effect-id params]
  (events/write-state! tg/with-fx [0 0] {:active? true :items [{:type :effect :id dial-fx :effect-id effect-id :enabled? true
                                                                :params params}]})
  (events/write-state! assoc-in [:list-ui [:effect-chain 0 0]] {:selected-ids #{dial-fx} :last-selected-id dial-fx})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (the-dial)))
  (the-dial))

(defn- open-dial! [] (open-square-editor! :rotation {:angle 0.0}))

(defn- at-angle
  ^MouseEvent [^Canvas dial type degrees]
  (let [c (/ (.getWidth dial) 2.0)
        r (* 0.36 (.getWidth dial))
        a (Math/toRadians degrees)
        lx (+ c (* r (Math/cos a)))
        ly (- c (* r (Math/sin a)))]
    (ui/on-fx-thread
     #(let [p (.localToScene dial lx ly)]
        (MouseEvent. type (.getX p) (.getY p) (.getX p) (.getY p) MouseButton/PRIMARY 1
                     false false false false true false false true false false nil)))))

(defn- fire-on! [^Canvas dial ^Event e] (ui/on-fx-thread #(Event/fireEvent dial e)))

(defn- live-entry [] (first (vals (live-edits/entries))))

(deftest live-drag-writes-app-state-once-test
  (let [dial (open-dial!)
        steps (fixtures/undo-depth)
        writes (atom 0)]
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (is (events/flush!))
    (add-watch (state/get-context-atom) ::writes (fn [_ _ _ _] (swap! writes inc)))
    (try
      (doseq [d (range 2 62 2)]
        (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED (double d)))
        (pulse!))
      (is (events/flush!))
      (is (= 0 @writes) "30 drags: app state isn't written")
      (is (== 0.0 (angle)))
      (is (< (Math/abs (- 60.0 (:value (first (:events (live-entry)))))) 1e-3) "the laser's value is the live one")
      (fire-on! dial (at-angle dial MouseEvent/MOUSE_RELEASED 60.0))
      (ui/wait-for! #(< (Math/abs (- 60.0 (angle))) 1e-3))
      (ui/wait-for! #(empty? (live-edits/entries)))
      (is (= (inc steps) (fixtures/undo-depth)) "one undo step")
      (is (<= @writes 3) "the release's edit and its commit")
      (finally (remove-watch (state/get-context-atom) ::writes)))))

(deftest esc-reverts-the-laser-test
  (let [dial (open-dial!)
        steps (fixtures/undo-depth)]
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED 40.0))
    (ui/wait-for! #(some? (live-entry)))
    (fire-on! dial (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/ESCAPE false false false false))
    (is (empty? (live-edits/entries)) "the laser goes back at the next tick")
    (is (events/flush!))
    (is (== 0.0 (angle)))
    (is (= steps (fixtures/undo-depth)))))

(deftest closing-mid-drag-leaves-no-live-edit-test
  (let [dial (open-dial!)]
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED 30.0))
    (ui/wait-for! #(some? (live-entry)))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
    (ui/wait-for! #(nil? (the-dial)))
    (ui/wait-for! #(empty? (live-edits/entries)))
    (ui/wait-for! #(zero? (ci/running-pumps)))
    (is (< (Math/abs (- 30.0 (angle))) 1e-3) "the value it showed is committed, as a lost release commits it")))

(defn- angle-readout
  []
  (ui/on-fx-thread
   #(first (for [^Window w (Window/getWindows)
                 :when (and (instance? Stage w) (some-> ^Stage w .getTitle (.startsWith "Effects Chain")))
                 n (.lookupAll (.getRoot (.getScene w)) "*")
                 :when (instance? Labeled n)
                 :let [t (.getText ^Labeled n)]
                 :when (and t (.startsWith t "Angle:"))]
             t))))

(deftest readouts-follow-a-live-drag-test
  (let [dial (open-dial!)]
    (ui/wait-for! #(= "Angle: 0.0°" (angle-readout)))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED 60.0))
    (ui/wait-for! #(= "Angle: 60.0°" (angle-readout)))
    (is (events/flush!))
    (is (== 0.0 (angle)) "before app state has the value")
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_RELEASED 60.0))
    (ui/wait-for! #(empty? (live-edits/entries)))
    (ui/wait-for! #(= "Angle: 60.0°" (angle-readout)))
    (is (= "Angle: 60.0°" (angle-readout)) "and after, from app state")))

(deftest a-live-arrow-key-steps-from-the-dragged-value-test
  (let [dial (open-dial!)]
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED 90.0))
    (ui/wait-for! #(some? (live-entry)))
    (fire-on! dial (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/RIGHT false false false false))
    (ui/wait-for! #(< (Math/abs (- 91.0 (angle))) 1e-3))
    (is (< (Math/abs (- 91.0 (angle))) 1e-3) "90° dragged, then one step right: not the 1° the props would give")))

(deftest a-held-arrow-key-is-one-undo-step-a-point-test
  (let [^Canvas canvas (open-square-editor! :corner-pin {})
        steps (fixtures/undo-depth)
        hold! (fn [] (ui/on-fx-thread #(doseq [shift? [false true false true]]
                                         (Event/fireEvent canvas (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/RIGHT shift? false false false)))))
        steps-are! (fn [n why]
                     (is (events/flush!))
                     (is (= (+ steps n) (fixtures/undo-depth)) why))
        bounds {:x-min -2.0 :x-max 2.0 :y-min -2.0 :y-max 2.0}
        [x y] (@#'spatial-canvas/world-to-canvas 1.0 -1.0 (.getWidth canvas) (.getHeight canvas) bounds)]
    (hold!)
    (steps-are! 1 "the top left corner, held")
    (fire-on! canvas (key-press KeyCode/TAB))
    (hold!)
    (steps-are! 2 "Tab's corner, within a second")
    (ui/fire-mouse-at! canvas MouseEvent/MOUSE_PRESSED x y)
    (ui/fire-mouse-at! canvas MouseEvent/MOUSE_RELEASED x y)
    (hold!)
    (steps-are! 3 "the corner clicked")))

(deftest release-keeps-showing-the-dragged-value-test
  (let [draws (atom [])]
    (with-pumped {:render! (fn [_canvas v _drag] (swap! draws conj v))
                  :draw-key [:a]
                  :value 0}
      (fn [_canvas _sent fire!]
        (ui/wait-for! #(zero? (ci/running-pumps)))
        (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
        (fire! (mouse MouseEvent/MOUSE_DRAGGED 40.0 5.0))
        (pulse!)
        (reset! draws [])
        (fire! (mouse MouseEvent/MOUSE_RELEASED 40.0 5.0))
        (dotimes [_ 5] (pulse!))
        (is (not-any? #{0} @draws) "before the commit lands the canvas keeps the value it showed, not the props' 0")
        (is (= 1 (ci/running-pumps)) "and settles until app state brings it")))))

(deftest settling-ends-when-props-bring-the-value-test
  (let [draws (atom [])
        desc #(pumped-desc {:render! (fn [_canvas v _drag] (swap! draws conj v)) :draw-key [:a] :value %})]
    (with-redefs [events/dispatch! (fn [_])]
      (with-component (desc 0)
        (fn [^Canvas canvas advance!]
          (ui/wait-for! #(zero? (ci/running-pumps)))
          (ui/on-fx-thread #(do (Event/fireEvent canvas (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
                                (Event/fireEvent canvas (mouse MouseEvent/MOUSE_DRAGGED 40.0 5.0))))
          (reset! draws [])
          (fire-on! canvas (mouse MouseEvent/MOUSE_RELEASED 40.0 5.0))
          (advance! (desc 40))
          (ui/wait-for! #(zero? (ci/running-pumps)))
          (is (not-any? #{0} @draws) "from release until the props bring 40, never the old value"))))))

(def ^:private formatted (atom 0))

(defn- counting-text [v] (swap! formatted inc) (str v))

(deftest a-readout-formats-only-when-it-changes-test
  (reset! formatted 0)
  (with-component {:fx/type ci/live-readout :readout-key [:test :readout] :value 3 :text-fn #'counting-text}
    (fn [_label _advance!]
      (dotimes [_ 12] (pulse!))
      (is (<= @formatted 2) (str @formatted " formats in 12 idle pulses: the description's, then the painter's first")))))

(deftest a-dropped-entry-aborts-its-press-test
  (let [dial (open-dial!)
        steps (fixtures/undo-depth)]
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED 40.0))
    (ui/wait-for! #(live-edits/live-entry? (first (keys (live-edits/entries)))))
    (live-edits/release! (first (keys (live-edits/entries))))
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:history :transaction])))
    (is (== 0.0 (angle)) "the render dropped it: so does the press")
    (is (= steps (fixtures/undo-depth)))
    (is (empty? (live-edits/entries)))))

(deftest an-entry-dropped-before-the-next-pulse-aborts-its-press-test
  (let [dial (open-dial!)
        steps (fixtures/undo-depth)
        gate (promise)
        held (promise)
        press (at-angle dial MouseEvent/MOUSE_PRESSED 0.0)
        drag (at-angle dial MouseEvent/MOUSE_DRAGGED 40.0)
        blocked (future (events/write-state! (fn [s] (deliver held true) (deref gate 5000 nil) s)))]
    (is (true? (deref held 3000 false)))
    (is (true? (ui/on-fx-thread
                #(do (Event/fireEvent dial press)
                     (Event/fireEvent dial drag)
                     (@#'ci/pump-pulse! dial (System/nanoTime))
                     (deliver gate true)
                     (let [src (first (keys (live-edits/entries)))
                           deadline (+ (System/nanoTime) 2000000000)
                           open? (loop []
                                   (or (live-edits/live-entry? src)
                                       (when (< (System/nanoTime) deadline) (Thread/onSpinWait) (recur))))]
                       (live-edits/release! src)
                       open?))))
        "its press opened after the pulse that sent it, and it was dropped before the next")
    @blocked
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:history :transaction])))
    (is (== 0.0 (angle)))
    (is (= steps (fixtures/undo-depth)))
    (is (empty? (live-edits/entries)))))

(deftest a-press-before-the-commit-leaves-no-entry-test
  (let [dial (open-dial!)]
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 0.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_DRAGGED 20.0))
    (ui/wait-for! #(some? (live-entry)))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_RELEASED 20.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_PRESSED 20.0))
    (fire-on! dial (at-angle dial MouseEvent/MOUSE_RELEASED 20.0))
    (ui/wait-for! #(empty? (live-edits/entries)))
    (ui/wait-for! #(zero? (ci/running-pumps)))
    (is (< (Math/abs (- 20.0 (angle))) 1e-3))))

(deftest release-puts-the-newest-live-value-in-the-store-test
  (let [live-drag (fn [x _y _value _drag]
                    {:dispatch {:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 0)
                                :effect-path [0] :param-key :angle :value (double x)}
                     :preview-value (long x)})]
    (with-pumped {:on-drag live-drag}
      (fn [^Canvas canvas _sent fire!]
        (fire! (mouse MouseEvent/MOUSE_PRESSED 5.0 5.0))
        (fire! (mouse MouseEvent/MOUSE_DRAGGED 10.0 5.0))
        (pulse!)
        (let [stored (ui/on-fx-thread #(do (Event/fireEvent canvas (mouse MouseEvent/MOUSE_DRAGGED 20.0 5.0))
                                           (Event/fireEvent canvas (mouse MouseEvent/MOUSE_RELEASED 20.0 5.0))
                                           (-> (live-edits/entries) vals first :events first :value)))]
          (is (== 20.0 stored) "the store has the release's value before the commit lands, not the last pulse's"))))))

(deftest the-keyframe-dragged-past-another-stays-highlighted-test
  (let [selected (atom [])
        kfs (mapv (fn [p] {:position p :params {:amount p}}) [0.0 0.4 0.6 1.0])
        x-of (fn [p] (+ 10.0 (* p 400.0)))
        draw-keyframes! keyframe-timeline/draw-keyframes!]
    (with-redefs-fn {#'keyframe-timeline/draw-keyframes!
                     (fn [gc lane keyframes selected-idx marked hover-idx]
                       (swap! selected conj selected-idx)
                       (draw-keyframes! gc lane keyframes selected-idx marked hover-idx))}
      (fn []
        (with-redefs [events/dispatch! (fn [_])]
          (with-component {:fx/type @#'keyframe-timeline/lane-canvas :width 420.0 :selected-idx 1 :specs {} :all-specs [] :param-key nil
                           :config {:driver :time :period 4.0 :time-unit :beats :loop-mode :loop :edge-behavior :clamp :keyframes kfs}
                           :events {:on-select {:event/type :keyframe/select} :on-move {:event/type :keyframe/move}}}
            (fn [^Canvas canvas _advance!]
              (ui/on-fx-thread #(do (Event/fireEvent canvas (mouse MouseEvent/MOUSE_PRESSED (x-of 0.4) 100.0))
                                    (Event/fireEvent canvas (mouse MouseEvent/MOUSE_DRAGGED (x-of 0.7) 100.0))))
              (is (= 2 (last @selected)) "the dragged keyframe, now third in the preview, is the highlighted one"))))))))
