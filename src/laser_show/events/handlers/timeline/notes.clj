(ns laser-show.events.handlers.timeline.notes
  "MIDI note placeholders: a .mid file's notes into a show, a folder of
   tracks as one undo step (a chooser, the :midi-file/read effect, then
   :timeline/midi-loaded), and notes into clips where they are."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.presets :as presets]
            [laser-show.common.notice :as notice]
            [laser-show.common.text :as phrases]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(defn handle-import-midi
  "Opens a chooser of MIDI files for the show."
  [{:keys [show-id state]}]
  {:state state
   :fx/show-file-chooser {:title "Import MIDI Notes"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "MIDI files (.mid, .midi)"
                                               :extensions ["*.mid" "*.MID" "*.midi" "*.MIDI"]}]
                          :on-result {:event/type :timeline/midi-chosen :show-id show-id}}})

(defn handle-midi-chosen
  "Reads the file chosen; none when the chooser was cancelled."
  [{:keys [show-id file-path state]}]
  (cond-> {:state state}
    (string? file-path)
    (assoc :midi-file/read {:path file-path
                            :on-result {:event/type :timeline/midi-loaded :show-id show-id}})))

(defn- loaded-text
  [file-name tracks unclosed]
  (str "Imported " (phrases/count-text (transduce (map (comp count :notes)) + 0 tracks) "note" "notes")
       " on " (phrases/count-text (count tracks) "track" "tracks") " from " file-name "."
       (when (pos? unclosed)
         (str " " (phrases/count-text unclosed "note has" "notes have") " no end in it: run to the end of the file."))))

(defn handle-midi-loaded
  "The file's tracks in a new folder, selected in the sidebar, and a notice
   that says what came in, or why nothing did."
  [{:keys [show-id file-name tracks unclosed error state]}]
  (cond
    (some? error) (notice/show-notice state error :error)
    (empty? tracks) (notice/show-notice state (str file-name " has no notes in it.") :warning)
    :else
    (let [folder-id (random-uuid)
          result (tc/op-effects state show-id {:op :import-notes :folder-id folder-id :tracks tracks
                                               :name (str/replace file-name #"(?i)\.midi?$" "")})]
      (merge result
             (notice/show-notice (tc/select-track-in-sidebar (:state result) show-id folder-id)
                                 (loaded-text file-name tracks unclosed)
                                 (if (pos? unclosed) :warning :info))))))

(defn- clip-content
  [state {:keys [kind id params]}]
  (case kind
    :preset (when (contains? presets/presets-by-id id)
              (cue-chains/create-preset-instance id {:params params}))
    :grid (tc/grid-cue-content state id)
    nil))

(defn handle-convert-notes
  "Makes note placeholders clips of :item, a browser item (:kind :preset or
   :grid): the selected ones, or only :clip-id when it names one outside the
   selection. Keyframes become automation over the note's beats."
  [{:keys [show-id clip-id item state]}]
  (let [selection (tc/view-get state show-id :selection)
        ids (if (or (nil? clip-id) (contains? selection clip-id)) selection #{clip-id})]
    (if-let [content (clip-content state item)]
      (let [cue (shows/show-at state show-id)
            bpm (playback/cue-bpm cue (ex/bpm state))
            made (into {}
                       (comp (filter #(and (= :note (:type %)) (contains? ids (:id %))))
                             (map (fn [note]
                                    [(:id note)
                                     (keyframe-curves/item-converted
                                      (merge content (select-keys note [:timeline/start :timeline/duration]))
                                      bpm)])))
                       (:items cue))
            result (tc/op-effects state show-id {:op :convert-notes :contents (update-vals made :item)})
            text (keyframe-curves/notice-text (into #{} (mapcat :notes) (vals made)) bpm)]
        (cond-> result
          text (merge (notice/show-notice (:state result) text :info))))
      {:state state})))
