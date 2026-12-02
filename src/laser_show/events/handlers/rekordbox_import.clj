(ns laser-show.events.handlers.rekordbox-import
  "Event handlers for File → Import from rekordbox…
   (plans/2026-11-25-rekordbox-cdj-sync@639000ae 00 §6, 02 R2–R3): pick a
   stick or an XML export, a playlist, a show per track, how the shows
   sync, then apply it to the show library as one undo step.

   State: [:ui :dialogs :rekordbox-import] (dialog-path), UI state, never
   saved or undone:
   {:open? :request-id :reading? :source {:kind :usb|:xml :path} :library
    :error :playlist-id :rows [...] :timecode {:scheme :gap-s :fps}}
   :rows are rekordbox.match/match-playlist's, their :choice set by
   :set-row. Reads run on the :rekordbox/read effect, and its result
   (:read-result) counts only while its :request-id is the dialog's: a read
   that a newer one, Cancel or Apply replaced is ignored.

   :apply writes [:chains :shows] (rekordbox.apply/apply-import), with any
   timecode it turns on checked against TS-6 (shows/invalid-timecode-ids)
   once more; the show lock refuses it (events/show_lock.clj)."
  (:require [clojure.string :as str]
            [laser-show.events.helpers :as h]
            [laser-show.rekordbox.apply :as rk-apply]
            [laser-show.rekordbox.match :as match]
            [laser-show.rekordbox.timecode :as rtc]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))


(def dialog-path [:ui :dialogs :rekordbox-import])

(def default-timecode
  "The sync choice a dialog starts with: one hour per track (Q-2)."
  {:scheme :hour-per-track :gap-s 0 :fps 30})

(def schemes
  "The sync choices, in the dialog's order."
  [:hour-per-track :back-to-back :djlink :none])

(def closed
  "The dialog's state while it is closed ([:ui :dialogs :rekordbox-import]'s
   default, state/domains.clj)."
  {:open? false :request-id nil :reading? false :source nil :library nil :error nil
   :playlist-id nil :rows [] :timecode default-timecode})

(defn- dialog [state] (get-in state dialog-path))

(defn- reset-dialog
  "The dialog closed, or opened fresh with open?: everything read is let go
   of; the sync choice stays for the next import."
  [state open?]
  (assoc-in state dialog-path (assoc closed
                                     :open? open?
                                     :timecode (or (:timecode (dialog state)) default-timecode))))

(defn- library-shows [state] (or (get-in state [:chains :shows]) {}))


;; Reading


(defn- start-read
  "state reading source (and, with playlist-id, that playlist's track
   analysis) under a new request id, and the :rekordbox/read effect that
   does it. library, when given, is the one already read: only the analysis
   is read then."
  [state source {:keys [library playlist-id]}]
  (let [id (random-uuid)]
    {:state (update-in state dialog-path merge
                       (cond-> {:request-id id :reading? true :error nil :source source}
                         (nil? playlist-id) (assoc :library nil :playlist-id nil :rows [])
                         playlist-id (assoc :playlist-id playlist-id :rows [])))
     :rekordbox/read (cond-> {:source source
                              :request-id id
                              :on-result {:event/type :rekordbox-import/read-result}}
                       library (assoc :library library)
                       playlist-id (assoc :playlist-id playlist-id))}))

(defn- handle-open
  "Open the dialog fresh. Already open: nothing changes."
  [{:keys [state]}]
  {:state (if (:open? (dialog state)) state (reset-dialog state true))})

(defn- handle-close [{:keys [state]}]
  {:state (reset-dialog state false)})

(defn- handle-choose-usb
  "Ask for the stick's top folder (the one holding PIONEER)."
  [{:keys [state]}]
  {:state state
   :fx/show-file-chooser {:title "Choose the USB stick"
                          :mode :directory
                          :initial-directory (or (when (= :usb (get-in (dialog state) [:source :kind]))
                                                   (get-in (dialog state) [:source :path]))
                                                 "/Volumes")
                          :on-result {:event/type :rekordbox-import/source-chosen :kind :usb}}})

(defn- handle-choose-xml
  "Ask for a rekordbox XML export (File → Export Collection in xml format)."
  [{:keys [state]}]
  {:state state
   :fx/show-file-chooser {:title "Choose a rekordbox XML export"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "rekordbox XML" :extensions ["*.xml"]}]
                          :on-result {:event/type :rekordbox-import/source-chosen :kind :xml}}})

(defn- handle-source-chosen
  "The chooser's answer, {:kind :usb|:xml :file-path p}: read it. Cancelled
   (no :file-path), or the dialog closed meanwhile: nothing."
  [{:keys [kind file-path state]}]
  (if (and (string? file-path) (not (str/blank? file-path))
           (#{:usb :xml} kind) (:open? (dialog state)))
    (start-read state {:kind kind :path file-path} nil)
    {:state state}))

(defn- rows-for [state library playlist-id]
  (match/match-playlist (library-shows state) library playlist-id))

(defn- handle-read-result
  "A read's result, {:request-id :library | :error :playlist-id}. Only the
   read the dialog waits for counts (its :request-id). A library read
   without a playlist replaces the library; one with the playlist's
   analysis builds that playlist's rows. An analysis that fails still gives
   rows, from the library without it (beat 0 then falls back, apply/
   anchor-ms), and says why."
  [{:keys [request-id library error playlist-id state]}]
  (let [d (dialog state)]
    (if-not (and (:open? d) (some? request-id) (= request-id (:request-id d)))
      {:state state}
      (let [done (assoc d :request-id nil :reading? false)]
        {:state
         (assoc-in state dialog-path
                   (cond
                     (and error playlist-id (:library d))
                     (assoc done :error error :rows (rows-for state (:library d) playlist-id))

                     error
                     (assoc done :error error)

                     playlist-id
                     (assoc done :error nil :library library :rows (rows-for state library playlist-id))

                     :else
                     (assoc done :error nil :library library :playlist-id nil :rows [])))}))))

(defn- handle-select-playlist
  "Pick the playlist (or [:history id]) to import. On a stick its tracks'
   analysis (first downbeat, signature) is read first; an XML has it
   already. A folder, or one not in the library: nothing."
  [{:keys [playlist-id state]}]
  (let [{:keys [library source]} (dialog state)
        p (when library (match/find-playlist library playlist-id))]
    (cond
      (or (nil? p) (:folder? p)) {:state state}
      (= :usb (:kind source)) (start-read state source {:library library :playlist-id playlist-id})
      :else {:state (update-in state dialog-path assoc
                               :playlist-id playlist-id :error nil
                               :rows (rows-for state library playlist-id))})))


;; Choices


(defn- row-choice
  "The choice event names: :choice, else the picked combo item's (:fx/event
   {:choice …})."
  [event]
  (if (contains? event :choice) (:choice event) (:choice (:fx/event event))))

(defn- handle-set-row
  "Set row :index's :choice: {:show-id id}, :new, :skip or nil. A show
   another row has is refused, with a notice naming that row (one show per
   track, 00 §7); so is one that isn't in the library. A combo's nil
   (:fx/event nil) changes nothing."
  [{:keys [index state] :as event}]
  (let [rows (:rows (dialog state))
        choice (row-choice event)
        k (when (map? choice) (:show-id choice))
        claimer (when k (match/claimed-by rows k))]
    (cond
      (not (and (int? index) (< -1 index (count rows)))) {:state state}
      ;; A combo cleared as its items change: no pick of the user's
      (and (contains? event :fx/event) (nil? (:fx/event event))) {:state state}
      (not (or (nil? choice) (#{:new :skip} choice) (and k (contains? (library-shows state) k)))) {:state state}
      (and claimer (not= claimer index))
      (h/show-notice state (str "Track " (inc claimer) " already has '" (shows/title (get (library-shows state) k))
                                "'. A show goes with one track.")
                     :warning)
      :else {:state (assoc-in state (into dialog-path [:rows index :choice]) choice)})))

(defn- handle-set-timecode
  "Set the sync choice: any of :scheme (schemes), :gap-s (whole seconds, 0
   or more) and :fps (tc/frame-rates); or :key with the combo's :fx/event.
   Anything else is left as it was."
  [{:keys [state] k :key :as event}]
  (let [given (cond-> (select-keys event [:scheme :gap-s :fps])
                k (assoc k (:fx/event event)))
        valid (into {} (filter (fn [[k v]]
                                 (case k
                                   :scheme (contains? (set schemes) v)
                                   :gap-s (and (number? v) (<= 0 v 3600))
                                   :fps (and (number? v) (some #(== % v) tc/frame-rates))
                                   false)))
                    given)]
    {:state (update-in state (conj dialog-path :timecode) merge valid)}))

(defn- handle-copy-offset-list
  "Put the offset list (rtc/offset-list of the preview's timecode) on the OS
   clipboard, for a timecode program (ShowKontrol, Beat Link Trigger…)."
  [{:keys [state]}]
  (let [{:keys [rows timecode]} (dialog state)
        preview (rk-apply/preview (library-shows state) rows timecode)
        text (rtc/offset-list (:rows preview) (get-in preview [:timecode :assignments]) (:fps timecode 30))
        n (count (get-in preview [:timecode :assignments]))]
    (if (str/blank? text)
      {:state state}
      (assoc (h/show-notice state (str "Offset list copied: " n (if (= 1 n) " track." " tracks.")) :info)
             :clipboard/write text))))


;; Apply


(def ^:private timecode-keys [:timeline/tc-start :timeline/chase :timeline/tc-fps])

(defn- problem-text
  "A TS-6 problem (shows/timecode-problem's) as a row's refusal."
  [library {:keys [reason with range]}]
  (case reason
    :no-bpm rtc/needs-bpm
    :empty rtc/empty-show
    :overlap (str "Overlaps '" (shows/title (get library with)) "' (" (shows/tc-range-text range) ")")))

(defn- enforce-ts6
  "[shows refused]: the timecode the import turned on checked once more by
   the library's own rule (shows/invalid-timecode-ids), so the import never
   leaves two shows overlapping whatever rekordbox.timecode decided. A show
   that fails goes back to the sync it had before (before, the library
   before the import; a new show to none) and its row is refused."
  [before {:keys [shows rows] :as result}]
  (let [assigned (keys (get-in result [:timecode :assignments]))
        bad (shows/invalid-timecode-ids shows assigned)
        index-of (into {} (keep (fn [r] (when-let [k (get-in r [:choice :show-id])] [k (:index r)]))) rows)]
    [(reduce (fn [acc [id _]]
               (update acc id #(merge (apply dissoc % timecode-keys)
                                      (select-keys (get before id) timecode-keys))))
             shows
             bad)
     (mapv (fn [[id p]] {:index (index-of id) :reason (problem-text shows p)}) bad)]))

(defn- track-name [rows index]
  (let [t (some #(when (= index (:index %)) (:track %)) rows)]
    (str "track " (inc index) (when-let [title (:title t)] (str " '" title "'")))))

(defn notice-text
  "\"Matched 9, created 3, skipped 1.\", then the rows the sync refused:
   \" No timecode for track 2 'Strobe' (Overlaps …).\" (\"Not following the
   CDJs for …\" with :djlink)."
  [{:keys [matched created skipped]} refused rows scheme]
  (str "Matched " matched ", created " created ", skipped " skipped "."
       (when (seq refused)
         (str (if (= :djlink scheme) " Not following the CDJs for " " No timecode for ")
              (str/join "; " (map (fn [{:keys [index reason]}]
                                    (str (track-name rows index) " (" (str/replace reason #"\.$" "") ")"))
                                  refused))
              "."))))

(defn- handle-apply
  "Apply the rows to the show library (rekordbox.apply/apply-import, new
   shows under random uuids) with the sync choice, as one undo step,
   \"Import Set List\". Timecode is checked once more against TS-6
   (enforce-ts6). Then the dialog closes, the Shows tab shows with the
   imported shows selected, and a notice gives the counts and names any row
   the sync refused. No rows: nothing."
  [{:keys [state]}]
  (let [{:keys [open? rows timecode]} (dialog state)]
    (if-not (and open? (seq rows))
      {:state state}
      (let [before (library-shows state)
            result (rk-apply/apply-import before rows {:new-key-fn (fn [_] (random-uuid)) :timecode timecode})
            [shows' ts6-refused] (enforce-ts6 before result)
            refused (vec (sort-by :index (concat (get-in result [:timecode :refused]) ts6-refused)))
            chosen (into #{} (keep #(get-in % [:choice :show-id])) (:rows result))
            state' (-> state
                       (assoc-in [:chains :shows] shows')
                       (reset-dialog false)
                       (assoc-in [:ui :active-tab] :shows)
                       (cond-> (seq chosen) (assoc-in [:ui :shows :selected] chosen)))]
        (assoc (h/show-notice state' (notice-text (:counts result) refused rows (:scheme timecode))
                              (if (seq refused) :warning :info))
               :history/description "Import Set List")))))


(defn handle
  "Dispatch :rekordbox-import/* events to their handlers."
  [{:keys [event/type] :as event}]
  (case type
    :rekordbox-import/open (handle-open event)
    :rekordbox-import/close (handle-close event)
    :rekordbox-import/choose-usb (handle-choose-usb event)
    :rekordbox-import/choose-xml (handle-choose-xml event)
    :rekordbox-import/source-chosen (handle-source-chosen event)
    :rekordbox-import/read-result (handle-read-result event)
    :rekordbox-import/select-playlist (handle-select-playlist event)
    :rekordbox-import/set-row (handle-set-row event)
    :rekordbox-import/set-timecode (handle-set-timecode event)
    :rekordbox-import/copy-offset-list (handle-copy-offset-list event)
    :rekordbox-import/apply (handle-apply event)
    {}))
