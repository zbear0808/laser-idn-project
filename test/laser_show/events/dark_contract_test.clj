(ns laser-show.events.dark-contract-test
  "plans/2026-12-03-dark-means-dark/01-contract.md §1, one test per row:
   what each stop control does, and what may light after it. Each row
   asserts the contract's column for the code as it is; a phase that changes
   a row changes its test in the same commit. States go through the real
   pipeline, each :dispatch run inline in the same turn."
  (:require [laser-show.state.grid :as grid-layout]
            [laser-show.test-support.grid :as tg] [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.input.keyboard :as keyboard]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.engine :as engine]
            [laser-show.views.components.title-bar :as title-bar]
            [laser-show.views.toolbar :as toolbar])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(def ^:private dc-s1 #uuid "00000000-0000-0000-0000-0000000000d1")
(def ^:private dc-tc #uuid "00000000-0000-0000-0000-0000000000d2")
(def ^:private dc-doc #uuid "00000000-0000-0000-0000-00000000dc0c")

(def ^:private dc-s1-key (shows/play-key dc-s1))
(def ^:private dc-tc-key (shows/play-key dc-tc))

(def ^:private dc-circle {:type :preset :preset-id :circle :enabled? true})

(defn- dc-timeline [extra]
  (merge {:editor-type :timeline
          :tracks [{:id :t :type :track}]
          :items [(assoc dc-circle :id :a :track-id :t :effects [] :timeline/start 0.0 :timeline/duration 64.0)]
          :timeline/tempo-bpm 120.0
          :timeline/length 16.0}
         extra))

(def ^:private dc-vibe
  {:id :vibe-1 :name "Shapes" :color "#4A90D9" :energy 2 :allow-audience? false
   :hit {:cells [(tg/ck 0 0)] :select :shuffle :mode :decay :beats 1.0}
   :accent {:cells [] :select :shuffle :mode :decay :beats 2.0}
   :flash {:cue nil :fx [] :solo? false}
   :bed (tg/ck 0 1) :fx [[0 3]]})

(defn- dark-contract-world []
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:project :document-id] dc-doc)
      (tg/set-cues {[0 0] {:items [dc-circle] :trigger-mode :toggle}
                                       [1 0] {:items [dc-circle] :trigger-mode :retrigger}
                                       [2 0] {:items [dc-circle]}
                                       [0 1] {:items [dc-circle]}})
      (assoc-in [:chains :effect-chains] {[0 3] {:items [{:effect-id :scale}] :active? false}})
      (assoc-in [:chains :shows] {dc-s1 (dc-timeline {:name "Show"})
                                  dc-tc (dc-timeline {:name "Timecode" :timeline/chase :mtc :timeline/tc-start 3600.0})})
      (update-in [:config :vibes] assoc :order [:vibe-1] :next-id 2 :library {:vibe-1 dc-vibe})
      (assoc :projectors {:p1 {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? true}
                          :p2 {:name "Laser R" :host "10.0.0.6" :port 7255 :service-id 1 :enabled? true}})
      (assoc-in [:backend :streaming :running?] true)
      (history/mark-clean)))

(defn- dark-contract-step
  [state event t]
  (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
        s (or (:state effects) state)
        queued (concat (some-> (:dispatch effects) vector) (:dispatch-n effects))]
    (reduce (fn [[s acc] e]
              (let [[s' more] (dark-contract-step s e t)]
                [s' (into acc more)]))
            [s [effects]]
            queued)))

(defn- dark-contract-run
  ([state events] (dark-contract-run state events 1000))
  ([state events t0]
   (first (reduce (fn [[s t] e] [(first (dark-contract-step s e t)) (inc t)])
                  [state t0]
                  events))))

(defn- dc-intents
  [state]
  (into #{} (map #(or (grid-layout/slot-of state %) %)) (keys (get-in state [:playback :active-cues]))))

(defn- dc-lit
  [state]
  (if (true? (get-in state [:playback :playing?]))
    (dc-intents state)
    #{}))

(defn- dc-held
  [state]
  (if (true? (get-in state [:playback :playing?]))
    #{}
    (dc-intents state)))

(defn- dc-dark? [state] (true? (get-in state [:vibe-runtime :blackout?])))

(defn- dc-click [col row] {:event/type :grid/trigger-cell :col col :row row})
(def ^:private dc-stop {:event/type :transport/stop})
(def ^:private dc-play {:event/type :transport/play})
(defn- dc-press [role] {:event/type :vibe/press :role role :src :pad})
(defn- dc-release [role] {:event/type :vibe/release :role role :src :pad})

(defn- dark-contract-at
  [state timed]
  (reduce (fn [s [e t]] (first (dark-contract-step s e t))) state timed))

(defn- dc-restore
  [state t]
  (dark-contract-at state [[(dc-press :blackout) t] [(dc-release :blackout) (+ t engine/restore-hold-ms)]]))

(defn- dc-playing-world
  []
  (dark-contract-run (dark-contract-world)
                     [(dc-click 0 0)
                      {:event/type :shows/play :show-id dc-s1}
                      {:event/type :projectors/toggle-calibration :projector-id :p1}
                      {:event/type :projectors/identify :projector-id :p2 :confirmed? true}]))

(defn- dc-vibe-world
  []
  (dark-contract-run (dark-contract-world) [(dc-press :hit) (dc-click 2 0)]))

(defn- dc-blackout-world
  []
  (dark-contract-run (dc-vibe-world) [(dc-press :blackout)] 2000))

(defn- dc-menu
  [state]
  (#'title-bar/transport-menu-items (fx/create-context state state/cache-factory)))

(defn- dc-escape-item
  [state]
  (select-keys (some #(when (= [:escape] (:accelerator %)) %) (dc-menu state))
               [:text :accelerator :disable :on-action]))

(deftest r01-stop-test
  (let [before (dc-playing-world)
        after (dark-contract-run before [dc-stop])]
    (is (= #{[0 0] dc-s1-key} (dc-lit before)) "the fixture plays")
    (is (= #{} (dc-lit after)) "nothing the show draws")
    (is (= #{[0 0] dc-s1-key} (dc-held after)) "the cues held for ▶")
    (is (some? (get-in after [:playback :requests :restart :id])) "a restart for ▶")
    (is (nil? (get-in after [:projector-ui :calibrating-projector-id])) "the test pattern goes off")
    (is (= {} (get-in after [:projector-ui :identify])) "and Identify")
    (testing "Space and Transport → Stop are the same event"
      (is (= {:event/type :transport/stop} (:on-action (first (dc-menu before)))))
      (is (= "Stop" (:text (first (dc-menu before))))))))

(deftest r02-play-after-stop-test
  (let [stopped (dark-contract-run (dc-playing-world) [dc-stop])]
    (is (= #{[0 0] dc-s1-key} (dc-lit (dark-contract-run stopped [dc-play]))) "every held cue")
    (is (= {:event/type :transport/play} (:on-action (first (dc-menu stopped)))) "Space and Transport → Play")
    (testing "Retrigger never opens a stopped transport"
      (let [s (dark-contract-run stopped [{:event/type :transport/retrigger}])]
        (is (= #{} (dc-lit s)))
        (is (= #{[0 0] dc-s1-key} (dc-held s)))))))

(deftest r03-start-after-stop-test
  (let [stopped (dark-contract-run (dc-playing-world) [dc-stop])]
    (let [s (dark-contract-run stopped [(dc-click 1 0)])]
      (is (= #{[1 0]} (dc-lit s)) "the started one only")
      (is (= #{[1 0]} (dc-intents s)) "the held cues are let go"))
    (is (= #{dc-s1-key} (dc-lit (dark-contract-run stopped [{:event/type :shows/play :show-id dc-s1}])))
        "a show's start too")
    (is (= #{[0 0]} (dc-lit (dark-contract-run stopped [{:event/type :grid/activate-key :key (tg/ck 0 0)}])))
        "a momentary press on a held cell restarts it alone")
    (testing "a Toggle click on a held cell stops it and lights nothing"
      (let [s (dark-contract-run stopped [(dc-click 0 0)])]
        (is (= #{} (dc-lit s)))
        (is (= #{dc-s1-key} (dc-held s)))))
    (testing "a held show that timecode drives is stopped for its episode"
      (let [held (assoc-in (dark-contract-world) [:playback :active-cues dc-tc-key]
                           {:chasing? true :timeline? true :chase-id [:mtc 1]})
            s (dark-contract-run held [(dc-click 1 0)])]
        (is (= #{[1 0]} (dc-lit s)))
        (is (= {dc-tc-key [:mtc 1]} (get-in s [:playback :chase-stopped])))))))

(deftest r04-escape-test
  (let [playing (dc-playing-world)
        stopped (dark-contract-run playing [dc-stop])]
    (doseq [[label state] [["playing" playing] ["stopped" stopped] ["idle" (dark-contract-world)]]]
      (is (= {:text "BLACKOUT" :accelerator [:escape] :disable false :on-action {:event/type :vibe/blackout-on}}
             (dc-escape-item state))
          (str label ": a visible BLACKOUT"))
      (let [dark (dark-contract-run state [(:on-action (dc-escape-item state))])]
        (is (dc-dark? dark) (str label ": BLACKOUT on (R7's press)"))
        (is (= #{} (dc-lit dark)) label)))
    (testing "and never off"
      (let [dark (dc-blackout-world)]
        (is (= {:text "BLACKOUT is on" :accelerator [:escape] :disable true :on-action {:event/type :vibe/blackout-on}}
               (dc-escape-item dark)))
        (is (dc-dark? (dark-contract-run dark [{:event/type :vibe/blackout-on}] 3000)))))))

(deftest r05-escape-during-a-learn-test
  (is (= {:consume? true :emit nil :cancel-learn? true}
         (keyboard/decide {:key-id :escape :phase :pressed :learning :press}))
      "the learn cancelled, and the key consumed: nothing else")
  (is (= {:consume? false :emit nil :cancel-learn? false}
         (keyboard/decide {:key-id :escape :phase :pressed}))
      "no learn"))

(defn- dc-mouse
  [type]
  (MouseEvent. type 0.0 0.0 0.0 0.0 MouseButton/PRIMARY 1 false false false false true false false false false false nil))

(defn- dc-toolbar-label
  [state]
  (first (:children (#'toolbar/blackout-button {:fx/context (fx/create-context state state/cache-factory)}))))

(deftest r06-toolbar-blackout-test
  (let [before (dc-vibe-world)
        label (dc-toolbar-label before)
        pointer {:event/type :vibe/pointer :role :blackout}
        press (assoc pointer :fx/event (dc-mouse MouseEvent/MOUSE_PRESSED))
        release (assoc pointer :fx/event (dc-mouse MouseEvent/MOUSE_RELEASED))]
    (is (= ["blackout-btn" "BLACKOUT" false] ((juxt :id :text :focus-traversable) label)))
    (is (= [pointer pointer pointer pointer]
           ((juxt :on-mouse-pressed :on-mouse-released :on-touch-pressed :on-touch-released) label))
        "pressed on mouse or touch down, as Perform's pad")
    (let [dark (dark-contract-at before [[press 2000] [release 2100]])]
      (is (dc-dark? dark) "a press: R7's dark")
      (is (= #{[2 0]} (dc-held dark)))
      (is (= "BLACKOUT ON · hold 1 s" (:text (dc-toolbar-label dark))))
      (is (dc-dark? (dark-contract-at dark [[press 3000] [release 3300]])) "a tap while on: still dark")
      (let [back (dark-contract-at dark [[press 4000] [release 5200]])]
        (is (not (dc-dark? back)) "a hold of a second, then its release: R12")
        (is (= #{[0 1] [2 0]} (dc-lit back)))))))

(deftest r07-blackout-pad-test
  (let [before (dc-vibe-world)
        dark (dark-contract-run before [{:event/type :projectors/toggle-calibration :projector-id :p1}
                                        (dc-press :blackout)]
                                2000)]
    (is (= #{[0 1] [0 0] [2 0]} (dc-lit before)) "the fixture plays the bed, a HIT and a grid cue")
    (is (true? (get-in before [:chains :effect-chains [0 3] :active?])) "and the FX set")
    (is (dc-dark? dark))
    (is (= #{} (dc-lit dark)) "the transport stopped")
    (is (= #{[2 0]} (dc-held dark)) "the grid cue held")
    (is (= {} (get-in dark [:vibe-runtime :voices])) "the vibe's voices off")
    (is (false? (get-in dark [:chains :effect-chains [0 3] :active?])) "its FX cells off")
    (is (nil? (get-in dark [:projector-ui :calibrating-projector-id])) "the test pattern goes off")
    (testing "while on, a tap: nothing but the notice"
      (let [s (dark-contract-at dark [[(dc-press :blackout) 3000] [(dc-release :blackout) 3200]])]
        (is (dc-dark? s))
        (is (= #{} (dc-lit s)))
        (is (= "BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back." (get-in s [:ui :notice :text])))))
    (testing "while on, a hold of 1 s, then its release: the light comes back (R12)"
      (let [back (dc-restore dark 3000)]
        (is (not (dc-dark? back)))
        (is (= #{[0 1] [2 0]} (dc-lit back)))))
    (testing "its learned note is the same press, and the same hold"
      (let [note {:source :midi :channel 0 :note 40}
            bound (assoc-in before [:config :input :trigger-map] {note {:type :vibe :role :blackout}})
            on (fn [t] {:event/type :trigger/input :input-event (assoc note :type :note-on :velocity 1.0 :timestamp t)})
            off (fn [t] {:event/type :trigger/input :input-event (assoc note :type :note-off :velocity 0.0 :timestamp t)})
            s (dark-contract-at bound [[(on 2000) 2000] [(off 2100) 2100]])]
        (is (dc-dark? s))
        (is (= #{[2 0]} (dc-held s)))
        (is (dc-dark? (dark-contract-at s [[(on 3000) 3000] [(off 3400) 3400]])) "a short press: still dark")
        (is (not (dc-dark? (dark-contract-at s [[(on 3000) 3000] [(off 4000) 4000]]))) "a second: the light")))))

(deftest r08-start-during-blackout-test
  (let [dark (dc-blackout-world)
        s (dark-contract-run dark [(dc-click 1 0)] 3000)]
    (is (dc-dark? s))
    (is (= #{} (dc-lit s)) "nothing")
    (is (= #{[2 0] [1 0]} (dc-held s)) "the start joins the held cues")
    (is (= (get-in dark [:playback :pulses :cue]) (get-in s [:playback :pulses :cue])) "and writes no :cue pulse")
    (is (= {} (get-in s [:vibe-runtime :voices])) "the vibe keys stay off")))

(deftest r09-play-during-blackout-test
  (let [dark (dc-blackout-world)]
    (let [s (dark-contract-run dark [dc-play] 3000)]
      (is (= #{} (dc-lit s)) "nothing")
      (is (= "BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back." (get-in s [:ui :notice :text]))
          "and the notice"))
    (is (= {:event/type :transport/play} (:on-action (first (dc-menu dark)))) "Space and Transport → Play")))

(deftest r10-vibe-keys-during-blackout-test
  (let [dark (dc-blackout-world)]
    (doseq [role [:hit :accent :flash :vibe]]
      (let [s (dark-contract-run dark [(dc-press role) (dc-release role)] 3000)]
        (is (= (:playback dark) (:playback s)) (str role " lights nothing"))
        (is (= (dissoc (:vibe-runtime dark) :held) (dissoc (:vibe-runtime s) :held)) (str role " changes no voice"))))))

(defn- dc-chase-on
  [state]
  {:event/type :show-clock/apply-chase
   :cell dc-tc-key :active? true :chase-id [:mtc 7]
   :document-id dc-doc
   :source-version (playback/source-version state dc-tc-key)
   :expected-owner :none
   :start {:restart (get-in state [:playback :requests :restart :id]) :allowed? true}
   :clock {:chase-id [:mtc 7]}})

(deftest r11-timecode-during-blackout-test
  (testing "with nothing held, it waits held too"
    (let [dark (-> (dark-contract-world) (dark-contract-run [(dc-press :blackout)]))
          s (dark-contract-run dark [(dc-chase-on dark)])]
      (is (dc-dark? dark))
      (is (= #{} (dc-held dark)))
      (is (= #{dc-tc-key} (dc-held s)))))
  (testing "with cues held, it waits held"
    (let [dark (dc-blackout-world)
          s (dark-contract-run dark [(dc-chase-on dark)])]
      (is (= #{[2 0] dc-tc-key} (dc-held s))))))

(deftest r12-restore-test
  (let [dark (dark-contract-run (dc-blackout-world)
                                [{:event/type :projectors/toggle-calibration :projector-id :p1}]
                                3000)
        [back effects] (dark-contract-step (dark-contract-at dark [[(dc-press :blackout) 4000]])
                                           (dc-release :blackout) 5000)]
    (is (= [{:event/type :transport/play}] (keep :dispatch effects))
        "the hold's release dispatches Play, run inline in the same turn")
    (is (not (dc-dark? back)))
    (is (= #{[0 1] [2 0]} (dc-lit back)) "the bed and every held cue")
    (is (true? (get-in back [:chains :effect-chains [0 3] :active?])) "and the FX set")
    (is (nil? (get-in back [:projector-ui :calibrating-projector-id])) "no test pattern comes back")
    (testing "with a start and a Toggle off during BLACKOUT"
      (let [s (dc-restore (dark-contract-run dark [(dc-click 1 0) (dc-click 2 0)] 5000) 6000)]
        (is (= #{[0 1] [1 0]} (dc-lit s)) "the start comes back, the cell toggled off doesn't")))))

(deftest r13-test-pattern-test
  (let [dark (dc-blackout-world)
        [on effects] (dark-contract-step dark {:event/type :projectors/toggle-calibration :projector-id :p1} 3000)
        [identified id-effects] (dark-contract-step dark {:event/type :projectors/identify :projector-id :p2} 20000)]
    (is (nil? (get-in on [:projector-ui :calibrating-projector-id])) "the toggle doesn't turn it on")
    (is (nil? (get-in (dark-contract-run (assoc-in dark [:projector-ui :calibrating-projector-id] :p1)
                                         [{:event/type :projectors/toggle-calibration :projector-id :p1}])
                      [:projector-ui :calibrating-projector-id]))
        "it only turns it off")
    (is (= [] (into [] (comp (map :dialog) (filter some?)) effects)) "without asking")
    (is (= {} (get-in identified [:projector-ui :identify])) "Identify changes nothing")
    (is (not-any? :dispatch-later id-effects))))

(deftest r14-stream-stop-test
  (let [playing (dc-playing-world)
        [s effects] (dark-contract-step playing {:event/type :idn/stop-multi-streaming} 3000)]
    (is (false? (get-in s [:backend :streaming :running?])))
    (is (true? (:multi-engine/stop (first effects))) "every engine stopped")
    (is (= (:playback playing) (:playback s)) "the cues keep their state")
    (is (nil? (get-in s [:ui :dialogs :confirmation :open?])) "it never asks")
    (is (= #{[0 0] dc-s1-key} (dc-lit (dark-contract-run s [{:event/type :idn/start-multi-streaming}])))
        "Stream lights what plays")))

(defn- dc-outcome
  [state]
  {:lit (dc-lit state) :held (dc-held state) :dark? (dc-dark? state)
   :voices (set (keys (get-in state [:vibe-runtime :voices])))
   :pattern (get-in state [:projector-ui :calibrating-projector-id])
   :identify (set (keys (get-in state [:projector-ui :identify])))
   :streaming? (get-in state [:backend :streaming :running?])})

(deftest r15-show-lock-test
  (let [lock #(assoc-in % [:ui :show-lock?] true)
        rows [[(dc-playing-world) [dc-stop]]
              [(dark-contract-run (dc-playing-world) [dc-stop]) [dc-play]]
              [(dark-contract-run (dc-playing-world) [dc-stop]) [(dc-click 1 0)]]
              [(dc-vibe-world) [(dc-press :blackout)]]
              [(dc-vibe-world) [{:event/type :vibe/blackout-on}]]
              [(dc-blackout-world) [(dc-click 1 0)]]
              [(assoc-in (dc-blackout-world) [:projector-ui :calibrating-projector-id] :p1)
               [{:event/type :projectors/toggle-calibration :projector-id :p1}]]
              [(dc-playing-world) [{:event/type :idn/stop-multi-streaming}]]]]
    (doseq [[state events] rows
            :let [free (dark-contract-run state events 5000)
                  locked (dark-contract-run (lock state) events 5000)]]
      (is (not-any? #(contains? show-lock/blocked-events (:event/type %)) events))
      (is (not= (dc-outcome state) (dc-outcome free)) (str (mapv :event/type events) " changes something"))
      (is (= (dc-outcome free) (dc-outcome locked)) (str (mapv :event/type events) " isn't refused")))
    (testing "the hold that brings the light back"
      (let [dark (dc-blackout-world)]
        (is (= (dc-outcome (dc-restore dark 5000)) (dc-outcome (dc-restore (lock dark) 5000))))
        (is (not (dc-dark? (dc-restore (lock dark) 5000))))))))

(deftest r16-new-and-open-test
  (let [dark (dc-blackout-world)]
    (doseq [[label s] [["File → New" (persistent/default-show-state dark nil)]
                       ["File → Open" (persistent/apply-loaded-project dark (persistent/project-files dark) "x.zip")]]]
      (testing label
        (is (dc-dark? s) "BLACKOUT stays on")
        (is (= #{} (dc-lit s)) "nothing plays")))
    (let [opened (persistent/apply-loaded-project dark (persistent/project-files dark) "x.zip")
          s (dark-contract-run opened [(dc-click 1 0)])]
      (is (= #{} (dc-lit s)) "the next start waits held")
      (is (= #{[1 0]} (dc-held s))))))

(deftest r17-saved-stop-all-binding-test
  (let [note {:source :midi :channel 0 :note 40}
        bound (assoc-in (dc-playing-world) [:config :input :trigger-map] {note {:type :stop-all}})
        [s effects] (dark-contract-step bound {:event/type :trigger/input
                                               :input-event (assoc note :type :note-on :velocity 1.0 :timestamp 3000)}
                                        3000)]
    (is (= :transport/stop (get-in (first effects) [:dispatch :event/type])))
    (is (= #{} (dc-lit s)) "as R1")
    (is (= #{[0 0] dc-s1-key} (dc-held s)))
    (is (not (dc-dark? s)))))

(deftest r18-hold-without-release-test
  (let [dark (dc-blackout-world)]
    (is (= {} (get-in dark [:vibe-runtime :held])) "the press that turned it on records no hold")
    (doseq [[label src event] [["focus lost" :pad {:event/type :vibe/release-all :only :pad}]
                               ["a retired device" :input {:event/type :vibe/release-all :only :input :roles #{:blackout}}]
                               ["the watchdog" :pad {:event/type :vibe/release :role :blackout :reason :watchdog}]]]
      (let [held (dark-contract-at dark [[(assoc (dc-press :blackout) :src src) 3000]])
            s (dark-contract-run held [event] 65000)]
        (is (= {:blackout {:at 3000 :src src}} (get-in held [:vibe-runtime :held])) label)
        (is (= {} (get-in s [:vibe-runtime :held])) (str label ": the hold goes"))
        (is (dc-dark? s) (str label ": BLACKOUT stays on"))
        (is (dc-dark? (dark-contract-at s [[(dc-release :blackout) 66000]])) (str label ": a late release does nothing"))
        (is (= #{} (dc-lit s)) label)))))

(deftest r19-undo-while-dark-test
  (let [moved (dark-contract-run (dark-contract-world)
                                 [(dc-click 0 0)
                                  {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 3 :to-row 0}
                                  (dc-click 1 0)])]
    (doseq [[label dark] [["stopped" (dark-contract-run moved [dc-stop] 3000)]
                          ["in BLACKOUT" (dark-contract-run moved [(dc-press :blackout)] 3000)]]]
      (testing label
        (let [undone (dark-contract-run dark [{:event/type :edit/undo}] 4000)
              redone (dark-contract-run undone [{:event/type :edit/redo}] 5000)]
          (is (= #{[3 0] [1 0]} (dc-held dark)))
          (is (= #{} (dc-lit undone)) "the transport stays stopped")
          (is (= #{[0 0] [1 0]} (dc-held undone)) "the moved cue goes back with its intent, and none starts")
          (is (= #{} (dc-lit redone)))
          (is (= #{[3 0] [1 0]} (dc-held redone))))))))
