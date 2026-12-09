(ns laser-show.views.components.visual-editors.timeline.recording-test
  "What the timeline editor's Record and Capture buttons say while they
   are disabled, as descriptions (test-support.desc): their wrapping
   labels' tooltips, since a disabled control shows none. Recording is
   laser-show.ui-test.timeline-record-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.visual-editors.timeline.recording :as rec-view]))

(defn- record-controls
  [state show-id]
  (desc/render (desc/context state) {:fx/type rec-view/record-controls :show-id show-id}))

(defn- stopping
  [state show-id]
  (assoc-in state [:recording :session]
            {:id (random-uuid) :show-id show-id :key (shows/play-key show-id) :mode :replace
             :routes (recording/routes (get-in state (shows/show-path show-id)) (get-in state [:recording :armed show-id]))
             :open {} :open-press {} :dark? false :look {} :live {} :next-pass 1
             :start {:mode :stopped} :stop {:t 0 :why :stop}}))

(deftest disabled-record-and-capture-say-why-test
  (let [s0 (desc/run (desc/starter-state) {:event/type :shows/new-from-cue :col 0 :row 0})
        show-id (get-in s0 [:ui :dialogs :timeline-cue-editor :show-id])
        tree (record-controls s0 show-id)]
    (testing "nothing armed: a disabled control shows no tooltip, so their wrappers say why"
      (is (true? (:disable (desc/by-id tree "timeline-record"))))
      (is (true? (:disable (desc/by-id tree "timeline-record-capture"))))
      (is (= "Arm a track to record (Record ▸ Add performance tracks)" (desc/tooltip tree "timeline-record-hint")))
      (is (= "Arm a track to capture into (Record ▸ Add performance tracks)" (desc/tooltip tree "timeline-record-capture-hint"))))
    (testing "while the last take is written"
      (let [armed (desc/run s0 (:on-action (desc/by-id tree "timeline-record-add-tracks")))
            tree (record-controls (stopping armed show-id) show-id)]
        (is (= 5 (count (get-in armed [:recording :armed show-id]))) "Add performance tracks arms five")
        (is (= "Finishing the last take" (desc/tooltip tree "timeline-record-hint")))
        (is (true? (:disable (desc/by-id tree "timeline-record"))))
        (is (true? (:disable (desc/by-id tree "timeline-record-capture"))))
        (is (= "Capture keeps what you played without Record: stop recording first"
               (desc/tooltip tree "timeline-record-capture-hint")))))))
