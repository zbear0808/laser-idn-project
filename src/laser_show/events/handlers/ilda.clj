(ns laser-show.events.handlers.ilda
  "ILDA import and export. :ilda/import (a chooser of .ild and .svg files) or
   :ilda/import-built-in reads a file (:ilda/read effect) and :ilda/imported
   adds an :ilda preset by the bank's own add event, with a warning for an
   SVG's notes. :ilda/export… opens the dialog, a Save chooser,
   and renders and writes the file (:ilda/write effect). Neither edits the show.
   An import whose show New or Open replaced meanwhile does nothing ({})."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.svg :as svg]
            [laser-show.common.notice :as notice]
            [laser-show.events.helpers :as h]
            [laser-show.routing.rig :as rig]
            [laser-show.state.grid :as grid]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.timeline.shows :as shows]))

(defn- handle-import
  [{:keys [state then]}]
  {:state state
   :fx/show-file-chooser {:title "Import an ILDA or SVG file"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "ILDA or SVG files (.ild, .svg)"
                                               :extensions ["*.ild" "*.ILD" "*.svg" "*.SVG"]}]
                          :on-result (h/for-document {:event/type :ilda/chosen :then then} state)}})

(defn- read-for
  [state source then]
  {:state state
   :ilda/read (assoc source :on-result (h/for-document {:event/type :ilda/imported :then then} state))})

(defn- handle-chosen
  [{:keys [state file-path then] :as event}]
  (cond
    (not (h/same-document? state event)) {}
    (string? file-path) (read-for state {:path file-path} then)
    :else {:state state}))

(defn- handle-import-built-in
  [{:keys [state resource then]}]
  (if (some? (ilda/test-pattern resource))
    (read-for state {:resource resource} then)
    {:state state}))

(defn- skipped-text [file projector skipped-projectors]
  (str (:name file) " has frames for more than one projector: the clip plays projector "
       projector "'s, not " (str/join " or " (sort skipped-projectors)) "'s."))

(defn- handle-imported
  [{:keys [state then file error projector skipped-projectors notes] :as event}]
  (cond
    (not (h/same-document? state event)) {}
    (string? error) (notice/show-notice state error :error)
    :else
    (let [warnings (cond-> []
                     (seq skipped-projectors) (conj (skipped-text file projector skipped-projectors))
                     (seq notes) (conj (svg/notes-text (:name file) notes)))]
      (cond-> {:state state
               :dispatch (assoc then :item-id :ilda :params (ilda/clip-params file))}
        (seq warnings) (merge (notice/show-notice state (str/join " " warnings) :warning))))))

(def ^:private export-beats-range [0.25 4096.0])

(defn- export-lasers
  [state]
  (rig/enabled-order (:projectors state) (get-in state [:rig :order])))

(defn- exportable? [state pid]
  (boolean (some #{pid} (export-lasers state))))

(defn export-title
  "What the export of the cue at playback key k in state is called: a grid
   cue's name (its slot's cell-label, \"A1\", when it has none), or a show's."
  [state k]
  (let [cue (shows/cue-at state k)]
    (if (grid/cue-key? k)
      (or (not-empty (:name cue)) (grid/label state k))
      (str (:name cue)))))

(def ^:private dialog-path [:ui :dialogs :ilda-export])

(defn- handle-export
  [{:keys [state] k :key}]
  (let [lasers (export-lasers state)
        chosen (get-in state (conj dialog-path :projector))]
    (cond
      (nil? (shows/cue-at state k)) {:state state}
      (empty? lasers) (notice/show-notice state "No laser is on: turn one on to export what it is sent." :warning)
      :else {:state (update-in state dialog-path assoc
                               :open? true
                               :key k
                               :title (export-title state k)
                               :lasers lasers
                               :projector (if (some #{chosen} lasers) chosen (first lasers)))})))

(defn- export-value
  [state field value]
  (case field
    :projector (when (exportable? state value) value)
    :format (when (some #{value} ilda/export-formats) value)
    :beats (let [[lo hi] export-beats-range]
             (when-let [v (cue-timing/finite value)]
               (when (<= (double lo) (double v) (double hi)) (double v))))
    nil))

(defn- handle-export-set
  [{:keys [state field value]}]
  (if-some [v (export-value state field value)]
    {:state (assoc-in state (conj dialog-path field) v)}
    {:state state}))

(defn- handle-export-save
  [{:keys [state]}]
  (let [k (get-in state (conj dialog-path :key))]
    (if (some? (shows/cue-at state k))
      {:state state
       :fx/show-file-chooser {:title "Export an ILDA file"
                              :mode :save
                              :initial-directory (System/getProperty "user.home")
                              :initial-file-name (str (export-title state k) ".ild")
                              :extension-filters [{:description "ILDA files (.ild)" :extensions ["*.ild" "*.ILD"]}]
                              :on-result {:event/type :ilda/export-chosen}}}
      {:state state})))

(defn- ild-path
  [path]
  (if (str/ends-with? (str/lower-case path) ".ild") path (str path ".ild")))

(defn- handle-export-chosen
  [{:keys [state file-path]}]
  (let [{k :key fmt :format :keys [projector beats]} (get-in state dialog-path)]
    (cond
      (not (string? file-path)) {:state state}
      (nil? (shows/cue-at state k)) (notice/show-notice state "The cue to export is gone: nothing was written." :error)
      (not (exportable? state projector)) (notice/show-notice state "The laser to export is off or gone: nothing was written." :error)
      :else (let [path (ild-path file-path)]
              (-> (notice/show-notice (assoc-in state (conj dialog-path :open?) false)
                                 (str "Exporting " (ilda-files/file-name path) "…") :info)
                  (assoc :ilda/write {:path path
                                      :state state
                                      :export {:key k :projector projector :format fmt :beats beats
                                               :name (export-title state k)}
                                      :on-result {:event/type :ilda/exported}}))))))

(defn- handle-exported
  [{:keys [state path error dark-reason]}]
  (cond
    (string? error) (notice/show-notice state error :error)
    (some? dark-reason) (notice/show-notice state (str "Exported " (ilda-files/file-name path)
                                                       ", but every frame in it is dark. The laser's error: "
                                                       dark-reason ".")
                                            :warning)
    :else (notice/show-notice state (str "Exported " (ilda-files/file-name path) ".") :info)))

(defn handle
  "Dispatch :ilda/* events."
  [{:keys [event/type] :as event}]
  (case type
    :ilda/import (handle-import event)
    :ilda/chosen (handle-chosen event)
    :ilda/import-built-in (handle-import-built-in event)
    :ilda/imported (handle-imported event)
    :ilda/export (handle-export event)
    :ilda/export-set (handle-export-set event)
    :ilda/export-save (handle-export-save event)
    :ilda/export-chosen (handle-export-chosen event)
    :ilda/exported (handle-exported event)
    {}))
