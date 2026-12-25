(ns laser-show.views.components.visual-editors.timeline.browser
  "The timeline editor's left browser sidebar: search, categories (All, Presets,
   Effects, ILDA, Text, Grid), a draggable result list, an off-air preview of
   the selected item, and a draggable resize edge."
  (:require [cljfx.api :as fx]
            [laser-show.events.core :as events]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.model :as model]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.figure-view :as figure-view]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector])
  (:import [javafx.scene.input MouseEvent TransferMode]))

(def ^:private categories
  [{:id :all :label "All"}
   {:id :presets :label "Presets"}
   {:id :effects :label "Effects"}
   {:id :ilda :label "ILDA"}
   {:id :text :label "Text"}
   {:id :grid :label "Grid"}])

(defonce ^:private resize-drag (atom nil))

(defn- add-event
  [show-id insert-track-id target {:keys [kind id params]}]
  (let [{target-kind :kind entity :entity} target
        effect-target? (and (#{:clip :track} target-kind) (not (model/curve-track? entity)))]
    (case kind
      :preset (when insert-track-id
                (cond-> {:event/type :timeline/add-preset-to-track
                         :show-id show-id
                         :track-id insert-track-id
                         :item-id id}
                  (map? params) (assoc :params params)))
      :effect (cond-> {:event/type :timeline/add-effect-to-item
                       :show-id show-id
                       :item-id id}
                (= :clip target-kind) (assoc :target-item-id (:id entity))
                (and effect-target? (= :track target-kind)) (assoc :target-track-id (:id entity)))
      :grid (when insert-track-id
              {:event/type :timeline/add-preset-to-track
               :show-id show-id
               :track-id insert-track-id
               :item-id :square})
      nil)))

(defn- drag-payload
  [{:keys [kind id category params]}]
  (when (contains? #{:preset :effect} kind)
    (cond-> {:kind kind :id id :category category}
      (map? params) (assoc :params params))))

(defn- result-row
  [{:keys [show-id insert-track-id target item]}]
  (let [ev (add-event show-id insert-track-id target item)
        payload (drag-payload item)]
    {:fx/type :button
     :fx/key (str (name (:kind item)) "-" (or (:key item) (:id item)))
     :text (:name item)
     :max-width Double/MAX_VALUE
     :style-class ["button" "compact" "bank-item-btn" "tl-browser-item"]
     :focus-traversable true
     :disable (nil? ev)
     :on-action (fn [_]
                  (events/dispatch! {:event/type :timeline/browser-select :item (dissoc item :cue)})
                  (when ev (events/dispatch! ev)))
     :on-mouse-clicked (fn [_]
                         (events/dispatch! {:event/type :timeline/browser-select :item (dissoc item :cue)}))
     :on-drag-detected (fn [^MouseEvent e]
                         (when payload
                           (let [db (.startDragAndDrop ^javafx.scene.Node (.getSource e)
                                                        (into-array TransferMode [TransferMode/COPY]))]
                             (.setContent db (dd/drag-content :bank-item payload))
                             (.consume e))))}))

(defn- preview-box
  [selected]
  (when selected
    {:fx/type :v-box
     :spacing 4
     :padding {:top 6 :left 8 :right 8 :bottom 8}
     :children (filterv some?
                        [{:fx/type :label :style-class "section-title" :text "PREVIEW"}
                         {:fx/type :label :style-class "tl-field-value" :text (str (:name selected))}
                         (when (= :preset (:kind selected))
                           {:fx/type figure-view/figure
                            :preset-id (:id selected)
                            :params (or (:params selected) {})
                            :side 72})])}))

(defn browser
  "Props: :show-id :category :search :width :selected :cursor-label
   :insert-track-id :insert-track-name :target :swap-state."
  [{:keys [fx/context show-id category search width selected cursor-label
           insert-track-id insert-track-name target swap-state]}]
  (let [cat (or category :all)
        q (or search "")
        w (double (or width 280.0))
        items (fx/sub-ctx context timeline-subs/browser-items cat q)
        {:keys [kind entity]} target
        effect-target? (and (#{:clip :track} kind) (not (model/curve-track? entity)))]
    {:fx/type :h-box
     :id "timeline-browser"
     :style-class "tl-browser"
     :min-width w :pref-width w :max-width w
     :children
     [{:fx/type :v-box
       :h-box/hgrow :always
       :spacing 4
       :children
       (filterv some?
       [{:fx/type :v-box
         :spacing 4
         :padding {:top 6 :left 6 :right 6 :bottom 2}
         :children
         [{:fx/type :text-field
           :id "timeline-browser-search"
           :prompt-text "Search (⌘F)…"
           :text q
           :on-text-changed {:event/type :timeline/set-browser-search}}
          {:fx/type :label
           :id "timeline-drawer-hint"
           :style-class "hint"
           :wrap-text true
           :text (if insert-track-id
                   (str "Click: adds at " cursor-label " on " insert-track-name " · or drag into a lane")
                   "Add a track first")}
          {:fx/type :label
           :id "timeline-browser-effect-hint"
           :style-class "hint"
           :wrap-text true
           :text (if effect-target?
                   (str "Adds to " (inspector/target-name target) " · or drag onto a clip or track")
                   "Drag onto a clip, track or folder, or select one first")}]}
        {:fx/type :h-box
         :v-box/vgrow :always
         :children
         [{:fx/type :v-box
           :style-class "tl-browser-cats"
           :children (mapv (fn [{:keys [id label]}]
                             {:fx/type :button
                              :id (str "timeline-browser-cat-" (name id))
                              :text label
                              :max-width Double/MAX_VALUE
                              :style-class (cond-> ["button" "quiet" "tl-browser-cat"]
                                             (= id cat) (conj "tl-browser-cat-active"))
                              :on-action {:event/type :timeline/set-browser-category :category id}})
                           categories)}
          {:fx/type :scroll-pane
           :id "timeline-browser-results"
           :h-box/hgrow :always
           :fit-to-width true
           :style-class ["scroll-pane" "scroll-pane-base"]
           :content {:fx/type :v-box
                     :spacing 2
                     :padding 4
                     :children (if (seq items)
                                 (mapv (fn [item]
                                         (result-row {:show-id show-id
                                                      :insert-track-id insert-track-id
                                                      :target target
                                                      :item item}))
                                       items)
                                 [{:fx/type :label :style-class "hint" :text "No matches"}])}}]}
        (preview-box selected)])}
      {:fx/type :region
       :id "timeline-browser-resize"
       :style-class "tl-browser-resize"
       :cursor :e-resize
       :on-mouse-pressed (fn [^MouseEvent e]
                           (reset! resize-drag [(.getScreenX e) w]))
       :on-mouse-dragged (fn [^MouseEvent e]
                           (when-let [[x0 w0] @resize-drag]
                             (let [nw (Math/clamp (+ (double w0) (- (.getScreenX e) (double x0))) 200.0 520.0)]
                               (when swap-state (swap-state assoc :browser-w nw)))))
       :on-mouse-released (fn [^MouseEvent e]
                            (when-let [[x0 w0] @resize-drag]
                              (let [nw (Math/clamp (+ (double w0) (- (.getScreenX e) (double x0))) 200.0 520.0)]
                                (events/dispatch! {:event/type :timeline/set-browser-width :width nw})))
                            (reset! resize-drag nil))}]}))
