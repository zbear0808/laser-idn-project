(ns laser-show.events.handlers.browser
  "The file browser's events (plans/2026-12-13-cue-browser/00-plan.md P3): open or close
   it, open folders in its tree and list them (:browser/list), pin and unpin Places
   ([:config :places], kept in settings.edn), open a show from it, and say where a cell
   was saved. None changes the show; a cell dragged in or out is a :grid/* or :effects/* event."
  (:require [laser-show.common.notice :as notice]
            [laser-show.state.extractors :as ex]))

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

(defn- handle-toggle
  [{:keys [state]}]
  {:state (update-in state [:ui :browser :open?] not)})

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
