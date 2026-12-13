(ns laser-show.views.components.visual-editors.timeline.recording-test
  "What the timeline editor's Record and Capture buttons say while they
   are disabled, as descriptions (test-support.desc): their wrapping
   labels' tooltips, since a disabled control shows none. Recording is
   laser-show.ui-test.timeline-record-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.visual-editors.timeline.header :as header]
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
      (is (= "Arm a track or turn on Automation Arm to record (Record ▸ Add performance tracks)" (desc/tooltip tree "timeline-record-hint")))
      (is (= "Arm a track to capture into (Record ▸ Add performance tracks)" (desc/tooltip tree "timeline-record-capture-hint"))))
    (testing "Automation Arm on with nothing armed: ● records parameter moves, and Capture still needs a track"
      (let [arm-tree #(desc/render (desc/context %) {:fx/type header/automation-arm-toggle})
            arm (desc/by-id (arm-tree s0) "timeline-automation-arm")
            on (desc/run s0 (:on-action arm))
            tree (record-controls on show-id)]
        (is (false? (:selected arm)))
        (is (= "Automation Arm: record parameter moves (off)" (desc/tooltip (arm-tree s0) "timeline-automation-arm")))
        (is (true? (get-in on [:recording :settings :automation-arm?])))
        (is (true? (:selected (desc/by-id (arm-tree on) "timeline-automation-arm"))))
        (is (= "Automation Arm: record parameter moves (on)" (desc/tooltip (arm-tree on) "timeline-automation-arm")))
        (is (not (:disable (desc/by-id tree "timeline-record"))))
        (is (= "Record parameter moves (F9)" (desc/tooltip tree "timeline-record-hint")))
        (is (true? (:disable (desc/by-id tree "timeline-record-capture"))))
        (let [armed (desc/run on (:on-action (desc/by-id tree "timeline-record-add-tracks")))]
          (is (= "Record the armed tracks and parameter moves (F9)"
                 (desc/tooltip (record-controls armed show-id) "timeline-record-hint"))))))
    (testing "while the last take is written"
      (let [armed (desc/run s0 (:on-action (desc/by-id tree "timeline-record-add-tracks")))
            tree (record-controls (stopping armed show-id) show-id)]
        (is (= 5 (count (get-in armed [:recording :armed show-id]))) "Add performance tracks arms five")
        (is (= "Finishing the last take" (desc/tooltip tree "timeline-record-hint")))
        (is (true? (:disable (desc/by-id tree "timeline-record"))))
        (is (true? (:disable (desc/by-id tree "timeline-record-capture"))))
        (is (= "Capture keeps what you played without Record: stop recording first"
               (desc/tooltip tree "timeline-record-capture-hint")))))))

(defn- rec-learn-items
  [tree prefix]
  (mapv #(select-keys (desc/by-id tree (str prefix %)) [:text :disable :on-action]) ["-learn" "-cancel-learn" "-clear"]))

(deftest record-menu-learns-record-and-capture-controls-test
  (let [s0 (desc/run (desc/starter-state) {:event/type :shows/new-from-cue :col 0 :row 0})
        show-id (get-in s0 [:ui :dialogs :timeline-cue-editor :show-id])
        doc (get-in s0 [:project :document-id])
        learn-id #uuid "00000000-0000-0000-0000-00000000ec01"
        note-36 {:source :midi :channel 0 :note 36}
        learning #(assoc-in s0 [:ui :input-learn :active]
                            {:learn-id learn-id :owner :binding :capture :press :document-id doc :target-action %})]
    (testing "nothing learned: Learn, then Cancel and Clear disabled"
      (let [tree (record-controls s0 show-id)]
        (is (= [{:text "Learn Record Control…"
                 :on-action {:event/type :input/start-learn :target-action {:type :record} :document-id doc}}
                {:text "Cancel Learning" :disable true :on-action {:event/type :input/cancel-learn}}
                {:text "Clear Record Control" :disable true :on-action {:event/type :recording/clear-control}}]
               (rec-learn-items tree "timeline-record")))
        (is (= [{:text "Learn Capture Control…"
                 :on-action {:event/type :input/start-learn :target-action {:type :capture} :document-id doc}}
                {:text "Cancel Learning" :disable true :on-action {:event/type :input/cancel-learn}}
                {:text "Clear Capture Control" :disable true
                 :on-action {:event/type :recording/clear-control :action :capture}}]
               (rec-learn-items tree "timeline-record-capture")))))
    (testing "a learn for Capture waits: only Capture's Cancel ends it"
      (let [tree (record-controls (learning {:type :capture}) show-id)]
        (is (true? (:disable (desc/by-id tree "timeline-record-cancel-learn"))))
        (is (= {:text "Cancel Learning" :disable false
                :on-action {:event/type :input/cancel-learn :learn-id learn-id :document-id doc}}
               (second (rec-learn-items tree "timeline-record-capture"))))))
    (testing "a control for Record: its Clear names it, Capture's stays disabled"
      (let [tree (record-controls (assoc-in s0 [:config :input :trigger-map] {note-36 {:type :record}}) show-id)]
        (is (= {:text "Clear Record Control (MIDI Ch 1 Note 36)" :disable false
                :on-action {:event/type :recording/clear-control}}
               (peek (rec-learn-items tree "timeline-record"))))
        (is (true? (:disable (desc/by-id tree "timeline-record-capture-clear"))))))))
