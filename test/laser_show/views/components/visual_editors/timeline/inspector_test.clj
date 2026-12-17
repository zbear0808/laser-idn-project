(ns laser-show.views.components.visual-editors.timeline.inspector-test
  "The inspector's number fields as descriptions: what each one's
   :on-commit sends for what was typed, applied to a show with the model's
   ops, no JavaFX."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.timeline.model :as model]
[laser-show.timeline.takes :as takes]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector]))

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
                       [timeline "timeline-loop-start"] [timeline "timeline-loop-length"]
                       [clip "timeline-clip-start"] [clip "timeline-clip-length"]]
            typed ["NaN" "Infinity" "-Infinity" "1e999" "soon" ""]]
      (is (nil? (sent desc id typed)) (str id " sends nothing for " (pr-str typed))))
    (is (nil? (sent timeline "timeline-tempo-bpm" "120")) "the value it shows already")
    (is (= {:op :set-loop :start 0.0} (:op (sent timeline "timeline-loop-start" "-3"))) "below its floor: the floor")
    (is (= {:op :set-loop :duration takes/min-clip-length} (:op (sent timeline "timeline-loop-length" "0"))))
    (is (= {:op :set-length :beats 24.0 :snap? false} (:op (sent timeline "timeline-length" "24"))))
    (is (= {:op :set-tempo :bpm 128.0} (:op (sent timeline "timeline-tempo-bpm" "128"))))))

(deftest start-then-length-before-a-render-keeps-the-typed-length-test
  (let [fields (clip-fields)
        start (sent fields "timeline-clip-start" "3")
        length (sent fields "timeline-clip-length" "2")
        clip (first (:items (-> cue (model/apply-op (:op start)) (model/apply-op (:op length)))))]
    (is (= [3.0 2.0] [(model/clip-start clip) (model/clip-length clip)]))))

(def ^:private take-cue
  (-> (model/normalize-timeline-cue
       {:editor-type :timeline :tracks [{:id :t1 :type :track}]
        :items [{:id :p :type :press :role :hit :track-id :t1 :timeline/start 9.0 :timeline/duration 0.5}
                {:id :c :type :automation :slot :slider-1 :name "Intensity" :track-id :t1 :timeline/start 9.0 :timeline/duration 4.0}
                {:id :b :type :blackout :track-id :t1 :timeline/start 9.0 :timeline/duration 1.0}]})
      (model/apply-op {:op :add-take :track-id :t1 :take {:id :k1 :span [0.0 8.0]
                           :items [{:id :v1 :type :preset :preset-id :square :timeline/start 1.0 :timeline/duration 1.0}]}})))

(deftest selection-target-kinds-test
  (doseq [[id kind] [[:p :press] [:c :automation] [:b :blackout] [:v1 :clip]]]
    (is (= kind (:kind (inspector/selection-target take-cue #{id} nil))) (str id))))

(deftest clip-take-label-test
  (let [copy (some #(when (:take/source %) %) (:items take-cue))
        text (fn [item] (:text (field (#'inspector/clip-section {:show-id show-id :tracks (:tracks take-cue)} item)
                                      "timeline-clip-take")))]
    (is (= "On Take 1" (text (some #(when (= :v1 (:id %)) %) (:items take-cue)))))
    (is (= "From Take 1" (text copy)))
    (is (nil? (field (clip-fields) "timeline-clip-take")) "a clip no take holds says nothing")))

(deftest timeline-section-counts-main-clips-and-takes-test
  (is (re-find #"^4 clips · 1 take · "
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

(deftest param-curve-keeps-its-owners-card-test
  (let [cue (model/normalize-timeline-cue
             {:editor-type :timeline
              :tracks [{:id :f :type :group :effects [{:id :e8 :effect-id :scale :enabled? true :params {}}]
                        :items [{:id :t1 :type :track :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {}}]}]}
                       {:id :t2 :type :track :curve-of {:effect :e7 :key :hue}}
                       {:id :t3 :type :track :curve-of {:effect :e8 :key :x-scale}}]
              :items [{:id :a3 :type :automation :param {:effect :e7 :key :hue} :points [[0.0 0.5]] :track-id :t2
                       :timeline/start 0.0 :timeline/duration 8.0}
                      {:id :a4 :type :automation :param {:effect :e8 :key :x-scale} :points [[0.0 0.5]] :track-id :t3
                       :timeline/start 0.0 :timeline/duration 8.0}
                      {:id :a5 :type :automation :slot :slider-1 :points [[0.0 0.5]] :track-id :t3
                       :timeline/start 8.0 :timeline/duration 8.0}]})]
    (is (= {:kind :track :entity-id :t1 :path [0 :items 0]}
           (let [{:keys [kind entity path]} (:owner (inspector/selection-target cue #{:a3} nil))]
             {:kind kind :entity-id (:id entity) :path path}))
        "a track effect's curve: its track's card")
    (is (= [:track :f [0]] ((juxt :kind (comp :id :entity) :path) (:owner (inspector/selection-target cue #{:a4} nil))))
        "a folder effect's: its folder's")
    (is (= :automation (:kind (inspector/selection-target cue #{:a3} nil))))
    (is (nil? (:owner (inspector/selection-target cue #{:a5} nil))) "a fader curve has none")))

(deftest a-selected-curve-track-is-its-owners-target-test
  (let [cue (model/normalize-timeline-cue
             {:editor-type :timeline
              :tracks [{:id :t1 :type :track :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {}}]}
                       {:id :t2 :type :track :curve-of {:effect :e7 :key :hue}}
                       {:id :t5 :type :track :curve-of {:effect :gone :key :hue}}]
              :items []})]
    (is (= [:track :t1] ((juxt :kind (comp :id :entity)) (inspector/selection-target cue #{} :t2)))
        "its owner's effects, never its own")
    (is (= {:kind :timeline} (inspector/selection-target cue #{} :t5)) "an orphan's: nothing")))
