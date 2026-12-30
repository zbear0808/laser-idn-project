(ns laser-show.vibes.watchdog
  "The stuck-key guard: a role held :max-hold-secs or longer is let go of as if released. HIT, ACCENT and FLASH are timed by
   their pulses' age on the show clock, which never times a press held across a clock restart and drops tick gaps over 1 s;
   VIBE and E-STOP by their hold's :at on the wall clock. A While-held cue or show, and each key on HIT, ACCENT or FLASH
   from its own press, is let go of after the same time on the show clock (held-since, due-holds). Pure: the show clock asks
   each tick; engine/release asks stuck? before it lets go."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.vibes.library :as library]))

(def ^:private default-secs
  (get-in library/empty-library [:settings :max-hold-secs]))

(defn limit-secs
  "How long a hold may last, in seconds: the show's :max-hold-secs when it is
   a finite number above 0, else the default."
  ^double [state]
  (double (or (cue-timing/positive (-> state :config :vibes :settings :max-hold-secs))
              default-secs)))

(defn- limit-ms
  ^double [state]
  (* 1000.0 (limit-secs state)))

(defn- expired?
  [now-ms ttl-ms last-seen-ms]
  (and (some? last-seen-ms) (>= (- now-ms last-seen-ms) ttl-ms)))

(def ^:private pulse-roles [:hit :accent :flash])

(def ^:private pulse-role? (set pulse-roles))

(defn- any-pulse-held? [state]
  (let [pulses (-> state :playback :pulses)]
    (boolean (or (-> pulses :hit :held?) (-> pulses :accent :held?) (-> pulses :flash :held?)))))

(defn due
  "nil, or a :vibe/release :reason :watchdog report (with :pulse id) per HIT,
   ACCENT and FLASH press held limit-ms in pulses, and one for a VIBE or an
   E-STOP held that long by now-ms. Allocates nothing while no key is down."
  [state now-ms pulses]
  (let [{:keys [vibe estop]} (-> state :vibe-runtime :held)]
    (when (or vibe estop (any-pulse-held? state))
      (let [limit (limit-ms state)]
        (not-empty
         (into (cond-> []
                 (and vibe (expired? (double now-ms) limit (:at vibe)))
                 (conj {:event/type :vibe/release :role :vibe :reason :watchdog})
                 (and estop (expired? (double now-ms) limit (:at estop)))
                 (conj {:event/type :vibe/release :role :estop :reason :watchdog}))
               (for [role pulse-roles
                     :let [{:keys [id held?]} (-> state :playback :pulses (get role))
                           {seen-held? :held? :keys [ms]} (get pulses role)]
                     :when (and (true? held?) seen-held? ms (>= (double ms) limit))]
                 {:event/type :vibe/release :role role :reason :watchdog :pulse id})))))))

(defn held-since
  "{key {:at :ms}} of the keys with a hold limit held in state: each press (:at,
   triggers.bindings/hold) with the show clock's ms at the first tick that saw it, kept from
   since, the last tick's. Allocates nothing while no key is down."
  [since state now-ms]
  (let [activations (-> state :trigger-runtime :activations)]
    (if (zero? (count activations))
      {}
      (reduce-kv (fn [m key {:keys [at]}]
                   (if at
                     (let [seen (get since key)]
                       (assoc m key (if (= at (:at seen)) seen {:at at :ms now-ms})))
                     m))
                 {}
                 activations))))

(defn due-holds
  "nil, or a :trigger/expire report per hold of since (held-since) that is
   limit-ms old at now-ms."
  [state since now-ms]
  (when (seq since)
    (let [limit (limit-ms state)]
      (not-empty
       (into []
             (keep (fn [[key {:keys [at ms]}]]
                     (when (expired? now-ms limit ms)
                       {:event/type :trigger/expire :key key :at at})))
             since)))))

(defn stuck?
  "Is the hold a watchdog report names still stuck at t: the same press still
   held for a pulsed role, the engine's VIBE hold held limit-ms?"
  [state {:keys [role pulse]} t]
  (if (pulse-role? role)
    (let [{:keys [id held?]} (-> state :playback :pulses (get role))]
      (and (some? pulse) (true? held?) (= pulse id)))
    (if-let [{:keys [at]} (-> state :vibe-runtime :held (get role))]
      (expired? (double t) (limit-ms state) at)
      false)))
