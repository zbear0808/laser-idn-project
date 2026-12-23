(ns laser-show.views.components.text
  "Text the views share: ids and refs as part of a node id, an item's own name, a
   label hidden while it has none (optional-label), and a combo-box's cells (cells).
   Counts and numbers as text are in laser-show.common.text."
  (:require [clojure.string :as str]))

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

(defn own-name
  "The :name an item was given, or nil for none, a blank one or one that isn't text."
  [{:keys [name]}]
  (when (and (string? name) (not (str/blank? name))) name))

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
