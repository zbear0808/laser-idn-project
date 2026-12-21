(ns laser-show.animation.effects
  "Effects: each registered with a :point-kernel or :frame-op factory, called
   once a frame; a PointKernel changes one point in place in a double array, a
   frame-op the whole frame. A run of kernels is one pass: on a Frame, scratch
   until a point changes, then one copy each kernel sweeps; on a vector,
   scratch a point. A kernel reads a param at a point with at, unboxed."
  (:require
   [laser-show.animation.chains :as chains]
   [laser-show.animation.frame :as frame]
   [laser-show.animation.kernel :as k]
   [laser-show.animation.modulation :as mod]
   [laser-show.animation.types :as t]
   [laser-show.common.util :as u]
   [laser-show.animation.keyframes :as kf]
   [laser-show.backend.output-errors :as output-errors]
   [laser-show.animation.param-curves :as curves])
  (:import
   [clojure.lang AFn Fn IFn IFn$DDLD Indexed ITransientCollection PersistentVector]
   [java.util.concurrent ConcurrentHashMap]
   [java.util.function Supplier]
   [laser_show.animation.frame Frame]
   [laser_show.animation.kernel PointKernel]))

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
  "Does effect-def's factory read the frame's time itself, beyond its
   parameters' modulators: its :reads-time?, true when it doesn't say, as
   an add-on's may not?"
  [effect-def]
  (not (false? (:reads-time? effect-def))))

(def ^:private touch-kinds
  #{:xy :rgb :all :rgb-write})

(defn register-effect!
  "Register effect-def {:id :name :category :parameters} with one factory,
   :point-kernel or :frame-op (which may give a kernel too); :touches :xy :rgb
   :all, or :rgb-write: reads r g b by dark? only, then throws or sets all 3."
  [effect-def]
  {:pre [(keyword? (:id effect-def))
         (string? (:name effect-def))
         (valid-category? (:category effect-def))
         (vector? (:parameters effect-def))
         (not= (fn? (:point-kernel effect-def)) (fn? (:frame-op effect-def)))
         (if (fn? (:point-kernel effect-def))
           (contains? touch-kinds (:touches effect-def))
           (or (not (contains? effect-def :touches)) (contains? touch-kinds (:touches effect-def))))
         (or (not (contains? effect-def :reads-time?)) (boolean? (:reads-time? effect-def)))]}
  (swap! !effect-registry assoc (:id effect-def)
         (vary-meta effect-def assoc
                    ::defaults (default-params effect-def)
                    ::touches (:touches effect-def :all)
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
  (Object.))

(def ^:private unknown-effect
  (Object.))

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
   factory gets: false only when its instance asks to leave that to the
   chain's end (make-effect-stage), else true."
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

(defn- stage-of
  [effect-def made]
  (cond
    (nil? made) nil
    (instance? PointKernel made) {:kernel made :touches (::touches (meta effect-def))}
    (and (:frame-op effect-def) (fn? made)) {:op made}
    :else (throw (ex-info (str (:name effect-def) ": its factory made neither nil nor a stage")
                          {:effect-id (:id effect-def) :made (class made)}))))

(defn make-effect-stage
  "effect-instance's stage: {:kernel :touches}, {:op} or nil (off, idle), made
   each call and never cached, so a kernel holding scratch is fresh; a bad
   return, a throw, a NaN param or an unknown id (dark) reported. Params cached."
  [effect-instance frame-ctx]
  (when (chains/item-enabled? effect-instance)
    (let [effect-id (:effect-id effect-instance)]
      (if-let [effect-def (get-effect effect-id)]
        (try
          (let [factory (if-let [k (:point-kernel effect-def)] k (:frame-op effect-def))
                {:keys [time-ms bpm]} (:timing-ctx frame-ctx)]
            (stage-of effect-def
                      (factory time-ms bpm (setup-params effect-instance effect-def frame-ctx)
                               (cond-> frame-ctx
                                 (and (:transforms-xy? effect-def) (false? (:clamp-after? effect-instance)))
                                 (assoc :clamp-after? false)))))
          (catch Throwable e
            (output-errors/report! (effect-error-key effect-instance) e)
            failed-to-build))
        (do (output-errors/report! (effect-error-key effect-instance) (str "Unknown effect " (pr-str effect-id)))
            unknown-effect)))))

(defn- effect-stages
  [instances frame-ctx]
  (mapv (fn [effect] [effect (make-effect-stage effect frame-ctx)]) instances))

(defn- unknown-step [_ [_ stage]]
  (if (identical? unknown-effect stage) (reduced true) false))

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

(def clamp-xy-kernel
  "A PointKernel bounding x and y as t/clamp-point-xy does: a finite
   coordinate clamped to -1..1, one that isn't left as it is."
  (reify PointKernel
    (run [_ a base _]
      (k/set-xy! a base (aget a base) (aget a (inc base)) true))))

(def clamp-rgb-kernel
  "A PointKernel clamping r, g and b to 0..1 (t/clamp-unit), NaN and -0.0
   left as they are."
  (reify PointKernel
    (run [_ a base _]
      (k/set-rgb! a base (aget a (+ base 2)) (aget a (+ base 3)) (aget a (+ base 4))))))

(def ^:private ^:const touch-xy 1)
(def ^:private ^:const touch-rgb 2)

(defn- writes
  ^long [touches]
  (case touches :xy touch-xy (:rgb :rgb-write) touch-rgb 3))

(defn- reads
  ^long [touches]
  (case touches :xy touch-xy :rgb touch-rgb :rgb-write 0 3))

(defn- covers
  ^long [touches]
  (if (= :rgb-write touches) touch-rgb 0))

(defn- plan
  ^long [^long write ^long strict]
  (bit-or write (bit-shift-left strict 2)))

(defn- run-plan
  ^long [stages ^long from ^long to]
  (loop [i from write 0 strict 0 covered 0]
    (if (< i to)
      (let [t (:touches (nth stages i))]
        (recur (inc i)
               (bit-or write (writes t))
               (bit-or strict (bit-and (reads t) (bit-not covered)))
               (bit-or covered (covers t))))
      (plan write strict))))

(defn- value-at
  [pt ^long i]
  (try
    (cond
      (instance? Indexed pt) (.nth ^Indexed pt (int i) nil)
      (instance? IFn pt) (.invoke ^IFn pt i)
      :else (nth pt i nil))
    (catch Exception _ nil)))

(defn- strict
  ^double [pt ^long i]
  (if (instance? Indexed pt)
    (double (.nth ^Indexed pt (int i)))
    (double (.invoke ^IFn pt i))))

(defn- lenient
  ^double [pt ^long i]
  (let [v (value-at pt i)]
    (if (instance? Number v) (.doubleValue ^Number v) (Double/longBitsToDouble k/no-number-bits))))

(defn- read-point!
  [pt ^doubles a ^long plan]
  (let [strict-bits (bit-shift-right plan 2)]
    (if (zero? (bit-and strict-bits touch-xy))
      (do (aset a 0 (lenient pt 0)) (aset a 1 (lenient pt 1)))
      (do (aset a 0 (strict pt 0)) (aset a 1 (strict pt 1))))
    (cond
      (not (zero? (bit-and strict-bits touch-rgb)))
      (do (aset a 2 (strict pt 2)) (aset a 3 (strict pt 3)) (aset a 4 (strict pt 4)))
      (not (zero? (bit-and plan touch-rgb)))
      (do (aset a 2 (lenient pt 2)) (aset a 3 (lenient pt 3)) (aset a 4 (lenient pt 4)))
      :else
      (do (aset a 2 0.0) (aset a 3 0.0) (aset a 4 0.0)))
    nil))

(defn- box
  [^double v]
  (if (or (== v 1.0) (== 0 (Double/doubleToRawLongBits v))) (t/unit-box v) v))

(defn- same-bits?
  [^doubles a ^doubles in ^long i]
  (== (Double/doubleToRawLongBits (aget a i)) (Double/doubleToRawLongBits (aget in i))))

(defn- channel-out
  [pt ^doubles a ^doubles in ^long i]
  (if (same-bits? a in i) (value-at pt i) (box (aget a i))))

(defn- written
  [pt ^doubles a ^doubles in ^long touch]
  (let [xy? (not (zero? (bit-and touch touch-xy)))
        rgb? (not (zero? (bit-and touch touch-rgb)))]
    (if (and (or (not xy?) (and (same-bits? a in 0) (same-bits? a in 1)))
             (or (not rgb?) (and (same-bits? a in 2) (same-bits? a in 3) (same-bits? a in 4))))
      pt
      [(if xy? (channel-out pt a in 0) (value-at pt 0))
       (if xy? (channel-out pt a in 1) (value-at pt 1))
       (if rgb? (channel-out pt a in 2) (value-at pt 2))
       (if rgb? (channel-out pt a in 3) (value-at pt 3))
       (if rgb? (channel-out pt a in 4) (value-at pt 4))])))

(defn- changed-from
  [frame ^long i q]
  (let [^ITransientCollection out (reduce conj! (transient []) (subvec frame 0 i))]
    (.conj out q)))

(defn- odd-read
  ^double [v strict]
  (if (zero? (long strict))
    (if (instance? Number v) (.doubleValue ^Number v) (Double/longBitsToDouble k/no-number-bits))
    (.doubleValue ^Number v)))

(defmacro ^:private read-channel
  [arr i strict]
  `(let [v# (aget ~arr ~i)]
     (if (instance? Double v#) (.doubleValue ^Double v#) (odd-read v# ~strict))))

(defmacro ^:private same?
  [a i v]
  `(== (Double/doubleToRawLongBits (aget ~a ~i)) (Double/doubleToRawLongBits ~v)))

(defmacro ^:private boxed
  [v]
  `(let [v# ~v]
     (if (or (== v# 1.0) (== 0 (Double/doubleToRawLongBits v#))) (t/unit-box v#) (Double/valueOf v#))))

(defmacro ^:private out-channel
  [arr a i v write]
  `(if (or (zero? ~write) (same? ~a ~i ~v)) (aget ~arr ~i) (boxed (aget ~a ~i))))

(defmacro ^:private run-all!
  [kernels m a i]
  `(loop [k# 0]
     (when (< k# ~m)
       (.run ^PointKernel (aget ~kernels k#) ~a 0 ~i)
       (recur (unchecked-inc k#)))))

(defmacro ^:private run-hoisted!
  [k0 k1 k2 kernels m a i]
  `(do (.run ~k0 ~a 0 ~i)
       (when (> ~m 1)
         (.run ~k1 ~a 0 ~i)
         (when (> ~m 2)
           (.run ~k2 ~a 0 ~i)
           (when (> ~m 3)
             (loop [k# 3]
               (when (< k# ~m)
                 (.run ^PointKernel (aget ~kernels k#) ~a 0 ~i)
                 (recur (unchecked-inc k#)))))))))

(defn- other-point
  [pt ^objects kernels plan i]
  (let [m (alength kernels) i (long i) a (double-array 5) in (double-array 5)]
    (read-point! pt a (long plan))
    (System/arraycopy a 0 in 0 5)
    (run-all! kernels m a i)
    (written pt a in (long plan))))

(definterface ^:private Run
  (start [frame ^"[Ljava.lang.Object;" kernels ^long plan])
  (finish [])
  (^boolean idle []))

(deftype KernelRun [^:unsynchronized-mutable frame
                    ^:unsynchronized-mutable ^"[Ljava.lang.Object;" kernels
                    ^:unsynchronized-mutable ^PointKernel k0
                    ^:unsynchronized-mutable ^PointKernel k1
                    ^:unsynchronized-mutable ^PointKernel k2
                    ^:unsynchronized-mutable ^long m
                    ^:unsynchronized-mutable ^long plan
                    ^:unsynchronized-mutable ^long wxy
                    ^:unsynchronized-mutable ^long wrgb
                    ^:unsynchronized-mutable ^long sxy
                    ^:unsynchronized-mutable ^long srgb
                    ^:unsynchronized-mutable ^long rgb-read
                    ^:unsynchronized-mutable ^long i
                    ^:unsynchronized-mutable busy
                    ^"[D" a]
  Run
  (start [this f ks p]
    (set! frame f)
    (set! kernels ks)
    (set! m (long (alength ks)))
    (set! k0 (aget ks 0))
    (set! k1 (when (> m 1) (aget ks 1)))
    (set! k2 (when (> m 2) (aget ks 2)))
    (set! plan p)
    (set! wxy (bit-and p touch-xy))
    (set! wrgb (bit-and p touch-rgb))
    (set! sxy (bit-and (bit-shift-right p 2) touch-xy))
    (set! srgb (bit-and (bit-shift-right p 2) touch-rgb))
    (set! rgb-read (bit-or wrgb srgb))
    (set! i 0)
    (set! busy true)
    this)
  (idle [_]
    (nil? busy))
  (finish [this]
    (set! frame nil)
    (set! kernels nil)
    (set! k0 nil)
    (set! k1 nil)
    (set! k2 nil)
    (set! busy nil)
    this)
  IFn
  (invoke [_ out pt]
    (let [idx i
          q (if (and (instance? PersistentVector pt) (== 5 (.count ^PersistentVector pt)))
              (let [^objects p (.arrayFor ^PersistentVector pt 0)
                    x (read-channel p 0 sxy)
                    y (read-channel p 1 sxy)
                    rgb? (zero? rgb-read)
                    r (if rgb? 0.0 (read-channel p 2 srgb))
                    g (if rgb? 0.0 (read-channel p 3 srgb))
                    b (if rgb? 0.0 (read-channel p 4 srgb))]
                (aset a 0 x) (aset a 1 y) (aset a 2 r) (aset a 3 g) (aset a 4 b)
                (run-hoisted! k0 k1 k2 kernels m a idx)
                (if (and (or (zero? wxy) (and (same? a 0 x) (same? a 1 y)))
                         (or (zero? wrgb) (and (same? a 2 r) (same? a 3 g) (same? a 4 b))))
                  pt
                  [(out-channel p a 0 x wxy) (out-channel p a 1 y wxy)
                   (out-channel p a 2 r wrgb) (out-channel p a 3 g wrgb) (out-channel p a 4 b wrgb)]))
              (other-point pt kernels plan idx))]
      (set! i (unchecked-inc idx))
      (if (nil? out)
        (if (identical? q pt) nil (changed-from frame idx q))
        (.conj ^ITransientCollection out q))))
  (applyTo [this args]
    (AFn/applyToHelper this args)))

(def ^:private ^ThreadLocal runs
  (ThreadLocal/withInitial
   (reify Supplier
     (get [_] (KernelRun. nil nil nil nil nil 0 0 0 0 0 0 0 0 nil (double-array 5))))))

(defn- run-kernels
  [frame ^objects kernels ^long plan]
  (let [^KernelRun held (.get runs)
        ^KernelRun run (if (.idle held) held (KernelRun. nil nil nil nil nil 0 0 0 0 0 0 0 0 nil (double-array 5)))]
    (try
      (.start run frame kernels plan)
      (let [out (reduce run nil frame)]
        (if (nil? out) frame (persistent! out)))
      (finally (.finish run)))))

(defn- same-point?
  [^doubles s ^doubles in ^long base]
  (and (== (Double/doubleToRawLongBits (aget s 0)) (Double/doubleToRawLongBits (aget in base)))
       (== (Double/doubleToRawLongBits (aget s 1)) (Double/doubleToRawLongBits (aget in (+ base 1))))
       (== (Double/doubleToRawLongBits (aget s 2)) (Double/doubleToRawLongBits (aget in (+ base 2))))
       (== (Double/doubleToRawLongBits (aget s 3)) (Double/doubleToRawLongBits (aget in (+ base 3))))
       (== (Double/doubleToRawLongBits (aget s 4)) (Double/doubleToRawLongBits (aget in (+ base 4))))))

(defn- sweep!
  [^doubles a ^long from ^long n ^PointKernel kernel]
  (loop [i from base (* 5 from)]
    (when (< i n)
      (.run kernel a base i)
      (recur (inc i) (+ base 5)))))

(defn- keep-unwritten!
  [^doubles a ^doubles in ^long from ^long write]
  (loop [base (* 5 from)]
    (when (< base (alength a))
      (when (zero? (bit-and write touch-xy))
        (aset a base (aget in base))
        (aset a (+ base 1) (aget in (+ base 1))))
      (when (zero? (bit-and write touch-rgb))
        (aset a (+ base 2) (aget in (+ base 2)))
        (aset a (+ base 3) (aget in (+ base 3)))
        (aset a (+ base 4) (aget in (+ base 4))))
      (recur (+ base 5)))))

(defn- zero-rgb!
  [^doubles a ^long from ^long n]
  (loop [base (* 5 from)]
    (when (< base (* 5 n))
      (aset a (+ base 2) 0.0)
      (aset a (+ base 3) 0.0)
      (aset a (+ base 4) 0.0)
      (recur (+ base 5)))))

(defn- run-frame-kernels
  [^Frame f ^objects kernels ^long plan]
  (let [n (.-n f)
        ^doubles in (.-a f)
        m (alength kernels)
        s (double-array 5)
        wxy (bit-and plan touch-xy)
        wrgb (bit-and plan touch-rgb)
        rgb-read (bit-or wrgb (bit-and (bit-shift-right plan 2) touch-rgb))]
    (loop [i 0]
      (if (< i n)
        (let [base (* 5 i)]
          (System/arraycopy in base s 0 5)
          (when (zero? rgb-read) (zero-rgb! s 0 1))
          (dotimes [k m]
            (.run ^PointKernel (aget kernels k) s 0 i))
          (when (zero? wxy) (aset s 0 (aget in base)) (aset s 1 (aget in (+ base 1))))
          (when (zero? wrgb) (System/arraycopy in (+ base 2) s 2 3))
          (if (same-point? s in base)
            (recur (inc i))
            (let [len (* 5 n)
                  a (double-array len)]
              (System/arraycopy in 0 a 0 len)
              (System/arraycopy s 0 a base 5)
              (when (zero? rgb-read) (zero-rgb! a (inc i) n))
              (dotimes [k m]
                (sweep! a (inc i) n (aget kernels k)))
              (keep-unwritten! a in (inc i) (bit-or wxy wrgb))
              (frame/of-doubles a n))))
        f))))

(defn run-kernel
  "frame through one PointKernel touching touches (:xy :rgb :all); frame
   itself when no point changed. For a frame-op's kernel half."
  [frame kernel touches]
  (let [p (plan (writes touches) (reads touches))]
    (if (instance? Frame frame)
      (run-frame-kernels frame (object-array [kernel]) p)
      (run-kernels frame (object-array [kernel]) p))))

(defn- as-frame [f]
  (if (or (instance? Frame f) (vector? f)) f (vec f)))

(defn- run-end
  ^long [stages ^long from]
  (let [n (count stages)]
    (loop [j from]
      (if (and (< j n) (:kernel (nth stages j))) (recur (inc j)) j))))

(defn- run-of
  ^objects [stages ^long from ^long to]
  (let [ks (object-array (- to from))]
    (dotimes [k (- to from)]
      (aset ks k (:kernel (nth stages (+ from k)))))
    ks))

(defn- run-stages
  [frame stages]
  (let [n (count stages)]
    (loop [frame frame i 0]
      (if (< i n)
        (if-let [op (:op (nth stages i))]
          (recur (as-frame (op frame)) (inc i))
          (let [j (run-end stages i)]
            (recur (if (instance? Frame frame)
                     (run-frame-kernels frame (run-of stages i j) (run-plan stages i j))
                     (run-kernels frame (run-of stages i j) (run-plan stages i j)))
                   j)))
        frame))))

(def ^:private final-clamp
  {:kernel clamp-xy-kernel :touches :xy})

(defn- chain-stages
  [pairs clamp-final?]
  (let [stages (reduce (fn [acc pair]
                         (let [stage (nth pair 1)]
                           (if (or (nil? stage) (identical? stage failed-to-build)) acc (conj! acc stage))))
                       (transient [])
                       pairs)]
    (persistent! (cond-> stages clamp-final? (conj! final-clamp)))))

(defn- apply-pairs-one-by-one
  [frame pairs clamp-final?]
  (let [out (reduce (fn [frame [effect stage]]
                      (if (identical? stage failed-to-build)
                        frame
                        (let [k (effect-error-key effect)]
                          (try
                            (let [out (if stage (run-stages frame [stage]) frame)]
                              (output-errors/ok! k)
                              out)
                            (catch Throwable e
                              (output-errors/report! k e)
                              frame)))))
                    frame
                    pairs)]
    (if clamp-final? (run-stages out [final-clamp]) out)))

(defn- built-step [_ [_ stage]]
  (if (identical? failed-to-build stage) (reduced false) true))

(defn- run-chain
  [frame chain timing-ctx ^objects facts]
  (if (or (nil? chain) (empty? (:effects chain)))
    (do (when facts (aset facts 0 true))
        frame)
    (let [frame (as-frame frame)
          frame-ctx (frame-context (frame/n frame) timing-ctx)
          instances (chains/flatten-chain (:effects chain))
          pairs (effect-stages instances frame-ctx)]
      (when facts (aset facts 2 instances))
      (if (unknown-in? pairs)
        []
        (let [deferred? (deferred-xy? pairs)
              defer-final! (:defer-final-xy! timing-ctx)
              clamp-final? (and deferred? (not defer-final!))]
          (when (and deferred? defer-final!)
            (defer-final!)
            (when facts (aset facts 1 true)))
          (try
            (let [out (run-stages frame (chain-stages pairs clamp-final?))]
              (when (output-errors/failing?)
                (doseq [[effect stage] pairs
                        :when (not (identical? stage failed-to-build))]
                  (output-errors/ok! (effect-error-key effect))))
              (when facts (aset facts 0 (reduce built-step true pairs)))
              out)
            (catch Throwable _
              (apply-pairs-one-by-one frame pairs clamp-final?))))))))

(defn apply-effect-chain
  "frame, never written, through chain at timing-ctx, a pass a run of kernels,
   or on a throw one by one, skipping each that throws; [] when one is unknown,
   frame when nothing changed, a Frame for a Frame. Deferred XY: :defer-final-xy!."
  ([frame chain]
   (apply-effect-chain frame chain nil))
  ([frame chain timing-ctx]
   (run-chain frame chain timing-ctx nil)))

(defn chain-run
  "apply-effect-chain's run and how it went: {:out :clean? (none unknown, failed
   to build or threw) :deferred? (it called :defer-final-xy!) :instances (the
   enabled ones it ran, for replay-reports!)}."
  [frame chain timing-ctx]
  (let [facts (object-array [false false []])
        out (run-chain frame chain timing-ctx facts)]
    {:out out :clean? (aget facts 0) :deferred? (aget facts 1) :instances (aget facts 2)}))

(defn- nan-key-of
  [effect-instance effect-def]
  (if-let [^Setup setup (remembered-setup effect-instance effect-def)]
    (.-nan-key setup)
    (nan-param effect-instance)))

(defn replay-reports!
  "The reports a clean chain-run made, made again for a run it stands in
   for: each instance's NaN parameter reported, or its report cleared, and
   each instance's failure cleared."
  [run]
  (let [instances (:instances run)]
    (run! (fn [effect]
            (let [effect-def (get-effect (:effect-id effect))]
              (report-nan-param! effect effect-def (nan-key-of effect effect-def))))
          instances)
    (when (output-errors/failing?)
      (run! #(output-errors/ok! (effect-error-key %)) instances))))

(defn- modulated-param? [_ _ v]
  (if (mod/modulator-config? v) (reduced true) false))

(defn- static-instance?
  [effect-instance timing-ctx]
  (let [effect-def (get-effect (:effect-id effect-instance))
        params (:params effect-instance)]
    (and (some? effect-def)
         (not (reads-time? effect-def))
         (= :none (keyframe-kind effect-instance))
         (not (and (map? params) (reduce-kv modulated-param? false params)))
         (not (automating? effect-instance timing-ctx))
         (not (::made-each-tick (meta effect-instance))))))

(defn static-chain?
  "Do effects (a chain's items) at timing-ctx draw what their input decides: each
   enabled one (flatten-chain) registered, not reads-time?, no keyframes on, no
   param a modulator (off too), not automating? at timing-ctx, not made-each-tick?"
  [effects timing-ctx]
  (every? #(static-instance? % timing-ctx) (chains/flatten-chain effects)))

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

(defn constant-one?
  "Is resolver r (make-param-resolver) a number's that is 1 at every point:
   a static 1, or a global modulator at 1 this frame?"
  [r]
  (and (instance? ConstantNumber r) (== 1.0 (.-d ^ConstantNumber r))))

(defn xy-at-rest
  "The stage of an XY effect at a value that moves no point: the clamp it
   would apply (clamp-xy-kernel), or nil when it leaves that to the chain."
  [clamp?]
  (when clamp? clamp-xy-kernel))

(defmacro at
  "The value resolver r gives at the point x y (doubles) of index idx as a
   primitive double, unboxed for a number's or a compiled modulator's; x and
   y are read only when r needs them (kernel/number-read, value-read)."
  [r x y idx]
  (let [rs (gensym "r") is (gensym "idx")]
    `(let [~rs ~r ~is (long ~idx)]
       (if (instance? ConstantNumber ~rs)
         (.-d ~(with-meta rs {:tag `ConstantNumber}))
         (if (instance? IFn$DDLD ~rs)
           (.invokePrim ~(with-meta rs {:tag `IFn$DDLD}) (k/number-read ~x) (k/number-read ~y) ~is)
           (double (~rs (k/value-read ~x) (k/value-read ~y) ~is)))))))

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
  "An effect instance's parameters at timing-ctx as its factory gets them,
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
