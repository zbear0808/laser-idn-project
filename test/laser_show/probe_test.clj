(ns laser-show.probe-test
  "dev/laser_show/probe.clj, the app-repl skill's one-shot probe: it keeps
   the rig file and the add-ons folder in temp folders, runs its script on
   an app start-test! mounted, with plorer's helpers and the main window up,
   and its exit code says whether that threw. run-script is -main without
   System/exit. dev/ is on the classpath only with the :dev alias, so CI
   runs this namespace in a :dev step too (build-and-test.yml); without it,
   each test checks only that this JVM isn't in dev mode."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.app :as app]
            [laser-show.dev-config :as dev-config])
  (:import [java.io File StringWriter]))

(defn- f-with-probe
  "(f run-script) where dev/ is on the classpath."
  [f]
  (if (io/resource "laser_show/probe.clj")
    (f (requiring-resolve 'laser-show.probe/run-script))
    (is (not (dev-config/dev-mode?)) "dev mode, but no dev/ on the classpath")))

(defn- f-script!
  "A temp file holding code, for the probe to load: its path."
  [code]
  (let [f (File/createTempFile "laser-show-probe-test" ".clj")]
    (.deleteOnExit f)
    (spit f code)
    (str f)))

(def ^:private f-isolation-props ["laser-show.rig-file" "laser-show.addons-dir" "laser-show.recent-file"])

(defn- f-unisolated
  "(f) with this JVM's rig file and add-ons properties cleared, as in one
   nobody has isolated (the test runner did), then put back."
  [f]
  (let [old (mapv #(System/getProperty %) f-isolation-props)]
    (run! #(System/clearProperty %) f-isolation-props)
    (try
      (f)
      (finally
        (doseq [[prop v] (map vector f-isolation-props old)]
          (if v (System/setProperty prop v) (System/clearProperty prop)))))))

(def ^:private f-seen
  "What a probe's script saw, which the script puts here."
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
                                  "   :test-mode? (laser-show.app/test-mode?)\n"
                                  "   :window? (some? (main-window))})\n"))
           code (f-unisolated #(run-script script))
           {:keys [rig addons test-mode? window?]} @f-seen]
       (is (= 0 code))
       (is (true? test-mode?) "the script ran on an app start-test! mounted")
       (is (true? window?) "in user, with plorer's helpers loaded and the main window up")
       (is (and rig (f-in-temp? rig) (str/ends-with? rig "rig.edn")) (str "the rig file in a temp folder, not the user's: " rig))
       (is (and addons (f-in-temp? addons)) (str "the add-ons folder in a temp folder, not the user's: " addons))
       (is (not (app/test-mode?)) "and the app stopped after it")))))

(deftest probe-exits-1-when-the-script-throws-test
  (f-with-probe
   (fn [run-script]
     (let [script (f-script! "(throw (ex-info \"f-thrown by the probe's script\" {}))\n")
           err (StringWriter.)
           code (binding [*err* err] (run-script script))]
       (is (= 1 code))
       (is (str/includes? (str err) "f-thrown by the probe's script") "with the trace")
       (is (not (app/test-mode?)) "and the app stopped after it")))))
