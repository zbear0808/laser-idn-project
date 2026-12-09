(ns laser-show.views.components.visual-editors.timeline-editor-test
  "The timeline editor's readout while Record counts in."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.visual-editors.timeline-editor :as timeline-editor]))

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-000000000003")

(defn- tick
  [session at global-beats]
  {:recording {:session session :key (shows/play-key show-id) :state :count-in
               :count-in-at at :global-beats global-beats}})

(deftest count-in-text-test
  (testing "app state's session, counting in on this show: the beats left"
    (is (= "-0.4" (timeline-editor/count-in-text (tick :s1 68.0 64.5) show-id :s1 68.0)))
    (is (= "-1.4" (timeline-editor/count-in-text (tick :s1 72.0 64.5) show-id :s1 72.0)))
    (is (= "-0.1" (timeline-editor/count-in-text (tick :s1 68.0 67.5) show-id :s1 68.0))))
  (testing "a tick app state's session doesn't name: the position"
    (is (nil? (timeline-editor/count-in-text (tick :s1 68.0 64.5) show-id nil nil)) "the session dropped")
    (is (nil? (timeline-editor/count-in-text (tick :s1 68.0 64.5) show-id :s2 72.0)) "or replaced")
    (is (nil? (timeline-editor/count-in-text {} show-id :s1 68.0)) "or no tick names any"))
  (testing "another show's count-in, or a pass that records"
    (is (nil? (timeline-editor/count-in-text (tick :s1 68.0 64.5) (random-uuid) :s1 68.0)))
    (is (nil? (timeline-editor/count-in-text (assoc-in (tick :s1 68.0 64.5) [:recording :state] :recording)
                                             show-id :s1 68.0))))
  (testing "a tick without its beats"
    (is (nil? (timeline-editor/count-in-text (assoc-in (tick :s1 68.0 64.5) [:recording :global-beats] nil)
                                             show-id :s1 68.0)))))
