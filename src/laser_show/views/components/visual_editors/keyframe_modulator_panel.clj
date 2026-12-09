(ns laser-show.views.components.visual-editors.keyframe-modulator-panel
  "Panel component for keyframe modulator controls.
   
   Supports two types of keyframe modulators:
   1. Time-based keyframes (default) - animate effect params over time
   2. Spatial keyframes - modulate params based on point position
   
   Time-based Layout:
   ┌─────────────────────────────────────────────────────────────────┐
   │ KEYFRAME ANIMATION                              [Enable] Toggle │
   ├─────────────────────────────────────────────────────────────────┤
   │ Period: [4.0] beats  ▼     Loop Mode: [Loop] ▼                 │
   ├─────────────────────────────────────────────────────────────────┤
   │ Timeline:                                                       │
   │ ┌─────────────────────────────────────────────────────────────┐│
   │ │  ◆─────────────────◇─────────────────────────────────◆     ││
   │ └─────────────────────────────────────────────────────────────┘│
   │ Selected: Keyframe 1 @ 0%      [+ Add] [- Delete] [Copy Params]│
   └─────────────────────────────────────────────────────────────────┘
   
   Spatial Layout (no enable checkbox - selecting type is activation):
   ┌─────────────────────────────────────────────────────────────────┐
   │ SPATIAL KEYFRAME                                                │
   ├─────────────────────────────────────────────────────────────────┤
   │ Axis: [Point Index ▼]    [✓ Normalize]                          │
   ├─────────────────────────────────────────────────────────────────┤
   │ Timeline Canvas                                                 │
   ├─────────────────────────────────────────────────────────────────┤
   │ Selected: Keyframe 1 @ 0%   Value: [0.0]   Interp: [Linear ▼]  │
   └─────────────────────────────────────────────────────────────────┘
   
   Zone-Group-ID Parameters:
   - When param-type is :zone-group-id, automatically uses :step interpolation
   - Shows zone dropdown instead of numeric spinner for value editing
   - Timeline shows colored segments instead of line curves"
  (:require
   [cljfx.api :as fx]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.modulators :as modulators]
   [laser-show.subs :as subs]
   [laser-show.views.components.applied-value :as applied-value]
   [laser-show.views.components.zone-chips :as zone-chips]
   [laser-show.common.util :as u]
   [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]
   [laser-show.views.components.visual-editors.sizing :as sizing]))

(defn- format-position
  [position]
  (format "%.0f%%" (* 100 position)))

(def driver-options
  "Available driver types for keyframe modulation."
  [{:id :time :label "Time"}
   {:id :point-index :label "Point Index"}
   {:id :pos-x :label "Position X"}
   {:id :pos-y :label "Position Y"}
   {:id :radial :label "Radial"}])

(defn driver-display-name
  "Convert driver keyword to user-friendly display name."
  [driver]
  (case driver
    :time "Time"
    :point-index "Point Index"
    :pos-x "Position X"
    :pos-y "Position Y"
    :radial "Radial"
    "Time"))

(def edge-behavior-options
  "Available edge behaviors for spatial drivers."
  [{:id :clamp :label "Clamp (stay at edges)"}
   {:id :wrap :label "Wrap (loop around)"}])

(defn- edge-behavior-display-name
  [behavior]
  (case behavior
    :clamp "Clamp"
    :wrap "Wrap"
    "Clamp"))

(defn- spatial-driver?
  [driver]
  (contains? #{:point-index :pos-x :pos-y :radial} driver))

(def ^:private interpolation-modes
  [:linear :exp-decay :exp-grow :step])

(defn- interpolation-display-name
  [mode]
  (case mode
    :linear "Linear"
    :exp-decay "Ease Out"
    :exp-grow "Ease In"
    :step "Step"
    nil ""
    (name mode)))

(defn- numeric-value-factory
  [{:keys [type default min max]} stored-value]
  (let [kind (cond (#{:float :int} type) type
                   (and (nil? type) (number? default)) :float)
        value (if (some? stored-value) stored-value (if (number? default) default 0))]
    (when (and kind (cue-timing/finite value))
      (let [lo (double (or (cue-timing/finite min) -9999.0))
            hi (double (or (cue-timing/finite max) 9999.0))
            shown (clojure.core/max lo (clojure.core/min hi (double value)))]
        (if (= :int kind)
          {:fx/type :integer-spinner-value-factory
           :min (long lo) :max (long hi) :amount-to-step-by 1 :value (long shown)}
          {:fx/type :double-spinner-value-factory
           :min lo :max hi :amount-to-step-by 0.1 :value shown})))))

(defn- driver-dropdown
  [{:keys [driver on-driver-change enabled?]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 5
   :disable (not enabled?)
   :children [{:fx/type :label
               :text "Driver:"}
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-driver-change :driver]
               :value driver
               :on-change (fn [d] (when (some? d) (assoc on-driver-change :fx/event d)))
               :desc {:fx/type :combo-box
                      :id "keyframe-driver"
                      :pref-width 130
                      :items (mapv :id driver-options)
                      :button-cell (fn [item]
                                     {:text (driver-display-name item)})
                      :cell-factory {:fx/cell-type :list-cell
                                     :describe (fn [item]
                                                 {:text (driver-display-name item)})}}}]})

(defn- edge-behavior-dropdown
  [{:keys [edge-behavior on-edge-behavior-change enabled?]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 5
   :disable (not enabled?)
   :children [{:fx/type :label
               :text "Edge:"}
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-edge-behavior-change :edge-behavior]
               :value edge-behavior
               :on-change (fn [b] (when (some? b) (assoc on-edge-behavior-change :fx/event b)))
               :desc {:fx/type :combo-box
                      :id "keyframe-edge"
                      :pref-width 100
                      :items (mapv :id edge-behavior-options)
                      :button-cell (fn [item]
                                     {:text (edge-behavior-display-name item)})
                      :cell-factory {:fx/cell-type :list-cell
                                     :describe (fn [item]
                                                 {:text (edge-behavior-display-name item)})}}}]})

(defn- normalize-checkbox
  [{:keys [normalize? on-normalize-change enabled?]}]
  {:fx/type applied-value/applied-control
   :property :selected
   :address [on-normalize-change :normalize?]
   :value normalize?
   :on-change (fn [on?] (assoc on-normalize-change :fx/event on?))
   :desc {:fx/type :check-box
          :id "keyframe-normalize"
          :text "Normalize"
          :disable (not enabled?)}})

(defn- header-row
  [{:keys [enabled? on-toggle-event spatial? dims title]}]
  (let [full? (:section-headers? dims)]
    {:fx/type :h-box
     :alignment :center-left
     :spacing 10
     :style-class "keyframe-panel-header"
     :children (filterv some?
                        [(cond
                           full? {:fx/type :label
                                  :text (if spatial? "SPATIAL KEYFRAME" "KEYFRAME ANIMATION")
                                  :style-class "header-section"}
                           title {:fx/type :label
                                  :text title
                                  :style-class "header-section"})
                         {:fx/type :region :h-box/hgrow :always}
                         (if spatial?
                           (when-not full?
                             {:fx/type :label
                              :text "Spatial keyframes"
                              :style-class "label-secondary"})
                           {:fx/type applied-value/applied-control
                            :property :selected
                            :address [on-toggle-event :enabled?]
                            :value enabled?
                            :on-change (fn [on?] (assoc on-toggle-event :enabled? on?))
                            :desc {:fx/type :check-box
                                   :id "keyframe-enabled"
                                   :text (if full? "Enable" "Keyframes")}})])}))

(defn- settings-row
  [dims style-class full-spacing children]
  (if (:side-by-side? dims)
    {:fx/type :flow-pane
     :alignment :center-left
     :hgap (:spacing dims)
     :vgap (:spacing dims)
     :style-class style-class
     :children children}
    {:fx/type :h-box
     :alignment :center-left
     :spacing full-spacing
     :style-class style-class
     :children children}))

(defn- driver-row
  [{:keys [driver on-driver-change enabled?]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 15
   :style-class "keyframe-panel-settings"
   :children [{:fx/type driver-dropdown
               :driver driver
               :enabled? enabled?
               :on-driver-change on-driver-change}]})

(defn- time-settings-row
  [{:keys [period time-unit loop-mode restart-on on-settings-event enabled? dims]}]
  (let [{:keys [choices labels]} modulators/restart-on-param
        setting (fn [k] (fn [v] (when (some? v) (assoc on-settings-event :setting-key k :fx/event v))))]
    (assoc
     (settings-row
      dims "keyframe-panel-settings" 15
      [{:fx/type :h-box
                 :alignment :center-left
                 :spacing 5
                 :children [{:fx/type :label
                             :text "Period:"}
                            {:fx/type applied-value/applied-control
                             :property :value
                             :address [on-settings-event :period]
                             :value (double period)
                             :on-change (setting :period)
                             :desc {:fx/type :spinner
                                    :id "keyframe-period"
                                    :pref-width 80
                                    :value-factory {:fx/type :double-spinner-value-factory
                                                    :min 0.25
                                                    :max 64.0
                                                    :amount-to-step-by 0.25}}}]}
                
                {:fx/type :h-box
                 :alignment :center-left
                 :spacing 5
                 :children [{:fx/type applied-value/applied-control
                             :property :value
                             :address [on-settings-event :time-unit]
                             :value time-unit
                             :on-change (setting :time-unit)
                             :desc {:fx/type :combo-box
                                    :id "keyframe-time-unit"
                                    :pref-width 90
                                    :items [:beats :seconds]
                                    :button-cell (fn [item]
                                                   {:text (name item)})
                                    :cell-factory {:fx/cell-type :list-cell
                                                   :describe (fn [item]
                                                               {:text (name item)})}}}]}
                
                {:fx/type :h-box
                 :alignment :center-left
                 :spacing 5
                 :children [{:fx/type :label
                             :text "Loop:"}
                            {:fx/type applied-value/applied-control
                             :property :value
                             :address [on-settings-event :loop-mode]
                             :value loop-mode
                             :on-change (setting :loop-mode)
                             :desc {:fx/type :combo-box
                                    :id "keyframe-loop-mode"
                                    :pref-width 90
                                    :items [:loop :once]
                                    :button-cell (fn [item]
                                                   {:text (name item)})
                                    :cell-factory {:fx/cell-type :list-cell
                                                   :describe (fn [item]
                                                               {:text (name item)})}}}]}

                {:fx/type :h-box
                 :alignment :center-left
                 :spacing 5
                 :children [{:fx/type :label
                             :text "Restart on:"}
                            {:fx/type applied-value/applied-control
                             :property :value
                             :address [on-settings-event :restart-on]
                             :value restart-on
                             :on-change (setting :restart-on)
                             :desc {:fx/type :combo-box
                                    :id "keyframe-restart-on"
                                    :pref-width 150
                                    :items choices
                                    :button-cell (fn [item] {:text (get labels item)})
                                    :cell-factory {:fx/cell-type :list-cell
                                                   :describe (fn [item] {:text (get labels item)})}}}]}])
     :disable (not enabled?))))

(defn- spatial-driver-settings-row
  [{:keys [driver edge-behavior normalize? on-edge-behavior-change on-normalize-change enabled? dims]}]
  (assoc
   (settings-row
    dims "keyframe-panel-settings" 15
    (filterv some?
             [{:fx/type edge-behavior-dropdown
               :edge-behavior edge-behavior
               :enabled? enabled?
               :on-edge-behavior-change on-edge-behavior-change}
              (when (= driver :radial)
                {:fx/type normalize-checkbox
                 :normalize? normalize?
                 :enabled? enabled?
                 :on-normalize-change on-normalize-change})]))
   :disable (not enabled?)))

(defn- timeline-row
  [{:keys [keyframes selected-idx current-phase
           on-select on-add on-move on-delete enabled?
           param-type param-key zone-groups dims]}]
  {:fx/type :v-box
   :style-class "keyframe-panel-timeline"
   :children [{:fx/type :label
               :text "Timeline:"
               :style-class "label-secondary"}
              {:fx/type keyframe-timeline/keyframe-timeline
               :width (first (:keyframe-timeline dims))
               :height (second (:keyframe-timeline dims))
               :keyframes keyframes
               :selected-idx selected-idx
               :current-phase current-phase
               :param-type param-type
               :param-key param-key
               :zone-groups zone-groups
               :on-select on-select
               :on-add on-add
               :on-move on-move
               :on-delete on-delete}]})

(defn- actions-row
  [{:keys [fx/context keyframes selected-idx enabled? param-type param-spec param-key
           on-update-param on-set-interpolation dims]}]
  (let [selected-kf (when (and selected-idx
                               (>= selected-idx 0)
                               (< selected-idx (count keyframes)))
                      (nth keyframes selected-idx))
        zone-groups (when (= param-type :zone-group-id)
                      (fx/sub-ctx context subs/target-groups))
        value-factory (when (and selected-kf param-key (not= param-type :zone-group-id))
                        (numeric-value-factory param-spec (get-in selected-kf [:params param-key])))]
    (assoc
     (settings-row
      dims "keyframe-panel-actions" 10
      (filterv some?
                [{:fx/type :label
                  :text (if selected-kf
                          (str "Selected: Keyframe " (inc selected-idx)
                               " @ " (format-position (:position selected-kf)))
                          "Click timeline to select")
                  :style-class "label-secondary"}
                 
                 (when (and selected-kf param-key)
                   (if (= param-type :zone-group-id)
                     (let [current-val (get-in selected-kf [:params param-key] :all)
                           items (zone-chips/zone-options zone-groups)
                           selected-item (or (u/seek #(= (:id %) current-val) items) (first items))]
                       {:fx/type :h-box
                        :alignment :center-left
                        :spacing 5
                        :children [{:fx/type :label :text "Value:"}
                                   {:fx/type applied-value/applied-control
                                    :property :value
                                    :address [on-update-param :value]
                                    :value selected-item
                                    :on-change (fn [item] (when (some? item) (assoc on-update-param :fx/event item)))
                                    :desc {:fx/type :combo-box
                                           :id "keyframe-zone-value"
                                           :items items
                                           :button-cell (fn [item] (zone-chips/with-lock {:text (or (:name item) "Select Zone")} item))
                                           :cell-factory {:fx/cell-type :list-cell
                                                          :describe (fn [item] (zone-chips/with-lock {:text (or (:name item) "")} item))}}}]})
                     
                     (when value-factory
                       {:fx/type :h-box
                        :alignment :center-left
                        :spacing 5
                        :children [{:fx/type :label :text "Value:"}
                                   {:fx/type applied-value/applied-control
                                    :property :value
                                    :address [on-update-param :value]
                                    :value (:value value-factory)
                                    :on-change (fn [v] (when (some? v) (assoc on-update-param :value v)))
                                    :desc {:fx/type :spinner
                                           :id "keyframe-value"
                                           :pref-width 80
                                           :value-factory (dissoc value-factory :value)}}]})))
                 
                 (when (and selected-kf (not= param-type :zone-group-id))
                   {:fx/type :h-box
                    :alignment :center-left
                    :spacing 5
                    :children [{:fx/type :label :text "Interp:"}
                               {:fx/type applied-value/applied-control
                                :property :value
                                :address [on-set-interpolation :interpolation]
                                :value (:interpolation selected-kf :linear)
                                :on-change (fn [mode] (when (some? mode) (assoc on-set-interpolation :interpolation mode)))
                                :desc {:fx/type :combo-box
                                       :id "keyframe-interp"
                                       :pref-width 100
                                       :items interpolation-modes
                                       :button-cell (fn [item] {:text (interpolation-display-name item)})
                                       :cell-factory {:fx/cell-type :list-cell
                                                      :describe (fn [item] {:text (interpolation-display-name item)})}}}]})]))
     :disable (not enabled?))))

(defn keyframe-modulator-panel
  "Panel containing timeline and keyframe controls.
   
   Supports unified driver-based keyframe modulation system.
   Driver determines what drives the keyframe interpolation:
   - :time - Time-based animation (default)
   - :point-index, :pos-x, :pos-y, :radial - Spatial drivers
   
   Layout:
   ┌─────────────────────────────────────────────────────────────────┐
   │ KEYFRAME ANIMATION                              [Enable] Toggle │
   ├─────────────────────────────────────────────────────────────────┤
   │ Driver: [Time ▼]                                                │
   ├─────────────────────────────────────────────────────────────────┤
   │ Period: [4.0] [seconds▼] [loop▼]    <- Time driver settings    │
   │   OR                                                            │
   │ Edge: [Clamp▼] [✓] Normalize        <- Spatial driver settings │
   ├─────────────────────────────────────────────────────────────────┤
   │ [Timeline visualization]                                        │
   └─────────────────────────────────────────────────────────────────┘
   
   Props:
   - :keyframe-modulator - The keyframe modulator config map (or nil if not initialized)
   - :effect-keys - The effect its events edit, {:domain :entity-key
     :effect-path :effect-instance-id}, and :owner-id for an owned effect:
     they find it by its instance, where it is when they're handled
     (follow-up N14)
   - :param-key - Parameter key (e.g. :hue)
   - :current-phase - Current playback position for preview (optional, time-based only)
   - :size - :full or :compact (sizing/dims): compact shows :title in the
     header row instead of its label, wraps the settings rows and narrows
     the timeline
   - :title - (optional, compact) the editor's header, on the header row"
  [{:keys [fx/context effect-def keyframe-modulator effect-keys param-key current-phase size title]}]
  (let [dims (sizing/dims size)
        driver (:driver keyframe-modulator)
        spatial? (spatial-driver? driver)
        enabled? (:enabled? keyframe-modulator false)
        selected-idx (:selected-keyframe keyframe-modulator 0)
        keyframes (:keyframes keyframe-modulator [])
        
        period (:period keyframe-modulator)
        time-unit (:time-unit keyframe-modulator)
        loop-mode (:loop-mode keyframe-modulator)
        restart-on (:restart-on keyframe-modulator :own)
        edge-behavior (:edge-behavior keyframe-modulator)
        normalize? (:normalize? keyframe-modulator)
        
        actual-param-key (or param-key (-> effect-def :parameters first :key))
        param-spec (u/seek #(= (:key %) actual-param-key) (:parameters effect-def))
        param-type (:type param-spec)
        
        base-event (assoc (select-keys effect-keys [:domain :entity-key :effect-path :effect-instance-id :owner-id])
                          :param-key param-key)]
    
    {:fx/type :v-box
     :spacing 8
     :style-class "keyframe-panel"
     :children (filterv some?
                [{:fx/type header-row
                  :dims dims
                  :title title
                  :enabled? enabled?
                  :spatial? spatial?
                  :on-toggle-event (assoc base-event
                                          :event/type :keyframe/toggle-enabled)}
                 
                 (when enabled?
                   {:fx/type :v-box
                    :spacing 8
                    :children (filterv some?
                               [{:fx/type driver-row
                                 :driver driver
                                 :enabled? enabled?
                                 :on-driver-change (assoc base-event
                                                          :event/type :keyframe/set-driver)}
                                
                                (cond
                                  spatial?
                                  {:fx/type spatial-driver-settings-row
                                   :dims dims
                                   :driver driver
                                   :edge-behavior edge-behavior
                                   :normalize? normalize?
                                   :enabled? enabled?
                                   :on-edge-behavior-change (assoc base-event
                                                                   :event/type :keyframe/set-edge-behavior)
                                   :on-normalize-change (assoc base-event
                                                               :event/type :keyframe/set-normalize)}
                                  
                                  :else
                                  {:fx/type time-settings-row
                                   :dims dims
                                   :period period
                                   :time-unit time-unit
                                   :loop-mode loop-mode
                                   :restart-on restart-on
                                   :enabled? enabled?
                                   :on-settings-event (assoc base-event
                                                             :event/type :keyframe/update-setting)})
                                
                                {:fx/type timeline-row
                                 :dims dims
                                 :keyframes keyframes
                                 :selected-idx selected-idx
                                 :current-phase (when-not spatial? current-phase)
                                 :enabled? enabled?
                                 :param-type param-type
                                 :param-key actual-param-key
                                 :zone-groups (when (= param-type :zone-group-id)
                                                (fx/sub-ctx context subs/target-groups))
                                 :on-select (assoc base-event
                                                   :event/type :keyframe/select)
                                 :on-add (assoc base-event
                                                :event/type :keyframe/add)
                                 :on-move (assoc base-event
                                                 :event/type :keyframe/move)
                                 :on-delete (assoc base-event
                                                   :event/type :keyframe/delete)}
                                
                                {:fx/type actions-row
                                 :dims dims
                                 :keyframes keyframes
                                 :selected-idx selected-idx
                                 :enabled? enabled?
                                 :param-type param-type
                                 :param-spec param-spec
                                 :param-key actual-param-key
                                 :on-update-param (assoc base-event
                                                         :event/type (if (= param-type :zone-group-id)
                                                                       :keyframe/set-zone-value
                                                                       :keyframe/update-param)
                                                         :keyframe-idx selected-idx
                                                         :param-key actual-param-key)
                                 :on-set-interpolation (assoc base-event
                                                              :event/type :keyframe/set-interpolation
                                                              :keyframe-idx selected-idx)}])})])}))
