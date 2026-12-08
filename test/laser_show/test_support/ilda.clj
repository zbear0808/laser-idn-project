(ns laser-show.test-support.ilda
  "ILDA files for tests: the published files in test-resources/ilda-files,
   read and put in the ILDA store as an import puts them
   (ilda-files/admit!), and a fixture that empties the store around each
   test, so no test sees another's files."
  (:require [laser-show.animation.ilda-store :as store]
            [laser-show.state.ilda-files :as ilda-files])
  (:import [java.io File]
           [java.nio.file Files]))

(defn fixture-bytes
  "The bytes of test-resources/ilda-files/<file-name>."
  ^bytes [file-name]
  (Files/readAllBytes (.toPath (File. "test-resources/ilda-files" ^String file-name))))

(defn load-fixture!
  "Put test-resources/ilda-files/<file-name> in the ILDA store, and return
   the :file param a clip of it has: {:sha :name :frames}."
  [file-name]
  (let [{:keys [sha index]} (ilda-files/admit! file-name (fixture-bytes file-name))]
    {:sha sha :name file-name :frames (count (:frames index))}))

(defn empty-store!
  "Empty the ILDA store."
  []
  (reset! @#'store/files {}))

(defn with-empty-store
  "A fixture: the ILDA store empty before the test and after it."
  [f]
  (empty-store!)
  (try
    (f)
    (finally
      (empty-store!))))
