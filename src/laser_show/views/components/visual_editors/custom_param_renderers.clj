(ns laser-show.views.components.visual-editors.custom-param-renderers
  "The visual editors of effects with their own UI: translate, corner pin, clip, grid warp,
   rotation, scale, bend, RGB curves, hue, hue shift, set colour. Each sends its :event-template with
   the values; the single-value ones have a ∿ toggle. :size :compact draws smaller,
   drops the hint and puts readouts beside."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.warp :as warp]
            [laser-show.css.core :as css]
            [laser-show.views.components.visual-editors.bend-canvas :as bend-canvas]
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
(defn- clip-min-text [points] (corner-text :min "Min" points))
(defn- clip-max-text [points] (corner-text :max "Max" points))

(defn- angle-text [angle] (format "Angle: %.1f°" (double angle)))

(defn- scale-x-text [{:keys [x]}] (format "X: %.2f" (double x)))

(defn- scale-y-text [{:keys [y]}] (format "Y: %.2f" (double y)))

(defn- amount-text [{:keys [amount]}] (format "Amount: %.2f" (double amount)))

(defn- squareness-text [{:keys [squareness]}] (format "Squareness: %.2f" (double squareness)))

(defn- hue-text [hue] (format "Hue: %.1f°" (double hue)))

(defn- shift-text [degrees] (format "Shift: %.1f°" (double degrees)))

(defn- modulator-parts
  [{:keys [param-key label text-fn value static size readout-key
           enable-modulator? param-spec modulator-event-base]}]
  (let [modulated? (reg/active-modulator? value)
        mod-props {:param-key param-key
                   :param-spec param-spec
                   :current-value value
                   :modulator-event-base modulator-event-base}]
    {:modulated? modulated?
     :header (when (and enable-modulator? modulator-event-base)
               (assoc mod-props :fx/type mod-param/visual-editor-modulator-header :size size))
     :params (when modulated?
               (assoc mod-props :fx/type mod-param/visual-editor-modulator-params))
     :readout (if modulated?
                {:fx/type :label
                 :text (str label ": (modulated)")
                 :style-class ["text-monospace"]}
                {:fx/type ci/live-readout
                 :readout-key readout-key
                 :value (double static)
                 :text-fn text-fn
                 :style-class ["text-monospace"]})}))

(defn translate-visual-editor
  "Translate's editor: one point to drag, on a canvas spanning :x's and :y's ranges."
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
  "Corner pin's editor: four corners to drag, on a canvas spanning :tl-x's and :tl-y's
   ranges (else -1 to 1); :hint-text is the host's hint line or tooltip."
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

(defn clip-visual-editor
  "Clip's editor: its rectangle's Min and Max corners to drag (the spatial-params
   :event-template) over :x-min's range, what it keeps filled, and Inside and Outside
   chips (:on-change-event, :mode). Each bound shows where the effect plays it: its
   :default when it isn't finite, its range's end when it is past it."
  [{:keys [current-params param-specs event-template on-change-event fx-key size]}]
  {:pre [(some? event-template) (some? on-change-event)]}
  (let [dims (sizing/dims size)
        spec (fn [k] (u/seek #(= k (:key %)) param-specs))
        value (fn [k] (cue-timing/finite-in-spec (param-controls/static-value (spec k) (get current-params k)) (spec k)))
        {lo :min hi :max} (spec :x-min)
        mode (if (= :outside (:mode current-params)) :outside :inside)
        hint "Drag the corners to set the rectangle"
        points [{:id :min :x (value :x-min) :y (value :y-min) :color (css/blue) :label "Min"}
                {:id :max :x (value :x-max) :y (value :y-max) :color (css/green) :label "Max"}]
        readout (fn [text-fn]
                  {:fx/type ci/live-readout
                   :readout-key (readout-key event-template fx-key)
                   :value points
                   :text-fn text-fn
                   :style-class ["text-monospace"]})
        readouts [(readout #'clip-min-text) (readout #'clip-max-text)]
        chip (fn [k text]
               {:fx/type :button
                :id (str "clip-mode-" (name k))
                :text text
                :style-class [(if (= k mode) "chip-selected" "chip")]
                :on-action (assoc on-change-event :param-key :mode :value k)})
        chips (if (:short-labels? dims)
                [(chip :inside "Inside") (chip :outside "Outside")]
                [(chip :inside "Keep inside") (chip :outside "Keep outside")])]
    (editor-box
     dims (:box-class dims)
     (into [(hint-line dims hint "visual-editor-hint")]
           (canvas-and-readouts
            dims
            (with-hint dims hint
              {:fx/type spatial-canvas/spatial-canvas
               :fx/key fx-key
               :width (:square dims)
               :height (:square dims)
               :bounds {:x-min lo :x-max hi :y-min lo :y-max hi}
               :points points
               :readout-key (readout-key event-template fx-key)
               :rect {:corners [:min :max] :keep mode}
               :on-point-drag (assoc event-template :param-map {:min {:x :x-min :y :y-min}
                                                                :max {:x :x-max :y :y-max}})})
            (if (:readouts-beside? dims)
              (conj readouts (readout-row dims chips))
              [(readout-row dims readouts) (readout-row dims chips)]))))))

(defn- mesh-spinner
  [id label value size-event axis]
  {:fx/type :h-box
   :spacing 4
   :alignment :center-left
   :children [{:fx/type :label :text label}
              {:fx/type :spinner
               :id id
               :pref-width 64
               :style-class ["spinner"]
               :value-factory {:fx/type :integer-spinner-value-factory
                               :min warp/mesh-min-size
                               :max warp/mesh-max-size
                               :value value}
               :on-value-changed (assoc size-event :axis axis)}]})

(defn grid-warp-visual-editor
  "Grid Warp's editor: its :mesh (warp/read-mesh) as a node to drag per point, node
   [i j] column i of row j from the bottom, with lines between neighbours; spinners
   for its columns and rows, and Reset."
  [{:keys [current-params event-template reset-event fx-key size]}]
  {:pre [(some? event-template) (some? reset-event)]}
  (let [dims (sizing/dims size)
        side (:square dims)
        {:keys [cols rows points]} (warp/read-mesh (:mesh current-params))
        node-color (css/orange)
        line-color (css/blue)
        nodes (vec (for [j (range rows) i (range cols)
                         :let [[x y] (nth points (+ (* j cols) i))]]
                     {:id [i j] :x (double x) :y (double y) :color node-color}))
        lines (into (vec (for [j (range rows) i (range (dec cols))]
                           {:from [i j] :to [(inc i) j] :color line-color :line-width 1}))
                    (for [j (range (dec rows)) i (range cols)]
                      {:from [i j] :to [i (inc j)] :color line-color :line-width 1}))
        hint "Drag a node to warp the output"
        size-event (assoc event-template :event/type :chain/set-mesh-size :param-key :mesh)]
    (assoc
     (editor-box
      dims (:box-class dims)
      [(hint-line dims hint "visual-editor-hint")
       (with-hint dims hint
         {:fx/type spatial-canvas/spatial-canvas
          :fx/key fx-key
          :width side
          :height side
          :bounds {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}
          :points nodes
          :lines lines
          :readout-key (readout-key event-template fx-key)
          :on-point-drag (assoc event-template :event/type :chain/update-mesh-node :param-key :mesh)})
       {:fx/type :h-box
        :spacing (:spacing dims)
        :alignment :center-left
        :children [(mesh-spinner "grid-warp-cols" "Columns" cols size-event :cols)
                   (mesh-spinner "grid-warp-rows" "Rows" rows size-event :rows)
                   {:fx/type :button
                    :id "grid-warp-reset"
                    :text "Reset"
                    :style-class ["visual-editor-reset-btn"]
                    :on-action reset-event}]}])
     :id "grid-warp-editor")))

(defn rotate-visual-editor
  "Rotation's dial editor; right-click sends :reset-event."
  [{:keys [current-params event-template reset-event fx-key size
           enable-modulator? param-spec modulator-event-base]}]
  {:pre [(some? event-template) (some? reset-event)]}
  (let [dims (sizing/dims size)
        angle-value (get current-params :angle 0.0)
        static-angle (param-controls/static-value param-spec angle-value)
        hint "Drag dial to adjust rotation • Right-click to reset"
        {:keys [modulated? header params readout]}
        (modulator-parts {:param-key :angle :label "Angle" :text-fn #'angle-text
                          :value angle-value :static static-angle :size size
                          :readout-key (readout-key event-template fx-key)
                          :enable-modulator? enable-modulator? :param-spec param-spec
                          :modulator-event-base modulator-event-base})
        canvas {:fx/type rotate-canvas/rotate-canvas
                :fx/key fx-key
                :width (:square dims)
                :height (:square dims)
                :labels? (:canvas-labels? dims)
                :angle static-angle
                :readout-key (readout-key event-template fx-key)
                :on-angle-change (when-not modulated? event-template)
                :on-reset (when-not modulated? reset-event)}]
    (editor-box
     dims (:box-class dims)
     (if (:readouts-beside? dims)
       (conj (canvas-and-readouts dims (with-hint dims hint canvas) [header readout]) params)
       [header
        params
        (when-not modulated?
          (hint-line dims hint "visual-editor-hint"))
        canvas
        (readout-row dims [readout])]))))

(defn scale-visual-editor
  "Scale's editor: drags and right-click send the spatial-params :event-template, the
   Uniform and Smart Scale checkboxes :on-change-event; under Uniform Y shows as X. A
   scale that isn't finite shows its :default."
  [{:keys [current-params param-specs event-template on-change-event fx-key size]}]
  {:pre [(some? event-template) (some? on-change-event)]}
  (let [dims (sizing/dims size)
        spec (fn [k] (u/seek #(= k (:key %)) param-specs))
        x-scale (param-controls/static-value (spec :x-scale) (:x-scale current-params))
        y-scale (param-controls/static-value (spec :y-scale) (:y-scale current-params))
        uniform? (true? (:uniform? current-params))
        smart? (true? (:smart? current-params))
        y-scale (if uniform? x-scale y-scale)
        on-scale-change (assoc event-template :point-id :scale :param-map {:scale {:x :x-scale :y :y-scale}})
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
                 :style-class ["check-box" "scale-flag-checkbox" "scale-uniform-checkbox"]
                 :on-selected-changed (assoc on-change-event :param-key :uniform? :value (not uniform?))}
        smart {:fx/type :check-box
               :text (if (:short-labels? dims) "Smart" "Smart Scale")
               :selected smart?
               :style-class ["check-box" "scale-flag-checkbox" "scale-smart-checkbox"]
               :tooltip {:fx/type :tooltip :text "Scale around the middle of what's drawn, not the centre of the field"}
               :on-selected-changed (assoc on-change-event :param-key :smart? :value (not smart?))}]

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
               :on-scale-change on-scale-change
               :on-reset (assoc on-scale-change :x (:default (spec :x-scale)) :y (:default (spec :y-scale)))})
            (if (:readouts-beside? dims)
              [x-label y-label uniform smart]
              [(readout-row dims [x-label y-label])
               (readout-row dims [uniform smart])]))))))

(defn bend-visual-editor
  "Bend's editor: its line on the field, the middle dragged for Amount and a shoulder
   for Squareness; drags, arrows and right-click (both to their defaults) send the
   spatial-params :event-template. A value that isn't finite shows its :default."
  [{:keys [current-params param-specs event-template fx-key size]}]
  {:pre [(some? event-template)]}
  (let [dims (sizing/dims size)
        spec (fn [k] (u/seek #(= k (:key %)) param-specs))
        [amount-spec squareness-spec] (map spec [:amount :squareness])
        amount (param-controls/static-value amount-spec (:amount current-params))
        squareness (param-controls/static-value squareness-spec (:squareness current-params))
        on-bend-change (assoc event-template :point-id :bend :param-map {:bend {:x :squareness :y :amount}})
        hint "Drag the middle to bend, a shoulder for squareness • Right-click to reset"
        readout (fn [text-fn]
                  {:fx/type ci/live-readout
                   :readout-key (readout-key event-template fx-key)
                   :value {:amount amount :squareness squareness}
                   :text-fn text-fn
                   :style-class ["text-monospace"]})
        readouts [(readout #'amount-text) (readout #'squareness-text)]]
    (editor-box
     dims (:box-class dims)
     (into [(hint-line dims hint "visual-editor-hint")]
           (canvas-and-readouts
            dims
            (with-hint dims hint
              {:fx/type bend-canvas/bend-canvas
               :fx/key fx-key
               :width (:square dims)
               :height (:square dims)
               :pick-radius (:scale-pick-radius dims)
               :amount amount
               :squareness squareness
               :bounds {:amount [(:min amount-spec) (:max amount-spec)]
                        :squareness [(:min squareness-spec) (:max squareness-spec)]}
               :readout-key (readout-key event-template fx-key)
               :on-bend-change on-bend-change
               :on-reset (assoc on-bend-change :x (:default squareness-spec) :y (:default amount-spec))})
            (if (:readouts-beside? dims)
              readouts
              [(readout-row dims readouts)]))))))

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
  "RGB curves' editor with R/G/B tabs; :dialog-data holds the effect's active channel
   under its id (events.handlers.chain.params/ui-mode-key)."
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
  "Set hue's editor: a 0°-360° gradient strip to drag."
  [{:keys [current-params event-template fx-key size
           enable-modulator? param-spec modulator-event-base]}]
  (let [dims (sizing/dims size)
        hue-value (get current-params :hue 0.0)
        static-hue (param-controls/static-value param-spec hue-value)
        hint "Drag to select hue"
        {:keys [modulated? header params readout]}
        (modulator-parts {:param-key :hue :label "Hue" :text-fn #'hue-text
                          :value hue-value :static static-hue :size size
                          :readout-key (readout-key event-template fx-key)
                          :enable-modulator? enable-modulator? :param-spec param-spec
                          :modulator-event-base modulator-event-base})]
    (editor-box
     dims (:box-class dims)
     [header
      params
      (when-not modulated?
        (hint-line dims hint "visual-editor-hint"))
      (with-hint dims hint
        {:fx/type hue-canvas/hue-canvas
         :fx/key fx-key
         :hue static-hue
         :size size
         :readout-key (readout-key event-template fx-key)
         :on-hue-change (when-not modulated? event-template)})
      (when (or (:strip-readouts? dims) modulated?)
        (readout-row dims [readout]))])))

(defn hue-shift-strip-visual-editor
  "Hue shift's editor: the input hue strip over the shifted output strip; a drag left or
   right shifts -180° to +180°."
  [{:keys [current-params event-template color-fn gradient-key fx-key size
           enable-modulator? param-spec modulator-event-base]}]
  (let [dims (sizing/dims size)
        degrees-value (get current-params :degrees 0.0)
        static-degrees (param-controls/static-value param-spec degrees-value)
        hint "Drag left/right to shift hue"
        {:keys [modulated? header params readout]}
        (modulator-parts {:param-key :degrees :label "Shift" :text-fn #'shift-text
                          :value degrees-value :static static-degrees :size size
                          :readout-key (readout-key event-template fx-key)
                          :enable-modulator? enable-modulator? :param-spec param-spec
                          :modulator-event-base modulator-event-base})]
    (editor-box
     dims (:box-class dims)
     [header
      (when-not modulated?
        (hint-line dims hint "visual-editor-hint"))
      (with-hint dims hint
        {:fx/type hue-shift-canvas/hue-shift-canvas
         :fx/key fx-key
         :degrees static-degrees
         :color-fn color-fn
         :gradient-key gradient-key
         :size size
         :readout-key (readout-key event-template fx-key)
         :on-degrees-change (when-not modulated? event-template)})
      params
      (when (or (:strip-readouts? dims) modulated?)
        (readout-row dims [readout]))])))

(defn- channel-text
  [letter value v]
  (str (format "%s: %.0f%%" letter (* value 100.0)) (when (reg/active-modulator? v) " ∿")))

(defn set-color-picker-visual-editor
  "Set colour's editor: its :red :green :blue as one colour picker and swatch, a pick
   sending :event-template with :color [r g b]; each channel shows as
   param-controls/color-channel has it, so rendering never throws."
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
