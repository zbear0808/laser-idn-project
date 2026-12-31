(ns laser-show.common.files-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.common.files :as files]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File FileNotFoundException IOException OutputStream]
           [java.nio.file AccessDeniedException AtomicMoveNotSupportedException FileAlreadyExistsException
            FileSystemException NoSuchFileException]))

(deftest reason-test
  (doseq [[t read-text write-text why]
          [[(AccessDeniedException. "/shows/.friday.zip.1234.tmp")
            "no permission to read friday.zip" "no permission to write friday.zip" "the name the user knows, not a temp file's"]
           [(NoSuchFileException. "/shows/friday.zip") "friday.zip doesn't exist" "its folder isn't there" "a write makes its file"]
           [(FileAlreadyExistsException. "/shows/A") "A is in the way" "A is in the way" "a file where a folder goes"]
           [(FileSystemException. "/shows/friday.zip" nil "Read-only file system")
            "Read-only file system" "Read-only file system" "a file system's reason"]
           [(FileNotFoundException. "/shows (old)/friday.zip (Permission denied)") "Permission denied" "Permission denied"
            "java.io puts the reason after the path"]
           [(FileNotFoundException. "gone") "gone" "gone" "or gives none"]
           [(IOException. "No space left on device") "No space left on device" "No space left on device" "else the message"]
           [(IOException.) "IOException" "IOException" "else the class"]]]
    (is (= [read-text write-text] [(files/reason :read "friday.zip" t) (files/reason :write "friday.zip" t)]) why)))

(deftest failure-test
  (is (= "245760 frames are more than an ILDA file holds (65535)."
         (files/failure :write "out.ild" (ex-info "245760 frames are more than an ILDA file holds (65535)." {})))
      "a refusal is a sentence already")
  (is (= "Couldn't write out.ild: disk full." (files/failure :write "out.ild" (IOException. "disk full"))))
  (is (= "Couldn't read out.ild: out.ild doesn't exist." (files/failure :read "out.ild" (NoSuchFileException. "/x/out.ild"))))
  (is (= "Couldn't read out.ild: ExceptionInfo." (files/failure :read "out.ild" (ex-info "" {})))))

(defn- pieces
  [& data]
  (fn [^OutputStream out]
    (doseq [d data] (.write out (byte-array d)))))

(deftest replace-is-whole-or-nothing-test
  (test-files/with-temp-dir "files-replace"
    (fn [^File dir]
      (let [folder (io/file dir "made")
            path (str (io/file folder "out.ild"))
            listing #(set (map (fn [^File f] (.getName f)) (.listFiles folder)))
            content (fn [f] (vec (java.nio.file.Files/readAllBytes (.toPath (io/file f)))))
            as-it-was? #(do (is (= [1 2 3] (content path)) %)
                            (is (= #{"out.ild"} (listing)) (str % ": nothing else left")))]
        (files/replace! path (pieces [1 2] [3]) {:no-atomic-move :replace})
        (as-it-was? "the folder is made, and each piece written in order")
        (testing "a write that fails part way"
          (is (thrown-with-msg? clojure.lang.ExceptionInfo #"boom"
                                (files/replace! path #(do ((pieces [9 9]) %) (throw (ex-info "boom" {}))) {:no-atomic-move :replace})))
          (as-it-was? "part way"))
        (testing "a :before-move! that refuses what was written, which it can read whole"
          (let [seen (atom nil)]
            (is (thrown-with-msg? clojure.lang.ExceptionInfo #"refused"
                                  (files/replace! path (pieces [9] [8])
                                                  {:no-atomic-move :replace :before-move! #(do (reset! seen (content %)) (throw (ex-info "refused" {})))})))
            (is (= [9 8] @seen)))
          (as-it-was? "refused"))
        (testing "a disk that can't be forced"
          (with-redefs-fn {#'files/force-to-disk! (fn [_] (throw (IOException. "Input/output error")))}
            #(is (thrown-with-msg? IOException #"Input/output" (files/replace! path (pieces [9]) {:no-atomic-move :replace}))))
          (as-it-was? "not forced"))
        (testing "a move that fails"
          (with-redefs-fn {#'files/move-atomically! (fn [& _] (throw (IOException. "No space left on device")))}
            #(is (thrown-with-msg? IOException #"No space" (files/replace! path (pieces [9]) {:no-atomic-move :replace}))))
          (as-it-was? "not moved"))
        (testing "every byte forced to disk, then :before-move!, then moved"
          (let [calls (atom [])
                temp #(first (remove #{(io/file path)} (.listFiles folder)))
                force! @#'files/force-to-disk!
                move! @#'files/move-atomically!]
            (with-redefs-fn {#'files/force-to-disk! (fn [out] (swap! calls conj [:force (content (temp))]) (force! out))
                             #'files/move-atomically! (fn [from to] (swap! calls conj :move) (move! from to))}
              #(files/replace! path (pieces [4]) {:no-atomic-move :replace :before-move! (fn [_] (swap! calls conj :before-move))}))
            (is (= [[:force [4]] :before-move :move] @calls))
            (is (= [4] (content path)))))
        (testing "a file system with no atomic move"
          (with-redefs-fn {#'files/move-atomically! (fn [from to] (throw (AtomicMoveNotSupportedException. (str from) (str to) "no")))}
            (fn []
              (is (thrown-with-msg? clojure.lang.ExceptionInfo #"so it wasn't saved, and the old file is untouched"
                                    (files/replace! path (pieces [5]) {:no-atomic-move :refuse})))
              (is (= [[4] #{"out.ild"}] [(content path) (listing)]) "refused")
              (is (thrown-with-msg? clojure.lang.ExceptionInfo #"so it wasn't saved$"
                                    (files/replace! (str (io/file folder "new.ild")) (pieces [5]) {:no-atomic-move :refuse}))
                  "with no old file to speak of")
              (is (= #{"out.ild"} (listing)))
              (files/replace! path (pieces [5]) {:no-atomic-move :replace})
              (is (= [[5] #{"out.ild"}] [(content path) (listing)]) "a plain replace"))))))))
