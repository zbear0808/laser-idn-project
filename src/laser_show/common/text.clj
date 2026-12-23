(ns laser-show.common.text
  "Text that views, subs and handlers share: counts with their noun, whole
   numbers, a number for a label, an item's own name, and who refers to
   something. Pure, so any layer may require it."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]))

(defn own-name
  "The :name an item was given, or nil for none, a blank one or one that isn't text."
  [{:keys [name]}]
  (when (and (string? name) (not (str/blank? name))) name))

(defn count-text
  "\"1 cue\", \"4 cues\": n and the noun one or many, as n takes."
  [n one many]
  (str n " " (if (= 1 n) one many)))

(defn whole-long
  "x as a long when it is a whole number a long holds, else nil: NaN, the
   infinities, a fraction and |x| past 2^63 (a bad saved value, review 04
   A1) are not whole, so a caller draws them as a fraction."
  [x]
  (when-let [d (cue-timing/finite x)]
    (let [d (double d)]
      (when (and (== d (Math/rint d))
                 (<= (double Long/MIN_VALUE) d)
                 (< d (double Long/MAX_VALUE)))
        (long d)))))

(defn number-text
  "x for a label: \"2\" when whole, else at most two places, \"2.5\",
   \"0.33\"; NaN and the infinities as Java writes them, \"Infinity\", and
   |x| past a long in full, \"100000000000000000000.0\"."
  [x]
  (if-let [n (whole-long x)]
    (str n)
    (str/replace (format "%.2f" (double x)) #"0$" "")))

(defn owners-text
  "\"2 cues\", \"1 effect cell\", \"2 cues, 1 effect cell and 1 show\": the
   cues, the effect cells and the shows that store a reference; nil for
   none."
  [cue-count cell-count show-count]
  (let [parts (cond-> []
                (pos? cue-count) (conj (count-text cue-count "cue" "cues"))
                (pos? cell-count) (conj (count-text cell-count "effect cell" "effect cells"))
                (pos? show-count) (conj (count-text show-count "show" "shows")))]
    (when (seq parts)
      (u/and-list parts))))

(defn parse-number-text
  "The number in a numeric field's text, clamped to min and max (each
   ignored when nil) and rounded to a long when int?; nil for text that isn't a
   finite number, or no text (a field's ActionEvent)."
  [text min max int?]
  (let [parsed (when (string? text) (parse-double text))
        clamped (when (cue-timing/finite parsed)
                  (cond-> (double parsed)
                    (number? min) (clojure.core/max (double min))
                    (number? max) (clojure.core/min (double max))))]
    (when (cue-timing/finite clamped)
      (if int? (Math/round (double clamped)) clamped))))
