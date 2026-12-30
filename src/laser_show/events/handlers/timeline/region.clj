(ns laser-show.events.handlers.timeline.region
  "Timeline region and time-command event handlers: time selection, cut/copy/paste,
   duplicate, split, deactivate, silence/delete/consolidate, nudge, and loop span."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.events.helpers :as h]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.shows :as shows]))

(defn- time-span-of
  [state show-id cue]
  (region/span-of cue (tc/view-get state show-id :time-selection) (tc/view-get state show-id :selection)))

(defn handle-insert-silence
  [{:keys [show-id at duration state]}]
  (let [cue (shows/show-at state show-id)
        span (time-span-of state show-id cue)
        grid (editor-defaults/grid-step (tc/snap-opts state))
        pos (double (or at (first span) (tc/view-get state show-id :cursor-beat)))
        dur (double (or duration (when span (- (double (second span)) (double (first span)))) grid))]
    (tc/op-effects state show-id {:op :insert-silence :at pos :duration dur})))

(defn handle-delete-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (tc/op-effects state show-id {:op :delete-time :from s :to e})
      {:state state})))

(defn handle-copy-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (if-let [clip (some-> (region/copy-time cue s e) (clipboard/region-clip (System/currentTimeMillis)))]
        {:state (assoc-in state [:ui :clipboard] clip)
         :clipboard/write clip}
        {:state state})
      {:state state})))

(defn handle-cut-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (let [clip (some-> (region/copy-time cue s e) (clipboard/region-clip (System/currentTimeMillis)))
            res (tc/op-effects state show-id {:op :delete-time :from s :to e})]
        (cond-> (assoc res :history/description "Cut Time")
          clip (-> (update :state assoc-in [:ui :clipboard] clip)
                   (assoc :clipboard/write clip))))
      {:state state})))

(defn handle-paste-time
  [{:keys [show-id state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [region-data (clipboard/payload clip :timeline-region)]
        (let [at (max 0.0 (model/snap (tc/view-get s show-id :cursor-beat) (tc/snap-opts s)))]
          (tc/op-effects s show-id {:op :paste-time :clip region-data :at at}))))))

(defn handle-duplicate-time
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (time-span-of state show-id cue)]
      (let [dur (- (double e) (double s))
            res (tc/op-effects state show-id {:op :duplicate-time :from s :to e})
            ts (tc/view-get state show-id :time-selection)]
        (cond-> res
          ts (update :state tc/view-assoc show-id :time-selection
                     (assoc ts :from e :to (+ (double e) dur)))))
      {:state state})))

(defn- stretch-regions
  [state show-id cue]
  (let [ts (tc/view-get state show-id :time-selection)
        selection (tc/view-get state show-id :selection)]
    (region/selection->regions cue (if (region/active-time-selection? ts)
                                     ts
                                     (region/selection-for-clips (filterv #(contains? selection (:id %)) (:items cue [])))))))

(defn handle-consolidate
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        rs (stretch-regions state show-id cue)]
    (if (seq rs)
      (tc/op-effects state show-id {:op :consolidate :regions rs})
      {:state state})))

(defn handle-select-time
  [{:keys [show-id from to lanes extend? snap? state]}]
  (let [cue (shows/show-at state show-id)
        snap-fn (if (false? snap?) #(max 0.0 (double %)) #(max 0.0 (model/snap % (tc/snap-opts state))))
        s (cue-timing/finite from)
        e (cue-timing/finite to)]
    (if-not (and s e (seq lanes))
      {:state state}
      (let [a (snap-fn (min (double s) (double e)))
            b (snap-fn (max (double s) (double e)))
            current (when extend? (tc/view-get state show-id :time-selection))
            merged (if current
                     {:from (min (double (:from current)) a)
                      :to (max (double (:to current)) b)
                      :lanes (vec (distinct (concat (:lanes current) lanes)))}
                     {:from a :to b :lanes (vec (distinct lanes))})
            rs (region/selection->regions cue merged)]
        (if (empty? rs)
          {:state state}
          (let [clean {:from (:from merged) :to (:to merged)
                       :lanes (mapv #(select-keys % [:track :take]) rs)}]
            {:state (cond-> (-> (tc/view-assoc state show-id :time-selection clean)
                                (update-in (tc/view-path show-id) dissoc :auto-selection))
                      (< (:from clean) (:to clean)) (tc/set-selection show-id #{}))}))))))

(defn handle-delete-selection
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        ts (tc/view-get state show-id :time-selection)
        selection (tc/view-get state show-id :selection)]
    (cond
      (and ts (< (double (:from ts)) (double (:to ts))) (seq (:lanes ts)))
      (let [rs (region/selection->regions cue ts)]
        (if (seq rs)
          (tc/op-effects state show-id {:op :clear-region :regions rs})
          {:state state}))

      (seq selection)
      (tc/op-effects state show-id {:op :delete-clips :clip-ids selection})

      :else {:state state})))

(defn handle-copy-region
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        rs (tc/selected-regions state show-id cue)
        clip (some-> (region/copy cue rs) (clipboard/region-clip (System/currentTimeMillis)))]
    (if clip
      {:state (assoc-in state [:ui :clipboard] clip)
       :clipboard/write clip}
      {:state state})))

(defn handle-cut-region
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        rs (tc/selected-regions state show-id cue)
        clip (some-> (region/copy cue rs) (clipboard/region-clip (System/currentTimeMillis)))]
    (if-not clip
      {:state state}
      (let [res (tc/op-effects state show-id {:op :clear-region :regions rs})]
        (-> res
            (update :state assoc-in [:ui :clipboard] clip)
            (assoc :clipboard/write clip)
            (assoc :history/description "Cut"))))))

(defn handle-paste-region
  [{:keys [show-id state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [region-data (clipboard/payload clip :timeline-region)]
        (when (region/valid-clipboard-region? region-data)
          (let [cue (shows/show-at s show-id)
                ts (tc/view-get s show-id :time-selection)
                raw-at (double (if ts (:from ts) (tc/view-get s show-id :cursor-beat)))
                at (max 0.0 (model/snap raw-at (tc/snap-opts s)))
                dest-track (or (some-> ts :lanes first :track)
                               (model/insert-track (:tracks cue []) (tc/selected-track-id s show-id)))
                {:keys [cue pasted-ids lanes from to]} (region/paste-result cue region-data at dest-track)
                norm (model/normalize-timeline-cue cue)]
            (when (seq lanes)
              {:state (-> s
                          (assoc-in (shows/show-path show-id) norm)
                          (tc/set-selection show-id pasted-ids)
                          (tc/view-assoc show-id :time-selection (when-not (:clips? region-data) {:from from :to to :lanes lanes}))
                          (tc/view-assoc show-id :cursor-beat to)
                          (tc/prune-selection show-id norm))
               :history/description "Paste"})))))))

(defn handle-duplicate-region
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        ts (tc/view-get state show-id :time-selection)
        rs (tc/selected-regions state show-id cue)]
    (if (seq rs)
      (let [{cue' :cue :keys [pasted-ids selection]} (region/duplicate-result cue rs)]
        (if (identical? cue cue')
          {:state state}
          (let [norm (model/normalize-timeline-cue cue')]
            {:state (-> state
                        (assoc-in (shows/show-path show-id) norm)
                        (tc/set-selection show-id (if (seq pasted-ids) pasted-ids #{}))
                        (cond-> (and (region/active-time-selection? ts) selection) (tc/view-assoc show-id :time-selection selection))
                        (tc/prune-selection show-id norm))
             :history/description "Duplicate"})))
      {:state state})))

(defn handle-split-region
  [{:keys [show-id at state]}]
  (let [cue (shows/show-at state show-id)
        ts (tc/view-get state show-id :time-selection)
        sel (tc/view-get state show-id :selection)
        cursor (double (or at (tc/view-get state show-id :cursor-beat)))]
    (cond
      (and ts (< (double (:from ts)) (double (:to ts))) (seq (:lanes ts)))
      (let [rs (region/selection->regions cue ts)]
        (if (seq rs)
          (tc/op-effects state show-id {:op :split-region :regions rs :snap? false})
          {:state state}))

      (seq sel)
      (tc/op-effects state show-id {:op :split-clips :clip-ids sel :at cursor :snap? false})

      :else
      (let [track (or (tc/selected-track-id state show-id) (some-> ts :lanes first :track))
            rs (if (and track (contains? (model/clip-track-ids (:tracks cue)) track))
                 [{:track track :from cursor :to cursor}]
                 (mapv (fn [t] {:track t :from cursor :to cursor}) (region/lane-order (:tracks cue))))]
        (if (seq rs)
          (tc/op-effects state show-id {:op :split-region :regions rs :snap? false})
          {:state state})))))

(defn handle-toggle-deactivate
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        clip-ids (region/clips-to-edit cue (tc/view-get state show-id :time-selection)
                                       (tc/view-get state show-id :selection) nil)]
    (if (seq clip-ids)
      (let [clips (filterv #(contains? clip-ids (:id %)) (:items cue []))
            all-muted? (and (seq clips) (every? #(true? (:muted? %)) clips))]
        (tc/op-effects state show-id {:op :set-clips-muted :clip-ids clip-ids :muted? (not all-muted?)}))
      (if-let [tid (tc/selected-track-id state show-id)]
        (if-let [t (model/find-track (:tracks cue []) tid)]
          (tc/op-effects state show-id {:op :set-track-muted :track-id tid :muted? (not (true? (:muted? t)))})
          {:state state})
        {:state state}))))

(defn handle-copy-move-clips
  [{:keys [show-id clip-ids delta to-track to-take new-track? snap? state]}]
  (let [cue (shows/show-at state show-id)
        rs (tc/clip-regions cue clip-ids)]
    (if (empty? rs)
      {:state state}
      (let [copied (region/copy cue rs)
            snap-opt (tc/snap-opts state)
            start0 (double (first (region/region-span rs)))
            target (if (false? snap?)
                     (max 0.0 (+ start0 (double delta)))
                     (max 0.0 (model/snap (+ start0 (double delta)) snap-opt)))
            dest-track (or to-track (:track (first (:rows copied))))
            copied' (if (and (= 1 (count (:rows copied))) (some? to-track))
                      (update copied :rows (fn [rws]
                                             (mapv #(cond-> (assoc % :row 0)
                                                      (some? to-take) (assoc :take to-take)
                                                      (nil? to-take) (dissoc :take))
                                                   rws)))
                      copied)
            dest-cue (cond-> cue new-track? (model/apply-op {:op :add-track :track-id to-track}))
            {:keys [cue pasted-ids]} (region/paste-result dest-cue copied' target dest-track)
            norm (model/normalize-timeline-cue cue)]
        (if (empty? pasted-ids)
          {:state state}
          {:state (-> state
                      (assoc-in (shows/show-path show-id) norm)
                      (tc/set-selection show-id pasted-ids)
                      (tc/prune-selection show-id norm))
           :history/description "Duplicate"})))))

(defn handle-toggle-loop
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        whole (model/whole-loop cue)
        selected (shows/time-selection-at state (shows/play-key show-id))]
    (cond
      (get-in cue [:loop :enabled?]) (tc/op-effects state show-id {:op :set-loop :enabled? false})
      (nil? whole) {:state state}
      (model/loop-brace cue) (tc/op-effects state show-id {:op :set-loop :enabled? true})
      :else
      (tc/op-effects state show-id
                     (merge {:op :set-loop :enabled? true}
                            (if-let [[s e] (region/span-of cue selected nil)]
                              {:start s :duration (- (double e) (double s))}
                              whole))))))

(defn handle-loop-selection
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)
        span (time-span-of state show-id cue)
        brace (model/loop-brace cue)]
    (if span
      (let [[s e] span
            dur (- (double e) (double s))
            same? (and (get-in cue [:loop :enabled?])
                       brace
                       (< (Math/abs (- (double (first brace)) (double s))) 1e-6)
                       (< (Math/abs (- (- (double (second brace)) (double (first brace))) dur)) 1e-6))]
        (if same?
          (tc/op-effects state show-id {:op :set-loop :enabled? false})
          (tc/op-effects state show-id {:op :set-loop :enabled? true :start s :duration dur})))
      (handle-toggle-loop {:show-id show-id :state state}))))

(defn handle-select-loop
  [{:keys [show-id state]}]
  (let [cue (shows/show-at state show-id)]
    (if-let [[s e] (model/loop-brace cue)]
      (let [lanes (mapv (fn [t] {:track t}) (region/lane-order (:tracks cue [])))]
        {:state (-> (tc/view-assoc state show-id :time-selection {:from s :to e :lanes lanes})
                    (tc/set-selection show-id #{}))})
      {:state state})))

(defn handle-nudge-selection
  [{:keys [show-id delta-beats direction extend? state]}]
  (let [grid (editor-defaults/grid-step (tc/snap-opts state))
        fd (cue-timing/finite delta-beats)
        step (double (cond
                       fd fd
                       (= :left direction) (- grid)
                       (= :right direction) grid
                       :else grid))
        ts (tc/view-get state show-id :time-selection)
        selection (tc/view-get state show-id :selection)
        cue (shows/show-at state show-id)]
    (cond
      (and extend? ts)
      (let [new-to (max (double (:from ts)) (+ (double (:to ts)) step))]
        {:state (tc/view-assoc state show-id :time-selection (assoc ts :to new-to))})

      (region/active-time-selection? ts)
      (let [rs (region/selection->regions cue ts)
            applied (max (- (double (:from ts))) step)
            res (tc/op-effects state show-id {:op :move-region :regions rs :delta applied :snap? false})]
        (if (:history/description res)
          (-> res
              (update :state tc/view-assoc show-id :time-selection
                      (assoc ts :from (+ (double (:from ts)) applied)
                             :to (+ (double (:to ts)) applied)))
              (assoc :history/coalesce-key [:timeline/nudge-selection show-id]))
          {:state (tc/view-assoc state show-id :time-selection
                                 (assoc ts :from (+ (double (:from ts)) applied)
                                        :to (+ (double (:to ts)) applied)))}))

      (seq selection)
      (let [res (tc/op-effects state show-id {:op :move-clips :clip-ids selection :delta step :snap? false})]
        (cond-> res
          (:history/description res) (assoc :history/coalesce-key [:timeline/nudge-selection show-id])))

      :else
      (let [cursor (max 0.0 (+ (double (tc/view-get state show-id :cursor-beat)) step))]
        {:state (tc/view-assoc state show-id :cursor-beat cursor)}))))

