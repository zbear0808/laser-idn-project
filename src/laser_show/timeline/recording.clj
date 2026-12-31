(ns laser-show.timeline.recording
  "Recording the vibe pads into a show, pure: the session. start-plan and
   stop-session start and stop one; the show clock's clock-step stamps the
   log's entries with the show's beat, finds where passes close
   (boundary-kind) and reports each. timeline.recording-capture writes the
   log, timeline.recording-takes turns a pass into takes and draws it."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.routing.pad-timing :as pad-timing]
            [laser-show.routing.targets :as targets]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.param-recording :as param-recording]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def roles
  "The roles a track records, in Records ▸'s order: the five keys, the look
   (:fx) and the two faders (:fader-1, :fader-2)."
  [:hit :accent :flash :vibe :blackout :fx :fader-1 :fader-2])

(def role-names
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT" :fx "Look"
   :fader-1 "Fader 1" :fader-2 "Fader 2"})

(def fader-slots
  "The fader roles and the slot each samples."
  {:fader-1 :slider-1 :fader-2 :slider-2})

(def default-settings
  "[:recording :settings]: count-in bars (0, 1, 2 or 4), Overdub, Punch,
   and Automation Arm (a pass records the show's parameter moves
   too, timeline.param-recording)."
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

(def ^:const max-age-ms
  "How long, in ms, an entry may be dated back: a closed pass waits this
   long for entries stamped into it before it is reported."
  250.0)

(def pulse-roles
  "The keys a press records: HIT, ACCENT and FLASH."
  [:hit :accent :flash])

(def ^:private ^:const tempo-tolerance 0.05)

(def ^:private ^:const chase-jump-beats
  0.05)

(def ^:private ^:const anchor-tolerance 1e-6)

(defn session
  "The recording session of state, or nil."
  [state]
  (get-in state [:recording :session]))

(defn leaf-tracks
  "The leaf tracks of tracks, groups opened, in order."
  [tracks]
  (filterv model/leaf-track?
           (rest (tree-seq #(model/track-group? %) #(:items % []) {:type :group :items tracks}))))

(defn armed
  "The armed track ids of show-id in state."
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

(defn pass-quiet
  "The :pass the render gives a recorded show while session {:routes
   :mode} records it: the tracks, look, faders, bed and blackout it quiets;
   nil with none."
  [{:keys [routes mode]}]
  (let [q {:tracks (if (= :overdub mode) #{} (routed-tracks routes))
           :fx? (contains? routes :fx)
           :slots (into #{} (keep (fn [[role slot]] (when (contains? routes role) slot))) fader-slots)
           :bed? (contains? routes :vibe)
           :blackout? (contains? routes :blackout)}]
    (when (or (seq (:tracks q)) (:fx? q) (seq (:slots q)) (:bed? q) (:blackout? q))
      q)))

(defn vibe-name
  "The name of vibe id in state's library."
  [state id]
  (get-in state [:config :vibes :library id :name]))

(defn cursor-beat
  "The timeline editor's cursor beat for show-id."
  ^double [state show-id]
  (double (:cursor-beat (editor-defaults/view (get-in state [:ui :timeline-editor show-id])))))

(defn voice-entry
  "What a voice-start entry says of voice v's {:cell :run :mode} in state:
   the cue as it is now (a reference) and its slot, its resolved target
   (never nil) and the vibe it played for."
  [state v {:keys [cell run mode]}]
  (let [cue (grid/chain state cell)
        current (get-in state [:vibe-runtime :current])]
    (cond-> {:kind :voice-start :voice v :role (if (= :bed v) :vibe v) :cell cell :slot (grid/slot-of state cell) :run run
             :vibe current :vibe-name (vibe-name state current)
             :allow-audience? (boolean (get-in state [:config :vibes :library current :allow-audience?]))
             :cue cue
             :target (:target (targets/cue-fallback (:target cue)
                                                    (get-in state [:grid :column-targets (grid/column state cell)])
                                                    (get-in state [:config :default-target])))}
      mode (assoc :mode mode))))

(defn live-voices
  "{run voice-start entry} of the vibe voices state plays now."
  [state]
  (into {}
        (keep (fn [[v {:keys [cell run] :as voice}]]
                (when (and (some? run) (some? cell) (= run (get-in state [:playback :active-cues cell :run])))
                  [run (voice-entry state v voice)])))
        (get-in state [:vibe-runtime :voices])))

(defn look-set
  "{cell :flash|:set} of the look cells the vibes have on in state."
  [state]
  (let [vr (:vibe-runtime state)
        on? #(true? (:active? (grid/chain state %)))]
    (merge (into {} (comp (filter on?) (map #(vector % :flash))) (get-in vr [:voices :flash :fx-on]))
           (into {} (comp (filter on?) (map #(vector % :set))) (:fx-on vr)))))

(defn- look-entries
  [state]
  (let [current (get-in state [:vibe-runtime :current])]
    (into {}
          (map (fn [[cell by]]
                 [cell {:by by :chain (grid/chain state cell) :label (grid/label state cell)
                        :vibe current :vibe-name (vibe-name state current)}]))
          (look-set state))))

(defn bar-floor
  "The bar line at or before beat x."
  ^double [x] (* cue-timing/beats-per-bar (Math/floor (/ (double x) cue-timing/beats-per-bar))))

(defn stage-effect-on?
  "Does show move its pictures with target steps or an enabled Reroute?
   A recorded clip has one fixed target (target steps Q8)."
  [show]
  (boolean (or (some? (targets/cue-steps show)) (some chains/item-enabled? (:reroutes show)))))

(defn off-tempo
  "The tempo show is locked at when the BPM is off it, else nil."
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
      (stage-effect-on? show) "This show moves its pictures with steps or a Reroute, so it can't be recorded into."
      :else (when-not show-id "Open a show in the timeline editor to record."))))

(defn- count-in-beat
  [g bpm running? n]
  (when (and running? (number? g))
    (let [line (or (pad-timing/switch-at {:beats g :bpm bpm :bar? true :clock? true})
                   (bar-floor g))]
      (+ (double line) (* cue-timing/beats-per-bar (double n))))))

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
  "{:state} with a recording session made for show-id at clock, its intent written, or {:refusal text}; opts
   {:input-time :t :session-id :run :quantize :master-cell}. A start or resume is Play by hand
   (playback/take-hand). Record never lights the output."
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
            cursor (if (and loop-on? (or (< raw-cursor (double (first brace))) (>= raw-cursor (double (second brace)))))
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
                     :start (cond-> {:t t :mode mode}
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
            state (if (#{:stopped :paused} mode) (playback/take-hand state show-id) state)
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

(defn entry-ms
  "The clock ms of an entry logged at wall time t, o the wall clock less
   the clock, no later than now-ms nor older than max-age-ms; now-ms
   without a wall time."
  ^double [t o now-ms]
  (let [now (double now-ms)]
    (if (and (number? t) (number? o))
      (min now (max (- (double t) (double o)) (- now max-age-ms)))
      now)))

(defn stamp
  "{:beat :pass} of an entry at wall time t in rec, o the wall clock less the
   clock's now-ms; beat nil outside every pass, always under a closed one's end.
   No entry goes before one logged ahead of it (:pass-floor)."
  [rec t o now-ms]
  (let [m (entry-ms t o now-ms)
        floor (long (:pass-floor rec 0))
        open (get-in rec [:passes (:current rec)])
        closing (filter #(and (:closing? (val %)) (>= (long (key %)) floor)
                              (<= (double (:start-ms (val %))) m) (< m (double (:end-ms (val %)))))
                        (:passes rec))]
    (cond
      (seq closing) (let [[n p] (first closing)]
                      {:beat (max (double (:start p)) (min (Math/nextDown (double (:end p))) (anchor-beat p m))) :pass n})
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
                             :samples {} :stamps (:nil-stamps rec)})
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
        (if (and lp (>= (double (:pos last)) (double (first lp))) (< (double (:pos last)) (double (second lp))))
          (let [[s e] lp
                m (+ (double (:ms last)) (/ (- (double e) (double (:pos last))) (double r)))]
            {:kind :wrap :close [e m :wrap] :open {:start s :start-ms m :at-loop-start? true}})
          {:kind :jump :close [(:pos last) now :jump] :open (jump-open sess show pos r now)}))

      (and (:chased? sess)
           (> (Math/abs (- (double pos) (anchor-beat open now))) chase-jump-beats)
           (> (Math/abs (- (double pos) (+ (double (:pos last)) (* (- (double now) (double (:ms last))) (double r))))) chase-jump-beats))
      {:kind :chase-jump :close [(:pos last) (:ms last) :jump] :open {:start pos :start-ms now}}

      (and (:punch sess) (nil? (model/loop-of show)) (>= (double pos) (double (second (:punch sess)))))
      (let [e (double (second (:punch sess)))
            m (+ (double (:ms last now)) (/ (- e (double (:pos last pos))) (double r)))]
        {:kind :punch-out :close [e (min (double now) m) :punch-out]})

      :else nil)))

(defn- first-open
  [rec sess obs show r now wall-ms]
  (let [pos (double (:pos obs))
        punch-in (-> sess :start :punch-in)
        first? (empty? (:closed-ms rec))
        open (cond
               (:punch sess) (punch-open sess show pos r now true)

               (and first? (number? punch-in) (> (- pos (double punch-in)) (* (double r) 100.0)))
               {:start pos :start-ms now}

               (and first? (number? punch-in))
               (when (>= (+ pos 1e-9) (double punch-in))
                 (let [lp (model/loop-of show)]
                   {:start punch-in :start-ms (- (double now) (/ (- pos (double punch-in)) (double r)))
                    :at-loop-start? (boolean (and lp (== (double punch-in) (double (first lp)))))}))

               (and first? (not (:chased? sess)))
               (let [m (entry-ms (-> sess :start :t) (wall-offset wall-ms now) now)]
                 {:start (max 0.0 (- pos (* (- (double now) m) (double r)))) :start-ms m})

               :else {:start pos :start-ms now})]
    (when open {:kind :open :open open})))

(defn boundary-kind
  "The boundary the tick at now-ms makes in rec's passes, r the show's beats
   per ms: nil, or {:kind :close [end end-ms ended] :open {:start :start-ms
   :at-loop-start?} :stopped?}, the pass it closes and the one it opens."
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

(defn new-entries
  "The entries of log after seq stamped-to, in order."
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
    (if (and (= :slider-1 slot) (not (true? (:active? (grid/chain state (:master-cell sess))))))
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
    (str "-" (quot (dec beats) cue-timing/beats-per-bar) "." (inc (long (mod (dec beats) cue-timing/beats-per-bar))))))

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
