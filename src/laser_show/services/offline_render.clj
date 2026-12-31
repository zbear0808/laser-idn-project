(ns laser-show.services.offline-render
  "A cue played alone, away from the show clock, as the clock plays it: for
   the .ild export (ilda-export!) and the contact sheet. cue-ticks gives what
   the clock would publish at each beat; sent-frame is one laser's frame as
   its driver gets it. Pure but for the input store's read and, outside
   ilda-export!, the stages' reports to backend.output-errors."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.pulses :as pulses]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.input.store :as store]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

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
  [state k beat]
  (let [state (-> state
                  (assoc-in [:playback :active-cues] {})
                  (update-in (shows/cue-path k) dissoc :timeline/chase)
                  (update :projector-ui dissoc :calibrating-projector-id :identify))
        run (random-uuid)]
    (if (grid/cue-key? k)
      (playback/start-cue state k {:run run})
      (update state :playback cue-timing/activate-cue k run {:timeline? true :start-beat beat}))))

(defn- tick-beats
  [beats ms-per-beat]
  (let [step (double (loop [s 0.25] (if (> (* s (double ms-per-beat)) 1000.0) (recur (/ s 2.0)) s)))
        n (long (Math/floor (/ (double (apply max beats)) step)))]
    (into (sorted-set) (concat (map #(* step (double %)) (range (inc n))) (map double beats)))))

(defn- render
  [state inputs global runs pulses zone-ctx rec {:keys [presets chains play-opts]}]
  (let [bpm (ex/bpm state)
        render-ctx (assoc (frame-service/render-context-with-inputs state inputs global pulses zone-ctx)
                          :preset-memo presets
                          :chain-memo chains)
        recorded (recording/recorded-run state rec)]
    {:cues (mapv (fn [{:keys [cell run cue-chain] :as entry}]
                   (let [{:keys [audition soloed]} play-opts
                         {:keys [ctx automation] rc :render-ctx}
                         (frame-service/cue-render entry
                                                   (cond-> (recording/with-recorded-run render-ctx recorded cell)
                                                     audition (assoc :audition audition)
                                                     soloed (assoc :soloed soloed))
                                                   bpm)]
                     (cond-> {:cell cell
                              :run run
                              :zone-frames (frame-service/generate-frames-by-zone cue-chain ctx rc)}
                       automation (assoc :automation automation))))
                 runs)
     :projector-ctx (when (seq runs)
                      (assoc (cue-timing/get-cue-timing-context (:cue-timing (first runs)) bpm)
                             :input-values (:input-values render-ctx)))}))

(defn- tick
  [state runtime inputs now-ms opts]
  (let [pulses (show-time/pulse-view runtime)
        global (:global runtime)
        routing (rig/routing (rig/routing-inputs state))
        zone-ctx (zone-remap/routing-ctx routing)
        {:keys [cues] :as rendered} (render state inputs global (show-time/active-runs state runtime) pulses zone-ctx
                                             (:recording runtime) opts)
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

(defn play!
  "Play the cue at key k of state alone from its top and call (f beat tick) at each of
   beats (finite, none negative), in order: what the show clock would publish there,
   with the input values inputs. An f that returns a reduced stops it."
  [state k beats inputs f]
  (let [k (cue-key k)
        cue (cue-of state k)
        _ (when-not (and (seq beats) (every? #(when-let [d (cue-timing/finite %)] (>= (double d) 0.0)) beats))
            (throw (ex-info "beats: at least one, each a finite number, none negative" {:beats beats})))
        playing (played-alone state k 0.0)
        play-opts {:audition (shows/audition-at state k)}
        ms (ms-per-beat state cue)
        wanted (set (map double beats))]
    (loop [runtime (fresh-runtime state)
           kept nil
           [b & more] (seq (tick-beats beats ms))]
      (when (some? b)
        (let [now-ms (* (double b) ms)
              runtime (:runtime (show-time/step runtime playing {:input-values inputs} now-ms))]
          (if (contains? wanted b)
            (let [memo {:presets (frame-service/preset-memo (:presets kept))
                        :chains (frame-service/chain-memo (:chains kept))
                        :play-opts play-opts}]
              (when-not (reduced? (f b (tick playing runtime inputs now-ms memo)))
                (recur runtime {:presets (frame-service/preset-frames (:presets memo))
                                :chains (frame-service/chain-frames (:chains memo))}
                       more)))
            (recur runtime kept more)))))))

(defn still
  "The tick of show k standing at beat with play-opts (shows/play-opts), as Play from there starts
   it: past its end it stands at the end, and its loop doesn't move it. The grid's effects stand at
   their start. Reports nothing, its :composed and :preview neither; a render that throws throws here."
  [state k beat inputs play-opts]
  (let [k (cue-key k)
        _ (cue-of state k)
        standing (-> (played-alone state k beat)
                     (update :recording dissoc :session)
                     (update-in (shows/cue-path k) dissoc :loop)
                     (assoc-in [:playback :active-cues k :paused?] true))]
    (output-errors/without-reports
     (let [{:keys [runtime]} (show-time/step (fresh-runtime state) standing {:input-values inputs} 0.0)
           {:keys [cues composed] :as drawn} (tick standing runtime inputs 0.0
                                                   {:presets (frame-service/preset-memo nil)
                                                    :chains (frame-service/chain-memo nil)
                                                    :play-opts play-opts})
           composed (update-vals composed #(delay (output-errors/without-reports @%)))]
       (assoc drawn
              :composed composed
              :preview (delay (output-errors/without-reports (frame-service/preview-data cues composed))))))))

(defn cue-ticks
  "{beat snapshot} for the cue at playback key k in state, played alone
   from its top as show-clock/tick! would publish it at each of beats
   (finite, none negative). Pure; a render that throws throws here."
  [state k beats inputs]
  (let [ticks (volatile! (sorted-map))]
    (play! state k beats inputs (fn [b tick] (vswap! ticks assoc b tick)))
    @ticks))

(def dark-frame
  "One blanked centre point: the frame of an export where nothing is drawn."
  (let [b (frame/builder 1)]
    (.add b 0.0 0.0 0.0 0.0 0.0)
    (.build b)))

(defn sent-frame
  "Laser pid's frame of tick (a cue-ticks snapshot) as its driver is sent
   it: calibrated, clipped, sanitized and cut to ilda/max-points. One blanked
   centre point when it draws nothing (IDTF §4.2.6: at least one point)."
  [pid tick]
  (let [frame (frame-rules/sanitize-frame (me/projector-frame pid tick) ilda/max-points)]
    (if (frame/any-points? frame) frame dark-frame)))

(defn frame-beats
  "The beats, from 0, of the frames of the first beats beats of the cue at
   k in state at fps frames a second of its tempo: their seconds × fps of
   them, rounded, and at least one."
  [state k beats fps]
  (let [ms (ms-per-beat state (cue-of state (cue-key k)))
        n (max 1 (Math/round (/ (* (double beats) ms (double fps)) 1000.0)))
        step (/ 1000.0 (* (double fps) ms))]
    (mapv #(* step (double %)) (range n))))

(defn lit?
  "Is any point of frame lit?"
  [frame]
  (boolean (some #(not (frame/blanked-at? frame %)) (range (frame/n frame)))))

(defn ilda-export!
  "Write the .ild file of laser projector playing the cue at key for its first beats, piece by
   piece through write!, at ilda/default-fps; reports nothing. Returns why its calibration left no
   frame lit (multi-engine/calibration-failure), else nil. Throws ex-info with a sentence."
  [state {k :key :keys [projector beats] :as opts} inputs write!]
  (let [frame-at (frame-beats state k beats ilda/default-fps)
        n (count frame-at)
        encoding (select-keys opts [:format :name])
        i (volatile! 0)
        lit (volatile! false)
        why-dark (volatile! nil)]
    (write! (ilda/file-start encoding n))
    (output-errors/without-reports
     (play! state k frame-at inputs
            (fn [_ tick]
              (let [frame (sent-frame projector tick)]
                (write! (ilda/frame-section encoding n @i frame))
                (vswap! i (fn [n] (inc (long n))))
                (when-not (or @lit (vreset! lit (lit? frame)) @why-dark)
                  (vreset! why-dark (me/calibration-failure projector tick)))))))
    (write! (ilda/file-end encoding n))
    (when-not @lit @why-dark)))
