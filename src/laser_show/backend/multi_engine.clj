(ns laser-show.backend.multi-engine
  "Builds one streaming engine per projector, with a frame provider that
   takes the projector's frame composed from the tick's snapshot
   (show-time/latest), applies its calibration and clips it to its safety
   zone, on the engine's thread; dark while backend.dark-latch is engaged. No
   engine reads app state. Starting and stopping is output-runtime's."
  (:require [clojure.tools.logging :as log]
            [clojure.string :as str]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.dev-config :as dev-config]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.point-budget :as point-budget]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.test-pattern :as test-pattern]
            [laser-show.animation.warp :as warp]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.animation.frames :as frames]
            [laser-show.output.driver :as driver]
            [laser-show.output.fields :as fields]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.routing.rig :as rig]))

(def ^:private routing-log-counter (atom 0))
(def ^:const ROUTING_LOG_INTERVAL 300)

(defn- find-grid-warp-mesh
  ([items effect-id] (find-grid-warp-mesh items effect-id 0))
  ([items effect-id ^long depth]
   (when (and (sequential? items) (<= depth (long chains/max-nesting-depth)))
     (reduce (fn [_ item]
               (when (map? item)
                 (cond
                   (and (= effect-id (:id item)) (= :grid-warp (:effect-id item)))
                   (reduced (warp/read-mesh (get-in item [:params :mesh])))

                   (and (chains/group? item) (< depth (long chains/max-nesting-depth)))
                   (when-some [found (find-grid-warp-mesh (:items item) effect-id (inc depth))]
                     (reduced found)))))
             nil
             items))))

(defn- calibration-grid
  [state calibrating]
  (when calibrating
    (let [warp-grids (get-in state [:projector-ui :calibration-warp-grid])]
      (when-let [effect-id (when (map? warp-grids) (get warp-grids calibrating))]
        (when-let [{:keys [cols rows]} (find-grid-warp-mesh
                                        (get-in state [:chains :projector-effects calibrating :items])
                                        effect-id)]
          [cols rows])))))

(defn engine-inputs
  "What the engines take from app state for one tick, from state, the
   tick's one read (show-clock/tick!), and wall-ms, the tick's wall clock:
   {:projectors (each laser's safety zone) :projector-effects (each laser's
   calibration chain) :calibrating :brightness :calibration-grid ([cols rows]
   when calibrating with a Grid Warp test pattern selected, else nil)
   :identify {id until-ms} :estop? :wall-ms :lead-ms (this computer's)}. The
   maps are state's own (the very :projector-effects the routing's Decimate
   budgets come from, rig/routing-inputs), so a frame's chain, zone and budget
   are one state's. The test pattern's :brightness is clamped as the handler
   clamps it (test-pattern/clamp-brightness), so state written around the
   handler can't make the pattern brighter; one that isn't a finite number is
   nil, and the pattern then fails dark (guard-safety). Pure."
  [state wall-ms]
  (let [brightness (get-in state [:projector-ui :calibration-brightness]
                           (:calibration-brightness domains/projector-ui-initial))
        calibrating (get-in state [:projector-ui :calibrating-projector-id])]
    {:projectors (:projectors state)
     :projector-effects (get-in state [:chains :projector-effects])
     :calibrating calibrating
     :brightness (some-> (cue-timing/finite brightness) test-pattern/clamp-brightness)
     :calibration-grid (calibration-grid state calibrating)
     :identify (get-in state [:projector-ui :identify])
     :estop? (boolean (get-in state [:vibe-runtime :estop?]))
     :lead-ms (ex/computer-lead-ms state)
     :wall-ms wall-ms}))

(defn- unknown-in
  [chain]
  (filterv #(nil? (effects/get-effect (:effect-id %))) chain))

(defn- unknown-calibration
  [items]
  (unknown-in (chains/flatten-chain items)))

(defn- unknown-calibration-message
  [unknown]
  (str "Its calibration uses an effect this version doesn't have: "
       (str/join ", " (distinct (map (comp pr-str :effect-id) unknown)))
       ", so it stays dark"))

(defn- chain-of-maps?
  [items]
  (and (sequential? items)
       (reduce (fn [_ item]
                 (if (and (map? item)
                          (or (not (chains/group? item))
                              (not (chains/item-enabled? item))
                              (chain-of-maps? (:items item))))
                   true
                   (reduced false)))
               true items)))

(defn- chain-of
  [calibration]
  (when (some? calibration)
    (let [items (when (map? calibration) (:items calibration))]
      (if (chain-of-maps? items)
        items
        (throw (ex-info (str "what is saved isn't a list of effects. Remove the laser and add it again,"
                             " then draw its safety zone again: that goes too")
                        {}))))))

(defn- calibration-error
  [calibration]
  (try
    (when-let [unknown (seq (unknown-calibration (chain-of calibration)))]
      (unknown-calibration-message unknown))
    (catch Throwable e
      (str "Its calibration can't be read: " (output-errors/message e)))))

(defn config-errors
  "What laser id's settings say keeps it dark, keyed as in output-errors' snapshot: [:safety id]
   for a zone normalize can't read, [:projector-effects id] for a saved calibration that isn't
   {:items [effect or group …]} (nil is none) or has an effect no registered one has. Pure."
  [zone calibration id]
  (let [zone-error (try (safety/normalize zone) nil
                        (catch Exception e (ex-message e)))
        chain-error (calibration-error calibration)]
    (cond-> {}
      zone-error (assoc [:safety id] {:message zone-error})
      chain-error (assoc [:projector-effects id] {:message chain-error}))))

(deftype ^:private ChainFailed [why unknown?])

(defn- chain-failed?
  [out]
  (instance? ChainFailed out))

(defn- chain-threw
  [e]
  (ChainFailed. (ex-info (str "Its calibration failed, so it stays dark: " (output-errors/message e)) {} e)
                false))

(defn- chain-failed
  [{:keys [instances failed error]}]
  (let [unknown (unknown-in instances)]
    (cond
      (seq unknown) (ChainFailed. (unknown-calibration-message unknown) true)
      (seq failed) (ChainFailed. (str "Its calibration failed at "
                                      (str/join ", " (distinct (map effects/effect-name failed)))
                                      ", so it stays dark")
                                 false)
      :else (chain-threw error))))

(defn- run-chain
  [frame calibration timing-ctx]
  (try
    (let [items (chain-of calibration)]
      (if (seq items)
        (let [{:keys [out clean?] :as run} (effects/chain-run frame {:effects items} timing-ctx)]
          (if clean?
            (doto out frame/n)
            (chain-failed run)))
        frame))
    (catch Throwable e
      (chain-threw e))))

(defn- report-chain-failed!
  [projector-id ^ChainFailed failed]
  (when (or (not (.-unknown? failed)) (seq (output-errors/failures)))
    (output-errors/report! [:projector-effects projector-id] (.-why failed))))

(defn- calibrate
  [frame projector-id calibration timing-ctx]
  (let [out (run-chain frame calibration timing-ctx)]
    (if (chain-failed? out)
      (report-chain-failed! projector-id out)
      (output-errors/ok! [:projector-effects projector-id]))
    out))

(defn- apply-projector-effects
  [frame projector-id calibration timing-ctx]
  (let [out (calibrate frame projector-id calibration timing-ctx)]
    (if (chain-failed? out) [] out)))

(defn- calibration-of
  [inputs projector-id]
  (get-in inputs [:projector-effects projector-id]))

(defn- composed-frame
  [snapshot projector-id]
  (some-> (get (:composed snapshot) projector-id) deref))

(defn calibration-failure
  "Why laser projector-id's calibration darkens the frame snapshot composed for it, as its card
   says it; nil when it doesn't, or nothing is composed there. Runs the calibration again."
  [projector-id snapshot]
  (when-some [frame (:frame (composed-frame snapshot projector-id))]
    (let [out (run-chain frame (calibration-of (:engine-inputs snapshot) projector-id) (:projector-ctx snapshot))]
      (when (chain-failed? out)
        (output-errors/message (.-why ^ChainFailed out))))))

(defn- stalled
  [snapshot now-ns now-wall-ms]
  (ex-info "Show clock stalled"
           {:stale-ms (show-time/snapshot-age-ms snapshot now-ns now-wall-ms)}))

(defn- stamp
  [snapshot request frame]
  (with-meta frame (merge (select-keys snapshot [:tick :at-ns])
                          (select-keys request [:present-at-ns :point-budget]))))

(defn- fill
  [request frame]
  (point-budget/fill frame (:point-budget request) (:max-points request)))

(defn- guard-safety
  [inputs projector-id snapshot request f]
  (try
    (let [zone (safety/normalize (get-in inputs [:projectors projector-id :safety]))
          out (safety/apply-safety zone (fill request (f zone)))]
      (output-errors/ok! [:safety projector-id])
      (stamp snapshot request out))
    (catch Throwable e
      (output-errors/report! [:safety projector-id] e)
      (stamp snapshot request []))))

(defn- test-pattern-mode
  [inputs projector-id]
  (let [until (get-in inputs [:identify projector-id])
        now-ms (:wall-ms inputs)]
    (cond
      (and until now-ms (< (long now-ms) (long until)))
      (if (test-pattern/identify-on? now-ms until) :identify-on :identify-off)

      (= projector-id (:calibrating inputs))
      :calibrate)))

(defn- test-pattern-frame
  [inputs projector-id snapshot request pattern]
  (let [brightness (:brightness inputs)
        grid (when (= :calibrate pattern) (:calibration-grid inputs))]
    (guard-safety inputs projector-id snapshot request
                  (fn [zone]
                    (let [layer (if (some? grid)
                                  (test-pattern/warp-grid-layer brightness grid)
                                  (test-pattern/content-layer brightness))
                          content (calibrate layer projector-id
                                             (calibration-of inputs projector-id) (:projector-ctx snapshot))]
                      (if (chain-failed? content)
                        []
                        (frames/concatenate-frames
                         [(test-pattern/hold-to-ceiling content) (test-pattern/safety-layer zone brightness)])))))))

(declare show-frame)

(defn- undrawn
  [projector-id frame]
  (when (output-errors/failing?)
    (output-errors/ok! [:safety projector-id])
    (output-errors/ok! [:projector-effects projector-id]))
  frame)

(defn projector-frame
  "Laser projector-id's frame of snapshot, a tick the show clock published
   (show-time/latest) or one offline-render/cue-ticks made: nil when the
   tick's :engine-inputs don't have the laser; dark ([]) under E-STOP
   with a test pattern, or between Identify's flashes; its test pattern
   while it calibrates or is identified; else, while the tick plays, its
   composed frame through its calibration and then its safety zone
   (guard-safety: [] when that fails), or nil when it composes nothing.
   Either is dark when an effect of its calibration that is on fails or isn't
   registered, or the calibration throws or can't be read.
   What its engine sends, before its driver's sanitizer. No snapshot, a
   tick without the laser, a show not playing, or E-STOP over the test
   pattern clears what the laser's last drawn frame reported
   ([:safety :projector-effects] of id). Identify's dark flash
   and a playing tick that composes nothing for the laser keep it: the
   next flash, or the next tick that reaches the laser, reports it again.
   A buffered driver's request {:point-budget :present-at-ns :max-points}
   repeats the frame whole up to the budget (point-budget/fill) before the
   safety zone, and stamps the frame with its :present-at-ns and
   :point-budget."
  ([projector-id snapshot]
   (projector-frame projector-id snapshot nil))
  ([projector-id snapshot request]
   (let [inputs (:engine-inputs snapshot)]
     (if-not (contains? (:projectors inputs) projector-id)
       (undrawn projector-id nil)
       (let [pattern (test-pattern-mode inputs projector-id)]
         (cond
           (and pattern (:estop? inputs)) (undrawn projector-id (stamp snapshot request []))
           (= :identify-off pattern) (stamp snapshot request [])
           pattern (test-pattern-frame inputs projector-id snapshot request pattern)
           (:playing? snapshot) (show-frame inputs projector-id snapshot request)
           :else (undrawn projector-id nil)))))))

(defn- show-frame
  [inputs projector-id snapshot request]
  (let [routing (:routing snapshot)
        {guarded :frame record :fit :keys [regions no-room?]}
        (if (some? (:composed snapshot))
          (composed-frame snapshot projector-id)
          (frame-service/laser-frame (:cues snapshot) routing projector-id))
        log-count (swap! routing-log-counter inc)]
    (when (and (dev-config/idn-stream-logging?)
               (zero? (mod log-count ROUTING_LOG_INTERVAL)))
      (log/debug (format "Zone routing [%s]: active-cues=%d, guarded-points=%s, regions=%s"
                         projector-id
                         (count (:cues snapshot))
                         (if guarded (count guarded) "nil")
                         regions)))
    (when guarded
      (let [decimate-budget (get-in routing [:outputs projector-id :decimate-budget])
            calibrated (volatile! nil)
            calibration (calibration-of inputs projector-id)
            out (guard-safety inputs projector-id snapshot request
                              (fn [_] (vreset! calibrated (apply-projector-effects guarded projector-id calibration
                                                                                   (:projector-ctx snapshot)))))
            record (cond-> record
                     @calibrated (fit-guard/recount (count @calibrated))
                     (and @calibrated decimate-budget) fit-guard/drawn)]
        (vary-meta out assoc :fit (cond-> (assoc record :regions regions)
                                    no-room? (assoc :no-room? true)))))))

(def ^:private latched-frame
  (with-meta [] {:latched? true}))

(defn- create-projector-frame-provider
  [projector-id]
  (let [smoothed (volatile! nil)]
    (fn provide
      ([] (provide nil))
      ([request]
       (if (dark-latch/engaged?)
         latched-frame
         (try
           (let [snapshot (show-time/latest)
                 _ (when snapshot
                     (let [now (System/nanoTime)
                           wall (System/currentTimeMillis)]
                       (when (show-time/stale? snapshot now wall)
                         (throw (stalled snapshot now wall)))))
                 frame (projector-frame projector-id snapshot request)
                 fit (vreset! smoothed (fit-guard/smooth @smoothed (:fit (meta frame))))
                 frame (cond-> frame fit (vary-meta assoc :fit fit))]
             (output-errors/ok! [:provider projector-id])
             frame)
           (catch Throwable e
             (output-errors/report! [:provider projector-id] e)
             (vreset! smoothed nil)
             nil)))))))

(defn lead-ms-of
  "A fn of no args: projector-id's lead in ms from the newest snapshot, read live: the laser's own
   :lead-ms, else this computer's (engine-inputs), else, with no snapshot yet, fields/lead-ms's :default.
   Where a rig file's :lead-ms enters the engine: a bad value is none."
  [projector-id]
  (fn []
    (let [inputs (:engine-inputs (show-time/latest))]
      (or (fields/clamp-lead-ms (get-in inputs [:projectors projector-id :lead-ms]))
          (:lead-ms inputs)
          (:default fields/lead-ms)))))

(defn create-engine-for-projector
  "An unstarted streaming engine for projector, through its driver at
   scan-rate/of-projector; nil for an IDN projector with an invalid host.
   Throws an ex-info with :driver when driver/projector-config can't build it."
  [projector-id projector]
  (let [[driver-id config] (driver/projector-config projector)
        host (:host config)]
    (when (or (not= :idn driver-id) (rig/idn-host? host))
      (let [output-driver (driver/lookup! driver-id)
            frame-provider (create-projector-frame-provider projector-id)]
        (log/info (format "Creating engine for %s -> %s %s"
                          projector-id driver-id (pr-str (dissoc config :output-config))))
        (se/create-driver-engine output-driver config frame-provider
                                 :id projector-id
                                 :scan-rate (scan-rate/of-projector output-driver (:scan-rate projector))
                                 :frame-signal show-time/frame-signal
                                 :lead-ms-of (lead-ms-of projector-id))))))
