(ns laser-show.views.components.show-table
  "The Shows tab's table (plans/2026-11-25-timeline-shows@f4086ea1 06 §4.1-§4.3), the
   app's first TableView: one row per show, in the order, filter and
   selection the app state holds.

   - Its rows are subs/visible-show-rows, already filtered and sorted. Its
     sort policy accepts without sorting, and a header click only reports
     the sort JavaFX shows (on-sort → :shows/set-sort).
   - Three extensions put the state back on the TableView, each a setter
     run in render (cljfx's own listeners are muted then), copied from the
     S0 probe (06 §1.3): ext-with-sort the arrow, by the state's value (the
     third click clears JavaFX's sort order, and :sort-order would never
     put it back); ext-with-rows the items, .set row by row when the order
     is the same; ext-with-selection the selection, by id, after every
     rows change (JavaFX drops a selected row whose item is replaced).
   - JavaFX owns the selection gestures; on-selected-rows reports them.
   - Only the cell being edited holds a text field (edit-field), its draft
     in app state ([:ui :shows :editing]): JavaFX rebuilds the cells on any
     items change, and a new field takes the focus back.
   - install-table-keys! owns the keys while the table has the focus and
     nobody types (Space, Enter, Delete, F2, ⌘E) and the slow second click
     that starts an edit."
  (:require [cljfx.api :as fx]
            [cljfx.ext.table-view :as fx.ext.table-view]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clojure.set :as set]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.components.show-sync :as show-sync]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.keys :as keys])
  (:import [javafx.animation PauseTransition]
           [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.event EventHandler]
           [javafx.scene Node]
           [javafx.scene.control SortEvent TableCell TableColumn TableColumn$SortType TableRow TableView
            TextField TextInputControl]
           [javafx.scene.input KeyCode KeyEvent MouseButton MouseEvent]
           [javafx.scene.layout Region]
           [javafx.util Callback Duration]))

(def ^:private sort-keys
  {:sync :timecode? :title :title :artist :artist :album :album :bpm :bpm :key :key :genre :genre
   :duration :duration-s :tc-start :tc-start-s :tc-end :tc-end-s})

(def ^:private column-of-sort (set/map-invert sort-keys))

(def ^:private editable-columns #{:title :artist :album :bpm :key :genre :tc-start})

(def ^:private column-prefix "shows-col-")

(defn column-id
  "The id of column k's TableColumn, which is also its header's:
   \"shows-col-artist\"."
  [k]
  (str column-prefix (name k)))

(defn- column-key [^TableColumn col]
  (let [id (some-> col .getId)]
    (when (and id (str/starts-with? id column-prefix))
      (keyword (subs id (count column-prefix))))))

(defn- apply-sort!
  [^TableView table {:keys [column dir]}]
  (let [id (some-> (column-of-sort column) column-id)]
    (when-let [^TableColumn col (u/seek #(= id (.getId ^TableColumn %)) (.getColumns table))]
      (.setSortType col (if (= :desc dir) TableColumn$SortType/DESCENDING TableColumn$SortType/ASCENDING))
      (when-not (= [col] (vec (.getSortOrder table)))
        (.setAll (.getSortOrder table) ^java.util.Collection [col])))))

(def ^:private ext-with-sort
  (fx/make-ext-with-props
   {:applied-sort (prop/make (mutator/setter apply-sort!) lifecycle/scalar)}))

(defn- apply-rows!
  [^TableView table rows]
  (let [items (.getItems table)]
    (if (and (= (count items) (count rows))
             (every? true? (map #(= (:id %1) (:id %2)) items rows)))
      (dotimes [i (count rows)]
        (let [r (nth rows i)]
          (when-not (identical? r (.get items i))
            (.set items i r))))
      (.setAll items ^java.util.Collection rows))))

(def ^:private ext-with-rows
  (fx/make-ext-with-props
   {:rows (prop/make (mutator/setter apply-rows!) lifecycle/scalar)}))

(defn- apply-selection!
  [^TableView table {:keys [ids]}]
  (let [sm (.getSelectionModel table)
        idx (u/keepv-indexed (fn [i r] (when (contains? ids (:id r)) i)) (.getItems table))]
    (when-not (= (set idx) (set (.getSelectedIndices sm)))
      (.clearSelection sm)
      (when (seq idx)
        (.selectIndices sm (int (first idx)) (int-array (rest idx)))))))

(def ^:private ext-with-selection
  (fx/make-ext-with-props
   {:selection (prop/make (mutator/setter apply-selection!) lifecycle/scalar)}))

(def ^:private accept-sort
  (reify Callback (call [_ _] true)))

(defn- on-sort
  [^SortEvent e]
  (let [^TableView table (.getSource e)
        ^TableColumn col (first (.getSortOrder table))]
    (events/dispatch! {:event/type :shows/set-sort
                       :column (some-> col column-key sort-keys)
                       :dir (when col (if (= TableColumn$SortType/DESCENDING (.getSortType col)) :desc :asc))})))

(defn- on-selected-rows
  [rows]
  (events/dispatch! {:event/type :shows/select :show-ids (into [] (keep :id) rows)}))

(defn- duration-text
  [seconds]
  (let [s (long (Math/floor (double seconds)))
        h (quot s 3600) m (mod (quot s 60) 60) sec (mod s 60)]
    (if (pos? h)
      (format "%d:%02d:%02d" h m sec)
      (format "%d:%02d" (quot s 60) sec))))

(defn- cell-label [id column text style]
  {:fx/type :label
   :id (str "shows-cell-" (name column) "-" id)
   :text text
   :min-width 0
   :max-width Double/MAX_VALUE
   :style-class (if style ["label" style] ["label"])})

(defn- shown
  [column row]
  (let [v (get row column)]
    (case column
      :title (if v [v nil] ["Untitled" "shows-cell-muted"])
      :bpm (if v [(format "%.1f" (double v)) nil] ["—" "shows-cell-muted"])
      :tc-start (if-let [s (:tc-start-s row)]
                  [(tc/format-tc (tc/seconds->tc s (:fps row))) "shows-cell-mono"]
                  ["—" "shows-cell-muted"])
      :tc-end (if-let [e (:tc-end-s row)]
                [(tc/format-tc (tc/seconds->tc-ceil e (:fps row))) "shows-cell-mono"]
                ["—" "shows-cell-muted"])
      [(or v "") nil])))

(defn- typed-text?
  [^TextInputControl f]
  (identical? f (some-> f .getScene .getFocusOwner)))

(defn- apply-draft-text!
  [^TextField f text]
  (when (and (not= text (.getText f)) (not (typed-text? f)))
    (.setText f text)
    (.end f)))

(def ^:private ext-with-draft-text
  (fx/make-ext-with-props
   {:draft-text (prop/make (mutator/setter apply-draft-text!) lifecycle/scalar)}))

(defn- enclosing-table ^TableView [^Node n]
  (loop [n n]
    (cond (nil? n) nil
          (instance? TableView n) n
          :else (recur (.getParent n)))))

(defn- focus-field!
  [^TextField f]
  (let [take! #(when (and (.getScene f) (not (.get (.getProperties f) ::done)))
                 (.requestFocus f)
                 (if (:select? (.getUserData f)) (.selectAll f) (.end f)))]
    (Platform/runLater
     (fn []
       (take!)
       (Platform/runLater
        #(when-not (or (typed-text? f)
                       (instance? TextInputControl (some-> f .getScene .getFocusOwner)))
           (take!)))))))

(defn- refocus-on-refusal!
  [^TextField f refused]
  (when (pos? (long (or refused 0)))
    (.remove (.getProperties f) ::done)
    (focus-field! f)))

(def ^:private ext-with-refusals
  (fx/make-ext-with-props
   {:refused (prop/make (mutator/setter refocus-on-refusal!) lifecycle/scalar)}))

(defn- finish-edit!
  [^TextField f event]
  (.put (.getProperties f) ::done true)
  (some-> (enclosing-table f) .requestFocus)
  (events/dispatch! event))

(defn- edit-field-key! [^TextField f ^KeyEvent e]
  (let [{:keys [show-id column]} (.getUserData f)
        commit #(finish-edit! f {:event/type :shows/commit-edit :show-id show-id :column column :then %})]
    (condp = (.getCode e)
      KeyCode/ENTER (do (.consume e) (commit nil))
      KeyCode/TAB (do (.consume e) (commit (if (.isShiftDown e) :previous :next)))
      KeyCode/ESCAPE (do (.consume e) (finish-edit! f {:event/type :shows/cancel-edit}))
      nil)))

(defn- detaches
  ^long [^TextField f]
  (long (or (.get (.getProperties f) ::detaches) 0)))

(defn- edit-field-created!
  [^TextField f]
  (if (.getSkin f)
    (focus-field! f)
    (.addListener (.skinProperty f)
                  (reify ChangeListener
                    (changed [this _ _ skin]
                      (when skin
                        (.removeListener (.skinProperty f) this)
                        (focus-field! f))))))
  (.addListener (.sceneProperty f)
                (reify ChangeListener
                  (changed [_ _ old scene]
                    (cond
                      (nil? scene) (.put (.getProperties f) ::detaches (inc (detaches f)))
                      (and (nil? old) (not (.get (.getProperties f) ::done))) (focus-field! f)))))
  (.addEventFilter f KeyEvent/KEY_PRESSED (reify EventHandler (handle [_ e] (edit-field-key! f e))))
  (.addListener (.focusedProperty f)
                (reify ChangeListener
                  (changed [_ _ _ focused?]
                    (when (and (not focused?) (.getScene f))
                      (let [n0 (detaches f)]
                        (Platform/runLater
                         #(let [scene (.getScene f)
                                owner (some-> scene .getFocusOwner)
                                {:keys [show-id column]} (.getUserData f)]
                            (when (and scene owner (not (identical? owner f))
                                       (not (identical? owner (enclosing-table f)))
                                       (= n0 (detaches f))
                                       (not (.get (.getProperties f) ::done)))
                              (.put (.getProperties f) ::done true)
                              (events/dispatch! {:event/type :shows/commit-edit
                                                 :show-id show-id :column column}))))))))))

(defn- edit-field
  [{:keys [fx/context show-id column]}]
  (let [{:keys [invalid? select? refused]} (fx/sub-ctx context subs/show-editing)]
    {:fx/type fx/ext-on-instance-lifecycle
     :on-created edit-field-created!
     :desc {:fx/type ext-with-refusals
            :props {:refused refused}
            :desc {:fx/type ext-with-draft-text
                   :props {:draft-text (fx/sub-ctx context subs/show-edit-draft)}
                   :desc {:fx/type :text-field
                          :id "shows-edit-field"
                          :style-class (cond-> ["text-field" "text-field-dark" "shows-edit-field"]
                                         invalid? (conj "text-field-invalid"))
                          :min-width 0
                          :max-width Double/MAX_VALUE
                          :user-data {:show-id show-id :column column :select? (boolean select?)}
                          :on-text-changed {:event/type :shows/edit-draft :show-id show-id :column column}}}}}))

(def ^:private no-row
  {})

(defn- text-cell
  [column row]
  (if (nil? (:id row))
    no-row
    {:text nil
     :graphic (if (= column (::editing row))
              {:fx/type edit-field :show-id (:id row) :column column}
                (let [[text style] (shown column row)]
                  (cell-label (:id row) column text style)))}))

(defn- approx-duration
  [{:keys [fx/context id beats]}]
  (let [bpm (fx/sub-ctx context subs/bpm)]
    (cell-label id :duration (str "≈" (duration-text (tc/beats->seconds beats bpm))) "shows-cell-approx")))

(defn- duration-cell [row]
  (if (nil? (:id row))
    no-row
    {:text nil
   :graphic (if (:approx? row)
              {:fx/type approx-duration :id (:id row) :beats (:length-beats row)}
              (cell-label (:id row) :duration (duration-text (or (:duration-s row) 0.0)) nil))}))

(defn- learn-target
  [show-id]
  {:type :toggle-show :target (shows/play-key show-id)})

(defn- status-cell
  [{:keys [fx/context show-id]}]
  (let [status (get (fx/sub-ctx context subs/show-row-status) show-id)
        deck (fx/sub-ctx context subs/show-cdj-deck show-id)
        cdj? (= :djlink (fx/sub-ctx context subs/show-sync show-id))
        chip (fn [text tip]
               {:fx/type :label :id (str "shows-status-" show-id) :text text
                :min-width Region/USE_PREF_SIZE
                :style-class ["label" "shows-tc-chip" "shows-tc-running"]
                :tooltip {:fx/type :tooltip :text tip}})]
    (cond
      (fx/sub-ctx context subs/learn-for-target (learn-target show-id))
      {:fx/type :label :id (str "shows-learn-" show-id) :text "LEARN"
       :style (str "-fx-text-fill: " (css/orange) "; -fx-font-weight: bold;")
       :tooltip {:fx/type :tooltip :text "Press the control for this show"}}

      (some? deck) (chip (str "CDJ " deck) (str "CDJ " deck " plays this show's track"))
      (and cdj? (= :timecode status)) (chip "CDJ" "The CDJs drive this show")
      (= :timecode status) (chip "TC" "Timecode drives this show")
      (= :manual status) {:fx/type :label :id (str "shows-status-" show-id) :text "▶" :style-class ["label" "shows-status"]}
      :else {:fx/type :region})))

(defn- status-cell-desc [row]
  (if (nil? (:id row)) no-row {:text nil :graphic {:fx/type status-cell :show-id (:id row)}}))

(defn- problem-text
  [{:keys [reason range]} with-title]
  (case reason
    :no-bpm "needs a BPM"
    :bad-start "its timecode start can't be read"
    :empty "empty"
    :overlap (str "would overlap '" with-title "' (" (shows/tc-range-text range) ")")))

(defn- tc-problem
  [{:keys [fx/context show-id]}]
  (if-let [problem (fx/sub-ctx context subs/show-timecode-problem show-id)]
    (let [with-title (when-let [w (:with problem)]
                       (shows/title (fx/sub-val context get-in [:chains :shows w])))]
      {:fx/type :label
       :id (str "shows-tc-problem-" show-id)
       :text "⚠"
       :style-class ["label" "shows-tc-problem"]
       :tooltip {:fx/type :tooltip :text (problem-text problem with-title)}})
    {:fx/type :region}))

(defn- cdj-problem-text [{:keys [reason]}]
  (case reason
    :no-track "Needs a track. Import it from rekordbox (File menu)"
    :no-bpm "Needs a BPM"))

(defn- sync-problem
  [{:keys [fx/context show-id]}]
  (if-let [problem (fx/sub-ctx context subs/show-cdj-problem show-id)]
    {:fx/type :label
     :id (str "shows-cdj-problem-" show-id)
     :text "⚠"
     :style-class ["label" "shows-tc-problem"]
     :tooltip {:fx/type :tooltip :text (cdj-problem-text problem)}}
    (if (= :djlink (fx/sub-ctx context subs/show-sync show-id))
      {:fx/type :region}
      {:fx/type tc-problem :show-id show-id})))

(def ^:private sync-tooltips
  {nil "Off: plays by hand"
   :mtc "TC: follows MIDI timecode from its TC start"
   :djlink "CDJ: follows the CDJ that plays its track (Settings → CDJ network)"})

(defn- sync-cell
  [{:keys [fx/context show-id]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 2
   :children [{:fx/type show-sync/sync-segments
               :show-id show-id
               :sync (fx/sub-ctx context subs/show-sync show-id)
               :ids {nil (str "shows-sync-off-" show-id)
                     :mtc (str "shows-sync-tc-" show-id)
                     :djlink (str "shows-sync-cdj-" show-id)}
               :texts {nil "Off" :mtc "TC" :djlink "CDJ"}
               :tooltips sync-tooltips
               :style-class ["shows-sync-segment"]}
              {:fx/type sync-problem :show-id show-id}]})

(defn- sync-cell-desc [row]
  (if (nil? (:id row))
    no-row
    {:text nil
     :graphic {:fx/type sync-cell :show-id (:id row)}}))

(def ^:private describe-title (partial text-cell :title))
(def ^:private describe-artist (partial text-cell :artist))
(def ^:private describe-album (partial text-cell :album))
(def ^:private describe-bpm (partial text-cell :bpm))
(def ^:private describe-key (partial text-cell :key))
(def ^:private describe-genre (partial text-cell :genre))
(def ^:private describe-tc-start (partial text-cell :tc-start))
(def ^:private describe-tc-end (partial text-cell :tc-end))

(defn- column [k text width describe & {:as more}]
  (merge {:fx/type :table-column
          :id (column-id k)
          :text text
          :pref-width width
          :min-width 40
          :sortable (contains? sort-keys k)
          :cell-value-factory identity
          :cell-factory {:fx/cell-type :table-cell :describe describe}}
         more))

(def ^:private columns
  [[:status (column :status "▶" 64 status-cell-desc :min-width 64 :max-width 64 :resizable false)]
   [:sync (column :sync "Sync" 112 sync-cell-desc :min-width 112 :max-width 112 :resizable false)]
   [:title (column :title "Title" 220 describe-title :min-width 120)]
   [:artist (column :artist "Artist" 160 describe-artist)]
   [:album (column :album "Album" 160 describe-album)]
   [:bpm (column :bpm "BPM" 64 describe-bpm)]
   [:key (column :key "Key" 56 describe-key)]
   [:genre (column :genre "Genre" 100 describe-genre)]
   [:duration (column :duration "Dur." 64 duration-cell)]
   [:tc-start (column :tc-start "TC start" 110 describe-tc-start)]
   [:tc-end (column :tc-end "TC end" 110 describe-tc-end)]])

(def column-descs
  "{ref description} of every column, for tests."
  (into {} columns))

(defn- picked-cell
  ^TableCell [^MouseEvent e]
  (loop [n (some-> e .getPickResult .getIntersectedNode)]
    (cond (nil? n) nil
          (instance? TableCell n) n
          (instance? TableRow n) nil
          :else (recur (.getParent ^Node n)))))

(defn- in-text-input? [^MouseEvent e]
  (loop [n (some-> e .getPickResult .getIntersectedNode)]
    (cond (nil? n) false
          (instance? TextInputControl n) true
          (instance? TableRow n) false
          :else (recur (.getParent ^Node n)))))

(defn- stop-slow-click! [^TableView table]
  (when table
    (when-let [^PauseTransition t (.remove (.getProperties table) ::slow-click)]
      (.stop t))))

(def ^:private slow-click-ms
  500)

(defn- start-slow-click!
  [^TableView table id column]
  (let [t (PauseTransition. (Duration/millis slow-click-ms))]
    (.setOnFinished t (reify EventHandler
                        (handle [_ _]
                          (.remove (.getProperties table) ::slow-click)
                          (events/dispatch! {:event/type :shows/start-edit :show-id id :column column}))))
    (.put (.getProperties table) ::slow-click t)
    (.play t)))

(defn- row-clicked
  [^MouseEvent e]
  (let [^TableRow row (.getSource e)
        id (:id (.getItem row))
        table (.getTableView row)]
    (when (and id table (= MouseButton/PRIMARY (.getButton e)) (not (in-text-input? e)))
      (stop-slow-click! table)
      (case (long (.getClickCount e))
        2 (events/dispatch! {:event/type :shows/play :show-id id})
        1 (let [{:keys [row-id sole?]} (.get (.getProperties table) ::press)
                col (some-> (picked-cell e) .getTableColumn column-key)]
            (when (and sole? (= id row-id) (contains? editable-columns col)
                       (not (or (.isShiftDown e) (.isShortcutDown e) (.isAltDown e) (.isControlDown e))))
              (start-slow-click! table id col)))
        nil))))

(defn- row-menu
  [{:keys [fx/context show-id]}]
  (let [target (learn-target show-id)
        learn (fx/sub-ctx context subs/learn-for-target target)
        bindings (fx/sub-ctx context trigger-bank/target-bindings target)]
    {:fx/type :context-menu
     :items [{:fx/type :menu-item :text "Play"
              :on-action {:event/type :shows/play :from-row show-id}}
             {:fx/type :menu-item :text "Open in Editor"
              :on-action {:event/type :shows/open-editor :from-row show-id}}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item :text "Sync: Off"
              :on-action {:event/type :shows/set-sync :from-row show-id :sync nil}}
             {:fx/type :menu-item :text "Sync: Timecode"
              :on-action {:event/type :shows/set-sync :from-row show-id :sync :mtc}}
             {:fx/type :menu-item :text "Sync: CDJ"
              :on-action {:event/type :shows/set-sync :from-row show-id :sync :djlink}}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item
              :id (str "shows-row-learn-" show-id)
              :text "Learn Control…"
              :on-action {:event/type :input/start-learn :target-action target
                          :document-id (fx/sub-ctx context subs/document-id)}}
             {:fx/type :menu-item
              :id (str "shows-row-cancel-learn-" show-id)
              :text "Cancel Learning"
              :disable (nil? learn)
              :on-action (merge {:event/type :input/cancel-learn} learn)}
             {:fx/type :menu-item
              :id (str "shows-row-clear-" show-id)
              :text (if (seq bindings)
                      (str "Clear Control (" (trigger-bank/bindings-text bindings "") ")")
                      "Clear Control")
              :disable (empty? bindings)
              :on-action {:event/type :input/clear-cell-triggers :target-action target}}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item :text "Duplicate"
              :on-action {:event/type :shows/duplicate :from-row show-id}}
             {:fx/type :menu-item :text "Delete…"
              :on-action {:event/type :shows/request-delete :from-row show-id}}]}))

(defn- row-desc
  [{:keys [id]}]
  (if (nil? id)
    {}
    {:id (str "shows-row-" id)
     :on-mouse-clicked row-clicked
     :context-menu {:fx/type row-menu :show-id id}}))

(def ^:private claimed-keys
  #{:space :enter :delete :back_space :f2 :up :down})

(defn- table-key-event
  [^KeyEvent e]
  (let [code (.getCode e)
        shortcut? (.isShortcutDown e)
        plain? (not (or shortcut? (.isAltDown e) (.isControlDown e) (.isMetaDown e)))]
    (cond
      (and plain? (= KeyCode/SPACE code))
      {:event/type :shows/toggle-play}

      (and plain? (= KeyCode/ENTER code)) {:event/type :shows/play :from-selection true}
      (and plain? (#{KeyCode/DELETE KeyCode/BACK_SPACE} code)) {:event/type :shows/request-delete :from-selection true}
      (and plain? (= KeyCode/F2 code)) {:event/type :shows/start-edit :from-selection true :column :title}
      (and shortcut? (= KeyCode/E code)) {:event/type :shows/open-editor :from-selection true}
      :else nil)))

(defn- pressed-row-id [^MouseEvent e]
  (loop [n (some-> e .getPickResult .getIntersectedNode)]
    (cond (nil? n) nil
          (instance? TableRow n) (:id (.getItem ^TableRow n))
          :else (recur (.getParent ^Node n)))))

(defn- commit-on-press!
  [^TableView table ^MouseEvent e]
  (when-let [^TextField f (.lookup table "#shows-edit-field")]
    (when-not (or (in-text-input? e) (.get (.getProperties f) ::done))
      (let [{:keys [show-id column]} (.getUserData f)]
        (.put (.getProperties f) ::done true)
        (events/dispatch! {:event/type :shows/commit-edit :show-id show-id :column column})))))

(defn- install-table-keys!
  [^TableView table]
  (keys/claim-keys! table claimed-keys)
  (.addEventFilter table KeyEvent/KEY_PRESSED
                   (reify EventHandler
                     (handle [_ e]
                       (stop-slow-click! table)
                       (when (keys/list-key-target? table e)
                         (when-let [event (table-key-event e)]
                           (.consume ^KeyEvent e)
                           (events/dispatch! event))))))
  (.addEventFilter table MouseEvent/MOUSE_PRESSED
                   (reify EventHandler
                     (handle [_ e]
                       (commit-on-press! table e)
                       (let [id (pressed-row-id e)
                             selected (.getSelectedItems (.getSelectionModel table))]
                         (.put (.getProperties table) ::press
                               {:row-id id
                                :sole? (and (some? id) (= 1 (count selected)) (= id (:id (first selected))))}))))))

(defn- table-items
  [context]
  (let [rows (fx/sub-ctx context subs/visible-show-rows)
        {:keys [show-id column]} (fx/sub-ctx context subs/show-editing)]
    (if (some? show-id)
      (mapv #(if (= show-id (:id %)) (assoc % ::editing column) %) rows)
      rows)))

(defn- placeholder
  [{:keys [fx/context]}]
  (let [{:keys [total]} (fx/sub-ctx context subs/show-table-status)
        {:keys [query]} (fx/sub-ctx context subs/show-table-ui)]
    (if (zero? total)
      {:fx/type :v-box
       :alignment :center
       :children [{:fx/type :label
                   :id "shows-empty"
                   :style-class ["label" "label-hint"]
                   :wrap-text true
                   :text "No shows yet. + New Show, or New Show from Cue in the cue editor."}]}
      {:fx/type :v-box
       :id "shows-no-match"
       :alignment :center
       :spacing 4
       :children [{:fx/type :label
                   :id "shows-no-match-text"
                   :style-class ["label" "label-hint"]
                   :text (str "No shows match '" (str/trim (str query)) "'")}
                  {:fx/type :hyperlink
                   :id "shows-clear-search"
                   :text "Clear search"
                   :on-action {:event/type :shows/set-query :text ""}}]})))

(defn show-table
  [{:keys [fx/context]}]
  (let [items (fx/sub-ctx context table-items)
        selected (fx/sub-ctx context subs/show-selection)
        {sort-spec :sort} (fx/sub-ctx context subs/show-table-ui)]
    {:fx/type fx/ext-let-refs
     :refs column-descs
     :desc {:fx/type fx.ext.table-view/with-selection-props
            :props {:selection-mode :multiple
                    :on-selected-items-changed on-selected-rows}
            :desc {:fx/type ext-with-selection
                   :props {:selection {:ids selected :rows items}}
                   :desc {:fx/type ext-with-rows
                          :props {:rows items}
                          :desc {:fx/type ext-with-sort
                                 :props {:applied-sort sort-spec}
                                 :desc {:fx/type fx/ext-on-instance-lifecycle
                                        :on-created install-table-keys!
                                        :desc {:fx/type :table-view
                                               :id "shows-table"
                                               :style-class ["table-view" "shows-table"]
                                               :columns (mapv (fn [[k]] {:fx/type fx/ext-get-ref :ref k}) columns)
                                               :sort-policy accept-sort
                                               :on-sort on-sort
                                               :fixed-cell-size 28
                                               :column-resize-policy :constrained
                                               :row-factory {:fx/cell-type :table-row :describe row-desc}
                                               :placeholder {:fx/type placeholder}}}}}}}}))
