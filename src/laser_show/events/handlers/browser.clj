(ns laser-show.events.handlers.browser
  "The file browser's events: open or close
   it, open folders in its tree and list them (:browser/list), pin and unpin Places
   ([:config :places], kept in settings.edn), open a show from it, play an item on screen or
   on the lasers, and say where a cell was saved. None changes the show; a cell dragged in or out is a :grid/* or :effects/* event."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.notice :as notice]
            [laser-show.services.audition :as audition]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(defn- list-folders
  [state paths]
  (let [paths (vec (distinct (filter string? paths)))]
    (if (empty? paths)
      {:state state}
      (let [start (get-in state [:ui :browser :request])
            requests (zipmap paths (map #(+ start 1 %) (range)))]
        {:state (-> state
                    (assoc-in [:ui :browser :request] (+ start (count paths)))
                    (update-in [:ui :browser :pending] merge requests))
         :browser/list (vec (for [[path request] requests]
                              {:path path :on-result {:event/type :browser/listed :path path :request request}}))}))))

(defn- handle-listed
  [{:keys [state path request entries error]}]
  (if (= request (get-in state [:ui :browser :pending path]))
    {:state (-> state
                (update-in [:ui :browser :pending] dissoc path)
                (assoc-in [:ui :browser :listings path] (if (string? error) {:error error} {:entries (vec entries)})))}
    {:state state}))

(defn- stop-live
  [state]
  (-> state
      (assoc-in [:ui :browser :live] nil)
      (update :playback cue-timing/deactivate-cue shows/browser-key)))

(defn- stop-items
  [state]
  (assoc-in (stop-live state) [:ui :browser :playing] nil))

(defn- handle-toggle
  [{:keys [state]}]
  {:state (update-in (stop-items state) [:ui :browser :open?] not)})

(defn- read-item
  [state slot item extra]
  (let [request (inc (long (get-in state [:ui :browser :request])))]
    {:state (-> state
                (assoc-in [:ui :browser :request] request)
                (assoc-in [:ui :browser slot]
                          (merge {:key (audition/item-key item) :name (:name item) :request request} extra)))
     :browser/read-item {:item item
                         :on-result {:event/type :browser/item-read :slot slot :request request}}}))

(defn- slot-holds?
  [state slot item]
  (= (audition/item-key item) (get-in state [:ui :browser slot :key])))

(defn- handle-play
  [{:keys [state item]}]
  (if (slot-holds? state :playing item)
    {:state (assoc-in state [:ui :browser :playing] nil)}
    (read-item state :playing item {})))

(defn- live-refusal
  [state]
  (cond
    (ex/estop? state) notice/estop-hint
    (ex/blackout? state) "BLACKOUT is on. Play a cue from the grid to bring the light back first."
    (not (true? (get-in state [:backend :streaming :running?]))) "The lasers are off. Start streaming to play on them."))

(defn- restart-id
  [state]
  (get-in state [:playback :requests :restart :id]))

(defn- live?
  [state item]
  (and (slot-holds? state :live item)
       (or (nil? (get-in state [:ui :browser :live :cue]))
           (contains? (ex/active-cues state) shows/browser-key))))

(defn- handle-play-live
  [{:keys [state item]}]
  (if (live? state item)
    {:state (stop-live state)}
    (if-let [refusal (live-refusal state)]
      (notice/show-notice state refusal :info)
      (read-item (stop-live state) :live item {:restart (restart-id state)}))))

(defn- start-live
  [state cue]
  (let [refusal (live-refusal state)]
    (cond
      refusal (notice/show-notice (stop-live state) refusal :info)
      (not= (restart-id state) (get-in state [:ui :browser :live :restart])) {:state (stop-live state)}
      :else {:state (-> state
                        (assoc-in [:ui :browser :live :cue] cue)
                        (playback/start-cue shows/browser-key (ex/start-opts state)))})))

(defn- handle-item-read
  [{:keys [state slot request cue error]}]
  (cond
    (not= request (get-in state [:ui :browser slot :request])) {:state state}
    (string? error) (notice/show-notice (assoc-in state [:ui :browser slot] nil) error :error)
    (= :live slot) (start-live state cue)
    :else {:state (assoc-in state [:ui :browser :playing :cue] cue)}))

(defn- handle-expand
  [{:keys [state path]}]
  (if (string? path)
    (list-folders (update-in state [:ui :browser :expanded] conj path) [path])
    {:state state}))

(defn- handle-collapse
  [{:keys [state path]}]
  {:state (update-in state [:ui :browser :expanded] disj path)})

(defn- handle-refresh
  [{:keys [state path]}]
  (let [expanded (get-in state [:ui :browser :expanded])]
    (list-folders state (if (string? path) (filter #{path} expanded) expanded))))

(defn- normalized
  [path]
  (str (.normalize (.toAbsolutePath (.toPath (java.io.File. ^String path))))))

(defn- handle-pin
  [{:keys [state]}]
  {:state state
   :fx/show-file-chooser {:title "Pin a folder to the browser"
                          :mode :directory
                          :initial-directory (System/getProperty "user.home")
                          :on-result {:event/type :browser/pinned}}})

(defn- handle-pinned
  [{:keys [state file-path]}]
  (if (string? file-path)
    (let [path (normalized file-path)
          folders (ex/pinned-folders state)
          state (cond-> state
                  (not (some #{path} folders)) (assoc-in [:config :places] (conj folders path)))]
      (list-folders (update-in state [:ui :browser :expanded] conj path) [path]))
    {:state state}))

(defn- handle-unpin
  [{:keys [state path]}]
  {:state (assoc-in state [:config :places] (filterv #(not= path %) (ex/pinned-folders state)))})

(defn- handle-open
  [{:keys [state path kind]}]
  (cond
    (= :show kind) {:state state :dispatch {:event/type :file/open-recent :file-path path}}
    (= :folder kind) (if (contains? (get-in state [:ui :browser :expanded]) path)
                       (handle-collapse {:state state :path path})
                       (handle-expand {:state state :path path}))
    :else {:state state}))

(defn- handle-file-saved
  [{:keys [state path name error]}]
  (if (string? error)
    (notice/show-notice state error :error)
    (let [file (.getAbsoluteFile (java.io.File. ^String path))
          folder (.getParentFile file)]
      (assoc (notice/show-notice state (str "Saved " name " as " (.getName file) " in " (.getName folder) ".") :info)
             :dispatch {:event/type :browser/refresh :path (str folder)}))))

(defn- handle-show-in-folder
  [{:keys [state path]}]
  (if (string? path)
    {:state state
     :system/open-folder {:path path :on-failed {:event/type :browser/open-folder-failed}}}
    {:state state}))

(defn handle
  "Dispatch :browser/* events."
  [{:keys [event/type] :as event}]
  (case type
    :browser/toggle (handle-toggle event)
    :browser/play (handle-play event)
    :browser/play-live (handle-play-live event)
    :browser/stop {:state (stop-items (:state event))}
    :browser/item-read (handle-item-read event)
    :browser/refresh (handle-refresh event)
    :browser/listed (handle-listed event)
    :browser/pin (handle-pin event)
    :browser/pinned (handle-pinned event)
    :browser/unpin (handle-unpin event)
    :browser/open (handle-open event)
    :browser/show-in-folder (handle-show-in-folder event)
    :browser/file-saved (handle-file-saved event)
    :browser/open-folder-failed (notice/show-notice (:state event) (str "Couldn't open " (:path event) " in the file manager.") :info)
    {}))
