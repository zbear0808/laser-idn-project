(ns laser-show.timeline.recording
  "Recording the vibe pads into a show, pure. capture logs what each event did,
   wall-clock stamped, into [:recording :log]; the show clock's clock-step
   stamps entries with the show's beat, finds where passes close and reports
   each; write-pass turns a pass into takes (pass-takes) in one change; the
   editor draws a recording pass as it grows (draw-passes, fader-spans)."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.routing.pad-timing :as pad-timing]
            [laser-show.routing.targets :as targets]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.param-recording :as param-recording]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))

(def roles
  "The roles a track records, in Records ▸'s order: the five keys, the look
   (:fx) and the two faders (:fader-1, :fader-2)."
  [:hit :accent :flash :vibe :blackout :fx :fader-1 :fader-2])

(def role-names
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT" :fx "Look"
   :fader-1 "Fader 1" :fader-2 "Fader 2"})

(def fader-slots
  "The fader roles (P2) and the slot each samples."
  {:fader-1 :slider-1 :fader-2 :slider-2})

(def ^:private slot-roles (set/map-invert fader-slots))

(def default-settings
  "[:recording :settings]: count-in bars (0, 1, 2 or 4), Overdub, Punch,
   and Automation Arm (P4 of plans/2026-12-04-param-automation: a pass
   records the show's parameter moves too, timeline.param-recording)."
  {:count-in 1 :overdub? false :punch? false :automation-arm? false})

(def count-in-choices [0 1 2 4])

(defn counting-in?
  "Does session session-id count in by the show clock's tick (snapshot):
   while the tick's :recording says :count-in, or before a tick names it, while
   it waits for its count-in beat count-in-at."
  [snapshot session-id count-in-at]
  (let [rec (:recording snapshot)]
    (if (and (some? session-id) (= session-id (:session rec)))
      (= :count-in (:state rec))
      (some? count-in-at))))

(def ^:private max-age-ms
  250.0)

(def ^:private vibe-change-length 0.0625)

(def ^:private pulse-roles [:hit :accent :flash])

(def ^:private tempo-tolerance 0.05)

(def ^:private chase-jump-beats
  0.05)

(def ^:private anchor-tolerance 1e-6)

(defn session
  "The recording session of state, or nil."
  [state]
  (get-in state [:recording :session]))

(defn- leaf-tracks
  [tracks]
  (filterv model/leaf-track?
           (rest (tree-seq #(model/track-group? %) #(:items % []) {:type :group :items tracks}))))

(defn- armed
  [state show-id]
  (get-in state [:recording :armed show-id] #{}))

(defn routes
  "{role #{track-id}} of show: each armed leaf track's roles."
  [show armed-ids]
  (reduce (fn [acc {:keys [id record]}]
            (if (contains? armed-ids id)
              (reduce #(update %1 %2 (fnil conj #{}) id) acc (:input record))
              acc))
          {}
          (leaf-tracks (:tracks show))))

(defn- routed-tracks [routes]
  (into #{} cat (vals routes)))

(defn- pass-quiet
  [{:keys [routes mode]}]
  (let [q {:tracks (if (= :overdub mode) #{} (routed-tracks routes))
           :fx? (contains? routes :fx)
           :slots (into #{} (keep (fn [[role slot]] (when (contains? routes role) slot))) fader-slots)
           :bed? (contains? routes :vibe)
           :blackout? (contains? routes :blackout)}]
    (when (or (seq (:tracks q)) (:fx? q) (seq (:slots q)) (:bed? q) (:blackout? q))
      q)))

(defn- vibe-name [state id]
  (get-in state [:config :vibes :library id :name]))

(defn- cursor-beat ^double [state show-id]
  (double (:cursor-beat (editor-defaults/view (get-in state [:ui :timeline-editor show-id])))))

(defn- voice-name [entry cue]
  (let [[col row] (:cell entry)]
    (str (or (:vibe-name entry) "Vibe") " · " (u/cell-name (:name cue) col row))))

(defn voice-entry
  "What a voice-start entry says of voice v's {:cell :run :mode} in state:
   the cue as it is now (a reference), its resolved target (never nil: S-1)
   and the vibe it played for."
  [state v {:keys [cell run mode]}]
  (let [cue (get-in state [:chains :cue-chains cell])
        current (get-in state [:vibe-runtime :current])]
    (cond-> {:kind :voice-start :voice v :role (if (= :bed v) :vibe v) :cell cell :run run
             :vibe current :vibe-name (vibe-name state current)
             :allow-audience? (boolean (get-in state [:config :vibes :library current :allow-audience?]))
             :cue cue
             :target (:target (targets/cue-fallback (:target cue)
                                                    (get-in state [:grid :column-targets (first cell)])
                                                    (get-in state [:config :default-target])))}
      mode (assoc :mode mode))))

(defn- live-voices
  [state]
  (into {}
        (keep (fn [[v {:keys [cell run] :as voice}]]
                (when (and (some? run) (some? cell) (= run (get-in state [:playback :active-cues cell :run])))
                  [run (voice-entry state v voice)])))
        (get-in state [:vibe-runtime :voices])))

(defn- look-set
  [state]
  (let [vr (:vibe-runtime state)
        on? #(true? (get-in state [:chains :effect-chains % :active?]))]
    (merge (into {} (comp (filter on?) (map #(vector % :flash))) (get-in vr [:voices :flash :fx-on]))
           (into {} (comp (filter on?) (map #(vector % :set))) (:fx-on vr)))))

(defn- look-entries
  [state]
  (let [current (get-in state [:vibe-runtime :current])]
    (into {}
          (map (fn [[cell by]]
                 [cell {:by by :chain (get-in state [:chains :effect-chains cell])
                        :vibe current :vibe-name (vibe-name state current)}]))
          (look-set state))))

(defn- vibe-src [event]
  (case (:event/type event)
    :vibe/select :select
    :vibe/advance :auto
    (:vibe/press :vibe/release) (or (:src event) :input)
    :edit))

(defn- id-up? [before after path]
  (let [a (get-in before path) b (get-in after path)]
    (and (some? b) (not= a b))))

(defn- capture-entries
  [before after event live look?]
  (let [pb (:playback before) pa (:playback after)
        vb (:vibe-runtime before) va (:vibe-runtime after)
        current (:current va)
        presses (for [r pulse-roles
                      :when (id-up? before after [:playback :pulses r :id])]
                  {:kind :press :role r :src (or (get-in pa [:pulses r :src]) (:src event) :input) :vibe current})
        change (when (not= (:current vb) current)
                 [(cond-> {:kind :vibe-change :to current :from (:current vb) :src (vibe-src event)}
                    (not (id-up? before after [:playback :pulses :vibe :id])) (assoc :pulse? false))])
        releases (for [r pulse-roles
                       :when (and (true? (get-in pb [:pulses r :held?]))
                                  (false? (boolean (get-in pa [:pulses r :held?])))
                                  (not (id-up? before after [:playback :pulses r :id])))]
                   {:kind :release :role r})
        dark-before (true? (:blackout? vb))
        dark-after (true? (:blackout? va))
        blackout (cond
                   (and (not dark-before) dark-after) [{:kind :blackout :on? true}]
                   (and dark-before (not dark-after)) [{:kind :blackout :on? false}])
        ends (for [[run cell] live
                   :when (not= run (get-in pa [:active-cues cell :run]))]
               {:kind :voice-end :run run})
        starts (for [[v {:keys [cell run] :as voice}] (:voices va)
                     :when (and (some? run) (some? cell)
                                (not= run (get-in vb [:voices v :run]))
                                (not (contains? live run))
                                (= run (get-in pa [:active-cues cell :run])))]
                 (voice-entry after v voice))
        [offs ons] (when look?
                     (let [lb (look-set before) la (look-set after)]
                       [(for [cell (keys lb) :when (not (contains? la cell))]
                          {:kind :fx-off :cell cell :vibe current :vibe-name (vibe-name after current)})
                        (for [[cell by] la :when (not (contains? lb cell))]
                          {:kind :fx-on :cell cell :by by :chain (get-in after [:chains :effect-chains cell])
                           :vibe current :vibe-name (vibe-name after current)})]))]
    (u/concatv presses change releases blackout ends starts offs ons)))

(defn- stop-why
  [before after event {:keys [show-id key run chased?]}]
  (let [show (shows/show-at after show-id)
        intent-before (get-in before [:playback :active-cues key])
        intent (get-in after [:playback :active-cues key])]
    (cond
      (nil? show) :show-gone
      (and (= :transport/stop (:event/type event)) (not= :blackout (:reason event))) :stop
      chased? (when-not (playback/chases? show) :stop)
      (and (some? intent-before) (nil? intent)) :stop
      (and (some? run) (some? intent) (some? (:run intent)) (not= run (:run intent))) :stop
      (and (true? (:paused? intent)) (not (true? (:paused? intent-before)))) :paused)))

(def capture-window-ms
  "How far back Capture can reach (R2, 02a §6): the always-on log keeps
   what was played in the last two minutes."
  120000)

(def ^:private capture-slack-ms
  10000)

(defn- number-entries
  [entries seq0 t]
  (let [numbered (into [] (map-indexed (fn [i e] (assoc e :seq (+ (long seq0) (long i)) :t t))) entries)
        cause (or (some #(when (#{:press :vibe-change} (:kind %)) (:seq %)) numbered)
                  (some #(when (= :release (:kind %)) (:seq %)) numbered)
                  (some #(when (= :blackout (:kind %)) (:seq %)) numbered))]
    (mapv #(if (#{:voice-start :fx-on :fx-off} (:kind %)) (assoc % :cause (or cause (:seq %))) %)
          numbered)))

(defn- live-after
  [live numbered]
  (reduce (fn [m e]
            (case (:kind e)
              :voice-start (assoc m (:run e) (:cell e))
              :voice-end (dissoc m (:run e))
              m))
          live
          numbered))

(defn- live-cells
  [state]
  (update-vals (live-voices state) :cell))

(defn- trim-to-window
  [log t]
  (let [cut (- (double t) (double capture-window-ms))
        oldest (:t (first log))]
    (if (and (number? oldest) (< (double oldest) (- cut (double capture-slack-ms))))
      (into [] (drop-while #(and (number? (:t %)) (< (double (:t %)) cut))) log)
      log)))

(defn- jump-entries
  [before after]
  (let [ca (get-in after [:playback :active-cues])
        cb (get-in before [:playback :active-cues])]
    (when-not (identical? ca cb)
      (for [[k intent] ca
            :let [was (get cb k)]
            :when (and (:timeline? intent) was
                       (or (not= (:seek intent) (:seek was)) (not= (:run intent) (:run was))))]
        {:kind :jump :key k}))))

(defn- capture-always
  [before after event t]
  (if (and (identical? (:playback before) (:playback after))
           (identical? (:vibe-runtime before) (:vibe-runtime after)))
    after
    (let [live (or (get-in after [:recording :capture-live]) (live-cells before))
          entries (into (capture-entries before after event live false) (jump-entries before after))]
      (if (empty? entries)
        after
        (let [seq0 (long (get-in after [:recording :next-seq] 1))
              numbered (number-entries entries seq0 t)]
          (update after :recording
                  (fn [rec]
                    (-> rec
                        (update :log #(trim-to-window ((fnil into []) % numbered) t))
                        (assoc :next-seq (+ seq0 (count numbered)))
                        (assoc :capture-live (live-after live numbered))))))))))

(defn capture
  "after, the state an event left, with what it did appended to [:recording
   :log] at time t: a session's live voices and :stop kept, the always-on log
   without one. after itself when nothing captured changed."
  [before after event t]
  (let [sb (session before)
        sa (session after)]
    (cond
      (and (nil? sb) (nil? sa)) (capture-always before after event t)
      (not (and sb (nil? (:stop sb)) sa (= (:id sb) (:id sa)) (nil? (:stop sa)))) after
      :else
      (let [entries (capture-entries before after event (:live sa) (contains? (:routes sa) :fx))
            why (stop-why before after event sa)]
        (if (and (empty? entries) (nil? why))
          after
          (let [seq0 (long (get-in after [:recording :next-seq] 1))
                numbered (number-entries entries seq0 t)]
            (cond-> (update after :recording
                            (fn [rec]
                              (-> rec
                                  (update :log (fnil into []) numbered)
                                  (assoc :next-seq (+ seq0 (count numbered)))
                                  (assoc-in [:session :live] (live-after (:live sa) numbered)))))
              why (assoc-in [:recording :session :stop] {:t t :why why}))))))))

(defn- bar-floor ^double [x] (* cue-timing/beats-per-bar (Math/floor (/ (double x) cue-timing/beats-per-bar))))

(defn- stage-effect-on? [show]
  (boolean (some chains/item-enabled? (:zone-patterns show))))

(defn- off-tempo
  [state show]
  (when-let [locked (cue-timing/tempo (:timeline/tempo-bpm show))]
    (when (> (Math/abs (- (ex/bpm state) (double locked))) tempo-tolerance)
      locked)))

(defn- refusal
  [state show show-id rts arm?]
  (let [off (off-tempo state show)]
    (cond
      (some-> (session state) :stop) "Finishing the last take."
      (nil? show) "Open a show in the timeline editor to record."
      (and (empty? rts) (not arm?)) "Arm a track or turn on Automation Arm to record (Record ▸ Add performance tracks)."
      (and off (not (playback/chases? show)))
      (format "This show's tempo is locked at %.1f BPM and the BPM is %.1f. Match them to record." off (ex/bpm state))
      (stage-effect-on? show) "This show moves its pictures with a zone pattern or a Reroute, so it can't be recorded into."
      :else (when-not show-id "Open a show in the timeline editor to record."))))

(defn- count-in-beat
  [g bpm running? n]
  (when (and running? (number? g))
    (let [line (or (pad-timing/switch-at {:beats g :bpm bpm :bar? true :clock? true})
                   (bar-floor g))]
      (+ (double line) (* cue-timing/beats-per-bar (double (or n 0)))))))

(defn- press-beats
  [clock input-time bpm]
  (when (number? (:beats clock))
    (pad-timing/press-beats (assoc clock :input-time input-time) bpm)))

(defn- record-mode
  [state show k]
  (let [intent (get-in state [:playback :active-cues k])
        playing? (true? (get-in state [:playback :playing?]))
        dark? (and (true? (get-in state [:vibe-runtime :blackout?])) (not playing?))
        held? (and intent (not playing?) (not (:paused? intent)) (not dark?))]
    (cond
      (playback/chases? show) :waiting
      (and intent (:paused? intent)) :paused
      (and intent (some? (:run intent)) (not held?)) :playing
      :else :stopped)))

(defn record-reads-position?
  "Does Record of show-id need the clock's position (:show-clock/read
   :capture?): Punch on, loop off, the show playing or paused?"
  [state show-id]
  (let [show (shows/show-at state show-id)]
    (boolean (and show (get-in state [:recording :settings :punch?])
                  (nil? (model/loop-of show))
                  (#{:playing :paused} (record-mode state show (shows/play-key show-id)))))))

(defn- punch-refusal
  [brace loop-on? position]
  (cond
    (nil? brace) "Punch records only inside the loop brace, and this show has none: set the loop, or turn Punch off."
    (and (not loop-on?) (number? position) (>= (double position) (double (second brace))))
    (str "Punch records only inside the loop brace, and playback is past it: move the cursor before bar "
         (layout/bar-beat-label (second brace)) ", or turn Punch off.")))

(defn start-plan
  "{:state} with a recording session made for show-id at clock, its intent
   written, or {:refusal text}; opts {:input-time :t :session-id :run :quantize
   :master-cell}. Record never lights the output."
  [state show-id clock {:keys [input-time t session-id run quantize master-cell]}]
  (let [show (shows/show-at state show-id)
        rts (when show (routes show (armed state show-id)))
        k (shows/play-key show-id)
        settings (merge default-settings (get-in state [:recording :settings]))
        intent (get-in state [:playback :active-cues k])
        mode (when show (record-mode state show k))
        chased? (= :waiting mode)
        brace (when show (model/loop-brace show))
        loop-on? (some? (model/loop-of show))
        raw-cursor (cursor-beat state show-id)
        position (case mode
                   :stopped raw-cursor
                   (:playing :paused) (cue-timing/finite (get-in clock [:runs (:run intent) :accumulated-beats]))
                   nil)]
    (if-let [why (or (refusal state show show-id rts (:automation-arm? settings))
                     (when (and (:punch? settings) (not chased?)) (punch-refusal brace loop-on? position)))]
      {:refusal why}
      (let [bpm (ex/bpm state)
            playing? (true? (get-in state [:playback :playing?]))
            punch (when (and (:punch? settings) (not chased?)) brace)
            cursor (if (and loop-on? (or (< raw-cursor (first brace)) (>= raw-cursor (second brace))))
                     (first brace)
                     raw-cursor)
            g (press-beats clock input-time bpm)
            G (when (= :stopped mode) (count-in-beat g bpm (:running? clock) (:count-in settings)))
            run (or run (random-uuid))
            session {:id (or session-id (random-uuid)) :show-id show-id :key k
                     :run (case mode :stopped run (:paused :playing) (:run intent) nil)
                     :chased? chased?
                     :mode (if (:overdub? settings) :overdub :replace)
                     :count-in (:count-in settings) :punch punch :quantize quantize
                     :routes rts
                     :master-cell master-cell
                     :start (cond-> {:t (or t input-time) :mode mode}
                              G (assoc :at-global-beat G)
                              (= :stopped mode) (assoc :start-beat (bar-floor cursor) :punch-in (if punch (first punch) cursor))
                              (and (#{:playing :paused} mode) punch) (assoc :punch-in (first punch)))
                     :open (live-voices state)
                     :open-press (into {} (keep (fn [r] (when (true? (get-in state [:playback :pulses r :held?]))
                                                          [r {:src (get-in state [:playback :pulses r :src] :input)
                                                              :vibe (get-in state [:vibe-runtime :current])}])))
                                       pulse-roles)
                     :dark? (true? (get-in state [:vibe-runtime :blackout?]))
                     :look (if (contains? rts :fx) (look-entries state) {})
                     :next-pass 1
                     :seq0 (long (get-in state [:recording :next-seq] 1))}
            session (assoc session :live (update-vals (:open session) :cell))
            state' (case mode
                     :stopped (cond-> (update state :playback
                                              (fn [pb]
                                                (-> pb
                                                    (update :active-cues dissoc k)
                                                    (assoc-in [:active-cues k]
                                                              (cond-> {:run run :timeline? true
                                                                       :start-beat (bar-floor cursor)}
                                                                G (assoc :at-global-beat G)))
                                                    (assoc :playing? true :active-cell k))))
                                (true? (get-in state [:vibe-runtime :blackout?]))
                                (assoc-in [:playback :playing?] playing?))
                     :paused (assoc-in state [:playback :active-cues k :paused?] false)
                     state)]
        {:state (-> state'
                    (assoc-in [:recording :session] session)
                    (assoc-in [:recording :log] [])
                    (assoc-in [:recording :capture-live] nil)
                    (assoc-in [:recording :written] #{}))}))))

(defn stop-session
  "state with the session asked to stop at t (Record again: the show
   plays on). Counting in, with the clock's beats short of G, the show's
   intent goes too, so nothing starts at G."
  [state clock t]
  (let [{:keys [key run start] :as s} (session state)]
    (if (or (nil? s) (:stop s))
      state
      (let [G (:at-global-beat start)
            counting? (and G (number? (:beats clock)) (< (double (:beats clock)) (double G)))]
        (cond-> (assoc-in state [:recording :session :stop] {:t t :why :toggle})
          (and counting? (= run (get-in state [:playback :active-cues key :run])))
          (update :playback cue-timing/deactivate-cue key))))))

(defn- rate
  ^double [show bpm]
  (/ (double (playback/cue-bpm show bpm)) 60000.0))

(defn- observe
  [state rt {:keys [key chased?]} now-ms]
  (let [restart-id (-> state :playback :requests :restart :id)]
    (if chased?
      (when-let [timing (get (:chase rt) key)]
        (when-not (:stopped? timing)
          {:pos (double (:accumulated-beats timing 0.0)) :chase-id (:chase-id timing) :ms now-ms :restart-id restart-id}))
      (let [intent (-> state :playback :active-cues (get key))]
        (when-let [run (get (:runs rt) (:run intent))]
          {:pos (double (:accumulated-beats run 0.0)) :run (:run intent) :seek-id (:seek-id run)
           :paused? (:paused? run) :ms now-ms :restart-id restart-id})))))

(defn- anchor-beat
  ^double [{:keys [anchors]} ^double m]
  (let [[am ap ar] (loop [i (dec (count anchors))]
                     (cond
                       (neg? i) (nth anchors 0 nil)
                       (<= (double (nth (nth anchors i) 0)) m) (nth anchors i)
                       :else (recur (dec i))))]
    (+ (double ap) (* (- m (double am)) (double ar)))))

(defn- entry-ms
  ^double [t o now-ms]
  (let [now (double now-ms)]
    (if (and (number? t) (number? o))
      (min now (max (- (double t) (double o)) (- now max-age-ms)))
      now)))

(defn stamp
  "{:beat :pass} of an entry at wall time t in rec, o the wall clock less the
   clock's now-ms; beat nil outside every pass. No entry goes before one
   logged ahead of it (:pass-floor)."
  [rec t o now-ms]
  (let [m (entry-ms t o now-ms)
        floor (long (:pass-floor rec 0))
        open (get-in rec [:passes (:current rec)])
        closing (filter #(and (:closing? (val %)) (>= (long (key %)) floor)
                              (<= (double (:start-ms (val %))) m) (< m (double (:end-ms (val %)))))
                        (:passes rec))]
    (cond
      (seq closing) (let [[n p] (first closing)]
                      {:beat (min (double (:end p)) (max (double (:start p)) (anchor-beat p m))) :pass n})
      (and open (>= m (double (:start-ms open)))) {:beat (max (double (:start open)) (anchor-beat open m)) :pass (:current rec)}
      (and open (or (>= floor (long (:current rec)))
                    (some (fn [[a b]] (and (<= (double a) m) (< m (double b)))) (:closed-ms rec))))
      {:beat (double (:start open)) :pass (:current rec)}
      :else {:beat nil :pass nil})))

(defn- trim-anchors
  [anchors now-ms]
  (let [cut (- (double now-ms) max-age-ms)]
    (if (or (< (count anchors) 2) (>= (double (nth (nth anchors 1) 0)) cut))
      anchors
      (let [older (filterv #(< (double (first %)) cut) anchors)
            newer (filterv #(>= (double (first %)) cut) anchors)]
        (if (seq older) (into [(peek older)] newer) newer)))))

(defn- open-pass
  [rec n start start-ms r {:keys [at-loop-start? offsets beat-offset]}]
  (-> rec
      (assoc-in [:passes n] {:start (double start) :start-ms (double start-ms) :at-loop-start? (boolean at-loop-start?)
                             :anchors [[(double start-ms) (double start) r]]
                             :offsets offsets :beat-offset beat-offset
                             :samples {} :stamps (or (:nil-stamps rec) {})})
      (assoc :current n :next (inc (long n)) :nil-stamps {})))

(defn- close-pass
  [rec end end-ms ended now-ms]
  (let [n (:current rec)
        p (get-in rec [:passes n])
        end (max (double (:start p)) (double end))]
    (-> rec
        (update-in [:passes n] assoc :end end :end-ms (max (double (:start-ms p)) (double end-ms))
                   :ended ended :closing? true :closed-at now-ms
                   :param-runs (param-recording/closed-runs (:param rec) end))
        (cond-> (:param rec) (assoc-in [:param :runs] {}))
        (update :closed-ms (fnil conj []) [(:start-ms p) (max (double (:start-ms p)) (double end-ms))])
        (assoc :current nil))))

(defn- run-offsets
  [rt live bpm now-ms ms]
  (let [back (* (- (double now-ms) (double ms)) (/ (double bpm) 60000.0))]
    (into {}
          (keep (fn [run-id]
                  (when-let [run (get-in rt [:runs run-id])]
                    [run-id (- (+ (double (:accumulated-beats run 0.0)) (double (:phase-offset run 0.0))) back)])))
          (keys live))))

(defn- global-at ^double [rt bpm now-ms ms]
  (- (double (get-in rt [:global :effective-beats] 0.0))
     (* (- (double now-ms) (double ms)) (/ (double bpm) 60000.0))))

(defn- opening
  [rt sess bpm now-ms ms start]
  {:offsets (run-offsets rt (:live sess) bpm now-ms ms)
   :beat-offset (- (global-at rt bpm now-ms ms) (double start))})

(defn- restart-moved?
  [state last]
  (let [restart (-> state :playback :requests :restart)]
    (and (some? last) (not= (:id restart) (:restart-id last)) (not= :all (:keep restart)))))

(defn- wall-offset
  [wall-ms now-ms]
  (when (number? wall-ms) (- (double wall-ms) (double now-ms))))

(defn- punch-open
  [sess show pos r now dated?]
  (let [[bs be] (:punch sess)
        pos (double pos)
        r (double r)
        bs (double bs)]
    (cond
      (or (< (+ pos 1e-9) bs) (>= pos (double be))) nil

      (and dated? (<= (- pos bs) (* r 100.0)))
      (let [lp (model/loop-of show)]
        {:start bs :start-ms (- (double now) (/ (max 0.0 (- pos bs)) r))
         :at-loop-start? (boolean (and lp (== bs (double (first lp)))))})

      :else {:start pos :start-ms (double now)})))

(defn- jump-open
  [sess show pos r now]
  (if (:punch sess)
    (punch-open sess show pos r now false)
    {:start pos :start-ms now}))

(defn- open-boundary
  [state sess obs show r now open last]
  (let [pos (:pos obs)]
    (cond
      (nil? obs)
      {:kind :paused :close [(:pos last (:start open)) (:ms last now) :paused]}

      (or (and (:run last) (not= (:run obs) (:run last)))
          (and (contains? last :seek-id) (not= (:seek-id obs) (:seek-id last)))
          (restart-moved? state last))
      {:kind :jump :close [(:pos last) now :jump] :open (jump-open sess show pos r now)}

      (< (double pos) (double (:pos last)))
      (let [lp (model/loop-of show)]
        (if (and lp (>= (double (:pos last)) (first lp)) (< (double (:pos last)) (second lp)))
          (let [[s e] lp
                m (+ (double (:ms last)) (/ (- e (double (:pos last))) r))]
            {:kind :wrap :close [e m :wrap] :open {:start s :start-ms m :at-loop-start? true}})
          {:kind :jump :close [(:pos last) now :jump] :open (jump-open sess show pos r now)}))

      (and (:chased? sess)
           (> (Math/abs (- (double pos) (anchor-beat open now))) chase-jump-beats)
           (> (Math/abs (- (double pos) (+ (double (:pos last)) (* (- now (double (:ms last))) r)))) chase-jump-beats))
      {:kind :chase-jump :close [(:pos last) (:ms last) :jump] :open {:start pos :start-ms now}}

      (and (:punch sess) (nil? (model/loop-of show)) (>= (double pos) (double (second (:punch sess)))))
      (let [e (double (second (:punch sess)))
            m (+ (double (:ms last now)) (/ (- e (double (:pos last pos))) r))]
        {:kind :punch-out :close [e (min now m) :punch-out]})

      :else nil)))

(defn- first-open
  [rec sess obs show r now wall-ms]
  (let [pos (double (:pos obs))
        punch-in (-> sess :start :punch-in)
        first? (empty? (:closed-ms rec))
        open (cond
               (:punch sess) (punch-open sess show pos r now true)

               (and first? (number? punch-in) (> (- pos (double punch-in)) (* r 100.0)))
               {:start pos :start-ms now}

               (and first? (number? punch-in))
               (when (>= (+ pos 1e-9) (double punch-in))
                 (let [lp (model/loop-of show)]
                   {:start punch-in :start-ms (- now (/ (- pos (double punch-in)) r))
                    :at-loop-start? (boolean (and lp (== (double punch-in) (double (first lp)))))}))

               (and first? (not (:chased? sess)))
               (let [m (entry-ms (-> sess :start :t) (wall-offset wall-ms now) now)]
                 {:start (max 0.0 (- pos (* (- now m) r))) :start-ms m})

               :else {:start pos :start-ms now})]
    (when open {:kind :open :open open})))

(defn boundary-kind
  "What the tick at now-ms makes of recording runtime rec's passes, from
   the show's observation obs, its last (:last rec), the session sess's
   :stop and :punch, and r the show's beats per ms: nil for no boundary,
   else {:kind :close [end end-ms ended] :open {:start :start-ms
   :at-loop-start?} :stopped?}, the pass it closes, the one it opens, and
   whether the session stopped. :kind is one of :stop :stopped :paused
   :jump :wrap :chase-jump :punch-out :open."
  [rec state sess obs show r now-ms wall-ms]
  (let [now (double now-ms)
        r (double r)
        last (:last rec)
        stop (:stop sess)
        open (get (:passes rec) (:current rec))]
    (cond
      (and open stop)
      (let [m (entry-ms (:t stop) (wall-offset wall-ms now) now)
            beat (max (double (:start open)) (anchor-beat open m))
            lp (model/loop-of show)
            be (if lp
                 (when (< (double (:pos last (:start open))) (double (second lp))) (second lp))
                 (second (:punch sess)))]
        {:kind :stop :stopped? true
         :close (if (and be (> beat (double be)) (< (double (:start open)) (double be)))
                  [be (- m (/ (- beat (double be)) r)) (if lp :stop :punch-out)]
                  [beat m :stop])})

      stop {:kind :stopped :stopped? true}

      open (open-boundary state sess obs show r now open last)

      (nil? obs) nil

      :else (first-open rec sess obs show r now wall-ms))))

(defn- apply-boundary
  [rec rt sess bpm now-ms r {:keys [close open stopped?]}]
  (let [rec (if close
              (let [[end end-ms ended] close] (close-pass rec end end-ms ended now-ms))
              rec)
        rec (if open
              (let [{:keys [start start-ms at-loop-start?]} open]
                (open-pass rec (:next rec 1) start start-ms r
                           (assoc (opening rt sess bpm now-ms start-ms start) :at-loop-start? at-loop-start?)))
              rec)]
    (cond-> rec stopped? (assoc :stopped? true))))

(defn- boundary
  [rec state rt sess obs show bpm now-ms wall-ms]
  (let [r (rate show bpm)]
    (if-let [b (boundary-kind rec state sess obs show r now-ms wall-ms)]
      (apply-boundary rec rt sess bpm now-ms r b)
      rec)))

(defn- re-anchor
  [rec obs show bpm now-ms]
  (let [n (:current rec)
        p (get (:passes rec) n)
        last (:last rec)]
    (if (nil? p)
      rec
      (let [anchors (:anchors p)
            anchors' (if (or (nil? obs) (nil? last) (> (double (:start-ms p)) (double (:ms last)))
                             (not (> (Math/abs (- (double (:pos obs)) (anchor-beat p now-ms))) anchor-tolerance)))
                       (trim-anchors anchors now-ms)
                       (trim-anchors (conj anchors [(double (:ms last)) (double (:pos last)) (rate show bpm)]) now-ms))]
        (if (identical? anchors anchors')
          rec
          (assoc rec :passes (assoc (:passes rec) n (assoc p :anchors anchors'))))))))

(defn- new-entries
  [log stamped-to]
  (let [st (long stamped-to)]
    (reverse (take-while #(> (long (:seq %)) st) (rseq (or (not-empty log) []))))))

(defn- stamp-new
  [rec log wall-ms now-ms]
  (let [last-seq (:seq (peek log))]
    (if (or (nil? last-seq) (<= (long last-seq) (long (:stamped-to rec 0))))
      rec
      (let [o (wall-offset wall-ms now-ms)]
        (reduce (fn [rec {:keys [seq t]}]
                  (let [{:keys [beat pass]} (stamp rec t o now-ms)]
                    (-> (cond
                          (some? beat) (-> (assoc-in rec [:passes pass :stamps seq] beat)
                                           (update :pass-floor (fnil max 0) pass))
                          (:current rec) (assoc-in rec [:passes (:current rec) :stamps seq] nil)
                          :else (assoc-in rec [:nil-stamps seq] nil))
                        (assoc :stamped-to seq))))
                rec
                (new-entries log (:stamped-to rec 0)))))))

(defn- fader-value [state sess faders slot]
  (let [v (double (or (get faders slot) 0.0))]
    (if (and (= :slider-1 slot) (not (true? (-> state :chains :effect-chains (get (:master-cell sess)) :active?))))
      1.0
      v)))

(defn- add-sample
  [samples slot beat v]
  (let [pts (get samples slot [])
        last-pt (peek pts)]
    (if (and last-pt (< (Math/abs (- (double (nth last-pt 1)) (double v))) 1e-6))
      samples
      (assoc samples slot (conj pts [(double beat) (double v)])))))

(defn- close-samples
  [samples slots end]
  (reduce (fn [s slot]
            (let [pts (get s slot [])
                  last-pt (peek pts)]
              (if (and last-pt (< (double (nth last-pt 0)) (double end)))
                (assoc s slot (conj pts [(double end) (double (nth last-pt 1))]))
                s)))
          samples
          slots))

(defn- sample-faders
  [rec state sess obs faders]
  (let [routes (:routes sess)
        slots (cond-> []
                (contains? routes :fader-1) (conj (fader-slots :fader-1))
                (contains? routes :fader-2) (conj (fader-slots :fader-2)))]
    (if (empty? slots)
      rec
      (let [rec (reduce-kv (fn [rec n p]
                             (let [samples (:samples p)
                                   samples' (if (:closing? p) (close-samples samples slots (:end p)) samples)]
                               (if (identical? samples samples') rec (assoc-in rec [:passes n :samples] samples'))))
                           rec
                           (:passes rec))
            n (when obs (:current rec))
            p (when n (get (:passes rec) n))]
        (if p
          (let [samples (:samples p)
                samples' (reduce #(add-sample %1 %2 (:pos obs) (fader-value state sess faders %2)) samples slots)]
            (if (identical? samples samples')
              rec
              (assoc rec :passes (assoc (:passes rec) n (assoc p :samples samples')))))
          rec)))))

(defn- sample-params
  [rec state sess obs live]
  (let [cue (when (param-recording/arm-on? state) (shows/show-at live (:show-id sess)))
        open (when obs (get (:passes rec) (:current rec)))
        prec (:param rec)
        prec' (param-recording/touch-step prec cue (get-in live [:recording :session :hand]) (:history state)
                                          (when open (:pos obs)) (:start open))]
    (if (identical? prec prec') rec (assoc rec :param prec'))))

(defn- pass-report [sess n p]
  {:event/type :recording/pass-ended :session (:id sess) :show-id (:show-id sess) :pass n
   :span [(:start p) (:end p)] :loop? (and (:at-loop-start? p) (= :wrap (:ended p)))
   :ended (:ended p) :last? (= :stop (:ended p))
   :stamps (:stamps p) :offsets (:offsets p) :beat-offset (:beat-offset p) :samples (:samples p)
   :param-runs (:param-runs p)})

(defn- report-closed
  [rec sess now-ms]
  (reduce-kv (fn [rec n p]
               (if (and (:closing? p) (>= (- (double now-ms) (double (:closed-at p now-ms))) max-age-ms))
                 (-> rec
                     (assoc-in [:reports n] (pass-report sess n p))
                     (update :passes dissoc n))
                 rec))
             rec
             (:passes rec)))

(defn- drop-written
  [reports written session-id]
  (let [written? (fn [n] (and (number? n) (contains? written [session-id n])))]
    (if (reduce-kv (fn [_ n _] (if (written? n) (reduced true) false)) false reports)
      (into {} (remove (fn [[n _]] (written? n))) reports)
      reports)))

(defn- report-list
  [reports]
  (into (mapv val (sort-by key (filter (comp number? key) reports)))
        (keep (fn [[k r]] (when-not (number? k) r)))
        reports))

(defn count-in-label
  "The count-in readout, \"-bar.beat\", left beats before Record's
   count-in ends: the beat it is in, counted down to the bar line G."
  [left]
  (let [beats (max 1 (long (Math/ceil (double left))))]
    (str "-" (quot (dec beats) cue-timing/beats-per-bar) "." (inc (mod (dec beats) cue-timing/beats-per-bar)))))

(defn- live-state
  [rec sess obs]
  (cond
    (:current rec) :recording
    (and (empty? (:closed-ms rec)) (nil? obs) (-> sess :start :at-global-beat)) :count-in
    :else :waiting))

(defn clock-step
  "[rec' reports]: the recording runtime one tick on from rec (nil at first),
   the tick's state, runtime rt and inputs {:wall-ms :now-ms :bpm :faders
   :live}; nil and none once no session exists. Unwritten reports resent as is."
  [rec0 state rt {:keys [wall-ms now-ms bpm faders live]}]
  (let [sess (-> state :recording :session)]
    (if (nil? sess)
      [nil []]
      (let [rec (if (= (:id sess) (:session rec0))
                  rec0
                  {:session (:id sess) :key (:key sess) :passes {} :current nil :next 1
                   :stamped-to (dec (long (:seq0 sess 1))) :reports {} :nil-stamps {}})
            show (-> state :chains :shows (get (:show-id sess)))
            obs (when show (observe state rt sess now-ms))
            rec (if show (boundary rec state rt sess obs show bpm now-ms wall-ms) (cond-> rec (:stop sess) (assoc :stopped? true)))
            rec (cond-> rec show (re-anchor obs show bpm now-ms))
            rec (stamp-new rec (-> state :recording :log) wall-ms now-ms)
            rec (sample-faders rec state sess obs faders)
            rec (sample-params rec state sess obs live)
            rec (report-closed rec sess now-ms)
            rec (if (and (:stopped? rec) (nil? (:current rec)) (not (contains? (:reports rec) :ended))
                         (not-any? :closing? (vals (:passes rec)))
                         (not (some :last? (vals (:reports rec)))))
                  (assoc-in rec [:reports :ended] {:event/type :recording/session-ended :session (:id sess)
                                                   :count-in? (and (empty? (:closed-ms rec)) (nil? obs))})
                  rec)
            written (-> state :recording :written)
            rec (if (identical? written (:written-seen rec))
                  rec
                  (-> rec
                      (assoc :reports (drop-written (:reports rec) written (:id sess)))
                      (assoc :written-seen written)))
            st (live-state rec sess obs)
            count-in-at (-> sess :start :at-global-beat)
            rec (cond-> (assoc rec :last obs)
                  (not (identical? st (:state rec))) (assoc :state st)
                  (not (identical? count-in-at (:count-in-at rec))) (assoc :count-in-at count-in-at))
            rec (if (identical? :count-in st)
                  (assoc rec :global-beats (double (-> rt :global (:effective-beats 0.0))))
                  (dissoc rec :global-beats))
            reports (:reports rec)
            listed (if (identical? reports (:report-list-of rec)) (:report-list rec) (report-list reports))]
        [(if (identical? listed (:report-list rec)) rec (assoc rec :report-list listed :report-list-of reports)) listed]))))

(defn open-pass-quiet
  "The :pass the render gives the recorded show while rec has a pass open,
   else nil."
  [state rec]
  (when (and rec (:current rec))
    (when-let [sess (session state)]
      (when (= (:id sess) (:session rec))
        (pass-quiet sess)))))

(defn recorded-run
  "{:key :pass :automation-touch} the render gives the recorded show's run
   this tick: its open pass's quiet and open touches; nil with neither."
  [state rec]
  (let [pass (open-pass-quiet state rec)
        touch (param-recording/touched (:param rec))]
    (when (or pass touch)
      {:key (:key rec) :pass pass :automation-touch touch})))

(defn with-recorded-run
  "render-ctx for the run of cell, with recorded's (recorded-run) :pass and
   :automation-touch when cell is the recorded show's."
  [render-ctx recorded cell]
  (if (and recorded (= cell (:key recorded)))
    (let [{:keys [pass automation-touch]} recorded]
      (cond-> render-ctx
        pass (assoc :pass pass)
        automation-touch (assoc :automation-touch automation-touch)))
    render-ctx))

(defn- restart-id-of [state]
  (-> state :playback :requests :restart :id))

(defn- capture-stamp-new
  [cap log rt state wall-ms now-ms fresh? floor]
  (let [now (double now-ms)
        o (when (number? wall-ms) (- (double wall-ms) now))
        g (double (get-in rt [:global :effective-beats] 0.0))
        r (/ (ex/bpm state) 60000.0)
        stamps (reduce (fn [stamps {:keys [seq t]}]
                         (if (and fresh? (number? t) o (> (- now (- (double t) (double o))) max-age-ms))
                           stamps
                           (assoc stamps seq (cond-> (- g (* (- now (entry-ms t o now)) r))
                                               floor (max (double floor))))))
                       (:stamps cap)
                       (new-entries log (:stamped-to cap)))
        first-seq (:seq (first log))
        stamps (if (and first-seq (seq stamps) (< (long (key (first stamps))) (long first-seq)))
                 (into (sorted-map) (subseq stamps >= first-seq))
                 stamps)]
    (assoc cap :stamps stamps :stamped-to (or (:seq (peek log)) (:stamped-to cap)))))

(defn capture-step
  "The capture runtime {:stamps :stamped-to :restart-id} one tick on with no
   session: each new always-on entry at the global beat, stamps before a
   global restart dropped; nil with a session; cap itself when nothing is new."
  [cap state rt wall-ms now-ms]
  (when (nil? (-> state :recording :session))
    (let [log (-> state :recording :log)
          last-seq (:seq (peek log))
          restart-id (restart-id-of state)]
      (cond
        (or (nil? cap) (and last-seq (< (long last-seq) (long (:stamped-to cap)))))
        (capture-stamp-new {:stamps (sorted-map) :stamped-to 0 :restart-id restart-id}
                           log rt state wall-ms now-ms true nil)

        (and (= restart-id (:restart-id cap))
             (or (nil? last-seq) (<= (long last-seq) (long (:stamped-to cap)))))
        cap

        (not= restart-id (:restart-id cap))
        (capture-stamp-new (assoc cap :stamps (sorted-map) :restart-id restart-id)
                           log rt state wall-ms now-ms false 0.0)

        :else (capture-stamp-new cap log rt state wall-ms now-ms false nil)))))

(defn capture-clock
  "What :recording/capture reads of show time runtime rt, all from one
   tick: the capture stamps, the global clock's beats and the runs."
  [rt]
  {:stamps (get-in rt [:capture :stamps])
   :stamped-to (get-in rt [:capture :stamped-to])
   :tick-beats (double (get-in rt [:global :effective-beats] 0.0))
   :runs (:runs rt)})

(defn- copyable?
  [cue]
  (and (map? cue) (not (stage-effect-on? cue)) (not (cue-chains/timeline-cue? cue))))

(defn voice-clip
  "A voice clip of entry's cue from start to end, offset beats in, its items
   deep-copied at the cue's resolved target (C-2); nil when the cue can't be
   carried (copyable?)."
  [entry start end offset {:keys [session pass]}]
  (let [cue (:cue entry)]
    (when (copyable? cue)
      (let [origin (- (double start) (double offset))]
        (-> {:id (random-uuid) :type :group :enabled? true
             :name (voice-name entry cue)
             :items (:items (model/shift-nested-starts {:items (chains/deep-copy-items (vec (:items cue [])))} origin))
             :target (:target entry)
             :timeline/start (double start) :timeline/duration (- (double end) (double start))
             :recorded {:role (:role entry) :voice (:voice entry) :cell (:cell entry) :vibe (:vibe entry)
                        :session session :pass pass :allow-audience? (boolean (:allow-audience? entry))}}
            (model/with-offset offset))))))

(defn- press-item [role start end press rec]
  {:id (random-uuid) :type :press :role role
   :timeline/start (double start)
   :timeline/duration (max model/min-clip-length (- (double end) (double start)))
   :press press :recorded rec})

(defn- carry-of [sess]
  {:open (:open sess {}) :press (:open-press sess {}) :dark? (boolean (:dark? sess)) :look (:look sess {})})

(defn- apply-pre
  [carry {:keys [kind run role on?] :as e}]
  (case kind
    :voice-start (assoc-in carry [:open run] (dissoc e :seq :t))
    :voice-end (update carry :open dissoc run)
    :press (assoc-in carry [:press role] (select-keys e [:src :vibe]))
    :release (update carry :press dissoc role)
    :blackout (assoc carry :dark? (boolean on?))
    :fx-on (assoc-in carry [:look (:cell e)] (select-keys e [:by :chain :vibe :vibe-name]))
    :fx-off (update carry :look dissoc (:cell e))
    carry))

(defn- cause-beat
  ^double [stamps entry b]
  (double (or (get stamps (:cause entry)) b)))

(defn- look-change
  [beat {:keys [cell by chain vibe vibe-name]}]
  {:beat (double beat) :on {cell {:name (:name chain) :items (:items chain)}} :by by
   :vibe vibe :vibe-name vibe-name})

(defn pass-takes
  "{:by-role {role [item …]} :carry :skipped} of one pass: the carry and its
   entries in seq order cut at its end, look cells as :fx items, fader samples
   as :automation items. The overlay folds the same: keep the two in step."
  [sess log report]
  (let [{:keys [stamps offsets pass] [s e] :span} report
        rec {:session (:session report) :pass pass}
        es (sort-by :seq (filter #(contains? stamps (:seq %)) log))
        carry (reduce apply-pre (carry-of sess) (filter #(nil? (get stamps (:seq %))) es))
        in (filter #(some? (get stamps (:seq %))) es)
        acc0 {:voices (into {} (map (fn [[run entry]] [run {:entry entry :start s :offset (double (get offsets run 0.0))}])) (:open carry))
              :presses (update-vals (:press carry) #(assoc % :start s :continued? true))
              :dark (when (:dark? carry) s)
              :look (:look carry)
              :changes (mapv (fn [[cell e]] (look-change s (assoc e :cell cell))) (:look carry))
              :items [] :skipped 0}
        add (fn [acc role item] (if item (update acc :items conj [role item]) (update acc :skipped inc)))
        close-voice (fn [acc run end]
                      (if-let [{:keys [entry start offset]} (get-in acc [:voices run])]
                        (-> (if (> (double end) (double start))
                              (add acc (:role entry) (voice-clip entry start end offset rec))
                              acc)
                            (update :voices dissoc run)
                            (assoc-in [:ended (:voice entry)] (max (double start) (double end))))
                        acc))
        close-press (fn [acc role end]
                      (if-let [{:keys [start src vibe continued?]} (get-in acc [:presses role])]
                        (-> acc
                            (update :items conj [role (press-item role start end
                                                                  (assoc (if continued? {:continued? true} {:vibe vibe}) :src (or src :input))
                                                                  rec)])
                            (update :presses dissoc role))
                        acc))
        acc (reduce (fn [acc {:keys [kind role run on?] :as entry}]
                      (let [b (double (get stamps (:seq entry)))]
                        (case kind
                          :press (-> (close-press acc role b)
                                     (assoc-in [:presses role] {:start b :src (:src entry) :vibe (:vibe entry)}))
                          :release (close-press acc role b)
                          :voice-start (if (contains? (:voices acc) run)
                                         acc
                                         (let [start (cause-beat stamps entry b)
                                               floor (get-in acc [:ended (:voice entry)])]
                                           (assoc-in acc [:voices run] {:entry (dissoc entry :seq :t)
                                                                        :start (if (and floor (< start (double floor))) (double floor) start)
                                                                        :offset 0.0})))
                          :voice-end (close-voice acc run b)
                          :vibe-change (update acc :items conj
                                               [:vibe (press-item :vibe b (+ b vibe-change-length)
                                                                  (cond-> {:to (:to entry) :from (:from entry) :src (:src entry)}
                                                                    (false? (:pulse? entry)) (assoc :pulse? false))
                                                                  rec)])
                          :blackout (if on?
                                      (cond-> acc (nil? (:dark acc)) (assoc :dark b))
                                      (if-let [d (:dark acc)]
                                        (cond-> (assoc acc :dark nil)
                                          (> b (double d)) (update :items conj [:blackout {:id (random-uuid) :type :blackout
                                                                                           :timeline/start (double d)
                                                                                           :timeline/duration (- b (double d))
                                                                                           :recorded rec}]))
                                        acc))
                          :fx-on (-> acc
                                     (update :changes conj (look-change (cause-beat stamps entry b) entry))
                                     (assoc-in [:look (:cell entry)] (select-keys entry [:by :chain :vibe :vibe-name])))
                          :fx-off (-> acc
                                      (update :changes conj {:beat (cause-beat stamps entry b) :off #{(:cell entry)}})
                                      (update :look dissoc (:cell entry)))
                          acc)))
                    acc0
                    in)
        open-voices (:voices acc)
        open-presses (:presses acc)
        acc (reduce #(close-voice %1 %2 e) acc (keys open-voices))
        acc (reduce #(close-press %1 %2 e) acc (keys open-presses))
        acc (if-let [d (:dark acc)]
              (cond-> acc
                (> (double e) (double d)) (update :items conj [:blackout {:id (random-uuid) :type :blackout
                                                                          :timeline/start (double d)
                                                                          :timeline/duration (- (double e) (double d))
                                                                          :recorded rec}]))
              acc)
        fx (replay/fx-items (sort-by :beat (:changes acc))
                            {:span [s e] :beat-offset (:beat-offset report) :session (:session report) :pass pass})
        curves (replay/automation-items (:samples report) {:span [s e] :session (:session report) :pass pass})
        acc (update acc :items #(-> %
                                    (into (map (fn [item] [:fx item])) fx)
                                    (into (map (fn [curve] [(slot-roles (:slot curve)) curve])) curves)))]
    {:by-role (update-vals (group-by first (:items acc)) #(mapv second %))
     :skipped (:skipped acc)
     :carry {:open (update-vals open-voices :entry)
             :open-press (update-vals open-presses #(select-keys % [:src :vibe]))
             :dark? (some? (:dark acc))
             :look (:look acc)}}))

(defn- take-number [take]
  (when-let [[_ d] (and (string? (:name take)) (re-find #"^Take (\d+)$" (:name take)))]
    (parse-long d)))

(defn- take-plan
  [show track-ids start]
  (let [by-id (u/map-into :id (leaf-tracks (:tracks show)))
        items (:items show [])
        reusable (u/map-into identity #(takes/reusable-take (:takes (by-id %)) items % start) track-ids)
        origins (into #{} (map #(select-keys (:recorded %) [:session :pass])) (vals reusable))]
    (if (and (seq track-ids) (every? :recorded (vals reusable)) (= 1 (count origins)))
      (into {} (map (fn [[t take]] [t {:id (:id take) :name (:name take)}])) reusable)
      (let [n (inc (long (reduce max 0 (keep take-number (mapcat #(:takes (by-id %)) track-ids)))))
            name (str "Take " n)]
        (into {} (map (fn [t] [t {:id (random-uuid) :name name}])) track-ids)))))

(defn- refresh-ids [item]
  (assoc item :id (random-uuid)))

(defn- lay-takes
  [show routes by-role [s e] {:keys [mode recorded quiet plan-of]}]
  (let [leaves (when show (leaf-tracks (:tracks show)))
        leaf-ids (into #{} (map :id) leaves)
        track-index (into {} (map-indexed (fn [i t] [(:id t) i])) leaves)
        dropped (into [] (comp (filter (fn [[_ ts]] (not-any? leaf-ids ts))) (map key)) routes)
        per-track (reduce (fn [acc [role items]]
                            (let [ts (filter leaf-ids (get routes role))]
                              (reduce (fn [acc [i t]]
                                        (update acc t (fnil into []) (if (zero? (long i)) items (mapv refresh-ids items))))
                                      acc
                                      (map-indexed vector (sort-by #(get track-index %) ts)))))
                          {}
                          by-role)
        order (filterv #(contains? per-track %) (map :id leaves))
        plan (when show (plan-of show order))
        show' (when show
                (let [with-takes (reduce (fn [cue t]
                                           (model/add-take cue t (merge (get plan t)
                                                                        {:span [s e] :mode mode :items (get per-track t)
                                                                         :recorded recorded :quiet quiet})))
                                         show
                                         order)
                      shown (reduce #(model/apply-op %1 {:op :show-takes :track-id %2 :shown? true}) with-takes order)
                      len (:timeline/length shown)]
                  (if (and (number? len) (< (double len) (double e)))
                    (assoc shown :timeline/length (double e))
                    shown)))]
    {:show show' :order order :per-track per-track :plan plan :dropped dropped}))

(defn- quantize-op
  [show per-track grid span loop?]
  (let [lane-ids (into #{} (comp (mapcat val) (map :id)) per-track)]
    {:op :quantize
     :clip-ids (into lane-ids
                     (comp (filter #(contains? lane-ids (get-in % [:take/source :item-id]))) (map :id))
                     (:items show))
     :grid (double grid) :amount 1.0 :starts? true :ends? false
     :pass {:span span :loop? (boolean loop?)}}))

(defn- skipped-notice [skipped]
  (when (pos? (long skipped))
    (str skipped (if (= 1 skipped) " cue" " cues")
         " couldn't be copied (a zone pattern or a timeline); its presses are kept.")))

(defn write-pass
  "{:state :label :quantize :notice} of the pass handler for report, pure: an
   add-take per recorded track and the parameter moves, written once; nil
   when it changes nothing."
  [state report]
  (let [sess (session state)
        n (:pass report)
        written (get-in state [:recording :written] #{})]
    (when (and sess (= (:session report) (:id sess)) (not (contains? written [(:id sess) n]))
               (= n (:next-pass sess 1)))
      (let [show-path (shows/show-path (:show-id sess))
            show (get-in state show-path)
            {:keys [by-role carry skipped]} (pass-takes sess (get-in state [:recording :log]) report)
            [s e] (:span report)
            {show' :show :keys [order per-track plan dropped]}
            (lay-takes show (:routes sess) by-role [s e]
                       {:mode (:mode sess) :quiet (pass-quiet sess)
                        :recorded {:session (:id sess) :pass n :ended (:ended report)}
                        :plan-of #(take-plan %1 %2 s)})
            took? (boolean (and show' (not (identical? show show')) (seq order)))
            laid (if took? show' show)
            ops (when laid (param-recording/pass-writes laid (:param-runs report) random-uuid))
            written-show (reduce model/apply-op laid ops)
            wrote? (boolean (and (seq ops) (not= laid written-show)))
            changed? (or took? wrote?)
            stamped (set (keys (:stamps report)))
            rec' (-> (:recording state)
                     (update :written (fnil conj #{}) [(:id sess) n])
                     (update :log (fn [log] (u/removev #(contains? stamped (:seq %)) log))))
            rec' (if (:last? report)
                   (assoc rec' :session nil :log [] :written #{} :capture-live nil)
                   (update rec' :session merge carry {:next-pass (inc (long n))}))
            state' (cond-> (assoc state :recording rec')
                     changed? (assoc-in show-path written-show))]
        {:state state'
         :label (cond took? (str "Record " (:name (get plan (first order))))
                      wrote? "Record Automation")
         :quantize (when (and took? (number? (:quantize sess)))
                     (quantize-op show' per-track (:quantize sess) [s e] (:loop? report)))
         :notice (not-empty (str/join " " (remove nil? [(when (seq dropped)
                                                          (str "Recorded nothing for " (str/join ", " (map #(role-names % (name %)) dropped))
                                                               ": its track is gone."))
                                                        (skipped-notice skipped)])))}))))

(defn- recording-session-of [state id]
  (let [s (session state)]
    (when (and s (= id (:id s))) s)))

(defn end-session
  "The :recording/session-ended handler's work: state without the session
   and its log, and with :count-in? the show's intent too while it still
   names the session's run. state itself for another session's report."
  [state {:keys [session count-in?]}]
  (let [sess (recording-session-of state session)]
    (if (nil? sess)
      state
      (cond-> (update state :recording assoc :session nil :log [] :written #{} :capture-live nil)
        (and count-in? (= (:run sess) (get-in state [:playback :active-cues (:key sess) :run])))
        (update :playback cue-timing/deactivate-cue (:key sess))))))

(def ^:private span-lag
  (* max-age-ms (/ 999.0 60000.0)))

(def ^:private span-long
  8.0)

(defn- sp-voice
  [entry start offset]
  {:entry entry :role (:role entry) :voice (:voice entry) :start (double start) :offset (double offset)
   :clip? (copyable? (:cue entry))
   :name (voice-name entry (:cue entry))})

(defn- sp-look-info
  [cell {:keys [chain vibe-name]}]
  {:name (replay/fx-name vibe-name (:name chain) cell)
   :effects (replay/look-effects (:items chain))})

(defn- sp-add
  [acc span]
  (if (> (double (:timeline/duration span)) span-long)
    (update acc :long conj span)
    (update acc :short conj span)))

(defn- sp-close-voice [acc run end]
  (if-let [{:keys [start voice] :as v} (get-in acc [:voices run])]
    (-> (cond-> acc
          (and (:clip? v) (> (double end) (double start)))
          (sp-add (model/with-offset {:type :group :role (:role v) :name (:name v)
                                      :timeline/start start :timeline/duration (- (double end) (double start))}
                                     (:offset v))))
        (update :voices dissoc run)
        (assoc-in [:ended voice] (max (double start) (double end))))
    acc))

(defn- sp-close-press [acc role end]
  (if-let [{:keys [start]} (get-in acc [:presses role])]
    (-> (sp-add acc {:type :press :role role :timeline/start start
                     :timeline/duration (max model/min-clip-length (- (double end) (double start)))})
        (update :presses dissoc role))
    acc))

(defn- sp-close-cell [acc cell end]
  (if-let [{:keys [start name effects]} (get-in acc [:fx cell])]
    (cond-> (update acc :fx dissoc cell)
      (and effects (> (double end) (double start)))
      (sp-add {:type :fx :role :fx :name name :effects effects
               :timeline/start start :timeline/duration (- (double end) (double start))}))
    acc))

(defn- sp-look-change
  [acc {:keys [beat on off]}]
  (let [acc (reduce #(sp-close-cell %1 %2 beat) acc (concat off (keys on)))]
    (reduce-kv (fn [acc cell info] (assoc-in acc [:fx cell] (assoc info :start (double beat)))) acc on)))

(defn- sp-commit-looks
  [acc limit]
  (let [pending (:pending acc)]
    (if (empty? pending)
      acc
      (let [[due later] (split-with #(<= (double (:beat %)) (double limit)) (sort-by :beat pending))]
        (if (empty? due)
          acc
          (-> (reduce sp-look-change acc due) (assoc :pending (vec later))))))))

(defn- sp-start
  [carry s offsets]
  (let [s (double s)]
    {:max s
     :voices (into {} (map (fn [[run e]] [run (sp-voice e s (get offsets run 0.0))])) (:open carry))
     :presses (update-vals (:press carry) #(assoc (select-keys % [:src :vibe]) :start s))
     :dark (when (:dark? carry) s)
     :ended {}
     :look (or (:look carry) {})
     :fx (into {} (map (fn [[cell e]] [cell (assoc (sp-look-info cell e) :start s)])) (:look carry))
     :pending []
     :short []
     :long []}))

(defn- sp-step
  [acc stamps {:keys [kind role run on? cell] :as entry} b]
  (let [b (double b)
        at-cause (cause-beat stamps entry b)
        top (if (Double/isFinite b) (max (double (:max acc)) b) (double (:max acc)))
        acc (sp-commit-looks (assoc acc :max top) (- top span-lag))
        acc (case kind
              :press (-> (sp-close-press acc role b)
                         (assoc-in [:presses role] {:start b :src (:src entry) :vibe (:vibe entry)}))
              :release (sp-close-press acc role b)
              :voice-start (if (contains? (:voices acc) run)
                             acc
                             (let [floor (get-in acc [:ended (:voice entry)])]
                               (assoc-in acc [:voices run]
                                         (sp-voice (dissoc entry :seq :t)
                                                   (if (and floor (< at-cause (double floor))) floor at-cause)
                                                   0.0))))
              :voice-end (sp-close-voice acc run b)
              :vibe-change (sp-add acc {:type :press :role :vibe :timeline/start b
                                        :timeline/duration (max model/min-clip-length (- (+ b vibe-change-length) b))})
              :blackout (if on?
                          (cond-> acc (nil? (:dark acc)) (assoc :dark b))
                          (if-let [d (:dark acc)]
                            (cond-> (assoc acc :dark nil)
                              (> b (double d)) (sp-add {:type :blackout :role :blackout :timeline/start d
                                                        :timeline/duration (- b (double d))}))
                            acc))
              :fx-on (-> acc
                         (update :pending conj {:beat at-cause :on {cell (sp-look-info cell entry)}})
                         (assoc-in [:look cell] (select-keys entry [:by :chain :vibe :vibe-name])))
              :fx-off (-> acc
                          (update :pending conj {:beat at-cause :off #{cell}})
                          (update :look dissoc cell))
              acc)]
    acc))

(defn- sp-carry
  [acc]
  {:open (update-vals (:voices acc) :entry)
   :press (update-vals (:presses acc) #(select-keys % [:src :vibe]))
   :dark? (some? (:dark acc))
   :look (:look acc)})

(defn- sp-cut
  [acc end]
  (let [end (double end)
        looked (reduce sp-look-change (assoc acc :short [] :long [] :pending []) (sort-by :beat (:pending acc)))
        cut (as-> (assoc looked :short [] :long []) a
              (reduce #(sp-close-voice %1 %2 end) a (keys (:voices a)))
              (reduce #(sp-close-press %1 %2 end) a (keys (:presses a)))
              (if-let [d (:dark a)]
                (cond-> a (> end (double d)) (sp-add {:type :blackout :role :blackout :timeline/start d
                                                      :timeline/duration (- end (double d))}))
                a)
              (reduce #(sp-close-cell %1 %2 end) a (keys (:fx a))))]
    (-> (into (:short looked) (:long looked))
        (into (map #(assoc % :open? true)) (:short cut))
        (into (map #(assoc % :open? true)) (:long cut)))))

(defn- sp-first-ending-after
  ^long [spans ^double x]
  (loop [lo 0 hi (count spans)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (takes/end-of (nth spans mid)) x) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn pass-view-spans
  "The spans of a pass's :acc in [b0 b1] beats, open ones cut at end, as the
   pass's write makes them (pass-takes), faders aside; costs what is in view."
  [acc b0 b1 end]
  (let [b0 (double b0) b1 (double b1)
        margin (* 2.0 span-lag)
        in? (fn [span] (and (< (double (:timeline/start span)) b1) (> (takes/end-of span) b0)))
        short (:short acc)
        long (:long acc)
        n (count short)
        stop (+ b1 span-long margin)
        out (loop [i (sp-first-ending-after short (- b0 margin)) out (transient [])]
              (if (< i n)
                (let [span (nth short i)]
                  (if (> (takes/end-of span) stop)
                    out
                    (recur (inc i) (cond-> out (in? span) (conj! span)))))
                out))
        out (loop [i (sp-first-ending-after long (- b0 margin)) out out]
              (if (< i (count long))
                (let [span (nth long i)]
                  (recur (inc i) (cond-> out (in? span) (conj! span))))
                out))]
    (persistent! (reduce (fn [out span] (cond-> out (in? span) (conj! span))) out (sp-cut acc end)))))

(defn- sp-log-after
  ^long [log ^long sq]
  (loop [lo 0 hi (count log)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (long (:seq (nth log mid))) sq) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn- sp-fold
  [carry {:keys [start stamps offsets]} log limit]
  (let [es (filterv #(and (<= (long (:seq %)) (long limit)) (contains? stamps (:seq %))) log)
        acc (sp-start (reduce apply-pre carry (filter #(nil? (get stamps (:seq %))) es)) start offsets)]
    {:carry carry :start (double start) :offsets offsets :upto (long limit)
     :acc (reduce (fn [acc e] (if-let [b (get stamps (:seq e))] (sp-step acc stamps e b) acc)) acc es)}))

(defn- sp-advance
  [{:keys [upto] :as c} stamps log limit]
  (if (>= (long upto) (long limit))
    c
    (loop [i (sp-log-after log upto) acc (:acc c)]
      (let [e (when (< i (count log)) (nth log i))]
        (cond
          (or (nil? e) (> (long (:seq e)) (long limit))) (assoc c :acc acc :upto (long limit))
          (not (contains? stamps (:seq e))) (recur (inc i) acc)
          (nil? (get stamps (:seq e))) nil
          :else (recur (inc i) (sp-step acc stamps e (get stamps (:seq e)))))))))

(defn draw-passes
  "[cache' passes] the editor draws while recording: each unwritten pass of
   rec {:pass :start :end :open? :acc}, the open one ending at playhead,
   folded from cache only by the entries stamped since."
  [cache {:keys [session log written]} rec playhead]
  (let [sid (:id session)]
    (if (nil? sid)
      [nil []]
      (let [cache (when (= sid (:session cache)) cache)
            rec (when (= sid (:session rec)) rec)
            next-pass (long (:next-pass session 1))
            unwritten? (fn [n] (and (number? n) (>= (long n) next-pass) (not (contains? written [sid n]))))
            listed (as-> (sorted-map) m
                     (reduce-kv (fn [m n {[s e] :span :as r}]
                                  (cond-> m (unwritten? n) (assoc n {:start (double s) :end e :stamps (:stamps r) :offsets (:offsets r)})))
                                m (:reports rec))
                     (reduce-kv (fn [m n p]
                                  (let [open? (= n (:current rec))]
                                    (cond-> m (unwritten? n) (assoc n {:start (double (:start p)) :end (when-not open? (:end p)) :open? open?
                                                                       :stamps (:stamps p) :offsets (:offsets p)}))))
                                m (:passes rec))
                     (reduce-kv (fn [m n c]
                                  (cond-> m (and (unwritten? n) (not (contains? m n))) (assoc n (assoc (:info c) :open? false :end (:end c)))))
                                m (:passes cache)))
            limit (min (long (or (:stamped-to rec) (:limit cache) 0)) (long (or (:seq (peek log)) 0)))]
        (loop [[[n info] & more] (seq listed) prev nil folds {} out []]
          (if (nil? n)
            [{:session sid :limit limit :passes folds} out]
            (let [carry (if (and prev (= (dec (long n)) (:pass prev)) (> (long n) next-pass))
                          (sp-carry (:acc prev))
                          (carry-of session))
                  c (get-in cache [:passes n])
                  c (or (when (and c (= carry (:carry c)) (zero? (Double/compare (double (:start info)) (double (:start c))))
                                   (identical? (:offsets info) (:offsets c)))
                          (sp-advance c (:stamps info) log limit))
                        (sp-fold carry info log limit))
                  acc (:acc c)
                  end (cond
                        (:open? info) (max (double (or playhead (:start info))) (double (:max acc)))
                        (number? (:end info)) (double (:end info))
                        :else (double (:max acc)))
                  p {:pass n :start (:start info) :end end :open? (boolean (:open? info)) :acc acc}]
              (recur more p (assoc folds n (assoc c :info (dissoc info :open?) :end end)) (conj out p)))))))))

(defn- first-sample-at
  ^long [samples ^double b]
  (loop [lo 0 hi (count samples)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (double (nth (nth samples mid) 0)) b) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(def ^:private curve-epsilon
  0.004)

(defn- samples-in-view
  [samples b0 b1 zoom]
  (let [b0 (double b0) b1 (double b1) zoom (double zoom)]
    (if-not (and (Double/isFinite b0) (Double/isFinite b1) (pos? zoom))
      (filterv curves/finite-point? samples)
      (let [to (min (count samples) (inc (first-sample-at samples b1)))]
        (loop [i (max 0 (dec (first-sample-at samples b0))) col 0 c0 -1 lo -1 lov 0.0 hi -1 hiv 0.0 c1 -1
               out (transient [])]
          (let [end? (>= i to)
                sample (when-not end? (nth samples i))
                ok? (boolean (and sample (curves/finite-point? sample)))
                b (if ok? (double (nth sample 0)) 0.0)
                v (if ok? (double (nth sample 1)) 0.0)
                inside? (and ok? (>= b b0) (< b b1))
                c (if inside? (long (Math/floor (* (- b b0) zoom))) -1)
                joins? (and inside? (>= c0 0) (== c col))
                out (if (and (>= c0 0) (not joins?) (or end? ok?))
                      (let [x (min lo hi) z (max lo hi)]
                        (cond-> out
                          (> x c0) (conj! (nth samples x))
                          (> z x) (conj! (nth samples z))
                          (> c1 z) (conj! (nth samples c1))))
                      out)]
            (cond
              end? (persistent! out)
              (not ok?) (recur (inc i) col c0 lo lov hi hiv c1 out)
              (not inside?) (recur (inc i) 0 -1 -1 0.0 -1 0.0 -1 (conj! out sample))
              joins? (recur (inc i) col c0 (if (< v lov) i lo) (min v lov) (if (> v hiv) i hi) (max v hiv) i out)
              :else (recur (inc i) c i i v i v i (conj! out sample)))))))))

(defn fader-spans
  "The :automation items a pass's fader samples will make (automation-items),
   thinned as the write thins them, of the samples about [b0 b1] at zoom:
   what the overlay draws. end is the pass's end or the playhead."
  [samples routes s end b0 b1 zoom]
  (let [s (double s)
        len (- (double end) s)]
    (if-not (and (seq samples) (some #(contains? routes %) (keys fader-slots)))
      []
      (into []
            (keep (fn [slot]
                    (let [role (slot-roles slot)
                          raw (get samples slot)]
                      (when (and (contains? routes role) (pos? len)
                                 (replay/moved? (filter curves/finite-point? raw)))
                        {:type :automation :role role :slot slot :name (automation/fader-slots slot)
                         :timeline/start s :timeline/duration len
                         :points (replay/curve-points (replay/thin (samples-in-view raw b0 b1 zoom) curve-epsilon) s len)}))))
            (sort (keys automation/fader-slots))))))

(defn pass-spans
  "Every span of report's pass, cut at its end, faders' curves among them:
   the items its write lays, in pass-view-spans' shape."
  [sess log report]
  (let [[s e] (:span report)
        {:keys [acc]} (sp-fold (carry-of sess) {:start s :stamps (:stamps report) :offsets (:offsets report)}
                               log Long/MAX_VALUE)]
    (into (pass-view-spans acc ##-Inf ##Inf e)
          (fader-spans (:samples report) (:routes sess) s e ##-Inf ##Inf 1.0))))

(def ^:private phrase-gap-beats
  8.0)

(defn- capture-refusal
  [state show rts]
  (let [bpm (ex/bpm state)
        off (off-tempo state show)]
    (cond
      (session state) "Stop recording first: Capture keeps what you played without Record."
      (nil? show) "Open a show in the timeline editor to capture."
      (empty? rts) "Arm a track to capture into (Record ▸ Add performance tracks)."
      (playback/chases? show)
      "This show follows the CDJs or timecode, so Capture can't place what you played: record it instead."
      off
      (format "This show's tempo is locked at %.1f BPM and the BPM is %.1f. Match them to capture." off bpm)
      (stage-effect-on? show) "This show moves its pictures with a zone pattern or a Reroute, so it can't be captured into.")))

(defn- press-intervals
  [es stamps now-beat]
  (loop [[e & more] es held {} out []]
    (if (nil? e)
      (into out (map (fn [[_ [b sq]]] [b now-beat sq])) held)
      (let [b (double (get stamps (:seq e)))
            close #(if-let [[hb hs] (get held (:role e))] (conj out [hb b hs]) out)]
        (case (:kind e)
          :press (recur more (assoc held (:role e) [b (:seq e)]) (close))
          :release (recur more (dissoc held (:role e)) (close))
          :vibe-change (recur more held (if (#{:pad :input :select} (:src e)) (conj out [b b (:seq e)]) out))
          :blackout (recur more held (conj out [b b (:seq e)]))
          (recur more held out))))))

(defn- phrase-start
  [intervals]
  (when (seq intervals)
    (let [[i0 & more] (sort-by first intervals)]
      (first (reduce (fn [[cs ce] [s e]]
                       (if (< (- (double s) (double ce)) phrase-gap-beats)
                         [cs (max (double ce) (double e))]
                         [s e]))
                     [(first i0) (second i0)]
                     more)))))

(defn- capture-mark
  [state]
  (or (some (fn [{:keys [id show-id seq]}]
              (let [show (shows/show-at state show-id)]
                (when (some #(= id (get-in % [:recorded :session])) (mapcat :takes (leaf-tracks (:tracks show))))
                  seq)))
            (rseq (vec (get-in state [:recording :captures]))))
      0))

(def ^:private kept-captures 32)

(defn capture-plan
  "{:state :label :quantize :notice} of Capture for show-id at clock, or
   {:refusal text}: the always-on log's last phrase written on the armed
   tracks as a take \"Capture\", at the show's beats or the cursor's bar."
  [state show-id {:keys [stamps stamped-to tick-beats runs]} {:keys [t id]}]
  (let [show (shows/show-at state show-id)
        rts (when show (routes show (armed state show-id)))]
    (if-let [why (capture-refusal state show rts)]
      {:refusal why}
      (let [tick-beats (double tick-beats)
            log (get-in state [:recording :log])
            stamps (if (number? stamped-to)
                     (into (or stamps {})
                           (comp (filter #(> (long (:seq %)) (long stamped-to))) (map (fn [e] [(:seq e) tick-beats])))
                           log)
                     (or stamps {}))
            cut (- (double t) (double capture-window-ms))
            es (filterv #(contains? stamps (:seq %)) log)
            in-window? #(or (not (number? (:t %))) (>= (double (:t %)) cut))
            captured-to (capture-mark state)
            g-now (reduce max tick-beats (map #(double (get stamps (:seq %))) es))
            gs (phrase-start (filter #(> (long (nth % 2)) captured-to) (press-intervals (filterv in-window? es) stamps g-now)))]
        (if (nil? gs)
          {:refusal "Nothing to capture yet: play the pads, then Capture."}
          (let [k (shows/play-key show-id)
                intent (get-in state [:playback :active-cues k])
                run (get runs (:run intent))
                playing? (and run (not (:paused? intent)) (true? (get-in state [:playback :playing?])))
                g-bar (bar-floor gs)
                off (if playing?
                      (- (double (:accumulated-beats run 0.0)) tick-beats)
                      (- (bar-floor (cursor-beat state show-id)) g-bar))
                lp (model/loop-of show)
                jumped? (and playing? (some #(and (= :jump (:kind %)) (= k (:key %))
                                                  (>= (double (get stamps (:seq %))) (double gs)))
                                            es))
                wrapped? (and playing? lp (< (+ (double gs) off) (double (first lp))))
                s (max 0.0 (+ g-bar off))
                g-s (- s off)
                e (max (+ s model/min-clip-length) (+ g-now off))
                show-beats (into {} (map (fn [x] (let [b (+ (double (get stamps (:seq x))) off)]
                                                   [(:seq x) (when (and (>= b s) (in-window? x)) b)])))
                                 es)
                starts (into {} (keep #(when (= :voice-start (:kind %)) [(:run %) %])) es)
                logged (into #{} (keep #(when (= :voice-start (:kind %)) (:run %))) log)
                open (into {} (remove (fn [[r _]] (contains? logged r))) (live-voices state))
                first-dark (u/seek #(= :blackout (:kind %)) es)
                offsets (into {} (map (fn [r]
                                        [r (if-let [rt-run (get runs r)]
                                             (- (+ (double (:accumulated-beats rt-run 0.0)) (double (:phase-offset rt-run 0.0)))
                                                (- tick-beats g-s))
                                             (if-let [v (get starts r)]
                                               (- g-s (double (get stamps (:cause v) (get stamps (:seq v)))))
                                               0.0))]))
                              (concat (keys open) (keys starts)))
                cap-id (or id (random-uuid))
                {:keys [by-role skipped]} (pass-takes {:open open :open-press {}
                                                       :dark? (if first-dark
                                                                (not (:on? first-dark))
                                                                (true? (get-in state [:vibe-runtime :blackout?])))}
                                                      es
                                                      {:session cap-id :pass 1 :span [s e] :stamps show-beats :offsets offsets})
                settings (merge default-settings (get-in state [:recording :settings]))
                mode (if (:overdub? settings) :overdub :replace)
                {show' :show :keys [order per-track]}
                (lay-takes show rts by-role [s e]
                           {:mode mode :quiet (some-> (pass-quiet {:routes rts :mode mode})
                                                      (assoc :fx? false :slots #{}))
                            :recorded {:session cap-id :pass 1}
                            :plan-of (fn [_ order] (into {} (map (fn [tr] [tr {:id (random-uuid) :name "Capture"}])) order))})
                grid (get-in state [:ui :timeline-prefs :quantize :record])]
            (cond
              jumped? {:refusal "The show jumped since you played this: stop it and Capture, or Record."}
              wrapped? {:refusal "Capture with the loop off, or Record: what you played crosses the loop's wrap."}
              (empty? order) {:refusal "Nothing you played goes to the armed tracks."}
              :else
              {:state (-> state
                          (assoc-in (shows/show-path show-id) show')
                          (update-in [:recording :captures]
                                     (fn [cs] (vec (take-last kept-captures
                                                              (conj (vec cs)
                                                                    {:id cap-id :show-id show-id
                                                                     :seq (reduce max captured-to
                                                                                  (keep (fn [[sq b]] (when (and b (< (double b) e)) sq))
                                                                                        show-beats))}))))))
               :label "Capture"
               :quantize (when (number? grid) (quantize-op show' per-track grid [s e] false))
               :notice (skipped-notice skipped)})))))))
