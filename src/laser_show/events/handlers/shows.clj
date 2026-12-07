(ns laser-show.events.handlers.shows
  "Event handlers for the timeline show library (plans/2026-11-25-timeline-shows@f4086ea1).

   Handles:
   - Library edits: a new show, a new show copied from a grid cue
   - Opening the timeline editor on a show
   - Playing by hand (:shows/play, :shows/stop: one show at a time, TS-9)
   - A trigger's toggle (:shows/toggle-run: a pad starts or stops its own
     show as a grid press does, TS-11)
   - A show's sync (:shows/set-sync: Off, Timecode or CDJ; rekordbox plan
     R5; :shows/set-timecode, the TC column's tick, stays)
   - The Shows table (S3): metadata, tempo and TC start edits, the one
     edit field, Duplicate, Delete, and the table's search, sort and
     selection; :from-row and :from-selection name shows as the table
     shows them (target-ids)

   State paths:
   - Shows: [:chains :shows show-id] (shows/show-path)
   - Their playback: [:playback :active-cues [:show show-id]] (shows/play-key)
   - Tab state: [:ui :shows] (:query, :scope, :sort, :selected, :editing,
     :manual)

   A handler that names no show, or a show that isn't there, returns
   {:state state}: nothing changes."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.events.helpers :as h]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))

(defn- start-show
  [state k]
  (update state :playback cue-timing/activate-cue k (random-uuid) {:timeline? true :start-beat 0.0}))

(defn- stop-show [state k]
  (update state :playback cue-timing/deactivate-cue k))

(defn- stop-chase
  [state k chase-id]
  (cond-> (stop-show state k)
    (some? chase-id) (assoc-in [:playback :chase-stopped k] chase-id)))

(defn- chase-stopped?
  [state k]
  (and (contains? (get-in state [:playback :chase-stopped]) k)
       (playback/chases? (shows/cue-at state k))))

(defn- follow-again
  [state k]
  (update-in state [:playback :chase-stopped] dissoc k))

(defn- handle-create
  [{:keys [title state]}]
  (let [id (random-uuid)]
    {:state (-> state
                (assoc-in (shows/show-path id) (shows/new-show {:name title}))
                (assoc-in [:ui :shows :selected] #{id}))}))

(defn- open-editor
  [state id]
  (let [path (shows/show-path id)
        show (get-in state path)
        new-track-id (random-uuid)
        normalize #(model/normalize-timeline-cue % {:new-track-id new-track-id})
        show' (normalize show)
        changed? (not (identical? show show'))
        another? (not= id (get-in state [:ui :dialogs :timeline-cue-editor :show-id]))]
    (cond-> {:state (cond-> state
                      changed? (assoc-in path show')
                      (empty? (:items show')) (assoc-in [:ui :timeline-prefs :add-panel :open?] true)
                      another? (update-in [:ui :dialogs :timeline-cue-editor] dissoc :effect-ui))
             :dispatch {:event/type :ui/open-dialog
                        :dialog-id :timeline-cue-editor
                        :data {:show-id id :editing-name? false}}}
      changed? (assoc :history/backfill
                      (fn [doc]
                        (if (get-in doc path)
                          (update-in doc path normalize)
                          doc))))))

(defn- handle-open-editor
  [{:keys [show-id state]}]
  (if (shows/show-at state show-id)
    (open-editor state show-id)
    {:state state}))

(defn- cue->show
  [state col row cue]
  (let [names (u/map-into :id (rig/target-groups state))
        column-target (get-in state [:grid :column-targets col])
        show (-> (chains/fresh-ids cue)
                 (dissoc :id :trigger-mode :timeline/chase)
                 (model/convert-to-timeline names)
                 (assoc :editor-type :timeline)
                 model/normalize-timeline-cue)
        name (:name show)]
    (cond-> show
      (and (nil? (targets/normalize-target (:target show)))
           (some? (targets/normalize-target column-target)))
      (assoc :target column-target)

      (not (and (string? name) (not (str/blank? name))))
      (assoc :name "Untitled"))))

(defn- handle-new-from-cue
  [{:keys [col row state]}]
  (if-not (and (int? col) (int? row))
    {:state state}
    (let [id (random-uuid)
          show (cue->show state col row (get-in state [:chains :cue-chains [col row]]))
          added (-> state
                    (assoc-in (shows/show-path id) show)
                    (assoc-in [:ui :shows :selected] #{id})
                    (assoc-in [:ui :active-tab] :shows))]
      (-> (open-editor added id)
          (dissoc :history/backfill)
          (assoc :history/description "New Show from Cue")))))

(defn- handle-toggle-run
  [{:keys [show-id state]}]
  (if-let [show (shows/show-at state show-id)]
    (let [k (shows/play-key show-id)
          intent (get-in state [:playback :active-cues k])]
      {:state (cond
                (:chasing? intent) (stop-chase state k (:chase-id intent))
                (some? intent) (stop-show state k)
                (chase-stopped? state k) (follow-again state k)
                (playback/chases? show) state
                :else (-> (start-show state k)
                          (update-in [:playback :pulses :cue :id] (fnil inc 0))))})
    {:state state}))

(defn- by-hand-refusal
  [show]
  (if (playback/chases-djlink? show)
    "Follows the CDJs. Set Sync to Off to play it by hand."
    "Follows timecode. Untick TC to play it by hand."))

(defn- handle-play
  [{:keys [show-id state]}]
  (let [show (shows/show-at state show-id)
        manual (get-in state [:ui :shows :manual])
        manual-k (when (some? manual) (shows/play-key manual))]
    (cond
      (nil? show)
      {:state state}

      (playback/chases? show)
      (h/show-notice state (by-hand-refusal show) :info)

      :else
      {:state (cond-> state
                (and (some? manual)
                     (not= manual show-id)
                     (not (:chasing? (get-in state [:playback :active-cues manual-k]))))
                (stop-show manual-k)

                true (start-show (shows/play-key show-id))
                true (assoc-in [:ui :shows :manual] show-id))})))

(defn- handle-stop
  [{:keys [state]}]
  (let [manual (get-in state [:ui :shows :manual])]
    (if (or (nil? manual) (playback/chases? (shows/show-at state manual)))
      {:state state}
      {:state (stop-show state (shows/play-key manual))})))

(defn- selected-visible
  [state]
  (let [selected (get-in state [:ui :shows :selected] #{})]
    (filterv #(contains? selected %) (shows/visible-ids state))))

(defn- target-ids
  [state {:keys [show-id show-ids from-row from-selection]}]
  (let [ids (cond
              (some? from-row) (let [sel (selected-visible state)]
                                 (if (some #{from-row} sel) sel [from-row]))
              from-selection (selected-visible state)
              (some? show-ids) (let [wanted (set show-ids)
                                     visible (shows/visible-ids state)]
                                 (into (filterv wanted visible) (remove (set visible)) (distinct show-ids)))
              (some? show-id) [show-id]
              :else [])]
    (filterv #(shows/show-at state %) ids)))

(defn- resolve-show
  [{:keys [state] :as event}]
  (if (or (contains? event :from-row) (contains? event :from-selection))
    (assoc event :show-id (first (target-ids state event)))
    event))

(def info-fields
  "The fields :shows/set-info sets: the title (:name) and :show/info's."
  #{:name :artist :album :key :genre})

(def edit-columns
  "The table's editable columns, in its order (Tab goes right, Shift-Tab
   left)."
  [:title :artist :album :bpm :key :genre :tc-start])

(defn- column-field [column] (if (= :title column) :name column))

(defn- bpm-text [bpm]
  (if-let [b (cue-timing/tempo bpm)] (format "%.1f" b) ""))

(defn- tc-start-text [show]
  (if-let [start (shows/tc-start show)]
    (tc/format-tc (tc/seconds->tc start (tc/cue-fps show)))
    ""))

(defn- cell-text
  [show column]
  (case column
    :title (or (:name show) "")
    :bpm (bpm-text (:timeline/tempo-bpm show))
    :tc-start (tc-start-text show)
    (or (get-in show [:show/info column]) "")))

(defn- with-info
  [show field value]
  (let [v (str/trim (str value))]
    (if (= :name field)
      (if (str/blank? v) (dissoc show :name) (assoc show :name v))
      (let [info (if (str/blank? v)
                   (dissoc (:show/info show) field)
                   (assoc (:show/info show) field v))]
        (if (empty? info) (dissoc show :show/info) (assoc show :show/info info))))))

(defn- parse-bpm [text]
  (let [t (str/trim (str text))]
    (cond
      (str/blank? t) {:bpm nil}
      (re-matches #"\d+(\.\d+)?|\.\d+" t) {:bpm (Double/parseDouble t)})))

(defn- with-bpm
  [show text]
  (if-let [{:keys [bpm]} (parse-bpm text)]
    {:show (model/apply-op show {:op :set-tempo :bpm bpm})}
    {:problem (str "'" (shows/title show) "': BPM must be a number, e.g. 128")}))

(defn- with-tc-start
  [show text]
  (let [fps (tc/cue-fps show)]
    (if-let [t (tc/parse-tc text fps)]
      {:show (model/apply-op show {:op :set-tc-start :seconds (tc/tc->seconds t fps)})}
      {:problem (str "'" (shows/title show) "': TC start must be a timecode, e.g. 01:00:00:00")})))

(defn- edited
  [show column text]
  (case column
    :bpm (with-bpm show text)
    :tc-start (with-tc-start show text)
    {:show (with-info show (column-field column) text)}))

(defn- edit-label [column]
  (case column
    :bpm (model/op-label {:op :set-tempo})
    :tc-start (model/op-label {:op :set-tc-start})
    "Edit Show Info"))

(defn- apply-edit
  [state id column text]
  (if-let [show (shows/show-at state id)]
    (let [{show' :show problem :problem} (edited show column text)]
      (cond
        problem (h/show-notice state problem :warning)
        (= show show') {:state state}
        :else {:state (assoc-in state (shows/show-path id) show')
               :history/description (edit-label column)}))
    {:state state}))

(defn- handle-set-info
  [{:keys [show-id field value state]}]
  (if (contains? info-fields field)
    (apply-edit state show-id (if (= :name field) :title field) value)
    {:state state}))

(defn- handle-set-bpm
  [{:keys [show-id text state]}]
  (apply-edit state show-id :bpm text))

(defn- handle-set-tc-start
  [{:keys [show-id text state]}]
  (apply-edit state show-id :tc-start text))

(defn- editing [state] (get-in state [:ui :shows :editing]))

(defn- current-edit?
  [state {:keys [show-id column]}]
  (let [e (editing state)]
    (and (some? e) (= [show-id column] [(:show-id e) (:column e)]))))

(defn- start-editing
  [state id column]
  (assoc-in state [:ui :shows :editing]
            {:show-id id :column column :draft (cell-text (shows/show-at state id) column) :invalid? false}))

(defn- commit-current
  [state]
  (if-let [{:keys [show-id column draft]} (editing state)]
    (let [effects (apply-edit state show-id column draft)]
      (if (:dispatch-later effects)
        (update effects :state update-in [:ui :shows :editing] #(-> % (assoc :invalid? true) (update :refused (fnil inc 0))))
        (update effects :state assoc-in [:ui :shows :editing] nil)))
    {:state state}))

(defn- start-edit
  [state id column]
  (cond
    (not (and (shows/show-at state id) (some #{column} edit-columns))) {:state state}
    (current-edit? state {:show-id id :column column}) {:state state}
    :else (let [effects (commit-current state)]
            (if (:dispatch-later effects)
              effects
              (update effects :state start-editing id column)))))

(defn- handle-start-edit
  [{:keys [column state] :as event}]
  (start-edit state (first (target-ids state event)) column))

(defn- handle-edit-draft
  [{:keys [text fx/event state] :as e}]
  (if (current-edit? state e)
    {:state (update-in state [:ui :shows :editing] #(-> % (assoc :draft (str (h/first-some text event "")) :invalid? false) (dissoc :select?)))}
    {:state state}))

(defn- next-column [column then]
  (let [i (.indexOf ^java.util.List edit-columns column)
        j (case then :next (inc i) :previous (dec i) nil)]
    (when (and j (< -1 j (count edit-columns)))
      (nth edit-columns j))))

(defn- handle-commit-edit
  [{:keys [show-id column then state] :as event}]
  (if-not (current-edit? state event)
    {:state state}
    (let [effects (commit-current state)
          next-col (next-column column then)]
      (if (or (:dispatch-later effects) (nil? next-col) (nil? (shows/show-at (:state effects) show-id)))
        effects
        (update effects :state start-editing show-id next-col)))))

(defn- handle-cancel-edit
  [{:keys [state]}]
  {:state (assoc-in state [:ui :shows :editing] nil)})

(defn- handle-create-and-edit
  [event]
  (let [{:keys [state] :as effects} (handle-create event)
        id (first (get-in state [:ui :shows :selected]))
        shown (if (some #{id} (shows/visible-ids state)) state (assoc-in state [:ui :shows :query] ""))]
    (assoc effects :state (-> (start-editing shown id :title)
                              (assoc-in [:ui :shows :editing :select?] true)))))

(defn- n-shows [n] (if (= 1 n) "Show" (str n " Shows")))

(defn- duplicate-of
  [show]
  (cond-> (dissoc (chains/fresh-ids show) :timeline/chase)
    (some? (:name show)) (update :name str " (copy)")))

(defn- handle-duplicate
  [{:keys [state] :as event}]
  (let [ids (target-ids state event)]
    (if (empty? ids)
      {:state state}
      (let [copies (into {} (map (fn [id] [(random-uuid) (duplicate-of (shows/show-at state id))])) ids)]
        {:state (-> (reduce-kv (fn [s id show] (assoc-in s (shows/show-path id) show)) state copies)
                    (assoc-in [:ui :shows :selected] (set (keys copies))))
         :history/description (str "Duplicate " (n-shows (count ids)))}))))

(defn- handle-request-delete
  [{:keys [state] :as event}]
  (let [ids (target-ids state event)
        n (count ids)]
    (if (zero? n)
      {:state state}
      {:state (assoc-in state [:ui :dialogs :confirm]
                        {:open? true
                         :title (if (= 1 n)
                                  (str "Delete \"" (shows/title (shows/show-at state (first ids))) "\"?")
                                  (str "Delete " n " shows?"))
                         :message (str (if (= 1 n) "Its timeline, its triggers and its editor go with it."
                                           "Their timelines, triggers and editors go with them.")
                                       " Undo brings " (if (= 1 n) "it" "them") " back.")
                         :confirm-label (str "Delete " (str/lower-case (n-shows n)))
                         :danger? true
                         :confirm-event {:event/type :shows/delete :show-ids ids}})})))

(defn- remove-show
  [state id]
  (let [k (shows/play-key id)
        targets-it? (fn [action] (= k (:target action)))]
    (cond-> (-> state
                (update-in [:chains :shows] dissoc id)
                (update-in [:playback :chase-stopped] dissoc k)
                (update-in [:ui :timeline-editor] dissoc id)
                (update :list-ui dissoc [:timeline-tracks id])
                (update-in [:ui :shows :selected] (fnil disj #{}) id))
      (contains? (get-in state [:playback :active-cues]) k)
      (update :playback cue-timing/deactivate-cue k)

      (some targets-it? (vals (get-in state [:config :input :trigger-map])))
      (update-in [:config :input :trigger-map] u/remove-vals targets-it?)

      (= id (get-in state [:ui :shows :editing :show-id]))
      (assoc-in [:ui :shows :editing] nil)

      (= id (get-in state [:ui :shows :manual]))
      (assoc-in [:ui :shows :manual] nil)

      (= id (get-in state [:ui :dialogs :timeline-cue-editor :show-id]))
      (assoc-in [:ui :dialogs :timeline-cue-editor :open?] false))))

(defn- handle-delete
  [{:keys [state] :as event}]
  (let [ids (target-ids state event)]
    (if (empty? ids)
      {:state state}
      {:state (reduce remove-show state ids)
       :history/description (str "Delete " (n-shows (count ids)))})))

(defn- handle-set-query
  [{:keys [text fx/event state]}]
  {:state (assoc-in state [:ui :shows :query] (str (h/first-some text event "")))})

(defn- handle-set-scope
  [{:keys [scope state]}]
  (if (some #{scope} shows/scopes)
    {:state (assoc-in state [:ui :shows :scope] scope)}
    {:state state}))

(defn- handle-set-sort
  [{:keys [column dir state]}]
  (cond
    (nil? column)
    {:state (assoc-in state [:ui :shows :sort]
                      {:column (get-in state [:ui :shows :sort :column] :title) :dir :asc})}

    (and (contains? shows/sort-columns column) (#{:asc :desc} dir))
    {:state (assoc-in state [:ui :shows :sort] {:column column :dir dir})}

    :else {:state state}))

(defn- handle-select
  [{:keys [show-ids state]}]
  {:state (assoc-in state [:ui :shows :selected] (set show-ids))})

(defn- timecode-order
  [state ids]
  (let [library (get-in state [:chains :shows])
        ids (into #{} (filter #(contains? library %)) ids)
        visible (filterv ids (shows/visible-ids state))]
    (into visible (sort-by str (remove (set visible) ids)))))

(defn- refusal-text
  [library refused sync]
  (let [name-of #(str "'" (shows/title (get library %)) "'")]
    (if (= 1 (count refused))
      (let [[id {:keys [reason with range]}] (first refused)]
        (str (name-of id)
             (case reason
               :no-track " needs a track. Import it from rekordbox first."
               :no-bpm (if (= :djlink sync) " needs a BPM to follow the CDJs" " needs a BPM to follow timecode")
               :bad-start " has a timecode start that can't be read"
               :empty " is empty"
               :overlap (str " overlaps " (name-of with) " (" (shows/tc-range-text range) ")"))))
      (str (count refused) " shows not enabled: "
           (str/join ", " (map (fn [[id {:keys [reason with]}]]
                                 (str (name-of id) " ("
                                      (case reason
                                        :no-track "needs a track"
                                        :no-bpm "needs a BPM"
                                        :bad-start "its timecode start can't be read"
                                        :empty "empty"
                                        :overlap (str "overlaps " (name-of with)))
                                      ")"))
                               refused))))))

(defn- enable-sync
  [state ids sync label]
  (let [[library on refused]
        (reduce (fn [[library on refused :as acc] id]
                  (let [show (get library id)]
                    (if (= sync (:timeline/chase show))
                      acc
                      (if-let [p (shows/sync-problem library id sync)]
                        [library on (conj refused [id p])]
                        [(assoc library id (model/apply-op show {:op :set-chase :source sync}))
                         (conj on id)
                         refused]))))
                [(get-in state [:chains :shows]) [] []]
                ids)
        state' (assoc-in state [:chains :shows] library)]
    (cond
      (and (empty? on) (empty? refused)) {:state state}
      (empty? on) (h/show-notice state (refusal-text library refused sync) :warning)
      (empty? refused) {:state state' :history/description label}
      :else (assoc (h/show-notice state' (refusal-text library refused sync) :warning)
                   :history/description label))))

(defn- disable-sync
  [state ids off? label]
  (let [library (get-in state [:chains :shows])
        library' (reduce (fn [library id]
                           (if (off? (get-in library [id :timeline/chase]))
                             (update library id model/apply-op {:op :set-chase :source nil})
                             library))
                         library
                         ids)]
    (if (identical? library library')
      {:state state}
      {:state (assoc-in state [:chains :shows] library') :history/description label})))

(defn- event-ids
  [state {:keys [show-ids show-id] :as event}]
  (timecode-order state
                  (if (or (contains? event :from-row) (contains? event :from-selection))
                    (target-ids state event)
                    (cond-> (set show-ids) (some? show-id) (conj show-id)))))

(def sync-labels
  "The undo label of each sync :shows/set-sync sets."
  {:mtc "Sync to Timecode" :djlink "Sync to CDJ" nil "Sync Off"})

(defn- handle-set-sync
  [{:keys [state] :as event}]
  (let [sync (if (contains? event :sync) (:sync event) (:fx/event event))
        ids (event-ids state event)]
    (case sync
      (:mtc :djlink) (enable-sync state ids sync (sync-labels sync))
      nil (disable-sync state ids some? (sync-labels nil))
      {:state state})))

(defn- handle-set-timecode
  [{:keys [enabled? on? state] :as event}]
  (let [ids (event-ids state event)]
    (if (if (contains? event :enabled?) enabled? on?)
      (enable-sync state ids :mtc "Enable Timecode")
      (disable-sync state ids #{:mtc} "Disable Timecode"))))

(defn- by-hand?
  [state id]
  (let [show (shows/show-at state id)]
    (and (some? show) (not (playback/chases? show)))))

(defn- manual-intent [state manual]
  (get-in state [:playback :active-cues (shows/play-key manual)]))

(defn- handle-toggle-play
  [{:keys [state] :as event}]
  (let [manual (get-in state [:ui :shows :manual])
        intent (when (some? manual) (manual-intent state manual))]
    (cond
      (and (some? manual) (not (by-hand? state manual)))
      {:state state}

      (some? intent)
      {:state (update-in state [:playback :active-cues (shows/play-key manual) :paused?] not)}

      (some? manual)
      (handle-play (assoc event :show-id manual))

      :else
      (let [visible (shows/visible-ids state)
            selected (get-in state [:ui :shows :selected] #{})
            pick (->> (concat (filter selected visible) visible)
                      (filter #(by-hand? state %))
                      first)]
        (if pick
          (handle-play (assoc event :show-id pick))
          {:state state})))))

(defn- handle-seek
  [{:keys [show-id beat state]}]
  (let [manual (get-in state [:ui :shows :manual])
        intent (when (some? manual) (manual-intent state manual))]
    (if (and (some? intent)
             (not (:chasing? intent))
             (number? beat)
             (or (nil? show-id) (= show-id manual))
             (by-hand? state manual))
      {:state (update-in state [:playback :active-cues (shows/play-key manual)]
                         cue-timing/request-seek (playback/seek-beat (shows/show-at state manual) beat) (random-uuid))}
      {:state state})))

(defn- neighbour
  [state step]
  (let [visible (shows/visible-ids state)
        manual (get-in state [:ui :shows :manual])
        i (.indexOf ^java.util.List visible manual)
        candidates (cond
                     (neg? i) (if (pos? step) visible (rseq visible))
                     (pos? step) (subvec visible (inc i))
                     :else (rseq (subvec visible 0 i)))]
    (u/seek #(by-hand? state %) candidates)))

(defn- handle-step
  [{:keys [state] :as event} step]
  (let [manual (get-in state [:ui :shows :manual])]
    (if (and (some? manual) (some? (shows/show-at state manual)) (not (by-hand? state manual)))
      {:state state}
      (if-let [id (neighbour state step)]
        (handle-play (assoc event :show-id id))
        {:state state}))))

(defn handle
  "Dispatch :shows/* events to their handlers."
  [{:keys [event/type] :as event}]
  (case type
    :shows/create (handle-create-and-edit event)
    :shows/new-from-cue (handle-new-from-cue event)
    :shows/open-editor (handle-open-editor (resolve-show event))
    :shows/toggle-run (handle-toggle-run event)
    :shows/play (handle-play (resolve-show event))
    :shows/stop (handle-stop event)
    :shows/set-info (handle-set-info event)
    :shows/set-bpm (handle-set-bpm event)
    :shows/set-tc-start (handle-set-tc-start event)
    :shows/start-edit (handle-start-edit event)
    :shows/edit-draft (handle-edit-draft event)
    :shows/commit-edit (handle-commit-edit event)
    :shows/cancel-edit (handle-cancel-edit event)
    :shows/duplicate (handle-duplicate event)
    :shows/request-delete (handle-request-delete event)
    :shows/delete (handle-delete event)
    :shows/set-query (handle-set-query event)
    :shows/set-scope (handle-set-scope event)
    :shows/set-sort (handle-set-sort event)
    :shows/select (handle-select event)
    :shows/set-timecode (handle-set-timecode event)
    :shows/set-sync (handle-set-sync event)
    :shows/toggle-play (handle-toggle-play event)
    :shows/seek (handle-seek event)
    :shows/next (handle-step event 1)
    :shows/previous (handle-step event -1)
    (do
      (log/warn "Unknown shows event:" type)
      {})))
