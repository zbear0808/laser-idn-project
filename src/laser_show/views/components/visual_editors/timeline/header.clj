(ns laser-show.views.components.visual-editors.timeline.header
  "Track header column of the timeline editor (220 px).
   
   Rows come from laser-show.timeline.layout/rows, the same rows the lane
   canvas draws, so every header is exactly as tall as its lane. The rows sit
   in a clipped pane translated by the viewport's vertical scroll.
   
   Each row: colour strip, indent, folder chevron, name (double-click to
   rename), Target chip (click for the Target menu, zones plan Z4), mute
   toggle. Right-click for rename / mute / Target / colour / add track
   inside / delete. Rows drag to reorder
   through the shared list drag-and-drop (:list/perform-drop ->
   :timeline/update-tracks). Presets and effects dragged from the browser
   drop on a row too (bank-drop-target!, rules in timeline.drop)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.list-dnd :as list-dnd]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.visual-editors.timeline.drop :as drop])
  (:import [javafx.css PseudoClass]
           [javafx.event EventHandler EventType]
           [javafx.scene Node]
           [javafx.scene.input DragEvent KeyCode KeyEvent MouseButton MouseEvent TransferMode]
           [javafx.scene.layout Region]
           [javafx.scene.shape Rectangle]))

(defn- apply-op! [show-id op]
  (events/dispatch! {:event/type :timeline/apply-op :show-id show-id :op op}))

(defn- track-on-set
  [show-id r]
  {:event/type :timeline/set-track-target :show-id show-id :track-id (:id r)})

(defn- target-menu-items
  [{:keys [show-id explain menu-ctx]} r]
  (target-control/menu-items
   (target-control/menu-model (assoc menu-ctx
                                     :scope :track
                                     :own (get-in r [:track :target])
                                     :inherited (get-in explain [:track-inherits (:id r)])))
   (track-on-set show-id r)))

(defn- records-menu
  [show-id idx r]
  (let [input (set (get-in r [:track :record :input]))]
    {:fx/type :menu
     :id (str "timeline-track-records-" idx)
     :text "Records"
     :items (mapv (fn [role]
                    {:fx/type :check-menu-item
                     :id (str "timeline-track-records-" idx "-" (name role))
                     :text (recording/role-names role)
                     :selected (contains? input role)
                     :on-action {:event/type :recording/set-input :show-id show-id :track-id (:id r)
                                 :role role :on? (not (contains? input role))}})
                  recording/roles)}))

(defn- op-event [show-id op]
  {:event/type :timeline/apply-op :show-id show-id :op op})

(defn- take-menu-items
  [show-id r]
  (let [track-id (:id r)
        takes? (seq (get-in r [:track :takes]))
        shown? (and takes? (get-in r [:track :takes-shown?]))]
    (cond-> []
      takes? (conj {:fx/type :menu-item
                    :text (if shown? "Hide Take Lanes" "Show Take Lanes")
                    :on-action (op-event show-id {:op :show-takes :track-id track-id :shown? (not shown?)})})
      true (conj {:fx/type :menu-item
                  :text "Insert Take Lane"
                  :on-action (op-event show-id {:op :insert-take :track-id track-id})})
      takes? (conj {:fx/type :menu-item
                    :text "Delete Unused Take Lanes"
                    :on-action (op-event show-id {:op :delete-takes :track-id track-id :unused? true})}
                   {:fx/type :menu-item
                    :text "Delete All Take Lanes"
                    :on-action (op-event show-id {:op :delete-takes :track-id track-id})}))))

(defn- mute-item [show-id r]
  (let [muted? (true? (get-in r [:track :muted?]))]
    {:fx/type :menu-item
     :text (if muted? "Unmute" "Mute")
     :on-action (op-event show-id {:op :set-track-muted :track-id (:id r) :muted? (not muted?)})}))

(defn- colour-menu [show-id r]
  {:fx/type :menu
   :text "Colour"
   :items (mapv (fn [hex]
                  {:fx/type :menu-item
                   :text hex
                   :graphic {:fx/type :region
                             :min-width 12 :min-height 12
                             :style (str "-fx-background-color: " hex "; -fx-background-radius: 6;")}
                   :on-action (op-event show-id {:op :set-track-color :track-id (:id r) :color hex})})
                model/track-palette)})

(defn- delete-item [show-id r]
  {:fx/type :menu-item
   :text (if (= :folder (:kind r)) "Delete Folder" "Delete Track")
   :on-action (op-event show-id {:op :delete-tracks :track-ids #{(:id r)}})})

(defn- curve-context-menu [show-id r]
  {:fx/type :context-menu
   :items [(mute-item show-id r) (colour-menu show-id r) {:fx/type :separator-menu-item} (delete-item show-id r)]})

(defn- fader-curve-items
  [show-id fader-curves r]
  (into [{:fx/type :separator-menu-item}]
        (map (fn [[slot label]]
               {:fx/type :menu-item
                :id (str "timeline-track-add-curve-" (name slot))
                :text (str "Add " label " Curve")
                :disable (contains? fader-curves slot)
                :on-action (op-event show-id {:op :add-fader-curve :track-id (:id r) :slot slot})}))
        (sort automation/fader-slots)))

(defn- context-menu [{:keys [show-id swap-state fader-curves] :as props} idx r]
  (let [folder? (= :folder (:kind r))]
    {:fx/type :context-menu
     :items (cond-> [{:fx/type :menu-item
                      :text "Rename"
                      :on-action (fn [_] (swap-state assoc :renaming-id (:id r)))}
                     (mute-item show-id r)
                     {:fx/type :menu
                      :text "Target"
                      :items (target-menu-items props r)}]
              (not folder?)
              (conj (records-menu show-id idx r)
                    (colour-menu show-id r)
                    {:fx/type :separator-menu-item})
              (not folder?)
              (into (take-menu-items show-id r))
              (not folder?)
              (into (fader-curve-items show-id fader-curves r))
              folder?
              (conj {:fx/type :menu-item
                     :text "Add Track Inside"
                     :on-action (op-event show-id {:op :add-track :parent-id (:id r)})})
              true
              (conj {:fx/type :separator-menu-item}
                    (delete-item show-id r)))}))

(defn- name-node [{:keys [show-id renaming-id swap-state]} r]
  (let [track (:track r)
        folder? (= :folder (:kind r))]
    (if (= renaming-id (:id r))
      {:fx/type :text-field
       :id "timeline-track-rename"
       :text (:name track "")
       :style-class ["text-field" "tl-header-name-input"]
       :h-box/hgrow :always
       :on-action (fn [^javafx.event.ActionEvent e]
                    (let [text (.getText ^javafx.scene.control.TextField (.getSource e))]
                      (when (seq text)
                        (apply-op! show-id {:op :rename-track :track-id (:id r) :name text}))
                      (swap-state assoc :renaming-id nil)))
       :on-key-pressed (fn [^KeyEvent e]
                         (when (= KeyCode/ESCAPE (.getCode e))
                           (.consume e)
                           (swap-state assoc :renaming-id nil)))}
      {:fx/type :label
       :text (cond-> (:name track (if folder? "Folder" "Track"))
               folder? (#(.toUpperCase ^String %)))
       :style-class (cond-> ["tl-header-name"]
                      folder? (conj "tl-header-name-folder")
                      (:muted? r) (conj "tl-header-name-muted"))
       :max-width Double/MAX_VALUE
       :h-box/hgrow :always
       :min-width 0})))

(defn- target-chip
  [{:keys [show-id explain]} idx r]
  {:fx/type target-control/target-chip
   :id (str "timeline-track-target-" idx)
   :scope :track
   :own (get-in r [:track :target])
   :inherited (get-in explain [:track-inherits (:id r)])
   :on-set (track-on-set show-id r)
   :compact? true
   :tooltip (if (= :folder (:kind r))
              "Where this folder's clips go, unless a track or a clip in it sets its own"
              "Where this track's clips go, unless a clip sets its own")})

(def ^:private drop-target-class (PseudoClass/getPseudoClass "drop-target"))

(defn- header-drop
  [^Node node ^DragEvent e]
  (when-let [payload (dd/read-payload e :bank-item drop/valid-payload?)]
    (let [{:keys [show-id track-id]} (.getUserData node)]
      (drop/drop-target payload {:type :header :track-id track-id} {:show-id show-id}))))

(defn- track-list
  [^Node node]
  (when-let [show-id (:show-id (.getUserData node))]
    {:component-id [:timeline-tracks show-id]
     :items-path (conj (shows/show-path show-id) :tracks)
     :on-change-event :timeline/update-tracks
     :on-change-params {:show-id show-id}}))

(defn- bank-drop-target!
  [^Node node]
  (let [on! (fn [^EventType type f]
              (.addEventHandler node type (reify EventHandler (handle [_ e] (f e)))))
        mark! #(.pseudoClassStateChanged node drop-target-class (boolean %))
        bank? #(dd/has-payload? (.getDragboard ^DragEvent %) :bank-item)]
    (on! DragEvent/DRAG_OVER
         (fn [^DragEvent e]
           (when (bank? e)
             (let [t (header-drop node e)]
               (when t (.acceptTransferModes e (into-array TransferMode [TransferMode/COPY])))
               (mark! t)
               (.consume e)))))
    (on! DragEvent/DRAG_EXITED (fn [_] (mark! false)))
    (on! DragEvent/DRAG_DROPPED
         (fn [^DragEvent e]
           (when (bank? e)
             (let [t (header-drop node e)]
               (mark! false)
               (when t (events/dispatch! (:event t)))
               (.setDropCompleted e (some? t))
               (.consume e)))))))

(defn- arm-tip [input recording? armed?]
  (cond
    (empty? input) "Arm: choose what this track records first (right-click ▸ Records)"
    recording? "Recording: the armed tracks are fixed until it stops"
    armed? "Armed: Record records this track"
    :else "Arm this track to record"))

(defn- arm-button
  [{:keys [show-id armed recording?]} idx r]
  (let [input (get-in r [:track :record :input])
        armed? (contains? armed (:id r))
        tip (arm-tip input recording? armed?)]
    {:fx/type :label
     :id (str "timeline-track-arm-hint-" idx)
     :content-display :graphic-only
     :padding 0
     :tooltip {:fx/type :tooltip :text tip}
     :graphic {:fx/type :toggle-button
               :text "●"
               :id (str "timeline-track-arm-" idx)
               :style-class ["toggle-button" "tl-mute" "tl-arm"]
               :focus-traversable false
               :selected armed?
               :disable (boolean (or (empty? input) recording?))
               :tooltip {:fx/type :tooltip :text tip}
               :on-action {:event/type :recording/arm :show-id show-id :track-id (:id r) :armed? (not armed?)}}}))

(defn- lane-kind-label
  [id style text]
  {:fx/type :label
   :id id
   :text text
   :style-class ["tl-lane-kind" style]
   :max-width Double/MAX_VALUE
   :h-box/hgrow :always
   :min-width 0})

(defn re-enable-button
  "A Re-Enable Automation button: a plain :button, lit (.tl-re-enable-lit)
   while lit?, else disabled, so a click the app refuses leaves it as the
   state says. style-class its look (the lane's .tl-mute, the toolbar's
   .tl-icon-button), size its icon's."
  [{:keys [id lit? style-class size tooltip on-action]}]
  {:fx/type :button
   :id id
   :style-class (cond-> style-class lit? (conj "tl-re-enable-lit"))
   :focus-traversable false
   :min-width :use-pref-size
   :disable (not lit?)
   :graphic {:fx/type fa/icon :name :arrow-rotate-left :size size}
   :tooltip {:fx/type :tooltip :text tooltip}
   :on-action on-action})

(defn automation-arm-toggle
  "Automation Arm (#timeline-automation-arm, Ableton's Control Bar toggle,
   P4 of plans/2026-12-04-param-automation): while it is on, Record
   records every parameter of the show's effects a hand moves
   (timeline.param-recording), a track armed or not. Lit red while on, as
   ● is. Session state, kept over New and Open, never saved."
  [{:keys [fx/context]}]
  (let [on? (boolean (:automation-arm? (fx/sub-ctx context subs/recording-settings)))]
    {:fx/type :toggle-button
     :id "timeline-automation-arm"
     :style-class ["toggle-button" "tl-toggle" "tl-automation-arm"]
     :focus-traversable false
     :min-width :use-pref-size
     :selected on?
     :graphic {:fx/type fa/icon :name :bezier-curve :size 11}
     :tooltip {:fx/type :tooltip :text (str "Automation Arm: record parameter moves" (if on? " (on)" " (off)"))}
     :on-action {:event/type :recording/set-option :key :automation-arm? :toggle? true}}))

(defn- lane-re-enable
  [show-id id row]
  (let [[effect-id k] (layout/row-param row)]
    (re-enable-button {:id id :lit? true :style-class ["button" "tl-mute"] :size 10
                       :tooltip "Overridden by hand: click to play the automation again"
                       :on-action (op-event show-id {:op :re-enable-automation :effect-instance-id effect-id :param-key k})})))

(defn- header-row
  [{:keys [show-id selected-track-id swap-state] :as props} idx r]
  (let [folder? (= :folder (:kind r))
        selected? (= selected-track-id (:id r))
        track-id (:id r)]
    {:fx/type fx/ext-on-instance-lifecycle
     :fx/key track-id
     :on-created (fn [node]
                   (let [address #(track-list node)]
                     (list-dnd/setup-drag-source! node track-id address)
                     (list-dnd/setup-drag-target! node track-id folder? address))
                   (bank-drop-target! node))
     :desc
     {:fx/type :label
      :id (str "timeline-track-header-" idx)
      :user-data {:show-id show-id :track-id track-id}
      :content-display :graphic-only
      :padding 0
      :min-height (:h r) :pref-height (:h r) :max-height (:h r)
      :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
      :max-width (:header-w layout/metrics)
      :context-menu (if (:curve r) (curve-context-menu show-id r) (context-menu props idx r))
      :graphic
      {:fx/type :h-box
      :style-class (cond-> ["tl-header-row"]
                     folder? (conj "tl-header-row-folder")
                     selected? (conj "tl-header-row-selected"))
      :min-height (:h r) :pref-height (:h r) :max-height (:h r)
      :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
      :on-mouse-clicked (fn [^MouseEvent e]
                          (when (= MouseButton/PRIMARY (.getButton e))
                            (if (= 2 (.getClickCount e))
                              (swap-state assoc :renaming-id track-id)
                              (events/dispatch! {:event/type :timeline/select-track
                                                 :show-id show-id :track-id track-id}))))
      :children
      (filterv some?
               [{:fx/type :region
                 :min-width 4 :pref-width 4 :max-width 4
                 :max-height Double/MAX_VALUE
                 :style (str "-fx-background-color: " (or (:color r) "#555555") ";")}
                {:fx/type :region
                 :min-width (* (:indent-px layout/metrics) (:depth r))
                 :pref-width (* (:indent-px layout/metrics) (:depth r))}
                (if folder?
                  {:fx/type :button
                   :style-class ["button" "tl-chevron"]
                   :focus-traversable false
                   :graphic {:fx/type fa/icon
                             :name (if (get-in r [:track :collapsed?]) :chevron-right :chevron-down)
                             :size 10}
                   :tooltip {:fx/type :tooltip :text (if (get-in r [:track :collapsed?]) "Expand" "Collapse")}
                   :on-action (fn [_]
                                (apply-op! show-id {:op :set-collapsed :track-id track-id
                                                    :collapsed? (not (get-in r [:track :collapsed?]))}))}
                  {:fx/type :region :min-width 6 :pref-width 6})
                (if (:curve r)
                  (lane-kind-label (str "timeline-lane-kind-" idx) "tl-lane-kind-track" (:label r))
                  (name-node props r))
                (when (:off? r)
                  (lane-re-enable show-id (str "timeline-lane-re-enable-" idx) r))
                (when-not (:curve r)
                  (target-chip props idx r))
                (when (and (not folder?) (seq (get-in r [:track :takes])))
                  (let [shown? (true? (get-in r [:track :takes-shown?]))]
                    {:fx/type :toggle-button
                     :text "≡"
                     :id (str "timeline-track-takes-" idx)
                     :style-class ["toggle-button" "tl-mute"]
                     :focus-traversable false
                     :selected shown?
                     :tooltip {:fx/type :tooltip :text (if shown? "Hide take lanes" "Show take lanes")}
                     :on-action (op-event show-id {:op :show-takes :track-id track-id :shown? (not shown?)})}))
                (when-not (or folder? (:curve r))
                  (arm-button props idx r))
                {:fx/type :toggle-button
                 :text "M"
                 :id (str "timeline-track-mute-" idx)
                 :style-class ["toggle-button" "tl-mute"]
                 :focus-traversable false
                 :selected (true? (get-in r [:track :muted?]))
                 :tooltip {:fx/type :tooltip :text "Mute"}
                 :on-action (fn [_]
                              (apply-op! show-id {:op :set-track-muted :track-id track-id
                                                  :muted? (not (true? (get-in r [:track :muted?])))}))}])}}}))

(defn- take-name-node
  [{:keys [show-id renaming-id swap-state]} r label]
  (if (= renaming-id (:id r))
    {:fx/type :text-field
     :id "timeline-take-rename"
     :text (or (get-in r [:take :name]) label)
     :style-class ["text-field" "tl-header-name-input"]
     :h-box/hgrow :always
     :on-action (fn [^javafx.event.ActionEvent e]
                  (let [text (.getText ^javafx.scene.control.TextField (.getSource e))]
                    (events/dispatch! (op-event show-id {:op :rename-take :track-id (:track-id r)
                                                         :take-id (:take-id r) :name text}))
                    (swap-state assoc :renaming-id nil)))
     :on-key-pressed (fn [^KeyEvent e]
                       (when (= KeyCode/ESCAPE (.getCode e))
                         (.consume e)
                         (swap-state assoc :renaming-id nil)))}
    {:fx/type :label
     :text label
     :style-class (cond-> ["tl-header-name" "tl-header-name-take"]
                    (:muted? r) (conj "tl-header-name-muted"))
     :max-width Double/MAX_VALUE
     :h-box/hgrow :always
     :min-width 0}))

(defn- take-context-menu
  [{:keys [show-id swap-state]} r last-lane]
  (let [{:keys [track-id take-id lane]} r
        op (fn [o] (op-event show-id (assoc o :track-id track-id :take-id take-id)))]
    {:fx/type :context-menu
     :items [{:fx/type :menu-item
              :text "Rename"
              :on-action (fn [_] (swap-state assoc :renaming-id (:id r)))}
             {:fx/type :menu-item
              :text "Audition"
              :on-action {:event/type :timeline/audition-take :show-id show-id :track-id track-id :take-id take-id}}
             {:fx/type :menu-item
              :text "Use Whole Take"
              :on-action (op {:op :comp})}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item
              :text "Duplicate"
              :on-action (op {:op :duplicate-take})}
             {:fx/type :menu-item
              :text "Insert Take Lane"
              :on-action (op {:op :insert-take})}
             {:fx/type :menu-item
              :text "Move Up"
              :disable (zero? (long lane))
              :on-action (op {:op :move-take :to (dec (long lane))})}
             {:fx/type :menu-item
              :text "Move Down"
              :disable (>= (long lane) (long last-lane))
              :on-action (op {:op :move-take :to (inc (long lane))})}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item
              :text "Delete Take"
              :on-action (op {:op :delete-take})}]}))

(defn- take-header-row
  [{:keys [show-id swap-state audition] :as props} r]
  (let [{:keys [track-id take-id index lane]} r
        takes (get-in props [:takes-of track-id])
        label (takes/take-name takes take-id)
        auditioned? (= take-id (get audition track-id))
        row-id (:id r)]
    {:fx/type :label
     :fx/key row-id
     :id (str "timeline-take-header-" index "-" lane)
     :content-display :graphic-only
     :padding 0
     :min-height (:h r) :pref-height (:h r) :max-height (:h r)
     :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
     :max-width (:header-w layout/metrics)
     :context-menu (take-context-menu props r (dec (count takes)))
     :graphic
     {:fx/type :h-box
      :style-class ["tl-header-row" "tl-header-row-take"]
      :min-height (:h r) :pref-height (:h r) :max-height (:h r)
      :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
      :on-mouse-clicked (fn [^MouseEvent e]
                          (when (and (= MouseButton/PRIMARY (.getButton e)) (= 2 (.getClickCount e)))
                            (swap-state assoc :renaming-id row-id)))
      :children
      [{:fx/type :region
        :min-width 4 :pref-width 4 :max-width 4
        :max-height Double/MAX_VALUE
        :style (str "-fx-background-color: " (:color r) "; -fx-opacity: 0.5;")}
       {:fx/type :region
        :min-width (* (:indent-px layout/metrics) (:depth r))
        :pref-width (* (:indent-px layout/metrics) (:depth r))}
       (take-name-node props r label)
       {:fx/type :toggle-button
        :text "▶"
        :id (str "timeline-take-audition-" index "-" lane)
        :style-class ["toggle-button" "tl-mute"]
        :focus-traversable false
        :selected auditioned?
        :tooltip {:fx/type :tooltip :text (if auditioned? "Stop auditioning" "Audition: play this take in place of the main lane")}
        :on-action {:event/type :timeline/audition-take :show-id show-id :track-id track-id :take-id take-id}}]}}))

(defn- envelope-header-row
  [{:keys [show-id]} r]
  {:fx/type :h-box
   :fx/key (:id r)
   :style-class ["tl-header-row" "tl-header-row-envelope"]
   :min-height (:h r) :pref-height (:h r) :max-height (:h r)
   :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
   :max-width (:header-w layout/metrics)
   :children
   (filterv some?
   [{:fx/type :region
     :min-width (+ 4 (* (:indent-px layout/metrics) (inc (long (:depth r)))))
     :pref-width (+ 4 (* (:indent-px layout/metrics) (inc (long (:depth r)))))}
    (lane-kind-label "timeline-lane-kind-envelope" "tl-lane-kind-clip" (:label r))
    (when (:off? r)
      (lane-re-enable show-id "timeline-lane-re-enable" r))
    {:fx/type :button
     :id "timeline-envelope-close"
     :text "×"
     :style-class ["button" "tl-mute"]
     :focus-traversable false
     :tooltip {:fx/type :tooltip :text "Close this automation lane"}
     :on-action {:event/type :timeline/close-envelope :show-id show-id}}])})

(defn header-column
  "Props: :rows :view :show-id :tracks :selected-track-id :explain (how
   the show's levels resolve: subs/target-explain) :renaming-id
   :swap-state :on-scroll :audition (the audible one, takes/audible).
   Track and folder rows' ids end in the row's :index, take rows' in the
   track's :index and the lane's place. A curve track's row shows its lane
   label (#timeline-lane-kind-<index>, \"Track · Set Hue · Hue\") for its
   name, and no target or arm; a clip envelope's row (:kind :envelope)
   its label (#timeline-lane-kind-envelope) and a close button
   (#timeline-envelope-close). While a lane's parameter is overridden by
   hand (:off?) it shows a lit Re-Enable (#timeline-lane-re-enable-<index>
   on a curve track, #timeline-lane-re-enable on an envelope). The corner
   beside Add track holds Automation Arm (automation-arm-toggle) and the
   show's Re-Enable Automation (#timeline-re-enable-automation), lit while
   any parameter is overridden, else disabled, as Ableton's Control Bar
   holds the two side by side."
  [{:keys [fx/context rows view show-id on-scroll] :as props}]
  (let [props (assoc props
                     :takes-of (into {} (keep #(when (= :track (:kind %)) [(:id %) (get-in % [:track :takes])])) rows)
                     :fader-curves (into #{} (keep #(get-in % [:curve :slot])) rows)
                     :menu-ctx (target-control/menu-context context)
                     :armed (fx/sub-ctx context subs/armed-tracks show-id)
                     :recording? (= show-id (:show-id (fx/sub-ctx context subs/recording-status))))]
    {:fx/type :v-box
     :style-class "tl-header-column"
     :children
     [{:fx/type :h-box
       :style-class "tl-header-corner"
       :children [{:fx/type :label :text "TRACKS" :style-class "tl-section-label"}
                  {:fx/type :region :h-box/hgrow :always}
                  {:fx/type automation-arm-toggle}
                  (let [overridden? (boolean (seq (fx/sub-ctx context subs/overridden-params show-id)))]
                    (re-enable-button
                     {:id "timeline-re-enable-automation" :lit? overridden?
                      :style-class ["button" "tl-icon-button"] :size 11
                      :tooltip (if overridden?
                                 "Re-Enable Automation: play every curve you overrode by hand again"
                                 "Re-Enable Automation: nothing is overridden")
                      :on-action (op-event show-id {:op :re-enable-all-automation})}))
                  {:fx/type :button
                   :id "timeline-header-add-track"
                   :style-class ["button" "tl-icon-button"]
                   :focus-traversable false
                   :tooltip {:fx/type :tooltip :text "Add track"}
                   :graphic {:fx/type fa/icon :name :plus :size 11}
                   :on-action {:event/type :timeline/add-track :show-id show-id}}]}
      {:fx/type fx/ext-on-instance-lifecycle
       :v-box/vgrow :always
       :on-created (fn [^Region pane]
                     (let [clip (Rectangle.)]
                       (.bind (.widthProperty clip) (.widthProperty pane))
                       (.bind (.heightProperty clip) (.heightProperty pane))
                       (.setClip pane clip))
                     (list-dnd/setup-container-drop-target! pane #(track-list pane)))
       :desc {:fx/type :pane
              :min-height 0
              :pref-height 0
              :user-data {:show-id show-id}
              :on-scroll on-scroll
              :children [{:fx/type :v-box
                          :spacing (:row-gap layout/metrics)
                          :translate-y (- (double (:scroll-y view)))
                          :pref-width (:header-w layout/metrics)
                          :children (mapv (fn [r]
                                            (case (:kind r)
                                              :take (take-header-row props r)
                                              :envelope (envelope-header-row props r)
                                              (header-row props (:index r) r)))
                                          rows)}]}}]}))
