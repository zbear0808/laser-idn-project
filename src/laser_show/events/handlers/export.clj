(ns laser-show.events.handlers.export
  "Export with an add-on's exporter: :export/open opens the dialog on a cue, a show, the
   cue grid or an effects cell, :export/set and :export/set-field edit it, :export/save
   asks where, and :export/chosen writes there (:export/write effect), which answers
   :export/done. State: [:ui :dialogs :export]. None of it edits the show."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.common.notice :as notice]
            [laser-show.output.driver :as driver]
            [laser-show.services.export :as export]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.ilda-files :as ilda-files]))

(def ^:private dialog-path [:ui :dialogs :export])

(def beats-range
  "The beats an export can have, [lo hi]."
  [0.25 65536.0])

(def ^:private effects-fps
  120.0)

(defn- exporter-of [state id]
  (get-in state [:backend :output :exporters id]))

(defn- ready?
  [state {:keys [exporter kind] k :key}]
  (and (contains? (:kinds (exporter-of state exporter)) kind)
       (export/content? state kind k)))

(defn- within [[lo hi] v]
  (-> (double v) (max (double lo)) (min (double hi))))

(defn- handle-open
  [{:keys [state exporter kind] k :key}]
  (if (ready? state {:exporter exporter :kind kind :key k})
    {:state (assoc-in state dialog-path
                      {:open? true :exporter exporter :kind kind :key k
                       :title (export/title state kind k)
                       :beats (within beats-range (export/default-beats state kind k))
                       :fps (if (= :effects kind) effects-fps ilda/default-fps)
                       :inputs (driver/field-defaults (:fields (exporter-of state exporter)))})}
    {:state state}))

(defn- handle-set
  [{:keys [state field value]}]
  (let [[lo hi :as limits] (get {:beats beats-range :fps ilda/fps-range} field)
        v (cue-timing/finite value)]
    (if (and limits v (<= (double lo) (double v) (double hi)))
      {:state (assoc-in state (conj dialog-path field) (double v))}
      {:state state})))

(defn- handle-set-field
  [{:keys [state key value]}]
  {:state (assoc-in state (conj dialog-path :inputs key) value)})

(defn- handle-save
  [{:keys [state]}]
  (let [{:keys [kind title exporter] :as dialog} (get-in state dialog-path)
        {:keys [name extension]} (exporter-of state exporter)
        home (System/getProperty "user.home")
        on-result {:event/type :export/chosen}]
    (cond
      (not (ready? state dialog)) {:state state}

      (= :show kind)
      {:state state
       :fx/show-file-chooser {:title (str "Choose where " title "'s folder goes")
                              :mode :directory
                              :initial-directory home
                              :on-result on-result}}

      :else
      {:state state
       :fx/show-file-chooser {:title (str "Export " title)
                              :mode :save
                              :initial-directory home
                              :initial-file-name (str (cell-file/file-stem title) "." extension)
                              :extension-filters [{:description (str name " (." extension ")")
                                                   :extensions (vec (distinct [(str "*." extension)
                                                                               (str "*." (str/lower-case extension))
                                                                               (str "*." (str/upper-case extension))]))}]
                              :on-result on-result}})))

(defn- with-extension
  [path extension]
  (if (str/ends-with? (str/lower-case path) (str "." (str/lower-case extension)))
    path
    (str path "." extension)))

(defn- handle-chosen
  [{:keys [state file-path]}]
  (let [{:keys [kind exporter beats fps inputs title] k :key :as dialog} (get-in state dialog-path)
        {:keys [fields extension]} (exporter-of state exporter)
        {:keys [config errors]} (driver/coerce-config fields inputs)]
    (cond
      (not (string? file-path)) {:state state}
      (not (ready? state dialog)) (notice/show-notice state "What you were exporting is gone: nothing was written." :error)
      (seq errors) (notice/show-notice state (str (first (vals errors)) ": nothing was written.") :error)
      :else (-> (notice/show-notice (assoc-in state (conj dialog-path :open?) false) (str "Exporting " title "…") :info)
                (assoc :export/write {:path (if (= :show kind) file-path (with-extension file-path extension))
                                      :state state
                                      :exporter exporter
                                      :export {:kind kind :key k :beats beats :fps fps :config config}
                                      :on-result {:event/type :export/done}})))))

(defn- handle-done
  [{:keys [state path files warning error]}]
  (if (string? error)
    (notice/show-notice state error :error)
    (let [text (str "Exported " (ilda-files/file-name path)
                    (when files (str ": " files (if (= 1 files) " file" " files")))
                    ".")]
      (if warning
        (notice/show-notice state (str text " " warning) :warning)
        (notice/show-notice state text :info)))))

(defn handle
  "Dispatch :export/* events."
  [{:keys [event/type] :as event}]
  (case type
    :export/open (handle-open event)
    :export/set (handle-set event)
    :export/set-field (handle-set-field event)
    :export/save (handle-save event)
    :export/chosen (handle-chosen event)
    :export/done (handle-done event)
    {}))
