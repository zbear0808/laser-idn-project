(ns laser-show.views.components.drag-drop-cell
  "Drag and drop for grid and effects cells: make-drag-* handlers, rebuilt each render.
   The payload travels under an app-private DataFormat per drag type, so nothing dragged
   in from another app is read. Where a platform hides the content until the drop,
   read-payload reads the drag its scene started (FX thread only), kept until the
   source's drag-done."
  (:require [clojure.edn :as edn]
            [clojure.tools.logging :as log]
            [laser-show.events.core :as events])
  (:import [javafx.beans.value ChangeListener]
           [javafx.scene Node Scene]
           [javafx.scene.input Clipboard TransferMode ClipboardContent DataFormat Dragboard MouseEvent DragEvent]
           [javafx.stage Window]))

(def ^:private payload-marker :laser-show/drag)

(defn encode-drag-payload
  "Serialize a drag payload map as an EDN string tagged with its drag type."
  [drag-type payload]
  (pr-str (assoc payload payload-marker drag-type)))

(defn parse-drag-payload
  "Parse a payload produced by `encode-drag-payload`. Returns the map when `s`
   is a well-formed payload of `drag-type` that passes `valid?`, otherwise
   nil. Never throws and never evaluates reader forms."
  [s drag-type valid?]
  (when (and (string? s) (< (count s) 1024))
    (let [data (try (edn/read-string s) (catch Exception _ nil))]
      (when (and (map? data)
                 (= drag-type (get data payload-marker))
                 (try (boolean (valid? data)) (catch Exception _ false)))
        data))))

(defn cell-coords?
  "Is p a cell drag's payload: {:col :row}, both naturals?"
  [{:keys [col row]}]
  (and (nat-int? col) (nat-int? row)))

(def file-drag-type
  "The drag type of a file a cue cell takes, dragged out of the file browser: {:path :kind},
   :kind :cue, :ilda or :svg, or an example's cue, {:path its example's folder :kind
   :example-cue :example-cell [col row]}."
  :browser-file)

(def effect-file-drag-type
  "The drag type of a file an effects cell takes, dragged out of the file browser: {:path
   :kind :effect}, or an example's, {:path its folder :kind :example-effect :example-cell [col row]}."
  :browser-effect-file)

(defn- browser-payload?
  [files example p]
  (and (string? (:path p))
       (cond
         (contains? files (:kind p)) true
         (= example (:kind p)) (let [[col row :as cell] (:example-cell p)]
                                 (and (vector? cell) (= 2 (count cell)) (nat-int? col) (nat-int? row)))
         :else false)))

(defn file-payload?
  "Is p a file drag's payload a cue cell takes (file-drag-type)?"
  [p]
  (browser-payload? #{:cue :ilda :svg} :example-cue p))

(defn effect-file-payload?
  "Is p a file drag's payload an effects cell takes (effect-file-drag-type)?"
  [p]
  (browser-payload? #{:effect} :example-effect p))

(defonce ^:private !formats (atom {}))

(defn- data-format
  ^DataFormat [drag-type]
  (or (get @!formats drag-type)
      (let [mime (str "application/x-laser-show-drag+" (subs (str drag-type) 1))
            fmt (or (DataFormat/lookupMimeType mime) (DataFormat. (into-array String [mime])))]
        (swap! !formats assoc drag-type fmt)
        fmt)))

(defn- content-of
  ^ClipboardContent [drag-type encoded]
  (doto (ClipboardContent.)
    (.put (data-format drag-type) encoded)))

(defn drag-content
  "ClipboardContent carrying `payload` under the drag type's private format."
  ^ClipboardContent [drag-type payload]
  (content-of drag-type (encode-drag-payload drag-type payload)))

(defn- active-drag
  [^Scene scene]
  (when scene
    (.get (.getProperties scene) ::active-drag)))

(defn- retire-drag!
  [^Scene scene entry]
  (when entry
    (let [props (.getProperties scene)]
      (when (identical? entry (.get props ::active-drag))
        (.remove props ::active-drag)))
    ((:detach! entry))))

(defn- publish-drag!
  [^Node source ^Scene scene drag-type encoded]
  (let [^Window window (.getWindow scene)
        !entry (volatile! nil)
        retire! #(retire-drag! scene @!entry)
        left-scene (reify ChangeListener
                     (changed [_ _ _ now] (when-not (identical? now scene) (retire!))))
        left-window (reify ChangeListener
                      (changed [_ _ _ _] (retire!)))
        hidden (reify ChangeListener
                 (changed [_ _ _ showing?] (when-not showing? (retire!))))
        detached? (volatile! false)
        detach! (fn []
                  (when-not @detached?
                    (vreset! detached? true)
                    (.removeListener (.sceneProperty source) ^ChangeListener left-scene)
                    (.removeListener (.windowProperty scene) ^ChangeListener left-window)
                    (when window
                      (.removeListener (.showingProperty window) ^ChangeListener hidden))))
        entry {:source source :drag-type drag-type :encoded encoded :detach! detach!}]
    (vreset! !entry entry)
    (try
      (.addListener (.sceneProperty source) ^ChangeListener left-scene)
      (.addListener (.windowProperty scene) ^ChangeListener left-window)
      (when window
        (.addListener (.showingProperty window) ^ChangeListener hidden))
      (.put (.getProperties scene) ::active-drag entry)
      (catch Exception e
        (retire-drag! scene entry)
        (throw e)))))

(defn- open-dragboard!
  ^Dragboard [^Node source modes]
  (.startDragAndDrop source (into-array TransferMode modes)))

(defn start-drag!
  "Starts a drag from source offering modes, with payload; the Dragboard, or nil when
   the platform refuses. It becomes the scene's active drag (any earlier one ends); end
   it with end-drag! on drag-done."
  ^Dragboard [^Node source drag-type payload modes]
  (when-let [scene (.getScene source)]
    (retire-drag! scene (active-drag scene))
    (let [encoded (encode-drag-payload drag-type payload)
          db (try
               (let [db (open-dragboard! source modes)]
                 (when (.setContent db (content-of drag-type encoded))
                   db))
               (catch Exception e
                 (log/warn e "Could not start a drag of" drag-type)
                 nil))]
      (when db
        (publish-drag! source scene drag-type encoded)
        db))))

(defn end-drag!
  "The drag `source` started is over, however it ended (dropped, refused,
   released elsewhere, cancelled): call it from the source's drag-done
   handler. Ends only a drag of that node."
  [^Node source]
  (when-let [scene (some-> source .getScene)]
    (let [entry (active-drag scene)]
      (when (identical? source (:source entry))
        (retire-drag! scene entry)))))

(defn has-payload?
  "Does the dragboard carry a drag of this type? (Content not parsed.)"
  [^Clipboard db drag-type]
  (boolean (and db (.hasContent db (data-format drag-type)))))

(defn- origin-drag
  [origin drag-type]
  (when (instance? Node origin)
    (let [scene (.getScene ^Node origin)
          ^Window window (some-> scene .getWindow)
          entry (active-drag scene)]
      (when (and window
                 (.isShowing window)
                 (identical? origin (:source entry))
                 (= drag-type (:drag-type entry)))
        entry))))

(defn payload-of
  "The payload of drag-type a board holds, when valid?, else nil; hidden content (nil)
   reads the scene's active drag started by the event's source."
  [content origin-entry drag-type valid?]
  (cond
    (string? content) (parse-drag-payload content drag-type valid?)
    (some? content) nil
    :else (some-> origin-entry :encoded (parse-drag-payload drag-type valid?))))

(defn read-payload
  "The payload of `drag-type` the drag event `e` carries when it passes
   `valid?`, else nil (payload-of); read it while handling the event."
  [^DragEvent e drag-type valid?]
  (let [db (.getDragboard e)]
    (when (has-payload? db drag-type)
      (let [content (.getContent db (data-format drag-type))]
        (payload-of content (origin-drag (.getGestureSource e) drag-type) drag-type valid?)))))

(defn make-drag-detected-handler
  "A drag-detected handler for a cell of drag-type at col, row, which starts a drag when
   has-content?."
  [{:keys [drag-type col row has-content?]}]
  (fn [^MouseEvent e]
    (when has-content?
      (start-drag! (.getSource e) drag-type {:col col :row row} [TransferMode/MOVE])
      (.consume e))))

(defn- drag-done [^DragEvent e]
  (end-drag! (.getSource e))
  (.consume e))

(def ^:private drag-done-sending
  (memoize
   (fn [drag-type on-end]
     (fn [^DragEvent e]
       (when-let [{:keys [col row]} (some-> (origin-drag (.getSource e) drag-type) :encoded
                                            (parse-drag-payload drag-type cell-coords?))]
         (events/dispatch! (assoc on-end :col col :row row)))
       (drag-done e)))))

(defn make-drag-done-handler
  "The drag-done handler of the node a drag starts from: it ends that node's drag
   however it ended; given a cell's drag-type and on-end, it first dispatches
   on-end with the dragged cell's :col and :row, its drag's payload. The same fn
   each time for the same arguments."
  ([] drag-done)
  ([drag-type on-end] (drag-done-sending drag-type on-end)))

(defn make-drag-over-handler
  "A drag-over handler that accepts only drags of drag-type."
  [{:keys [drag-type]}]
  (fn [^DragEvent e]
    (when (has-payload? (.getDragboard e) drag-type)
      (.acceptTransferModes e (into-array TransferMode [TransferMode/MOVE])))
    (.consume e)))

(defn make-drag-dropped-handler
  "A drag-dropped handler for the cell at col, row: dispatches on-drop with :from-col
   :from-row :to-col :to-row for a drag of drag-type."
  [{:keys [drag-type col row on-drop]}]
  (fn [^DragEvent e]
    (when-let [data (read-payload e drag-type cell-coords?)]
      (events/dispatch! (assoc on-drop
                               :from-col (:col data)
                               :from-row (:row data)
                               :to-col col
                               :to-row row))
      (.setDropCompleted e true))
    (when-not (.isDropCompleted e)
      (.setDropCompleted e false))
    (.consume e)))
