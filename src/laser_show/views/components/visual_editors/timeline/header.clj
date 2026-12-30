(ns laser-show.views.components.visual-editors.timeline.header
  "The timeline's 220 px track header column, its rows layout/rows (so each is as tall
   as its lane), scrolled with the viewport. Each row: colour, indent, chevron, name
   (double-click renames), Target chip, mute; a right-click menu; rows drag to reorder
   (:timeline/update-tracks), and bank items drop on them (timeline.drop)."
  (:require [cljfx.api :as fx]
            [cljfx.fx.node :as fx.node]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.effects :as effects]
            [laser-show.events.core :as events]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.list-dnd :as list-dnd]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.visual-editors.timeline.add-automation :as add-automation]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]
            [laser-show.views.components.visual-editors.timeline.viewport :as viewport])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.css PseudoClass]
           [javafx.event EventHandler EventType]
           [javafx.scene Node]
           [javafx.scene.control TextField]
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

(defn- group-item [show-id r]
  (if (= :folder (:kind r))
    {:fx/type :menu-item
     :id "timeline-track-ungroup"
     :text (str "Ungroup Folder (" (shortcuts/shortcut-text-with :g {:shift? true}) ")")
     :on-action (op-event show-id {:op :ungroup-track :track-id (:id r)})}
    {:fx/type :menu-item
     :id "timeline-track-group"
     :text (str "Group Track (" (shortcuts/shortcut-text :g) ")")
     :on-action {:event/type :timeline/group-selected-tracks :show-id show-id :track-id (:id r)}}))

(defn- master-lane-items
  [show-id]
  (into [{:fx/type :separator-menu-item}]
        (map (fn [[slot label]]
               {:fx/type :menu-item
                :id (str "timeline-track-show-master-" (name slot))
                :text (str "Show Master " label " Lane")
                :on-action {:event/type :timeline/show-master-lane :show-id show-id :slot slot}}))
        (sort automation/fader-slots)))

(defn- context-menu [{:keys [show-id swap-state] :as props} idx r]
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
              (into (master-lane-items show-id))
              folder?
              (conj {:fx/type :menu-item
                     :text "Add Track Inside"
                     :on-action (op-event show-id {:op :add-track :parent-id (:id r)})})
              true
              (conj (group-item show-id r)
                    {:fx/type :separator-menu-item}
                    (delete-item show-id r)))}))

(defn- rename-done!
  [^TextField field]
  (.put (.getProperties field) ::done true))

(defn- rename-commit!
  [^TextField field]
  (rename-done! field)
  (let [{:keys [commit! close!]} (.getUserData field)]
    (commit! (.getText field))
    (close!)))

(defn- rename-cancel!
  [^TextField field]
  (rename-done! field)
  ((:close! (.getUserData field))))

(defn- rename-blur!
  [^TextField field]
  (when-not (.get (.getProperties field) ::done)
    (if (= (.getText field) (:text (.getUserData field)))
      (rename-cancel! field)
      (rename-commit! field))))

(defn- rename-field
  [id text swap-state commit!]
  {:fx/type fx/ext-on-instance-lifecycle
   :h-box/hgrow :always
   :on-created (fn [^TextField field]
                 (Platform/runLater
                   (fn []
                     (.requestFocus field)
                     (Platform/runLater #(.selectAll field))))
                 (.addListener (.focusedProperty field)
                   (reify ChangeListener
                     (changed [_ _ _ focused?]
                       (when-not focused?
                         (rename-blur! field))))))
   :desc {:fx/type :text-field
          :id id
          :text text
          :style-class ["text-input" "text-field" "tl-header-name-input"]
          :user-data {:text text :commit! commit! :close! #(swap-state assoc :renaming-id nil)}
          :on-action (fn [^javafx.event.ActionEvent e]
                       (rename-commit! (.getSource e)))
          :on-key-pressed (fn [^KeyEvent e]
                            (when (= KeyCode/ESCAPE (.getCode e))
                              (.consume e)
                              (rename-cancel! (.getSource e))))}})

(defn- name-node [{:keys [show-id renaming-id swap-state]} r]
  (let [track (:track r)
        folder? (= :folder (:kind r))]
    (if (= renaming-id (:id r))
      (rename-field "timeline-track-rename" (:name track "") swap-state
                    (fn [text]
                      (when (seq text)
                        (apply-op! show-id {:op :rename-track :track-id (:id r) :name text}))))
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
   :wrap? (pos? (long (:target-lines r)))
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

(defn- re-enable-button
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
  "Automation Arm (#timeline-automation-arm): while on, Record records every parameter
   of the show's effects a hand moves, a track armed or not. Session state, kept over
   New and Open, never saved."
  [{:keys [fx/context]}]
  (let [on? (boolean (:automation-arm? (fx/sub-ctx context timeline-subs/recording-settings)))]
    {:fx/type :toggle-button
     :id "timeline-automation-arm"
     :style-class ["toggle-button" "quiet" "tl-automation-arm"]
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

(defn- add-lane-menu
  [show-id track]
  (let [items (for [fx (layout/track-effects track)
                    :let [fx-def (effects/get-effect (:effect-id fx))
                          fx-name (or (:name fx-def) (name (:effect-id fx)))]
                    [k spec] (effects/automatable-specs (:effect-id fx))]
                {:fx/type :menu-item
                 :text (str fx-name " · " (:label spec))
                 :on-action {:event/type :timeline/show-lane
                             :show-id show-id
                             :owner-id (:id track)
                             :effect-id (:id fx)
                             :param-key k}})]
    (when (seq items)
      {:fx/type :context-menu :items (vec items)})))

(defn- header-row
  [{:keys [show-id selected-track-id swap-state] :as props} idx r]
  (let [folder? (= :folder (:kind r))
        selected? (= selected-track-id (:id r))
        track-id (:id r)
        own-line? (pos? (long (:target-lines r)))
        lines (fn [children]
                (if-not own-line?
                  children
                  [{:fx/type :v-box
                    :h-box/hgrow :always
                    :alignment :center-left
                    :spacing 2
                    :min-width 0
                    :children [{:fx/type :h-box :alignment :center-left :spacing 4 :children children}
                               (target-chip props idx r)]}]))]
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
      :context-menu (context-menu props idx r)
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
      (into
       [{:fx/type :region
         :min-width 4 :pref-width 4 :max-width 4
         :max-height Double/MAX_VALUE
         :style (str "-fx-background-color: " (or (:color r) "#555555") ";")}
        {:fx/type :region
         :min-width (* (:indent-px layout/metrics) (:depth r))
         :pref-width (* (:indent-px layout/metrics) (:depth r))}]
       (lines
        (filterv some?
               [(if folder?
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
                (name-node props r)
                (when (:has-automation? r)
                  {:fx/type :label
                   :id (str "timeline-track-auto-dot-" idx)
                   :min-width :use-pref-size
                   :text "●"
                   :style-class ["tl-lane-kind" "tl-lane-kind-clip"]
                   :tooltip {:fx/type :tooltip :text (if folder? "This folder has automation" "This track has automation")}})
                (when (and (:automation-mode? props) (seq (get-in r [:track :effects])))
                  (let [folded? (contains? (:folded-lanes props) track-id)]
                    {:fx/type :h-box
                     :alignment :center-left
                     :spacing 2
                     :children
                     (filterv some?
                              [(when-let [menu (add-lane-menu show-id (:track r))]
                                 {:fx/type :menu-button
                                  :id (str "timeline-track-add-lane-" idx)
                                  :text "+"
                                  :style-class ["menu-button" "tl-mute"]
                                  :focus-traversable false
                                  :tooltip {:fx/type :tooltip :text "Add automation lane"}
                                  :items (:items menu)})
                               {:fx/type :toggle-button
                                :id (str "timeline-track-fold-lanes-" idx)
                                :text (if folded? "▸" "▾")
                                :style-class ["toggle-button" "tl-mute"]
                                :focus-traversable false
                                :selected folded?
                                :tooltip {:fx/type :tooltip :text (if folded? "Show automation lanes" "Hide automation lanes")}
                                :on-action {:event/type :timeline/toggle-fold-lanes :show-id show-id :track-id track-id}}])}))
                (when-not own-line? (target-chip props idx r))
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
                (when-not folder?
                  (arm-button props idx r))
                {:fx/type :toggle-button
                 :text "S"
                 :id (str "timeline-track-solo-" idx)
                 :style-class ["toggle-button" "tl-mute" "tl-solo"]
                 :focus-traversable false
                 :selected (contains? (:soloed props) track-id)
                 :tooltip {:fx/type :tooltip :text "Solo (S)"}
                 :on-action {:event/type :timeline/toggle-solo :show-id show-id :track-id track-id}}
                {:fx/type :toggle-button
                 :text "M"
                 :id (str "timeline-track-mute-" idx)
                 :style-class ["toggle-button" "tl-mute"]
                 :focus-traversable false
                 :selected (true? (get-in r [:track :muted?]))
                 :tooltip {:fx/type :tooltip :text "Mute"}
                 :on-action (fn [_]
                              (apply-op! show-id {:op :set-track-muted :track-id track-id
                                                  :muted? (not (true? (get-in r [:track :muted?])))}))}])))}}}))

(defn- take-name-node
  [{:keys [show-id renaming-id swap-state]} r label]
  (if (= renaming-id (:id r))
    (rename-field "timeline-take-rename" (or (get-in r [:take :name]) label) swap-state
                  (fn [text]
                    (events/dispatch! (op-event show-id {:op :rename-take :track-id (:track-id r)
                                                         :take-id (:take-id r) :name text}))))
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
  (let [master? (:master-envelope? r)
        track-env? (:track-envelope? r)
        suffix (cond
                 track-env? (str "-" (:index r) "-" (:effect-id r) "-" (name (:key r)))
                 master? (str "-master-" (name (:slot r)))
                 :else (str "-clip-" (:effect-id r) "-" (name (:key r))))]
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
               (lane-kind-label (str "timeline-lane-kind-envelope" suffix)
                                (if master? "tl-lane-kind-track" "tl-lane-kind-clip") (:label r))
               (when (:off? r)
                 (lane-re-enable show-id (str "timeline-lane-re-enable" suffix) r))
               {:fx/type :button
                :id (cond
                      track-env? (str "timeline-track-lane-hide" suffix)
                      master? (str "timeline-master-lane-hide-" (name (:slot r)))
                      :else (str "timeline-clip-lane-hide" suffix))
                :text "−"
                :style-class ["button" "tl-mute"]
                :focus-traversable false
                :tooltip {:fx/type :tooltip :text "Hide this automation lane"}
                :on-action (if master?
                             {:event/type :timeline/hide-master-lane :show-id show-id :slot (:slot r)}
                             {:event/type :timeline/hide-lane :show-id show-id :owner-id (if track-env? (:track-id r) (:clip-id r))
                              :effect-id (:effect-id r) :param-key (:key r)})}])}))

(defn- pose-header-row
  [{:keys [show-id]} {:keys [effect-id depth h spec automatable] :as r}]
  (let [indent (+ 4 (* (:indent-px layout/metrics) (inc (long depth))))
        choices (into [[nil "All values"]] (map (juxt :key :label)) automatable)]
    {:fx/type :h-box
     :fx/key (:id r)
     :style-class ["tl-header-row" "tl-header-row-envelope"]
     :alignment :center-left
     :spacing 4
     :min-height h :pref-height h :max-height h
     :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
     :max-width (:header-w layout/metrics)
     :children (cond-> [{:fx/type :region :min-width indent :pref-width indent}
                        {:fx/type :label :id (str "timeline-pose-lane-" effect-id) :text "Poses"
                         :style-class ["tl-lane-kind" "tl-lane-kind-clip"] :min-width :use-pref-size}
                        {:fx/type :region :h-box/hgrow :always}]
                 (next choices)
                 (conj {:fx/type :menu-button
                        :id (str "timeline-pose-param-" effect-id)
                        :style-class ["menu-button" "tl-pose-param"]
                        :focus-traversable false
                        :text (str "Draw: " (if spec (:label spec) "all values"))
                        :tooltip {:fx/type :tooltip :text "Draw one value's curve through the poses"}
                        :items (mapv (fn [[k label]]
                                       {:fx/type :menu-item
                                        :id (str "timeline-pose-param-" effect-id "-" (if k (name k) "all"))
                                        :text label
                                        :on-action {:event/type :timeline/show-pose-param :show-id show-id :effect-id effect-id :param-key k}})
                                     choices)}))}))

(defn- effect-header-row
  [{:keys [show-id unshown]} {:keys [node-id clip-id owner-id name depth group? open? on? curves pose-marks waves lanes? effect h] :as r}]
  (let [indent (+ 4 (* (:indent-px layout/metrics) (long depth)))
        n (count curves)]
    {:fx/type :h-box
     :fx/key (:id r)
     :style-class ["tl-header-row" "tl-header-row-effect"]
     :alignment :center-left
     :spacing 4
     :min-height h :pref-height h :max-height h
     :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
     :max-width (:header-w layout/metrics)
     :children
     (filterv some?
              [{:fx/type :region :min-width indent :pref-width indent}
               (if-not lanes?
                 {:fx/type :region :min-width 12 :pref-width 12}
                 {:fx/type :button
                  :id (str "timeline-effect-row-open-" node-id)
                  :style-class ["button" "tl-chevron"]
                  :focus-traversable false
                  :graphic {:fx/type fa/icon :name (if open? :chevron-down :chevron-right) :size 9}
                  :tooltip {:fx/type :tooltip :text (cond
                                                      group? (if open? "Fold this group" "Show what is in this group")
                                                      open? "Hide what moves it"
                                                      :else "Show what moves it")}
                  :on-action {:event/type :timeline/toggle-effect-row :show-id show-id :node-id node-id :group? (boolean group?)}})
               {:fx/type :label
                :id (str "timeline-effect-row-" node-id)
                :style-class (cond-> ["tl-header-name" "tl-header-name-take"] (not on?) (conj "tl-header-name-muted"))
                :text (str (or name "Group") (when-not on? " (off)"))
                :min-width 0
                :max-width Double/MAX_VALUE
                :h-box/hgrow :always
                :on-mouse-clicked {:event/type :timeline/reveal-effect :show-id show-id :clip-id clip-id :node-id node-id}}
               (when (seq pose-marks)
                 {:fx/type :label
                  :id (str "timeline-effect-row-poses-" node-id)
                  :style-class ["tl-lane-kind" "tl-lane-kind-clip"]
                  :min-width :use-pref-size
                  :text "◆"
                  :tooltip {:fx/type :tooltip :text "Plays poses"}})
               (when (pos? n)
                 {:fx/type :label
                  :id (str "timeline-effect-row-curves-" node-id)
                  :style-class ["tl-lane-kind" "tl-lane-kind-clip"]
                  :min-width :use-pref-size
                  :text (str "● " n)
                  :tooltip {:fx/type :tooltip :text (if (= 1 n) "1 automated parameter" (str n " automated parameters"))}})
               (when (seq waves)
                 {:fx/type :label
                  :id (str "timeline-effect-row-waves-" node-id)
                  :style-class ["tl-lane-kind" "tl-lane-kind-clip"]
                  :min-width :use-pref-size
                  :text "∿"
                  :tooltip {:fx/type :tooltip :text "Moved by a wave, a control or keyframes"}})
               (when effect
                 {:fx/type add-automation/add-menu
                  :id (str "timeline-effect-row-add-" node-id)
                  :text "+"
                  :style-class ["menu-button" "tl-mute"]
                  :show-id show-id :effect effect :clip-id clip-id :owner-id owner-id
                  :shows (let [specs (effects/automatable-specs (:effect-id effect))]
                           (into [] (comp (filter #(= node-id (first %))) (keep #(get specs (second %)))) unshown))})])}))

(defn- wave-header-row
  [_ {:keys [depth h label] :as r}]
  (let [indent (+ 4 (* (:indent-px layout/metrics) (inc (long depth))))]
    {:fx/type :h-box
     :fx/key (:id r)
     :style-class ["tl-header-row" "tl-header-row-envelope"]
     :alignment :center-left
     :min-height h :pref-height h :max-height h
     :min-width (:header-w layout/metrics) :pref-width (:header-w layout/metrics)
     :max-width (:header-w layout/metrics)
     :children [{:fx/type :region :min-width indent :pref-width indent}
                (lane-kind-label (str "timeline-wave-lane-" (:effect-id r) "-" (name (:key r))) "tl-lane-kind-clip" label)]}))

(def ^:private ext-scrolled
  (fx/make-ext-with-props (select-keys fx.node/props [:translate-y])))

(defn- header-rows
  [{:keys [fx/context rows show-id] :as props}]
  (let [props (assoc props
                     :takes-of (into {} (keep #(when (= :track (:kind %)) [(:id %) (get-in % [:track :takes])])) rows)
                     :menu-ctx (target-control/menu-context context)
                     :armed (fx/sub-ctx context timeline-subs/armed-tracks show-id)
                     :unshown (fx/sub-ctx context timeline-subs/unshown-curves show-id)
                     :recording? (= show-id (:show-id (fx/sub-ctx context timeline-subs/recording-status))))]
    {:fx/type :v-box
     :spacing (:row-gap layout/metrics)
     :pref-width (:header-w layout/metrics)
     :children (mapv (fn [r]
                       (case (:kind r)
                         :take (take-header-row props r)
                         :envelope (envelope-header-row props r)
                         :effect (effect-header-row props r)
                         :pose (pose-header-row props r)
                         :wave (wave-header-row props r)
                         (header-row props (:index r) r)))
                     rows)}))

(defn header-column
  "The header column: Automation Arm with the show's Re-Enable Automation, then, scrolled
   to :scroll-y, track, folder and take rows (ids by :index), an open clip's effects, each
   with its ▸, and each automation lane's label, its hide button and a lit Re-Enable while it is overridden."
  [{:keys [fx/context show-id scroll-y viewport] :as props}]
  {:fx/type :v-box
   :style-class "tl-header-column"
   :children
   [{:fx/type :h-box
     :style-class "tl-header-corner"
     :children [{:fx/type :label :text "TRACKS" :style-class "section-title"}
                {:fx/type :region :h-box/hgrow :always}
                {:fx/type automation-arm-toggle}
                (let [overridden? (boolean (or (seq (fx/sub-ctx context timeline-subs/overridden-params show-id))
                                               (fx/sub-ctx context timeline-subs/automation-overridden?)))]
                  (re-enable-button
                   {:id "timeline-re-enable-automation" :lit? overridden?
                    :style-class ["button" "quiet"] :size 11
                    :tooltip (if overridden?
                               "Re-Enable Automation: play every curve and fader you overrode by hand again"
                               "Re-Enable Automation: nothing is overridden")
                    :on-action {:event/type :timeline/re-enable-all :show-id show-id}}))
                {:fx/type :button
                 :id "timeline-header-add-track"
                 :style-class ["button" "quiet"]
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
            :on-scroll #(viewport/on-wheel! viewport %)
            :children [{:fx/type ext-scrolled
                        :props {:translate-y (- (double scroll-y))}
                        :desc (assoc (dissoc props :fx/context :scroll-y :viewport) :fx/type header-rows)}]}}]})
