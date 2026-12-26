(ns laser-show.ui-test.fixtures-test
  "with-app: the window fits the headless screen, an uncaught exception fails the test
   it was thrown in with its screenshot, and a mount that throws is that test's error
   instead of ending the run."
  (:require [clojure.java.io :as io]
            [clojure.test :as test :refer [deftest is use-fixtures]]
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
    (is (false? (history/derive-dirty s s)) "the window is this computer's, not the show's, so the show isn't unsaved for it")))

(defn- f-nested-test!
  [ns sym f]
  (intern ns (with-meta sym {:test f}) (fn [])))

(defn- f-run-nested
  [vars]
  (let [reports (atom [])]
    (binding [test/report (fn [m]
                            (when (#{:fail :error} (:type m))
                              (swap! reports conj (assoc m :var (first test/*testing-vars*)))))
                 test/*report-counters* (ref test/*initial-report-counters*)]
      (test/test-vars vars))
    @reports))

(defn- f-root-message [^Throwable e]
  (ex-message (last (take-while some? (iterate #(.getCause ^Throwable %) e)))))

(deftest fx-thread-exception-fails-its-own-test-test
  (let [nested (doto (create-ns 'laser-show.ui-test.fixtures-test.f-nested)
                 (alter-meta! assoc ::test/each-fixtures [fixtures/with-app]))
        throws (f-nested-test! nested 'f-throws-on-the-fx-thread
                               #(do (Platform/runLater (fn [] (throw (ex-info "f-thrown in its test" {}))))
                                    (ui/sync-fx!)
                                    (is true)))
        dies (f-nested-test! nested 'f-a-thread-dies
                             #(do (doto (Thread. ^Runnable (fn [] (throw (ex-info "f-uncaught on another thread" {}))))
                                    (.start)
                                    (.join))
                                  (is true)))
        clicks (f-nested-test! nested 'f-clicks-after-it
                               #(do (ui/click! (ui/robot) "#effects-tab")
                                    (ui/wait-for! (fn [] (= :effects (get-in (state/get-raw-state) [:ui :active-tab]))))))
        shot (io/file "test-results/laser-show/ui-test/fixtures-test/f-nested/f-throws-on-the-fx-thread.png")]
    (io/delete-file shot true)
    (try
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
  (let [needs-the-app (fn [f]
                        (if (app/test-mode?)
                          (f)
                          (throw (ex-info "f-thrown by a later fixture" {}))))
        nested (doto (create-ns 'laser-show.ui-test.fixtures-test.f-mounts)
                 (alter-meta! assoc ::test/each-fixtures [fixtures/with-app needs-the-app]))
        ran (atom [])
        fails (f-nested-test! nested 'f-its-mount-throws #(swap! ran conj :first))
        fails-twice (f-nested-test! nested 'f-a-later-fixture-throws-too #(swap! ran conj :second))
        mounts (f-nested-test! nested 'f-mounts-after-them
                               #(do (swap! ran conj :third)
                                    (ui/wait-for! (fn [] (some? (ui/main-window))))))
        start-test! app/start-test!
        calls (atom 0)]
    (try
      (let [reports (with-redefs [app/start-test! (fn [& args]
                                                    (if (<= (swap! calls inc) 2)
                                                      (throw (ex-info "f-thrown by the mount" {}))
                                                      (apply start-test! args)))]
                      (f-run-nested [fails fails-twice mounts]))
            unmounted [:error "Its app didn't mount, so the test didn't run" "f-thrown by the mount"]]
        (is (= [unmounted
                unmounted
                [:error "A fixture after with-app threw, with no app mounted" "f-thrown by a later fixture"]]
               (mapv (juxt :type :message #(some-> % :actual f-root-message)) reports))
            "each mount's error, and with no app left the later fixture's too")
        (is (= 'f-its-mount-throws (:name (meta (:var (first reports))))) "the error of the test it was mounting for")
        (is (= [:third] @ran) "which didn't run; the next one that mounts did"))
      (finally
        (remove-ns 'laser-show.ui-test.fixtures-test.f-mounts)))))
