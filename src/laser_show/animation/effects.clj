(ns laser-show.animation.effects
  "Core effect system for laser animations using transducers.
   
   Effects are registered with an `apply-transducer` function that returns
   a transducer to transform points. When applying an effect chain,
   all transducers are composed together and applied in a single pass,
   avoiding intermediate sequence allocations.
   
   Supports both static parameters and modulated parameters:
   ;; Static
   {:effect-id :scale :params {:x-scale 1.5}}
   
   ;; Modulated (using modulation.clj)
   {:effect-id :scale :params {:x-scale (mod/sine-mod 0.8 1.2 2.0)}}
   
   Transducer signature:
   (fn [time-ms bpm resolved-params frame-context]
     ;; Returns a transducer that transforms 5-element point vectors
     (map (fn [pt] ...)))
   
   Point format: 5-element vector [x y r g b] where:
   - x, y: coordinates in [-1.0, 1.0]
   - r, g, b: colors in [0.0, 1.0]
   
   Access via index constants: (pt t/X), (pt t/Y), (pt t/R), (pt t/G), (pt t/B)
   Update via helper functions: t/update-point-xy, t/update-point-rgb
   
   Point index is obtained via map-points in per-point effect paths, and
   a parameter's value at a point via at, both with nothing boxed;
   point-count is available in ctx parameter."
  (:require
   [laser-show.animation.chains :as chains]
   [laser-show.animation.modulation :as mod]
   [laser-show.animation.types :as t]
   [laser-show.common.util :as u]
   [laser-show.animation.keyframes :as kf]
   [laser-show.backend.output-errors :as oe])
  (:import
   [clojure.lang AFn Fn IFn IFn$DDLD IFn$LOO]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)


;; Timing Modes


(def timing-modes
  "Supported timing modes for effects.
   - :static - No time dependency, constant parameters
   - :bpm - Synchronized to global BPM
   - :seconds - Time-based but not beat-synced"
  #{:static :bpm :seconds})


;; Effect Categories


(def effect-categories
  "Effect categories for organization and UI grouping.
   - :shape - Geometric transformations (scale, rotate, offset, etc.)
   - :color - Color modifications (hue, saturation, filters)
   - :intensity - Brightness and visibility effects
   - :calibration - Hardware-specific corrections (projector-only)
   - :zone - Routing effects that modify where cues are sent (not frame transforms)"
  #{:shape :color :intensity :calibration :zone})


;; Effect Registry


(defonce !effect-registry (atom {}))

(defn- valid-category?
  "Check if category is valid. Can be a single keyword or a set of keywords."
  [category]
  (or (contains? effect-categories category)
      (and (set? category)
           (every? #(contains? effect-categories %) category))))

(defn default-params
  "An effect definition's default parameter values, {key default}: a
   registered one's, or its descriptor's (laser-show.animation.registries)."
  [effect-def]
  (u/map-into :key :default (:parameters effect-def)))

(defn register-effect!
  "Register an effect definition in the global registry, with its
   default-params cached in its metadata (get-default-params), which
   neither = nor registries/descriptor sees.
   
   Effect definition structure:
   {:id              :effect-id
    :name            \"Display Name\"
    :category        :shape/:color/:intensity/:calibration OR #{:shape :calibration} (set for multiple)
    :timing          :static/:bpm/:seconds
    :parameters      [{:key :param-name
                       :label \"Param Label\"
                       :type :float/:int/:bool/:color/:choice
                       :default default-value
                       :min min-value (optional)
                       :max max-value (optional)
                       :choices [...] (for :choice type)
                       :modulatable? true (optional, a :choice: a modulator's
                                           value picks a choice by index, choice-at)}]
    :apply-transducer (fn [time-ms bpm params frame-ctx] transducer)}
   
   Optional keys, kept and read elsewhere:
   - :transforms-xy? true: the effect supports the instance option :clamp-after?
     (absent or true: bound XY immediately; false: defer until the chain ends)
   - :hidden? true: registered (an old show's effect still reads) but offered
     nowhere (zones plan Z4's Zone Selector)
   - :scope: where the effect banks offer it, a set of :item and :global
     (absent means both); a zone-stage effect is :global (vibe Phase 8)
   - :apply-zones (fn [frames params ctx] frames'): a zone-stage effect that
     moves a cue's frames between places (routing.zone-remap, zones plan Z5);
     its :apply-transducer is identity
   - :select-map (fn [params pulses beats maps] map-id): a zone-stage effect
     the show clock asks for the zone map (the Map cycle, zones plan Z5)"
  [effect-def]
  {:pre [(keyword? (:id effect-def))
         (string? (:name effect-def))
         (valid-category? (:category effect-def))
         (contains? timing-modes (:timing effect-def))
         (vector? (:parameters effect-def))
         (fn? (:apply-transducer effect-def))]}
  (swap! !effect-registry assoc (:id effect-def) (vary-meta effect-def assoc ::defaults (default-params effect-def)))
  effect-def)

(defn get-effect
  "Get an effect definition by ID."
  [effect-id]
  (get @!effect-registry effect-id))

(defn list-effects
  "List all registered effects."
  []
  (vals @!effect-registry))

(defn- effect-in-category?
  "Check if an effect belongs to a category.
   Handles both single category keywords and category sets."
  [effect category]
  (let [effect-category (:category effect)]
    (if (set? effect-category)
      (contains? effect-category category)
      (= effect-category category))))

(defn list-effects-by-category
  "List effects filtered by category.
   Works with effects that have a single category keyword or a set of categories."
  [category]
  (filterv #(effect-in-category? % category) (list-effects)))

;; Parameter Helpers


(defn get-default-params
  "A registered effect's default-params, as cached when it was registered;
   nil for an id not registered."
  [effect-id]
  (::defaults (meta (get-effect effect-id))))



(defn merge-with-defaults
  "Merge provided params with defaults for an effect."
  [effect-id params]
  (merge (get-default-params effect-id) params))

(defn- in-declared-ranges
  "params with what a modulator gives each parameter effect-def declares a
   :min or :max for kept in that range: a modulator config's value wherever
   it is evaluated (mod/bounded), and, when from-keyframes? (the values of a
   keyframe animation), each number now. A switched-off modulator's value
   is clamped with its modulator (follow-up #5), and a plain number isn't:
   it is the user's (follow-up #15;
   plans/2026-12-01-agent-practices-review/00-overview.md@40257272)."
  [params effect-def from-keyframes?]
  (reduce (fn [ps {:keys [key min max]}]
            (let [v (get ps key)]
              (cond
                (not (or (number? min) (number? max))) ps
                (mod/modulator-config? v) (assoc ps key (mod/bounded v min max))
                (and from-keyframes? (number? v)) (assoc ps key (mod/within v min max))
                :else ps)))
          params
          (:parameters effect-def)))



;; Effect Instance Checking


(defn effect?
  "Check if an item is an effect (not a group).
   Items without :type or with :type :effect are effects."
  [item]
  (or (nil? (:type item))
      (= :effect (:type item))))

(def effect-instance-enabled?
  "Check if an effect instance is enabled."
  chains/item-enabled?)


;; Points stay as 5-element vectors throughout the pipeline!
;; No normalize/denormalize needed - effects work directly on [x y r g b] vectors.
;; Use t/X, t/Y, t/R, t/G, t/B constants for indexed access.
;; Use t/update-point-xy, t/update-point-rgb, t/update-point-all for updates.



;; Effect Transducer Composition


(defn- extract-keyframe-param-keys
  "Extract all param keys from keyframe configs for spatial drivers.
   Returns a set of param keys that appear in any keyframe."
  [keyframe-mod]
  (let [keyframes (get keyframe-mod :keyframes [])]
    (into #{} (mapcat (comp keys :params) keyframes))))

(defn- first-of
  "[v] for the first value of key k in keyframes that is (pred v), or nil."
  [keyframes k pred]
  (some (fn [kf]
          (let [v (get-in kf [:params k])]
            (when (and (some? v) (pred v)) [v])))
        keyframes))

(defn- numeric-param?
  "Does the parameter spec declare a number (:float or :int)?"
  [spec]
  (contains? #{:float :int} (:type spec)))

(defn- as-the-editor-shows
  "keyframes with each of ks that specs declares a number read as the
   keyframe editor shows it (views.components.parameter-controls): a
   keyframe's number as it is, and anything else, nothing or text, as the
   parameter's :default."
  [keyframes ks specs]
  (mapv (fn [kf]
          (update kf :params
                  (fn [params]
                    (reduce (fn [params k]
                              (let [spec (get specs k)]
                                (if (and (numeric-param? spec) (not (number? (get params k))))
                                  (assoc params k (:default spec))
                                  params)))
                            (or params {})
                            ks))))
        keyframes))

(defn- create-spatial-keyframe-params
  "The params a spatial keyframe animation gives effect-def's effect, from
   its keyframes in position order, as the evaluators read them. A number
   the effect declares (:float, :int) that some keyframe holds runs along
   the points, with each keyframe read as the editor shows it (its number,
   or else the parameter's default: as-the-editor-shows), as a synthetic
   per-point modulator config, which make-param-resolver evaluates at each
   point; so does a key the effect doesn't declare that is a number in
   every keyframe. A declared number that no keyframe holds is left to the
   effect's default. Any other key, a choice or a flag, which only the
   effect reads, is its first value (review 03 #7).
   
   Returns: Map of {param-key -> unified-keyframe-param-config, or the value}"
  [keyframe-mod effect-def]
  (let [ks (extract-keyframe-param-keys keyframe-mod)
        specs (u/map-into :key (:parameters effect-def))
        raw (sort-by :position (get keyframe-mod :keyframes []))
        keyframes (as-the-editor-shows raw ks specs)
        shown (assoc keyframe-mod :keyframes keyframes)]
    (into {}
          (keep (fn [k]
                  (let [spec (get specs k)
                        animates? (and (every? #(number? (get-in % [:params k])) keyframes)
                                       (or (nil? spec) (and (numeric-param? spec) (first-of raw k number?))))]
                    (cond
                      animates? [k {:type :unified-keyframe-param :keyframe-mod shown :param-key k :active? true}]
                      (numeric-param? spec) nil
                      :else (when-let [[v] (first-of keyframes k any?)] [k v])))))
          ks)))

(def ^:private failed-to-build
  "Stands in for an effect whose transducer failed to build: it passes points through."
  (map identity))

(defn- effect-error-key [effect-instance]
  [:effect (or (:id effect-instance) (:effect-id effect-instance))])

(defn- param-error-key [effect-instance]
  [:effect-params (or (:id effect-instance) (:effect-id effect-instance))])

(defn- nan-number? [x]
  (and (number? x) (Double/isNaN (double x))))

(defn- nan-value-step [_ _ v]
  (if (nan-number? v) (reduced true) false))

(defn- nan-param-step [_ k v]
  (if (or (nan-number? v) (and (map? v) (reduce-kv nan-value-step false v)))
    (reduced k)
    nil))

(defn- nan-keyframe-step [_ kf]
  (let [params (:params kf)]
    (if-let [k (when (map? params) (reduce-kv nan-param-step nil params))]
      (reduced k)
      nil)))

(defn- nan-param
  "The key of effect-instance's first parameter that is NaN, which only a
   hand-edited file can hold: its value, or one of its modulator's numbers;
   with its keyframes on, a keyframe's value. nil when none is."
  [effect-instance]
  (let [km (:keyframe-modulator effect-instance)
        params (:params effect-instance)]
    (cond
      (and km (:enabled? km)) (reduce nan-keyframe-step nil (:keyframes km))
      (map? params) (reduce-kv nan-param-step nil params))))

(defn- nan-message [effect-def k]
  (str (:name effect-def) ": "
       (or (:label (u/seek #(= k (:key %)) (:parameters effect-def))) (pr-str k))
       " is not a number (NaN), so its points go dark"))

(defn- report-nan-param!
  "Report effect-instance's NaN parameter under [:effect-params id], as a
   failing effect is under [:effect id], or clear it once there is none.
   The effect still runs: NaN darkens its points, and the sanitizer drops
   them (review 03 #16). Not under [:effect id], which the chain clears
   for every effect that runs. Like that key it is cleared only here, while
   the effect runs: switched off, deleted or with its cue stopped, it stays
   reported (output-errors)."
  [effect-instance effect-def]
  (if-let [k (nan-param effect-instance)]
    (oe/report! (param-error-key effect-instance) (nan-message effect-def k))
    (when (oe/failing?)
      (oe/ok! (param-error-key effect-instance)))))

(defn- timing-of
  "The timing context in ctx: a frame context's :timing-ctx, or ctx itself
   when it is a bare timing context."
  [ctx]
  (if (contains? ctx :timing-ctx) (:timing-ctx ctx) ctx))

(defn- mod-context
  "The modulation context for ctx: the one apply-effect-chain made for the
   whole chain (:mod-ctx), or else a new one from ctx's timing context, whose
   own :time-ms and :bpm win over time-ms and bpm."
  [ctx time-ms bpm]
  (if-let [shared (:mod-ctx ctx)]
    @shared
    (mod/make-context (merge {:time-ms time-ms :bpm bpm} (timing-of ctx)))))

(defn- base-context
  "As mod-context, the per-point base context (:base-ctx) for point-count points."
  [ctx time-ms bpm point-count]
  (if-let [shared (:base-ctx ctx)]
    @shared
    (mod/make-base-context (merge {:time-ms time-ms :bpm bpm :point-count point-count} (timing-of ctx)))))

(defn- frame-context
  "What every effect of one chain call shares: the frame's point count, the
   timing context, and the modulation and per-point base contexts, each made
   on first use, so a chain makes at most one of each and a chain with only
   static parameters none."
  [point-count timing-ctx]
  {:point-count point-count
   :timing-ctx timing-ctx
   :mod-ctx (delay (mod/make-context timing-ctx))
   :base-ctx (delay (mod/make-base-context (merge {:point-count point-count} timing-ctx)))})

(defn clamp-after?
  "Does an XY effect bound its points at once? ctx is the frame context its
   transducer gets: false only when its instance asks to leave that to the
   chain's end (make-effect-transducer), else true."
  [ctx]
  (:clamp-after? ctx true))

(defn make-effect-transducer
  "Create a transducer for a single effect instance.
   
   Parameters:
   - effect-instance: {:effect-id :scale :enabled? true :params {...} :keyframe-modulator {...}}
   - frame-ctx: {:point-count n :timing-ctx {...}}, and the chain's shared
     :mod-ctx and :base-ctx when apply-effect-chain made it. The effect gets
     the timing context's :time-ms and :bpm as its time and tempo.
   
   Supports keyframe modulation: if :keyframe-modulator is present and enabled,
   the keyframe modulator's interpolated params are used instead of per-param modulators.
   
   For spatial keyframe drivers (point-index, pos-x, pos-y, radial), its
   keyframes become the params of create-spatial-keyframe-params: numbers as
   synthetic per-point modulator configs, which make-param-resolver
   evaluates at each point, choices and flags as plain values.

   What a modulator or a keyframe animation gives a parameter stays inside
   the :min and :max the effect declares for it (in-declared-ranges). A
   parameter that is NaN is reported (report-nan-param!). One whose params
   can't be read (a keyframe's position that isn't a number, :keyframes that
   aren't a collection) is skipped and reported as one whose transducer
   throws, so its chain's other effects still run.
   
   Returns: A transducer, or nil if effect is disabled or unknown."
  [effect-instance frame-ctx]
  (when (effect-instance-enabled? effect-instance)
    (let [effect-id (:effect-id effect-instance)]
      (when-let [effect-def (get-effect effect-id)]
        (try
          (report-nan-param! effect-instance effect-def)
          (let [xf-fn (:apply-transducer effect-def)
                {:keys [time-ms bpm]} (:timing-ctx frame-ctx)
                keyframe-mod (:keyframe-modulator effect-instance)
                keyframe-enabled? (and keyframe-mod (:enabled? keyframe-mod))
                spatial-driver? (and keyframe-enabled?
                                     (mod/keyframe-modulator-requires-per-point? effect-instance))
                user-params (cond
                              spatial-driver? (create-spatial-keyframe-params keyframe-mod effect-def)
                              keyframe-enabled? (kf/eval-keyframe keyframe-mod (mod-context frame-ctx time-ms bpm))
                              :else (:params effect-instance))
                merged-params (merge-with-defaults effect-id (in-declared-ranges user-params effect-def keyframe-enabled?))]
            ;; merged-params can still hold modulators: the transducer
            ;; resolves them, once a frame or at each point
            (xf-fn time-ms bpm merged-params
                   (cond-> frame-ctx
                     (and (:transforms-xy? effect-def) (false? (:clamp-after? effect-instance)))
                     (assoc :clamp-after? false))))
          (catch Throwable e
            (oe/report! (effect-error-key effect-instance) e)
            failed-to-build))))))

(defn- effect-transducers
  "[effect transducer] for each enabled, known effect of the chain, after
   flattening nested groups."
  [chain frame-ctx]
  (into []
        (keep (fn [effect]
                (when-let [xf (make-effect-transducer effect frame-ctx)]
                  [effect xf])))
        (chains/flatten-chain (:effects chain))))

(defn- deferred-xy? [pairs]
  ;; Unchanged shows need no final per-point pass: each XY stage clamped.
  (some (fn [[effect _]]
          (and (false? (:clamp-after? effect)) (:transforms-xy? (get-effect (:effect-id effect)))))
        pairs))

(defn- compose-pairs [pairs clamp-final?]
  (let [xf (apply comp (map second pairs))]
    (if clamp-final? (comp xf (map t/clamp-point-xy)) xf)))

(defn compose-effect-transducers
  "Compose transducers from a chain of effects.
   
   Supports nested groups - the chain is flattened before processing,
   respecting enabled? flags at both effect and group level.
   
   Parameters:
   - chain: Effect chain {:effects [...]} - may contain groups
   - frame-ctx: {:point-count n :timing-ctx {...}} (see make-effect-transducer)
   
   Returns: A single transducer, including the final XY clamp for any
   transform with deferred clamping. Empty chains pass through unchanged."
  [chain frame-ctx]
  (let [pairs (effect-transducers chain frame-ctx)]
    (compose-pairs pairs (deferred-xy? pairs))))

(defn- apply-pairs-one-by-one
  "Apply each [effect transducer] on its own, skipping (and reporting) each
   effect that throws."
  [frame pairs clamp-final?]
  (let [out (reduce (fn [frame [effect xf]]
                      (if (identical? xf failed-to-build)
                        frame
                        (let [k (effect-error-key effect)]
                          (try
                            (let [out (into [] xf frame)]
                              (oe/ok! k)
                              out)
                            (catch Throwable e
                              (oe/report! k e)
                              frame)))))
                    (into [] frame)
                    pairs)]
    (if clamp-final? (mapv t/clamp-point-xy out) out)))

(defn- apply-effects-one-by-one
  "The fallback of apply-effect-chain: the chain's effects applied one at a
   time, each one that throws skipped. Without errors, equal to the composed
   single pass."
  [frame chain frame-ctx]
  (let [pairs (effect-transducers chain frame-ctx)]
    (apply-pairs-one-by-one frame pairs (deferred-xy? pairs))))


;; Effect Chain Application


(defn apply-effect-chain
  "Apply an effect chain to a frame using transducer composition.
   
   All effect transducers are composed together and applied in a single pass,
   avoiding intermediate sequence allocations. If that pass throws, the effects
   are applied one at a time instead, and each effect that throws is skipped
   and reported to output-errors; the others still apply.
   
   Parameters:
   - frame: LaserFrame (vector of points) to transform
   - chain: Effect chain {:effects [...]} or nil
   - timing-ctx: (optional) the timing context modulators read
     (cue-timing/get-cue-timing-context, playback/clip-timing-ctx): its
     :time-ms and :bpm are the effects' time and tempo. Without it, modulators
     read beat 0.
   
   A standalone chain finishes any deferred XY clamping. When one cue is
   rendered in stages, pass its :defer-final-xy! callback to tell the cue
   to finish clamping after the item, group, track and global effects.

   The chain's effects share one modulation context and one per-point base
   context, each made only if a parameter needs it.
   
   Returns: Transformed frame (vector of points)"
  ([frame chain]
   (apply-effect-chain frame chain nil))
  ([frame chain timing-ctx]
   (if (or (nil? chain) (empty? (:effects chain)))
     frame
     (let [frame-ctx (frame-context (count frame) timing-ctx)
           ;; Points stay as 5-element vectors throughout - no conversion needed!
           pairs (effect-transducers chain frame-ctx)
           deferred? (deferred-xy? pairs)
           defer-final! (:defer-final-xy! timing-ctx)
           clamp-final? (and deferred? (not defer-final!))]
       (when (and deferred? defer-final!) (defer-final!))
       (try
         (let [out (into [] (compose-pairs pairs clamp-final?) frame)]
           (when (oe/failing?)
             (doseq [[effect xf] pairs
                     :when (not (identical? xf failed-to-build))]
               (oe/ok! (effect-error-key effect))))
           out)
         (catch Throwable _
           (apply-pairs-one-by-one frame pairs clamp-final?)))))))



(defn resolve-params-global
  "Resolve parameters globally (not per-point).
   Use this when no per-point modulators are present.
   
   Parameters:
   - raw-params: Parameter map that may contain modulators
   - time-ms: Current time
   - bpm: Current BPM
   - frame-ctx-or-timing-ctx: Either frame-ctx {:point-count n :timing-ctx {...}}
                              or direct timing-ctx {:accumulated-beats n :accumulated-ms n :phase-offset n}
   
   A context is only made when a parameter is a modulator: the chain's shared
   one when the frame context has it.
   
   Returns: Resolved parameter map."
  ([raw-params time-ms bpm]
   (resolve-params-global raw-params time-ms bpm nil))
  ([raw-params time-ms bpm frame-ctx-or-timing-ctx]
   (mod/resolve-params raw-params
                       (when (some mod/modulator-config? (vals raw-params))
                         (mod-context frame-ctx-or-timing-ctx time-ms bpm)))))




;; Simplified Per-Point Resolution via Resolver Functions


(deftype ConstantNumber [v ^double d]
  ;; A number's resolver: called as a fn it gives v itself, as constant-
  ;; resolver's fns do; through IFn$DDLD (at) it gives d with nothing boxed.
  ;; A deftype, not a reify: a reify form carries its line metadata, so
  ;; each one made is copied by withMeta
  Fn
  IFn
  (invoke [_ _x _y _idx] v)
  (applyTo [this args] (AFn/applyToHelper this args))
  IFn$DDLD
  (invokePrim [_ _x _y _idx] d))

(defn- constant-resolver
  "A resolver that gives v at every point. Three fixed parameters, not
   constantly's rest args, so a call puts its arguments in no seq: called
   once a point per parameter, that seq was most of a static effect's
   garbage (plans/2026-12-04-frame-copying). A number's is a
   ConstantNumber, which at reads as a double."
  [v]
  (if (number? v)
    (ConstantNumber. v (double v))
    (fn [_x _y _idx] v)))

(defmacro at
  "The value resolver r (make-param-resolver) gives at a point, as a
   primitive double, with nothing boxed when r is a number's
   (ConstantNumber) or a compiled per-point modulator's (an IFn$DDLD).
   Any other r, the interpreter's or one a test wraps, is called as a fn,
   as before, and its value cast.

   (at r pt idx) reads the point's x and y only when r needs them, so a
   point whose place isn't a number passes an effect with static
   parameters; (at r x y idx) is for an effect that has them as doubles
   already. idx is the point's index, a long (map-points gives it so). A
   macro: the compiler calls a local fn boxed."
  ([r pt idx]
   (let [rs (gensym "r") ps (gensym "pt") is (gensym "idx")]
     `(let [~rs ~r ~ps ~pt ~is (long ~idx)]
        (if (instance? ConstantNumber ~rs)
          (.-d ~(with-meta rs {:tag `ConstantNumber}))
          (if (instance? IFn$DDLD ~rs)
            (.invokePrim ~(with-meta rs {:tag `IFn$DDLD}) (double (~ps t/X)) (double (~ps t/Y)) ~is)
            (double (~rs (~ps t/X) (~ps t/Y) ~is)))))))
  ([r x y idx]
   (let [rs (gensym "r") xs (gensym "x") ys (gensym "y") is (gensym "idx")]
     `(let [~rs ~r ~xs (double ~x) ~ys (double ~y) ~is (long ~idx)]
        (if (instance? IFn$DDLD ~rs)
          (.invokePrim ~(with-meta rs {:tag `IFn$DDLD}) ~xs ~ys ~is)
          (double (~rs ~xs ~ys ~is)))))))

(defn map-points
  "map-indexed for a point effect's (f idx pt): when f takes its index as a
   primitive long, (fn [^long idx pt] …), the index is counted and passed
   unboxed (map-indexed boxes each one past 127); otherwise map-indexed.
   Each use of the transducer counts from 0, as map-indexed's does."
  [f]
  (if (instance? IFn$LOO f)
    (fn [rf]
      (let [i (long-array 1)]
        (fn
          ([] (rf))
          ([result] (rf result))
          ([result pt]
           (let [idx (aget i 0)]
             (aset i 0 (unchecked-inc idx))
             (rf result (.invokePrim ^IFn$LOO f idx pt)))))))
    (map-indexed f)))

(defn make-param-resolver
  "Create a resolver function for a single parameter.
   
   This is the preferred way to handle per-point modulation. It returns a function
   (fn [x y idx] -> value) that efficiently resolves the parameter value.
   
   Optimization hierarchy:
   1. Static values: returns a constant resolver - no per-point overhead
   2. Global modulators: resolves once, returns a constant resolver
   3. Per-point modulators WITH compiler: compiles once, returns optimized fn
   4. Per-point modulators WITHOUT compiler: falls back to interpreter
   
   Parameters:
   - param-key: Keyword key of the parameter to resolve
   - params: Full params map (may contain modulators)
   - time-ms: Current time in milliseconds
   - bpm: Current BPM
   - ctx: Frame context {:point-count n :timing-ctx {...}}, or a bare timing
     context. When apply-effect-chain made it, the resolver uses the chain's
     shared contexts (:mod-ctx, :base-ctx) instead of making its own.
   
   Returns: (fn [x y idx] -> resolved-value); a number's (a ConstantNumber)
   and a compiled per-point modulator's are also IFn$DDLD, which at calls
   with primitives.
   
   Example usage:
   ```clojure
   (let [get-amount (make-param-resolver :amount params time-ms bpm ctx)]
     (map-points
       (fn [^long idx pt]
         (let [amount (at get-amount pt idx)]
           ...))))
   ```"
  [param-key params time-ms bpm ctx]
  (let [param-val (get params param-key)
        point-count (:point-count ctx)]
    (cond
      ;; Static value (number, keyword, boolean, etc.) - return constant fn
      (not (mod/modulator-config? param-val))
      (constant-resolver param-val)
      
      ;; Per-point modulator - try compilation first, fall back to interpreter
      (mod/config-requires-per-point? param-val)
      (if-let [compiled-fn (mod/compile-per-point-modulator param-val point-count)]
        ;; Compiled path: use optimized function directly
        compiled-fn
        ;; Interpreter fallback: evaluate per point with context
        (let [base-ctx (base-context ctx time-ms bpm point-count)]
          (fn [x y idx]
            (let [point-ctx (mod/with-point-context base-ctx x y idx)]
              (mod/evaluate-modulator param-val point-ctx)))))
      
      ;; Global modulator - resolve once, return constant fn
      :else
      (let [resolved (mod/resolve-param param-val (mod-context ctx time-ms bpm))]
        (constant-resolver resolved)))))

(def resolve-param-fn
  "Alias for make-param-resolver for compatibility with modulation architecture."
  make-param-resolver)


;; Zone-stage effects (zones plan Z5, 07 §4.3)

(defn zone-stage-effect?
  "Is effect-def (a registered effect) a zone-stage one: it moves frames
   between places (:apply-zones) or picks the zone map (:select-map), and
   never touches a point?"
  [effect-def]
  (boolean (or (:apply-zones effect-def) (:select-map effect-def))))

(defn- zone-stage?
  "Is fx (an effect, not a group) a zone-stage one: a zone pattern or a
   Map cycle?"
  [fx]
  (and (not (chains/group? fx)) (zone-stage-effect? (get-effect (:effect-id fx)))))

(defn point-effects
  "items without their zone-stage effects (in groups too): the zone stage
   runs those (zones plan Z5), so the point chain gains no identity stage,
   and a replayed look (timeline.replay) never holds one."
  [items]
  (into []
        (keep (fn [item]
                (cond
                  (chains/group? item) (update item :items point-effects)
                  (zone-stage? item) nil
                  :else item)))
        items))

(defn choice-at
  "The choice a modulated :choice parameter's value v picks: the one at
   index ⌊v + 1e-9⌋, clamped to choices; nil for none."
  [choices v]
  (let [n (count choices)]
    (when (pos? n)
      (nth choices (max 0 (min (dec n) (long (Math/floor (+ (double v) 1e-9)))))))))

(defn resolve-effect-params
  "An effect instance's parameters at timing-ctx, as its transducer would
   get them (make-effect-transducer, without a spatial driver): an enabled
   keyframe animation's, else its params, over the effect's defaults, each
   modulator resolved once (resolve-params-global), what a modulator or the
   keyframes give a parameter inside its declared range
   (in-declared-ranges); then each :modulatable? choice a modulator gave a
   number picks its choice by index (choice-at). For a zone-stage effect,
   which no transducer reads (vibe Phase 8)."
  [effect-instance timing-ctx]
  (let [effect-id (:effect-id effect-instance)
        effect-def (get-effect effect-id)
        km (:keyframe-modulator effect-instance)
        keyframes? (boolean (and km (:enabled? km)))
        user-params (if keyframes?
                      (kf/eval-keyframe km (mod-context timing-ctx (:time-ms timing-ctx) (:bpm timing-ctx)))
                      (:params effect-instance))
        resolved (resolve-params-global (merge-with-defaults effect-id (in-declared-ranges user-params effect-def keyframes?))
                                        (:time-ms timing-ctx) (:bpm timing-ctx) timing-ctx)]
    (reduce (fn [params {:keys [key type choices modulatable?]}]
              (let [v (get params key)]
                (if (and modulatable? (= :choice type) (number? v))
                  (assoc params key (choice-at choices v))
                  params)))
            resolved
            (:parameters effect-def))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
