(ns laser-show.test-support.isolation-test
  "isolated, which ui-test.fixtures/with-app wraps each test in: in a JVM
   nobody isolated (a REPL), it points the app folder, and every file the app
   keeps there, at a temp folder for the test and clears it after, and it
   leaves one that was set alone. The test runner sets the property before any
   test, so each test here clears it first and puts it back after."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.output.addons :as addons]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.test-support.isolation :as isolation]))

(defn- f-iso-app-dir []
  (System/getProperty "laser-show.app-dir"))

(defn- f-iso-with
  [app-dir f]
  (isolation/with-system-properties {"laser-show.app-dir" app-dir "laser-show.addons-dir" nil} f))

(defn- f-iso-paths []
  {:rig (persistent/default-rig-file)
   :recent (recent-file/default-path)
   :settings (settings-file/default-path)
   :addons (str (addons/addons-dir))
   :logs (app-dirs/logs-dir)})

(defn- f-iso-in? [dir path]
  (.startsWith (.toPath (io/file path)) (.toPath (io/file dir))))

(deftest isolated-puts-every-file-in-a-temp-folder-then-clears-it-test
  (f-iso-with nil
    (fn []
      (let [[app paths] (isolation/isolated (fn [] [(f-iso-app-dir) (f-iso-paths)]))]
        (is (f-iso-in? (System/getProperty "java.io.tmpdir") app))
        (doseq [[file path] paths]
          (is (f-iso-in? app path) (str file " in the temp app folder: " path))))
      (is (nil? (f-iso-app-dir)) "unset after")
      (testing "after a test that throws too"
        (is (thrown? clojure.lang.ExceptionInfo
                     (isolation/isolated #(throw (ex-info "f-iso-thrown" {})))))
        (is (nil? (f-iso-app-dir)))))))

(deftest isolated-leaves-a-set-app-folder-alone-test
  (f-iso-with "/f-iso/own"
    (fn []
      (is (= "/f-iso/own" (isolation/isolated f-iso-app-dir)))
      (is (= "/f-iso/own" (f-iso-app-dir)) "after too"))))
