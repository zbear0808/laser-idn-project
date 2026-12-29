(ns laser-show.services.frame-service
  "Renders cues into frames by target (generate-frames-by-zone), with the
   effects grid's and each preset's effects, and builds what the preview
   shows of a tick (preview-data). The show clock calls it once per playing
   cue per tick, with one render context per tick (render-context-with-inputs).
   The test pattern is the engine's (multi-engine/projector-frame), not this."
  (:require [laser-show.state.core :as state]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.util :as u]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-effects :as ze]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.input.store :as store]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.pulses :as pulses]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.takes :as takes]
            [laser-show.vibes.faders :as faders]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.zone])
  (:import [java.util ArrayList HashMap IdentityHashMap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- lit-cells
  [state]
  (let [ks (grid/reading-order state :effects)]
    (if (empty? ks)
      []
      (into [] (keep (fn [k] (let [chain (grid/chain state k)] (when (:active? chain) [k chain])))) ks))))

(defn- global-effects
  [lit except]
  (when (seq lit)
    (let [active-effects (effects/point-effects
                          (into []
                                (comp (remove (fn [[k]] (contains? except k)))
                                      (mapcat (fn [[_ chain]] (chains/flatten-chain (:items chain)))))
                                lit))]
      (when (seq active-effects)
        {:effects (faders/masters-last active-effects)}))))

(defn get-active-global-effects
  "The effects grid's active point effects (no Reroutes) as one flat chain, or
   nil: in reading order (row, then column), but the Masters last
   (faders/masters-last); without the cell keys in the set except."
  ([state] (get-active-global-effects state nil))
  ([state except]
   (global-effects (lit-cells state) except)))

(defn- zone-effects
  [lit]
  (if (empty? lit)
    []
    (into []
          (for [[k chain] lit
                fx (chains/flatten-chain (:items chain))
                :when (effects/zone-stage-effect? (effects/get-effect (:effect-id fx)))]
            {:cell k :effect fx}))))

(defn get-active-zone-effects
  "The effects grid's zone-stage effects that run (Reroutes), [{:cell
   :effect} …], :cell the cell's key, each enabled one in a cell that is on,
   in reading order: row, then column, then chain order."
  [state]
  (zone-effects (lit-cells state)))

(defn- lit-show-grid
  [state lit]
  (let [except (into #{} (remove #(faders/holds-master? (grid/chain state %))) (get-in state [:vibe-runtime :fx-on]))]
    {:live-cells (into #{} (comp (map first) (remove except)) lit)
     :global-effects (global-effects lit except)}))

(defn show-grid
  "The effects grid as a show that plays its own recorded look gets it:
   {:live-cells :global-effects}, the point chain without the live FX set's
   cells, except a cell holding a Master. Reroutes stay as on every cue."
  [state]
  (lit-show-grid state (lit-cells state)))

(defn render-context-with-inputs
  "What every cue's render in one tick shares, made once per tick by the show
   clock: {:input-values :pulses :global-effects :zone-effects :zone-ctx
   :column-targets :cue-layout :show-target :global-ctx :show-grid (a delay)}."
  [state input-values global-clock pulses zone-ctx]
  (let [lit (lit-cells state)]
    {:input-values input-values
     :show-grid (delay (lit-show-grid state lit))
     :pulses pulses
     :column-targets (get-in state [:grid :column-targets])
     :cue-layout (grid/layout state :cues)
     :show-target (get-in state [:config :default-target])
     :global-effects (global-effects lit nil)
     :zone-effects (zone-effects lit)
     :zone-ctx zone-ctx
     :global-ctx (assoc (cue-timing/get-global-timing-context global-clock (ex/bpm state))
                        :input-values input-values
                        :pulses pulses)}))

(defn render-context
  "render-context-with-inputs from the input store's own values, each
   fader's added at [:macro slot] from its learned control; zone-ctx from
   app state's routing. For a render the show clock didn't set up."
  ([state input-values global-clock]
   (render-context state input-values global-clock nil))
  ([state input-values global-clock pulses]
   (render-context state input-values global-clock pulses
                   (zone-remap/routing-ctx (rig/routing (rig/routing-inputs state)))))
  ([state input-values global-clock pulses zone-ctx]
   (render-context-with-inputs state (faders/with-faders input-values (get-in state [:config :input :macro-map]))
                               global-clock pulses zone-ctx)))

(defn- render-preset-instance
  [preset-instance timing-ctx]
  (let [{:keys [preset-id params]} preset-instance]
    (if (seq params)
      (presets/generate-frame-with-params preset-id params timing-ctx)
      (presets/generate-frame preset-id timing-ctx))))

(defn preset-memo
  "A tick's memo of :generator presets' frames over prev (the last tick's preset-frames,
   or nil), by [cell item-id preset-id params], params bit for bit. No two slots share a
   frame: one drawn from another's gets its own, a cached :timed-generator's a twin. One thread."
  [prev]
  {:prev prev :next (HashMap.) :drawn (IdentityHashMap.)})

(defn preset-frames
  "The frames memo kept this tick, the next tick's prev: what this tick drew,
   so it holds at most two ticks' frames."
  [memo]
  (:next memo))

(defn- memo-frame
  [{:keys [^HashMap prev ^HashMap next]} k make]
  (if (.containsKey next k)
    (make)
    (let [frame (if-some [f (when prev (.get prev k))] f (make))]
      (.put next k frame)
      frame)))

(defn- own-frame
  [{:keys [^HashMap prev ^HashMap next ^IdentityHashMap drawn]} k frame]
  (cond
    (not (frame/any-points? frame)) frame
    (nil? (.putIfAbsent drawn frame k)) frame
    (.containsKey next k) (frame/twin frame)
    :else (let [was (when prev (.get prev k))
                kept (if (identical? frame (:of was)) was {:of frame :twin (frame/twin frame)})]
            (.put next k kept)
            (:twin kept))))

(defn- preset-renderer
  [memo cell]
  (if memo
    (fn [item timing-ctx]
      (let [{:keys [id preset-id params]} item]
        (if (:generator (presets/presets-by-id preset-id))
          (memo-frame memo [cell id preset-id params] #(render-preset-instance item timing-ctx))
          (own-frame memo [cell id preset-id params] (render-preset-instance item timing-ctx)))))
    render-preset-instance))

(defn- guarded-chain
  [k frame chain ctx]
  (try
    (let [out (effects/apply-effect-chain frame chain ctx)]
      (output-errors/ok! k)
      out)
    (catch Throwable e
      (output-errors/report! k e)
      frame)))

(defn chain-memo
  "A tick's memo over prev (the last chain-frames, or nil): clean static-chain? runs by [cell item-id zone],
   for the very input, equal effects and registry; joined children by [:join cell group-id zone],
   for the very frames. A slot seen twice a tick runs its own. One thread."
  [prev]
  {:prev prev :next (HashMap.)})

(defn chain-frames
  "The chain memo kept this tick, the next tick's prev: what this tick ran,
   so it holds at most two ticks' frames."
  [memo]
  (:next memo))

(defn- chain-hit
  [^HashMap prev slot frame effects registry]
  (when-let [entry (when prev (.get prev slot))]
    (when (and (identical? frame (:in entry))
               (identical? registry (:registry entry))
               (.equals ^Object (:effects entry) effects))
      entry)))

(defn- cached-chain
  [{:keys [^HashMap prev ^HashMap next]} slot k frame effects timing-ctx]
  (if (or (.containsKey next slot) (not (effects/static-chain? effects timing-ctx)))
    (guarded-chain k frame {:effects effects} timing-ctx)
    (let [registry @effects/!effect-registry]
      (try
        (let [out (if-let [entry (chain-hit prev slot frame effects registry)]
                    (let [run (:run entry)]
                      (.put next slot entry)
                      (effects/replay-reports! run)
                      (when (:deferred? run) ((:defer-final-xy! timing-ctx)))
                      (:out run))
                    (let [run (effects/chain-run frame {:effects effects} timing-ctx)]
                      (when (:clean? run)
                        (.put next slot {:in frame :effects effects :registry registry :run run}))
                      (:out run)))]
          (output-errors/ok! k)
          out)
        (catch Throwable e
          (output-errors/report! k e)
          frame)))))

(defn- active-effects
  [effects current-beats]
  (if (every? #(model/active-at? % current-beats) effects)
    effects
    (filterv #(model/active-at? % current-beats) effects)))

(defn- clamp-xy [f]
  (kr/run-kernel f kr/clamp-xy-kernel :xy))

(defn- apply-item-effects
  [frame item timing-ctx memo cell zone]
  (let [item-effects (active-effects (:effects item []) (playback/window-beats timing-ctx))]
    (cond
      (empty? item-effects) frame
      memo (cached-chain memo [cell (:id item) zone] [:item-effects (:id item)] frame item-effects timing-ctx)
      :else (guarded-chain [:item-effects (:id item)] frame {:effects item-effects} timing-ctx))))

(defn- same-frames?
  [^ArrayList a ^ArrayList b]
  (let [n (.size a)]
    (and (== n (.size b))
         (loop [i 0]
           (or (== i n)
               (and (identical? (.get a i) (.get b i))
                    (recur (inc i))))))))

(defn- kept-join
  [{:keys [^HashMap prev ^HashMap next]} slot frames]
  (if (.containsKey next slot)
    (frames/concatenate-frames frames)
    (let [was (when prev (.get prev slot))
          kept (if (and was (same-frames? (:joined was) frames))
                 was
                 {:joined frames :out (frames/concatenate-frames frames)})]
      (.put next slot kept)
      (:out kept))))

(defn- collect-frame
  [by-zone zone frame]
  (let [so-far (get by-zone zone)]
    (cond
      (nil? so-far) (assoc by-zone zone frame)
      (instance? ArrayList so-far) (do (.add ^ArrayList so-far frame) by-zone)
      :else (assoc by-zone zone (doto (ArrayList.) (.add so-far) (.add frame))))))

(defn- merge-key-frames
  ([frame-maps]
   (merge-key-frames frame-maps (fn [_ frames] (frames/concatenate-frames frames))))
  ([frame-maps join]
   (let [by-zone (reduce #(reduce-kv collect-frame %1 %2) {} frame-maps)]
     (reduce-kv (fn [acc zone frames]
                  (if (instance? ArrayList frames)
                    (assoc acc zone (join zone frames))
                    acc))
                by-zone
                by-zone))))

(defn- merge-group-frames
  [frame-maps chain-memo cell group-id]
  (if chain-memo
    (merge-key-frames frame-maps #(kept-join chain-memo [:join cell group-id %1] %2))
    (merge-key-frames frame-maps)))

(defn- render-item-tree-by-zone
  [render-preset {:keys [chain-memo cell] :as cache} item parent timing-ctx by-track fallback]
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
            (if-let [frame (render-preset item timing-ctx)]
              (let [frame-with-fx (apply-item-effects frame item timing-ctx chain-memo cell target)]
                (if (frame/any-points? frame-with-fx)
                  {target frame-with-fx}
                  {}))
              {})))

        (chains/group? item)
        (let [res (targets/resolve-item (:target item) (get by-track (:track-id item)) parent fallback)
              inherited (targets/inherited res (:id item))
              children (:items item [])
              child-key-frames (u/keepv
                               #(render-item-tree-by-zone render-preset cache % inherited timing-ctx by-track fallback)
                               children)
              merged-child-frames (merge-group-frames child-key-frames chain-memo cell (:id item))]
          (reduce-kv
           (fn [acc zone-id sub-frame]
             (let [processed-frame (apply-item-effects sub-frame item timing-ctx chain-memo cell zone-id)]
               (if (frame/any-points? processed-frame)
                 (assoc acc zone-id processed-frame)
                 acc)))
           {}
           merged-child-frames))

        :else {}))))

(defn- map-frames-once
  [frames-by-key f]
  (let [done (IdentityHashMap.)]
    (reduce-kv
     (fn [acc zone-id zone-frame]
       (if (frame/any-points? zone-frame)
         (assoc acc zone-id (if (.containsKey done zone-frame)
                              (.get done zone-frame)
                              (let [out (f zone-frame)]
                                (.put done zone-frame out)
                                out)))
         acc))
     {}
     frames-by-key)))

(defn- without-empty
  [frames-by-key]
  (if (reduce-kv (fn [_ _ frame] (if (frame/any-points? frame) true (reduced false))) true frames-by-key)
    frames-by-key
    (into {} (filter (comp frame/any-points? val)) frames-by-key)))

(defn apply-global-effects-once
  "This cue's pictures without its empty ones, each distinct picture through
   the effects grid's chain once; with no chain, the frames as they are."
  [frames-by-key global-effects global-ctx]
  (if global-effects
    (map-frames-once frames-by-key #(guarded-chain [:global-effects] % global-effects global-ctx))
    (without-empty frames-by-key)))

(defn- render-track-tree
  [tracks clip-maps-by-track timing-ctx]
  (merge-key-frames
   (mapv (fn [track]
           (let [inner (if (model/track-group? track)
                         (render-track-tree (:items track []) clip-maps-by-track timing-ctx)
                         (merge-key-frames (get clip-maps-by-track (:id track))))]
             (if (seq (:effects track))
               (reduce-kv (fn [acc zone-id frame]
                            (let [f (apply-item-effects frame track timing-ctx nil nil nil)]
                              (if (frame/any-points? f) (assoc acc zone-id f) acc)))
                          {} inner)
               inner)))
         tracks)))

(defn- stage-effects
  [cue-chain timing-ctx zone-effects global-ctx]
  (into (into []
              (comp (filter chains/item-enabled?)
                    (filter #(effects/zone-stage-effect? (effects/get-effect (:effect-id %))))
                    (map (fn [fx] {:key [:reroutes :cue (:id fx)] :effect fx :timing timing-ctx})))
              (:reroutes cue-chain))
        (map (fn [{:keys [effect]}]
               {:key [:reroutes :effects (:id effect)] :effect effect :timing global-ctx}))
        zone-effects))

(defn- run-zone-stage
  [frames stage-fx ctx]
  (reduce (fn [acc {:keys [key effect timing]}]
            (try
              (let [params (effects/resolve-effect-params effect timing)
                    run-zones (:run-zones (effects/get-effect (:effect-id effect)))
                    {:keys [frames f]} (run-zones (:frames acc) params ctx)]
                (output-errors/ok! key)
                (cond-> (assoc acc :frames frames)
                  f (update :fs conj f)))
              (catch Throwable e
                (output-errors/report! key e)
                acc)))
          {:frames frames :fs []}
          stage-fx))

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
    (effects/made-each-tick {:effect-id :intensity :enabled? true :params {:amount (Math/clamp (double v) 0.0 1.0)}})))

(defn cue-render
  "One playing cue's render in a tick, {:ctx :render-ctx}: its timing context, and
   the render context with its :cell and column's target. A replaying show has its own
   presses, look and curves; fader 1's dims after the grid's effects, Master included."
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
        col (when (grid/cue-key? cell) (first (grid/slot-in (:cue-layout render-ctx) (nth cell 1))))
        rc (assoc render-ctx :cell cell :column-target (when (some? col) (get (:column-targets render-ctx) col)))]
    (if-let [index (:index replay)]
      (let [beat (:effective-beats timing-ctx)
            window (model/window-beat beat cue-chain)]
        (if (replay/dark? index window)
          {:ctx ctx :render-ctx (assoc rc :dark? true)}
          (let [own (replay/pulses-at index beat {:bpm cue-bpm :tempos (:tempos cue-timing)
                                                  :wrapped? (:wrapped? cue-timing) :loop (:loop cue-chain)})
                joined (pulses/join-views (:pulses render-ctx) own)
                overridden (:overridden replay)
                grid (when (and (replay/look? index) (not (contains? overridden :look)))
                       (some-> (:show-grid render-ctx) deref))
                curves (when (seq (:slots index))
                         (not-empty (reduce dissoc (replay/automation-at index window) overridden)))
                dim (some-> (:slider-1 curves) dimmer)
                look (when grid (replay/look-at index window (:live-cells grid)))
                rc (if (identical? joined (:pulses render-ctx))
                     rc
                     (assoc rc :global-ctx (assoc (:global-ctx rc) :pulses joined)))]
            (cond-> {:ctx (cond-> (assoc ctx :pulses joined)
                            curves (assoc :input-values (show-input-values (:input-values render-ctx) curves)))
                     :render-ctx (cond-> rc
                                   grid (assoc :global-effects (:global-effects grid))
                                   dim (update-in [:global-effects :effects] (fnil conj []) dim)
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

(defn- step-clock
  [timing-ctx global-ctx]
  {:beats {:cue (playback/window-beats timing-ctx)
           :global (cue-timing/finite-or (:effective-beats global-ctx) 0.0)}
   :pulses (or (:pulses timing-ctx) (:pulses global-ctx))})

(declare render-frames)

(defn generate-frames-by-zone
  "A cue's frames, {target frame}: items as targets/resolve-item sends them, the
   zone stage, the global point effects; render-ctx's :preset-memo and
   :chain-memo keep untimed presets and static chains. Meta :target-step."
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
  [cue-chain timing-ctx {:keys [global-effects global-ctx item-points? column-target show-target zone-effects zone-ctx audition soloed pass show-look
                                preset-memo chain-memo cell]}]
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
         items (let [playing (model/playing-items cue-chain {:audition audition :soloed soloed :pass pass})]
                 (if (reduce #(if (no-light? %2) (reduced true) false) false playing)
                   (u/removev no-light? playing)
                   playing))
         by-track (targets/track-targets tracks)
         timing-ctx (if (:loop cue-chain)
                      (assoc timing-ctx :window-beats (model/window-beat (:effective-beats timing-ctx) cue-chain))
                      timing-ctx)
         ts (targets/cue-steps cue-chain)
         target-step (when ts (target-steps/step ts (step-clock timing-ctx global-ctx)))
         fallback (targets/cue-fallback (:target cue-chain) column-target show-target nil
                                        (when ts (target-steps/target-at ts target-step)))
         timeline? (cue-chains/timeline-cue? cue-chain)
         render-preset (preset-renderer preset-memo cell)
         cache {:chain-memo chain-memo :cell cell}
         item-key-frames (u/keepv
                         (fn [item]
                           (if timeline?
                             (if-not (model/active-at? item (playback/window-beats timing-ctx))
                               {}
                               (let [ctx (playback/clip-timing-ctx timing-ctx item bpm)]
                                 (if (neg? (double (:effective-beats ctx)))
                                   {}
                                   (render-item-tree-by-zone render-preset cache item nil ctx by-track fallback))))
                             (render-item-tree-by-zone render-preset cache item nil timing-ctx by-track fallback)))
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
                    (assoc global-ctx :defer-final-xy! defer-final!))
         stage-fx (stage-effects cue-chain timing-ctx zone-effects grid-ctx)
         stage (when (seq stage-fx)
                 (run-zone-stage combined-by-zone stage-fx zone-ctx))
         staged (if stage (:frames stage) combined-by-zone)
         looked (if (seq show-look) (apply-show-look staged show-look (dissoc timing-ctx :param-automation :automation-touch)) staged)
         pictures (apply-global-effects-once looked global-effects grid-ctx)]
     (cond-> pictures
       @needs-xy-clamp? (map-frames-once clamp-xy)
       (or item-points? ts)
       (with-meta (cond-> {}
                    item-points? (assoc :item-points (reduce zone-remap/rekey-item-points
                                                             (into []
                                                                   (keep (fn [[item by-zone]]
                                                                           (when (seq by-zone)
                                                                             [(:id item) (update-vals by-zone count)])))
                                                                   (map vector items item-key-frames))
                                                             (:fs stage)))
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
   nil when nothing reaches pid. The 4-arity reads pictures (cue-pictures)."
  ([cues routing pid]
   (when (contains? (:outputs routing) pid)
     (laser-frame cues (compose/cue-pictures cues routing) routing pid)))
  ([cues pictures routing pid]
   (when-let [{:keys [frame regions no-room?]} (compose/projector-frame cues pictures routing pid)]
     (let [{:keys [scan-rate fit]} (get-in routing [:outputs pid])]
       (cond-> (assoc (fit-guard/guard frame scan-rate fit) :regions regions)
         no-room? (assoc :no-room? true))))))

(defn laser-frames
  "{pid (delay (laser-frame cues @pictures routing pid))} per laser of routing ({} with
   no cues): the tick's :composed. All lasers share pictures, one delayed cue-pictures
   (the 2-arity's own), so a cue fans out once; a throw rethrows to each."
  ([cues routing]
   (laser-frames cues (delay (compose/cue-pictures cues routing)) routing))
  ([cues pictures routing]
   (if (seq cues)
     (into {} (map (fn [pid] [pid (delay (laser-frame cues @pictures routing pid))])) (keys (:outputs routing)))
     {})))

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
