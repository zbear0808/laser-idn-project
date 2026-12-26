(ns ^:os-specific laser-show.ui-test.export-test
  "Export with an add-on's exporter from a cue's, a show's or an effects cell's menu:
   its own item, its settings in the dialog, and the file where the chooser says (the
   events are events.export-handlers-test's, the bytes services.export-test's)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.output.exporter :as exporter]
            [laser-show.state.core :as state]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.io File]
           [javafx.scene Node]
           [javafx.scene.control Control]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private points
  {:id :acme/points :name "Points" :extension "txt" :kinds #{:cue :show :page :effects}
   :fields [{:key :size :label "Size" :type :int :min 1 :max 9 :default 3}]
   :export! (fn [{:keys [kind config frame-count]} write!]
              (write! (.getBytes (str (name kind) " " (:size config) " " frame-count))) nil)})

(def ^:private intro #uuid "00000000-0000-4000-8000-0000000011df")

(defn- dialog [] (get-in (state/get-raw-state) [:ui :dialogs :export]))

(defn- with-exporter! []
  (events/write-state! assoc-in [:backend :output :exporters] {:acme/points (dissoc points :export!)}))

(defn- cell-menu [selector]
  (.getParent ^Node (ui/first-node selector)))

(defn- export-with! [menu kind item-kind]
  (let [submenu #(ui/menu-item (menu) {:id (str "export-" kind "-menu")})]
    (ui/wait-for! #(some? (submenu)))
    (is (some? (ui/fire-menu-item! (submenu) {:id (str "export-" item-kind "-acme-points")})))))

(defn- row-menu []
  (ui/on-fx-thread #(.getContextMenu ^Control (ui/query (str "#shows-row-" intro)))))

(deftest no-exporter-no-menu-test
  (is (some? (ui/menu-item (cell-menu "#grid-cell-0-0") {:id "export-ild-menu-item"})))
  (is (nil? (ui/menu-item (cell-menu "#grid-cell-0-0") {:id "export-cue-menu"}))))

(deftest export-a-cue-test
  (let [dir (test-files/temp-dir! "export-ui")
        written (File. dir "cell.txt")]
    (try
      (exporter/register! points)
      (with-redefs [events/effects (merge events/effects
                                          {:fx/show-file-chooser (fn [opts dispatch]
                                                                   (dispatch (assoc (:on-result opts) :file-path (str (File. dir "cell")))))})]
        (app/start-test!))
      (ui/sync-fx!)
      (events/write-state! assoc-in [:timing :bpm] 120.0)
      (with-exporter!)
      (export-with! #(cell-menu "#grid-cell-0-0") "cue" "cue")
      (ui/wait-for! #(ui/visible? "#export-dialog"))
      (is (ui/wait-for! #(str/ends-with? (first (ui/texts "#export-title")) ": Points")))
      (testing "the beats, the frame rate and the exporter's own setting"
        (doseq [[id text] [["#export-beats" "2"] ["#export-fps" "10"] ["#driver-field-size" "7"]]]
          (ui/fill! (ui/robot) id text)
          (ui/submit! (ui/robot) id))
        (is (ui/wait-for! #(= [2.0 10.0 "7"] [(:beats (dialog)) (:fps (dialog)) (get-in (dialog) [:inputs :size])]))))
      (ui/click! (ui/robot) "#export-save")
      (is (ui/wait-for! 30000 #(.exists written)))
      (is (= "cue 7 10" (slurp written)))
      (is (ui/wait-for! #(= "Exported cell.txt." (get-in (state/get-raw-state) [:ui :notice :text]))))
      (is (false? (:open? (dialog))))
      (finally
        (exporter/unregister! :acme/points)
        (test-files/delete-tree! dir)))))

(deftest the-other-menus-open-it-too-test
  (with-exporter!)
  (testing "every cue, from a cue's menu"
    (export-with! #(cell-menu "#grid-cell-0-0") "cue" "page")
    (is (ui/wait-for! #(= [true :page] [(:open? (dialog)) (:kind (dialog))])))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :export}))
  (testing "a show's row"
    (events/write-state! assoc-in [:chains :shows intro] {:editor-type :timeline :tracks [] :items [] :name "Intro" :timeline/length 8.0})
    (ui/click! (ui/robot) "#shows-tab")
    (ui/wait-for! #(some? (ui/query (str "#shows-row-" intro))))
    (export-with! row-menu "show" "show")
    (is (ui/wait-for! #(= [:show 8.0] [(:kind (dialog)) (:beats (dialog))])))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :export}))
  (testing "an effects cell"
    (events/write-state! tg/with-fx [0 0] {:name "Turn" :active? false
                                           :items [{:type :effect :id #uuid "00000000-0000-0000-0000-0000000000e9"
                                                    :effect-id :rotation :enabled? true :params {:angle 45.0}}]})
    (events/dispatch! {:event/type :ui/set-active-tab :tab-id :effects})
    (ui/wait-for! #(some? (ui/first-node "#effects-cell-0-0")))
    (export-with! #(cell-menu "#effects-cell-0-0") "effects" "effects")
    (is (ui/wait-for! #(= [:effects "Turn"] [(:kind (dialog)) (:title (dialog))])))))
