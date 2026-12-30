(ns laser-show.timeline.keyframe-curves
  "Keyframes turned into automation: an effect's timed keyframe animation as
   envelopes over its clip's own beats, playing what the keyframes played.
   What a curve in beats can't hold stays as keyframes, and is named. Pure."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.param-curves :as curves]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const max-points
  "The most points one parameter's curve is made with: keyframes that
   repeat more than this allows over their clip stay keyframes."
  1000)

(defn- same-value?
  [a b]
  (if (and (number? a) (number? b)) (== (double a) (double b)) (= a b)))

(defn- value-of
  [kf k spec]
  (let [v (get-in kf [:params k])]
    (if (some? v) v (:default spec))))

(defn- drivable?
  [v spec]
  (if (:step? spec)
    (= v (curves/scaled (curves/unscaled v spec) spec))
    (when-let [x (cue-timing/finite v)]
      (<= (double (:min spec)) (double x) (double (:max spec))))))

(defn- colour-between
  [kf0 kf1]
  (let [c0 (interpolation/colour-of (:params kf0))
        c1 (when c0 (interpolation/colour-of (:params kf1)))]
    (when (and c1 (not= c0 c1))
      [c0 c1])))

(def ^:private ^:const colour-samples 256)

(defn- colour-bend
  [kf0 kf1 k spec]
  (when-let [channel (when spec (interpolation/channel k))]
    (when-let [[c0 c1] (when (not= :step (:interpolation kf0)) (colour-between kf0 kf1))]
      (let [at (fn [i]
                 (let [t (/ (double i) (double colour-samples))
                       mixed (interpolation/mixed-channel c0 c1 (interpolation/apply-interpolation t (:interpolation kf0)) (long channel))]
                   [t (curves/unscaled mixed spec)]))
            pts (curves/thin (mapv at (range (inc colour-samples))) curves/thin-epsilon)]
        (subvec pts 1 (dec (count pts)))))))

(defn- segment
  [[n0 kf0] [n1 kf1] k spec]
  (let [v0 (value-of kf0 k spec)
        v1 (if (or (nil? (get-in kf0 [:params k])) (nil? (get-in kf1 [:params k]))) v0 (value-of kf1 k spec))
        mode (:interpolation kf0)
        bend (colour-bend kf0 kf1 k spec)]
    {:from [n0 (:position kf0)] :v0 (curves/unscaled v0 spec)
     :to [n1 (:position kf1)] :v1 (curves/unscaled v1 spec)
     :bend bend
     :shape (cond
              (or bend (same-value? v0 v1)) nil
              (:step? spec) :step
              (= :linear mode) nil
              (contains? interpolation/interpolation-fns mode) mode)}))

(defn- held
  [from to kf k spec]
  (let [v (curves/unscaled (value-of kf k spec) spec)]
    {:from from :to to :v0 v :v1 v}))

(defn- cycle-segments
  [kfs k spec {:keys [loops? wraps?]}]
  (let [between (mapv (fn [[a b]] (segment [0 a] [0 b] k spec)) (partition 2 1 kfs))
        a (first kfs)
        z (peek kfs)]
    (cond
      (not loops?) (conj between (held [0 (:position z)] [0 (:position z)] z k spec))
      wraps? (conj between (segment [0 z] [1 a] k spec))
      :else (-> [(held [0 0.0] [0 (:position a)] a k spec)]
                (into between)
                (conj (held [0 (:position z)] [1 0.0] z k spec))))))

(defn- with-segment
  [pts {:keys [from to v0 v1 shape bend]} beat-of]
  (let [b0 (double (beat-of from))
        b1 (double (beat-of to))
        start [b0 v0]
        pts (if (= start (peek pts)) (pop pts) pts)]
    (if (== b0 b1)
      (cond-> (conj pts start) (not= v0 v1) (conj [b1 v1]))
      (-> (conj pts (if shape (conj start shape) start))
          (into (map (fn [[t v]] [(+ b0 (* (double t) (- b1 b0))) v])) bend)
          (conj [b1 v1])))))

(defn- curve-points
  [kfs k spec {:keys [period cycles loops? wraps?] :as timing}]
  (let [segments (cycle-segments kfs k spec timing)
        pts (reduce (fn [pts c]
                      (let [beat-of (fn [[n p]] (* (double period) (+ (double (+ (long c) (long n))) (double p))))]
                        (reduce #(with-segment %1 %2 beat-of) pts segments)))
                    []
                    (if (and loops? wraps?) (range -1 cycles) (range cycles)))]
    (automation/normal-points pts)))

(defn- curve
  [kfs k spec {:keys [loops? wraps?] :as timing}]
  (let [pts (curve-points kfs k spec timing)]
    (if (and loops? wraps?) (automation/normal-points (curves/onward pts 0.0)) pts)))

(defn- sorted-keyframes
  [km]
  (->> (:keyframes km)
       (map #(assoc % :position (Math/clamp (cue-timing/finite-or (:position %) 0.0) 0.0 1.0)))
       (sort-by :position)
       vec))

(defn- at-one-place?
  [kfs]
  (and (next kfs) (apply == (map :position kfs))))

(defn shown-value
  "Keyframe kf's value of parameter k of spec as an editor shows it: spec's
   default where it holds none, or none a number parameter can have."
  [kf k spec]
  (let [v (value-of kf k spec)]
    (if (or (:step? spec) (cue-timing/finite v)) v (:default spec))))

(defn- shown-keyframes
  [config k spec]
  (let [kfs (mapv #(cond-> % (some? (get-in % [:params k])) (assoc-in [:params k] (shown-value % k spec)))
                  (sorted-keyframes config))]
    (if-not (kf/spatial-driver? (:driver config))
      kfs
      (let [stated (keep #(get-in % [:params k]) kfs)
            still (when (:step? spec) (first stated))]
        (mapv (fn [kf]
                (cond
                  (some? still) (assoc-in kf [:params k] still)
                  (nil? (get-in kf [:params k])) (assoc-in kf [:params k] (:default spec))
                  :else kf))
              kfs)))))

(defn shown-curve
  "What keyframe animation config plays for parameter k of spec over one
   period, as [position v] points for an automation lane: v 0 to 1 of the
   range. A wrapped one goes past 0 and 1, where it joins its ends."
  [config k spec]
  (let [kfs (shown-keyframes config k spec)
        wraps? (not= :clamp (:edge-behavior config))]
    (cond
      (empty? kfs) []
      (and wraps? (at-one-place? kfs)) [[0.0 (curves/unscaled (value-of (peek kfs) k spec) spec)]]
      :else (curve-points kfs k spec {:period 1.0 :cycles 1 :loops? true :wraps? wraps?}))))

(defn- bend-points
  [kfs specs]
  (transduce (map (fn [[a b]] (transduce (map #(count (colour-bend a b % (get specs %)))) max 0 interpolation/colour-keys)))
             + 0 (partition 2 1 (take 1 kfs) kfs)))

(defn- timing-of
  [km kfs bends end bpm]
  (let [seconds? (= :seconds (kf/setting km :time-unit))
        tempo (cue-timing/tempo bpm)
        length (double (kf/setting km :period))
        period (if seconds? (when tempo (* length (/ (double tempo) 60.0))) length)
        loops? (= :loop (kf/setting km :loop-mode))
        wraps? (= :wrap (kf/setting km :edge-behavior))
        cycles (when period (if loops? (max 1.0 (Math/ceil (/ (double end) (double period)))) 1.0))]
    (cond
      (kf/spatial-driver? (kf/setting km :driver)) {:kept :spatial}
      (not (contains? #{nil :own} (:restart-on km))) {:kept :press}
      (nil? period) {:kept :tempo}
      (and wraps? (or (not loops?) (at-one-place? kfs))) {:kept :wrap}
      (> (* (double cycles) (+ 2.0 (* 2.0 (double (count kfs))) (double bends))) (double max-points)) {:kept :fast}
      :else {:period period :cycles (long (double cycles)) :loops? loops? :wraps? wraps? :seconds? seconds?})))

(defn- still?
  [kfs vs k]
  (and (every? #(same-value? (first vs) %) vs)
       (or (nil? (interpolation/channel k)) (not-any? (fn [[a b]] (colour-between a b)) (partition 2 1 kfs)))))

(defn- kind-of
  [fx kfs k spec]
  (let [vs (map #(value-of % k spec) kfs)
        points? (seq (get-in fx [:automation k]))
        off? (contains? (:automation-off fx) k)]
    (cond
      (still? kfs vs k) :still
      (and points? (not off?)) :still
      (and spec (not points?) (every? #(drivable? % spec) vs)) :curve
      :else :kept)))

(defn- kinds-of
  [fx kfs ks specs]
  (let [kinds (group-by #(kind-of fx kfs % (get specs %)) ks)
        [channels others] ((juxt filter remove) interpolation/channel (:curve kinds))]
    (if (some interpolation/channel (:kept kinds))
      (-> kinds (assoc :curve others) (update :kept into channels))
      kinds)))

(defn- still-params
  [kf ks]
  (into {} (filter (comp some? val)) (select-keys (:params kf) ks)))

(defn- in-range
  [params effect-id]
  (reduce (fn [ps {:keys [key min max]}]
            (cond-> ps
              (number? (get ps key)) (update key mod/within min max)))
          params
          (:parameters (effects/get-effect effect-id))))

(defn- heard
  [fx ks]
  (let [off (not-empty (reduce disj (set (:automation-off fx)) ks))]
    (if off (assoc fx :automation-off off) (dissoc fx :automation-off))))

(defn converted
  "{:effect :notes}: fx with its timed keyframes as :automation over own beats
   [0 end] at bpm, a still parameter plain, a colour's Oklab mix closely; notes: what stayed
   keyframes (:spatial :press :tempo :wrap :fast :values), or :seconds."
  [fx end bpm]
  (let [km (:keyframe-modulator fx)
        kfs (when (:enabled? km) (sorted-keyframes km))
        ks (into #{} (mapcat (comp keys :params)) kfs)]
    (if (empty? ks)
      {:effect fx :notes #{}}
      (let [specs (effects/automatable-specs (:effect-id fx))
            {:keys [kept seconds?] :as timing} (timing-of km kfs (bend-points kfs specs) end bpm)
            kinds (kinds-of fx kfs ks specs)
            curved (:curve kinds)
            staying (:kept kinds)
            first-kf (first kfs)
            animated (reduce #(assoc-in %1 [:automation %2] (curve kfs %2 (get specs %2) timing))
                             (heard fx curved)
                             (when-not kept curved))]
        (cond
          kept {:effect fx :notes #{kept}}
          (empty? staying) {:effect (-> animated
                                        (dissoc :keyframe-modulator)
                                        (assoc :params (in-range (still-params first-kf ks) (:effect-id fx))))
                            :notes (if (and seconds? (seq curved)) #{:seconds} #{})}
          :else {:effect (let [still (still-params first-kf curved)]
                           (update-in animated [:keyframe-modulator :keyframes]
                                      (partial mapv #(update % :params merge still))))
                 :notes (cond-> #{:values} (and seconds? (seq curved)) (conj :seconds))})))))

(defn- imported
  [fx end bpm]
  (let [km (:keyframe-modulator fx)
        kfs (when (and (:enabled? km) (effects/posable? (effects/get-effect (:effect-id fx)))) (sorted-keyframes km))]
    (if (or (empty? kfs) (apply = (map :params kfs)))
      (converted fx end bpm)
      (let [{:keys [kept period seconds?]} (timing-of (assoc km :loop-mode :once :edge-behavior :clamp) kfs 0 end bpm)]
        (if kept
          {:effect fx :notes #{kept}}
          {:effect (update fx :keyframe-modulator assoc :period period :time-unit :beats :keyframes kfs)
           :notes (if seconds? #{:seconds} #{})})))))

(defn item-converted
  "{:item :notes}: a show's top-level item with every effect in it, in effect groups and a
   group clip's children too, brought in: a posable one's timed keyframes as poses in beats,
   any other's converted over the item's own beats; the notes of all."
  [item bpm]
  (let [fxs (when-not (contains? takes/no-light-types (:type item)) (automation/effects-in item))]
    (if (empty? fxs)
      {:item item :notes #{}}
      (let [end (second (automation/envelope-window item))
            done (into {} (map (fn [fx] [fx (imported fx end bpm)])) fxs)]
        {:item (automation/map-effects (comp :effect done) item)
         :notes (into #{} (mapcat :notes) (vals done))}))))

(defn cue-converted
  "{:cue :notes}: show cue with each item converted (item-converted)."
  [cue bpm]
  (let [done (mapv #(item-converted % bpm) (:items cue))]
    {:cue (assoc cue :items (mapv :item done))
     :notes (into #{} (mapcat :notes) done)}))

(def ^:private kept-reasons
  [[:spatial "run across the shape, not over time"]
   [:press "restart on a press"]
   [:values "move something a curve can't"]
   [:fast "repeat too many times"]
   [:wrap "play once and join their end to their start"]
   [:tempo "are timed in seconds, with no tempo to read them at"]])

(defn notice-text
  "What an import says of notes; nil for none."
  [notes bpm]
  (let [why (keep (fn [[k text]] (when (contains? notes k) text)) kept-reasons)
        said (cond-> []
               (seq why) (conj (str "Some keyframes stayed keyframes: they " (str/join "; they " why) "."))
               (contains? notes :seconds) (conj (format "Keyframes timed in seconds became beats at %s BPM."
                                                        (let [b (double bpm)]
                                                          (if (== b (Math/rint b)) (str (long b)) (format "%.1f" b))))))]
    (when (seq said) (str/join " " said))))
