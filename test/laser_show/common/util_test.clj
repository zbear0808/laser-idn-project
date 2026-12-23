(ns laser-show.common.util-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.common.util :as u]
            [laser-show.test-support.retained :as retained]))

(deftest seek-test
  (testing "the first match, from a vector, a seq, a map, a range, a Java list and nil"
    (is (= 3 (u/seek odd? [2 4 3 5])))
    (is (= 3 (u/seek odd? (list 2 4 3 5))))
    (is (= [:b 2] (u/seek (comp even? val) (sorted-map :a 1 :b 2 :c 4))))
    (is (= 33 (u/seek #(> % 32) (range 100))))
    (is (= "b" (u/seek #(= "b" %) (java.util.ArrayList. ["a" "b"]))))
    (is (nil? (u/seek odd? nil))))
  (testing "nil when nothing matches"
    (is (nil? (u/seek odd? [2 4 6]))))
  (testing "stops at the first match"
    (let [seen (atom [])]
      (is (= 2 (u/seek (fn [x] (swap! seen conj x) (= 2 x)) [1 2 3 4])))
      (is (= [1 2] @seen)))))

(deftest index-where-test
  (is (= 2 (u/index-where odd? [2 4 3 5])))
  (is (= 2 (u/index-where odd? (list 2 4 3 5))))
  (is (= 40 (u/index-where #(= 40 %) (vec (range 100)))))
  (is (nil? (u/index-where odd? [2 4])))
  (is (nil? (u/index-where odd? [])))
  (is (nil? (u/index-where odd? nil))))

(deftest insert-at-test
  (is (= [:x :a :b] (u/insert-at [:a :b] 0 :x)))
  (is (= [:a :x :b] (u/insert-at [:a :b] 1 :x)))
  (is (= [:a :b :x] (u/insert-at [:a :b] 2 :x)))
  (testing "an index outside the vector is clamped to its ends"
    (is (= [:a :b :x] (u/insert-at [:a :b] 9 :x)))
    (is (= [:x :a :b] (u/insert-at [:a :b] -3 :x))))
  (is (= [:x] (u/insert-at [] 0 :x)))
  (is (vector? (u/insert-at [:a] 1 :x)))
  (is (instance? clojure.lang.PersistentVector (u/insert-at [:a :b] 1 :x)) "not a subvec view")
  (is (some? (transient (u/insert-at [:a :b] 1 :x)))))

(deftest remove-at-test
  (is (= [:b :c] (u/remove-at [:a :b :c] 0)))
  (is (= [:a :c] (u/remove-at [:a :b :c] 1)))
  (is (= [:a :b] (u/remove-at [:a :b :c] 2)))
  (is (vector? (u/remove-at [:a :b] 0)))
  (is (instance? clojure.lang.PersistentVector (u/remove-at [:a :b :c] 1)) "not a subvec view")
  (is (thrown? IndexOutOfBoundsException (u/remove-at [:a] 1))))

(deftest and-list-test
  (is (= "" (u/and-list [])))
  (is (= "" (u/and-list nil)))
  (is (= "a" (u/and-list ["a"])))
  (is (= "a and b" (u/and-list ["a" "b"])))
  (is (= "a, b and c" (u/and-list ["a" "b" "c"])))
  (is (= "a, b, c and d" (u/and-list (list "a" "b" "c" "d")))))

(deftest remove-keys-and-vals-test
  (is (= {:b 2} (u/remove-keys {:a 1 :b 2} #{:a})))
  (is (= {:a 1} (u/remove-vals {:a 1 :b 2} even?)))
  (is (= {:a 1} (u/filter-vals {:a 1 :b 2} odd?)))
  (is (= {:b 2} (u/filter-keys {:a 1 :b 2} #{:b})))
  (is (nil? (u/remove-vals nil even?))))

(deftest assoc-some-test
  (is (= {:a 1} (u/assoc-some {} :a 1 :b nil)))
  (is (= {:a 1 :b false} (u/assoc-some {:a 1} :b false)))
  (is (= {} (u/assoc-some nil :a nil)))
  (is (= {:a 1} (u/assoc-some nil :a 1)))
  (is (thrown? clojure.lang.ExceptionInfo (u/assoc-some {} :a))))

(deftest identity-keeping-updates-test
  (let [v [{:a 1} {:a 2}]
        m {:x {:a 1} :y {:a 2}}]
    (testing "the same object back when nothing changed"
      (is (identical? v (u/mapv-same identity v)))
      (is (identical? m (u/update-same m :x identity)))
      (is (identical? m (u/update-same m :missing (constantly 1))))
      (is (identical? m (u/update-vals-same m identity))))
    (testing "a new value when something did"
      (is (= [{:a 1} {:a 3}] (u/mapv-same #(if (= 2 (:a %)) {:a 3} %) v)))
      (is (= {:x 1 :y {:a 2}} (u/update-same m :x (constantly 1))))
      (is (= {:x {:a 1} :y 0} (u/update-vals-same m #(if (= 2 (:a %)) 0 %)))))
    (testing "update-vals-same leaves anything but a map as it is"
      (is (nil? (u/update-vals-same nil (constantly 1))))
      (is (= [1 2] (u/update-vals-same [1 2] (constantly 0)))))
    (testing "update-same leaves what isn't a map or vector as it is (file data can be anything)"
      (doseq [bad ["text" 5 :k #{:x}]]
        (is (= bad (u/update-same bad :x (constantly 1))))))))

(deftest last-n-test
  (testing "the last n, or all of a vector that has no more"
    (is (= [3 4] (u/last-n [1 2 3 4] 2)))
    (is (= [] (u/last-n [1 2] 0) (u/last-n [] 3)))
    (let [v [1 2]]
      (is (identical? v (u/last-n v 2)))
      (is (identical? v (u/last-n v 5)))))
  (testing "a window that keeps moving holds only what it shows"
    (let [window (reduce #(u/last-n (conj %1 %2) 5) [] (range 1000))]
      (is (= [995 996 997 998 999] window))
      (is (= 5 (retained/held window)))
      (is (< 900 (retained/held (reduce (fn [w x] (let [w (conj w x)] (if (> (count w) 5) (subvec w 1) w))) [] (range 1000))))
          "a subvec view holds them all, and held says so"))))

(deftest ->map-test
  (let [a 1 b 2]
    (is (= {:a 1 :b 2} (u/->map a b))))
  (is (some? (:doc (meta #'u/->map)))))

(deftest cell-name-test
  (is (= "Strobe" (u/cell-name "Strobe" 7 3)))
  (is (= "D8" (u/cell-name nil 7 3)) "no name: the grid's label")
  (is (= "A1" (u/cell-name "" 0 0)) "an empty name too"))

(deftest file-error-text-test
  (is (= "no permission to write friday.zip"
         (u/file-error-text (java.nio.file.AccessDeniedException. "/shows/friday.zip.1234.tmp") "friday.zip"))
      "the file's name the user knows, not the staging file's")
  (is (= "rig.edn doesn't exist" (u/file-error-text (java.nio.file.NoSuchFileException. "/x/rig.edn.tmp") "rig.edn")))
  (is (= "A.zip is in the way" (u/file-error-text (java.nio.file.FileAlreadyExistsException. "/shows/A.zip") "inside.zip"))
      "a file where a folder goes")
  (is (= "Read-only file system"
         (u/file-error-text (java.nio.file.FileSystemException. "/x/rig.edn" nil "Read-only file system") "rig.edn"))
      "a file system's reason")
  (is (= "No space left on device" (u/file-error-text (java.io.IOException. "No space left on device") "friday.zip"))
      "the message")
  (is (= "IOException" (u/file-error-text (java.io.IOException.) "friday.zip")) "else the class"))

(deftest error-text-test
  (is (= "disk full" (u/error-text (java.io.IOException. "disk full"))) "its message")
  (is (= "NoSuchFileException" (u/error-text (java.nio.file.NoSuchFileException. nil)))
      "without one, its class's simple name")
  (is (= "ExceptionInfo" (u/error-text (ex-info "" {}))) "an empty message counts as none")
  (is (= "BindException" (u/error-text (java.net.BindException.)))))

(deftest maps-or-nil?-test
  (is (every? u/maps-or-nil? [nil [] () [{}] [{:a 1} {:b 2}] (list {:a 1})]))
  (is (not-any? u/maps-or-nil? [{} #{{:a 1}} [:a] [{} nil] "x" {:items []}])
      "a map, a set, or a sequence with anything but maps is none"))
