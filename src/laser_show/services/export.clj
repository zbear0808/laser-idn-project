(ns laser-show.services.export
  "What an exporter (output.exporter) is given and where its bytes go: requests makes
   the maps its :export! gets, for a cue, a show (one per zone), the cue grid or an
   effects cell, and export! writes the file, or a show's folder of them. The pictures
   are the content before any laser's calibration, safety zone and fit, rendered away
   from the show clock as they are read. Nothing here changes the app."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as modulation]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.output.driver :as driver]
            [laser-show.output.exporter :as exporter]
            [laser-show.routing.rig :as rig]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows])
  (:import [clojure.lang IReduceInit]
           [java.io File]
           [java.nio.file AtomicMoveNotSupportedException CopyOption Files StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- page-keys
  [state]
  (filterv #(:has-content? (cue-chains/grid-content (shows/cue-at state %)))
           (grid/reading-order state :cues)))

(defn content?
  "Is there anything in state to export for kind at key: a cue, a show, an effects
   cell, or, for :page, any cue on the grid (key is not read)?"
  [state kind k]
  (case kind
    (:cue :show) (some? (shows/cue-at state k))
    :effects (boolean (seq (chains/flatten-chain (:items (grid/chain state k)))))
    :page (boolean (seq (page-keys state)))))

(defn title
  "What the content of kind at key in state is called: a cue's or an effects cell's
   name as its saved file has it, a show's, or the open project's for :page."
  [state kind k]
  (case kind
    :cue (cell-file/cue-name (shows/cue-at state k))
    :show (str (:name (shows/cue-at state k)))
    :effects (cell-file/effects-name (grid/chain state k))
    :page (if-let [file (get-in state [:project :current-file])]
            (str/replace (.getName (File. (str file))) #"(?i)\.zip$" "")
            "Cues")))

(defn- loop-periods
  [state cell]
  (let [ms-per-beat (/ 60000.0 (ex/bpm state))]
    (for [m (tree-seq coll? seq cell)
          :when (map? m)
          :let [period (cue-timing/finite (:period m))]
          :when period]
      (if (= :seconds (:time-unit m))
        (/ (* 1000.0 (double period)) ms-per-beat)
        (double period)))))

(defn default-beats
  "How many beats of the content of kind at key in state an export starts with: a
   show's length, an effects cell's longest period, and at least 4 for all but a show."
  ^double [state kind k]
  (case kind
    :show (let [len (shows/length-beats (shows/cue-at state k))]
            (if (pos? len) len 4.0))
    :effects (double (reduce max 4.0 (loop-periods state (grid/chain state k))))
    4.0))

(defn- given-frame
  [picture max-points]
  (let [frame (frame-rules/sanitize-frame picture max-points)]
    (if (frame/any-points? frame) frame offline-render/dark-frame)))

(defn- one-shot
  [reduce-frames]
  (let [read? (atom false)]
    (reify IReduceInit
      (reduce [_ f init]
        (when-not (compare-and-set! read? false true)
          (throw (IllegalStateException. "An export's frames can be read once.")))
        (reduce-frames f init)))))

(defn- frames
  [state k frame-at inputs pick max-points]
  (one-shot
   (fn [f init]
     (let [acc (volatile! init)]
       (output-errors/without-reports
        (offline-render/play! state k frame-at inputs
                              (fn [_ tick]
                                (let [result (f @acc (given-frame (pick @(:preview tick)) max-points))]
                                  (vreset! acc (unreduced result))
                                  result))))
       @acc))))

(defn- picture
  [state k {:keys [beats fps]} inputs pick max-points]
  (let [frame-at (offline-render/frame-beats state k beats fps)]
    {:fps fps
     :bpm (double (playback/cue-bpm (shows/cue-at state k) (ex/bpm state)))
     :beats beats
     :frame-count (count frame-at)
     :frames (frames state k frame-at inputs pick max-points)}))

(defn- lit-refs
  [state k {:keys [beats fps]} inputs]
  (let [refs (volatile! #{})]
    (output-errors/without-reports
     (offline-render/play! state k (offline-render/frame-beats state k beats fps) inputs
                           (fn [_ tick]
                             (doseq [[ref frame] (:ref-frames @(:preview tick))
                                     :when (and (not (contains? @refs ref)) (offline-render/lit? frame))]
                               (vswap! refs conj ref)))))
    (sort-by (juxt #(rig/ref-name state %) str) @refs)))

(defn- show-requests
  [state k opts inputs max-points]
  (for [ref (lit-refs state k opts inputs)]
    (assoc (picture state k opts inputs #(get-in % [:ref-frames ref]) max-points)
           :zone (rig/ref-name state ref))))

(defn- page-request
  [state opts inputs max-points]
  {:columns ex/grid-cols
   :cues (mapv (fn [k]
                 (let [[col row] (grid/slot-of state k)]
                   (assoc (picture state k opts inputs :points max-points)
                          :name (cell-file/cue-name (shows/cue-at state k))
                          :col col
                          :row row)))
               (page-keys state))})

(defn- scroll-of
  [{:keys [moves period] :as km}]
  (let [scroll (double (kf/setting km :scroll))]
    (if (kf/moves? km)
      ((if (= :forward moves) - +) scroll (/ 1.0 (double period)))
      scroll)))

(defn- by-point
  [{km :keyframe-modulator}]
  {:driver (:driver km)
   :repeats (kf/repeats km)
   :scroll (scroll-of km)
   :time-unit (:time-unit km)
   :edge-behavior (kf/setting km :edge-behavior)
   :keyframes (mapv #(select-keys % [:position :interpolation :params])
                    (sort-by :position (:keyframes km)))})

(defn- effect-request
  [timings {:keys [effect-id params keyframe-modulator] :as effect}]
  (let [keyframes? (boolean (:enabled? keyframe-modulator))
        varying (when-not keyframes?
                  (into [] (keep (fn [[k v]] (when (and (modulation/modulator-config? v) (modulation/config-requires-per-point? v)) k)))
                        params))]
    (cond-> {:effect-id effect-id
             :name (:name (effects/get-effect effect-id))
             :samples (mapv #(effects/resolve-effect-params effect %) timings)}
      (and keyframes? (modulation/keyframe-modulator-requires-per-point? effect)) (assoc :by-point (by-point effect))
      (seq varying) (assoc :by-point-params varying))))

(defn- effects-request
  [state k {:keys [beats fps]} inputs]
  (let [bpm (ex/bpm state)
        ms-per-beat (/ 60000.0 bpm)
        n (max 1 (Math/round (/ (* (double beats) ms-per-beat (double fps)) 1000.0)))
        timings (mapv (fn [i]
                        (let [beat (/ (* (double beats) (double i)) (double n))]
                          {:bpm bpm :input-values inputs :accumulated-beats beat :effective-beats beat
                           :accumulated-ms (* beat ms-per-beat) :time-ms (* beat ms-per-beat) :phase-offset 0.0}))
                      (range n))
        items (filterv #(and (chains/item-enabled? %) (effects/get-effect (:effect-id %)))
                       (chains/flatten-chain (:items (grid/chain state k))))]
    {:fps fps :bpm bpm :beats beats :frame-count n
     :effects (mapv #(effect-request timings %) items)}))

(defn requests
  "What exporter's :export! gets for opts {:kind :key :beats :fps :config} with the input
   values inputs, one map (a show: one per zone it ever lights): :kind, :name, :config
   and what its kind has. Frames are rendered as they are read, once."
  [state {:keys [max-points]} {:keys [kind config] k :key :as opts} inputs]
  (let [most (or max-points exporter/most-points)
        named #(assoc % :kind kind :name (title state kind k) :config config)]
    (map named
         (case kind
           :cue [(picture state k opts inputs :points most)]
           :show (show-requests state k opts inputs most)
           :page [(page-request state opts inputs most)]
           :effects [(effects-request state k opts inputs)]))))

(defn- write-one!
  [{:keys [name export!] :as exporter} request path]
  (let [wrote? (volatile! false)
        answer (volatile! nil)]
    (ilda-files/write-file! path
                            (fn [write!]
                              (vreset! answer
                                       (driver/with-loader exporter
                                         #(export! request
                                                   (fn [^bytes piece]
                                                     (when (pos? (alength piece))
                                                       (vreset! wrote? true)
                                                       (write! piece))))))
                              (when-not @wrote?
                                (throw (ex-info (str name " wrote nothing.") {})))))
    (let [warning (when (map? @answer) (:warning @answer))]
      (when (and (string? warning) (not (str/blank? warning))) warning))))

(defn- delete-tree!
  [^File file]
  (run! delete-tree! (.listFiles file))
  (Files/deleteIfExists (.toPath file)))

(defn- move-folder!
  [^File from ^File to]
  (try
    (Files/move (.toPath from) (.toPath to) (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE]))
    (catch AtomicMoveNotSupportedException _
      (Files/move (.toPath from) (.toPath to) (make-array CopyOption 0)))))

(defn- write-folder!
  [{:keys [extension] :as exporter} requests show-name folder]
  (let [dir (io/file folder)
        stem (cell-file/file-stem show-name)
        temp (.toFile (Files/createTempDirectory (.toPath dir) ".export" (make-array FileAttribute 0)))]
    (try
      (let [{:keys [taken warnings]}
            (reduce (fn [{:keys [taken warnings]} {:keys [zone] :as request}]
                      (let [file-name (cell-file/unique-name taken (cell-file/file-stem (str show-name " - " zone))
                                                             (str "." extension))
                            warning (write-one! exporter request (str (io/file temp file-name)))]
                        {:taken (conj taken file-name)
                         :warnings (cond-> warnings warning (conj warning))}))
                    {:taken #{} :warnings []}
                    requests)
            _ (when (empty? taken)
                (throw (ex-info (str show-name " lights no zone: nothing was written.") {})))
            to (io/file dir (cell-file/unique-name (.list dir) stem ""))]
        (move-folder! temp to)
        (cond-> {:path (str to) :files (count taken)}
          (seq warnings) (assoc :warning (str/join " " (distinct warnings)))))
      (finally
        (when (.exists temp) (delete-tree! temp))))))

(defn export!
  "Write what exporter makes of opts' content (requests) at path: a file, or for a show a
   new folder in the folder path, a file per zone. {:path, :files for a show, :warning
   what the exporter left out}. Throws, with nothing written, when any of it fails."
  [state exporter {:keys [kind] k :key :as opts} inputs path]
  (let [made (requests state exporter opts inputs)]
    (if (= :show kind)
      (write-folder! exporter made (title state kind k) path)
      (let [warning (write-one! exporter (first made) path)]
        (cond-> {:path path}
          warning (assoc :warning warning))))))
