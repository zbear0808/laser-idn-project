(ns laser-show.views.components.visual-editors.timeline.inspector-test
  "The inspector's number fields as descriptions: what each one's
   :on-commit sends for what was typed, applied to a show with the model's
   ops, no JavaFX."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.timeline.model :as model]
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
  "The description with :id id somewhere in desc."
  [desc id]
  (some #(when (and (map? %) (= id (:id %))) %) (tree-seq coll? seq desc)))

(defn- sent
  "The event the field with :id id in desc sends for typed, or nil."
  [desc id typed]
  ((:on-commit (field desc id)) typed))

(deftest clip-start-sends-where-the-clip-starts-test
  ;; A commit-field commits on Enter and again when it loses the focus: a
  ;; Tab or a click before the next render sends the same text twice, and
  ;; a delta worked out from the clip as rendered moved it twice
  (let [event (sent (clip-fields) "timeline-clip-start" "3")
        twice (-> cue (model/apply-op (:op event)) (model/apply-op (:op event)))]
    (is (= [:timeline/apply-op show-id] [(:event/type event) (:show-id event)]))
    (is (= 3.0 (model/clip-start (first (:items twice)))) "at 3, once or twice")
    (is (= 4.0 (model/clip-length (first (:items twice)))) "its length kept")))

(deftest number-fields-refuse-what-isnt-a-finite-number-test
  ;; The field refuses before the model does, so it puts its value back at
  ;; once. One that sent (parse-double typed) would pass a UI test anyway:
  ;; the model refuses the op, and commit-field puts the text back after
  ;; its settle-ms
  (let [timeline (#'inspector/timeline-section {:show-id show-id :cue cue :global-bpm 120.0})
        clip (clip-fields)]
    (doseq [[desc id] [[timeline "timeline-length"] [timeline "timeline-tempo-bpm"]
                       [timeline "timeline-loop-start"] [timeline "timeline-loop-length"]
                       [clip "timeline-clip-start"] [clip "timeline-clip-length"]]
            typed ["NaN" "Infinity" "-Infinity" "1e999" "soon" ""]]
      (is (nil? (sent desc id typed)) (str id " sends nothing for " (pr-str typed))))
    (is (nil? (sent timeline "timeline-tempo-bpm" "120")) "the value it shows already")
    (is (= {:op :set-loop :start 0.0} (:op (sent timeline "timeline-loop-start" "-3"))) "below its floor: the floor")
    (is (= {:op :set-loop :duration model/min-clip-length} (:op (sent timeline "timeline-loop-length" "0"))))
    (is (= {:op :set-length :beats 24.0 :snap? false} (:op (sent timeline "timeline-length" "24"))))
    (is (= {:op :set-tempo :bpm 128.0} (:op (sent timeline "timeline-tempo-bpm" "128"))))))

(deftest start-then-length-before-a-render-keeps-the-typed-length-test
  ;; Both fields send from the same render. A Length that added the start
  ;; it rendered trimmed a clip that Start had just moved later down to
  ;; min-clip-length (plans/2026-12-03-improvement-review/lane-e-views.md
  ;; § 6 #1)
  (let [fields (clip-fields)
        start (sent fields "timeline-clip-start" "3")
        length (sent fields "timeline-clip-length" "2")
        clip (first (:items (-> cue (model/apply-op (:op start)) (model/apply-op (:op length)))))]
    (is (= [3.0 2.0] [(model/clip-start clip) (model/clip-length clip)]))))

;; Takes (plans/2026-12-02-performance-recording/03-takes-and-comping.md §5 inspector)

(def ^:private take-cue
  (-> (model/normalize-timeline-cue
       {:editor-type :timeline :tracks [{:id :t1 :type :track}]
        :items [{:id :p :type :press :role :hit :track-id :t1 :timeline/start 9.0 :timeline/duration 0.5}
                {:id :c :type :automation :slot :slider-1 :name "Intensity" :track-id :t1 :timeline/start 9.0 :timeline/duration 4.0}
                {:id :b :type :blackout :track-id :t1 :timeline/start 9.0 :timeline/duration 1.0}]})
      (model/add-take :t1 {:id :k1 :span [0.0 8.0]
                           :items [{:id :v1 :type :preset :preset-id :square :timeline/start 1.0 :timeline/duration 1.0}]})))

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
    (is (= zero (start-text (assoc cue :timeline/tc-start "1:00"))) "a text start (shows/tc-start: nil), no throw")
    (is (= zero (start-text (assoc cue :timeline/tc-start ##NaN))))
    (is (not= zero (start-text (assoc cue :timeline/tc-start 3600.0))))))
