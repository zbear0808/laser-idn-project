(ns laser-show.views.components.audition-view
  "What a browser shows of an item before it is used: its thumbnail, still until the pointer
   is over its row (thumbnail), a grid cell's picture (grid-picture), its play buttons, on screen and on the lasers (play-buttons),
   and the pane of the one playing, with its Stop (player-pane)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [cljfx-svg.core :as svg]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [laser-show.common.timing :as timing]
            [laser-show.services.audition :as audition]
            [laser-show.subs :as subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.figure-view :as figure-view]
            [laser-show.views.components.preview :as preview])
  (:import [java.util.concurrent.atomic AtomicReference]
           [javafx.animation Animation KeyFrame KeyValue Timeline]
           [javafx.application Platform]
           [javafx.event EventHandler]
           [javafx.scene Node Parent]
           [javafx.scene.canvas Canvas]
           [javafx.scene.control Label ScrollPane]
           [javafx.scene.layout Pane]
           [javafx.util Duration]))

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

(def ^:private ^:const settle-ms
  300)

(defn- child-of
  [^Class kind ^Pane pane]
  (first (filter #(instance? kind %) (.getChildren pane))))

(defn- draw-made!
  [^Pane pane step]
  (let [{:keys [made alone?]} (.get (.getProperties pane) ::picture)
        ^Canvas canvas (child-of Canvas pane)
        ^Label label (child-of Label pane)
        lit? (boolean (:lit? made))]
    (.setVisible canvas lit?)
    (.setManaged canvas lit?)
    (.setVisible label (not (and alone? lit?)))
    (when lit?
      (let [{:keys [frames still]} made]
        (preview/draw-thumbnail! canvas (nth frames (or step still)) nil nil)))))

(defn- wanted
  ^AtomicReference [^Pane pane]
  (let [props (.getProperties pane)]
    (or (.get props ::wanted)
        (let [made (AtomicReference.)]
          (.put props ::wanted made)
          made))))

(defn- hold!
  [^Pane pane changes]
  (let [props (.getProperties pane)]
    (.put props ::picture (merge (.get props ::picture) changes))))

(defn- show-picture!
  [^Pane pane {:keys [item alone?]}]
  (let [wanted (wanted pane)
        new? (not= item (.get wanted))
        made (when new? (audition/cached-thumbnail item))
        wants? #(identical? item (.get wanted))]
    (when new? (.set wanted item))
    (hold! pane (cond-> {:alone? alone?} made (assoc :made made)))
    (draw-made! pane nil)
    (when (and new? (nil? made))
      (audition/make-thumbnail! item
                                (if (:made (.get (.getProperties pane) ::picture)) settle-ms 0)
                                wants?
                                (fn [made]
                                  (Platform/runLater #(when (wants?)
                                                        (hold! pane {:made made})
                                                        (draw-made! pane nil))))))))

(defn- stop-moving!
  [^Pane pane]
  (when-let [^Timeline moving (.remove (.getProperties pane) ::moving)]
    (.stop moving)))

(defn- forget-picture!
  [^Pane pane]
  (stop-moving! pane)
  (.set (wanted pane) nil))

(def ^:private ext-with-picture
  (fx/make-ext-with-props {:picture (prop/make (mutator/setter show-picture!) lifecycle/scalar)}))

(defn grid-picture
  "The desc of item's still picture, side px square, over label, a :label desc, or, when :alone?,
   in its place once lit. Drawn when item or side changes, by no timer; the old picture stays
   until 300 ms after an item's last change."
  [{:keys [item side label alone?]}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-deleted forget-picture!
   :desc {:fx/type ext-with-picture
          :props {:picture {:item item :side side :alone? alone?}}
          :desc (assoc (if alone?
                         {:fx/type :stack-pane}
                         {:fx/type :v-box :alignment :center :spacing 1})
                       :style-class ["grid-picture"]
                       :children [{:fx/type :canvas :width side :height side :visible false :managed false}
                                  label])}})

(defn- picture-in
  ^Pane [^Node cell]
  (.lookup cell ".grid-picture"))

(defn move-picture!
  "The grid-picture in cell steps through its pictures until still-picture!. Renders nothing."
  [^Node cell]
  (when-let [pane (picture-in cell)]
    (stop-moving! pane)
    (let [step (volatile! 0)
          draw! (reify EventHandler
                  (handle [_ _]
                    (draw-made! pane (vswap! step #(rem (inc (long %)) audition/THUMBNAIL_FRAMES)))))
          ^"[Ljavafx.animation.KeyValue;" no-values (make-array KeyValue 0)
          frames (into-array KeyFrame [(KeyFrame. (Duration/millis thumbnail-step-ms) draw! no-values)])
          moving (Timeline. ^"[Ljavafx.animation.KeyFrame;" frames)]
      (.setCycleCount moving Animation/INDEFINITE)
      (.put (.getProperties pane) ::moving moving)
      (.play moving))))

(defn still-picture!
  "The grid-picture in cell stops, on its still picture."
  [^Node cell]
  (when-let [pane (picture-in cell)]
    (stop-moving! pane)
    (draw-made! pane nil)))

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
