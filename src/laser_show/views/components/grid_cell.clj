(ns laser-show.views.components.grid-cell
  "The grid cells: generic-grid-cell holds the drag and drop, grid-cell and effects-cell
   wrap it. Each state is a CSS class (grid-cell-empty, -content, -active, -held: a cue
   Stop holds, Play resumes), never inline."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.events.core :as events]
            [laser-show.routing.reroute :as reroute]
            [laser-show.vibes.groups :as groups]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.views.components.audition-view :as audition-view]
            [laser-show.views.components.export-menu :as export-menu]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.reroute-editor :as reroute-editor]
            [laser-show.views.components.drag-drop-cell :as dd])
  (:import [javafx.scene Node]
           [javafx.scene.input DragEvent MouseEvent MouseButton TouchEvent TransferMode]))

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

(def ^:private master-line
  "A click doesn't switch the Master off: the Active box in its editor does.")

(defn- effects-tooltip
  [{:keys [effect-ids effect-lines master?]}]
  (when-let [lines (or (seq effect-lines) (seq (map effect-text effect-ids)))]
    (str/join "\n" (cond-> (vec lines) master? (conj master-line)))))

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

(defn click-action
  "What a mouse click on a cell sends: :click, :edit, :right-click or nil. On a cell
   that :edits?, an Alt-click edits and a double-click's second click does nothing, or
   edits an empty cell; on any other cell each click counts."
  [{:keys [button click-count alt? edits? has-content?]}]
  (condp = button
    MouseButton/PRIMARY (let [first? (< (long click-count) 2)]
                          (cond
                            (not edits?) :click
                            (and first? alt?) :edit
                            first? :click
                            (not has-content?) :edit))
    MouseButton/SECONDARY :right-click
    nil))

(defn- indicators
  [cell-type col row {:keys [learning? has-trigger? warning]}]
  (when (or learning? has-trigger? warning)
    {:fx/type :h-box
     :stack-pane/alignment :top-left
     :stack-pane/margin 3
     :max-width :use-pref-size
     :max-height :use-pref-size
     :mouse-transparent true
     :alignment :center-left
     :spacing 3
     :children (filterv some?
                        [(when learning?
                           {:fx/type :label
                            :text "LEARN"
                            :style-class "grid-cell-learning-badge"})
                         (when has-trigger?
                           {:fx/type :label
                            :text "⚡"
                            :style-class "grid-cell-trigger-indicator"})
                         (when warning
                           {:fx/type :label
                            :id (format "%s-cell-warning-%d-%d" (name cell-type) col row)
                            :text "⚠"
                            :style-class "grid-cell-warning-indicator"})])}))

(defn- move-picture! [^MouseEvent e]
  (audition-view/move-picture! (.getSource e)))

(defn- still-picture! [^MouseEvent e]
  (audition-view/still-picture! (.getSource e)))

(defn generic-grid-cell
  "A grid cell. :on-click, :on-edit, :on-right-click, :on-pointer and :on-drag-end get only :col
   and :row; no :drag-config, no drag handlers; :context-menu-items take the right-click;
   :picture, a desc given the cell's :label, takes its place and moves under the pointer."
  [{:keys [col row cell-type display-data on-click on-edit on-right-click on-pointer on-drag-end
           drag-config label-fn tooltip-fn context-menu-items size font-size badge picture]}]
  (let [{:keys [has-content?]} display-data
        [width height] (or size [80 60])
        label (cond-> {:fx/type :label
                       :text (label-fn display-data)
                       :style-class (cond-> ["grid-cell-label"] picture (conj "grid-cell-picture-label"))}
                font-size (assoc :style (str "-fx-font-size: " font-size "px;")))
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
                                  (some-> (case (click-action {:button (.getButton e)
                                                               :click-count (.getClickCount e)
                                                               :alt? (.isAltDown e)
                                                               :edits? (some? on-edit)
                                                               :has-content? has-content?})
                                            :click on-click
                                            :edit on-edit
                                            :right-click (when-not has-context-menu? on-right-click)
                                            nil)
                                          (assoc :col col :row row)
                                          events/dispatch!))

              :children (filterv some?
                                 [(if picture
                                    (assoc picture :label label)
                                    label)
                                  (indicators cell-type col row display-data)
                                  badge])}
        node (cond-> node
               picture
               (assoc :on-mouse-entered move-picture! :on-mouse-exited still-picture!)
               drag-config
               (assoc :on-drag-detected (dd/make-drag-detected-handler
                                         {:drag-type drag-type
                                          :col col
                                          :row row
                                          :has-content? has-content?})
                      :on-drag-done (if on-drag-end
                                      (dd/make-drag-done-handler drag-type on-drag-end)
                                      (dd/make-drag-done-handler))
                      :on-drag-over (dd/make-drag-over-handler
                                     {:drag-type drag-type})
                      :on-drag-dropped (dd/make-drag-dropped-handler
                                        {:drag-type drag-type
                                         :col col
                                         :row row
                                         :on-drop on-drop}))
               on-pointer
               (merge (let [pointer (assoc on-pointer :col col :row row)]
                        {:on-mouse-pressed pointer
                         :on-mouse-released pointer
                         :on-touch-pressed pointer
                         :on-touch-released pointer}))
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
  [{:keys [warning badge-line steps-line group-line]}]
  (some->> [(load-warning/cue-warning-text warning) badge-line steps-line group-line]
           (remove str/blank?)
           seq
           (str/join "\n")))

(defn- open-steps!
  [^MouseEvent e]
  (when (= MouseButton/PRIMARY (.getButton e))
    (.consume e)
    (events/dispatch! {:event/type :step-grid/open :cue-key (.getUserData ^Node (.getSource e))})))

(defn- keep-press!
  [^MouseEvent e]
  (when (= MouseButton/PRIMARY (.getButton e))
    (.consume e)))

(defn- keep-touch!
  [^TouchEvent e]
  (.consume e))

(defn- target-badge
  [col row cue-key {:keys [text inherited? steps?]}]
  {:fx/type :h-box
   :id (format "grid-cell-badge-%d-%d" col row)
   :stack-pane/alignment :top-right
   :stack-pane/margin 3
   :max-width :use-pref-size
   :max-height :use-pref-size
   :pick-on-bounds false
   :alignment :center
   :spacing 2
   :style-class (cond-> ["grid-cell-target-badge"] inherited? (conj "grid-cell-target-badge-inherited"))
   :children (cond-> []
               text (conj {:fx/type :label :text text :mouse-transparent true
                           :style-class ["label" "grid-cell-target-badge-text"]})
               steps? (conj {:fx/type :label :id (format "grid-cell-steps-%d-%d" col row) :text "⇄"
                             :user-data cue-key
                             :on-mouse-pressed keep-press!
                             :on-touch-pressed keep-touch!
                             :on-mouse-clicked open-steps!
                             :style-class ["label" "grid-cell-target-badge-text" "grid-cell-steps-glyph"]}))})

(defn- cell-learn-items
  [context cell-type action-type col row]
  (let [target (fx/sub-ctx context input-subs/cell-target action-type col row)]
    (trigger-bank/learn-menu-items
     context
     {:id-prefix (format "%s-cell-%d-%d" (name cell-type) col row) :noun "Control" :target target
      :bindings (fx/sub-ctx context trigger-bank/target-bindings target)
      :clear {:event/type :input/clear-cell-triggers :target-action target}})))

(defn- group-line
  [{:keys [group chosen?]}]
  (str "Group: " (groups/group-names group) (when-not chosen? " (auto)")))

(defn- group-menu
  [col row {:keys [group auto chosen?]}]
  (let [item (fn [id checked? text g]
               {:fx/type :menu-item
                :id (str "cue-group-" id)
                :text (str (if checked? "✓ " "   ") text)
                :on-action {:event/type :grid/set-cue-group :col col :row row :group g}})]
    {:fx/type :menu
     :id "cue-group-menu"
     :text "Group"
     :items (into [(item "auto" (not chosen?) (str "Auto (" (groups/group-names auto) ")") nil)]
                  (map #(item (name %) (and chosen? (= % group)) (groups/group-names %) %))
                  groups/groups)}))

(defn- cue-picture
  [{:keys [fx/context col row size label]}]
  (let [[width height] size]
    (audition-view/grid-picture
     {:item {:kind :grid-cue :cue (dissoc (fx/sub-ctx context subs/cue-cell-chain col row) :name)}
      :side (- (min width height) 10)
      :label label
      :alone? true})))

(defn- effects-picture
  [{:keys [fx/context col row size font-size label]}]
  (let [[width height] size
        name-height (+ 2 (Math/round (* 1.35 (double font-size))))]
    (audition-view/grid-picture
     {:item {:kind :grid-effects :effects (select-keys (fx/sub-ctx context subs/effect-cell-chain col row) [:items])}
      :side (min (- width 10) (- height 6 name-height))
      :label label
      :alone? false})))

(defn grid-cell
  "A cue cell, its picture alone, or its name while it has none: a click plays it (or selects an
   empty one), a While-held cue from press to release; an Alt-click, or a double-click on an
   empty one, opens its editor, a right-click its menu; it drags and drops its content."
  [{:keys [fx/context col row size font-size]}]
  (let [display-data (fx/sub-ctx context subs/cell-display-data col row)
        cue-key (fx/sub-ctx context subs/cue-key-at col row)
        has-content? (:has-content? display-data)
        has-trigger? (fx/sub-ctx context input-subs/cell-has-trigger? :trigger-cue col row)
        learning? (fx/sub-ctx context input-subs/cell-learning? :trigger-cue col row)
        held? (and (:active? display-data) (fx/sub-ctx context subs/output-held?))
        warning (fx/sub-ctx context subs/cue-warning col row)
        badge (fx/sub-ctx context routing-subs/cell-target-badge col row)
        steps-text (when cue-key (fx/sub-ctx context routing-subs/cue-steps-text cue-key))
        group (when has-content? (fx/sub-ctx context vibe-subs/cue-group col row))
        cell-display-data (assoc display-data
                                 :active? (and (:active? display-data) (not held?))
                                 :held? held?
                                 :has-trigger? has-trigger?
                                 :learning? learning?
                                 :warning warning
                                 :badge-line (when badge (fx/sub-ctx context routing-subs/cell-target-tooltip col row))
                                 :steps-line (when steps-text (str steps-text ". Click ⇄ to edit them"))
                                 :group-line (when group (group-line group)))
        open-editor-event {:event/type :cue-chain/open-editor}
        paste-off? (not (fx/sub-ctx context subs/can-paste? :cue-chain))
        base-menu-items (if has-content?
                          (-> [{:fx/type :menu-item
                                :text "Edit Cue..."
                                :on-action (assoc open-editor-event :col col :row row)}
                               {:fx/type :menu-item
                                :text (str "Copy Cue (" (shortcuts/shortcut-text :c) ")")
                                :on-action {:event/type :grid/copy-cell :col col :row row}}
                               {:fx/type :menu-item
                                :text (str "Paste Cue (" (shortcuts/shortcut-text :v) ")")
                                :disable paste-off?
                                :on-action {:event/type :grid/paste-cell :col col :row row}}
                               {:fx/type :menu-item
                                :id "export-ild-menu-item"
                                :text "Export .ild…"
                                :on-action {:event/type :ilda/export :key cue-key}}]
                              (into (export-menu/menu-items context :cue cue-key))
                              (into [{:fx/type :menu-item
                                      :id "save-cue-to-project-menu-item"
                                      :text "Save to Project Folder"
                                      :disable (nil? (fx/sub-ctx context subs/project-folder))
                                      :on-action {:event/type :grid/save-cue-to-project :col col :row row}}
                                     (group-menu col row group)
                                     {:fx/type :separator-menu-item}
                                     {:fx/type :menu-item
                                      :text "Clear Cell"
                                      :on-action {:event/type :grid/clear-cell :col col :row row}}]))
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
     :on-pointer {:event/type :grid/pointer}
     :on-drag-end {:event/type :grid/pad-release}
     :on-edit open-editor-event
     :drag-config {:drag-type :grid-cell
                   :file-drop? true
                   :on-drop {:event/type :grid/move-cell}}
     :label-fn cue-chains/label
     :tooltip-fn cue-tooltip
     :picture (when has-content? {:fx/type cue-picture :col col :row row :size size})
     :badge (when (or badge steps-text) (target-badge col row cue-key (assoc badge :steps? (some? steps-text))))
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

(defn- new-reroute-item
  [col row]
  {:fx/type :menu-item
   :id "new-reroute-cell"
   :text "New Reroute cell"
   :on-action {:event/type :reroute/new-cell :col col :row row}})

(defn- effect-lines
  [context col row]
  (let [effects (:leaves (fx/sub-ctx context subs/stored-effect-cell col row))]
    (when (some #(contains? reroute/zone-stage-ids (:effect-id %)) effects)
      (let [names (fx/sub-ctx context routing-subs/names-ctx)]
        (mapv (fn [{:keys [effect-id params]}]
                (case effect-id
                  :reroute (reroute-editor/reroute-cell-tooltip params names)
                  (effect-text effect-id)))
              effects)))))

(defn effects-cell
  "An effects cell: a click toggles it (a Master only on), an Alt-click opens its effect
   chain editor, as a double-click on an empty one does, a right-click its menu; it drags
   and drops its effects."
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
                      :effect-lines (when has-effects? (fx/sub-ctx context effect-lines col row))
                      :has-effects? has-effects?
                      :master? (and has-effects? (fx/sub-ctx context subs/effect-cell-holds-master? col row))
                      :name (:name display-data)
                      :has-trigger? has-trigger?
                      :learning? learning?}
        context-menu-items (into (filterv some?
                                          [{:fx/type :menu-item
                                            :text "Edit Effect Chain..."
                                            :on-action {:event/type :effect-chain/open-editor :col col :row row}}
                                           {:fx/type :menu-item
                                            :text (str "Copy Effects (" (shortcuts/shortcut-text :c) ")")
                                            :on-action {:event/type :effects/copy-cell :col col :row row}}
                                           {:fx/type :menu-item
                                            :text (str "Paste Effects (" (shortcuts/shortcut-text :v) ")")
                                            :disable (not (fx/sub-ctx context subs/can-paste? :effects-cell))
                                            :on-action {:event/type :effects/paste-cell :col col :row row}}
                                           (when has-content?
                                             {:fx/type :menu-item
                                              :id "save-effects-to-project-menu-item"
                                              :text "Save to Project Folder"
                                              :disable (nil? (fx/sub-ctx context subs/project-folder))
                                              :on-action {:event/type :effects/save-to-project :col col :row row}})
                                           (when-not has-content?
                                             (new-reaction-menu col row))
                                           (when-not has-content?
                                             (new-reroute-item col row))
                                           {:fx/type :separator-menu-item}])
                                 (concat (when has-content?
                                           (export-menu/menu-items context :effects (fx/sub-ctx context subs/fx-key-at col row)))
                                         (cell-learn-items context :effects :trigger-effect col row)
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
     :on-edit {:event/type :effect-chain/open-editor}
     :drag-config {:drag-type :effects-cell
                   :file-drop? true
                   :on-drop {:event/type :effects/move-cell}}
     :label-fn effects-label
     :tooltip-fn effects-tooltip
     :picture (when has-content? {:fx/type effects-picture :col col :row row :size size :font-size font-size})
     :context-menu-items context-menu-items}))
