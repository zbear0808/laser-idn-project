(ns laser-show.views.components.visual-editors.custom-param-renderers
  "Custom parameter renderers for effects with specialized UI needs.
   
   Provides visual editors for effects like:
   - Translate: 2D point dragging for X/Y position
   - Corner Pin: 4-corner quadrilateral manipulation
   - Rotation: Circular dial for angle adjustment
   - Scale: Rectangle with edge/corner handles for X/Y scaling
   - RGB Curves: Photoshop-style curve editor for color channel adjustment
   - Hue Slider: Horizontal gradient for hue selection
   
   All visual editors use the event-template pattern:
   - :event-template - Base event map that will be augmented with parameter values
   - :current-params - Current parameter values for the effect
   - :reset-event - (where applicable) Event for resetting to defaults
   
   Single-parameter visual editors (rotation, hue, hue-shift) support optional
   modulator toggle to enable animation without switching to numeric mode.

   Each editor takes :size, :compact (no :size) or :full (sizing/dims):
   compact draws a smaller canvas, drops the hint line, and puts a 2D
   canvas's readouts and buttons beside it."
  (:require [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]
            [laser-show.views.components.visual-editors.rotate-canvas :as rotate-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.curve-canvas :as curve-canvas]
            [laser-show.views.components.visual-editors.hue-canvas :as hue-canvas]
            [laser-show.views.components.visual-editors.hue-shift-canvas :as hue-shift-canvas]
            [laser-show.views.components.visual-editors.sizing :as sizing]
            [laser-show.views.components.tabs :as tabs]
            [laser-show.views.components.modulator-param-control :as mod-param] 
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.common.util :as u]))

(defn- editor-box
  [dims style-classes children]
  {:fx/type :v-box
   :spacing (:spacing dims)
   :padding (:padding dims)
   :style-class style-classes
   :children (filterv some? children)})

(defn- hint-line
  [dims text style-class]
  (when (:hints? dims)
    {:fx/type :label
     :text text
     :style-class [style-class]}))

(defn- with-hint
  [dims text canvas]
  (if (:hints? dims)
    canvas
    {:fx/type :label
     :graphic canvas
     :content-display :graphic-only
     :tooltip {:fx/type :tooltip :text text}
     :style-class ["visual-editor-hinted"]}))

(defn- canvas-and-readouts
  [dims canvas readouts]
  (if (:readouts-beside? dims)
    [{:fx/type :h-box
      :spacing (:spacing dims)
      :alignment :center-left
      :children [canvas
                 {:fx/type :v-box
                  :spacing (:spacing dims)
                  :children (filterv some? readouts)}]}]
    (into [canvas] (filter some?) readouts)))

(defn- readout-row
  [dims children]
  {:fx/type :h-box
   :spacing (:readout-gap dims)
   :alignment :center
   :children children})

(defn- readout-key
  [event-template fx-key]
  [(:domain event-template) (:entity-key event-template) fx-key])

(defn- point-text
  [axis id label points]
  (format "%s: %.3f" label (double (get (u/seek #(= id (:id %)) points) axis))))

(defn- translate-x-text [points] (point-text :x :center "X" points))

(defn- translate-y-text [points] (point-text :y :center "Y" points))

(defn- corner-text
  [id label points]
  (let [{:keys [x y]} (u/seek #(= id (:id %)) points)]
    (format "%s: (%.2f, %.2f)" label (double x) (double y))))

(defn- tl-text [points] (corner-text :tl "TL" points))
(defn- tr-text [points] (corner-text :tr "TR" points))
(defn- bl-text [points] (corner-text :bl "BL" points))
(defn- br-text [points] (corner-text :br "BR" points))

(defn- angle-text [angle] (format "Angle: %.1f°" (double angle)))

(defn- scale-x-text [{:keys [x]}] (format "X: %.2f" (double x)))

(defn- scale-y-text [{:keys [y]}] (format "Y: %.2f" (double y)))

(defn- hue-text [hue] (format "Hue: %.1f°" (double hue)))

(defn- shift-text [degrees] (format "Shift: %.1f°" (double degrees)))

(defn translate-visual-editor
  "Visual editor for translate effect - single draggable center point.
   
   Props:
   - :current-params - Current parameter values {:x ... :y ...}
   - :event-template - Base event map for on-point-drag (will add :param-map)
   - :param-specs - Parameter specifications: the canvas spans :x's and :y's ranges
   - :fx-key - Unique key for spatial canvas
   - :size - :compact (no :size) or :full (sizing/dims)"
  [{:keys [current-params param-specs event-template fx-key size]}]
  {:pre [(some? event-template)]}
  (let [dims (sizing/dims size)
        side (:square dims)
        x-spec (u/seek #(= :x (:key %)) param-specs)
        y-spec (u/seek #(= :y (:key %)) param-specs)
        x (param-controls/static-value x-spec (:x current-params))
        y (param-controls/static-value y-spec (:y current-params))
        on-point-drag-event (assoc event-template :param-map {:center {:x :x :y :y}})
        hint "Drag the point to adjust translation"
        points [{:id :center
                 :x x
                 :y y
                 :color "#4CAF50"
                 :label ""}]
        readouts [{:fx/type ci/live-readout
                   :readout-key (readout-key event-template fx-key)
                   :value points
                   :text-fn #'translate-x-text
                   :style-class ["text-monospace"]}
                  {:fx/type ci/live-readout
                   :readout-key (readout-key event-template fx-key)
                   :value points
                   :text-fn #'translate-y-text
                   :style-class ["text-monospace"]}]]
    (editor-box
     dims (:translate-box-class dims)
     (into [(hint-line dims hint "label-hint")]
           (canvas-and-readouts
            dims
            (with-hint dims hint
              {:fx/type spatial-canvas/spatial-canvas
               :fx/key fx-key
               :width side
               :height side
               :bounds {:x-min (:min x-spec) :x-max (:max x-spec)
                        :y-min (:min y-spec) :y-max (:max y-spec)}
               :points points
               :readout-key (readout-key event-template fx-key)
               :on-point-drag on-point-drag-event})
            (if (:readouts-beside? dims)
              readouts
              [(readout-row dims readouts)]))))))

(defn corner-pin-visual-editor
  "Visual editor for corner pin effect - 4 draggable corners.
   
   Props:
   - :current-params - Current parameter values {:tl-x :tl-y :tr-x ...}
   - :event-template - Base event map for on-point-drag (will add :param-map)
   - :reset-event - (optional) Event to dispatch on reset button click
   - :param-specs - (optional) Parameter specifications: the canvas spans
     :tl-x's and :tl-y's ranges, else -1 to 1
   - :fx-key - Unique key for spatial canvas
   - :hint-text - How to use it, in the host's words: the hint line above
     the canvas, or its tooltip where the size has no hint line
   - :size - :compact (no :size) or :full (sizing/dims)"
  [{:keys [current-params param-specs event-template reset-event fx-key hint-text size]}]
  {:pre [(some? event-template) (string? hint-text)]}
  (let [dims (sizing/dims size)
        side (:square dims)
        corner #(param-controls/static-value {:default (shape/corner-pin-identity %)} (get current-params %))
        tl-x (corner :tl-x)
        tl-y (corner :tl-y)
        tr-x (corner :tr-x)
        tr-y (corner :tr-y)
        bl-x (corner :bl-x)
        bl-y (corner :bl-y)
        br-x (corner :br-x)
        br-y (corner :br-y)

        {:keys [x-min x-max y-min y-max]}
        (if param-specs
          (let [x-spec (u/seek #(= :tl-x (:key %)) param-specs)
                y-spec (u/seek #(= :tl-y (:key %)) param-specs)]
            {:x-min (:min x-spec) :x-max (:max x-spec)
             :y-min (:min y-spec) :y-max (:max y-spec)})
          {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0})

        corner-param-map {:tl {:x :tl-x :y :tl-y}
                          :tr {:x :tr-x :y :tr-y}
                          :bl {:x :bl-x :y :bl-y}
                          :br {:x :br-x :y :br-y}}
        on-point-drag-event (assoc event-template :param-map corner-param-map)

        points [{:id :tl :x tl-x :y tl-y :color "#FF5722" :label "TL"}
                {:id :tr :x tr-x :y tr-y :color "#4CAF50" :label "TR"}
                {:id :bl :x bl-x :y bl-y :color "#2196F3" :label "BL"}
                {:id :br :x br-x :y br-y :color "#FFC107" :label "BR"}]
        coord (fn [text-fn style-class]
                {:fx/type ci/live-readout
                 :readout-key (readout-key event-template fx-key)
                 :value points
                 :text-fn text-fn
                 :style-class [style-class]})
        coords [(coord #'tl-text "visual-editor-coord-tl")
                (coord #'tr-text "visual-editor-coord-tr")
                (coord #'bl-text "visual-editor-coord-bl")
                (coord #'br-text "visual-editor-coord-br")]
        reset-button (when reset-event
                       {:fx/type :button
                        :text (if (:short-labels? dims) "Reset" "Reset to Defaults")
                        :style-class ["visual-editor-reset-btn"]
                        :on-action reset-event})]

    (editor-box
     dims (:box-class dims)
     (into [(hint-line dims hint-text "visual-editor-hint")]
           (canvas-and-readouts
            dims
            (with-hint dims hint-text
              {:fx/type spatial-canvas/spatial-canvas
               :fx/key fx-key
               :width side
               :height side
               :bounds {:x-min x-min :x-max x-max
                        :y-min y-min :y-max y-max}
               :points points
               :readout-key (readout-key event-template fx-key)
               :lines [{:from :tl :to :tr :color "#7AB8FF" :line-width 2}
                       {:from :tr :to :br :color "#7AB8FF" :line-width 2}
                       {:from :br :to :bl :color "#7AB8FF" :line-width 2}
                       {:from :bl :to :tl :color "#7AB8FF" :line-width 2}]
               :polygon {:points [:tl :tr :br :bl] :color "#4A6FA520"}
               :on-point-drag on-point-drag-event})
            (if (:readouts-beside? dims)
              (conj coords reset-button)
              [{:fx/type :v-box
                :spacing (:spacing dims)
                :children [(readout-row dims (subvec coords 0 2))
                           (readout-row dims (subvec coords 2 4))]}
               reset-button]))))))

(defn rotate-visual-editor
  "Visual editor for rotation effect - circular dial.
  
  Props:
  - :current-params - Current parameter values {:angle ...}
  - :event-template - Base event map for on-angle-change (will add :param-key :value)
  - :reset-event - Event to dispatch on right-click reset
  - :fx-key - Unique key for canvas
  - :param-spec - Parameter spec for :angle (used by modulator)
  - :size - :compact (no :size) or :full (sizing/dims)
  
  Modulator support (optional):
  - :enable-modulator? - Show modulator toggle button
  - :modulator-event-base - Base event for modulator operations"
  [{:keys [current-params event-template reset-event fx-key size
           enable-modulator? param-spec modulator-event-base]}]
  {:pre [(some? event-template) (some? reset-event)]}
  (let [dims (sizing/dims size)
        angle-value (get current-params :angle 0.0)
        is-modulated? (reg/active-modulator? angle-value)
        static-angle (param-controls/static-value param-spec angle-value)
        hint "Drag dial to adjust rotation • Right-click to reset"
        header (when (and enable-modulator? modulator-event-base)
                 {:fx/type mod-param/visual-editor-modulator-header
                  :param-key :angle
                  :param-spec param-spec
                  :current-value angle-value
                  :modulator-event-base modulator-event-base
                  :size size})
        readout (if is-modulated?
                  {:fx/type :label
                   :text "Angle: (modulated)"
                   :style-class ["text-monospace"]}
                  {:fx/type ci/live-readout
                   :readout-key (readout-key event-template fx-key)
                   :value (double static-angle)
                   :text-fn #'angle-text
                   :style-class ["text-monospace"]})
        params (when is-modulated?
                 {:fx/type mod-param/visual-editor-modulator-params
                  :param-key :angle
                  :param-spec param-spec
                  :current-value angle-value
                  :modulator-event-base modulator-event-base})
        canvas {:fx/type rotate-canvas/rotate-canvas
                :fx/key fx-key
                :width (:square dims)
                :height (:square dims)
                :labels? (:canvas-labels? dims)
                :angle static-angle
                :readout-key (readout-key event-template fx-key)
                :on-angle-change (when-not is-modulated? event-template)
                :on-reset (when-not is-modulated? reset-event)}]
    (editor-box
     dims (:box-class dims)
     (if (:readouts-beside? dims)
       (conj (canvas-and-readouts dims (with-hint dims hint canvas) [header readout]) params)
       [header
        params
        (when-not is-modulated?
          (hint-line dims hint "visual-editor-hint"))
        canvas
        (readout-row dims [readout])]))))

(defn scale-visual-editor
  "Visual editor for scale effect - centered rectangle with handles.
  
  Props:
  - :current-params - Current parameter values {:x-scale :y-scale :uniform? ...}
  - :param-specs - The scale effect's parameters: a stored scale that
    isn't a finite number shows its :default
  - :event-template - Base event map for on-scale-change
  - :reset-event - Event to dispatch on right-click reset
  - :fx-key - Unique key for canvas
  - :size - :compact (no :size) or :full (sizing/dims)"
  [{:keys [current-params param-specs event-template reset-event fx-key size]}]
  {:pre [(some? event-template) (some? reset-event)]}
  (let [dims (sizing/dims size)
        spec (fn [k] (u/seek #(= k (:key %)) param-specs))
        x-scale (param-controls/static-value (spec :x-scale) (:x-scale current-params))
        y-scale (param-controls/static-value (spec :y-scale) (:y-scale current-params))
        uniform? (get current-params :uniform? false)
        on-uniform-change-event (assoc event-template :param-key :uniform?)
        hint "Drag handles to scale • Right-click to reset"
        x-label {:fx/type ci/live-readout
                 :readout-key (readout-key event-template fx-key)
                 :value {:x x-scale :y y-scale}
                 :text-fn #'scale-x-text
                 :style-class ["visual-editor-coord-tl"]}
        y-label {:fx/type ci/live-readout
                 :readout-key (readout-key event-template fx-key)
                 :value {:x x-scale :y y-scale}
                 :text-fn #'scale-y-text
                 :style-class ["visual-editor-coord-tr"]}
        uniform {:fx/type :check-box
                 :text (if (:short-labels? dims) "Uniform" "Uniform Scale")
                 :selected uniform?
                 :style-class ["scale-uniform-checkbox"]
                 :on-selected-changed (assoc on-uniform-change-event :value (not uniform?))}]

    (editor-box
     dims (:box-class dims)
     (into [(hint-line dims hint "visual-editor-hint")]
           (canvas-and-readouts
            dims
            (with-hint dims hint
              {:fx/type scale-canvas/scale-canvas
               :fx/key fx-key
               :width (:square dims)
               :height (:square dims)
               :margin (:scale-margin dims)
               :pick-radius (:scale-pick-radius dims)
               :x-scale x-scale
               :y-scale y-scale
               :uniform? uniform?
               :readout-key (readout-key event-template fx-key)
               :on-scale-change event-template
               :on-reset reset-event})
            (if (:readouts-beside? dims)
              [x-label y-label uniform]
              [(readout-row dims [x-label y-label])
               uniform]))))))

(def ^:private curve-tab-definitions
  [{:id :r :label "Red"}
   {:id :g :label "Green"}
   {:id :b :label "Blue"}])

(defn- curve-channel-color
  [channel]
  (case channel
    :r "#FF5555"
    :g "#55FF55"
    :b "#5555FF"
    "#FFFFFF"))

(defn- curve-editor-for-channel
  [{:keys [event-template channel current-points size]}]
  (let [dims (sizing/dims size)
        {:keys [domain entity-key effect-path]} event-template
        color (curve-channel-color channel)
        add-event (assoc event-template
                         :event/type :chain/add-curve-point
                         :channel channel)
        update-event (assoc event-template
                            :event/type :chain/update-curve-point
                            :channel channel)
        remove-event (assoc event-template
                            :event/type :chain/remove-curve-point
                            :channel channel)
        canvas-key [domain entity-key effect-path channel]
        hint "Click to add point • Drag to move • Right-click to delete"]
    (editor-box
     dims (:box-class dims)
     [(with-hint dims hint
        {:fx/type curve-canvas/curve-canvas
         :fx/key canvas-key
         :width (:square dims)
         :height (:square dims)
         :padding (:curve-padding dims)
         :labels? (:canvas-labels? dims)
         :color color
         :control-points current-points
         :on-add-point add-event
         :on-update-point update-event
         :on-remove-point remove-event})
      (hint-line dims hint "visual-editor-hint")])))

(defn rgb-curves-visual-editor
  "Visual editor for RGB curves effect with tabbed R/G/B interface.
    
    Props:
    - :current-params - Current parameter values
    - :event-template - Base event map containing :domain, :entity-key,
      :effect-path and the effect's :effect-instance-id
    - :dialog-data - Dialog state containing UI modes and active channel:
      the effect's, under its id (events.handlers.chain.params/ui-mode-key)
    - :size - :compact (no :size) or :full (sizing/dims)"
  [{:keys [current-params event-template dialog-data size]}]
  (let [{:keys [effect-path effect-instance-id]} event-template

        active-channel (get-in dialog-data [:ui-modes (if (some? effect-instance-id) effect-instance-id effect-path)
                                            :active-curve-channel]
                               :r)

        r-points (get current-params :r-curve-points curves/identity-points)
        g-points (get current-params :g-curve-points curves/identity-points)
        b-points (get current-params :b-curve-points curves/identity-points)

        active-points (case active-channel
                        :r r-points
                        :g g-points
                        :b b-points
                        r-points)

        tab-change-event (assoc event-template
                                :event/type :chain/set-active-curve-channel)]
    {:fx/type :v-box
     :spacing 0
     :style-class ["visual-editor"]
     :children [{:fx/type tabs/styled-tab-bar
                 :tabs curve-tab-definitions
                 :active-tab active-channel
                 :on-tab-change tab-change-event}
                {:fx/type curve-editor-for-channel
                 :event-template event-template
                 :channel active-channel
                 :current-points active-points
                 :size size}]}))

(defn hue-visual-editor
  "Visual editor for set-hue effect - horizontal gradient slider.
   
   Shows a horizontal bar with the full hue spectrum from 0° to 360°.
   Dragging adjusts the hue value in real-time.
   
   Props:
   - :current-params - Current parameter values {:hue ...}
   - :event-template - Base event for on-drag (will add :param-key :value)
   - :fx-key - Unique key for canvas (should NOT include current value)
   - :param-spec - Parameter spec for :hue (used by modulator)
   - :size - :compact (no :size) or :full (sizing/dims)
   
   Modulator support (optional):
   - :enable-modulator? - Show modulator toggle button
   - :modulator-event-base - Base event for modulator operations"
  [{:keys [current-params event-template fx-key size
           enable-modulator? param-spec modulator-event-base]}]
  (let [dims (sizing/dims size)
        hue-value (get current-params :hue 0.0)
        is-modulated? (reg/active-modulator? hue-value)
        static-hue (param-controls/static-value param-spec hue-value)
        hint "Drag to select hue"]
    (editor-box
     dims (:box-class dims)
     [(when (and enable-modulator? modulator-event-base)
        {:fx/type mod-param/visual-editor-modulator-header
         :param-key :hue
         :param-spec param-spec
         :current-value hue-value
         :modulator-event-base modulator-event-base
         :size size})

      (when is-modulated?
        {:fx/type mod-param/visual-editor-modulator-params
         :param-key :hue
         :param-spec param-spec
         :current-value hue-value
         :modulator-event-base modulator-event-base})

      (when-not is-modulated?
        (hint-line dims hint "visual-editor-hint"))

      (with-hint dims hint
        {:fx/type hue-canvas/hue-canvas
         :fx/key fx-key
         :hue static-hue
         :size size
         :readout-key (readout-key event-template fx-key)
         :on-hue-change (when-not is-modulated? event-template)})

      (when (or (:strip-readouts? dims) is-modulated?)
        (readout-row dims [(if is-modulated?
                             {:fx/type :label
                              :text "Hue: (modulated)"
                              :style-class ["text-monospace"]}
                             {:fx/type ci/live-readout
                              :readout-key (readout-key event-template fx-key)
                              :value (double static-hue)
                              :text-fn #'hue-text
                              :style-class ["text-monospace"]})]))])))

(defn hue-shift-strip-visual-editor
  "Visual editor for hue shift effect - shows input/output hue transformation.
   
   Displays two horizontal strips:
   - Top: Static input hue spectrum (0° to 360°)
   - Bottom: Shifted output hue spectrum
   
   Drag left/right to adjust the shift amount (-180° to +180°).
   
   Props:
   - :current-params - Current parameter values {:degrees ...}
   - :event-template - Base event for on-drag (will add :param-key :value)
   - :color-fn - Function (degrees -> Color) for rendering the hue gradient strips
   - :gradient-key - Which cached gradient to use (:hsv or :oklab)
   - :fx-key - Unique key for canvas (should NOT include current value)
   - :param-spec - Parameter spec for :degrees (used by modulator)
   - :size - :compact (no :size) or :full (sizing/dims)
   
   Modulator support (optional):
   - :enable-modulator? - Show modulator toggle button
   - :modulator-event-base - Base event for modulator operations"
  [{:keys [current-params event-template color-fn gradient-key fx-key size
           enable-modulator? param-spec modulator-event-base]}]
  (let [dims (sizing/dims size)
        degrees-value (get current-params :degrees 0.0)
        is-modulated? (reg/active-modulator? degrees-value)
        static-degrees (param-controls/static-value param-spec degrees-value)
        hint "Drag left/right to shift hue"]
    (editor-box
     dims (:box-class dims)
     [(when (and enable-modulator? modulator-event-base)
        {:fx/type mod-param/visual-editor-modulator-header
         :param-key :degrees
         :param-spec param-spec
         :current-value degrees-value
         :modulator-event-base modulator-event-base
         :size size})

      (when-not is-modulated?
        (hint-line dims hint "visual-editor-hint"))

      (with-hint dims hint
        {:fx/type hue-shift-canvas/hue-shift-canvas
         :fx/key fx-key
         :degrees static-degrees
         :color-fn color-fn
         :gradient-key gradient-key
         :size size
         :readout-key (readout-key event-template fx-key)
         :on-degrees-change (when-not is-modulated? event-template)})

      (when is-modulated?
        {:fx/type mod-param/visual-editor-modulator-params
         :param-key :degrees
         :param-spec param-spec
         :current-value degrees-value
         :modulator-event-base modulator-event-base})

      (when (or (:strip-readouts? dims) is-modulated?)
        (readout-row dims [(if is-modulated?
                             {:fx/type :label
                              :text "Shift: (modulated)"
                              :style-class ["text-monospace"]}
                             {:fx/type ci/live-readout
                              :readout-key (readout-key event-template fx-key)
                              :value (double static-degrees)
                              :text-fn #'shift-text
                              :style-class ["text-monospace"]})]))])))

(defn- channel-text
  [letter value v]
  (str (format "%s: %.0f%%" letter (* value 100.0)) (when (reg/active-modulator? v) " ∿")))

(defn set-color-picker-visual-editor
  "Visual editor for set-color effect - color picker with preview swatch.
  
  Presents the three separate :red, :green, :blue parameters as a unified
  color picker interface (param-controls/color-picker). A picked color is
  sent as event-template with :color [red green blue], one edit of all
  three channels. The swatch, its labels and the picker show each channel
  as param-controls/color-channel does, whatever it holds (a number, or a
  modulator that is off or on): rendering never throws.
  
  Props:
  - :current-params - Current parameter values {:red :green :blue ...}
  - :event-template - Base event for the color change (gets :color)
  - :fx-key - Unique key for color picker
  - :size - :compact (no :size) or :full (sizing/dims): compact puts the picker
    beside the swatch"
  [{:keys [current-params event-template fx-key size]}]
  (let [dims (sizing/dims size)
        [swatch-w swatch-h] (:swatch dims)
        [red green blue] (map #(param-controls/color-channel (get current-params %)) [:red :green :blue])
        hint "Click to select color"
        picker (cond-> {:fx/type param-controls/color-picker
                        :fx/key fx-key
                        :id "set-color-picker"
                        :current-params current-params
                        :event event-template
                        :style "-fx-color-label-visible: false;"}
                 (not (:hints? dims)) (assoc :tooltip {:fx/type :tooltip :text hint}))
        swatch-row {:fx/type :h-box
                    :spacing (:readout-gap dims)
                    :alignment :center-left
                    :children (filterv some?
                                       [(when (:readouts-beside? dims) picker)
                                        {:fx/type :region
                                         :id "set-color-swatch"
                                         :style (str "-fx-background-color: rgb("
                                                     (int (* red 255)) ","
                                                     (int (* green 255)) ","
                                                     (int (* blue 255)) ");"
                                                     "-fx-min-width: " swatch-w ";"
                                                     "-fx-min-height: " swatch-h ";"
                                                     "-fx-max-width: " swatch-w ";"
                                                     "-fx-max-height: " swatch-h ";"
                                                     "-fx-border-color: #555555;"
                                                     "-fx-border-width: 1;")}
                                        {:fx/type :v-box
                                         :spacing 2
                                         :children [{:fx/type :label
                                                     :text (channel-text "R" red (:red current-params))
                                                     :style-class ["text-monospace" "text-small"]}
                                                    {:fx/type :label
                                                     :text (channel-text "G" green (:green current-params))
                                                     :style-class ["text-monospace" "text-small"]}
                                                    {:fx/type :label
                                                     :text (channel-text "B" blue (:blue current-params))
                                                     :style-class ["text-monospace" "text-small"]}]}])}]
    (editor-box
     dims (:box-class dims)
     [(hint-line dims hint "visual-editor-hint")
      swatch-row
      (when-not (:readouts-beside? dims) picker)])))
