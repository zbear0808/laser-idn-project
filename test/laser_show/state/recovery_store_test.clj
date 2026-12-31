(ns laser-show.state.recovery-store-test
  "The show's recovery copy:
   written quiet-ms after the last submit and within max-wait-ms of the first,
   the newest files only; a clear after a write in flight leaves nothing;
   offered at start unless its source was saved since; a declined copy kept,
   the newest five. Every test works in a temp folder of its own."
  (:require [laser-show.test-support.grid :as tg]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging]
            [laser-show.common.files :as files]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recovery-store :as store]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.wait :as wait])
  (:import [java.io File]
           [java.nio.file AtomicMoveNotSupportedException]
           [java.util.concurrent TimeUnit]))

(def ^:dynamic ^File *dir* nil)

(defn- rig-path [] (str (io/file *dir* "rig.edn")))
(defn- rec-file ^File [n] (io/file *dir* "recovery" n))
(defn- rec-names [] (set (map #(.getName ^File %) (.listFiles (io/file *dir* "recovery")))))

(use-fixtures :each
  ilda-support/with-empty-store
  (fn [t]
    (test-files/with-temp-dir "recovery-store-test"
      #(binding [*dir* %]
         (try (t)
              (finally (.get (store/clear! (rig-path)) 2 TimeUnit/SECONDS)))))))

(defn- rec-drained! [] (.get ^java.util.concurrent.Future (#'store/on-writer (fn [])) 2 TimeUnit/SECONDS))

(defn- rec-files
  [bpm]
  (persistent/project-files (assoc-in (domains/build-initial-state) [:timing :bpm] bpm)))

(defn- copied-bpm [] (get-in (persistent/read-project (str (rec-file "show.zip"))) ["project-metadata.edn" :timing :bpm]))

(defn- rec-source [] (edn/read-string (slurp (rec-file "show.edn"))))

(defn- writes-at
  [submits]
  (loop [[t & more] (sort submits) first-at nil due nil out []]
    (cond
      (and due (or (nil? t) (<= due t))) (recur (when t (cons t more)) nil nil (conj out due))
      (nil? t) out
      :else (let [first-at (or first-at t)]
              (recur more first-at (+ t (#'store/write-delay first-at t)) out)))))

(deftest the-write-times-are-the-contracts-test
  (is (= [5000] (writes-at [0])))
  (is (= [9000] (writes-at [0 2000 4000])))
  (is (= [30000 45000] (writes-at (range 0 40001 1000))) "every second for 40 s: the max wait, then quiet after the last"))

(deftest writes-after-the-quiet-time-test
  (with-redefs [store/quiet-ms 150]
    (store/submit! (rig-path) (rec-files 121.0) "/s/a.zip")
    (is (not (.exists (rec-file "show.zip"))) "not at once")
    (is (wait/until #(.exists (rec-file "show.zip"))))
    (is (= 121.0 (copied-bpm)))
    (is (= {:source "/s/a.zip"} (rec-source)))
    (is (= #{"show.zip" "show.edn"} (rec-names)) "no temporary file left")))

(deftest a-busy-stretch-writes-by-the-max-wait-test
  (with-redefs [store/quiet-ms 400 store/max-wait-ms 300]
    (let [start (System/nanoTime)
          written-while-busy? (loop [n 0]
                                (store/submit! (rig-path) (rec-files (+ 100.0 n)) nil)
                                (cond
                                  (.exists (rec-file "show.zip")) true
                                  (< 2000 (/ (- (System/nanoTime) start) 1e6)) false
                                  :else (do (Thread/sleep 20) (recur (inc n)))))]
      (is written-while-busy? "steady submits 20 ms apart, under the 400 ms quiet time, still write"))))

(deftest submits-coalesce-to-the-newest-test
  (with-redefs [store/quiet-ms 150]
    (store/submit! (rig-path) (rec-files 101.0) "/s/a.zip")
    (store/submit! (rig-path) (rec-files 102.0) "/s/b.zip")
    (store/submit! (rig-path) (rec-files 103.0) nil)
    (is (wait/until #(.exists (rec-file "show.zip"))))
    (is (= 103.0 (copied-bpm)))
    (is (= {:source nil} (rec-source)) "an untitled show")))

(deftest a-copy-is-written-where-no-move-is-atomic-test
  (with-redefs-fn {#'files/move-atomically! (fn [from to] (throw (AtomicMoveNotSupportedException. (str from) (str to) "no")))
                   #'store/quiet-ms 0}
    (fn []
      (store/submit! (rig-path) (rec-files 104.0) "/s/a.zip")
      (is (wait/until #(.exists (rec-file "show.zip"))))
      (is (= 104.0 (copied-bpm))))))

(deftest clear-after-a-write-in-flight-leaves-nothing-test
  (testing "a clear before the write: nothing written"
    (with-redefs [store/quiet-ms 100]
      (store/submit! (rig-path) (rec-files 120.0) "/s/a.zip")
      (.get (store/clear! (rig-path)) 2 TimeUnit/SECONDS)
      (is (wait/holds-for 300 #(not (.exists (rec-file "show.zip")))))))
  (testing "a clear while the write runs: deleted after it"
    (let [entered (promise)
          release (promise)
          write-zip! persistent/write-recovery-zip!]
      (with-redefs [store/quiet-ms 0
                    persistent/write-recovery-zip! (fn [& args]
                                                (deliver entered true)
                                                (deref release 2000 nil)
                                                (apply write-zip! args))]
        (store/submit! (rig-path) (rec-files 120.0) "/s/a.zip")
        (is (deref entered 2000 false))
        (let [cleared (store/clear! (rig-path))]
          (deliver release true)
          (.get cleared 2 TimeUnit/SECONDS))
        (is (not (.exists (rec-file "show.zip"))))
        (is (not (.exists (rec-file "show.edn"))))))))

(deftest discard-with-nothing-submitted-is-true-test
  (with-redefs-fn {#'store/!last-rig-path (atom nil)}
    #(do (.mkdirs (rec-file ""))
         (spit (rec-file "show.zip") "kept")
         (is (true? (store/discard! 100)))
         (is (.exists (rec-file "show.zip")) "touches no file")))
  (with-redefs [store/quiet-ms 60000]
    (store/submit! (rig-path) (rec-files 120.0) nil)
    (is (true? (store/discard! store/flush-ms)))
    (is (not (.exists (rec-file "show.zip"))) "a pending copy is dropped and the file deleted")))

(deftest a-refused-write-logs-once-test
  (let [ghost {:sha "00000000000000000000000000000000000000000000000000000000000000ab" :name "GHOST.ild" :frames 1}
        files (assoc-in (rec-files 120.0) ["content.edn" :chains :cue-chains (tg/cid 0 0) :items]
                        [{:type :preset :id #uuid "11111111-1111-1111-1111-111111111111" :preset-id :ilda
                          :params {:file ghost} :effects [] :enabled? true}])]
    (is (some? (persistent/save-problem files)) "the fixture is refused")
    (let [lines (atom [])
          log* clojure.tools.logging/log*]
      (with-redefs [store/quiet-ms 0
                    clojure.tools.logging/log* (fn [logger level t message]
                                                 (when (re-find #"recovery copy isn't written" (str message))
                                                   (swap! lines conj message))
                                                 (log* logger level t message))]
        (dotimes [_ 3]
          (store/submit! (rig-path) files nil)
          (rec-drained!)))
      (is (= 1 (count @lines)) "three refusals, one line")
      (is (not (.exists (rec-file "show.zip")))))))

(defn- rec-copy!
  [source written-at]
  (.mkdirs (rec-file ""))
  (spit (rec-file "show.zip") "zip")
  (.setLastModified (rec-file "show.zip") written-at)
  (spit (rec-file "show.edn") (pr-str {:source source})))

(deftest offer-follows-the-contract-test
  (let [src (io/file *dir* "a.zip")]
    (testing "none"
      (is (nil? (store/offer (rig-path)))))
    (testing "a zip without show.edn, or with one that doesn't read"
      (rec-copy! nil 1000000)
      (.delete (rec-file "show.edn"))
      (is (nil? (store/offer (rig-path))))
      (spit (rec-file "show.edn") "{:source 7}")
      (is (nil? (store/offer (rig-path))))
      (is (.exists (rec-file "show.zip")) "left for the next write"))
    (testing "the source older than the copy, or gone"
      (rec-copy! (str src) 1000000)
      (spit src "show")
      (.setLastModified src 900000)
      (is (= {:zip (str (rec-file "show.zip")) :source (str src) :written-at 1000000} (store/offer (rig-path))))
      (.delete src)
      (is (= (str src) (:source (store/offer (rig-path))))))
    (testing "an untitled show"
      (rec-copy! nil 1000000)
      (is (= {:zip (str (rec-file "show.zip")) :source nil :written-at 1000000} (store/offer (rig-path)))))
    (testing "the source saved after the copy: not offered, and removed"
      (rec-copy! (str src) 1000000)
      (spit src "show")
      (.setLastModified src 1200000)
      (is (nil? (store/offer (rig-path))))
      (is (empty? (rec-names))))))

(deftest set-aside-keeps-the-newest-five-test
  (let [day 86400000
        t0 (* 20000 day)]
    (doseq [i (range 7)]
      (rec-copy! nil (+ t0 (* i 1000)))
      (is (= (store/declined-name (+ t0 (* i 1000)))
             (.get (store/set-aside! (rig-path) (+ t0 (* i 1000))) 2 TimeUnit/SECONDS))))
    (is (= (set (map #(store/declined-name (+ t0 (* % 1000))) (range 2 7))) (rec-names))
        "the newest five, no show.zip or show.edn")
    (rec-copy! nil (+ t0 9000))
    (is (= (str (subs (store/declined-name (+ t0 6000)) 0 (- (count (store/declined-name (+ t0 6000))) 4)) "-2.zip")
           (.get (store/set-aside! (rig-path) (+ t0 6000)) 2 TimeUnit/SECONDS))
        "a name taken: made unique")
    (is (nil? (.get (store/set-aside! (rig-path) (+ t0 7000)) 2 TimeUnit/SECONDS)) "no copy: nothing")))
