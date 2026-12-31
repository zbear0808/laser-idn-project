(ns laser-show.state.cell-file-test
  "A cue saved as plain EDN, with the .ild files it plays beside it,
   and an effects cell."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.ilda :as ilda-support])
  (:import [java.io File]
           [java.nio.file Files]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private circle
  {:type :preset :id #uuid "c0000000-0000-4000-8000-000000000001" :preset-id :circle
   :params {:radius 0.5} :effects [] :enabled? true})

(def ^:private red
  {:type :effect :id #uuid "c0000000-0000-4000-8000-000000000003" :effect-id :set-color :enabled? true
   :params {:red 1.0 :green 0.0 :blue 0.0}})

(defn- ilda-item [file]
  {:type :preset :id #uuid "c0000000-0000-4000-8000-000000000002" :preset-id :ilda
   :params {:file file} :effects [] :enabled? true})

(defn- names [^File dir]
  (set (.list dir)))

(defn- in-temp [f]
  (test-files/with-temp-dir "cell-file-test" f))

(deftest round-trip-test
  (in-temp
   (fn [^File dir]
     (let [ghost (ilda-support/load-fixture! "GHOST.ild")
           cell {:name "Tunnel" :items [circle (ilda-item ghost)]}
           {:keys [path name]} (cell-file/write! :cue (str dir) cell)]
       (is (= "Tunnel" name))
       (is (= (str (io/file dir "Tunnel.edn")) path))
       (is (= #{"Tunnel.edn" "GHOST.ild"} (names dir)) "the .ild sits beside the cue")
       (testing "the file is plain EDN: the clip a copy makes, its name and its .ild"
         (is (= {:type :cue-chain :name "Tunnel" :data cell :ilda-files {(:sha ghost) "GHOST.ild"}}
                (edn/read-string (slurp path)))))
       (testing "read back, into an empty store: the same cell, and the .ild read"
         (ilda-support/empty-store!)
         (is (= {:cell cell :name "Tunnel"} (cell-file/read-file :cue path)))
         (is (contains? (ilda-store/bytes-of [(:sha ghost)]) (:sha ghost))))))))

(deftest cue-without-a-name-is-named-after-its-cell-test
  (in-temp
   (fn [^File dir]
     (is (= "Circle" (:name (cell-file/write! :cue (str dir) {:items [circle]}))))
     (is (= #{"Circle.edn"} (names dir)))
     (is (= "/" (:name (cell-file/write! :cue (str dir) {:name "/" :items [circle]}))) "a name with no file name in it")
     (is (contains? (names dir) "Cue.edn")))))

(deftest unique-name-test
  (is (= "Tunnel.edn" (cell-file/unique-name #{} "Tunnel" ".edn")))
  (is (= "Tunnel 2.edn" (cell-file/unique-name #{"Tunnel.edn"} "Tunnel" ".edn")))
  (is (= "Tunnel 3.edn" (cell-file/unique-name #{"Tunnel.edn" "Tunnel 2.edn"} "Tunnel" ".edn")))
  (is (= "Tunnel.edn" (cell-file/unique-name #{"Tunnel.ild"} "Tunnel" ".edn")) "only the same name and ext clash")
  (is (= "Tunnel 2.edn" (cell-file/unique-name #{"tunnel.EDN"} "Tunnel" ".edn")) "in any case: macOS and Windows ignore it"))

(deftest ^:os-specific saving-never-replaces-a-name-in-another-case-test
  (in-temp
   (fn [^File dir]
     (spit (io/file dir "tunnel.edn") "the user's own")
     (spit (io/file dir "rig.edn") "the rig")
     (let [a (cell-file/write! :cue (str dir) {:name "Tunnel" :items [circle]})
           b (cell-file/write! :cue (str dir) {:name "Rig" :items [circle]})]
       (is (= "the user's own" (slurp (io/file dir "tunnel.edn"))))
       (is (= "the rig" (slurp (io/file dir "rig.edn"))))
       (is (str/ends-with? (:path a) "Tunnel 2.edn"))
       (is (str/ends-with? (:path b) "Rig 2.edn"))
       (is (empty? (filter #(str/ends-with? % ".tmp") (names dir))) "no temp file left")))))

(deftest ilda-names-are-bare-and-only-what-it-plays-test
  (let [ghost {:sha "ab" :name "GHOST.ild" :frames 1}
        doc (fn [names] (pr-str {:type :cue-chain :data {:items [(ilda-item ghost)]} :ilda-files names}))]
    (doseq [bad ["../x.ild" "/etc/x.ild" "a/b.ild" "a\\b.ild" ".." ""]]
      (is (some? (:error (cell-file/cue-of (doc {"ab" bad}) "x.edn"))) (pr-str bad)))
    (is (= {"ab" "GHOST.ild"} (:ilda-files (cell-file/cue-of (doc {"ab" "GHOST.ild" "cd" "other.ild"}) "x.edn")))
        "a file it doesn't play is dropped, never read")))

(deftest ilda-name-without-its-extension-gets-one-test
  (in-temp
   (fn [^File dir]
     (let [ghost (assoc (ilda-support/load-fixture! "GHOST.ild") :name "ghost")]
       (cell-file/write! :cue (str dir) {:name "Logo" :items [(ilda-item ghost)]})
       (is (contains? (names dir) "ghost.ild"))))))

(deftest saving-never-writes-over-a-file-test
  (in-temp
   (fn [^File dir]
     (let [ghost (ilda-support/load-fixture! "GHOST.ild")
           cell {:name "Logo" :items [(ilda-item ghost)]}]
       (cell-file/write! :cue (str dir) cell)
       (testing "the same cue again: a second .edn, the .ild already there is used"
         (is (str/ends-with? (:path (cell-file/write! :cue (str dir) cell)) "Logo 2.edn"))
         (is (= #{"Logo.edn" "Logo 2.edn" "GHOST.ild"} (names dir))))
       (testing "a different file under the .ild's name: the cue's gets the next free name"
         (Files/write (.toPath (io/file dir "GHOST.ild")) (ilda-support/fixture-bytes "EARTH.ILD")
                      ^"[Ljava.nio.file.OpenOption;" (make-array java.nio.file.OpenOption 0))
         (let [{:keys [path]} (cell-file/write! :cue (str dir) cell)]
           (is (contains? (names dir) "GHOST 2.ild"))
           (is (= {(:sha ghost) "GHOST 2.ild"} (:ilda-files (edn/read-string (slurp path)))))
           (ilda-support/empty-store!)
           (is (= cell (:cell (cell-file/read-file :cue path))) "and it reads back from it")))))))

(deftest missing-ilda-refuses-write-test
  (in-temp
   (fn [^File dir]
     (let [ghost (ilda-support/load-fixture! "GHOST.ild")]
       (ilda-support/empty-store!)
       (is (= {:error "Couldn't save Logo: its clips play GHOST.ild, not read in this session; import it again, or delete those clips."}
              (cell-file/write! :cue (str dir) {:name "Logo" :items [(ilda-item ghost)]})))
       (is (empty? (names dir)) "nothing written")))))

(deftest a-folder-that-isnt-one-says-why-test
  (in-temp
   (fn [^File dir]
     (spit (io/file dir "Club") "a file")
     (let [{:keys [error]} (cell-file/write! :effect (str (io/file dir "Club" "New")) {:name "Red" :items [red]})]
       (is (str/starts-with? error "Couldn't save Red in New: "))
       (is (not (str/includes? error ".tmp")) "the system's reason, not a temp file's path")))))

(deftest refuses-missing-ild-test
  (in-temp
   (fn [^File dir]
     (let [ghost (ilda-support/load-fixture! "GHOST.ild")
           {:keys [path]} (cell-file/write! :cue (str dir) {:name "Logo" :items [(ilda-item ghost)]})]
       (io/delete-file (io/file dir "GHOST.ild"))
       (is (re-find #"it plays GHOST.ild, which isn't in" (:error (cell-file/read-file :cue path))))))))

(deftest refuses-bad-sha-test
  (in-temp
   (fn [^File dir]
     (let [ghost (ilda-support/load-fixture! "GHOST.ild")
           {:keys [path]} (cell-file/write! :cue (str dir) {:name "Logo" :items [(ilda-item ghost)]})]
       (Files/write (.toPath (io/file dir "GHOST.ild")) (ilda-support/fixture-bytes "TEST_12K.ILD")
                    ^"[Ljava.nio.file.OpenOption;" (make-array java.nio.file.OpenOption 0))
       (is (re-find #"GHOST.ild in .* isn't the file it plays" (:error (cell-file/read-file :cue path))))))))

(deftest refuses-timeline-test
  (is (re-find #"holds a timeline"
               (:error (cell-file/cue-of (pr-str {:type :cue-chain :data {:items [(assoc circle :timeline/start 0.0)]}
                                                 :ilda-files {}})
                                        "Show.edn")))))

(deftest non-cue-edn-is-no-cue-test
  (doseq [text ["{:projects []}" "[1 2]" "{:type :cue-chain" "not edn at all" "" "#=(+ 1 2)"
                (pr-str {:type :effects-cell :data {:items []}})]]
    (is (some? (:error (cell-file/cue-of text "x.edn"))) (pr-str text)))
  (testing "a cue that doesn't say where its .ild is"
    (is (re-find #"plays GHOST.ild but doesn't say where it is"
                 (:error (cell-file/cue-of (pr-str {:type :cue-chain
                                                   :data {:items [(ilda-item {:sha "ab" :name "GHOST.ild" :frames 1})]}
                                                   :ilda-files {}})
                                          "x.edn")))))
  (testing "without :ilda-files at all"
    (is (some? (:error (cell-file/cue-of (pr-str {:type :cue-chain :data {:items [circle]}}) "x.edn"))))))

(deftest hand-edited-cue-reads-test
  (testing "a file written by hand, as plain EDN, loads"
    (is (= {:cell {:items [circle]} :name "Mine" :ilda-files {}}
           (cell-file/cue-of (pr-str {:type :cue-chain :name "Mine" :data {:items [circle]} :ilda-files {}}) "Mine.edn")))))

(deftest svg-clip-cue-round-trip-test
  (in-temp
   (fn [^File dir]
     (let [club (:file (ilda-files/read-file "test-resources/svg/rect.svg"))
           cell {:name "Club" :items [(ilda-item club)]}
           {:keys [path]} (cell-file/write! :cue (str dir) cell)]
       (is (= "rect.svg" (:name club)))
       (is (= #{"Club.edn" "rect.svg.ild"} (names dir)) "the drawn frame sits beside the cue as an .ild")
       (ilda-support/empty-store!)
       (is (= {:cell cell :name "Club"} (cell-file/read-file :cue path)))
       (is (contains? (ilda-store/bytes-of [(:sha club)]) (:sha club)))))))

(deftest list-folder-test
  (in-temp
   (fn [^File dir]
     (cell-file/write! :cue (str dir) {:name "Tunnel" :items [circle]})
     (cell-file/write! :effect (str dir) {:name "Red" :items [red]})
     (spit (io/file dir "readme.txt") "hi")
     (spit (io/file dir ".hidden.edn") "{}")
     (spit (io/file dir "Club.zip") "")
     (Files/write (.toPath (io/file dir "logo.ild")) (ilda-support/fixture-bytes "GHOST.ild")
                  ^"[Ljava.nio.file.OpenOption;" (make-array java.nio.file.OpenOption 0))
     (spit (io/file dir "Ring.SVG") "<svg/>")
     (.mkdir (io/file dir "Loops"))
     (spit (io/file dir "notes.edn") "{:not :a-cue}")
     (is (= [{:name "Loops" :kind :folder} {:name "Club.zip" :kind :show}
             {:name "logo.ild" :kind :ilda} {:name "Red.edn" :kind :effect} {:name "Ring.SVG" :kind :svg}
             {:name "Tunnel.edn" :kind :cue}]
            (mapv #(dissoc % :path :modified) (:entries (cell-file/list-folder (str dir))))))
     (is (= (str (io/file dir "Loops")) (:path (first (:entries (cell-file/list-folder (str dir)))))))
     (is (re-find #"isn't there" (:error (cell-file/list-folder (str (io/file dir "gone")))))))))

(deftest effects-round-trip-test
  (in-temp
   (fn [^File dir]
     (let [cell {:name "Red" :active? true :items [red]}
           {:keys [path name]} (cell-file/write! :effect (str dir) cell)]
       (is (= "Red" name))
       (is (str/ends-with? path "Red.edn"))
       (testing "plain EDN: the clip a copy of the cell makes, saved off"
         (is (= {:type :effects-cell :name "Red" :data {:name "Red" :items [red]}} (edn/read-string (slurp path)))))
       (testing "and it reads back, off"
         (is (= {:cell (assoc cell :active? false) :name "Red"} (cell-file/read-file :effect path))))
       (testing "a second save takes the next name"
         (is (str/ends-with? (:path (cell-file/write! :effect (str dir) cell)) "Red 2.edn")))))))

(deftest effects-name-test
  (is (= "Red" (cell-file/effects-name {:name "Red" :items [red]})))
  (is (= "set color" (cell-file/effects-name {:name " " :items [red]})) "unnamed: its first effect")
  (is (= "set color" (cell-file/effects-name {:items [{:type :group :items [red]}]})) "inside a group too")
  (is (= "Effects" (cell-file/effects-name {:items []}))))

(deftest effects-refuses-what-isnt-one-test
  (doseq [[text why] [[(pr-str {:type :cue-chain :data {:items [circle]} :ilda-files {}}) #"holds a cue"]
                      [(pr-str {:type :effects-cell :data {:items []}}) #"holds no effects"]
                      ["{:not :a-cell}" #"isn't an effects cell"]
                      ["#=(+ 1 2)" #"isn't an effects cell"]]]
    (is (re-find why (:error (cell-file/effects-of text "x.edn"))) text))
  (in-temp
   (fn [^File dir]
     (let [{:keys [path]} (cell-file/write! :cue (str dir) {:name "Tunnel" :items [circle]})]
       (is (re-find #"holds a cue" (:error (cell-file/read-file :effect path))) "a cue file isn't read as effects")
       (is (re-find #"holds effects" (:error (cell-file/read-file :cue (:path (cell-file/write! :effect (str dir) {:name "Red" :items [red]})))))
           "nor an effect file as a cue")))))
