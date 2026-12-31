(ns laser-show.events.dark-contract-test
  "Stop, E-STOP and BLACKOUT, one test per row: what each stop control does,
   and what may light after it. Each row asserts what the code does as it
   is; a change to a row changes its test in the same commit. States go through the real
   pipeline, each :dispatch run inline in the same turn."
  (:require [laser-show.state.grid :as grid-layout]
            [laser-show.test-support.grid :as tg] [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.input.keyboard :as keyboard]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.test-support.desc :as desc]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.views.components.dark-controls :as dark-controls]
            [laser-show.views.components.title-bar :as title-bar])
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
  {:id :vibe-1 :name "Shapes" :color "#4A90D9" :allow-audience? false
   :hit {:cells [(tg/ck 0 0)] :select :shuffle :mode :decay :beats 1.0}
   :accent {:cells [] :select :shuffle :mode :decay :beats 2.0}
   :flash {:cue nil :fx [] :solo? false}
   :bed (tg/ck 0 1) :fx [(tg/fk 0 3)]})

(def ^:private ^:dynamic *dc-one-at-a-time* #{})

(defn- dark-contract-world []
  (-> (domains/build-initial-state)
      (assoc-in [:grid :one-at-a-time] *dc-one-at-a-time*)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:project :document-id] dc-doc)
      (tg/set-cues {[0 0] {:items [dc-circle] :trigger-mode :toggle}
                                       [1 0] {:items [dc-circle] :trigger-mode :retrigger}
                                       [2 0] {:items [dc-circle]}
                                       [0 1] {:items [dc-circle]}})
      (tg/set-fxs {[0 3] {:items [{:effect-id :scale}] :active? false}})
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

(defn- dc-estop? [state] (true? (get-in state [:vibe-runtime :estop?])))

(defn- dc-blackout? [state] (true? (get-in state [:vibe-runtime :blackout?])))

(defn- dc-click [col row] {:event/type :grid/trigger-cell :col col :row row})
(def ^:private dc-stop {:event/type :transport/stop})
(def ^:private dc-play {:event/type :transport/play})
(defn- dc-press [role] {:event/type :vibe/press :role role :src :pad})
(defn- dc-release [role] {:event/type :vibe/release :role role :src :pad})

(defn- dark-contract-at
  [state timed]
  (reduce (fn [s [e t]] (first (dark-contract-step s e t))) state timed))

(defn- dc-clear
  [state t]
  (dark-contract-at state [[(dc-press :estop) t] [(dc-release :estop) (+ t engine/clear-hold-ms)]]))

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

(defn- dc-estop-world
  []
  (dark-contract-run (dc-vibe-world) [(dc-press :estop)] 2000))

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
    (is (= #{dc-s1-key} (dc-lit (dark-contract-run stopped [{:event/type :timeline/play-from-cursor :show-id dc-s1}])))
        "and Space in the editor on the held show")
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
        stopped (dark-contract-run playing [dc-stop])
        blackout {:text "BLACKOUT" :accelerator [:escape] :on-action {:event/type :vibe/press :role :blackout}}
        estop-item (fn [state] (select-keys (desc/by-id {:children (dc-menu state)} "transport-estop-item")
                                            [:text :accelerator :disable :on-action]))]
    (doseq [[label state] [["playing" playing] ["stopped" stopped] ["idle" (dark-contract-world)]
                           ["after BLACKOUT" (dark-contract-run playing [(dc-press :blackout)])]]]
      (is (= blackout (dc-escape-item state)) (str label ": a visible BLACKOUT, never greyed out"))
      (let [dark (dark-contract-run state [(:on-action (dc-escape-item state))])]
        (is (dc-blackout? dark) (str label ": BLACKOUT on (R7's press)"))
        (is (not (dc-estop? dark)) label)
        (is (= #{} (dc-lit dark)) label)
        (is (= (dc-intents state) (dc-held dark)) (str label ": every cue held"))))
    (testing "E-STOP's item turns it on, has no key, and never turns it off"
      (is (= {:text "E-STOP" :disable false :on-action {:event/type :vibe/estop-on}} (estop-item playing)))
      (is (= {:text "E-STOP is on" :disable true :on-action {:event/type :vibe/estop-on}} (estop-item (dc-estop-world)))))
    (testing "Escape during E-STOP leaves it on, and the playback as it was (R23)"
      (let [dark (dc-estop-world)
            s (dark-contract-run dark [(:on-action (dc-escape-item dark))] 3000)]
        (is (= blackout (dc-escape-item dark)))
        (is (dc-estop? s))
        (is (= (:playback dark) (:playback s)))))))

(deftest r05-escape-during-a-learn-test
  (is (= {:consume? true :emit :hold :cancel-learn? true}
         (keyboard/decide {:key-id :escape :phase :pressed :learning :press}))
      "the learn cancelled, and the key consumed, its repeats too: nothing else")
  (is (= {:consume? false :emit :hold :cancel-learn? false}
         (keyboard/decide {:key-id :escape :phase :pressed}))
      "no learn"))

(defn- dc-mouse
  [type]
  (MouseEvent. type 0.0 0.0 0.0 0.0 MouseButton/PRIMARY 1 false false false false true false false false false false nil))

(defn- dc-context
  [state]
  {:fx/context (fx/create-context state state/cache-factory)})

(defn- dc-estop-label
  [state]
  (first (:children (dark-controls/estop-button (assoc (dc-context state) :id-prefix "")))))

(defn- dc-blackout-label
  [state]
  (dark-controls/blackout-button (assoc (dc-context state) :id-prefix "")))

(deftest r06-toolbar-estop-test
  (let [before (dc-vibe-world)
        label (dc-estop-label before)
        pointer {:event/type :vibe/pointer :role :estop}
        press (assoc pointer :fx/event (dc-mouse MouseEvent/MOUSE_PRESSED))
        release (assoc pointer :fx/event (dc-mouse MouseEvent/MOUSE_RELEASED))]
    (is (= ["estop-btn" "E-STOP" false] ((juxt :id :text :focus-traversable) label)))
    (is (= [pointer pointer pointer pointer]
           ((juxt :on-mouse-pressed :on-mouse-released :on-touch-pressed :on-touch-released) label))
        "pressed on mouse or touch down")
    (let [dark (dark-contract-at before [[press 2000] [release 2100]])]
      (is (dc-estop? dark) "a press: E-STOP on")
      (is (= #{} (dc-lit dark)))
      (is (= #{} (dc-held dark)) "every cue let go")
      (is (= {} (get-in dark [:vibe-runtime :voices])))
      (is (= "E-STOP ON · hold 1 s" (:text (dc-estop-label dark))))
      (is (dc-estop? (dark-contract-at dark [[press 3000] [release 3300]])) "a tap while on: still on")
      (let [back (dark-contract-at dark [[press 4000] [release 5200]])]
        (is (not (dc-estop? back)) "a hold of a second, then its release: R12")
        (is (= {} (get-in back [:playback :active-cues])) "and nothing comes back")))))

(deftest r07-blackout-pad-test
  (let [before (dc-vibe-world)
        dark (dark-contract-run before [{:event/type :projectors/toggle-calibration :projector-id :p1}
                                        (dc-press :blackout)]
                                2000)]
    (is (= #{[0 1] [0 0] [2 0]} (dc-lit before)) "the fixture plays the bed, a HIT and a grid cue")
    (is (true? (get-in before (tg/fx-path before [0 3] :active?))) "and the FX set")
    (is (dc-blackout? dark))
    (is (not (dc-estop? dark)))
    (is (= #{} (dc-lit dark)) "the transport stopped")
    (is (= #{[2 0] [0 1]} (dc-held dark)) "the grid cue and the bed held; the HIT stops")
    (is (= #{:bed} (set (keys (get-in dark [:vibe-runtime :voices])))) "the vibe's momentary voices off")
    (is (true? (get-in dark (tg/fx-path dark [0 3] :active?))) "its FX set held with the look")
    (is (nil? (get-in dark [:projector-ui :calibrating-projector-id])) "the test pattern goes off")
    (is (= {} (get-in dark [:vibe-runtime :held])) "no hold")
    (testing "the toolbar's BLACKOUT is the same press, lit while on"
      (let [label (dc-blackout-label before)
            pointer {:event/type :vibe/pointer :role :blackout}]
        (is (= ["blackout-btn" "BLACKOUT" pointer pointer] ((juxt :id :text :on-mouse-pressed :on-touch-pressed) label)))
        (is (not-any? #{"blackout-btn-on"} (:style-class label)))
        (is (some #{"blackout-btn-on"} (:style-class (dc-blackout-label dark))))
        (is (= [pointer pointer] ((juxt :on-mouse-pressed :on-touch-pressed) (dc-blackout-label dark)))
            "and still the same press then: never a Play")))
    (testing "a second press, a tap or a hold: still dark"
      (doseq [[label up] [["a tap" 3200] ["a hold" 5000]]]
        (let [s (dark-contract-at dark [[(dc-press :blackout) 3000] [(dc-release :blackout) up]])]
          (is (dc-blackout? s) label)
          (is (= #{} (dc-lit s)) label)
          (is (= #{[2 0] [0 1]} (dc-held s)) label))))
    (testing "its learned note is the same press"
      (let [note {:source :midi :channel 0 :note 40}
            bound (assoc-in before [:config :input :trigger-map] {note {:type :vibe :role :blackout}})
            on (fn [t] {:event/type :trigger/input :input-event (assoc note :type :note-on :velocity 1.0 :timestamp t)})
            off (fn [t] {:event/type :trigger/input :input-event (assoc note :type :note-off :velocity 0.0 :timestamp t)})
            s (dark-contract-at bound [[(on 2000) 2000] [(off 2100) 2100]])]
        (is (dc-blackout? s))
        (is (= #{[2 0] [0 1]} (dc-held s)))
        (is (= #{} (dc-lit (dark-contract-at s [[(on 3000) 3000] [(off 4000) 4000]]))) "again, held a second: still dark")
        (is (= #{} (dc-lit (dark-contract-at s [[(on 3000) 3000] [(on 3100) 3100]]))) "a press with no release between: still dark")))))

(deftest r08-start-during-estop-test
  (let [dark (dc-estop-world)
        s (dark-contract-run dark [(dc-click 1 0)] 3000)]
    (is (dc-estop? s))
    (is (= #{} (dc-lit s)) "nothing")
    (is (= #{[1 0]} (dc-held s)) "the start joins the held cues")
    (is (= (get-in dark [:playback :pulses :cue]) (get-in s [:playback :pulses :cue])) "and writes no :cue pulse")
    (is (= {} (get-in s [:vibe-runtime :voices])) "the vibe keys stay off")
    (testing "Play on a show already held: held still"
      (let [waiting (dark-contract-run dark [{:event/type :shows/play :show-id dc-s1}] 3000)]
        (doseq [event [{:event/type :timeline/play-from-cursor :show-id dc-s1}
                       {:event/type :timeline/toggle-play :show-id dc-s1}
                       {:event/type :shows/toggle-play}]
                :let [s (dark-contract-run waiting [event] 4000)]]
          (is (= [#{} #{dc-s1-key}] [(dc-lit s) (dc-held s)]) (str (:event/type event))))))))

(deftest r09-play-during-estop-test
  (let [dark (dc-estop-world)]
    (let [s (dark-contract-run dark [dc-play] 3000)]
      (is (= #{} (dc-lit s)) "nothing")
      (is (= "E-STOP is on. Hold E-STOP for 1 s to clear it." (get-in s [:ui :notice :text]))
          "and the notice"))
    (is (= {:event/type :transport/play} (:on-action (first (dc-menu dark)))) "Space and Transport → Play")))

(deftest r10-vibe-keys-during-estop-test
  (let [dark (dc-estop-world)]
    (doseq [role [:hit :accent :flash :vibe :blackout]]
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

(deftest r11-timecode-during-estop-test
  (testing "with nothing held, it waits held"
    (let [dark (-> (dark-contract-world) (dark-contract-run [(dc-press :estop)]))
          s (dark-contract-run dark [(dc-chase-on dark)])]
      (is (dc-estop? dark))
      (is (= #{} (dc-held dark)))
      (is (= #{dc-tc-key} (dc-held s)))))
  (testing "with a start held during it, it waits held too"
    (let [dark (dark-contract-run (dc-estop-world) [(dc-click 1 0)] 3000)
          s (dark-contract-run dark [(dc-chase-on dark)])]
      (is (= #{[1 0] dc-tc-key} (dc-held s))))))

(deftest r12-clear-test
  (let [dark (dark-contract-run (dc-estop-world)
                                [{:event/type :projectors/toggle-calibration :projector-id :p1}
                                 (dc-click 1 0)]
                                3000)
        [back effects] (dark-contract-step (dark-contract-at dark [[(dc-press :estop) 4000]])
                                           (dc-release :estop) 5000)]
    (is (= #{[1 0]} (dc-held dark)) "a start during E-STOP, held")
    (is (= [] (keep :dispatch effects)) "the hold's release dispatches no Play")
    (is (not (dc-estop? back)))
    (is (dc-blackout? back) "dark as after BLACKOUT until something starts: auto-advance and edits wait")
    (is (= {} (get-in back [:playback :active-cues])) "every cue let go: nothing comes back")
    (is (false? (get-in back [:playback :playing?])))
    (is (false? (get-in back (tg/fx-path back [0 3] :active?))) "nor the FX set")
    (is (nil? (get-in back [:projector-ui :calibrating-projector-id])) "nor a test pattern")
    (testing "the next start lights alone"
      (is (= #{[2 0]} (dc-lit (dark-contract-run back [(dc-click 2 0)] 6000)))))))

(deftest r13-test-pattern-test
  (let [dark (dc-estop-world)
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
  {:lit (dc-lit state) :held (dc-held state) :estop? (dc-estop? state) :blackout? (dc-blackout? state)
   :voices (set (keys (get-in state [:vibe-runtime :voices])))
   :pattern (get-in state [:projector-ui :calibrating-projector-id])
   :identify (set (keys (get-in state [:projector-ui :identify])))
   :streaming? (get-in state [:backend :streaming :running?])})

(deftest r15-show-lock-test
  (let [lock #(assoc-in % [:ui :show-lock?] true)
        rows [[(dc-playing-world) [dc-stop]]
              [(dark-contract-run (dc-playing-world) [dc-stop]) [dc-play]]
              [(dark-contract-run (dc-playing-world) [dc-stop]) [(dc-click 1 0)]]
              [(dc-vibe-world) [(dc-press :estop)]]
              [(dc-vibe-world) [(dc-press :blackout)]]
              [(dc-vibe-world) [{:event/type :vibe/estop-on}]]
              [(dc-estop-world) [(dc-click 1 0)]]
              [(dc-blackout-world) [(dc-click 1 0)]]
              [(assoc-in (dc-estop-world) [:projector-ui :calibrating-projector-id] :p1)
               [{:event/type :projectors/toggle-calibration :projector-id :p1}]]
              [(dc-playing-world) [{:event/type :idn/stop-multi-streaming}]]]]
    (doseq [[state events] rows
            :let [free (dark-contract-run state events 5000)
                  locked (dark-contract-run (lock state) events 5000)]]
      (is (not-any? #(contains? show-lock/blocked-events (:event/type %)) events))
      (is (not= (dc-outcome state) (dc-outcome free)) (str (mapv :event/type events) " changes something"))
      (is (= (dc-outcome free) (dc-outcome locked)) (str (mapv :event/type events) " isn't refused")))
    (testing "the hold that clears E-STOP"
      (let [dark (dc-estop-world)]
        (is (= (dc-outcome (dc-clear dark 5000)) (dc-outcome (dc-clear (lock dark) 5000))))
        (is (not (dc-estop? (dc-clear (lock dark) 5000))))))))

(deftest r16-new-and-open-test
  (let [dark (dc-estop-world)]
    (doseq [[label s] [["File → New" (persistent/default-show-state dark nil)]
                       ["File → Open" (persistent/apply-loaded-project dark (persistent/project-files dark) "x.zip")]]]
      (testing label
        (is (dc-estop? s) "E-STOP stays on")
        (is (= #{} (dc-lit s)) "nothing plays")))
    (let [opened (persistent/apply-loaded-project dark (persistent/project-files dark) "x.zip")
          s (dark-contract-run opened [(dc-click 1 0)])]
      (is (= #{} (dc-lit s)) "the next start waits held")
      (is (= #{[1 0]} (dc-held s))))))

(deftest r17-toolbar-test
  (let [tree (desc/main-window (dc-playing-world) :grid)]
    (is (nil? (desc/by-id tree "play-btn")) "no ▶")
    (is (nil? (desc/by-id tree "stop-btn")) "no ■")
    (doseq [id ["retrigger-btn" "estop-btn" "blackout-btn"]]
      (is (some? (desc/by-id tree id)) id)))
  (let [note {:source :midi :channel 0 :note 40}
        bound (assoc-in (dc-playing-world) [:config :input :trigger-map] {note {:type :stop-all}})
        s (dark-contract-run bound [{:event/type :trigger/input
                                     :input-event (assoc note :type :note-on :velocity 1.0 :timestamp 3000)}]
                             3000)]
    (is (= #{[0 0] dc-s1-key} (dc-lit s)) "a saved {:type :stop-all} binding does nothing")))

(deftest r18-hold-without-release-test
  (let [dark (dc-estop-world)]
    (is (= {} (get-in dark [:vibe-runtime :held])) "the press that turned it on records no hold")
    (doseq [[label event] [["focus lost" {:event/type :vibe/release-all :only :pad}]
                           ["the watchdog" {:event/type :vibe/release :role :estop :reason :watchdog}]]]
      (let [held (dark-contract-at dark [[(dc-press :estop) 3000]])
            s (dark-contract-run held [event] 65000)]
        (is (= {:estop {:at 3000 :src :pad}} (get-in held [:vibe-runtime :held])) label)
        (is (= {} (get-in s [:vibe-runtime :held])) (str label ": the hold goes"))
        (is (dc-estop? s) (str label ": E-STOP stays on"))
        (is (dc-estop? (dark-contract-at s [[(dc-release :estop) 66000]])) (str label ": a late release does nothing"))
        (is (= #{} (dc-lit s)) label)))))

(deftest r19-undo-while-dark-test
  (let [moved (dark-contract-run (dark-contract-world)
                                 [(dc-click 0 0)
                                  {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 3 :to-row 0}
                                  (dc-click 1 0)])]
    (doseq [[label dark] [["stopped" (dark-contract-run moved [dc-stop] 3000)]
                          ["after BLACKOUT" (dark-contract-run moved [(dc-press :blackout)] 3000)]]]
      (testing label
        (let [undone (dark-contract-run dark [{:event/type :edit/undo}] 4000)
              redone (dark-contract-run undone [{:event/type :edit/redo}] 5000)]
          (is (= #{[3 0] [1 0]} (dc-held dark)))
          (is (= #{} (dc-lit undone)) "the transport stays stopped")
          (is (= #{[0 0] [1 0]} (dc-held undone)) "the moved cue goes back with its intent, and none starts")
          (is (= #{} (dc-lit redone)))
          (is (= #{[3 0] [1 0]} (dc-held redone))))))))

(deftest r20-start-after-blackout-test
  (let [dark (dc-blackout-world)]
    (doseq [[label event lit] [["a click" (dc-click 1 0) #{[1 0] [2 0] [0 1]}]
                               ["a show's start" {:event/type :shows/play :show-id dc-s1} #{dc-s1-key [2 0] [0 1]}]
                               ["HIT" (dc-press :hit) #{[0 0] [2 0] [0 1]}]
                               ["Play" dc-play #{[2 0] [0 1]}]]]
      (let [s (dark-contract-run dark [event] 3000)]
        (is (= lit (dc-lit s)) (str label " lights, and brings the held cues and the bed back with it"))
        (is (not (dc-blackout? s)) (str label " ends BLACKOUT"))
        (is (true? (get-in s (tg/fx-path s [0 3] :active?))) (str label ": the FX set with them"))
        (is (nil? (get-in s [:projector-ui :calibrating-projector-id])) (str label ": no test pattern")))))
  (testing "a show it holds lights with one press of Play, wherever Play is"
    (let [playing (-> (dc-vibe-world)
                      (dark-contract-run [{:event/type :shows/play :show-id dc-s1}])
                      (assoc-in [:ui :timeline-editor dc-s1 :cursor-beat] 6.0))
          run-of #(get-in % [:playback :active-cues dc-s1-key :run])]
      (doseq [[held before] [["playing" playing]
                             ["paused" (dark-contract-run playing [{:event/type :shows/toggle-play}])]]
              [label event start] [["the editor's Space" {:event/type :timeline/play-from-cursor :show-id dc-s1} 6.0]
                                   ["the editor's Shift+Space" {:event/type :timeline/continue-play :show-id dc-s1} 6.0]
                                   ["the editor's ▶" {:event/type :timeline/toggle-play :show-id dc-s1} 6.0]
                                   ["the player's ▶" {:event/type :shows/toggle-play} 0.0]]
              :let [dark (dark-contract-run before [(dc-press :blackout)] 2000)
                    s (dark-contract-run dark [event] 3000)
                    label (str label ", " held " before")]]
        (is (contains? (dc-held dark) dc-s1-key) label)
        (is (= #{dc-s1-key [2 0] [0 1]} (dc-lit s)) label)
        (is (= [false start nil] [(dc-blackout? s)
                                  (get-in s [:playback :active-cues dc-s1-key :start-beat])
                                  (get-in s [:playback :active-cues dc-s1-key :paused?])])
            label)
        (is (not= (run-of dark) (run-of s)) (str label ": a new run")))
      (testing "one that follows timecode comes back with the rest, as from Space in the main window"
        (let [chased (dc-vibe-world)
              dark (dark-contract-run chased [(dc-chase-on chased) (dc-press :blackout)] 2000)]
          (is (contains? (dc-held dark) dc-tc-key))
          (doseq [type [:timeline/play-from-cursor :timeline/continue-play :timeline/toggle-play :shows/toggle-play]
                  :let [event {:event/type type :show-id dc-tc}
                        s (dark-contract-run (assoc-in dark [:ui :shows :manual] dc-tc) [event] 3000)]]
            (is (= (dc-held dark) (dc-lit s)) (str type))
            (is (not (dc-blackout? s)) (str type))
            (is (= (:playback s) (:playback (dark-contract-run s [event] 4000))) (str type " while it plays: timecode's")))))
      (testing "and the editor's ■ lets it go in the dark"
        (let [s (dark-contract-run playing [(dc-press :blackout) {:event/type :timeline/stop :show-id dc-s1}] 2000)]
          (is (= #{} (dc-lit s)))
          (is (= #{[2 0] [0 1]} (dc-held s))))))))

(def ^:private dc-vibe-2
  (assoc dc-vibe :id :vibe-2 :name "Lines" :bed (tg/ck 1 0)))

(deftest r21-nothing-starts-by-itself-after-blackout-test
  (let [two (-> (dark-contract-world)
                (update-in [:config :vibes] assoc :order [:vibe-1 :vibe-2] :library {:vibe-1 dc-vibe :vibe-2 dc-vibe-2})
                (assoc-in [:vibe-runtime :auto?] true)
                (dark-contract-run [(dc-press :hit)]))
        dark (dark-contract-run two [(dc-press :blackout)] 2000)
        later 1.0e7]
    (is (some? (rotation/due two later 120.0)) "lit, the vibe would move on")
    (is (nil? (rotation/due dark later 120.0)) "after BLACKOUT the rotation waits")
    (let [s (dark-contract-run dark [{:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :bed :col 1 :row 0}] 3000)]
      (is (= (tg/ck 1 0) (get-in s [:config :vibes :library :vibe-1 :bed])) "the edit lands")
      (is (= #{} (dc-lit s)) "and lights no bed")
      (is (dc-blackout? s)))
    (testing "nor after Stop, whatever was in play: the new bed waits with the held cues"
      (doseq [[what world] [["HIT and the bed" two]
                            ["and a click's cue" (dark-contract-run two [(dc-click 2 0)] 1500)]
                            ["nothing" (dark-contract-run (assoc-in two [:config :vibes :library :vibe-1 :bed] nil) [(dc-press :estop)])]]
              :let [stopped (if (= "nothing" what)
                              (dark-contract-run (dc-clear world 1500) [(dc-click 2 0) dc-stop (dc-click 2 0)] 4000)
                              (dark-contract-run world [dc-stop] 2000))
                    armed (-> (dark-contract-run stopped [(dc-release :hit)] 3000)
                              (assoc-in [:vibe-runtime :rotation] :armed))]
              [change event] [["auto-advance" {:event/type :vibe/advance :reason :gap :from :vibe-1}]
                              ["an edit of the bed" {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :bed :col 1 :row 0}]
                              ["the vibe removed" {:event/type :vibe/remove :vibe :vibe-1}]]
              :let [s (dark-contract-run armed [event] later)
                    label (str what ", " change)]]
        (is (= #{} (dc-lit s)) label)
        (is (contains? (dc-held s) [1 0]) label)
        (is (= (contains? (dc-held armed) [2 0]) (contains? (dc-held s) [2 0])) label)
        (is (= (dc-held s) (dc-lit (dark-contract-run s [dc-play] later))) label)))
    (testing "a VIBE tap or a pick of a vibe is a start: after Stop its bed lights alone"
      (let [stopped (dark-contract-run two [(dc-click 2 0) dc-stop] 2000)]
        (doseq [events [[(dc-press :vibe) (dc-release :vibe)] [{:event/type :vibe/select :vibe :vibe-2}]]]
          (is (= #{[1 0]} (dc-lit (dark-contract-run stopped events 3000)))))))))

(deftest r22-blackout-latch-generation-test
  (let [note {:source :midi :channel 0 :note 40}
        world (-> (dark-contract-run (dc-vibe-world) [{:event/type :projectors/toggle-calibration :projector-id :p1}] 1500)
                  (assoc-in [:config :input :trigger-map] {note {:type :vibe :role :blackout}}))]
    (doseq [[label event] [["the pad's press" (dc-press :blackout)]
                           ["a pointer" {:event/type :vibe/pointer :role :blackout :fx/event (dc-mouse MouseEvent/MOUSE_PRESSED)}]
                           ["a learned note" {:event/type :trigger/input
                                              :input-event (assoc note :type :note-on :velocity 1.0 :timestamp 2000)}]]]
      (testing label
        (let [[s effects] (dark-contract-step world (assoc event :dark-latch/blackout 41) 2000)
              stamped (filter #(= 41 (get-in % [:state :vibe-runtime :latch-gen])) effects)]
          (is (dc-blackout? s))
          (is (= 41 (get-in s [:vibe-runtime :latch-gen])) "for the show clock to release")
          (is (= 1 (count stamped)) "written once, by the chain's last event")
          (is (every? #(and (false? (get-in % [:state :playback :playing?]))
                            (nil? (get-in % [:state :projector-ui :calibrating-projector-id])))
                      stamped)
              "only a dark state carries it: a tick of a state the press hasn't darkened yet never releases it"))))))

(deftest r23-blackout-during-estop-test
  (let [dark (dc-estop-world)
        [s] (dark-contract-step dark (assoc (dc-press :blackout) :dark-latch/blackout 42) 3000)]
    (is (dc-estop? s))
    (is (not (dc-blackout? s)))
    (is (= (:playback dark) (:playback s)))
    (is (= 42 (get-in s [:vibe-runtime :latch-gen])) "the show clock keeps it until E-STOP is off")))

(defn- dc-flash-world
  [cue mode]
  (-> (dark-contract-world)
      (tg/with-cues (zipmap [[3 0] [4 0] [5 0]] (repeat {:items [dc-circle]})))
      (update-in [:config :vibes] assoc :order [:vibe-1 :vibe-2]
                 :library {:vibe-1 (merge dc-vibe {:hit {:cells [(tg/ck 0 0)] :select :shuffle :mode mode :beats 1.0}
                                                   :accent {:cells [(tg/ck 3 0)] :select :shuffle :mode mode :beats 1.0}
                                                   :flash {:cue (when cue (tg/ck 5 0)) :fx [(tg/fk 1 3)] :solo? true}})
                           :vibe-2 (assoc dc-vibe :id :vibe-2 :name "Lines" :bed (tg/ck 4 0))})
      (tg/with-fx [1 3] {:items [{:effect-id :scale}] :active? false})
      (dark-contract-run [{:event/type :vibe/select :vibe :vibe-1} (dc-click 2 0)])))

(deftest r24-a-press-after-stop-is-all-that-lights-test
  (let [[hit accent flash vibe] (map dc-press [:hit :accent :flash :vibe])
        [hit-up flash-up vibe-up] (map dc-release [:hit :flash :vibe])
        flash-limit (fn [s] {:event/type :vibe/release :role :flash :reason :watchdog
                             :pulse (get-in s [:playback :pulses :flash :id])})
        focus-lost {:event/type :vibe/release-all :only :pad}
        edit-bed {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :bed :col 1 :row 0}
        held #{[0 1] [2 0]}
        rows [["FLASH up" [flash] [flash-up] #{} #{}]
              ["FLASH's limit" [flash] [flash-limit] #{} #{}]
              ["the main window loses focus" [flash] [focus-lost] #{} #{}]
              ["FLASH up, then Play" [flash] [flash-up dc-play] held held]
              ["Play, then FLASH up" [flash] [dc-play flash-up] held held]
              ["a HIT kept down, FLASH up" [flash] [hit flash-up] #{[0 0]} (conj held [0 0])]
              ["an ACCENT kept down, FLASH up" [flash] [accent flash-up] #{[3 0]} (conj held [3 0])]
              ["a HIT kept down, FLASH's limit" [flash] [hit flash-limit] #{[0 0]} (conj held [0 0])]
              ["a VIBE tap, FLASH up" [flash] [vibe vibe-up flash-up] #{[4 0]} #{[4 0] [2 0]}]
              ["a cue clicked, FLASH up" [flash] [(dc-click 1 0) flash-up] #{[1 0]} (conj held [1 0])]
              ["a cue clicked, FLASH's limit" [flash] [(dc-click 1 0) flash-limit] #{[1 0]} (conj held [1 0])]
              ["a show played by hand, FLASH up" [flash] [{:event/type :shows/play :show-id dc-s1} flash-up]
               #{dc-s1-key} (conj held dc-s1-key)]
              ["a HIT, dark again, FLASH up" [flash] [hit :dark flash-up] #{} #{}]
              ["HIT up, down since before FLASH" [hit flash] [hit-up flash-up] #{} #{}]
              ["VIBE up within its tap" [vibe] [vibe-up] #{} #{}]
              ["VIBE up within its tap, then Play" [vibe] [vibe-up dc-play] held held]
              ["a VIBE tap to a vibe whose bed is held" [(dc-click 4 0)] [vibe vibe-up] #{[4 0]} #{[4 0] [2 0]}]]
        cue-rows [["FLASH again, and up" [flash] [flash-up flash flash-up] #{} held]
                  ["FLASH again, kept down" [flash] [flash-up flash] #{[5 0]} #{[5 0] [2 0]}]
                  ["FLASH again, a HIT, FLASH up" [flash] [flash-up flash hit flash-up] #{[0 0]} (conj held [0 0])]]
        fx-rows [["FLASH again, and up" [] [flash flash-up] #{} #{}]
                 ["FLASH, a HIT, FLASH up" [] [flash hit flash-up] #{[0 0]} (conj held [0 0])]
                 ["FLASH, a VIBE tap, FLASH up" [] [flash vibe vibe-up flash-up] #{[4 0]} #{[4 0] [2 0]}]
                 ["FLASH, a VIBE tap to a vibe whose bed is held, FLASH up" [(dc-click 4 0)] [flash vibe vibe-up flash-up]
                  #{[4 0]} #{[4 0] [2 0]}]
                 ["FLASH, an edit of the bed, FLASH up" [] [flash edit-bed flash-up] #{} #{}]]]
    (doseq [cue? [true false]
            mode [:gate :sustain]
            [what before after stopped blacked-out] (concat rows (if cue? cue-rows fx-rows))
            [dark event lit] [["Stop" dc-stop stopped]
                              ["BLACKOUT" (dc-press :blackout) blacked-out]
                              ["E-STOP" (dc-press :estop) #{}]]
            :let [run (fn [s events t] (first (reduce (fn [[s t] e]
                                                        [(dark-contract-run s [(cond (= :dark e) event (fn? e) (e s) :else e)] t) (inc t)])
                                                      [s t] events)))
                  world (run (dc-flash-world cue? mode) before 2000)
                  went-dark (run world [event] 2010)
                  s (run went-dark after 2020)
                  label (str dark ", " what ", FLASH " (if cue? "with a cue" "of effects only") ", HIT " mode)]]
      (is (= #{} (dc-lit went-dark)) label)
      (is (= lit (dc-lit s)) label))))

(deftest every-row-holds-with-every-column-one-at-a-time-test
  (let [rows (->> (ns-interns 'laser-show.events.dark-contract-test)
                  (filter #(re-matches #"r\d\d-.*-test" (name (key %))))
                  (sort-by key)
                  (map val))]
    (is (= 24 (count rows)))
    (binding [*dc-one-at-a-time* (set (range ex/grid-cols))]
      (doseq [row rows]
        (testing (str (symbol row) " with every column one at a time")
          ((:test (meta row))))))))
