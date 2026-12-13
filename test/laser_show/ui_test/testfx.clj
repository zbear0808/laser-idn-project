(ns laser-show.ui-test.testfx
  "Small TestFX DSL for cljfx UI tests.

   The helpers deliberately query the JavaFX scene graph instead of caching
   nodes, so every assertion observes the current cljfx render."
  (:require [clojure.string :as str]
            [clojure.test :refer [is]]
            [laser-show.test-support.wait :as wait]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [javafx.application Platform]
           [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.control Button CheckBox ColorPicker ComboBox ContextMenu Control Labeled Menu MenuButton MenuItem ScrollPane Slider
            TextInputControl ToggleButton]
           [javafx.scene SnapshotParameters]
           [javafx.scene.image PixelFormat]
           [javafx.event ActionEvent Event]
           [javafx.scene.layout BackgroundFill Region]
           [javafx.scene.paint Color]
           [javafx.scene.text Text]
           [javafx.stage Stage Window]
           [javafx.embed.swing SwingFXUtils]
           [javafx.scene.input DragEvent KeyCode MouseButton MouseEvent TransferMode]
           [javafx.util Pair]
           [com.sun.javafx.scene.input DragboardHelper]
           [com.sun.javafx.tk TKClipboard]
           [javax.imageio ImageIO]
           [java.io File]
           [javafx.geometry Point2D Pos]
           [org.testfx.api FxRobot FxRobotInterface FxToolkit]
           [org.testfx.robot Motion]
           [org.testfx.util WaitForAsyncUtils]))

(def ^:private default-timeout-ms 3000)

(defn- read-time-scale
  []
  (let [s (or (System/getProperty "laser-show.test.time-scale")
              (System/getenv "LASER_SHOW_TEST_TIME_SCALE"))
        scale (if (or (nil? s) (= "" (.trim ^String s))) 1.0 (parse-double (.trim ^String s)))]
    (when-not (and scale (pos? scale))
      (throw (ex-info (str "laser-show.test.time-scale must be a positive number, not " (pr-str s)) {:value s})))
    scale))

(def time-scale
  "How many times longer than on a developer's machine a UI wait may take
   (read-time-scale). CI sets it on its slow macOS runner. It stretches every
   wait-for! timeout, and so every assert-*'s: a timeout is only how long to
   wait for something that should happen, so a longer one proves the same.
   It never changes a threshold the app itself uses."
  (read-time-scale))

(defn scaled-ms
  "ms stretched by time-scale: for a test's own allowance for a slow machine
   (a wait, or the margin of a bound), never for the app's own timing."
  [ms]
  (long (Math/ceil (* (double ms) time-scale))))

(defn init-toolkit!
  "Initialize TestFX's primary stage once per test namespace."
  []
  (FxToolkit/registerPrimaryStage))

(defn cleanup-toolkit!
  "Close all TestFX-managed stages."
  []
  (FxToolkit/cleanupStages))

(defn robot
  "Create a fresh robot for an individual test."
  []
  (FxRobot.))

(def ^:private sync-rounds
  2)

(def ^:dynamic ^:private *synced*
  false)

(defn sync-fx!
  "Flush pending JavaFX and cljfx render work."
  []
  (WaitForAsyncUtils/waitForFxEvents sync-rounds))

(defn- sync-unless-synced! []
  (when-not *synced* (sync-fx!)))

(defn- run-on-fx-thread!
  [f]
  (if (Platform/isFxApplicationThread)
    (f)
    (let [result (promise)]
      (Platform/runLater
       (fn []
         (try
           (deliver result {:value (f)})
           (catch Throwable error
             (deliver result {:error error})))))
      (let [{:keys [value error]} (deref result 10000
                                          {:error (ex-info "Timed out waiting for JavaFX" {})})]
        (if error
          (throw error)
          value)))))

(defn query
  "Find the first visible node matching a CSS selector across active windows."
  ^Node [^String selector]
  (sync-unless-synced!)
  (run-on-fx-thread! #(some-> (some (fn [^Window window]
                                      (when (.isShowing window)
                                        (.getScene window)))
                                    (reverse (vec (Window/getWindows))))
                              .getRoot
                              (.lookup selector))))

(defn query-all
  "Find all nodes matching a CSS selector across active windows."
  [^String selector]
  (sync-unless-synced!)
  (run-on-fx-thread!
   #(vec
     (mapcat (fn [^Window window]
               (if (.isShowing window)
                 (if-let [scene (.getScene window)]
                   (seq (.lookupAll (.getRoot scene) selector))
                   [])
                 []))
             (Window/getWindows)))))

(defn first-node
  "The first node that matches selector across active windows (query-all),
   where query looks in the topmost window only."
  ^Node [selector]
  (first (query-all selector)))

(defn window-titles
  "Return titles for currently showing JavaFX windows."
  []
  (run-on-fx-thread!
   #(mapv (fn [^Window window]
            (when (.isShowing window)
              (when (instance? javafx.stage.Stage window)
                (.getTitle ^javafx.stage.Stage window))))
          (Window/getWindows))))

(defn window-showing?
  "Whether a showing window's title is title."
  [title]
  (boolean (some #{title} (window-titles))))

(defn stage-titled
  "The first showing Stage whose title starts with prefix, or nil."
  ^Stage [^String prefix]
  (run-on-fx-thread!
   #(some (fn [^Window w]
            (when (and (instance? Stage w) (.isShowing w)
                       (some-> (.getTitle ^Stage w) (.startsWith prefix)))
              w))
          (vec (Window/getWindows)))))

(defn visible?
  [selector]
  (boolean (some #(and (.isVisible ^Node %)
                       (.isManaged ^Node %))
                 (query-all selector))))

(defn enabled?
  [selector]
  (boolean (some #(and (instance? Control %)
                       (not (.isDisabled ^Control %)))
                 (query-all selector))))

(defn has-style-class?
  [selector style-class]
  (boolean (some #(contains? (set (.getStyleClass ^Node %)) style-class)
                 (query-all selector))))

(defn pseudo-class?
  "Whether the node query finds for selector is in the CSS pseudo-class
   named pseudo-class."
  [selector pseudo-class]
  (let [node (query selector)]
    (run-on-fx-thread! #(boolean (some-> node .getPseudoClassStates
                                         (.contains (PseudoClass/getPseudoClass pseudo-class)))))))

(defn texts
  "The text of each Labeled node that matches selector (query-all), in
   order, leaving out a node without one."
  [selector]
  (let [nodes (query-all selector)]
    (run-on-fx-thread! #(into [] (keep (fn [n] (when (instance? Labeled n) (.getText ^Labeled n)))) nodes))))

(defn selected?
  [selector]
  (boolean
   (some (fn [node]
           (or (and (instance? ToggleButton node)
                    (.isSelected ^ToggleButton node))
               (and (instance? CheckBox node)
                    (.isSelected ^CheckBox node))
               (and (instance? ComboBox node)
                    (some? (.getValue ^ComboBox node)))))
         (query-all selector))))

(defn ticked
  "Whether the first visible node matching selector, a CheckBox or a
   ToggleButton, is selected; nil when none shows."
  [selector]
  (when-let [node (query selector)]
    (run-on-fx-thread! #(if (instance? CheckBox node)
                          (.isSelected ^CheckBox node)
                          (.isSelected ^ToggleButton node)))))

(declare node-text)

(defn attribute
  "Return a common JavaFX node attribute."
  [selector key]
  (when-let [^Node node (query selector)]
    (case key
      :id (.getId node)
      :visible (.isVisible node)
      :managed (.isManaged node)
      :disabled (and (instance? Control node) (.isDisabled ^Control node))
      :text (node-text selector)
      :style-class (vec (.getStyleClass node))
      nil)))

(defn children
  "Return direct children of the first matching parent node."
  [selector]
  (when-let [^javafx.scene.Parent parent
             (some #(when (instance? javafx.scene.Parent %) %)
                   (query-all selector))]
    (vec (.getChildrenUnmodifiable parent))))

(defn- active-root
  []
  (run-on-fx-thread! #(some-> (some (fn [^Window window]
                                      (when (.isShowing window)
                                        (.getScene window)))
                                    (reverse (vec (Window/getWindows))))
                              .getRoot)))

(defn- focus-owner-desc
  []
  (try
    (run-on-fx-thread!
     #(vec (for [^Window window (Window/getWindows)
                 :when (.isShowing window)
                 :let [owner (some-> window .getScene .getFocusOwner)]]
             (when owner
               (str (.getSimpleName (class owner))
                    (when-let [id (.getId ^Node owner)] (str "#" id)))))))
    (catch Throwable _ nil)))

(defn wait-for!
  "Poll pred until it returns truthy, flushing JavaFX events between attempts.
   Gives up after timeout-ms (default 3 s) times time-scale."
  ([pred] (wait-for! default-timeout-ms pred))
  ([timeout-ms pred]
   (let [timeout-ms (scaled-ms timeout-ms)
         deadline (+ (System/nanoTime) (* timeout-ms 1000000))]
     (loop []
       (sync-fx!)
       (if (binding [*synced* true] (pred))
         true
         (if (< (System/nanoTime) deadline)
           (do (Thread/sleep 50) (recur))
           (throw (ex-info "Timed out waiting for UI condition"
                           {:timeout-ms timeout-ms
                            :time-scale time-scale
                            :windows (window-titles)
                            :focus-owner (focus-owner-desc)}))))))))

(defn holds-for!
  "True when pred is truthy at every poll through ms, each after a flush of
   JavaFX events as wait-for!'s: the last poll is at or after ms. False at
   the first poll that sees it falsy. For a check that nothing happens over
   a window, ms written as its cause (a timer's length plus a margin). ms
   isn't stretched by time-scale."
  [ms pred]
  (wait/holds-for ms #(do (sync-fx!) (binding [*synced* true] (pred))) {:every-ms 50}))

(defn scroll-into-view!
  "Scroll each ScrollPane around the node found by selector so that the
   node's top is in view, as a user scrolls to it: a robot can't click a
   node outside the scene's visible bounds."
  [^String selector]
  (wait-for! #(some? (query selector)))
  (run-on-fx-thread!
   (fn []
     (let [^Node node (query selector)]
       (loop [^Node parent (.getParent node)]
         (when parent
           (when (instance? ScrollPane parent)
             (let [^ScrollPane pane parent
                   ^Node content (.getContent pane)
                   content-bounds (.getLayoutBounds content)
                   node-bounds (.sceneToLocal content (.localToScene node (.getBoundsInLocal node)))
                   viewport (.getViewportBounds pane)
                   spare-h (- (.getHeight content-bounds) (.getHeight viewport))
                   spare-w (- (.getWidth content-bounds) (.getWidth viewport))
                   at (fn [offset spare lo hi]
                        (+ lo (* (- hi lo) (max 0.0 (min 1.0 (/ offset spare))))))]
               (when (pos? spare-h)
                 (.setVvalue pane (at (- (.getMinY node-bounds) (.getMinY content-bounds) 8.0) spare-h
                                      (.getVmin pane) (.getVmax pane))))
               (when (pos? spare-w)
                 (.setHvalue pane (at (- (.getMinX node-bounds) (.getMinX content-bounds) 8.0) spare-w
                                      (.getHmin pane) (.getHmax pane))))
               (.layout pane)))
           (recur (.getParent parent)))))))
  (sync-fx!))

(def ^:private multi-click-ms
  500)

(def ^:private !last-click
  (atom nil))

(defn- click-point [^Node node]
  (run-on-fx-thread!
   #(let [b (.localToScreen node (.getBoundsInLocal node))]
      [(.getCenterX b) (.getCenterY b)])))

(defn- single-click!
  [^Node node f]
  (let [[x y :as at] (click-point node)]
    (when-let [[t0 x0 y0] @!last-click]
      (let [left-ms (- multi-click-ms (/ (- (System/nanoTime) t0) 1e6))]
        (when (and (pos? left-ms) (<= (abs (- x x0)) 20) (<= (abs (- y y0)) 20))
          (Thread/sleep (long (inc left-ms))))))
    (f)
    (reset! !last-click (into [(System/nanoTime)] at))))

(defn click!
  "Click a node found by CSS selector using TestFX's mouse robot.
   The node is resolved with query (topmost window first) and clicked by
   reference, so nodes in secondary stages are hit too."
  [^FxRobot robot-instance ^String selector]
  (wait-for! #(some? (query selector)))
  (let [node (query selector)]
    (single-click! node #(.clickOn ^FxRobotInterface robot-instance node
                                   (into-array MouseButton [MouseButton/PRIMARY]))))
  (sync-fx!)
  robot-instance)

(defn click-node!
  "Click a specific node returned by query-all."
  [^FxRobot robot-instance ^Node node]
  (single-click! node #(.clickOn ^FxRobotInterface robot-instance node
                                 (into-array MouseButton [MouseButton/PRIMARY])))
  (sync-fx!)
  robot-instance)

(defn right-click-node!
  "Secondary-button click on a specific node returned by query-all."
  [^FxRobot robot-instance ^Node node]
  (single-click! node #(.clickOn ^FxRobotInterface robot-instance node
                                 (into-array MouseButton [MouseButton/SECONDARY])))
  (sync-fx!)
  robot-instance)

(defn focus!
  "Bring the node's window to the front and give the node keyboard focus."
  [^FxRobot robot-instance ^String selector]
  (wait-for! #(some? (query selector)))
  (let [^Node node (query selector)]
    (.interact robot-instance
               (reify Runnable
                 (run [_]
                   (let [window (.getWindow (.getScene node))]
                     (when (instance? javafx.stage.Stage window)
                       (.toFront ^javafx.stage.Stage window))
                     (.requestFocus window)
                     (.requestFocus node))))))
  (wait-for! #(run-on-fx-thread!
               (fn []
                 (let [^Node n (query selector)]
                   (identical? n (some-> n .getScene .getFocusOwner))))))
  robot-instance)

(defn headless?
  "True when running on JavaFX's built-in headless glass platform."
  []
  (= "headless" (System/getProperty "glass.platform")))

(defn- mac? []
  (.contains (.toLowerCase (System/getProperty "os.name" "")) "mac"))

(defn shortcut-key-code
  "The platform shortcut key: Cmd on macOS, Ctrl elsewhere."
  ^KeyCode []
  (if (mac?) KeyCode/COMMAND KeyCode/CONTROL))

(defn- resolve-modifier ^KeyCode [^KeyCode modifier]
  (if (= modifier KeyCode/SHORTCUT) (shortcut-key-code) modifier))

(defn- fire-modified-click!
  [^Node node ^KeyCode modifier]
  (let [shift? (= modifier KeyCode/SHIFT)
        ctrl? (= modifier KeyCode/CONTROL)
        alt? (= modifier KeyCode/ALT)
        meta? (contains? #{KeyCode/META KeyCode/COMMAND} modifier)]
    (run-on-fx-thread!
     (fn []
       (let [bounds (.localToScreen node (.getBoundsInLocal node))
             local-x (/ (.getWidth (.getBoundsInLocal node)) 2)
             local-y (/ (.getHeight (.getBoundsInLocal node)) 2)
             screen-x (+ (.getMinX bounds) local-x)
             screen-y (+ (.getMinY bounds) local-y)]
         (doseq [[event-type click-count] [[MouseEvent/MOUSE_PRESSED 1]
                                           [MouseEvent/MOUSE_RELEASED 1]
                                           [MouseEvent/MOUSE_CLICKED 1]]]
           (Event/fireEvent
            node
            (MouseEvent. event-type local-x local-y screen-x screen-y
                         MouseButton/PRIMARY click-count
                         shift? ctrl? alt? meta?
                         (= event-type MouseEvent/MOUSE_PRESSED) false false
                         false false true nil))))))))

(defn modifier-click-node!
  "Click a specific node while holding a keyboard modifier. Pass
   KeyCode/SHORTCUT for the platform shortcut key (Cmd on macOS, Ctrl
   elsewhere)."
  [^FxRobot robot-instance ^Node node ^KeyCode modifier]
  (let [modifier (resolve-modifier modifier)]
    (if (headless?)
      (fire-modified-click! node modifier)
      (do
        (.press ^FxRobotInterface robot-instance
                (into-array KeyCode [modifier]))
        (single-click! node #(.clickOn ^FxRobotInterface robot-instance node
                                       (into-array MouseButton [MouseButton/PRIMARY])))
        (.release ^FxRobotInterface robot-instance
                  (into-array KeyCode [modifier])))))
  (sync-fx!)
  robot-instance)

(defn- fire-mouse!
  [^Node node event-type]
  (run-on-fx-thread!
   (fn []
     (let [bounds (.localToScreen node (.getBoundsInLocal node))
           local-x (/ (.getWidth (.getBoundsInLocal node)) 2)
           local-y (/ (.getHeight (.getBoundsInLocal node)) 2)]
       (Event/fireEvent
        node
        (MouseEvent. event-type local-x local-y (+ (.getMinX bounds) local-x) (+ (.getMinY bounds) local-y)
                     MouseButton/PRIMARY 1
                     false false false false
                     (= event-type MouseEvent/MOUSE_PRESSED) false false
                     false false true nil))))))

(defn fire-mouse-at!
  "Fire a primary-button MouseEvent of event-type at node-local (x, y) of
   node, the button down on all but a release. Runs on the FX thread, inline
   when called from it, and doesn't sync."
  [^Node node event-type x y]
  (run-on-fx-thread!
   #(let [scene (.localToScene node (double x) (double y))
          screen (.localToScreen node (double x) (double y))]
      (Event/fireEvent node
                       (MouseEvent. event-type (.getX scene) (.getY scene) (.getX screen) (.getY screen)
                                    MouseButton/PRIMARY 1 false false false false
                                    (not= event-type MouseEvent/MOUSE_RELEASED) false false
                                    false false false nil)))))

(defn fire-slider-track!
  "Fire a primary-button MouseEvent of event-type on slider's track at
   fraction (0..1) of its width, as fire-mouse-at! does."
  [^Slider slider event-type fraction]
  (run-on-fx-thread!
   #(let [^Node track (.lookup slider ".track")
          b (.getLayoutBounds track)]
      (fire-mouse-at! track event-type (* fraction (.getWidth b)) (/ (.getHeight b) 2.0)))))

(defn click-slider-track!
  "Press and release the primary button on slider's track at fraction (0..1)
   of its width. Doesn't sync."
  [slider fraction]
  (run-on-fx-thread!
   #(doseq [event-type [MouseEvent/MOUSE_PRESSED MouseEvent/MOUSE_RELEASED]]
      (fire-slider-track! slider event-type fraction))))

(defn press-node!
  "Press the primary mouse button on the node found by selector and keep it
   down (release-node! lets go). Headless, the press is fired at the node as a
   real mouse's: the headless robot marks every mouse event synthesized, as
   JavaFX marks the ones it makes from a touch, and a popup trigger, so a
   control that takes touches as touch events (the Perform tab's pads) leaves
   the robot's out."
  [^FxRobot robot-instance ^String selector]
  (wait-for! #(some? (query selector)))
  (let [node (query selector)]
    (if (headless?)
      (fire-mouse! node MouseEvent/MOUSE_PRESSED)
      (do (.moveTo ^FxRobotInterface robot-instance node)
          (.press robot-instance (into-array MouseButton [MouseButton/PRIMARY])))))
  (sync-fx!)
  robot-instance)

(defn release-node!
  "Release the primary mouse button pressed on the node found by selector
   (press-node!)."
  [^FxRobot robot-instance ^String selector]
  (if (headless?)
    (let [node (query selector)]
      (fire-mouse! node MouseEvent/MOUSE_RELEASED)
      (fire-mouse! node MouseEvent/MOUSE_CLICKED))
    (.release robot-instance (into-array MouseButton [MouseButton/PRIMARY])))
  (sync-fx!)
  robot-instance)

(defn mouse-click!
  "A primary-button click on the node found by selector, through press-node!
   and release-node!."
  [robot-instance selector]
  (press-node! robot-instance selector)
  (release-node! robot-instance selector))

(defn drag-node-to!
  "Real drag-and-drop with the mouse robot: press on the centre of source,
   move to node-local (x, y) of target (from its top-left) and release.
   Doesn't work headless: the headless glass platform can't run a native
   drag-and-drop (see fire-drop!)."
  [^FxRobot robot-instance ^Node source ^Node target x y]
  (.moveTo robot-instance source)
  (.press robot-instance (into-array MouseButton [MouseButton/PRIMARY]))
  (.moveBy robot-instance 12.0 0.0)
  (.moveTo robot-instance target Pos/TOP_LEFT (Point2D. (double x) (double y)) Motion/DIRECT)
  (sync-fx!)
  (.release robot-instance (into-array MouseButton [MouseButton/PRIMARY]))
  (sync-fx!)
  robot-instance)

(defn test-dragboard
  "A Dragboard holding `content` (a ClipboardContent) that offers the
   transfer `modes`, for synthetic drag events. An entry with a nil value
   announces its format and hides its content, as a platform may during a
   drag. With :put? false its setContent fails (returns false), as a
   platform's that can't take the content. FX thread only."
  [content modes & {:keys [put?] :or {put? true}}]
  (let [store (atom (into {} content))]
    (DragboardHelper/createDragboard
     (reify TKClipboard
       (getContentTypes [_] (set (keys @store)))
       (putContent [_ pairs]
         (when put?
           (doseq [^Pair p pairs] (swap! store assoc (.getKey p) (.getValue p))))
         (boolean put?))
       (getContent [_ fmt] (get @store fmt))
       (hasContent [_ fmt] (contains? @store fmt))
       (getTransferModes [_] (set modes))
       (setDragView [_ _])
       (setDragViewOffsetX [_ _])
       (setDragViewOffsetY [_ _])
       (getDragView [_] nil)
       (getDragViewOffsetX [_] 0.0)
       (getDragViewOffsetY [_] 0.0)))))

(defn fire-drop!
  "Drag `content` (a ClipboardContent) over node-local (x, y) of `node` and,
   when the node accepts and :drop? isn't false, drop it there. Fires
   synthetic DragEvents (DRAG_ENTERED, DRAG_OVER, DRAG_DROPPED, and
   DRAG_EXITED unless :exit? is false), because the headless glass platform
   can't run a real drag-and-drop: its DnD clipboard throws
   UnsupportedOperationException. The drag source isn't involved: the
   events' gesture source is :gesture-source (default nil, a drag from
   outside the app), and nothing ends its drag (fire-drag-done!). Each
   call drags a board of its own. :mode is the one transfer mode the drag
   offers (default COPY, as bank drags do). Returns {:accepted? :completed?}."
  [^Node node content x y & {:keys [drop? exit? mode gesture-source]
                             :or {drop? true exit? true mode TransferMode/COPY}}]
  (let [result (run-on-fx-thread!
                (fn []
                  (let [db (test-dragboard content [mode])
                        scene-p (.localToScene node (double x) (double y))
                        screen-p (.localToScreen node (double x) (double y))
                        event (fn [type mode]
                                (DragEvent. type db (.getX scene-p) (.getY scene-p)
                                            (.getX screen-p) (.getY screen-p)
                                            mode gesture-source node nil))
                        _ (Event/fireEvent node (event DragEvent/DRAG_ENTERED mode))
                        over (event DragEvent/DRAG_OVER mode)
                        _ (Event/fireEvent node over)
                        accepted? (.isAccepted over)
                        dropped (when (and accepted? drop?)
                                  (let [d (event DragEvent/DRAG_DROPPED (.getAcceptedTransferMode over))]
                                    (Event/fireEvent node d)
                                    d))]
                    (when exit?
                      (Event/fireEvent node (event DragEvent/DRAG_EXITED mode)))
                    {:accepted? accepted?
                     :completed? (boolean (some-> ^DragEvent dropped .isDropCompleted))})))]
    (sync-fx!)
    result))

(defn fire-drag-detected!
  "A drag gesture detected at the centre of node, as the mouse starts one:
   the node's drag-detected handlers run (a drag source starts its drag)."
  [^Node node]
  (run-on-fx-thread!
   #(let [b (.getBoundsInLocal node)
          x (/ (+ (.getMinX b) (.getMaxX b)) 2)
          y (/ (+ (.getMinY b) (.getMaxY b)) 2)
          scene (.localToScene node (double x) (double y))
          screen (.localToScreen node (double x) (double y))]
      (Event/fireEvent node (MouseEvent. MouseEvent/DRAG_DETECTED (.getX scene) (.getY scene)
                                         (.getX screen) (.getY screen) MouseButton/PRIMARY 1
                                         false false false false true false false false false false nil))))
  (sync-fx!))

(defn start-test-drag!
  "Start a drag at node as the mouse does (fire-drag-detected!), with the
   native start (drag-drop-cell's open-dragboard!) replaced, since the
   headless platform's throws: how :ok (the default) gives it a
   test-dragboard, :refuse one whose setContent fails, :throw an
   UnsupportedOperationException. Returns how many times the native start
   ran: 0 when node started no drag."
  ([node] (start-test-drag! node :ok))
  ([node how]
   (let [starts (atom 0)]
     (with-redefs-fn {#'dd/open-dragboard!
                      (fn [_ modes]
                        (swap! starts inc)
                        (case how
                          :ok (test-dragboard {} modes)
                          :refuse (test-dragboard {} modes :put? false)
                          :throw (throw (UnsupportedOperationException. "no drag-and-drop here"))))}
       #(fire-drag-detected! node))
     @starts)))

(defn fire-drag-done!
  "The end of the drag node started, as the platform reports it to the
   source: DRAG_DONE with transfer `mode`, what the target accepted, or nil
   for a drag cancelled (Escape) or released where nothing took it."
  [^Node node mode]
  (run-on-fx-thread!
   #(Event/fireEvent node (DragEvent. DragEvent/DRAG_DONE (test-dragboard {} (if mode [mode] []))
                                      0.0 0.0 0.0 0.0 mode node nil nil)))
  (sync-fx!))

(def ^:private drag-steps 4)

(defn drag-by!
  "Press the primary button at (x, y) inside the node found by selector
   (node-local coordinates from its top-left), move by dx/dy in steps, and
   release. With :hold? true, returns before releasing (call release!)."
  ([robot-instance selector x y dx dy] (drag-by! robot-instance selector x y dx dy nil))
  ([^FxRobot robot-instance ^String selector x y dx dy {:keys [hold? steps] :or {steps drag-steps}}]
   (wait-for! #(some? (query selector)))
   (let [^Node node (query selector)]
     (.moveTo robot-instance node Pos/TOP_LEFT (Point2D. (double x) (double y)) Motion/DIRECT)
     (.press robot-instance (into-array MouseButton [MouseButton/PRIMARY]))
     (sync-fx!)
     (dotimes [_ steps]
       (.moveBy robot-instance (/ (double dx) steps) (/ (double dy) steps))
       (sync-fx!))
     (when-not hold?
       (.release robot-instance (into-array MouseButton [MouseButton/PRIMARY]))
       (sync-fx!)))
   robot-instance))

(defn fire-drag!
  "Drag node by dx, dy from its centre with mouse events fired at it, the
   primary button down: pressed, dragged in steps and released; with :hold?
   true it returns before the release, as a fn to call. Headless, a robot
   drag (drag-by!) leaves the node it pressed once the mouse does: the glass
   robot's drag events don't carry the button, so the events after that,
   the release too, go to the nodes under the mouse. A small handle, such as
   a split pane's divider, needs this instead."
  [^Node node dx dy & {:keys [hold? steps] :or {steps drag-steps}}]
  (let [[x0 y0] (run-on-fx-thread! #(let [b (.localToScene node (.getBoundsInLocal node))]
                                      [(/ (+ (.getMinX b) (.getMaxX b)) 2)
                                       (/ (+ (.getMinY b) (.getMaxY b)) 2)]))
        fire! (fn [event-type x y]
                (run-on-fx-thread!
                 #(let [local (.sceneToLocal node (double x) (double y))]
                    (fire-mouse-at! node event-type (.getX local) (.getY local))))
                (sync-fx!))
        release! #(fire! MouseEvent/MOUSE_RELEASED (+ x0 dx) (+ y0 dy))]
    (fire! MouseEvent/MOUSE_PRESSED x0 y0)
    (doseq [i (range 1 (inc steps))]
      (fire! MouseEvent/MOUSE_DRAGGED (+ x0 (* dx (/ i steps))) (+ y0 (* dy (/ i steps)))))
    (if hold? release! (release!))))

(defn release!
  "Release the primary mouse button (ends a drag-by! with :hold? true)."
  [^FxRobot robot-instance]
  (.release robot-instance (into-array MouseButton [MouseButton/PRIMARY]))
  (sync-fx!)
  robot-instance)

(defn fill!
  "Replace the text of a TextInputControl found by CSS selector. Sets the
   text on the FX thread, so it doesn't depend on OS window focus. Use type!
   when the test needs real per-character key events."
  [^FxRobot robot-instance ^String selector ^String text]
  (wait-for! #(some? (query selector)))
  (let [^TextInputControl node (query selector)]
    (.interact robot-instance
               (reify Runnable
                 (run [_]
                   (.requestFocus node)
                   (.setText node text)
                   (.positionCaret node (count text)))))
    (sync-fx!)
    robot-instance))

(defn fill-node!
  "Set the text of field and fire its action, as typing a value and pressing
   Enter does. Runs on the FX thread, inline when called from it, and doesn't
   sync."
  [^TextInputControl field ^String text]
  (run-on-fx-thread!
   #(do (.setText field text)
        (.fireEvent field (ActionEvent.)))))

(defn type!
  "Clear a TextInputControl, then type text with real key events. Needs a
   focused window (always true headless; not always on macOS visible runs)."
  [^FxRobot robot-instance ^String selector ^String text]
  (wait-for! #(some? (query selector)))
  (let [^TextInputControl node (query selector)]
    (.interact robot-instance
               (reify Runnable
                 (run [_]
                   (.requestFocus node)
                   (.clear node))))
    (single-click! node #(.clickOn ^FxRobotInterface robot-instance node
                                   (into-array MouseButton [MouseButton/PRIMARY])))
    (.write robot-instance text)
    (sync-fx!)
    robot-instance))

(defn select!
  "Select a ComboBox item by its displayed value."
  [^FxRobot robot-instance selector item]
  (wait-for! #(some? (query selector)))
  (.interact robot-instance
             (reify Runnable
               (run [_]
                 (let [^ComboBox combo (query selector)
                       value (some #(when (or (= item (str %))
                                              (= item (:name %)))
                                      %)
                                   (.getItems combo))]
                   (when-not value
                     (throw (ex-info "ComboBox item not found"
                                     {:selector selector :item item})))
                   (.select (.getSelectionModel combo) value)))))
  (sync-fx!)
  robot-instance)

(defn check!
  [^FxRobot robot-instance selector]
  (.interact robot-instance
             (reify Runnable
               (run [_]
                 (.setSelected ^CheckBox (query selector) true))))
  (sync-fx!)
  robot-instance)

(defn uncheck!
  [^FxRobot robot-instance selector]
  (.interact robot-instance
             (reify Runnable
               (run [_]
                 (.setSelected ^CheckBox (query selector) false))))
  (sync-fx!)
  robot-instance)

(defn pick-color!
  "Set picker to color and fire its action, as picking a colour from it
   does. Call it on the FX thread."
  [^ColorPicker picker ^Color color]
  (.setValue picker color)
  (.fireEvent picker (ActionEvent.)))

(defn slide!
  [^FxRobot robot-instance selector value]
  (.interact robot-instance
             (reify Runnable
               (run [_]
                 (.setValue ^javafx.scene.control.Slider (query selector)
                            (double value)))))
  (sync-fx!)
  robot-instance)

(defn hover!
  [^FxRobot robot-instance selector]
  (wait-for! #(some? (query selector)))
  (.moveTo ^FxRobotInterface robot-instance (query selector))
  (sync-fx!)
  robot-instance)

(defn press!
  "Press a JavaFX key through TestFX, or a chord: the keys pressed in order,
   then released in reverse."
  [^FxRobot robot-instance & keys]
  (.push robot-instance ^"[Ljavafx.scene.input.KeyCode;" (into-array KeyCode keys))
  (sync-fx!)
  robot-instance)

(defn submit!
  "Fire the action event for a text input, equivalent to pressing Enter."
  [^FxRobot robot-instance selector]
  (.interact robot-instance
             (reify Runnable
               (run [_]
                 (Event/fireEvent (query selector) (ActionEvent.)))))
  (sync-fx!)
  robot-instance)

(defn tooltip-text
  "The text of the tooltip on the node query finds for selector, or nil."
  [selector]
  (let [node (query selector)]
    (run-on-fx-thread! #(when (instance? Control node)
                          (some-> (.getTooltip ^Control node) .getText)))))

(defn node-text
  "Return text for standard JavaFX labels and text inputs."
  [^String selector]
  (let [^Node node (query selector)]
    (cond
      (instance? Labeled node) (.getText ^Labeled node)
      (instance? TextInputControl node) (.getText ^TextInputControl node)
      :else nil)))

(defn assert-text!
  "Auto-wait for a node's text and assert the final value."
  ([selector expected]
   (assert-text! default-timeout-ms selector expected))
  ([timeout-ms selector expected]
   (wait-for! timeout-ms #(= expected (node-text selector)))
   (is (= expected (node-text selector)))))

(defn assert-visible! [selector]
  (wait-for! #(visible? selector))
  (is (visible? selector)))

(defn assert-enabled! [selector]
  (wait-for! #(enabled? selector))
  (is (enabled? selector)))

(defn assert-disabled! [selector]
  (wait-for! #(not (enabled? selector)))
  (is (not (enabled? selector))))

(defn assert-selected! [selector]
  (wait-for! #(selected? selector))
  (is (selected? selector)))

(defn assert-count! [selector expected]
  (wait-for! #(= expected (count (query-all selector))))
  (is (= expected (count (query-all selector)))))

(defn assert-no-node! [selector]
  (wait-for! #(empty? (query-all selector)))
  (is (empty? (query-all selector))))

(defn bank-button
  "The first effect-bank button (.bank-item-btn) whose text is text, or nil."
  ^Button [text]
  (let [nodes (query-all ".bank-item-btn")]
    (run-on-fx-thread! #(some (fn [n] (when (and (instance? Button n) (= text (.getText ^Button n))) n)) nodes))))

(defn showing-context-menu
  "The ContextMenu showing now, or the showing one whose id is id; nil when
   none is."
  (^ContextMenu [] (showing-context-menu nil))
  (^ContextMenu [id]
   (run-on-fx-thread!
    #(some (fn [^Window w]
             (when (and (instance? ContextMenu w) (.isShowing w)
                        (or (nil? id) (= id (.getId ^ContextMenu w))))
               w))
           (vec (Window/getWindows))))))

(defn hide-context-menus!
  "Hide every ContextMenu window, the MenuButtons' popups among them."
  []
  (run-on-fx-thread! #(doseq [w (vec (Window/getWindows))]
                        (when (instance? ContextMenu w) (.hide ^ContextMenu w))))
  (sync-fx!))

(defn menu-items
  "The items of a ContextMenu, Menu or MenuButton, or of a Control's context
   menu, as a vector: the items' own order, separators and hidden ones too. A
   selector names the first node that matches it (query-all); nil when it
   matches none, as while a re-render replaces it, so a wait-for! goes on
   waiting."
  [menu]
  (when-let [menu (if (string? menu) (first (query-all menu)) menu)]
    (run-on-fx-thread!
     #(vec (condp instance? menu
             ContextMenu (.getItems ^ContextMenu menu)
             Menu (.getItems ^Menu menu)
             MenuButton (.getItems ^MenuButton menu)
             Control (some-> (.getContextMenu ^Control menu) .getItems))))))

(defn menu-texts
  "The text of each of menu's items (menu-items) that has one."
  [menu]
  (let [items (menu-items menu)]
    (run-on-fx-thread! #(into [] (keep (fn [^MenuItem item] (.getText item))) items))))

(defn menu-label
  "An item's text as a menu shows its name: trimmed, without the \"✓ \" a
   ticked item starts with, \"\" for none."
  [^MenuItem item]
  (run-on-fx-thread! #(str/trim (str/replace (str (.getText item)) #"^✓ " ""))))

(defn menu-item
  "The first of menu's items (menu-items, or a vector of items) that match
   picks: {:text t}, {:label t} or {:id id} by the item's text, menu-label
   or id, or a fn called with the item on the FX thread. nil when none is
   picked."
  ^MenuItem [menu match]
  (let [items (if (sequential? menu) menu (menu-items menu))
        match? (if (fn? match)
                 match
                 (let [[k v] (first match)]
                   (case k
                     :text #(= v (.getText ^MenuItem %))
                     :label #(= v (menu-label %))
                     :id #(= v (.getId ^MenuItem %)))))]
    (run-on-fx-thread! #(some (fn [item] (when (match? item) item)) items))))

(defn fire-menu-item!
  "Fire the item of menu that matches (menu-item), as a click on it does,
   and flush the render; a ContextMenu given as menu is hidden first. The
   item fired, or nil when none matches."
  ^MenuItem [menu match]
  (when-let [^MenuItem item (menu-item menu match)]
    (run-on-fx-thread! #(do (when (instance? ContextMenu menu) (.hide ^ContextMenu menu))
                            (.fire item)))
    (sync-fx!)
    item))

(defn pick-menu-item!
  "Fire the item of menu whose menu-label is label (fire-menu-item!), and
   assert that there was one: the failure lists the labels there are."
  [menu label]
  (let [items (if (sequential? menu) menu (menu-items menu))]
    (is (some? (fire-menu-item! items {:label label}))
        (str "an item " (pr-str label) " in " (mapv menu-label items)))))

(defn fire-context-menu-item!
  "Wait for a ContextMenu to show, then fire its item that matches
   (fire-menu-item!). Throws when none does."
  [match]
  (wait-for! #(some? (showing-context-menu)))
  (let [menu (showing-context-menu)]
    (or (fire-menu-item! menu match)
        (throw (ex-info (str "No item " (pr-str match) " in the context menu")
                        {:match match :texts (menu-texts menu)})))))

(defn screenshot!
  "Capture a node matching selector, or the first active scene root, to PNG."
  [selector file-path]
  (let [^Node node (or (and selector (query selector))
                       (active-root))
        file (File. file-path)]
    (when-let [parent (.getParentFile file)]
      (.mkdirs parent))
    (run-on-fx-thread!
     (fn []
       (let [image (.snapshot node (SnapshotParameters.) nil)]
         (ImageIO/write (SwingFXUtils/fromFXImage image nil) "png" file))))
    file-path))

(defn color-hex
  "A colour as #RRGGBB, its opacity left out."
  [^Color c]
  (let [byte (fn [v] (Math/round (* 255.0 (double v))))]
    (format "#%02X%02X%02X" (byte (.getRed c)) (byte (.getGreen c)) (byte (.getBlue c)))))

(defn background-fill
  "The colour of region's first background fill once its CSS is applied, or
   nil when it has none."
  ^Color [^Region region]
  (run-on-fx-thread!
   #(do (.applyCss region)
        (some-> region .getBackground .getFills ^BackgroundFill first .getFill))))

(defn fill-hex
  "region's first background fill as #RRGGBB (color-hex), or nil."
  [region]
  (some-> (background-fill region) color-hex))

(defn node-pixels
  "The pixels of the first node matching selector, from a snapshot on the FX
   thread: a vector of ARGB ints, row by row, the snapshot's :width and
   :height in its metadata."
  [selector]
  (let [^Node node (query selector)]
    (run-on-fx-thread!
     (fn []
       (let [image (.snapshot node (SnapshotParameters.) nil)
             w (int (.getWidth image))
             h (int (.getHeight image))
             argb (int-array (* w h))]
         (.getPixels (.getPixelReader image) 0 0 w h (PixelFormat/getIntArgbInstance) argb 0 w)
         (with-meta (vec argb) {:width w :height h}))))))

(defn on-fx-thread
  "(f) on the FX thread, waiting for its value."
  [f]
  (run-on-fx-thread! f))

(defn main-window
  "The main window: the one that shows #main-layout."
  ^Stage []
  (some-> ^Node (first (query-all "#main-layout")) .getScene .getWindow))

(defn set-size!
  "Give a window this size on the FX thread, as the OS does when the user
   resizes it, at the screen's top-left corner. The layout follows later:
   wait for it with wait-for!. Headless, the screen is 1000×1000 and a
   window that reaches past its last row can't be drawn (the headless
   window's blit throws), so keep (+ y height) under 1000 there."
  [^Window window width height]
  (run-on-fx-thread! #(doto window
                        (.setX 0.0)
                        (.setY 0.0)
                        (.setWidth (double width))
                        (.setHeight (double height))))
  (sync-fx!))

(defn scene-bounds
  "A node's bounds in its scene: [min-x min-y max-x max-y]."
  [^Node node]
  (run-on-fx-thread! #(let [b (.localToScene node (.getBoundsInLocal node))]
                        [(.getMinX b) (.getMinY b) (.getMaxX b) (.getMaxY b)])))

(defn shown-text
  "The text a Labeled shows: all of its text, or the part that fits and an
   ellipsis when it is too narrow (its skin's text node)."
  [^Labeled node]
  (run-on-fx-thread! #(some-> ^Text (.lookup node ".text") .getText)))
