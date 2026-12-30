(ns laser-show.services.audition
  "What the file and timeline browsers play and draw of an item they list: the item read
   as a cue (read-item), the cue's picture at a moment, away from the show clock and the lasers
   (picture), and small looping thumbnails of it (thumbnail), rendered once on one low-
   priority thread and kept."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.ilda :as ilda]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.ilda-files :as ilda-files])
  (:import [java.io File]
           [java.nio.file Files]
           [java.util.concurrent CompletableFuture LinkedBlockingQueue ThreadPoolExecutor TimeUnit]))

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

(def ^:private ^:const max-rest-ns 50000000)

(def playable-kinds
  "The kinds of file browser entries that have a thumbnail and play."
  #{:cue :example-cue :effect :example-effect :ilda :svg})

(defn item-key
  "What tells an item of a browser from every other, and a file from itself once it has
   changed."
  [{:keys [kind path cell modified id sha]}]
  [kind path cell modified id sha])

(defn library-item
  "The item the timeline browser's entry {:kind :id :name :key :params :cue}
   (subs.timeline/browser-items) plays: a preset, an effect or a grid cue."
  [{:keys [kind id name params cue] sha :key}]
  (case kind
    :preset {:kind :library-preset :id id :sha sha :name name :params params}
    :effect {:kind :library-effect :id id :name name}
    :grid {:kind :grid-cue :id id :name name :cue cue}))

(defn- wave
  [type from to]
  {:type type :min from :max to :period THUMBNAIL_BEATS :phase 0.0})

(def effect-demos
  "{effect-id params}: what shows an effect that changes nothing, or little, at its defaults,
   over them. Only previews use it: an effect added starts at its defaults."
  {:scale {:x-scale (wave :triangle 0.4 1.3) :uniform? true}
   :translate {:x (wave :triangle -0.4 0.4)}
   :rotation {:angle (wave :sawtooth 0.0 360.0)}
   :corner-pin {:tl-x -0.4 :tr-x 0.4}
   :warp {:x-2-2 0.8 :y-2-2 0.8}
   :reveal {:end (wave :triangle 0.1 1.0)}
   :clip {:x-max (wave :triangle -0.5 0.8)}
   :hue-shift {:degrees (wave :sawtooth -180.0 180.0)}
   :oklab-hue-shift {:degrees (wave :sawtooth -180.0 180.0)}
   :set-hue {:hue (wave :sawtooth 0.0 360.0)}
   :set-color {:red 1.0 :green 0.8 :blue 0.0}
   :saturation {:amount (wave :triangle 0.0 1.0)}
   :color-filter {:r-mult (wave :triangle 0.0 1.0)}
   :intensity {:amount (wave :triangle 0.1 1.0)}
   :threshold {:threshold 0.9}})

(defn- preset
  [preset-id params effects]
  {:type :preset :id (random-uuid) :preset-id preset-id :params params :effects effects :enabled? true})

(defn- sample-cue
  [effect-items]
  {:items [{:type :group
            :id (random-uuid)
            :enabled? true
            :effects effect-items
            :items [(preset :square {:red 1.0 :green 0.25 :blue 0.1 :size 1.0 :num-points 32} [])
                    (preset :star {:red 0.1 :green 0.5 :blue 0.8 :outer-radius 0.38 :inner-radius 0.19 :num-points 16} [])]}]})

(defn effects-cue
  "{:cue} of effects cell's effects on the sample picture (a red square round a blue
   star), or {:error text} when it holds only Reroutes, which move pictures between
   zones and change none."
  [{:keys [items]} item-name]
  (let [shown (effects/point-effects items)]
    (if (seq shown)
      {:cue (sample-cue (vec shown))}
      {:error (str item-name " only moves pictures between zones: there is nothing to preview.")})))

(defn- library-effect-cue
  [id item-name]
  (effects-cue {:items [{:type :effect :id (random-uuid) :effect-id id :enabled? true
                         :params (merge (effects/get-default-params id) (get effect-demos id))}]}
               item-name))

(defn- file-cue
  [{:keys [file error]}]
  (if error
    {:error error}
    {:cue {:items [(preset :ilda (ilda/clip-params file) [])]}}))

(defn read-item
  "The cue that playing a browser's item plays, {:cue}, or {:error text}: a cue as it is,
   effects on the sample picture (effects-cue), a preset, .ild or .svg as a clip. Reads files."
  [{:keys [kind path cue id params] item-name :name item-effects :effects}]
  (case kind
    (:example-cue :grid-cue) {:cue cue}
    :library-preset {:cue {:items [(preset id (if (map? params) params {}) [])]}}
    :library-effect (library-effect-cue id item-name)
    (:example-effect :grid-effects) (effects-cue item-effects item-name)
    :cue (let [{:keys [cell error]} (cell-file/read-file :cue path)]
           (if error {:error error} {:cue cell}))
    :effect (let [{:keys [cell error]} (cell-file/read-file :effect path)]
              (if error {:error error} (effects-cue cell item-name)))
    (:ilda :svg) (file-cue (ilda-files/read-file path))
    {:error (str item-name " can't be played.")}))

(defn- picture-with
  [cue {:keys [time-ms effective-beats]} bpm memos]
  (let [ctx {:accumulated-beats effective-beats
             :accumulated-ms time-ms
             :phase-offset 0.0
             :effective-beats effective-beats
             :time-ms time-ms
             :bpm bpm
             :input-values {}}
        by-zone (output-errors/without-reports
                 (frame-service/generate-frames-by-zone (dissoc cue :reroutes) ctx (assoc memos :global-ctx ctx :input-values {})))]
    (or (frames/concatenate-frames (vec (vals by-zone))) [])))

(defn picture
  "Every zone's frame of cue at moment {:time-ms :effective-beats} at bpm, as one frame, []
   for none: without its Reroutes, the grid's effects or any laser's calibration. Reports nothing."
  [cue moment bpm]
  (picture-with cue moment bpm {}))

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
  (let [thinned (mapv #(thin % THUMBNAIL_POINTS) pictures)
        still (apply max-key #(lit-length (nth thinned %)) (reverse (range (count thinned))))]
    {:frames thinned
     :still still
     :lit? (pos? (lit-length (nth thinned still)))}))

(defn cue-thumbnail
  "A thumbnail of cue: {:frames, THUMBNAIL_FRAMES thinned pictures over THUMBNAIL_BEATS
   beats, :still, the index of the one with the longest lit line, :lit?, whether that one
   has a line}. What stands still is drawn once for all the pictures."
  [cue]
  (loop [i 0 presets nil chains nil pictures []]
    (if (= i THUMBNAIL_FRAMES)
      (as-thumbnail pictures)
      (let [beats (* (double i) (/ THUMBNAIL_BEATS (double THUMBNAIL_FRAMES)))
            preset-memo (frame-service/preset-memo presets)
            chain-memo (frame-service/chain-memo chains)
            shown (picture-with cue {:effective-beats beats :time-ms (* beats (/ 60000.0 thumbnail-bpm))} thumbnail-bpm
                                {:preset-memo preset-memo :chain-memo chain-memo})]
        (recur (inc i) (frame-service/preset-frames preset-memo) (frame-service/chain-frames chain-memo) (conj pictures shown))))))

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

(defn- thumbnail-key
  [{:keys [cue params] item-effects :effects :as item}]
  [(item-key item) cue params item-effects])

(defn cached-thumbnail
  "The thumbnail of item if it is made, :none when it can't be, nil before. Starts nothing.
   Any thread."
  [item]
  (let [made (get @!thumbnails (thumbnail-key item))]
    (when (not= :pending made) made)))

(defn- with-room
  [thumbnails]
  (if (>= (count thumbnails) (long max-thumbnails)) {} thumbnails))

(defn- rest-after!
  [^long started-ns]
  (let [now (timing/nanotime)]
    (timing/park-until (+ now (min max-rest-ns (* 4 (- now started-ns)))) (constantly true))))

(defn- make!
  [item deliver!]
  (if-some [made (cached-thumbnail item)]
    (deliver! made)
    (let [started (timing/nanotime)
          k (thumbnail-key item)
          made (render-thumbnail item)]
      (swap! !thumbnails #(assoc (if (contains? % k) % (with-room %)) k made))
      (deliver! made)
      (rest-after! started))))

(defn make-thumbnail!
  "Calls (deliver! thumbnail) with item's, made or :none, once, from the thumbnails' thread,
   at least delay-ms from now, unless (wanted?) is false by then. That thread rests after
   each it renders, so many at once take a small part of one core."
  [item delay-ms wanted? deliver!]
  (.execute (CompletableFuture/delayedExecutor (long delay-ms) TimeUnit/MILLISECONDS ^ThreadPoolExecutor @executor)
            #(when (wanted?) (make! item deliver!))))

(defn thumbnail
  "The thumbnail (cue-thumbnail) of a browser's item, as it is now: :pending while it
   renders, which the first call starts, :none when it can't be. Past max-thumbnails all are
   dropped, and those asked for again render again. Any thread."
  [item]
  (let [k (thumbnail-key item)
        [before after] (swap-vals! !thumbnails #(if (contains? % k) % (assoc (with-room %) k :pending)))]
    (when-not (contains? before k)
      (.execute ^ThreadPoolExecutor @executor #(make! item identity)))
    (get after k)))
