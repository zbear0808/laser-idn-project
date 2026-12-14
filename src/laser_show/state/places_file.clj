(ns laser-show.state.places-file
  "The folders pinned in the cue browser's Places, in pin order: places.edn in
   recent.edn's folder (plans/2026-12-13-cue-browser/00-plan.md P3), so it goes where
   that goes. A file of the machine's, never a show's: {:folders [\"/abs/path\" …]}."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.state.serialization :as ser]))

(defn default-path
  "Where places.edn lives: beside recent.edn (recent-file/default-path), a temp folder's
   under the test runner."
  []
  (str (io/file (.getParentFile (.getAbsoluteFile (io/file (recent-file/default-path)))) "places.edn")))

(defn read-file
  "The pinned folders in places.edn at path: [] when there is none, or it isn't a map
   of :folders text (logged)."
  [path]
  (let [file (io/file path)]
    (if-not (.exists file)
      []
      (try
        (let [doc (edn/read-string (slurp file))
              folders (:folders doc)]
          (if (and (map? doc) (vector? folders) (every? string? folders))
            folders
            (do (log/warn "Not using" path "- it isn't a list of folders")
                [])))
        (catch Exception e
          (log/warn "Not using" path "-" (ex-message e))
          [])))))

(defn normalized
  "path made absolute and normalized: the form a pinned folder is kept in."
  [path]
  (str (.normalize (.toAbsolutePath (.toPath (io/file path))))))

(defn pin
  "folders with path (normalized) last, each folder once: unchanged when it is there."
  [folders path]
  (let [p (normalized path)]
    (if (some #{p} folders) folders (conj (vec folders) p))))

(defn unpin
  "folders without path."
  [folders path]
  (filterv #(not= path %) folders))

(defn write!
  "Write folders to path through a temp file of its own (rig-store/write-text!).
   {:at ms}, or {:error message} with path as it was."
  [path folders]
  (let [file (io/file path)]
    (try
      (rig-store/write-text! file (io/file (str path "." (random-uuid) ".tmp"))
                             (ser/serialize {:folders (vec folders)} :pretty? true)
                             (constantly nil))
      {:at (System/currentTimeMillis)}
      (catch Exception e
        (log/warn "Could not write" (str path) "-" (ex-message e))
        {:error (u/error-text e)}))))
