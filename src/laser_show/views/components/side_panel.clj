(ns laser-show.views.components.side-panel
  "A panel on one side of what it sits beside: its edge drags it bigger or smaller, a
   double-click on the edge gives it its default size, and it slides in and out when
   it is shown or hidden. state.panels holds each panel's limits and the layout; the node
   here measures, places and slides."
  (:require [cljfx.api :as fx]
            [cljfx.composite :as composite]
            [cljfx.fx.pane :as fx.pane]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [laser-show.events.core :as events]
            [laser-show.state.panels :as panels]
            [laser-show.subs :as subs])
  (:import [javafx.animation Animation$Status Interpolator KeyFrame KeyValue Timeline]
           [javafx.application Platform]
           [javafx.beans InvalidationListener]
           [javafx.beans.property SimpleDoubleProperty]
           [javafx.event EventHandler]
           [javafx.scene Node]
           [javafx.scene.input MouseButton MouseEvent]
           [javafx.scene.layout Pane Region]
           [javafx.scene.shape Rectangle]
           [javafx.util Duration]))

(def ^:private slide-ms 150.0)

(defn- vertical? [side] (contains? #{:top :bottom} side))

(defn- panel-first? [side] (contains? #{:left :top} side))

(defn- props-of ^java.util.Map [^Node pane] (.getProperties pane))

(defn- shown-property
  ^SimpleDoubleProperty [^Pane pane]
  (.get (props-of pane) ::shown))

(defn- parts
  [^Pane pane {:keys [side]}]
  (let [[a handle b] (vec (.getChildren pane))]
    (if (panel-first? side) [a handle b] [b handle a])))

(defn- total-of
  ^double [^Pane pane side]
  (if (vertical? side) (.getHeight pane) (.getWidth pane)))

(defn- neighbour-limits
  [{:keys [side keep-rest-limits?]} ^Region neighbour]
  (cond
    (not keep-rest-limits?) panels/unbounded
    (vertical? side) {:rest-min (.minHeight neighbour -1.0) :rest-max (.maxHeight neighbour -1.0)}
    :else {:rest-min (.minWidth neighbour -1.0) :rest-max (.maxWidth neighbour -1.0)}))

(defn- spec-of
  [{:keys [panel default]}]
  (cond-> (panels/specs panel) default (assoc :default default)))

(defn- px-of
  ^double [^Pane pane {:keys [side size] :as config}]
  (let [[_ _ neighbour] (parts pane config)
        dragged (.get (props-of pane) ::dragged)]
    (panels/panel-px (spec-of config) (if (some? dragged) dragged size) (total-of pane side)
                     (neighbour-limits config neighbour))))

(defn- place!
  [^Pane pane ^Node node side [start size]]
  (if (vertical? side)
    (.resizeRelocate node 0.0 (.snapPositionY pane start) (.getWidth pane) (.snapSizeY pane size))
    (.resizeRelocate node (.snapPositionX pane start) 0.0 (.snapSizeX pane size) (.getHeight pane))))

(defn sliding?
  "Whether pane, a side panel's node, is sliding in or out now."
  [^Pane pane]
  (if-let [^Timeline slide (.get (props-of pane) ::slide)]
    (= Animation$Status/RUNNING (.getStatus slide))
    false))

(defn- given-of
  [^Pane pane {:keys [panel hidden?]} shown]
  (if (and (:rest-jumps? (panels/specs panel)) (sliding? pane))
    (if hidden? 0.0 1.0)
    shown))

(defn- layout!
  [^Pane pane]
  (when-let [{:keys [side] :as config} (.get (props-of pane) ::config)]
    (let [shown (.get (shown-property pane))
          [^Node panel ^Node handle ^Node neighbour] (parts pane config)
          places (panels/layout side (px-of pane config) (total-of pane side) shown (given-of pane config shown))]
      (.setVisible panel (pos? shown))
      (.setVisible handle (or (pos? shown) (some? (.get (props-of pane) ::drag))))
      (.setClip pane (when (< 0.0 shown 1.0) (Rectangle. (.getWidth pane) (.getHeight pane))))
      (place! pane panel side (:panel places))
      (place! pane handle side (:handle places))
      (place! pane neighbour side (:rest places)))))

(defn- keep-content!
  [^Pane pane]
  (Platform/runLater
   (fn []
     (let [{:keys [hidden? swap-state]} (.get (props-of pane) ::config)]
       (swap-state assoc :content? (or (not hidden?) (pos? (.get (shown-property pane)))))))))

(defn- animates?
  [^Pane pane]
  (and (some-> pane .getScene .getWindow .isShowing)
       (not (.isReducedMotion (Platform/getPreferences)))))

(defn- slide-to!
  [^Pane pane ^double shown]
  (let [property (shown-property pane)
        way (Math/abs (- shown (.get property)))]
    (when-let [^Timeline sliding (.remove (props-of pane) ::slide)]
      (.stop sliding))
    (if (and (pos? way) (animates? pane))
      (let [end (KeyFrame. (Duration/millis (* slide-ms way))
                           (reify EventHandler (handle [_ _] (keep-content! pane)))
                           ^"[Ljavafx.animation.KeyValue;"
                           (into-array KeyValue [(KeyValue. property shown Interpolator/EASE_OUT)]))
            slide (Timeline. ^"[Ljavafx.animation.KeyFrame;" (into-array KeyFrame [end]))]
        (.put (props-of pane) ::slide slide)
        (.play slide))
      (.set property shown))
    (keep-content! pane)))

(defn- configure!
  [^Pane pane {:keys [hidden? size] :as config}]
  (let [old (.put (props-of pane) ::config config)
        shown (if hidden? 0.0 1.0)]
    (when (and old (not= size (:size old)) (nil? (.get (props-of pane) ::drag)))
      (.remove (props-of pane) ::dragged))
    (cond
      (nil? old) (.set (shown-property pane) shown)
      (not= hidden? (:hidden? old)) (do (.remove (props-of pane) ::drag)
                                        (slide-to! pane shown)))
    (.requestLayout pane)))

(defn- along
  ^double [side ^MouseEvent e]
  (if (vertical? side) (.getScreenY e) (.getScreenX e)))

(defn- press!
  [^Pane pane {:keys [side] :as config} e]
  (when-not (sliding? pane)
    (.put (props-of pane) ::drag {:at (along side e) :px (px-of pane config) :moved? false})))

(defn- drag-to!
  [^Pane pane {:keys [side panel] :as config} e]
  (when-let [{:keys [at px]} (.get (props-of pane) ::drag)]
    (let [delta (* (if (panel-first? side) 1.0 -1.0) (- (along side e) (double at)))
          total (total-of pane side)
          [_ _ neighbour] (parts pane config)
          wanted (panels/drag (spec-of config) px delta total (neighbour-limits config neighbour))]
      (.put (props-of pane) ::drag {:at at :px px :moved? true})
      (when wanted (.put (props-of pane) ::dragged (panels/stored-size panel wanted total)))
      (.set (shown-property pane) (if wanted 1.0 0.0))
      (.requestLayout pane))))

(defn- release!
  [^Pane pane {:keys [panel]}]
  (when-let [{:keys [moved?]} (.remove (props-of pane) ::drag)]
    (when moved?
      (if (pos? (.get (shown-property pane)))
        (events/dispatch! {:event/type :ui/set-panel-size :panel panel :size (.get (props-of pane) ::dragged)})
        (do (.remove (props-of pane) ::dragged)
            (events/dispatch! {:event/type :ui/hide-panel :panel panel}))))
    (.requestLayout pane)))

(defn- reset-size!
  [^Pane pane {:keys [panel]}]
  (.remove (props-of pane) ::dragged)
  (events/dispatch! {:event/type :ui/reset-panel-size :panel panel})
  (.requestLayout pane))

(defn- on-handle-mouse
  [^MouseEvent e]
  (when (= MouseButton/PRIMARY (.getButton e))
    (let [^Pane pane (.getParent ^Node (.getSource e))
          config (.get (props-of pane) ::config)]
      (condp = (.getEventType e)
        MouseEvent/MOUSE_PRESSED (press! pane config e)
        MouseEvent/MOUSE_DRAGGED (drag-to! pane config e)
        MouseEvent/MOUSE_RELEASED (release! pane config)
        MouseEvent/MOUSE_CLICKED (when (and (= 2 (.getClickCount e)) (.isStillSincePress e))
                                   (reset-size! pane config)))
      (.consume e))))

(defn- preferred
  ^double [^Pane pane for-height?]
  (if-let [{:keys [side] :as config} (.get (props-of pane) ::config)]
    (let [[^Node panel _ ^Node neighbour] (parts pane config)
          size (fn [^Node n] (if for-height? (.prefHeight n -1.0) (.prefWidth n -1.0)))]
      (if (= (boolean for-height?) (vertical? side))
        (+ (double (:min (panels/specs (:panel config)))) panels/handle-px (size neighbour))
        (max (size panel) (size neighbour))))
    0.0))

(defn- smallest
  ^double [^Pane pane for-height?]
  (let [{:keys [side panel keep-rest-limits?] :as config} (.get (props-of pane) ::config)]
    (if (and keep-rest-limits? (= for-height? (vertical? side)))
      (let [[_ _ neighbour] (parts pane config)]
        (+ (* (.get (shown-property pane)) (+ (double (:min (panels/specs panel))) panels/handle-px))
           (double (:rest-min (neighbour-limits config neighbour)))))
      0.0)))

(def ^:private panel-pane
  (composite/lifecycle
   {:props (merge fx.pane/props
                  {:config (prop/make (mutator/setter configure!) lifecycle/scalar)})
    :args []
    :ctor (fn []
            (let [^Pane pane (proxy [Pane] []
                               (layoutChildren [] (layout! this))
                               (computeMinWidth [_height] (smallest this false))
                               (computeMinHeight [_width] (smallest this true))
                               (computePrefWidth [_height] (preferred this false))
                               (computePrefHeight [_width] (preferred this true)))
                  shown (SimpleDoubleProperty. 1.0)]
              (.put (props-of pane) ::shown shown)
              (.addListener shown (reify InvalidationListener
                                    (invalidated [_ _]
                                      (.get shown)
                                      (.requestLayout pane))))
              pane))}))

(defn- body
  [{:keys [fx/context id panel side default keep-rest-limits? desc state swap-state] neighbour :rest}]
  (let [{:keys [size hidden?]} (fx/sub-ctx context subs/panel panel)
        holder (cond-> {:fx/type :border-pane
                        :fx/key :panel
                        :view-order -1
                        :min-width 0
                        :min-height 0}
                 (or (not hidden?) (:content? state)) (assoc :center desc))
        handle {:fx/type :region
                :fx/key :handle
                :view-order -1
                :id (str "resize-" (namespace panel) "-" (name panel))
                :style-class ["panel-edge" (if (vertical? side) "panel-edge-across" "panel-edge-upright")]
                :cursor (if (vertical? side) :v-resize :h-resize)
                :on-mouse-pressed on-handle-mouse
                :on-mouse-dragged on-handle-mouse
                :on-mouse-released on-handle-mouse
                :on-mouse-clicked on-handle-mouse}
        neighbour (assoc neighbour :fx/key :rest)]
    {:fx/type panel-pane
     :id id
     :config {:panel panel :side side :size size :hidden? hidden? :default default
              :keep-rest-limits? keep-rest-limits? :swap-state swap-state}
     :children (if (panel-first? side) [holder handle neighbour] [neighbour handle holder])}))

(defn side-panel
  "Panel :panel (state.panels/specs), :desc, on :side (:left :right :top :bottom) of :rest,
   which fills the space left. A hidden one has no content. :default, px, replaces the
   spec's; with :keep-rest-limits?, :rest keeps to its own smallest and biggest size."
  [props]
  {:fx/type fx/ext-state
   :initial-state {:content? false}
   :desc (assoc (dissoc props :fx/context) :fx/type body)})
