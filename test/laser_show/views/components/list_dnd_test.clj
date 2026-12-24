(ns laser-show.views.components.list-dnd-test
  "A list takes only its own drags, and a drop that moves nothing doesn't complete."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.list-dnd :as list-dnd])
  (:import [com.sun.javafx.scene.input DragboardHelper]
           [com.sun.javafx.tk TKClipboard]
           [javafx.scene.input ClipboardContent DragEvent TransferMode]
           [javafx.scene.layout Pane]
           [javafx.util Pair]))

(def ^:private component-id [:cue-chain 0 0])

(def ^:private address
  {:component-id component-id
   :items-path [:chains :cue-chains (tg/cid 0 0) :items]
   :on-change-event :chain/set-items
   :on-change-params {:domain :cue-chains :entity-key (tg/cid 0 0)}})

(defn- dragging [ids] {:list-ui {component-id {:dragging-ids ids}}})

(defn- e-drag-event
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
  (doto (ClipboardContent.) (.putString "a line from a text editor")))

(defn- drop-on
  [^Pane node content snapshot]
  (let [dispatched (atom [])
        event (atom nil)]
    (with-redefs [state/get-raw-state (constantly snapshot)
                  events/dispatch! #(swap! dispatched conj %)]
      @(fx/on-fx-thread
        (let [e (e-drag-event DragEvent/DRAG_DROPPED node content)]
          (reset! event e)
          (.handle (.getOnDragDropped node) e))))
    {:drops (keep #(when (= :list/perform-drop (:event/type %)) (vec (:dragging-ids %))) @dispatched)
     :completed? (.isDropCompleted ^DragEvent @event)}))

(defn- e-over-accepted?
  [^Pane node content snapshot]
  (let [event (atom nil)]
    (with-redefs [state/get-raw-state (constantly snapshot)
                  events/dispatch! (fn [_])]
      @(fx/on-fx-thread
        (let [e (e-drag-event DragEvent/DRAG_OVER node content)]
          (reset! event e)
          (.handle (.getOnDragOver node) e))))
    (.isAccepted ^DragEvent @event)))

(deftest a-row-dropped-on-itself-moves-nothing-test
  (let [target (random-uuid)
        row (doto (Pane.) (list-dnd/setup-drag-target! target false (constantly address)))]
    (is (= {:drops [] :completed? false}
           (drop-on row (list-dnd/drag-content component-id target) (dragging #{target}))))))

(deftest a-text-drag-from-another-app-is-refused-test
  (let [row (doto (Pane.) (list-dnd/setup-drag-target! (random-uuid) false (constantly address)))
        background (doto (Pane.) (list-dnd/setup-container-drop-target! (constantly address)))
        in-flight (dragging #{(random-uuid)})]
    (doseq [[what node] [["a row" row] ["the background" background]]]
      (testing what
        (is (false? (e-over-accepted? node e-text in-flight)) "not accepted over it")
        (is (= {:drops [] :completed? false} (drop-on node e-text in-flight))
            "dropped on it anyway: nothing moves, and the drop says so")))
    (testing "a list drag that moves nothing doesn't complete either"
      (is (= {:drops [] :completed? false}
             (drop-on background (list-dnd/drag-content component-id (random-uuid)) (dragging nil)))))))

(deftest a-drag-from-another-list-is-refused-test
  (let [row (doto (Pane.) (list-dnd/setup-drag-target! (random-uuid) false (constantly address)))
        background (doto (Pane.) (list-dnd/setup-container-drop-target! (constantly address)))
        elsewhere (list-dnd/drag-content [:effect-chain 0 0] (random-uuid))
        left-over (dragging #{(random-uuid)})]
    (doseq [[what node] [["a row" row] ["the background" background]]]
      (testing what
        (is (false? (e-over-accepted? node elsewhere left-over)) "not accepted over it")
        (is (= {:drops [] :completed? false} (drop-on node elsewhere left-over))
            "dropped on it anyway: the left-over items don't move")))
    (testing "a row of a selected group dragged in this list: the group goes, though the ids don't hold the row"
      (let [group (random-uuid)]
        (is (= {:drops [[group]] :completed? true}
               (drop-on row (list-dnd/drag-content component-id (random-uuid)) (dragging #{group}))))))))
