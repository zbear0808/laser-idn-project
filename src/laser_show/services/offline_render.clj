(ns laser-show.services.offline-render
  "A cue played alone, away from the show clock, as the clock plays it: for
   the .ild export and the contact sheet (test-support.contact-sheet).

   - cue-ticks plays a cue from its top and gives what the clock would
     publish at each of a list of beats;
   - input-values is one read of the input store (the faders) for it;
   - sent-frames is one laser's frames of those ticks as its engine makes
     them and its driver is sent them;
   - ilda-export renders a cue for a laser at ilda/default-fps and encodes
     it as an .ild file (animation.ilda/encode).

   Pure but for the input store's read and what a laser's stages report to
   backend.output-errors: nothing is published, dispatched or written."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.pulses :as pulses]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.input.store :as store]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]))

(defn input-values
  "The input values a cue of state renders with now: one read of the input
   store, each fader looked up in state's macro map (faders/tick-inputs),
   as the show clock reads them for a tick."
  [state]
  (:input-values (faders/tick-inputs (store/get-all-continuous-values)
                                     (get-in state [:config :input :macro-map]))))

(defn- fresh-runtime
  [state]
  (assoc show-time/initial-runtime
         :t0-ns 0
         :applied (show-time/request-ids state)
         :pulses (pulses/seed (get-in state [:playback :pulses]))))

(defn- played-alone
  [state k]
  (let [state (-> state
                  (assoc-in [:playback :active-cues] {})
                  (update-in (shows/cue-path k) dissoc :timeline/chase)
                  (update :projector-ui dissoc :calibrating-projector-id :identify))
        run (random-uuid)]
    (if (shows/grid-cell? k)
      (playback/start-cue state (nth k 0) (nth k 1) {:run run})
      (update state :playback cue-timing/activate-cue k run {:timeline? true :start-beat 0.0}))))

(defn- tick-beats
  [beats ms-per-beat]
  (let [step (loop [s 0.25] (if (> (* s (double ms-per-beat)) 1000.0) (recur (/ s 2.0)) s))
        n (long (Math/floor (/ (double (apply max beats)) step)))]
    (into (sorted-set) (concat (map #(* step (double %)) (range (inc n))) (map double beats)))))

(defn- render
  [state input-values global runs pulses zone-ctx rec]
  (let [bpm (ex/bpm state)
        render-ctx (frame-service/render-context-with-inputs state input-values global pulses zone-ctx)
        pass (recording/open-pass-quiet state rec)]
    {:cues (mapv (fn [{:keys [cell run cue-chain] :as entry}]
                   (let [audition (shows/audition-at state cell)
                         {:keys [ctx] rc :render-ctx}
                         (frame-service/cue-render entry
                                                   (cond-> render-ctx
                                                     audition (assoc :audition audition)
                                                     (and pass (= cell (:key rec))) (assoc :pass pass))
                                                   bpm)]
                     {:cell cell
                      :run run
                      :zone-frames (frame-service/generate-frames-by-zone cue-chain ctx rc)}))
                 runs)
     :projector-ctx (when (seq runs)
                      (assoc (cue-timing/get-cue-timing-context (:cue-timing (first runs)) bpm)
                             :input-values (:input-values render-ctx)))}))

(defn- tick
  [state runtime input-values now-ms]
  (let [pulses (show-time/pulse-view runtime)
        beats (show-time/global-beats runtime)
        global (:global runtime)
        routing (rig/routing (rig/routing-inputs state))
        zone-ctx (frame-service/zone-ctx routing (zone-patterns/live-style state beats))
        {:keys [cues] :as rendered} (render state input-values global (show-time/active-runs state runtime) pulses zone-ctx
                                             (:recording runtime))
        composed (frame-service/laser-frames cues routing)]
    (assoc rendered
           :routing routing
           :playing? (boolean (get-in state [:playback :playing?]))
           :engine-inputs (me/engine-inputs state now-ms)
           :composed composed
           :preview (delay (frame-service/preview-data cues composed)))))

(defn- cue-key [k]
  (if (uuid? k) (shows/play-key k) k))

(defn- cue-of
  [state k]
  (or (shows/cue-at state k)
      (throw (ex-info (str "No cue at " (pr-str k)) {:key k}))))

(defn- ms-per-beat
  ^double [state cue]
  (/ 60000.0 (double (playback/cue-bpm cue (ex/bpm state)))))

(defn cue-ticks
  "The cue at playback key k in state (a grid cell [col row], a show's
   [:show id], or just its id), played alone from its top as the show clock
   plays it, at each of beats (the cue's beats, at its tempo): {beat
   snapshot}, what show-clock/tick! publishes for the preview and the
   engines to draw from: the rendered cues (:cues), the routing, each
   laser's frame-service/laser-frames (:composed), which the engines and
   the preview share, frame-service/preview-data as a delay (:preview),
   and what the engines read (:playing?, :projector-ctx, :engine-inputs),
   so multi-engine/projector-frame makes each laser's frame from it as
   from the clock's.

   The cue plays as a press or Play starts it; one that follows timecode
   or the CDJs as if started by hand, and no laser shows the test pattern
   or Identify instead. Show time is stepped as the clock steps it
   (show-time/step), every quarter beat (or less, so no step is over a
   second) from a fresh start; each tick is worked out as tick! works it
   out: the routing, the zone stage's context, the render, with
   input-values (input-values) for the faders. Pure: nothing is published,
   dispatched or written, and the step's reports are dropped. A render
   that throws throws here, where the clock would log it and draw nothing
   for it."
  [state k beats input-values]
  (let [k (cue-key k)
        cue (cue-of state k)
        _ (when-not (and (seq beats) (every? #(and (number? %) (<= 0 %)) beats))
            (throw (ex-info "beats: at least one, none negative" {:beats beats})))
        playing (played-alone state k)
        ms (ms-per-beat state cue)
        wanted (set (map double beats))]
    (loop [runtime (fresh-runtime state)
           [b & more] (seq (tick-beats beats ms))
           ticks (sorted-map)]
      (if (nil? b)
        ticks
        (let [now-ms (* (double b) ms)
              runtime (:runtime (show-time/step runtime playing nil now-ms))]
          (recur runtime more (cond-> ticks
                                (contains? wanted b) (assoc b (tick playing runtime input-values now-ms)))))))))

(def ^:private dark-frame
  [[0.0 0.0 0.0 0.0 0.0]])

(defn sent-frames
  "Laser pid's frame of each of ticks (cue-ticks' values, in order) as its
   engine makes it (multi-engine/projector-frame: calibrated, then clipped
   to its safety zone) and as its driver is sent it
   (frame-rules/sanitize-frame, cut to ilda/max-points). A tick it draws
   nothing in (nothing plays for it, a stage failed dark, or it isn't on)
   is one blanked point at the centre: an ILDA frame has at least one
   point (IDTF §4.2.6)."
  [pid ticks]
  (mapv (fn [snapshot]
          (let [frame (frame-rules/sanitize-frame (me/projector-frame pid snapshot) ilda/max-points)]
            (if (seq frame) frame dark-frame)))
        ticks))

(defn frame-beats
  "The beats, from 0, of the frames of length beats of the cue at k in
   state at fps frames a second of its tempo: length's seconds × fps of
   them, rounded, and at least one."
  [state k length fps]
  (let [ms (ms-per-beat state (cue-of state (cue-key k)))
        n (max 1 (Math/round (/ (* (double length) ms (double fps)) 1000.0)))
        step (/ 1000.0 (* (double fps) ms))]
    (mapv #(* step (double %)) (range n))))

(defn ilda-export
  "The .ild file of laser projector playing the cue at key in state for
   length beats (Q-PR-1-e ★ A): its frames as it is sent them
   (sent-frames) at ilda/default-fps, the rate a clip of it plays at once
   imported again, with input-values for the faders (input-values),
   encoded in format (5 or 1) under name (ilda/encode). Throws ex-info
   with a sentence when it can't be written: more frames than
   ilda/max-export-frames (before rendering any), encode's refusals, and
   cue-ticks' when there's no cue at key."
  ^bytes [state {:keys [key projector length input-values] fmt :format title :name}]
  (let [beats (frame-beats state key length ilda/default-fps)
        n (count beats)]
    (when (> n (long ilda/max-export-frames))
      (throw (ex-info (str n " frames are more than an ILDA file holds (" ilda/max-export-frames "): export fewer beats.")
                      {:reason :too-many-frames :frames n})))
    (let [ticks (cue-ticks state key beats input-values)]
      (ilda/encode (sent-frames projector (map #(get ticks (double %)) beats))
                   {:format fmt :name title}))))
