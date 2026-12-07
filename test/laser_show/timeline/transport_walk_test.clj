(ns laser-show.timeline.transport-walk-test
  "A seeded walk of the transport (agent practices 08 §5.3): Play, Stop
   and Retrigger; shows played, paused, stopped and seeked by hand, made
   shorter or longer, and their loops switched on or off, dragged and
   trimmed; grid
   presses (a cue, one that retriggers, and an older file's grid timeline
   that follows timecode); timecode running, stopping and jumping; a CDJ
   playing, pausing and seeking a show that follows it, and loading a
   track no show has; Follow Timecode and CDJ sync switched; Undo and
   Redo; a foreign file's show, its tempo text or its loop without a start
   (review 03 #4), played beside the others, and the timecode show's start
   and the CDJ show's anchor made text; and the show clock's ticks
   (show-time/step, pure) with their
   reports, some held back and delivered late, some delivered twice. Every
   event goes through the real pipeline, and a chase report reads the
   clock's runtime as it is when the report is handled
   (:show-clock/read), as the app's does. After every step:
   - a stopped transport opens only on Play or a press, or for a chase On
     whose episode began after the last Stop or Retrigger, while nothing
     played or was held, with nothing held now (handlers.timing's
     install-chase, worked out here from the walk's own record);
   - a report for an old position (an end after its run was replaced,
     seeked or restarted, or its cue's version changed; a chase report
     after its key's owner or version changed) changes nothing, an end of
     the current position takes its cue out, and any report handled again
     at once changes nothing;
   - Stop keeps every intent;
   - every show's switched-on loop stays inside the show (one switched off
     may wait past its end until it is switched on again);
   - every playhead (show-time/positions) stays in [0, length] of its
     timeline;
   - at every tick, every run playing but the foreign show's moves on: a
     malformed show stops only itself; and no follower is chased while its
     timecode start or its anchor is text;
   - every effect an event returns is one events/effects registers (run).
   A failure prints the seed and the steps, shrunk
   (test-support.walk/shrink). TRANSPORT_FUZZ_SEED=<seed> for one seed,
   TRANSPORT_FUZZ_SEEDS=<n> for seeds 1 to n."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows])
  (:import [java.util SplittableRandom]))

(def ^:private steps 1500)

(def ^:private seeds (walk/seeds "TRANSPORT_FUZZ" [20261201 7 4242]))

(def ^:private tick-ms (/ 1000.0 60))


;; The world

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
  "A show from a hand-edited or foreign file, which the malform step breaks
   and plays; no other step edits it."
  #uuid "00000000-0000-0000-0000-0000000000a5")

(def ^:private session #uuid "00000000-0000-0000-0000-000000000d11")

(def ^:private grid-cells
  "[0 0] toggles, [1 0] retriggers, [2 0] is a timeline following
   timecode (an older file's)."
  [[0 0] [1 0] [2 0]])

(defn- world-state []
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-00000000d0c3")
      (assoc-in [:chains :cue-chains] {[0 0] {:items [{:type :preset :preset-id :circle :enabled? true}]}
                                       [1 0] {:items [{:type :preset :preset-id :circle :enabled? true}] :trigger-mode :retrigger}
                                       [2 0] (timeline {:timeline/chase :mtc :timeline/tc-start 3604.0
                                                        :timeline/tempo-bpm 120.0 :timeline/length 8.0})})
      ;; A show of 2 beats (1 s at 120 BPM), one of 32 beats looping over
      ;; beats 4-8, one following timecode over [3600, 3608) s, one
      ;; following the CDJ that plays Strobe: 64 beats at 128 BPM from 120 ms,
      ;; and the foreign file's, 16 beats looping over beats 0-4 until it breaks
      (assoc-in [:chains :shows] {short-show (timeline {:name "Short" :timeline/tempo-bpm 120.0 :timeline/length 2.0})
                                  long-show (timeline {:name "Long" :timeline/length 32.0
                                                       :loop {:enabled? true :start 4.0 :duration 4.0}})
                                  mtc-show (timeline {:name "Timecode" :timeline/chase :mtc :timeline/tc-start 3600.0
                                                      :timeline/tempo-bpm 120.0 :timeline/length 16.0})
                                  cdj-show (timeline {:name "Strobe" :timeline/chase :djlink :timeline/tempo-bpm 128.0
                                                      :show/anchor-ms 120 :show/track strobe :timeline/length 64.0})
                                  d-foreign-show (timeline {:name "Foreign" :timeline/tempo-bpm 100.0 :timeline/length 16.0
                                                          :loop {:enabled? true :start 0.0 :duration 4.0}})})
      (assoc-in [:backend :djlink :session] session)
      (history/mark-clean)))


;; Running events and the clock

(defn- run
  "state after event through the real pipeline and each event it
   dispatches inline, as the agent runs them; with the clock's runtime,
   :show-clock/read of its chase at a key too (as engine-fuzz-test runs
   them). Each effect an event returns must be one events/effects
   registers: in the app cljfx's wrap-effects throws for any other, and so
   does this, so the walk fails on it with its steps (improvement review
   2026-12-03, 02 Q3)."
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
  ;; run checks it for every event of every step of the walk below; here,
  ;; that it does
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (cond-> (handle event)
                                    (= :timing/set-bpm (:event/type event)) (assoc :a-walk/unregistered true)))]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #":timing/set-bpm returned :a-walk/unregistered"
                            (run (world-state) {:event/type :timing/set-bpm :bpm 99.0} 1)))))
  (is (= 99.0 (get-in (run (world-state) {:event/type :timing/set-bpm :bpm 99.0} 1) [:timing :bpm]))
      "the registered ones pass"))

(defn- deck-event
  "The CDJ network's decks now: player 1 with track, playing or not."
  [track playing?]
  {:event/type :djlink/decks :session session :mixer? false
   :decks {1 {:player 1 :loaded? true :track track :playing? playing? :on-air? true :master? true
              :caps {:precise? true :metadata? true :beats? true}}}})

(defn- now-ns [now] (long (* (double now) 1e6)))

(defn- inputs
  "What the clock reads at now besides app state: the timecode, and the
   CDJ's position (input.djlink/positions) where the walk left it."
  [{:keys [state mtc deck]} now]
  {:mtc mtc
   :djlink (show-time/djlink-inputs state (if deck {1 deck} {}) (now-ns now))})


;; What a report was decided on (so whether it is old), and the checks

(defn- sig
  "What a report about key k was decided on that can change since: for an
   end, the run there, its seek, the transport's restart and the cue's
   version; for a chase report, the owner there and the cue's version."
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
  "The events that may open a stopped transport: Play and the presses."
  #{:transport/play :grid/trigger-cell :grid/activate-cell :timeline/play :timeline/toggle-play})

(defn- episode-tick [{:keys [chase-id]}] (nth chase-id 4 nil))

(defn- report-problems
  "Problems of report r (decided on sig0), handled on before giving after,
   and after again giving again."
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
  "[world problems] after the held report delivered (and, twice?, again)
   at t, with the clock at runtime."
  [world held t runtime twice?]
  (let [before (:state world)
        after (run before (:report held) t runtime)
        again (if twice? (run after (:report held) t runtime) after)]
    [(assoc world :state again) (report-problems world held before after again)]))

(defn- playhead-problems
  "Every playhead in runtime inside [0, length] of its timeline, a paused
   one too."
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
  "Every show's switched-on loop inside [0, length] of it: loop edits stop
   at the show's end, Loop on fits the loop in, and an edit that shortens a
   show trims its loop."
  [state]
  (for [id all-shows
        :let [show (get-in state (shows/show-path id))
              {:keys [enabled? start duration]} (:loop show)
              length (model/effective-length show)]
        :when (and enabled? (> (+ (double start) (double duration)) (+ (double length) 1e-9)))]
    (str "the loop of " id " runs to " (+ (double start) (double duration)) ", past the show's end at " length)))

(defn- d-stalled-problems
  "Every run a tick stepped from (before) and to (after), playing (not
   paused now, not ended before) with no restart applied at that tick, its
   milliseconds on: all but the foreign show's, which the malform step
   breaks (review 03 #4)."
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
  "No follower is chased while the malform step has its timecode start or
   its CDJ anchor as text: its chase throws, so it goes dark, and the
   others go on (review 03 #4)."
  [state runtime]
  (for [k (keys (:chase runtime))
        :let [show (shows/cue-at state k)
              text (cond
                     (and (playback/chases-mtc? show) (string? (:timeline/tc-start show))) "timecode start"
                     (and (playback/chases-djlink? show) (string? (:show/anchor-ms show))) "anchor")]
        :when text]
    (str k " is chased, its " text " text")))

(defn- tick
  "[world problems] after n ticks of the show clock: each reads app state,
   the timecode (running on as the ticks go) and the CDJ, and its reports
   are handled at once, most once, some twice, some held back for a later
   :late step (rng: the step's own seed)."
  [world n ^SplittableRandom rng]
  (reduce
   (fn [[{:keys [state rt now mtc] :as w} problems] _]
     (let [now (+ now tick-ms)
           t (long now)
           mtc (cond-> mtc (#{:running :freewheel} (:state mtc)) (update :seconds + (/ tick-ms 1000.0)))
           w (assoc w :now now :mtc mtc)
           {:keys [runtime reports]} (show-time/step rt state (inputs w now) now)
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


;; The steps

(defn- one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- length-event
  "A show played by hand made shorter or longer, as its end handle does
   (:set-length), now and then back to its clips' end (64 beats)."
  [^SplittableRandom rng]
  (let [id (one-of rng manual-shows)]
    {:event/type :timeline/apply-op :show-id id
     :op {:op :set-length :beats (when (pos? (.nextInt rng 8))
                                   (if (= id long-show)
                                     (* 0.5 (inc (.nextInt rng 64)))
                                     (* 0.5 (inc (.nextInt rng 8)))))}}))

(defn- loop-event
  "A show played by hand with its loop switched on or off (the Loop
   button), dragged, or its end trimmed (the loop band), some of these past
   the show's end."
  [^SplittableRandom rng]
  (let [id (one-of rng manual-shows)]
    (case (.nextInt rng 3)
      0 {:event/type :timeline/toggle-loop :show-id id}
      1 {:event/type :timeline/apply-op :show-id id :op {:op :move-loop :delta (- (* 0.5 (.nextInt rng 33)) 8.0)}}
      {:event/type :timeline/apply-op :show-id id :op {:op :trim-loop-end :to (* 0.5 (.nextInt rng 81))}})))

(defn- random-step
  "A random step: {:kind :event :event e}, {:kind :tick :n :seed},
   {:kind :mtc :mtc}, {:kind :deck :track :playing? :ms}, {:kind :late
   :back i :of type} (the ith report from the newest the clock made, of
   that type if given), {:kind :malform :what} (the foreign show's tempo
   made text, or its loop's start taken away, then the show played; or the
   timecode show's start, or the CDJ show's anchor, made text), or
   {:kind
   :quiet}: everything played by hand stopped, so the transport is free
   again. Events include a show's length set (length-event) and its loop
   edited (loop-event)."
  [^SplittableRandom rng]
  (let [event (fn [e] {:kind :event :event e})
        show #(one-of rng (if (zero? (.nextInt rng 4)) all-shows manual-shows))
        [c r] (one-of rng grid-cells)
        r100 (.nextInt rng 100)]
    (cond
      (< r100 24) {:kind :tick :n (inc (.nextInt rng 40)) :seed (.nextLong rng)}
      (< r100 25) {:kind :malform :what (one-of rng [:tempo :loop-start :tc-start :anchor])}
      (< r100 35) (event {:event/type (one-of rng [:transport/play :transport/stop :transport/retrigger])})
      (< r100 55) (let [id (show)]
                    (event (case (.nextInt rng 6)
                             0 {:event/type :timeline/play :show-id id}
                             1 {:event/type :timeline/play :show-id id :from (* 0.5 (.nextInt rng 80))}
                             2 {:event/type :timeline/pause :show-id id}
                             3 {:event/type :timeline/toggle-play :show-id id}
                             4 {:event/type :timeline/stop :show-id id}
                             {:event/type :timeline/seek :show-id id :beat (- (* 0.5 (.nextInt rng 80)) 1.0)})))
      (< r100 65) (event {:event/type (one-of rng [:grid/trigger-cell :grid/trigger-cell :grid/activate-cell :grid/release-cell])
                          :col c :row r})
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

(defn- quiet-events
  "Events that stop what plays by hand in state: each show's Stop, each
   grid cue's release."
  [state]
  (for [k (sort-by str (keys (intents state)))]
    (if (shows/grid-cell? k)
      {:event/type :grid/release-cell :col (first k) :row (second k)}
      {:event/type :timeline/stop :show-id (shows/key-show-id k)})))

(defn- step!
  "[world' problems] after one step."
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
      :deck (let [{:keys [track ms] deck-playing? :playing?} step
                  before (:state world)
                  after (run before (deck-event track deck-playing?) t)]
              [(assoc world :state after :deck {:ms ms :at-ns (now-ns (:now world)) :pitch 1.0 :playing? deck-playing?})
               (when (and (not (playing? before)) (playing? after)) ["the CDJ's decks opened the stopped transport"])])
      :event (let [before (:state world)
                   after (run before event t)
                   type (:event/type event)]
               [(cond-> (assoc world :state after)
                  (#{:transport/stop :transport/retrigger} type) (assoc :restart-tick (:tick (:rt world))))
                (concat
                 (when (and (not (playing? before)) (playing? after) (not (openers type)))
                   [(str type " opened the stopped transport")])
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
    (step! world step)
    (catch Throwable e
      [world [(str "exception: " (.getName (class e)) ": " (.getMessage e))]])))

(defn- replay
  "nil, or {:step :problems} for the first of steps that breaks an
   invariant or throws, on a new world."
  [steps]
  (with-redefs [random-uuid (walk/counting-uuids)]
    (loop [world (new-world) i 0 steps (seq steps)]
      (when steps
        (let [[world' problems] (take-step world (first steps))]
          (if (seq problems)
            {:step i :problems (vec problems)}
            (recur world' (inc i) (next steps))))))))

(defn- walk
  "nil, or {:seed :step :problems :steps} for the first step that fails."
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
  "A problem's kind, to keep a shrink on the same failure: its words, the
   numbers in it as N, up to the data it shows."
  [problem]
  (first (str/split (str/replace (str problem) #"[0-9.]+" "N") #"[{\[#]")))

(deftest a-paused-show-seeked-past-its-end-stays-in-range-test
  ;; The timeline editor's ruler can seek past the end, and the show clock
  ;; ends a timeline only while it runs, so the seek stops at the end
  (let [k (shows/play-key short-show)
        s (reduce (fn [s [e t]] (run s e t))
                  (world-state)
                  [[{:event/type :timeline/play :show-id short-show} 1000]
                   [{:event/type :timeline/pause :show-id short-show} 1001]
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
