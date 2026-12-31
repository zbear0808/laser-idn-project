(ns laser-show.subs.status
  "The UI's reads of the show's state as a whole: the problems that hold now and the
   status band every tab shows."
  (:require [cljfx.api :as fx]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.status :as input-status]
            [laser-show.routing.rig :as rig]
            [laser-show.state.grid :as grid]
            [laser-show.status.band :as band]
            [laser-show.status.problems :as problems]
            [laser-show.subs :as subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.subs.shows :as show-subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.timeline.shows :as shows]))

(defn- lasers
  [context]
  (let [projectors (fx/sub-val context :projectors)]
    {:order (rig/effective-order (fx/sub-val context get-in [:rig :order]) projectors)
     :cards (into {}
                  (map (fn [[id p]] [id {:name (rig/display-name p id) :host (:host p) :port (:port p)}]))
                  projectors)
     :enabled (count (filter rig/enabled? (vals projectors)))}))

(defn- select-rig-file
  [state]
  (select-keys (:rig-file state) [:status :error]))

(defn- select-midi
  [state]
  {:enabled? (input-status/midi-enabled? (input-status/midi-state state))
   :missing-devices (input-status/missing-midi-inputs state)})

(defn- select-djlink
  [state]
  (select-keys (get-in state [:backend :djlink]) [:state :error]))

(defn live-problems
  "The rows of what is wrong now (status.problems), gone when it is put right: the
   lasers', a missing MIDI input's, the CDJ network's, the rig file's and Check rig's."
  [context]
  (into [] cat
        [(problems/output-rows (merge (select-keys (fx/sub-ctx context lasers) [:order :cards])
                                      {:running? (fx/sub-ctx context projector-subs/stream-on?)
                                       :statuses (:projectors (fx/sub-ctx context projector-subs/streaming-status))}))
         (problems/midi-rows (fx/sub-val context select-midi))
         (problems/djlink-rows (fx/sub-val context select-djlink))
         (problems/rig-file-rows (fx/sub-val context select-rig-file))
         (problems/check-rows (fx/sub-ctx context projector-subs/rig-problems))]))

(defn problem-list
  "The problems list: {:rows :text :tone}, every row and what its button says
   (status.problems/list-rows, summary)."
  [context]
  (let [rows (problems/list-rows (fx/sub-ctx context live-problems)
                                 (fx/sub-val context get-in [:ui :problems :stored]))]
    (assoc (problems/summary rows) :rows rows)))

(defn- learn
  [context]
  (when-let [{{:keys [type target]} :target :as attempt} (fx/sub-val context learn-attempt/binding-attempt)]
    (let [cell? (#{:trigger-cue :trigger-effect} type)]
      (assoc attempt
             :slot (when cell? (if (grid/slot? target) target (fx/sub-ctx context subs/key-slot target)))
             :title (when (and cell? (= :show (first target)))
                      (shows/title (fx/sub-ctx context subs/show-cue (second target))))))))

(defn status-band
  "What the status band shows (status.band/band)."
  [context]
  (let [{:keys [order enabled]} (fx/sub-ctx context lasers)]
    (band/band {:connection (fx/sub-ctx context projector-subs/connection-status)
                :lasers (count order)
                :enabled enabled
                :lit (+ (count (fx/sub-ctx context subs/playing-cues))
                        (count (fx/sub-ctx context show-subs/playing-shows)))
                :dark (fx/sub-ctx context subs/dark-status)
                :locked? (:locked? (fx/sub-ctx context vibe-subs/vibe-show-lock))
                :learn (fx/sub-ctx context learn)
                :live (fx/sub-ctx context live-problems)
                :last-scan (fx/sub-val context get-in [:rig-ui :last-scan])})))
