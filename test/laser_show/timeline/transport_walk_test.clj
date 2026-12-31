(ns laser-show.timeline.transport-walk-test
  "A seeded walk of the transport, shows, loops, timecode, a CDJ, E-STOP and BLACKOUT through
   the real pipeline, the show clock's reports late or twice: stale reports change nothing, Stop keeps intents, nothing
   plays during E-STOP, a start that opens the transport plays alone (after BLACKOUT, with what was held), a show played by
   hand replaces the last one, loops and playheads stay inside, a bad show stops only itself. TRANSPORT_FUZZ_SEED(S)."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid-layout]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows])
  (:import [java.util SplittableRandom]))

(def ^:private steps 1500)

(def ^:private seeds (walk/seeds "TRANSPORT_FUZZ" [20261201 7 4242]))

(def ^:private tick-ms (/ 1000.0 60))

(defn- timeline [extra]
  (merge {:editor-type :timeline
          :tracks [{:id :t :type :track}]
          :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                   :timeline/start 0.0 :timeline/duration 64.0}]}
         extra))

(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})
(def ^:private opus {:title "Opus" :artist "Eric Prydz" :duration-ms 543000})

(def ^:private short-show #uuid "00000000-0000-0000-0000-0000000000a1")
(def ^:private long-show #uuid "00000000-0000-0000-0000-0000000000a2")
(def ^:private mtc-show #uuid "00000000-0000-0000-0000-0000000000a3")
(def ^:private cdj-show #uuid "00000000-0000-0000-0000-0000000000a4")
(def ^:private manual-shows [short-show long-show])
(def ^:private all-shows [short-show long-show mtc-show cdj-show])

(def ^:private d-foreign-show
  #uuid "00000000-0000-0000-0000-0000000000a5")

(def ^:private session #uuid "00000000-0000-0000-0000-000000000d11")

(def ^:private pressed-show
  #uuid "00000000-0000-0000-0000-0000000000a0")

(def ^:private pressed
  [[0 0] [1 0] pressed-show])

(defn- world-state []
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-00000000d0c3")
      (tg/set-cues {[0 0] {:items [{:type :preset :preset-id :circle :enabled? true}]}
                                       [1 0] {:items [{:type :preset :preset-id :circle :enabled? true}] :trigger-mode :retrigger}})
      (assoc-in [:chains :shows] {short-show (timeline {:name "Short" :timeline/tempo-bpm 120.0 :timeline/length 2.0})
                                  long-show (timeline {:name "Long" :timeline/length 32.0
                                                       :loop {:enabled? true :start 4.0 :duration 4.0}})
                                  mtc-show (timeline {:name "Timecode" :timeline/chase :mtc :timeline/tc-start 3600.0
                                                      :timeline/tempo-bpm 120.0 :timeline/length 16.0})
                                  pressed-show (timeline {:name "Timecode 2" :timeline/chase :mtc :timeline/tc-start 3608.0
                                                          :timeline/tempo-bpm 120.0 :timeline/length 8.0})
                                  cdj-show (timeline {:name "Strobe" :timeline/chase :djlink :timeline/tempo-bpm 128.0
                                                      :show/anchor-ms 120 :show/track strobe :timeline/length 64.0})
                                  d-foreign-show (timeline {:name "Foreign" :timeline/tempo-bpm 100.0 :timeline/length 16.0
                                                          :loop {:enabled? true :start 0.0 :duration 4.0}})})
      (assoc-in [:backend :djlink :session] session)
      (history/mark-clean)))

(defn- run
  ([state event t] (run state event t nil))
  ([state event t runtime]
   (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
         s (or (:state effects) state)
         {:keys [on-read chase-cell] :as read} (:show-clock/read effects)]
     (when-let [k (first (remove #(contains? events/effects %) (keys effects)))]
       (throw (ex-info (str (:event/type event) " returned " k ", an effect events/effects doesn't register") {:effect k})))
     (cond
       (:dispatch effects) (run s (:dispatch effects) t runtime)
       (and runtime on-read (contains? read :chase-cell))
       (run s (assoc on-read :clock {:chase-id (show-time/chase-id runtime chase-cell)}) t runtime)
       :else s))))

(deftest every-effect-key-is-registered-test
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (cond-> (handle event)
                                    (= :timing/set-bpm (:event/type event)) (assoc :a-walk/unregistered true)))]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #":timing/set-bpm returned :a-walk/unregistered"
                            (run (world-state) {:event/type :timing/set-bpm :bpm 99.0} 1)))))
  (is (= 99.0 (get-in (run (world-state) {:event/type :timing/set-bpm :bpm 99.0} 1) [:timing :bpm]))
      "the registered ones pass"))

(defn- deck-event
  [track playing?]
  {:event/type :djlink/decks :session session :mixer? false
   :decks {1 {:player 1 :loaded? true :track track :playing? playing? :on-air? true :master? true
              :caps {:precise? true :metadata? true :beats? true}}}})

(defn- now-ns [now] (long (* (double now) 1e6)))

(defn- inputs
  [{:keys [state mtc deck]} now]
  {:timecode mtc
   :djlink (show-time/djlink-inputs state (if deck {1 deck} {}) (now-ns now))})

(defn- sig
  [state {:keys [event/type cell]}]
  (let [pb (:playback state)
        intent (get-in pb [:active-cues cell])]
    (case type
      :show-clock/cue-ended [(:run intent) (get-in intent [:seek :id]) (get-in pb [:requests :restart :id])
                             (playback/source-version state cell)]
      :show-clock/chase [(playback/intent-owner intent) (playback/source-version state cell)]
      nil)))

(defn- playing? [state] (true? (get-in state [:playback :playing?])))
(defn- intents [state] (get-in state [:playback :active-cues]))

(def ^:private openers
  #{:transport/play :grid/trigger-cell :grid/activate-key :timeline/play :timeline/toggle-play
    :timeline/play-from-cursor :shows/play :shows/toggle-play})

(defn- episode-tick [{:keys [chase-id]}] (nth chase-id 4 nil))

(defn- report-problems
  [world {:keys [report sig0]} before after again]
  (let [{:keys [event/type cell active?]} report
        old? (not= sig0 (sig before report))
        n (episode-tick report)]
    (concat
     (when (and old? (not= before after))
       [(str type " for " cell " came after its position or owner changed, and changed the state")])
     (when (and (= :show-clock/cue-ended type) (not old?)
                (some? (get-in before [:playback :active-cues cell :run]))
                (not (:chasing? (get-in before [:playback :active-cues cell])))
                (not (playback/chases? (shows/cue-at before cell)))
                (contains? (intents after) cell))
       [(str "the end of " cell "'s current run left it playing")])
     (when (not= after again)
       [(str type " for " cell " handled again changed the state")])
     (when (and (not (playing? before)) (playing? after))
       (cond
         (not (and (= :show-clock/chase type) (true? active?)))
         [(str type " for " cell " opened the stopped transport")]

         (not (and n (> (long n) (long (:restart-tick world)))))
         [(str "a chase On for " cell " opened the transport for an episode from before the last Stop or Retrigger")]

         (not (get (:free-at world) n))
         [(str "a chase On for " cell " opened the transport for an episode that began while something was held")]

         (seq (intents before))
         [(str "a chase On for " cell " opened the transport while " (vec (keys (intents before))) " was held")])))))

(defn- deliver-report
  [world held t runtime twice?]
  (let [before (:state world)
        after (run before (:report held) t runtime)
        again (if twice? (run after (:report held) t runtime) after)]
    [(assoc world :state again) (report-problems world held before after again)]))

(defn- playhead-problems
  [state runtime]
  (for [{:keys [cell accumulated-beats]} (concat (vals (:runs runtime))
                                                (map (fn [[k t]] (assoc t :cell k))
                                                     (remove (comp :stopped? val) (:chase runtime))))
        :let [cue (shows/cue-at state cell)
              length (when (cue-chains/timeline-cue? cue) (model/effective-length cue))
              beats accumulated-beats]
        :when (or (not (number? beats))
                  (neg? (double beats))
                  (and length (> (double beats) (+ (double length) 1e-9))))]
    (str "the playhead of " cell " is at " beats (when length (str ", outside [0, " length "]")))))

(defn- loop-problems
  [state]
  (for [id all-shows
        :let [show (get-in state (shows/show-path id))
              {:keys [enabled? start duration]} (:loop show)
              length (model/effective-length show)]
        :when (and enabled? (> (+ (double start) (double duration)) (+ (double length) 1e-9)))]
    (str "the loop of " id " runs to " (+ (double start) (double duration)) ", past the show's end at " length)))

(defn- d-stalled-problems
  [before after]
  (when (= (get-in before [:applied :restart]) (get-in after [:applied :restart]))
    (for [[id run] (:runs after)
          :let [was (get-in before [:runs id])]
          :when (and was
                     (not= (shows/play-key d-foreign-show) (:cell run))
                     (not (:paused? run))
                     (not (:ended? was))
                     (not (> (double (:accumulated-ms run)) (double (:accumulated-ms was)))))]
      (str "the run at " (:cell run) " stopped moving at " (:accumulated-ms run) " ms"))))

(defn- d-dark-problems
  [state runtime]
  (for [k (keys (:chase runtime))
        :let [show (shows/cue-at state k)
              text (when (and (playback/chases-mtc? show) (string? (:timeline/tc-start show))) "timecode start")]
        :when text]
    (str k " is chased, its " text " text")))

(defn- tick
  [world n ^SplittableRandom rng]
  (reduce
   (fn [[{:keys [state rt now mtc] :as w} problems] _]
     (let [now (+ now tick-ms)
           t (long now)
           mtc (cond-> mtc (#{:running :freewheel} (:state mtc)) (update :seconds + (/ tick-ms 1000.0)))
           w (assoc w :now now :mtc mtc)
           scrub (when (zero? (.nextInt rng 8))
                   {:key (shows/play-key (nth all-shows (.nextInt rng (count all-shows)))) :beat (* 0.5 (.nextInt rng 80))})
           {:keys [runtime reports]} (show-time/step rt state (assoc (inputs w now) :scrub scrub) now)
           w (-> w
                 (assoc :rt runtime)
                 (assoc-in [:free-at (:tick runtime)] (or (playing? state) (empty? (intents state)))))
           held (mapv (fn [r] {:report r :sig0 (sig state r)}) reports)
           [w problems] (reduce (fn [[w problems] h]
                                  (case (.nextInt rng 10)
                                    (0 1) [w problems]
                                    2 (let [[w p] (deliver-report w h t runtime true)] [w (into problems p)])
                                    (let [[w p] (deliver-report w h t runtime false)] [w (into problems p)])))
                                [w problems]
                                held)]
       [(-> w
            (update :late #(vec (take-last 40 (into % held)))))
        (-> problems
            (into (playhead-problems (:state w) runtime))
            (into (d-stalled-problems rt runtime))
            (into (d-dark-problems (:state w) runtime)))]))
   [world []]
   (range n)))

(defn- one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- length-event
  [^SplittableRandom rng]
  (let [id (one-of rng manual-shows)]
    {:event/type :timeline/apply-op :show-id id
     :op {:op :set-length :beats (when (pos? (.nextInt rng 8))
                                   (if (= id long-show)
                                     (* 0.5 (inc (.nextInt rng 64)))
                                     (* 0.5 (inc (.nextInt rng 8)))))}}))

(defn- loop-event
  [^SplittableRandom rng]
  (let [id (one-of rng manual-shows)]
    (case (.nextInt rng 3)
      0 {:event/type :timeline/toggle-loop :show-id id}
      1 {:event/type :timeline/apply-op :show-id id :op {:op :move-loop :delta (- (* 0.5 (.nextInt rng 33)) 8.0)}}
      {:event/type :timeline/apply-op :show-id id :op {:op :trim-loop-end :to (* 0.5 (.nextInt rng 81))}})))

(defn- random-step
  [^SplittableRandom rng]
  (let [event (fn [e] {:kind :event :event e})
        show #(one-of rng (if (zero? (.nextInt rng 4)) all-shows manual-shows))
        target (one-of rng pressed)
        r100 (.nextInt rng 100)
        dark-step? (< (.nextInt rng 100) 3)]
    (cond
      dark-step? (if (.nextBoolean rng) {:kind :estop :on? (.nextBoolean rng)} {:kind :blackout})
      (< r100 24) {:kind :tick :n (inc (.nextInt rng 40)) :seed (.nextLong rng)}
      (< r100 25) {:kind :malform :what (one-of rng [:tempo :loop-start :tc-start :anchor])}
      (< r100 35) (event {:event/type (one-of rng [:transport/play :transport/stop :transport/retrigger])})
      (< r100 55) (let [id (show)]
                    (event (case (.nextInt rng 9)
                             0 {:event/type :timeline/play :show-id id}
                             1 {:event/type :timeline/play :show-id id :from (* 0.5 (.nextInt rng 80))}
                             2 {:event/type :timeline/toggle-play :show-id id}
                             3 {:event/type :timeline/stop :show-id id}
                             4 {:event/type :timeline/play-from-cursor :show-id id}
                             (5 6) {:event/type :shows/play :show-id id}
                             7 {:event/type (one-of rng [:shows/toggle-play :shows/stop])}
                             {:event/type :timeline/seek :show-id id :beat (- (* 0.5 (.nextInt rng 80)) 1.0)})))
      (< r100 65) (let [type (one-of rng [:grid/trigger-cell :grid/trigger-cell :grid/activate-key :grid/release-key])]
                    (event (if (= pressed-show target)
                             {:event/type :shows/toggle-run :show-id target}
                             (let [[c r] target]
                               (if (= :grid/trigger-cell type)
                                 {:event/type type :col c :row r}
                                 {:event/type type :key (tg/ck c r)})))))
      (< r100 73) {:kind :mtc :mtc (case (.nextInt rng 4)
                                     0 {:state :stopped :seconds nil :fps nil}
                                     1 {:state :freewheel :seconds (+ 3595.0 (* 0.5 (.nextInt rng 34))) :fps 25}
                                     {:state :running :seconds (+ 3595.0 (* 0.5 (.nextInt rng 34))) :fps 25})}
      (< r100 80) {:kind :deck :track (if (zero? (.nextInt rng 5)) opus strobe)
                   :playing? (pos? (.nextInt rng 3)) :ms (* 1000 (.nextInt rng 40))}
      (< r100 88) {:kind :late :back (.nextInt rng 6) :of (one-of rng [nil :show-clock/cue-ended :show-clock/chase])}
      (< r100 90) (event (loop-event rng))
      (< r100 92) (event (length-event rng))
      (< r100 95) {:kind :quiet}
      (< r100 98) (event {:event/type :timeline/apply-op :show-id (one-of rng [mtc-show cdj-show])
                          :op {:op :set-chase :source (one-of rng [nil :mtc :djlink])}})
      :else (event {:event/type (one-of rng [:edit/undo :edit/redo])}))))

(defn- dark? [state] (true? (get-in state [:vibe-runtime :estop?])))

(defn- blackout? [state] (true? (get-in state [:vibe-runtime :blackout?])))

(defn- hand-key
  [state]
  (some-> (get-in state [:ui :shows :manual]) shows/play-key))

(defn- own-key
  [state {:keys [event/type col row show-id] k :key}]
  (case type
    :shows/toggle-play (hand-key state)
    :grid/trigger-cell (grid-layout/key-at state :cues [col row])
    :grid/activate-key k
    (shows/play-key show-id)))

(def ^:private hand-plays
  #{:timeline/toggle-play :timeline/play-from-cursor :shows/play :shows/toggle-play})

(defn- replaced
  [before event after]
  (let [was (hand-key before)
        k (own-key after event)
        intent (get (intents after) k)]
    (when (and was k (not= was k) (contains? hand-plays (:event/type event))
               (playback/running? intent) (not= intent (get (intents before) k))
               (not (:chasing? (get (intents before) was))))
      was)))

(defn- estop-events
  [state on?]
  (cond
    (= on? (dark? state)) []
    on? [[{:event/type :vibe/press :role :estop :src :pad} 0]]
    :else [[{:event/type :vibe/press :role :estop :src :pad} 0]
           [{:event/type :vibe/release :role :estop :src :pad} 1000]]))

(defn- quiet-events
  [state]
  (mapcat (fn [[k {:keys [chasing?]}]]
            (cond
              (grid-layout/cue-key? k) [{:event/type :grid/release-key :key k}]
              chasing? (repeat 2 {:event/type :shows/toggle-run :show-id (shows/key-show-id k)})
              :else [{:event/type :timeline/stop :show-id (shows/key-show-id k)}]))
          (sort-by (comp str key) (intents state))))

(defn- step!
  [world {:keys [kind event] :as step}]
  (let [t (long (+ (:now world) 1.0))
        world (update world :now + 1.0)]
    (case kind
      :tick (tick world (:n step) (SplittableRandom. (long (:seed step))))
      :late (let [late (cond->> (:late world) (:of step) (filterv #(= (:of step) (:event/type (:report %)))))
                  i (- (count late) 1 (:back step))]
              (if (neg? i)
                [world []]
                (deliver-report world (nth late i) t (:rt world) false)))
      :mtc [(assoc world :mtc (:mtc step)) []]
      :malform (case (:what step)
                 (:tempo :loop-start)
                 (let [broken (update-in (:state world) (shows/show-path d-foreign-show)
                                         #(if (= :tempo (:what step))
                                            (assoc % :timeline/tempo-bpm "fast")
                                            (assoc % :loop {:enabled? true :start nil :duration 4.0})))]
                   [(assoc world :state (run broken {:event/type :timeline/play :show-id d-foreign-show} t)) []])
                 :tc-start [(assoc-in world (into [:state] (conj (shows/show-path mtc-show) :timeline/tc-start)) "01:00:00:00") []]
                 :anchor [(assoc-in world (into [:state] (conj (shows/show-path cdj-show) :show/anchor-ms)) "0:00.120") []])
      :quiet (reduce (fn [[w problems] e]
                       (let [before (:state w)
                             after (run before e t)]
                         [(assoc w :state after)
                          (cond-> problems
                            (and (not (playing? before)) (playing? after)) (conj (str (:event/type e) " opened the stopped transport")))]))
                     [world []]
                     (quiet-events (:state world)))
      :estop (let [before (:state world)
                   after (reduce (fn [s [e dt]] (run s e (+ t dt))) before (estop-events before (:on? step)))]
               [(assoc world :state after)
                (when (and (not= (dark? before) (dark? after)) (or (playing? after) (seq (intents after))))
                  [(str "E-STOP " (if (:on? step) "on" "cleared") " left the transport open or an intent in play")])])
      :blackout (let [before (:state world)
                      after (run before {:event/type :vibe/press :role :blackout :src :pad} t)]
                  [(assoc world :state after)
                   (when (and (not (dark? before)) (or (playing? after) (not= (intents before) (intents after))))
                     ["BLACKOUT didn't close the transport and keep the grid's and shows' intents"])])
      :deck (let [{:keys [track ms] deck-playing? :playing?} step
                  before (:state world)
                  after (run before (deck-event track deck-playing?) t)]
              [(assoc world :state after :deck {:ms ms :at-ns (now-ns (:now world)) :pitch 1.0 :playing? deck-playing?})
               (when (and (not (playing? before)) (playing? after)) ["the CDJ's decks opened the stopped transport"])])
      :event (let [before (:state world)
                   after (run before event t)
                   type (:event/type event)
                   gone (replaced before event after)]
               [(cond-> (assoc world :state after)
                  (#{:transport/stop :transport/retrigger} type) (assoc :restart-tick (:tick (:rt world))))
                (concat
                 (when (and (not (playing? before)) (playing? after) (not (openers type)))
                   [(str type " opened the stopped transport")])
                 (when (and (not (playing? before)) (playing? after) (not= :transport/play type) (not (blackout? before))
                            (not= #{(own-key after event)} (set (keys (intents after)))))
                   [(str type " opened the stopped transport and left " (vec (keys (intents after))) " in play, not only its own")])
                 (when (and (not (playing? before)) (playing? after) (blackout? before)
                            (not-every? (set (keys (intents after))) (remove #{gone} (keys (intents before)))))
                   [(str type " after BLACKOUT let go of what was held: " (vec (keys (intents before))) " → " (vec (keys (intents after))))])
                 (when (and gone (contains? (intents after) gone))
                   [(str type " left the last show played by hand in play: " gone)])
                 (when (and (= :transport/stop type) (or (playing? after) (not= (intents before) (intents after))))
                   ["Stop didn't keep the intents and close the transport"])
                 (loop-problems after))]))))

(defn- new-world []
  (let [state (world-state)]
    {:state (run state (deck-event strobe false) 0)
     :rt show-time/initial-runtime :now 1000.0 :mtc nil :deck nil
     :late [] :restart-tick 0 :free-at {}}))

(defn- take-step [world step]
  (try
    (let [[w problems] (step! world step)]
      [w (cond-> (vec problems)
           (and (dark? (:state w)) (playing? (:state w))) (conj "the transport plays while E-STOP is on")
           (and (blackout? (:state w)) (playing? (:state w))) (conj "the transport plays and BLACKOUT is still on"))])
    (catch Throwable e
      [world [(str "exception: " (.getName (class e)) ": " (.getMessage e))]])))

(defn- replay
  [steps]
  (with-redefs [random-uuid (walk/counting-uuids)]
    (loop [world (new-world) i 0 steps (seq steps)]
      (when steps
        (let [[world' problems] (take-step world (first steps))]
          (if (seq problems)
            {:step i :problems (vec problems)}
            (recur world' (inc i) (next steps))))))))

(defn- walk
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (with-redefs [random-uuid (walk/counting-uuids)]
      (loop [world (new-world) i 0 taken []]
        (when (< i steps)
          (let [step (random-step rng)
                taken (conj taken step)
                [world' problems] (take-step world step)]
            (if (seq problems)
              {:seed seed :step i :problems (vec problems) :steps taken}
              (recur world' (inc i) taken))))))))

(defn- kind
  [problem]
  (first (str/split (str/replace (str problem) #"[0-9.]+" "N") #"[{\[#]")))

(deftest a-paused-show-seeked-past-its-end-stays-in-range-test
  (let [k (shows/play-key short-show)
        s (reduce (fn [s [e t]] (run s e t))
                  (world-state)
                  [[{:event/type :timeline/play :show-id short-show} 1000]
                   [{:event/type :timeline/toggle-play :show-id short-show} 1001]
                   [{:event/type :timeline/seek :show-id short-show :beat 3.0} 1002]])
        rt (reduce #(:runtime (show-time/step %1 s nil %2)) show-time/initial-runtime [1003.0 1020.0])]
    (is (every? #(<= 0.0 (double %) 2.0) (keep (show-time/positions rt) [k]))
        (str "the 2-beat show's playhead: " (get (show-time/positions rt) k)))
    (is (= 2.0 (get (show-time/positions rt) k)) "at its end")
    (is (true? (get-in s [:playback :active-cues k :paused?])) "still paused")
    (testing "Play from there resumes it at its end, so the next tick ends it, as at the end before"
      (let [played (run s {:event/type :timeline/play :show-id short-show} 1021)
            {:keys [reports]} (show-time/step rt played nil 1030.0)]
        (is (some #(and (= :show-clock/cue-ended (:event/type %)) (= k (:cell %))) reports))))))

(deftest transport-invariants-hold-for-random-steps-test
  (doseq [seed seeds]
    (let [failure (walk seed)]
      (when failure
        (let [{shrunk :steps again :failure} (walk/shrink (:steps failure) replay
                                                          {:same? #(= (kind (first (:problems %1))) (kind (first (:problems %2))))})]
          (println (str "TRANSPORT FUZZ FAILURE, seed " seed " (TRANSPORT_FUZZ_SEED=" seed "), step " (:step failure) ":\n"
                        (str/join "\n" (:problems failure))
                        "\nShrunk to " (count shrunk) " steps"
                        (if again (str ", failing with: " (first (:problems again))) ", which didn't fail again when replayed")
                        ":\n" (pr-str shrunk)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))
