(ns laser-show.events.handlers.timecode
  "The timecode settings (protocols plan P2): which source a show that
   follows timecode takes it from ([:config :timecode]: MIDI timecode, LTC
   or Art-Net; picking LTC also lists the audio inputs), its offset and
   freewheel, the audio input and channel LTC
   is read from, and the MIDI input MTC is taken from. Saved with the show
   as prefs; input.timecode-hub reads it each tick.

   The LTC line belongs to the input devices worker: these handlers ask it
   with :input/ltc-list, :input/ltc-open and :input/ltc-close, each with a
   :request-id, and take only the latest request's answer
   (:timecode/ltc-listed, -opened, -closed) into [:backend :input :ltc].
   Refresh lists the inputs and, while LTC is the source, reopens its line,
   as :timecode/sync does: a line whose input was unplugged comes back.
   :timecode/sync (start-up, New, Open) opens the saved line when LTC is
   the source, and closes one open (or asked for) otherwise."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.input.status :as status]
            [laser-show.input.timecode-hub :as timecode-hub]))

(defn- config [state] (get-in state [:config :timecode]))

(defn- request
  [state kind]
  (let [id (random-uuid)]
    [(assoc-in state [:backend :input :ltc :requests kind] id) id]))

(defn- latest?
  [state kind {:keys [request-id]}]
  (and (some? request-id)
       (= request-id (get-in state [:backend :input :ltc :requests kind]))))

(defn- answered
  [state kind]
  (update-in state [:backend :input :ltc :requests] dissoc kind))

(defn- device-name? [d] (or (nil? d) (string? d)))

(defn- channel? [c] (= c (status/ltc-channel c)))

(defn- saved-line
  [state]
  (status/saved-ltc-line (config state)))

(defn- line-effects
  [state]
  (let [line (when (= :ltc (:source (config state))) (saved-line state))
        [state id] (request state :line)]
    (if line
      {:state state :input/ltc-open (assoc line :request-id id)}
      {:state state :input/ltc-close {:request-id id}})))

(defn- list-request
  [state]
  (let [[state id] (request state :list)]
    {:state state :input/ltc-list {:request-id id}}))

(defn- handle-set-source
  [{:keys [state source]}]
  (if (some #{source} timecode-hub/sources)
    (let [was (:source (config state))
          state (assoc-in state [:config :timecode :source] source)]
      (cond
        (= :ltc source) (let [{:keys [state] :as listing} (list-request state)]
                          (merge listing (line-effects state)))
        (= :ltc was) (line-effects state)
        :else {:state state}))
    {}))

(defn- with-ltc
  [state k v]
  (let [state (assoc-in state [:config :timecode :ltc k] v)]
    (if (= :ltc (:source (config state)))
      (line-effects state)
      {:state state})))

(defn- handle-set-number
  [{:keys [state value]} k {:keys [lo hi]}]
  (if-let [v (cue-timing/finite value)]
    {:state (assoc-in state [:config :timecode k] (Math/round (Math/clamp (double v) (double lo) (double hi))))}
    {}))

(defn- handle-ltc-listed
  [{:keys [state devices] :as event}]
  (if (latest? state :list event)
    {:state (-> state (answered :list) (assoc-in [:backend :input :ltc :devices] (vec devices)))}
    {}))

(defn- handle-ltc-opened
  [{:keys [state device channel error] :as event}]
  (if (latest? state :line event)
    {:state (-> state
                (answered :line)
                (update-in [:backend :input :ltc] assoc
                           :open (when device {:device device :channel channel})
                           :error error))}
    {}))

(defn- handle-ltc-closed
  [{:keys [state] :as event}]
  (if (latest? state :line event)
    {:state (-> state (answered :line) (update-in [:backend :input :ltc] assoc :open nil :error nil))}
    {}))

(defn handle
  "Dispatch :timecode/* events to their handlers."
  [{:keys [event/type state] :as event}]
  (case type
    :timecode/set-source (handle-set-source event)
    :timecode/set-offset (handle-set-number event :offset-ms status/timecode-offset-range)
    :timecode/set-freewheel (handle-set-number event :freewheel-ms status/timecode-freewheel-range)
    :timecode/set-ltc-device (if (device-name? (:device event))
                               (with-ltc state :device (:device event))
                               {})
    :timecode/set-ltc-channel (if (channel? (:channel event))
                                (with-ltc state :channel (:channel event))
                                {})
    :timecode/set-mtc-input (if (device-name? (:device event))
                              {:state (assoc-in state [:config :timecode :mtc-input] (:device event))}
                              {})
    :timecode/refresh-ltc (let [{:keys [state] :as listing} (list-request state)]
                            (if (= :ltc (:source (config state)))
                              (merge listing (line-effects state))
                              listing))
    :timecode/sync (if (or (= :ltc (:source (config state)))
                           (get-in state [:backend :input :ltc :open])
                           (get-in state [:backend :input :ltc :requests :line]))
                     (line-effects state)
                     {:state state})
    :timecode/ltc-listed (handle-ltc-listed event)
    :timecode/ltc-opened (handle-ltc-opened event)
    :timecode/ltc-closed (handle-ltc-closed event)
    {}))
