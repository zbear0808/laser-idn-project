(ns laser-show.status.problems
  "What is wrong, as rows: {:id :group :level :text :fix :raw :go :actions}, :level :error,
   :warning or :info, :go the event that shows where it is fixed. A live row holds while its
   condition does; a kept one (:at-ms, :count) stays until it is dismissed or put right.
   No row's event starts light. Pure."
  (:require [laser-show.common.text :as phrases]
            [laser-show.input.status :as status]
            [laser-show.status.words :as words]))

(defn- open-card
  [id]
  {:event/type :ui/reveal-projector :projector-id id})

(defn- laser-row
  [id kind row]
  (merge {:id [:laser id kind] :group :output :go (open-card id)
          :actions [{:label "Open card" :event (open-card id)}]}
         row))

(defn- laser-rows
  [id card {:keys [state warning detail low? load] :as status}]
  (let [laser (:name card)]
    (cond-> []
      (= :error state)
      (conj (update (laser-row id :error (assoc (select-keys (words/laser-error status card) [:text :fix :raw]) :level :error))
                    :actions conj {:label "Turn off"
                                   :event {:event/type :projectors/set-enabled :projector-id id :enabled? false}}))

      warning
      (conj (laser-row id :warning {:level :warning :text (str laser ": " warning) :fix nil :raw detail}))

      (and low? load)
      (conj (laser-row id :low-fps {:level :warning
                                    :text (str laser " draws " (:guard-fps load) " fps (its minimum is " (:min-fps load) ")")
                                    :fix "Simplify the cue, or lower its minimum." :raw nil})))))

(defn output-rows
  "The rows of the lasers that fail, warn or draw below their minimum fps while
   running?: statuses is [:backend :streaming :status]'s :projectors, order the rig's ids,
   cards {id {:name :host :port}}. In rig order, then the ids the rig no longer has."
  [{:keys [running? statuses order cards]}]
  (if running?
    (let [placed? (set order)
          gone (sort (remove placed? (keys statuses)))]
      (into []
            (mapcat (fn [id] (laser-rows id (get cards id {:name (name id)}) (get statuses id))))
            (concat order gone)))
    []))

(def ^:private to-projectors
  {:event/type :ui/set-active-tab :tab-id :projectors})

(defn rig-file-rows
  "The row of a rig file ([:rig-file]) that couldn't be written, until a write goes through."
  [{:keys [status error]}]
  (if (= :write-failed status)
    [{:id [:rig-file] :group :file :level :error :text (str "Rig not saved: " error) :fix nil :raw nil
      :go to-projectors
      :actions [{:label "Retry" :event {:event/type :rig/retry-write}}
                {:label "Projectors" :event to-projectors}]}]
    []))

(defn check-rows
  "Check rig's rows (routing.rig-check/problems) for the list, which only opens each
   one's card: the fixes are Check rig's."
  [rows]
  (mapv (fn [{:keys [id level text go]}]
          {:id id :group :rig :level level :text text :fix nil :raw nil :go go
           :actions [{:label "Open card" :event go}]})
        rows))

(defn- failure
  [id group level text & actions]
  {:id id :group group :level level :text text :fix nil :raw nil :go nil
   :actions (mapv (fn [[label event]] {:label label :event event}) actions)})

(def ^:private to-settings
  ["Settings" {:event/type :ui/set-active-tab :tab-id :settings}])

(defn- live-failure
  [id group text]
  (let [[_ go :as settings] to-settings]
    (assoc (failure id group :warning text settings) :go go)))

(defn midi-rows
  "A row for each connected MIDI input that was pulled out ([:backend :input :midi],
   while it is on), until it is back or Disconnect gives it up."
  [{:keys [pulled-devices] :as midi}]
  (if (status/midi-enabled? midi)
    (mapv #(live-failure [:midi-pulled %] :input (str "MIDI input " % " is unplugged: it connects when it is back"))
          (sort pulled-devices))
    []))

(defn djlink-rows
  "The row of a CDJ network ([:backend :djlink]) that failed, until it is online or
   switched off."
  [{:keys [state error]}]
  (if (= :error state)
    [(live-failure [:djlink] :sync (str "CDJ network: " error))]
    []))

(def ^:private scan-again
  ["Scan again" {:event/type :projectors/scan-network}])

(def ^:private addons-folder
  ["Add-ons folder" {:event/type :addons/open-folder}])

(defn open-failed
  "The kept row of a show file, path, that couldn't be opened."
  [path text]
  (failure [:open path] :file :error text ["Open…" {:event/type :file/open}]))

(defn save-failed
  "The kept row of a show file, path, that couldn't be saved."
  [path text]
  (failure [:save path] :file :error text ["Save As…" {:event/type :file/save-as}]))

(defn recovery-failed
  "The kept row of a recovery copy that couldn't be opened."
  [text]
  (failure [:recovery] :file :error text))

(defn settings-unsaved
  "The kept row of this computer's settings file that couldn't be written."
  [text]
  (failure [:settings] :file :error text))

(defn startup
  "The kept row of what a start couldn't read: the rig, the settings or the last show."
  [text]
  (failure [:startup] :file :warning text))

(defn scan-failed
  "The kept row of a scan that failed."
  [text]
  (failure [:scan :failed] :scan :error text scan-again))

(defn scan-warnings
  "The kept row of what a scan warned of."
  [text]
  (failure [:scan :warnings] :scan :warning text scan-again))

(defn osc-failed
  "The kept row of an OSC server that couldn't listen."
  [text]
  (failure [:osc] :input :error text to-settings))

(defn midi-failed
  "The kept row of a MIDI input that couldn't be connected."
  [text]
  (failure [:midi] :input :error text to-settings))

(defn carabiner-failed
  "The kept row of a Connect to Carabiner that got no answer."
  [text]
  (failure [:carabiner] :sync :warning text ["Connect" {:event/type :timing/carabiner-connect}]))

(defn addon-refused
  "The kept row of an add-on, source, that didn't load at start."
  [source text]
  (failure [:addon source] :addon :warning text addons-folder))

(defn install-failed
  "The kept row of an add-on jar, path, that couldn't be installed."
  [path text]
  (failure [:install path] :addon :error text addons-folder))

(def ^:private max-stored 20)

(defn without
  "rows without the one of id."
  [rows id]
  (filterv #(not= id (:id %)) rows))

(defn add-stored
  "The kept rows with row, newest first, at most max-stored: the same failure again
   (its :id) is one row, counted in :count."
  [rows {:keys [id] :as row} now]
  (let [before (reduce (fn [_ r] (if (= id (:id r)) (reduced (:count r)) 0)) 0 rows)]
    (into [(assoc row :at-ms now :count (inc before))]
          (take (dec max-stored))
          (without rows id))))

(defn- note? [row]
  (= :info (:level row)))

(defn list-rows
  "Every row as the list shows them: what holds now (live), the kept ones (stored), the notes."
  [live stored]
  (into [] cat [(remove note? live) stored (filter note? live)]))

(defn summary
  "What the list's button says of rows, {:text :tone}: \"2 problems\", \"No problems · 1 note\";
   :tone is :fault with an error, :attention with a warning, else :off."
  [rows]
  (let [{notes true wrong false} (group-by note? rows)
        n (count wrong)]
    {:text (if (pos? n)
             (phrases/count-text n "problem" "problems")
             (str "No problems" (when (seq notes) (str " · " (phrases/count-text (count notes) "note" "notes")))))
     :tone (cond
             (some #(= :error (:level %)) wrong) :fault
             (pos? n) :attention
             :else :off)}))
