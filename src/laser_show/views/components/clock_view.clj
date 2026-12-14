(ns laser-show.views.components.clock-view
  "Widgets that redraw from runtime data on the FX thread, not app state:
   ext-clock-redraw redraws a node on screen pulses from the show clock's newest tick
   (preview cells, the playhead, beat squares, blinks), or samples its own source every
   :every-ms. Their descs re-render only when their own props change."
  (:require [cljfx.api :as fx]
            [clojure.tools.logging :as log]
            [laser-show.animation.show-time :as show-time])
  (:import [javafx.animation AnimationTimer]
           [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.control Labeled]
           [javafx.scene.layout Pane]))

(def ^:private blink-class (PseudoClass/getPseudoClass "blink"))

(defn fresh-tick
  "snapshot when it is a tick newer than STALE_MS (a clock runs), else nil."
  [snapshot]
  (when (and snapshot (not (show-time/stale? snapshot (System/nanoTime) (System/currentTimeMillis))))
    snapshot))

(defn set-text!
  "labeled's text, set only when it changes: a painter runs each refresh."
  [^Labeled labeled text]
  (when (not= text (.getText labeled))
    (.setText labeled text)))

(defn set-accessible-text!
  "node's accessible text, set only when it changes."
  [^Node node text]
  (when (not= text (.getAccessibleText node))
    (.setAccessibleText node text)))

(defn blink!
  "node's :blink pseudo-class, a blink's dark half: on while dark?."
  [^Node node dark?]
  (.pseudoClassStateChanged node blink-class (boolean dark?)))

(defn beat-in-bar
  "The beat in the bar, 0-3 (0 the downbeat), of the snapshot's :beat-index; a stale
   snapshot keeps the beat the clock stopped on, none gives 0."
  [snapshot]
  (if snapshot (:beat-index snapshot) 0))

(def ^:private beat-active-class
  "beat-active")

(defn redraw-beat-squares!
  "The beat squares' painter (ext-clock-redraw): box's child at the
   snapshot's beat-in-bar gets the beat-active style class, and the others
   lose it."
  [^Pane box snapshot _]
  (let [beat (beat-in-bar snapshot)]
    (doseq [[i ^Node square] (map-indexed vector (.getChildren box))]
      (let [classes (.getStyleClass square)
            on? (= i beat)]
        (when (not= on? (.contains classes beat-active-class))
          (if on?
            (.add classes beat-active-class)
            (.remove classes beat-active-class)))))))

(def ^:const MAX_RUN_ON_BEATS
  "A step between two ticks of more than this many beats is a jump (a
   seek), not playing: position-at doesn't run on across it."
  1.0)

(defn position-at
  "Where the cue at playback key k is at pulse-ns: cur's beats run on at prev → cur's
   rate, at most one tick past cur, or as cur has them; nil when k isn't playing in cur."
  [prev cur k pulse-ns]
  (when-let [b1 (get (:positions cur) k)]
    (let [b0 (get (:positions prev) k)
          t0 (:now-ns prev)
          t1 (:now-ns cur)]
      (if (or (nil? b0) (nil? t0) (nil? t1)
              (show-time/stale? cur pulse-ns (System/currentTimeMillis)))
        b1
        (let [db (- (double b1) (double b0))
              dt (- (long t1) (long t0))
              ahead (min (- (long pulse-ns) (long t1)) dt)]
          (if (or (<= db 0.0) (> db MAX_RUN_ON_BEATS) (<= dt 0) (<= ahead 0))
            b1
            (+ (double b1) (* db (/ (double ahead) (double dt))))))))))

(defonce ^:private !running
  (atom 0))

(defn running-timers
  "How many clock widgets have a running timer (for tests: they stop when
   their node goes)."
  []
  @!running)

(defn- showing? [^Node node]
  (some-> node .getScene .getWindow .isShowing))

(defn- pulse-timer
  ^AnimationTimer [handle!]
  (proxy [AnimationTimer] []
    (handle [pulse-ns]
      (handle! pulse-ns))))

(defn- start-timer!
  [^Node node redraw! every-ms sample? every-pulse?]
  (let [last-drawn (volatile! ::never)
        prev (volatile! nil)
        cur (volatile! nil)
        last-at (volatile! nil)
        every-ns (when every-ms (* (long every-ms) 1000000))
        failed? (volatile! false)
        due? (fn [pulse-ns]
               (or (nil? every-ns) (nil? @last-at) (>= (- (long pulse-ns) (long @last-at)) every-ns)))
        failed! (fn [t]
                  (when-not @failed?
                    (vreset! failed? true)
                    (log/warn t "A clock widget failed to draw:"
                              (or (.getId node) (.getSimpleName (class node))))))
        draw! (fn
                ([snapshot data]
                 (try (redraw! node snapshot data) (catch Throwable t (failed! t))))
                ([snapshot data pulse-ns prev]
                 (try (redraw! node snapshot data pulse-ns prev) (catch Throwable t (failed! t)))))
        timer (pulse-timer
               (cond
                 sample?
                 (fn [pulse-ns]
                   (when (and (showing? node) (due? pulse-ns))
                     (vreset! last-at pulse-ns)
                     (draw! nil (.getUserData node))))

                 every-pulse?
                 (fn [pulse-ns]
                   (let [snapshot (show-time/latest)]
                     (when-not (identical? snapshot @cur)
                       (vreset! prev @cur)
                       (vreset! cur snapshot))
                     (when (showing? node)
                       (draw! snapshot (.getUserData node) pulse-ns @prev))))

                 :else
                 (fn [pulse-ns]
                   (when (and (showing? node) (due? pulse-ns))
                     (let [snapshot (show-time/latest)
                           data (.getUserData node)
                           drawn [(:tick snapshot) (some-> snapshot (show-time/stale? (System/nanoTime) (System/currentTimeMillis))) data]]
                       (when (not= drawn @last-drawn)
                         (vreset! last-drawn drawn)
                         (vreset! last-at pulse-ns)
                         (draw! snapshot data)))))))]
    (.put (.getProperties node) ::timer timer)
    (swap! !running inc)
    (.start timer)))

(defn- stop-timer! [^Node node]
  (when-let [^AnimationTimer timer (.remove (.getProperties node) ::timer)]
    (.stop timer)
    (swap! !running dec)))

(defn ext-clock-redraw
  "desc redrawn on the FX thread by (redraw! node snapshot user-data) when the tick, its
   staleness or :user-data changed; :every-ms, :sample-every-interval? and :every-pulse?
   (a 5-arg call) as docs/VISUAL_EDITORS.md § Clock widgets says. Pass redraw! as a var."
  [{:keys [desc redraw! every-ms sample-every-interval? every-pulse?]}]
  (let [sample? (boolean (and sample-every-interval? every-ms))
        every-pulse? (boolean every-pulse?)]
    {:fx/type fx/ext-on-instance-lifecycle
     :on-created #(start-timer! % redraw! every-ms sample? every-pulse?)
     :on-advanced (fn [old new]
                    (stop-timer! old)
                    (start-timer! new redraw! every-ms sample? every-pulse?))
     :on-deleted stop-timer!
     :desc desc}))
