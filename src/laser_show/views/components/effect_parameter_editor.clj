(ns laser-show.views.components.effect-parameter-editor
  "The effect parameter editor of the effect and cue chains and the timeline: the
   keyframe modulator panel, the parameters it edits (the keyframe's or the base ones)
   and the events they send, by domain."
  (:require
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.animation.keyframes :as kf]
   [laser-show.common.util :as u]
   [laser-show.views.components.visual-editors.keyframe-modulator-panel :as keyframe-panel]
   [laser-show.views.components.effect-param-ui :as effect-param-ui]
   [laser-show.views.components.modulator-param-control :as mod-param]
   [laser-show.views.components.parameter-controls :as param-controls]
   [laser-show.views.components.transform-advanced :as transform-advanced]
   [laser-show.views.components.visual-editors.sizing :as sizing]))

(defn- compute-full-effect-path
  [domain item-path effect-path]
  (if (#{:cue-chains :timeline-items :timeline-tracks} domain)
    (u/concatv item-path [:effects] effect-path)
    (vec effect-path)))

(defn effect-parameter-editor
  "An effect's parameter editor. :owner-id (the item, clip, track or folder holding the
   effect) with the effect's :id is how each edit finds it; :effect-ui, its editor's
   {:ui-modes :selected-keyframes :marked-keyframes :keyframe-params} (chain-paths :ui-path); :size :compact drops the title and shares one
   scroll pane; :lane-elsewhere? leaves out the keyframe lane, shown on the timeline."
  [{:keys [domain entity-key effect-path item-path owner-id
           effect effect-def effect-ui size lane-elsewhere?]}]
  (let [dims (sizing/dims size)
        full-effect-path (compute-full-effect-path domain item-path effect-path)

        keyframe-mod (:keyframe-modulator effect)
        keyframe-enabled? (:enabled? keyframe-mod false)
        keyframes (:keyframes keyframe-mod [])
        ui-key (chain-paths/ui-key {:effect-instance-id (:id effect) :effect-path full-effect-path})
        selected-kf-idx (kf/selected-index keyframes (get-in effect-ui [:selected-keyframes ui-key]))

        current-params (if (and keyframe-enabled? (seq keyframes))
                         (get-in keyframes [selected-kf-idx :params] {})
                         (:params effect {}))

        params-map (param-controls/params-vector->map (:parameters effect-def []))

        ui-mode (get-in effect-ui [:ui-modes ui-key])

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
        fixed-only? (let [params (:parameters effect-def)]
                      (and (seq params) (every? #(false? (:modulatable? %)) params)))
        keyframes-panel (when (and effect-def (not fixed-only?))
                          {:fx/type keyframe-panel/keyframe-modulator-panel
                           :keyframe-modulator keyframe-mod
                           :selected-idx selected-kf-idx
                           :marks (get-in effect-ui [:marked-keyframes ui-key])
                           :effect-keys base-event-params
                           :shown-param (get-in effect-ui [:keyframe-params ui-key])
                           :effect-def effect-def
                           :lane-elsewhere? lane-elsewhere?
                           :size size})
        pose-line (when (and keyframes-panel lane-elsewhere?)
                    {:fx/type keyframe-panel/pose-line
                     :keyframe-modulator keyframe-mod
                     :selected-idx selected-kf-idx
                     :marks (get-in effect-ui [:marked-keyframes ui-key])
                     :effect-keys base-event-params})
        header (when (:titles? dims)
                 {:fx/type :label
                  :text (if effect-def
                          (str "PARAMETERS: " (:name effect-def)
                               (when keyframe-enabled?
                                 (str " (Keyframe " (inc selected-kf-idx) ")")))
                          "PARAMETERS")
                  :style-class "section-title"})
        params (when effect-def
                 (if (:ui-hints effect-def)
                   {:fx/type effect-param-ui/custom-param-renderer
                    :effect-def effect-def
                    :current-params current-params
                    :ui-mode ui-mode
                    :params-map params-map
                    :enable-modulators? (not keyframe-enabled?)
                    :spatial-event-template spatial-event-template
                    :spatial-event-keys (assoc base-event-params :keyframe-idx (when keyframe-enabled? selected-kf-idx))
                    :on-change-event on-change-event
                    :on-text-event on-text-event
                    :on-mode-change-event (assoc base-event-params :event/type :chain/set-ui-mode)
                    :modulator-event-base modulator-event-base
                    :on-color-change-event on-color-change-event
                    :size size}
                   {:fx/type mod-param/modulatable-param-controls-list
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
                     :style-class "hint"}]
    {:fx/type :v-box
     :spacing (:spacing dims)
     :style-class "dialog-section"
     :children (filterv some?
                        (cond
                          (not effect-def) [keyframes-panel header placeholder advanced]
                          (:one-scroll? dims) [header
                                               (scroll {:fx/type :v-box
                                                        :spacing (:spacing dims)
                                                        :children (filterv some? [(if lane-elsewhere? pose-line keyframes-panel)
                                                                                  {:fx/type :v-box
                                                                                   :children [(cond-> params params-key (assoc :fx/key params-key))]}
                                                                                  (when lane-elsewhere? keyframes-panel)
                                                                                  advanced])}
                                                       (when params-key full-effect-path))]
                          :else [keyframes-panel header (scroll params params-key) advanced]))}))
