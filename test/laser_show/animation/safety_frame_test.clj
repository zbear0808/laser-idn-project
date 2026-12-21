(ns laser-show.animation.safety-frame-test
  "apply-safety on a packed Frame, compared by bits with what the vector
   code drew from the same points, recorded in safety_frame_golden.edn for
   the default seed. The zones and frames are safety-as-before-test's, each
   frame packed as a Frame holds it: its points of five numbers, made by
   from-vectors, the builder, a take of a longer Frame (the array runs on
   past its points), or with metadata. Each case gives a Frame, [] or its
   input, and never writes its input. SAFETY_FRAME_SEED=<seed> runs one
   seed, SAFETY_FRAME_SEEDS=<n> seeds 1 to n.

   This is a safety test (AGENTS.md, Safety Stage): when it fails, fix the
   code or stop and report. Its seed, its cases and its golden change only
   with the owner's yes."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.points :as points]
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

(defn- sf-outcome
  [f]
  (try {:value (f)}
       (catch Throwable e {:thrown (class e) :unreadable (some-> (ex-data e) ::safety/unreadable)})))

(defn- sf-digest
  [input {:keys [value thrown unreadable]}]
  (if thrown
    [:thrown (.getName ^Class thrown) unreadable]
    [(identical? value input) (frame/n value) (hash (points/frame-bits value))]))

(defn- sf-kind
  [f {:keys [value thrown]}]
  (cond thrown :thrown
        (identical? value f) :itself
        (frame/frame? value) :frame
        (= [] value) :empty
        :else (class value)))

(defn- sf-difference
  [s f]
  (let [before (points/frame-bits f)
        out (sf-outcome #(safety/apply-safety s f))
        kind (sf-kind f out)
        written? (not= before (points/frame-bits f))]
    (when (or written? (not (#{:thrown :itself :frame :empty} kind)))
      {:zone s :points (frame/->vectors f) :kind kind :written? written?})))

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
  (let [digests (mapv (fn [[s f]] (sf-digest f (sf-outcome #(safety/apply-safety s f)))) cases)]
    [(count digests) (hash digests)]))

(defn- sf-golden []
  (edn/read-string (slurp (io/resource "laser_show/animation/safety_frame_golden.edn"))))

(deftest packed-clips-as-recorded-test
  (let [golden (sf-golden)]
    (doseq [seed sf-seeds
            :let [cases (sf-run seed)]]
      (when-let [recorded (get-in golden [:clips seed])]
        (testing (str "seed " seed ": draws as recorded")
          (is (= recorded (sf-summary cases)))))
      (let [differences (sf-differences cases)]
        (sf-report! (str "seed " seed " (SAFETY_FRAME_SEED=" seed ")") differences)
        (is (empty? differences) (str "seed " seed ": a Frame written, or clipped into something not a Frame"))))
    (let [cases (sf-boundary-cases)]
      (testing "the boundary cases draw as recorded"
        (is (= (:boundary golden) (sf-summary cases))))
      (let [differences (sf-differences cases)]
        (sf-report! "the boundary cases" differences)
        (is (empty? differences) "a boundary Frame written, or clipped into something not a Frame")))))
