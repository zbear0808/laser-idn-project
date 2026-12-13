(ns laser-show.events.live-edits
  "A drag's live edits: a pressed editor's pump puts its newest events here
   each pulse and dispatches them once, at release; the show clock applies
   them to each tick's render state only, so app state and undo see one edit.
   Live only in the open document while its press is history's open one. Never
   live: calibration and safety zones. {source-id {:events :seq :document-id}}."
  (:require [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]))

(def live-event-types
  "The drag edits a visual editor's pump can make live."
  #{:chain/update-param :chain/update-scale-params :chain/update-spatial-params :chain/update-curve-point
    :keyframe/move :keyframe/update-param :keyframe/update-spatial-params})

(defn live-event?
  "Can event be live: a drag edit (live-event-types), and not on a
   projector's calibration."
  [event]
  (and (contains? live-event-types (:event/type event))
       (not= :projector-effects (:domain event))))

(defonce ^:private !edits
  (atom {}))

(defonce ^:private !seq
  (atom 0))

(defn put!
  "source-id's live events, replacing its last ones, stamped with the
   document open now (state/get-raw-state's [:project :document-id]) and the
   next sequence number."
  [source-id events]
  (let [document-id (get-in (state/get-raw-state) [:project :document-id])]
    (swap! !edits assoc source-id {:events (vec events) :seq (swap! !seq inc) :document-id document-id})))

(defn release!
  "Forget source-id's live events."
  [source-id]
  (swap! !edits dissoc source-id))

(defn clear!
  "Forget every live event (app/stop!, app/start-test!)."
  []
  (reset! !edits {}))

(defn entries
  "The live events now: {source-id {:events :seq :document-id}}."
  []
  @!edits)

(defn live?
  "Does entry apply to state at now-ms (epoch ms): made in the document
   state holds, and every event's press is the open transaction, not due?"
  [state {:keys [events document-id]} now-ms]
  (let [h (:history state)
        open (history/gesture-id h)]
    (and (some? open)
         (= document-id (get-in state [:project :document-id]))
         (every? #(= open (:history/gesture-id %)) events)
         (not (history/stale-transaction? h now-ms)))))

(defn live-entry?
  "Does source-id's entry apply now: in the store, and live? on app state
   as it is (state/get-raw-state) at the wall clock's now."
  [source-id]
  (boolean (when-let [entry (get @!edits source-id)]
             (live? (state/get-raw-state) entry (System/currentTimeMillis)))))

(defn- apply-event
  [state event now-ms]
  (let [result (events/inner-pipeline (assoc event :state state :time now-ms))]
    (if (contains? result :state) (:state result) state)))

(defn render-state
  "{:state :failed :applied}: state with every live? entry applied in :seq
   order through inner-pipeline at now-ms, for the render only. An entry that
   throws is left out, in :failed {source-id throwable}."
  [state entries now-ms]
  (let [live (sort-by (comp :seq val) (filter #(live? state (val %) now-ms) entries))]
    (if (empty? live)
      {:state state :failed {} :applied []}
      (reduce (fn [{s :state :as acc} [source-id {:keys [events]}]]
                (try
                  (-> acc
                      (assoc :state (reduce #(apply-event %1 %2 now-ms) s (filter live-event? events)))
                      (update :applied conj source-id))
                  (catch Throwable t
                    (assoc-in acc [:failed source-id] t))))
              {:state state :failed {} :applied []}
              live))))

(defonce ^:private !memo
  (atom nil))

(defn tick-state
  "The show clock's render state for a tick (render-state of state and the
   store), computed once per change; the failed sources are released, and
   :failed and :applied come only on the tick that computed them."
  [state now-ms]
  (let [entries @!edits]
    (if (empty? entries)
      (do (when @!memo (reset! !memo nil))
          {:state state :failed {} :applied []})
      (let [memo @!memo]
        (if (and memo (identical? state (:state memo)) (identical? entries (:entries memo)))
          {:state (:live memo) :failed {} :applied []}
          (let [{live :state failed :failed :as result} (render-state state entries now-ms)]
            (run! release! (keys failed))
            (reset! !memo {:state state :entries entries :live live})
            result))))))
