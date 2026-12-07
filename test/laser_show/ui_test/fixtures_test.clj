(ns laser-show.ui-test.fixtures-test
  "with-app, which mounts every UI test's app (ui-test.fixtures): the main
   window fits JavaFX's headless screen; an exception uncaught on the FX
   thread or another thread fails the test it was thrown in, with that
   test's screenshot, instead of the next one that uses a robot; and a mount
   that throws is an error of the test it was for, which then doesn't run,
   instead of ending the whole run."
  (:require [clojure.java.io :as io]
            [clojure.test :as t :refer [deftest is use-fixtures]]
            [laser-show.app :as app]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.application Platform]
           [javafx.geometry Rectangle2D]
           [javafx.stage Screen Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- f-bounds
  "[x y width height] of a rectangle, or of a window."
  [x]
  (if (instance? Window x)
    (let [^Window w x] [(.getX w) (.getY w) (.getWidth w) (.getHeight w)])
    (let [^Rectangle2D r x] [(.getMinX r) (.getMinY r) (.getWidth r) (.getHeight r)])))

(deftest ^:os-specific main-window-fits-the-headless-screen-test
  (ui/wait-for! #(some? (ui/main-window)))
  (let [[sx sy sw sh :as screen] (ui/on-fx-thread #(f-bounds (.getVisualBounds (Screen/getPrimary))))
        [x y w h :as window] (ui/on-fx-thread #(f-bounds (ui/main-window)))
        s (state/get-raw-state)]
    (when (ui/headless?)
      (is (= [0.0 0.0 1000.0 1000.0] screen) "JavaFX's headless screen (HeadlessApplication)"))
    (is (= [1000.0 800.0] [w h]))
    (is (and (<= sx x) (<= sy y) (<= (+ x w) (+ sx sw)) (<= (+ y h) (+ sy sh)))
        (str "the window " window " inside the screen " screen))
    (is (= {:width 1000 :height 800} (select-keys (get-in s [:config :window]) [:width :height])))
    (is (false? (history/derive-dirty s s)) "the saved baseline has that size too, so the show isn't unsaved for it")))

(defn- f-nested-test!
  "A test var named sym in ns whose body is f."
  [ns sym f]
  (intern ns (with-meta sym {:test f}) (fn [])))

(defn- f-run-nested
  "Run vars as clojure.test runs a namespace's tests, each under with-app,
   and return what they reported, but the passes: [{:type :var :actual}],
   :var the test that was running."
  [vars]
  (let [reports (atom [])]
    (binding [t/report (fn [m]
                         (when (#{:fail :error} (:type m))
                           (swap! reports conj (assoc m :var (first t/*testing-vars*)))))
              t/*report-counters* (ref t/*initial-report-counters*)]
      (t/test-vars vars))
    @reports))

(defn- f-root-message [^Throwable e]
  (ex-message (last (take-while some? (iterate #(.getCause ^Throwable %) e)))))

(deftest fx-thread-exception-fails-its-own-test-test
  (let [nested (doto (create-ns 'laser-show.ui-test.fixtures-test.f-nested)
                 (alter-meta! assoc ::t/each-fixtures [fixtures/with-app]))
        throws (f-nested-test! nested 'f-throws-on-the-fx-thread
                               #(do (Platform/runLater (fn [] (throw (ex-info "f-thrown in its test" {}))))
                                    (ui/sync-fx!)
                                    (is true)))
        ;; A thread with no handler of its own, as the show clock's or an
        ;; engine's: its exception goes to the JVM's default handler, TestFX's
        dies (f-nested-test! nested 'f-a-thread-dies
                             #(do (doto (Thread. ^Runnable (fn [] (throw (ex-info "f-uncaught on another thread" {}))))
                                    (.start)
                                    (.join))
                                  (is true)))
        ;; A robot's click: TestFX would throw what it still held here
        clicks (f-nested-test! nested 'f-clicks-after-it
                               #(do (ui/click! (ui/robot) "#effects-tab")
                                    (ui/wait-for! (fn [] (= :effects (get-in (state/get-raw-state) [:ui :active-tab]))))))
        shot (io/file "test-results/laser-show/ui-test/fixtures-test/f-nested/f-throws-on-the-fx-thread.png")]
    (io/delete-file shot true)
    (try
      ;; Thrown before the tests start: none of theirs
      (Platform/runLater (fn [] (throw (ex-info "f-thrown before the tests" {}))))
      (ui/sync-fx!)
      (let [reports (f-run-nested [throws dies clicks])]
        (is (= [['f-throws-on-the-fx-thread :error "f-thrown in its test"]
                ['f-a-thread-dies :error "f-uncaught on another thread"]]
               (mapv (fn [{:keys [var type actual]}]
                       [(:name (meta var)) type (some-> actual f-root-message)])
                     reports))
            "only the tests whose exceptions went uncaught fail, and the next one's click doesn't")
        (is (every? #(= "Uncaught on the FX thread or another thread while its app was mounted" (:message %)) reports))
        (is (.isFile shot) "with its own screenshot, taken while its app was mounted"))
      (finally
        (io/delete-file shot true)
        (io/delete-file (io/file "test-results/laser-show/ui-test/fixtures-test/f-nested/f-a-thread-dies.png") true)
        (remove-ns 'laser-show.ui-test.fixtures-test.f-nested)))))

(deftest a-mount-that-throws-is-an-error-of-its-test-test
  (let [nested (doto (create-ns 'laser-show.ui-test.fixtures-test.f-mounts)
                 (alter-meta! assoc ::t/each-fixtures [fixtures/with-app]))
        ran (atom [])
        fails (f-nested-test! nested 'f-its-mount-throws #(swap! ran conj :first))
        mounts (f-nested-test! nested 'f-mounts-after-it
                               #(do (swap! ran conj :second)
                                    (ui/wait-for! (fn [] (some? (ui/main-window))))))
        start-test! app/start-test!
        calls (atom 0)]
    (try
      (let [reports (with-redefs [app/start-test! (fn [& args]
                                                    (if (= 1 (swap! calls inc))
                                                      (throw (ex-info "f-thrown by the mount" {}))
                                                      (apply start-test! args)))]
                      (f-run-nested [fails mounts]))]
        (is (= [['f-its-mount-throws :error "f-thrown by the mount"]]
               (mapv (fn [{:keys [var type actual]}]
                       [(:name (meta var)) type (some-> actual f-root-message)])
                     reports))
            "the error of the test it was mounting for")
        (is (= [:second] @ran) "which didn't run; the next one did, on a mount of its own"))
      (finally
        (remove-ns 'laser-show.ui-test.fixtures-test.f-mounts)))))

(deftest a-later-fixture-that-throws-after-a-failed-mount-is-reported-too-test
  (let [nested (create-ns 'laser-show.ui-test.fixtures-test.f-later)
        ;; As rig_card_test's with-recording-driver, which waits on app state
        needs-the-app (fn [f]
                        (if (app/test-mode?)
                          (f)
                          (throw (ex-info "f-thrown by a later fixture, with no app" {}))))
        _ (alter-meta! nested assoc ::t/each-fixtures [fixtures/with-app needs-the-app])
        ran (atom [])
        fails (f-nested-test! nested 'f-its-mount-throws-too #(swap! ran conj :first))
        mounts (f-nested-test! nested 'f-mounts-after-that
                               #(do (swap! ran conj :second)
                                    (ui/wait-for! (fn [] (some? (ui/main-window))))))
        start-test! app/start-test!
        calls (atom 0)]
    (try
      (let [reports (with-redefs [app/start-test! (fn [& args]
                                                    (if (= 1 (swap! calls inc))
                                                      ;; As start-test! does first: no app is left mounted
                                                      (do (app/stop!)
                                                          (throw (ex-info "f-thrown by the mount, again" {})))
                                                      (apply start-test! args)))]
                      (f-run-nested [fails mounts]))]
        (is (= [[:error "Its app didn't mount, so the test didn't run" "f-thrown by the mount, again"]
                [:error "A fixture after with-app threw, with no app mounted" "f-thrown by a later fixture, with no app"]]
               (mapv (juxt :type :message #(some-> % :actual f-root-message)) reports))
            "the mount's error, and the later fixture's, neither one dropped")
        (is (= [:second] @ran) "the test didn't run; the next one did, on a mount of its own"))
      (finally
        (remove-ns 'laser-show.ui-test.fixtures-test.f-later)))))
