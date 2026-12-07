(ns laser-show.timeline.recording
  "Recording the vibe pads into a show (performance recording PR-R,
   plans/2026-12-02-performance-recording/02-record.md and
   02a-capture-path.md): the capture path, pure, for both threads.

   The event side writes what happened and when. capture compares an
   event's state before and after while a session records, and appends
   log entries to [:recording :log], each stamped with wall-clock time:
   presses and releases, voices starting and ending, vibe changes, BLACKOUT
   on and off, and (while a route takes :fx) the look's cells. It also ends
   the session when its show stops, goes, or the transport's Stop comes.

   The show clock turns times into beats. clock-step, once a tick after
   show time has stepped, finds where passes close and open (a loop's wrap,
   a seek, a deck's jump; BLACKOUT's restart while recording resets
   nothing, so it is none), then stamps the new entries with the show's
   beat at their time, then reports each closed pass as one
   :recording/pass-ended, made once and resent as the same object until
   app state has written it.

   The pass handler turns the log and the report into takes (pass-takes,
   write-pass), one document change per pass: a voice clip for each cue a
   press played (a deep copy of the cue at its resolved target), a press
   item for each press and vibe change, a :blackout item for the dark, an
   FX item for each effect cell of the look (timeline.replay/fx-items), on
   the tracks whose input takes their role (docs/RECORDED_SHOWS.md).

   While a pass records, the editor draws those items as they grow: the
   log's from a fold that gives what pass-takes gives (draw-passes,
   pass-view-spans), kept from tick to tick and fed only the entries the
   clock stamped since, and the faders' curves from the pass's samples
   (fader-spans), so a tick costs what is new and what is in view.
   recording-spans-test checks the two against pass-takes."
  (:require [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))


;; Words

(def roles
  "The roles a track records, in the order Records ▸ lists them: R1's five,
   the look (:fx, PR-P P1) and the two faders (:fader-1 and :fader-2, P2;
   the clock samples them, fader-slots). Records ▸ alone reads it: Add
   performance tracks makes its own five, and the presses are pulse-roles."
  [:hit :accent :flash :vibe :blackout :fx :fader-1 :fader-2])

(def role-names
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT" :fx "Look"
   :fader-1 "Fader 1" :fader-2 "Fader 2"})

(def fader-slots
  "The fader roles (P2) and the slot each samples."
  {:fader-1 :slider-1 :fader-2 :slider-2})

(def ^:private slot-roles (into {} (map (fn [[r s]] [s r])) fader-slots))

(def default-settings
  "[:recording :settings]: count-in bars (0, 1, 2 or 4), Overdub, Punch."
  {:count-in 1 :overdub? false :punch? false})

(def count-in-choices [0 1 2 4])

(defn counting-in?
  "Does the recording session session-id count in, by the show clock's
   tick (snapshot, show-time's): while the tick's :recording names the
   session, while that says :count-in; before a tick names it (Record was
   just pressed, or no clock runs), while the session waits for its
   count-in's beat count-in-at (its [:start :at-global-beat]). App state
   alone can't say: the session keeps that beat after its count-in. The
   ●, the Perform tab's ● REC and the editor's readout all read it."
  [snapshot session-id count-in-at]
  (let [rec (:recording snapshot)]
    (if (and (some? session-id) (= session-id (:session rec)))
      (= :count-in (:state rec))
      (some? count-in-at))))

(def ^:private max-age-ms
  "How far back an entry is dated at most (02a §3, as zone-maps/press-beats)."
  250.0)

(def ^:private vibe-change-length 0.0625)

(def ^:private pulse-roles [:hit :accent :flash])

(def ^:private tempo-tolerance 0.05)

(def ^:private chase-jump-beats
  "A chased show more than this from where its anchor puts it jumped."
  0.05)

(def ^:private anchor-tolerance 1e-6)

(defn session
  "The recording session of state, or nil."
  [state]
  (get-in state [:recording :session]))

(defn recording?
  "Does a session record in state: there is one, and it isn't stopping?"
  [state]
  (let [s (session state)]
    (boolean (and s (nil? (:stop s))))))


;; The routes: which tracks record which role

(defn- leaf-tracks
  "Every leaf track of tracks, top to bottom."
  [tracks]
  (filterv model/leaf-track?
           (rest (tree-seq #(model/track-group? %) #(:items % []) {:type :group :items tracks}))))

(defn armed
  "The armed track ids of show-id in state ([:recording :armed])."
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
  "What a session's pass quiets in its show while it is open (02 §11): in
   replace mode the main lanes of the tracks it records; in either mode the
   show's own layers of what it records: bed clips (a route takes :vibe),
   :blackout items (:blackout), FX items (:fx) and a slot's curve (a
   fader). nil when it quiets nothing."
  [{:keys [routes mode]}]
  (let [q {:tracks (if (= :overdub mode) #{} (routed-tracks routes))
           :fx? (contains? routes :fx)
           :slots (into #{} (keep (fn [[role slot]] (when (contains? routes role) slot))) fader-slots)
           :bed? (contains? routes :vibe)
           :blackout? (contains? routes :blackout)}]
    (when (or (seq (:tracks q)) (:fx? q) (seq (:slots q)) (:bed? q) (:blackout? q))
      q)))


;; The event side: the log

(defn- vibe-name [state id]
  (get-in state [:config :vibes :library id :name]))

(defn- cue-name [cue [col row]]
  (or (not-empty (:name cue)) (str "Cue " (inc (long col)) "." (inc (long row)))))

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

(defn live-voices
  "{run entry} of the voices playing in state (their cue still plays their
   run), as voice-start entries without a seq."
  [state]
  (into {}
        (keep (fn [[v {:keys [cell run] :as voice}]]
                (when (and (some? run) (some? cell) (= run (get-in state [:playback :active-cues cell :run])))
                  [run (voice-entry state v voice)])))
        (get-in state [:vibe-runtime :voices])))

(defn look-set
  "{cell :set|:flash}: the effect cells the vibe engine switched on that
   are on (P1's look)."
  [state]
  (let [vr (:vibe-runtime state)
        on? #(true? (get-in state [:chains :effect-chains % :active?]))]
    (merge (into {} (comp (filter on?) (map #(vector % :flash))) (get-in vr [:voices :flash :fx-on]))
           (into {} (comp (filter on?) (map #(vector % :set))) (:fx-on vr)))))

(defn look-entries
  "{cell {:by :chain :vibe :vibe-name}}: the look in state as a pass
   carries it open (look-set, each cell's chain as it is now)."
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

(defn capture-entries
  "The log entries of one event, without :seq and :t, in the order they
   are numbered: presses, the vibe change, releases, BLACKOUT, voice ends,
   voice starts, look cells off and on (02a §2). live is the session's
   {run cell}; look? whether a route takes :fx."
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
                   (and dark-before (not dark-after)) [{:kind :blackout :on? false}]
                   (and dark-before dark-after (not (true? (:playing? pb))) (true? (:playing? pa)))
                   [{:kind :blackout :on? false}])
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
    (vec (concat presses change releases blackout ends starts offs ons))))

(defn- stop-why
  "Why the session ends at this event, or nil (02a §2's last rows)."
  [before after event {:keys [show-id key run chased?]}]
  (let [show (get-in after (shows/show-path show-id))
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
  "The always-on log is cut back to the window only once its oldest entry
   is this much older, so the cut runs once in a while, not per event."
  10000)

(defn- number-entries
  "entries numbered from seq0 at time t, each voice start and look cell
   given its cause: the event's press or vibe change, else its release,
   else its BLACKOUT entry, else itself (02a §2)."
  [entries seq0 t]
  (let [numbered (into [] (map-indexed (fn [i e] (assoc e :seq (+ (long seq0) (long i)) :t t))) entries)
        cause (or (some #(when (#{:press :vibe-change} (:kind %)) (:seq %)) numbered)
                  (some #(when (= :release (:kind %)) (:seq %)) numbered)
                  (some #(when (= :blackout (:kind %)) (:seq %)) numbered))]
    (mapv #(if (#{:voice-start :fx-on :fx-off} (:kind %)) (assoc % :cause (or cause (:seq %))) %)
          numbered)))

(defn- live-after
  "live ({run cell}) with numbered's voice starts and ends applied."
  [live numbered]
  (reduce (fn [m e]
            (case (:kind e)
              :voice-start (assoc m (:run e) (:cell e))
              :voice-end (dissoc m (:run e))
              m))
          live
          numbered))

(defn- live-cells
  "{run cell} of the voices playing in state."
  [state]
  (update-vals (live-voices state) :cell))

(defn- trim-to-window
  "log without the entries older than the capture window before t, once
   its oldest is capture-slack-ms past it."
  [log t]
  (let [cut (- (double t) (double capture-window-ms))
        oldest (:t (first log))]
    (if (and (number? oldest) (< (double oldest) (- cut (double capture-slack-ms))))
      (into [] (drop-while #(and (number? (:t %)) (< (double (:t %)) cut))) log)
      log)))

(defn- jump-entries
  "{:kind :jump :key k} for each show whose intent got a new seek or a new
   run in this event: its beats jumped, so Capture can't line up what was
   played before it with where the show is now."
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
  "after with what the event did logged while no session exists (R2's
   always-on log, 02a §6): the same entries as a pass's but the look's,
   plus a :jump for a show that seeked or restarted, the open voices kept at [:recording :capture-live], and the log cut
   back to the capture window. after itself when the event changed neither
   the playback nor the vibe engine, or logged nothing."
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
  "after, the state an event left, with what it did logged (02a §2): its
   entries appended to [:recording :log] with the next seqs and time t
   (the input's, else the event's). While a session records, the session's
   :live voices are kept, and its :stop set when the event ended it. With
   no session before or after the event, the always-on log for Capture
   (capture-always). after itself when the event changed nothing captured,
   or a session starts, stops or is being written."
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


;; Record starts (02 §7.1)

(defn- bar-floor ^double [x] (* 4.0 (Math/floor (/ (double x) 4.0))))

(defn- zone-pattern-on? [show]
  (boolean (some chains/item-enabled? (:zone-patterns show))))

(defn- refusal
  "Why Record can't record show, or nil."
  [state show show-id rts]
  (let [bpm (double (or (get-in state [:timing :bpm]) 120.0))
        locked (:timeline/tempo-bpm show)]
    (cond
      (some-> (session state) :stop) "Finishing the last take."
      (nil? show) "Open a show in the timeline editor to record."
      (empty? rts) "Arm a track to record (Record ▸ Add performance tracks)."
      (and (not (playback/chases? show)) (number? locked)
           (> (Math/abs (- bpm (double locked))) tempo-tolerance))
      (format "This show's tempo is locked at %.1f BPM and the BPM is %.1f. Match them to record." (double locked) bpm)
      (zone-pattern-on? show) "This show moves its pictures with a zone pattern, so it can't be recorded into."
      :else (when-not show-id "Open a show in the timeline editor to record."))))

(defn count-in-beat
  "G, the global beat a stopped show starts on (02 §7.1): the next bar
   line of the beat squares after g (the press's beats, backed off to its
   input's time), or that bar line itself when the press came just after
   it, then 4 × n bars; nil without a running clock (at once)."
  [g bpm running? n]
  (when (and running? (number? g))
    (let [line (or (when (and (number? bpm) (pos? (double bpm)))
                     (let [t (/ (double g) 4.0)
                           window (/ (* 0.05 (double bpm)) 60.0 4.0)
                           fraction (- t (Math/floor t))]
                       (when (> fraction window) (* 4.0 (Math/ceil t)))))
                   (bar-floor g))]
      (+ (double line) (* 4.0 (double (or n 0)))))))

(defn- zone-maps-press-beats
  "The global beats a press counts from: clock's, backed off to its
   input's time, at most 250 ms (routing.zone-maps/press-beats's rule)."
  [{:keys [beats now-ms]} input-time bpm]
  (when (number? beats)
    (if (and (number? input-time) (number? now-ms))
      (let [age (max 0.0 (min max-age-ms (- (double now-ms) (double input-time))))]
        (- (double beats) (/ (* (double bpm) age) 60000.0)))
      (double beats))))

(defn- loop-brace
  "The loop's brace of show, [start end], read whether the loop is on or
   off: its :start and :duration finite numbers, the duration positive
   (AGENTS.md, Bad values); nil without one."
  [show]
  (let [{:keys [start duration]} (:loop show)
        s (cue-timing/finite start)
        d (cue-timing/finite duration)]
    (when (and s d (pos? (double d)))
      [(double s) (+ (double s) (double d))])))

(defn- record-mode
  "How Record finds show at key k in state: :waiting (the clock chases it),
   :paused, :playing, or :stopped (a show held by the transport's Stop
   counts as stopped, in the dark too)."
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
  "Does Record of show-id in state need where the show is from the clock,
   the runs a capture read gives (:show-clock/read :capture?): Punch on,
   the loop off and the show playing or paused, so that start-plan can
   refuse when it is past the brace (punch-refusal)."
  [state show-id]
  (let [show (get-in state (shows/show-path show-id))]
    (boolean (and show (get-in state [:recording :settings :punch?])
                  (not (:enabled? (:loop show)))
                  (#{:playing :paused} (record-mode state show (shows/play-key show-id)))))))

(defn- ruler-label
  "beat as the ruler labels the beat it is in: 7 for a bar's first beat,
   6.3 for its third."
  [beat]
  (let [b (long (Math/floor (+ (double beat) 1e-9)))
        in-bar (inc (mod b 4))]
    (if (= 1 in-bar) (str (inc (quot b 4))) (str (inc (quot b 4)) "." in-bar))))

(defn- punch-refusal
  "Why Record with Punch on can record nothing, or nil (the integrator's
   ruling on 02 §7.3, 2026-12-05): the show has no usable brace, or the
   loop is off and playback is at or past the brace's end (position: the
   cursor, or a playing show's beat)."
  [brace loop-on? position]
  (cond
    (nil? brace) "Punch records only inside the loop brace, and this show has none: set the loop, or turn Punch off."
    (and (not loop-on?) (number? position) (>= (double position) (double (second brace))))
    (str "Punch records only inside the loop brace, and playback is past it: move the cursor before bar "
         (ruler-label (second brace)) ", or turn Punch off.")))

(defn start-plan
  "Record for show-id in state, at clock ({:beats :running? :now-ms}, the
   global clock's from :show-clock/read; a capture read's, with its :runs,
   when record-reads-position?), with opts {:input-time (the press's,
   which dates the count-in's bar line back) :t (when Record was pressed,
   on the wall clock; default the input's) :session-id :run :quantize
   :master-cell}: {:state} with the session made and the show's intent
   written as 02 §7.1 has it, or {:refusal text}. A stopped show starts at
   the cursor's bar on the next bar line of the beat squares, after the
   count-in; a playing one records from now; a paused one resumes; a
   chased one waits for its deck. With Punch on, passes lie inside the
   loop's brace, loop on or off, and with the loop off a pass punches out
   at its end (02 §7.3); Record refuses Punch that can record nothing
   (punch-refusal); a chased show ignores Punch, its deck deciding. In the
   dark the show counts in and runs undrawn: Record never lights the
   output."
  [state show-id clock {:keys [input-time t session-id run quantize master-cell]}]
  (let [show (get-in state (shows/show-path show-id))
        rts (when show (routes show (armed state show-id)))
        k (shows/play-key show-id)
        settings (merge default-settings (get-in state [:recording :settings]))
        intent (get-in state [:playback :active-cues k])
        mode (when show (record-mode state show k))
        chased? (= :waiting mode)
        brace (when show (loop-brace show))
        loop-on? (boolean (and brace (:enabled? (:loop show))))
        raw-cursor (double (or (get-in state [:ui :timeline-editor show-id :cursor-beat]) 0.0))
        position (case mode
                   :stopped raw-cursor
                   (:playing :paused) (cue-timing/finite (get-in clock [:runs (:run intent) :accumulated-beats]))
                   nil)]
    (if-let [why (or (refusal state show show-id rts)
                     (when (and (:punch? settings) (not chased?)) (punch-refusal brace loop-on? position)))]
      {:refusal why}
      (let [bpm (double (or (get-in state [:timing :bpm]) 120.0))
            playing? (true? (get-in state [:playback :playing?]))
            punch (when (and (:punch? settings) (not chased?)) brace)
            cursor (if (and loop-on? (or (< raw-cursor (first brace)) (>= raw-cursor (second brace))))
                     (first brace)
                     raw-cursor)
            g (zone-maps-press-beats clock input-time bpm)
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


;; The clock side (02a §3, §4)

(defn- rate
  "The show's beats per ms."
  ^double [show bpm]
  (/ (double (playback/cue-bpm show bpm)) 60000.0))

(defn- observe
  "Where the session's show is in runtime rt at this tick, now-ms, with the
   restart request's id then: {:pos :run :seek-id :paused? :ms :restart-id}
   ({:pos :chase-id :ms :restart-id} for a chased show), or nil (no run
   yet, or its chase stopped). The next tick reads it as :last."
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
  "The beat at m on pass's anchors: the latest one at or before m (the
   first for an earlier m)."
  ^double [{:keys [anchors]} ^double m]
  (let [[am ap ar] (loop [i (dec (count anchors))]
                     (cond
                       (neg? i) (nth anchors 0 nil)
                       (<= (double (nth (nth anchors i) 0)) m) (nth anchors i)
                       :else (recur (dec i))))]
    (+ (double ap) (* (- m (double am)) (double ar)))))

(defn- entry-ms
  "An entry's time on the clock's base: at most 250 ms back, never ahead."
  ^double [t o now-ms]
  (let [now (double now-ms)]
    (if (and (number? t) (number? o))
      (min now (max (- (double t) (double o)) (- now max-age-ms)))
      now)))

(defn stamp
  "{:beat :pass} of an entry at wall time t in rec (02a §3), with o the
   wall clock less the clock's now-ms; beat nil outside every pass. The
   log is in the order the engine played the events, so no entry goes
   before one logged ahead of it (rec's :pass-floor, the latest pass an
   entry went into; RECORD_FUZZ seed 34): a closing pass takes one dated
   back into it (rule 4) only while no earlier entry went into a later
   pass, and one dated back before the open pass began goes to its start
   once an earlier entry is in it, not to the carry before it; else a
   voice's end could land before its start."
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
  "anchors less those older than the latest one from before max-age-ms ago,
   which an entry can still be dated back to (02a §3); anchors itself when
   none goes, as on most ticks."
  [anchors now-ms]
  (let [cut (- (double now-ms) max-age-ms)]
    (if (or (< (count anchors) 2) (>= (double (nth (nth anchors 1) 0)) cut))
      anchors
      (let [older (filterv #(< (double (first %)) cut) anchors)
            newer (filterv #(>= (double (first %)) cut) anchors)]
        (if (seq older) (into [(peek older)] newer) newer)))))

(defn- open-pass
  "rec with pass n open at beat start, moment start-ms."
  [rec n start start-ms r {:keys [at-loop-start? offsets beat-offset]}]
  (-> rec
      (assoc-in [:passes n] {:start (double start) :start-ms (double start-ms) :at-loop-start? (boolean at-loop-start?)
                             :anchors [[(double start-ms) (double start) r]]
                             :offsets offsets :beat-offset beat-offset
                             :samples {} :stamps (or (:nil-stamps rec) {})})
      (assoc :current n :next (inc (long n)) :nil-stamps {})))

(defn- close-pass
  "rec with its open pass closed at beat end, moment end-ms, as ended, at
   the tick now-ms. It stays :closing? (stamps can still land in it) until
   report-closed reports it."
  [rec end end-ms ended now-ms]
  (let [n (:current rec)
        p (get-in rec [:passes n])]
    (-> rec
        (update-in [:passes n] assoc :end (max (double (:start p)) (double end)) :end-ms (max (double (:start-ms p)) (double end-ms))
                   :ended ended :closing? true :closed-at now-ms)
        (update :closed-ms (fnil conj []) [(:start-ms p) (max (double (:start-ms p)) (double end-ms))])
        (assoc :current nil))))

(defn- run-offsets
  "{run own-beats} at moment ms of the session's live vibe cue runs in rt,
   their own beats (accumulated plus phase offset, as their modulators see
   them) less what they played since ms."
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
  "The extras a pass opening at ms gets: its voices' offsets and the beat
   offset between the global clock and the show."
  [rt sess bpm now-ms ms start]
  {:offsets (run-offsets rt (:live sess) bpm now-ms ms)
   :beat-offset (- (global-at rt bpm now-ms ms) (double start))})

(defn- restart-moved?
  "Did a restart that resets the clocks come since the tick before: a new
   :restart id whose :keep isn't :all (BLACKOUT's while recording)."
  [state last]
  (let [restart (-> state :playback :requests :restart)]
    (and (some? last) (not= (:id restart) (:restart-id last)) (not= :all (:keep restart)))))

(defn- loop-of
  "show's loop [start end] while it is on, or nil (loop-brace)."
  [show]
  (when (:enabled? (:loop show))
    (loop-brace show)))

(defn- wall-offset
  "o, the wall clock less the clock's now-ms (02a §3), or nil without a
   wall clock."
  [wall-ms now-ms]
  (when (number? wall-ms) (- (double wall-ms) (double now-ms))))

(defn- punch-opens
  "rec with a pass opened as Punch lets one open, only inside the brace
   (02 §7.3; the integrator's ruling, 2026-12-05): with dated?, the show
   having played to within 100 ms past the brace's start, at that start,
   dated back to when the show was there; otherwise where the show is
   (a jump, or a seek before the run started, put it inside). rec itself
   while the show is outside the brace: before it, the pass waits for it;
   past it, for a seek back."
  [rec rt sess show bpm now-ms pos r dated?]
  (let [[bs be] (:punch sess)
        now (double now-ms)
        pos (double pos)
        r (double r)]
    (cond
      (or (< (+ pos 1e-9) (double bs)) (>= pos (double be))) rec

      (and dated? (<= (- pos (double bs)) (* r 100.0)))
      (let [m (- now (/ (max 0.0 (- pos (double bs))) r))
            lp (loop-of show)]
        (open-pass rec (:next rec 1) bs m r
                   (assoc (opening rt sess bpm now-ms m bs) :at-loop-start? (boolean (and lp (== (double bs) (first lp)))))))

      :else (open-pass rec (:next rec 1) pos now r (opening rt sess bpm now-ms now pos)))))

(defn- boundary
  "rec with this tick's boundary found: its open pass closed (a wrap, a
   jump, a punch-out, a pause, the session's stop) and the next one opened,
   or the first one opened (02a §4); rec itself on a tick with none. With
   Punch, a pass opens only inside the brace (punch-opens)."
  [rec state rt sess obs show bpm now-ms wall-ms]
  (let [now (double now-ms)
        r (rate show bpm)
        last (:last rec)
        stop (:stop sess)
        open (get (:passes rec) (:current rec))]
    (cond
      ;; The session's stop ends the open pass at the stop's beat; with
      ;; Punch and the loop off, at the brace's end if the show passed it
      ;; first, between two ticks, as the next tick would have punched out
      (and open stop)
      (let [m (entry-ms (:t stop) (wall-offset wall-ms now) now)
            beat (max (double (:start open)) (anchor-beat open m))
            be (when (nil? (loop-of show)) (second (:punch sess)))]
        (assoc (if (and be (> beat (double be)) (< (double (:start open)) (double be)))
                 (close-pass rec be (- m (/ (- beat (double be)) r)) :punch-out now-ms)
                 (close-pass rec beat m :stop now-ms))
               :stopped? true))

      stop (assoc rec :stopped? true)

      ;; An open pass, and the show
      open
      (let [pos (:pos obs)]
        (cond
          (nil? obs)
          (close-pass rec (:pos last (:start open)) (:ms last now) :paused now-ms)

          (or (and (:run last) (not= (:run obs) (:run last)))
              (and (contains? last :seek-id) (not= (:seek-id obs) (:seek-id last)))
              (restart-moved? state last))
          (let [closed (close-pass rec (:pos last) now :jump now-ms)]
            (if (:punch sess)
              (punch-opens closed rt sess show bpm now-ms pos r false)
              (open-pass closed (:next rec) pos now r (opening rt sess bpm now-ms now pos))))

          (< (double pos) (double (:pos last)))
          (let [lp (loop-of show)]
            (if (and lp (>= (double (:pos last)) (first lp)) (< (double (:pos last)) (second lp)))
              (let [[s e] lp
                    m (+ (double (:ms last)) (/ (- e (double (:pos last))) r))]
                (-> (close-pass rec e m :wrap now-ms)
                    (open-pass (:next rec) s m r (assoc (opening rt sess bpm now-ms m s) :at-loop-start? true))))
              (let [closed (close-pass rec (:pos last) now :jump now-ms)]
                (if (:punch sess)
                  (punch-opens closed rt sess show bpm now-ms pos r false)
                  (open-pass closed (:next rec) pos now r (opening rt sess bpm now-ms now pos))))))

          (and (:chased? sess)
               (> (Math/abs (- (double pos) (anchor-beat open now))) chase-jump-beats)
               (> (Math/abs (- (double pos) (+ (double (:pos last)) (* (- now (double (:ms last))) r)))) chase-jump-beats))
          (-> (close-pass rec (:pos last) (:ms last) :jump now-ms)
              (open-pass (:next rec) pos now r (opening rt sess bpm now-ms now pos)))

          (and (:punch sess) (nil? (loop-of show)) (>= (double pos) (double (second (:punch sess)))))
          (let [e (double (second (:punch sess)))
                m (+ (double (:ms last now)) (/ (- e (double (:pos last pos))) r))]
            (close-pass rec e (min now m) :punch-out now-ms))

          :else rec))

      ;; No pass open: one opens when the show is there
      (nil? obs) rec

      :else
      (let [pos (double (:pos obs))
            punch-in (-> sess :start :punch-in)
            first? (empty? (:closed-ms rec))]
        (cond
          (:punch sess) (punch-opens rec rt sess show bpm now-ms pos r true)

          ;; A seek before the run started can put it far past the
          ;; punch-in: then the pass opens where the show is, as after a
          ;; jump
          (and first? (number? punch-in) (> (- pos (double punch-in)) (* r 100.0)))
          (open-pass rec (:next rec 1) pos now r (opening rt sess bpm now-ms now pos))

          (and first? (number? punch-in))
          (if (>= (+ pos 1e-9) (double punch-in))
            (let [m (- now (/ (- pos (double punch-in)) r))
                  lp (loop-of show)]
              (open-pass rec (:next rec 1) punch-in m r
                         (assoc (opening rt sess bpm now-ms m punch-in) :at-loop-start? (boolean (and lp (== (double punch-in) (first lp)))))))
            rec)

          (and first? (not (:chased? sess)))
          (let [m (entry-ms (-> sess :start :t) (wall-offset wall-ms now) now)
                b (max 0.0 (- pos (* (- now m) r)))]
            (open-pass rec (:next rec 1) b m r (opening rt sess bpm now-ms m b)))

          :else (open-pass rec (:next rec 1) pos now r (opening rt sess bpm now-ms now pos)))))))

(defn- re-anchor
  "The open pass's anchors kept on the show's line: a new one, at the tick
   before, when the show left it (a tempo change, a stall, a chase source
   setting the position); rec itself when they stay as they are."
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
  "The log's entries above rec's :stamped-to, oldest first."
  [log stamped-to]
  (let [st (long stamped-to)]
    (reverse (take-while #(> (long (:seq %)) st) (rseq (or (not-empty log) []))))))

(defn- stamp-new
  "rec with every new entry of log stamped into its pass (or as nil); rec
   itself when the log has nothing past :stamped-to."
  [rec log wall-ms now-ms]
  (let [last-seq (:seq (peek log))]
    (if (or (nil? last-seq) (<= (long last-seq) (long (:stamped-to rec 0))))
      rec
      (let [o (wall-offset wall-ms now-ms)]
        (reduce (fn [rec {:keys [seq t]}]
                  (let [{:keys [beat pass]} (stamp rec t o now-ms)]
                    ;; One before the open pass's start (logged before it
                    ;; opened, stamped at the tick that opened it) is that
                    ;; pass's carry, as nil; with none open, the next one's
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
  "samples with slot at value v at beat, unless that is within 1e-6 of its
   last value (02a §4: a still fader keeps its first and last only)."
  [samples slot beat v]
  (let [pts (get samples slot [])
        last-pt (peek pts)]
    (if (and last-pt (< (Math/abs (- (double (nth last-pt 1)) (double v))) 1e-6))
      samples
      (assoc samples slot (conj pts [(double beat) (double v)])))))

(defn- close-samples
  "samples with each of slots' last value again at end, the pass's end,
   unless it was sampled there already."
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
  "rec with the recorded faders sampled at this tick's beat in the open
   pass (and the last sample of a pass closing now at its end); rec itself
   when no route takes a fader, or no sample is new."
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

(defn- pass-report [sess n p]
  {:event/type :recording/pass-ended :session (:id sess) :show-id (:show-id sess) :pass n
   :span [(:start p) (:end p)] :loop? (and (:at-loop-start? p) (= :wrap (:ended p)))
   :ended (:ended p) :last? (= :stop (:ended p))
   :stamps (:stamps p) :offsets (:offsets p) :beat-offset (:beat-offset p) :samples (:samples p)})

(defn- report-closed
  "rec with a report made once for each closed pass whose entries can't
   come any more: max-age-ms after it closed, since an input is dated at
   most that far back (02a §3), so one played before a wrap or a jump but
   logged after it still lands in the pass it was played in. Each report
   is kept in :reports, and its pass forgotten but its span."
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
  "reports less those of passes app state has written (written holds
   [session pass]); reports itself when it has none."
  [reports written session-id]
  (let [written? (fn [n] (and (number? n) (contains? written [session-id n])))]
    (if (reduce-kv (fn [_ n _] (if (written? n) (reduced true) false)) false reports)
      (into {} (remove (fn [[n _]] (written? n))) reports)
      reports)))

(defn- report-list
  "reports to send, the passes' in pass order, then the session's end."
  [reports]
  (into (mapv val (sort-by key (filter (comp number? key) reports)))
        (keep (fn [[k r]] (when-not (number? k) r)))
        reports))

(defn count-in-label
  "The count-in readout, \"-bar.beat\", left beats before Record's
   count-in ends: the beat it is in, counted down to the bar line G."
  [left]
  (let [beats (max 1 (long (Math/ceil (double left))))]
    (str "-" (quot (dec beats) 4) "." (inc (mod (dec beats) 4)))))

(defn- live-state
  "What the editor shows of the session: :count-in, :waiting or :recording."
  [rec sess obs]
  (cond
    (:current rec) :recording
    (and (empty? (:closed-ms rec)) (nil? obs) (-> sess :start :at-global-beat)) :count-in
    :else :waiting))

(defn clock-step
  "[rec' reports]: the recording runtime one tick on (02a §4), rec the one
   before (nil before the session's first tick), with state the tick's app
   state, rt the show time runtime after this tick's step and inputs
   {:wall-ms :now-ms :bpm :faders}. In order: the tick's boundary, then the
   stamps of the entries logged since, then the samples, then a report for
   each pass that closed, and every report app state hasn't written yet
   (the same objects, tick after tick, in the same list). A tick with no
   boundary, no new entry and no new sample changes only :last, its look
   at the show, and in the count-in :global-beats, the beats it counts. nil
   and no reports once no session exists."
  [rec0 state rt {:keys [wall-ms now-ms bpm faders]}]
  ;; Keyword lookups, not get-in, which allocates a seq of its path each tick
  (let [sess (-> state :recording :session)]
    (if (nil? sess)
      [nil []]
      (let [rec (if (= (:id sess) (:session rec0))
                  rec0
                  {:session (:id sess) :key (:key sess) :passes {} :current nil :next 1
                   :stamped-to (dec (long (:seq0 sess 1))) :reports {} :nil-stamps {}})
            show (-> state :chains :shows (get (:show-id sess)))
            bpm (or bpm 120.0)
            obs (when show (observe state rt sess now-ms))
            rec (if show (boundary rec state rt sess obs show bpm now-ms wall-ms) (cond-> rec (:stop sess) (assoc :stopped? true)))
            rec (cond-> rec show (re-anchor obs show bpm now-ms))
            rec (stamp-new rec (-> state :recording :log) wall-ms now-ms)
            rec (sample-faders rec state sess obs faders)
            rec (report-closed rec sess now-ms)
            rec (if (and (:stopped? rec) (nil? (:current rec)) (not (contains? (:reports rec) :ended))
                         (not-any? :closing? (vals (:passes rec)))
                         (not (some :last? (vals (:reports rec)))))
                  (assoc-in rec [:reports :ended] {:event/type :recording/session-ended :session (:id sess)
                                                   :count-in? (and (empty? (:closed-ms rec)) (nil? obs))})
                  rec)
            ;; Only a write changes [:recording :written], and a report is
            ;; made before its pass can be written
            written (-> state :recording :written)
            rec (if (identical? written (:written-seen rec))
                  rec
                  (-> rec
                      (assoc :reports (drop-written (:reports rec) (or written #{}) (:id sess)))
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


;; Capture's global stamps (R2, 02a §6): the clock side

(defn- restart-id-of [state]
  (-> state :playback :requests :restart :id))

(defn- capture-stamp-new
  "cap with every entry of log above its :stamped-to stamped with the
   global clock's beat at its time (02a §3's dating), all but those older
   than max-age-ms when fresh? (the first tick after the clock or a
   session started: they come from before it), none below floor when one
   is given (a restart's tick: the reset beat). Stamps of entries the log
   cut away go."
  [cap log rt state wall-ms now-ms fresh? floor]
  (let [now (double now-ms)
        o (when (number? wall-ms) (- (double wall-ms) now))
        g (double (get-in rt [:global :effective-beats] 0.0))
        r (/ (double (or (get-in state [:timing :bpm]) 120.0)) 60000.0)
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
  "The capture runtime ((:capture show-time runtime)) one tick on, with no
   session in state: {:stamps (sorted {seq global-beat}) :stamped-to
   :restart-id}. Each new entry of the always-on log gets the global
   clock's beat at its time. A restart that resets the global clock (Stop,
   Retrigger, BLACKOUT's with no session) drops every stamp before it: they
   are on the old count, so Capture takes nothing from before it. nil while
   a session exists (its log is the session's). A tick with nothing new
   returns cap itself, allocating nothing."
  [cap state rt wall-ms now-ms]
  ;; Keyword lookups, not get-in, which allocates a seq of its path each tick
  (when (nil? (-> state :recording :session))
    (let [log (-> state :recording :log)
          last-seq (:seq (peek log))
          restart-id (restart-id-of state)]
      (cond
        ;; None yet, or a log whose seqs went back below what was stamped
        ;; (a new document's): start afresh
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


;; From a pass to items (02a §5)

(defn- copyable?
  "Can a clip carry cue's pictures (S-1): not one with its own zone
   patterns on, nor a grid timeline."
  [cue]
  (and (map? cue) (not (zone-pattern-on? cue)) (not (cue-chains/timeline-cue? cue))))

(defn voice-clip
  "A voice clip of entry's cue from start to end, its own time offset beats
   in at its start: the cue's items deep-copied, their nested windows moved
   to its origin (start − offset), at the cue's resolved target (C-2).
   nil for a cue a clip can't carry (copyable?)."
  [entry start end offset {:keys [session pass]}]
  (let [cue (:cue entry)]
    (when (copyable? cue)
      (let [origin (- (double start) (double offset))]
        (-> {:id (random-uuid) :type :group :enabled? true
             :name (str (or (:vibe-name entry) "Vibe") " · " (cue-name cue (:cell entry)))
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
  "The carry with an entry from before the pass opened applied."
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

(defn- look-change
  "A replay/fx-items change of a look cell's entry at beat."
  [beat {:keys [cell by chain vibe vibe-name]}]
  {:beat (double beat) :on {cell {:name (:name chain) :items (:items chain)}} :by (or by :set)
   :vibe vibe :vibe-name vibe-name})

(defn pass-takes
  "{:by-role {role [item …]} :carry :skipped n} for one pass (02a §5): what
   sess carried open into it, with the report's entries stamped before it
   (nil) applied, then its own entries in seq order, cut at its end. The
   carry is what is still open at its end: voices, holds, the dark, the
   look's cells. The look's cells become :fx items (timeline.replay/
   fx-items), each from the beat of the event that switched it on (its
   :cause's stamp, R-2) to the one that switched it off, or the pass's end,
   at the pass's :beat-offset. The faders' samples become :automation
   items (timeline.replay/automation-items), one per fader that moved, under
   its role (:fader-1, :fader-2). The overlay folds the same entries
   (sp-step) and samples (fader-spans) as the pass records: change them
   with this, as spans-agree-with-pass-takes-test compares the two."
  [sess log report]
  (let [{:keys [stamps offsets pass] [s e] :span} report
        rec {:session (:session report) :pass pass}
        es (sort-by :seq (filter #(contains? stamps (:seq %)) log))
        carry (reduce apply-pre (carry-of sess) (filter #(nil? (get stamps (:seq %))) es))
        in (filter #(some? (get stamps (:seq %))) es)
        acc0 {:voices (into {} (map (fn [[run entry]] [run {:entry entry :start s :offset (double (get offsets run 0.0))}])) (:open carry))
              :presses (into {} (map (fn [[role p]] [role (assoc p :start s :continued? true)])) (:press carry))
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
                                                                  (if continued? {:continued? true :src (or src :input)} {:src (or src :input) :vibe vibe})
                                                                  rec)])
                            (update :presses dissoc role))
                        acc))
        acc (reduce (fn [acc {:keys [kind role run on?] :as entry}]
                      (let [b (double (get stamps (:seq entry)))]
                        (case kind
                          :press (-> (close-press acc role b)
                                     (assoc-in [:presses role] {:start b :src (:src entry) :vibe (:vibe entry)}))
                          :release (close-press acc role b)
                          ;; A voice never starts before the last of its kind
                          ;; ended in this pass: a late input dated back past
                          ;; an earlier event (a MIDI release behind a pad's
                          ;; press) would overlap the two
                          :voice-start (if (contains? (:voices acc) run)
                                         acc
                                         (let [start (double (or (get stamps (:cause entry)) b))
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
                                     (update :changes conj (look-change (double (or (get stamps (:cause entry)) b)) entry))
                                     (assoc-in [:look (:cell entry)] (select-keys entry [:by :chain :vibe :vibe-name])))
                          :fx-off (-> acc
                                      (update :changes conj {:beat (double (or (get stamps (:cause entry)) b)) :off #{(:cell entry)}})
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
        acc (update acc :items into (concat (map #(vector :fx %) fx)
                                            (map #(vector (slot-roles (:slot %)) %) curves)))]
    {:by-role (reduce (fn [m [role item]] (update m role (fnil conj []) item)) {} (:items acc))
     :skipped (:skipped acc)
     :carry {:open (into {} (map (fn [[run {:keys [entry]}]] [run entry])) open-voices)
             :open-press (into {} (map (fn [[role p]] [role (select-keys p [:src :vibe])])) open-presses)
             :dark? (some? (:dark acc))
             :look (:look acc)}}))

(defn- take-number [take]
  (when-let [[_ d] (and (string? (:name take)) (re-find #"^Take (\d+)$" (:name take)))]
    (parse-long d)))

(defn- take-plan
  "{track-id {:id :name}}: the takes the pass goes on, one name for all
   (04 §11.14): the takes reusable-take finds, when every recorded track
   has one and all came from one earlier pass; else new ones named one
   more than the highest take number on those tracks."
  [show track-ids start]
  (let [by-id (into {} (map (juxt :id identity)) (leaf-tracks (:tracks show)))
        items (:items show [])
        reusable (into {} (map (fn [t] [t (takes/reusable-take (:takes (by-id t)) items t start)])) track-ids)
        origins (into #{} (map #(select-keys (:recorded %) [:session :pass])) (vals reusable))]
    (if (and (seq track-ids) (every? :recorded (vals reusable)) (= 1 (count origins)))
      (into {} (map (fn [[t take]] [t {:id (:id take) :name (:name take)}])) reusable)
      (let [n (inc (long (reduce max 0 (keep take-number (mapcat #(:takes (by-id %)) track-ids)))))
            name (str "Take " n)]
        (into {} (map (fn [t] [t {:id (random-uuid) :name name}])) track-ids)))))

(defn- refresh-ids [item]
  (assoc item :id (random-uuid)))

(defn- lay-takes
  "show with by-role's items laid as takes on the leaf tracks routes
   names (02 §7.2): one add-take per track, in track order, with the take
   plan-of gives the tracks (plan-of [show order]), its takes shown and its
   length raised to the span's end when it had one shorter. A role whose
   tracks are all gone is dropped. {:show :order :per-track :plan
   :dropped}; :show nil without show."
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
  "Record Quantization's op for the items laid (per-track) and their
   main-lane copies in show, on grid, inside span (01 §4)."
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
  "The pass handler's work (02 §7.2), pure: {:state :label :quantize :notice}
   for report, or nil when it changes nothing (a report of another
   session, one written already, or one ahead of the pass the session
   waits for). One add-take per recorded track, in track order, the show
   written once; the session carries on what is still open, or ends with
   the last pass."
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
            changed? (and show' (not (identical? show show')) (seq order))
            stamped (set (keys (:stamps report)))
            rec' (-> (:recording state)
                     (update :written (fnil conj #{}) [(:id sess) n])
                     (update :log (fn [log] (filterv #(not (contains? stamped (:seq %))) log))))
            rec' (if (:last? report)
                   (assoc rec' :session nil :log [] :written #{} :capture-live nil)
                   (update rec' :session merge carry {:next-pass (inc (long n))}))
            state' (cond-> (assoc state :recording rec')
                     changed? (assoc-in show-path show'))
            take-name (when changed? (:name (get plan (first order))))]
        {:state state'
         :label (when changed? (str "Record " take-name))
         :quantize (when (and changed? (number? (:quantize sess)))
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
  "How far before the stamp of an entry logged earlier a pass's stamp can
   lie, in beats: an entry is dated at most max-age-ms back (02a §3), here
   at 999 BPM, a show's fastest locked tempo (model/clamp-tempo); only a
   global BPM above it, from Link or the toolbar, could go further. The
   look's changes are put in beat order this far behind the newest stamp,
   and pass-view-spans searches twice this far around the view."
  (* max-age-ms (/ 999.0 60000.0)))

(def ^:private span-long
  "A span longer than this many beats (a bed, a long hold or dark) is kept
   apart from the rest, which are then found by where they end."
  8.0)

(defn- sp-voice
  "An open voice as pass-takes keeps it, with what its clip is named."
  [entry start offset]
  {:entry entry :role (:role entry) :voice (:voice entry) :start (double start) :offset (double offset)
   :clip? (copyable? (:cue entry))
   :name (str (or (:vibe-name entry) "Vibe") " · " (cue-name (:cue entry) (:cell entry)))})

(defn- sp-look-info
  "A look cell's FX item as replay/fx-items makes it: its name and point
   effects (none: no item)."
  [cell {:keys [chain vibe-name]}]
  (let [n (or (not-empty (:name chain)) (str "Cell " (inc (long (first cell))) "." (inc (long (second cell)))))]
    {:name (if (not-empty vibe-name) (str vibe-name " · " n) n)
     :effects (replay/look-effects (:items chain))}))

(defn- sp-add
  "acc with a closed span: kept apart when long."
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
  "acc with a look change applied in beat order, as replay/fx-items does:
   the cells it switches off or on again closed at its beat, then those it
   switches on opened there."
  [acc {:keys [beat on off]}]
  (let [acc (reduce #(sp-close-cell %1 %2 beat) acc (concat off (keys on)))]
    (reduce-kv (fn [acc cell info] (assoc-in acc [:fx cell] (assoc info :start (double beat)))) acc on)))

(defn- sp-commit-looks
  "acc with its look changes up to beat limit applied, in beat order: a
   later entry's stamp can't lie before limit."
  [acc limit]
  (let [pending (:pending acc)]
    (if (empty? pending)
      acc
      (let [[due later] (split-with #(<= (double (:beat %)) (double limit)) (sort-by :beat pending))]
        (if (empty? due)
          acc
          (-> (reduce sp-look-change acc due) (assoc :pending (vec later))))))))

(defn- sp-start
  "The spans of a pass opening at s, nothing yet: what carry ({:open :press
   :dark? :look}, carry-of's) holds open, from s, voices with their
   offsets."
  [carry s offsets]
  (let [s (double s)]
    {:max s
     :voices (into {} (map (fn [[run e]] [run (sp-voice e s (get offsets run 0.0))])) (:open carry))
     :presses (into {} (map (fn [[role p]] [role (assoc (select-keys p [:src :vibe]) :start s)])) (:press carry))
     :dark (when (:dark? carry) s)
     :ended {}
     :look (or (:look carry) {})
     :fx (into {} (map (fn [[cell e]] [cell (assoc (sp-look-info cell e) :start s)])) (:look carry))
     :pending []
     :short []
     :long []}))

(defn- sp-step
  "acc with one entry of its pass folded in, at its stamp b, as pass-takes
   folds it (stamps: the pass's, for an entry's cause): change the two
   together, as spans-agree-with-pass-takes-test compares them. The look
   changes no later stamp can lie before are applied first, so the FX
   items they close go in ahead of what this entry closes at b, and the
   spans keep to nearly the order they end in, which pass-view-spans'
   search needs."
  [acc stamps {:keys [kind role run on? cell] :as entry} b]
  (let [b (double b)
        at-cause (double (or (get stamps (:cause entry)) b))
        ;; A stamp that isn't finite would hold :max, and so the open
        ;; pass's end, at NaN for the rest of the pass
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
  "What acc's pass carries open into the next: pass-takes' carry, in
   carry-of's shape."
  [acc]
  {:open (update-vals (:voices acc) :entry)
   :press (update-vals (:presses acc) #(select-keys % [:src :vibe]))
   :dark? (some? (:dark acc))
   :look (:look acc)})

(defn- sp-cut
  "The spans acc's pass would add, its open look changes applied and what
   is still open cut at end, each of those :open?."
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

(defn- sp-end ^double [span]
  (+ (double (:timeline/start span)) (double (:timeline/duration span))))

(defn- sp-first-ending-after
  "The first index of spans (in the order they closed) whose end is x or
   after, as a search on ends that nearly rise finds it: every span before
   it ends before x plus the lag."
  ^long [spans ^double x]
  (loop [lo 0 hi (count spans)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (sp-end (nth spans mid)) x) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn pass-view-spans
  "The spans of a pass (draw-passes' :acc) in [b0 b1] beats, those still
   open cut at end and :open?: item-like maps {:type :group|:press|:blackout|:fx
   :role :timeline/start :timeline/duration}, a clip's :name and
   :timeline/offset, an FX item's :name and :effects, as the pass's write
   will make them (pass-takes); the faders' curves aren't in the fold, as
   fader-spans gives them from the pass's samples. It looks only at the
   spans that end near the view and the few long ones, so it costs what is
   in view, whatever the pass's length."
  [acc b0 b1 end]
  (let [b0 (double b0) b1 (double b1)
        margin (* 2.0 span-lag)
        in? (fn [span] (and (< (double (:timeline/start span)) b1) (> (sp-end span) b0)))
        short (:short acc)
        long (:long acc)
        n (count short)
        stop (+ b1 span-long margin)
        out (loop [i (sp-first-ending-after short (- b0 margin)) out (transient [])]
              (if (< i n)
                (let [span (nth short i)]
                  (if (> (sp-end span) stop)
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
  "The first index of log whose :seq is above sq (seqs rise along it)."
  ^long [log ^long sq]
  (loop [lo 0 hi (count log)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (long (:seq (nth log mid))) sq) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn- sp-fold
  "A pass's spans folded from the start: carry with the pass's entries
   stamped before it (nil) applied, then those of log up to seq limit in
   seq order, as pass-takes takes them."
  [carry {:keys [start stamps offsets]} log limit]
  (let [es (filterv #(and (<= (long (:seq %)) (long limit)) (contains? stamps (:seq %))) log)
        acc (sp-start (reduce apply-pre carry (filter #(nil? (get stamps (:seq %))) es)) start offsets)]
    {:carry carry :start (double start) :offsets offsets :upto (long limit)
     :acc (reduce (fn [acc e] (if-let [b (get stamps (:seq e))] (sp-step acc stamps e b) acc)) acc es)}))

(defn- sp-advance
  "c (a pass's fold) with log's entries of its pass above its :upto, up to
   limit, folded in; nil when one of them was stamped before the pass
   opened (it changes what the pass carries: fold it again)."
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
  "What the timeline editor draws of a session's passes while they record
   (02 §4's overlay): [cache' passes], passes each {:pass :start :end
   :open? :acc} in pass order, pass-view-spans reading :acc. They are the
   passes the show clock's recording runtime rec (the tick's) has that
   app (app state's {:session :log :written}) hasn't written, and one the
   clock has let go of that app hasn't shown written yet; the open one ends
   at playhead, the show's beat at the tick. Each pass is folded entry by
   entry as the clock stamps the log, from the session's carry or what the
   pass before it leaves open, so a tick costs what came new; cache is the
   last call's (nil at first)."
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
                  ;; Double/compare, as == never matches a NaN start, which would fold the pass again every tick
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

(defn- finite-sample? [[b v]]
  (and (number? b) (number? v) (Double/isFinite (double b)) (Double/isFinite (double v))))

(defn- clamp01 ^double [v] (-> (double v) (max 0.0) (min 1.0)))

(defn- first-sample-at
  "The first index of samples (by beat, rising, as the clock takes them)
   whose beat is b or after."
  ^long [samples ^double b]
  (loop [lo 0 hi (count samples)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (double (nth (nth samples mid) 0)) b) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(def ^:private curve-epsilon
  "How far a thinned curve may leave its samples: the write's
   (replay/automation-items' thin-epsilon, about half a 7-bit MIDI step),
   so the curve drawn as it records is the one written."
  0.004)

(defn- samples-in-view
  "The finite samples about [b0 b1], beats: those in it, at most the
   first, lowest, highest and last of each px-wide column at zoom px a beat
   (so the line's reach in each column stays), and one each side, so the
   line runs on past the view's edges; all of them without a finite view."
  [samples b0 b1 zoom]
  (let [b0 (double b0) b1 (double b1) zoom (double zoom)]
    (if-not (and (Double/isFinite b0) (Double/isFinite b1) (pos? zoom))
      (filterv finite-sample? samples)
      (let [to (min (count samples) (inc (first-sample-at samples b1)))]
        ;; A column's first goes out when it opens; its lowest, highest and
        ;; last after it, in their order, when it closes. c0 -1: none open
        (loop [i (max 0 (dec (first-sample-at samples b0))) col 0 c0 -1 lo -1 lov 0.0 hi -1 hiv 0.0 c1 -1
               out (transient [])]
          (let [end? (>= i to)
                sample (when-not end? (nth samples i))
                ok? (boolean (and sample (finite-sample? sample)))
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
  "The :automation items a pass's fader samples ({slot [[beat value] …]},
   the clock's, by beat) will make on its write (replay/automation-items),
   as the editor's overlay draws them while the pass records: for each
   slot whose role routes takes and whose fader moved, {:type :automation
   :role :slot :name :timeline/start s :timeline/duration (- end s)
   :points}, its points thinned as the write thins them (replay/thin), of
   the samples about [b0 b1] only (samples-in-view, at zoom px a beat), so
   a redraw costs what is in view: those of the whole pass with an
   infinite view. end: the pass's end, or the playhead while it is open."
  [samples routes s end b0 b1 zoom]
  (let [s (double s)
        len (- (double end) s)]
    (if-not (and (seq samples) (some #(contains? routes %) (keys fader-slots)))
      []
      (into []
            (keep (fn [slot]
                    (let [role (slot-roles slot)
                          raw (get samples slot)
                          v0 (when (contains? routes role) (some #(when (finite-sample? %) (double (nth % 1))) raw))]
                      (when (and v0 (pos? len)
                                 (some #(and (finite-sample? %) (> (Math/abs (- (double (nth % 1)) (double v0))) 1e-6)) raw))
                        {:type :automation :role role :slot slot :name (replay/fader-slots slot)
                         :timeline/start s :timeline/duration len
                         :points (mapv (fn [[b v]] [(-> (- (double b) s) (max 0.0) (min len)) (clamp01 v)])
                                       (replay/thin (samples-in-view raw b0 b1 zoom) curve-epsilon))}))))
            (sort (keys replay/fader-slots))))))

(defn pass-spans
  "Every span of a pass (report's, as pass-takes gets it, with the
   session's carry and log), cut at its end: the items its write lays, by
   pass-view-spans' shape, the faders' curves among them (fader-spans, from
   the report's samples)."
  [sess log report]
  (let [[s e] (:span report)
        {:keys [acc]} (sp-fold (carry-of sess) {:start s :stamps (:stamps report) :offsets (:offsets report)}
                               log Long/MAX_VALUE)]
    (into (pass-view-spans acc ##-Inf ##Inf e)
          (fader-spans (:samples report) (:routes sess) s e ##-Inf ##Inf 1.0))))



;; Capture (R2, 02 §15): what was played without Record, as a take

(def ^:private phrase-gap-beats
  "Two bars without a press end a phrase."
  8.0)

(defn- capture-refusal
  "Why Capture can't capture into show, or nil."
  [state show rts]
  (let [bpm (double (or (get-in state [:timing :bpm]) 120.0))
        locked (:timeline/tempo-bpm show)]
    (cond
      (session state) "Stop recording first: Capture keeps what you played without Record."
      (nil? show) "Open a show in the timeline editor to capture."
      (empty? rts) "Arm a track to capture into (Record ▸ Add performance tracks)."
      (playback/chases? show)
      "This show follows the CDJs or timecode, so Capture can't place what you played: record it instead."
      (and (number? locked) (> (Math/abs (- bpm (double locked))) tempo-tolerance))
      (format "This show's tempo is locked at %.1f BPM and the BPM is %.1f. Match them to capture." (double locked) bpm)
      (zone-pattern-on? show) "This show moves its pictures with a zone pattern, so it can't be captured into.")))

(defn- press-intervals
  "[[start end seq] …], in global beats, of the presses among es (stamped,
   in seq order): HIT, ACCENT and FLASH held to their release (or now), a
   vibe change from a key, a pad or a select, BLACKOUT on and off."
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
  "The global beat the last phrase of intervals starts at: they join while
   less than two bars lie between one's end and the next's start. nil for
   none."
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
  "The highest seq a Capture still in a show took: the newest of
   [:recording :captures] whose take is still in its show (an undone
   Capture's mark doesn't count), else 0."
  [state]
  (or (some (fn [{:keys [id show-id seq]}]
              (let [show (get-in state (shows/show-path show-id))]
                (when (some #(= id (get-in % [:recorded :session])) (mapcat :takes (leaf-tracks (:tracks show))))
                  seq)))
            (rseq (vec (get-in state [:recording :captures]))))
      0))

(def ^:private kept-captures 32)

(defn capture-plan
  "Capture for show-id in state (02 §15 R2), pure: {:state :label :quantize
   :notice}, or {:refusal text}. clock is capture-clock's read at the
   capture (time t, on the wall clock, as the log's). It takes the always-on
   log's last phrase (since the last two bars without a press, inside the
   capture window, not captured before) and writes it on the armed tracks
   as one take named \"Capture\", through model/add-take: with the show
   playing, each entry at the show's beat for its global beat, at the
   offset between the two clocks now; with it stopped, the phrase's bar at
   the cursor's bar, each entry keeping its place in the global bar. The
   BPM and the transport never change. :quantize is Record Quantization's
   op when it is on. opts {:id} names the take's :recorded :session."
  [state show-id {:keys [stamps stamped-to tick-beats runs]} {:keys [t id]}]
  (let [show (get-in state (shows/show-path show-id))
        rts (when show (routes show (armed state show-id)))]
    (if-let [why (capture-refusal state show rts)]
      {:refusal why}
      (let [log (get-in state [:recording :log])
            ;; What was logged after the clock's last tick is at its beat:
            ;; the log then agrees with the voices playing now
            stamps (if (number? stamped-to)
                     (into (or stamps {})
                           (comp (filter #(> (long (:seq %)) (long stamped-to))) (map (fn [e] [(:seq e) (double (or tick-beats 0.0))])))
                           log)
                     (or stamps {}))
            cut (- (double t) (double capture-window-ms))
            es (filterv #(contains? stamps (:seq %)) log)
            ;; One from before the window counts only for what it left open
            in-window? #(or (not (number? (:t %))) (>= (double (:t %)) cut))
            captured-to (capture-mark state)
            g-now (reduce max (double (or tick-beats 0.0)) (map #(double (get stamps (:seq %))) es))
            gs (phrase-start (filter #(> (long (nth % 2)) captured-to) (press-intervals (filterv in-window? es) stamps g-now)))]
        (if (nil? gs)
          {:refusal "Nothing to capture yet: play the pads, then Capture."}
          (let [k (shows/play-key show-id)
                intent (get-in state [:playback :active-cues k])
                run (get runs (:run intent))
                playing? (and run (not (:paused? intent)) (true? (get-in state [:playback :playing?])))
                g-bar (bar-floor gs)
                off (if playing?
                      (- (double (:accumulated-beats run 0.0)) (double (or tick-beats 0.0)))
                      (- (bar-floor (or (get-in state [:ui :timeline-editor show-id :cursor-beat]) 0.0)) g-bar))
                lp (loop-of show)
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
                ;; A voice playing now whose start the log holds unstamped
                ;; (before the clock's last restart) is no carry either: its
                ;; start is on another count
                logged (into #{} (keep #(when (= :voice-start (:kind %)) (:run %))) log)
                open (into {} (remove (fn [[r _]] (contains? logged r))) (live-voices state))
                first-dark (some #(when (= :blackout (:kind %)) %) es)
                offsets (into {} (map (fn [r]
                                        [r (if-let [rt-run (get runs r)]
                                             (- (+ (double (:accumulated-beats rt-run 0.0)) (double (:phase-offset rt-run 0.0)))
                                                (- (double (or tick-beats 0.0)) g-s))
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
                           ;; Capture logs no look and samples no fader, so an
                           ;; overdub must not count the show's own look or
                           ;; curves as unheard and move them to a Kept take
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
                                                                     ;; the highest seq inside the take
                                                                     :seq (reduce max captured-to
                                                                                  (keep (fn [[sq b]] (when (and b (< (double b) e)) sq))
                                                                                        show-beats))}))))))
               :label "Capture"
               :quantize (when (number? grid) (quantize-op show' per-track grid [s e] false))
               :notice (skipped-notice skipped)})))))))
