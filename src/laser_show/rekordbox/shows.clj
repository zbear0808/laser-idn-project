(ns laser-show.rekordbox.shows
  "Where the shows a rekordbox track can match live, in one place: the
   rekordbox matcher (rekordbox.match) takes them as {show-key show}, and
   the CDJ connection (events.handlers.djlink/deck-show) and Settings' deck
   table read them through here.

   Today a show is a timeline cue in the grid, keyed by its [col row] cell
   ([:chains :cue-chains], animation.cue-chains/timeline-cue?). When the
   show library lands (plans/2026-11-25-timeline-shows/ S2: [:chains :shows],
   keyed by id), only this namespace changes."
  (:require [laser-show.animation.cue-chains :as cue-chains]))


(defn timeline-shows
  "The timeline cues in cue-chains ({[col row] cue}), as {[col row] cue}."
  [cue-chains]
  (into {} (filter (comp cue-chains/timeline-cue? val)) cue-chains))

(defn library
  "Every show in app state, as {show-key show}."
  [state]
  (timeline-shows (get-in state [:chains :cue-chains])))

(defn show-path
  "Path in app state of the show at show-key."
  [show-key]
  [:chains :cue-chains show-key])

(defn show-name
  "What to call the show at show-key in shows ({show-key show}): its name,
   else where it sits (\"Grid 3-2\", 1-based column-row). nil when there is
   no such show."
  [shows show-key]
  (when-let [show (get shows show-key)]
    (or (not-empty (:name show))
        (let [[col row] show-key]
          (str "Grid " (inc (long col)) "-" (inc (long row)))))))
