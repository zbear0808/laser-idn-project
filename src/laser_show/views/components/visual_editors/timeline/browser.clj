(ns laser-show.views.components.visual-editors.timeline.browser
  "The timeline editor's left browser sidebar: search, categories (All, Presets,
   Effects, ILDA, Text, Grid), a draggable result list. A click or the arrows select an
   item, a double-click or Enter adds it; its buttons
   play it on screen or on the lasers (audition-view), Shift+Enter on screen, and Esc stops."
  (:require [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [laser-show.common.text :as phrases]
            [laser-show.events.core :as events]
            [laser-show.services.audition :as audition]
            [laser-show.subs :as subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.audition-view :as audition-view]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector]
            [laser-show.views.keys :as keys])
  (:import [javafx.application Platform]
           [javafx.event ActionEvent]
           [javafx.scene.control TextField]
           [javafx.scene.input KeyCode KeyEvent MouseButton MouseEvent TransferMode]))

(def ^:private categories
  [{:id :all :label "All"}
   {:id :presets :label "Presets"}
   {:id :effects :label "Effects"}
   {:id :ilda :label "ILDA"}
   {:id :text :label "Text"}
   {:id :grid :label "Grid"}])

(defn- effect-goes
  [cue {:keys [kind entity ids] :as target}]
  (case kind
    :clip {:to {:target-item-ids #{(:id entity)}} :name (inspector/target-name target)}
    :track {:to {:target-track-id (:id entity)} :name (inspector/target-name target)}
    :clips (when-let [ids (not-empty (region/clips-to-edit cue nil ids nil takes/takes-effects?))]
             {:to {:target-item-ids ids} :name (phrases/count-text (count ids) "clip" "clips")})
    nil))

(defn- add-event
  [show-id insert-track-id effect-to {:keys [kind id params]}]
  (case kind
    :preset (when insert-track-id
              (cond-> {:event/type :timeline/add-preset-to-track
                       :show-id show-id
                       :track-id insert-track-id
                       :item-id id}
                (map? params) (assoc :params params)))
    :effect (when effect-to
              (assoc effect-to :event/type :timeline/add-effect-to-item :show-id show-id :item-id id))
    :grid (when insert-track-id
            {:event/type :timeline/add-grid-cue-to-track
             :show-id show-id
             :track-id insert-track-id
             :item-id id})
    nil))

(defn- drag-payload
  [{:keys [kind id category params]}]
  (when (contains? #{:preset :effect :grid} kind)
    (cond-> {:kind kind :id id :category category}
      (map? params) (assoc :params params))))

(defn- item-dom-id
  [item]
  (let [id (or (:key item) (:id item))]
    (str "timeline-browser-item-" (name (:kind item)) "-" (if (keyword? id) (name id) id))))

(defn- on-row-key
  [item add! busy?]
  (fn [^KeyEvent e]
    (let [node (.getSource e)
          code (.getCode e)]
      (when (cond
              (= KeyCode/UP code) (do (audition-view/move-focus! node ".tl-browser-item" -1) true)
              (= KeyCode/DOWN code) (do (audition-view/move-focus! node ".tl-browser-item" 1) true)
              (and (= KeyCode/ENTER code) (.isShiftDown e)) (do (events/dispatch! {:event/type :browser/play :item item}) true)
              (= KeyCode/ENTER code) (do (add!) true)
              (and (= KeyCode/ESCAPE code) busy?) (do (events/dispatch! {:event/type :browser/stop}) true))
        (.consume e)))))

(defn- result-row
  [{:keys [show-id insert-track-id effect-to item selected-id playing-key live-key outputting?]}]
  (let [ev (add-event show-id insert-track-id effect-to item)
        add! #(when ev (events/dispatch! ev))
        payload (drag-payload item)
        row-id (item-dom-id item)
        selected? (= row-id selected-id)
        audition-item (audition/library-item item)
        k (audition/item-key audition-item)]
    {:fx/type :h-box
     :alignment :center-left
     :children [{:fx/type :button
                 :id row-id
                 :h-box/hgrow :always
                 :text (:name item)
                 :graphic {:fx/type audition-view/thumbnail :item audition-item}
                 :max-width Double/MAX_VALUE
                 :style-class (cond-> ["button" "compact" "bank-item-btn" "tl-browser-item"]
                                selected? (conj "tl-browser-item-selected"))
                 :focus-traversable true
                 :on-action {:event/type :timeline/browser-select :item (dissoc item :cue)}
                 :on-mouse-clicked (fn [^MouseEvent e]
                                     (when (and (= MouseButton/PRIMARY (.getButton e)) (= 2 (.getClickCount e)))
                                       (add!)))
                 :on-key-pressed (on-row-key audition-item add! (boolean (or playing-key live-key)))
                 :on-drag-detected (fn [^MouseEvent e]
                                     (when payload
                                       (dd/start-drag! (.getSource e) :bank-item payload [TransferMode/COPY])
                                       (.consume e)))
                 :on-drag-done (fn [^javafx.scene.input.DragEvent e]
                                 (dd/end-drag! (.getSource e)))}
                {:fx/type audition-view/play-buttons
                 :item audition-item
                 :playing? (= playing-key k)
                 :live? (= live-key k)
                 :outputting? outputting?}]}))

(defn- apply-search-focus!
  [^TextField field token]
  (when (pos? (long (or token 0)))
    (Platform/runLater #(.requestFocus field))))

(def ^:private ext-search-focus
  (fx/make-ext-with-props
   {:focus-token (prop/make (mutator/setter apply-search-focus!) lifecycle/scalar)}))

(defn browser
  "Props: :show-id :category :search :search-focus-n :selected :cursor-label
   :insert-track-id :insert-track-name :target."
  [{:keys [fx/context show-id category search search-focus-n selected
           cursor-label insert-track-id insert-track-name target]}]
  (let [cat (if (some? category) category :all)
        q (if (string? search) search "")
        items (fx/sub-ctx context timeline-subs/browser-items cat q)
        selected-id (when selected (item-dom-id selected))
        {:keys [playing live]} (fx/sub-ctx context subs/browser)
        live-key (fx/sub-ctx context subs/browser-live-key)
        outputting? (true? (fx/sub-val context get-in [:backend :streaming :running?]))
        {effect-to :to effect-name :name} (effect-goes (fx/sub-ctx context subs/show-cue show-id) target)]
    {:fx/type :v-box
     :id "timeline-browser"
     :style-class "tl-browser"
     :spacing 4
     :children
     (filterv some?
               [{:fx/type :v-box
                 :spacing 4
                 :padding {:top 6 :left 6 :right 6 :bottom 2}
                 :children
                 [{:fx/type ext-search-focus
                   :props {:focus-token search-focus-n}
                   :desc {:fx/type :text-field
                          :id "timeline-browser-search"
                          :prompt-text (str "Search (" (shortcuts/shortcut-text :f) ")…")
                          :text q
                          :on-action (fn [^ActionEvent e] (keys/go-home! (.getSource e)))
                          :on-key-pressed (fn [^KeyEvent e]
                                            (when (= KeyCode/ESCAPE (.getCode e))
                                              (.consume e)
                                              (keys/go-home! (.getSource e))))
                          :on-text-changed {:event/type :timeline/set-browser-search}}}
                  {:fx/type :label
                   :id "timeline-drawer-hint"
                   :style-class "hint"
                   :wrap-text true
                   :text (if insert-track-id
                           (str "Double-click: adds at " cursor-label " on " insert-track-name " · or drag into a lane")
                           "Add a track first")}
                  {:fx/type :label
                   :id "timeline-browser-effect-hint"
                   :style-class "hint"
                   :wrap-text true
                   :text (if effect-to
                           (str "Adds to " effect-name " · or drag onto a clip or track")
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
                             :children (cond-> []
                                         (and (= cat :ilda) (some? insert-track-id))
                                         (conj {:fx/type :button
                                                :id "ilda-import"
                                                :text "Import ILDA or SVG…"
                                                :style-class ["button" "compact" "bank-item-btn"]
                                                :on-action {:event/type :ilda/import
                                                            :then {:event/type :timeline/add-preset-to-track
                                                                   :show-id show-id
                                                                   :track-id insert-track-id}}})
                                         (seq items)
                                         (into (mapv (fn [item]
                                                       {:fx/type result-row
                                                        :fx/key (item-dom-id item)
                                                        :show-id show-id
                                                        :insert-track-id insert-track-id
                                                        :effect-to effect-to
                                                        :item item
                                                        :selected-id selected-id
                                                        :playing-key (:key playing)
                                                        :live-key live-key
                                                        :outputting? outputting?})
                                                     items))
                                         (empty? items)
                                         (conj {:fx/type :label :style-class "hint" :text "No matches"}))}}]}
                (when (or playing live-key)
                  {:fx/type audition-view/player-pane
                   :id "timeline-browser-player"
                   :playing playing
                   :live-name (when live-key (:name live))})])}))
