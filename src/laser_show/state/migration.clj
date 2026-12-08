(ns laser-show.state.migration
  "Converting old shows on load (plans/2026-11-19-zones/01 §11, 04 §4).
   Pure, silent and safe to run twice: each row looks at the data, not at a
   flag. apply-loaded-project runs it before the saved baseline is taken, so
   a converted show isn't unsaved.

   Z2's rows run when the loaded hardware.edn has no :rig (every file Z2
   saves has one). They are two functions, so the rig file (ZR) runs them
   apart: show-rows (the groups) on every Open of an old show, judged by
   its own hardware, and rig-rows (the projectors) only on a show's
   hardware, before its lasers are set up or imported (zones-z2-show,
   zones-z2-rig).

   Z4's rows (zones-z4, cue-z4; 06 §8.3) run after them, so a reference to a
   removed built-in already names the automatic group: every way an old show
   routed becomes a :target, and the Zone Selector goes.

   keyframe-defaults gives a keyframe animation missing a setting the one it
   is made with, vibe-role-defaults a vibe's HIT or ACCENT missing its mode
   or length a new vibe's, and retired-keys runs last: it drops what nothing reads
   any more."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.keyframes :as kf]
            [laser-show.common.util :as u]
            [laser-show.routing.refs :as refs]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.vibes.library :as library]))

(defn- zone-selector? [fx]
  (= :zone-selector (:effect-id fx)))

(defn- all-membership
  [output]
  (let [groups (:zone-groups output)
        all? (boolean (some #{:all} groups))]
    (cond-> output
      (not (contains? output :exclude-from-all?)) (assoc :exclude-from-all? (not all?))
      all? (assoc :zone-groups (u/removev #{:all} groups)))))

(defn- with-stable-ids
  [projectors]
  (let [settled (rig/settled-ids projectors)]
    (reduce-kv (fn [ps id p]
                 (if (contains? p :stable-id) ps (assoc-in ps [id :stable-id] (get settled id))))
               projectors
               projectors)))

(defn rig-rows
  "hardware (a map with :projectors and :virtual-projectors) with every
   output's All membership converted and every projector given a stable id.
   No order is written: rig/effective-order reads IP, then name (04 S-11)."
  [hardware]
  (cond-> hardware
    (:projectors hardware) (update :projectors #(with-stable-ids (update-vals % all-membership)))
    (:virtual-projectors hardware) (update :virtual-projectors #(update-vals % all-membership))))

(defn- old-ref
  [smap ref]
  (if (and (some? ref) (contains? smap ref)) (get smap ref) ref))

(defn- old-effect
  [fx smap]
  (cond
    (chains/group? fx) (u/update-same fx :items (fn [fxs] (u/mapv-same #(old-effect % smap) fxs)))
    (zone-selector? fx)
    (-> fx
        (u/update-same :params (fn [p] (u/update-same p :target-zone #(old-ref smap %))))
        (u/update-same :keyframe-modulator
                     (fn [km]
                       (u/update-same km :keyframes
                                    (fn [kfs]
                                      (u/mapv-same (fn [kf] (u/update-same kf :params (fn [p] (u/update-same p :target-zone #(old-ref smap %)))))
                                                 kfs))))))
    :else fx))

(defn- old-node
  [node smap]
  (if (map? node)
    (-> node
        (u/update-same :zone-group-id #(old-ref smap %))
        (u/update-same :effects (fn [fxs] (u/mapv-same #(old-effect % smap) fxs)))
        (u/update-same :items (fn [nodes] (u/mapv-same #(old-node % smap) nodes))))
    node))

(defn- old-keys
  [state smap]
  (let [cue (fn [c]
              (if (map? c)
                (-> c
                    (u/update-same :destination-zone (fn [d] (u/update-same d :zone-group-id #(old-ref smap %))))
                    (u/update-same :items (fn [nodes] (u/mapv-same #(old-node % smap) nodes)))
                    (u/update-same :tracks (fn [nodes] (u/mapv-same #(old-node % smap) nodes))))
                c))
        cell (fn [c] (if (map? c) (u/update-same c :items (fn [fxs] (u/mapv-same #(old-effect % smap) fxs))) c))]
    (-> state
        (u/update-same :chains (fn [chains]
                               (-> chains
                                   (u/update-same :cue-chains #(u/update-vals-same % cue))
                                   (u/update-same :effect-chains #(u/update-vals-same % cell)))))
        (u/update-same :config (fn [config]
                               (u/update-same config :preview
                                            (fn [preview]
                                              (u/update-same preview :grid-cells
                                                           (fn [cells]
                                                             (if (vector? cells)
                                                               (u/mapv-same #(if (map? %) (u/update-same % :zone-group-id (fn [z] (old-ref smap z))) %) cells)
                                                               cells))))))))))

(def ^:private built-ins
  [[:left :auto/left "Left"] [:right :auto/right "Right"] [:center :auto/center "Center"]])

(defn show-rows
  "state with the built-in :left, :right and :center converted: one no
   projector or virtual projector of the loaded hardware lists (on or off)
   goes, and every reference to it (routing.refs, and an old show's own
   keys, old-keys) names the automatic group instead; one that is listed
   stays, as \"Left (manual)\" while it is still called \"Left\". A built-in
   deleted before is left alone, and so is what names it (04 S-12). All's
   definition goes: All is built in (04 S-9)."
  [state hardware]
  (let [outputs (concat (vals (:projectors hardware)) (vals (:virtual-projectors hardware)))
        listed? (fn [group] (some #(some #{group} (:zone-groups %)) outputs))]
    (reduce (fn [s [old auto label]]
              (cond
                (not (contains? (:zone-groups s) old)) s
                (listed? old) (cond-> s
                                (= label (get-in s [:zone-groups old :name]))
                                (assoc-in [:zone-groups old :name] (str label " (manual)")))
                :else (-> s
                          (update :zone-groups dissoc old)
                          (old-keys {old auto})
                          (refs/replace-refs {old auto}))))
            (cond-> state
              (contains? (:zone-groups state) :all) (update :zone-groups dissoc :all))
            built-ins)))

(defn old-hardware?
  "Is hardware (a hardware.edn) from before Z2: no :rig (every file Z2 saves
   has one)?"
  [hardware]
  (not (contains? hardware :rig)))

(defn zones-z2
  "Z2's rows (04 §4), when hardware (the loaded hardware.edn) has no :rig:
   show-rows, then rig-rows over state's projectors and virtual projectors.
   state comes back identical when the file has a :rig. From ZR on a show's
   load runs only the show half (zones-z2-show): the rig isn't the show's."
  [state hardware]
  (if (contains? hardware :rig)
    state
    (merge (show-rows state hardware)
           (rig-rows (select-keys state [:projectors :virtual-projectors])))))

(defn zones-z2-show
  "Z2's show rows on a show just opened (zones plan ZR), when its hardware
   is from before Z2: the built-in groups judged by the show's own hardware
   (09 S-ZR-7), not by this rig's."
  [state hardware]
  (if (old-hardware? hardware)
    (show-rows state hardware)
    state))

(defn zones-z2-rig
  "Z2's rig rows on a show's own hardware (zones plan ZR), when it is from
   before Z2: just before its lasers are set up on this rig or imported."
  [hardware]
  (if (old-hardware? hardware)
    (rig-rows hardware)
    hardware))

(defn effects-z4
  "effects without a Zone Selector, inside effect groups too: routing reads
   no raw parameter (spec §2), and one left behind would do nothing. The
   same vector when there is none."
  [effects]
  (if (and (vector? effects) (some #(or (zone-selector? %) (chains/group? %)) effects))
    (let [kept (u/removev zone-selector? effects)
          kept (u/mapv-same #(if (chains/group? %) (u/update-same % :items effects-z4) %) kept)]
      (if (and (= (count kept) (count effects)) (every? true? (map identical? kept effects)))
        effects
        kept))
    effects))

(defn- selector-target
  [effects]
  (when-let [fx (u/seek #(and (zone-selector? %) (chains/item-enabled? %)) effects)]
    (get-in fx [:params :target-zone])))

(defn- node-z4
  [node track?]
  (if-not (map? node)
    node
    (let [own (when (contains? node :zone-group-id) (:zone-group-id node))
          target (when-not (contains? node :target)
                   (targets/normalize-target
                    (if (some? own) own (when-not track? (selector-target (:effects node))))))]
      (cond-> node
        (contains? node :zone-group-id) (dissoc :zone-group-id)
        (some? target) (assoc :target target)
        true (u/update-same :effects effects-z4)
        true (u/update-same :items #(u/mapv-same (fn [child] (node-z4 child track?)) %))))))

(defn items-z4
  "Cue chain items (presets, groups, clips) in Z4's form: what a paste from
   an older build brings in."
  [items]
  (u/mapv-same #(node-z4 % false) items))

(defn cue-z4
  "A cue in Z4's form (06 §8.3): its [:destination-zone :zone-group-id] is
   its :target (All, or none, is no target: it inherits, down to All on an
   old show), every :zone-group-id is a :target, an item's first Zone
   Selector on gives it its target when it had none, and every Zone
   Selector goes. Looks at the data, not at a flag: a cue in Z4's form comes
   back identical?."
  [cue]
  (if-not (map? cue)
    cue
    (let [dest (targets/normalize-target (get-in cue [:destination-zone :zone-group-id]))
          target (when-not (or (contains? cue :target) (= :all dest)) dest)]
      (cond-> cue
        (contains? cue :destination-zone) (dissoc :destination-zone)
        (some? target) (assoc :target target)
        true (u/update-same :items items-z4)
        true (u/update-same :tracks #(u/mapv-same (fn [t] (node-z4 t true)) %))))))

(defn- cell-z4
  [cell]
  (cond
    (not (map? cell)) cell
    (contains? cell :target) (if (contains? cell :zone-group-id) (dissoc cell :zone-group-id) cell)
    (contains? cell :zone-group-id) (-> cell (assoc :target (:zone-group-id cell)) (dissoc :zone-group-id))
    :else cell))

(defn zones-z4
  "Z4's rows on a loaded show (06 §8.3): every cue in Z4's form (cue-z4),
   every Zone Selector out of the effects grid (one there never routed,
   probe v20), the preview's cells {:target …}. Run after Z2's rows, before
   the saved baseline is taken, so a converted show isn't unsaved. state
   comes back identical? when there is nothing to convert."
  [state]
  (-> state
      (u/update-same :chains
                   (fn [chains]
                     (-> chains
                         (u/update-same :cue-chains #(u/update-vals-same % cue-z4))
                         (u/update-same :effect-chains #(u/update-vals-same % (fn [cell] (if (map? cell) (u/update-same cell :items effects-z4) cell)))))))
      (u/update-same :config
                   (fn [config]
                     (u/update-same config :preview
                                  (fn [preview]
                                    (u/update-same preview :grid-cells #(if (vector? %) (u/mapv-same cell-z4 %) %))))))))

(defn keyframes-filled
  "x (chains, or any part of them) with every keyframe animation in it (an
   effect's :keyframe-modulator) given each setting of
   keyframes/default-config it is missing. The same x (identical?) when none
   misses one."
  [x]
  (cond
    (map? x) (let [x (u/update-vals-same x keyframes-filled)
                   km (:keyframe-modulator x)]
               (if (and (map? km) (not-every? #(contains? km %) (keys kf/default-config)))
                 (assoc x :keyframe-modulator (merge kf/default-config km))
                 x))
    (vector? x) (u/mapv-same keyframes-filled x)
    :else x))

(defn keyframe-defaults
  "state with every keyframe animation in its chains (keyframes-filled),
   as one is made with every setting. The same state (identical?) when none
   misses one."
  [state]
  (u/update-same state :chains keyframes-filled))

(def ^:private role-settings [:mode :beats])

(defn- role-filled
  [role-key made role]
  (if-let [bad (and (map? role)
                    (seq (remove #(library/role-option? role-key % (get role %)) role-settings)))]
    (merge role (select-keys made bad))
    role))

(defn- vibe-filled
  [vibe]
  (if (map? vibe)
    (let [made (library/new-vibe (:id vibe) 1 (:name vibe))]
      (-> vibe
          (u/update-same :hit #(role-filled :hit (:hit made) %))
          (u/update-same :accent #(role-filled :accent (:accent made) %))))
    vibe))

(defn vibe-role-defaults
  "state with each vibe's HIT and ACCENT given the :mode and :beats it is
   missing, or has saved as a value no edit makes (library/role-option?),
   as library/new-vibe makes them (HIT 1 beat, ACCENT 2, both decaying).
   The same state (identical?) when none needs one."
  [state]
  (u/update-same state :config
                 (fn [config]
                   (u/update-same config :vibes
                                  (fn [vibes]
                                    (u/update-same vibes :library #(u/update-vals-same % vibe-filled)))))))

(defn retired-keys
  "state without the keys nothing reads any more, so an old show doesn't
   carry them on: the preview's zone-group filter, [:config :preview
   :zone-group-filter] (no view has one). The same state (identical?) when
   it has none."
  [state]
  (u/update-same state :config
               (fn [config]
                 (u/update-same config :preview
                              (fn [preview]
                                (if (and (map? preview) (contains? preview :zone-group-filter))
                                  (dissoc preview :zone-group-filter)
                                  preview))))))
