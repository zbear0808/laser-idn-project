(ns laser-show.ui-test.timeline-midi-import-test
  "A .mid file from the toolbar's menu into the timeline editor, and its
   notes made clips by a drop, the inspector and the clip menu."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.midi-sequence :as midi-sequence]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [java.io File]
           [javafx.scene.control Button MenuButton]
           [javafx.scene.input MouseButton]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private midi-show-id #uuid "00000000-0000-0000-0000-0000000000d1")

(defn- midi-show [] (get-in (state/get-raw-state) (shows/show-path midi-show-id)))

(defn- midi-items [] (:items (midi-show)))

(defn- kinds [] (mapv #(or (:preset-id %) (:type %)) (midi-items)))

(defn- note-row-y
  []
  (let [rows (layout/rows (:tracks (midi-show)) (midi-items))
        row (first (filter #(= :track (:kind %)) rows))]
    (+ (double (layout/row-y {:scroll-y 0.0} row)) (/ (double (:h row)) 2.0))))

(defn- select-midi-items! [ids]
  (events/dispatch! {:event/type :timeline/select-items :show-id midi-show-id :ids ids :mode :replace}))

(defn- start-with-file! [^File file]
  (with-redefs [events/effects (assoc events/effects :fx/show-file-chooser
                                      (fn [opts dispatch]
                                        (dispatch (assoc (:on-result opts) :file-path (.getPath file)))))]
    (app/start-test!))
  (ui/sync-fx!))

(deftest import-then-convert-notes-test
  (test-files/with-temp-dir "midi-ui"
    (fn [^File dir]
      (start-with-file!
       (midi-sequence/write-midi!
        (midi-sequence/midi-sequence
         [[[:name "Kick"]
           [:on 0 9 36 100] [:off 960 9 36] [:on 1920 9 36 100] [:off 2880 9 36]
           [:on 3840 9 36 100] [:off 4800 9 36]]])
        (File. dir "song.mid")))
      (show-editor/open-show! midi-show-id {:editor-type :timeline :items [] :tracks []})
      (is (some? (ui/fire-menu-item! ^MenuButton (ui/query "#timeline-add-menu") {:id "timeline-import-midi"})))
      (is (ui/wait-for! #(= [:note :note :note] (kinds))))
      (is (= "Import MIDI Notes" (history/undo-label (:history (state/get-raw-state)))))
      (let [[a b c] (mapv :id (midi-items))]
        (testing "a preset dropped on a note makes it a clip there"
          (let [canvas (ui/query "#timeline-canvas")
                square (dd/drag-content :bank-item {:kind :preset :id :square :category :geometric})]
            (is (:completed? (ui/fire-drop! canvas square 50 (note-row-y))))
            (is (ui/wait-for! #(= [:square :note :note] (kinds))))
            (is (= [a 0.0 2.0] ((juxt :id :timeline/start :timeline/duration) (first (midi-items)))))
            (testing "and another dropped on the clip replaces it"
              (is (:completed? (ui/fire-drop! canvas (dd/drag-content :bank-item {:kind :preset :id :triangle :category :geometric})
                                              50 (note-row-y))))
              (is (ui/wait-for! #(= [:triangle :note :note] (kinds))))
              (is (= [a 0.0 2.0] ((juxt :id :timeline/start :timeline/duration) (first (midi-items)))))
              (is (= "Replace Clip" (history/undo-label (:history (state/get-raw-state)))))
              (events/dispatch! {:event/type :edit/undo})
              (is (ui/wait-for! #(= [:square :note :note] (kinds)))))))
        (testing "the inspector converts to the browser's selection"
          (select-midi-items! [b])
          (ui/assert-text! "#timeline-note-text" "C2 · Ch 10 · Vel 100")
          (events/dispatch! {:event/type :timeline/browser-select :item {:kind :preset :id :circle :name "Circle"}})
          (ui/assert-text! "#timeline-convert-notes" "Convert 1 Note to Circle")
          (ui/on-fx-thread #(.fire ^Button (ui/query "#timeline-convert-notes")))
          (is (ui/wait-for! #(= [:square :circle :note] (kinds)))))
        (testing "the clip menu has a submenu of presets"
          (select-midi-items! [c])
          (show-editor/fire-at-canvas! 450 (note-row-y) MouseButton/SECONDARY false [:press :menu :release])
          (is (ui/wait-for! #(some? (ui/showing-context-menu "timeline-clip-menu"))))
          (let [menu (ui/showing-context-menu "timeline-clip-menu")]
            (is (some? (ui/fire-menu-item! (ui/menu-item menu {:id "timeline-note-convert-to"})
                                           {:id "timeline-note-convert-square"})))
            (ui/on-fx-thread #(.hide menu)))
          (is (ui/wait-for! #(= [:square :circle :square] (kinds)))))
        (testing "each is one undo step"
          (dotimes [_ 3] (events/dispatch! {:event/type :edit/undo}))
          (is (ui/wait-for! #(= [:note :note :note] (kinds))))
          (events/dispatch! {:event/type :edit/undo})
          (is (ui/wait-for! #(empty? (midi-items)))))))))
