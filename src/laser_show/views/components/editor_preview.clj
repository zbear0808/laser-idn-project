(ns laser-show.views.components.editor-preview
  "The timeline editor's preview: the main Preview's panes, drawing the editor's show
   alone (services.editor-picture), playing or stopped, at most 30 times a second."
  (:require [clojure.tools.logging :as log]
            [laser-show.services.editor-picture :as editor-picture]
            [laser-show.state.core :as state]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.measured :as measured]
            [laser-show.views.components.preview :as preview]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar])
  (:import [javafx.scene Node]))

(def ^:private redraw-ms 33)

(def ^:private caption-height 18)

(defn- caption
  [{:keys [stale? live? paused? beat]}]
  (cond
    stale? ""
    paused? "Paused"
    live? "Playing"
    :else (str (toolbar/bar-beat-sub beat) " · not sent")))

(defn- draw-or-say!
  [canvas picture pane]
  (try
    (preview/draw-pane! canvas picture pane)
    nil
    (catch Throwable t
      (preview/draw-pane! canvas {:message editor-picture/cannot-draw} pane)
      t)))

(defn- log-first!
  [^Node box failure]
  (let [props (.getProperties box)]
    (cond
      (nil? failure) (.remove props ::failed?)
      (nil? (.putIfAbsent props ::failed? true)) (log/warn failure "The editor's preview can't draw"))))

(defn- redraw-panes!
  [^Node box snapshot {:keys [show-id panes]}]
  (let [props (.getProperties box)
        picture (editor-picture/picture (state/get-raw-state) snapshot show-id (.get props ::picture))
        shown (if (and (:live? picture) (preview/stale? snapshot)) {:stale? true} picture)]
    (.put props ::picture picture)
    (clock-view/set-text! (.lookup box "#editor-preview-caption") (caption shown))
    (->> panes
         (mapv (fn [{:keys [id] :as pane}] (draw-or-say! (.lookup box (str "#" id)) shown pane)))
         (into [(:error shown)])
         (some identity)
         (log-first! box))))

(defn- panes-grid
  [{:keys [fx/context show-id width height]}]
  (let [{:keys [cols rows side] :as layout} (preview/pane-layout context width (when height (- (double height) (double caption-height))))
        panes (mapv #(assoc (preview/pane context %) :id (str "editor-preview-canvas-" %) :width side :height side)
                    (range (* (long cols) (long rows))))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-panes!
     :every-ms redraw-ms
     :desc {:fx/type :v-box
            :min-width 0
            :min-height 0
            :alignment :top-center
            :user-data {:show-id show-id :panes panes}
            :children [(preview/pane-grid layout
                                          (fn [i]
                                            (let [{:keys [id target-name color]} (nth panes i)]
                                              (preview/framed-pane layout color
                                                                   {:fx/type preview/pane-label :text target-name :color color}
                                                                   {:fx/type :canvas :id id :width side :height side}))))
                       {:fx/type :label
                        :id "editor-preview-caption"
                        :min-height caption-height
                        :max-height caption-height
                        :style-class ["label" "text-small" "hint"]}]}}))

(defn editor-preview
  "The panes of show :show-id, as big as fit, over what they show: that it plays, or the
   moment it stands at, sent nowhere. The zones they show are picked in the main window's."
  [{:keys [show-id]}]
  {:fx/type measured/measured
   :desc {:fx/type panes-grid :show-id show-id}})
