(ns laser-show.replays-test
  "The verify skills' replays still load against today's engine: they call its
   private and internal fns, and nothing else compiles them. Loaded, never run."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]])
  (:import [java.io File]))

(def ^:private lifecycle-replays ".agents/skills/verify-output-lifecycle/replays")

(defn- replay-files
  []
  (let [rank {"support.clj" 0 "run.clj" 2}]
    (->> (.listFiles (io/file lifecycle-replays))
         (filter #(.endsWith (.getName ^File %) ".clj"))
         (sort-by (fn [^File f] [(rank (.getName f) 1) (.getName f)])))))

(deftest replays-load-test
  (let [files (replay-files)]
    (is (< 2 (count files)))
    (doseq [^File f (conj (vec files) (io/file ".agents/skills/verify-safety-stage/replay.clj"))]
      (testing (str f)
        (is (some? (load-file (str f))))))
    (testing "each finding's replay is one the runner names"
      (is (every? fn? (vals @(resolve 'replays.run/replays)))))))
