(ns laser-show.vibes.watchdog
  "The stuck-key guard (plans/2026-11-18-vibe-mode/07@f4139d43 §7): a role held for
   :max-hold-secs or longer is let go of as if its release had come, and the
   pad says its key stuck. A release that never comes (a pad pulled out
   mid-hold, a lost note-off) mustn't hold a cue, a flash, a tap reaction
   or the rotation for ever.

   HIT, ACCENT and FLASH are timed on the show clock: every press of one
   pulses ([:playback :pulses role], held until its release, whether or
   not it played anything, and while the engine holds the role:
   vibes.engine, pulse-goes?), and its hold's age is the newest press's in
   the show clock's pulse view, which a step of the wall clock doesn't
   move, so it neither hides a stuck key nor hastens one
   (plans/2026-12-03-improvement-review/05 #4). That clock has two limits:
   a press held across a restart of the clock is never timed (pulses/seed
   stamps it with no age), and the pulse clock drops any gap of over 1 s
   between ticks (cue-timing/update-global-clock), so a stall doesn't count
   toward a stuck key's age. VIBE, which lights nothing, is the engine's
   hold ([:vibe-runtime :held :vibe]), timed by its :at on app state's
   wall clock. A :sustain voice whose key was let go is no hold.

   Pure. The show clock asks due on every tick (services/show_clock.clj)
   and sends what it returns with auto-advance's reports, at most every
   report-interval-ms (show-time/due-reports, the runtime's :vibe-sent);
   engine/release asks again (stuck?) before it lets go, so a report that
   comes late, or twice, changes nothing."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.triggers.janitor :as janitor]
            [laser-show.vibes.library :as library]))

(def ^:private default-secs
  (get-in library/empty-library [:settings :max-hold-secs]))

(defn limit-ms
  "How long a role may be held, in ms: [:config :vibes :settings
   :max-hold-secs], the default when the project has none or one that is no
   finite positive number."
  ^double [state]
  (let [v (cue-timing/finite (-> state :config :vibes :settings :max-hold-secs))]
    (* 1000.0 (double (if (and v (pos? (double v))) v default-secs)))))

(def ^:private pulse-roles [:hit :accent :flash])

(def ^:private pulse-role? (set pulse-roles))

(defn- any-pulse-held? [state]
  (let [pulses (-> state :playback :pulses)]
    (boolean (or (-> pulses :hit :held?) (-> pulses :accent :held?) (-> pulses :flash :held?)))))

(defn due
  "What the show clock tells app state: nil, or a report {:event/type
   :vibe/release :role r :reason :watchdog :pulse id} for each of HIT,
   ACCENT and FLASH whose press, id, pulses (the tick's pulse view,
   show-time/pulse-view, on the show clock; nil judges none) has held for
   limit-ms or more, and one without :pulse for a VIBE the engine has held
   that long by now-ms (app state's wall-clock ms). Allocates nothing while
   no key is down."
  [state now-ms pulses]
  (let [vibe (-> state :vibe-runtime :held :vibe)]
    (when (or vibe (any-pulse-held? state))
      (let [limit (limit-ms state)]
        (not-empty
         (into (if (and vibe (janitor/expired? (double now-ms) limit (:at vibe)))
                 [{:event/type :vibe/release :role :vibe :reason :watchdog}]
                 [])
               (for [role pulse-roles
                     :let [{:keys [id held?]} (-> state :playback :pulses (get role))
                           {seen-held? :held? :keys [ms]} (get pulses role)]
                     :when (and (true? held?) seen-held? ms (>= (double ms) limit))]
                 {:event/type :vibe/release :role role :reason :watchdog :pulse id})))))))

(defn stuck?
  "Is the hold a watchdog report names still stuck at t: for HIT, ACCENT
   and FLASH the same press (the report's :pulse id), its pulse still
   held; for VIBE the engine's hold, held for limit-ms or more by t
   (wall-clock ms). A hold that ended, or began again since the report,
   isn't."
  [state {:keys [role pulse]} t]
  (if (pulse-role? role)
    (let [{:keys [id held?]} (-> state :playback :pulses (get role))]
      (and (some? pulse) (true? held?) (= pulse id)))
    (if-let [{:keys [at]} (-> state :vibe-runtime :held (get role))]
      (janitor/expired? (double t) (limit-ms state) at)
      false)))
