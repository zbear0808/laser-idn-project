(ns laser-show.views.components.visual-editors.timeline-editor-test
  "The timeline editor's readout while Record counts in, its tempo for a state, and the
   events of its toolbar's buttons, as descriptions (test-support.desc)."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.visual-editors.timeline-editor :as timeline-editor]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar]))

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-000000000003")

(defn- tick
  [session at global-beats]
  {:recording {:session session :key (shows/play-key show-id) :state :count-in
               :count-in-at at :global-beats global-beats}})

(deftest count-in-text-test
  (testing "app state's session, counting in on this show: the beats left"
    (is (= "-0.4" (toolbar/count-in-text (tick :s1 68.0 64.5) show-id :s1 68.0)))
    (is (= "-1.4" (toolbar/count-in-text (tick :s1 72.0 64.5) show-id :s1 72.0)))
    (is (= "-0.1" (toolbar/count-in-text (tick :s1 68.0 67.5) show-id :s1 68.0))))
  (testing "a tick app state's session doesn't name: the position"
    (is (nil? (toolbar/count-in-text (tick :s1 68.0 64.5) show-id nil nil)) "the session dropped")
    (is (nil? (toolbar/count-in-text (tick :s1 68.0 64.5) show-id :s2 72.0)) "or replaced")
    (is (nil? (toolbar/count-in-text {} show-id :s1 68.0)) "or no tick names any"))
  (testing "another show's count-in, or a pass that records"
    (is (nil? (toolbar/count-in-text (tick :s1 68.0 64.5) (random-uuid) :s1 68.0)))
    (is (nil? (toolbar/count-in-text (assoc-in (tick :s1 68.0 64.5) [:recording :state] :recording)
                                             show-id :s1 68.0))))
  (testing "a tick without its beats"
    (is (nil? (toolbar/count-in-text (assoc-in (tick :s1 68.0 64.5) [:recording :global-beats] nil)
                                             show-id :s1 68.0)))))

(defn- editor [state cue]
  (let [ctx (desc/context (assoc-in state (shows/show-path show-id) cue))]
    (desc/render ctx {:fx/type timeline-editor/timeline-editor :show-id show-id :cue cue
                      :timeline-ui (fx/sub-ctx ctx timeline-subs/timeline-ui show-id)
                      :timeline-prefs (fx/sub-ctx ctx timeline-subs/timeline-prefs)})))

(deftest tempo-readout-agrees-with-the-ruler-on-a-bad-lock-test
  (let [s0 (assoc-in (desc/starter-state) [:timing :bpm] 120.0)
        cue (model/normalize-timeline-cue {:editor-type :timeline :items [] :timeline/tempo-bpm 128.0})]
    (testing "a locked tempo: its own, exact"
      (let [tree (editor s0 cue)]
        (is (= "128.0 BPM" (:text (desc/by-id tree "timeline-tempo"))))
        (is (not (contains? (desc/style-classes tree "timeline-tempo") "tl-readout-approx")))
        (is (= "00:00:00:00" (:text (desc/by-id tree "timeline-readout-tc"))))))
    (testing "an ##Inf lock is no lock: it follows the global BPM, and the timecode is an estimate"
      (let [bad (assoc cue :timeline/tempo-bpm ##Inf)
            tree (editor s0 bad)]
        (is (= "120.0 BPM" (:text (desc/by-id tree "timeline-tempo"))))
        (is (contains? (desc/style-classes tree "timeline-tempo") "tl-readout-approx"))
        (is (= "≈00:00:00:00" (:text (desc/by-id tree "timeline-readout-tc"))))))))

(deftest toolbar-buttons-send-their-events-test
  (let [cue (model/normalize-timeline-cue {:editor-type :timeline :items []})
        tree (editor (desc/starter-state) cue)]
    (is (= {:event/type :timeline/add-track :show-id show-id}
           (:on-action (desc/by-id tree "timeline-add-track"))))
    (is (= {:event/type :timeline/toggle-loop :show-id show-id}
           (:on-action (desc/by-id tree "timeline-loop-toggle"))))))
