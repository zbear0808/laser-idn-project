(ns laser-show.services.frame-service
  "Frame service: renders cues into frames.
   
   This service:
   - Renders a cue chain into frames by target (generate-frames-by-zone)
   - Applies effects from the effects grid and per-preset effects
   - Builds what the preview shows from a tick's rendered cues (preview-data)
   - Generates calibration frames for projector calibration mode
   
   The show clock (services/show_clock.clj) calls it once per playing cue per
   tick, with the cue's timing context and the tick's render context
   (render-context-with-inputs), made once per tick; the engines and the
   preview take their frames from that tick.
   
   Cue Chain Support:
   - Cue chains are sequential lists of presets
   - Each preset can have its own parameters and effect chain
   - Presets render one after another in time
   
   Calibration Mode:
   - The test pattern (animation/test_pattern.clj) is made by the engine
     (backend/multi_engine.clj projector-frame), not here: only the calibrating
     or identified projector shows it, its grid through the corner pin and its
     safety outline on top
   
   Performance Note:
   - All collection operations use eager evaluation (vec, mapv, filterv, keepv)
   - Lazy sequences avoided in frame generation hot paths"
  (:require [laser-show.state.core :as state]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.types :as t]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.util :as u]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-effects :as ze]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.state.extractors :as ex]
            [laser-show.input.store :as input-store]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.pulses :as pulses]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.vibes.faders :as faders]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.zone]))


;; Frame Generation


;; NOTE: App state here is a snapshot, read when a frame is due, not a
;; subscription. The show clock samples it once per tick and passes the
;; tick's render inputs (render-context-with-inputs); the two-argument
;; generate-frames-by-zone samples them itself (state/get-raw-state, the
;; input store, the show clock: render-context).

(defn get-active-global-effects
  "The active point effects of the effects grid in state, as one effect
   chain, or nil if there are none; without the cells in except (a set), if
   given. Its zone patterns and Map cycles aren't point effects
   (get-active-zone-effects, the show clock's cycle).
   
   Performance: Uses eager collection operations to avoid lazy evaluation overhead."
  ([state] (get-active-global-effects state nil))
  ([state except]
   (let [effect-chains (get-in state [:chains :effect-chains] {})]
     (when (seq effect-chains)
       (let [active-effects (effects/point-effects
                             (if (empty? except)
                               (into []
                                     (comp (filter :active?)
                                           (mapcat :items))
                                     (vals effect-chains))
                               (into []
                                     (comp (filter (fn [[cell chain]] (and (:active? chain) (not (contains? except cell)))))
                                           (mapcat (comp :items val)))
                                     effect-chains)))]
         (when (seq active-effects)
           {:effects active-effects}))))))

(defn get-active-zone-effects
  "The effects grid's zone patterns that run (zones plan Z5, 07 §4.4):
   [{:cell :effect} …], each enabled one (:apply-zones) in a cell that is
   on, in reading order: row, then column, then chain order (vibe Phase 8
   §7, probe v24), so the order never depends on the grid map's."
  [state]
  (into []
        (for [[cell chain] (sort-by (fn [[[col row]]] [row col]) (get-in state [:chains :effect-chains]))
              :when (:active? chain)
              fx (chains/flatten-chain (:items chain))
              :when (:apply-zones (effects/get-effect (:effect-id fx)))]
          {:cell cell :effect fx})))

(defn show-grid
  "The effects grid as the frames of a show that plays its own recorded
   look get it (04 §7.5, R-8): {:live-cells :global-effects}, the point
   chain without the live FX set's cells ([:vibe-runtime :fx-on]) but a
   cell holding a Master (faders/holds-master?), which is never left out
   (S-3). The FX set's zone patterns and Map cycles stay on the show's
   frames, as on every cue's, so a replay never reaches more places than
   live (S-1; widening them waits for P3 and the owner's yes). :live-cells
   are the cells on whose point effects still apply there: a show's FX
   item for one of them is left out, so a cell applies at most once."
  [state]
  (let [chains (get-in state [:chains :effect-chains] {})
        except (into #{} (remove #(faders/holds-master? (get chains %))) (get-in state [:vibe-runtime :fx-on]))]
    {:live-cells (into #{} (keep (fn [[cell chain]] (when (and (:active? chain) (not (contains? except cell))) cell))) chains)
     :global-effects (get-active-global-effects state except)}))

(defn zone-ctx
  "What every cue's zone stage shares in one tick (zones plan Z5): the
   rig's refs and lasers from the tick's routing (zone-remap/routing-ctx)
   and the pattern pads' live style (nil As set, :off, a style)."
  [routing live-style]
  (assoc (zone-remap/routing-ctx routing) :live-style live-style))

(defn- state-zone-ctx
  "zone-ctx from app state alone, for a render the show clock didn't set
   up: the rig's routing, the pads' style at beats."
  [state beats]
  (zone-ctx (rig/routing (rig/routing-inputs state nil)) (zone-patterns/live-style state beats)))

(defn render-context-with-inputs
  "What every cue's render in one tick shares. The show clock makes it once
   per tick, from the tick's app state, input values, global clock and
   presses (show-time/pulse-view, nil without) and what the zone stage
   reads (zone-ctx):
   - :input-values: input-values, used as they are, so already as the Fader
     modulators read them: the input store's values and each fader's at
     [:macro slot] (vibes.faders/tick-inputs, the clock's, which its Map
     cycle reads too; render-context makes them from the store's own);
   - :pulses: the presses, which the clock puts on each cue's timing context;
   - :global-effects: the effects grid's active point chain in state, or nil;
   - :zone-effects: its zone patterns that run, in reading order
     (get-active-zone-effects), and :zone-ctx, what their stage reads of the
     tick (zone-ctx: the clock's, from its routing, else app state's);
   - :column-targets and :show-target: the grid columns' default targets and
     the show's (zones plan Z4); each cue's render takes its column's
     (:column-target, show-clock's render-cue);
   - :global-ctx: the global clock's timing context, with the input values
     and the presses, at the global BPM. Each cue's render puts its own tempo
     on it, so a timeline with a locked tempo runs the global effects at that
     tempo;
   - :show-grid: a delay of show-grid, forced by the first show of the tick
     that plays its own look (cue-render)."
  [state input-values global-clock pulses zone-ctx]
  {:input-values input-values
   :show-grid (delay (show-grid state))
   :pulses pulses
   :column-targets (get-in state [:grid :column-targets])
   :show-target (get-in state [:config :default-target])
   :global-effects (get-active-global-effects state)
   :zone-effects (get-active-zone-effects state)
   :zone-ctx zone-ctx
   :global-ctx (assoc (cue-timing/get-global-timing-context global-clock (ex/bpm state))
                      :input-values input-values
                      :pulses pulses)})

(defn render-context
  "render-context-with-inputs from the input store's own values
   (input-values), each fader's added at [:macro slot] from the control
   learned for it now ([:config :input :macro-map], vibes.faders/
   with-faders), never a stored copy; without pulses, none; without
   zone-ctx, what the zone stage reads from app state's routing at
   global-clock's beats. For a render the show clock didn't set up (the
   two-argument generate-frames-by-zone)."
  ([state input-values global-clock]
   (render-context state input-values global-clock nil))
  ([state input-values global-clock pulses]
   (render-context state input-values global-clock pulses
                   (state-zone-ctx state (double (or (:effective-beats global-clock) 0.0)))))
  ([state input-values global-clock pulses zone-ctx]
   (render-context-with-inputs state (faders/with-faders input-values (get-in state [:config :input :macro-map]))
                               global-clock pulses zone-ctx)))

;; Cue Chain Rendering
;;
;; Cue chains render ALL enabled presets simultaneously, not sequentially.
;; This is achieved by:
;; 1. Rendering each preset/group recursively
;; 2. Applying effects at each level (preset effects, then group effects)
;; 3. Concatenating all point sequences with blanking points between them
;; 4. The galvo will draw all shapes rapidly, creating persistence of vision
;;
;; Timeline Support:
;; Items and effects may have :timeline/start and :timeline/duration (in beats).
;; If present, they only render when effective-beats is within [start, start+duration).
;; If absent, they default to "always on" (backward compatible).
;;
;; Effect Pipeline: Preset Effects → Group Effects → Concatenate → Grid Effects
;;
;; For IDN output, the combined points are sent as a single frame.
;; For preview, we display all shapes at once.

(defn- render-preset-instance
  "Render a single preset instance with its parameters.
   Generates a frame directly from the preset generator."
  [preset-instance]
  (let [{:keys [preset-id params]} preset-instance]
    (if (seq params)
      (presets/generate-frame-with-params preset-id params)
      (presets/generate-frame preset-id))))

(defn- window-beats
  "The beat position clip/effect windows are tested against. Defaults to
   :effective-beats; generate-frames-by-zone sets :window-beats so a looping
   cue's windows see the same loop region as its playhead (TL-25)."
  ^double [timing-ctx]
  (double (or (:window-beats timing-ctx) (:effective-beats timing-ctx 0.0))))

(defn- wrap-into-loop
  "Wrap beats into an enabled loop region [start, start + duration)."
  [beats {:keys [enabled? start duration]}]
  (let [beats (double beats)
        start (double (or start 0.0))
        duration (double (or duration 0.0))]
    (if (and enabled? (pos? duration) (>= beats (+ start duration)))
      (+ start (mod (- beats start) duration))
      beats)))

(defn- apply-item-effects
  "Apply an item's (preset, group or track) effect chain to a frame, at
   timing-ctx. Effects with :timeline/start and :timeline/duration are
   filtered so only those active at the current beat position are applied."
  [frame item timing-ctx]
  (let [current-beats (window-beats timing-ctx)
        item-effects (->> (:effects item [])
                          (filterv #(model/active-at? % current-beats)))]
    (if (seq item-effects)
      (try
        (let [out (effects/apply-effect-chain frame {:effects item-effects} timing-ctx)]
          (output-errors/ok! [:item-effects (:id item)])
          out)
        (catch Throwable e
          (output-errors/report! [:item-effects (:id item)] e)
          frame))
      frame)))

(def ^{:arglists '([frames])
       :doc "Concatenate multiple frames with blanking points between them.
   Returns a frame (vector of points) or nil. (animation.frames, where the
   routing can reach it.)"}
  concatenate-frames
  frames/concatenate-frames)

(defn- render-item-tree-by-zone
  "Render a cue chain item (preset or group) partitioned by target (zones
   plan Z4): {target frame}, the keys targets in normal form. Applies
   effects at each level (preset effects on presets, group effects on each
   of a group's targets' frames).
   
   Args:
   - item: A preset or group map
   - parent: the resolution of the group it is in, as its children see it
     (routing.targets/inherited), or nil at the top
   - timing-ctx: The cue's (or the clip's) timing context
   - by-track: the cue's track targets (routing.targets/track-targets)
   - fallback: the cue's fallback (routing.targets/cue-fallback)"
  [item parent timing-ctx by-track fallback]
  (let [current-beats (window-beats timing-ctx)]
    (if-not (and (:enabled? item true)
                 (model/active-at? item current-beats))
      {}
      (cond
        ;; Preset: render and apply preset effects, under its target
        (= :preset (:type item))
        (let [target (:target (targets/resolve-item (:target item) (get by-track (:track-id item)) parent fallback))]
          (ze/log-once [:resolve-item (:id item)]
                       (format "[zone-debug] resolve-item: id=%s target=%s" (:id item) target))
          (if-let [frame (render-preset-instance item)]
            (let [frame-with-fx (apply-item-effects frame item timing-ctx)]
              (if (seq frame-with-fx)
                {target frame-with-fx}
                {}))
            {}))

        ;; Group: its resolution reaches its children, which are rendered,
        ;; then the group's effects run on each target's frame
        (chains/group? item)
        (let [res (targets/resolve-item (:target item) (get by-track (:track-id item)) parent fallback)
              inherited (targets/inherited res (:id item))
              children (:items item [])
              child-zone-maps (u/keepv
                               #(render-item-tree-by-zone % inherited timing-ctx by-track fallback)
                               children)
              merged-child-frames (reduce
                                   (fn [acc child-map]
                                     (reduce-kv
                                      (fn [m zone-id frame]
                                        (update m zone-id
                                                (fn [existing]
                                                  (if existing
                                                    (concatenate-frames [existing frame])
                                                    frame))))
                                      acc
                                      child-map))
                                   {}
                                   child-zone-maps)]
          (reduce-kv
           (fn [acc zone-id sub-frame]
             (let [processed-frame (apply-item-effects sub-frame item timing-ctx)]
               (if (seq processed-frame)
                 (assoc acc zone-id processed-frame)
                 acc)))
           {}
           merged-child-frames))

        :else {}))))

(defn- apply-global-effects-to-frame
  "Apply the effects grid's active chain (global-effects, or nil) to a frame,
   at global-ctx: the show clock's global clock at the cue's tempo."
  [frame global-effects global-ctx]
  (if global-effects
    (try
      (let [out (effects/apply-effect-chain frame global-effects global-ctx)]
        (output-errors/ok! [:global-effects])
        out)
      (catch Throwable e
        (output-errors/report! [:global-effects] e)
        frame))
    frame))

(defn- map-frames-once
  "Apply f once per distinct frame object, so a picture placed under two
   keys stays one picture, which a laser draws once in each half it is in
   (routing.compose). Omit empty frames."
  [frames-by-key f]
  (let [done (java.util.IdentityHashMap.)]
    (reduce-kv
     (fn [acc zone-id zone-frame]
       (if (seq zone-frame)
         (assoc acc zone-id (if (.containsKey done zone-frame)
                              (.get done zone-frame)
                              (let [out (f zone-frame)]
                                (.put done zone-frame out)
                                out)))
         acc))
     {}
     frames-by-key)))

(defn apply-global-effects-once
  "Apply the effects grid's chain once per distinct picture in this cue."
  [frames-by-key global-effects global-ctx]
  (map-frames-once frames-by-key #(apply-global-effects-to-frame % global-effects global-ctx)))

(defn- merge-zone-maps
  "Merge {zone-id frame} maps, concatenating frames that share a zone."
  [zone-maps]
  (reduce
   (fn [acc item-map]
     (reduce-kv
      (fn [m zone-id frame]
        (update m zone-id
                (fn [existing]
                  (if existing
                    (concatenate-frames [existing frame])
                    frame))))
      acc
      item-map))
   {}
   zone-maps))

(defn- render-track-tree
  "Timeline cues whose tracks or folders have effects: merge the clips'
   zone maps per track, apply each track's effects, then each folder's to the
   merged result of its tracks. Track effects run at timeline time (the
   cue's timing-ctx), not clip-local time."
  [tracks clip-maps-by-track timing-ctx]
  (merge-zone-maps
   (mapv (fn [track]
           (let [inner (if (model/track-group? track)
                         (render-track-tree (:items track []) clip-maps-by-track timing-ctx)
                         (merge-zone-maps (get clip-maps-by-track (:id track))))]
             (if (seq (:effects track))
               (reduce-kv (fn [acc zone-id frame]
                            (let [f (apply-item-effects frame track timing-ctx)]
                              (if (seq f) (assoc acc zone-id f) acc)))
                          {} inner)
               inner)))
         tracks)))

(defn- stage-patterns
  "The zone patterns a cue's render runs (zones plan Z5, 07 §8.7), in
   order: the cue's own enabled ones (:zone-patterns), their parameters at
   the cue's timing context, then the effects grid's (zone-effects, reading
   order), at the global clock with the cue's tempo (global-ctx). Each
   {:id :key (where an error is reported) :effect :timing}."
  [cue-chain timing-ctx zone-effects global-ctx]
  (into (into []
              (comp (filter chains/item-enabled?)
                    (map (fn [fx] {:id (:id fx) :key [:zone-patterns :cue (:id fx)] :effect fx :timing timing-ctx})))
              (:zone-patterns cue-chain))
        (map (fn [{:keys [effect]}]
               {:id (:id effect) :key [:zone-patterns :effects (:id effect)] :effect effect :timing global-ctx}))
        zone-effects))

(defn- run-zone-stage
  "patterns (stage-patterns) on a cue's frames, in order, at ctx
   (zone-remap/run-pattern), each with its parameters resolved once
   (effects/resolve-effect-params): {:frames :steps {id step} :fs [key
   function …]}. One that throws is reported under its :key and leaves the
   frames as they were; the next one runs."
  [frames patterns ctx]
  (reduce (fn [acc {:keys [id key effect timing]}]
            (try
              (let [params (effects/resolve-effect-params effect timing)
                    {:keys [frames step f]} (zone-remap/run-pattern (:frames acc) params ctx)]
                (output-errors/ok! key)
                (cond-> (assoc acc :frames frames)
                  (some? id) (assoc-in [:steps id] step)
                  f (update :fs conj f)))
              (catch Throwable e
                (output-errors/report! key e)
                acc)))
          {:frames frames :steps {} :fs []}
          patterns))

(defn- no-light? [item] (contains? takes/no-light-types (:type item)))

(defn- show-input-values
  "A show's input values: the tick's, with each slot its curves automate
   (curves {slot v}) at the curve's value, so its Faders follow the show.
   Fader 1's never above the live one (1.0 with none learned): a show's
   content never reads a brighter Intensity than the live fader gives it."
  [input-values curves]
  (reduce-kv (fn [iv slot v]
               (assoc iv [:macro slot]
                      (if (= :slider-1 slot)
                        (min (double v) (double (or (get input-values [:macro slot]) 1.0)))
                        v)))
             input-values
             curves))

(defn- dimmer
  "A show's dimmer (04 §7.6), fader 1's curve at v: one Intensity, last in
   :show-look (the last effect of its last look chain, or a chain of its
   own without a look), before the live grid and its Master (S-3). v is
   0..1, so it never brightens; none at 1.0. A look chain that throws
   leaves its frames as they were, undimmed: at the live level."
  [v]
  (when (< (double v) 1.0)
    {:offset 0.0 :cells [:dimmer]
     :effects [{:effect-id :intensity :enabled? true :params {:amount (-> (double v) (max 0.0) (min 1.0))}}]}))

(defn cue-render
  "What one playing cue's render gets in a tick, {:ctx :render-ctx}: its
   timing context at its run's timing and tempo (playback/cue-bpm of bpm,
   the global BPM) with the tick's input values and presses, and the tick's
   render context with, for a grid cell, its column's default target
   (zones plan Z4; a show has no column). entry is one of
   show-time/active-runs'. On a show that replays (its :replay, 04 §7.5):
   - while one of its recorded BLACKOUTs plays at its window beat, only
     :dark? true on the render context: it draws nothing;
   - else its own presses (timeline.replay/pulses-at at its beat) joined
     with the live ones (pulses/join-views), for it alone;
   - and while it plays its own look (an FX item plays in it, and no
     operator's input handed it back: :look in its :overridden), the grid's
     point chain without the live FX set's (:show-grid; its zone patterns
     stay) and :show-look, its look chains at its window beat
     (timeline.replay/look-at);
   - and its fader curves at its window beat (timeline.replay/
     automation-at, P2 §7.6), but a slot a fader move handed back (in its
     :overridden): at [:macro slot] in its own input values
     (show-input-values; the grid keeps the live ones), as :automation
     {slot v}, and fader 1's as its dimmer, last in :show-look (dimmer),
     whether it plays its look or not."
  [{:keys [cell cue-chain cue-timing replay]} render-ctx bpm]
  (let [cue-bpm (playback/cue-bpm cue-chain bpm)
        timing-ctx (cue-timing/get-cue-timing-context cue-timing cue-bpm)
        ctx (assoc timing-ctx
                   :input-values (:input-values render-ctx)
                   :pulses (:pulses render-ctx))
        rc (assoc render-ctx :column-target (when (shows/grid-cell? cell) (get (:column-targets render-ctx) (first cell))))]
    (if-let [index (:index replay)]
      (let [beat (:effective-beats timing-ctx)
            window (wrap-into-loop beat (:loop cue-chain))]
        (if (replay/dark? index window)
          {:ctx ctx :render-ctx (assoc rc :dark? true)}
          (let [own (replay/pulses-at index beat {:bpm cue-bpm :wrapped? (:wrapped? cue-timing) :loop (:loop cue-chain)})
                joined (pulses/join-views (:pulses render-ctx) own)
                overridden (:overridden replay)
                grid (when (and (replay/look? index) (not (contains? overridden :look)))
                       (some-> (:show-grid render-ctx) deref))
                curves (when (seq (:slots index))
                         (not-empty (reduce dissoc (replay/automation-at index window) overridden)))
                dim (some-> (:slider-1 curves) dimmer)
                chains (when grid (replay/look-at index window (:live-cells grid)))
                look (cond
                       (nil? dim) chains
                       ;; The dimmer is static, so it can ride on the last
                       ;; look chain's pass over the points (one pass fewer)
                       (seq chains) (update chains (dec (count chains)) update :effects
                                            #(conj (vec %) (first (:effects dim))))
                       :else [dim])
                rc (if (identical? joined (:pulses render-ctx))
                     rc
                     (assoc rc :global-ctx (assoc (:global-ctx rc) :pulses joined)))]
            (cond-> {:ctx (cond-> (assoc ctx :pulses joined)
                            curves (assoc :input-values (show-input-values (:input-values render-ctx) curves)))
                     :render-ctx (cond-> rc
                                   grid (assoc :global-effects (:global-effects grid))
                                   look (assoc :show-look look))}
              curves (assoc :automation curves)))))
      {:ctx ctx :render-ctx rc})))

(defn- apply-show-look
  "A show's look chains (cue-render's :show-look) on its frames, each at
   timeline.replay/look-ctx of the cue's timing-ctx; one that throws is
   reported under [:show-look cells] and leaves the frames as they were."
  [frames show-look timing-ctx]
  (reduce (fn [frames {:keys [offset effects cells]}]
            (let [ctx (replay/look-ctx timing-ctx offset)
                  k [:show-look cells]]
              (try
                (let [out (map-frames-once frames #(effects/apply-effect-chain % {:effects effects} ctx))]
                  (output-errors/ok! k)
                  out)
                (catch Throwable e
                  (output-errors/report! k e)
                  frames))))
          frames
          show-look))

(declare render-frames)

(defn generate-frames-by-zone
  "Generate a cue's frames by target (zones plan Z4).
   
   Each item goes where it resolves to (routing.targets/resolve-item, spec 01
   §2): its own :target, its track's (walking up its folders), its group's,
   else the cue's fallback: the cue's :target, its grid column's default,
   the show's, All. Preset- and group-level effects run at each level. Then
   the zone stage (zones plan Z5, routing.zone-remap): the cue's own zone
   patterns, then the effects grid's, move its frames between places; then
   the global point effects on each frame. The keys never depend on the zone
   map (06 §8.8 invariant 2): a map switch re-routes these same frames.
   
   Args:
   - cue-chain: The cue chain data with :items, :target, optional :tracks
     and :zone-patterns
   - timing-ctx: The cue's timing context (cue-timing/get-cue-timing-context),
     which every modulator, keyframe and clip window reads. Its :bpm is the
     cue's tempo.
   - render-ctx: What the tick's cues share (render-context-with-inputs).
     Without it, render-context makes it from app state, the input store and
     the show clock as they are.
     :column-target and :show-target are the cue's column's default and the
     show's; :zone-effects and :zone-ctx the effects grid's zone patterns and
     what their stage reads (zone-ctx). :audition {track-id take-id}, the
     take lanes that play in place of their tracks' main lanes
     (model/playing-items; the show clock gives it only to the show the
     editor shows, shows/audition-at). :pass, what a recording pass quiets
     in the show it records ({:tracks :fx? :slots :bed? :blackout?},
     recording/pass-quiet; the show clock gives it only to that show while
     a pass is open). A show's replay (cue-render): :dark? true, one of its
     recorded BLACKOUTs plays, so it draws nothing ({}); :show-look, its
     recorded look's chains, run on its frames after the zone stage and
     before the effects grid's chain (04 §7.5), so the live grid, its
     Master too, applies after everything a show replays (S-3). With
     :item-points? true (the show
     clock sets it for a cue whose editor is open), the result's metadata has
     :item-points [[item-id {key points}] …]: each top-level item's (or
     clip's) points by key, before track and global effects, after the zone
     stage, for the cue warnings (routing.compose).
   
   Returns:
   Map of target → frame, where each frame is a vector of points, its
   metadata :zone-steps {pattern-id step} when zone patterns ran.
   Only targets with rendered content are included.
   Empty map if no items render successfully."
  ([cue-chain timing-ctx]
   (generate-frames-by-zone cue-chain timing-ctx
                            (render-context (state/get-raw-state)
                                            (input-store/get-all-continuous-values)
                                            (show-time/global-clock))))
  ([cue-chain timing-ctx {:keys [dark?] :as render-ctx}]
   (if dark?
     (cond-> {} (:item-points? render-ctx) (with-meta {:item-points []}))
     (render-frames cue-chain timing-ctx render-ctx))))

(defn- render-frames
  [cue-chain timing-ctx {:keys [global-effects global-ctx item-points? column-target show-target zone-effects zone-ctx audition pass show-look]}]
   (ze/log-once :frame-service-generate
                (format "[zone-debug] generate-frames-by-zone: target=%s effective-beats=%.2f item-count=%d"
                        (pr-str (:target cue-chain))
                        (double (:effective-beats timing-ctx 0.0))
                        (count (:items cue-chain []))))
   (let [needs-xy-clamp? (volatile! false)
         defer-final! #(vreset! needs-xy-clamp? true)
         timing-ctx (assoc timing-ctx :defer-final-xy! defer-final!)
         bpm (:bpm timing-ctx)
         tracks (:tracks cue-chain)
         items (let [playing (model/playing-items cue-chain {:audition audition :pass pass})]
                 ;; A show's presses, look and BLACKOUTs would each cost a
                 ;; render that draws nothing (04 §7.10's :tick-show)
                 (if (reduce #(if (no-light? %2) (reduced true) false) false playing)
                   (filterv (complement no-light?) playing)
                   playing))
         fallback (targets/cue-fallback (:target cue-chain) column-target show-target)
         by-track (targets/track-targets tracks)
         timing-ctx (if-let [loop-config (:loop cue-chain)]
                      (assoc timing-ctx :window-beats
                             (wrap-into-loop (:effective-beats timing-ctx 0.0) loop-config))
                      timing-ctx)
         timeline? (cue-chains/timeline-cue? cue-chain)
         item-zone-maps (u/keepv
                         (fn [item]
                           (if timeline?
                             ;; Each clip runs on its own clock; below its
                             ;; own beat 0 it draws nothing (C-2)
                             (let [ctx (playback/clip-timing-ctx timing-ctx item bpm)]
                               (if (neg? (double (:effective-beats ctx)))
                                 {}
                                 (render-item-tree-by-zone item nil ctx by-track fallback)))
                             (render-item-tree-by-zone item nil timing-ctx by-track fallback)))
                         items)
         combined-by-zone (if (and timeline? (model/track-effects? tracks))
                            (let [clips-by-track (update-vals (group-by :track-id (map (fn [item m] {:track-id (:track-id item) :m m})
                                                                                         items item-zone-maps))
                                                              #(mapv :m %))
                                  leaf-ids (model/leaf-track-ids tracks)]
                              (merge-zone-maps
                               (into [(render-track-tree tracks clips-by-track timing-ctx)]
                                     ;; Clips without a known track: no track effects
                                     (mapcat val (remove #(contains? leaf-ids (key %)) clips-by-track)))))
                            (merge-zone-maps item-zone-maps))
         ;; The effects grid's effects run at the cue's tempo
         grid-ctx (when (or global-effects (seq zone-effects))
                    (assoc global-ctx :bpm bpm :defer-final-xy! defer-final!))
         patterns (stage-patterns cue-chain timing-ctx zone-effects grid-ctx)
         stage (when (seq patterns)
                 (run-zone-stage combined-by-zone patterns
                                 (assoc zone-ctx
                                        :beats {:cue (window-beats timing-ctx)
                                                :global (double (or (:effective-beats global-ctx) 0.0))}
                                        :pulses (or (:pulses timing-ctx) (:pulses global-ctx)))))
         steps (:steps stage)
         staged (if stage (:frames stage) combined-by-zone)
         looked (if (seq show-look) (apply-show-look staged show-look timing-ctx) staged)
         pictures (apply-global-effects-once looked global-effects grid-ctx)]
     (cond-> pictures
       @needs-xy-clamp? (map-frames-once #(mapv t/clamp-point-xy %))
       (or item-points? (seq steps))
       (with-meta (cond-> {}
                    item-points? (assoc :item-points (reduce zone-remap/rekey-item-points
                                                             (into []
                                                                   (keep (fn [[item by-zone]]
                                                                           (when (seq by-zone)
                                                                             [(:id item) (update-vals by-zone count)])))
                                                                   (map vector items item-zone-maps))
                                                             (:fs stage)))
                    (seq steps) (assoc :zone-steps steps))))))

(defn- key-reaches
  "The refs a frame key sends to: each ref it names, and for a zone its lane
   in routing's map too (zones plan Z4), each once."
  [routing k]
  (let [refs (rig/key-refs k)]
    (if (and routing (some targets/zone-ref? refs))
      (distinct (concat refs (keep #(zone-maps/zone-lane routing %) refs)))
      refs)))

(defn- ref-frames
  "{ref frame} for every ref the tick's keys send to: the frames of each key
   that names it, or a zone whose lane it is in routing's map, joined in key
   order (routing.compose/key-order), then across the cues. A key with two
   refs counts for each, a ref it reaches twice once."
  [cues routing]
  (reduce (fn [acc {:keys [zone-frames]}]
            (let [by-ref (reduce (fn [m k]
                                   (reduce (fn [m ref] (update m ref (fnil conj []) (get zone-frames k)))
                                           m
                                           (key-reaches routing k)))
                                 {}
                                 (compose/in-key-order identity (keys zone-frames)))]
              (reduce-kv (fn [acc ref frames]
                           (let [frame (concatenate-frames frames)]
                             (update acc ref #(if % (concatenate-frames [% frame]) frame))))
                         acc
                         by-ref)))
          {}
          cues))

(defn laser-frame
  "What laser pid draws of the tick's cues before its calibration: its
   composition (routing.compose/projector-frame) through the fit guard
   (animation.fit-guard, with the routing's scan rate and fit for pid), as
   {:frame :fit :regions :no-room?}: the guard's frame and record, and
   compose's halves drawn and :no-room? (when true). Nil when nothing
   reaches pid. It reads the cues and the routing only, never the engine
   inputs, so the engines and the preview can share it (laser-frames)."
  [cues routing pid]
  (when-let [{:keys [frame regions no-room?]} (compose/projector-frame cues routing pid)]
    (let [{:keys [scan-rate fit]} (get-in routing [:outputs pid])]
      (cond-> (assoc (fit-guard/guard frame scan-rate fit) :regions regions)
        no-room? (assoc :no-room? true)))))

(defn laser-frames
  "{pid (delay (laser-frame cues routing pid))} for each laser of routing,
   {} with no cues: the tick's :composed. Each laser's engine
   (multi-engine's show-frame) and the preview's laser cell (preview-data's
   :projector-frames) read the same delay, so a laser composes once a tick,
   on whichever thread asks first, and a keepalive resend composes nothing.
   A delay keeps what its body throws and throws it again to every reader:
   a throw while the FX thread forces it (a StackOverflowError or an
   OutOfMemoryError among them) darkens that laser's engine for the tick
   too, as it would have thrown there."
  [cues routing]
  (if (seq cues)
    (into {} (map (fn [pid] [pid (delay (laser-frame cues routing pid))])) (keys (:outputs routing)))
    {}))

(defn preview-data
  "What the preview shows for one tick, from its rendered cues
   [{:cell :zone-frames} …] in order (show-time's snapshot :cues), its
   routing (nil: no laser cells) and the tick's laser-frames (:composed,
   made here when not given):
   - :points: every cue's zones joined, blanked between them (the master view);
   - :ref-frames: {ref frame}, what is sent to each ref the tick's keys name,
     a group's zones' too, through the routing's map (a group cell; a zone's
     cell, what is drawn into it);
   - :projector-frames: {projector-id (delay {:frame :fit …})}, for each
     laser of the routing, what it draws before its calibration: the
     tick's laser-frames, the very delays its engine reads, worked out only
     when a cell shows it (a laser's cell) or the engine sends it;
   - :cue-destinations: {cell #{zone-id}} for each cue that rendered something.
   Nil when nothing rendered."
  ([cues] (preview-data cues nil))
  ([cues routing] (preview-data cues routing (laser-frames cues routing)))
  ([cues routing composed]
   (when-let [points (concatenate-frames (into [] (mapcat #(vals (:zone-frames %))) cues))]
     {:points points
      :ref-frames (ref-frames cues routing)
      :projector-frames composed
      :cue-destinations (into {}
                              (keep (fn [{:keys [cell zone-frames]}]
                                      (when (seq zone-frames)
                                        [cell (set (keys zone-frames))])))
                              cues)})))
