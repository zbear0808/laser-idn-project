(ns laser-show.views.components.visual-editors.keyframe-modulator-panel
  "The keyframe modulator panel: its driver (time, or a spatial one: point index, x, y,
   radial), that driver's settings (period, unit, loop and restart, or edge,
   repeats, scroll, normalize and moves), and the keyframe timeline."
  (:require
   [laser-show.views.components.text :as text]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.modulators :as modulators]
   [laser-show.views.components.applied-value :as applied-value]
   [laser-show.common.util :as u]
   [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]
   [laser-show.views.components.visual-editors.sizing :as sizing]))

(def driver-options
  "Available driver types for keyframe modulation."
  [{:id :time :label "Time"}
   {:id :point-index :label "Point Index"}
   {:id :pos-x :label "Position X"}
   {:id :pos-y :label "Position Y"}
   {:id :radial :label "Radial"}])

(defn- driver-display-name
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
  [:linear :exp-decay :exp-grow :ease-in-out :step])

(defn- interpolation-display-name
  [mode]
  (case mode
    :linear "Linear"
    :exp-decay "Ease Out"
    :exp-grow "Ease In"
    :ease-in-out "Ease In-Out"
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

(defn- labelled-choice
  [label id width items text-fn address value on-change]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 5
   :children (cond->> [{:fx/type applied-value/applied-control
                        :property :value
                        :address address
                        :value value
                        :on-change on-change
                        :desc (text/cells {:fx/type :combo-box :id id :pref-width width :items items}
                                          (fn [item] {:text (text-fn item)}))}]
               label (into [{:fx/type :label :text label}]))})

(defn- driver-dropdown
  [{:keys [driver on-driver-change enabled?]}]
  (assoc (labelled-choice "Driver:" "keyframe-driver" 130 (mapv :id driver-options) driver-display-name
                          [on-driver-change :driver] driver
                          (fn [d] (when (some? d) (assoc on-driver-change :fx/event d))))
         :disable (not enabled?)))

(defn- edge-behavior-dropdown
  [{:keys [edge-behavior on-edge-behavior-change enabled?]}]
  (assoc (labelled-choice "Edge:" "keyframe-edge" 100 (mapv :id edge-behavior-options) edge-behavior-display-name
                          [on-edge-behavior-change :edge-behavior] edge-behavior
                          (fn [b] (when (some? b) (assoc on-edge-behavior-change :fx/event b))))
         :disable (not enabled?)))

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
  [{:keys [enabled? on-toggle-event spatial? dims]}]
  (let [titles? (:titles? dims)]
    {:fx/type :h-box
     :alignment :center-left
     :spacing 10
     :style-class "keyframe-panel-header"
     :children (filterv some?
                        [(when titles?
                           {:fx/type :label
                            :text (if spatial? "SPATIAL KEYFRAME" "KEYFRAME ANIMATION")
                            :style-class "header-section"})
                         {:fx/type :region :h-box/hgrow :always}
                         (if spatial?
                           (when-not titles?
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
                                   :text (if (:short-labels? dims) "Keyframes" "Enable")}})])}))

(defn- settings-row
  [dims style-class gap children]
  (if (:wrap-rows? dims)
    {:fx/type :flow-pane
     :alignment :center-left
     :hgap gap
     :vgap gap
     :style-class style-class
     :children children}
    {:fx/type :h-box
     :alignment :center-left
     :spacing gap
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

(defn- setting-change
  [on-settings-event k]
  (fn [v] (when (some? v) (assoc on-settings-event :setting-key k :fx/event v))))

(defn- number-setting
  [label id k value on-settings-event {:keys [min max step]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 5
   :children [{:fx/type :label
               :text label}
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-settings-event k]
               :value (double value)
               :on-change (setting-change on-settings-event k)
               :desc {:fx/type :spinner
                      :id id
                      :pref-width 80
                      :value-factory {:fx/type :double-spinner-value-factory
                                      :min min
                                      :max max
                                      :amount-to-step-by step}}}]})

(defn- period-control
  [on-settings-event period]
  (number-setting "Period:" "keyframe-period" :period period on-settings-event {:min 0.25 :max 64.0 :step 0.25}))

(defn- time-unit-control
  [on-settings-event time-unit]
  (labelled-choice nil "keyframe-time-unit" 90 [:beats :seconds] name
                   [on-settings-event :time-unit] time-unit (setting-change on-settings-event :time-unit)))

(defn- time-settings-row
  [{:keys [period time-unit loop-mode restart-on on-settings-event enabled? dims]}]
  (let [{:keys [choices labels]} modulators/restart-on-param
        setting (partial setting-change on-settings-event)]
    (assoc
     (settings-row
      dims "keyframe-panel-settings" (:settings-gap dims)
      [(period-control on-settings-event period)
       (time-unit-control on-settings-event time-unit)
       (labelled-choice "Loop:" "keyframe-loop-mode" 90 [:loop :once] name
                        [on-settings-event :loop-mode] loop-mode (setting :loop-mode))
       (labelled-choice "Restart on:" "keyframe-restart-on" 150 choices labels
                        [on-settings-event :restart-on] restart-on (setting :restart-on))])
     :disable (not enabled?))))

(def ^:private moves-labels
  {:still "Still" :forward "Forward" :back "Back"})

(defn- spatial-driver-settings-row
  [{:keys [driver edge-behavior normalize? repeats scroll moves period time-unit on-edge-behavior-change on-normalize-change
           on-settings-event enabled? dims]}]
  (let [moving? (contains? #{:forward :back} moves)]
    (assoc
     (settings-row
      dims "keyframe-panel-settings" (:settings-gap dims)
      (filterv some?
               [{:fx/type edge-behavior-dropdown
                 :edge-behavior edge-behavior
                 :enabled? enabled?
                 :on-edge-behavior-change on-edge-behavior-change}
                (number-setting "Repeats:" "keyframe-repeats" :repeats repeats on-settings-event {:min 0.25 :max 64.0 :step 0.25})
                (number-setting "Scroll:" "keyframe-scroll" :scroll scroll on-settings-event {:min -16.0 :max 16.0 :step 0.05})
                (when (= driver :radial)
                  {:fx/type normalize-checkbox
                   :normalize? normalize?
                   :enabled? enabled?
                   :on-normalize-change on-normalize-change})
                (labelled-choice "Moves:" "keyframe-moves" 100 [:still :forward :back] moves-labels
                                 [on-settings-event :moves] (if moving? moves :still)
                                 (setting-change on-settings-event :moves))
                (when moving? (period-control on-settings-event period))
                (when (or moving? (not (zero? (double scroll)))) (time-unit-control on-settings-event time-unit))]))
     :disable (not enabled?))))

(defn- timeline-row
  [{:keys [keyframes selected-idx current-phase
           on-select on-add on-move on-delete dims]}]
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
               :on-select on-select
               :on-add on-add
               :on-move on-move
               :on-delete on-delete}]})

(defn- actions-row
  [{:keys [keyframes selected-idx enabled? param-spec param-key
           on-update-param on-set-interpolation dims]}]
  (let [selected-kf (when (and selected-idx
                               (>= selected-idx 0)
                               (< selected-idx (count keyframes)))
                      (nth keyframes selected-idx))
        value-factory (when (and selected-kf param-key)
                        (numeric-value-factory param-spec (get-in selected-kf [:params param-key])))]
    (assoc
     (settings-row
      dims "keyframe-panel-actions" (:actions-gap dims)
      (filterv some?
                [{:fx/type :label
                  :text (if selected-kf
                          (str "Selected: Keyframe " (inc selected-idx)
                               " @ " (keyframe-timeline/position-text (:position selected-kf)))
                          "Click timeline to select")
                  :style-class "label-secondary"}
                 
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
                                       :value-factory (dissoc value-factory :value)}}]})
                 
                 (when selected-kf
                   {:fx/type :h-box
                    :alignment :center-left
                    :spacing 5
                    :children [{:fx/type :label :text "Interp:"}
                               {:fx/type applied-value/applied-control
                                :property :value
                                :address [on-set-interpolation :interpolation]
                                :value (:interpolation selected-kf :linear)
                                :on-change (fn [mode] (when (some? mode) (assoc on-set-interpolation :interpolation mode)))
                                :desc (text/cells {:fx/type :combo-box
                                                   :id "keyframe-interp"
                                                   :pref-width 100
                                                   :items interpolation-modes}
                                                  (fn [item] {:text (interpolation-display-name item)}))}]})]))
     :disable (not enabled?))))

(defn keyframe-modulator-panel
  "The keyframe panel of :keyframe-modulator (nil before it is made); its events name
   the effect by :effect-keys, so they find it where it is when handled. :size :compact
   drops the header, wraps the rows."
  [{:keys [effect-def keyframe-modulator effect-keys param-key current-phase size]}]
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
        repeats (kf/setting keyframe-modulator :repeats)
        scroll (kf/setting keyframe-modulator :scroll)
        
        actual-param-key (or param-key (-> effect-def :parameters first :key))
        param-spec (u/seek #(= (:key %) actual-param-key) (:parameters effect-def))
        
        base-event (assoc (select-keys effect-keys [:domain :entity-key :effect-path :effect-instance-id :owner-id])
                          :param-key param-key)]
    
    {:fx/type :v-box
     :spacing 8
     :style-class "keyframe-panel"
     :children (filterv some?
                [{:fx/type header-row
                  :dims dims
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
                                   :repeats repeats
                                   :scroll scroll
                                   :moves (:moves keyframe-modulator)
                                   :period period
                                   :time-unit time-unit
                                   :enabled? enabled?
                                   :on-edge-behavior-change (assoc base-event
                                                                   :event/type :keyframe/set-edge-behavior)
                                   :on-normalize-change (assoc base-event
                                                               :event/type :keyframe/set-normalize)
                                   :on-settings-event (assoc base-event
                                                             :event/type :keyframe/update-setting)}
                                  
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
                                 :param-spec param-spec
                                 :param-key actual-param-key
                                 :on-update-param (assoc base-event
                                                         :event/type :keyframe/update-param
                                                         :keyframe-idx selected-idx
                                                         :param-key actual-param-key)
                                 :on-set-interpolation (assoc base-event
                                                              :event/type :keyframe/set-interpolation
                                                              :keyframe-idx selected-idx)}])})])}))
