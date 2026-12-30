(ns laser-show.timeline.clip-settings
  "What several clips of a timeline share, for the panel that edits them together: their
   length, target, colour and, when they are one preset, its settings. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private color-keys
  [:red :green :blue])

(def ^:private content-types
  #{:text :ilda-file})

(defn- parameters
  [clip]
  (when (= :preset (:type clip))
    (:parameters (presets/presets-by-id (:preset-id clip)))))

(defn- has-color?
  [clip]
  (boolean (some #(and (= :red (:key %)) (:color-group? %)) (parameters clip))))

(defn- held
  [{k :key :keys [default]} clip]
  (let [v (get-in clip [:params k])
        v (if (or (nil? v) (and (number? v) (nil? (cue-timing/finite v)))) default v)]
    (if (number? v) (double v) v)))

(defn- mixed-keys
  [specs clips]
  (into #{}
        (comp (remove (fn [spec] (apply = (map #(held spec %) clips)))) (map :key))
        specs))

(defn- ids-of [clips] (into #{} (map :id) clips))

(defn- shared-length
  [clips]
  (let [beats (mapv (comp double :timeline/duration) clips)]
    {:ids (ids-of clips) :beats (first beats) :mixed? (not (apply = beats))}))

(defn- shared-target
  [clips explain]
  (let [levels (mapv (fn [clip]
                       (let [own (targets/normalize-target (:target clip))]
                         {:own own :inherited (when-not own (get-in explain [:item-inherits (:id clip)]))}))
                     clips)
        mixed? (not (apply = (map (juxt :own (comp :target :inherited)) levels)))]
    (cond-> {:ids (ids-of clips) :mixed? mixed?}
      (not mixed?) (merge (first levels)))))

(defn- shared-color
  [clips]
  (let [specs (filterv (comp (set color-keys) :key) (parameters (first clips)))]
    {:ids (ids-of clips)
     :values (into {} (map (juxt :key #(held % (first clips)))) specs)
     :mixed? (boolean (seq (mixed-keys specs clips)))}))

(defn- shared-params
  [clips]
  (let [clip (first clips)
        specs (into [] (remove #(or (contains? content-types (:type %)) (:color-group? %))) (parameters clip))]
    (when (and (seq specs) (apply = (map :preset-id clips)))
      {:ids (ids-of clips) :preset-id (:preset-id clip) :parameters specs
       :values (:params clip) :mixed (mixed-keys specs clips)})))

(defn shared
  "What show cue's clips ids share: {:count :length :target :color :params}, each part but
   :count with the :ids it edits and what the first of them has, or :mixed; explain says
   where a clip without a target goes. A part none of the clips has is left out."
  [cue ids explain]
  (let [clips (filterv #(contains? ids (:id %)) (:items cue))
        timed (into [] (remove takes/mark?) clips)
        lights (filterv takes/makes-light? clips)
        colored (filterv has-color? lights)]
    (u/assoc-some {:count (count clips)}
                  :length (when (seq timed) (shared-length timed))
                  :target (when (seq lights) (shared-target lights explain))
                  :color (when (seq colored) (shared-color colored))
                  :params (when (seq lights) (shared-params lights)))))
