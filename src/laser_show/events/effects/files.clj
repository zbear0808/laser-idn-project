(ns laser-show.events.effects.files
  "The effects that read and write files: shows, the rig, settings, recovery copies,
   add-ons, rekordbox, ILDA, MIDI and cue files, the browser's folders and exports.
   Four go on inside the turn, on the event thread, through the continue fn events.core
   gives them; the rest reply with dispatch from another thread."
  (:require [laser-show.common.util :as u]
            [laser-show.events.effects.async :as async]
            [laser-show.output.addons :as addons]
            [laser-show.output.exporter :as exporter]
            [laser-show.rekordbox.read :as rekordbox-read]
            [laser-show.services.audition :as audition]
            [laser-show.services.export :as export]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.core :as state]
            [laser-show.state.examples :as examples]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.state.midi-files :as midi-files]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.recovery-store :as recovery-store]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.state.settings-file :as settings-file])
  (:import [java.io File]))

(defn effect-save-project
  "The :project/save effect: persistent/write-project! on the event thread, then
   :project/mark-clean (with :then on-saved) or on-failed through (continue event dispatch)."
  [{:keys [file-path files on-saved on-failed]} dispatch continue]
  (let [{:keys [saved? reason]} (persistent/write-project! file-path files)]
    (if saved?
      (continue (cond-> {:event/type :project/mark-clean :file-path file-path}
                  on-saved (assoc :then on-saved))
                dispatch)
      (when on-failed
        (continue (assoc on-failed :file-path file-path :reason reason) dispatch)))))

(defn effect-load-project
  "The :project/load effect: persistent/open-project on the event thread, then
   on-loaded or on-failed through (continue event dispatch)."
  [{:keys [file-path on-loaded on-failed]} dispatch continue]
  (let [{:keys [files reason]} (persistent/open-project file-path)]
    (if files
      (continue (assoc on-loaded :file-path file-path :contents files) dispatch)
      (when on-failed
        (continue (assoc on-failed :file-path file-path :reason reason) dispatch)))))

(defn effect-load-example
  "The :example/load effect: examples/read-example on the event thread, then
   on-loaded or on-failed through (continue event dispatch)."
  [{:keys [example on-loaded on-failed]} dispatch continue]
  (if-let [contents (examples/read-example example)]
    (continue (assoc on-loaded :example example :contents contents) dispatch)
    (continue (assoc on-failed :example example) dispatch)))

(defn effect-remember-recent
  "The :recent/remember effect: file-path first in the recent shows at path."
  [{:keys [path file-path]} _dispatch]
  (recent-file/remember! path file-path))

(defn effect-settings-write
  "The :settings/write effect: doc to path on the event thread, then :settings/write-failed,
   or :settings/written after a failure, through (continue event dispatch)."
  [{:keys [path doc after-failure?]} dispatch continue]
  (if-let [error (:error (settings-file/write! path doc))]
    (continue {:event/type :settings/write-failed :path path :error error} dispatch)
    (when after-failure?
      (continue {:event/type :settings/written} dispatch))))

(defn effect-save-state-debug
  "The :debug/save-state effect: the state into dir, off the event thread; on-result gets :path or :error."
  [{:keys [dir on-result]} dispatch]
  (async/submit! dispatch {:task :debug/save-state
                           :on :pool
                           :work #(state/save-state-debug! dir)
                           :done #(assoc on-result :path %)
                           :failed #(assoc on-result :error (u/error-text %))
                           :level :warn
                           :message (str "Could not save the state to " dir)}))

(defn effect-read-recent
  "The :recent/read effect: on-result gets the recent shows at path as :shows."
  [{:keys [path on-result]} dispatch]
  (async/submit! dispatch {:task :recent/read
                           :on :pool
                           :work #(recent-file/shows path)
                           :done #(assoc on-result :shows %)
                           :failed nil
                           :level :warn
                           :message (str "Could not read the recent shows from " path)}))

(defn effect-rig-write
  "The :rig/write effect: doc queued for the rig writer (at once with now?), which dispatches
   :rig/written or :rig/write-failed."
  [{:keys [path doc seq then now?]} dispatch]
  (rig-store/submit! path doc
                     (fn [{:keys [at error]}]
                       (dispatch (if error
                                   {:event/type :rig/write-failed :path path :seq seq :error error}
                                   (cond-> {:event/type :rig/written :path path :seq seq :at at}
                                     then (assoc :then then)))))
                     (if now? 0 rig-store/write-delay-ms)))

(defn effect-recovery-write
  "The :recovery/write effect: files queued as the show's recovery copy."
  [{:keys [rig-path files source]} _dispatch]
  (recovery-store/submit! rig-path files source))

(defn effect-recovery-clear
  "The :recovery/clear effect: the recovery copy deleted on its writer's thread."
  [{:keys [rig-path]} _dispatch]
  (recovery-store/clear! rig-path))

(defn effect-recovery-set-aside
  "The :recovery/set-aside effect: the recovery copy kept under another name."
  [{:keys [rig-path now]} _dispatch]
  (recovery-store/set-aside! rig-path now))

(defn effect-rig-flush
  "The :rig/flush effect: waits off the event thread for the rig writer, then dispatches then."
  [{:keys [then]} dispatch]
  (async/submit! dispatch {:task :rig/flush
                           :on :pool
                           :work #(rig-store/flush! rig-store/flush-ms)
                           :done (constantly then)
                           :failed (constantly then)
                           :level :warn
                           :message "Could not wait for the rig file"}))

(defn effect-addons-install
  "The :addons/install effect: dispatches :addons/installed or :addons/install-failed."
  [{:keys [file-path dir]} dispatch]
  (async/submit! dispatch {:task :addons/install
                           :on :pool
                           :work #(addons/install! file-path dir)
                           :done (fn [{:keys [^File file replaced? descriptor]}]
                                   {:event/type :addons/installed
                                    :file (.getAbsolutePath file)
                                    :replaced? replaced?
                                    :descriptor descriptor})
                           :failed (fn [t]
                                     {:event/type :addons/install-failed
                                      :file-path file-path
                                      :error (u/error-text t)})
                           :level :warn
                           :message (str "Could not install add-on " file-path)}))

(defn- read-error-sentence
  [source ^Throwable t]
  (if (and (instance? clojure.lang.ExceptionInfo t) (seq (ex-message t)))
    (ex-message t)
    (str "Couldn't read " (:path source) ": " (u/error-text t) ".")))

(defn effect-rekordbox-read
  "The :rekordbox/read effect: on-result gets :library or :error, with request-id and playlist-id."
  [{:keys [source library playlist-id request-id on-result]} dispatch]
  (let [answer #(merge on-result {:request-id request-id :playlist-id playlist-id} %)]
    (async/submit! dispatch {:task :rekordbox/read
                             :on :pool
                             :work #(let [lib (or library (rekordbox-read/read-source source))]
                                      (cond-> lib
                                        (some? playlist-id) (rekordbox-read/with-analysis playlist-id)))
                             :done #(answer {:library %})
                             :failed #(answer {:error (read-error-sentence source %)})
                             :level :warn
                             :message (str "Couldn't read the rekordbox library at " (:path source))})))

(defn effect-ilda-read
  "The :ilda/read effect: on-result gets ilda-files/read-file's or read-resource's map."
  [{:keys [path resource on-result]} dispatch]
  (let [what (if (some? resource) resource path)]
    (async/submit! dispatch {:task :ilda/read
                             :on :pool
                             :work #(if (some? resource)
                                      (ilda-files/read-resource resource)
                                      (ilda-files/read-file path))
                             :done #(merge on-result %)
                             :failed #(merge on-result (ilda-files/read-failure (ilda-files/source-name {:path path :resource resource}) %))
                             :level :warn
                             :message (str "Couldn't read the ILDA file " what)})))

(defn effect-midi-file-read
  "The :midi-file/read effect: on-result gets midi-files/read-file's map or :error, and :file-name."
  [{:keys [path on-result]} dispatch]
  (let [answer #(merge on-result {:file-name (ilda-files/file-name path)} %)]
    (async/submit! dispatch {:task :midi-file/read
                             :on :pool
                             :work #(midi-files/read-file path)
                             :done answer
                             :failed #(answer {:error (read-error-sentence {:path path} %)})
                             :level :warn
                             :message (str "Couldn't read the MIDI file " path)})))

(defn effect-cell-file-read
  "The :cell-file/read effect: on-result gets cell-file/read-file's map."
  [{:keys [kind path on-result]} dispatch]
  (async/submit! dispatch {:task :cell-file/read
                           :on :pool
                           :work #(cell-file/read-file kind path)
                           :done #(merge on-result %)
                           :failed #(assoc on-result :error (str "Couldn't read " path ": " (u/error-text %) "."))
                           :level :warn
                           :message (str "Couldn't read the file " path)}))

(defn effect-cell-file-write
  "The :cell-file/write effect: on-result gets cell-file/write!'s map."
  [{:keys [kind folder cell on-result]} dispatch]
  (async/submit! dispatch {:task :cell-file/write
                           :on :pool
                           :work #(cell-file/write! kind folder cell)
                           :done #(merge on-result %)
                           :failed #(assoc on-result :error (str "Couldn't save in " folder ": " (u/error-text %) "."))
                           :level :warn
                           :message (str "Couldn't save a cell in " folder)}))

(defn effect-browser-list
  "The :browser/list effect: each request's on-result gets its folder's :entries or :error."
  [requests dispatch]
  (doseq [{:keys [path on-result]} requests]
    (async/submit! dispatch {:task :browser/list
                             :on :pool
                             :work #(if (examples/browser-path? path)
                                      (examples/list-folder path)
                                      (cell-file/list-folder path))
                             :done #(merge on-result %)
                             :failed #(assoc on-result :error (str "Couldn't list " path ": " (u/error-text %) "."))
                             :level :warn
                             :message (str "Couldn't list the folder " path)})))

(defn effect-browser-read-item
  "The :browser/read-item effect: on-result gets audition/read-item's map or :error."
  [{:keys [item on-result]} dispatch]
  (async/submit! dispatch {:task :browser/read-item
                           :on :pool
                           :work #(audition/read-item item)
                           :done #(merge on-result %)
                           :failed #(assoc on-result :error (str "Couldn't play " (:name item) ": " (u/error-text %) "."))
                           :level :warn
                           :message (str "Couldn't play " (:name item))}))

(defn effect-ilda-write
  "The :ilda/write effect: on-result gets :path, with :dark-reason, or :error."
  [{:keys [path state export on-result]} dispatch]
  (async/submit! dispatch {:task :ilda/write
                           :on :pool
                           :work #(let [why (volatile! nil)
                                        export! (partial offline-render/ilda-export! state export (offline-render/input-values state))]
                                    (ilda-files/write-file! path (fn [write!] (vreset! why (export! write!))))
                                    (cond-> {:path path} @why (assoc :dark-reason @why)))
                           :done #(merge on-result %)
                           :failed #(merge on-result (ilda-files/write-failure path %))
                           :level :warn
                           :message (str "Couldn't export the ILDA file " path)}))

(defn effect-export-write
  "The :export/write effect: on-result gets export/export!'s map or :error."
  [{:keys [path state exporter export on-result]} dispatch]
  (async/submit! dispatch {:task :export/write
                           :on :pool
                           :work #(if-let [found (exporter/lookup exporter)]
                                    (export/export! state found export (offline-render/input-values state) path)
                                    (throw (ex-info "The add-on that exports this is gone: nothing was written." {})))
                           :done #(merge on-result %)
                           :failed #(merge on-result (ilda-files/write-failure path %))
                           :level :warn
                           :message (str "Couldn't export to " path)}))
