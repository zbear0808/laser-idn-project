(ns laser-show.timeline.waves
  "What drives a clip effect without a curve or a pose lane: its parameters'
   modulators, and keyframes that don't run on the clip's beats, as the timeline
   draws them. A wave timed from the clip's start is drawn as it plays; what the show
   can't know ahead is a band between its ends, with why. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.modulators :as modulators]
            [laser-show.animation.param-curves :as curves]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.poses :as poses]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- numbers-settled
  [param keep?]
  (reduce (fn [config {:keys [key type default knob?]}]
            (let [v (get config key)]
              (if (or (not (contains? #{:float :int} type)) (cue-timing/finite v) (and knob? (keep? v)))
                config
                (assoc config key default))))
          (mod/with-defaults param)
          (reg/get-params (:type param))))

(defn- settled
  [param]
  (update-vals (numbers-settled param mod/setting-source?)
               #(if (mod/setting-source? %) (numbers-settled % (constantly false)) %)))

(defn- why-band
  [{:keys [type restart-on source channel cc path] :as config}]
  (let [{:keys [category]} (reg/get-modulator type)
        source-name (fn [k] (get modulators/source-labels k "a press"))]
    (cond
      (= :midi type) (str "follows CC " cc " on channel " channel)
      (= :osc type) (str "follows OSC " path)
      (= :macro type) (str "follows fader " (if (= :slider-2 (:slot config)) 2 1))
      (= :external category) "follows a control"
      (= :pulse category) (str "plays on " (source-name source))
      (= :special category) "across the shape"
      (not (contains? #{nil :own} restart-on)) (str "restarts on " (source-name restart-on))
      (some mod/knob? (vals config)) "its settings follow a control"
      (not= :wave category) "changes live")))

(defn- ends-of
  [{:keys [type min max values]} {lo :min hi :max :as spec}]
  (let [palette (when (and (= :step type) (sequential? values)) (keep cue-timing/finite values))
        ends (if (seq palette) palette [(if (number? min) min lo) (if (number? max) max hi)])]
    (sort (map #(curves/unscaled % spec) ends))))

(defn- wave-of
  [param spec]
  (let [{:keys [type period loop-mode time-unit] :as config} (settled param)
        band (why-band config)
        spreads? (boolean (mod/spreads? config))
        ends (ends-of config spec)]
    {:param config
     :spec spec
     :name (:name (reg/get-modulator type))
     :band? (some? band)
     :spread? spreads?
     :note (cond band band
                 spreads? (str "spreads across " (get modulators/across-labels (:across config) "the shape")))
     :lo (first ends)
     :hi (last ends)
     :cycle (when-not (or band (= :decay type) (= :once loop-mode)) [(double period) time-unit])}))

(defn- keyframe-note
  [km]
  (let [driver (kf/setting km :driver)]
    (cond
      (kf/spatial-driver? driver) (str "across " (kf/driver-name driver))
      (not (contains? #{nil :own} (:restart-on km))) (str "restart on " (get modulators/source-labels (:restart-on km) "a press"))
      :else "timed in seconds")))

(defn playing-curves
  "The keys of effect fx's curves that play: with points, and not overridden by hand."
  [fx]
  (let [specs (effects/automatable-specs (:effect-id fx))]
    (into []
          (comp (filter (fn [[k points]] (and (seq points) (contains? specs k) (not (contains? (:automation-off fx) k)))))
                (map key))
          (:automation fx))))

(defn waves
  "{key wave} of what moves effect fx beside curves and poses, in its parameters' order: each
   switched-on modulator no curve plays over ({:param :spec :name :note :band? :lo :hi :cycle}),
   or :keyframes for ones with no pose lane."
  [fx]
  (let [km (:keyframe-modulator fx)
        effect-def (effects/get-effect (:effect-id fx))
        specs (effects/number-specs (:effect-id fx))
        curved? (set (playing-curves fx))]
    (cond
      (poses/posed? fx) {}
      (:enabled? km) (if (seq (:keyframes km))
                       {:keyframes {:name "Keyframes" :band? true :note (keyframe-note km) :lo 0.0 :hi 1.0}}
                       {})
      :else (into (array-map)
                  (keep (fn [{k :key}]
                          (let [v (get-in fx [:params k])
                                spec (get specs k)]
                            (when (and spec (mod/modulator-config? v) (reg/active-modulator? v) (not (curved? k)))
                              [k (wave-of v spec)]))))
                  (:parameters effect-def)))))

(defn movers
  "How much moves effect fx: {:curves :overridden :modulators}, how many of each, and
   :keyframes?. A modulator that a curve or keyframes play over isn't counted."
  [fx]
  (let [km (:keyframe-modulator fx)
        specs (effects/automatable-specs (:effect-id fx))
        keyframes? (boolean (and (:enabled? km) (seq (:keyframes km))))]
    {:curves (count (playing-curves fx))
     :overridden (count (filter #(and (contains? specs %) (seq (get-in fx [:automation %]))) (:automation-off fx)))
     :keyframes? keyframes?
     :modulators (if keyframes? 0 (count (waves fx)))}))

(defn player
  "(fn [own-beat]) of wave at tempo bpm: what it plays there, 0 to 1 of its parameter's range,
   its first point's when it spreads; nil for no number."
  [{:keys [param] {lo :min hi :max :as spec} :spec} bpm]
  (let [value (mod/evaluator (mod/bounded param lo hi))
        ms-per-beat (/ 60000.0 (double bpm))]
    (fn [beat]
      (let [beat (double beat)
            v (value {:accumulated-beats beat :effective-beats beat :accumulated-ms (* beat ms-per-beat)})]
        (when (cue-timing/finite v) (curves/unscaled v spec))))))

(defn playing-at
  "What moves parameter k of fx at own beat own and tempo bpm, 0 to 1 of its range: its timed
   keyframes or its wave; nil where neither does, or the show can't know."
  [fx k own bpm]
  (let [km (:keyframe-modulator fx)
        spec (get (effects/automatable-specs (:effect-id fx)) k)
        wave (get (waves (dissoc fx :automation)) k)
        beats (double own)]
    (if (:enabled? km)
      (when (and (seq (:keyframes km)) (not (kf/spatial-driver? (kf/setting km :driver))) (contains? #{nil :own} (:restart-on km)))
        (when-some [v (get (kf/eval-keyframe km {:effective-beats beats :accumulated-beats beats :accumulated-ms (* beats (/ 60000.0 (double bpm)))}) k)]
          (curves/unscaled (automation/plain-value v spec) spec)))
      (when (and wave (not (:band? wave))) ((player wave bpm) own)))))

(defn cycle-beats
  "The beats one cycle of wave takes at bpm; nil for a band."
  [{:keys [cycle]} bpm]
  (when-let [[length unit] cycle]
    (if (= :seconds unit) (* (double length) (/ (double bpm) 60.0)) (double length))))
