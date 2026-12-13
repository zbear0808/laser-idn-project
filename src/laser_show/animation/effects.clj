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
   [laser-show.backend.output-errors :as output-errors]
   [laser-show.animation.param-curves :as curves])
  (:import
   [clojure.lang AFn Fn IFn IFn$DDLD IFn$LOO]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def timing-modes
  "Supported timing modes for effects.
   - :static - No time dependency, constant parameters
   - :bpm - Synchronized to global BPM
   - :seconds - Time-based but not beat-synced"
  #{:static :bpm :seconds})

(def effect-categories
  "Effect categories for organization and UI grouping.
   - :shape - Geometric transformations (scale, rotate, offset, etc.)
   - :color - Color modifications (hue, saturation, filters)
   - :intensity - Brightness and visibility effects
   - :calibration - Hardware-specific corrections (projector-only)
   - :zone - Routing effects that modify where cues are sent (not frame transforms)"
  #{:shape :color :intensity :calibration :zone})

(defonce !effect-registry (atom {}))

(defn- valid-category?
  [category]
  (or (contains? effect-categories category)
      (and (set? category)
           (every? #(contains? effect-categories %) category))))

(defn default-params
  "An effect definition's default parameter values, {key default}: a
   registered one's, or its descriptor's (laser-show.animation.registries)."
  [effect-def]
  (u/map-into :key :default (:parameters effect-def)))

(defn zone-effect?
  "Is effect-def, a registered effect or a descriptor (registries, without
   its functions), of :category :zone, a zone-stage effect's (vibe Phase 8)?
   Read from data, so a bank item or a descriptor answers too."
  [effect-def]
  (let [c (:category effect-def)]
    (or (= :zone c) (and (set? c) (contains? c :zone)))))

(defn automatable-params
  "[{:key :label}] of the parameters of effect-def (a registered effect or
   its descriptor) that automation can drive (animation.param-curves/
   param-specs), in its parameters' order: what its Automate menu offers;
   [] for a zone-effect?."
  [effect-def]
  (let [specs (if (zone-effect? effect-def) {} (curves/param-specs effect-def))]
    (into []
          (keep (fn [{:keys [key label]}]
                  (when (contains? specs key) {:key key :label label})))
          (:parameters effect-def))))

(defn register-effect!
  "Register an effect definition in the global registry, with its
   default-params, the specs automation can drive (number-specs) and the
   keys of its :modulatable? false parameters cached in its metadata
   (get-default-params, number-specs, resolve-effect-params), which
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
   - :scope: where the effect banks offer it, a set of :item and :global
     (absent means both); a zone-stage effect is :global (vibe Phase 8)
   - :run-zones (fn [frames params ctx] {:frames :step :f}): a zone-stage
     effect that moves a cue's frames between places (routing.zone-remap,
     zones plan Z5), run by the render's zone stage; its :apply-transducer is
     identity. :frames, the frames after it; :step, the step it is at (nil:
     none to report); :f its key fn (nil: no key changed)
   - :reach (fn [state params] refs): a zone-stage effect's, every ref it can
     send pictures to over the rig in state, whatever its style or step now
     (the vibes' audience rule, vibes.library/audience-cue?)"
  [effect-def]
  {:pre [(keyword? (:id effect-def))
         (string? (:name effect-def))
         (valid-category? (:category effect-def))
         (contains? timing-modes (:timing effect-def))
         (vector? (:parameters effect-def))
         (fn? (:apply-transducer effect-def))]}
  (swap! !effect-registry assoc (:id effect-def)
         (vary-meta effect-def assoc
                    ::defaults (default-params effect-def)
                    ::number-specs (if (zone-effect? effect-def) {} (curves/param-specs effect-def))
                    ::fixed-keys (into [] (comp (filter #(false? (:modulatable? %))) (map :key)) (:parameters effect-def))))
  effect-def)

(defn get-effect
  "The registered effect effect-id, nil for one not registered."
  [effect-id]
  (get @!effect-registry effect-id))

(defn list-effects
  []
  (vals @!effect-registry))

(defn get-default-params
  "A registered effect's default-params, as cached when it was registered;
   nil for an id not registered."
  [effect-id]
  (::defaults (meta (get-effect effect-id))))

(defn number-specs
  "A registered effect's {key spec} that automation can drive, as cached
   when it was registered (animation.param-curves/param-specs, {} for a
   zone-effect?); nil for an id not registered."
  [effect-id]
  (::number-specs (meta (get-effect effect-id))))

(defn merge-with-defaults
  "Merge provided params with defaults for an effect."
  [effect-id params]
  (merge (get-default-params effect-id) params))

(defn- in-declared-ranges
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

(defn- automated
  [user-params instance effect-def timing-ctx]
  (let [env (:automation instance)
        own (when env (:clip-own-beats timing-ctx))
        track (when-let [pa (:param-automation timing-ctx)] (get pa (:id instance)))]
    (if (and (nil? own) (nil? track))
      user-params
      (let [specs (::number-specs (meta effect-def))
            off (:automation-off instance)
            touch (when-let [at (:automation-touch timing-ctx)] (get at (:id instance)))
            drive (fn [ps k v]
                    (if-let [spec (when-not (or (contains? off k) (contains? touch k)) (get specs k))]
                      (assoc ps k (curves/scaled v spec))
                      ps))
            ps (if (some? own)
                 (reduce-kv (fn [ps k pts]
                              (if (pos? (count pts)) (drive ps k (curves/value-at pts (double own))) ps))
                            user-params env)
                 user-params)]
        (if track (reduce-kv drive ps track) ps)))))

(defn- extract-keyframe-param-keys
  [keyframe-mod]
  (let [keyframes (get keyframe-mod :keyframes [])]
    (into #{} (mapcat (comp keys :params) keyframes))))

(defn- first-of
  [keyframes k pred]
  (some (fn [kf]
          (let [v (get-in kf [:params k])]
            (when (and (some? v) (pred v)) [v])))
        keyframes))

(defn- numeric-param?
  [spec]
  (contains? #{:float :int} (:type spec)))

(defn- as-the-editor-shows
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
  (map identity))

(defn- instance-key [effect-instance]
  (or (:id effect-instance) (:effect-id effect-instance)))

(defn effect-error-key
  "The output-errors key an effect instance's failure is reported under:
   [:effect its instance id], else [:effect its effect id]."
  [effect-instance]
  [:effect (instance-key effect-instance)])

(defn- param-error-key [effect-instance]
  [:effect-params (instance-key effect-instance)])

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
  [effect-instance effect-def]
  (if-let [k (nan-param effect-instance)]
    (output-errors/report! (param-error-key effect-instance) (nan-message effect-def k))
    (when (output-errors/failing?)
      (output-errors/ok! (param-error-key effect-instance)))))

(defn- timing-of
  [ctx]
  (if (contains? ctx :timing-ctx) (:timing-ctx ctx) ctx))

(defn- mod-context
  [ctx time-ms bpm]
  (if-let [shared (:mod-ctx ctx)]
    @shared
    (mod/make-context (merge {:time-ms time-ms :bpm bpm} (timing-of ctx)))))

(defn- base-context
  [ctx time-ms bpm point-count]
  (if-let [shared (:base-ctx ctx)]
    @shared
    (mod/make-base-context (merge {:time-ms time-ms :bpm bpm :point-count point-count} (timing-of ctx)))))

(defn- frame-context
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

   A clip effect's envelope (its :automation, C-4 of docs/RECORDED_SHOWS.md)
   read at the timing context's :clip-own-beats, and a track or folder
   effect's curves at :param-automation {instance-id {key v}}, set the
   parameters they drive, over its params, modulators and keyframes; a key
   in its :automation-off, or touched while a recording records it
   (:automation-touch {instance-id #{key}}, C-4.6), keeps its own. Without
   either the params are passed on as they are.

   What a modulator or a keyframe animation gives a parameter stays inside
   the :min and :max the effect declares for it (in-declared-ranges). A
   parameter that is NaN is reported (report-nan-param!). One whose params
   can't be read (a keyframe's position that isn't a number, :keyframes that
   aren't a collection) is skipped and reported as one whose transducer
   throws, so its chain's other effects still run.
   
   Returns: A transducer, or nil if effect is disabled or unknown."
  [effect-instance frame-ctx]
  (when (chains/item-enabled? effect-instance)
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
                user-params (automated user-params effect-instance effect-def (:timing-ctx frame-ctx))
                merged-params (merge-with-defaults effect-id (in-declared-ranges user-params effect-def keyframe-enabled?))]
            (xf-fn time-ms bpm merged-params
                   (cond-> frame-ctx
                     (and (:transforms-xy? effect-def) (false? (:clamp-after? effect-instance)))
                     (assoc :clamp-after? false))))
          (catch Throwable e
            (output-errors/report! (effect-error-key effect-instance) e)
            failed-to-build))))))

(defn- effect-transducers
  [chain frame-ctx]
  (into []
        (keep (fn [effect]
                (when-let [xf (make-effect-transducer effect frame-ctx)]
                  [effect xf])))
        (chains/flatten-chain (:effects chain))))

(defn- deferred-xy? [pairs]
  (some (fn [[effect _]]
          (and (false? (:clamp-after? effect)) (:transforms-xy? (get-effect (:effect-id effect)))))
        pairs))

(defn- compose-pairs [pairs clamp-final?]
  (let [xf (apply comp (map second pairs))]
    (if clamp-final? (comp xf (map t/clamp-point-xy)) xf)))

(defn- apply-pairs-one-by-one
  [frame pairs clamp-final?]
  (let [out (reduce (fn [frame [effect xf]]
                      (if (identical? xf failed-to-build)
                        frame
                        (let [k (effect-error-key effect)]
                          (try
                            (let [out (into [] xf frame)]
                              (output-errors/ok! k)
                              out)
                            (catch Throwable e
                              (output-errors/report! k e)
                              frame)))))
                    (into [] frame)
                    pairs)]
    (if clamp-final? (mapv t/clamp-point-xy out) out)))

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
           pairs (effect-transducers chain frame-ctx)
           deferred? (deferred-xy? pairs)
           defer-final! (:defer-final-xy! timing-ctx)
           clamp-final? (and deferred? (not defer-final!))]
       (when (and deferred? defer-final!) (defer-final!))
       (try
         (let [out (into [] (compose-pairs pairs clamp-final?) frame)]
           (when (output-errors/failing?)
             (doseq [[effect xf] pairs
                     :when (not (identical? xf failed-to-build))]
               (output-errors/ok! (effect-error-key effect))))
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

(deftype ConstantNumber [v ^double d]
  Fn
  IFn
  (invoke [_ _x _y _idx] v)
  (applyTo [this args] (AFn/applyToHelper this args))
  IFn$DDLD
  (invokePrim [_ _x _y _idx] d))

(defn- constant-resolver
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
      (not (mod/modulator-config? param-val))
      (constant-resolver param-val)
      
      (mod/config-requires-per-point? param-val)
      (if-let [compiled-fn (mod/compile-per-point-modulator param-val point-count)]
        compiled-fn
        (let [base-ctx (base-context ctx time-ms bpm point-count)]
          (fn [x y idx]
            (let [point-ctx (mod/with-point-context base-ctx x y idx)]
              (mod/evaluate-modulator param-val point-ctx)))))
      
      :else
      (let [resolved (mod/resolve-param param-val (mod-context ctx time-ms bpm))]
        (constant-resolver resolved)))))

(defn zone-stage-effect?
  "Is effect-def (a registered effect) a zone-stage one: it moves frames
   between places (:run-zones), and never touches a point?"
  [effect-def]
  (boolean (:run-zones effect-def)))

(defn- zone-stage?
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
   number picks its choice by index (choice-at). A parameter that says
   :modulatable? false (a Reroute's table) is the instance's own, or its
   default, as it is: no modulator and no keyframe reads it. For a
   zone-stage effect, which no transducer reads (vibe Phase 8)."
  [effect-instance timing-ctx]
  (let [effect-id (:effect-id effect-instance)
        effect-def (get-effect effect-id)
        km (:keyframe-modulator effect-instance)
        keyframes? (boolean (and km (:enabled? km)))
        user-params (if keyframes?
                      (kf/eval-keyframe km (mod-context timing-ctx (:time-ms timing-ctx) (:bpm timing-ctx)))
                      (:params effect-instance))
        fixed (::fixed-keys (meta effect-def))
        own (merge (select-keys (get-default-params effect-id) fixed) (select-keys (:params effect-instance) fixed))
        resolved (merge (resolve-params-global (merge-with-defaults effect-id (in-declared-ranges (apply dissoc user-params fixed) effect-def keyframes?))
                                               (:time-ms timing-ctx) (:bpm timing-ctx) timing-ctx)
                        own)]
    (reduce (fn [params {:keys [key type choices modulatable?]}]
              (let [v (get params key)]
                (if (and modulatable? (= :choice type) (number? v))
                  (assoc params key (choice-at choices v))
                  params)))
            resolved
            (:parameters effect-def))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
