(ns laser-show.views.components.visual-editors.keyframe-modulator-panel
  "The keyframe modulator panel: its driver (time, or a spatial one: point index, x, y,
   radial), the keyframe lane and the parameter it shows, the selected keyframe's value
   or colour and shape, and the driver's settings (period, unit, loop and restart, or repeats,
   scroll, normalize and moves, with edge for both)."
  (:require
   [cljfx.api :as fx]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.animation.param-curves :as curves]
   [laser-show.timeline.shows :as shows]
   [laser-show.views.components.text :as text]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.interpolation :as interpolation]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.modulators :as modulators]
   [laser-show.views.components.applied-value :as applied-value]
   [laser-show.views.components.parameter-controls :as param-controls]
   [laser-show.common.util :as u]
   [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]
   [laser-show.views.components.visual-editors.sizing :as sizing]))

(def edge-behavior-options
  "What plays before the first keyframe and after the last."
  [{:id :clamp :label "Clamp (stay at edges)"}
   {:id :wrap :label "Wrap (loop around)"}])

(defn- edge-behavior-display-name
  [behavior]
  (case behavior
    :clamp "Clamp"
    :wrap "Wrap"
    "Clamp"))

(defn- interpolation-display-name
  [mode]
  (if mode (get (into {} interpolation/shape-names) mode (name mode)) ""))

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
                        :desc (text/combo {:fx/type :combo-box :id id :pref-width width :items items}
                                          text-fn)}]
               label (into [{:fx/type :label :text label}]))})

(defn- driver-dropdown
  [{:keys [driver on-driver-change enabled?]}]
  (assoc (labelled-choice "Driver:" "keyframe-driver" 130 (mapv first kf/driver-names) kf/driver-name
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

(defn- enabled-box
  [{:keys [enabled? on-toggle-event dims lane-elsewhere?]}]
  {:fx/type applied-value/applied-control
   :property :selected
   :address [on-toggle-event :enabled?]
   :value enabled?
   :on-change (fn [on?] (assoc on-toggle-event :enabled? on?))
   :desc {:fx/type :check-box
          :id "keyframe-enabled"
          :min-width :use-pref-size
          :text (cond lane-elsewhere? "Poses" (:short-labels? dims) "Keyframes" :else "Enable")}})

(defn- header-row
  [{:keys [enabled? driver on-driver-change on-toggle-event dims lane-elsewhere?]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 10
   :style-class "keyframe-panel-header"
   :children (filterv some?
                      [(when (:titles? dims)
                         {:fx/type :label
                          :text (if (kf/spatial-driver? driver) "SPATIAL KEYFRAME" "KEYFRAME ANIMATION")
                          :style-class "section-title"})
                       (when enabled?
                         {:fx/type driver-dropdown
                          :driver driver
                          :enabled? enabled?
                          :on-driver-change on-driver-change})
                       {:fx/type :region :h-box/hgrow :always}
                       {:fx/type enabled-box
                        :enabled? enabled?
                        :on-toggle-event on-toggle-event
                        :lane-elsewhere? lane-elsewhere?
                        :dims dims}])})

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
  [{:keys [period time-unit loop-mode restart-on edge-behavior on-edge-behavior-change on-settings-event enabled? dims]}]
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
                        [on-settings-event :restart-on] restart-on (setting :restart-on))
       {:fx/type edge-behavior-dropdown
        :edge-behavior edge-behavior
        :enabled? enabled?
        :on-edge-behavior-change on-edge-behavior-change}])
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

(defn- param-picker
  [{:keys [params keyframes param-key on-show-param]}]
  (let [labels (into {} (map (juxt :key :label)) params)]
    {:fx/type applied-value/applied-control
     :property :value
     :address [on-show-param :shown]
     :value param-key
     :on-change (fn [k] (when (some? k) (assoc on-show-param :fx/event k)))
     :desc (text/combo {:fx/type :combo-box
                        :id "keyframe-param"
                        :style-class ["combo-box" "combo-box-base" "keyframe-param"]
                        :max-width Double/MAX_VALUE
                        :tooltip {:fx/type :tooltip
                                  :text "The parameter the lane draws and edits. ● marks the ones that move: the others of them are the faint curves."}
                        :items (mapv :key params)}
                       (fn [k] (str (when (keyframe-timeline/varies? keyframes k) "● ") (get labels k))))}))

(defn- lane-section
  [{:keys [config params all-specs param-key selected-idx marked playing events on-show-param]}]
  {:fx/type :v-box
   :style-class "keyframe-panel-timeline"
   :children (filterv some?
                      [(when param-key
                         {:fx/type param-picker
                          :params params
                          :keyframes (:keyframes config)
                          :param-key param-key
                          :on-show-param on-show-param})
                       {:fx/type keyframe-timeline/keyframe-lane
                        :config config
                        :specs (u/map-into :key params)
                        :all-specs all-specs
                        :param-key param-key
                        :selected-idx selected-idx
                        :marked marked
                        :playing playing
                        :shapes interpolation/shape-names
                        :events events}])})

(defn- shape-choice
  [id width keyframes marked on-set-interpolation]
  (let [modes (into #{} (map #(:interpolation (nth keyframes %) :linear)) marked)]
    (labelled-choice "Interp:" id width (mapv first interpolation/shape-names) interpolation-display-name
                     [on-set-interpolation :interpolation] (when-not (next modes) (first modes))
                     (fn [mode] (when (some? mode)
                                  (cond-> (assoc on-set-interpolation :interpolation mode) (next marked) (assoc :marked? true)))))))

(defn- actions-row
  [{:keys [keyframes selected-idx marked enabled? param-spec param-key
           on-update-param on-update-color on-set-interpolation dims]}]
  (let [selected-kf (when (and selected-idx
                               (>= selected-idx 0)
                               (< selected-idx (count keyframes)))
                      (nth keyframes selected-idx))
        many? (some? (next marked))
        colour? (= :color param-key)
        value-factory (when (and selected-kf param-key)
                        (numeric-value-factory param-spec (get-in selected-kf [:params param-key])))]
    (assoc
     (settings-row
      dims "keyframe-panel-actions" (:actions-gap dims)
      (filterv some?
                [{:fx/type :label
                  :id "keyframe-selected"
                  :text (cond
                          (and selected-kf many?) (str "Selected: " (count marked) " keyframes, value of " (inc selected-idx))
                          selected-kf (str "Selected: Keyframe " (inc selected-idx)
                                           " @ " (keyframe-timeline/position-text (:position selected-kf)))
                          :else "Click a keyframe to select it")
                  :style-class "label-secondary"}
                 
                 (when (and selected-kf colour?)
                   {:fx/type :h-box
                    :alignment :center-left
                    :spacing 5
                    :children [{:fx/type :label :text "Color:"}
                               {:fx/type param-controls/color-picker
                                :id "keyframe-color"
                                :current-params (:params selected-kf)
                                :event on-update-color
                                :style-class ["combo-box-base" "color-picker" "swatch-only"]}]})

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
                 
                 (when selected-kf (shape-choice "keyframe-interp" 125 keyframes marked on-set-interpolation))]))
     :disable (not enabled?))))

(defn- playing-of
  [context {:keys [domain entity-key effect-path]}]
  (when-let [play-key (chain-paths/play-key-of-edit domain entity-key)]
    (cond-> {:play-key play-key}
      (= :timeline-items domain)
      (assoc :cue (fx/sub-val context get-in (shows/cue-path entity-key))
             :clip (fx/sub-val context get-in (conj (shows/cue-path entity-key) :items (first effect-path)))))))

(defn lane-params
  "The parameters of effect-def the lane can show, in order: those a curve can draw, but a
   colour's channels as one, {:key :color :label :type :channels [spec …]}."
  [effect-def]
  (let [drawable (curves/automatable-specs effect-def)
        params (into [] (keep #(get drawable (:key %))) (:parameters effect-def))]
    (if-not (kf/colour? drawable)
      params
      (into [{:key :color :label "Color" :type :color :channels (mapv drawable interpolation/colour-keys)}]
            (remove (comp interpolation/channel :key))
            params))))

(defn lane-param
  "The parameter the lane shows of params, those a curve can draw: picked while it is
   one of them, else the first; nil for none."
  [params picked]
  (:key (or (u/seek #(= picked (:key %)) params) (first params))))

(defn keyframe-modulator-panel
  "The keyframe panel of :keyframe-modulator (nil before it is made): its lane, showing
   parameter :shown-param, then Value of keyframe :selected-idx and Interp of it and those at :marks, then the
   settings; only those with :lane-elsewhere? (pose-line). Its events name the effect by :effect-keys."
  [{:keys [fx/context effect-def keyframe-modulator selected-idx marks effect-keys shown-param size lane-elsewhere?]}]
  (let [dims (sizing/dims size)
        driver (:driver keyframe-modulator)
        enabled? (:enabled? keyframe-modulator false)
        keyframes (:keyframes keyframe-modulator [])
        marked (kf/marked-indices keyframes marks selected-idx)
        params (lane-params effect-def)
        param-key (lane-param params shown-param)
        value-key (or param-key (-> effect-def :parameters first :key))
        event (fn [type] (assoc (select-keys effect-keys [:domain :entity-key :effect-path :effect-instance-id :owner-id])
                                :event/type type))
        settings {:dims dims
                  :enabled? enabled?
                  :period (:period keyframe-modulator)
                  :time-unit (:time-unit keyframe-modulator)
                  :edge-behavior (:edge-behavior keyframe-modulator)
                  :on-edge-behavior-change (event :keyframe/set-edge-behavior)
                  :on-settings-event (event :keyframe/update-setting)}]
    {:fx/type :v-box
     :spacing 8
     :style-class "keyframe-panel"
     :children (into [{:fx/type header-row
                       :dims dims
                       :lane-elsewhere? lane-elsewhere?
                       :enabled? enabled?
                       :driver driver
                       :on-driver-change (event :keyframe/set-driver)
                       :on-toggle-event (event :keyframe/toggle-enabled)}]
                     (when enabled?
                       (filterv some?
                        [(when-not lane-elsewhere?
                          {:fx/type lane-section
                           :config keyframe-modulator
                           :params params
                           :all-specs (:parameters effect-def)
                           :param-key param-key
                           :selected-idx selected-idx
                           :marked marked
                           :playing (playing-of context effect-keys)
                           :on-show-param (event :keyframe/show-param)
                           :events {:on-select (event :keyframe/select)
                                    :on-select-many (event :keyframe/select-many)
                                    :on-add (event :keyframe/add)
                                    :on-move (event :keyframe/move)
                                    :on-delete (event :keyframe/delete)
                                    :on-shape (event :keyframe/set-interpolation)}})
                         (when-not lane-elsewhere?
                           {:fx/type actions-row
                            :dims dims
                            :keyframes keyframes
                            :selected-idx selected-idx
                            :marked marked
                            :enabled? enabled?
                            :param-spec (u/seek #(= value-key (:key %)) (:parameters effect-def))
                            :param-key value-key
                            :on-update-param (assoc (event :keyframe/update-param)
                                                    :keyframe-idx selected-idx
                                                    :param-key value-key)
                            :on-update-color (assoc (event :keyframe/update-color-param)
                                                    :keyframe-idx selected-idx)
                            :on-set-interpolation (assoc (event :keyframe/set-interpolation)
                                                         :keyframe-idx selected-idx)})
                         (if (kf/spatial-driver? driver)
                           (assoc settings
                                  :fx/type spatial-driver-settings-row
                                  :driver driver
                                  :normalize? (:normalize? keyframe-modulator)
                                  :repeats (kf/setting keyframe-modulator :repeats)
                                  :scroll (kf/setting keyframe-modulator :scroll)
                                  :moves (:moves keyframe-modulator)
                                  :on-normalize-change (event :keyframe/set-normalize))
                           (assoc settings
                                  :fx/type time-settings-row
                                  :loop-mode (:loop-mode keyframe-modulator)
                                  :restart-on (:restart-on keyframe-modulator :own)))])))}))

(defn pose-line
  "What stands over an effect's visual editor while its keyframes are a pose lane on the
   timeline: which pose it edits, of how many, and that pose's shape."
  [{:keys [keyframe-modulator selected-idx marks effect-keys]}]
  (let [keyframes (:keyframes keyframe-modulator)
        marked (kf/marked-indices keyframes marks selected-idx)
        many? (some? (next marked))
        event (assoc (select-keys effect-keys [:domain :entity-key :effect-path :effect-instance-id :owner-id])
                     :event/type :keyframe/set-interpolation :keyframe-idx selected-idx)]
    {:fx/type :h-box
     :alignment :center-left
     :spacing 8
     :style-class "keyframe-panel-actions"
     :children [{:fx/type :label
                 :id "pose-selected"
                 :style-class "label-secondary"
                 :text (str "Pose " (inc (long selected-idx)) " of " (count keyframes) (when many? (str ", " (count marked) " selected")))}
                {:fx/type :region :h-box/hgrow :always}
                (shape-choice "pose-shape" 110 keyframes marked event)]}))
