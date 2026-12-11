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

(defn isolate-rig-file!
  "Point the JVM property laser-show.rig-file (state.persistent/default-rig-file)
   at a fresh temp folder unless it is set, so no test can reach the user's
   own rig file (~/LaserShowProjects/rig.edn). The path it set, or nil when
   the property was set already."
  []
  (when (str/blank? (System/getProperty "laser-show.rig-file"))
    (let [path (str (io/file (temp-dir "laser-show-test-rig") "rig.edn"))]
      (System/setProperty "laser-show.rig-file" path)
      path)))

(defn isolate-addons-dir!
  "Point the JVM property laser-show.addons-dir (output.addons/addons-dir) at
   a fresh temp folder unless it is set, so no test can reach the user's own
   add-ons (~/LaserShowProjects/addons). The folder itself isn't made: a
   missing one is what a machine without add-ons has. The path it set, or
   nil when the property was set already."
  []
  (when (str/blank? (System/getProperty "laser-show.addons-dir"))
    (let [path (str (io/file (temp-dir "laser-show-test-addons") "addons"))]
      (System/setProperty "laser-show.addons-dir" path)
      path)))

(defn isolate-recent-file!
  "Point the JVM property laser-show.recent-file (recent-file/default-path)
   at a fresh temp folder unless it is set, so no test can reach the user's
   own list of shows (~/LaserShowProjects/recent.edn). The path it set, or
   nil when the property was set already."
  []
  (when (str/blank? (System/getProperty "laser-show.recent-file"))
    (let [path (str (io/file (temp-dir "laser-show-test-recent") "recent.edn"))]
      (System/setProperty "laser-show.recent-file" path)
      path)))

(defn isolate!
  "isolate-rig-file!, isolate-addons-dir! and isolate-recent-file!:
   {property path} of those it set."
  []
  (let [rig (isolate-rig-file!)
        addons (isolate-addons-dir!)
        recent (isolate-recent-file!)]
    (cond-> {}
      rig (assoc "laser-show.rig-file" rig)
      addons (assoc "laser-show.addons-dir" addons)
      recent (assoc "laser-show.recent-file" recent))))

(defn isolated
  "(f) with the rig file and the add-ons folder isolated (isolate!), then
   the properties that set cleared again."
  [f]
  (let [set-here (isolate!)]
    (try
      (f)
      (finally
        (run! #(System/clearProperty %) (keys set-here))))))
