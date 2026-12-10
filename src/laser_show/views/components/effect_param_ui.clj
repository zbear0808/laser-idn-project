(ns laser-show.views.components.effect-param-ui
  "Shared effect parameter UI components.
   
   Used by both effect-chain-editor and cue-chain-editor to render
   effect parameters with standard controls (sliders, checkboxes, etc.)
   and custom visual editors (translate, corner-pin, RGB curves).
   
   Key Features:
   - Event-template pattern for flexible event routing
   - Support for visual/numeric mode toggle
   - Automatic control type selection based on parameter spec
   - Custom visual renderers for spatial and curve effects
   - Optional modulator support for numeric parameters
   
   Uses parameter-controls namespace for basic control components."
  (:require [laser-show.animation.modulator-registry :as reg]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.visual-editors.custom-param-renderers :as custom-renderers]
            [laser-show.views.components.visual-editors.hue-shift-canvas :as hue-shift-canvas]
            [laser-show.views.components.modulator-param-control :as mod-param]
            [laser-show.views.components.visual-editors.sizing :as sizing]
            [laser-show.views.components.zone-pattern-editor :as zone-pattern-editor]
            [clj-font-awesome.core :as fa]))

(def params-vector->map
  "Convert effect parameters from vector format (registry) to map format (UI).
   See parameter-controls/params-vector->map for full docs."
  param-controls/params-vector->map)

(def modulatable-param-controls-list
  "Parameter controls list with modulator support.
   See modulator-param-control/modulatable-param-controls-list for full docs."
  mod-param/modulatable-param-controls-list)

(defn- effect-address
  [spatial-event-keys]
  (select-keys spatial-event-keys [:domain :entity-key :effect-path :effect-instance-id :owner-id]))

(defn custom-param-renderer
  "Renders effect parameters with custom UI and mode toggle.
   
   Supports custom renderers:
   1. RGB Curves - Visual-only curve editor with R/G/B tabs
   2. Translate (spatial-2d) - Drag point to adjust X/Y position
   3. Corner Pin (corner-pin-2d) - Drag 4 corners for perspective mapping
   4. Rotation (rotation-dial) - Circular dial for angle adjustment
   5. Scale (scale-2d) - Rectangle with edge/corner handles for X/Y scaling
   6. Zone pattern and Map cycle (zones plan Z5) - The rows their style
      uses, each with its own modulator toggle, so they stay visual
   
   Props:
   - :effect-def - Effect definition with :ui-hints {:renderer :spatial-2d ...}
   - :current-params - Current parameter values map
   - :params-map - Parameter specifications map (from params-vector->map)
   - :ui-mode - Current UI mode (:visual or :numeric)
   - :dialog-data - Dialog state data (for curve editor channel tracking, ui-modes)
   - :enable-modulators? - Enable modulator toggle buttons on numeric params (default false)
   - :size - :compact (no :size) or :full, each visual editor's
     (sizing/dims); compact also drops the mode row's label
   
   Event template props (for visual editors):
   - :spatial-event-template - Base event for spatial param updates (translate, corner-pin)
   - :spatial-event-keys - Additional keys to pass through: the effect,
     :domain, :entity-key, :effect-path and :effect-instance-id (and
     :owner-id), which the other visual editors' events (RGB curves, the
     zone selector, scale, the resets) name it by too (effect-address)
   
   Event template props (for param controls):
   - :on-change-event - Event template for param value changes
   - :on-text-event - Event template for text field updates
   - :on-mode-change-event - Event template for visual/numeric mode toggle
   - :modulator-event-base - Base event template for modulator operations (domain, entity-key, effect-path)"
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
                                                 :oklab-hue-shift-strip :zone-pattern :map-cycle}
                                               renderer-type)
        actual-mode (cond
                      single-param-visual-editor? (or ui-mode (:default-mode ui-hints :visual))
                      has-modulators? :numeric
                      :else (or ui-mode (:default-mode ui-hints :visual)))
        param-list-type (if enable-modulators?
                          mod-param/modulatable-param-controls-list
                          param-controls/param-controls-list)]
    (cond
      (= renderer-type :rgb-curves)
      {:fx/type custom-renderers/rgb-curves-visual-editor
       :current-params current-params
       :event-template (assoc address :event/type :chain/update-curve-point)
       :dialog-data dialog-data
       :size size}

      (= renderer-type :zone-selector)
      {:fx/type custom-renderers/zone-selector-visual-editor
       :fx/key canvas-fx-key
       :current-params current-params
       :event-template address}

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
                      :spatial-2d {:fx/type custom-renderers/translate-visual-editor
                                   :fx/key canvas-fx-key
                                   :size size
                                   :current-params current-params
                                   :param-specs (:parameters effect-def)
                                   :event-template (merge spatial-event-template spatial-event-keys)
                                   :fx-key canvas-fx-key}

                      :corner-pin-2d {:fx/type custom-renderers/corner-pin-visual-editor
                                      :fx/key canvas-fx-key
                                      :hint-text "Drag corners to adjust perspective mapping"
                                      :size size
                                      :current-params current-params
                                      :param-specs (:parameters effect-def)
                                      :event-template (merge spatial-event-template spatial-event-keys)
                                      :fx-key canvas-fx-key}

                      :rotation-dial {:fx/type custom-renderers/rotate-visual-editor
                                      :fx/key canvas-fx-key
                                      :size size
                                      :current-params current-params
                                      :event-template on-change-event
                                      :reset-event (assoc address :event/type :chain/reset-params)
                                      :fx-key canvas-fx-key
                                      :enable-modulator? enable-modulators?
                                      :param-spec (get params-map :angle)
                                      :modulator-event-base modulator-event-base}

                      :scale-2d {:fx/type custom-renderers/scale-visual-editor
                                 :fx/key canvas-fx-key
                                 :size size
                                 :current-params current-params
                                 :param-specs (:parameters effect-def)
                                 :event-template (assoc address :event/type :chain/update-scale-params)
                                 :reset-event (assoc address :event/type :chain/reset-params)
                                 :fx-key canvas-fx-key}

                      :hue-slider {:fx/type custom-renderers/hue-visual-editor
                                   :fx/key canvas-fx-key
                                   :size size
                                   :current-params current-params
                                   :event-template on-change-event
                                   :fx-key canvas-fx-key
                                   :enable-modulator? enable-modulators?
                                   :param-spec (get params-map :hue)
                                   :modulator-event-base modulator-event-base}

                      :hue-shift-strip {:fx/type custom-renderers/hue-shift-strip-visual-editor
                                        :fx/key canvas-fx-key
                                        :size size
                                        :current-params current-params
                                        :event-template on-change-event
                                        :color-fn hue-shift-canvas/hsv-hue->rgb
                                        :gradient-key :hsv
                                        :fx-key canvas-fx-key
                                        :enable-modulator? enable-modulators?
                                        :param-spec (get params-map :degrees)
                                        :modulator-event-base modulator-event-base}

                      :oklab-hue-shift-strip {:fx/type custom-renderers/hue-shift-strip-visual-editor
                                              :fx/key canvas-fx-key
                                              :size size
                                              :current-params current-params
                                              :event-template on-change-event
                                              :color-fn hue-shift-canvas/oklab-hue->rgb
                                              :gradient-key :oklab
                                              :fx-key canvas-fx-key
                                              :enable-modulator? enable-modulators?
                                              :param-spec (get params-map :degrees)
                                              :modulator-event-base modulator-event-base}

                      :set-color-picker {:fx/type custom-renderers/set-color-picker-visual-editor
                                         :fx/key canvas-fx-key
                                         :size size
                                         :current-params current-params
                                         :event-template on-color-change-event
                                         :fx-key canvas-fx-key}

                      (:zone-pattern :map-cycle) {:fx/type (if (= :zone-pattern renderer-type)
                                                             zone-pattern-editor/pattern-visual
                                                             zone-pattern-editor/map-cycle-visual)
                                                  :current-params current-params
                                                  :params-map params-map
                                                  :on-change-event on-change-event
                                                  :on-text-event on-text-event
                                                  :modulator-event-base (when enable-modulators? modulator-event-base)
                                                  :effect-keys spatial-event-keys
                                                  :size size}

                      {:fx/type param-list-type
                       :params-map params-map
                       :current-params current-params
                       :on-change-event on-change-event
                       :on-text-event on-text-event
                       :modulator-event-base modulator-event-base})

                    {:fx/type param-list-type
                     :params-map params-map
                     :current-params current-params
                     :on-change-event on-change-event
                     :on-text-event on-text-event
                     :modulator-event-base modulator-event-base})]})))
