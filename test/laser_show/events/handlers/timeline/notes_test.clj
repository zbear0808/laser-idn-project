(ns laser-show.events.handlers.timeline.notes-test
  "A .mid file into a show and its notes into clips, through the timeline's
   event handler; the read effect on real files."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as kf]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.midi-sequence :as midi-sequence]
            [laser-show.timeline.model :as model])
  (:import [java.io File]))

(def ^:private show-id #uuid "00000000-0000-0000-0000-00000000f001")
(def ^:private grid-id #uuid "00000000-0000-0000-0000-00000000f002")

(def ^:private show
  (model/normalize-timeline-cue
   {:editor-type :timeline
    :tracks [{:id :t1 :type :track :name "Main"}]
    :items [{:id :old :type :preset :preset-id :circle :track-id :t1 :timeline/start 3.0 :timeline/duration 4.0}
            {:id :n1 :type :note :name "C4" :midi {:note 60 :channel 0 :velocity 90}
             :track-id :t1 :timeline/start 4.0 :timeline/duration 1.0}
            {:id :n2 :type :note :name "D4" :midi {:note 62 :channel 0 :velocity 90}
             :track-id :t1 :timeline/start 8.0 :timeline/duration 0.5}]}))

(defn- note-state [selection]
  (-> (domains/build-initial-state)
      (assoc-in [:chains :shows show-id] show)
      (assoc-in [:chains :cue-chains grid-id]
                {:name "Drop" :items [{:id :inner :type :preset :preset-id :wave :enabled? true :effects []}]})
      (assoc-in [:ui :timeline-editor show-id :selection] selection)))

(defn- send-event [state event]
  (handlers/handle-event (assoc event :show-id show-id :state state)))

(defn- notes-show [result] (get-in result [:state :chains :shows show-id]))

(defn- by-id [result id] (some #(when (= id (:id %)) %) (:items (notes-show result))))

(def ^:private square {:kind :preset :id :square})

(def ^:private two-tracks
  [{:name "Kick" :notes [{:name "C2" :timeline/start 0.0 :timeline/duration 0.5 :midi {:note 36 :channel 9 :velocity 100}}]}
   {:name "Lead" :notes [{:name "C4" :timeline/start 1.0 :timeline/duration 1.0 :midi {:note 60 :channel 0 :velocity 100}}]}])

(deftest import-asks-for-a-file-and-reads-it-test
  (let [state (note-state #{})
        chooser (:fx/show-file-chooser (send-event state {:event/type :timeline/import-midi}))]
    (is (= {:event/type :timeline/midi-chosen :show-id show-id} (:on-result chooser)))
    (is (= {:path "/x/song.mid" :on-result {:event/type :timeline/midi-loaded :show-id show-id}}
           (:midi-file/read (send-event state {:event/type :timeline/midi-chosen :file-path "/x/song.mid"}))))
    (is (not (contains? (send-event state {:event/type :timeline/midi-chosen :file-path nil}) :midi-file/read)))))

(deftest loaded-notes-go-in-a-folder-of-tracks-test
  (let [state (note-state #{:old})
        result (send-event state {:event/type :timeline/midi-loaded :file-name "song.MID" :tracks two-tracks :unclosed 0})
        after (notes-show result)
        folder (peek (:tracks after))
        added (drop (count (:items show)) (:items after))]
    (is (= ["song" ["Kick" "Lead"]] [(:name folder) (mapv :name (:items folder))]))
    (is (= [["C2" :note 0.0 0.5] ["C4" :note 1.0 1.0]]
           (mapv (juxt :name :type :timeline/start :timeline/duration) added)))
    (is (= (mapv :id (:items folder)) (mapv :track-id added)))
    (is (= after (model/normalize-timeline-cue after)))
    (is (= (:items show) (take (count (:items show)) (:items after))) "nothing there before changes")
    (is (nil? (:timeline/tempo-bpm after)) "the show's tempo is its own")
    (is (= #{(:id folder)} (get-in result [:state :list-ui [:timeline-tracks show-id] :selected-ids])))
    (is (= "Import MIDI Notes" (:history/description result)))
    (is (= [:info "Imported 2 notes on 2 tracks from song.MID."]
           ((juxt :level :text) (get-in result [:state :ui :notice]))))))

(deftest loaded-says-what-is-wrong-test
  (let [state (note-state #{})
        loaded (fn [m] (send-event state (assoc m :event/type :timeline/midi-loaded :file-name "song.mid")))
        level-of #(get-in % [:state :ui :notice :level])]
    (doseq [[level m] {:error {:error "song.mid isn't a MIDI file this app can read."}
                       :warning {:tracks [] :unclosed 0}}
            :let [result (loaded m)]]
      (is (= level (level-of result)))
      (is (= show (notes-show result)))
      (is (nil? (:history/description result))))
    (let [result (loaded {:tracks two-tracks :unclosed 1})]
      (is (= :warning (level-of result)))
      (is (str/includes? (get-in result [:state :ui :notice :text]) "1 note has no end")))))

(deftest a-note-becomes-a-clip-where-it-is-test
  (let [result (send-event (note-state #{:n1}) {:event/type :timeline/convert-notes :item square})
        clip (by-id result :n1)]
    (is (= [:preset :square :t1 4.0 1.0]
           ((juxt :type :preset-id :track-id :timeline/start :timeline/duration) clip)))
    (is (not-any? #(contains? clip %) [:name :midi]) "it shows the preset's name")
    (is (= :note (:type (by-id result :n2))))
    (is (= #{:n1} (get-in result [:state :ui :timeline-editor show-id :selection])))
    (is (= "Convert Notes to Clips" (:history/description result)))
    (is (= [[3.0 1.0] [5.0 2.0]]
           (sort (map (juxt :timeline/start :timeline/duration) (filter #(= :circle (:preset-id %)) (:items (notes-show result))))))
        "the clip under it is cut, as under an added clip")))

(deftest which-notes-convert-test
  (let [converted (fn [selection clip-id]
                    (let [result (send-event (note-state selection)
                                             (cond-> {:event/type :timeline/convert-notes :item square}
                                               clip-id (assoc :clip-id clip-id)))]
                      (set (filter #(= :square (:preset-id (by-id result %))) [:old :n1 :n2]))))]
    (is (= #{:n1 :n2} (converted #{:old :n1 :n2} nil)) "the selection's notes, never its clips")
    (is (= #{:n1 :n2} (converted #{:n1 :n2} :n1)) "dropped on a selected note: all of them")
    (is (= #{:n2} (converted #{:n1} :n2)) "dropped on another: that one")
    (is (= #{} (converted #{} nil)))))

(deftest grid-cue-notes-hold-their-own-copies-test
  (let [result (send-event (note-state #{:n1 :n2}) {:event/type :timeline/convert-notes :item {:kind :grid :id grid-id}})
        clips (mapv #(by-id result %) [:n1 :n2])]
    (is (= [[:group "Drop"] [:group "Drop"]] (mapv (juxt :type :name) clips)))
    (is (= [:wave :wave] (mapv #(get-in % [:items 0 :preset-id]) clips)))
    (is (= 3 (count (into #{:inner} (map #(get-in % [:items 0 :id])) clips))))))

(deftest a-grid-cues-keyframes-become-automation-over-each-note-test
  (let [scale {:id :e :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
               :keyframe-modulator (assoc kf/default-config
                                          :enabled? true :loop-mode :loop :period 0.5
                                          :keyframes [{:position 0.0 :params {:x-scale 1.0} :interpolation :linear}
                                                      {:position 1.0 :params {:x-scale 2.0} :interpolation :linear}])}
        convert (fn [effect]
                  (send-event (assoc-in (note-state #{:n1 :n2}) [:chains :cue-chains grid-id :items 0 :effects] [effect])
                              {:event/type :timeline/convert-notes :item {:kind :grid :id grid-id}}))
        effect-of (fn [result id] (get-in (by-id result id) [:items 0 :effects 0]))
        result (convert scale)]
    (is (not-any? #(contains? (effect-of result %) :keyframe-modulator) [:n1 :n2]))
    (is (= [1.0 0.5] (mapv #(first (peek (get-in (effect-of result %) [:automation :x-scale]))) [:n1 :n2]))
        "each to its own note's end")
    (is (nil? (get-in result [:state :ui :notice])))
    (is (= "Some keyframes stayed keyframes: they restart on a press."
           (get-in (convert (assoc-in scale [:keyframe-modulator :restart-on] :hit)) [:state :ui :notice :text])))))

(deftest what-cant-be-a-clip-changes-nothing-test
  (let [state (note-state #{:n1})]
    (doseq [item [{:kind :effect :id :scale} {:kind :preset :id :no-such-preset} {:kind :grid :id show-id} {}]]
      (is (identical? state (:state (send-event state {:event/type :timeline/convert-notes :item item}))) (pr-str item)))))

(deftest a-note-takes-no-effect-test
  (let [state (note-state #{:n1})]
    (is (identical? state (:state (send-event state {:event/type :timeline/add-effect-to-item
                                                     :item-id :scale :target-item-id :n1}))))))

(defn- read-result [^File file]
  (let [answered (promise)]
    (@#'events/effect-midi-file-read {:path (.getPath file) :on-result {:event/type :timeline/midi-loaded :show-id show-id}}
                                     #(deliver answered %))
    (deref answered 10000 ::timed-out)))

(deftest read-effect-answers-with-the-notes-or-why-not-test
  (test-files/with-temp-dir "midi-read"
    (fn [^File dir]
      (let [good (midi-sequence/write-midi!
                  (midi-sequence/midi-sequence [[[:name "Kick"] [:on 0 9 36 100] [:off 240 9 36]]])
                  (File. dir "song.mid"))
            bad (File. dir "bad.mid")]
        (spit bad "not a MIDI file")
        (is (= {:event/type :timeline/midi-loaded :show-id show-id :file-name "song.mid" :unclosed 0
                :tracks [{:name "Kick" :notes [{:name "C2" :timeline/start 0.0 :timeline/duration 0.5
                                                :midi {:note 36 :channel 9 :velocity 100}}]}]}
               (read-result good)))
        (is (= "bad.mid isn't a MIDI file this app can read." (:error (read-result bad))))
        (is (str/starts-with? (:error (read-result (File. dir "gone.mid"))) "Couldn't read "))))))
