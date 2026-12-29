(ns laser-show.vibes.engine-soak-test
  "The fuzz's walk for 200,000 events (VIBE_SOAK_EVENTS, VIBE_SOAK_SEED):
   every invariant, bounded memory, and the last 1,000 presses no more than 3
   times as costly as the first. ^:performance: clj -M:<platform>:test-timing soak."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.events.core :as events]
            [laser-show.vibes.engine-fuzz-test :as fuzz])
  (:import [java.util ArrayList SplittableRandom]))

(def ^:private events-to-walk
  (or (some-> (System/getenv "VIBE_SOAK_EVENTS") parse-long) 200000))

(def ^:private seed
  (or (some-> (System/getenv "VIBE_SOAK_SEED") parse-long) 20261119))

(defn- size
  [state]
  (let [rt (:vibe-runtime state)]
    {:bags (count (:bags rt)) :voices (count (:voices rt)) :held (count (:held rt)) :duck (count (:duck rt))
     :fx-on (count (:fx-on rt)) :intents (count (get-in state [:playback :active-cues]))
     :pulses (count (get-in state [:playback :pulses])) :undo (count (get-in state [:history :undo-stack]))
     :printed (count (pr-str rt))}))

(def ^:private bag-roles [:hit :accent])

(defn- bounds
  [state]
  {:bags (* (count bag-roles) (count (get-in state [:config :vibes :library]))) :voices 4 :held 4 :duck 3 :fx-on 3 :intents 14 :pulses 5 :undo 50 :printed 12000})

(defn- median [xs]
  (let [v (vec (sort xs))]
    (when (seq v) (nth v (quot (count v) 2)))))

(deftest ^:performance engine-soak-test
  (let [rng (SplittableRandom. (long seed))
        start (fuzz/new-world)
        press-ns (ArrayList.)
        started (System/nanoTime)]
    (loop [world start
           i 0
           maxima {}]
      (if (< i events-to-walk)
        (let [[step dt] (fuzz/random-step rng world)
              _ (when (= :vibe/press (get-in step [:event :event/type]))
                  (let [e (assoc (:event step) :state (:state world) :time (long (+ (:now world) dt)))
                        t0 (System/nanoTime)]
                    (events/handle-event-pipeline e)
                    (.add press-ns (- (System/nanoTime) t0))))
              [world' problems] (fuzz/take-step world step dt)]
          (when (zero? (mod (inc i) 20000))
            (println (format "soak: %,d of %,d events, %.0f s" (inc i) events-to-walk (/ (- (System/nanoTime) started) 1e9))))
          (if-let [problems (seq (remove nil? problems))]
            (is false (str "seed " seed ", step " i ": " (first problems)))
            (recur world' (inc i) (merge-with max maxima (size (:state world'))))))
        (let [presses (vec press-ns)
              first-k (median (take 1000 presses))
              last-k (median (take-last 1000 presses))]
          (println (format "soak: %,d events in %.0f s, seed %d; %,d presses, median %.1f µs (first 1,000) and %.1f µs (last 1,000); at most %s"
                           events-to-walk (/ (- (System/nanoTime) started) 1e9) seed (count presses)
                           (/ first-k 1e3) (/ last-k 1e3) (pr-str maxima)))
          (doseq [[k ceiling] (bounds (:state start))]
            (is (<= (get maxima k 0) ceiling) (str k " grew to " (get maxima k) ", past " ceiling)))
          (is (<= 2000 (count presses)) "enough presses to compare")
          (is (<= last-k (* 3 first-k)) (str "the last 1,000 presses cost " last-k " ns, the first " first-k)))))))
