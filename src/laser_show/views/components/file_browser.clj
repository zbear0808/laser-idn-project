(ns laser-show.views.components.file-browser
  "The file browser left of the cue and effects grids (plans/2026-12-13-cue-browser/00-plan.md
   P3): This Project, the show's folder, and Places, the folders pinned, as trees of folders,
   cue and effect files, ILDA files and shows (tree-rows); Examples, the shipped examples' cues
   and effects. A cue or an .ild drags onto a cue cell, an effect file onto an effects cell, a
   cell onto a folder on disk is saved there; a folder opens on a click, a show on a double-click."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.state.examples :as examples]
            [laser-show.subs :as subs]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [java.io File]
           [javafx.scene.input DragEvent MouseButton MouseEvent TransferMode]))

(def ^:private width 230)

(def ^:private indent 14)

(defn- folder-name [path]
  (.getName (File. ^String path)))

(defn tree-rows
  "The browser's rows, top to bottom, from roots [{:path :label :id}] (a nil :path: a
   root with no folder yet), the expanded folders and their listings ({path {:entries}
   or {:error}}): each {:kind :path :name :depth}, :kind as list-folder's or :note."
  [roots expanded listings]
  (letfn [(below [path depth]
            (when (contains? expanded path)
              (let [{:keys [entries error]} (get listings path)]
                (cond
                  (string? error) [{:kind :note :name error :depth depth}]
                  (nil? entries) [{:kind :note :name "Reading…" :depth depth}]
                  (empty? entries) [{:kind :note :name "Empty" :depth depth}]
                  :else (mapcat (fn [{:keys [kind path] :as entry}]
                                  (cons (assoc entry :depth depth :expanded? (contains? expanded path))
                                        (when (= :folder kind) (below path (inc depth)))))
                                entries)))))]
    (vec (mapcat (fn [{:keys [path label id]}]
                   (cons {:kind (if path :folder :note) :path path :name label :depth 0 :id id
                          :root? true :expanded? (contains? expanded path)}
                         (when path (below path 1))))
                 roots))))

(defn- glyph [{:keys [kind expanded?]}]
  (case kind
    :folder (if expanded? "▾" "▸")
    (:cue :example-cue) "◆"
    (:effect :example-effect) "✦"
    :ilda "∿"
    :svg "✎"
    :show "▣"
    ""))

(def ^:private drag-type-of
  {:cue dd/file-drag-type :ilda dd/file-drag-type :svg dd/file-drag-type :example-cue dd/file-drag-type
   :effect dd/effect-file-drag-type :example-effect dd/effect-file-drag-type})

(defn- on-clicked [{:keys [kind path]}]
  (fn [^MouseEvent e]
    (when (= MouseButton/PRIMARY (.getButton e))
      (cond
        (= :folder kind) (events/dispatch! {:event/type :browser/open :path path :kind :folder})
        (and (= :show kind) (= 2 (.getClickCount e))) (events/dispatch! {:event/type :browser/open :path path :kind :show})))))

(defn- drag-out [{:keys [kind path cell]}]
  (fn [^MouseEvent e]
    (dd/start-drag! (.getSource e) (drag-type-of kind)
                    (cond-> {:path path :kind kind} (#{:example-cue :example-effect} kind) (assoc :example-cell cell))
                    [TransferMode/COPY])
    (.consume e)))

(def ^:private saved-by
  {:grid-cell :grid/save-cue-file :effects-cell :effects/save-file})

(defn- cell-drag-over [^DragEvent e]
  (when (some #(dd/has-payload? (.getDragboard e) %) (keys saved-by))
    (.acceptTransferModes e (into-array TransferMode [TransferMode/MOVE])))
  (.consume e))

(defn- drop-cell-into [folder]
  (fn [^DragEvent e]
    (if-let [[drag-type {:keys [col row]}] (some (fn [t] (some->> (dd/read-payload e t dd/cell-coords?) (vector t))) (keys saved-by))]
      (do (events/dispatch! {:event/type (saved-by drag-type) :col col :row row :folder folder})
          (.setDropCompleted e true))
      (.setDropCompleted e false))
    (.consume e)))

(defn- row-view
  [{:keys [row]}]
  (let [{:keys [kind path name depth id root?]} row
        draggable? (contains? drag-type-of kind)
        folder? (and (= :folder kind) (not (examples/browser-path? path)))]
    (cond-> {:fx/type :h-box
             :style-class ["browser-row" (str "browser-" (clojure.core/name kind))]
             :alignment :center-left
             :spacing 6
             :padding {:left (+ 6 (* indent depth)) :right 6 :top 3 :bottom 3}
             :user-data path
             :on-mouse-clicked (on-clicked row)
             :children [{:fx/type :label
                         :min-width 12
                         :text (glyph row)
                         :style (str "-fx-text-fill: " (css/text-muted) ";")}
                        {:fx/type :label
                         :style-class ["browser-name"]
                         :text name
                         :style (str "-fx-text-fill: "
                                     (if (= :note kind) (css/text-muted) (css/text-primary))
                                     "; -fx-font-size: 12;"
                                     (when root? " -fx-font-weight: bold;"))}]}
      id (assoc :id id)
      draggable? (assoc :on-drag-detected (drag-out row)
                        :on-drag-done (dd/make-drag-done-handler))
      folder? (assoc :on-drag-over cell-drag-over
                     :on-drag-dropped (drop-cell-into path)))))

(defn- place-menu [path i]
  {:fx/type :context-menu
   :items [{:fx/type :menu-item
            :id (str "browser-unpin-" i)
            :text "Unpin"
            :on-action {:event/type :browser/unpin :path path}}
           {:fx/type :menu-item
            :id (str "browser-show-in-folder-" i)
            :text "Show in File Manager"
            :on-action {:event/type :browser/show-in-folder :path path}}]})

(defn- header-button [id icon tooltip event]
  {:fx/type :button
   :id id
   :graphic {:fx/type fa/icon :name icon :size 11}
   :focus-traversable false
   :tooltip {:fx/type :tooltip :text tooltip}
   :on-action event})

(defn- section-label [text]
  {:fx/type :label
   :text text
   :padding {:left 6 :top 8 :bottom 2}
   :style (str "-fx-text-fill: " (css/text-secondary) "; -fx-font-size: 10; -fx-font-weight: bold;")})

(defn- rows-of [rows]
  (mapv (fn [row] {:fx/type row-view :fx/key [(:path row) (:cell row) (:name row) (:depth row)] :row row}) rows))

(defn file-browser
  "The browser's panel: its header, This Project's tree, Places' trees and Examples'."
  [{:keys [fx/context]}]
  (let [{:keys [expanded listings]} (fx/sub-ctx context subs/browser)
        project (fx/sub-ctx context subs/project-folder)
        places (fx/sub-ctx context subs/pinned-folders)
        project-rows (tree-rows [{:path project :id "browser-project"
                                  :label (if project (str "This Project · " (folder-name project)) "This Project: save the show to give it a folder")}]
                                expanded listings)
        place-rows (map-indexed (fn [i path]
                                  {:i i :path path
                                   :rows (tree-rows [{:path path :label (folder-name path) :id (str "browser-place-" i)}]
                                                    expanded listings)})
                                places)
        example-rows (tree-rows (mapv (fn [{:keys [id name]}]
                                        {:path (examples/folder id) :label name :id (str "browser-example-" (clojure.core/name id))})
                                      examples/examples)
                                expanded listings)
        effect-rows (tree-rows (mapv (fn [{:keys [id name]}]
                                       {:path (examples/effect-folder id) :label name :id (str "browser-effects-" (clojure.core/name id))})
                                     (examples/effect-banks))
                               expanded listings)]
    {:fx/type :v-box
     :id "browser"
     :min-width width
     :pref-width width
     :max-width width
     :style (str "-fx-background-color: " (css/bg-surface) "; -fx-border-color: " (css/border-default) "; -fx-border-width: 0 1 0 0;")
     :children [{:fx/type :h-box
                 :alignment :center-left
                 :spacing 4
                 :padding 6
                 :children [{:fx/type :label
                             :text "Browser"
                             :h-box/hgrow :always
                             :max-width Double/MAX_VALUE
                             :style (str "-fx-text-fill: " (css/text-primary) "; -fx-font-weight: bold;")}
                            (header-button "browser-refresh" :rotate-right "List the open folders again" {:event/type :browser/refresh})
                            (header-button "browser-pin" :plus "Pin a folder to Places" {:event/type :browser/pin})]}
                {:fx/type :scroll-pane
                 :v-box/vgrow :always
                 :fit-to-width true
                 :hbar-policy :never
                 :style-class ["scroll-pane-base"]
                 :content {:fx/type :v-box
                           :children (-> (rows-of project-rows)
                                         (conj (section-label "PLACES"))
                                         (cond-> (empty? places)
                                           (conj {:fx/type :label
                                                  :id "browser-no-places"
                                                  :wrap-text true
                                                  :padding {:left 6 :right 6}
                                                  :text "Pin a folder with + to reach its cues and effects from any show."
                                                  :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: 11;")}))
                                         (into (mapcat (fn [{:keys [i path rows]}]
                                                         (let [[root & more] (rows-of rows)]
                                                           (cons {:fx/type :label
                                                                  :fx/key [:place path]
                                                                  :content-display :graphic-only
                                                                  :padding 0
                                                                  :max-width Double/MAX_VALUE
                                                                  :context-menu (place-menu path i)
                                                                  :graphic (dissoc root :fx/key)}
                                                                 more)))
                                               place-rows))
                                         (conj (section-label "EXAMPLES"))
                                         (into (rows-of example-rows))
                                         (conj (section-label "EXAMPLE EFFECTS"))
                                         (into (rows-of effect-rows)))}}]}))

(defn toggle-button
  "The grid headers' button that shows or hides the browser, on both grids at once."
  [{:keys [fx/context]}]
  (let [open? (fx/sub-ctx context subs/browser-open?)]
    {:fx/type :toggle-button
     :id "browser-toggle"
     :text "Browser"
     :focus-traversable false
     :selected (boolean open?)
     :on-action {:event/type :browser/toggle}}))
