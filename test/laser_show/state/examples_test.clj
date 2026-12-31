(ns laser-show.state.examples-test
  "The example shows File > Open Example opens (resources/examples/), the example
   effects the file browser lists (resources/examples/effects/), and the default
   show's cues and effects picked from them."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.examples :as examples]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.state.persistent :as persistent]))

(def ^:private at-zero
  {:effective-beats 0.0 :accumulated-beats 0.0 :time-ms 0.0 :accumulated-ms 0.0 :phase-offset 0.0 :bpm 120.0 :trigger-time 0})

(def ^:private shipped
  (concat examples/examples examples/split-examples))

(def ^:private examples-read
  (delay (into {} (map (juxt :id (comp examples/read-example :id))) shipped)))

(defn- targets
  [x]
  (into #{} (keep :target) (tree-seq coll? seq x)))

(deftest every-example-reads-test
  (doseq [{:keys [id]} shipped]
    (is (= "file" (.getProtocol ^java.net.URL (io/resource (str (examples/folder id) "content.edn")))) (name id))
    (is (seq (get-in (@examples-read id) ["content.edn" :chains :cue-chains])) (str id " has cues"))))

(deftest every-example-ships-the-ilda-files-it-plays-test
  (doseq [{:keys [id]} shipped
          :let [played (set (keys (persistent/referenced-ilda (examples/read-example id))))]]
    (is (= (set (map ilda-files/zip-member played))
           (set (map #(str "ilda/" %) (.list (io/file "resources" (examples/folder id) "ilda")))))
        (str id))
    (is (= played (set (keys (ilda-store/bytes-of played)))) (str id ": reading it puts them in the store"))))

(deftest every-example-folder-is-listed-test
  (is (= (into #{"examples/effects/"} (map (comp examples/folder :id)) shipped)
         (set (for [under ["" "split/"]
                    ^java.io.File f (.listFiles (io/file "resources" (str examples/resource-folder under)))
                    :when (and (.isDirectory f) (not= "split" (.getName f)))]
                (str examples/resource-folder under (.getName f) "/"))))
      "a folder File > Open Example doesn't list would ship unseen"))

(deftest every-example-fits-the-grid-test
  (doseq [{:keys [id]} shipped
          [col row :as cell] (keys (get-in (@examples-read id) ["project-metadata.edn" :grid :cues]))]
    (is (and (< -1 col 8) (< -1 row ex/max-cue-rows)) (str id " " cell " is on the 8-column grid"))))

(deftest examples-round-trip-test
  (doseq [{:keys [id]} shipped
          :let [contents (@examples-read id)]]
    (is (= contents (persistent/default-show-files (persistent/default-show-state (domains/build-initial-state) contents)))
        (str "resources/" (examples/folder id) " isn't what this build writes for it: run (laser-show.default-show/export-example! "
             id ") on it (dev/laser_show/default_show.clj)"))))

(deftest read-example-refuses-what-isnt-listed-test
  (is (nil? (examples/read-example :nope)))
  (is (nil? (examples/read-example :sheets-1 (constantly nil))) "no members: nothing to open")
  (is (nil? (examples/read-example :vox #(when-not (str/ends-with? % ".ild") (io/resource %)))) "an ILDA file it plays is missing"))

(deftest shipped-cues-draw-on-all-test
  (testing "no cue keeps a BEYOND zone: each follows its column and the show, then All"
    (doseq [[label contents] (cons ["the default show" @persistent/default-show]
                                   (select-keys @examples-read (map :id examples/examples)))
            :let [cues (get-in contents ["content.edn" :chains :cue-chains])]]
      (is (= #{} (targets cues)) (str label))
      (is (= #{:graphics :crowd} (set (keys (get-in contents ["hardware.edn" :zone-groups])))) (str label))
      (doseq [[cell cue] cues]
        (is (= #{:all} (set (keys (frame-service/generate-frames-by-zone cue at-zero {}))))
            (str label " " cell " draws on All"))))))

(deftest split-cues-draw-on-their-own-zones-test
  (doseq [{:keys [id]} examples/split-examples
          :let [contents (@examples-read id)
                cues (get-in contents ["content.edn" :chains :cue-chains])
                groups (set (keys (get-in contents ["hardware.edn" :zone-groups])))
                sides #{:auto/left :auto/right}
                numbered (into #{} (map #(keyword (str "beyond-zone-" %))) (range 1 9))]]
    (is (= (count cues) (count (into #{} (map :name) (vals cues)))) (str id " names each cue once"))
    (is (= groups (into #{:graphics :crowd} (remove sides) (targets cues))) (str id " ships the groups its cues name"))
    (doseq [[cell cue] cues
            :let [zones (targets cue)]]
      (is (or (= sides zones)
              (and (< 2 (count zones)) (= zones (into #{} (take (count zones)) (sort numbered)))))
          (str id " " cell " " (:name cue) " " zones)))))

(deftest default-show-cues-come-from-the-examples-test
  (let [example-cues (into #{} (comp (mapcat #(vals (get-in % ["content.edn" :chains :cue-chains])))
                                     (map #(dissoc % :name)))
                           (vals @examples-read))]
    (doseq [[cell cue] (get-in @persistent/default-show ["content.edn" :chains :cue-chains])]
      (is (contains? example-cues (dissoc cue :name)) (str cell " " (:name cue) " is an example's cue, renamed")))))

(deftest browser-lists-each-examples-cues-test
  (doseq [{:keys [id]} shipped
          :let [path (examples/folder id)
                contents (@examples-read id)
                cues (get-in contents ["content.edn" :chains :cue-chains])
                layout (get-in contents ["project-metadata.edn" :grid :cues])
                {:keys [entries]} (examples/list-folder path)]]
    (is (examples/browser-path? path))
    (is (= (sort-by (fn [[c r]] [r c]) (keys layout)) (map :cell entries)) (str id ": every cue, row by row"))
    (is (every? #(and (= :example-cue (:kind %)) (= path (:path %)) (= (get cues (get layout (:cell %))) (:cue %)) (seq (:name %))
                      (= (set (keys (:zone-groups %)))
                         (set (filter (set (keys (get-in contents ["hardware.edn" :zone-groups]))) (targets (:cue %)))))) entries)
        (str id))))

(deftest browser-listing-refuses-what-isnt-an-example-test
  (is (not (examples/browser-path? "/Users/me/examples/")))
  (is (= {:error "examples/nope/ isn't an example."} (examples/list-folder "examples/nope/")))
  (is (= {:error "Couldn't read the example Waves 1."} (examples/list-folder "examples/waves-1/" (constantly nil)))))

(defn- et-effects
  [bank]
  (for [{:keys [file cell]} (:effects bank)]
    [cell (some-> (io/resource (str (examples/effect-folder (:id bank)) file)) slurp (cell-file/effects-of file))]))

(deftest every-effect-example-reads-test
  (is (= [:color-1 :color-2 :recolor :intensity :movements] (mapv :id (examples/effect-banks))))
  (doseq [bank (examples/effect-banks)
          :let [listed (set (map :file (:effects bank)))]]
    (is (seq (:effects bank)) (str (:id bank) " has effects"))
    (is (= listed (set (.list (io/file "resources" (examples/effect-folder (:id bank))))))
        (str (:id bank) ": every file is in the index, and every one the index names is there"))
    (doseq [[cell {fx :cell fx-name :name error :error}] (et-effects bank)]
      (is (nil? error) (str (:id bank) " " cell))
      (is (seq fx-name) (str (:id bank) " " cell " is named"))
      (is (false? (:active? fx)) (str (:id bank) " " cell " loads off"))))
  (is (= (conj (set (map (comp name :id) (examples/effect-banks))) "index.edn" "SOURCES.md")
         (set (.list (io/file "resources" examples/effects-folder))))
      "a folder the index doesn't list would ship unseen"))

(deftest default-show-effects-come-from-the-examples-test
  (let [shipped (into #{} (comp (mapcat et-effects) (map (comp #(dissoc % :active?) :cell second))) (examples/effect-banks))
        cells (get-in @persistent/default-show ["content.edn" :chains :effect-chains])
        master (get-in @persistent/default-show ["project-metadata.edn" :grid :effects [0 3]])]
    (is (< 20 (count cells)))
    (is (= "Master" (:name (get cells master))))
    (doseq [[cell fx] (dissoc cells master)]
      (is (contains? shipped (dissoc fx :active?)) (str cell " " (:name fx) " is an example effect")))))

(deftest browser-lists-each-effect-bank-test
  (doseq [{:keys [id effects]} (examples/effect-banks)
          :let [path (examples/effect-folder id)
                {:keys [entries]} (examples/list-folder path)]]
    (is (examples/browser-path? path))
    (is (= (map :cell effects) (map :cell entries)) (str id ": every effect, in grid order"))
    (is (= (sort-by (fn [[c r]] [r c]) (map :cell effects)) (map :cell entries)) (str id ": row by row"))
    (is (every? #(and (= :example-effect (:kind %)) (= path (:path %)) (map? (:effects %)) (seq (:name %))) entries) (str id)))
  (is (= {:error "Couldn't read the example effects Color 1."}
         (examples/list-folder (examples/effect-folder :color-1) (constantly nil)))))
