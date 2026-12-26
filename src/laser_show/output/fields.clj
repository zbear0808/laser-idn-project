(ns laser-show.output.fields
  "Field specs, the settings of an output driver or an exporter: what is wrong with
   some (problems), those the built-in drivers share, and the range check that reads
   a spec's :min and :max. Pure, so a view, a handler and a driver may each require it."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private field-types
  #{:host :string :int :choice :boolean})

(defn- field-problems
  [i spec]
  (if-not (map? spec)
    [(str "field " i " is not a map")]
    (let [{:keys [key label type options min max]} spec
          what (if (keyword? key) (str "field " key) (str "field " i))]
      (cond-> []
        (not (keyword? key)) (conj (str what ": :key must be a keyword"))
        (not (string? label)) (conj (str what ": :label must be a string"))
        (not (contains? field-types type)) (conj (str what ": :type must be one of :host :string :int :choice :boolean"))
        (and (= :choice type) (not (and (sequential? options) (seq options))))
        (conj (str what ": a :choice needs :options"))
        (and (= :int type) (contains? spec :min) (nil? (cue-timing/finite min)))
        (conj (str what ": :min must be a number"))
        (and (= :int type) (contains? spec :max) (nil? (cue-timing/finite max)))
        (conj (str what ": :max must be a number"))))))

(defn problems
  "What's wrong with fields, a vector of field specs: a vector of problem strings,
   empty when each is one and no key repeats."
  [fields]
  (if-not (vector? fields)
    [":fields must be a vector of field specs"]
    (let [ks (keep #(when (map? %) (:key %)) fields)]
      (into (into [] (comp (map-indexed field-problems) cat) fields)
            (for [[k n] (frequencies ks) :when (< 1 (long n))]
              (str "field " k " appears " n " times"))))))

(def port
  "A network port field: a whole number 1–65535. A driver adds its
   :default."
  {:key :port :label "Port" :type :int :min 1 :max 65535})

(defn whole-in-range
  "x when it is an integer within spec's :min and :max, else nil. A bound
   that is left out or isn't a number is no bound."
  [{lo :min hi :max} x]
  (when (and (int? x)
             (or (not (number? lo)) (<= (compare lo x) 0))
             (or (not (number? hi)) (<= (compare x hi) 0)))
    x))

(def lead-ms
  "A buffered projector's lead: how many ms
   of points its driver's queue is kept at, a whole number 5–250."
  {:key :lead-ms :label "Lead" :type :int :min 5 :max 250 :default 30})

(defn clamp-lead-ms
  "x rounded and clamped to lead-ms's range, or nil when x isn't a finite
   number."
  [x]
  (when-let [d (cue-timing/finite x)]
    (-> (Math/round (double d)) (max (long (:min lead-ms))) (min (long (:max lead-ms))))))
