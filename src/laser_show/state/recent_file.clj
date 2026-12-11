(ns laser-show.state.recent-file
  "The shows opened or saved last, newest first: recent.edn beside the rig
   file, which start reopens the first of (plans/2026-12-04-default-project.md)
   and File > Open Recent lists.
   A file of the machine's, like the rig's (state.rig-store), never a show's.

   {:projects [\"/abs/path.zip\" …]}"
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]
           [java.nio.file Files]))

(def max-projects
  "How many shows the file keeps."
  10)

(def ^:private header
  ";; Written by Laser Show: the shows opened or saved last, newest first\n")

(defn default-path
  "Where recent.edn lives: the JVM property laser-show.recent-file when it is
   set (the test runner points it at a temp folder), else beside the rig
   file in persistent/default-projects-dir."
  []
  (let [property (System/getProperty "laser-show.recent-file")]
    (if (str/blank? property)
      (str persistent/default-projects-dir "/recent.edn")
      property)))

(defn- absolute
  [file-path]
  (str (.normalize (.toAbsolutePath (.toPath (io/file file-path))))))

(defn read-file
  "recent.edn at path: {:projects [path …]}. {:projects []}
   when there is none, or it isn't a map of :projects text (logged): the
   next remember writes over it."
  [path]
  (let [file (io/file path)]
    (if-not (.exists file)
      {:projects []}
      (try
        (let [doc (edn/read-string (slurp file))
              projects (:projects doc)]
          (if (and (map? doc) (vector? projects) (every? string? projects))
            {:projects projects}
            (do (log/warn "Not using" path "- it isn't a list of shows")
                {:projects []})))
        (catch Exception e
          (log/warn "Not using" path "-" (ex-message e))
          {:projects []})))))

(defn shows
  "The shows in recent.edn at path, newest first, for File > Open Recent:
   [{:file-path :there?} …], :there? whether the file is on disk now."
  [path]
  (mapv (fn [file-path] {:file-path file-path :there? (.exists (io/file file-path))})
        (:projects (read-file path))))

(defn remember
  "projects with file-path first (absolute and normalized), each show once,
   at most max-projects."
  [projects file-path]
  (let [p (absolute file-path)]
    (into [p] (comp (remove #{p}) (take (dec max-projects))) projects)))

(defn write!
  "Write projects to path, never leaving half a file: to a temp file of
   its own beside it (<name>.<uuid>.tmp, so two windows saving at once
   don't share one), forced to disk, then moved onto path (rig-store's
   writers). The folder is made
   when it isn't there. {:at ms}, or {:error message} with path as it was."
  [path projects]
  (let [file (io/file path)
        tmp (io/file (str path "." (random-uuid) ".tmp"))]
    (try
      (some-> (.getParentFile (.getAbsoluteFile file)) .toPath
              (Files/createDirectories (make-array java.nio.file.attribute.FileAttribute 0)))
      (rig-store/force-write! tmp (str header (ser/serialize {:projects projects} :pretty? true)))
      (rig-store/move-into-place! tmp file)
      {:at (System/currentTimeMillis)}
      (catch Exception e
        (log/warn "Could not write" (str path) "-" (ex-message e))
        (try (Files/deleteIfExists (.toPath ^File tmp)) (catch Exception _))
        {:error (u/error-text e)}))))

(defn remember!
  "Put file-path first in recent.edn at path. The result of write!."
  [path file-path]
  (write! path (remember (:projects (read-file path)) file-path)))
