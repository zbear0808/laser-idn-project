(ns laser-show.services.audition
  "What the file browser plays and draws of an item it lists: the item read as a cue
   (read-item), the cue's picture at a moment, away from the show clock and the lasers
   (picture), and small looping thumbnails of it (thumbnail), rendered once on one low-
   priority thread and kept."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.ilda :as ilda]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.worker :as worker]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.ilda-files :as ilda-files])
  (:import [java.io File]
           [java.nio.file Files]
           [java.util.concurrent LinkedBlockingQueue ThreadPoolExecutor TimeUnit]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const THUMBNAIL_FRAMES
  "How many pictures a thumbnail loops through."
  8)

(def ^:const THUMBNAIL_BEATS
  "How many beats a thumbnail's loop covers."
  4.0)

(def ^:const THUMBNAIL_POINTS
  "About how many points of a picture a thumbnail keeps (thin)."
  160)

(def ^:private ^:const thumbnail-bpm 120.0)

(def ^:private ^:const max-thumbnails 400)

(def playable-kinds
  "The kinds of file browser entries that have a thumbnail and play."
  #{:cue :example-cue :effect :example-effect :ilda :svg})

(defn item-key
  "What tells an entry of the file browser from every other, and from itself once its
   file has changed."
  [{:keys [kind path cell modified]}]
  [kind path cell modified])

(defn- preset
  [preset-id params effects]
  {:type :preset :id (random-uuid) :preset-id preset-id :params params :effects effects :enabled? true})

(defn- sample-cue
  [effect-items]
  {:items [{:type :group
            :id (random-uuid)
            :enabled? true
            :effects effect-items
            :items [(preset :square {:red 1.0 :green 0.25 :blue 0.1 :size 0.7 :num-points 32} [])
                    (preset :star {:red 0.1 :green 0.6 :blue 1.0 :outer-radius 0.5 :num-points 16} [])]}]})

(defn effects-cue
  "{:cue} of effects cell's effects on the sample picture (a red square round a blue
   star), or {:error text} when it holds only Reroutes, which move pictures between
   zones and change none."
  [{:keys [items]} item-name]
  (let [shown (effects/point-effects items)]
    (if (seq shown)
      {:cue (sample-cue (vec shown))}
      {:error (str item-name " only moves pictures between zones: there is nothing to preview.")})))

(defn- file-cue
  [{:keys [file error]}]
  (if error
    {:error error}
    {:cue {:items [(preset :ilda (ilda/clip-params file) [])]}}))

(defn read-item
  "The cue that playing a file browser entry plays, {:cue}, or {:error text}: a cue as it is,
   effects on the sample picture (effects-cue), an .ild or .svg as a clip. Reads files."
  [{:keys [kind path cue] item-name :name item-effects :effects}]
  (case kind
    :example-cue {:cue cue}
    :example-effect (effects-cue item-effects item-name)
    :cue (let [{:keys [cell error]} (cell-file/read-file :cue path)]
           (if error {:error error} {:cue cell}))
    :effect (let [{:keys [cell error]} (cell-file/read-file :effect path)]
              (if error {:error error} (effects-cue cell item-name)))
    (:ilda :svg) (file-cue (ilda-files/read-file path))
    {:error (str item-name " can't be played.")}))

(defn picture
  "Every zone's frame of cue at moment {:time-ms :effective-beats} at bpm, as one frame, []
   for none: without its Reroutes, the grid's effects or any laser's calibration. Reports nothing."
  [cue {:keys [time-ms effective-beats]} bpm]
  (let [ctx {:accumulated-beats effective-beats
             :accumulated-ms time-ms
             :phase-offset 0.0
             :effective-beats effective-beats
             :time-ms time-ms
             :bpm bpm
             :input-values {}}
        by-zone (output-errors/without-reports
                 (frame-service/generate-frames-by-zone (dissoc cue :reroutes) ctx {:global-ctx ctx :input-values {}}))]
    (or (frames/concatenate-frames (vec (vals by-zone))) [])))

(defn thin
  "f with about limit of its points: every nth, the last, and each beside a change between lit and
   dark, so a line neither joins across a gap nor loses an end. f itself within limit."
  [f ^long limit]
  (let [n (frame/n f)]
    (if (<= n limit)
      f
      (let [every (long (Math/ceil (/ (double n) (double limit))))
            a (frame/array f)
            out (frame/builder limit)]
        (dotimes [i n]
          (when (or (zero? (rem i every))
                    (= i (dec n))
                    (and (pos? i) (not= (frame/drawn-at? f i) (frame/drawn-at? f (dec i))))
                    (and (< i (dec n)) (not= (frame/drawn-at? f i) (frame/drawn-at? f (inc i)))))
            (let [at (* 5 i)]
              (.add out (aget a at) (aget a (+ at 1)) (aget a (+ at 2)) (aget a (+ at 3)) (aget a (+ at 4))))))
        (.build out)))))

(defn- lit-length
  ^double [f]
  (loop [i 1 total 0.0]
    (if (< i (frame/n f))
      (recur (inc i)
             (if (and (frame/drawn-at? f (dec i)) (frame/drawn-at? f i))
               (+ total (Math/hypot (- (frame/x f i) (frame/x f (dec i))) (- (frame/y f i) (frame/y f (dec i)))))
               total))
      total)))

(defn- as-thumbnail
  [pictures]
  (let [thinned (mapv #(thin % THUMBNAIL_POINTS) pictures)]
    {:frames thinned
     :still (apply max-key #(lit-length (nth thinned %)) (reverse (range (count thinned))))}))

(defn cue-thumbnail
  "A thumbnail of cue: {:frames, THUMBNAIL_FRAMES thinned pictures over THUMBNAIL_BEATS
   beats, :still, the index of the one with the longest lit line}."
  [cue]
  (as-thumbnail
   (mapv (fn [i]
           (let [beats (* (double i) (/ THUMBNAIL_BEATS (double THUMBNAIL_FRAMES)))]
             (picture cue {:effective-beats beats :time-ms (* beats (/ 60000.0 thumbnail-bpm))} thumbnail-bpm)))
         (range THUMBNAIL_FRAMES))))

(defn- ilda-thumbnail
  [path]
  (let [file (File. ^String path)]
    (if (> (.length file) (long ilda-files/max-bytes))
      :none
      (let [data (Files/readAllBytes (.toPath file))
            sections (:frames (ilda/index data))
            n (count sections)]
        (as-thumbnail (mapv #(ilda/decode-frame data (nth sections (quot (* (long %) n) THUMBNAIL_FRAMES)))
                            (range THUMBNAIL_FRAMES)))))))

(defn- render-thumbnail
  [{:keys [kind path] :as item}]
  (try
    (if (= :ilda kind)
      (ilda-thumbnail path)
      (if-let [cue (:cue (read-item item))]
        (cue-thumbnail cue)
        :none))
    (catch Exception e
      (log/debug e "No thumbnail of" path)
      :none)))

(defonce ^:private !thumbnails
  (atom {}))

(defonce ^:private executor
  (delay (ThreadPoolExecutor. 0 1 5 TimeUnit/SECONDS (LinkedBlockingQueue.)
                              (let [factory (worker/daemon-factory "browser-thumbnails")]
                                (reify java.util.concurrent.ThreadFactory
                                  (newThread [_ r]
                                    (doto (.newThread factory r)
                                      (.setPriority Thread/MIN_PRIORITY))))))))

(defn thumbnail
  "The thumbnail (cue-thumbnail) of a file browser entry of playable-kinds: :pending while it
   renders, which the first call starts, :none when it can't be. Past max-thumbnails all are
   dropped, and those asked for again render again. Any thread."
  [item]
  (let [k (item-key item)
        [before after] (swap-vals! !thumbnails (fn [m]
                                                 (cond
                                                   (contains? m k) m
                                                   (>= (count m) (long max-thumbnails)) {k :pending}
                                                   :else (assoc m k :pending))))]
    (when-not (contains? before k)
      (.execute ^ThreadPoolExecutor @executor
                #(let [made (render-thumbnail item)]
                   (swap! !thumbnails (fn [m] (cond-> m (contains? m k) (assoc k made)))))))
    (get after k)))
