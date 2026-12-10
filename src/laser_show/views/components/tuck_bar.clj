(ns laser-show.views.components.tuck-bar
  "tuck-bar, a one-row :h-box that tucks the children that don't fit into an
   overflow menu button, as a JavaFX ToolBar does, but with menu items of
   the caller's own in place of the tucked nodes.

   Its :user-data says how:
   - :tuck-order - child ids, the first to tuck first; a child not named
     never tucks
   - :overflow-id - the id of the child MenuButton shown at the bar's right
     end while anything is tucked
   - :separator-class - the style class of separator children; one shows
     while a child after it, before the next separator, shows

   That menu button's items whose :user-data is a child's id show while that
   child is tucked; the rest always show, but for separators at either end
   or next to one another. Every child keeps its preferred width (bounded by
   its max), but for one whose min is smaller, which shrinks once nothing
   more can tuck; the child whose :h-box/hgrow is :always takes the spare
   width. The bar's -fx-spacing and padding come from its CSS."
  (:require [cljfx.composite :as composite]
            [cljfx.fx.h-box :as fx.h-box])
  (:import [javafx.event Event EventHandler]
           [javafx.geometry Insets]
           [javafx.scene Node]
           [javafx.scene.control MenuButton MenuItem SeparatorMenuItem]
           [javafx.scene.layout HBox Priority]))

(defn- role
  [{:keys [overflow-id separator-class]} ^Node n]
  (cond (= overflow-id (.getId n)) :overflow
        (= Priority/ALWAYS (HBox/getHgrow n)) :spacer
        (.contains (.getStyleClass n) separator-class) :separator
        :else :item))

(defn- bounded-width
  ^double [^HBox bar ^Node n]
  (.snapSizeX bar (max (.minWidth n -1.0) (min (.maxWidth n -1.0) (.prefWidth n -1.0)))))

(defn- shown
  [nodes roles tucked overflow?]
  (let [n (count nodes)
        shows? (fn [i]
                 (case (roles i)
                   :item (not (contains? tucked (.getId ^Node (nodes i))))
                   :overflow overflow?
                   :spacer true
                   :separator false))]
    (mapv (fn [i]
            (if (= :separator (roles i))
              (boolean (some shows? (take-while #(= :item (roles %)) (range (inc i) n))))
              (shows? i)))
          (range n))))

(defn- row-width
  [^HBox bar nodes roles shown widths]
  (let [kept (filterv #(and (shown %) (not= :spacer (roles %))) (range (count nodes)))]
    (+ (reduce + 0.0 (map widths kept))
       (* (.snapSpaceX bar (.getSpacing bar)) (max 0 (dec (count kept)))))))

(defn- fit
  [^HBox bar nodes roles widths avail]
  (let [order (:tuck-order (.getUserData bar))
        fits? #(<= (row-width bar nodes roles % widths) avail)
        all (shown nodes roles #{} false)]
    (if (fits? all)
      [#{} all]
      (loop [tucked #{} [id & more] order]
        (let [s (shown nodes roles tucked true)]
          (if (or (nil? id) (fits? s))
            [tucked s]
            (recur (conj tucked id) more)))))))

(defn- tidy-separators!
  [items]
  (let [vis (filterv #(.isVisible ^MenuItem %) items)
        sep? #(instance? SeparatorMenuItem %)]
    (doseq [i (range (count vis))
            :when (and (sep? (vis i))
                       (or (zero? i) (sep? (vis (dec i))) (every? sep? (subvec vis (inc i)))))]
      (.setVisible ^MenuItem (vis i) false))))

(def ^:private tucked-key ::tucked)

(defn- sync-menu!
  [^HBox bar]
  (when-let [^MenuButton button (some #(when (= (:overflow-id (.getUserData bar)) (.getId ^Node %)) %)
                                      (.getChildren bar))]
    (let [tucked (.get (.getProperties bar) tucked-key)
          items (vec (.getItems button))]
      (doseq [^MenuItem it items]
        (.setVisible it (or (instance? SeparatorMenuItem it)
                            (nil? (.getUserData it))
                            (contains? tucked (.getUserData it)))))
      (tidy-separators! items)
      button)))

(def ^:private on-overflow-showing
  (reify EventHandler
    (handle [_ e]
      (sync-menu! (.getParent ^Node (.getSource ^Event e))))))

(defn- shrink-to-fit
  [nodes roles shown widths excess]
  (loop [i 0 excess excess widths widths]
    (if (or (<= excess 0.0) (= i (count nodes)))
      widths
      (let [give (if (and (shown i) (= :item (roles i)))
                   (min excess (max 0.0 (- (double (widths i)) (.minWidth ^Node (nodes i) -1.0))))
                   0.0)]
        (recur (inc i) (- excess give) (update widths i - give))))))

(defn- place!
  [^HBox bar ^Node n x w]
  (let [^Insets insets (.getInsets bar)
        top (.getTop insets)
        h (- (.getHeight bar) top (.getBottom insets))
        w (double w)
        ch (min h (max (.minHeight n w) (min (.maxHeight n w) (.prefHeight n w))))]
    (.resizeRelocate n (.snapPositionX bar x) (.snapPositionY bar (+ top (/ (- h ch) 2.0))) w ch)))

(defn- layout!
  [^HBox bar]
  (let [nodes (vec (.getChildren bar))
        roles (mapv #(role (.getUserData bar) %) nodes)
        ^Insets insets (.getInsets bar)
        avail (- (.getWidth bar) (.getLeft insets) (.getRight insets))
        widths (mapv #(bounded-width bar %) nodes)
        [tucked shown] (fit bar nodes roles widths avail)
        widths (shrink-to-fit nodes roles shown widths (- (row-width bar nodes roles shown widths) avail))
        spare (max 0.0 (- avail (row-width bar nodes roles shown widths)))
        gap (.snapSpaceX bar (.getSpacing bar))]
    (.put (.getProperties bar) tucked-key tucked)
    (loop [i 0 x (.getLeft insets)]
      (when (< i (count nodes))
        (.setVisible ^Node (nodes i) (shown i))
        (cond
          (not (shown i)) (recur (inc i) x)
          (= :spacer (roles i)) (recur (inc i) (+ x spare))
          :else (do (place! bar (nodes i) x (widths i))
                    (recur (inc i) (+ x (double (widths i)) gap))))))
    (when-let [^MenuButton button (sync-menu! bar)]
      (.setOnShowing button on-overflow-showing))))

(defn- untucked-min-width
  ^double [^HBox bar]
  (let [nodes (vec (.getChildren bar))
        cfg (.getUserData bar)
        roles (mapv #(role cfg %) nodes)
        s (shown nodes roles (set (:tuck-order cfg)) true)
        ^Insets insets (.getInsets bar)]
    (+ (.getLeft insets) (.getRight insets)
       (row-width bar nodes roles s (mapv #(.snapSizeX bar (.minWidth ^Node % -1.0)) nodes)))))

(defn- full-pref-width
  ^double [^HBox bar]
  (let [nodes (vec (.getChildren bar))
        roles (mapv #(role (.getUserData bar) %) nodes)
        ^Insets insets (.getInsets bar)]
    (+ (.getLeft insets) (.getRight insets)
       (row-width bar nodes roles (shown nodes roles #{} false) (mapv #(bounded-width bar %) nodes)))))

(def tuck-bar
  "The cljfx type: takes every :h-box prop."
  (composite/lifecycle
   {:props fx.h-box/props
    :args []
    :ctor (fn []
            (proxy [HBox] []
              (layoutChildren []
                (layout! this))
              (computeMinWidth [_height]
                (untucked-min-width this))
              (computePrefWidth [_height]
                (full-pref-width this))))}))
