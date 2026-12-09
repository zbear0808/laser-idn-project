(ns laser-show.views.components.effect-parameter-editor
  "Unified effect parameter editor component with keyframe modulator support.
   
   Works for both :effect-chains and :cue-chains domains.
   
   Features:
   - Keyframe modulator panel integration
   - Parameter source selection (keyframe params vs base params)
   - Event routing (keyframe events vs standard events)
   - Custom renderer support (RGB curves, spatial editors)
   - Domain-aware path handling
   
   Usage in effect chain editor:
   {:fx/type effect-parameter-editor
    :domain :effect-chains
    :entity-key [col row]
    :effect-path [0]               ; direct path to effect in chain
    :effect effect-instance
    :effect-def effect-definition
    :dialog-data dialog-data}
   
   Usage in cue chain editor:
   {:fx/type effect-parameter-editor
    :domain :cue-chains
    :entity-key [col row]
    :effect-path [0]               ; path within item's :effects
    :item-path [0 :items 1]        ; path to parent item in cue chain
    :effect effect-instance
    :effect-def effect-definition
    :dialog-data dialog-data}"
  (:require

   [laser-show.common.util :as u]
   [laser-show.views.components.visual-editors.keyframe-modulator-panel :as keyframe-panel]
   [laser-show.views.components.effect-param-ui :as effect-param-ui]
   [laser-show.views.components.transform-advanced :as transform-advanced]
   [laser-show.views.components.visual-editors.sizing :as sizing]))

(defn- compute-full-effect-path
  [domain item-path effect-path]
  (if (#{:cue-chains :timeline-items :timeline-tracks} domain)
    (u/concatv item-path [:effects] effect-path)
    (vec effect-path)))

(defn- custom-param-renderer-internal
  [{:keys [base-event-params effect-def current-params
           ui-mode params-map dialog-data keyframe-enabled? selected-kf-idx
           on-change-event on-text-event spatial-event-template on-color-change-event
           modulator-event-base size]}]
  {:fx/type effect-param-ui/custom-param-renderer
   :effect-def effect-def
   :current-params current-params
   :ui-mode ui-mode
   :params-map params-map
   :dialog-data dialog-data

   :enable-modulators? (not keyframe-enabled?)

   :spatial-event-template spatial-event-template
   :spatial-event-keys (assoc base-event-params :keyframe-idx (when keyframe-enabled? selected-kf-idx))

   :on-change-event on-change-event
   :on-text-event on-text-event
   :on-mode-change-event (assoc base-event-params :event/type :chain/set-ui-mode)
   :modulator-event-base modulator-event-base
   :on-color-change-event on-color-change-event
   :size size})

(defn effect-parameter-editor
  "Unified parameter editor with keyframe support.
   
   Works for both effect chains and cue chains.
   
   Props:
   - :domain - :effect-chains or :cue-chains (required)
   - :entity-key - [col row] grid coordinates (required)
   - :effect-path - Path to effect (required)
     - For effect chains: direct path like [0]
     - For cue chains: path within item's :effects like [0]
   - :item-path - Path to parent item (required for cue chains only)
   - :owner-id - The :id of the item, clip, track or folder that owns the
     effect (cue chains and the timeline's): with the effect's own :id, how
     each of its edits finds it where it is when it's handled (the
     modulator's, reactivity plan 07; the colour's, N2; all, N14)
   - :effect - The effect instance map (required)
   - :effect-def - Effect definition from registry (required)
   - :dialog-data - Dialog state data for UI modes, etc. (required)
   - :current-phase - Current playback phase for timeline preview (optional)
   - :size - :full or :compact (sizing/dims). Compact, for a tight host
     such as the timeline's effect cards, puts the PARAMETERS header in the
     keyframe panel's header row, and that panel in the same scroll pane as
     the parameters"
  [{:keys [domain entity-key effect-path item-path owner-id
           effect effect-def dialog-data current-phase size]}]
  (let [dims (sizing/dims size)
        full-effect-path (compute-full-effect-path domain item-path effect-path)

        keyframe-mod (:keyframe-modulator effect)
        keyframe-enabled? (:enabled? keyframe-mod false)
        selected-kf-idx (:selected-keyframe keyframe-mod 0)
        keyframes (:keyframes keyframe-mod [])

        current-params (if (and keyframe-enabled? (seq keyframes))
                         (get-in keyframes [selected-kf-idx :params] {})
                         (:params effect {}))

        params-map (effect-param-ui/params-vector->map (:parameters effect-def []))

        ui-mode (get-in dialog-data [:ui-modes (if (some? (:id effect)) (:id effect) full-effect-path)])

        base-event-params (cond-> {:domain domain
                                   :entity-key entity-key
                                   :effect-path full-effect-path
                                   :effect-instance-id (:id effect)}
                            (some? owner-id) (assoc :owner-id owner-id))

        on-change-event (if keyframe-enabled?
                          (assoc base-event-params
                                 :event/type :keyframe/update-param
                                 :keyframe-idx selected-kf-idx)
                          (assoc base-event-params :event/type :chain/update-param))

        on-text-event (if keyframe-enabled?
                        (assoc base-event-params
                               :event/type :keyframe/update-param
                               :keyframe-idx selected-kf-idx)
                        (assoc base-event-params :event/type :chain/update-param-from-text))

        on-color-change-event (cond-> (if keyframe-enabled?
                                        {:event/type :keyframe/update-color-param
                                         :domain domain
                                         :entity-key entity-key
                                         :effect-instance-id (:id effect)
                                         :keyframe-idx selected-kf-idx}
                                        {:event/type :chain/update-color-param
                                         :domain domain
                                         :entity-key entity-key
                                         :effect-instance-id (:id effect)})
                                (some? owner-id) (assoc :owner-id owner-id))

        spatial-event-template (if keyframe-enabled?
                                 (assoc base-event-params
                                        :event/type :keyframe/update-spatial-params
                                        :keyframe-idx selected-kf-idx)
                                 (assoc base-event-params :event/type :chain/update-spatial-params))

        modulator-event-base (when-not keyframe-enabled? base-event-params)
        title (if effect-def
                (str "PARAMETERS: " (:name effect-def)
                     (when keyframe-enabled?
                       (str " (Keyframe " (inc selected-kf-idx) ")")))
                "PARAMETERS")
        keyframes-panel (when effect-def
                          (cond-> {:fx/type keyframe-panel/keyframe-modulator-panel
                                   :keyframe-modulator keyframe-mod
                                   :effect-keys base-event-params
                                   :current-phase current-phase
                                   :effect-def effect-def
                                   :size size}
                            (not (:section-headers? dims)) (assoc :title title)))
        header (when (:section-headers? dims)
                 {:fx/type :label
                  :text title
                  :style-class "header-section"})
        params (when effect-def
                 (if (:ui-hints effect-def)
                   {:fx/type custom-param-renderer-internal
                    :base-event-params base-event-params
                    :effect-def effect-def
                    :current-params current-params
                    :ui-mode ui-mode
                    :params-map params-map
                    :dialog-data dialog-data
                    :keyframe-enabled? keyframe-enabled?
                    :selected-kf-idx selected-kf-idx
                    :on-change-event on-change-event
                    :on-text-event on-text-event
                    :on-color-change-event on-color-change-event
                    :spatial-event-template spatial-event-template
                    :modulator-event-base modulator-event-base
                    :size size}
                   {:fx/type effect-param-ui/modulatable-param-controls-list
                    :params-map params-map
                    :current-params current-params
                    :on-change-event on-change-event
                    :on-text-event on-text-event
                    :enable-modulators? (not keyframe-enabled?)
                    :modulator-event-base modulator-event-base}))
        params-key (when (:ui-hints effect-def)
                     (if keyframe-enabled?
                       [full-effect-path :kf selected-kf-idx]
                       full-effect-path))
        scroll (fn [content key]
                 (cond-> {:fx/type :scroll-pane
                          :fit-to-width true
                          :style-class "scroll-pane-base"
                          :v-box/vgrow :always
                          :content content}
                   key (assoc :fx/key key)))
        advanced (transform-advanced/control effect-def effect base-event-params)
        placeholder {:fx/type :label
                     :text "Select an effect from the chain"
                     :style-class "dialog-placeholder-text"}]
    {:fx/type :v-box
     :spacing (:spacing dims)
     :style-class "dialog-section"
     :children (filterv some?
                        (cond
                          (not effect-def) [keyframes-panel header placeholder advanced]
                          (:section-headers? dims) [keyframes-panel header (scroll params params-key) advanced]
                          :else [(scroll {:fx/type :v-box
                                          :spacing (:spacing dims)
                                          :children (filterv some? [keyframes-panel
                                                                    (cond-> params params-key (assoc :fx/key params-key))
                                                                    advanced])}
                                         nil)]))}))
