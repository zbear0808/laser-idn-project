(ns laser-show.views.components.audition-view
  "What a browser shows of an item before it is used: its thumbnail, still until the pointer
   is over its row (thumbnail), its play buttons, on screen and on the lasers (play-buttons),
   and the pane of the one playing, with its Stop (player-pane)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [cljfx-svg.core :as svg]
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
  "The small picture of item, a browser's (services.audition/thumbnail), drawn while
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

(defn- glyph [icon]
  {:fx/type fa/icon :name icon :size 10})

(def ^:private laser-sign
  {:fx/type svg/icon :src "laser-warning.svg" :size 16})

(def ^:private button-width 30)

(defn- play-button
  [{:keys [graphic label on? disabled? style-class event]}]
  {:fx/type :button
   :graphic graphic
   :style-class (cond-> ["button" "quiet" "compact" style-class] on? (conj "on"))
   :min-width button-width
   :pref-width button-width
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
               :graphic (glyph (if playing? :stop :play))
               :label (if playing? "Stop" "Play on screen")
               :on? playing?
               :disabled? false
               :style-class "audition-play"
               :event {:event/type :browser/play :item item}}
              {:fx/type play-button
               :graphic (if live? (glyph :stop) laser-sign)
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

(defn- player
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

(def ^:private player-side 214)

(defn player-pane
  "The item playing on screen ([:ui :browser :playing]) moving at the show's tempo, the name
   of the one on the lasers (live-name, nil for none), and Stop for both."
  [{:keys [id playing live-name]}]
  {:fx/type :v-box
   :id id
   :spacing 4
   :padding 8
   :children (cond-> []
               playing (conj {:fx/type :label :id "audition-playing" :style-class ["label" "label-bold"] :text (:name playing)})
               (:cue playing) (conj {:fx/type player :fx/key (:request playing) :cue (:cue playing) :side player-side})
               live-name (conj {:fx/type :label :id "audition-live-name" :style-class ["label" "hint"] :text (str "On the lasers: " live-name)})
               true (conj {:fx/type :button
                           :id "audition-stop"
                           :text "Stop"
                           :style-class ["button" "compact"]
                           :focus-traversable false
                           :on-action {:event/type :browser/stop}}))})

(defn- scene-y
  ^double [^Node node]
  (.getMinY (.localToScene node (.getLayoutBounds node))))

(defn- scroll-to!
  [^ScrollPane pane ^Node row]
  (let [content (.getContent pane)
        view-height (.getHeight (.getViewportBounds pane))
        room (- (.getHeight (.getLayoutBounds content)) view-height)
        top (- (scene-y row) (scene-y content))
        bottom (+ top (.getHeight (.getLayoutBounds row)))
        at (* (.getVvalue pane) room)]
    (when (pos? room)
      (cond
        (< top at) (.setVvalue pane (/ top room))
        (> bottom (+ at view-height)) (.setVvalue pane (/ (- bottom view-height) room))))))

(defn move-focus!
  "Focus the node step rows below row (above when negative) among the nodes of row-selector
   in its scroll pane, scrolled into view; at either end, nothing."
  [^Node row ^String row-selector step]
  (let [pane (scroll-pane-of row)
        rows (vec (sort-by scene-y (.lookupAll pane row-selector)))
        to (get rows (+ (long step) (.indexOf ^java.util.List rows row)))]
    (when to
      (.requestFocus ^Node to)
      (scroll-to! pane to))))
