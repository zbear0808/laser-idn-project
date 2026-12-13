(ns laser-show.test-support.isolation
  "Keeps tests and probes off the user's own files: the rig file
   (state.persistent/default-rig-file, the laser-show.rig-file JVM property)
   the add-ons folder (output.addons/addons-dir, laser-show.addons-dir) and
   the recent shows (state.recent-file/default-path, laser-show.recent-file)
   go to fresh temp folders, each unless its property is set already, by a
   -J-D flag or an earlier call. The test runner's -main and laser-show.probe
   isolate their JVM for good (isolate!). ui-test.fixtures/with-app isolates
   each test and then clears what it set (isolated), so a REPL that runs UI
   tests keeps its own setting."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.test-support.files :as test-files]))

(defn with-system-properties
  "(f) with each JVM property in props set to its value, or cleared where
   the value is nil, then each put back as it was."
  [props f]
  (let [old (into {} (map (fn [k] [k (System/getProperty k)])) (keys props))
        put! (fn [m] (doseq [[k v] m]
                       (if (nil? v) (System/clearProperty k) (System/setProperty k v))))]
    (put! props)
    (try (f) (finally (put! old)))))

(defn- temp-dir
  ^java.io.File [prefix]
  (doto (test-files/temp-dir! prefix)
    (.deleteOnExit)))

(def ^:private isolated-properties
  [["laser-show.rig-file" "laser-show-test-rig" "rig.edn"]
   ["laser-show.addons-dir" "laser-show-test-addons" "addons"]
   ["laser-show.recent-file" "laser-show-test-recent" "recent.edn"]])

(defn isolate!
  "Point each of laser-show.rig-file, laser-show.addons-dir and
   laser-show.recent-file not set already at a file or folder (never made)
   in a fresh temp folder. {property path} of those it set."
  []
  (into {}
        (keep (fn [[property prefix file-name]]
                (when (str/blank? (System/getProperty property))
                  (let [path (str (io/file (temp-dir prefix) file-name))]
                    (System/setProperty property path)
                    [property path]))))
        isolated-properties))

(defn isolated
  "(f) with the rig file and the add-ons folder isolated (isolate!), then
   the properties that set cleared again."
  [f]
  (let [set-here (isolate!)]
    (try
      (f)
      (finally
        (run! #(System/clearProperty %) (keys set-here))))))
