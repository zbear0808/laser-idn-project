(ns laser-show.ui-test.file-browser-test
  "The file browser left of the cue and effects grids: This Project, Places, a cue, .ild or
   .svg dragged onto a cue cell, an effect file onto an effects cell, a cell dragged into a folder."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.core :as state]
            [laser-show.timeline.shows :as shows]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [java.io File]
           [java.nio.file Files OpenOption]
           [javafx.scene Node Parent]
           [javafx.scene.control Labeled MenuItem]
           [javafx.scene.input KeyCode TransferMode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- row-named
  ^Node [text]
  (ui/on-fx-thread
   #(some (fn [^Parent row]
            (when (some (fn [n] (and (instance? Labeled n) (= text (.getText ^Labeled n))))
                        (.getChildrenUnmodifiable row))
              row))
          (ui/query-all ".browser-row"))))

(defn- open-browser! []
  (ui/click! (ui/robot) "#browser-toggle")
  (ui/wait-for! #(ui/visible? "#browser")))

(defn- cell-content? [col row]
  (ui/has-style-class? (format "#grid-cell-%d-%d" col row) "grid-cell-content"))

(defn- with-project [f]
  (test-files/with-temp-dir "file-browser-test"
    (fn [^File dir]
      (events/write-state! assoc-in [:project :current-file] (str (io/file dir "Club.zip")))
      (f dir))))

(deftest browser-toggle-test
  (ui/assert-visible! "#grid-cell-0-0")
  (is (not (ui/visible? "#browser")) "closed in a new session")
  (open-browser!)
  (testing "an unsaved show has no project folder"
    (is (some? (row-named "This Project: save the show to give it a folder"))))
  (ui/click! (ui/robot) "#browser-toggle")
  (ui/wait-for! #(not (ui/visible? "#browser"))))

(deftest ^:os-specific drag-cue-file-onto-cell-test
  (with-project
    (fn [^File dir]
      (cell-file/write! :cue (str dir) {:name "Tunnel" :items [{:type :preset :id (random-uuid) :preset-id :star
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
        (is (= "Tunnel" (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [2 3] :name))))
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
        (is (= :ilda (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [1 2] :items 0 :preset-id))))))))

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
               (let [item (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [1 2] :items 0))]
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
        (ui/wait-for! #(.isFile (io/file dir "Circle.edn")))
        (testing "the folder lists it again, and the cue stays on its cell"
          (ui/wait-for! #(some? (row-named "Circle.edn")))
          (is (cell-content? 0 0)))))))

(deftest ^:os-specific pin-folder-test
  (test-files/with-temp-dir "file-browser-place"
    (fn [^File dir]
      (spit (io/file dir "readme.txt") "not listed")
      (.mkdir (io/file dir "Loops"))
      (open-browser!)
      (is (ui/visible? "#browser-no-places"))
      (events/dispatch! {:event/type :browser/pinned :file-path (str dir)})
      (ui/wait-for! #(ui/visible? "#browser-place-0"))
      (testing "pinned, opened and listed"
        (ui/wait-for! #(some? (row-named "Loops")))
        (is (nil? (row-named "readme.txt"))))
      (testing "unpinned from its menu"
        (ui/right-click-node! (ui/robot) (ui/first-node "#browser-place-0"))
        (ui/fire-context-menu-item! {:id "browser-unpin-0"})
        (ui/wait-for! #(not (ui/visible? "#browser-place-0")))
        (is (= [] (get-in (state/get-raw-state) [:config :places])))))))

(deftest ^:os-specific drag-example-cue-onto-cell-test
  (open-browser!)
  (ui/wait-for! #(ui/visible? "#browser-example-waves-1"))
  (ui/click-node! (ui/robot) (ui/first-node "#browser-example-waves-1"))
  (ui/wait-for! #(some? (row-named "Top and Bottom")))
  (let [source (row-named "Top and Bottom")]
    (is (= {:accepted? true :completed? true}
           (ui/fire-drop! (ui/first-node "#grid-cell-2-3")
                          (dd/drag-content :browser-file {:path "examples/waves-1/" :kind :example-cue :example-cell [0 0]}) 20 20
                          :mode TransferMode/COPY :gesture-source source)))
    (ui/wait-for! #(cell-content? 2 3))
    (is (= "Top and Bottom" (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [2 3] :name))))))

(def ^:private fb-red
  {:name "Red" :active? true
   :items [{:type :effect :id (random-uuid) :effect-id :set-color :enabled? true :params {:red 1.0 :green 0.0 :blue 0.0}}]})

(defn- fb-effects-tab! []
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :effects})
  (ui/wait-for! #(some? (ui/first-node "#effects-cell-0-0"))))

(defn- fb-effects-content? [col row]
  (ui/has-style-class? (format "#effects-cell-%d-%d" col row) "grid-cell-content"))

(deftest browser-shows-on-the-effects-tab-test
  (open-browser!)
  (fb-effects-tab!)
  (is (ui/wait-for! #(ui/visible? "#browser")) "the same panel, still open")
  (ui/click! (ui/robot) "#browser-toggle")
  (ui/wait-for! #(not (ui/visible? "#browser")))
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :grid})
  (is (ui/wait-for! #(and (ui/visible? "#grid-cell-0-0") (not (ui/visible? "#browser")))) "and closed on both"))

(deftest ^:os-specific drag-effect-file-onto-effects-cell-test
  (with-project
    (fn [^File dir]
      (cell-file/write! :effect (str dir) fb-red)
      (open-browser!)
      (fb-effects-tab!)
      (ui/click-node! (ui/robot) (row-named (str "This Project · " (.getName dir))))
      (ui/wait-for! #(some? (row-named "Red.edn")))
      (let [source (row-named "Red.edn")
            content #(dd/drag-content :browser-effect-file {:path (str (io/file dir "Red.edn")) :kind :effect})]
        (is (= {:accepted? true :completed? true}
               (ui/fire-drop! (ui/first-node "#effects-cell-2-1") (content) 20 20
                              :mode TransferMode/COPY :gesture-source source)))
        (ui/wait-for! #(fb-effects-content? 2 1))
        (is (= ["Red" false] ((juxt :name :active?) (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [2 1]))))
            "loaded off: a drop never changes what plays")
        (testing "a cue file isn't taken by an effects cell, nor an effect file by a cue cell"
          (is (false? (:accepted? (ui/fire-drop! (ui/first-node "#effects-cell-3-1")
                                                 (dd/drag-content :browser-file {:path (str (io/file dir "Red.edn")) :kind :cue}) 20 20
                                                 :mode TransferMode/COPY :gesture-source source))))
          (events/dispatch! {:event/type :ui/set-active-tab :tab-id :grid})
          (ui/wait-for! #(some? (ui/first-node "#grid-cell-2-3")))
          (is (false? (:accepted? (ui/fire-drop! (ui/first-node "#grid-cell-2-3") (content) 20 20
                                                 :mode TransferMode/COPY :gesture-source source))))
          (is (nil? (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [2 3])))))))))

(deftest ^:os-specific drag-effects-cell-into-folder-test
  (with-project
    (fn [^File dir]
      (events/write-state! tg/with-fx [0 0] fb-red)
      (open-browser!)
      (fb-effects-tab!)
      (let [project (row-named (str "This Project · " (.getName dir)))]
        (ui/click-node! (ui/robot) project)
        (ui/wait-for! #(some? (row-named "Empty")))
        (is (= {:accepted? true :completed? true}
               (ui/fire-drop! project (dd/drag-content :effects-cell {:col 0 :row 0}) 20 10 :mode TransferMode/MOVE)))
        (ui/wait-for! #(.isFile (io/file dir "Red.edn")))
        (ui/wait-for! #(some? (row-named "Red.edn")))
        (is (fb-effects-content? 0 0) "the cell stays")))))

(deftest ^:os-specific drag-example-effect-onto-effects-cell-test
  (open-browser!)
  (fb-effects-tab!)
  (ui/wait-for! #(ui/visible? "#browser-effects-color-1"))
  (ui/scroll-into-view! "#browser-effects-color-1")
  (ui/click-node! (ui/robot) (ui/first-node "#browser-effects-color-1"))
  (ui/wait-for! #(some? (row-named "Orange")))
  (is (= {:accepted? true :completed? true}
         (ui/fire-drop! (ui/first-node "#effects-cell-4-2")
                        (dd/drag-content :browser-effect-file {:path "examples/effects/color-1/" :kind :example-effect :example-cell [1 0]}) 20 20
                        :mode TransferMode/COPY :gesture-source (row-named "Orange"))))
  (ui/wait-for! #(fb-effects-content? 4 2))
  (is (= ["Orange" false] ((juxt :name :active?) (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [4 2]))))))

(deftest ^:os-specific save-effects-to-project-folder-test
  (events/write-state! tg/with-fx [1 0] fb-red)
  (fb-effects-tab!)
  (let [holder #(.getParent (ui/first-node "#effects-cell-1-0"))
        item #(ui/menu-item (holder) {:id "save-effects-to-project-menu-item"})
        disabled? #(ui/on-fx-thread (fn [] (.isDisable ^MenuItem (item))))]
    (is (true? (disabled?)) "a show with no file has no folder to save into")
    (with-project
      (fn [^File dir]
        (ui/wait-for! #(false? (disabled?)))
        (is (some? (ui/fire-menu-item! (holder) {:id "save-effects-to-project-menu-item"})))
        (ui/wait-for! #(.isFile (io/file dir "Red.edn")))
        (ui/wait-for! #(= (str "Saved Red as Red.edn in " (.getName dir) ".") (get-in (state/get-raw-state) [:ui :notice :text])))
        (testing "it loads back onto another cell, off"
          (events/dispatch! {:event/type :effects/drop-file :kind :effect :path (str (io/file dir "Red.edn")) :col 5 :row 2})
          (ui/wait-for! #(fb-effects-content? 5 2))
          (is (= ["Red" false] ((juxt :name :active?) (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [5 2]))))))))))

(defn- in-row
  ^Node [row-text selector]
  (ui/on-fx-thread #(some-> (row-named row-text) (.lookup selector))))

(defn- lit-pixels [^Node canvas]
  (ui/on-fx-thread
   #(let [image (.snapshot canvas nil nil)
          reader (.getPixelReader image)]
      (count (for [x (range 0 (int (.getWidth image))) y (range 0 (int (.getHeight image)))
                   :when (> (.getBrightness (.getColor reader x y)) 0.3)]
               1)))))

(deftest ^:os-specific play-and-thumbnails-test
  (with-project
    (fn [^File dir]
      (doseq [[n preset] [["Ring" :circle] ["Tunnel" :star]]]
        (cell-file/write! :cue (str dir) {:name n :items [{:type :preset :id (random-uuid) :preset-id preset
                                                           :params {} :effects [] :enabled? true}]}))
      (open-browser!)
      (ui/click-node! (ui/robot) (row-named (str "This Project · " (.getName dir))))
      (ui/wait-for! #(some? (row-named "Ring.edn")))
      (testing "each has a small picture"
        (ui/wait-for! #(pos? (lit-pixels (in-row "Ring.edn" ".audition-thumbnail")))))
      (testing "play shows it on screen, and lights nothing"
        (ui/click-node! (ui/robot) (in-row "Ring.edn" ".audition-play"))
        (ui/wait-for! #(ui/visible? "#audition-player"))
        (ui/wait-for! #(pos? (lit-pixels (ui/first-node "#audition-player"))))
        (is (empty? (get-in (state/get-raw-state) [:playback :active-cues]))))
      (testing "the lasers' button is off while they are"
        (is (ui/on-fx-thread #(.isDisabled ^Node (.lookup (row-named "Ring.edn") ".audition-live")))))
      (testing "down moves to the next row, Shift+Enter plays it, Esc stops"
        (ui/click-node! (ui/robot) (.lookup (row-named "Ring.edn") ".browser-name"))
        (ui/press! (ui/robot) KeyCode/DOWN)
        (ui/press! (ui/robot) KeyCode/SHIFT KeyCode/ENTER)
        (ui/wait-for! #(= "Tunnel.edn" (get-in (state/get-raw-state) [:ui :browser :playing :name])))
        (ui/press! (ui/robot) KeyCode/ESCAPE)
        (ui/wait-for! #(not (ui/visible? "#browser-player"))))
      (testing "while streaming, the lasers' button plays the cue and stops it"
        (events/write-state! assoc-in [:backend :streaming :running?] true)
        (ui/wait-for! #(not (.isDisabled ^Node (in-row "Ring.edn" ".audition-live"))))
        (ui/click-node! (ui/robot) (in-row "Ring.edn" ".audition-live"))
        (ui/wait-for! #(contains? (get-in (state/get-raw-state) [:playback :active-cues]) shows/browser-key))
        (ui/wait-for! #(ui/visible? "#audition-live-name"))
        (ui/click-node! (ui/robot) (in-row "Ring.edn" ".audition-live"))
        (ui/wait-for! #(empty? (get-in (state/get-raw-state) [:playback :active-cues])))
        (events/write-state! assoc-in [:backend :streaming :running?] false)))))
