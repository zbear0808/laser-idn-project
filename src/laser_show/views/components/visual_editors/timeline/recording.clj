(ns laser-show.views.components.visual-editors.timeline.recording
  "The timeline editor's Record controls and the overlay of a pass as it
   records (performance recording PR-R, 02-record.md §4 Views):
   record-controls, the ● button (timeline-record), Capture
   (timeline-record-capture, R2) and Record ▸ (timeline-record-menu:
   count-in, Overdub, Punch, Add performance tracks, Learn and Clear the
   Record and Capture controls); recording-overlay, a canvas over
   the lanes that draws the open pass from the show clock's newest tick
   (show-time's snapshot :recording): a red band over the recorded rows to
   the playhead, the quieted rows shaded in replace mode, each press and
   voice start as a mark, and the dark of BLACKOUT as a black band. The ●
   is red while a session records and orange while the tick's session
   counts in, lit on each beat's first half."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.show-time :as show-time]
            [laser-show.css.canvas :as cc]
            [laser-show.subs :as subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.canvas Canvas GraphicsContext]))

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

(defn- redraw-record!
  "The ● from the show clock's tick: :count-in while the tick's session
   counts in (or, before its first tick, while the session waits for its
   count-in's beat), blinking with the tick's global beats, dark on each
   beat's second half; steady with no fresh tick. The session's count-in
   beat stays in app state after the count-in, so only the tick tells it
   is over."
  [^Node node snapshot {:keys [session-id counting?]}]
  (let [rec (:recording snapshot)
        mine? (and (some? session-id) (= session-id (:session rec)))
        count-in? (if mine? (= :count-in (:state rec)) (boolean counting?))
        beats (when (and mine? count-in? (clock-view/fresh-tick snapshot)) (:global-beats rec))]
    (.pseudoClassStateChanged node count-in-class count-in?)
    (clock-view/blink! node (and (number? beats) (>= (- (double beats) (Math/floor (double beats))) 0.5)))))

(defn record-controls
  "The ● Record button and the Record ▸ menu for show show-id."
  [{:keys [fx/context show-id]}]
  (let [status (fx/sub-ctx context subs/recording-status)
        session-id (fx/sub-val context get-in [:recording :session :id])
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
                             (#{:recording :count-in} (:state status)) (conj "tl-record-on"))
              :focus-traversable false
              :text "●"
              :disable (or (= :stopping (:state status)) (and (nil? status) (empty? armed)))
              :tooltip {:fx/type :tooltip :text (record-tooltip status armed show-id)}
              :user-data {:session-id session-id :counting? (= :count-in (:state status))}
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

(defn- routed-rows
  "{role [row …]}: the rows of the tracks each role records onto."
  [rows routes]
  (let [by-id (into {} (map (juxt :id identity)) rows)]
    (update-vals routes (fn [ids] (keep by-id ids)))))

(defn- fill-span! [^GraphicsContext gc view row a b width]
  (let [x0 (max 0.0 (double (layout/beat->x view a)))
        x1 (min (double width) (double (layout/beat->x view b)))]
    (when (< x0 x1)
      (.fillRect gc x0 (layout/row-y view row) (- x1 x0) (double (:h row))))))

(defn- mark! [^GraphicsContext gc view row beat width]
  (let [x (double (layout/beat->x view beat))]
    (when (<= 0.0 x (double width))
      (.fillRect gc (- x 1.0) (+ 2.0 (double (layout/row-y view row))) 2.0 (- (double (:h row)) 4.0)))))

(defn- draw-pass! [^Canvas canvas rec {:keys [show-id view rows routes mode log dark?]} playhead]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        n (:current rec)
        pass (get-in rec [:passes n])]
    (.clearRect gc 0 0 width (.getHeight canvas))
    (when (and pass playhead (= show-id (some-> (:key rec) shows/key-show-id)))
      (let [start (double (:start pass))
            end (double playhead)
            stamps (:stamps pass)
            by-role (routed-rows rows routes)
            all-rows (distinct (mapcat val by-role))]
        (when (= :replace mode)
          (.setFill gc cc/tl-record-quiet)
          (doseq [r all-rows] (fill-span! gc view r start end width)))
        (.setFill gc cc/tl-record-band)
        (doseq [r all-rows] (fill-span! gc view r start end width))
        (let [dark (reduce (fn [dark {:keys [seq kind on?]}]
                             (let [b (get stamps seq)]
                               (cond
                                 (or (nil? b) (not= :blackout kind)) dark
                                 on? (or dark b)
                                 :else (do (.setFill gc cc/tl-record-dark)
                                           (when dark (doseq [r (:blackout by-role)] (fill-span! gc view r dark b width)))
                                           nil))))
                           (when dark? start)
                           log)]
          (when dark
            (.setFill gc cc/tl-record-dark)
            (doseq [r (:blackout by-role)] (fill-span! gc view r dark end width))))
        (.setFill gc cc/tl-record-mark)
        (doseq [{:keys [seq kind role]} log
                :let [b (get stamps seq)]
                :when (and b (#{:press :voice-start :vibe-change} kind))
                r (get by-role (if (= :vibe-change kind) :vibe role))]
          (mark! gc view r (double b) width))))))

(defn- redraw-pass!
  "The overlay from the show clock's tick: the session's open pass, drawn
   when the tick, the view or the log changed."
  [^Canvas canvas snapshot {:keys [show-id session-id] :as data}]
  (let [rec (:recording snapshot)
        playhead (show-time/cue-beats snapshot (shows/play-key show-id))
        rec (when (= session-id (:session rec)) rec)
        drawn [(:current rec) (get-in rec [:passes (:current rec) :stamps]) playhead data]
        props (.getProperties canvas)]
    (when (not= drawn (.get props ::drawn))
      (.put props ::drawn drawn)
      (draw-pass! canvas rec data playhead))))

(defn recording-overlay
  "The canvas over the lanes that draws a pass of show-id as it records
   (timeline-record-overlay); nothing while no session records it."
  [{:keys [fx/context show-id view rows]}]
  (let [sess (fx/sub-val context get-in [:recording :session])
        here? (= show-id (:show-id sess))
        log (when here? (fx/sub-val context get-in [:recording :log]))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-pass!
     :desc {:fx/type :canvas
            :id "timeline-record-overlay"
            :managed false
            :mouse-transparent true
            :visible here?
            :width (if here? (:width view) 0.0)
            :height (if here? (:height view) 0.0)
            :user-data {:show-id show-id :session-id (:id sess) :view view :rows rows :dark? (boolean (:dark? sess))
                        :routes (:routes sess) :mode (:mode sess) :log log}}}))
