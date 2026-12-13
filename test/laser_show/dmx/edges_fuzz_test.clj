(ns laser-show.dmx.edges-fuzz-test
  "A seeded walk of a universe's packets through laser-show.dmx.edges, with
   data loss between them, as the node runs it: after loss every held
   channel is released and the next packet is a first one. After every step
   it checks invariant 3 of plans/2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn.md
   §7.3 (presses pair up: no release without a press, no second press before
   a release) and the edge rules: a press only at 128 or more, a release
   only at 64 or less, held exactly when the hysteresis says, and the
   changed channels exactly those that moved. The walk ends with a stop,
   after which nothing is held and every press has had its release.
   A failure prints the seed and its steps, shrunk (test-support.walk/shrink).
   One seed: DMX_FUZZ_SEED=<seed>; seeds 1 to n: DMX_FUZZ_SEEDS=<n>."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.dmx.edges :as edges]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private steps 400)

(def ^:private seeds (walk/seeds "DMX_FUZZ" [20261212 7 4242]))

(def ^:private channels [1 2 3 37 255 511 512])

(def ^:private levels [0 1 63 64 65 127 128 129 200 254 255])

(defn- random-step
  [^SplittableRandom rng]
  (if (< (.nextInt rng 100) 8)
    {:kind :loss}
    {:kind :packet
     :set (into (sorted-map)
                (repeatedly (inc (.nextInt rng 4))
                            (fn [] [(nth channels (.nextInt rng (count channels)))
                                    (if (< (.nextInt rng 4) 3)
                                      (nth levels (.nextInt rng (count levels)))
                                      (.nextInt rng 256))])))}))

(defn- new-world
  []
  {:levels (vec (repeat 512 0)) :prev nil :pressed #{} :held #{} :presses {} :releases {}})

(defn- bytes-of
  ^bytes [levels]
  (byte-array (map unchecked-byte levels)))

(defn- check-pairs
  [{:keys [held]} presses releases]
  (concat
   (for [ch releases :when (not (held ch))] (str "release without a press: channel " ch))
   (for [ch presses :when (held ch)] (str "a second press before a release: channel " ch))))

(defn- check-edges
  [world levels {:keys [changed presses releases pressed]}]
  (let [prev (:prev world)
        level #(nth levels (dec (long %)))
        moved (for [ch (range 1 513)
                    :when (or (nil? prev) (not= (level ch) (bit-and (aget ^bytes prev (dec (long ch))) 0xFF)))]
                [ch (/ (level ch) 255.0)])
        should-hold (set (for [ch (range 1 513)
                               :let [v (level ch)]
                               :when (or (>= v 128) (and ((:held world) ch) (> v 64)))]
                           ch))]
    (concat
     (for [ch presses :when (< (level ch) 128)] (str "a press below 128: channel " ch " at " (level ch)))
     (for [ch releases :when (> (level ch) 64)] (str "a release above 64: channel " ch " at " (level ch)))
     (when (not= should-hold pressed) [(str "held " (sort pressed) ", the hysteresis says " (sort should-hold))])
     (when (not= should-hold (-> (:held world) (into presses) (#(apply disj % releases))))
       ["the presses and releases don't add up to what is held"])
     (when (not= (vec moved) changed) [(str "changed " (count changed) " channels, " (count moved) " moved")]))))

(defn- record
  [world presses releases pressed]
  (-> world
      (assoc :held (-> (:held world) (into presses) (#(apply disj % releases))) :pressed pressed)
      (update :presses #(reduce (fn [m ch] (update m ch (fnil inc 0))) % presses))
      (update :releases #(reduce (fn [m ch] (update m ch (fnil inc 0))) % releases))))

(defn- let-go
  [world]
  (let [{:keys [releases pressed]} (edges/release-all (:pressed world))
        problems (check-pairs world [] releases)]
    [(-> world (record [] releases pressed) (assoc :prev nil)) problems]))

(defn- take-step
  [world step]
  (case (:kind step)
    :loss (let-go world)
    :packet (let [levels (reduce-kv (fn [ls ch v] (assoc ls (dec (long ch)) v)) (:levels world) (:set step))
                  b (bytes-of levels)
                  r (edges/step (:prev world) b (:pressed world))
                  problems (concat (check-pairs world (:presses r) (:releases r))
                                   (check-edges world levels r))]
              [(-> world (record (:presses r) (:releases r) (:pressed r)) (assoc :levels levels :prev b))
               problems])))

(defn- check-stopped
  [world]
  (let [[world problems] (let-go world)]
    (concat problems
            (when (seq (:held world)) [(str "held after stop: " (sort (:held world)))])
            (when (not= (:presses world) (:releases world))
              [(str "presses " (:presses world) " and releases " (:releases world) " don't pair up")]))))

(defn- replay
  [recorded]
  (loop [world (new-world) i 0 recorded (seq recorded)]
    (if recorded
      (let [[world' problems] (take-step world (first recorded))]
        (if (seq problems)
          {:step i :problems problems}
          (recur world' (inc i) (next recorded))))
      (when-let [problems (seq (check-stopped world))]
        {:step (dec i) :problems problems}))))

(defn- walk-seed
  [seed]
  (let [rng (SplittableRandom. (long seed))
        recorded (vec (repeatedly steps #(random-step rng)))]
    (when-let [failure (replay recorded)]
      (assoc failure :seed seed :steps recorded))))

(deftest presses-pair-up-test
  (doseq [seed seeds]
    (let [failure (walk-seed seed)]
      (when failure
        (let [{shrunk :steps again :failure} (walk/shrink (:steps failure) replay)]
          (println (str "DMX FUZZ FAILURE, seed " seed " (DMX_FUZZ_SEED=" seed "), step " (:step failure) ":\n"
                        (first (:problems failure))
                        "\nShrunk to " (count shrunk) " steps"
                        (if again (str ", failing with: " (first (:problems again))) ", which didn't fail again when replayed")
                        ":\n" (pr-str shrunk)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))
