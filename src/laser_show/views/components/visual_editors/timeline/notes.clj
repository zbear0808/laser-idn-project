(ns laser-show.views.components.visual-editors.timeline.notes
  "What the clip menu and the inspector share about MIDI note placeholders:
   which of a selection are notes, their text, and the events that make them clips."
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

(defn becomes-clip?
  "Can a note become browser item, a preset or a grid cue?"
  [item]
  (contains? #{:preset :grid} (:kind item)))

(defn preset-events
  "[preset-id name event] of each preset the selected notes can become; an
   ILDA one needs a file, so it isn't here."
  [show-id]
  (into []
        (comp (remove #(= :ilda (:category %)))
              (map (fn [{:keys [id name]}] [id name (convert-event show-id {:kind :preset :id id})])))
        presets/all-presets))
