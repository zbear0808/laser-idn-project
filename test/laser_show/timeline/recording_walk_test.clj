(ns laser-show.timeline.recording-walk-test
  "A seeded walk of recording (02-record.md §8 R1.6): presses and releases
   of every role from a pad or an input (latencies 0-20 ms, sometimes 300),
   BLACKOUT and its release, VIBE taps and selects, Record (with count-in,
   Overdub and Punch), the transport's Stop and Play, a Stop
   binding ({:type :stop-all}), seeks, pauses and resumes, Space (which
   may start a stopped show), the loop on and off under the playhead, arm and disarm, tempo
   taps (TAP, and HIT with :hit-taps-tempo? on), Undo and Redo, the show
   lock on and off, an armed track deleted and put back, and New and Open
   (both refused while recording), Automation Arm on and off with a
   slider's press, moves and release and a typed value on a track effect's
   Hue, a clip effect's X scale or a folder effect's Hue, with the
   show clock stepped by hand (show-time/step, the wall clock 10⁶ ms
   ahead, ±1 ms of jitter) and its reports delivered 1-3 ticks late, some
   twice. Every event goes through the real pipeline.
   After every step: wrap-capture wrote only [:recording] (the same event
   without it leaves the rest of the state the same: invariant 8); a
   report handled again changes nothing, and one pass is at most one undo
   step, after the step of another control's press it seals (1); every recorded item lies in its take's spans (2); a voice's
   clips of one pass never overlap on a track (3); a press or a vibe change,
   its stamp and the item and clip it wrote share one double (4); every
   voice clip has a target (6); Record never lights the output in the dark
   (7); no take is removed and no item of one changes by recording (9);
   every stamp lies in its pass (12); no HIT press while a session exists
   taps the tempo (13); one pass's takes share a name (14); with Punch,
   every pass lies in the brace, the loop on or off (15); a pass changes
   no :param curve and no clip envelope outside its moves' spans (a typed
   value's one point between the points around it) (16); Capture changes
   nothing but the document, in one undo step, removes no take and names
   its take \"Capture\". The ledger, the beats the walk gives its own
   presses, checks each press item of a session; a press within the
   clock's ±1 ms of a loop's wrap may land at the loop's end or its start
   (RECORD_FUZZ seed 61), and the ledger takes either.
   RECORD_FUZZ_SEED=<seed> for one seed, RECORD_FUZZ_SEEDS=<n> for 1 to n;
   a failure prints its seed and its steps, shrunk (test-support.walk)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.effects.color]
            [laser-show.animation.param-curves :as curves]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.recording :as recording-handlers]
            [laser-show.events.handlers.step-grid :as step-grid-handlers]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes])
  (:import [java.util SplittableRandom]))

(def ^:private seeds (walk/seeds "RECORD_FUZZ" [20261202 7 4242]))

(def ^:private steps-per-seed 500)

(def ^:private o-ms 1.0e6)

(def ^:private tick (/ 1000.0 60))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005e1")
(def ^:private s2 #uuid "00000000-0000-4000-8000-0000000005e2")
(def ^:private t-hit #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private t-vibe #uuid "00000000-0000-4000-8000-0000000000a2")
(def ^:private t-dark #uuid "00000000-0000-4000-8000-0000000000a3")
(def ^:private t2 #uuid "00000000-0000-4000-8000-0000000000b1")

(def ^:private e-walk #uuid "00000000-0000-4000-8000-0000000000e7")
(def ^:private e-walk2 #uuid "00000000-0000-4000-8000-0000000000e8")
(def ^:private e-clip #uuid "00000000-0000-4000-8000-0000000000e9")
(def ^:private e-folder #uuid "00000000-0000-4000-8000-0000000000ea")
(def ^:private w-clip #uuid "00000000-0000-4000-8000-0000000000c9")
(def ^:private f-walk #uuid "00000000-0000-4000-8000-0000000000f7")
(def ^:private t-in-folder #uuid "00000000-0000-4000-8000-0000000000f8")

(def ^:private shape {:items [{:type :preset :preset-id :circle :enabled? true}]})

(defn- w-show [name tracks extra]
  (model/normalize-timeline-cue
   (merge {:name name :editor-type :timeline :tracks tracks
           :items [{:id w-clip :type :preset :preset-id :circle :enabled? true
                    :track-id (:id (first tracks)) :timeline/start 0.0 :timeline/duration 32.0
                    :effects [{:id e-clip :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}}]}]}
          extra)))

(defn- w-world []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:config :vibes :settings :hit-taps-tempo?] true)
      (assoc-in [:chains :cue-chains [0 1]] shape)
      (assoc-in [:chains :cue-chains [1 1]] shape)
      (assoc-in [:config :vibes :library :vibe-1 :bed] [0 1])
      (assoc-in [:config :vibes :library :vibe-2 :bed] [1 1])
      (assoc-in [:config :input :trigger-map {:source :osc :id :b}] {:type :stop-all})
      (assoc-in [:chains :shows s1] (w-show "S1" [{:id t-hit :type :track :record {:input #{:hit :accent :flash}}
                                                   :effects [{:id e-walk :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}
                                                  {:id t-vibe :type :track :record {:input #{:vibe}}}
                                                  {:id t-dark :type :track :record {:input #{:blackout}}}
                                                  {:id f-walk :type :group
                                                   :effects [{:id e-folder :effect-id :set-hue :enabled? true :params {:hue 180.0}}]
                                                   :items [{:id t-in-folder :type :track}]}]
                                            {}))
      (assoc-in [:chains :shows s2] (w-show "S2" [{:id t2 :type :track :record {:input #{:hit :accent :flash :vibe :blackout}}
                                                   :effects [{:id e-walk2 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}]
                                            {:loop {:enabled? true :start 8.0 :duration 8.0}}))
      (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
      (assoc-in [:recording :armed] {s1 #{t-hit t-vibe t-dark} s2 #{t2}})
      (assoc-in [:recording :settings :count-in] 0)
      (assoc-in [:recording :settings :automation-arm?] true)
      (assoc-in [:project :document-id] #uuid "00000000-0000-4000-8000-00000000d0c9")
      (history/mark-clean)))

(def ^:private walk-project-files
  (persistent/project-files (w-world)))

(def ^:private inside-capture
  (-> handlers/handle-event
      show-lock/wrap-show-lock
      chain-helpers/wrap-effect-instance-target
      step-grid-handlers/wrap-step-grid-control-target
      timeline-handlers/wrap-normalize-timelines))

(defn- capture-problem
  [ev]
  (let [inner (inside-capture ev)
        captured ((recording-handlers/wrap-capture (constantly inner)) ev)]
    (when (and (:state inner)
               (not= (dissoc (:state inner) :recording) (dissoc (:state captured) :recording)))
      {:invariant 8 :event (:event/type ev)})))

(defn- w-run
  [state event t rt]
  (let [ev (assoc event :state state :time t)
        effects (events/handle-event-pipeline ev)
        s (or (:state effects) state)
        problem (capture-problem ev)]
    (cond
      (:show-clock/read effects)
      (let [[s' p] (w-run s (assoc (get-in effects [:show-clock/read :on-read])
                                   :clock (if (get-in effects [:show-clock/read :capture?])
                                            (assoc (recording/capture-clock rt) :now-ms t)
                                            {:beats (show-time/global-beats rt) :running? true :now-ms t}))
                          t rt)]
        [s' (or problem p)])
      (:dispatch effects) (let [[s' p] (w-run s (:dispatch effects) t rt)] [s' (or problem p)])
      :else [s problem])))

(defn- takes-of [state]
  (for [[sid show] (get-in state [:chains :shows])
        t (rest (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks show)}))
        k (:takes t)]
    [[sid (:id t) (:id k)] k]))

(defn- take-items [state]
  (into {} (for [[sid show] (get-in state [:chains :shows]) i (:items show) :when (:take-id i)] [[sid (:id i)] i])))

(defn- check-doc
  [state]
  (or
   (first (for [show (vals (get-in state [:chains :shows]))
                :let [takes (into {} (for [t (rest (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks show)}))
                                            k (:takes t)] [[(:id t) (:id k)] k]))]
                i (:items show)
                :when (and (:take-id i) (get-in i [:recorded :session]))
                :let [k (get takes [(:track-id i) (:take-id i)])
                      s (double (:timeline/start i)) e (+ s (double (:timeline/duration i)))]
                :when (and k (not (some (fn [[a b]] (and (<= (- (double a) 1e-6) s) (<= e (+ (double b) 1e-6)))) (:spans k)))
                           (not= :press (:type i)))]
            {:invariant 2 :item (:id i) :span [s e] :spans (:spans k)}))
   (first (for [[_ show] (get-in state [:chains :shows])
                [[_ _ _ _ v] clips] (group-by (juxt :track-id :take-id #(get-in % [:recorded :session]) #(get-in % [:recorded :pass]) #(get-in % [:recorded :voice]))
                                            (filter #(and (= :group (:type %)) (:take-id %) (get-in % [:recorded :voice])) (:items show)))
                :let [sorted (sort-by :timeline/start clips)]
                [a b] (map vector sorted (rest sorted))
                :when (> (+ (double (:timeline/start a)) (double (:timeline/duration a))) (+ 1e-9 (double (:timeline/start b))))]
            {:invariant 3 :voice v :a (:id a) :b (:id b)}))
   (first (for [[_ show] (get-in state [:chains :shows]) i (:items show)
                :when (and (= :group (:type i)) (get-in i [:recorded :voice]) (nil? (:target i)))]
            {:invariant 6 :item (:id i)}))
   (first (for [[[s p] ks] (group-by (comp (juxt :session :pass) :recorded second) (filter (comp :recorded second) (takes-of state)))
                :when (and s (> (count (distinct (map (comp :name second) ks))) 1))]
            {:invariant 14 :pass [s p] :names (distinct (map (comp :name second) ks))}))))

(def ^:private roles [:hit :accent :flash :vibe])

(defn- gen-step [^SplittableRandom rnd]
  (let [r (.nextInt rnd 100)]
    (cond
      (< r 25) [:tick (inc (.nextInt rnd 60))]
      (< r 53) [(if (zero? (.nextInt rnd 2)) :press :release) (nth roles (.nextInt rnd 4))
                (if (zero? (.nextInt rnd 2)) :pad :input)
                (if (zero? (.nextInt rnd 10)) 300 (.nextInt rnd 21))]
      (< r 55) [:blackout-span (inc (.nextInt rnd 40))]
      (< r 56) [:blackout]
      (< r 60) [:record]
      (< r 63) [:tick (inc (.nextInt rnd 30))]
      (< r 65) [:stop]
      (< r 67) [:play]
      (< r 68) [:binding-stop]
      (< r 70) [:select (if (zero? (.nextInt rnd 2)) :vibe-1 :vibe-2)]
      (< r 72) [:seek (* 2.0 (.nextInt rnd 12))]
      (< r 74) [:loop]
      (< r 76) [:option (nth [[:count-in 0] [:count-in 0] [:count-in 1] [:overdub? true] [:overdub? false] [:punch? true] [:punch? false]]
                             (.nextInt rnd 7))]
      (< r 77) [:arm (nth [t-hit t-vibe t-dark] (.nextInt rnd 3))]
      (< r 78) [:tick (inc (.nextInt rnd 20))]
      (< r 80) [:tap]
      (< r 82) [:undo]
      (< r 83) [:redo]
      (< r 85) [:lock]
      (< r 86) [:delete-track (inc (.nextInt rnd 30))]
      (< r 87) [:new]
      (< r 89) [:show (if (zero? (.nextInt rnd 2)) s1 s2)]
      (< r 91) [:capture]
      (< r 92) [:pause]
      (< r 93) [:toggle-play]
      (< r 94) [:open]
      (< r 96) [:blackout-release]
      :else [:touch (let [k (.nextInt rnd 10)] (cond (< k 1) 0 (< k 7) 1 (< k 9) 2 :else 3)) (double (.nextInt rnd 360))
             (.nextInt rnd 3)])))

(defn- step-event [[kind a b latency] t]
  (case kind
    (:press :release) {:event/type (if (= :press kind) :vibe/press :vibe/release) :role a :src b
                       :input-time (when (= :input b) (- t latency))}
    :blackout {:event/type :vibe/press :role :blackout}
    :record {:event/type :recording/toggle}
    :stop {:event/type :transport/stop}
    :play {:event/type :transport/play}
    :binding-stop {:event/type :trigger/input :input-event {:type :trigger :source :osc :id :b :timestamp t}}
    :select {:event/type :vibe/select :vibe a}
    :seek {:event/type :timeline/seek :beat a}
    :loop {:event/type :timeline/toggle-loop}
    :toggle-play {:event/type :timeline/toggle-play}
    :option {:event/type :recording/set-option :key (first a) :value (second a)}
    :tap {:event/type :timing/tap-tempo}
    :undo {:event/type :edit/undo}
    :redo {:event/type :edit/redo}
    :new {:event/type :file/new-project :force? true}
    :capture {:event/type :recording/capture}
    nil))

(defn- show-of [state] (get-in state [:ui :dialogs :timeline-cue-editor :show-id]))

(defn- sealed
  [state]
  (if (history/gesture-id (:history state)) 1 0))

(defn- foreign-press
  [state session]
  (let [tx (get-in state [:history :transaction])]
    (if (and tx (not= session (get-in tx [:recording :session]))) 1 0)))

(defn- automation-lanes
  [state show-id]
  (let [items (get-in state [:chains :shows show-id :items])]
    (into {}
          (concat
           (keep (fn [i] (when (and (:param i) (seq (:points i)))
                           [[:curve (:id i)] {:param [(get-in i [:param :effect]) (get-in i [:param :key])]
                                              :origin (takes/origin i) :points (:points i)}]))
                 items)
           (for [c items
                 fx (:effects c)
                 [k pts] (:automation fx)
                 :when (seq pts)]
             [[:envelope (:id c) (:id fx) k] {:param [(:id fx) k] :origin (takes/origin c) :points pts}])))))

(defn- allowed-spans
  [runs {:keys [origin points]}]
  (let [beats (sort (map #(+ (double origin) (double (nth % 0))) points))]
    (for [{run :points} runs]
      (if (= 1 (count run))
        (let [b (double (ffirst run))]
          [(or (last (filter #(<= % b) beats)) Double/NEGATIVE_INFINITY)
           (or (first (filter #(>= % b) beats)) Double/POSITIVE_INFINITY)])
        [(double (ffirst run)) (double (first (peek run)))]))))

(defn- curve-outside-problem
  [state after {:keys [show-id param-runs]}]
  (first (for [[id before] (automation-lanes state show-id)
               :let [now (get (automation-lanes after show-id) id)
                     spans (allowed-spans (get param-runs (:param before)) before)
                     at (fn [{:keys [origin points]} beat] (curves/value-at points (- (double beat) (double origin))))]
               :when now
               beat (range 0.0 40.0 0.25)
               :when (not-any? (fn [[lo hi]] (<= (- (double lo) 1e-6) beat (+ (double hi) 1e-6))) spans)
               :when (> (Math/abs (- (at before beat) (at now beat))) 1e-9)]
           {:invariant 16 :why "a pass changed a curve or an envelope outside its moves" :lane id :beat beat :spans spans})))

(defn- report-problem
  [state s1 s2 report]
  (let [[a b] (:span report)
        takes-before (into {} (takes-of state))
        takes-after (into {} (takes-of s1))
        items-after (take-items s1)
        pass? (= :recording/pass-ended (:event/type report))]
    (or (when pass?
          (first (for [[sq beat] (:stamps report)
                       :when (and beat (or (< (double beat) (- (double a) 1e-9)) (> (double beat) (+ (double b) 1e-9))))]
                   {:invariant 12 :seq sq :beat beat :span (:span report)})))
        (when pass? (curve-outside-problem state s1 report))
        (when-not (= (:chains s1) (:chains s2)) {:invariant 1 :why "handled again, it changed the show"})
        (when (> (count (get-in s1 [:history :undo-stack]))
                 (+ (inc (count (get-in state [:history :undo-stack]))) (foreign-press state (:session report))))
          {:invariant 1 :why "more than one undo step"})
        (when pass?
          (first (for [[k _] takes-before :when (not (contains? takes-after k))] {:invariant 9 :take-gone k})))
        (when pass?
          (first (for [[k i] (take-items state)
                       :when (and (contains? takes-after [(first k) (:track-id i) (:take-id i)])
                                  (not= i (get items-after k)))]
                   {:invariant 9 :item-changed k}))))))

(defn- cause-role
  [{:keys [kind role]}]
  (if (= :vibe-change kind) :vibe role))

(defn- press-and-clip-beats
  [state after {:keys [stamps pass] [_ e] :span :as report}]
  (let [sess (recording/session state)
        show (get-in after [:chains :shows (:show-id report)])]
    (when (and (= :recording/pass-ended (:event/type report)) sess show
               (= (:session report) (:id sess)) (= pass (:next-pass sess 1))
               (not (contains? (get-in state [:recording :written]) [(:id sess) pass]))
               (not (number? (:quantize sess))))
      (let [log (get-in state [:recording :log])
            by-seq (into {} (map (juxt :seq identity)) log)
            stamp #(get stamps (:seq %))
            voice-of (merge (update-vals (:open sess {}) :voice)
                            (into {} (comp (filter #(= :voice-start (:kind %))) (map (juxt :run :voice))) log))
            leaves (set (model/leaf-track-ids (:tracks show)))]
        (vec
         (for [v log
               :let [c (by-seq (:cause v))
                     b (when (and (= :voice-start (:kind v)) (#{:press :vibe-change} (:kind c)) (= (cause-role c) (:role v)))
                         (stamp c))]
               :when (and b (some? (stamp v)))
               :let [earlier (filter #(and (< (long (:seq %)) (long (:seq v))) (some? (stamp %))
                                           (case (:kind %)
                                             :voice-start (= (:voice v) (:voice %))
                                             :voice-end (= (:voice v) (voice-of (:run %) (:voice v)))
                                             false))
                                     log)
                     end (or (some #(when (and (= :voice-end (:kind %)) (= (:run v) (:run %))) (stamp %)) log) e)]
               :when (and (not-any? #(> (double (stamp %)) (double b)) earlier)
                          (not (< (- (double end) (double b)) model/min-clip-length))
                          (recording/voice-clip v b end 0.0 {}))
               t (get-in sess [:routes (:role v)])
               :when (contains? leaves t)
               :let [lane (filter #(and (= t (:track-id %)) (:take-id %)
                                        (= [(:id sess) pass] [(get-in % [:recorded :session]) (get-in % [:recorded :pass])]))
                                  (:items show))
                     press (some #(when (and (= :press (:type %)) (= (:role v) (:role %)) (= b (:timeline/start %))) %) lane)
                     clip (some #(when (and (= :group (:type %)) (= (:voice v) (get-in % [:recorded :voice]))
                                            (= (:cell v) (get-in % [:recorded :cell])) (= b (:timeline/start %))
                                            (= (:take-id press) (:take-id %)))
                                   %)
                                lane)]]
           (when (or (not= b (stamp v)) (nil? press) (nil? clip))
             {:problem {:invariant 4 :pass [(:id sess) pass] :role (:role v) :cause (:kind c) :beat b :voice-stamp (stamp v)
                        :press? (some? press) :clip? (some? clip)}})))))))

(declare ledger-problem)

(defn- w-deliver
  [w reports t]
  (reduce (fn [{:keys [state] :as w} report]
            (if (:problem w)
              w
              (let [[s1 p] (w-run state report t (:rt w))
                    [s2 _] (w-run s1 report t (:rt w))
                    sid (:id (recording/session state))
                    ended? (and sid (nil? (recording/session s1)))
                    beats (press-and-clip-beats state s1 report)
                    w (cond-> (assoc w :state s1 :problem (or p (report-problem state s1 s2 report) (some :problem beats)))
                        (not= (:chains state) (:chains s1)) (update :written (fnil inc 0))
                        (and (= :recording/pass-ended (:event/type report))
                             (not= (automation-lanes state (:show-id report)) (automation-lanes s1 (:show-id report))))
                        (update :automated (fnil inc 0))
                        (seq beats) (update :same-beat (fnil + 0) (count beats)))]
                (if ended?
                  (-> w
                      (update :problem #(or % (ledger-problem w s1 sid)))
                      (update :verified (fnil + 0) (if (contains? (:tainted w) sid) 0
                                                       (count (remove :maybe (filter (fn [p] (= sid (:session p))) (:ledger w))))))
                      (update :ledger (fn [l] (filterv #(not= sid (:session %)) l))))
                  w))))
          w
          reports))

(def ^:private beat-tolerance
  0.05)

(defn- ledger-press
  [w before after role latency]
  (let [sess (recording/session before)
        rec (:recording (:rt w))
        pos (if (:run sess)
              (get-in (:rt w) [:runs (:run sess) :accumulated-beats])
              (get (show-time/positions (:rt w)) (:key sess)))]
    (when (and sess (nil? (:stop sess))
               (seq (get-in sess [:routes role]))
               (not= (get-in before [:playback :pulses role :id]) (get-in after [:playback :pulses role :id])))
      (if (or (nil? pos)
              (not= (get-in before [:playback :requests :restart :id]) (get-in w [:rt :applied :restart]))
              (let [intent (get-in before [:playback :active-cues (:key sess)])]
                (and (:seek intent) (not= (get-in intent [:seek :id]) (get-in w [:rt :runs (:run intent) :seek-id])))))
        {:session (:id sess) :role role :beat nil :maybe true :unknown true}
      (let [now (double (:now w))
            m (max (- now (double latency)) (- (+ now tick) 250.0))
            r (/ (ex/bpm before) 60000.0)
            beat (- (double pos) (* (- now m) r))
            open (get-in rec [:passes (:current rec)])
            closed (get-in rec [:passes (dec (long (or (:current rec) 0)))])
            before-open (when (and open (= (:id sess) (:session rec))) (- (double (:start-ms open)) m))]
        (cond
          (and before-open (<= (Math/abs (double before-open)) 1.001))
          {:session (:id sess) :role role :beat nil :maybe true :unknown true}

          (and before-open (pos? (double before-open)))
          (cond
            (>= (long (:pass-floor rec 0)) (long (:current rec)))
            {:session (:id sess) :role role :pass (:current rec) :beat (double (:start open))
             :maybe (>= (long latency) 250)}

            (> (long (or (:seq (peek (get-in before [:recording :log]))) 0)) (long (:stamped-to rec 0)))
            {:session (:id sess) :role role :beat nil :maybe true :unknown true}

            (and (:at-loop-start? open) (= :wrap (:ended closed)) (>= m (double (:start-ms closed))))
            {:session (:id sess) :role role :pass (dec (long (:current rec)))
             :beat (+ beat (- (double (:end closed)) (double (:start open))))
             :maybe (>= (long latency) 250)}

            :else {:session (:id sess) :role role :beat nil :maybe true :unknown true})

          :else
          (let [pre-open? (or (not= (:id sess) (:session rec)) (nil? (:current rec)))
                [ls le] (model/loop-of (shows/show-at before (:show-id sess)))
                at-wrap? (and le (< beat (double le)) (<= (- (double le) beat) (* 1.001 r)))]
            (cond-> {:session (:id sess) :role role :pass (:current rec) :pending true
                     :beat beat
                     :maybe (or (>= (long latency) 250) pre-open?)}
              pre-open? (assoc :m m)
              at-wrap? (assoc :wrapped (+ (double ls) (- beat (double le))))))))))))

(defn- first-pass-beat
  [p m]
  (let [[am ab ar] (first (:anchors p))]
    (if (< (double m) (double am))
      (double (:start p))
      (+ (double ab) (* (- (double m) (double am)) (double ar))))))

(defn- settle-ledger
  [w]
  (let [rec (:recording (:rt w))
        cur (:current rec)
        open (get-in rec [:passes cur])]
    (update w :ledger
            (fn [l]
              (mapv #(if (:pending %)
                       (cond-> (dissoc % :pending :m)
                         (not= cur (:pass %)) (assoc :maybe true)
                         (and (:m %) open (= (:session %) (:session rec))) (assoc :beat (first-pass-beat open (:m %))))
                       %)
                    l)))))

(defn- ledger-problem
  [w state sid]
  (when-not (contains? (:tainted w) sid)
    (let [presses (filter #(= sid (:session %)) (:ledger w))
          items (for [[_ show] (get-in state [:chains :shows]) i (:items show)
                      :when (and (= :press (:type i)) (:take-id i) (= sid (get-in i [:recorded :session]))
                                 (not (get-in i [:press :continued?])) (not= :vibe (:role i)))]
                  i)
          near? (fn [p i] (and (= (:role p) (:role i))
                               (or (:unknown p)
                                   (some #(and % (< (Math/abs (- (double %) (double (:timeline/start i)))) beat-tolerance))
                                         [(:beat p) (:wrapped p)]))))]
      (or (first (for [p presses :when (and (not (:maybe p)) (not-any? #(near? p %) items))]
                   {:invariant :ledger :why "a press played in a pass is missing" :press p
                    :items (mapv (juxt :role :timeline/start) items)}))
          (first (for [i items :when (not-any? #(near? % i) presses)]
                   {:invariant :ledger :why "a press item no press played" :item [(:role i) (:timeline/start i)]
                    :presses (mapv (juxt :role :beat) presses)}))))))

(defn- punch-pass-problem
  [state rec]
  (let [sess (recording/session state)
        [a b] (:punch sess)]
    (when (and a (= (:id sess) (:session rec)))
      (first (for [[n p] (:passes rec)
                   :let [s (double (:start p)) e (:end p)]
                   :when (or (< s (- (double a) 1e-6)) (>= s (double b))
                             (and e (> (double e) (+ (double b) 1e-6))))]
               {:invariant 15 :pass n :span [s e] :punch [a b]})))))

(defn- w-tick
  [{:keys [state rt now pending ^SplittableRandom rnd] :as w}]
  (let [now (+ (double now) tick)
        jitter (- (.nextInt rnd 3) 1)
        {:keys [runtime reports]} (show-time/step rt state {:wall-ms (+ now o-ms jitter) :live state} now)
        rec (:recording runtime)
        punch-problem (punch-pass-problem state rec)
        w (cond-> w
            punch-problem (assoc :problem punch-problem)
            (:punch (recording/session state))
            (update :punched (fnil into #{}) (keep (fn [[n p]] (when (:end p) [(:session rec) n]))) (:passes rec)))
        mine (filter #(#{:recording/pass-ended :recording/session-ended} (:event/type %)) reports)
        others (remove #(#{:recording/pass-ended :recording/session-ended} (:event/type %)) reports)
        delay-ticks (inc (.nextInt rnd 3))
        pending (into (vec pending) (map (fn [r] [(+ now (* delay-ticks tick)) r])) mine)
        [due later] ((juxt filter remove) #(<= (double (first %)) now) pending)
        w (settle-ledger (assoc w :rt runtime :now now :pending (vec later)))
        dark? (true? (get-in state [:vibe-runtime :blackout?]))
        drawn? (and (true? (get-in state [:playback :playing?])) (seq (show-time/active-runs state runtime)))
        w (cond-> w
            (and dark? drawn? (not (:lit-in-dark? w)))
            (assoc :problem {:invariant 7 :why "drawn while BLACKOUT is on, and no Play was sent"}))
        w (reduce (fn [w r] (if (:problem w) w (let [[s p] (w-run (:state w) r (+ now o-ms) runtime)] (assoc w :state s :problem p))))
                  w others)]
    (w-deliver w (map second due) (+ now o-ms))))

(defn- capture-step-problem
  [before after]
  (let [takes-before (into {} (takes-of before))
        takes-after (into {} (takes-of after))
        items-after (take-items after)
        added (remove #(contains? takes-before (key %)) takes-after)]
    (or (when-not (and (= (:playback before) (:playback after)) (= (:vibe-runtime before) (:vibe-runtime after))
                       (= (get-in before [:timing :bpm]) (get-in after [:timing :bpm])))
          {:invariant :capture :why "Capture changed the transport, the vibe engine or the BPM"})
        (when (> (count (get-in after [:history :undo-stack])) (+ (inc (count (get-in before [:history :undo-stack]))) (sealed before)))
          {:invariant :capture :why "more than one undo step"})
        (when (and (recording/session before) (not= (:chains before) (:chains after)))
          {:invariant :capture :why "Capture wrote while a session exists"})
        (first (for [[k _] takes-before :when (not (contains? takes-after k))] {:invariant :capture :take-gone k}))
        (first (for [[k i] (take-items before)
                     :when (and (contains? takes-after [(first k) (:track-id i) (:take-id i)]) (not= i (get items-after k)))]
                 {:invariant :capture :item-changed k}))
        (first (for [[k t] added
                     :when (if (:recorded t) (not= "Capture" (:name t)) (not (re-matches #"Kept \d+" (str (:name t)))))]
                 {:invariant :capture :take k :name (:name t)})))))

(defn- run-step [w [kind n :as step]]
  (let [t (+ (double (:now w)) o-ms)]
    (case kind
      :tick (nth (iterate #(if (:problem %) % (w-tick %)) w) n)
      :blackout-span (reduce #(if (:problem %1) %1 (run-step %1 %2)) w [[:blackout] [:tick n] [:blackout]])
      :blackout-release (cond-> w (true? (get-in (:state w) [:vibe-runtime :blackout?])) (run-step [:blackout]))
      :pause (cond-> w (get-in (:state w) [:playback :active-cues (shows/play-key (show-of (:state w)))]) (run-step [:toggle-play]))
      :show (update w :state assoc-in [:ui :dialogs :timeline-cue-editor :show-id] n)
      :touch (let [[_ kind v target] step
                   g (:gesture w)
                   press (fn [w g]
                           (let [state (:state w)
                                 sid (or (:show-id (recording/session state)) (show-of state))
                                 show (get-in state [:chains :shows sid])
                                 index-of (fn [id xs] (or (first (keep-indexed (fn [i x] (when (= id (:id x)) i)) xs)) 0))
                                 [domain owner fx k value xs]
                                 (cond
                                   (= s2 sid) [:timeline-tracks t2 e-walk2 :hue v (:tracks show)]
                                   (= 1 (long target)) [:timeline-items w-clip e-clip :x-scale (- (/ v 36.0) 5.0) (:items show)]
                                   (= 2 (long target)) [:timeline-tracks f-walk e-folder :hue v (:tracks show)]
                                   :else [:timeline-tracks t-hit e-walk :hue v (:tracks show)])]
                             {:event/type :chain/update-param :domain domain :entity-key [:show sid]
                              :effect-path [(index-of owner xs) :effects 0] :effect-instance-id fx :owner-id owner
                              :param-key k :value value :history/gesture-id g}))
                   go (fn [w event] (if (:problem w) w (let [[s p] (w-run (:state w) event t (:rt w))] (assoc w :state s :problem p))))]
               (case (long kind)
                 0 (go w {:event/type :recording/set-option :key :automation-arm? :toggle? true})
                 1 (let [open? (and g (= g (history/gesture-id (:history (:state w)))))
                         g (if open? g (random-uuid))
                         w (cond-> w (not open?) (go {:event/type :history/begin-transaction :label "Hue"
                                                      :source-id [:walk] :history/gesture-id g}))]
                     (-> (go w (press w g)) (assoc :gesture g)))
                 2 (cond-> (dissoc w :gesture) g (go {:event/type :history/commit-transaction :history/gesture-id g}))
                 3 (go w (dissoc (press w nil) :history/gesture-id))))
      :arm (let [sid (show-of (:state w))
                 armed? (contains? (get-in (:state w) [:recording :armed sid]) n)
                 [s p] (w-run (:state w) {:event/type :recording/arm :show-id sid :track-id n :armed? (not armed?)} t (:rt w))]
             (assoc w :state s :problem p))
      :new (if (recording/session (:state w))
             (let [[s p] (w-run (:state w) {:event/type :file/new-project :force? true} t (:rt w))]
               (assoc w :state s :problem (or p (when-not (recording/session s) {:invariant :new-waits}))))
             w)
      :delete-track (let [[s p] (w-run (:state w) {:event/type :timeline/apply-op :show-id s1 :op {:op :delete-tracks :track-ids [t-hit]}} t (:rt w))
                          sid (:id (recording/session (:state w)))
                          w (cond-> (assoc w :state s :problem p) sid (update :tainted (fnil conj #{}) sid))
                          w (nth (iterate #(if (:problem %) % (w-tick %)) w) n)
                          back (fn [w op]
                                 (if (:problem w)
                                   w
                                   (let [[s p] (w-run (:state w) {:event/type :timeline/apply-op :show-id s1 :op op} (+ (double (:now w)) o-ms) (:rt w))]
                                     (assoc w :state s :problem p))))
                          sid' (:id (recording/session (:state w)))]
                      (cond-> (if (model/find-track (get-in (:state w) [:chains :shows s1 :tracks]) t-hit)
                                w
                                (-> w
                                    (back {:op :add-track :track-id t-hit})
                                    (back {:op :set-track-input :track-id t-hit :roles #{:hit :accent :flash}})
                                    (back {:op :add-effect :track-id t-hit :effect-instance-id e-walk :effect-id :set-hue
                                           :params {:hue 0.0}})))
                        sid' (update :tainted (fnil conj #{}) sid')))
      :open (if (recording/session (:state w))
              (let [[s p] (w-run (:state w) {:event/type :file/open} t (:rt w))
                    [s p'] (w-run s {:event/type :file/project-loaded :file-path "walk.zip" :contents walk-project-files} t (:rt w))]
                (-> (assoc w :state s :problem (or p p' (when-not (and (recording/session s) (= (:chains (:state w)) (:chains s)))
                                                          {:invariant :open-waits})))
                    (update :opens (fnil inc 0))))
              w)
      (let [state (:state w)
            event (cond-> (step-event step t)
                    (#{:seek :loop :toggle-play} kind) (assoc :show-id (show-of state)))
            lock (when (= :lock kind) {:event/type :vibe/set-show-lock :locked? (not (get-in state [:ui :show-lock?]))})
            event (or lock event)
            dark-before? (and (true? (get-in state [:vibe-runtime :blackout?])) (not (true? (get-in state [:playback :playing?]))))
            session? (some? (recording/session state))
            taps-before (get-in state [:timing :tap])
            [s p] (w-run state event t (:rt w))
            sid (:id (recording/session state))
            lp (when (and (= :press kind) (#{:hit :accent :flash} n)) (ledger-press w state s n (if (= :input (nth step 2)) (nth step 3) 0)))
            w (cond-> w
                lp (update :ledger (fnil conj []) lp)
                (and sid (#{:undo :redo} kind)
                     (not= (get-in state [:chains :shows (:show-id (recording/session state))])
                           (get-in s [:chains :shows (:show-id (recording/session state))])))
                (update :tainted (fnil conj #{}) sid)
                (= :blackout kind) (assoc :lit-in-dark? false)
                (and (= :play kind) (true? (get-in s [:vibe-runtime :blackout?]))) (assoc :lit-in-dark? true)
                (and (= :toggle-play kind) (true? (get-in s [:vibe-runtime :blackout?]))
                     (not (true? (get-in state [:playback :playing?]))) (true? (get-in s [:playback :playing?])))
                (assoc :lit-in-dark? true))
            p (or p
                  (when (and (= :record kind) dark-before? (true? (get-in s [:playback :playing?])))
                    {:invariant 7 :why "Record lit the output in the dark"})
                  (when (and (= :press kind) (= :hit n) session? (not= taps-before (get-in s [:timing :tap])))
                    {:invariant 13 :why "a HIT press tapped the tempo while recording"})
                  (when (= :capture kind) (capture-step-problem state s)))
            w (cond-> w
                (and (= :capture kind) (not= (:chains state) (:chains s))) (update :captured (fnil inc 0))
                (and (= :toggle-play kind) sid (nil? (:stop (recording/session state)))
                     (= :paused (get-in s [:recording :session :stop :why])))
                (update :paused (fnil inc 0)))]
        (assoc w :state s :problem p)))))

(defn- run-walk
  [seed steps]
  (with-redefs [random-uuid (walk/counting-uuids)]
    (loop [w {:state (w-world) :rt show-time/initial-runtime :now 0.0 :pending [] :rnd (SplittableRandom. (long seed))}
           [step & more] (seq steps)
           i 0]
      (cond
        (:problem w) {:failure (assoc (:problem w) :step (dec i))}
        (nil? step) (let [sess (recording/session (:state w))
                          w (cond-> w (and sess (nil? (:stop sess))) (run-step [:record]))
                          w (run-step w [:tick 40])]
                      (if (:problem w)
                        {:failure (assoc (:problem w) :step i)}
                        {:passes (:written w 0) :automated (:automated w 0) :verified (:verified w 0) :captured (:captured w 0) :same-beat (:same-beat w 0)
                         :paused (:paused w 0) :opens (:opens w 0) :punched (count (:punched w))}))
        :else (let [w (try (run-step w step)
                           (catch Throwable e (assoc w :problem {:threw (str e) :at step})))
                    w (if (:problem w) w (if-let [p (check-doc (:state w))] (assoc w :problem p) w))]
                (recur w more (inc i)))))))

(defn- replay [seed steps] (:failure (run-walk seed steps)))

(deftest recording-walk-test
  (let [written (atom 0) automated (atom 0) verified (atom 0) captured (atom 0) same-beat (atom 0) paused (atom 0) opens (atom 0) punched (atom 0)]
  (doseq [seed seeds]
    (let [rnd (SplittableRandom. (long seed))
          steps (vec (repeatedly steps-per-seed #(gen-step rnd)))
          {:keys [failure passes] a :automated n :verified c :captured b :same-beat pz :paused o :opens pp :punched} (run-walk seed steps)]
      (swap! written + (long (or passes 0)))
      (swap! automated + (long (or a 0)))
      (swap! captured + (long (or c 0)))
      (swap! verified + (long (or n 0)))
      (swap! same-beat + (long (or b 0)))
      (swap! paused + (long (or pz 0)))
      (swap! opens + (long (or o 0)))
      (swap! punched + (long (or pp 0)))
      (when failure
        (let [{:keys [steps failure]} (walk/shrink steps #(replay seed %) {:budget 6000})]
          (is false (str "RECORD_FUZZ_SEED=" seed ": " (pr-str failure) "\nsteps: " (pr-str steps)))))
      (is (nil? failure))))
  (println "RECORD_FUZZ:" @written "passes written," @automated "with parameter moves," @verified "presses checked against the ledger," @same-beat "clips checked on their cause's beat,"
           @captured "captures written," @paused "sessions a pause ended," @opens "Opens refused," @punched "Punch passes in their brace, over"
           (count seeds) "seeds")
  (is (<= (* 3 (count seeds)) @written) "the walk records: three passes a seed on average")
  (is (<= (quot (count seeds) 3) @automated) "and parameter moves, a pass every three seeds (18 in 20)")
  (is (<= (count seeds) @captured) "and captures: one a seed on average")
  (is (<= (quot (count seeds) 2) @verified) "and a press every two seeds checked against the walk's own beats (about one a seed in a 200-seed sweep)")
  (is (<= (quot (count seeds) 3) @same-beat)
      "and a clip every three seeds checked on its press's or vibe change's beat (125 in the first 200-seed sweep)")
  (is (<= (quot (count seeds) 2) @paused) "and a session a pause ended every two seeds")
  (is (<= (quot (count seeds) 2) @opens) "and an Open refused while recording every two seeds")
  (is (<= (quot (count seeds) 2) @punched) "and a Punch pass checked against its brace every two seeds (81 in 40 seeds)")))
