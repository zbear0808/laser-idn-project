(ns laser-show.animation.fonts
  "The Text preset's stroke fonts by id: NewStroke, the default, with
   accents, Greek and Cyrillic, and the Hershey Simplex, Script and Duplex
   faces, printable ASCII only. Each glyph is {:advance :strokes}, x from
   its left edge and y up from the baseline, in units of which a capital is
   the font's cap-height tall. Pure."
  (:require [laser-show.animation.fonts.hershey-duplex :as duplex]
            [laser-show.animation.fonts.hershey-script :as script]
            [laser-show.animation.fonts.hershey-simplex :as simplex]
            [laser-show.animation.fonts.newstroke :as newstroke]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def fonts
  "Each font id to {:name :cap-height :glyphs}, :glyphs a map of character
   to glyph."
  {:newstroke {:name "NewStroke" :cap-height newstroke/cap-height :glyphs newstroke/glyphs}
   :simplex {:name "Simplex" :cap-height simplex/cap-height :glyphs simplex/glyphs}
   :script {:name "Script" :cap-height script/cap-height :glyphs script/glyphs}
   :duplex {:name "Duplex" :cap-height duplex/cap-height :glyphs duplex/glyphs}})

(def font-ids
  "The font ids in the order the Font choice lists them."
  [:newstroke :simplex :script :duplex])

(def default-font
  "The font of a Text item that names none, or one this build doesn't have."
  :newstroke)

(defn font-id
  "id when it names a font, else default-font: what a Text item's :font,
   missing or bad, reads as."
  [id]
  (if (contains? fonts id) id default-font))

(defn font-of
  "The font with id (font-id)."
  [id]
  (fonts (font-id id)))

(defn glyphs
  "The glyph map of the font with id (font-of)."
  [id]
  (:glyphs (font-of id)))

(defn cap-height
  "The cap height of the font with id (font-of), in its units."
  ^long [id]
  (long (:cap-height (font-of id))))
