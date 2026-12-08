(ns laser-show.test-support.files
  "Temp folders for tests: make one, delete one, or run a test inside one."
  (:import [java.io File]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(defn temp-dir!
  "A new empty temp directory, its name starting with prefix."
  ^File [prefix]
  (.toFile (Files/createTempDirectory prefix (make-array FileAttribute 0))))

(defn delete-tree!
  "Delete file and everything under it. Best effort: a file another process
   (or a classloader, on Windows) holds open is left behind."
  [^File file]
  (when (.isDirectory file)
    (run! delete-tree! (.listFiles file)))
  (.delete file))

(defn with-temp-dir
  "(f dir) with a new temp directory (temp-dir!), deleted after (delete-tree!).
   Returns what f returns."
  [prefix f]
  (let [dir (temp-dir! prefix)]
    (try
      (f dir)
      (finally (delete-tree! dir)))))
