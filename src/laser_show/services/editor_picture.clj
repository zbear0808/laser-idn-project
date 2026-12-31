(ns laser-show.services.editor-picture
  "What the timeline editor's preview shows: its own show as a tick plays it, without the
   other cues that play, or the moment the cursor is at while it's stopped. Drawn on screen
   only: no engine reads it."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(def cannot-draw
  "What a pane says for a picture that failed."
  "Can't draw this moment")

(defn- selected-spans
  [show selection]
  (sort (for [clip (:items show)
              :when (contains? selection (:id clip))
              :let [start (cue-timing/finite (model/clip-start clip))
                    end (cue-timing/finite (model/clip-end clip))]
              :when (and start end)]
          [(double start) (double end)])))

(defn moment
  "The beat a stopped show show-id is drawn at: the editor's cursor, or the middle of the first
   selected clip while the cursor is outside them all and hasn't been moved since (:cursor-led?);
   the show's end at the latest."
  [state show-id]
  (let [show (shows/show-at state show-id)
        {:keys [cursor-beat cursor-led? selection]} (editor-defaults/view (get-in state [:ui :timeline-editor show-id]))
        cursor (cue-timing/finite-or cursor-beat 0.0)
        spans (selected-spans show selection)
        [start end] (first spans)]
    (playback/seek-beat show
                        (if (or cursor-led? (empty? spans) (some (fn [[s e]] (and (<= s cursor) (< cursor e))) spans))
                          cursor
                          (/ (+ start end) 2.0)))))

(defn- still-picture
  [state show-id inputs]
  (let [beat (moment state show-id)
        k (shows/play-key show-id)]
    (try
      (let [{:keys [cues preview]} (offline-render/still state k beat inputs (shows/play-opts state k))]
        (cond-> {:beat beat :cues cues :preview @preview}
          (empty? cues) (assoc :message "Nothing here")))
      (catch Throwable t
        {:beat beat :message cannot-draw :error t}))))

(defn picture
  "Show show-id alone, {:cues :preview}: as snapshot, a tick of the show clock, plays it, with
   :live?; else its moment in state, with the :beat, and a :message (and :error) in place of a
   picture. A still one has a drag's live edits, and is was until state, those or a fader changes."
  [state {:keys [cues routing]} show-id was]
  (let [k (shows/play-key show-id)
        own (filterv #(= k (:cell %)) cues)]
    (if (seq own)
      {:live? true
       :paused? (boolean (get-in state [:playback :active-cues k :paused?]))
       :cues own
       :preview (frame-service/preview-data own (frame-service/laser-frames own routing))}
      (let [inputs (offline-render/input-values state)
            edits (live-edits/entries)
            {was-state :state was-inputs :inputs was-edits :edits was-id :show-id} (:made-of was)]
        (if (and (identical? state was-state) (identical? edits was-edits) (= inputs was-inputs) (= show-id was-id))
          was
          (assoc (still-picture (:state (live-edits/render-state state edits (System/currentTimeMillis))) show-id inputs)
                 :made-of {:state state :edits edits :inputs inputs :show-id show-id}))))))
