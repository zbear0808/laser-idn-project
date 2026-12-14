(ns laser-show.test-support.isolation-test
  "isolated, which ui-test.fixtures/with-app wraps each test in: in a JVM
   nobody isolated (a REPL), it points the rig file and the add-ons folder at
   temp folders for the test and clears them after, and it leaves a property
   that was set alone. The test runner sets both properties before any test,
   so each test here clears them first and puts them back after."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.isolation :as isolation]))

(def ^:private f-iso-props ["laser-show.rig-file" "laser-show.addons-dir"])

(defn- f-iso-values []
  (mapv #(System/getProperty %) f-iso-props))

(defn- f-iso-put!
  [values]
  (doseq [[prop v] (map vector f-iso-props values)]
    (if v (System/setProperty prop v) (System/clearProperty prop))))

(defn- f-iso-with
  [values f]
  (let [old (f-iso-values)]
    (f-iso-put! values)
    (try
      (f)
      (finally
        (f-iso-put! old)))))

(defn- f-iso-temp? [path]
  (boolean (and path (.startsWith (.toPath (io/file path))
                                  (.toPath (io/file (System/getProperty "java.io.tmpdir")))))))

(deftest isolated-sets-temp-folders-then-clears-them-test
  (f-iso-with [nil nil]
    (fn []
      (let [[rig addons] (isolation/isolated f-iso-values)]
        (is (and (f-iso-temp? rig) (= "rig.edn" (.getName (io/file rig)))) (str "the rig file in a temp folder: " rig))
        (is (and (f-iso-temp? addons) (= "addons" (.getName (io/file addons)))) (str "the add-ons folder in a temp folder: " addons))
        (is (= [nil nil] (f-iso-values)) "both unset after"))
      (testing "after a test that throws too"
        (is (thrown? clojure.lang.ExceptionInfo
                     (isolation/isolated #(throw (ex-info "f-iso-thrown" {})))))
        (is (= [nil nil] (f-iso-values)))))))

(deftest isolated-leaves-a-set-property-alone-test
  (f-iso-with ["/f-iso/own/rig.edn" nil]
    (fn []
      (let [[rig addons] (isolation/isolated f-iso-values)]
        (is (= "/f-iso/own/rig.edn" rig) "the one already set, as it was")
        (is (f-iso-temp? addons) "the other one isolated")
        (is (= ["/f-iso/own/rig.edn" nil] (f-iso-values)) "after: the set one untouched, only the other cleared")))))

(deftest isolated-puts-the-app-folder-and-settings-in-temp-folders-test
  (isolation/with-system-properties {"laser-show.app-dir" nil "laser-show.settings-file" nil}
    (fn []
      (let [[app settings] (isolation/isolated #(mapv System/getProperty ["laser-show.app-dir" "laser-show.settings-file"]))]
        (is (and (f-iso-temp? app) (= "app" (.getName (io/file app)))) (str "the app folder in a temp folder: " app))
        (is (and (f-iso-temp? settings) (= "settings.edn" (.getName (io/file settings)))) (str "settings.edn in a temp folder: " settings))
        (is (nil? (System/getProperty "laser-show.app-dir")) "unset after")
        (is (nil? (System/getProperty "laser-show.settings-file")))))))
