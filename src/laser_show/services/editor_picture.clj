(ns laser-show.services.editor-picture
  "What the timeline editor's preview shows of a tick: its own show, without the other
   cues that play. Drawn on screen only: no engine reads it."
  (:require [laser-show.services.frame-service :as frame-service]
            [laser-show.timeline.shows :as shows]))

(defn picture
  "Show show-id alone as snapshot, a tick of the show clock, plays it: its :cues, and their
   :preview (frame-service/preview-data), nil when it doesn't play there."
  [{:keys [cues routing]} show-id]
  (let [k (shows/play-key show-id)
        own (filterv #(= k (:cell %)) cues)]
    {:cues own
     :preview (frame-service/preview-data own (frame-service/laser-frames own routing))}))
