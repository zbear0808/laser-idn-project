(ns ^:os-specific laser-show.ui-test.ilda-export-test
  "Export .ild from a grid cell's menu: the export dialog picks the laser,
   the format and the beats, and Export… writes the laser's frames where
   the Save chooser says; a show's row in the Shows tab opens it on the
   show (events.ilda-handlers-test checks the chain's
   events, and services.offline-render-test what the file holds). Files and
   a Save chooser: os-specific."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.ilda :as ilda]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.io File]
           [java.nio.file Files]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- export-dialog []
  (get-in (state/get-raw-state) [:ui :dialogs :ilda-export]))

(deftest export-from-a-cell-menu-test
  (let [dir (test-files/temp-dir! "ilda-export-ui")
        chosen (str (File. dir "cell"))
        written (File. dir "cell.ild")
        asked (atom [])]
    (try
      (with-redefs [events/effects (merge events/effects
                                          {:fx/show-file-chooser (fn [opts dispatch]
                                                                   (swap! asked conj (dissoc opts :on-result))
                                                                   (dispatch (assoc (:on-result opts) :file-path chosen)))})]
        (app/start-test!))
      (ui/sync-fx!)
      (events/write-state! #(-> %
                                (assoc :projectors (select-keys rig-shows/rig-projectors [:p1 :p2]))
                                (assoc-in [:timing :bpm] 120.0)))
      (ui/right-click-node! (ui/robot) (ui/first-node "#grid-cell-0-0"))
      (ui/fire-context-menu-item! {:id "export-ild-menu-item"})
      (testing "the dialog opens on the cell, its first laser chosen"
        (ui/wait-for! #(ui/visible? "#ilda-export-dialog"))
        (ui/assert-text! "#ilda-export-title" "Export A1 as an ILDA file")
        (is (ui/wait-for! #(= {:key [0 0] :projector :p1 :format 5 :beats 4.0} (select-keys (export-dialog) [:key :projector :format :beats])))))
      (testing "the laser, the format and the beats are the operator's"
        (ui/select! (ui/robot) "#ilda-export-laser" ":p2")
        (ui/select! (ui/robot) "#ilda-export-format" "1")
        (ui/fill! (ui/robot) "#ilda-export-beats" "2")
        (ui/submit! (ui/robot) "#ilda-export-beats")
        (is (ui/wait-for! #(= {:projector :p2 :format 1 :beats 2.0} (select-keys (export-dialog) [:projector :format :beats]))))
        (is (ui/wait-for! #(= ["Indexed, 256 colours (format 1)"] (ui/texts "#ilda-export-format > .list-cell")))
            "format 1's palette has 256 entries"))
      (testing "Export… asks where, closes the dialog and writes the file"
        (ui/click! (ui/robot) "#ilda-export-save")
        (is (ui/wait-for! 30000 #(.exists written)))
        (is (ui/wait-for! #(= "Exported cell.ild." (get-in (state/get-raw-state) [:ui :notice :text]))))
        (is (= [{:title "Export an ILDA file" :mode :save :initial-directory (System/getProperty "user.home")
                 :initial-file-name "A1.ild" :extension-filters [{:description "ILDA files (.ild)" :extensions ["*.ild" "*.ILD"]}]}]
               @asked))
        (is (false? (:open? (export-dialog))))
        (let [{:keys [frames]} (ilda/index (Files/readAllBytes (.toPath written)))]
          (is (= 30 (count frames)) "2 beats at 120 BPM, 30 frames a second")
          (is (= #{1} (set (map :format frames))))))
      (finally
        (test-files/delete-tree! dir)))))

(def ^:private intro-show #uuid "00000000-0000-4000-8000-0000000011de")

(deftest export-from-a-show-row-menu-test
  (events/write-state! #(-> %
                            (assoc :projectors (select-keys rig-shows/rig-projectors [:p1]))
                            (assoc-in [:chains :shows intro-show] {:editor-type :timeline :tracks [] :items [] :name "Intro"})))
  (ui/click! (ui/robot) "#shows-tab")
  (ui/wait-for! #(some? (ui/query (str "#shows-row-" intro-show))))
  (ui/right-click-node! (ui/robot) (ui/query (str "#shows-row-" intro-show)))
  (ui/fire-context-menu-item! {:id (str "shows-row-" intro-show "-export-ild")})
  (ui/wait-for! #(ui/visible? "#ilda-export-dialog"))
  (ui/assert-text! "#ilda-export-title" "Export Intro as an ILDA file")
  (is (ui/wait-for! #(= {:key [:show intro-show] :projector :p1} (select-keys (export-dialog) [:key :projector])))
      "the dialog is on the show"))
