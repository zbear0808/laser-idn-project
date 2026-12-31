(ns laser-show.timeline.bars
  "Beats as the bars an operator says. A range \"9–12\" is the start of bar 9 to the
   end of bar 12. A place is bar[.beat[.sixteenth]], each from 1, and a range includes
   the last one it names. Pure."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const per-beat 4)

(def ^:private ^:const per-bar (* per-beat (long cue-timing/beats-per-bar)))

(def ^:private ^:const last-sixteenth 1e12)

(defn- sixteenth
  ^long [beats]
  (Math/round (Math/clamp (* (double per-beat) (double beats)) 0.0 last-sixteenth)))

(defn- depth
  ^long [^long at]
  (cond (zero? (rem at per-bar)) 1
        (zero? (rem at per-beat)) 2
        :else 3))

(defn- place
  [^long at ^long depth]
  (str/join "." (take depth [(inc (quot at per-bar))
                             (inc (quot (rem at per-bar) per-beat))
                             (inc (rem at per-beat))])))

(defn bar-beat-sub
  "The sixteenth beats is in, as the readouts write it: bar.beat.sixteenth, rounded down
   where a range takes the nearest."
  [beats]
  (place (long (Math/floor (* (double per-beat) (max 0.0 (double beats))))) 3))

(defn- length-at
  ^long [^long depth]
  (case depth 1 per-bar 2 per-beat 1))

(defn range-text
  "The beats from start to end as a range, \"9–12\", \"9\" for one bar or \"9.3–12.2\"; one
   off the sixteenths as the nearest, a sixteenth at least."
  [start end]
  (let [s (sixteenth start)
        e (max (inc s) (sixteenth end))
        end-depth (depth e)
        same-bar? (= (quot s per-bar) (quot (dec e) per-bar))]
    (if (= (- e s) (length-at end-depth))
      (place s end-depth)
      (str (place s (depth s)) "–"
           (place (dec e) (if same-bar? (max end-depth (depth s)) end-depth))))))

(defn range-name
  "range-text in a sentence: \"bars 9–12\", \"bar 9\"."
  [start end]
  (let [text (range-text start end)]
    (str (if (str/includes? text "–") "bars " "bar ") text)))

(def ^:private place-pattern "(\\d{1,6})(?:\\.([1-4])(?:\\.([1-4]))?)?")

(def ^:private range-pattern
  (re-pattern (str "\\s*" place-pattern "(?:\\s*[-–—]\\s*" place-pattern ")?\\s*")))

(defn- named-sixteenths
  [[bar beat sub]]
  (let [depth (cond sub 3 beat 2 :else 1)
        [bar beat sub] (map parse-long [bar (or beat "1") (or sub "1")])
        start (+ (* per-bar (dec (long bar))) (* per-beat (dec (long beat))) (dec (long sub)))]
    (when (pos? (long bar))
      [start (+ start (length-at depth))])))

(defn parse-range
  "[start end] in beats of a range typed as range-text writes it, any dash and the spaces
   around it allowed; nil for anything else, or an end before its start."
  [text]
  (when-let [[_ & places] (re-matches range-pattern (str text))]
    (let [[from to] (split-at 3 places)
          [s e] (named-sixteenths from)
          [_ e] (if (first to) (named-sixteenths to) [s e])]
      (when (and s e (< (long s) (long e)))
        [(/ (double s) per-beat) (/ (double e) per-beat)]))))
