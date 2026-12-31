(ns laser-show.animation.effects
  "Effects: each registered with a :point-kernel or :frame-op factory, called
   once a frame; a PointKernel changes one point in place in a double array, a
   frame-op the whole frame. A run of kernels is one pass (kernel-run). A
   kernel reads a param at a point with at, unboxed."
  (:require
   [laser-show.animation.chains :as chains]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.frame :as frame]
   [laser-show.animation.kernel :as k]
   [laser-show.animation.kernel-run :as kr]
   [laser-show.animation.modulation :as mod]
   [laser-show.common.text :as phrases]
   [laser-show.common.util :as u]
   [laser-show.animation.keyframes :as kf]
   [laser-show.backend.output-errors :as output-errors]
   [laser-show.animation.param-curves :as curves])
  (:import
   [clojure.lang AFn Fn IFn IFn$DDLD]
   [java.util.concurrent ConcurrentHashMap]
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
   [] for a zone-effect?."
  [effect-def]
  (let [specs (if (zone-effect? effect-def) {} (curves/param-specs effect-def))]
    (into []
          (keep (fn [{:keys [key label]}]
                  (when (contains? specs key) {:key key :label label})))
          (:parameters effect-def))))

(def ^:private several-value-editors
  #{:scale-2d :spatial-2d :corner-pin-2d :warp-2d :set-color-picker})

(defn posable?
  "Does effect-def's visual editor set several parameters at once, so its timeline lane
   starts as poses?"
  [effect-def]
  (contains? several-value-editors (get-in effect-def [:ui-hints :renderer])))

(defn reads-time?
  "Does effect-def's factory read the frame's time itself, beyond its
   parameters' modulators: its :reads-time?, true when it doesn't say, as
   an add-on's may not?"
  [effect-def]
  (not (false? (:reads-time? effect-def))))

(def ^:private touch-kinds
  #{:xy :rgb :all :rgb-write})

(defn register-effect!
  "Register effect-def {:id :name :category :parameters} with one factory of
   [params ctx], :point-kernel or :frame-op (a kernel too); :touches :xy :rgb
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
                    ::automatable-specs (if (zone-effect? effect-def) {} (curves/automatable-specs effect-def))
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

(defn automatable-specs
  "A registered effect's {key spec} supporting continuous or stepped
   automation (animation.param-curves/automatable-specs, {} for a
   zone-effect?); nil for an id not registered."
  [effect-id]
  (::automatable-specs (meta (get-effect effect-id))))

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
  (when (:automation instance)
    (:clip-own-beats timing-ctx)))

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
      (let [specs (::automatable-specs (meta effect-def))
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

(defn effect-name
  "What the user calls an effect instance: the name they gave it, else its
   effect's, else its effect id."
  [{:keys [effect-id] :as effect-instance}]
  (or (phrases/own-name effect-instance) (:name (get-effect effect-id)) (name effect-id)))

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
  [ctx]
  (if-let [shared (:mod-ctx ctx)]
    @shared
    (mod/make-context (timing-of ctx))))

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
   :mod-ctx (shared-mod-context timing-ctx)})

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
                      :timed (kf/eval-keyframe keyframe-mod (mod-context frame-ctx))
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
          (let [factory (if-let [k (:point-kernel effect-def)] k (:frame-op effect-def))]
            (stage-of effect-def
                      (factory (setup-params effect-instance effect-def frame-ctx)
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

(def ^:private final-clamp
  {:kernel kr/clamp-xy-kernel :touches :xy})

(defn- chain-stages
  [pairs clamp-final?]
  (let [stages (reduce (fn [acc pair]
                         (let [stage (nth pair 1)]
                           (if (or (nil? stage) (identical? stage failed-to-build)) acc (conj! acc stage))))
                       (transient [])
                       pairs)]
    (persistent! (cond-> stages clamp-final? (conj! final-clamp)))))

(defn- remade
  [[effect stage :as pair] frame-ctx]
  (if (identical? failed-to-build stage)
    pair
    (let [made (make-effect-stage effect frame-ctx)]
      [effect (if (identical? unknown-effect made) failed-to-build made)])))

(defn- remade-or-throw
  [[effect stage :as pair] frame-ctx]
  (let [[_ made :as again] (remade pair frame-ctx)]
    (when (and (identical? failed-to-build made) (not (identical? failed-to-build stage)))
      (throw (ex-info (str (effect-name effect) " couldn't be made for " (:point-count frame-ctx) " points")
                      {:effect-id (:effect-id effect) :point-count (:point-count frame-ctx)})))
    again))

(defn- pairs-after
  [pairs stage]
  (into [] (comp (drop-while (fn [[_ s]] (not (identical? stage s)))) (drop 1)) pairs))

(defn- remade-to-next-op
  [pairs frame-ctx]
  (let [n (count pairs)]
    (loop [again [] i 0]
      (if (< i n)
        (let [[_ stage :as pair] (remade-or-throw (nth pairs i) frame-ctx)
              again (conj again pair)
              i (inc i)]
          (if (and (:op stage) (< i n))
            [again (subvec pairs i)]
            (recur again i)))
        [again nil]))))

(defn- last-stage? [pairs stage]
  (identical? stage (nth (peek pairs) 1)))

(defn- recounted?
  [frame frame-ctx]
  (and (or (frame/frame? frame) (nil? frame) (= [] frame))
       (not (== (frame/n frame) (long (:point-count frame-ctx))))))

(defn- run-stages
  [frame pairs frame-ctx clamp-final?]
  (loop [frame frame
         pairs pairs
         later nil
         stages (chain-stages pairs clamp-final?)
         i 0]
    (if (< i (count stages))
      (let [stage (nth stages i)]
        (if-let [op (:op stage)]
          (let [out (op frame)
                recount? (and (or later (not (last-stage? pairs stage))) (recounted? out frame-ctx))]
            (cond
              recount? (let [frame-ctx (assoc frame-ctx :point-count (frame/n out))
                             [pairs later] (remade-to-next-op (or later (pairs-after pairs stage)) frame-ctx)]
                         (recur out pairs later (chain-stages pairs (and clamp-final? (nil? later))) 0))
              later (recur out later nil (chain-stages later clamp-final?) 0)
              :else (recur out pairs nil stages (inc i))))
          (let [j (run-end stages i)]
            (recur (kr/run-kernels frame (run-of stages i j) (kr/run-plan stages i j)) pairs later stages j))))
      frame)))

(defn- run-stage
  [frame stage]
  (if-let [op (:op stage)]
    (op frame)
    (kr/run-kernel frame (:kernel stage) (:touches stage))))

(defn- note-failed!
  [^objects facts effect]
  (when facts (aset facts 3 (conj (aget facts 3) effect))))

(defn- apply-pair
  [frame [effect :as pair] frame-ctx facts]
  (let [k (effect-error-key effect)]
    (try
      (let [[_ stage] (if (recounted? frame frame-ctx)
                        (remade pair (assoc frame-ctx :point-count (frame/n frame)))
                        pair)]
        (if (identical? stage failed-to-build)
          (do (note-failed! facts effect)
              frame)
          (let [out (if stage (run-stage frame stage) frame)]
            (output-errors/ok! k)
            out)))
      (catch Throwable e
        (output-errors/report! k e)
        (note-failed! facts effect)
        frame))))

(defn- apply-pairs-one-by-one
  [frame pairs frame-ctx clamp-final? facts]
  (let [out (reduce #(apply-pair %1 %2 frame-ctx facts) frame pairs)]
    (if clamp-final? (run-stage out final-clamp) out)))

(defn- built-step [_ [_ stage]]
  (if (identical? failed-to-build stage) (reduced false) true))

(defn- run-chain
  [frame chain timing-ctx ^objects facts]
  (if (or (nil? chain) (empty? (:effects chain)))
    (do (when facts (aset facts 0 true))
        frame)
    (let [frame-ctx (frame-context (frame/n frame) timing-ctx)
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
            (let [out (run-stages frame pairs frame-ctx clamp-final?)]
              (when (output-errors/failing?)
                (doseq [[effect stage] pairs
                        :when (not (identical? stage failed-to-build))]
                  (output-errors/ok! (effect-error-key effect))))
              (when facts
                (if (reduce built-step true pairs)
                  (aset facts 0 true)
                  (doseq [[effect stage] pairs
                          :when (identical? stage failed-to-build)]
                    (note-failed! facts effect))))
              out)
            (catch Throwable e
              (let [out (apply-pairs-one-by-one frame pairs frame-ctx clamp-final? facts)]
                (when (and facts (empty? (aget facts 3)))
                  (aset facts 4 e))
                out))))))))

(defn apply-effect-chain
  "frame, never written, through chain at timing-ctx, a pass a run of kernels,
   or on a throw one by one, skipping each that throws; [] when one is unknown,
   frame when nothing changed, a Frame for a Frame. Deferred XY: :defer-final-xy!."
  ([frame chain]
   (apply-effect-chain frame chain nil))
  ([frame chain timing-ctx]
   (run-chain frame chain timing-ctx nil)))

(defn chain-run
  "apply-effect-chain's run and how it went: {:out :clean? (none unknown, unmade or thrown; what
   darkens a laser's calibration) :deferred? (it called :defer-final-xy!) :instances (the enabled
   ones) :failed (those unmade or thrown) :error (a throw none repeated when run alone)}."
  [frame chain timing-ctx]
  (let [facts (object-array [false false [] [] nil])
        out (run-chain frame chain timing-ctx facts)]
    {:out out :clean? (aget facts 0) :deferred? (aget facts 1) :instances (aget facts 2)
     :failed (aget facts 3) :error (aget facts 4)}))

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
  "raw-params resolved once, not per point, in ctx, a frame context or a
   timing context; a modulation context is made only for a modulator."
  [raw-params ctx]
  (mod/resolve-params raw-params
                      (when (some mod/modulator-config? (vals raw-params))
                        (mod-context ctx))))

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
   would apply (kernel-run/clamp-xy-kernel), or nil when it leaves that to
   the chain."
  [clamp?]
  (when clamp? kr/clamp-xy-kernel))

(defn at
  "The value resolver r gives at the point x y of index idx as a primitive
   double, unboxed for a number's or a compiled modulator's."
  ^double [r ^double x ^double y ^long idx]
  (if (instance? ConstantNumber r)
    (.-d ^ConstantNumber r)
    (if (instance? IFn$DDLD r)
      (.invokePrim ^IFn$DDLD r x y idx)
      (double (r x y idx)))))

(defn make-param-resolver
  "(fn [x y idx] value) for param-key of params in ctx, a frame context: a
   constant for a number or a global modulator, a compiled fn for a per-point
   one; the first and last are IFn$DDLD, which at calls unboxed."
  [param-key params ctx]
  (let [raw (get params param-key)
        param-val (if (and (mod/modulator-config? raw) (mod/knobbed? raw))
                    (mod/with-knobs raw (mod-context ctx))
                    raw)]
    (cond
      (not (mod/modulator-config? param-val))
      (constant-resolver param-val)

      (mod/config-requires-per-point? param-val)
      (mod/compile-per-point-modulator
       param-val (:point-count ctx)
       (when (mod/reads-time-per-point? param-val) (mod-context ctx)))

      :else
      (constant-resolver (mod/resolve-param param-val (mod-context ctx))))))

(defn on-points
  "A frame-op's stage: (op frame) for a frame with points, any other frame
   as it is."
  [op]
  (fn [frame]
    (if (frame/any-points? frame)
      (op frame)
      frame)))

(defmacro kernel
  "A PointKernel running body over the point at a[base], index idx, with :xy
   and :rgb bound to its channels and each resolver of :at to its value there
   under the same name; a dark point skipped when :lit-only?."
  [[a base idx] {[x y :as xy] :xy [r g b :as rgb] :rgb at-syms :at lit-only? :lit-only? :as opts} & body]
  (assert (every? #{:xy :rgb :at :lit-only?} (keys opts)) (str "effects/kernel: unknown option in " opts))
  (assert (and (or (nil? xy) (= 2 (count xy))) (or (nil? rgb) (= 3 (count rgb)))) "effects/kernel: :xy takes 2 symbols, :rgb 3")
  (let [idx (if (= '_ idx) (gensym "idx") idx)
        x-at (if xy x `(aget ~a ~base))
        y-at (if xy y `(aget ~a (unchecked-inc ~base)))
        point-bindings (concat (when xy [x `(aget ~a ~base) y `(aget ~a (unchecked-inc ~base))])
                               (when rgb [r `(aget ~a (unchecked-add ~base 2))
                                          g `(aget ~a (unchecked-add ~base 3))
                                          b `(aget ~a (unchecked-add ~base 4))]))
        at-body `(let [~@(mapcat (fn [sym] [sym `(at ~sym ~x-at ~y-at ~idx)]) at-syms)]
                   ~@body)]
    `(reify PointKernel
       (run [_# ~a ~base ~idx]
         (let [~@point-bindings]
           ~(if lit-only?
              `(when-not (frame/dark-at? ~a ~base) ~at-body)
              at-body))))))

(defmacro xy-kernel
  "A PointKernel moving each point x y to the [x y] body ends in, bounded as
   t/bound-xy with :clamp?; :at as kernel has it. body is that vector, or a
   let ending in it: it becomes the write, so no vector is made."
  [[x y] {at-syms :at clamp? :clamp? :as opts} body]
  (assert (every? #{:at :clamp?} (keys opts)) (str "effects/xy-kernel: unknown option in " opts))
  (let [[a base idx] (repeatedly gensym)]
    `(kernel [~a ~base ~idx] {:xy [~x ~y] :at ~(vec at-syms)}
       ~(k/ending-in body 2 (fn [to-x to-y] `(k/set-xy! ~a ~base ~to-x ~to-y ~clamp?))))))

(defmacro rgb-kernel
  "A PointKernel giving each point r g b the colour [r g b] body ends in,
   clamped to 0..1 as t/clamp-unit; :at and :lit-only? as kernel has them.
   body becomes the write, as xy-kernel's does."
  [rgb opts body]
  (assert (every? #{:at :lit-only?} (keys opts)) (str "effects/rgb-kernel: unknown option in " opts))
  (let [[a base idx] (repeatedly gensym)]
    `(kernel [~a ~base ~idx] ~(assoc opts :rgb rgb)
       ~(k/ending-in body 3 (fn [to-r to-g to-b] `(k/set-rgb! ~a ~base ~to-r ~to-g ~to-b))))))

(def blank-lit-kernel
  "A PointKernel putting out each lit point where it is."
  (kernel [a base _] {:lit-only? true}
    (k/zero-rgb! a base)))

(defn declared-number
  "Param k of params as its spec in specs, an effect's :parameters, declares
   it (cue-timing/finite-in-spec)."
  ^double [specs params k]
  (cue-timing/finite-in-spec (get params k) (u/seek #(= k (:key %)) specs)))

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
                      (kf/eval-keyframe km (mod-context timing-ctx))
                      (:params effect-instance))
        fixed (::fixed-keys (meta effect-def))
        own (merge (select-keys (get-default-params effect-id) fixed) (select-keys (:params effect-instance) fixed))]
    (merge (resolve-params-global (merge-with-defaults effect-id (in-declared-ranges (apply dissoc user-params fixed) effect-def keyframes?))
                                  timing-ctx)
           own)))
