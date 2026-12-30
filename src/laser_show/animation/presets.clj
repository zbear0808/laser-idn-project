(ns laser-show.animation.presets
  "The shape presets: each a name, category, parameter specs and a
   :generator of params, or a :timed-generator of params and the item's
   timing context; :clip-beats is a new timeline clip's length. :sections,
   :idle-keys (params to hide) and :looks shape its editor."
  (:require [clojure.string :as str]
            [laser-show.animation.abstraction :as abstraction]
            [laser-show.animation.fonts :as fonts]
            [laser-show.animation.generators :as gen]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.text :as text]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- float-param
  [key label default min-val max-val]
  {:key key :label label :type :float :default default :min min-val :max max-val})

(defn- int-param
  [key label default min-val max-val]
  {:key key :label label :type :int :default default :min min-val :max max-val})

(defn- color-params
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
                     [(int-param :spikes "Spikes" 5 3 gen/max-spikes)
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
                      (int-param :repeats-per-beam "Brightness" 1 1 gen/max-repeats-per-beam)])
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
                {:key :playback :label "Playback" :type :choice :choices [:loop :once :hold :bounce]
                 :labels {:loop "Loop" :once "Once" :hold "Once, then hold" :bounce "Bounce"} :default :loop}
                {:key :timing :label "Timing" :type :choice :choices [:fps :beats]
                 :labels {:fps "Frame rate" :beats "Beats"} :default :fps}
                (float-param :fps "Frame rate" ilda/default-fps (first ilda/fps-range) (second ilda/fps-range))
                (float-param :beats "Beats per loop" ilda/default-beats (first ilda/beats-range) (second ilda/beats-range))]
   :timed-generator ilda/ilda-frame
   :clip-beats ilda/clip-beats})

(defn- text-number [k label]
  (let [[lo hi default] (text/ranges k)]
    (float-param k label default lo hi)))

(def preset-text
  {:id :text
   :name "Text"
   :category :text
   :parameters (into [{:key :text :label "Text" :type :text :default text/default-text :max-length text/max-length}
                      {:key :font :label "Font" :type :choice :choices fonts/font-ids
                       :labels (into {} (map (fn [id] [id (:name (fonts/font-of id))])) fonts/font-ids)
                       :default fonts/default-font}]
                     (concat (color-params "Color" [1.0 1.0 1.0])
                             [(text-number :size "Size")
                              (text-number :letter-spacing "Spacing")
                              {:key :motion :label "Motion" :type :choice :choices [:still :scroll]
                               :labels {:still "Still" :scroll "Scroll"} :default :still}
                              {:key :align :label "Align" :type :choice :choices [:left :center :right]
                               :labels {:left "Left" :center "Centre" :right "Right"} :default :center}
                              {:key :fit? :label "Fit to width" :type :boolean :default true}
                              (text-number :scroll-speed "Scroll speed")
                              (text-number :window "Window")
                              (text-number :point-spacing "Detail")]))
   :timed-generator text/text-frame})

(def preset-abstract
  {:id :abstract
   :name "Loops"
   :category :abstract
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     gen/abstract-parameters)
   :sections gen/abstract-sections
   :idle-keys gen/abstract-idle-keys
   :looks gen/abstract-looks
   :timed-generator gen/abstract-frame})

(def preset-abstraction
  {:id :abstraction
   :name "Layered Waves"
   :category :abstract
   :parameters (into (color-params "Color" [1.0 1.0 1.0])
                     abstraction/parameters)
   :sections abstraction/sections
   :idle-keys abstraction/idle-keys
   :looks abstraction/looks
   :timed-generator abstraction/abstraction-frame})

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
   preset-ilda
   preset-text
   preset-abstract
   preset-abstraction])

(def presets-by-id
  "Map of preset ID to preset definition."
  (u/map-into :id all-presets))

(def ^:private default-params-by-id
  (update-vals presets-by-id #(u/map-into :key :default (:parameters %))))

(defn get-default-params
  "Get the default parameters for a preset as a map."
  [preset-id]
  (default-params-by-id preset-id))

(defn look-params
  "Every param of preset-id's look look-id but its colour, which an item keeps
   when it takes the look; nil for a preset or a look there isn't."
  [preset-id look-id]
  (when-let [look (u/seek #(= look-id (:id %)) (:looks (presets-by-id preset-id)))]
    (merge (apply dissoc (get-default-params preset-id) interpolation/colour-keys) (:params look))))

(defn- run-generator [preset params timing-ctx]
  (if-let [timed (:timed-generator preset)]
    (timed params timing-ctx)
    ((:generator preset) params)))

(defn generate-frame
  "Generate a frame from a preset with default parameters, at timing-ctx."
  [preset-id timing-ctx]
  (when-let [preset (presets-by-id preset-id)]
    (run-generator preset (get-default-params preset-id) timing-ctx)))

(defn generate-frame-with-params
  "Generate a frame from a preset with custom parameters merged over
   defaults, at timing-ctx."
  [preset-id params timing-ctx]
  (when-let [preset (presets-by-id preset-id)]
    (run-generator preset (merge (get-default-params preset-id) params) timing-ctx)))

(defn clip-beats
  "How long a new timeline clip of preset-id with params is, in beats at
   bpm, when the preset says (its :clip-beats, as the :ilda preset's one
   play of its file); else nil, the timeline's usual length."
  [preset-id params bpm]
  (when-let [f (:clip-beats (presets-by-id preset-id))]
    (f (merge (get-default-params preset-id) params) bpm)))

(defn item-label
  "What a preset item (a cue's, or a timeline clip) shows in place of its
   preset's name: an ILDA clip's file name (ilda/clip-file), a Text item's
   text as its font draws it (text/shown-text) in quotes (“DROP”); else nil."
  [item]
  (let [file (ilda/clip-file item)]
    (cond
      (some? file) (str (:name file))
      (and (= :preset (:type item)) (= :text (:preset-id item))) (str "“" (text/shown-text (get-in item [:params :text]) (get-in item [:params :font])) "”"))))

(defn preset-name
  "preset-id's name, or its id's words for a preset this build doesn't have."
  [preset-id]
  (if-let [preset (presets-by-id preset-id)]
    (:name preset)
    (str/replace (name preset-id) "-" " ")))

(defn item-name
  "The name a preset item shows: its item-label, else its preset's name;
   nil for a preset this build doesn't have."
  [item]
  (or (item-label item) (:name (presets-by-id (:preset-id item)))))
