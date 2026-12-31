(ns laser-show.animation.chain-paths
  "Where each chain domain keeps its items in app state, and its editor's UI
   state; the address of each hierarchical list (cue-list and the rest), which
   its events carry and its selection is kept under. Pure."
  (:require [laser-show.state.grid :as grid]
            [laser-show.timeline.shows :as shows]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn chain-config
  "{:items-path :metadata-path :ui-path :domain :entity-key} of domain's chain at
   entity-key: an effect cell's id, a cue's id, a projector, or inside a cue
   by playback key (:timeline-items, :timeline-tracks, :cue-reroutes)."
  [domain entity-key]
  (let [base-path (case domain
                    (:timeline-items :timeline-tracks :cue-reroutes) (shows/cue-path entity-key)
                    [:chains domain entity-key])]
    {:items-path (conj base-path (case domain
                                   :timeline-tracks :tracks
                                   :cue-reroutes :reroutes
                                   :items))
     :metadata-path base-path
     :ui-path (case domain
                :effect-chains [:ui :dialogs :effect-chain-editor]
                :cue-chains [:ui :dialogs :cue-chain-editor]
                :projector-effects [:ui :projector-effect-ui-state entity-key]
                :timeline-items [:ui :dialogs :timeline-cue-editor :effect-ui :items]
                :timeline-tracks [:ui :dialogs :timeline-cue-editor :effect-ui :tracks]
                :cue-reroutes [:ui :dialogs :reroute-editor])
     :domain domain
     :entity-key entity-key}))

(defn cue-list
  "The address of the list of the items of the cue cue-key names."
  [cue-key]
  {:domain :cue-chains :entity-key (grid/key-id cue-key)})

(defn effects-of
  "The address of the list of the effects of item item-id in cue-items, a cue-list."
  [cue-items item-id]
  (assoc cue-items :owner-id item-id))

(defn cell-list
  "The address of the list of the effects cell cell-key names."
  [cell-key]
  {:domain :effect-chains :entity-key (grid/key-id cell-key)})

(defn laser-list
  "The address of the list of a laser's calibration effects."
  [projector-id]
  {:domain :projector-effects :entity-key projector-id})

(defn tracks-list
  "The address of the list of a show's tracks."
  [show-id]
  {:domain :timeline-tracks :entity-key (shows/play-key show-id)})

(defn list-address?
  "Is x an address one of cue-list, effects-of, cell-list, laser-list and
   tracks-list makes, whether or not its list is still there?"
  [{:keys [domain entity-key owner-id] :as x}]
  (and (case domain
         (:cue-chains :effect-chains) (uuid? entity-key)
         :projector-effects (some? entity-key)
         :timeline-tracks (shows/play-key? entity-key)
         false)
       (or (not (contains? x :owner-id))
           (and (= :cue-chains domain) (some? owner-id)))))

(def address-keys
  "What an edit's event names its effect by; :shared-with holds {:owner-id
   :effect-instance-id} of each other clip's effect the edit is for too."
  [:domain :entity-key :effect-path :effect-instance-id :owner-id :shared-with])

(defn ui-key
  "The key an effect's UI state (:ui-modes, :selected-keyframes, :marked-keyframes, :keyframe-params) is kept under at
   :ui-path: its :effect-instance-id, so it follows the effect through a reorder;
   else its :effect-path."
  [{:keys [effect-instance-id effect-path]}]
  (if (some? effect-instance-id) effect-instance-id effect-path))

(defn play-key-of-edit
  "The playback key of the cue or show an edit of domain's chain at entity-key
   is in; nil for an effect cell's or a projector's chain, which run on every
   cue."
  [domain entity-key]
  (case domain
    :cue-chains (grid/cue-key entity-key)
    (:timeline-items :timeline-tracks :cue-reroutes) entity-key
    nil))

(defn show-of-edit
  "The id of the show an edit of domain's chain at entity-key is in: a
   timeline domain at a show's playback key; nil otherwise. Only an edit in
   a show overrides its automation (C-4.3)."
  [domain entity-key]
  (when (#{:timeline-items :timeline-tracks} domain)
    (shows/key-show-id entity-key)))
