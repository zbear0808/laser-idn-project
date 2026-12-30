(ns laser-show.views.tabs.perform-test
  "The Perform tab's ● REC texts per recording state and count-in, the learn prompt,
   a meter's menu, and as descriptions the STEPS row and the playing vibe's
   audience marks."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.views.components.slider-meters :as slider-meters]
            [laser-show.views.harness :as harness]
            [laser-show.views.tabs.perform :as perform]))

(deftest rec-texts-test
  (is (= {:text "● REC · Intro" :count-in-text "● COUNT-IN · Intro"}
         (perform/rec-texts {:state :recording :name "Intro"})))
  (is (= {:text "● FINISHING · Intro" :count-in-text nil}
         (perform/rec-texts {:state :stopping :name "Intro"})))
  (is (= {:text "" :count-in-text nil} (perform/rec-texts nil)) "no recording"))

(def ^:private recording
  {:session-id :s1 :count-in-at 68.0 :text "● REC · Intro" :count-in-text "● COUNT-IN · Intro"})

(deftest rec-text-test
  (testing "the tick names the session"
    (is (= "● COUNT-IN · Intro" (perform/rec-text {:recording {:session :s1 :state :count-in}} recording)))
    (is (= "● REC · Intro" (perform/rec-text {:recording {:session :s1 :state :recording}} recording))
        "its pass records, though the session keeps its count-in's beat"))
  (testing "before a tick names it: counting in while the session waits for its beat"
    (is (= "● COUNT-IN · Intro" (perform/rec-text {} recording)))
    (is (= "● COUNT-IN · Intro" (perform/rec-text {:recording {:session :s0 :state :recording}} recording)))
    (is (= "● REC · Intro" (perform/rec-text {} (assoc recording :count-in-at nil))) "no count-in"))
  (testing "finishing has no count-in text"
    (is (= "● FINISHING · Intro"
           (perform/rec-text {} (assoc recording :text "● FINISHING · Intro" :count-in-text nil))))))

(defn- perform-tab
  [state]
  (desc/main-window state :perform))

(defn- rows-in-order
  [tree]
  (filterv #{"vibe-meter-row" "step-row" "vibe-status"} (keep :id (desc/showing tree))))

(deftest step-row-shows-when-steps-are-used-test
  (let [s0 (desc/starter-state)
        steps (step-grid/from-target nil)]
    (testing "no cue has steps: no STEPS row"
      (is (not (desc/visible? (perform-tab s0) "step-row"))))
    (testing "a cue's steps: the STEP pad, under the meters, over the status line"
      (let [tree (perform-tab (tg/assoc-cue-in s0 [0 0] [:target-steps] steps))]
        (is (desc/visible? tree "step-pad"))
        (is (= {:event/type :zone-step/pointer} (:on-mouse-pressed (desc/by-id tree "step-pad"))))
        (is (= ["vibe-meter-row" "step-row" "vibe-status"] (rows-in-order tree)))))
    (testing "a library show's counts too"
      (let [u #uuid "6f1c0000-0000-0000-0000-0000000000b1"]
        (is (desc/visible? (perform-tab (assoc-in s0 [:chains :shows u] {:editor-type :timeline :items [] :name "Intro"
                                                                          :target-steps steps}))
                           "step-row"))))))

(deftest audience-badge-and-pad-mark-test
  (let [s0 (-> (desc/starter-state)
               (tg/with-cue [0 1] {:items [{:type :preset :preset-id :circle}] :target :crowd})
               (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 0 0) (tg/ck 0 1)]))
        allowed (desc/run s0 {:event/type :vibe/set-option :vibe :vibe-1 :key :allow-audience? :value true})]
    (testing "Shapes doesn't allow audience cues: its HIT pool's crowd cue never plays"
      (let [tree (perform-tab s0)
            pick (desc/by-id (desc/main-window s0 :vibes) "vibe-pick-0-1-roles")]
        (is (not (desc/visible? tree "vibe-header-audience")))
        (is (not (desc/visible? tree "vibe-pad-hit-audience")))
        (is (= "audience" (:text pick)))
        (is (= "vibe-pick-blocked" (:style-class pick)))))
    (testing "allowed: the badge, and the mark on HIT, whose pool reaches the crowd, not ACCENT"
      (let [tree (perform-tab allowed)
            pick (desc/by-id (desc/main-window allowed :vibes) "vibe-pick-0-1-roles")]
        (is (desc/visible? tree "vibe-header-audience"))
        (is (= "AUDIENCE ALLOWED" (:text (desc/by-id tree "vibe-header-audience"))))
        (is (desc/visible? tree "vibe-pad-hit-audience"))
        (is (not (desc/visible? tree "vibe-pad-accent-audience")))
        (is (not= "vibe-pick-blocked" (:style-class pick)))
        (is (= "" (:text pick)))))
    (testing "another vibe: its own rule"
      (let [tree (perform-tab (desc/run allowed {:event/type :vibe/select :vibe :vibe-2}))]
        (is (not (desc/visible? tree "vibe-header-audience")))
        (is (not (desc/visible? tree "vibe-pad-hit-audience")))))))

(deftest estop-dims-every-pad-and-says-so-test
  (let [state (desc/starter-state)
        dim? (fn [tree pad] (contains? (desc/style-classes tree (str "vibe-pad-" pad)) "vibe-pad-dim"))
        pads ["hit" "accent" "flash" "vibe" "blackout"]
        stopped (perform-tab (desc/run state {:event/type :vibe/estop-on}))]
    (is (not-any? #(dim? (perform-tab state) %) pads))
    (is (every? #(dim? stopped %) pads))
    (is (= "E-STOP · hold E-STOP 1 s to clear it" (:text (desc/by-id stopped "vibe-banner"))))))

(deftest pads-show-their-reactions-test
  (let [tree (perform-tab (desc/run (desc/starter-state) {:event/type :vibe/add-reaction :vibe :vibe-1 :kind :punch-size}))]
    (is (= "Punch size" (:text (desc/by-id tree "vibe-pad-hit-reactions"))))
    (is (= [true false] (mapv #(desc/visible? tree %) ["vibe-pad-hit-reactions" "vibe-pad-accent-reactions"])))))

(deftest learn-prompt-text-test
  (is (nil? (perform/learn-prompt-text nil nil)) "nothing learning: no prompt")
  (is (= "Press the key for HIT" (perform/learn-prompt-text {:role :hit} nil)))
  (is (= "Press the key for ACCENT (2 of 5)"
         (perform/learn-prompt-text {:role :accent} {:role :accent :step 2 :of 5 :refused nil})))
  (is (= "Press the key for FLASH (3 of 5) · that key is HIT's already"
         (perform/learn-prompt-text {:role :flash} {:role :flash :step 3 :of 5 :refused :hit})))
  (is (= "Move the fader for INTENSITY" (perform/learn-prompt-text {:slot :slider-1} nil)))
  (is (= "Move the fader for MORPH" (perform/learn-prompt-text {:slot :slider-2} nil))))

(deftest meter-menus-learn-and-add-test
  (let [state (starter/apply-starter-effects (vibe-starter/state))]
    (is (= [["vibe-meter-slider-1-learn" "Learn Fader…" false]
            ["vibe-meter-slider-1-cancel-learn" "Cancel Learning" true]
            ["vibe-meter-slider-1-clear" "Clear Fader" true]
            [nil nil false]
            ["vibe-add-master" "Add master intensity" true]]
           (harness/context-menu-items state {:fx/type slider-meters/meter :slot :slider-1}))
        "a new project has its Master: nothing to add")
    (is (= [["vibe-meter-slider-2-learn" "Learn Fader…" false]
            ["vibe-meter-slider-2-cancel-learn" "Cancel Learning" true]
            ["vibe-meter-slider-2-clear" "Clear Fader (MIDI Ch 1 CC 7)" false]
            [nil nil false]
            ["vibe-add-morph" "Add Morph to Shapes" false]]
           (harness/context-menu-items (assoc-in state [:config :input :macro-map] {[:midi 0 7] :slider-2})
                                       {:fx/type slider-meters/meter :slot :slider-2}))
        "Morph goes to the vibe that plays")))

(deftest midi-text-test
  (is (= ["MIDI: APC40 mkII ✓" false] (perform/midi-text {:devices ["APC40 mkII"] :midi-bound? false})))
  (is (= ["MIDI: A, B ✓" false] (perform/midi-text {:devices ["A" "B"] :midi-bound? true})))
  (is (= ["MIDI: none connected" true] (perform/midi-text {:devices [] :midi-bound? true}))
      "something learned from MIDI, and no controller: a warning")
  (is (nil? (perform/midi-text {:devices [] :midi-bound? false})) "no MIDI wanted: nothing said"))
