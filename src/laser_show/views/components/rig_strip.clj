(ns laser-show.views.components.rig-strip
  "The Projectors tab's rig strip: a card per output in rig order, with its place, name,
   address, status, On box and menu. Drag a card onto another's left or right half, or ◀
   ▶ / Alt+← → on the selected one, to reorder; the group rows line up under the cards.
   A card's load section shows its thumbnail, load meter and fit guard; under its
   minimum fps it turns amber."
  (:require [cljfx.api :as fx]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [clojure.string :as str]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.status.words :as words]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.group-matrix :as group-matrix]
            [laser-show.views.components.load-warning :as load-warning]
            [laser-show.views.components.preview :as preview]
            [laser-show.views.components.status-dot :as status-dot]
            [laser-show.views.components.text :as text]
            [laser-show.views.keys :as keys])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.scene Node]
           [javafx.scene.control ScrollPane]
           [javafx.scene.input DragEvent KeyCode KeyEvent MouseButton MouseEvent TransferMode]
           [javafx.scene.layout GridPane Region]))

(def card-width
  "Every card's width, so the group rows under the cards line up with them."
  176)

(def ^:private thumbnail-size
  44)

(defn output-status-text
  "A projector's output status line while it streams or starts, or nil: its fps
   (new frames drawn a second), then any warning."
  [{:keys [state fps scan-limited? warning]}]
  (case state
    :streaming (cond-> (cond
                         (nil? fps) "Streaming"
                         scan-limited? (format "Streaming · %.1f fps (limited by scan rate)" (double fps))
                         :else (format "Streaming · %.1f fps" (double fps)))
                 warning (str " · " warning))
    :starting "Starting…"
    nil))

(defn- error-tooltip
  [{:keys [text fix raw]}]
  (str text "."
       (when fix (str " " fix))
       (when-not (str/includes? (str/lower-case text) (str/lower-case raw)) (str " (" raw ")"))))

(defn card-status-text
  "{:text :tooltip :tone} of a card's status, :tone :fault, :attention or nil: an
   error in words (status.words/laser-error), the stream's line (with
   words/host-note), its host's (words/host-line), \"Not found in the last scan\", or nil."
  [{:keys [state warning busy? detail] :as status} {:keys [found? reach shared-host] :as card}]
  (let [text (output-status-text status)
        line (words/host-line reach shared-host)
        note (when (= :streaming state) (words/host-note reach shared-host))]
    (if-let [error (words/laser-error status card)]
      {:text (:short error) :tooltip (error-tooltip error) :tone (if busy? :attention :fault)}
      (cond
        text {:text (cond-> text note (str " · " note))
              :tooltip (cond-> (or detail text) line (str "\n" (:tooltip line)))
              :tone (when (or warning note) :attention)}
        line line
        (not found?) {:text "Not found in the last scan" :tooltip "Not found in the last scan" :tone :attention}))))

(defn header-text
  "What the strip's header says of its cards: \"4 outputs · 3 on\", or what
   to do when none is on."
  [cards]
  (let [n (count cards)
        on (count (filter :enabled? cards))]
    (if (zero? on)
      "Tick On on a card to send it output."
      (str (phrases/count-text n "output" "outputs") " · " on " on"))))

(defn header-lines
  "{:count :scan} for the header: header-text, and the last scan in words
   (status.words/scan-summary); neither with no cards, where empty-rig-panel
   says what to do."
  [cards last-scan]
  (when (seq cards)
    {:count (header-text cards)
     :scan (words/scan-summary last-scan cards)}))

(defn check-button-text
  "What the Check rig button says of n rows: \"Check rig (3)\", no number for none."
  [n]
  (if (pos? n) (str "Check rig (" n ")") "Check rig"))

(defn rig-header
  "Scan, Add Manual..., Check rig and what the cards hold, with the middle laser and the split width at the
   right (group-matrix/rig-settings); under them, the last scan."
  [{:keys [fx/context]}]
  (let [cards (fx/sub-ctx context projector-subs/rig-cards)
        scanning? (fx/sub-ctx context projector-subs/projector-scanning?)
        {count-line :count scan :scan} (header-lines cards (fx/sub-val context get-in [:rig-ui :last-scan]))
        problems (fx/sub-ctx context projector-subs/rig-problems)]
    {:fx/type :v-box
     :spacing 6
     :children [{:fx/type :h-box
                 :spacing 8
                 :alignment :center-left
                 :children (cond->
                            [{:fx/type :button
                              :id "projectors-scan-button"
                              :text (if scanning? "Scanning..." "Scan")
                              :min-width :use-pref-size
                              :disable scanning?
                              :style-class ["button-primary"]
                              :on-action {:event/type :projectors/scan-network}}
                             {:fx/type :button
                              :id "projectors-add-manual-button"
                              :text "Add Manual..."
                              :min-width :use-pref-size
                              :style-class ["button-secondary"]
                              :on-action {:event/type :ui/open-dialog
                                          :dialog-id :add-projector-manual}}
                             {:fx/type :button
                              :id "rig-check-button"
                              :text (check-button-text (count problems))
                              :min-width :use-pref-size
                              :style-class ["button-secondary"]
                              :tooltip {:fx/type :tooltip
                                        :text "What to fix before the show: audience lasers, safety zones, shared outputs, broadcast addresses, test patterns"}
                              :on-action {:event/type :rig/toggle-check}}
                             (text/optional-label count-line {:id "rig-header-count"
                                                              :min-width :use-pref-size
                                                              :style-class ["label-secondary"]})]
                             (seq cards)
                             (conj {:fx/type :region :h-box/hgrow :always}
                                   {:fx/type group-matrix/rig-settings
                                    :settings (fx/sub-ctx context projector-subs/rig-settings)}))}
                (text/optional-label scan {:id "rig-header-scan"
                                           :wrap-text true
                                           :min-height :use-pref-size
                                           :tooltip {:fx/type :tooltip :text (str scan) :wrap-text true :max-width 480}
                                           :style-class ["label-secondary"]})]}))

(defn empty-rig-panel
  "What the Projectors tab shows in place of the cards while the rig has no laser:
   what the last scan said, then one thing to do a line (status.words/empty-rig)."
  [{:keys [fx/context]}]
  (let [{:keys [title lines]} (words/empty-rig (fx/sub-val context get-in [:rig-ui :last-scan]))]
    {:fx/type :v-box
     :id "rig-empty"
     :spacing 8
     :alignment :center
     :padding 24
     :children [{:fx/type :v-box
                 :spacing 10
                 :max-width 560
                 :children (into [{:fx/type :label
                                   :id "rig-empty-title"
                                   :text title
                                   :style-class ["header-primary"]}]
                                 (map-indexed (fn [i line]
                                                {:fx/type :label
                                                 :id (str "rig-empty-line-" i)
                                                 :text line
                                                 :wrap-text true
                                                 :min-height :use-pref-size
                                                 :style-class ["rig-empty-line"]}))
                                 lines)}]}))

(defn- check-row
  [{:keys [row]}]
  (let [{:keys [id level text actions projector-id]} row
        key-text (str (name (second id)) "-" (text/id-text projector-id))]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children (into [(cond-> {:fx/type :label
                               :id (str "rig-check-row-" key-text)
                               :text text
                               :wrap-text true
                               :min-width 440
                               :pref-width 440
                               :max-width 440
                               :min-height :use-pref-size
                               :style-class (cond-> ["text-small"] (not= :warning level) (conj "label-secondary"))}
                        (= :warning level) (assoc :style (str "-fx-text-fill: " (css/orange) ";")))]
                     (map-indexed (fn [i {:keys [label event]}]
                                    {:fx/type :button
                                     :id (str "rig-check-fix-" key-text "-" i)
                                     :text label
                                     :min-width :use-pref-size
                                     :style-class ["btn-sm"]
                                     :on-action event}))
                     actions)}))

(defn rig-check-panel
  "Check rig's list above the cards while it is open: a line per row with
   its fixes, warnings in amber, and Close."
  [{:keys [fx/context]}]
  (let [open? (fx/sub-val context get-in [:rig-ui :check-open?])
        problems (fx/sub-ctx context projector-subs/rig-problems)
        no-lasers? (empty? (fx/sub-ctx context projector-subs/rig-cards))]
    (if-not open?
      {:fx/type :region :max-height 0 :managed false}
      {:fx/type :v-box
       :id "rig-check-panel"
       :spacing 6
       :padding 8
       :style-class ["panel-primary"]
       :children (u/concatv
                  [{:fx/type :h-box
                    :spacing 8
                    :alignment :center-left
                    :children [{:fx/type :label
                                :id "rig-check-title"
                                :text (if (seq problems)
                                        (str "RIG CHECK · " (phrases/count-text (count problems) "thing" "things") " to look at")
                                        "RIG CHECK")
                                :style-class ["label-bold"]}
                               {:fx/type :region :h-box/hgrow :always}
                               {:fx/type :button
                                :id "rig-check-close"
                                :text "Close"
                                :style-class ["btn-sm"]
                                :on-action {:event/type :rig/toggle-check}}]}]
                  (if (seq problems)
                    (mapv (fn [row] {:fx/type check-row :fx/key (:id row) :row row}) problems)
                    [{:fx/type :label
                      :id "rig-check-nothing"
                      :text (if no-lasers?
                              "No lasers to check yet."
                              "Nothing to fix: every laser has a safety zone, and no audience laser is in All.")
                      :style-class ["label-secondary"]}]))})))

(defn- badge
  [id text kind tip]
  {:fx/type :label
   :id id
   :text text
   :min-width :use-pref-size
   :tooltip {:fx/type :tooltip :text tip :wrap-text true :max-width 320}
   :style-class (cond-> ["rig-badge"]
                  (= :warn kind) (conj "rig-badge-warn")
                  (= :error kind) (conj "rig-badge-error")
                  (= :audience kind) (conj "rig-badge-audience"))})

(defn- zone-badge
  [{:keys [id zone blocked audience?]}]
  (let [badge-id (str "rig-card-badge-zone-" (text/id-text id))]
    (case zone
      :never-set (badge badge-id "Zone: never set" :warn "Its safety zone was never set: it can draw anywhere it can reach.")
      :unreadable (badge badge-id "Zone: can't be read" :error "Its safety zone can't be read, so it stays dark.")
      :whole (badge badge-id "Zone: whole range" (if audience? :warn :plain) "Its safety zone is the whole range.")
      (badge badge-id (if (pos? blocked) (str "Zone · " blocked " blocked") "Zone set") :plain
             (if (pos? blocked)
               (str "Its safety zone is set, with " (phrases/count-text blocked "blocked area" "blocked areas") ".")
               "Its safety zone is set.")))))

(defn- card-badges
  [{:keys [id audience? excluded?] :as card}]
  {:fx/type :flow-pane
   :id (str "rig-card-badges-" (text/id-text id))
   :hgap 3
   :vgap 2
   :pref-wrap-length (- card-width 12)
   :max-width (- card-width 12)
   :children (cond-> []
               audience? (conj (badge (str "rig-card-badge-audience-" (text/id-text id)) "Audience" :audience
                                      "Scans the audience: vibes keep every cue that reaches it out of their picks unless the vibe allows the audience."))
               true (conj (zone-badge card))
               excluded? (conj (badge (str "rig-card-badge-not-in-all-" (text/id-text id)) "Not in All" :plain
                                      "Excluded from All: cues on All, Left, Right, Center, Odd and Even don't play here.")))})

(defn- card-title [{:keys [id position excluded?] card-name :name}]
  {:fx/type :h-box
   :spacing 6
   :alignment :center-left
   :children [(cond-> {:fx/type :label
                       :id (str "rig-card-number-" (text/id-text id))
                       :text (if position (str position) "–")
                       :min-width :use-pref-size
                       :style "-fx-text-fill: #A0A0A0; -fx-font-size: 12; -fx-font-weight: bold;"}
                (and excluded? (not position))
                (assoc :tooltip {:fx/type :tooltip :text "Not in All or the automatic groups"}))
              {:fx/type :label
               :id (str "rig-card-name-" (text/id-text id))
               :text card-name
               :max-width (- card-width 40)
               :tooltip {:fx/type :tooltip :text (str card-name)}
               :style-class ["label-bold"]}]})

(defn- card-host
  [{:keys [id host-label address-lines enabled?]}]
  (let [[line detail] address-lines]
    {:fx/type :v-box
     :children (cond-> [{:fx/type :h-box
                         :spacing 4
                         :alignment :center-left
                         :children [{:fx/type :label
                                     :id (str "rig-card-address-" (text/id-text id))
                                     :text (or line host-label)
                                     :max-width (- card-width 56)
                                     :tooltip {:fx/type :tooltip :text (str host-label)}
                                     :style-class ["text-small" "label-secondary"]}
                                    {:fx/type :region :h-box/hgrow :always}
                                    {:fx/type applied-value/applied-control
                                     :property :selected
                                     :address [:projector id :enabled?]
                                     :value enabled?
                                     :on-change (fn [on?] {:event/type :projectors/set-enabled
                                                           :projector-id id
                                                           :enabled? on?})
                                     :desc {:fx/type :check-box
                                            :id (str "rig-card-enable-" (text/id-text id))
                                            :text "On"
                                            :min-width :use-pref-size}}]}]
                 detail (conj {:fx/type :label
                               :id (str "rig-card-address-detail-" (text/id-text id))
                               :text detail
                               :max-width (- card-width 12)
                               :tooltip {:fx/type :tooltip :text (str host-label)}
                               :style-class ["text-small" "label-secondary"]}))}))

(def ^:private three-lines
  43)

(defn- card-status
  [{:keys [fx/context card]}]
  (let [id (:id card)
        {:keys [state low?] :as status} (fx/sub-ctx context projector-subs/projector-output-status id)
        {:keys [text tooltip tone]} (card-status-text status card)
        colour (cond
                 (and (= :streaming state) low?) (str "-fx-text-fill: " (css/orange) "; -fx-font-weight: bold;")
                 (= :fault tone) (str "-fx-text-fill: " (css/red) ";")
                 (= :attention tone) (str "-fx-text-fill: " (css/orange) ";"))]
    {:fx/type :h-box
     :spacing 6
     :alignment :top-left
     :children (cond-> [{:fx/type :stack-pane
                         :min-height 14 :pref-height 14 :max-height 14
                         :children [{:fx/type status-dot/status-indicator
                                     :id (str "projector-dot-" (text/id-text id))
                                     :status (case state
                                               :streaming :connected
                                               :starting :connecting
                                               :error :offline
                                               nil)
                                     :size 8}]}]
                 text (conj (cond-> {:fx/type :label
                                     :id (str "projector-status-" (text/id-text id))
                                     :text text
                                     :wrap-text true
                                     :max-width (- card-width 30)
                                     :max-height three-lines
                                     :tooltip {:fx/type :tooltip :text tooltip :wrap-text true :max-width 320}
                                     :style-class ["text-small" "label-secondary"]}
                              colour (assoc :style colour))))}))

(defn- load-meter
  [{:keys [id load pct]}]
  (let [track 46
        level (load-warning/meter-level pct)]
    {:fx/type :label
     :id (str "rig-card-load-" (text/id-text id))
     :content-display :graphic-only
     :padding 0
     :tooltip {:fx/type :tooltip :text (load-warning/meter-tooltip load)}
     :graphic {:fx/type :h-box
               :spacing 4
               :alignment :center-left
               :children [{:fx/type :stack-pane
                           :alignment :center-left
                           :min-width track :pref-width track :max-width track
                           :min-height 6 :pref-height 6 :max-height 6
                           :style-class ["load-meter-track"]
                           :children [{:fx/type :region
                                       :min-width 0
                                       :max-width (* track (min 1.0 (/ pct 100.0)))
                                       :pref-width (* track (min 1.0 (/ pct 100.0)))
                                       :style-class (cond-> ["load-meter"]
                                                      (= :near level) (conj "load-meter-near")
                                                      (= :over level) (conj "load-meter-over"))}]}
                          {:fx/type :label
                           :id (str "rig-card-load-pct-" (text/id-text id))
                           :text (str pct "%")
                           :min-width :use-pref-size
                           :style-class ["text-small" "label-secondary"]}]}}))

(defn- card-load
  [{:keys [fx/context card]}]
  (let [{:keys [id limit] blocked :blocked-areas} card
        {:keys [load] :as l} (fx/sub-ctx context projector-subs/projector-load id)
        pct (when load (load-warning/load-percent load))
        note (load-warning/load-note-text l)]
    {:fx/type :v-box
     :spacing 2
     :children [{:fx/type preview/output-thumbnail
                 :projector-id id
                 :limit limit
                 :blocked blocked
                 :size thumbnail-size
                 :meter (when pct {:fx/type load-meter :id id :load load :pct pct})}
                (update (card-badges card) :children
                        #(into [(cond-> {:fx/type :label
                                         :id (str "rig-card-load-note-" (text/id-text id))
                                         :text (or note "")
                                         :visible (boolean (seq note))
                                         :managed (boolean (seq note))
                                         :min-height 13
                                         :pref-height 13
                                         :max-width (- card-width 12)
                                         :style "-fx-font-size: 10;"
                                         :style-class ["label-secondary"]}
                                  (seq note) (assoc :tooltip {:fx/type :tooltip :text note}))]
                               %))]}))

(defn- card-driver-info
  [{:keys [fx/context id]}]
  (let [text (fx/sub-ctx context projector-subs/projector-driver-info id)]
    (if text
      {:fx/type :label
       :id (str "projector-driver-info-" (text/id-text id))
       :text text
       :wrap-text true
       :max-width (- card-width 12)
       :max-height three-lines
       :tooltip {:fx/type :tooltip :text text :wrap-text true :max-width 320}
       :style "-fx-font-size: 10;"
       :style-class ["label-secondary"]}
      {:fx/type :region :max-height 0 :managed false})))

(defn- card-sections
  [card]
  [(card-title card)
   (card-host card)
   {:fx/type card-status :card card}
   {:fx/type card-driver-info :id (:id card)}
   {:fx/type card-load :card card}])

(defn- card-menu-items
  [{:keys [id host driver device-key enabled? multi-output? identifiable?]} outputting?]
  (cond-> []
    (and (= :idn driver) (not (str/blank? (str host))))
    (conj {:fx/type :menu-item
           :id (str "rig-card-check-" (text/id-text id))
           :text "Check address"
           :on-action {:event/type :projectors/check-address :projector-id id}})
    identifiable? (conj {:fx/type :menu-item
                         :id (str "rig-card-identify-" (text/id-text id))
                         :text "Identify"
                         :disable (not (and outputting? enabled?))
                         :on-action {:event/type :projectors/identify :projector-id id}})
    multi-output? (conj {:fx/type :menu-item
                         :id (str "rig-card-enable-all-" (text/id-text id))
                         :text (str "Turn on every output of " (or device-key host))
                         :on-action (if device-key
                                      {:event/type :projectors/enable-device :driver driver
                                       :device-key device-key :enabled? true}
                                      {:event/type :projectors/enable-all-by-ip :address host})})
    (not enabled?) (conj {:fx/type :menu-item
                          :id (str "rig-card-forget-" (text/id-text id))
                          :text "Forget this laser…"
                          :on-action {:event/type :rig/request-forget :projector-id id}})))

(defn- drag-payload? [payload]
  (keyword? (:projector-id payload)))

(defn- side-of
  [^DragEvent e]
  (let [^Node card (.getSource e)]
    (if (< (.getX e) (/ (.getWidth (.getLayoutBounds card)) 2)) :before :after)))

(defn- focus-strip!
  [^Node node]
  (when-let [^Node n (u/seek #(= "rig-strip" (.getId ^Node %)) (keys/lineage node))]
    (.requestFocus n)))

(defn- rig-card
  [{:keys [fx/context card drop-mark outputting?]}]
  (let [{:keys [id selected? enabled?]} card
        low? (:low? (fx/sub-ctx context projector-subs/projector-load id))
        side (when (= id (:projector-id drop-mark)) (:side drop-mark))
        bar (fn [s] {:fx/type :region
                     :id (str "rig-drop-bar-" (name s) "-" (text/id-text id))
                     :min-width 3 :pref-width 3 :max-width 3
                     :visible (= side s)
                     :style (str "-fx-background-color: " (css/blue) "; -fx-background-radius: 2;")})]
    {:fx/type :label
     :content-display :graphic-only
     :padding 0
     :wrap-text true
     :context-menu {:fx/type :context-menu
                    :items (card-menu-items card outputting?)}
     :graphic {:fx/type :h-box
               :spacing 2
               :children [(bar :before)
                          {:fx/type :v-box
                           :id (str "rig-card-" (text/id-text id))
                           :style-class (cond-> ["rig-card"] low? (conj "rig-card-low"))
                           :min-width card-width
                           :pref-width card-width
                           :max-width card-width
                           :spacing 2
                           :padding 6
                           :opacity (if enabled? 1.0 0.55)
                           :style (str "-fx-background-color: #2D2D2D; -fx-background-radius: 6; -fx-border-radius: 6; -fx-cursor: hand; "
                                       (cond
                                         low? ""
                                         selected? (str "-fx-border-color: " (css/selection-bg) "; -fx-border-width: 2;")
                                         :else "-fx-border-color: #3D3D3D; -fx-border-width: 1;"))
                           :on-mouse-clicked (fn [^MouseEvent e]
                                               (when (= MouseButton/PRIMARY (.getButton e))
                                                 (focus-strip! (.getSource e))
                                                 (events/dispatch! {:event/type :projectors/select-projector
                                                                    :projector-id id})))
                           :on-drag-detected (fn [^MouseEvent e]
                                               (dd/start-drag! (.getSource e) :rig-card {:projector-id id} [TransferMode/MOVE])
                                               (.consume e))
                           :on-drag-done (fn [^DragEvent e] (dd/end-drag! (.getSource e)))
                           :on-drag-over (fn [^DragEvent e]
                                           (when (dd/has-payload? (.getDragboard e) :rig-card)
                                             (.acceptTransferModes e (into-array TransferMode [TransferMode/MOVE]))
                                             (let [s (side-of e)]
                                               (when-not (= {:projector-id id :side s} drop-mark)
                                                 (events/dispatch! {:event/type :rig/drag-over :projector-id id :side s}))))
                                           (.consume e))
                           :on-drag-exited (fn [_] (events/dispatch! {:event/type :rig/drag-exit}))
                           :on-drag-dropped (fn [^DragEvent e]
                                              (if-let [{from :projector-id} (dd/read-payload e :rig-card drag-payload?)]
                                                (do (events/dispatch! {:event/type :rig/move-projector
                                                                       :projector-id from :target id :side (side-of e)})
                                                    (.setDropCompleted e true))
                                                (.setDropCompleted e false))
                                              (.consume e))
                           :children (filterv some? (card-sections card))}
                          (bar :after)]}}))

(defn- neighbour
  [ids selected delta]
  (let [i (.indexOf ^java.util.List ids selected)]
    (cond
      (empty? ids) nil
      (neg? i) (if (neg? delta) (peek ids) (first ids))
      :else (get ids (+ i (if (neg? delta) -1 1))))))

(defn- key-filter
  [ids selected]
  (fn [^javafx.event.Event e]
    (let [code (when (= KeyEvent/KEY_PRESSED (.getEventType e)) (.getCode ^KeyEvent e))]
      (when (and (#{KeyCode/LEFT KeyCode/RIGHT} code) (not (keys/typing-target? e)))
        (let [delta (if (= KeyCode/LEFT code) -1 1)]
          (if (.isAltDown ^KeyEvent e)
            (when selected
              (events/dispatch! {:event/type :rig/nudge-projector :projector-id selected :delta delta}))
            (when-let [next-id (neighbour ids selected delta)]
              (events/dispatch! {:event/type :projectors/select-projector :projector-id next-id}))))
        (.consume e)))))

(defn- move-button [{:keys [id text tooltip disable selected delta]}]
  {:fx/type :button
   :id id
   :text text
   :disable disable
   :tooltip {:fx/type :tooltip :text tooltip}
   :min-width :use-pref-size
   :style-class ["btn-sm"]
   :on-action {:event/type :rig/nudge-projector :projector-id selected :delta delta}})

(defn- order-buttons
  [ids selected]
  (let [i (.indexOf ^java.util.List ids selected)
        n (count ids)]
    {:fx/type :v-box
     :fx/key :order-buttons
     :grid-pane/column 0
     :grid-pane/row 0
     :spacing 6
     :min-width 104
     :padding {:top 6}
     :visible (pos? n)
     :managed (pos? n)
     :children [{:fx/type :label :text "ORDER" :style-class ["header-section"]}
                {:fx/type :h-box
                 :spacing 4
                 :children [(move-button {:id "rig-move-left-button" :text "◀" :tooltip "Move the selected laser left (Alt+←)"
                                          :disable (not (pos? i)) :selected selected :delta -1})
                            (move-button {:id "rig-move-right-button" :text "▶" :tooltip "Move the selected laser right (Alt+→)"
                                          :disable (not (and (>= i 0) (< i (dec n)))) :selected selected :delta 1})]}]}))

(defn- cards-height
  [n detail-line?]
  (+ 72 6 thumbnail-size 2 18 (if detail-line? 14 0) (if (> n 6) 8 0)))

(defn- strip-height
  [rows n detail-line?]
  (+ (cards-height n detail-line?) (* 17 rows) 38))

(defn- fit-to-cards!
  [^ScrollPane pane]
  (let [fit! (fn []
               (when-let [^GridPane grid (.getContent pane)]
                 (let [insets (.getInsets pane)
                       row (transduce (comp (filter #(.isManaged ^Node %))
                                            (filter #(zero? (or (GridPane/getRowIndex %) 0)))
                                            (map (fn [^Node c] (.prefHeight c (.prefWidth c -1)))))
                                      max 0.0 (.getChildren grid))
                       grid-insets (.getInsets grid)
                       hbar (if (> (.prefWidth grid -1) (.getWidth (.getViewportBounds pane))) 8.0 0.0)
                       around (+ (.getTop insets) (.getBottom insets) hbar)
                       lo (Math/ceil (+ row (.getTop grid-insets) (.getBottom grid-insets) around))
                       hi (max lo (Math/ceil (+ (.prefHeight grid -1) around)))]
                   (when (or (not= lo (.getMinHeight pane)) (not= hi (.getMaxHeight pane)))
                     (.setMinHeight pane lo)
                     (.setMaxHeight pane hi)))))
        on-layout (reify ChangeListener (changed [_ _ _ _] (Platform/runLater fit!)))]
    (when-let [^Region grid (.getContent pane)]
      (.addListener (.layoutBoundsProperty grid) on-layout))
    (.addListener (.contentProperty pane)
                  (reify ChangeListener
                    (changed [_ _ old new]
                      (some-> ^Region old .layoutBoundsProperty (.removeListener on-layout))
                      (some-> ^Region new .layoutBoundsProperty (.addListener on-layout)))))))

(defn rig-strip
  "◀ ▶ and the cards, with the group rows under them, in one scroll pane, above the
   inspector's divider."
  [{:keys [fx/context]}]
  (let [cards (fx/sub-ctx context projector-subs/rig-cards)
        matrix (fx/sub-ctx context projector-subs/rig-matrix)
        drop-mark (fx/sub-val context get-in [:rig-ui :drop])
        outputting? (boolean (fx/sub-val context get-in [:backend :streaming :running?]))
        ids (mapv :id cards)
        selected (some #(when (:selected? %) (:id %)) cards)
        n (count ids)
        detail-line? (boolean (some (comp second :address-lines) cards))]
    {:fx/type fx/ext-on-instance-lifecycle
     :on-created (fn [^ScrollPane pane]
                   (keys/claim-keys! (.getContent pane) #{:left :right})
                   (fit-to-cards! pane))
     :desc
     {:fx/type :scroll-pane
      :id "rig-strip-scroll"
      :vbar-policy :as-needed
      :hbar-policy :as-needed
      :min-height (cards-height n detail-line?)
      :max-height (strip-height (count (:rows matrix)) n detail-line?)
      :style-class ["scroll-pane-dark"]
      :content {:fx/type :grid-pane
                :id "rig-strip"
                :focus-traversable true
                :hgap 4
                :vgap 0
                :padding 4
                :event-filter (key-filter ids selected)
                :children (-> [(order-buttons ids selected)]
                              (into (map-indexed (fn [k card]
                                                   {:fx/type rig-card
                                                    :fx/key (:id card)
                                                    :grid-pane/column (inc k)
                                                    :grid-pane/row 0
                                                    :grid-pane/valignment :top
                                                    :grid-pane/margin {:bottom 8}
                                                    :card card
                                                    :drop-mark drop-mark
                                                    :outputting? outputting?}))
                                    cards)
                              (into (group-matrix/rows matrix cards)))}}}))
