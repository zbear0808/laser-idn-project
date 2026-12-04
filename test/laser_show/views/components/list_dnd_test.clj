(ns laser-show.views.components.list-dnd-test
  "A list drop decides and dispatches from one read of app state, taken
   when the drop comes (reactivity plan 32): a row's self-drop check and
   the :list/perform-drop it dispatches use the same snapshot, and so does
   a drop on the list's background. Each test serves one snapshot per
   read, a different one each time. A list takes only its own drags, in
   the app's private format (dnd/drag-content), and a drop that moves
   nothing doesn't complete."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.views.components.list-dnd :as dnd])
  (:import [com.sun.javafx.scene.input DragboardHelper]
           [com.sun.javafx.tk TKClipboard]
           [javafx.scene.input ClipboardContent DragEvent TransferMode]
           [javafx.scene.layout Pane]
           [javafx.util Pair]))

(def ^:private component-id [:cue-chain 0 0])

(def ^:private address
  {:component-id component-id
   :items-path [:chains :cue-chains [0 0] :items]
   :on-change-event :chain/set-items
   :on-change-params {:domain :cue-chains :entity-key [0 0]}})

(defn- dragging [ids] {:list-ui {component-id {:dragging-ids ids}}})

(defn- e-drag-event
  "A drag event of type at node, its dragboard holding content (a
   ClipboardContent) and offering MOVE, from outside the app (no gesture
   source). FX thread only."
  [type node content]
  (let [store (atom (into {} content))
        db (DragboardHelper/createDragboard
            (reify TKClipboard
              (getContentTypes [_] (set (keys @store)))
              (putContent [_ pairs]
                (doseq [^Pair p pairs] (swap! store assoc (.getKey p) (.getValue p)))
                true)
              (getContent [_ fmt] (get @store fmt))
              (hasContent [_ fmt] (contains? @store fmt))
              (getTransferModes [_] #{TransferMode/MOVE})
              (setDragView [_ _])
              (setDragViewOffsetX [_ _])
              (setDragViewOffsetY [_ _])
              (getDragView [_] nil)
              (getDragViewOffsetX [_] 0.0)
              (getDragViewOffsetY [_] 0.0)))]
    (DragEvent. type db 5.0 5.0 5.0 5.0 TransferMode/MOVE nil node nil)))

(def ^:private e-text
  "Text dragged in from another app."
  (doto (ClipboardContent.) (.putString "a line from a text editor")))

(defn- drop-with-reads
  "Drop a drag of content on node, on the FX thread, while app state reads
   give snapshots, one per read (the last again once they run out). The
   :dragging-ids of each :list/perform-drop it dispatched, and whether it
   completed."
  [^Pane node content snapshots]
  (let [left (atom snapshots)
        dispatched (atom [])
        event (atom nil)]
    (with-redefs [state/get-raw-state (fn [] (let [[s & more] @left] (when more (reset! left more)) s))
                  events/dispatch! #(swap! dispatched conj %)]
      @(fx/on-fx-thread
        (let [e (e-drag-event DragEvent/DRAG_DROPPED node content)]
          (reset! event e)
          (.handle (.getOnDragDropped node) e))))
    {:drops (keep #(when (= :list/perform-drop (:event/type %)) (vec (:dragging-ids %))) @dispatched)
     :completed? (.isDropCompleted ^DragEvent @event)}))

(defn- e-over-accepted?
  "Whether node accepts a drag of content over it, on the FX thread, app
   state reading snapshot."
  [^Pane node content snapshot]
  (let [event (atom nil)]
    (with-redefs [state/get-raw-state (constantly snapshot)
                  events/dispatch! (fn [_])]
      @(fx/on-fx-thread
        (let [e (e-drag-event DragEvent/DRAG_OVER node content)]
          (reset! event e)
          (.handle (.getOnDragOver node) e))))
    (.isAccepted ^DragEvent @event)))

(deftest a-row-drop-reads-the-drag-once-test
  (let [target (random-uuid)
        dragged (random-uuid)
        row (doto (Pane.) (dnd/setup-drag-target! target false (constantly address)))]
    (testing "the drag as the drop read it: dispatched, even if app state changes after"
      (is (= {:drops [[dragged]] :completed? true}
             (drop-with-reads row (dnd/drag-content component-id dragged) [(dragging #{dragged}) (dragging #{target})]))))
    (testing "the row itself in the drag: no drop, whatever a later read says"
      (is (= {:drops [] :completed? false}
             (drop-with-reads row (dnd/drag-content component-id target) [(dragging #{target}) (dragging #{dragged})]))))))

(deftest a-background-drop-reads-the-drag-once-test
  (let [dragged (random-uuid)
        background (doto (Pane.) (dnd/setup-container-drop-target! (constantly address)))]
    (is (= {:drops [[dragged]] :completed? true}
           (drop-with-reads background (dnd/drag-content component-id dragged) [(dragging #{dragged}) (dragging #{(random-uuid)})])))))

(deftest a-text-drag-from-another-app-is-refused-test
  ;; Improvement review 01 #2: a row and the list's background accepted any
  ;; text with MOVE and completed its drop, which tells the other app its
  ;; text moved (it may delete it), while the list moved nothing, or the
  ;; items a list drag had left in its state
  (let [row (doto (Pane.) (dnd/setup-drag-target! (random-uuid) false (constantly address)))
        background (doto (Pane.) (dnd/setup-container-drop-target! (constantly address)))
        in-flight (dragging #{(random-uuid)})]
    (doseq [[what node] [["a row" row] ["the background" background]]]
      (testing what
        (is (false? (e-over-accepted? node e-text in-flight)) "not accepted over it")
        (is (= {:drops [] :completed? false} (drop-with-reads node e-text [in-flight]))
            "dropped on it anyway: nothing moves, and the drop says so")))
    (testing "a list drag that moves nothing doesn't complete either"
      (is (= {:drops [] :completed? false}
             (drop-with-reads background (dnd/drag-content component-id (random-uuid)) [(dragging nil)]))))))

(deftest a-drag-from-another-list-is-refused-test
  ;; Lane E's review fixes: a list's format tells a list drag from another
  ;; app's drag, not from another list's. One from another list was
  ;; accepted with MOVE and dropped nothing; with this list's :dragging-ids
  ;; left over (a DRAG_DONE that never came), it moved those
  (let [row (doto (Pane.) (dnd/setup-drag-target! (random-uuid) false (constantly address)))
        background (doto (Pane.) (dnd/setup-container-drop-target! (constantly address)))
        elsewhere (dnd/drag-content [:effect-chain 0 0] (random-uuid))
        left-over (dragging #{(random-uuid)})]
    (doseq [[what node] [["a row" row] ["the background" background]]]
      (testing what
        (is (false? (e-over-accepted? node elsewhere left-over)) "not accepted over it")
        (is (= {:drops [] :completed? false} (drop-with-reads node elsewhere [left-over]))
            "dropped on it anyway: the left-over items don't move")))
    (testing "a row of a selected group dragged in this list: the group goes, though the ids don't hold the row"
      ;; :list/start-drag drags a selected group for any row in it
      (let [group (random-uuid)]
        (is (= {:drops [[group]] :completed? true}
               (drop-with-reads row (dnd/drag-content component-id (random-uuid)) [(dragging #{group})])))))))
