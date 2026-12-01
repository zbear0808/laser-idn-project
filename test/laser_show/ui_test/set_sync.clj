(ns laser-show.ui-test.set-sync
  "A stand-in for :shows/set-sync (plans/2026-11-25-rekordbox-cdj-sync R5)
   until the engine's handler is on this branch: wrap-handle passes every
   :shows/* event to the real handler, and only when that doesn't know
   :shows/set-sync (it answers {}) does the event here. Timecode on and off
   go to :shows/set-timecode (its refusals and notices); CDJ sets
   :timeline/chase :djlink on the shows with a track and a locked tempo,
   and refuses the rest. Once the engine's handler is in, nothing here
   runs: delete this namespace and its fixture then."
  (:require [laser-show.events.handlers.shows :as shows-handlers]
            [laser-show.timeline.shows :as shows]))

(defn- target-ids
  "The shows the event names, as :shows/set-timecode resolves them."
  [{:keys [show-ids show-id from-row from-selection state]}]
  (let [selected (or (get-in state [:ui :shows :selected]) #{})]
    (cond
      (some? show-ids) (set show-ids)
      (some? show-id) #{show-id}
      (some? from-row) (if (contains? selected from-row) selected #{from-row})
      from-selection selected
      :else #{})))

(defn- cdj-ready? [show]
  (and (seq (:show/track show))
       (number? (:timeline/tempo-bpm show))
       (pos? (:timeline/tempo-bpm show))))

(defn- set-chase [state ids chase]
  (reduce (fn [s id]
            (let [path (shows/show-path id)]
              (if (get-in s path)
                (if chase
                  (assoc-in s (conj path :timeline/chase) chase)
                  (update-in s path dissoc :timeline/chase))
                s)))
          state
          ids))

(defn- stand-in [handle {:keys [sync state] :as event}]
  (let [ids (target-ids event)
        chase-of #(get-in state (conj (shows/show-path %) :timeline/chase))]
    (case sync
      :mtc (handle (assoc event :event/type :shows/set-timecode :enabled? true))
      nil (let [{s :state :as r} (handle (assoc event :event/type :shows/set-timecode :enabled? false))
                cdj (filter #(= :djlink (chase-of %)) ids)]
            (if (seq cdj)
              (assoc r :state (set-chase (or s state) cdj nil) :history/description "Sync: Off")
              r))
      :djlink (let [ready (filter #(cdj-ready? (get-in state (shows/show-path %))) ids)
                    s (set-chase state ready :djlink)]
                (if (= s state) {:state state} {:state s :history/description "Sync: CDJ"})))))

(defn wrap-handle
  "handle, with the stand-in for :shows/set-sync while handle doesn't know it."
  [handle]
  (fn [event]
    (let [r (handle event)]
      (if (and (= :shows/set-sync (:event/type event)) (= {} r))
        (stand-in handle event)
        r))))

(defn with-set-sync
  "Fixture: the stand-in in place for the test."
  [f]
  (let [handle shows-handlers/handle]
    (with-redefs [shows-handlers/handle (wrap-handle handle)]
      (f))))
