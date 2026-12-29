(ns laser-show.events.handlers.timeline.poses
  "The pose lane's events: poses picked (the keyframe its effect's card edits and those marked
   with it), edited, nudged, copied and pasted, split into curves; and an effect's waves
   switched on or off from the timeline."
  (:require [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.effects :as effects]
            [laser-show.common.notice :as notice]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.modulator :as modulator]
            [laser-show.events.handlers.timeline.automation :as ta]
            [laser-show.events.handlers.timeline.common :as tc]
            [laser-show.events.helpers :as h]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.marker :as marker]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.shows :as shows]))

(defn- lane-of
  [state show-id [kind clip-id e :as lane]]
  (let [clip (when (= :poses kind) (u/seek #(= clip-id (:id %)) (:items (shows/show-at state show-id))))]
    (when-let [fx (when clip (automation/effect-in clip e))]
      {:lane lane :clip clip :effect fx :origin (double (:origin (marker/place (shows/show-at state show-id) e 0.0)))
       :op {:op :edit-poses :clip-id clip-id :effect-instance-id e}})))

(defn- ui-path
  [show-id e k]
  (conj (:ui-path (chain-paths/chain-config :timeline-items (shows/play-key show-id))) k e))

(defn- picks-of
  [state show-id {:keys [effect]}]
  (let [at (fn [k] (get-in state (ui-path show-id (:id effect) k)))]
    (poses/picked effect (at :selected-keyframes) (at :marked-keyframes))))

(defn- in-lane
  [state show-id lane picked?]
  (-> state
      (update-in (tc/view-path show-id) dissoc :time-selection :auto-selection :range)
      (tc/view-assoc show-id :auto-point {:lane lane :picked? picked?})))

(defn- with-picks
  [state show-id {:keys [lane effect]} idxs edited]
  (let [positions (into #{} (map #(:position (nth (:keyframes (:keyframe-modulator effect)) %))) idxs)]
    (cond-> (in-lane state show-id lane (boolean (seq idxs)))
      (seq idxs) (-> (assoc-in (ui-path show-id (:id effect) :selected-keyframes) edited)
                     (assoc-in (ui-path show-id (:id effect) :marked-keyframes) positions)))))

(defn- on-clip
  [state show-id {[_ clip-id e] :lane}]
  (if (= #{clip-id} (tc/view-get state show-id :selection))
    state
    (:state (ta/handle-reveal-effect {:state state :show-id show-id :clip-id clip-id :node-id e}))))

(defn- marker-on
  [state show-id {:keys [origin clip effect]} idx]
  (if-let [{:keys [beat]} (u/seek #(= idx (:pose %)) (poses/marks effect (automation/envelope-window clip)))]
    (tc/view-assoc state show-id :cursor-beat (max 0.0 (+ (double origin) (double beat))))
    state))

(defn handle-select-poses
  [{:keys [state show-id lane idxs edited beat toggle?]}]
  (if-let [{:keys [effect] :as at} (lane-of state show-id lane)]
    (let [n (count (:keyframes (:keyframe-modulator effect)))
          idxs (into (sorted-set) (filter #(< -1 (long %) n)) idxs)
          before (when (and toggle? (= {:lane lane :picked? true} (tc/view-get state show-id :auto-point))) (picks-of state show-id at))
          left (when (contains? before edited) (disj before edited))
          idxs (cond (seq left) left before (into before idxs) :else idxs)
          edited (if (contains? idxs edited) edited (first idxs))]
      {:state (if (seq idxs)
                (-> (on-clip state show-id at)
                    (as-> s (if beat (tc/view-assoc s show-id :cursor-beat (max 0.0 (double beat))) (marker-on s show-id at edited)))
                    (with-picks show-id at idxs edited))
                state)})
    {:state state}))

(defn handle-focus-poses
  [{:keys [state show-id lane beat]}]
  {:state (if-let [at (lane-of state show-id lane)]
            (-> (on-clip state show-id at)
                (tc/view-assoc show-id :cursor-beat (max 0.0 (model/snap beat (tc/snap-opts state))))
                (in-lane show-id lane false))
            state)})

(defn handle-edit-poses
  [{:keys [state show-id op]}]
  (let [lane (layout/pose-lane (:clip-id op) (:effect-instance-id op))
        {:keys [clip effect]} (lane-of state show-id lane)]
    (if-not effect
      {:state state}
      (let [{:keys [idxs]} (poses/edited effect op (automation/envelope-window clip))
            result (tc/op-effects state show-id op)
            after (lane-of (:state result) show-id lane)]
        (update result :state
                (fn [s]
                  (cond-> (on-clip s show-id after)
                    (and (seq idxs) (contains? #{:add :move :paste} (:edit op))) (marker-on show-id after (first idxs))
                    true (with-picks show-id after idxs (first idxs)))))))))

(defn- picked-lane
  [state show-id]
  (let [{:keys [lane picked?]} (tc/view-get state show-id :auto-point)]
    (when picked? (lane-of state show-id lane))))

(defn handle-delete-poses
  [{:keys [state show-id]}]
  (if-let [{:keys [op] :as at} (picked-lane state show-id)]
    (handle-edit-poses {:state state :show-id show-id :op (assoc op :edit :delete :idxs (picks-of state show-id at))})
    {:state state}))

(defn handle-nudge-poses
  [{:keys [state show-id direction]}]
  (if-let [{:keys [op] :as at} (picked-lane state show-id)]
    (let [step (editor-defaults/grid-step (tc/snap-opts state))]
      (handle-edit-poses {:state state :show-id show-id
                          :op (assoc op :edit :move :idxs (picks-of state show-id at) :by [(if (= :left direction) (- step) step) 0.0])}))
    {:state state}))

(defn handle-add-pose
  [{:keys [state show-id clip-id effect-instance-id]}]
  (let [cue (shows/show-at state show-id)
        {:keys [origin beat]} (marker/place cue effect-instance-id (tc/view-get state show-id :cursor-beat))]
    (if beat
      (update (handle-edit-poses {:state state :show-id show-id
                                  :op {:op :edit-poses :clip-id clip-id :effect-instance-id effect-instance-id
                                       :edit :add :beat (- (double beat) (double origin))}})
              :state ta/open-lanes show-id clip-id effect-instance-id)
      {:state state})))

(defn handle-copy-poses
  [{:keys [state show-id lane]}]
  (let [at (lane-of state show-id (if lane lane (:lane (tc/view-get state show-id :auto-point))))
        clip (when at (clipboard/poses-clip (poses/copied (:effect at) (picks-of state show-id at)) (System/currentTimeMillis)))]
    (if clip
      {:state (assoc-in state [:ui :clipboard] clip) :clipboard/write clip}
      {:state state})))

(defn handle-paste-poses
  [{:keys [show-id lane beat state] :as event}]
  (h/with-clipboard event
    (fn [s clip]
      (when-let [copied (clipboard/payload clip :poses)]
        (when-let [{:keys [op origin]} (lane-of s show-id (if lane lane (:lane (tc/view-get state show-id :auto-point))))]
          (let [at (if beat (model/snap beat (tc/snap-opts s)) (tc/view-get s show-id :cursor-beat))]
            (handle-edit-poses {:state s :show-id show-id :op (assoc op :edit :paste :beat (- (double at) (double origin)) :poses copied)})))))))

(defn handle-split-poses
  [{:keys [state show-id clip-id effect-instance-id]}]
  (let [{:keys [clip effect]} (lane-of state show-id (layout/pose-lane clip-id effect-instance-id))]
    (if-not effect
      {:state state}
      (let [{:keys [notes]} (keyframe-curves/converted effect (second (automation/envelope-window clip)) nil)
            result (tc/op-effects state show-id {:op :split-poses :clip-id clip-id :effect-instance-id effect-instance-id})
            result (update result :state ta/open-lanes show-id clip-id effect-instance-id)]
        (if-let [text (keyframe-curves/notice-text notes 120.0)]
          (merge result (notice/show-notice (:state result) text :info))
          result)))))

(defn handle-set-wave
  "Switches the wave of parameter :param-key of a clip's effect on (:on?, as its card's ∿) and
   opens its lane, or off."
  [{:keys [state show-id clip-id owner-id effect-instance-id param-key on?]}]
  (let [fx (automation/effect-of (shows/show-at state show-id) effect-instance-id)
        result (modulator/handle {:event/type :modulator/toggle :state state :fx/event on?
                                  :domain :timeline-items :entity-key (shows/play-key show-id)
                                  :owner-id owner-id :effect-instance-id effect-instance-id
                                  :param-key param-key :param-spec (get (effects/number-specs (:effect-id fx)) param-key)})]
    (if (:state result)
      (cond-> (assoc result :history/description (if on? "Add Wave" "Turn Wave Off"))
        on? (update :state #(-> (tc/set-selection % show-id #{clip-id})
                                (ta/open-lanes show-id clip-id effect-instance-id))))
      {:state state})))

(defn handle-show-pose-param
  [{:keys [state show-id effect-id param-key]}]
  {:state (tc/view-assoc state show-id :pose-params (assoc (tc/view-get state show-id :pose-params) effect-id param-key))})
