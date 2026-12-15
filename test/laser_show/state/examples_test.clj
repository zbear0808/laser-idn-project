(ns laser-show.state.examples-test
  "The example shows File > Open Example opens (resources/examples/), and the
   default show's cues picked from them."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.examples :as examples]
            [laser-show.state.persistent :as persistent]))

(def ^:private at-zero
  {:effective-beats 0.0 :accumulated-beats 0.0 :time-ms 0.0 :accumulated-ms 0.0 :phase-offset 0.0 :bpm 120.0 :trigger-time 0})

(defn- targets
  [x]
  (into #{} (keep :target) (tree-seq coll? seq x)))

(deftest every-example-reads-test
  (doseq [{:keys [id]} examples/examples]
    (is (= "file" (.getProtocol ^java.net.URL (io/resource (str (examples/folder id) "content.edn")))) (name id))
    (is (seq (get-in (examples/read-example id) ["content.edn" :chains :cue-chains])) (str id " has cues"))))

(deftest every-example-folder-is-listed-test
  (is (= (set (map (comp name :id) examples/examples))
         (set (keep #(when (.isDirectory ^java.io.File %) (.getName ^java.io.File %))
                    (.listFiles (io/file "resources" examples/resource-folder)))))
      "a folder File > Open Example doesn't list would ship unseen"))

(deftest every-example-fits-the-grid-test
  (doseq [{:keys [id]} examples/examples
          [col row :as cell] (keys (get-in (examples/read-example id) ["content.edn" :chains :cue-chains]))]
    (is (and (< -1 col 8) (< -1 row ex/max-cue-rows)) (str id " " cell " is on the 8-column grid"))))

(deftest examples-round-trip-test
  (doseq [{:keys [id]} examples/examples
          :let [contents (examples/read-example id)]]
    (is (= contents (persistent/default-show-files (persistent/default-show-state (domains/build-initial-state) contents)))
        (str "resources/" (examples/folder id) " isn't what this build writes for it: run (laser-show.default-show/export-example! "
             id ") on it (dev/laser_show/default_show.clj)"))))

(deftest read-example-refuses-what-isnt-listed-test
  (is (nil? (examples/read-example :nope)))
  (is (nil? (examples/read-example :sheets-1 (constantly nil))) "no members: nothing to open"))

(deftest shipped-cues-draw-on-all-test
  (testing "no cue keeps a BEYOND zone: each follows its column and the show, then All"
    (doseq [[label contents] (cons ["the default show" @persistent/default-show]
                                   (map (juxt :id (comp examples/read-example :id)) examples/examples))
            :let [cues (get-in contents ["content.edn" :chains :cue-chains])]]
      (is (= #{} (targets cues)) (str label))
      (is (= #{:graphics :crowd} (set (keys (get-in contents ["hardware.edn" :zone-groups])))) (str label))
      (doseq [[cell cue] cues]
        (is (= #{:all} (set (keys (frame-service/generate-frames-by-zone cue at-zero {}))))
            (str label " " cell " draws on All"))))))

(deftest default-show-cues-come-from-the-examples-test
  (let [example-cues (into #{} (comp (mapcat #(vals (get-in (examples/read-example (:id %)) ["content.edn" :chains :cue-chains])))
                                     (map #(dissoc % :name)))
                           examples/examples)]
    (doseq [[cell cue] (get-in @persistent/default-show ["content.edn" :chains :cue-chains])]
      (is (contains? example-cues (dissoc cue :name)) (str cell " " (:name cue) " is an example's cue, renamed")))))

(deftest browser-lists-each-examples-cues-test
  (doseq [{:keys [id]} examples/examples
          :let [path (examples/folder id)
                cues (get-in (examples/read-example id) ["content.edn" :chains :cue-chains])
                {:keys [entries]} (examples/list-folder path)]]
    (is (examples/browser-path? path))
    (is (= (sort-by (fn [[c r]] [r c]) (keys cues)) (map :cell entries)) (str id ": every cue, row by row"))
    (is (every? #(and (= :example-cue (:kind %)) (= path (:path %)) (= (get cues (:cell %)) (:cue %)) (seq (:name %))) entries)
        (str id))))

(deftest browser-listing-refuses-what-isnt-an-example-test
  (is (not (examples/browser-path? "/Users/me/examples/")))
  (is (= {:error "examples/nope/ isn't an example."} (examples/list-folder "examples/nope/")))
  (is (= {:error "Couldn't read the example Waves 1."} (examples/list-folder "examples/waves-1/" (constantly nil)))))
