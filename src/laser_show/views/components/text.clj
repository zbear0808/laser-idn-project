(ns laser-show.views.components.text
  "Text the views share: ids, refs, counts and whole numbers as text, a label hidden while
   it has none (optional-label), and a combo-box's cells (cells)."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]))

(defn id-text
  "An id as part of a node id: a keyword's name, else the id as text."
  [id]
  (if (keyword? id) (name id) (str id)))

(defn ref-text
  "A ref as part of a node id: :all is all, :auto/left auto-left, :graphics
   graphics, :auto.laser/p1 auto-laser-p1."
  [ref]
  (if (keyword? ref)
    (str/replace (str (when-let [space (namespace ref)] (str space "-")) (name ref)) "." "-")
    (str ref)))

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

(defn optional-label
  "A :label showing text that takes no space while text is nil; props (its
   :id, :style-class …) are merged in."
  [text props]
  (merge {:fx/type :label
          :text (or text "")
          :visible (some? text)
          :managed (some? text)}
         props))

(defn cells
  "desc, a :combo-box, with describe (a fn of an item to its cell's props)
   as both its button cell and its list cells."
  [desc describe]
  (assoc desc
         :button-cell describe
         :cell-factory {:fx/cell-type :list-cell :describe describe}))
