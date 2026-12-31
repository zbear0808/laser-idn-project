(ns laser-show.test-support.isolation
  "Keeps tests and probes off the user's files: the app folder (the rig, the recent
   shows, the settings, the add-ons and the logs) goes to a fresh temp folder, unless
   the JVM property laser-show.app-dir is set already. The runner and the probe isolate
   for good (isolate!); ui-test.fixtures each test, then clears it (isolated)."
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

(def ^:private app-dir-property "laser-show.app-dir")

(defn isolate!
  "Points the app folder at a folder (not made) in a fresh temp folder, unless it is set
   already. The path it set, or nil."
  []
  (when (str/blank? (System/getProperty app-dir-property))
    (let [path (str (io/file (doto (test-files/temp-dir! "laser-show-test-app") (.deleteOnExit)) "app"))]
      (System/setProperty app-dir-property path)
      path)))

(defn isolated
  "(f) with the app's files isolated (isolate!), then the property cleared again if that
   set it."
  [f]
  (let [set-here (isolate!)]
    (try
      (f)
      (finally
        (when set-here (System/clearProperty app-dir-property))))))
