(ns laser-show.vibes.rotation
  "Auto-advance: while on, the vibe that plays is :active for :seconds, then
   :armed, and moves to the next at a phrase gap or a FLASH release; a VIBE
   hold locks it. Pure: the show clock asks due each tick and reports it at
   most every report-interval-ms; the engine asks again before it acts."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.vibes.library :as library]))

(def ^:private defaults (get-in library/empty-library [:settings :rotation]))

(defn auto?
  "Is auto-advance on: the Perform tab's switch ([:vibe-runtime :auto?])
   once it has been used, else the saved :mode."
  [state]
  (let [switch (-> state :vibe-runtime :auto?)]
    (if (nil? switch)
      (= :auto (or (-> state :config :vibes :settings :rotation :mode) (:mode defaults)))
      (boolean switch))))

(defn- setting
  ^double [rotation-settings k]
  (cue-timing/finite-or (get rotation-settings k) (get defaults k)))

(defn seconds
  "How long a vibe plays before the rotation is armed, in seconds."
  ^double [state]
  (setting (-> state :config :vibes :settings :rotation) :seconds))

(defn- key-down?
  [state]
  (let [pulses (-> state :playback :pulses)]
    (boolean (or (pos? (count (-> state :vibe-runtime :held)))
                 (-> pulses :hit :held?)
                 (-> pulses :accent :held?)
                 (-> pulses :flash :held?)))))

(defn- turning?
  [state]
  (let [{:keys [current entered-at rotation estop? blackout?]} (:vibe-runtime state)
        vibes (-> state :config :vibes)]
    (and (some? current)
         (number? entered-at)
         (not estop?)
         (not blackout?)
         (not (identical? :locked rotation))
         (some? (get (:library vibes) current))
         (< 1 (count (:order vibes)))
         (auto? state))))

(defn may-advance?
  "Would the vibe change now if it were up to the keys: armed, turning and
   no key down (a FLASH release asks, after the release)."
  [state]
  (and (identical? :armed (-> state :vibe-runtime :rotation))
       (turning? state)
       (not (key-down? state))))

(defn due
  "nil, or the show clock's {:event/type :vibe/arm :from id} once the vibe
   has played its :seconds, or armed, :vibe/advance :reason :gap at a phrase
   gap. Allocates nothing when nothing is due."
  [state now-ms bpm]
  (when (turning? state)
    (let [{:keys [current entered-at rotation last-hit-at]} (:vibe-runtime state)
          rotation-settings (-> state :config :vibes :settings :rotation)
          now (double now-ms)]
      (if (identical? :armed rotation)
        (when (and (not (key-down? state))
                   (or (nil? last-hit-at)
                       (>= (- now (double last-hit-at))
                           (* (setting rotation-settings :pause-beats) (/ 60000.0 (double bpm))))))
          {:event/type :vibe/advance :reason :gap :from current})
        (when (>= (- now (double entered-at)) (* 1000.0 (setting rotation-settings :seconds)))
          {:event/type :vibe/arm :from current})))))
