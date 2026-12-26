(ns laser-show.views.components.audition-view
  "What a browser shows of an item before it is used: its thumbnail, still until the pointer
   is over its row (thumbnail), its play buttons, on screen and on the lasers (play-buttons),
   and the picture of the one playing (player)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.common.timing :as timing]
            [laser-show.services.audition :as audition]
            [laser-show.subs :as subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.figure-view :as figure-view]
            [laser-show.views.components.preview :as preview])
  (:import [javafx.scene Node Parent]
           [javafx.scene.canvas Canvas]
           [javafx.scene.control ScrollPane]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private thumbnail-side 40)

(def ^:private ^:const thumbnail-step-ms 250)

(defn- scroll-pane-of
  ^ScrollPane [^Node node]
  (loop [^Parent p (.getParent node)]
    (cond
      (nil? p) nil
      (instance? ScrollPane p) p
      :else (recur (.getParent p)))))

(defn- in-view?
  [^Node node]
  (let [pane (scroll-pane-of node)]
    (or (nil? pane)
        (.intersects (.localToScene pane (.getLayoutBounds pane))
                     (.localToScene node (.getLayoutBounds node))))))

(defn- hovered?
  [^Node node]
  (boolean (some-> node .getParent .isHover)))

(defn- shown-frame
  [{:keys [frames still]} hovered? now-ms]
  (nth frames (if hovered? (rem (quot (long now-ms) thumbnail-step-ms) (count frames)) still)))

(defn- redraw-thumbnail!
  [^Canvas canvas _snapshot item]
  (when (in-view? canvas)
    (let [made (audition/thumbnail item)
          points (when (map? made) (shown-frame made (hovered? canvas) (timing/nanos->ms (timing/nanotime))))
          props (.getProperties canvas)
          drawn (.get props ::drawn)]
      (when-not (and drawn (identical? points (:points drawn)))
        (.put props ::drawn {:points points})
        (preview/draw-thumbnail! canvas points nil nil)))))

(defn thumbnail
  "The small picture of item, a file browser entry (services.audition/thumbnail), drawn while
   it is scrolled into view; it moves while the pointer is over its parent."
  [{:keys [item]}]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-thumbnail!
   :every-ms 100
   :sample-every-interval? true
   :desc {:fx/type :canvas
          :style-class ["audition-thumbnail"]
          :width thumbnail-side
          :height thumbnail-side
          :user-data item}})

(defn- play-button
  [{:keys [icon label on? disabled? style-class event]}]
  {:fx/type :button
   :graphic {:fx/type fa/icon :name icon :size 10}
   :style-class (cond-> ["button" "quiet" "compact" style-class] on? (conj "on"))
   :min-width :use-pref-size
   :focus-traversable false
   :tooltip {:fx/type :tooltip :text label}
   :disable disabled?
   :on-action event})

(defn play-buttons
  "item's two buttons: play on screen, and on the lasers, which is off while they are
   (outputting?) unless it is what stops them (live?). Each sends its event with :item."
  [{:keys [item playing? live? outputting?]}]
  {:fx/type :h-box
   :alignment :center-right
   :min-width :use-pref-size
   :children [{:fx/type play-button
               :icon (if playing? :stop :play)
               :label (if playing? "Stop" "Play on screen")
               :on? playing?
               :disabled? false
               :style-class "audition-play"
               :event {:event/type :browser/play :item item}}
              {:fx/type play-button
               :icon (if live? :stop :bolt)
               :label (if live? "Stop on the lasers" "Play on the lasers")
               :on? live?
               :disabled? (not (or live? outputting?))
               :style-class "audition-live"
               :event {:event/type :browser/play-live :item item}}]})

(defn- redraw-player!
  [^Canvas canvas _snapshot {:keys [cue bpm]}]
  (let [props (.getProperties canvas)
        moment (figure-view/advance (.get props ::moment) (timing/nanotime) bpm)]
    (.put props ::moment moment)
    (preview/draw-thumbnail! canvas (audition/picture cue moment bpm) nil nil)))

(defn player
  "cue moving at the show's tempo, side px square, from its first beat."
  [{:keys [fx/context cue side]}]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-player!
   :every-ms 33
   :sample-every-interval? true
   :desc {:fx/type :canvas
          :id "audition-player"
          :width side
          :height side
          :user-data {:cue cue :bpm (fx/sub-ctx context subs/bpm)}}})
