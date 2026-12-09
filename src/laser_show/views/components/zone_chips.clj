(ns laser-show.views.components.zone-chips
  "Small shared parts of the zone pickers and the two group tabs: the lock
   on All and the automatic groups, and the marks that say how a laser is in
   a group."
  (:require [clj-font-awesome.core :as fa]
            [clj-font-awesome.fonts :as fa-fonts]))

(defn locked?
  "Is a target group (subs/target-groups) built in: All, an automatic group
   or a laser's own? Those can't be renamed, deleted or ticked."
  [group]
  (contains? #{:all :auto :laser} (:kind group)))

(defn lock-graphic
  "A small lock for a built-in group's list cell or menu item, else nil. A
   plain Text node, not a label, so the cell's own text stays the one a
   lookup of .text finds."
  [group]
  (when (locked? group)
    {:fx/type :text
     :text (fa/unicode! :lock :solid)
     :font (fa-fonts/font :solid 9)
     :fill "#808080"}))

(def ^:private mark-glyphs
  {:whole "■" :left-half "◧" :right-half "◨" :member "■" :not-member "□" :excluded "×" :off "–" :not-in "·"})

(defn member-mark
  "How a laser is in a group, as both tabs show it (subs/rig-matrix): ■ whole
   (or a member of your group), ◧ its left half, ◨ its right half, □ not in
   your group, × excluded from All, – off, · not in an automatic group."
  [mark]
  (get mark-glyphs mark ""))
