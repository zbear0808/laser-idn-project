(ns laser-show.animation.registry-property-test
  "Every registered effect, preset and modulator on random in-range input:
   outputs finite and in range, counts kept, blanked points dark, modulators
   alike compiled and interpreted, a chain the bits of one chain an effect.
   Exemptions are in the tables. EFFECT_FUZZ_SEED=<seed> for one seed,
   EFFECT_FUZZ_SEEDS=<n> for 1 to n."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.points :as points]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.pulses :as pulses]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.services.frame-service]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private seeds (walk/seeds "EFFECT_FUZZ" [20261201 7 4242]))

(def ^:private trials
  60)

(def ^:private kept-at-default
  {:ref-table "a Reroute's table: the zone stage reads it"
   :text "an OSC path: it names an input (a Text preset's text is made by random-text)"
   :ilda-file "an ILDA preset's file: the draws test gives it GHOST.ild"})

(def ^:private point-count-exemptions
  {:decimate "thins lit runs to a budget, never a blanked point (fit-guard/keep-mask)"})

(def ^:private adds-lit-points
  {:lens "adds points along long lit lines while it bends them (warp/subdivide-moving)"
   :scanner-geometry "adds points along long lit lines while it bends them (warp/subdivide-moving)"
   :grid-warp "adds points along long lit lines while it bends them (warp/subdivide-moving)"
   :warp "adds points along long lit lines while it bends them (warp/subdivide-moving)"})

(def ^:private may-draw-nothing
  {:text "blank text, or a banner between passes"})

(def ^:private range-exemptions
  {})

(defn- one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- uniform ^double [^SplittableRandom rng lo hi]
  (+ (double lo) (* (.nextDouble rng) (- (double hi) (double lo)))))

(defn- in-range
  ^double [^SplittableRandom rng lo hi]
  (case (.nextInt rng 8)
    0 (double lo)
    1 (double hi)
    2 (/ (+ (double lo) (double hi)) 2.0)
    (uniform rng lo hi)))

(defn- curve-points
  [^SplittableRandom rng]
  (let [xs (sort (distinct (repeatedly (.nextInt rng 4) #(uniform rng 0.01 0.99))))]
    (mapv (fn [x] [x (in-range rng 0.0 1.0)]) (concat [0.0] xs [1.0]))))

(defn- random-text
  [^SplittableRandom rng]
  (case (.nextInt rng 6)
    0 ""
    1 "café “OK” – ß… Москва Ελλάδα Phở"
    2 "A😀B\tC𠀡🏴󠁧󠁢󠁥󠁮󠁧󠁿"
    3 (apply str (repeat 100 "W"))
    (apply str (repeatedly (.nextInt rng 20) #(char (+ 32 (.nextInt rng 95)))))))

(defn- pg-near-identity-mesh
  [^SplittableRandom rng]
  (let [mesh (warp/identity-mesh (+ 2 (.nextInt rng 8)) (+ 2 (.nextInt rng 8)))]
    (if (zero? (.nextInt rng 4))
      mesh
      (update mesh :points (fn [nodes] (mapv (fn [[x y]] [(+ (double x) (uniform rng -0.2 0.2)) (+ (double y) (uniform rng -0.2 0.2))]) nodes))))))

(defn- param-value
  [^SplittableRandom rng {:keys [type default min max choices max-length]}]
  (case type
    :text (if max-length (random-text rng) default)
    :float (in-range rng min max)
    :int (+ (long min) (.nextInt rng (inc (- (long max) (long min)))))
    :boolean (.nextBoolean rng)
    :choice (one-of rng choices)
    :curve-points (curve-points rng)
    :number-list (vec (repeatedly (.nextInt rng 5) #(in-range rng -10.0 10.0)))
    :mesh (pg-near-identity-mesh rng)
    default))

(def ^:private generated-types
  #{:float :int :boolean :choice :curve-points :number-list :mesh})

(defn- random-params [rng defs]
  (into {} (map (juxt :key #(param-value rng %))) defs))

(defn- user-modulators
  []
  (sort-by :id (remove #(= :internal (:category %)) (vals @reg/!modulators))))

(defn- stm-random-knob
  [^SplittableRandom rng {:keys [min max]}]
  (let [{:keys [id params]} (one-of rng (filter #(contains? mod/setting-categories (:category %)) (user-modulators)))]
    (assoc (random-params rng params) :type id :active? true
           :min (in-range rng min max) :max (in-range rng min max))))

(defn- stm-with-knobs
  [^SplittableRandom rng config params]
  (reduce (fn [c {:keys [key knob?] :as p}]
            (if (and knob? (zero? (.nextInt rng 4))) (assoc c key (stm-random-knob rng p)) c))
          config
          params))

(defn- random-modulator
  [^SplittableRandom rng]
  (let [{:keys [id params]} (one-of rng (user-modulators))
        config (stm-with-knobs rng (assoc (random-params rng params) :type id :active? true) params)]
    (if (zero? (.nextInt rng 6))
      (assoc config :active? false :value (reg/get-static-value (assoc config :value nil) 0.5))
      config)))

(defn- modulatable? [{:keys [type]}] (contains? #{:float :int} type))

(defn- effect-params
  [^SplittableRandom rng {:keys [parameters]}]
  (into {} (map (fn [p] [(:key p) (if (and (modulatable? p) (zero? (.nextInt rng 4)))
                                     (random-modulator rng)
                                     (param-value rng p))]))
        parameters))

(defn- random-point [^SplittableRandom rng]
  (let [xy #(case (.nextInt rng 10) 0 -1.0 1 1.0 (uniform rng -1.0 1.0))
        c #(case (.nextInt rng 6) 0 0.0 1 1.0 (uniform rng 0.0 1.0))]
    (if (zero? (.nextInt rng 3))
      [(xy) (xy) 0.0 0.0 0.0]
      [(xy) (xy) (c) (c) (c)])))

(defn- random-frame [^SplittableRandom rng]
  (vec (repeatedly (one-of rng [0 1 2 3 5 8 13 24 48]) #(random-point rng))))

(defn- pulse-view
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
  [^SplittableRandom rng configs]
  (into {}
        (keep (fn [{:keys [type channel cc path slot]}]
                (when (pos? (.nextInt rng 3))
                  (when-let [k (case type :midi [:midi channel cc] :osc [:osc path] :macro [:macro slot] nil)]
                    [k (uniform rng 0.0 1.0)]))))
        configs))

(defn- timing-ctx
  [^SplittableRandom rng configs]
  (let [bpm (in-range rng 20.0 300.0)
        beats (if (zero? (.nextInt rng 5)) 0.0 (uniform rng 0.0 64.0))
        phase (uniform rng -0.5 0.5)
        ms (* beats (/ 60000.0 bpm))]
    {:accumulated-beats beats :accumulated-ms ms :phase-offset phase :effective-beats (+ beats phase)
     :time-ms ms :bpm bpm :pulses (pulse-view rng) :input-values (input-values rng configs)}))

(defn- configs-in
  [params]
  (mapcat (fn [c] (cons c (filter mod/knob? (vals c))))
          (filter mod/modulator-config? (vals params))))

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

(def ^:private cuts-lit-lines
  {:clip "adds a point where a lit line crosses its rectangle's edge, and darkens what it hides"})

(def ^:private changes-the-count
  (merge point-count-exemptions adds-lit-points cuts-lit-lines))

(defn- kept-in-place?
  [in out]
  (loop [in (seq in) out (seq out)]
    (cond
      (nil? in) true
      (nil? out) false
      (= (subvec (first in) 0 2) (subvec (first out) 0 2))
      (let [[a b] [(first in) (first out)]]
        (and (or (= a b) (t/blanked? b))
             (recur (next in) (next out))))
      :else (recur in (next out)))))

(defn- subsequence? [out in]
  (loop [out (seq out) in (seq in)]
    (cond
      (nil? out) true
      (nil? in) false
      (= (first out) (first in)) (recur (next out) (next in))
      :else (recur out (next in)))))

(defn- dark-count [frame] (count (filter t/blanked? frame)))

(defn- frame-problem
  [in out points]
  (or (points-problem out)
      (case points
        :kept (or (when (not= (count in) (count out)) (str (count out) " points out of " (count in)))
                  (first (keep-indexed (fn [i pt] (when (and (t/blanked? pt) (not (t/blanked? (nth out i))))
                                                    (str "lit the blanked point " i " " (pr-str pt) ": " (pr-str (nth out i)))))
                                       in)))
        :thinned (when-not (subsequence? out in) "isn't a subsequence of its input")
        :cut (or (when (< (count out) (count in)) (str (count out) " points out of " (count in)))
                 (when-not (kept-in-place? in out) "moved, dropped or recoloured a point it kept"))
        :added (or (when (< (count out) (count in)) (str (count out) " points out of " (count in)))
                   (when (not= (dark-count out) (dark-count in))
                     (str (dark-count out) " dark points out of " (dark-count in) " that came in")))
        :thinned-chain (when (< (dark-count out) (dark-count in))
                         (str (dark-count out) " dark points out of " (dark-count in) " that came in")))))

(defn- effect-problem [{:keys [effect-id params frame ctx]}]
  (try
    (when-let [p (frame-problem frame (points/run-effect effect-id params frame ctx)
                                (cond
                                  (contains? point-count-exemptions effect-id) :thinned
                                  (contains? adds-lit-points effect-id) :added
                                  (contains? cuts-lit-lines effect-id) :cut
                                  :else :kept))]
      {:problem (str effect-id ": " p)})
    (catch Throwable e {:problem (str effect-id " threw " (.getName (class e)) ": " (.getMessage e))})))

(defn- one-chain-each
  [frame chain ctx]
  (reduce #(effects/apply-effect-chain %1 {:effects [%2]} ctx) (frame/from-vectors frame) chain))

(defn- chain-problem [{:keys [chain frame ctx]}]
  (output-errors/clear!)
  (try
    (let [out (points/run-chain frame {:effects chain} ctx)
          p (frame-problem frame out (if (some (comp changes-the-count :effect-id) chain) :thinned-chain :kept))
          bounded (mapv #(dissoc % :clamp-after?) chain)
          together (points/run-chain frame {:effects bounded} ctx)
          apart (one-chain-each frame bounded ctx)]
      (cond
        (output-errors/failing?) {:problem (str "an effect failed: " (pr-str (output-errors/snapshot)))}
        p {:problem (str "the chain " (mapv :effect-id chain) ": " p)}
        (not= (points/frame-bits together) (points/frame-bits apart))
        {:problem (str "the chain " (mapv :effect-id chain) " doesn't draw what its effects draw in one chain each")}))
    (catch Throwable e {:problem (str "the chain threw " (.getName (class e)) ": " (.getMessage e))})
    (finally (output-errors/clear!))))

(defn- preset-problem [{:keys [preset-id params time-ms]}]
  (try
    (let [drawn (presets/generate-frame-with-params preset-id params {:time-ms time-ms :effective-beats (/ time-ms 500.0)})
          frame (frame/->vectors drawn)
          black? (every? #(zero? (double (get params % 1.0))) [:red :green :blue])]
      (when-let [p (cond
                     (not (or (frame/frame? drawn) (= [] drawn))) (str "drew " (pr-str (type drawn)) ", not a Frame")
                     (and (empty? frame) (not (may-draw-nothing preset-id))) "drew no points"
                     :else (or (points-problem frame)
                               (when (and black? (not-every? t/blanked? frame)) "drawn black, lit a point")))]
        {:problem (str preset-id ": " p)}))
    (catch Throwable e {:problem (str preset-id " threw " (.getName (class e)) ": " (.getMessage e))})))

(defn- value-range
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
                     (mod/compile-per-point-modulator config point-count (mod/make-context ctx)))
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
  [effect-id params frame ctx]
  (if (effects/zone-stage-effect? (effects/get-effect effect-id))
    (vec (effects/resolve-effect-params {:effect-id effect-id :params params} ctx))
    (let [read (volatile! [])
          param-resolver effects/make-param-resolver
          resolve-global effects/resolve-params-global
          global (fn [raw c] (let [r (resolve-global raw c)] (vswap! read into r) r))]
      (try
        (with-redefs [effects/make-param-resolver (fn [k ps c]
                                                    (let [f (param-resolver k ps c)]
                                                      (fn [x y idx] (let [v (f x y idx)] (vswap! read conj [k v]) v))))
                      effects/resolve-params-global global]
          (points/run-chain frame {:effects [{:effect-id effect-id :enabled? true :params params}]} ctx))
        (finally (output-errors/clear!)))
      @read)))

(defn- outside? [v lo hi]
  (and (number? v)
       (or (and (some? lo) (< (double v) (- (double lo) 1e-9)))
           (and (some? hi) (> (double v) (+ (double hi) 1e-9))))))

(defn- param-range-problem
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

(defn- shrink-input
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

(deftest every-registered-thing-is-checked-test
  (is (<= 19 (count (effects/list-effects))) "every effect namespace loaded")
  (is (seq presets/all-presets))
  (is (<= 10 (count (user-modulators))))
  (testing "every parameter type has a generator or a reason to stay at its default"
    (doseq [{:keys [id parameters params]} (concat (effects/list-effects) presets/all-presets (user-modulators))
            {:keys [key type]} (concat parameters params)]
      (is (or (generated-types type) (contains? kept-at-default type))
          (str id " " key " is a " type ": give param-value a generator, or list the type in kept-at-default")))))

(deftest exemptions-are-current-test
  (doseq [id (concat (keys point-count-exemptions) (keys adds-lit-points))]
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

(defn- random-item
  [^SplittableRandom rng ids]
  (let [id (one-of rng ids)
        effect (effects/get-effect id)]
    (cond-> {:effect-id id :enabled? true :params (effect-params rng effect)}
      (and (:transforms-xy? effect) (.nextBoolean rng)) (assoc :clamp-after? false))))

(defn- count-reader
  [^SplittableRandom rng]
  (if (.nextBoolean rng)
    (random-item rng [:trace-fade])
    {:effect-id :intensity :enabled? true
     :params {:amount {:type :point-index :active? true :min (uniform rng 0.0 1.0) :max (uniform rng 0.0 1.0)}}}))

(defn- random-chain
  [^SplittableRandom rng ids]
  (let [chain (vec (repeatedly (inc (.nextInt rng 3)) #(random-item rng ids)))]
    (if (zero? (.nextInt rng 3))
      (-> [(random-item rng (vec (sort (keys changes-the-count))))] (into chain) (conj (count-reader rng)))
      chain)))

(deftest every-chain-keeps-its-output-in-range-test
  (let [ids (vec (sort (map :id (effects/list-effects))))]
    (check-all "chain"
               (fn [^SplittableRandom rng]
                 (let [chain (random-chain rng ids)]
                   {:chain chain
                    :frame (random-frame rng)
                    :ctx (timing-ctx rng (mapcat (comp configs-in :params) chain))}))
               chain-problem)))

(deftest every-preset-draws-in-range-test
  (let [ghost (ilda-support/load-fixture! "GHOST.ild")]
    (doseq [{:keys [id parameters]} presets/all-presets]
      (testing (str id)
        (check-all (str "preset " id)
                   (fn [^SplittableRandom rng]
                     (let [params (cond-> (random-params rng parameters)
                                    (= :ilda id) (assoc :file ghost))]
                       {:preset-id id
                        :time-ms (in-range rng 0.0 60000.0)
                        :params (if (and (zero? (.nextInt rng 4)) (some #(= :red (:key %)) parameters))
                                  (assoc params :red 0.0 :green 0.0 :blue 0.0)
                                  params)}))
                   (fn [{:keys [preset-id params time-ms] :as input}]
                     (when-not (and (= :ilda preset-id)
                                    (nil? (ilda/frame-index (:frames ghost) params
                                                            {:time-ms time-ms :effective-beats (/ (double time-ms) 500.0)})))
                       (preset-problem input))))))))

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
                             (or per-point? (mod/spreads? config)) (assoc :x x :y y :point-index (.nextInt rng n) :point-count n))}))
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

(deftest a-huge-number-adds-a-bounded-count-of-points-test
  (let [frame [[-1.0 -1.0 0.0 0.0 0.0] [1.0 1.0 1.0 1.0 1.0] [-1.0 1.0 1.0 0.0 0.0] [0.5 -0.5 0.0 0.0 1.0]]
        ctx (timing-ctx (SplittableRandom. 1) [])]
    (doseq [{:keys [id parameters] :as effect} (effects/list-effects)
            :when (not (effects/zone-stage-effect? effect))
            {k :key} (filter modulatable? parameters)
            huge [10000000 1000000000]]
      (testing (str id " " k " " huge)
        (is (<= (count (points/run-effect id {k huge} frame ctx)) (* 64 (count frame)))
            "warp/subdivide-moving's most pieces a line")))))
