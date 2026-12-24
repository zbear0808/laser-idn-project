(ns laser-show.views.components.text
  "Text the views share: ids and refs as part of a node id, a label hidden
   while it has none (optional-label), and a combo-box's items as text (combo).
   Counts and numbers as text are in laser-show.common.text."
  (:require [clojure.string :as str])
  (:import [clojure.lang IDeref]
           [javafx.util StringConverter]))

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

(defn optional-label
  "A :label showing text that takes no space while text is nil; props (its
   :id, :style-class …) are merged in."
  [text props]
  (merge {:fx/type :label
          :text (or text "")
          :visible (some? text)
          :managed (some? text)}
         props))

(defn- converter
  [text-of]
  (proxy [StringConverter IDeref] []
    (toString [item] (or (text-of item) (str item)))
    (fromString [_] nil)
    (deref [] text-of)
    (equals [other] (and (instance? (class this) other) (= text-of (deref other))))
    (hashCode [] (hash text-of))))

(defn combo
  "desc, a :combo-box, showing each item, and its value, as (text-of item), one it
   has no text for as (str item); a nil value shows its :prompt-text, or nothing. A
   render with an equal text-of leaves the shown cell alone."
  [desc text-of]
  (assoc desc :converter (converter text-of)))
