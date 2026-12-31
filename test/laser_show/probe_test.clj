(ns laser-show.probe-test
  "dev/laser_show/probe.clj: it isolates the app folder, runs its
   script on a start-test! app with plorer's helpers, and exits by whether that
   threw. dev/ needs :dev (CI's :dev step); without it each test checks the JVM
   isn't in dev mode."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.app :as app]
            [laser-show.dev-config :as dev-config]
            [laser-show.test-support.isolation :as isolation])
  (:import [java.io File StringWriter]))

(defn- f-with-probe
  [f]
  (if (io/resource "laser_show/probe.clj")
    (f (requiring-resolve 'laser-show.probe/run-script))
    (is (not (dev-config/dev-mode?)) "dev mode, but no dev/ on the classpath")))

(defn- f-script!
  [code]
  (let [f (File/createTempFile "laser-show-probe-test" ".clj")]
    (.deleteOnExit f)
    (spit f code)
    (str f)))

(def ^:private f-isolation-props ["laser-show.app-dir" "laser-show.addons-dir"])

(defn- f-unisolated
  [f]
  (isolation/with-system-properties (zipmap f-isolation-props (repeat nil)) f))

(def ^:private f-seen
  (atom nil))

(defn- f-in-temp? [path]
  (.startsWith (.toPath (io/file path)) (.toPath (io/file (System/getProperty "java.io.tmpdir")))))

(deftest probe-isolates-the-rig-and-addons-test
  (f-with-probe
   (fn [run-script]
     (reset! f-seen nil)
     (let [script (f-script! (str "(reset! @#'laser-show.probe-test/f-seen\n"
                                  "  {:rig (laser-show.state.persistent/default-rig-file)\n"
                                  "   :addons (str (laser-show.output.addons/addons-dir))\n"
                                  "   :app (laser-show.common.app-dirs/app-dir)\n"
                                  "   :running? (laser-show.app/running?)\n"
                                  "   :test-mode? (laser-show.app/test-mode?)\n"
                                  "   :window? (some? (main-window))})\n"))
           code (f-unisolated #(run-script script))
           {:keys [rig addons app running? test-mode? window?]} @f-seen]
       (is (= 0 code))
       (is (true? running?))
       (is (true? test-mode?) "the script ran on an app start-test! mounted")
       (is (true? window?) "in user, with plorer's helpers loaded and the main window up")
       (is (and rig (f-in-temp? rig) (str/ends-with? rig "rig.edn")) (str "the rig file in a temp folder, not the user's: " rig))
       (is (and addons (f-in-temp? addons)) (str "the add-ons folder in a temp folder, not the user's: " addons))
       (is (and app (f-in-temp? app)) (str "the app folder in a temp folder, not the user's: " app))
       (is (not (or (app/running?) (app/test-mode?))) "and the app stopped after it")))))

(deftest probe-exits-1-when-the-script-throws-test
  (f-with-probe
   (fn [run-script]
     (let [script (f-script! "(throw (ex-info \"f-thrown by the probe's script\" {}))\n")
           err (StringWriter.)
           code (binding [*err* err] (run-script script))]
       (is (= 1 code))
       (is (str/includes? (str err) "f-thrown by the probe's script") "with the trace")
       (is (not (app/test-mode?)) "and the app stopped after it")))))
