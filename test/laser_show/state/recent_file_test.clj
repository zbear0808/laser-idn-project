(ns laser-show.state.recent-file-test
  "recent.edn: the shows opened or saved last, newest first, which start
   reopens (plans/2026-12-04-default-project.md phase 2)."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(defn- absolute-path [p] (str (.normalize (.toAbsolutePath (.toPath (io/file p))))))

(deftest remember-test
  (is (= ["/a.zip"] (recent-file/remember [] "/a.zip")))
  (is (= ["/a.zip" "/b.zip"] (recent-file/remember ["/b.zip" "/a.zip"] "/a.zip")) "each show once, newest first")
  (let [ten (mapv #(str "/" % ".zip") (range 10))]
    (is (= (into ["/z.zip"] (take 9 ten)) (recent-file/remember ten "/z.zip")) "at most ten: the oldest goes"))
  (is (= ["/a.zip"] (recent-file/remember ["/a.zip"] "/shows/../a.zip")) "normalized")
  (is (= [(absolute-path "show.zip")] (recent-file/remember [] "show.zip")) "made absolute"))

(deftest read-missing-and-garbage-test
  (test-files/with-temp-dir "recent-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "recent.edn"))]
        (is (= {:projects []} (recent-file/read-file path)) "none yet")
        (doseq [text ["{:projects" "[1 2]" "{:projects \"/a.zip\"}" "{:projects [1]}" ""]]
          (spit path text)
          (is (= {:projects []} (recent-file/read-file path)) (pr-str text)))
        (spit path "{:recent/version 1 :projects [\"/a.zip\"]}")
        (is (= {:projects ["/a.zip"] :newer? false} (recent-file/read-file path)))))))

(deftest write-reads-back-test
  (test-files/with-temp-dir "recent-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "nested" "recent.edn"))]
        (is (:at (recent-file/remember! path "/a.zip")) "the folder is made")
        (is (:at (recent-file/remember! path "/b.zip")))
        (is (= ["/b.zip" "/a.zip"] (:projects (recent-file/read-file path))))
        (is (= ["recent.edn"] (vec (.list (io/file dir "nested")))) "no .tmp left behind")))))

(deftest newer-version-is-never-written-test
  (test-files/with-temp-dir "recent-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "recent.edn"))
            text "{:recent/version 2 :projects [\"/a.zip\"] :pinned [\"/a.zip\"]}"]
        (spit path text)
        (is (= {:projects ["/a.zip"] :newer? true} (recent-file/read-file path)) "read")
        (is (= {:skipped :newer} (recent-file/remember! path "/b.zip")))
        (is (= text (slurp path)) "and left as it is")))))

(deftest failed-write-keeps-the-file-test
  (test-files/with-temp-dir "recent-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "recent.edn"))]
        (.mkdirs (io/file path))
        (spit (io/file path "kept") "x")
        (is (:error (recent-file/remember! path "/b.zip")))
        (is (= "x" (slurp (io/file path "kept"))) "what was there is as it was")
        (is (= ["recent.edn"] (vec (.list dir))) "no .tmp left behind")))))

(deftest shows-test
  (test-files/with-temp-dir "recent-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "recent.edn"))
            here (str (io/file dir "here.zip"))
            gone (str (io/file dir "gone.zip"))]
        (is (= [] (recent-file/shows path)) "no recent.edn yet")
        (spit here "zip")
        (recent-file/write! path [here gone])
        (is (= [{:file-path here :there? true} {:file-path gone :there? false}]
               (recent-file/shows path))
            "newest first, each with whether its file is there")))))
