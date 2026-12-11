(ns laser-show.views.components.tuck-bar
  "tuck-bar, a one-row :h-box that tucks the children that don't fit into an
   overflow menu button, as a JavaFX ToolBar does, but with menu items of
   the caller's own in place of the tucked nodes. row-plan decides, from
   plain data; the bar only measures its children and places them.

   Its :user-data says how:
   - :tuck-order - child ids, the first to tuck first; a child not named
     never tucks
   - :give-first - child ids that shrink from their preferred width toward
     their min before anything tucks
   - :overflow-id - the id of the child MenuButton shown at the bar's right
     end while anything is tucked
   - :separator-class - the style class of separator children

   That menu button's items whose :user-data is {:tucks id}, id a child's,
   show while that child is tucked; the rest always show, but for separators at either end
   or next to one another. The child whose :h-box/hgrow is :always takes the
   spare width. The bar's -fx-spacing and padding come from its CSS."
  (:require [cljfx.composite :as composite]
            [cljfx.fx.h-box :as fx.h-box])
  (:import [javafx.event Event EventHandler]
           [javafx.geometry Insets]
           [javafx.scene Node]
           [javafx.scene.control MenuButton MenuItem SeparatorMenuItem]
           [javafx.scene.layout HBox Priority]))

(defn- shown-of
  [children tucked overflow?]
  (let [n (count children)
        shows? (fn [i]
                 (let [{:keys [role id]} (children i)]
                   (case role
                     :item (not (contains? tucked id))
                     :overflow overflow?
                     :spacer true
                     :separator false)))]
    (mapv (fn [i]
            (if (= :separator (:role (children i)))
              (boolean (some shows? (take-while #(= :item (:role (children %))) (range (inc i) n))))
              (shows? i)))
          (range n))))

(defn- row-width
  [children shown widths gap]
  (let [kept (filterv #(and (shown %) (not= :spacer (:role (children %)))) (range (count children)))]
    (+ (reduce + 0.0 (map widths kept))
       (* (double gap) (max 0 (dec (count kept)))))))

(defn- slack
  [children shown ids]
  (reduce + 0.0 (keep (fn [i]
                        (let [{:keys [id pref] lo :min} (children i)]
                          (when (and (shown i) (contains? ids id)) (max 0.0 (- (double pref) (double lo))))))
                      (range (count children)))))

(defn- shrink
  [children shown widths excess order]
  (first (reduce (fn [[widths excess] i]
                   (let [{:keys [role] lo :min} (children i)
                         give (if (and (pos? excess) (shown i) (= :item role))
                                (min excess (max 0.0 (- (double (widths i)) (double lo))))
                                0.0)]
                     [(update widths i - give) (- excess give)]))
                 [widths excess]
                 order)))

(defn row-plan
  "What a tuck-bar shows. children: one map a child, {:id :role :pref :min},
   :role :item, :separator, :spacer or :overflow, :pref already within the
   child's min and max. A separator shows while an item after it, before the
   next non-item, shows. gap: the space between two shown children (none
   around the spacer). avail: the width to fill. tuck-order and give-first:
   as the bar's :user-data has them.

   The :give-first items shrink toward their :min first; when that's not
   enough, items tuck in :tuck-order, and the overflow shows, until the row
   fits; then any item whose :min is under its :pref shrinks, the give-first
   ones first. Returns {:tucked #{id} :shown [bool] :widths [px] :width px},
   :shown and :widths one a child, :width the row's."
  [{:keys [children gap avail tuck-order give-first]}]
  (let [prefs (mapv #(double (:pref %)) children)
        give (set give-first)
        room? #(<= (- (row-width children % prefs gap) (slack children % give)) avail)
        all (shown-of children #{} false)
        [tucked shown] (if (room? all)
                         [#{} all]
                         (loop [tucked #{} [id & more] (filter (set (map :id children)) tuck-order)]
                           (let [s (shown-of children tucked true)]
                             (if (or (nil? id) (room? s))
                               [tucked s]
                               (recur (conj tucked id) more)))))
        idx (range (count children))
        order (concat (filter #(give (:id (children %))) idx) (remove #(give (:id (children %))) idx))
        widths (shrink children shown prefs (- (row-width children shown prefs gap) avail) order)]
    {:tucked tucked :shown shown :widths widths :width (row-width children shown widths gap)}))

(defn- role
  [{:keys [overflow-id separator-class]} ^Node n]
  (cond (= overflow-id (.getId n)) :overflow
        (= Priority/ALWAYS (HBox/getHgrow n)) :spacer
        (.contains (.getStyleClass n) separator-class) :separator
        :else :item))

(defn- measured-children
  [^HBox bar]
  (let [cfg (.getUserData bar)]
    (mapv (fn [^Node n]
            (let [lo (.snapSizeX bar (.minWidth n -1.0))]
              {:id (.getId n)
               :role (role cfg n)
               :min lo
               :pref (max lo (.snapSizeX bar (min (.maxWidth n -1.0) (.prefWidth n -1.0))))}))
          (.getChildren bar))))

(defn- plan
  [^HBox bar avail]
  (let [{:keys [tuck-order give-first]} (.getUserData bar)]
    (row-plan {:children (measured-children bar)
               :gap (.snapSpaceX bar (.getSpacing bar))
               :avail avail
               :tuck-order tuck-order
               :give-first give-first})))

(defn- horizontal-insets
  ^double [^HBox bar]
  (let [^Insets insets (.getInsets bar)]
    (+ (.getLeft insets) (.getRight insets))))

(defn- tidy-separators!
  [items]
  (let [vis (filterv #(.isVisible ^MenuItem %) items)
        sep? #(instance? SeparatorMenuItem %)]
    (doseq [i (range (count vis))
            :when (and (sep? (vis i))
                       (or (zero? i) (sep? (vis (dec i))) (every? sep? (subvec vis (inc i)))))]
      (.setVisible ^MenuItem (vis i) false))))

(defn- sync-menu!
  [^HBox bar]
  (when-let [^MenuButton button (some #(when (= (:overflow-id (.getUserData bar)) (.getId ^Node %)) %)
                                      (.getChildren bar))]
    (let [tucked (.get (.getProperties bar) ::tucked)
          items (vec (.getItems button))]
      (doseq [^MenuItem it items
              :let [unit (:tucks (.getUserData it))]]
        (.setVisible it (or (instance? SeparatorMenuItem it)
                            (nil? unit)
                            (contains? tucked unit))))
      (tidy-separators! items)
      button)))

(def ^:private on-overflow-showing
  (reify EventHandler
    (handle [_ e]
      (sync-menu! (.getParent ^Node (.getSource ^Event e))))))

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
        avail (- (.getWidth bar) (horizontal-insets bar))
        {:keys [tucked shown widths width]} (plan bar avail)
        roles (mapv #(role (.getUserData bar) %) nodes)
        spare (max 0.0 (- avail (double width)))
        gap (.snapSpaceX bar (.getSpacing bar))]
    (.put (.getProperties bar) ::tucked tucked)
    (loop [i 0 x (.getLeft (.getInsets bar))]
      (when (< i (count nodes))
        (.setVisible ^Node (nodes i) (shown i))
        (cond
          (not (shown i)) (recur (inc i) x)
          (= :spacer (roles i)) (recur (inc i) (+ x spare))
          :else (do (place! bar (nodes i) x (widths i))
                    (recur (inc i) (+ x (double (widths i)) gap))))))
    (when-let [^MenuButton button (sync-menu! bar)]
      (.setOnShowing button on-overflow-showing))))

(defn- tucked-min-width
  ^double [^HBox bar]
  (+ (horizontal-insets bar) (double (:width (plan bar 0.0)))))

(defn- full-pref-width
  ^double [^HBox bar]
  (+ (horizontal-insets bar) (double (:width (plan bar Double/POSITIVE_INFINITY)))))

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
                (tucked-min-width this))
              (computePrefWidth [_height]
                (full-pref-width this))))}))
