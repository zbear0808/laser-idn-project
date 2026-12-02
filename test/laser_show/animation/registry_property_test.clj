(ns laser-show.animation.registry-property-test
  "Every registered effect, preset and modulator, given random in-range
   parameters on random frames and times (agent practices 08 §5.4), with no
   test of its own: what the app registers is what is checked
   (services.frame-service loads every effect namespace), so a new effect,
   preset or modulator is covered once it is registered.
   - An effect's output is finite, its colours in [0, 1] and its points in
     [-1, 1]; it keeps the point count, and a point that came in blanked
     stays dark (the output runtime plan's probe p9: RGB curves lit blanked
     points). The same for a chain of one to three effects, some parameters
     following a modulator (its own parameters in range, so it can take the
     effect's past the effect's range), run as the render runs it
     (effects/apply-effect-chain), with no effect in it failing.
   - A preset's frame has points, finite and in range; drawn black, every
     point is dark.
   - A modulator's value is finite and between its :min and :max; a
     per-point one gives the same value compiled as interpreted.
   - A parameter following a modulator is read by its effect inside the
     :min and :max the effect declares for it (agent practices follow-up
     #5), however far past them the modulator goes.
   What is exempt, and why, is in the tables below. A failure prints the
   seed, the input, and the input shrunk (test-support.walk/shrink): the
   frame's points, then the parameters, each cut kept while it still fails.
   EFFECT_FUZZ_SEED=<seed> for one seed, EFFECT_FUZZ_SEEDS=<n> for seeds 1
   to n."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.pulses :as pulses]
            [laser-show.animation.types :as t]
            [laser-show.backend.output-errors :as oe]
            [laser-show.services.frame-service]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private seeds (walk/seeds "EFFECT_FUZZ" [20261201 7 4242]))

(def ^:private trials
  "Random inputs per effect, preset, modulator and chain, per seed."
  60)


;; What is exempt, and why

(def ^:private kept-at-default
  "Parameter types left at their default: what they hold names something
   outside the effect, and no point transducer reads it."
  {:map-list "a Map cycle's zone maps: the show clock reads them"
   :ref-list "a zone pattern's zones: the zone stage reads them"
   :step-list "a step grid's steps: the zone stage reads them"
   :ref "a zone pattern's From: the zone stage reads it"
   :zone-group-id "an old show's Zone Selector target: nothing reads it"
   :text "an OSC path: it names an input"})

(def ^:private point-count-exemptions
  "Effects that may change how many points a frame has: their output must
   be a subsequence of their input (each point as it came in, in order),
   which keeps every blanked point dark, instead of point for point."
  {:decimate "thins lit runs to a budget, never a blanked point (fit-guard/keep-mask)"})

(def ^:private range-exemptions
  "Modulator parameters that, when on, may take the value past [:min,
   :max]. A Step's glide round carries on from the other end of its
   circle (pulses/step-value), so it needs none."
  {})


;; Random inputs

(defn- one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- uniform ^double [^SplittableRandom rng lo hi]
  (+ (double lo) (* (.nextDouble rng) (- (double hi) (double lo)))))

(defn- in-range
  "Mostly uniform in [lo, hi], now and then exactly an end or the middle."
  ^double [^SplittableRandom rng lo hi]
  (case (.nextInt rng 8)
    0 (double lo)
    1 (double hi)
    2 (/ (+ (double lo) (double hi)) 2.0)
    (uniform rng lo hi)))

(defn- curve-points
  "An RGB curve as its editor keeps one: from x 0 to x 1, x rising, every
   y in [0, 1]."
  [^SplittableRandom rng]
  (let [xs (sort (distinct (repeatedly (.nextInt rng 4) #(uniform rng 0.01 0.99))))]
    (mapv (fn [x] [x (in-range rng 0.0 1.0)]) (concat [0.0] xs [1.0]))))

(defn- param-value
  "A random value for a parameter definition within its declared range, or
   its default for a type kept-at-default lists."
  [^SplittableRandom rng {:keys [type default min max choices]}]
  (case type
    :float (in-range rng min max)
    :int (+ (long min) (.nextInt rng (inc (- (long max) (long min)))))
    (:bool :boolean) (.nextBoolean rng)
    :choice (one-of rng choices)
    :curve-points (curve-points rng)
    :number-list (vec (repeatedly (.nextInt rng 5) #(in-range rng -10.0 10.0)))
    default))

(def ^:private generated-types
  #{:float :int :bool :boolean :choice :curve-points :number-list})

(defn- random-params [rng defs]
  (into {} (map (juxt :key #(param-value rng %))) defs))

(defn- user-modulators
  "The modulator types a user can pick (the :internal one only wraps a
   keyframe animation)."
  []
  (sort-by :id (reg/all-ui-modulators)))

(defn- random-modulator
  "A modulator config of a random type, its parameters in their ranges;
   now and then switched off, holding the value the switch left it
   (handlers.modulator's toggle: the middle of :min and :max)."
  [^SplittableRandom rng]
  (let [{:keys [id params]} (one-of rng (user-modulators))
        config (assoc (random-params rng params) :type id :active? true)]
    (if (zero? (.nextInt rng 6))
      (assoc config :active? false :value (/ (+ (double (:min config 0.0)) (double (:max config 1.0))) 2.0))
      config)))

(defn- modulatable? [{:keys [type]}] (contains? #{:float :int} type))

(defn- effect-params
  "Random params for an effect: each in its range, and now and then a
   number following a random modulator."
  [^SplittableRandom rng {:keys [parameters]}]
  (into {} (map (fn [p] [(:key p) (if (and (modulatable? p) (zero? (.nextInt rng 4)))
                                     (random-modulator rng)
                                     (param-value rng p))]))
        parameters))

(defn- random-point [^SplittableRandom rng]
  (let [xy #(case (.nextInt rng 10) 0 -1.0 1 1.0 (uniform rng -1.0 1.0))
        c #(case (.nextInt rng 6) 0 0.0 1 1.0 (uniform rng 0.0 1.0))]
    (if (zero? (.nextInt rng 3))
      (t/blanked-point (xy) (xy))
      [(xy) (xy) (c) (c) (c)])))

(defn- random-frame [^SplittableRandom rng]
  (vec (repeatedly (one-of rng [0 1 2 3 5 8 13 24 48]) #(random-point rng))))

(defn- pulse-view
  "Presses as the render's tap reactions see them (pulses/view): a few
   presses of random sources at random beats, some held, stamped as the show
   clock stamps them."
  [^SplittableRandom rng]
  (let [clock (fn [beat] {:accumulated-beats beat :accumulated-ms (* beat 500.0)})
        [stamps _ beat] (reduce (fn [[stamps app beat] _]
                                  (let [source (one-of rng [:hit :accent :flash :vibe :cue :zone-step])
                                        held? (and (#{:hit :accent :flash} source) (.nextBoolean rng))
                                        app (-> app
                                                (update-in [source :id] (fnil inc 0))
                                                (assoc-in [source :held?] held?))
                                        beat (+ beat (uniform rng 0.0 4.0))]
                                    [(pulses/stamp stamps app (clock beat)) app beat]))
                                [{} {} 0.0]
                                (range (.nextInt rng 6)))]
    (pulses/view stamps (clock (+ beat (uniform rng 0.0 8.0))))))

(defn- input-values
  "Values in [0, 1] for the inputs the modulator configs follow (a MIDI CC,
   an OSC path, a fader), each there two times in three."
  [^SplittableRandom rng configs]
  (into {}
        (keep (fn [{:keys [type channel cc path slot]}]
                (when (pos? (.nextInt rng 3))
                  (when-let [k (case type :midi [:midi channel cc] :osc [:osc path] :macro [:macro slot] nil)]
                    [k (uniform rng 0.0 1.0)]))))
        configs))

(defn- timing-ctx
  "A cue's timing context as the render gives it
   (cue-timing/get-cue-timing-context), with the tick's presses, and inputs
   for the modulator configs."
  [^SplittableRandom rng configs]
  (let [bpm (in-range rng 20.0 300.0)
        beats (if (zero? (.nextInt rng 5)) 0.0 (uniform rng 0.0 64.0))
        phase (uniform rng -0.5 0.5)
        ms (* beats (/ 60000.0 bpm))]
    {:accumulated-beats beats :accumulated-ms ms :phase-offset phase :effective-beats (+ beats phase)
     :time-ms ms :bpm bpm :pulses (pulse-view rng) :input-values (input-values rng configs)}))

(defn- configs-in
  "The modulator configs among params' values (and a chain's effects')."
  [params]
  (filter mod/modulator-config? (vals params)))


;; The checks: each gives a problem's text, or nil

(defn- finite? [x] (and (number? x) (Double/isFinite (double x))))

(defn- point-problem [pt]
  (cond
    (not (and (vector? pt) (= 5 (count pt)))) "isn't [x y r g b]"
    (not-every? finite? pt) "isn't finite"
    (not (<= -1.0 (double (pt t/X)) 1.0)) "has x outside [-1, 1]"
    (not (<= -1.0 (double (pt t/Y)) 1.0)) "has y outside [-1, 1]"
    (not-every? #(<= 0.0 (double %) 1.0) (subvec pt t/R)) "has a colour outside [0, 1]"))

(defn- points-problem [out]
  (first (keep-indexed (fn [i pt] (when-let [p (point-problem pt)] (str "point " i " " (pr-str pt) " " p))) out)))

(defn- subsequence? [out in]
  (loop [out (seq out) in (seq in)]
    (cond
      (nil? out) true
      (nil? in) false
      (= (first out) (first in)) (recur (next out) (next in))
      :else (recur out (next in)))))

(defn- dark-count [frame] (count (filter t/blanked? frame)))

(defn- frame-problem
  "What is wrong with out, made from the frame in by an effect or a chain:
   with points :kept, the same count and each blanked point still dark; for
   an effect that may thin the frame (:thinned), a subsequence of in; for a
   chain with one (:thinned-chain), no fewer dark points than came in."
  [in out points]
  (or (points-problem out)
      (case points
        :kept (or (when (not= (count in) (count out)) (str (count out) " points out of " (count in)))
                  (first (keep-indexed (fn [i pt] (when (and (t/blanked? pt) (not (t/blanked? (nth out i))))
                                                    (str "lit the blanked point " i " " (pr-str pt) ": " (pr-str (nth out i)))))
                                       in)))
        :thinned (when-not (subsequence? out in) "isn't a subsequence of its input")
        :thinned-chain (when (< (dark-count out) (dark-count in))
                         (str (dark-count out) " dark points out of " (dark-count in) " that came in")))))

(defn- run-effect
  "The effect's own transducer on frame, params over its defaults, as the
   chain builds it (effects/make-effect-transducer, without its catch)."
  [effect-id params frame ctx]
  (let [{:keys [apply-transducer]} (effects/get-effect effect-id)]
    (into [] (apply-transducer (:time-ms ctx) (:bpm ctx) (effects/merge-with-defaults effect-id params)
                               {:point-count (count frame) :timing-ctx ctx})
          frame)))

(defn- effect-problem [{:keys [effect-id params frame ctx]}]
  (try
    (when-let [p (frame-problem frame (run-effect effect-id params frame ctx)
                                (if (contains? point-count-exemptions effect-id) :thinned :kept))]
      {:problem (str effect-id ": " p)})
    (catch Throwable e {:problem (str effect-id " threw " (.getName (class e)) ": " (.getMessage e))})))

(defn- chain-problem [{:keys [chain frame ctx]}]
  (oe/clear!)
  (try
    (let [out (effects/apply-effect-chain frame {:effects chain} ctx)
          p (frame-problem frame out (if (some (comp point-count-exemptions :effect-id) chain) :thinned-chain :kept))]
      (cond
        (oe/failing?) {:problem (str "an effect failed: " (pr-str (oe/snapshot)))}
        p {:problem (str "the chain " (mapv :effect-id chain) ": " p)}))
    (catch Throwable e {:problem (str "the chain threw " (.getName (class e)) ": " (.getMessage e))})
    (finally (oe/clear!))))

(defn- preset-problem [{:keys [preset-id params]}]
  (try
    (let [frame (presets/generate-frame-with-params preset-id params)
          black? (every? #(zero? (double (get params % 1.0))) [:red :green :blue])]
      (when-let [p (cond
                     (empty? frame) "drew no points"
                     :else (or (points-problem frame)
                               (when (and black? (not-every? t/blanked? frame)) "drawn black, lit a point")))]
        {:problem (str preset-id ": " p)}))
    (catch Throwable e {:problem (str preset-id " threw " (.getName (class e)) ": " (.getMessage e))})))

(defn- value-range
  "[lo hi] a modulator's value may take: between :min and :max, and its
   palette's values (a Step's :values) when it has any."
  [{:keys [min max values]}]
  (let [vs (concat [min max] values)]
    [(apply clojure.core/min vs) (apply clojure.core/max vs)]))

(defn- range-exempt? [{:keys [type] :as config}]
  (some (fn [[[id k]]] (and (= id type) (get config k))) range-exemptions))

(defn- modulator-problem [{:keys [config ctx]}]
  (try
    (let [{:keys [x y point-index point-count]} ctx
          v (mod/evaluate-modulator config (mod/make-context ctx))
          [lo hi] (value-range (merge (into {} (map (juxt :key :default)) (reg/get-params (:type config))) config))
          compiled (when (and point-count (pos? (long point-count)))
                     (mod/compile-per-point-modulator config point-count))
          cv (when compiled (compiled (double x) (double y) (long point-index)))]
      (when-let [p (cond
                     (not (finite? v)) (str "gave " v)
                     (and (not (range-exempt? config)) (not (<= (- (double lo) 1e-9) (double v) (+ (double hi) 1e-9))))
                     (str "gave " v ", outside [" lo ", " hi "]")
                     (and compiled (not (and (finite? cv) (< (Math/abs (- (double cv) (double v))) 1e-9))))
                     (str "gave " v " interpreted but " cv " compiled"))]
        {:problem (str (:type config) " " p)}))
    (catch Throwable e {:problem (str (:type config) " threw " (.getName (class e)) ": " (.getMessage e))})))

(defn- reads
  "[key value] for each value effect-id reads of its parameters on frame:
   what effects/make-param-resolver's resolvers give it at each point it
   asks for and what effects/resolve-params-global gives it, its transducer
   built as the chain builds it (effects/make-effect-transducer). A
   zone-stage effect's transducer reads nothing: its stage reads
   effects/resolve-effect-params."
  [effect-id params frame ctx]
  (if (effects/zone-stage-effect? (effects/get-effect effect-id))
    (vec (effects/resolve-effect-params {:effect-id effect-id :params params} ctx))
    (let [read (volatile! [])
          param-resolver effects/make-param-resolver
          resolve-global effects/resolve-params-global
          global (fn [raw time-ms bpm c] (let [r (resolve-global raw time-ms bpm c)] (vswap! read into r) r))]
      (try
        (with-redefs [effects/make-param-resolver (fn [k ps time-ms bpm c]
                                                    (let [f (param-resolver k ps time-ms bpm c)]
                                                      (fn [x y idx] (let [v (f x y idx)] (vswap! read conj [k v]) v))))
                      effects/resolve-params-global (fn
                                                      ([raw time-ms bpm] (global raw time-ms bpm nil))
                                                      ([raw time-ms bpm c] (global raw time-ms bpm c)))]
          (when-let [xf (effects/make-effect-transducer {:effect-id effect-id :enabled? true :params params}
                                                        {:point-count (count frame) :timing-ctx ctx})]
            (into [] xf frame)))
        (finally (oe/clear!)))
      @read)))

(defn- outside? [v lo hi]
  (and (number? v)
       (or (and (some? lo) (< (double v) (- (double lo) 1e-9)))
           (and (some? hi) (> (double v) (+ (double hi) 1e-9))))))

(defn- param-range-problem
  "A parameter following a modulator that the effect read outside the range
   it declares for it."
  [{:keys [effect-id params frame ctx]}]
  (try
    (let [ranges (into {} (keep (fn [{:keys [key min max]}] (when (or (number? min) (number? max)) [key [min max]])))
                       (:parameters (effects/get-effect effect-id)))]
      (when-let [[k v] (first (filter (fn [[k v]] (and (mod/modulator-config? (get params k))
                                                       (contains? ranges k)
                                                       (apply outside? v (ranges k))))
                                      (reads effect-id params frame ctx)))]
        {:problem (str effect-id " read " k " " v ", outside " (ranges k))}))
    (catch Throwable e {:problem (str effect-id " threw " (.getName (class e)) ": " (.getMessage e))})))


;; Trials and shrinking

(defn- shrink-input
  "input with its frame's points, its params' (or chain's) entries, then
   its context's input values and presses, cut down while (check input)
   still fails (test-support.walk/shrink)."
  [check input]
  (let [by (fn [input path as-coll]
             (if (seq (get-in input path))
               (let [{:keys [steps failure]} (walk/shrink (vec (get-in input path)) #(check (assoc-in input path (as-coll %))))]
                 (if failure (assoc-in input path (as-coll steps)) input))
               input))]
    (-> input
        (by [:frame] vec)
        (by [:params] #(into {} %))
        (by [:chain] vec)
        (by [:ctx :input-values] #(into {} %))
        (by [:ctx :pulses] #(into {} %)))))

(defn- first-failure
  "The first of n inputs (make-input rng) that check finds a problem in, its
   problem and the input shrunk: {:input :problem :shrunk}, or nil."
  [seed n make-input check]
  (let [rng (SplittableRandom. (long seed))]
    (some (fn [_]
            (let [input (make-input rng)]
              (when-let [{:keys [problem]} (check input)]
                {:input input :problem problem :shrunk (shrink-input check input)})))
          (range n))))

(defn- report [what seed {:keys [input problem shrunk]}]
  (println (str "EFFECT FUZZ FAILURE (" what "), seed " seed " (EFFECT_FUZZ_SEED=" seed "): " problem
                "\nInput: " (pr-str input)
                "\nShrunk: " (pr-str shrunk)))
  (str "seed " seed ": " problem))

(defn- check-all [what make-input check]
  (doseq [seed seeds]
    (let [failure (first-failure seed trials make-input check)]
      (is (nil? failure) (when failure (report what seed failure))))))


;; The tests

(deftest every-registered-thing-is-checked-test
  (is (<= 20 (count (effects/list-effects))) "every effect namespace loaded")
  (is (seq presets/all-presets))
  (is (<= 10 (count (user-modulators))))
  (testing "every parameter type has a generator or a reason to stay at its default"
    (doseq [{:keys [id parameters params]} (concat (effects/list-effects) presets/all-presets (user-modulators))
            {:keys [key type]} (concat parameters params)]
      (is (or (generated-types type) (contains? kept-at-default type))
          (str id " " key " is a " type ": give param-value a generator, or list the type in kept-at-default")))))

(deftest exemptions-are-current-test
  (doseq [id (keys point-count-exemptions)]
    (is (some? (effects/get-effect id)) (str id " is exempt but not registered")))
  (doseq [[id k] (keys range-exemptions)]
    (is (some #(= k (:key %)) (reg/get-params id)) (str [id k] " is exempt but no longer a parameter"))))

(deftest every-effect-keeps-its-output-in-range-test
  (doseq [{:keys [id] :as effect} (sort-by :id (effects/list-effects))]
    (testing (str id)
      (check-all (str "effect " id)
                 (fn [rng]
                   (let [params (effect-params rng effect)]
                     {:effect-id id :params params :frame (random-frame rng) :ctx (timing-ctx rng (configs-in params))}))
                 effect-problem))))

(deftest every-modulated-parameter-stays-in-its-declared-range-test
  (doseq [{:keys [id] :as effect} (sort-by :id (effects/list-effects))]
    (testing (str id)
      (check-all (str "effect " id "'s modulated parameters")
                 (fn [rng]
                   (let [params (effect-params rng effect)]
                     {:effect-id id :params params :frame (random-frame rng) :ctx (timing-ctx rng (configs-in params))}))
                 param-range-problem))))

(deftest every-chain-keeps-its-output-in-range-test
  (let [ids (vec (sort (map :id (effects/list-effects))))]
    (check-all "chain"
               (fn [^SplittableRandom rng]
                 (let [chain (vec (for [_ (range (inc (.nextInt rng 3)))
                                        :let [id (one-of rng ids)]]
                                    (cond-> {:effect-id id :enabled? true :params (effect-params rng (effects/get-effect id))}
                                      (and (:transforms-xy? (effects/get-effect id)) (.nextBoolean rng)) (assoc :clamp-after? false))))]
                   {:chain chain
                    :frame (random-frame rng)
                    :ctx (timing-ctx rng (mapcat (comp configs-in :params) chain))}))
               chain-problem)))

(deftest every-preset-draws-in-range-test
  (doseq [{:keys [id parameters]} presets/all-presets]
    (testing (str id)
      (check-all (str "preset " id)
                 (fn [^SplittableRandom rng]
                   (let [params (random-params rng parameters)]
                     {:preset-id id :params (if (zero? (.nextInt rng 4)) (assoc params :red 0.0 :green 0.0 :blue 0.0) params)}))
                 preset-problem))))

(deftest every-modulator-stays-in-its-range-test
  (doseq [{:keys [id params per-point?]} (user-modulators)]
    (testing (str id)
      (check-all (str "modulator " id)
                 (fn [^SplittableRandom rng]
                   (let [n (inc (.nextInt rng 64))
                         [x y] (random-point rng)
                         config (assoc (random-params rng params) :type id :active? true)]
                     {:config config
                      :ctx (cond-> (timing-ctx rng [config])
                             per-point? (assoc :x x :y y :point-index (.nextInt rng n) :point-count n))}))
                 modulator-problem))))

(deftest the-checks-catch-what-they-are-for-test
  (testing "probe p9: RGB curves with red raised to 0.1 at 0 lit a blanked point"
    (is (str/starts-with? (frame-problem [[0.5 0.5 0.0 0.0 0.0]] [[0.5 0.5 0.1 0.0 0.0]] :kept)
                          "lit the blanked point 0")))
  (testing "a value that isn't finite, a point out of range, a lost point"
    (is (str/includes? (:problem (effect-problem {:effect-id :intensity :params {:amount ##NaN}
                                                  :frame [[0.0 0.0 1.0 1.0 1.0]] :ctx {:time-ms 0.0 :bpm 120.0}}))
                       "isn't finite"))
    (is (some? (frame-problem [[0.0 0.0 1.0 1.0 1.0]] [[1.5 0.0 1.0 1.0 1.0]] :kept)))
    (is (some? (frame-problem [[0.0 0.0 1.0 1.0 1.0] [0.1 0.0 0.0 0.0 0.0]] [[0.0 0.0 1.0 1.0 1.0]] :kept)))
    (is (some? (frame-problem [[0.0 0.0 1.0 1.0 1.0]] [[0.0 0.0 0.5 1.0 1.0]] :thinned))))
  (testing "a parameter read past an end of its range; a choice has none"
    (is (outside? 5.5 -5.0 5.0))
    (is (outside? -5.5 -5.0 nil))
    (is (not-any? #(outside? % -5.0 5.0) [5.0 -5.0 0.0 :chase]))))
