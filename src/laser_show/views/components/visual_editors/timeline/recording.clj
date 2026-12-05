(ns laser-show.views.components.visual-editors.timeline.recording
  "The timeline editor's Record controls and the overlay of a pass as it
   records (performance recording PR-R, 02-record.md §4 Views):
   record-controls, the ● button (timeline-record), Capture
   (timeline-record-capture, R2) and Record ▸ (timeline-record-menu:
   count-in, Overdub, Punch, Add performance tracks, Learn and Clear the
   Record and Capture controls); recording-overlay, a canvas over the
   lanes that draws the session's passes from the show clock's newest tick
   (show-time's snapshot :recording), each until app state has written it:
   in replace mode the quieted rows shaded, a red band over the open
   pass's rows to the playhead, and every item the pass will write drawn
   as the lanes will draw it once written, on the same rows, the open ones
   growing to the playhead (recording/draw-passes, pass-view-spans). The ●
   is red while a session records and orange while the tick's session
   counts in, lit on each beat's first half."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.show-time :as show-time]
            [laser-show.css.canvas :as cc]
            [laser-show.subs :as subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.paint Color]
           [javafx.scene.text TextAlignment]))

(defn- record-tooltip [status armed show-id]
  (cond
    (= :stopping (:state status)) "Finishing the last take"
    (and status (not= show-id (:show-id status))) (str "Recording '" (:name status) "': Record stops it (F9)")
    status "Stop recording (F9)"
    (empty? armed) "Arm a track to record (Record ▸ Add performance tracks)"
    :else "Record the armed tracks (F9)"))

(defn- capture-tooltip [status armed]
  (cond
    status "Capture keeps what you played without Record: stop recording first"
    (empty? armed) "Arm a track to capture into (Record ▸ Add performance tracks)"
    :else "Capture: keep what you just played on the armed tracks"))

(def ^:private count-in-class (PseudoClass/getPseudoClass "count-in"))

(defn counting-in?
  "Does the recording session session-id count in, by the show clock's
   tick (snapshot): while its :recording names the session, while that
   says :count-in; before a tick names it (Record was just pressed, or no
   clock runs), while the session waits for its count-in's beat
   count-in-at (subs/recording-status's). App state alone can't say: the
   session keeps that beat after its count-in. The ● and the Perform tab's
   ● REC both read it."
  [snapshot session-id count-in-at]
  (let [rec (:recording snapshot)]
    (if (and (some? session-id) (= session-id (:session rec)))
      (= :count-in (:state rec))
      (some? count-in-at))))

(defn- redraw-record!
  "The ● from the show clock's tick: :count-in while the session counts in
   (counting-in?), blinking with the tick's global beats, dark on each
   beat's second half; steady with no fresh tick."
  [^Node node snapshot {:keys [session-id count-in-at]}]
  (let [rec (:recording snapshot)
        count-in? (counting-in? snapshot session-id count-in-at)
        beats (when (and count-in? (= session-id (:session rec)) (clock-view/fresh-tick snapshot))
                (:global-beats rec))]
    (.pseudoClassStateChanged node count-in-class count-in?)
    (clock-view/blink! node (and (number? beats) (>= (- (double beats) (Math/floor (double beats))) 0.5)))))

(defn record-controls
  "The ● Record button and the Record ▸ menu for show show-id."
  [{:keys [fx/context show-id]}]
  (let [status (fx/sub-ctx context subs/recording-status)
        armed (fx/sub-ctx context subs/armed-tracks show-id)
        {:keys [count-in overdub? punch?]} (fx/sub-ctx context subs/recording-settings)
        bound? (fx/sub-ctx context subs/record-bound?)
        capture-bound? (fx/sub-ctx context subs/capture-bound?)
        document-id (fx/sub-val context get-in [:project :document-id])
        recording-here? (= show-id (:show-id status))]
    {:fx/type :h-box
     :alignment :center-left
     :spacing 2
     :children
     [{:fx/type clock-view/ext-clock-redraw
       :redraw! #'redraw-record!
       :desc {:fx/type :button
              :id "timeline-record"
              :style-class (cond-> ["button" "tl-icon-button" "tl-record"]
                             (= :recording (:state status)) (conj "tl-record-on"))
              :focus-traversable false
              :text "●"
              :disable (or (= :stopping (:state status)) (and (nil? status) (empty? armed)))
              :tooltip {:fx/type :tooltip :text (record-tooltip status armed show-id)}
              :user-data (select-keys status [:session-id :count-in-at])
              :on-action {:event/type :recording/toggle :show-id show-id}}}
      {:fx/type :button
       :id "timeline-record-capture"
       :style-class ["button" "tl-icon-button"]
       :focus-traversable false
       :graphic {:fx/type fa/icon :name :history :size 11}
       :disable (or (some? status) (empty? armed))
       :tooltip {:fx/type :tooltip :text (capture-tooltip status armed)}
       :on-action {:event/type :recording/capture :show-id show-id}}
      {:fx/type :menu-button
       :id "timeline-record-menu"
       :style-class ["menu-button" "tl-icon-button"]
       :focus-traversable false
       :graphic {:fx/type fa/icon :name :sliders :size 11}
       :tooltip {:fx/type :tooltip :text "Record options"}
       :items (into (mapv (fn [n]
                            {:fx/type :check-menu-item
                             :id (str "timeline-record-count-in-" n)
                             :text (case (long n) 0 "No count-in" 1 "Count in 1 bar" (str "Count in " n " bars"))
                             :selected (= n count-in)
                             :on-action {:event/type :recording/set-option :key :count-in :value n}})
                          recording/count-in-choices)
                    [{:fx/type :separator-menu-item}
                     {:fx/type :check-menu-item
                      :id "timeline-record-overdub"
                      :text "Overdub (keep what the tracks have)"
                      :selected (boolean overdub?)
                      :on-action {:event/type :recording/set-option :key :overdub? :value (not overdub?)}}
                     {:fx/type :check-menu-item
                      :id "timeline-record-punch"
                      :text "Punch in and out at the loop"
                      :selected (boolean punch?)
                      :on-action {:event/type :recording/set-option :key :punch? :value (not punch?)}}
                     {:fx/type :separator-menu-item}
                     {:fx/type :menu-item
                      :id "timeline-record-add-tracks"
                      :text "Add performance tracks"
                      :disable recording-here?
                      :on-action {:event/type :recording/add-performance-tracks :show-id show-id}}
                     {:fx/type :separator-menu-item}
                     {:fx/type :menu-item
                      :id "timeline-record-learn"
                      :text "Learn Record control…"
                      :on-action {:event/type :input/start-learn :target-action {:type :record} :document-id document-id}}
                     {:fx/type :menu-item
                      :id "timeline-record-clear"
                      :text "Clear Record control"
                      :disable (not bound?)
                      :on-action {:event/type :recording/clear-control}}
                     {:fx/type :menu-item
                      :id "timeline-record-capture-learn"
                      :text "Learn Capture control…"
                      :on-action {:event/type :input/start-learn :target-action {:type :capture} :document-id document-id}}
                     {:fx/type :menu-item
                      :id "timeline-record-capture-clear"
                      :text "Clear Capture control"
                      :disable (not capture-bound?)
                      :on-action {:event/type :recording/clear-control :action :capture}}])}]}))


;; The overlay

(defn- track-color ^Color [hex]
  (if hex (cc/color hex) cc/tl-text-muted))

(defn- row-targets
  "Where the overlay draws each role's spans: for a routed track's row
   {:row :roles :dimmed? :paint}, its paints those the lanes give its main
   lane's items (dimmed when it is muted or a take of it auditioned), and
   for each folder row above a routed track {:row :bars {role [Color …]}},
   its summary bars in each such track's colour (a collapsed folder's
   tracks show only there)."
  [rows routes tracks audition]
  (let [track-roles (reduce-kv (fn [m role ids] (reduce #(update %1 %2 (fnil conj #{}) role) m ids)) {} routes)
        colors (layout/track-colors tracks)
        auditioned (takes/audible (model/takes-by-track tracks) audition)
        paint (fn [hex dimmed?]
                (let [base (track-color hex)
                      body (cc/with-alpha base (if dimmed? 0.30 0.75))]
                  {:body body
                   :top (if dimmed? (cc/with-alpha base 0.45) base)
                   :label (cond dimmed? cc/tl-text-muted
                                (< (cc/luminance body) 0.5) cc/tl-text-light
                                :else cc/tl-text-dark)
                   :mark (cc/with-alpha base (if dimmed? 0.45 1.0))}))]
    (into []
          (keep (fn [r]
                  (case (:kind r)
                    :track (when-let [roles (get track-roles (:id r))]
                             (let [dimmed? (boolean (or (:muted? r) (contains? auditioned (:id r))))]
                               {:row r :roles roles :dimmed? dimmed? :paint (paint (:color r) dimmed?)}))
                    :folder (let [inside (into #{} (map :id) (tree-seq model/track-group? #(:items % []) (:track r)))
                                  bars (reduce-kv (fn [m t roles]
                                                    (if (contains? inside t)
                                                      (reduce #(update %1 %2 (fnil conj []) (cc/with-alpha (track-color (get colors t)) 0.45)) m roles)
                                                      m))
                                                  {} track-roles)]
                              (when (seq bars) {:row r :bars bars}))
                    nil)))
          rows)))

(defn- crisp
  "Pixel-snap a coordinate so 1 px lines are sharp."
  ^double [x]
  (+ (Math/floor (double x)) 0.5))

;; draw-clip!, draw-mark!, draw-blackout!, draw-overlaps! and draw-hatch!
;; draw a new item as timeline-editor's private ones of the same names do,
;; which this ns can't call (timeline-editor requires it); a written pass
;; must look as it was drawn (a-written-pass-looks-as-it-was-drawn-test).
;; 02-record.md §16 asks for one ns that both draw from.

(defn- fill-span!
  "A band over row r from beat a to b, the row's height."
  [^GraphicsContext gc view r a b width]
  (let [x0 (max 0.0 (double (layout/beat->x view a)))
        x1 (min (double width) (double (layout/beat->x view b)))]
    (when (< x0 x1)
      (.fillRect gc x0 (layout/row-y view r) (- x1 x0) (double (:h r))))))

(defn- draw-hatch!
  "45° hatch over [x y w h]: clips on one row that play at once."
  [^GraphicsContext gc x y w h]
  (let [x (double x) y (double y) w (double w) h (double h)]
    (.save gc)
    (.beginPath gc)
    (.rect gc x y w h)
    (.clip gc)
    (.setStroke gc cc/tl-hatch)
    (.setLineWidth gc 1.0)
    (loop [i (- x h)]
      (when (< i (+ x w))
        (.strokeLine gc i (+ y h) (+ i h) y)
        (recur (+ i 6.0))))
    (.restore gc)))

(defn- draw-clip!
  "A clip as the lanes draw a new one, in its row's paint: its body, the
   part before its origin (a negative offset) hollow, its top edge, its
   name and how many effects it holds."
  [^GraphicsContext gc view r clip {:keys [body top label]}]
  (let [[x y w h] (layout/clip-rect view r clip)
        x (double x) y (double y) w (double w) h (double h)
        offset (double (or (:timeline/offset clip) 0.0))
        hollow-w (if (neg? offset) (min w (* (- offset) (double (:zoom view)))) 0.0)]
    (.setFill gc body)
    (.fillRect gc (+ x hollow-w) y (- w hollow-w) h)
    (when (pos? hollow-w)
      (.setStroke gc top)
      (.setLineWidth gc 1.0)
      (.setLineDashes gc (double-array [3.0 3.0]))
      (.strokeRect gc (crisp x) (crisp y) (dec hollow-w) (dec h))
      (.setLineDashes gc (double-array 0)))
    (.setFill gc top)
    (.fillRect gc x y w 2.0)
    (when (> w 24.0)
      (.save gc)
      (.beginPath gc)
      (.rect gc (+ x 4.0) y (- w 8.0) h)
      (.clip gc)
      (.setFont gc cc/tl-font-clip)
      (.setTextAlign gc TextAlignment/LEFT)
      (.setFill gc label)
      (.fillText gc (str (:name clip "")) (+ x 6.0) (+ y (/ h 2.0) 4.0))
      (when-let [n (not-empty (:effects clip))]
        (.setFont gc cc/tl-font-small)
        (.setTextAlign gc TextAlignment/RIGHT)
        (.fillText gc (str "fx " (count n)) (+ x w -6.0) (+ y (/ h 2.0) 4.0)))
      (.restore gc))))

(defn- draw-mark!
  "A press as the lanes draw one, in its row's paint: a tick at its start."
  [^GraphicsContext gc view r item {:keys [mark]}]
  (let [[x y w h] (layout/mark-rect view r item)
        x (double x) y (double y) w (double w) h (double h)]
    (.setFill gc mark)
    (.fillRect gc x y w h)
    (.setFill gc cc/tl-mark)
    (.fillRect gc (+ x (/ w 2.0) -0.5) y 1.0 h)))

(defn- draw-blackout!
  "The dark as the lanes draw a :blackout item: a dark band over its
   window."
  [^GraphicsContext gc view r item]
  (let [[x y w h] (layout/clip-rect view r item)
        x (double x) y (double y) w (double w) h (double h)]
    (.setFill gc cc/tl-blackout)
    (.fillRect gc x y w h)
    (.setStroke gc cc/tl-mark)
    (.setLineWidth gc 1.0)
    (.strokeRect gc (crisp x) (crisp y) (dec w) (dec h))))

(defn- draw-overlaps!
  "Hatch where spans on row r overlap, as the lanes hatch a row's clips;
   presses and the dark aren't clips that play at once."
  [^GraphicsContext gc view r spans]
  (let [clips (into [] (remove #(contains? takes/no-own-light-types (:type %))) spans)
        bounds (vec (sort-by first (map (fn [c] [(double (:timeline/start c)) (+ (double (:timeline/start c)) (double (:timeline/duration c)))])
                                        clips)))
        n (count bounds)]
    (when (> n 1)
      (let [[_ y _ h] (layout/clip-rect view r (first clips))]
        (doseq [i (range n)
                j (range (inc i) n)
                :let [[s1 e1] (bounds i) [s2 e2] (bounds j)
                      s (max (double s1) (double s2)) e (min (double e1) (double e2))]
                :when (< s e)]
          (let [x0 (double (layout/beat->x view s))]
            (draw-hatch! gc x0 y (- (double (layout/beat->x view e)) x0) h)))))))

(defn- draw-target!
  "spans (a pass's, in view, by start) on one target of row-targets."
  [^GraphicsContext gc view {:keys [row roles paint bars]} spans height]
  (let [y (double (layout/row-y view row))]
    (when (and (< y (double height)) (> (+ y (double (:h row))) (double (:ruler-h layout/metrics))))
      (if bars
        (doseq [span spans
                ^Color bar (get bars (:role span))
                :let [[x cy w h] (layout/clip-rect view row span)]]
          (.setFill gc bar)
          (.fillRect gc (double x) (double cy) (double w) (double h)))
        (let [mine (filterv #(contains? roles (:role %)) spans)]
          (doseq [span mine]
            (case (:type span)
              :press (draw-mark! gc view row span paint)
              :blackout (draw-blackout! gc view row span)
              (draw-clip! gc view row span paint)))
          (draw-overlaps! gc view row mine))))))

(defn- draw-passes!
  "The overlay: for each pass in order, its quieted rows shaded in replace
   mode, the red band over the open one's rows to the playhead, then its
   spans in view, as the lanes draw them, so a closed pass lies under the
   open one's shade and band as its written copies will. What it drew is
   kept on the canvas (::shown)."
  [^Canvas canvas {:keys [view targets mode]} passes]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        height (.getHeight canvas)
        ruler-h (double (:ruler-h layout/metrics))
        [b0 b1] (layout/visible-beat-range view)
        ;; A mark's tick reaches half its width before its start
        half-mark (/ (/ (double (:mark-px layout/metrics)) 2.0) (double (:zoom view)))
        rows (into [] (comp (filter :roles) (map :row)) targets)]
    (.clearRect gc 0 0 width height)
    (.save gc)
    (.beginPath gc)
    (.rect gc 0 ruler-h width (- height ruler-h))
    (.clip gc)
    (let [shown (mapv (fn [{:keys [pass start end open? acc]}]
                        (when (= :replace mode)
                          (.setFill gc cc/tl-record-quiet)
                          (doseq [r rows] (fill-span! gc view r start end width)))
                        (when open?
                          (.setFill gc cc/tl-record-band)
                          (doseq [r rows] (fill-span! gc view r start end width)))
                        (let [spans (sort-by :timeline/start
                                             (recording/pass-view-spans acc (- (double b0) half-mark) (+ (double b1) half-mark) end))]
                          (doseq [t targets] (draw-target! gc view t spans height))
                          {:pass pass :spans spans}))
                      passes)]
      (.restore gc)
      (.put (.getProperties canvas) ::shown shown))))

(defn- redraw-pass!
  "The overlay from the show clock's tick: the session's passes, folded
   from the cache kept on the canvas with what the clock stamped since,
   drawn when the tick's recording, the playhead or the props changed."
  [^Canvas canvas snapshot {:keys [show-id session] :as data}]
  (let [rec (:recording snapshot)
        playhead (show-time/cue-beats snapshot (shows/play-key show-id))
        props (.getProperties canvas)
        drawn [playhead (:session rec) (:stamped-to rec) (:current rec) (count (:passes rec)) (count (:reports rec)) data]]
    (when (not= drawn (.get props ::drawn))
      (.put props ::drawn drawn)
      (let [[cache passes] (if session
                             (recording/draw-passes (.get props ::cache) data rec playhead)
                             [nil []])]
        (.put props ::cache cache)
        (if (seq passes)
          (draw-passes! canvas data passes)
          (do (.clearRect (.getGraphicsContext2D canvas) 0 0 (.getWidth canvas) (.getHeight canvas))
              (.put props ::shown [])))))))

(defn recording-overlay
  "The canvas over the lanes that draws the passes of show-id as they
   record (timeline-record-overlay); nothing while no session records it."
  [{:keys [fx/context show-id view rows]}]
  (let [sess (fx/sub-val context get-in [:recording :session])
        here? (= show-id (:show-id sess))
        tracks (when here? (fx/sub-val context get-in (conj (shows/show-path show-id) :tracks)))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-pass!
     :desc {:fx/type :canvas
            :id "timeline-record-overlay"
            :managed false
            :mouse-transparent true
            :visible here?
            :width (if here? (:width view) 0.0)
            :height (if here? (:height view) 0.0)
            :user-data (if here?
                         {:show-id show-id :session sess :view view :mode (:mode sess)
                          :log (fx/sub-val context get-in [:recording :log])
                          :written (fx/sub-val context get-in [:recording :written])
                          :targets (row-targets rows (:routes sess) tracks
                                                (fx/sub-val context get-in [:ui :timeline-editor show-id :audition]))}
                         {:show-id show-id})}}))
