(ns laser-show.views.components.editor-preview
  "The timeline editor's preview: the main Preview's panes, drawing the editor's show
   alone (services.editor-picture), at most 30 times a second."
  (:require [laser-show.services.editor-picture :as editor-picture]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.measured :as measured]
            [laser-show.views.components.preview :as preview])
  (:import [javafx.scene Node]))

(def ^:private redraw-ms 33)

(defn- redraw-panes!
  [^Node grid snapshot {:keys [show-id panes]}]
  (let [stale? (preview/stale? snapshot)
        picture (if stale? {:stale? true} (editor-picture/picture snapshot show-id))]
    (doseq [{:keys [id] :as pane} panes]
      (preview/draw-pane! (.lookup grid (str "#" id)) picture pane))))

(defn- panes-grid
  [{:keys [fx/context show-id width height]}]
  (let [{:keys [cols rows side] :as layout} (preview/pane-layout context width height)
        panes (mapv #(assoc (preview/pane context %) :id (str "editor-preview-canvas-" %) :width side :height side)
                    (range (* (long cols) (long rows))))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-panes!
     :every-ms redraw-ms
     :desc (assoc (preview/pane-grid layout
                                     (fn [i]
                                       (let [{:keys [id target-name color]} (nth panes i)]
                                         (preview/framed-pane layout color
                                                              {:fx/type preview/pane-label :text target-name :color color}
                                                              {:fx/type :canvas :id id :width side :height side}))))
                  :user-data {:show-id show-id :panes panes})}))

(defn editor-preview
  "The panes of show :show-id, as big as fit; the zones they show are picked in the main window's."
  [{:keys [show-id]}]
  {:fx/type measured/measured
   :desc {:fx/type panes-grid :show-id show-id}})
