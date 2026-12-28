(ns laser-show.animation.test-pattern-pin-test
  "The test pattern bit for bit, as test_pattern_pin.edn recorded it on its CPU:
   its layers at the clamp's edges and each projector-frame mode, chain, zone
   and brightness. On every CPU, the layers against their old vector builder,
   kept here, and each projector-frame case against that builder's layers. A
   safety test: fix the code or stop and report; its golden needs the owner's yes."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.test-pattern :as test-pattern]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.test-support.points :as points]))

(def ^:private tp-golden-file "test/laser_show/animation/test_pattern_pin.edn")

(def ^:private tp-brightnesses
  (let [lo test-pattern/min-brightness
        hi test-pattern/max-brightness]
    [0.0 (Math/nextDown lo) lo (Math/nextUp lo) 0.2 0.3 (Math/nextDown hi) hi (Math/nextUp hi) 1.0]))

(def ^:private tp-state-brightnesses
  (into tp-brightnesses [-1.0 1.0E9 ##Inf ##NaN nil "0.4" 1/4 3]))

(def ^:private tp-zones
  {:none nil
   :default {:limit [-1.0 -1.0 1.0 1.0] :blocked []}
   :limit {:limit [-0.8 -0.7 0.8 0.9]}
   :inside-grid {:limit [-0.5 -0.5 0.5 0.5]}
   :blocked {:limit [-0.8 -0.7 0.8 0.9] :blocked [[-0.2 -0.6 0.2 -0.2] [0.4 0.4 0.6 0.6]]}
   :blocked-centre {:limit [-1.0 -1.0 1.0 1.0] :blocked [[-0.15 -0.15 0.15 0.15]]}
   :blocked-edge {:limit [-0.9 -0.9 0.9 0.9] :blocked [[0.85 -1.0 1.0 1.0] [-1.0 0.88 1.0 1.0]]}
   :unreadable {:limit [0 0]}})

(defn- tp-instance
  [effect-id params n]
  {:id (java.util.UUID. 13 n) :effect-id effect-id :enabled? true :params params})

(def ^:private tp-warm-curves
  {:r-curve-points [[0.0 0.0] [0.5 0.6] [1.0 1.0]]
   :g-curve-points curves/identity-points
   :b-curve-points [[0.0 0.1] [1.0 0.8]]})

(def ^:private tp-chains
  {:none []
   :default [(tp-instance :rgb-curves {:r-curve-points curves/identity-points
                                       :g-curve-points curves/identity-points
                                       :b-curve-points curves/identity-points} 20)
             (tp-instance :corner-pin shape/corner-pin-identity 21)]
   :axis-at-rest [(tp-instance :axis-transform {} 30)]
   :mirror-x [(tp-instance :axis-transform {:mirror-x? true} 31)]
   :mirror-y [(tp-instance :axis-transform {:mirror-y? true} 32)]
   :swap-axes [(tp-instance :axis-transform {:swap-axes? true} 33)]
   :every-flag [(tp-instance :axis-transform {:mirror-x? true :mirror-y? true :swap-axes? true} 34)]
   :axis-deferred [(assoc (tp-instance :axis-transform {:mirror-x? true} 35) :clamp-after? false)]
   :warps [(tp-instance :lens {:amount -0.1} 36)
           (tp-instance :scanner-geometry {:pincushion-y 0.1 :linearity-x 0.05} 37)
           (tp-instance :grid-warp {:mesh {:cols 2 :rows 2 :points [[-0.9 -1.0] [1.0 -0.8] [-1.0 1.0] [0.8 0.9]]}} 38)]
   :warps-at-rest [(tp-instance :lens {} 39) (tp-instance :scanner-geometry {} 40) (tp-instance :grid-warp {} 41)]
   :curves-and-pin [(tp-instance :rgb-curves tp-warm-curves 42)
                    (tp-instance :corner-pin {:tl-x -0.9 :tl-y 0.8 :tr-x 0.95 :tr-y 1.0 :bl-x -1.0 :bl-y -0.9 :br-x 0.8 :br-y -1.0} 43)]
   :decimate [(tp-instance :decimate {:kpps 2 :fps 60} 44) (tp-instance :corner-pin shape/corner-pin-identity 45)]
   :unknown [(tp-instance :axis-transform {:mirror-x? true} 46) (tp-instance :acme/keystone {} 47)]
   :disabled-unknown [(tp-instance :axis-transform {:mirror-y? true} 48)
                      (assoc (tp-instance :acme/keystone {} 49) :enabled? false)]
   :shift [(tp-instance :translate {:x 0.3 :y -0.25} 60)]
   :grow [(tp-instance :scale {:x-scale 1.3 :y-scale 1.2} 61)]
   :dim-blue [(tp-instance :color-filter {:r-mult 1.0 :g-mult 0.5 :b-mult 0.0} 62)]
   :rotate [(tp-instance :rotation {:angle 33.0} 63) (tp-instance :axis-transform {:swap-axes? true} 64)]})

(def ^:private tp-modes
  {:calibrate {:calibrating :p :wall-ms 0}
   :identify-on {:identify {:p 10000} :wall-ms 7000}
   :identify-off {:identify {:p 10000} :wall-ms 7300}
   :identify-over {:identify {:p 10000} :wall-ms 10000}
   :calibrate-estop {:calibrating :p :wall-ms 0 :estop? true}
   :calibrating-another {:calibrating :q :wall-ms 0}})

(def ^:private tp-context
  (assoc (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 128.0)
         :accumulated-beats 1.3 :effective-beats 1.31 :accumulated-ms 609.0 :time-ms 609.0))

(defn- tp-state
  [{:keys [calibrating identify estop?]} zone items brightness]
  {:projectors {:p {:safety zone} :q {}}
   :chains {:projector-effects {:p {:items items}}}
   :projector-ui (cond-> {:calibrating-projector-id calibrating :identify identify}
                   (some? brightness) (assoc :calibration-brightness brightness))
   :vibe-runtime {:estop? (boolean estop?)}})

(defn- tp-snapshot
  [mode zone items brightness]
  {:tick 4 :at-ns 17 :playing? false
   :projector-ctx tp-context
   :engine-inputs (me/engine-inputs (tp-state mode zone items brightness) (:wall-ms mode))})

(defn- tp-digest
  [out]
  (if (nil? out)
    [:nil]
    [(frame/n out) (hash (points/frame-bits out)) (meta out)]))

(defn- tp-reporting
  [f]
  (let [reports (volatile! [])
        out (with-redefs [output-errors/report! (fn [k _] (vswap! reports conj k))]
              (try (tp-digest (f)) (catch Throwable e [:threw (.getName (class e))])))]
    (conj out @reports)))

(defn- tp-layer-cases
  []
  (concat
   (for [b tp-brightnesses]
     [[:content b] (tp-digest (test-pattern/content-layer (test-pattern/clamp-brightness b)))])
   (for [[zk zone] (sort-by key tp-zones)
         :when (not= :unreadable zk)
         b tp-brightnesses]
     [[:safety zk b] (tp-digest (test-pattern/safety-layer zone (test-pattern/clamp-brightness b)))])))

(defn- tp-projector-cases
  []
  (concat
   (for [[mk mode] (sort-by key tp-modes)
         [ck items] (sort-by key tp-chains)
         [zk zone] (sort-by key tp-zones)]
     [[:projector mk ck zk] (tp-reporting #(me/projector-frame :p (tp-snapshot mode zone items 0.3)))])
   (for [b tp-state-brightnesses
         [ck items] (sort-by key (select-keys tp-chains [:none :default :curves-and-pin :warps]))
         [zk zone] (sort-by key (select-keys tp-zones [:none :blocked]))]
     [[:brightness (pr-str b) ck zk]
      (tp-reporting #(me/projector-frame :p (tp-snapshot (:calibrate tp-modes) zone items b)))])
   (for [[ck items] (sort-by key (select-keys tp-chains [:none :default]))]
     [[:request ck] (tp-reporting #(me/projector-frame :p (tp-snapshot (:calibrate tp-modes) (:blocked tp-zones) items 0.3)
                                                       {:point-budget 2000 :max-points 5000 :present-at-ns 99}))])))

(defn- tp-cases
  []
  (output-errors/clear!)
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2))) (concat (tp-layer-cases) (tp-projector-cases))))

(defn- tp-white-as-before [brightness]
  (let [b (double brightness)] [b b b]))

(defn- tp-line-as-before
  [[ax ay] [bx by] n colour]
  (into [[(double ax) (double ay) 0.0 0.0 0.0]]
        (for [i (range (inc n))]
          (let [f (/ (double i) n)]
            (into [(+ ax (* f (- bx ax))) (+ ay (* f (- by ay)))] colour)))))

(defn- tp-content-as-before
  [brightness]
  (let [colour (tp-white-as-before brightness)
        ticks [-0.9 -0.45 0.0 0.45 0.9]
        lines (concat (for [x ticks] (tp-line-as-before [x -0.9] [x 0.9] 32 colour))
                      (for [y ticks] (tp-line-as-before [-0.9 y] [0.9 y] 32 colour)))
        circle (let [r 0.1 n 48]
                 (into [[r 0.0 0.0 0.0 0.0]]
                       (for [i (range (inc n))]
                         (let [a (* 2.0 Math/PI (/ (double i) n))]
                           (into [(* r (Math/cos a)) (* r (Math/sin a))] colour)))))]
    (into [] cat (concat lines [circle]))))

(defn- tp-outline-as-before
  [[x0 y0 x1 y1] steps colour dashes?]
  (let [corners [[x0 y0] [x1 y0] [x1 y1] [x0 y1] [x0 y0]]]
    (into [[(double x0) (double y0) 0.0 0.0 0.0]]
          (for [[[ax ay] [bx by]] (partition 2 1 corners)
                i (range 1 (inc steps))]
            (let [f (/ (double i) steps)
                  c (if (and dashes? (odd? (quot (dec i) 2))) [0.0 0.0 0.0] colour)]
              (into [(+ ax (* f (- bx ax))) (+ ay (* f (- by ay)))] c))))))

(defn- tp-safety-as-before
  [s brightness]
  (let [{:keys [limit blocked]} (safety/normalize s)
        colour (tp-white-as-before brightness)
        grow (fn [[x0 y0 x1 y1]] [(- x0 0.01) (- y0 0.01) (+ x1 0.01) (+ y1 0.01)])]
    (into (tp-outline-as-before limit 36 colour false)
          cat
          (for [b blocked] (tp-outline-as-before (grow b) 36 colour true)))))

(defn- tp-bits-of-vectors
  [points]
  (mapv (fn [p] (mapv #(Double/doubleToLongBits (double %)) p)) points))

(deftest layers-as-the-vector-builder-drew-them-test
  (doseq [b tp-brightnesses
          :let [c (test-pattern/clamp-brightness b)]]
    (testing (str "content at " b)
      (let [now (test-pattern/content-layer c)]
        (is (frame/frame? now))
        (is (= (tp-bits-of-vectors (tp-content-as-before c)) (tp-bits-of-vectors (frame/->vectors now))))))
    (doseq [[zk zone] (sort-by key tp-zones)
            :when (not= :unreadable zk)]
      (testing (str "safety layer of " zk " at " b)
        (let [now (test-pattern/safety-layer zone c)]
          (is (frame/frame? now))
          (is (= (tp-bits-of-vectors (tp-safety-as-before zone c)) (tp-bits-of-vectors (frame/->vectors now)))))))))

(deftest projector-frame-as-drawn-from-the-vector-builder-test
  (let [now (tp-cases)
        before (with-redefs [test-pattern/content-layer (comp frame/from-vectors tp-content-as-before)
                             test-pattern/safety-layer (comp frame/from-vectors tp-safety-as-before)]
                 (tp-cases))]
    (is (< 1000 (count now)))
    (is (= (set (keys before)) (set (keys now))) "the same cases")
    (doseq [[k v] before]
      (testing (pr-str k)
        (is (= v (get now k)) "draws otherwise than from the vector builder's layers")))))

(defn- tp-group-of
  [k]
  (case (first k)
    :content [:content]
    :safety [:safety (second k)]
    :projector [:projector (second k)]
    :brightness [:brightness (nth k 2)]
    :request [:request]))

(defn- tp-group-hashes
  [cases]
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
        (map (fn [[group entries]] [group [(count entries) (hash (vec entries))]]))
        (group-by (comp tp-group-of key) cases)))

(defn record-test-pattern-golden!
  "Write test_pattern_pin.edn from today's test pattern: only with the
   owner's yes, as the pattern is in the safety stage."
  []
  (with-open [w (io/writer tp-golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; {group [cases hash]} of the test pattern's [case [points hash-of-bits metadata reports]] entries (laser-show.animation.test-pattern-pin-test).")
      (pprint/pprint {:arch (System/getProperty "os.arch") :groups (tp-group-hashes (tp-cases))}))))

(defn- tp-golden []
  (edn/read-string (slurp (io/resource "laser_show/animation/test_pattern_pin.edn"))))

(deftest test-pattern-as-recorded-test
  (let [{:keys [arch groups]} (tp-golden)]
    (if (= arch (System/getProperty "os.arch"))
      (let [now (tp-group-hashes (tp-cases))]
        (is (= (set (keys groups)) (set (keys now))) "the same groups")
        (is (< 1000 (reduce + (map first (vals groups)))))
        (doseq [[g v] groups]
          (testing (pr-str g)
            (is (= v (get now g)) "draws otherwise than recorded"))))
      (println (str "test-pattern-pin: recorded on " arch ", not checked on " (System/getProperty "os.arch")
                    ": Math's sin and cos may differ in the last bit between CPUs")))))
