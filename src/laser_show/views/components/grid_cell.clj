(ns laser-show.views.components.grid-cell
  "The grid cells: generic-grid-cell holds the drag and drop, grid-cell and effects-cell
   wrap it. Each state is a CSS class (grid-cell-empty, -content, -active, -held: a cue
   Stop holds, Play resumes), never inline."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.events.core :as events]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.zone-pattern-editor :as zone-pattern-editor]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [javafx.scene.input DragEvent MouseEvent MouseButton TransferMode]))

(defn- build-style-classes
  [cell-type {:keys [active? held? has-content? selected? learning? has-trigger?]}]
  (cond-> ["grid-cell" (str "grid-cell-" (name cell-type))]
    selected? (conj "grid-cell-selected")
    active? (conj "grid-cell-active")
    held? (conj "grid-cell-held")
    has-content? (conj "grid-cell-content")
    (not has-content?) (conj "grid-cell-empty")
    has-trigger? (conj "grid-cell-has-trigger")
    learning? (conj "grid-cell-learning")))

(defn- effect-text
  [effect-id]
  (-> effect-id clojure.core/name (str/replace "-" " ")))

(defn effects-label
  "Display text for an effects cell, as a cue cell's: the custom name if set,
   otherwise the first effect, plus \"+n\" for the others; \"Groups only\"
   for a cell that holds groups and no effect."
  [{:keys [name first-effect-id effect-count has-content?]}]
  (cond
    (seq name) name
    (nil? first-effect-id) (if has-content? "Groups only" "")
    (= effect-count 1) (effect-text first-effect-id)
    :else (str (effect-text first-effect-id) " +" (dec effect-count))))

(defn- effects-tooltip
  [{:keys [effect-ids effect-lines]}]
  (cond
    (seq effect-lines) (str/join "\n" effect-lines)
    (seq effect-ids) (str/join "\n" (map effect-text effect-ids))))

(def ^:private file-drops
  {:grid {:drag-type dd/file-drag-type :valid? dd/file-payload? :event :grid/drop-file}
   :effects {:drag-type dd/effect-file-drag-type :valid? dd/effect-file-payload? :event :effects/drop-file}})

(defn- file-drag-over
  [cell-over {:keys [drag-type]}]
  (fn [^DragEvent e]
    (if (dd/has-payload? (.getDragboard e) drag-type)
      (do (.acceptTransferModes e (into-array TransferMode [TransferMode/COPY]))
          (.consume e))
      (cell-over e))))

(defn- file-drag-dropped
  [cell-dropped {:keys [drag-type valid? event]} col row]
  (fn [^DragEvent e]
    (if (dd/has-payload? (.getDragboard e) drag-type)
      (do (if-let [payload (dd/read-payload e drag-type valid?)]
            (do (events/dispatch! (merge (select-keys payload [:path :kind :example-cell])
                                         {:event/type event :col col :row row}))
                (.setDropCompleted e true))
            (.setDropCompleted e false))
          (.consume e))
      (cell-dropped e))))

(defn generic-grid-cell
  "A grid cell. :on-click and :on-right-click get only :col and :row (the handler reads
   what the cell holds); without :drag-config it has no drag handlers;
   :context-menu-items show only while it is empty."
  [{:keys [col row cell-type display-data on-click on-right-click
           drag-config label-fn tooltip-fn context-menu-items size font-size badge]}]
  (let [{:keys [active? has-content?]} display-data
        [width height] (or size [80 60])
        label-text (label-fn display-data)
        tooltip-text (when tooltip-fn (tooltip-fn display-data))
        style-classes (build-style-classes cell-type display-data)
        drag-type (:drag-type drag-config)
        on-drop (:on-drop drag-config)
        has-context-menu? (boolean (seq context-menu-items))
        node {:fx/type :stack-pane
              :id (format "%s-cell-%d-%d" (name cell-type) col row)
              :pick-on-bounds true
              :min-width width
              :pref-width width
              :min-height height
              :pref-height height
              :style-class style-classes

              :on-mouse-clicked (fn [^MouseEvent e]
                                  (let [button (.getButton e)
                                        click-count (.getClickCount e)]
                                    (cond
                                      (and (= button MouseButton/PRIMARY) (>= click-count 2))
                                      (events/dispatch! (assoc on-right-click
                                                               :col col :row row))

                                      (and (= button MouseButton/SECONDARY) (not has-context-menu?))
                                      (do
                                        (log/debug "Grid cell right-click"
                                                   {:cell-type cell-type
                                                    :col col
                                                    :row row
                                                    :event-type (:event/type on-right-click)})
                                        (events/dispatch! (assoc on-right-click
                                                                 :col col :row row)))

                                      (= button MouseButton/PRIMARY)
                                      (events/dispatch! (assoc on-click :col col :row row)))))

              :children (filterv some?
                                 [{:fx/type :v-box
                                   :alignment :center
                                   :spacing 2
                                   :children (filterv some?
                                                      [(when (:learning? display-data)
                                                         {:fx/type :label
                                                          :text "LEARN"
                                                          :style-class "grid-cell-learning-badge"})
                                                       (cond-> {:fx/type :label
                                                                :text label-text
                                                                :style-class "grid-cell-label"}
                                                         font-size (assoc :style (str "-fx-font-size: " font-size "px;")))
                                                       (when active?
                                                         {:fx/type :region
                                                          :pref-width 8
                                                          :pref-height 8
                                                          :style-class "grid-cell-active-indicator"})
                                                       (when (or (:has-trigger? display-data) (:warning display-data))
                                                         {:fx/type :h-box
                                                          :alignment :center
                                                          :spacing 3
                                                          :children (filterv some?
                                                                             [(when (:has-trigger? display-data)
                                                                                {:fx/type :label
                                                                                 :text "⚡"
                                                                                 :style-class "grid-cell-trigger-indicator"})
                                                                              (when (:warning display-data)
                                                                                {:fx/type :label
                                                                                 :id (format "%s-cell-warning-%d-%d" (name cell-type) col row)
                                                                                 :text "⚠"
                                                                                 :style-class "grid-cell-warning-indicator"})])})])}
                                  badge])}
        node (cond-> node
               drag-config
               (assoc :on-drag-detected (dd/make-drag-detected-handler
                                         {:drag-type drag-type
                                          :col col
                                          :row row
                                          :has-content? has-content?})
                      :on-drag-done (dd/make-drag-done-handler)
                      :on-drag-over (dd/make-drag-over-handler
                                     {:drag-type drag-type})
                      :on-drag-dropped (dd/make-drag-dropped-handler
                                        {:drag-type drag-type
                                         :col col
                                         :row row
                                         :on-drop on-drop}))
               (:file-drop? drag-config)
               (update :on-drag-over file-drag-over (file-drops cell-type))
               (:file-drop? drag-config)
               (update :on-drag-dropped file-drag-dropped (file-drops cell-type) col row))]
    (if has-context-menu?
      (cond-> {:fx/type :label
               :content-display :graphic-only
               :padding 0
               :context-menu {:fx/type :context-menu
                              :items context-menu-items}
               :graphic node}
        tooltip-text (assoc :tooltip {:fx/type :tooltip :text tooltip-text}))
      node)))

(defn- cue-tooltip
  [{:keys [warning badge-line pattern-line]}]
  (some->> [(load-warning/cue-warning-text warning) badge-line pattern-line]
           (remove str/blank?)
           seq
           (str/join "\n")))

(defn- target-badge
  [col row {:keys [text inherited? pattern?]}]
  {:fx/type :h-box
   :id (format "grid-cell-badge-%d-%d" col row)
   :stack-pane/alignment :top-right
   :stack-pane/margin 3
   :max-width :use-pref-size
   :max-height :use-pref-size
   :mouse-transparent true
   :alignment :center
   :spacing 2
   :style-class (cond-> ["grid-cell-target-badge"] inherited? (conj "grid-cell-target-badge-inherited"))
   :children (cond-> []
               text (conj {:fx/type :label :text text :style-class ["label" "grid-cell-target-badge-text"]})
               pattern? (conj {:fx/type :label :id (format "grid-cell-pattern-%d-%d" col row) :text "⇄"
                               :style-class ["label" "grid-cell-target-badge-text" "grid-cell-pattern-glyph"]}))})

(defn- cell-learn-items
  [context cell-type action-type col row]
  (let [target {:type action-type :target [col row]}]
    (trigger-bank/learn-menu-items
     context
     {:id-prefix (format "%s-cell-%d-%d" (name cell-type) col row) :noun "Control" :target target
      :bindings (fx/sub-ctx context trigger-bank/target-bindings target)
      :clear {:event/type :input/clear-cell-triggers :target-action target}})))

(defn grid-cell
  "A cue cell: a click plays it (or selects it when empty), a double-click opens its cue
   chain editor, a right-click its menu; it drags and drops its content."
  [{:keys [fx/context col row size font-size]}]
  (let [display-data (fx/sub-ctx context subs/cell-display-data col row)
        has-content? (:has-content? display-data)
        has-trigger? (fx/sub-ctx context input-subs/cell-has-trigger? :trigger-cue col row)
        learning? (fx/sub-ctx context input-subs/cell-learning? :trigger-cue col row)
        held? (and (:active? display-data) (fx/sub-ctx context subs/output-held?))
        warning (fx/sub-ctx context subs/cue-warning col row)
        badge (fx/sub-ctx context routing-subs/cell-target-badge col row)
        pattern (fx/sub-ctx context routing-subs/cue-zone-pattern [col row])
        pattern? (and pattern (not (false? (:enabled? pattern))))
        cell-display-data (assoc display-data
                                 :active? (and (:active? display-data) (not held?))
                                 :held? held?
                                 :has-trigger? has-trigger?
                                 :learning? learning?
                                 :warning warning
                                 :badge-line (when badge (fx/sub-ctx context routing-subs/cell-target-tooltip col row))
                                 :pattern-line (when pattern?
                                                 (str "Zone pattern: "
                                                      (zone-pattern-editor/chip-text pattern (fx/sub-ctx context routing-subs/names-ctx)))))
        open-editor-event {:event/type :cue-chain/open-editor}
        paste-off? (not (fx/sub-ctx context subs/can-paste? :cue-chain))
        base-menu-items (if has-content?
                          [{:fx/type :menu-item
                            :text (str "Copy Cue (" (shortcuts/shortcut-text :c) ")")
                            :on-action {:event/type :grid/copy-cell :col col :row row}}
                           {:fx/type :menu-item
                            :text (str "Paste Cue (" (shortcuts/shortcut-text :v) ")")
                            :disable paste-off?
                            :on-action {:event/type :grid/paste-cell :col col :row row}}
                           {:fx/type :menu-item
                            :text "Edit Cue..."
                            :on-action (assoc open-editor-event :col col :row row)}
                           {:fx/type :menu-item
                            :id "export-ild-menu-item"
                            :text "Export .ild…"
                            :on-action {:event/type :ilda/export :key [col row]}}
                           {:fx/type :menu-item
                            :id "save-cue-to-project-menu-item"
                            :text "Save to Project Folder"
                            :disable (nil? (fx/sub-ctx context subs/project-folder))
                            :on-action {:event/type :grid/save-cue-to-project :col col :row row}}
                           {:fx/type :separator-menu-item}
                           {:fx/type :menu-item
                            :text "Clear Cell"
                            :on-action {:event/type :grid/clear-cell :col col :row row}}]
                          [{:fx/type :menu-item
                            :text "Create Cue"
                            :on-action {:event/type :cue-chain/open-editor :col col :row row}}
                           {:fx/type :menu-item
                            :text (str "Paste Cue (" (shortcuts/shortcut-text :v) ")")
                            :disable paste-off?
                            :on-action {:event/type :grid/paste-cell :col col :row row}}])
        trigger-menu-items (-> [{:fx/type :separator-menu-item}]
                               (into (cell-learn-items context :grid :trigger-cue col row))
                               (conj {:fx/type :menu-item
                                      :id "configure-triggers-menu-item"
                                      :text "Configure Controls…"
                                      :on-action {:event/type :ui/open-dialog
                                                  :dialog-id :trigger-editor
                                                  :data {:col col
                                                         :row row
                                                         :cell-mode :cue}}}))]
    {:fx/type generic-grid-cell
     :col col
     :row row
     :size size
     :font-size font-size
     :cell-type :grid
     :display-data cell-display-data
     :on-click {:event/type :grid/trigger-cell}
     :on-right-click open-editor-event
     :drag-config {:drag-type :grid-cell
                   :file-drop? true
                   :on-drop {:event/type :grid/move-cell}}
     :label-fn cue-chains/label
     :tooltip-fn cue-tooltip
     :badge (when (or badge pattern?) (target-badge col row (assoc badge :pattern? pattern?)))
     :context-menu-items (into base-menu-items trigger-menu-items)}))

(def ^:private reaction-groups
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :any "HIT, ACCENT or FLASH"})

(defn- new-reaction-menu
  [col row]
  {:fx/type :menu
   :id "new-reaction-menu"
   :text "New tap reaction"
   :items (into []
                (comp (partition-by :role)
                      (map-indexed (fn [i [{:keys [role]} :as group]]
                                     (concat (when (pos? i) [{:fx/type :separator-menu-item}])
                                             [{:fx/type :menu-item :text (reaction-groups role) :disable true}]
                                             (for [{:keys [kind menu]} group]
                                               {:fx/type :menu-item
                                                :id (str "new-reaction-" (name kind))
                                                :text menu
                                                :on-action {:event/type :effects/new-reaction
                                                            :col col :row row :kind kind}}))))
                      cat)
                reactions/templates)})

(defn- new-zone-pattern-menu
  [col row]
  {:fx/type :menu
   :id "new-zone-pattern-menu"
   :text "New zone pattern"
   :items (conj (mapv (fn [style]
                        {:fx/type :menu-item
                         :id (str "new-zone-pattern-" (name style))
                         :text (zone-patterns/style-names style)
                         :on-action {:event/type :zone-patterns/new-cell :col col :row row :style style}})
                      zone-patterns/rule-styles)
                {:fx/type :separator-menu-item}
                {:fx/type :menu-item
                 :id "new-zone-pattern-reroute"
                 :text "New Reroute cell"
                 :on-action {:event/type :zone-patterns/new-cell :col col :row row :style :reroute}})})

(defn- effect-lines
  [context col row]
  (let [effects (:leaves (fx/sub-ctx context subs/stored-effect-cell col row))]
    (when (some #(contains? zone-patterns/zone-stage-ids (:effect-id %)) effects)
      (let [names (fx/sub-ctx context routing-subs/names-ctx)]
        (mapv (fn [{:keys [effect-id params]}]
                (case effect-id
                  :zone-pattern (zone-pattern-editor/cell-tooltip params names)
                  :reroute (zone-pattern-editor/reroute-cell-tooltip params names)
                  (effect-text effect-id)))
              effects)))))

(defn effects-cell
  "An effects cell: a click toggles it, a double-click opens its effect chain editor, a
   right-click its menu; it drags and drops its effects."
  [{:keys [fx/context col row size font-size]}]
  (let [display-data (fx/sub-ctx context subs/effect-cell-display-data col row)
        has-effects? (:has-effects? display-data)
        has-content? (:has-content? display-data)
        has-trigger? (fx/sub-ctx context input-subs/cell-has-trigger? :trigger-effect col row)
        learning? (fx/sub-ctx context input-subs/cell-learning? :trigger-effect col row)
        adapted-data {:active? (:active? display-data)
                      :selected? (:selected? display-data)
                      :has-content? has-content?
                      :effect-count (:effect-count display-data)
                      :first-effect-id (:first-effect-id display-data)
                      :effect-ids (:effect-ids display-data)
                      :effect-lines (when has-effects? (effect-lines context col row))
                      :has-effects? has-effects?
                      :name (:name display-data)
                      :has-trigger? has-trigger?
                      :learning? learning?}
        context-menu-items (into (filterv some?
                                          [{:fx/type :menu-item
                                            :text (str "Copy Effects (" (shortcuts/shortcut-text :c) ")")
                                            :on-action {:event/type :effects/copy-cell :col col :row row}}
                                           {:fx/type :menu-item
                                            :text (str "Paste Effects (" (shortcuts/shortcut-text :v) ")")
                                            :disable (not (fx/sub-ctx context subs/can-paste? :effects-cell))
                                            :on-action {:event/type :effects/paste-cell :col col :row row}}
                                           {:fx/type :menu-item
                                            :text "Edit Effect Chain..."
                                            :on-action {:event/type :effect-chain/open-editor :col col :row row}}
                                           (when has-content?
                                             {:fx/type :menu-item
                                              :id "save-effects-to-project-menu-item"
                                              :text "Save to Project Folder"
                                              :disable (nil? (fx/sub-ctx context subs/project-folder))
                                              :on-action {:event/type :effects/save-to-project :col col :row row}})
                                           (when-not has-content?
                                             (new-reaction-menu col row))
                                           (when-not has-content?
                                             (new-zone-pattern-menu col row))
                                           {:fx/type :separator-menu-item}])
                                 (concat (cell-learn-items context :effects :trigger-effect col row)
                                         [{:fx/type :menu-item
                                           :text "Configure Controls…"
                                           :on-action {:event/type :ui/open-dialog
                                                       :dialog-id :trigger-editor
                                                       :data {:col col
                                                              :row row
                                                              :cell-mode :effects}}}
                                          {:fx/type :separator-menu-item}
                                          {:fx/type :menu-item
                                           :text "Clear Cell"
                                           :on-action {:event/type :effects/clear-cell :col col :row row}}]))]
    {:fx/type generic-grid-cell
     :col col
     :row row
     :size size
     :font-size font-size
     :cell-type :effects
     :display-data adapted-data
     :on-click {:event/type :effects/toggle-cell}
     :on-right-click {:event/type :effect-chain/open-editor}
     :drag-config {:drag-type :effects-cell
                   :file-drop? true
                   :on-drop {:event/type :effects/move-cell}}
     :label-fn effects-label
     :tooltip-fn effects-tooltip
     :context-menu-items context-menu-items}))
