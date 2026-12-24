(ns laser-show.views.components.effect-param-ui
  "The effect parameter UI both chain editors use: standard controls, or a custom visual
   editor (translate, corner pin, rotation, scale, warp, clip, RGB curves, reroute)
   with a visual/numeric mode toggle, sending events made from the templates it is
   given."
  (:require [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.warp :as warp]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.visual-editors.custom-param-renderers :as custom-renderers]
            [laser-show.views.components.visual-editors.hue-shift-canvas :as hue-shift-canvas]
            [laser-show.views.components.modulator-param-control :as mod-param]
            [laser-show.views.components.visual-editors.sizing :as sizing]
            [laser-show.views.components.visual-editors.warp-canvas :as warp-canvas]
            [laser-show.views.components.reroute-editor :as reroute-editor]
            [clj-font-awesome.core :as fa]))

(defn- effect-address
  [spatial-event-keys]
  (select-keys spatial-event-keys [:domain :entity-key :effect-path :effect-instance-id :owner-id]))

(defn- warp-reset
  [address spatial-event keyframe-idx]
  (if keyframe-idx
    (fn [_]
      (gesture/dispatch-as-one!
       "Reset Warp" [:warp-reset address]
       (for [[id {:keys [x y]}] warp-canvas/param-map]
         (assoc spatial-event
                :param-map warp-canvas/param-map :point-id id
                :x (warp/handle-identity x) :y (warp/handle-identity y)))))
    (assoc address :event/type :chain/reset-params :defaults-map warp/handle-identity)))

(defn custom-param-renderer
  "An effect's parameters with its custom renderer (:ui-hints :renderer) and the mode
   toggle; numeric while a modulator is active, except for the single-parameter editors.
   :spatial-event-keys name the effect in every visual editor's event."
  [{:keys [effect-def current-params ui-mode params-map dialog-data
           spatial-event-template spatial-event-keys
           on-change-event on-text-event on-mode-change-event modulator-event-base
           enable-modulators? on-color-change-event size]}]
  (let [dims (sizing/dims size)
        effect-path (get spatial-event-keys :effect-path)
        keyframe-idx (get spatial-event-keys :keyframe-idx)
        canvas-fx-key (if keyframe-idx
                        [effect-path :kf keyframe-idx]
                        effect-path)
        address (effect-address spatial-event-keys)

        ui-hints (:ui-hints effect-def)
        renderer-type (:renderer ui-hints)
        has-modulators? (boolean (some (fn [[_k v]] (reg/active-modulator? v)) current-params))
        single-param-visual-editor? (contains? #{:rotation-dial :hue-slider :hue-shift-strip
                                                 :oklab-hue-shift-strip :reroute}
                                               renderer-type)
        actual-mode (if (and has-modulators? (not single-param-visual-editor?))
                      :numeric
                      (or ui-mode (:default-mode ui-hints :visual)))
        param-list {:fx/type (if enable-modulators?
                               mod-param/modulatable-param-controls-list
                               param-controls/param-controls-list)
                    :params-map params-map
                    :current-params current-params
                    :on-change-event on-change-event
                    :on-text-event on-text-event
                    :modulator-event-base modulator-event-base}
        canvas {:fx/key canvas-fx-key :size size :current-params current-params :fx-key canvas-fx-key}
        modulatable {:enable-modulator? enable-modulators? :modulator-event-base modulator-event-base}]
    (cond
      (= renderer-type :rgb-curves)
      {:fx/type custom-renderers/rgb-curves-visual-editor
       :current-params current-params
       :event-template (assoc address :event/type :chain/update-curve-point)
       :dialog-data dialog-data
       :size size}

      :else
      {:fx/type :v-box
       :spacing (:spacing dims)
       :children [{:fx/type :h-box
                   :spacing 6
                   :alignment :center-left
                   :padding {:bottom (:spacing dims)}
                   :children (filterv some?
                                      [(when (:titles? dims)
                                         {:fx/type :label
                                          :text "Edit Mode:"
                                          :style-class ["label-hint"]
                                          :style "-fx-font-size: 10; -fx-font-style: normal;"})
                                       (let [disable-visual? (and has-modulators? (not single-param-visual-editor?))]
                                         (cond-> {:fx/type :button
                                                  :text "Visual"
                                                  :graphic {:fx/type fa/icon :name :eye :size 9}
                                                  :disable disable-visual?
                                                  :style-class [(cond
                                                                  disable-visual? "chip"
                                                                  (= actual-mode :visual) "chip-selected"
                                                                  :else "chip")]
                                                  :style (str "-fx-font-size: 9; -fx-padding: 3 10;"
                                                              (when disable-visual? " -fx-cursor: not-allowed;"))}
                                           (and (not disable-visual?) on-mode-change-event)
                                           (assoc :on-action (assoc on-mode-change-event :mode :visual))))
                                       (cond-> {:fx/type :button
                                                :text "Numeric"
                                                :graphic {:fx/type fa/icon :name :sliders :size 9}
                                                :style-class [(if (= actual-mode :numeric) "chip-selected" "chip")]
                                                :style "-fx-font-size: 9; -fx-padding: 3 10;"}
                                         on-mode-change-event
                                         (assoc :on-action (assoc on-mode-change-event :mode :numeric)))
                                       (when (and has-modulators? (not single-param-visual-editor?))
                                         {:fx/type :label
                                          :text "(modulators active)"
                                          :style-class ["label-hint"]
                                          :style "-fx-font-size: 9;"})])}

                  (if (= actual-mode :visual)
                    (case renderer-type
                      :spatial-2d (assoc canvas
                                         :fx/type custom-renderers/translate-visual-editor
                                         :param-specs (:parameters effect-def)
                                         :event-template (merge spatial-event-template spatial-event-keys))

                      :corner-pin-2d (assoc canvas
                                            :fx/type custom-renderers/corner-pin-visual-editor
                                            :hint-text "Drag corners to adjust perspective mapping"
                                            :param-specs (:parameters effect-def)
                                            :event-template (merge spatial-event-template spatial-event-keys))

                      :rotation-dial (merge canvas modulatable
                                            {:fx/type custom-renderers/rotate-visual-editor
                                             :event-template on-change-event
                                             :reset-event (assoc on-change-event :param-key :angle
                                                                 :value (:default (get params-map :angle)))
                                             :param-spec (get params-map :angle)})

                      :scale-2d (assoc canvas
                                       :fx/type custom-renderers/scale-visual-editor
                                       :param-specs (:parameters effect-def)
                                       :event-template (merge spatial-event-template spatial-event-keys)
                                       :on-change-event on-change-event)

                      :warp-2d (let [spatial-event (merge spatial-event-template spatial-event-keys)]
                                 (assoc canvas
                                        :fx/type custom-renderers/warp-visual-editor
                                        :param-specs (:parameters effect-def)
                                        :event-template spatial-event
                                        :on-reset (warp-reset address spatial-event keyframe-idx)))

                      :clip-2d (assoc canvas
                                      :fx/type custom-renderers/clip-visual-editor
                                      :param-specs (:parameters effect-def)
                                      :event-template (merge spatial-event-template spatial-event-keys)
                                      :on-change-event on-change-event)

                      :hue-slider (merge canvas modulatable
                                         {:fx/type custom-renderers/hue-visual-editor
                                          :event-template on-change-event
                                          :param-spec (get params-map :hue)})

                      :hue-shift-strip (merge canvas modulatable
                                              {:fx/type custom-renderers/hue-shift-strip-visual-editor
                                               :event-template on-change-event
                                               :color-fn hue-shift-canvas/hsv-hue->rgb
                                               :gradient-key :hsv
                                               :param-spec (get params-map :degrees)})

                      :oklab-hue-shift-strip (merge canvas modulatable
                                                    {:fx/type custom-renderers/hue-shift-strip-visual-editor
                                                     :event-template on-change-event
                                                     :color-fn hue-shift-canvas/oklab-hue->rgb
                                                     :gradient-key :oklab
                                                     :param-spec (get params-map :degrees)})

                      :set-color-picker (assoc canvas
                                               :fx/type custom-renderers/set-color-picker-visual-editor
                                               :event-template on-color-change-event)

                      :reroute {:fx/type reroute-editor/reroute-visual
                                :current-params current-params
                                :params-map params-map
                                :on-change-event on-change-event}

                      param-list)
                    param-list)]})))
