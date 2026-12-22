(ns laser-show.animation.modulator-registry
  "The registry of modulator types, their compilers and the readers of
   modulated values; it requires no other modulator namespace."
  (:require [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defonce ^{:doc "Registry atom: map from modulator id (keyword) to modulator info map.
   
   Each modulator info map contains:
   - :id        - Keyword identifier (e.g., :sine, :decay)
   - :name      - Display name (e.g., \"Sine\", \"Decay\")
   - :icon      - Icon string/emoji for UI
   - :category  - Category keyword (:wave, :special, :external, :pulse, :internal)
   - :evaluator - Function (fn [config context] -> value) for evaluation
   - :params    - Vector of parameter definition maps
   - :per-point?   - Boolean, true if requires per-point context (default false)
   - :retrigger?   - Boolean, true if supports retriggering (default false)
   - :description  - Optional description string"}
  !modulators
  (atom {}))

(defonce ^{:doc "Registry atom: map from modulator type keyword to compiler function.
   
   Compilers are optional - not all modulator types have them.
   Each compiler function takes [config point-count] and returns
   an optimized (fn [x y idx] -> value) for per-point evaluation."}
  !compilers
  (atom {}))

(def valid-categories
  "The modulator categories: :wave, :special (per point), :external (MIDI,
   OSC, a fader), :pulse (follows a press) and :internal (not in the UI)."
  #{:wave
    :special
    :external
    :pulse
    :internal})

(defn- param-defaults
  [params]
  (u/filter-vals (u/map-into :key :default params) some?))

(defn- param-knob-fields
  [params]
  (not-empty (into [] (comp (filter :knob?) (map :key)) params)))

(defn register-modulator!
  "Register modulator {:id :name :icon|:icon-name :category :evaluator :params},
   optional :icon-style (:solid) :per-point? :retrigger? :description, its
   param defaults cached in its metadata, which = doesn't see; returns it."
  [{:keys [id name icon icon-name icon-style category evaluator params
           per-point? retrigger?]
    :or {per-point? false
         retrigger? false
         icon-style :solid}
    :as modulator}]
  (assert (keyword? id)
          (str "Modulator :id must be a keyword, got: " (type id)))
  (assert (string? name)
          (str "Modulator :name must be a string, got: " (type name)))
  (assert (or (string? icon) (keyword? icon-name))
          (str "Modulator must have either :icon (string) or :icon-name (keyword), got icon=" (type icon) " icon-name=" (type icon-name)))
  (assert (contains? valid-categories category)
          (str "Modulator :category must be one of " valid-categories ", got: " category))
  (assert (fn? evaluator)
          (str "Modulator :evaluator must be a function, got: " (type evaluator)))
  (assert (vector? params)
          (str "Modulator :params must be a vector, got: " (type params)))
  
  (let [full-modulator (cond-> (assoc modulator
                                      :per-point? per-point?
                                      :retrigger? retrigger?)
                         icon-style (assoc :icon-style icon-style))]
    (swap! !modulators assoc id (vary-meta full-modulator assoc
                                           ::defaults (param-defaults params)
                                           ::knob-fields (param-knob-fields params)))
    full-modulator))

(defn get-modulator
  "Get modulator info map by id, or nil if not found."
  [id]
  (get @!modulators id))

(defn get-evaluator
  "Get evaluator function for a modulator type.
   Hot path - direct lookup for performance.
   Returns nil if modulator not found."
  [id]
  (when-let [modulator (get @!modulators id)]
    (:evaluator modulator)))

(defn per-point?
  "Check if a modulator type requires per-point context.
   Returns false if modulator not found."
  [id]
  (boolean (:per-point? (get @!modulators id))))

(defn get-params
  "Get vector of parameter definitions for a modulator type.
   Returns empty vector if modulator not found."
  [id]
  (or (:params (get @!modulators id)) []))

(defn get-defaults
  "{key default} of a modulator type's parameters that have a default, as
   cached when it was registered; nil for a type not registered."
  [id]
  (::defaults (meta (get @!modulators id))))

(defn knob-fields
  "[key …] of a modulator type's settings that may follow a knob or a time
   wave (:knob? true), as cached when it was registered; nil for none or a
   type not registered."
  [id]
  (::knob-fields (meta (get @!modulators id))))

(defn valid-modulator-type?
  "Check if the given id is a registered modulator type."
  [id]
  (contains? @!modulators id))

(defn modulated?
  "Check if a value has modulation (has :modulator key with :type).
   This is a pure data check - no dependency on the registry.
   
   A modulated value is a map containing :type key with a keyword value."
  [value]
  (and (map? value)
       (contains? value :type)
       (keyword? (:type value))))

(declare get-static-value)

(defn- static-field
  [v]
  (if (map? v)
    (let [s (get-static-value v nil)]
      (when (number? s) s))
    v))

(defn get-static-value
  "value's static value: a modulator's :value, else the midpoint of its
   :min and :max (a knob in either at its own static value), else default,
   else 0.0; any other value as it is."
  [value default]
  (if (modulated? value)
    (let [{:keys [min max value]} value
          lo (static-field min)
          hi (static-field max)]
      (or value
          (when (and (number? lo) (number? hi))
            (/ (+ (double lo) (double hi)) 2.0))
          default
          0.0))
    (or value default 0.0)))

(defn active-modulator?
  "Is value a modulator (modulated?) that is switched on: :active? true, or
   not set?"
  [value]
  (and (modulated? value)
       (get value :active? true)))

(defn register-compiler!
  "Register compiler-fn, (fn [config point-count] (fn [x y idx] value)), for
   mod-type, and return it."
  [mod-type compiler-fn]
  {:pre [(keyword? mod-type) (fn? compiler-fn)]}
  (swap! !compilers assoc mod-type compiler-fn)
  compiler-fn)

(defn get-compiler
  "Get compiler function for a modulator type.
   Returns nil if no compiler registered (use interpreter fallback).
   
   Returns: Compiler function or nil"
  [mod-type]
  (get @!compilers mod-type))
