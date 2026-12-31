(ns laser-show.events.handlers.timeline.common
  "Shared state/view accessors, selection pruning, and timeline op application
   for events.handlers.timeline and its sub-namespaces."
  (:require [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))

(defn view-path [show-id] [:ui :timeline-editor show-id])

(defn view-get [state show-id k]
  (get (editor-defaults/view (get-in state (view-path show-id))) k))

(defn view-assoc [state show-id k v]
  (assoc-in state (conj (view-path show-id) k) v))

(defn prefs-get [state ks]
  (get-in state (into [:ui :timeline-prefs] ks)))

(defn prefs-assoc [state ks v]
  (assoc-in state (into [:ui :timeline-prefs] ks) v))

(defn select-track-in-sidebar [state show-id track-id]
  (update-in state [:list-ui (chain-paths/tracks-list show-id)] assoc
             :selected-ids (if track-id #{track-id} #{})
             :last-selected-id track-id))

(defn snap-opts
  [state]
  (prefs-get state [:snap]))

(defn snap-item-beats
  [e]
  (when (vector? e)
    (cue-timing/finite (second e))))

(defn- shown-lane-tracks
  [tracks]
  (into #{}
        (comp (filter #(and (model/leaf-track? %) (:takes-shown? %) (seq (:takes %)))) (map :id))
        (tree-seq model/track-group? #(:items % []) {:type :group :items tracks})))

(defn shown-lanes
  [state show-id cue]
  (let [ui (editor-defaults/view (get-in state (view-path show-id)))]
    (layout/shown-lanes cue ui)))

(defn prune-auto-selection
  [state show-id cue]
  (if-let [sel (view-get state show-id :auto-selection)]
    (let [shown (shown-lanes state show-id cue)
          lanes (filterv shown (:lanes sel))]
      (cond
        (= lanes (:lanes sel)) state
        (empty? lanes) (update-in state (view-path show-id) dissoc :auto-selection)
        :else (view-assoc state show-id :auto-selection (assoc sel :lanes lanes))))
    state))

(defn prune-auto-point
  [state show-id cue]
  (if-let [{:keys [lane]} (view-get state show-id :auto-point)]
    (cond-> state
      (not-any? #(= lane (:id %)) (layout/shown-rows cue (editor-defaults/view (get-in state (view-path show-id))))) (update-in (view-path show-id) dissoc :auto-point))
    state))

(defn move-cursor
  "The cursor put at beat by hand: no point stays picked, and the preview goes with it
   (:cursor-led?) until something is selected."
  [state show-id beat]
  (update-in state (view-path show-id)
             #(-> % (assoc :cursor-beat beat :cursor-led? true) (dissoc :auto-point))))

(defn set-selection
  [state show-id selection]
  (-> (view-assoc state show-id :selection selection)
      (update-in (view-path show-id) dissoc :auto-point :cursor-led?)
      (prune-auto-selection show-id (shows/show-at state show-id))))

(defn- drop-selections
  [state show-id & ks]
  (apply update-in state (view-path show-id) dissoc ks))

(defn select-clips
  "The clips ids selected, in place of the time and the automation selected."
  [state show-id ids]
  (-> (set-selection state show-id ids)
      (drop-selections show-id :time-selection :auto-selection)))

(defn select-time
  "time-selection ({:from :to :lanes}) selected, in place of every other selection; with no
   length it leaves the clips selected."
  [state show-id time-selection]
  (cond-> (-> (view-assoc state show-id :time-selection time-selection)
              (drop-selections show-id :range :auto-selection))
    (region/active-time-selection? time-selection) (set-selection show-id #{})))

(defn select-range
  "take-range ({:track-id :take-id :start :end}) selected, in place of every other selection."
  [state show-id take-range]
  (-> (view-assoc state show-id :range take-range)
      (drop-selections show-id :time-selection :auto-selection)
      (set-selection show-id #{})))

(defn select-automation
  "auto-selection ({:lanes :start :end}) selected, in place of the time or range selected. The
   clips stay selected, so the card of the effect it automates stays open."
  [state show-id auto-selection]
  (-> (view-assoc state show-id :auto-selection auto-selection)
      (drop-selections show-id :time-selection :range :auto-point)))

(defn select-point
  "auto-point ({:lane :beat :index}) selected, in place of the time or range selected. The clips
   and the automation selected stay: a drag of a point in it moves them all."
  [state show-id auto-point]
  (-> (view-assoc state show-id :auto-point auto-point)
      (drop-selections show-id :time-selection :range)))

(defn- prune-time-selection
  [state show-id cue]
  (if-let [sel (view-get state show-id :time-selection)]
    (let [clip-tracks (model/clip-track-ids (:tracks cue))
          by-track (model/takes-by-track (:tracks cue))
          shown (shown-lane-tracks (:tracks cue))
          lane-ok? (fn [{:keys [track take]}]
                     (and (contains? clip-tracks track)
                          (or (nil? take)
                              (and (contains? shown track)
                                   (some #(= take (:id %)) (get by-track track))))))
          lanes (filterv lane-ok? (:lanes sel))]
      (cond
        (= lanes (:lanes sel)) state
        (empty? lanes) (update-in state (view-path show-id) dissoc :time-selection)
        :else (view-assoc state show-id :time-selection (assoc sel :lanes lanes))))
    state))

(defn prune-selection
  [state show-id cue]
  (let [items (:items cue [])
        tracks (:tracks cue [])
        sel (view-get state show-id :selection)
        sel-range (view-get state show-id :range)
        audition (view-get state show-id :audition)
        shown (delay (shown-lane-tracks tracks))
        by-track (delay (model/takes-by-track tracks))
        lane-ok? (fn [t k] (and (contains? @shown t) (some #(= k (:id %)) (get @by-track t))))
        sel' (if (empty? sel)
               sel
               (let [ok (into #{} (keep #(when (or (nil? (:take-id %)) (contains? @shown (:track-id %))) (:id %))) items)]
                 (if (every? ok sel) sel (into #{} (filter ok) sel))))
        range-ok? (or (nil? sel-range)
                      (if (:take-id sel-range)
                        (lane-ok? (:track-id sel-range) (:take-id sel-range))
                        (contains? (model/leaf-track-ids tracks) (:track-id sel-range))))
        audition' (when (seq audition) (into {} (filter (fn [[t k]] (lane-ok? t k))) audition))
        soloed (view-get state show-id :soloed)
        valid-tracks (when (seq soloed) (set (map :id (tree-seq model/track-group? #(:items % []) {:type :group :items tracks}))))
        soloed' (when (seq soloed) (into #{} (filter valid-tracks) soloed))
        open (view-get state show-id :open-clips)
        opened (set (vals open))
        open' (into {} (comp (filter #(contains? opened (:id %))) (map (juxt :track-id :id))) items)]
    (cond-> state
      (not= sel sel') (set-selection show-id sel')
      (not range-ok?) (update-in (view-path show-id) dissoc :range)
      (and (seq audition) (not= audition audition')) (view-assoc show-id :audition audition')
      (and (seq soloed) (not= soloed soloed')) (view-assoc show-id :soloed soloed')
      (not= open open') (view-assoc show-id :open-clips open')
      true (prune-time-selection show-id cue)
      true (prune-auto-selection show-id cue)
      true (prune-auto-point show-id cue))))

(defn apply-op-to-state
  [state show-id op]
  (if-let [cue (shows/show-at state show-id)]
    (let [cue' (model/apply-op cue op {:snap (snap-opts state)})]
      (if (identical? cue cue')
        state
        (-> state
            (assoc-in (shows/show-path show-id) cue')
            (prune-selection show-id cue'))))
    state))

(defn op-effects
  [state show-id op]
  (let [new-state (apply-op-to-state state show-id op)]
    (cond-> {:state new-state}
      (not (identical? state new-state)) (assoc :history/description (model/op-label op)))))

(defn selected-track-id
  [state show-id]
  (first (get-in state [:list-ui (chain-paths/tracks-list show-id) :selected-ids])))

(defn grid-cue-content
  "A clip of the grid cue id without a place in a show: a :group of copies of
   its items; nil when it has none."
  [state id]
  (let [grid-cue (get-in state [:chains :cue-chains id])]
    (when (seq (:items grid-cue))
      {:type :group
       :name (or (:name grid-cue) "Grid Cue")
       :enabled? true
       :items (chains/deep-copy-items (vec (:items grid-cue)))})))

(defn- picked-clips
  [cue ids]
  (let [with-presses (model/with-partners (:items cue []) ids)]
    (filterv #(or (contains? ids (:id %)) (and (takes/mark? %) (contains? with-presses (:id %))))
             (:items cue []))))

(defn clip-regions
  "The regions of the clips ids alone, each with the press that played it."
  [cue ids]
  (region/clips->regions (picked-clips cue (set ids))))

(defn selected-regions
  "What Cut, Copy and Duplicate act on: the time selected on its lanes, else the clips selected."
  [state show-id cue]
  (let [ts (view-get state show-id :time-selection)]
    (if (region/active-time-selection? ts)
      (region/selection->regions cue ts)
      (clip-regions cue (view-get state show-id :selection)))))

(defn show-clip [state show-id clip-id]
  (item-tree/find-by-id (:items (shows/show-at state show-id) []) clip-id))

(defn show-clips
  "The clips of show-id with one of clip-ids that are still there, in the show's order, one
   inside a grid cue's clip too."
  [state show-id clip-ids]
  (item-tree/collect-by-ids (:items (shows/show-at state show-id) []) clip-ids))

(defn set-clip-params [state show-id clip-ids new-params]
  (if (and (some? new-params) (seq clip-ids))
    (op-effects state show-id {:op :set-clip-params :clip-ids clip-ids :params new-params})
    {:state state}))
