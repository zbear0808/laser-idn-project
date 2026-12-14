(ns laser-show.state.settings-file
  "This computer's settings.edn in the app folder: the MIDI, OSC, CDJ,
   timecode and window settings (persistent/settings-document), which no
   show carries (plans/2026-12-13-machine-settings/01-contract.md §3). A file
   of the machine's, like the rig's and recent.edn."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.util :as u]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]
           [java.nio.file CopyOption Files StandardCopyOption]))

(def ^:private header
  ";; Written by Laser Show: this computer's settings. Shows don't carry them.\n")

(def unreadable-text
  "The notice at start when settings.edn couldn't be read."
  "This computer's settings couldn't be read; they're back to their defaults.")

(defn default-path
  "Where settings.edn lives: the JVM property laser-show.settings-file when
   it is set (the test runner points it at a temp folder), else in the app
   folder (app-dirs/app-dir)."
  []
  (let [property (System/getProperty "laser-show.settings-file")]
    (if (str/blank? property)
      (app-dirs/app-file "settings.edn")
      property)))

(defn- keep-aside!
  [^File file]
  (let [aside (io/file (str (.getPath file) ".unreadable"))]
    (try
      (Files/move (.toPath file) (.toPath aside) (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))
      (catch Exception e
        (log/warn "Could not keep" (str file) "aside -" (ex-message e))))))

(defn- unreadable
  [^File file why]
  (log/warn "Not using" (str file) "-" why "- kept aside as settings.edn.unreadable; the settings are back to their defaults")
  (keep-aside! file)
  {:doc {} :status :unreadable})

(defn read-file
  "settings.edn at path: {:doc :status}, :missing (doc {}), :ok with the map it
   holds, or :unreadable (doc {}) when it isn't an EDN map: renamed
   settings.edn.unreadable (logged), so the next write starts fresh."
  [path]
  (let [file (io/file path)]
    (if-not (.exists file)
      (do (log/info "No settings file at" path "- this computer's settings are the defaults")
          {:doc {} :status :missing})
      (let [read (try
                   {:doc (edn/read-string (slurp file))}
                   (catch Exception e
                     {:error (ex-message e)}))]
        (cond
          (:error read) (unreadable file (:error read))
          (map? (:doc read)) {:doc (:doc read) :status :ok}
          :else (unreadable file "it isn't a map"))))))

(defn write!
  "Writes doc to path through a temp file of its own (rig-store/write-text!:
   forced to disk, then moved on in one step). {:at ms}, or {:error message}
   with path as it was."
  [path doc]
  (let [file (io/file path)
        tmp (io/file (str path "." (random-uuid) ".tmp"))]
    (try
      (rig-store/write-text! file tmp (str header (ser/serialize doc :pretty? true)) (constantly nil))
      {:at (System/currentTimeMillis)}
      (catch Exception e
        (log/warn "Could not write" (str path) "-" (ex-message e))
        {:error (u/error-text e)}))))
