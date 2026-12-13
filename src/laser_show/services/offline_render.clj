(ns laser-show.services.offline-render
  "A cue played alone, away from the show clock, as the clock plays it: for
   the .ild export and the contact sheet (test-support.contact-sheet).

   - cue-ticks plays a cue from its top and gives what the clock would
     publish at each of a list of beats;
   - input-values is one read of the input store (the faders) for it;
   - sent-frame is one laser's frame of a tick as its engine makes it and
     its driver is sent it;
   - ilda-export! renders a cue for a laser at ilda/default-fps and writes
     it as an .ild file, a frame at a time (animation.ilda).

   Pure but for the input store's read and, outside ilda-export!, what a
   laser's stages report to backend.output-errors: nothing is published,
   dispatched or written."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.pulses :as pulses]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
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
  [state inputs global runs pulses zone-ctx rec]
  (let [bpm (ex/bpm state)
        render-ctx (frame-service/render-context-with-inputs state inputs global pulses zone-ctx)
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
  [state runtime inputs now-ms]
  (let [pulses (show-time/pulse-view runtime)
        beats (show-time/global-beats runtime)
        global (:global runtime)
        routing (rig/routing (rig/routing-inputs state))
        zone-ctx (frame-service/zone-ctx routing (zone-patterns/live-style state beats))
        {:keys [cues] :as rendered} (render state inputs global (show-time/active-runs state runtime) pulses zone-ctx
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

(defn- play!
  [state k beats inputs f]
  (let [k (cue-key k)
        cue (cue-of state k)
        _ (when-not (and (seq beats) (every? #(some-> (cue-timing/finite %) (>= 0.0)) beats))
            (throw (ex-info "beats: at least one, each a finite number, none negative" {:beats beats})))
        playing (played-alone state k)
        ms (ms-per-beat state cue)
        wanted (set (map double beats))]
    (loop [runtime (fresh-runtime state)
           [b & more] (seq (tick-beats beats ms))]
      (when (some? b)
        (let [now-ms (* (double b) ms)
              runtime (:runtime (show-time/step runtime playing nil now-ms))]
          (when (contains? wanted b)
            (f b (tick playing runtime inputs now-ms)))
          (recur runtime more))))))

(defn cue-ticks
  "The cue at playback key k in state (a grid cell [col row], a show's
   [:show id], or just its id), played alone from its top as the show clock
   plays it, at each of beats (the cue's beats, at its tempo, each finite
   and none negative): {beat snapshot}, what show-clock/tick! publishes
   for the preview and the engines to draw from: the rendered cues
   (:cues), the routing, each laser's frame-service/laser-frames
   (:composed), which the engines and the preview share,
   frame-service/preview-data as a delay (:preview), and what the engines
   read (:playing?, :projector-ctx, :engine-inputs), so
   multi-engine/projector-frame makes each laser's frame from it as from
   the clock's.

   The cue plays as a press or Play starts it; one that follows timecode
   or the CDJs as if started by hand, and no laser shows the test pattern
   or Identify instead. Show time is stepped as the clock steps it
   (show-time/step), every quarter beat (or less, so no step is over a
   second) from a fresh start; each tick is worked out as tick! works it
   out: the routing, the zone stage's context, the render, with inputs
   (an input-values read) for the faders. Pure: nothing is published,
   dispatched or written, and the step's reports are dropped. A render
   that throws throws here, where the clock would log it and draw nothing
   for it. Every tick is kept: ilda-export! keeps one at a time."
  [state k beats inputs]
  (let [ticks (volatile! (sorted-map))]
    (play! state k beats inputs (fn [b tick] (vswap! ticks assoc b tick)))
    @ticks))

(def ^:private dark-frame
  [[0.0 0.0 0.0 0.0 0.0]])

(defn sent-frame
  "Laser pid's frame of tick (a cue-ticks snapshot) as its engine makes it
   (multi-engine/projector-frame: calibrated, then clipped to its safety
   zone) and as its driver is sent it (frame-rules/sanitize-frame, cut to
   ilda/max-points). A tick it draws nothing in (nothing plays for it, a
   stage failed dark, or it isn't on) is one blanked point at the centre:
   an ILDA frame has at least one point (IDTF §4.2.6)."
  [pid tick]
  (let [frame (frame-rules/sanitize-frame (me/projector-frame pid tick) ilda/max-points)]
    (if (seq frame) frame dark-frame)))

(defn frame-beats
  "The beats, from 0, of the frames of the first beats beats of the cue at
   k in state at fps frames a second of its tempo: their seconds × fps of
   them, rounded, and at least one."
  [state k beats fps]
  (let [ms (ms-per-beat state (cue-of state (cue-key k)))
        n (max 1 (Math/round (/ (* (double beats) ms (double fps)) 1000.0)))
        step (/ 1000.0 (* (double fps) ms))]
    (mapv #(* step (double %)) (range n))))

(defn ilda-export!
  "Write the .ild file of laser projector playing the cue at key in state
   for its first beats beats (Q-PR-1-e ★ A), a piece at a time, by calling
   write! with each piece's bytes in order: ilda/file-start, then each
   frame's ilda/frame-section as soon as it is rendered, then
   ilda/file-end. The frames are the laser's as it is sent them
   (sent-frame) at ilda/default-fps, the rate a clip of it plays at once
   imported again, with inputs (an input-values read) for the faders, in
   format (5 or 1) under name (ilda/encode's opts). Only the frame being
   written is kept, so a long cue costs no more memory than a short one;
   together the pieces are ilda/encode's bytes of the same frames. The
   render reports nothing to backend.output-errors (without-reports): a
   stage that fails gives a dark frame, as on the wire, but the live
   lasers' error status is left as it is. Throws
   ex-info with a sentence when the file can't be written:
   ilda/file-start's (too many frames, a bad format) before rendering, and
   cue-ticks' when there's no cue at key; a render that throws throws
   here, after the pieces before it."
  [state {k :key :keys [projector beats] :as opts} inputs write!]
  (let [frame-at (frame-beats state k beats ilda/default-fps)
        n (count frame-at)
        encoding (select-keys opts [:format :name])
        i (volatile! 0)]
    (write! (ilda/file-start encoding n))
    (output-errors/without-reports
     (play! state k frame-at inputs
            (fn [_ tick]
              (write! (ilda/frame-section encoding n @i (sent-frame projector tick)))
              (vswap! i inc))))
    (write! (ilda/file-end encoding n))))
