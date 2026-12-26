(ns laser-show.events.handlers.rig
  "The rig strip's events: the order, the middle laser, the split width, the
   drop bar and the divider. Pure; a move writes the whole order; no engine
   restarts. And the rig file's write results, Retry and startup notice."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.rig-autosave :as rig-autosave]
            [laser-show.events.handlers.zone-groups :as zone-groups]
            [laser-show.common.notice :as notice]
            [laser-show.common.timing :as timing]
            [laser-show.events.helpers :as h]
            [laser-show.status.problems :as problems]
            [laser-show.events.safety-guard :as guard]
            [laser-show.routing.rig :as rig]
            [laser-show.state.rig-file :as rig-file]))

(defn- order [state]
  (rig/effective-order (get-in state [:rig :order]) (:projectors state)))

(defn- with-order
  [state ids]
  (if (= ids (order state))
    state
    (assoc-in state [:rig :order] ids)))

(defn- handle-move-projector
  [{:keys [projector-id target side state]}]
  (let [ids (order state)
        state (assoc-in state [:rig-ui :drop] nil)]
    (if (and (some #{projector-id} ids) (some #{target} ids) (not= projector-id target) (#{:before :after} side))
      (let [others (filterv #(not= projector-id %) ids)
            at (cond-> (.indexOf ^java.util.List others target) (= :after side) inc)]
        {:state (with-order state (u/insert-at others at projector-id))})
      {:state state})))

(defn- handle-nudge-projector
  [{:keys [projector-id delta state]}]
  (let [ids (order state)
        i (.indexOf ^java.util.List ids projector-id)
        j (when (and (number? delta) (not (zero? delta))) (+ i (if (neg? delta) -1 1)))]
    (if (and (>= i 0) j (< -1 j (count ids)))
      {:state (assoc-in state [:rig :order] (-> ids (assoc i (ids j)) (assoc j projector-id)))}
      {:state state})))

(defn- handle-set-middle
  [{:keys [middle state]}]
  (if (contains? rig/middle-policies middle)
    {:state (assoc-in state [:rig :middle] middle)}
    {:state state}))

(defn- handle-set-split-width
  [{:keys [split-width state]}]
  (if-let [w (cue-timing/finite split-width)]
    {:state (assoc-in state [:rig :split-width] (Math/clamp (double w) 0.5 1.0))
     :history/coalesce-key [:rig :split-width]}
    {:state state}))

(defn- handle-drag-over
  [{:keys [projector-id side state]}]
  (let [drop {:projector-id projector-id :side side}]
    (if (= drop (get-in state [:rig-ui :drop]))
      {:state state}
      {:state (assoc-in state [:rig-ui :drop] drop)})))

(defn- handle-drag-exit
  [{:keys [state]}]
  (if (get-in state [:rig-ui :drop])
    {:state (assoc-in state [:rig-ui :drop] nil)}
    {:state state}))

(defn- handle-set-divider
  [{:keys [position state]}]
  (if (and (number? position) (<= 0.0 position 1.0))
    {:state (assoc-in state [:rig-ui :divider] (double position))}
    {:state state}))

(defn- this-file?
  [state path]
  (and (some? path) (= path (get-in state [:rig-file :path]))))

(defn- answered
  [state seq]
  (update-in state [:rig-file :written] max (or seq 0)))

(defn- handle-written
  [{:keys [path seq at then state]}]
  (if (this-file? state path)
    (cond-> {:state (-> state
                        (answered seq)
                        (update :rig-file assoc :status :saved :error nil :written-at at))}
      then (assoc :dispatch then))
    {:state state}))

(defn- handle-write-failed
  [{:keys [path seq error state]}]
  (if (this-file? state path)
    (notice/show-notice (-> state
                       (answered seq)
                       (update :rig-file assoc :status :write-failed :error error))
                   (str "Rig not saved: " error)
                   :error)
    {:state state}))

(defn- handle-retry-write
  [{:keys [then state]}]
  (if (rig-autosave/writable? state)
    (rig-autosave/write-request state {:then then :now? true})
    {:state state}))

(defn- handle-startup-notice
  [{:keys [text state] :as event}]
  (if (string? text)
    (h/report-problem state (problems/startup text) (timing/current-time-ms event))
    {:state state}))

(defn- opened-show
  [state]
  (let [report (get-in state [:ui :dialogs :rig-report])]
    (when (:file report) report)))

(defn- ask-if-it-grows
  [state after intent]
  (let [grown (guard/growing state after)]
    (cond
      (empty? grown) {:state after}
      (guard/asking? state) {:state state}
      :else {:state (guard/ask-review state {:message (str (guard/names-text (map #(rig/projector-name state %) grown))
                                                           (if (= 1 (count grown)) " is" " are")
                                                           " on. The show's safety zone lets light reach places it couldn't before.")
                                             :intent intent
                                             :zones (guard/growth state after)})})))

(defn- ask-if-it-lets-light-out
  [state after intent]
  (let [changes (guard/light-changes state after)]
    (cond
      (not (guard/lets-light-out? (dissoc changes :growing))) (ask-if-it-grows state after intent)
      (guard/asking? state) {:state state}
      :else {:state (guard/ask-review state {:title "Set up rig from the show?"
                                             :message (guard/light-text state "Set up rig" changes)
                                             :confirm-label "Set up rig"
                                             :intent (assoc intent :changes changes)
                                             :zones (guard/light-zones after changes)})})))

(defn- allowed
  [state event after-of]
  (if-let [{:keys [intent closed stale? zones]} (guard/review-answer state event)]
    (let [after (after-of closed intent)
          changes (when after (guard/light-changes closed after))]
      (if (and after (not stale?)
               (if (contains? intent :changes)
                 (and (= (:changes intent) changes) (= zones (guard/light-zones after changes)))
                 (and (= zones (guard/growth closed after))
                      (not (guard/lets-light-out? (dissoc changes :growing))))))
        {:state after}
        (notice/show-notice closed guard/zone-changed-text :warning)))
    {:state state}))

(defn- set-up-after
  [state]
  (let [{:keys [hardware chains pins]} (opened-show state)]
    (when (rig-file/set-up-question state hardware)
      (-> (rig-file/set-up-from-show state hardware chains pins)
          (update-in [:ui :dialogs :rig-report] assoc
                     :open? false :mode :report :pins (rig-file/pin-map state hardware))))))

(defn- handle-set-up-from-show
  [{:keys [review-id state] :as event}]
  (if (some? review-id)
    (allowed state event (fn [s _] (set-up-after s)))
    (if-let [after (set-up-after state)]
      (ask-if-it-lets-light-out state after {:event/type :rig/set-up-from-show})
      {:state state})))

(defn- handle-open-report
  [{:keys [state]}]
  (if-let [{:keys [hardware]} (opened-show state)]
    {:state (update-in state [:ui :dialogs :rig-report] assoc
                       :open? true
                       :mode (if (and (not (rig-file/set-up? state)) (rig-file/set-up-question state hardware))
                               :set-up
                               :report))}
    {:state state}))

(defn- handle-choose-lasers
  [{:keys [group-id state]}]
  (if (and (some? group-id) (opened-show state))
    (zone-groups/handle {:event/type :zone-groups/show
                         :group-id group-id
                         :state (assoc-in state [:ui :dialogs :rig-report :open?] false)})
    {:state state}))

(defn- handle-adopt-group
  [{:keys [group-id from state]}]
  {:state (rig-file/adopt-group state group-id from)})

(defn- handle-repin
  [{:keys [from to state]}]
  {:state (rig-file/repin state from to)})

(defn- handle-add-groups-to-show
  [{:keys [group-ids state]}]
  {:state (rig-file/add-groups-to-show state group-ids)})

(defn- imported-text
  [state after file]
  (let [ids (rig/effective-order (get-in after [:rig :order])
                                 (apply dissoc (:projectors after) (keys (:projectors state))))]
    (when (seq ids)
      (str "Imported " (guard/names-text (map #(rig/projector-name after %) ids))
           (when file (str " from " file)) ", off."))))

(defn- handle-import-new-lasers
  [{:keys [state]}]
  (let [{:keys [hardware chains pins file]} (opened-show state)]
    (if (seq (:projectors hardware))
      (let [after (-> (rig-file/import-new-lasers state hardware chains pins)
                      (assoc-in [:ui :dialogs :rig-report :pins] (rig-file/pin-map state hardware)))]
        (if-let [text (imported-text state after file)]
          (notice/show-notice after text :info)
          {:state after}))
      {:state state})))

(defn- what-text [what]
  (cond
    (= #{:safety} what) "safety zone"
    (= #{:calibration} what) "calibration"
    :else "safety zone and calibration"))

(defn- handle-request-use-show-setup
  [{:keys [projector-id state]}]
  (let [{:keys [hardware chains] :as shown} (opened-show state)
        row (when shown
              (u/seek #(= projector-id (:projector-id %))
                      (:setup-differs (rig-file/match-report state hardware chains))))]
    (if (or (nil? row) (:unreadable? row))
      {:state state}
      (let [n (rig/projector-name state projector-id)]
        {:state (assoc-in state [:ui :dialogs :confirm]
                          {:open? true
                           :title (str "Replace " n "'s " (what-text (:what row)) " with the show's?")
                           :message (str "This changes where " n " can draw.")
                           :confirm-label "Replace"
                           :confirm-event {:event/type :rig/use-show-setup :projector-id projector-id}
                           :safety? true})}))))

(defn- use-show-setup-after
  [state projector-id]
  (let [{:keys [hardware chains]} (opened-show state)]
    (when (seq (:projectors hardware))
      (rig-file/use-show-setup state hardware chains projector-id))))

(defn- handle-use-show-setup
  [{:keys [projector-id review-id state] :as event}]
  (if (some? review-id)
    (allowed state event (fn [s intent] (use-show-setup-after s (:projector-id intent))))
    (if-let [after (use-show-setup-after state projector-id)]
      (ask-if-it-grows state after {:event/type :rig/use-show-setup :projector-id projector-id})
      {:state state})))

(defn- handle-request-forget
  [{:keys [projector-id state]}]
  (if-not (contains? (:projectors state) projector-id)
    {:state state}
    (let [pin (rig/laser-ref projector-id)
          [cues cells shows] (zone-groups/ref-users state pin)
          pinned (zone-groups/pinned-text (count cues) (count cells) (count shows))]
      {:state (assoc-in state [:ui :dialogs :confirm]
                        (cond-> {:open? true
                                 :title (str "Forget " (rig/projector-name state projector-id) "?")
                                 :message (str "Its calibration and safety zone leave the rig. A scan that finds it again adds it as a new laser."
                                               (when pinned (str " " pinned)))
                                 :confirm-label "Forget"
                                 :danger? true
                                 :confirm-event {:event/type :rig/forget-projector :projector-id projector-id}}
                          (seq cues) (assoc :details (zone-groups/cue-list-text state cues))
                          pinned (assoc :choice (zone-groups/retarget-choice state pin)
                                        :choice-value :keep)))})))

(defn- handle-forget-projector
  [{:keys [projector-id state] :as event}]
  (if (contains? (:projectors state) projector-id)
    {:state state
     :dispatch (cond-> {:event/type :projectors/remove
                        :projector-id projector-id
                        :history/description "Forget Laser"}
                 (contains? event :retarget-to) (assoc :retarget-to (:retarget-to event)))}
    {:state state}))

(defn- handle-toggle-check
  [{:keys [state]}]
  {:state (update-in state [:rig-ui :check-open?] not)})

(defn handle
  "Dispatch :rig/* events."
  [{:keys [event/type] :as event}]
  (case type
    :rig/move-projector (handle-move-projector event)
    :rig/nudge-projector (handle-nudge-projector event)
    :rig/set-middle (handle-set-middle event)
    :rig/set-split-width (handle-set-split-width event)
    :rig/drag-over (handle-drag-over event)
    :rig/drag-exit (handle-drag-exit event)
    :rig/set-divider (handle-set-divider event)
    :rig/written (handle-written event)
    :rig/write-failed (handle-write-failed event)
    :rig/retry-write (handle-retry-write event)
    :rig/startup-notice (handle-startup-notice event)
    :rig/set-up-from-show (handle-set-up-from-show event)
    :rig/open-report (handle-open-report event)
    :rig/choose-lasers (handle-choose-lasers event)
    :rig/adopt-group (handle-adopt-group event)
    :rig/repin (handle-repin event)
    :rig/add-groups-to-show (handle-add-groups-to-show event)
    :rig/import-new-lasers (handle-import-new-lasers event)
    :rig/request-use-show-setup (handle-request-use-show-setup event)
    :rig/use-show-setup (handle-use-show-setup event)
    :rig/request-forget (handle-request-forget event)
    :rig/forget-projector (handle-forget-projector event)
    :rig/toggle-check (handle-toggle-check event)
    {}))
