(ns laser-show.animation.presets
  "Pre-built shape presets for the laser show application.
   Each preset has a name, category, parameters spec, and a frame generator:
   :generator takes the params, and :timed-generator (the :ilda preset's)
   takes the params and the item's timing context, for a preset that moves
   by itself."
  (:require [laser-show.animation.generators :as gen]
            [laser-show.animation.ilda :as ilda]
            [laser-show.common.util :as u]))

(defn float-param
  [key label default min-val max-val]
  {:key key :label label :type :float :default default :min min-val :max max-val})

(defn int-param
  [key label default min-val max-val]
  {:key key :label label :type :int :default default :min min-val :max max-val})

(defn color-params
  "Define RGB color parameters as separate float components.
   Returns a vector of three param definitions for :red, :green, :blue.
   This format enables per-channel modulator support.
   
   The :color-group? marker allows UI components to detect these as a
   unified color and render a single color picker instead of three sliders."
  [label [r g b]]
  [{:key :red :label label :type :float :default r :min 0.0 :max 1.0 :color-group? true}
   {:key :green :label (str label " G") :type :float :default g :min 0.0 :max 1.0 :color-group? true}
   {:key :blue :label (str label " B") :type :float :default b :min 0.0 :max 1.0 :color-group? true}])

(def preset-circle
  {:id :circle
   :name "Circle"
   :category :geometric
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(float-param :radius "Radius" 0.5 0.1 1.0)
                      (int-param :num-points "Point Count" 64 3 128)])
   :generator gen/circle-frame})

(def preset-square
  {:id :square
   :name "Square"
   :category :geometric
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(float-param :size "Size" 0.5 0.1 1.0)
                      (int-param :num-points "Point Count" 16 3 64)])
   :generator gen/square-frame})

(def preset-triangle
  {:id :triangle
   :name "Triangle"
   :category :geometric
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(float-param :size "Size" 0.5 0.1 1.0)
                      (int-param :num-points "Point Count" 21 3 64)])
   :generator gen/triangle-frame})

(def preset-spiral
  {:id :spiral
   :name "Spiral"
   :category :geometric
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(int-param :turns "Turns" 3 1 10)
                      (float-param :start-radius "Inner Radius" 0.1 0.0 0.5)
                      (float-param :end-radius "Outer Radius" 0.5 0.2 1.0)
                      (int-param :num-points "Point Count" 128 8 256)])
   :generator gen/spiral-frame})

(def preset-star
  {:id :star
   :name "Star"
   :category :geometric
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(int-param :spikes "Spikes" 5 3 12)
                      (float-param :outer-radius "Outer Radius" 0.5 0.2 1.0)
                      (float-param :inner-radius "Inner Radius" 0.25 0.1 0.5)
                      (int-param :num-points "Point Count" 8 3 32)])
   :generator gen/star-frame})

(def preset-wave
  {:id :wave
   :name "Wave"
   :category :wave
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(float-param :amplitude "Amplitude" 0.3 0.1 0.8)
                      (int-param :frequency "Frequency" 2 1 8)
                      (int-param :num-points "Point Count" 64 3 256)])
   :generator gen/wave-frame})

(def preset-beam-fan
  {:id :beam-fan
   :name "Beam Fan"
   :category :beam
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(int-param :num-points "Points" 8 2 32)
                      (int-param :repeats-per-beam "Brightness" 1 1 10)])
   :generator gen/beam-fan-frame})

(def preset-horizontal-line
  {:id :horizontal-line
   :name "Horizontal Line"
   :category :beam
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     [(float-param :length "Length" 1.0 0.1 2.0)
                      (int-param :num-points "Point Count" 64 3 256)])
   :generator gen/horizontal-line-frame})

(def preset-ilda
  {:id :ilda
   :name "ILDA file"
   :category :ilda
   :parameters [{:key :file :label "File" :type :ilda-file :default nil}
                {:key :playback :label "Playback" :type :choice :choices [:loop :once :bounce] :default :loop}
                {:key :timing :label "Timing" :type :choice :choices [:fps :beats]
                 :labels {:fps "Frame rate" :beats "Beats"} :default :fps}
                (float-param :fps "Frame rate" ilda/default-fps (first ilda/fps-range) (second ilda/fps-range))
                (float-param :beats "Beats per loop" ilda/default-beats (first ilda/beats-range) (second ilda/beats-range))]
   :timed-generator ilda/ilda-frame})

(def all-presets
  "Vector of all available presets."
  [preset-circle
   preset-square
   preset-triangle
   preset-spiral
   preset-star
   preset-wave
   preset-beam-fan
   preset-horizontal-line
   preset-ilda])

(def presets-by-id
  "Map of preset ID to preset definition."
  (u/map-into :id all-presets))

(defn get-default-params
  "Get the default parameters for a preset as a map."
  [preset-id]
  (when-let [preset (presets-by-id preset-id)]
    (u/map-into :key :default (:parameters preset))))

(def ^:private cue-start
  {:time-ms 0.0 :accumulated-ms 0.0 :effective-beats 0.0 :accumulated-beats 0.0})

(defn- run-generator [preset params timing-ctx]
  (if-let [timed (:timed-generator preset)]
    (timed params timing-ctx)
    ((:generator preset) params)))

(defn generate-frame
  "Generate a frame from a preset with default parameters, at timing-ctx
   (a timed preset draws its cue's start without one)."
  ([preset-id] (generate-frame preset-id cue-start))
  ([preset-id timing-ctx]
   (when-let [preset (presets-by-id preset-id)]
     (run-generator preset (get-default-params preset-id) timing-ctx))))

(defn generate-frame-with-params
  "Generate a frame from a preset with custom parameters merged over
   defaults, at timing-ctx (a timed preset draws its cue's start without
   one)."
  ([preset-id params] (generate-frame-with-params preset-id params cue-start))
  ([preset-id params timing-ctx]
   (when-let [preset (presets-by-id preset-id)]
     (run-generator preset (merge (get-default-params preset-id) params) timing-ctx))))

(defn ilda-preset?
  "Is item an :ilda preset (a clip of an ILDA file)?"
  [item]
  (and (= :preset (:type item)) (= :ilda (:preset-id item))))

(defn item-name
  "The name a preset item (a cue's, or a timeline clip) shows: an ILDA
   clip's file name, else its preset's name; nil for a preset this build
   doesn't have."
  [item]
  (let [file-name (when (= :ilda (:preset-id item)) (get-in item [:params :file :name]))]
    (if (string? file-name)
      file-name
      (:name (presets-by-id (:preset-id item))))))
