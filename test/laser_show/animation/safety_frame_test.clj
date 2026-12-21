(ns laser-show.animation.safety-frame-test
  "apply-safety on a packed Frame against the vector path on the same
   points (frame/->vectors), compared by bits. The zones and frames are
   safety-as-before-test's, each frame packed as a Frame holds it: its points
   of five numbers, made by from-vectors, the builder, a take of a longer
   Frame (the array runs on past its points), or with metadata. The vector
   path's digests are recorded in safety_frame_golden.edn for the default
   seed. SAFETY_FRAME_SEED=<seed> runs one seed, SAFETY_FRAME_SEEDS=<n>
   seeds 1 to n.

   This is a safety test (AGENTS.md, Safety Stage): when it fails, fix the
   code or stop and report. Its seed, its cases and its golden change only
   with the owner's yes."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.safety-as-before-test :as before]
            [laser-show.test-support.walk :as walk])
  (:import [java.util Random]))

(def ^:private sf-default-seed 20261221)

(def ^:private sf-seeds (walk/seeds "SAFETY_FRAME" [sf-default-seed]))

(def ^:private ^:const sf-cases 20000)

(def ^:private sf-zone @#'before/zone)
(def ^:private sf-frame @#'before/frame)
(def ^:private sf-boundary-zones @#'before/boundary-zones)
(def ^:private sf-boundary-frames @#'before/boundary-frames)

(def ^:private sf-golden-file "test/laser_show/animation/safety_frame_golden.edn")

(defn- sf-holdable
  [p]
  (when (and (sequential? p) (<= 5 (count p)) (every? number? (take 5 p)))
    (mapv double (take 5 p))))

(defn- sf-points
  [f]
  (into [] (keep sf-holdable) (if (nil? f) [] f)))

(defn- sf-pack
  [^Random rng points]
  (case (.nextInt rng 5)
    0 (let [b (frame/builder (count points))]
        (doseq [[x y r g bl] points] (.add b x y r g bl))
        (.build b))
    1 (frame/take (frame/from-vectors (into points [[5.0 5.0 1.0 1.0 1.0] [##NaN 0.0 1.0 1.0 1.0] [-3.0 0.5 0.0 1.0 0.0]]))
                  (count points))
    2 (let [f (frame/from-vectors points)] (if (frame/frame? f) (with-meta f {:tick 7}) f))
    (frame/from-vectors points)))

(defn- sf-bits [v] (Double/doubleToLongBits (double v)))

(defn- sf-point-bits [f]
  (mapv #(mapv sf-bits %) (frame/->vectors f)))

(defn- sf-outcome
  [f]
  (try {:value (f)}
       (catch Throwable e {:thrown (class e) :unreadable (some-> (ex-data e) ::safety/unreadable)})))

(defn- sf-digest
  [input {:keys [value thrown unreadable]}]
  (if thrown
    [:thrown (.getName ^Class thrown) unreadable]
    [(identical? value input) (frame/n value) (hash (sf-point-bits value))]))

(defn- sf-vector-digest
  [s f]
  (let [v (frame/->vectors f)]
    (sf-digest v (sf-outcome #(safety/apply-safety s v)))))

(defn- sf-kind
  [f {:keys [value thrown]}]
  (cond thrown :thrown
        (identical? value f) :itself
        (frame/frame? value) :frame
        (= [] value) :empty
        :else (class value)))

(defn- sf-difference
  [s f]
  (let [expected (sf-vector-digest s f)
        before (sf-point-bits f)
        out (sf-outcome #(safety/apply-safety s f))
        digest (sf-digest f out)
        kind (sf-kind f out)
        written? (not= before (sf-point-bits f))]
    (when (or (not= expected digest) written?
              (and (frame/frame? f) (not (#{:thrown :itself :frame :empty} kind))))
      {:zone s :points (frame/->vectors f) :vector expected :packed digest :kind kind :written? written?})))

(defn- sf-differences
  [cases]
  (into [] (keep-indexed (fn [i [s f]] (some-> (sf-difference s f) (assoc :case i)))) cases))

(defn- sf-report!
  [label differences]
  (when (seq differences)
    (println (str "SAFETY FRAME FAILURE, " label ": " (count differences) " cases; the first:\n"
                  (pr-str (first differences))))))

(defn- sf-run
  [seed]
  (let [rng (Random. (long seed))]
    (vec (repeatedly sf-cases
                     #(let [s (sf-zone rng)
                            f (sf-pack rng (sf-points (sf-frame rng s)))]
                        [s f])))))

(defn- sf-boundary-cases
  []
  (let [rng (Random. 20261222)]
    (vec (for [s sf-boundary-zones
               f (sf-boundary-frames s)]
           [s (sf-pack rng (sf-points f))]))))

(defn- sf-summary
  [cases]
  (let [digests (mapv (fn [[s f]] (sf-vector-digest s f)) cases)]
    [(count digests) (hash digests)]))

(defn record-safety-frame-golden!
  "Write safety_frame_golden.edn: the vector path's digests over the default
   seed's cases and the boundary cases, hashed."
  []
  (with-open [w (io/writer sf-golden-file)]
    (binding [*out* w]
      (println ";; [cases hash] of apply-safety's vector path over each seed's Frames as ->vectors (laser-show.animation.safety-frame-test).")
      (pprint/pprint {:clips {sf-default-seed (sf-summary (sf-run sf-default-seed))}
                      :boundary (sf-summary (sf-boundary-cases))}))))

(defn- sf-golden []
  (edn/read-string (slurp (io/resource "laser_show/animation/safety_frame_golden.edn"))))

(deftest packed-clips-as-vectors-test
  (let [golden (sf-golden)]
    (doseq [seed sf-seeds
            :let [cases (sf-run seed)]]
      (when-let [recorded (get-in golden [:clips seed])]
        (testing (str "seed " seed ": the vector path draws as recorded")
          (is (= recorded (sf-summary cases)))))
      (let [differences (sf-differences cases)]
        (sf-report! (str "seed " seed " (SAFETY_FRAME_SEED=" seed ")") differences)
        (is (empty? differences) (str "seed " seed ": a Frame clips otherwise than its vectors"))))
    (let [cases (sf-boundary-cases)]
      (testing "the boundary cases' vector path draws as recorded"
        (is (= (:boundary golden) (sf-summary cases))))
      (let [differences (sf-differences cases)]
        (sf-report! "the boundary cases" differences)
        (is (empty? differences) "a boundary Frame clips otherwise than its vectors")))))
