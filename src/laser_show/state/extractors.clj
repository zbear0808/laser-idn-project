(ns laser-show.state.extractors
  "Pure reads of the raw state map, each taking state first: for backends
   with (state/get-raw-state), and for subs through fx/sub-val, e.g.
   (fx/sub-val context ex/bpm)."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(defn- config [state]
  (:config state))

(defn window-config [state]
  (:window (config state)))

(defn- timing [state]
  (:timing state))

(defn bpm
  "The tempo: [:timing :bpm] when finite and positive, else
   cue-timing/default-bpm (AGENTS.md, Bad values); the one read of it."
  ^double [state]
  (or (cue-timing/tempo (:bpm (timing state))) cue-timing/default-bpm))

(defn- playback [state]
  (:playback state))

(defn playing? [state]
  (:playing? (playback state)))

(defn blackout?
  "Is BLACKOUT on ([:vibe-runtime :blackout?])? Then nothing lights: the
   transport stays stopped and a start waits with the held cues."
  [state]
  (true? (get-in state [:vibe-runtime :blackout?])))

(defn active-cues
  "Get the map of active cues: {key intent}, a key a grid cell [col row] or
   a show [:show id] (timeline.shows/play-key)."
  [state]
  (or (:active-cues (playback state)) {}))

(defn resync-rate
  "Get the phase resync rate (beats to reach ~63% correction)."
  [state]
  (:resync-rate (playback state)))

(defn- grid [state]
  (:grid state))

(defn grid-size [state]
  (:size (grid state)))

(defn- ui [state]
  (:ui state))

(defn active-tab [state]
  (:active-tab (ui state)))

(defn clipboard [state]
  (:clipboard (ui state)))

(defn dialogs [state]
  (:dialogs (ui state)))

(defn- backend [state]
  (:backend state))

(defn link-data [state]
  (:link (backend state)))

(defn link-sync-enabled?
  "Is Link currently allowed to set the app tempo? The BPM-sync preference
   is kept when Link itself is turned off."
  [state]
  (let [{:keys [link-enabled? sync-enabled?]} (link-data state)]
    (and link-enabled? sync-enabled?)))

(defn following-midi-clock?
  "Is the BPM following an incoming MIDI Clock ([:config :midi
   :clock-follow?])?"
  [state]
  (true? (get-in state [:config :midi :clock-follow?])))

(defn tempo-followed?
  "Does a device set the BPM (Link sync or MIDI Clock), so the BPM field and
   tap tempo do nothing?"
  [state]
  (or (link-sync-enabled? state) (following-midi-clock? state)))

(defn project [state]
  (:project state))

(defn project-dirty? [state]
  (:dirty? (project state)))
