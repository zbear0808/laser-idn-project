(ns laser-show.events.handlers.ilda
  "Importing an ILDA file (.ild) as a clip, from the preset bank's ILDA tab:
   :ilda/import opens a file chooser, :ilda/chosen reads the file it gave
   (the :ilda/read effect, off the event thread, which puts it in the ILDA
   store), or :ilda/import-built-in one of the test patterns the app ships
   (ilda/test-patterns, the same effect), and :ilda/imported adds an :ilda preset that plays it, by
   dispatching the bank's own add event (:then: a cue's
   :cue-chain/add-preset or a track's :timeline/add-preset-to-track) with
   :item-id :ilda and the file as its :params. A file that can't be read
   adds nothing and says why. None of them changes the show itself.

   Exporting a cue as an .ild file, from a grid cell's or a show's menu:
   :ilda/export opens the export dialog ([:ui :dialogs :ilda-export]) on
   the cue, :ilda/export-set edits its laser, format and beats,
   :ilda/export-save opens a Save chooser, :ilda/export-chosen renders and
   writes the file (the :ilda/write effect, off the event thread: the
   laser's frames as it is sent them, offline-render/ilda-export), and
   :ilda/exported says it is written, or why not."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.common.util :as u]
            [laser-show.events.helpers :as h]
            [laser-show.routing.rig :as rig]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.timeline.shows :as shows]))

(defn- handle-import
  [{:keys [state then]}]
  {:state state
   :fx/show-file-chooser {:title "Import an ILDA file"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "ILDA files (.ild)" :extensions ["*.ild" "*.ILD"]}]
                          :on-result {:event/type :ilda/chosen :then then}}})

(defn- handle-chosen
  [{:keys [state file-path then]}]
  (if (string? file-path)
    {:state state
     :ilda/read {:path file-path :on-result {:event/type :ilda/imported :then then}}}
    {:state state}))

(defn- handle-import-built-in
  [{:keys [state resource then]}]
  (if (some? (ilda/test-pattern resource))
    {:state state
     :ilda/read {:resource resource :on-result {:event/type :ilda/imported :then then}}}
    {:state state}))

(defn- skipped-text [file projector skipped-projectors]
  (str (:name file) " has frames for more than one projector: the clip plays projector "
       projector "'s, not " (str/join " or " (sort skipped-projectors)) "'s."))

(defn- handle-imported
  [{:keys [state then file error projector skipped-projectors]}]
  (if (string? error)
    (h/show-notice state error :error)
    (cond-> {:state state
             :dispatch (assoc then :item-id :ilda :params (ilda/clip-params file))}
      (seq skipped-projectors) (merge (h/show-notice state (skipped-text file projector skipped-projectors) :warning)))))

(def ^:private export-beats-range [0.25 4096.0])

(defn- export-lasers
  [state]
  (filterv #(rig/enabled? (get-in state [:projectors %]))
           (rig/effective-order (get-in state [:rig :order]) (:projectors state))))

(defn- exportable? [state pid]
  (boolean (some #{pid} (export-lasers state))))

(defn export-title
  "What the export of the cue at playback key k in state is called: a grid
   cell's name (its cell-label, \"A1\", when it has none), or a show's."
  [state k]
  (let [cue (shows/cue-at state k)]
    (if (shows/grid-cell? k)
      (u/cell-name (:name cue) (nth k 0) (nth k 1))
      (str (:name cue)))))

(def ^:private dialog-path [:ui :dialogs :ilda-export])

(defn- handle-export
  [{:keys [state] k :key}]
  (let [lasers (export-lasers state)
        chosen (get-in state (conj dialog-path :projector))]
    (cond
      (nil? (shows/cue-at state k)) {:state state}
      (empty? lasers) (h/show-notice state "No laser is on: turn one on to export what it is sent." :warning)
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
      (nil? (shows/cue-at state k)) (h/show-notice state "The cue to export is gone: nothing was written." :error)
      (not (exportable? state projector)) (h/show-notice state "The laser to export is off or gone: nothing was written." :error)
      :else (let [path (ild-path file-path)]
              (-> (h/show-notice (assoc-in state (conj dialog-path :open?) false)
                                 (str "Exporting " (ilda-files/file-name path) "…") :info)
                  (assoc :ilda/write {:path path
                                      :state state
                                      :export {:key k :projector projector :format fmt :beats beats
                                               :name (export-title state k)}
                                      :on-result {:event/type :ilda/exported}}))))))

(defn- handle-exported
  [{:keys [state path error]}]
  (if (string? error)
    (h/show-notice state error :error)
    (h/show-notice state (str "Exported " (ilda-files/file-name path) ".") :info)))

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
