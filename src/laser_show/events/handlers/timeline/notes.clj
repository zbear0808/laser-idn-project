(ns laser-show.events.handlers.timeline.notes
  "MIDI note placeholders: a .mid file's notes into a show, a folder of
   tracks as one undo step (a chooser, the :midi-file/read effect, then
   :timeline/midi-loaded), and what a note or a clip draws, replaced where it is."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.presets :as presets]
            [laser-show.common.notice :as notice]
            [laser-show.common.text :as phrases]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.events.helpers :as h]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))

(defn handle-import-midi
  "Opens a chooser of MIDI files for the show."
  [{:keys [show-id state]}]
  {:state state
   :fx/show-file-chooser {:title "Import MIDI Notes"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "MIDI files (.mid, .midi)"
                                               :extensions ["*.mid" "*.MID" "*.midi" "*.MIDI"]}]
                          :on-result (h/for-document {:event/type :timeline/midi-chosen :show-id show-id} state)}})

(defn handle-midi-chosen
  "Reads the file chosen; none when the chooser was cancelled, or New or Open
   replaced the show meanwhile."
  [{:keys [show-id file-path state] :as event}]
  (cond
    (not (h/same-document? state event)) {}
    (string? file-path) {:state state
                         :midi-file/read {:path file-path
                                          :on-result (h/for-document {:event/type :timeline/midi-loaded :show-id show-id} state)}}
    :else {:state state}))

(defn- loaded-text
  [file-name tracks unclosed]
  (str "Imported " (phrases/count-text (transduce (map (comp count :notes)) + 0 tracks) "note" "notes")
       " on " (phrases/count-text (count tracks) "track" "tracks") " from " file-name "."
       (when (pos? unclosed)
         (str " " (phrases/count-text unclosed "note has" "notes have") " no end in it: run to the end of the file."))))

(defn handle-midi-loaded
  "The file's tracks in a new folder, selected in the sidebar, and a notice
   that says what came in, or why nothing did; {} once New or Open replaced
   the show."
  [{:keys [show-id file-name tracks unclosed error state] :as event}]
  (cond
    (not (h/same-document? state event)) {}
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

(defn- contents-for
  [items content timing-keys bpm]
  (into {}
        (map (fn [item]
               [(:id item) (keyframe-curves/item-converted (merge content (select-keys item timing-keys)) bpm)]))
        items))

(defn- give-content
  [{:keys [show-id clip-id item state]} op takes-it? timing-keys]
  (if-let [content (clip-content state item)]
    (let [cue (shows/show-at state show-id)
          ids (region/clips-to-edit cue (tc/view-get state show-id :time-selection)
                                    (tc/view-get state show-id :selection) clip-id)
          bpm (playback/cue-bpm cue (ex/bpm state))
          made (contents-for (filter #(and (contains? ids (:id %)) (takes-it? %)) (:items cue)) content timing-keys bpm)
          result (tc/op-effects state show-id {:op op :contents (update-vals made :item)})
          text (keyframe-curves/notice-text (into #{} (mapcat :notes) (vals made)) bpm)]
      (cond-> result
        text (merge (notice/show-notice (:state result) text :info))))
    {:state state}))

(defn handle-convert-notes
  "Makes note placeholders clips of :item, a browser item (:kind :preset or
   :grid): those of region/clips-to-edit. Keyframes become automation over
   the note's beats."
  [event]
  (give-content event :convert-notes #(= :note (:type %)) [:timeline/start :timeline/duration]))

(defn handle-replace-content
  "Makes the clips of region/clips-to-edit draw :item, a browser item (:kind
   :preset or :grid), each where it is with its own colour, target and effects."
  [event]
  (give-content event :replace-content takes/makes-light?
                [:timeline/start :timeline/duration :timeline/offset]))
