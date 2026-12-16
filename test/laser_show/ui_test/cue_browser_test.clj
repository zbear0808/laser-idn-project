(ns laser-show.ui-test.cue-browser-test
  "The cue browser left of the cue grid: This Project, Places, a cue, .ild or .svg
   dragged onto a cell, a cell dragged into a folder (plans/2026-12-13-cue-browser/00-plan.md P3)."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.cue-file :as cue-file]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [java.io File]
           [java.nio.file Files OpenOption]
           [javafx.scene Node Parent]
           [javafx.scene.control Labeled]
           [javafx.scene.input TransferMode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- row-named
  ^Node [text]
  (ui/on-fx-thread
   #(some (fn [^Parent row]
            (when (some (fn [n] (and (instance? Labeled n) (= text (.getText ^Labeled n))))
                        (.getChildrenUnmodifiable row))
              row))
          (ui/query-all ".cue-browser-row"))))

(defn- open-browser! []
  (ui/click! (ui/robot) "#cue-browser-toggle")
  (ui/wait-for! #(ui/visible? "#cue-browser")))

(defn- cell-content? [col row]
  (ui/has-style-class? (format "#grid-cell-%d-%d" col row) "grid-cell-content"))

(defn- with-project [f]
  (test-files/with-temp-dir "cue-browser-test"
    (fn [^File dir]
      (events/write-state! assoc-in [:project :current-file] (str (io/file dir "Club.zip")))
      (f dir))))

(deftest browser-toggle-test
  (ui/assert-visible! "#grid-cell-0-0")
  (is (not (ui/visible? "#cue-browser")) "closed in a new session")
  (open-browser!)
  (testing "an unsaved show has no project folder"
    (is (some? (row-named "This Project: save the show to give it a folder"))))
  (ui/click! (ui/robot) "#cue-browser-toggle")
  (ui/wait-for! #(not (ui/visible? "#cue-browser"))))

(deftest ^:os-specific drag-cue-file-onto-cell-test
  (with-project
    (fn [^File dir]
      (cue-file/write! (str dir) {:name "Tunnel" :items [{:type :preset :id (random-uuid) :preset-id :star
                                                          :params {} :effects [] :enabled? true}]})
      (open-browser!)
      (ui/wait-for! #(some? (row-named (str "This Project · " (.getName dir)))))
      (ui/click-node! (ui/robot) (row-named (str "This Project · " (.getName dir))))
      (ui/wait-for! #(some? (row-named "Tunnel.edn")))
      (let [source (row-named "Tunnel.edn")
            path (str (io/file dir "Tunnel.edn"))]
        (is (= {:accepted? true :completed? true}
               (ui/fire-drop! (ui/first-node "#grid-cell-2-3")
                              (dd/drag-content :browser-file {:path path :kind :cue}) 20 20
                              :mode TransferMode/COPY :gesture-source source)))
        (ui/wait-for! #(cell-content? 2 3))
        (is (= "Tunnel" (get-in (state/get-raw-state) [:chains :cue-chains [2 3] :name])))
        (ui/wait-for! #(some? (ui/first-node "#grid-row-letter-4")))))))

(deftest ^:os-specific drag-ild-onto-cell-test
  (with-project
    (fn [^File dir]
      (let [path (str (io/file dir "logo.ild"))]
        (Files/write (.toPath (io/file path)) (ilda-support/fixture-bytes "GHOST.ild") ^"[Ljava.nio.file.OpenOption;" (make-array OpenOption 0))
        (open-browser!)
        (ui/fire-drop! (ui/first-node "#grid-cell-1-2")
                       (dd/drag-content :browser-file {:path path :kind :ilda}) 20 20 :mode TransferMode/COPY)
        (ui/wait-for! #(cell-content? 1 2))
        (is (= :ilda (get-in (state/get-raw-state) [:chains :cue-chains [1 2] :items 0 :preset-id])))))))

(deftest ^:os-specific drag-svg-onto-cell-test
  (with-project
    (fn [^File dir]
      (let [path (str (io/file dir "club.svg"))]
        (io/copy (io/file "test-resources/svg/rect.svg") (io/file path))
        (open-browser!)
        (ui/click-node! (ui/robot) (row-named (str "This Project · " (.getName dir))))
        (ui/wait-for! #(some? (row-named "club.svg")))
        (is (= {:accepted? true :completed? true}
               (ui/fire-drop! (ui/first-node "#grid-cell-1-2")
                              (dd/drag-content :browser-file {:path path :kind :svg}) 20 20
                              :mode TransferMode/COPY :gesture-source (row-named "club.svg"))))
        (ui/wait-for! #(cell-content? 1 2))
        (is (= [:ilda {:name "club.svg" :frames 1}]
               (let [item (get-in (state/get-raw-state) [:chains :cue-chains [1 2] :items 0])]
                 [(:preset-id item) (select-keys (get-in item [:params :file]) [:name :frames])])))))))

(deftest ^:os-specific drag-cell-into-folder-test
  (with-project
    (fn [^File dir]
      (open-browser!)
      (let [project (row-named (str "This Project · " (.getName dir)))]
        (ui/click-node! (ui/robot) project)
        (ui/wait-for! #(some? (row-named "Empty")))
        (is (= {:accepted? true :completed? true}
               (ui/fire-drop! project (dd/drag-content :grid-cell {:col 0 :row 0}) 20 10 :mode TransferMode/MOVE)))
        (ui/wait-for! #(.isFile (io/file dir "circle.edn")))
        (testing "the folder lists it again, and the cue stays on its cell"
          (ui/wait-for! #(some? (row-named "circle.edn")))
          (is (cell-content? 0 0)))))))

(deftest ^:os-specific pin-folder-test
  (test-files/with-temp-dir "cue-browser-place"
    (fn [^File dir]
      (spit (io/file dir "readme.txt") "not listed")
      (.mkdir (io/file dir "Loops"))
      (open-browser!)
      (is (ui/visible? "#cue-browser-no-places"))
      (events/dispatch! {:event/type :browser/pinned :file-path (str dir)})
      (ui/wait-for! #(ui/visible? "#cue-browser-place-0"))
      (testing "pinned, opened and listed"
        (ui/wait-for! #(some? (row-named "Loops")))
        (is (nil? (row-named "readme.txt"))))
      (testing "unpinned from its menu"
        (ui/right-click-node! (ui/robot) (ui/first-node "#cue-browser-place-0"))
        (ui/fire-context-menu-item! {:id "cue-browser-unpin-0"})
        (ui/wait-for! #(not (ui/visible? "#cue-browser-place-0")))
        (is (= [] (get-in (state/get-raw-state) [:config :places])))))))

(deftest ^:os-specific drag-example-cue-onto-cell-test
  (open-browser!)
  (ui/wait-for! #(ui/visible? "#cue-browser-example-waves-1"))
  (ui/click-node! (ui/robot) (ui/first-node "#cue-browser-example-waves-1"))
  (ui/wait-for! #(some? (row-named "Cue 01")))
  (let [source (row-named "Cue 01")]
    (is (= {:accepted? true :completed? true}
           (ui/fire-drop! (ui/first-node "#grid-cell-2-3")
                          (dd/drag-content :browser-file {:path "examples/waves-1/" :kind :example-cue :example-cell [0 0]}) 20 20
                          :mode TransferMode/COPY :gesture-source source)))
    (ui/wait-for! #(cell-content? 2 3))
    (is (= "Cue 01" (get-in (state/get-raw-state) [:chains :cue-chains [2 3] :name])))))
