(ns laser-show.timeline.recording-capture
  "What each event did, logged for recording, pure: capture appends it to
   [:recording :log] at its wall time, a session's entries or, with none,
   the always-on log Capture reads; capture-step stamps the always-on log
   at the global beat each tick."
  (:require [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]))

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
        presses (for [r recording/pulse-roles
                      :when (id-up? before after [:playback :pulses r :id])]
                  {:kind :press :role r :src (or (get-in pa [:pulses r :src]) (:src event) :input) :vibe current})
        change (when (not= (:current vb) current)
                 [(cond-> {:kind :vibe-change :to current :from (:current vb) :src (vibe-src event)}
                    (not (id-up? before after [:playback :pulses :vibe :id])) (assoc :pulse? false))])
        releases (for [r recording/pulse-roles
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
                 (recording/voice-entry after v voice))
        [offs ons] (when look?
                     (let [lb (recording/look-set before) la (recording/look-set after)]
                       [(for [cell (keys lb) :when (not (contains? la cell))]
                          {:kind :fx-off :cell cell :vibe current :vibe-name (recording/vibe-name after current)})
                        (for [[cell by] la :when (not (contains? lb cell))]
                          {:kind :fx-on :cell cell :by by :chain (grid/chain after cell) :label (grid/label after cell)
                           :vibe current :vibe-name (recording/vibe-name after current)})]))]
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
  (update-vals (recording/live-voices state) :cell))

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
  (let [sb (recording/session before)
        sa (recording/session after)]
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

(defn- restart-id-of [state]
  (-> state :playback :requests :restart :id))

(defn- capture-stamp-new
  [cap log rt state wall-ms now-ms fresh? floor]
  (let [now (double now-ms)
        o (when (number? wall-ms) (- (double wall-ms) now))
        g (double (get-in rt [:global :effective-beats] 0.0))
        r (/ (ex/bpm state) 60000.0)
        stamps (reduce (fn [stamps {:keys [seq t]}]
                         (if (and fresh? (number? t) o (> (- now (- (double t) (double o))) recording/max-age-ms))
                           stamps
                           (assoc stamps seq (cond-> (- g (* (- now (recording/entry-ms t o now)) r))
                                               floor (max (double floor))))))
                       (:stamps cap)
                       (recording/new-entries log (:stamped-to cap)))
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
