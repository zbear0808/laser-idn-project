(ns laser-show.views.components.visual-editors.timeline.notes
  "What the clip menu, a drop and the inspector share about MIDI note placeholders and
   what a clip draws: which of a selection are notes, their text, and the events that
   make a note a clip or give a clip another look."
  (:require [clojure.string :as str]
            [laser-show.animation.presets :as presets]
            [laser-show.common.text :as phrases]))

(defn note?
  "Is item a MIDI note placeholder?"
  [item]
  (= :note (:type item)))

(defn selected-notes
  "The note placeholders of cue whose ids are in ids."
  [cue ids]
  (let [ids (set ids)]
    (filterv #(and (note? %) (contains? ids (:id %))) (:items cue))))

(defn note-text
  "A note's name, channel (from 1) and velocity: \"C4 · Ch 10 · Vel 100\",
   without what it doesn't hold as a whole number."
  [{:keys [midi] :as item}]
  (let [channel (phrases/whole-long (:channel midi))
        velocity (phrases/whole-long (:velocity midi))]
    (str/join " · " (cond-> [(or (phrases/own-name item) "Note")]
                      channel (conj (str "Ch " (inc channel)))
                      velocity (conj (str "Vel " velocity))))))

(defn convert-event
  "The event that makes the selected notes clips of item, a preset or a grid
   cue of the browser."
  [show-id item]
  {:event/type :timeline/convert-notes :show-id show-id :item (select-keys item [:kind :id :params])})

(defn replace-event
  "The event that makes the clips an edit of clip-id reaches draw item, a
   preset or a grid cue of the browser."
  [show-id clip-id item]
  {:event/type :timeline/replace-content :show-id show-id :clip-id clip-id :item (select-keys item [:kind :id :params])})

(defn becomes-clip?
  "Can a note or a clip become browser item, a preset or a grid cue?"
  [item]
  (contains? #{:preset :grid} (:kind item)))

(def preset-items
  "The browser item of each preset a note or a clip can become; an ILDA one
   needs a file, so it isn't here."
  (into []
        (comp (remove #(= :ilda (:category %)))
              (map (fn [{:keys [id name]}] {:kind :preset :id id :name name})))
        presets/all-presets))
