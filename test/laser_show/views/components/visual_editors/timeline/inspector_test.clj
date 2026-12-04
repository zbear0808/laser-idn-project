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
