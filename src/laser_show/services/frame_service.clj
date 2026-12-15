(ns laser-show.services.frame-service
  "Renders cues into frames by target (generate-frames-by-zone), with the
   effects grid's and each preset's effects, and builds what the preview
   shows of a tick (preview-data). The show clock calls it once per playing
   cue per tick, with one render context per tick (render-context-with-inputs).
   The test pattern is the engine's (multi-engine/projector-frame), not this."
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
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-effects :as ze]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.state.extractors :as ex]
            [laser-show.input.store :as store]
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

(defn get-active-global-effects
  "The effects grid's active point effects in state as one chain, or nil;
   without the cells in the set except. Zone patterns and Reroutes aren't
   point effects (get-active-zone-effects)."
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
  "The effects grid's zone-stage effects that run (zone patterns and
   Reroutes), [{:cell :effect} …], each enabled one in a cell that is on,
   in reading order: row, then column, then chain order."
  [state]
  (into []
        (for [[cell chain] (sort-by (fn [[[col row]]] [row col]) (get-in state [:chains :effect-chains]))
              :when (:active? chain)
              fx (chains/flatten-chain (:items chain))
              :when (effects/zone-stage-effect? (effects/get-effect (:effect-id fx)))]
          {:cell cell :effect fx})))

(defn show-grid
  "The effects grid as a show that plays its own recorded look gets it:
   {:live-cells :global-effects}, the point chain without the live FX set's
   cells, except a cell holding a Master. Zone patterns stay as on every cue."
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
  [state beats]
  (zone-ctx (rig/routing (rig/routing-inputs state)) (zone-patterns/live-style state beats)))

(defn render-context-with-inputs
  "What every cue's render in one tick shares, made once per tick by the
   show clock: {:input-values :pulses :global-effects :zone-effects :zone-ctx
   :column-targets :show-target :global-ctx :show-grid (a delay)}."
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
  "render-context-with-inputs from the input store's own values, each
   fader's added at [:macro slot] from its learned control; zone-ctx from
   app state's routing. For a render the show clock didn't set up."
  ([state input-values global-clock]
   (render-context state input-values global-clock nil))
  ([state input-values global-clock pulses]
   (render-context state input-values global-clock pulses
                   (state-zone-ctx state (double (:effective-beats global-clock)))))
  ([state input-values global-clock pulses zone-ctx]
   (render-context-with-inputs state (faders/with-faders input-values (get-in state [:config :input :macro-map]))
                               global-clock pulses zone-ctx)))

(defn- render-preset-instance
  [preset-instance timing-ctx]
  (let [{:keys [preset-id params]} preset-instance]
    (if (seq params)
      (presets/generate-frame-with-params preset-id params timing-ctx)
      (presets/generate-frame preset-id timing-ctx))))

(defn- guarded-chain
  [k frame chain ctx]
  (try
    (let [out (effects/apply-effect-chain frame chain ctx)]
      (output-errors/ok! k)
      out)
    (catch Throwable e
      (output-errors/report! k e)
      frame)))

(defn- apply-item-effects
  [frame item timing-ctx]
  (let [current-beats (playback/window-beats timing-ctx)
        item-effects (->> (:effects item [])
                          (filterv #(model/active-at? % current-beats)))]
    (if (seq item-effects)
      (guarded-chain [:item-effects (:id item)] frame {:effects item-effects} timing-ctx)
      frame)))

(defn- merge-key-frames
  [frame-maps]
  (reduce
   (fn [acc item-map]
     (reduce-kv
      (fn [m zone-id frame]
        (update m zone-id
                (fn [existing]
                  (if existing
                    (frames/concatenate-frames [existing frame])
                    frame))))
      acc
      item-map))
   {}
   frame-maps))

(defn- render-item-tree-by-zone
  [item parent timing-ctx by-track fallback]
  (let [current-beats (playback/window-beats timing-ctx)]
    (if-not (and (:enabled? item true)
                 (model/active-at? item current-beats))
      {}
      (cond
        (= :preset (:type item))
        (let [res (targets/resolve-item (:target item) (get by-track (:track-id item)) parent fallback)
              target (:target res)]
          (ze/log-once [:resolve-item (:id item)]
                       (format "[zone-debug] resolve-item: id=%s target=%s" (:id item) target))
          (if (:rest? res)
            {}
            (if-let [frame (render-preset-instance item timing-ctx)]
              (let [frame-with-fx (apply-item-effects frame item timing-ctx)]
                (if (seq frame-with-fx)
                  {target frame-with-fx}
                  {}))
              {})))

        (chains/group? item)
        (let [res (targets/resolve-item (:target item) (get by-track (:track-id item)) parent fallback)
              inherited (targets/inherited res (:id item))
              children (:items item [])
              child-key-frames (u/keepv
                               #(render-item-tree-by-zone % inherited timing-ctx by-track fallback)
                               children)
              merged-child-frames (merge-key-frames child-key-frames)]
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
  [frame global-effects global-ctx]
  (if global-effects
    (guarded-chain [:global-effects] frame global-effects global-ctx)
    frame))

(defn- map-frames-once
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

(defn- render-track-tree
  [tracks clip-maps-by-track timing-ctx]
  (merge-key-frames
   (mapv (fn [track]
           (let [inner (if (model/track-group? track)
                         (render-track-tree (:items track []) clip-maps-by-track timing-ctx)
                         (merge-key-frames (get clip-maps-by-track (:id track))))]
             (if (seq (:effects track))
               (reduce-kv (fn [acc zone-id frame]
                            (let [f (apply-item-effects frame track timing-ctx)]
                              (if (seq f) (assoc acc zone-id f) acc)))
                          {} inner)
               inner)))
         tracks)))

(defn- stage-patterns
  [cue-chain timing-ctx zone-effects global-ctx]
  (into (into []
              (comp (filter chains/item-enabled?)
                    (filter #(effects/zone-stage-effect? (effects/get-effect (:effect-id %))))
                    (map (fn [fx] {:id (:id fx) :key [:zone-patterns :cue (:id fx)] :effect fx :timing timing-ctx})))
              (:zone-patterns cue-chain))
        (map (fn [{:keys [effect]}]
               {:id (:id effect) :key [:zone-patterns :effects (:id effect)] :effect effect :timing global-ctx}))
        zone-effects))

(defn- run-zone-stage
  [frames patterns ctx]
  (reduce (fn [acc {:keys [id key effect timing]}]
            (try
              (let [params (effects/resolve-effect-params effect timing)
                    run-zones (:run-zones (effects/get-effect (:effect-id effect)))
                    {:keys [frames step f]} (run-zones (:frames acc) params ctx)]
                (output-errors/ok! key)
                (cond-> (assoc acc :frames frames)
                  (and (some? id) (some? step)) (assoc-in [:steps id] step)
                  f (update :fs conj f)))
              (catch Throwable e
                (output-errors/report! key e)
                acc)))
          {:frames frames :steps {} :fs []}
          patterns))

(defn- no-light? [item] (contains? takes/no-light-types (:type item)))

(defn- show-input-values
  [input-values curves]
  (reduce-kv (fn [iv slot v]
               (assoc iv [:macro slot]
                      (if (= :slider-1 slot)
                        (min (double v) (double (or (get input-values [:macro slot]) 1.0)))
                        v)))
             input-values
             curves))

(defn- dimmer
  [v]
  (when (< (double v) 1.0)
    {:offset 0.0 :cells [:dimmer]
     :effects [{:effect-id :intensity :enabled? true :params {:amount (Math/clamp (double v) 0.0 1.0)}}]}))

(defn cue-render
  "One playing cue's render in a tick, {:ctx :render-ctx}: its timing
   context with the tick's inputs and presses, the render context with its
   column's target, and a replaying show's own presses, look and automation."
  [{:keys [cell cue-chain cue-timing replay params]} render-ctx bpm]
  (let [cue-bpm (playback/cue-bpm cue-chain bpm)
        timing-ctx (cue-timing/get-cue-timing-context cue-timing cue-bpm)
        driven (when params
                 (not-empty (replay/param-values-at params (model/window-beat (:effective-beats timing-ctx) cue-chain))))
        touch (:automation-touch render-ctx)
        ctx (cond-> (assoc timing-ctx
                           :input-values (:input-values render-ctx)
                           :pulses (:pulses render-ctx))
              driven (assoc :param-automation driven)
              touch (assoc :automation-touch touch))
        rc (assoc render-ctx :column-target (when (shows/grid-cell? cell) (get (:column-targets render-ctx) (first cell))))]
    (if-let [index (:index replay)]
      (let [beat (:effective-beats timing-ctx)
            window (model/window-beat beat cue-chain)]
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
  "A cue's frames, {target frame}: items as targets/resolve-item sends them
   (the cue's own target at its step), the zone stage, the global point
   effects. Meta :zone-steps from patterns, :target-step k from steps."
  ([cue-chain timing-ctx]
   (generate-frames-by-zone cue-chain timing-ctx
                            (render-context (state/get-raw-state)
                                            (store/get-all-continuous-values)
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
                        (double (:effective-beats timing-ctx))
                        (count (:items cue-chain []))))
   (let [needs-xy-clamp? (volatile! false)
         defer-final! #(vreset! needs-xy-clamp? true)
         timing-ctx (assoc timing-ctx :defer-final-xy! defer-final!)
         bpm (:bpm timing-ctx)
         tracks (:tracks cue-chain)
         items (let [playing (model/playing-items cue-chain {:audition audition :pass pass})]
                 (if (reduce #(if (no-light? %2) (reduced true) false) false playing)
                   (u/removev no-light? playing)
                   playing))
         by-track (targets/track-targets tracks)
         timing-ctx (if (:loop cue-chain)
                      (assoc timing-ctx :window-beats (model/window-beat (:effective-beats timing-ctx) cue-chain))
                      timing-ctx)
         ts (:target-steps cue-chain)
         target-step (when ts
                       (target-steps/step ts {:beats {:cue (playback/window-beats timing-ctx)
                                                      :global (cue-timing/finite-or (:effective-beats global-ctx) 0.0)}
                                              :pulses (or (:pulses timing-ctx) (:pulses global-ctx))}))
         fallback (targets/cue-fallback (:target cue-chain) column-target show-target nil
                                        (when ts (target-steps/target-at ts target-step)))
         timeline? (cue-chains/timeline-cue? cue-chain)
         item-key-frames (u/keepv
                         (fn [item]
                           (if timeline?
                             (if-not (model/active-at? item (playback/window-beats timing-ctx))
                               {}
                               (let [ctx (playback/clip-timing-ctx timing-ctx item bpm)]
                                 (if (neg? (double (:effective-beats ctx)))
                                   {}
                                   (render-item-tree-by-zone item nil ctx by-track fallback))))
                             (render-item-tree-by-zone item nil timing-ctx by-track fallback)))
                         items)
         combined-by-zone (if (and timeline? (model/track-effects? tracks))
                            (let [clips-by-track (update-vals (group-by :track-id (map (fn [item m] {:track-id (:track-id item) :m m})
                                                                                         items item-key-frames))
                                                              #(mapv :m %))
                                  leaf-ids (model/leaf-track-ids tracks)]
                              (merge-key-frames
                               (into [(render-track-tree tracks clips-by-track timing-ctx)]
                                     (comp (remove #(contains? leaf-ids (key %))) (mapcat val))
                                     clips-by-track)))
                            (merge-key-frames item-key-frames))
         grid-ctx (when (or global-effects (seq zone-effects))
                    (assoc global-ctx :bpm bpm :defer-final-xy! defer-final!))
         patterns (stage-patterns cue-chain timing-ctx zone-effects grid-ctx)
         stage (when (seq patterns)
                 (run-zone-stage combined-by-zone patterns
                                 (assoc zone-ctx
                                        :beats {:cue (playback/window-beats timing-ctx)
                                                :global (double (:effective-beats global-ctx))}
                                        :pulses (or (:pulses timing-ctx) (:pulses global-ctx)))))
         steps (:steps stage)
         staged (if stage (:frames stage) combined-by-zone)
         looked (if (seq show-look) (apply-show-look staged show-look (dissoc timing-ctx :param-automation :automation-touch)) staged)
         pictures (apply-global-effects-once looked global-effects grid-ctx)]
     (cond-> pictures
       @needs-xy-clamp? (map-frames-once #(mapv t/clamp-point-xy %))
       (or item-points? (seq steps) ts)
       (with-meta (cond-> {}
                    item-points? (assoc :item-points (reduce zone-remap/rekey-item-points
                                                             (into []
                                                                   (keep (fn [[item by-zone]]
                                                                           (when (seq by-zone)
                                                                             [(:id item) (update-vals by-zone count)])))
                                                                   (map vector items item-key-frames))
                                                             (:fs stage)))
                    (seq steps) (assoc :zone-steps steps)
                    ts (assoc :target-step target-step))))))

(defn- ref-frames
  [cues]
  (reduce (fn [acc {:keys [zone-frames]}]
            (let [by-ref (reduce (fn [m k]
                                   (reduce (fn [m ref] (update m ref (fnil conj []) (get zone-frames k)))
                                           m
                                           (rig/key-refs k)))
                                 {}
                                 (compose/in-key-order identity (keys zone-frames)))]
              (reduce-kv (fn [acc ref frames]
                           (let [frame (frames/concatenate-frames frames)]
                             (update acc ref #(if % (frames/concatenate-frames [% frame]) frame))))
                         acc
                         by-ref)))
          {}
          cues))

(defn laser-frame
  "What laser pid draws of the tick's cues before calibration: its
   composition through the fit guard, {:frame :fit :regions :no-room?}, or
   nil when nothing reaches pid. Reads the cues and routing only."
  [cues routing pid]
  (when-let [{:keys [frame regions no-room?]} (compose/projector-frame cues routing pid)]
    (let [{:keys [scan-rate fit]} (get-in routing [:outputs pid])]
      (cond-> (assoc (fit-guard/guard frame scan-rate fit) :regions regions)
        no-room? (assoc :no-room? true)))))

(defn laser-frames
  "{pid (delay (laser-frame cues routing pid))} per laser of routing ({}
   with no cues): the tick's :composed. The engine and the preview read the
   same delay, so a laser composes once a tick; a throw rethrows to each."
  [cues routing]
  (if (seq cues)
    (into {} (map (fn [pid] [pid (delay (laser-frame cues routing pid))])) (keys (:outputs routing)))
    {}))

(defn preview-data
  "What the preview shows for one tick, or nil when nothing rendered:
   {:points (every cue's zones, blanked between) :ref-frames :projector-frames
   (the tick's laser-frames delays) :cue-destinations {cell #{zone-id}}}."
  ([cues] (preview-data cues {}))
  ([cues composed]
   (when-let [points (frames/concatenate-frames (into [] (mapcat #(vals (:zone-frames %))) cues))]
     {:points points
      :ref-frames (ref-frames cues)
      :projector-frames composed
      :cue-destinations (into {}
                              (keep (fn [{:keys [cell zone-frames]}]
                                      (when (seq zone-frames)
                                        [cell (set (keys zone-frames))])))
                              cues)})))
