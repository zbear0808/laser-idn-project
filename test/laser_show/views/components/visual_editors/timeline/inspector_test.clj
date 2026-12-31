(ns laser-show.views.components.visual-editors.timeline.inspector-test
  "The inspector's number fields as descriptions: what each one's
   :on-commit sends for what was typed, applied to a show with the model's
   ops, no JavaFX."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector]
            [laser-show.views.components.visual-editors.timeline.loop-range :as loop-range]))

(def ^:private show-id :s1)

(def ^:private cue
  (model/normalize-timeline-cue
   {:editor-type :timeline
    :tracks [{:id :t1 :type :track}]
    :items [{:id :a :type :preset :preset-id :circle :timeline/start 1.0 :timeline/duration 4.0 :track-id :t1}]
    :loop {:enabled? false :start 2.0 :duration 4.0}
    :timeline/tempo-bpm 120.0}))

(defn- clip-fields []
  (#'inspector/clip-section {:show-id show-id :tracks (:tracks cue)} (first (:items cue))))

(defn- field
  [desc id]
  (some #(when (and (map? %) (= id (:id %))) %) (tree-seq coll? seq desc)))

(defn- sent
  [desc id typed]
  ((:on-commit (field desc id)) typed))

(deftest clip-start-sends-where-the-clip-starts-test
  (let [event (sent (clip-fields) "timeline-clip-start" "3")
        twice (-> cue (model/apply-op (:op event)) (model/apply-op (:op event)))]
    (is (= [:timeline/apply-op show-id] [(:event/type event) (:show-id event)]))
    (is (= 3.0 (model/clip-start (first (:items twice)))) "at 3, once or twice")
    (is (= 4.0 (model/clip-length (first (:items twice)))) "its length kept")))

(deftest number-fields-refuse-what-isnt-a-finite-number-test
  (let [timeline (#'inspector/timeline-section {:show-id show-id :cue cue :global-bpm 120.0})
        clip (clip-fields)]
    (doseq [[desc id] [[timeline "timeline-length"] [timeline "timeline-tempo-bpm"]
                       [clip "timeline-clip-start"] [clip "timeline-clip-length"]]
            typed ["NaN" "Infinity" "-Infinity" "1e999" "soon" ""]]
      (is (nil? (sent desc id typed)) (str id " sends nothing for " (pr-str typed))))
    (is (nil? (sent timeline "timeline-tempo-bpm" "120")) "the value it shows already")
    (is (= {:op :set-length :beats takes/min-clip-length :snap? false} (:op (sent timeline "timeline-length" "0"))) "below its floor: the floor")
    (is (= {:op :set-length :beats 24.0 :snap? false} (:op (sent timeline "timeline-length" "24"))))
    (is (= {:op :set-tempo :bpm 128.0} (:op (sent timeline "timeline-tempo-bpm" "128"))))))

(deftest loop-range-typed-keeps-the-loop-inside-the-show-test
  (doseq [[typed loop-after] [["9-12" [32.0 48.0]]
                              ["9.3–12.2" [34.0 46.0]]
                              ["61–70" [240.0 256.0]]
                              ["65–70" nil]
                              ["12–9" nil]
                              ["soon" nil]]
          loop-was [nil {:start 0.0 :duration 256.0} {:start 0.0 :duration 16.0} {:start 32.0 :duration 40.0}]
          enabled? [true false]]
    (let [show (cond-> (assoc (dissoc cue :loop) :timeline/length 256.0)
                 loop-was (assoc :loop (assoc loop-was :enabled? enabled?)))
          state (assoc-in (desc/starter-state) (shows/show-path show-id) show)
          event ((:on-commit (loop-range/loop-range-field {:fx/context (desc/context state) :id "range" :show-id show-id})) typed)
          after (when event (model/loop-inside show (model/apply-op show (:op event))))]
      (is (= loop-after (model/loop-brace after)) (str typed " over " (pr-str loop-was)))
      (when (and event loop-was)
        (is (= enabled? (:enabled? (:loop after))) "Loop stays on or off")))))

(deftest start-then-length-before-a-render-keeps-the-typed-length-test
  (let [fields (clip-fields)
        start (sent fields "timeline-clip-start" "3")
        length (sent fields "timeline-clip-length" "2")
        clip (first (:items (-> cue (model/apply-op (:op start)) (model/apply-op (:op length)))))]
    (is (= [3.0 2.0] [(model/clip-start clip) (model/clip-length clip)]))))

(deftest several-clips-panel-test
  (let [show (update cue :items conj {:id :b :type :preset :preset-id :circle :track-id :t1 :params {:red 0.0 :radius 0.9}
                                      :timeline/start 8.0 :timeline/duration 2.0})
        ids #{:a :b}
        panel (inspector/inspector {:show-id show-id :cue show :tracks (:tracks show) :global-bpm 120.0
                                    :target (inspector/selection-target show ids nil)})
        length (sent panel "timeline-clips-length" "4")
        settings (some #(when (:settings %) (:settings %)) (tree-seq coll? seq panel))]
    (is (= "Mixed" (:text (field panel "timeline-clips-length"))))
    (is (= {:event/type :timeline/apply-op :show-id show-id :op {:op :trim-end :clip-ids ids :length 4.0 :snap? false}} length)
        "the first clip's own length is an edit: the other has another")
    (is (= [[4.0 4.0] nil] [(map model/clip-length (:items (model/apply-op show (:op length))))
                            (sent (inspector/inspector {:show-id show-id :cue (model/apply-op show (:op length)) :tracks (:tracks show)
                                                        :global-bpm 120.0 :target {:kind :clips :ids ids}})
                                  "timeline-clips-length" "4")])
        "then both have it, and typing it again is no edit")
    (is (= {:event/type :timeline/update-clip-color :show-id show-id :clip-ids ids} (:event (field panel "timeline-clips-color"))))
    (is (true? (:mixed? (field panel "timeline-clips-color"))))
    (is (= {:event/type :timeline/set-clip-target :show-id show-id :clip-ids ids} (:on-set (field panel "target-chip-clips"))))
    (is (= [ids #{:radius}] ((juxt :ids :mixed) settings)))))

(deftest contents-test
  (let [preset (fn [id track start & {:as more}]
                 (merge {:id id :type :preset :preset-id :circle :track-id track :timeline/start start :timeline/duration 1.0} more))
        inside (fn [id & {:as more}] (merge {:id id :type :preset :preset-id :circle :params {}} more))
        show (-> (model/normalize-timeline-cue
                  {:editor-type :timeline
                   :tracks [{:id :sides :type :group :name "Sides"
                             :items [{:id :left :type :track :name "Left"}
                                     {:id :middle :type :group :name "Middle" :items [{:id :m1 :type :track} {:id :m2 :type :track}]}]}
                            {:id :empty :type :track :name "Empty"}]
                   :items [(preset :late :left 40.0 :muted? true)
                           (preset :early :left 32.0 :name "Rising line")
                           {:id :p :type :press :role :hit :track-id :left :timeline/start 33.0 :timeline/duration 0.5}
                           {:id :n :type :note :track-id :left :timeline/start 34.0 :timeline/duration 0.5}
                           {:id :drop :type :group :name "Drop" :track-id :m1 :timeline/start 0.0 :timeline/duration 4.0
                            :items [(inside :c) (inside :s :preset-id :square :enabled? false)
                                    {:id :g :type :group :name "Beams" :items [(inside :b1) (inside :b2)]}]}]})
                 (model/apply-op {:op :add-take :track-id :left :take {:id :k1 :span [60.0 64.0] :quiet {}
                                                                       :items [(preset :v1 :left 60.0)]}}))
        listed (fn [selection track] (inspector/contents show (inspector/selection-target show selection track)))
        main-left (count (filter #(and (= :left (:track-id %)) (nil? (:take-id %)) (takes/makes-light? %)) (:items show)))]
    (is (= {:kind :cues :total 3
            :rows [{:id :c :name "Circle" :off? false :opens? true}
                   {:id :s :name "Square" :off? true :opens? true}
                   {:id :g :name "Beams" :off? false :opens? false :holds "2 cues"}]}
           (listed #{:drop} :m1)) "a grid cue's own items, off ones said so, a group in it one row")
    (let [{:keys [kind total rows]} (listed #{} :left)]
      (is (= [:clips main-left main-left] [kind total (count rows)]))
      (is (= [{:id :early :name "Rising line" :start 32.0 :at "9.1.1" :off? false}
              {:id :late :name "Circle" :start 40.0 :at "11.1.1" :off? true}]
             (vec (take 2 rows))) "by start, not as saved")
      (is (not-any? #{:v1 :p :n} (map :id rows)) "no take lane's clip, press or note"))
    (is (= {:kind :tracks :total 2
            :rows [{:id :left :name "Left" :holds (str main-left " clips")} {:id :middle :name "Middle" :holds "2 tracks"}]}
           (listed #{} :sides)) "a folder's own tracks and folders")
    (is (= {:kind :clips :total 0 :rows []} (listed #{} :empty)))
    (doseq [[kind text] [[:clips "and 5 more, on the track"] [:cues "and 5 more"]]]
      (is (= text (:text (field (#'inspector/contents-body {:held {:kind kind :total 105 :rows (mapv (fn [i] {:id i :name "Circle"}) (range 105))}})
                                "timeline-contents-more")))))
    (doseq [selection [#{:early} #{:p} #{:early :late} #{}]]
      (is (nil? (listed selection nil)) (pr-str selection)))))

(def ^:private take-cue
  (-> (model/normalize-timeline-cue
       {:editor-type :timeline :tracks [{:id :t1 :type :track}]
        :items [{:id :p :type :press :role :hit :track-id :t1 :timeline/start 9.0 :timeline/duration 0.5}
                {:id :b :type :blackout :track-id :t1 :timeline/start 9.0 :timeline/duration 1.0}]})
      (model/apply-op {:op :add-take :track-id :t1 :take {:id :k1 :span [0.0 8.0]
                           :items [{:id :v1 :type :preset :preset-id :square :timeline/start 1.0 :timeline/duration 1.0}]}})))

(deftest selection-target-kinds-test
  (doseq [[id kind] [[:p :press] [:b :blackout] [:v1 :clip]]]
    (is (= kind (:kind (inspector/selection-target take-cue #{id} nil))) (str id))))

(deftest note-section-names-the-note-and-converts-it-test
  (let [note {:id :n :type :note :name "C4" :midi {:note 60 :channel 9 :velocity 100}
              :track-id :t1 :timeline/start 9.0 :timeline/duration 1.0}
        note-cue (update cue :items conj note)
        shown (fn [selection browser-selected]
                (let [target (inspector/selection-target note-cue selection nil)]
                  (inspector/inspector {:show-id show-id :cue note-cue :tracks (:tracks note-cue) :target target
                                        :global-bpm 120.0 :browser-selected browser-selected})))
        button #(field % "timeline-convert-notes")
        square {:kind :preset :id :square :name "Square"}]
    (is (= "C4 · Ch 10 · Vel 100" (:text (field (shown #{:n} nil) "timeline-note-text"))))
    (is (= ["Convert 1 Note" true] ((juxt :text :disable) (button (shown #{:n} nil)))))
    (is (= ["Convert 1 Note to Square" false {:event/type :timeline/convert-notes :show-id show-id
                                              :item {:kind :preset :id :square}}]
           ((juxt :text :disable :on-action) (button (shown #{:n} square)))))
    (is (= "Convert 1 Note to Square" (:text (button (shown #{:a :n} square)))) "clips and a note: the note")
    (is (nil? (button (shown #{:a} square))))))

(deftest clip-take-label-test
  (let [copy (some #(when (:take/source %) %) (:items take-cue))
        text (fn [item] (:text (field (#'inspector/clip-section {:show-id show-id :tracks (:tracks take-cue)} item)
                                      "timeline-clip-take")))]
    (is (= "On Take 1" (text (some #(when (= :v1 (:id %)) %) (:items take-cue)))))
    (is (= "From Take 1" (text copy)))
    (is (nil? (field (clip-fields) "timeline-clip-take")) "a clip no take holds says nothing")))

(deftest timeline-section-counts-main-clips-and-takes-test
  (is (re-find #"^3 clips · 1 take · "
               (:text (field (#'inspector/timeline-section {:show-id show-id :cue take-cue :global-bpm 120.0})
                             "timeline-summary")))))

(deftest a-bad-saved-timecode-start-shows-as-zero-test
  (let [start-text (fn [c] (:text (field (#'inspector/timeline-section {:show-id show-id :cue c :global-bpm 120.0})
                                         "timeline-tc-start")))
        zero (start-text cue)]
    (is (= zero (start-text (assoc cue :timeline/tc-start "1:00"))) "a text start (tc/tc-start: nil), no throw")
    (is (= zero (start-text (assoc cue :timeline/tc-start ##NaN))))
    (is (not= zero (start-text (assoc cue :timeline/tc-start 3600.0))))))

(deftest every-timecode-problem-has-words-test
  (doseq [reason [:no-bpm :bad-start :empty]]
    (is (string? (#'inspector/tc-problem-text {:reason reason} nil)) (str reason)))
  (is (= "Its timecode start can't be read: set it again to follow timecode."
         (#'inspector/tc-problem-text {:reason :bad-start} nil))))

(deftest timecode-start-sends-only-timecode-test
  (let [timeline (#'inspector/timeline-section {:show-id show-id :cue cue :global-bpm 120.0})]
    (doseq [typed ["soon" "" "10" "00:00:10" "NaN"]]
      (is (nil? (sent timeline "timeline-tc-start" typed)) (str "nothing for " (pr-str typed))))
    (is (= {:event/type :timeline/apply-op :show-id show-id :op {:op :set-tc-start :seconds 10.0}}
           (sent timeline "timeline-tc-start" "00:00:10:00")))
    (is (= {:op :set-tc-start :seconds 3600.0} (:op (sent timeline "timeline-tc-start" "01:00:00:00"))))))

(deftest frame-rate-combo-sends-the-show-and-its-pick-test
  (let [combo (field (#'inspector/timeline-section {:show-id show-id :cue cue :global-bpm 120.0}) "timeline-tc-fps")]
    (is (= 30 (:value combo)))
    (is (= {:event/type :timeline/set-tc-fps :show-id show-id} (:on-value-changed combo))
        "an event map: the handler reads the pick from :fx/event and the show's rate from state")))
