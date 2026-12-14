(ns laser-show.test-support.isolation
  "Keeps tests and probes off the user's files: the app folder (with the
   logs), the rig file, the add-ons folder, the recent shows and the
   settings go to fresh
   temp folders, each unless its JVM property is set already. The runner and the probe isolate for good
   (isolate!); ui-test.fixtures each test, then clears it (isolated)."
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
  [["laser-show.app-dir" "laser-show-test-app" "app"]
   ["laser-show.rig-file" "laser-show-test-rig" "rig.edn"]
   ["laser-show.addons-dir" "laser-show-test-addons" "addons"]
   ["laser-show.recent-file" "laser-show-test-recent" "recent.edn"]
   ["laser-show.settings-file" "laser-show-test-settings" "settings.edn"]])

(defn isolate!
  "Point each isolated property (the app folder, rig, add-ons, recent shows and
   settings) not set already at a file or folder (never made) in a fresh temp
   folder. {property path} of those it set."
  []
  (into {}
        (keep (fn [[property prefix file-name]]
                (when (str/blank? (System/getProperty property))
                  (let [path (str (io/file (temp-dir prefix) file-name))]
                    (System/setProperty property path)
                    [property path]))))
        isolated-properties))

(defn isolated
  "(f) with the app's files isolated (isolate!), then
   the properties that set cleared again."
  [f]
  (let [set-here (isolate!)]
    (try
      (f)
      (finally
        (run! #(System/clearProperty %) (keys set-here))))))
