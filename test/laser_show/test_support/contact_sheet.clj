(ns laser-show.test-support.contact-sheet
  "Contact sheets: frames over time as one PNG, a row per laser and a column
   per beat, drawn by services.rasterizer as the preview draws, no JavaFX
   needed. Evidence to look at, not a test. sheet! draws rows of frames;
   cue-sheet! sheets a cue as the show clock plays it."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.backend.multi-engine :as me]
            [laser-show.routing.rig :as rig]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.services.rasterizer :as rasterizer]
            [laser-show.state.core :as state]
            [laser-show.state.grid :as grid])
  (:import [java.awt Color Font Graphics2D RenderingHints]
           [java.awt.image BufferedImage]
           [java.io File]
           [javax.imageio ImageIO]))

(def ^:private header-height
  18)

(def ^:private gap
  1)

(def ^:private grid-color (Color. 64 64 64))

(def ^:private margin-color (Color. 24 24 24))

(def ^:private text-color (Color. 200 200 200))

(def ^:private line-height
  13)

(defn- text
  ^String [v]
  (cond
    (nil? v) ""
    (and (number? v) (== (double v) (Math/rint (double v)))) (str (long v))
    (number? v) (str (double v))
    :else (str v)))

(defn- label!
  [^Graphics2D g x y w h v]
  (let [s (text v)]
    (when (seq s)
      (let [box ^Graphics2D (.create g (int x) (int y) (int w) (int h))]
        (try
          (.setColor box text-color)
          (let [lines (str/split-lines s)
                fit? (<= (+ (* line-height (count lines)) (.getDescent (.getFontMetrics box))) (long h))]
            (doseq [[i ^String line] (map-indexed vector (if fit? lines [(str/join " · " lines)]))]
              (.drawString box line (int 4) (int (* line-height (inc (long i)))))))
          (finally
            (.dispose box)))))))

(def ^:private default-cell 80)

(defn sheet!
  "Draw rows [{:label \"Laser 1\" :frames [frame …]} …] to a PNG at path, a
   cell per frame drawn as the preview draws it; opts :columns, :corner, :cell
   (px, 80) and :label-width (px, 96). Returns path."
  ([path rows] (sheet! path rows {}))
  ([path rows {:keys [columns corner cell label-width] :or {cell default-cell label-width 96}}]
   (let [rows (mapv #(update % :frames vec) rows)
         columns (vec columns)
         cell (long cell)
         label-width (long label-width)
         n-cols (long (apply max (count columns) (map (comp count :frames) rows)))
         step (+ cell gap)
         width (+ label-width gap (* n-cols step))
         height (+ header-height gap (* (count rows) step))
         x-of (fn [c] (+ label-width gap (* (long c) step)))
         y-of (fn [r] (+ header-height gap (* (long r) step)))
         img (BufferedImage. (int width) (int height) BufferedImage/TYPE_INT_RGB)
         canvas (rasterizer/canvas cell cell)
         g (.createGraphics img)]
     (try
       (.setRenderingHint g RenderingHints/KEY_TEXT_ANTIALIASING RenderingHints/VALUE_TEXT_ANTIALIAS_ON)
       (.setColor g margin-color)
       (.fillRect g 0 0 width height)
       (.setColor g grid-color)
       (.fillRect g label-width header-height (- width label-width) (- height header-height))
       (.setFont g (Font. Font/SANS_SERIF Font/PLAIN 11))
       (label! g 0 0 label-width header-height corner)
       (dotimes [c n-cols]
         (label! g (x-of c) 0 cell header-height (get columns c)))
       (doseq [[r {:keys [label frames]}] (map-indexed vector rows)]
         (label! g 0 (y-of r) label-width cell label)
         (dotimes [c n-cols]
           (rasterizer/draw! canvas (get frames c))
           (.drawImage g ^BufferedImage (:image canvas) (int (x-of c)) (int (y-of r)) nil)))
       (finally
         (.dispose g)))
     (io/make-parents (io/file path))
     (ImageIO/write img "png" ^File (io/file path))
     path)))

(def ^:private default-beats
  (mapv #(* 0.25 %) (range 17)))

(def ^:private all-stages
  [:render :calibrated :sent])

(def ^:private default-stages
  [:render :sent])

(defn- stage-frame
  [tick pid stage]
  (case stage
    :render (some-> (:preview tick) deref (get-in [:projector-frames pid]) deref :frame)
    :calibrated (me/projector-frame
                 pid (update-in tick [:engine-inputs :projectors] #(cond-> % (contains? % pid) (update pid dissoc :safety))))
    :sent (me/projector-frame pid tick)))

(defn- cue-rows
  [state ticks beats stages]
  (let [at (mapv #(get ticks (double %)) beats)
        outputs (:outputs (:routing (val (first ticks))))]
    (into [{:label "Master" :frames (mapv #(some-> % :preview deref :points) at)}]
          (for [pid (rig/effective-order (get-in state [:rig :order]) (:projectors state))
                :when (contains? outputs pid)
                stage stages]
            {:label (str (rig/projector-name state pid) "\n" (name stage))
             :frames (mapv #(stage-frame % pid stage) at)}))))

(defn cue-sheet!
  "Sheet the cue at k (a slot [col row], or a play key: [:cue id], [:show id]
   or a show's id) at path:
   the master view, then each laser's :stages rows (:render :calibrated :sent),
   at opts' :beats; opts :state (else the app's). Sends nothing. Returns path."
  ([path k] (cue-sheet! path k {}))
  ([path k {:keys [beats cell stages] :or {beats default-beats cell default-cell stages default-stages} :as opts}]
   (when-not (and (sequential? stages) (every? (set all-stages) stages))
     (throw (ex-info "stages: any of :render, :calibrated and :sent" {:stages stages})))
   (let [state (or (:state opts)
                   (state/get-raw-state)
                   (throw (ex-info "No app state: pass :state, or run it where the app runs" {})))
         k (if (grid/slot? k)
             (or (grid/key-at state :cues k) (throw (ex-info (str "No cue at " (pr-str k)) {:slot k})))
             k)
         ticks (offline-render/cue-ticks state k beats (offline-render/input-values state))]
     (sheet! path (cue-rows state ticks beats stages) {:columns beats :corner "beat" :cell cell}))))
