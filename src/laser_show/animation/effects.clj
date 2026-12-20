(ns laser-show.animation.effects
  "Effects: each registered with an :apply-transducer, (fn [time-ms bpm params
   frame-ctx] xf) over [x y r g b] points; a chain composes them into one pass.
   A parameter may be a number or a modulator; a per-point effect reads it at
   a point with at, and its index from map-points, with nothing boxed."
  (:require
   [laser-show.animation.chains :as chains]
   [laser-show.animation.modulation :as mod]
   [laser-show.animation.types :as t]
   [laser-show.common.util :as u]
   [laser-show.animation.keyframes :as kf]
   [laser-show.backend.output-errors :as output-errors]
   [laser-show.animation.param-curves :as curves])
  (:import
   [clojure.lang AFn Fn IFn IFn$DDLD IFn$LOO]
   [java.util.concurrent ConcurrentHashMap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def effect-categories
  "The effect categories: :shape, :color, :intensity, :calibration
   (projector-only) and :zone (moves where cues go, not their points)."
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
   its functions), of :category :zone, a zone-stage effect's?
   Read from data, so a bank item or a descriptor answers too."
  [effect-def]
  (let [c (:category effect-def)]
    (or (= :zone c) (and (set? c) (contains? c :zone)))))

(defn automatable-params
  "[{:key :label}] of effect-def's parameters automation can drive, in order:
   its Automate menu; [] for a zone-effect?."
  [effect-def]
  (let [specs (if (zone-effect? effect-def) {} (curves/param-specs effect-def))]
    (into []
          (keep (fn [{:keys [key label]}]
                  (when (contains? specs key) {:key key :label label})))
          (:parameters effect-def))))

(defn reads-time?
  "Does effect-def's transducer read the frame's time itself, beyond its
   parameters' modulators: its :reads-time?, true when it doesn't say, as
   an add-on's may not?"
  [effect-def]
  (not (false? (:reads-time? effect-def))))

(defn register-effect!
  "Register effect-def {:id :name :category :parameters :apply-transducer}
   and optional :transforms-xy? :scope :run-zones :reach :reads-time?; its
   defaults, number specs and fixed keys cached in metadata, which = ignores."
  [effect-def]
  {:pre [(keyword? (:id effect-def))
         (string? (:name effect-def))
         (valid-category? (:category effect-def))
         (vector? (:parameters effect-def))
         (fn? (:apply-transducer effect-def))
         (or (not (contains? effect-def :reads-time?)) (boolean? (:reads-time? effect-def)))]}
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

(defn- clip-beat
  [instance timing-ctx]
  (when (:automation instance) (:clip-own-beats timing-ctx)))

(defn- track-curves
  [instance timing-ctx]
  (when-let [pa (:param-automation timing-ctx)] (get pa (:id instance))))

(defn- automating?
  [instance timing-ctx]
  (or (some? (clip-beat instance timing-ctx)) (some? (track-curves instance timing-ctx))))

(defn- automated
  [user-params instance effect-def timing-ctx]
  (let [env (:automation instance)
        own (clip-beat instance timing-ctx)
        track (track-curves instance timing-ctx)]
    (if (and (nil? own) (nil? track))
      user-params
      (let [specs (::number-specs (meta effect-def))
            off (:automation-off instance)
            touch (get (:automation-touch timing-ctx) (:id instance))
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

(def ^:private unknown-effect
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

(defn- nan-leaf-step [_ _ v]
  (if (nan-number? v) (reduced true) false))

(defn- nan-value-step [_ _ v]
  (if (or (nan-number? v) (and (map? v) (reduce-kv nan-leaf-step false v))) (reduced true) false))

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
  [effect-instance effect-def nan-key]
  (if nan-key
    (output-errors/report! (param-error-key effect-instance) (nan-message effect-def nan-key))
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

(def ^:private ^ThreadLocal last-mod-context
  (ThreadLocal.))

(defn- shared-mod-context
  [timing-ctx]
  (let [^objects held (.get last-mod-context)]
    (if (and (some? held) (identical? timing-ctx (aget held 0)))
      (aget held 1)
      (let [d (delay (mod/make-context timing-ctx))]
        (.set last-mod-context (object-array [timing-ctx d]))
        d))))

(defn- frame-context
  [point-count timing-ctx]
  {:point-count point-count
   :timing-ctx timing-ctx
   :mod-ctx (shared-mod-context timing-ctx)
   :base-ctx (delay (mod/make-base-context (merge {:point-count point-count} timing-ctx)))})

(defn clamp-after?
  "Does an XY effect bound its points at once? ctx is the frame context its
   transducer gets: false only when its instance asks to leave that to the
   chain's end (make-effect-transducer), else true."
  [ctx]
  (:clamp-after? ctx true))

(defn- keyframe-kind
  [effect-instance]
  (let [km (:keyframe-modulator effect-instance)]
    (cond
      (not (and km (:enabled? km))) :none
      (mod/keyframe-modulator-requires-per-point? effect-instance) :spatial
      :else :timed)))

(defn- instance-params
  [effect-instance effect-def frame-ctx]
  (let [timing-ctx (:timing-ctx frame-ctx)
        keyframe-mod (:keyframe-modulator effect-instance)
        kind (keyframe-kind effect-instance)
        user-params (case kind
                      :spatial (create-spatial-keyframe-params keyframe-mod effect-def)
                      :timed (kf/eval-keyframe keyframe-mod (mod-context frame-ctx (:time-ms timing-ctx) (:bpm timing-ctx)))
                      :none (:params effect-instance))
        user-params (automated user-params effect-instance effect-def timing-ctx)]
    (merge-with-defaults (:effect-id effect-instance) (in-declared-ranges user-params effect-def (not= :none kind)))))

(deftype InstanceKey [instance]
  Object
  (hashCode [_] (System/identityHashCode instance))
  (equals [_ other]
    (and (instance? InstanceKey other) (identical? instance (.-instance ^InstanceKey other)))))

(deftype Setup [effect-def nan-key timed params])

(def ^:private ^:const setup-limit
  4096)

(def ^:private ^ConcurrentHashMap setups
  (ConcurrentHashMap.))

(defn- remembered-setup
  [effect-instance effect-def]
  (let [^Setup setup (.get setups (InstanceKey. effect-instance))]
    (when (and (some? setup) (identical? effect-def (.-effect-def setup)))
      setup)))

(defn- remember-setup!
  [effect-instance effect-def nan-key params]
  (when (>= (.size setups) setup-limit)
    (.clear setups))
  (.put setups (InstanceKey. effect-instance)
        (Setup. effect-def nan-key (= :timed (keyframe-kind effect-instance)) params)))

(defn made-each-tick
  "effect-instance marked as made afresh each tick (its params a value of
   that tick), so the setup cache, which remembers an instance by identity,
   sets it up every time without remembering it."
  [effect-instance]
  (vary-meta effect-instance assoc ::made-each-tick true))

(defn- setup-params
  [effect-instance effect-def frame-ctx]
  (let [uncached? (or (automating? effect-instance (:timing-ctx frame-ctx))
                      (::made-each-tick (meta effect-instance)))
        ^Setup setup (when-not uncached? (remembered-setup effect-instance effect-def))
        nan-key (if setup (.-nan-key setup) (nan-param effect-instance))]
    (report-nan-param! effect-instance effect-def nan-key)
    (if (and setup (not (.-timed setup)))
      (.-params setup)
      (let [params (instance-params effect-instance effect-def frame-ctx)]
        (when-not (or uncached? setup)
          (remember-setup! effect-instance effect-def nan-key params))
        params))))

(defn make-effect-transducer
  "effect-instance's transducer in frame-ctx, nil when disabled; a throw, a
   NaN param (each call) and an unknown id (played dark) reported. Params set
   up once per identical? instance and def, unless automated or time-keyed."
  [effect-instance frame-ctx]
  (when (chains/item-enabled? effect-instance)
    (let [effect-id (:effect-id effect-instance)]
      (if-let [effect-def (get-effect effect-id)]
        (try
          (let [xf-fn (:apply-transducer effect-def)
                {:keys [time-ms bpm]} (:timing-ctx frame-ctx)]
            (xf-fn time-ms bpm (setup-params effect-instance effect-def frame-ctx)
                   (cond-> frame-ctx
                     (and (:transforms-xy? effect-def) (false? (:clamp-after? effect-instance)))
                     (assoc :clamp-after? false))))
          (catch Throwable e
            (output-errors/report! (effect-error-key effect-instance) e)
            failed-to-build))
        (do (output-errors/report! (effect-error-key effect-instance) (str "Unknown effect " (pr-str effect-id)))
            unknown-effect)))))

(defn- effect-transducers
  [chain frame-ctx]
  (into []
        (keep (fn [effect]
                (when-let [xf (make-effect-transducer effect frame-ctx)]
                  [effect xf])))
        (chains/flatten-chain (:effects chain))))

(defn- unknown-step [_ [_ xf]]
  (if (identical? unknown-effect xf) (reduced true) false))

(defn- unknown-in? [pairs]
  (reduce unknown-step false pairs))

(defn unknown-effect-ids
  "The ids of every effect instance in chains, at any depth, enabled or
   not, that no registered effect has: #{:acme/mask}. For Open's notice."
  [chains]
  (into #{}
        (comp (filter map?)
              (keep :effect-id)
              (filter keyword?)
              (remove get-effect))
        (tree-seq coll? seq chains)))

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
  "frame through chain's effects at timing-ctx, in one pass; when it throws,
   one at a time, skipping each that throws. [] (dark) when one is unknown.
   A standalone chain clamps deferred XY; a staged cue passes :defer-final-xy!."
  ([frame chain]
   (apply-effect-chain frame chain nil))
  ([frame chain timing-ctx]
   (if (or (nil? chain) (empty? (:effects chain)))
     frame
     (let [frame-ctx (frame-context (count frame) timing-ctx)
           pairs (effect-transducers chain frame-ctx)]
       (if (unknown-in? pairs)
         []
         (let [deferred? (deferred-xy? pairs)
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
               (apply-pairs-one-by-one frame pairs clamp-final?)))))))))

(defn resolve-params-global
  "raw-params resolved once, not per point, at time-ms and bpm in a frame
   context or a timing context; a context is made only for a modulator."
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

(defn constant-zero?
  "Is resolver r (make-param-resolver) a number's that is 0 at every point:
   a static 0, or a global modulator at 0 this frame?"
  [r]
  (and (instance? ConstantNumber r) (zero? (.-d ^ConstantNumber r))))

(defmacro at
  "The value resolver r gives at a point as a primitive double, unboxed for
   a number's or a compiled modulator's; (at r pt idx) reads x and y only
   when r needs them, (at r x y idx) takes them as doubles."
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
  "map-indexed for a point effect's (f idx pt), passing the index unboxed
   when f takes a primitive long; each use counts from 0."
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
  "(fn [x y idx] value) for param-key of params at time-ms and bpm in ctx: a
   constant for a number or a global modulator, a compiled fn for a per-point
   one; the first and last are IFn$DDLD, which at calls unboxed."
  [param-key params time-ms bpm ctx]
  (let [raw (get params param-key)
        param-val (if (and (mod/modulator-config? raw) (mod/knobbed? raw))
                    (mod/with-knobs raw (mod-context ctx time-ms bpm))
                    raw)
        point-count (:point-count ctx)]
    (cond
      (not (mod/modulator-config? param-val))
      (constant-resolver param-val)
      
      (mod/config-requires-per-point? param-val)
      (if-let [compiled-fn (mod/compile-per-point-modulator
                            param-val point-count
                            (when (mod/reads-time-per-point? param-val) (base-context ctx time-ms bpm point-count)))]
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
   runs those, so the point chain gains no identity stage,
   and a replayed look (timeline.replay) never holds one."
  [items]
  (into []
        (keep (fn [item]
                (cond
                  (chains/group? item) (update item :items point-effects)
                  (zone-stage? item) nil
                  :else item)))
        items))

(defn resolve-effect-params
  "An effect instance's parameters at timing-ctx as its transducer gets them,
   resolved once, each in its declared range; a :modulatable? false one is
   its own. For zone-stage effects."
  [effect-instance timing-ctx]
  (let [effect-id (:effect-id effect-instance)
        effect-def (get-effect effect-id)
        km (:keyframe-modulator effect-instance)
        keyframes? (boolean (and km (:enabled? km)))
        user-params (if keyframes?
                      (kf/eval-keyframe km (mod-context timing-ctx (:time-ms timing-ctx) (:bpm timing-ctx)))
                      (:params effect-instance))
        fixed (::fixed-keys (meta effect-def))
        own (merge (select-keys (get-default-params effect-id) fixed) (select-keys (:params effect-instance) fixed))]
    (merge (resolve-params-global (merge-with-defaults effect-id (in-declared-ranges (apply dissoc user-params fixed) effect-def keyframes?))
                                  (:time-ms timing-ctx) (:bpm timing-ctx) timing-ctx)
           own)))
