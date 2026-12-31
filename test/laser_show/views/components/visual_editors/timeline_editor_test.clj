(ns laser-show.views.components.visual-editors.timeline-editor-test
  "The timeline editor's readout while Record counts in, its tempo for a state, and the
   events of its toolbar's buttons, as descriptions (test-support.desc)."
  (:require [cljfx.api :as fx]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.input.keyboard :as keyboard]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.visual-editors.timeline-editor :as timeline-editor]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.visual-editors.timeline.header :as header]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene Node]
           [javafx.scene.control ScrollBar Slider]
           [javafx.scene.input KeyCode PickResult ScrollEvent ScrollEvent$HorizontalTextScrollUnits
            ScrollEvent$VerticalTextScrollUnits]
           [javafx.scene.layout Region]))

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

(defn- wheel!
  [^Node node dx dy zoom?]
  (.handle (.getOnScroll node)
           (ScrollEvent. ScrollEvent/SCROLL 10.0 10.0 10.0 10.0 false (boolean zoom?) false false false false
                         (double dx) (double dy) (double dx) (double dy)
                         ScrollEvent$HorizontalTextScrollUnits/NONE 0.0 ScrollEvent$VerticalTextScrollUnits/NONE 0.0
                         0 (PickResult. node 10.0 10.0))))

(deftest a-wheel-tick-runs-only-what-moves-test
  (let [cue (reduce model/apply-op (model/convert-to-timeline {:items []} {}) (repeat 12 {:op :add-track}))
        state (assoc-in (desc/starter-state) (shows/show-path show-id) cue)
        ctx (desc/context state)
        root (volatile! nil)
        on-lanes (fn [f] (fn [s] (f (harness/node-by-id @root "timeline-lanes")) s))
        steps (harness/each-render
               state harness/lru-512
               {:fx/type timeline-editor/timeline-editor :show-id show-id :cue cue
                :timeline-ui (fx/sub-ctx ctx timeline-subs/timeline-ui show-id)
                :timeline-prefs (fx/sub-ctx ctx timeline-subs/timeline-prefs)}
               [(on-lanes (fn [^Region lanes] (.resize lanes 600.0 200.0)))
                (on-lanes #(wheel! % -100.0 0.0 false))
                (on-lanes #(wheel! % -100.0 0.0 false))
                (on-lanes #(wheel! % 0.0 -50.0 false))
                (on-lanes #(wheel! % 0.0 40.0 true))]
               (fn [step]
                 (vreset! root (:root step))
                 {:toolbar (count (harness/ran-of step toolbar/toolbar))
                  :header (count (harness/ran-of step header/header-column))
                  :rows (count (harness/ran-of step @#'header/header-rows))
                  :chips (count (harness/ran-of step target-control/target-chip))
                  :top (.getTranslateY (.getParent ^Node (harness/node-by-id (:root step) "timeline-track-header-0")))
                  :left (.getValue ^ScrollBar (harness/node-by-id (:root step) "timeline-hscroll"))
                  :zoom (.getValue ^Slider (harness/node-by-id (:root step) "timeline-zoom-slider"))}))
        [_ sized _ along down zoomed] steps
        bodies #(select-keys % [:toolbar :header :rows :chips])]
    (is (< (:left sized) (:left along)) "the lanes scroll")
    (is (= {:toolbar 0 :header 0 :rows 0 :chips 0} (bodies along)) "along: neither the toolbar nor the header")
    (is (= -50.0 (:top down)))
    (is (= {:toolbar 0 :header 1 :rows 0 :chips 0} (bodies down)) "down: the header's column moves, no row runs")
    (is (< (:zoom down) (:zoom zoomed)))
    (is (= {:toolbar 1 :header 0 :rows 0 :chips 0} (bodies zoomed))
        "a zoom: the toolbar's slider")))

(deftest the-canvas-keeps-only-the-bare-keys-it-uses-test
  (let [on-key (@#'timeline-editor/make-on-key {:swap-state (fn [& _]) :content-beats 16.0 :content-height 100.0})
        used (into #{}
                   (comp (filter #(on-key % false {:show-id show-id :cue {} :rows [] :selection #{}} {:dragging? true :modifiers {}}))
                         (map #(keyboard/key-id (.name ^KeyCode %))))
                   (KeyCode/values))]
    (is (= {:claimed-and-unused #{} :used-and-unclaimed #{}}
           {:claimed-and-unused (set/difference @#'timeline-editor/claimed-keys used)
            :used-and-unclaimed (set/difference used @#'timeline-editor/claimed-keys)})
        "a trigger learned on any other key plays")))

(deftest the-rename-shortcut-opens-only-a-name-on-screen-test
  (let [renaming (fn [rows]
                   (let [!state (atom {})
                         on-key (@#'timeline-editor/make-on-key {:swap-state (partial swap! !state)})]
                     (is (:consumed? (on-key KeyCode/R false {:rows rows :selected-track-id :t} {:modifiers {:shortcut? true}})))
                     (:renaming-id @!state)))]
    (is (= :t (renaming [{:id :t}])))
    (is (nil? (renaming [{:id :folder}])) "in a closed folder: no field waits for it to open")))

(deftest track-menus-group-and-ungroup-test
  (let [tree (editor (desc/starter-state)
                     (model/normalize-timeline-cue {:editor-type :timeline :items []
                                                    :tracks [{:id :f :type :group :items [{:id :t :type :track}]}]}))
        action #(:on-action (desc/by-id tree %))]
    (is (= {:event/type :timeline/group-selected-tracks :show-id show-id :track-id :t} (action "timeline-track-group")))
    (is (= {:event/type :timeline/apply-op :show-id show-id :op {:op :ungroup-track :track-id :f}}
           (action "timeline-track-ungroup")))))

(deftest transport-tooltips-name-what-drives-the-show-test
  (let [state (assoc-in (desc/starter-state) [:backend :timecode] {:source :ltc :state :running :fps 25 :text "01:02:03:10"})
        cue (model/normalize-timeline-cue {:editor-type :timeline :items [] :timeline/chase :mtc})
        transport (fn [s] (let [tree (editor s cue)]
                            (map (fn [id] [(boolean (:disable (desc/by-id tree id))) (desc/tooltip tree id)])
                                 ["timeline-to-start" "timeline-play" "timeline-stop"])))
        following [true "Following LTC (Settings → Timecode)"]]
    (is (= [following following following] (transport state)))
    (is (= [following [false "Play what BLACKOUT holds (Space)"] following] (transport (assoc-in state [:vibe-runtime :blackout?] true)))
        "after BLACKOUT ▶ brings the light back, and only it")))

(deftest toolbar-buttons-send-their-events-test
  (let [cue (model/normalize-timeline-cue {:editor-type :timeline :items []})
        tree (editor (desc/starter-state) cue)
        loopable (editor (desc/starter-state) (assoc cue :timeline/length 16.0))]
    (is (= {:event/type :timeline/add-track :show-id show-id}
           (:on-action (desc/by-id tree "timeline-add-track"))))
    (is (= {:event/type :timeline/toggle-loop :show-id show-id}
           (:on-action (desc/by-id loopable "timeline-loop-toggle"))
           (:on-action (desc/by-id loopable "timeline-loop"))))
    (is (= [[true "Nothing to loop yet"] [true "Nothing to loop yet"]]
           (map (fn [id] [(:disable (desc/by-id tree id)) (desc/tooltip tree id)]) ["timeline-loop-toggle" "timeline-loop"]))
        "an empty show")
    (is (= ["Loop bars 1–4 (off)" "1–4" "1–4"]
           (cons (desc/tooltip loopable "timeline-loop-toggle")
                 (map #(:text (desc/by-id loopable %)) ["timeline-loop-range" "timeline-overflow-loop-range-field"])))
        "with no range yet, the one Loop would turn on")
    (testing "E-STOP and BLACKOUT are the main window's, under ids of their own"
      (let [events (juxt :on-mouse-pressed :on-mouse-released :on-touch-pressed :on-touch-released)
            estop {:event/type :vibe/pointer :role :estop}
            blackout {:event/type :vibe/pointer :role :blackout}]
        (is (= [estop estop estop estop] (events (desc/by-id tree "timeline-estop-btn"))))
        (is (= [blackout nil blackout nil] (events (desc/by-id tree "timeline-blackout-btn"))))
        (is (nil? (desc/by-id tree "estop-btn")))))))
