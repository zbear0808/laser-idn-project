(ns laser-show.views.components.safety-editor
  "The projector panel's safety zone editor: a canvas (output coordinates -1..1 after
   calibration, Y up) with the scan limit and blocked areas to drag, their numbers to
   type, and add, remove, copy, mirror and reset. A drag or field sends only what it
   moves, set in the zone stored then; a drag that would widen a live projector's area
   asks on release."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.safety :as safety]
            [laser-show.common.util :as u]
            [laser-show.css.canvas :as cc]
            [laser-show.events.safety-guard :as guard]
            [laser-show.routing.rig :as rig]
            [laser-show.subs :as subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.input KeyCode]))

(def ^:const canvas-size 260)
(def ^:private ^:const margin 10.0)
(def ^:private ^:const min-limit 0.05)
(def ^:private ^:const min-blocked 0.01)
(def ^:private ^:const grab-px 7.0)

(defn- span ^double [] (- (double canvas-size) (* 2.0 margin)))
(defn- ->px ^double [x] (+ margin (* (/ (+ (double x) 1.0) 2.0) (span))))
(defn- ->py ^double [y] (+ margin (* (/ (- 1.0 (double y)) 2.0) (span))))
(defn- <-px ^double [px] (- (* 2.0 (/ (- (double px) margin) (span))) 1.0))
(defn- <-py ^double [py] (- 1.0 (* 2.0 (/ (- (double py) margin) (span)))))
(defn- clamp1 ^double [v] (Math/clamp (double v) -1.0 1.0))

(defn- near-edges
  [[x0 y0 x1 y1] px py]
  (let [l (->px x0) r (->px x1) t (->py y1) b (->py y0)
        within-y? (<= (- t grab-px) py (+ b grab-px))
        within-x? (<= (- l grab-px) px (+ r grab-px))]
    (cond-> #{}
      (and within-y? (< (Math/abs (- px l)) grab-px)) (conj :x0)
      (and within-y? (< (Math/abs (- px r)) grab-px)) (conj :x1)
      (and within-x? (< (Math/abs (- py b)) grab-px)) (conj :y0)
      (and within-x? (< (Math/abs (- py t)) grab-px)) (conj :y1))))

(defn- hit
  [{:keys [limit blocked]} px py]
  (let [x (<-px px) y (<-py py)]
    (or (some (fn [i]
                (let [r (nth blocked i)
                      edges (near-edges r px py)]
                  (cond
                    (seq edges) [:blocked i edges]
                    (let [[x0 y0 x1 y1] r] (and (<= x0 x x1) (<= y0 y y1))) [:blocked i :move])))
              (reverse (range (count blocked))))
        (let [edges (near-edges limit px py)]
          (when (seq edges) [:limit edges])))))

(defn- move-edges
  [[x0 y0 x1 y1] edges x y min-size]
  (let [x (clamp1 x) y (clamp1 y)]
    [(if (:x0 edges) (min x (- x1 min-size)) x0)
     (if (:y0 edges) (min y (- y1 min-size)) y0)
     (if (:x1 edges) (max x (+ x0 min-size)) x1)
     (if (:y1 edges) (max y (+ y0 min-size)) y1)]))

(defn- move-rect
  [[x0 y0 x1 y1] dx dy]
  (let [dx (max (- -1.0 x0) (min (- 1.0 x1) dx))
        dy (max (- -1.0 y0) (min (- 1.0 y1) dy))]
    [(+ x0 dx) (+ y0 dy) (+ x1 dx) (+ y1 dy)]))

(defn- dragged
  [zone grabbed [sx sy] [x y]]
  (case (first grabbed)
    :limit (update zone :limit move-edges (second grabbed) x y min-limit)
    :blocked (let [[_ i what] grabbed]
               (update-in zone [:blocked i]
                          (fn [r]
                            (if (= :move what)
                              (move-rect r (- x sx) (- y sy))
                              (move-edges r what x y min-blocked)))))
    zone))

(def ^:private edge-index {:x0 0 :y0 1 :x1 2 :y1 3})

(defn- drag-intent
  [projector-id grabbed moved row-version]
  (let [[what a b] grabbed
        [path edges] (if (= :limit what) [[:limit] a] [[:blocked a] b])
        rect (get-in moved path)
        ks (if (= :move edges) [0 1 2 3] (map edge-index edges))]
    (cond-> {:event/type :projectors/drag-safety
             :projector-id projector-id
             :path path
             :coordinates (into {} (map (fn [k] [k (clamp1 (nth rect k))])) ks)}
      (= :blocked what) (assoc :row-version row-version))))

(defn- drag-step
  [stored {:keys [grabbed start from rows]} projector-id live? at]
  (let [moved (dragged from grabbed start at)
        intent (drag-intent projector-id grabbed moved rows)
        new (or (guard/zone-with-coordinates stored (:path intent) (:coordinates intent)) moved)
        widening? (and live? (safety/widens? stored new))]
    {:preview-value new
     :drag-updates {:widening? widening? :last intent}
     :dispatch (when-not widening? intent)}))

(defn- stroke-rect! [^GraphicsContext gc [x0 y0 x1 y1]]
  (.strokeRect gc (->px x0) (->py y1) (- (->px x1) (->px x0)) (- (->py y0) (->py y1))))

(defn- fill-rect! [^GraphicsContext gc [x0 y0 x1 y1]]
  (.fillRect gc (->px x0) (->py y1) (- (->px x1) (->px x0)) (- (->py y0) (->py y1))))

(defn- hatch! [^GraphicsContext gc [x0 y0 x1 y1]]
  (let [l (->px x0) r (->px x1) t (->py y1) b (->py y0)]
    (.save gc)
    (.beginPath gc)
    (.rect gc l t (- r l) (- b t))
    (.clip gc)
    (doseq [k (range (- (- b t)) (- r l) 8.0)]
      (.strokeLine gc (+ l k) b (+ l k (- b t)) t))
    (.restore gc)))

(defn- render! [stored ^Canvas canvas zone drag]
  (let [gc (.getGraphicsContext2D canvas)
        size (double canvas-size)
        {:keys [limit blocked]} zone
        widening? (:widening? drag)]
    (.setFill gc cc/safety-bg)
    (.fillRect gc 0 0 size size)
    (.setStroke gc cc/safety-frame)
    (.setLineWidth gc 1.0)
    (.setLineDashes gc nil)
    (stroke-rect! gc [-1 -1 1 1])
    (.strokeLine gc (->px 0) (->py -1) (->px 0) (->py 1))
    (.strokeLine gc (->px -1) (->py 0) (->px 1) (->py 0))
    (.setFill gc cc/safety-limit-fill)
    (fill-rect! gc limit)
    (.setStroke gc cc/safety-limit)
    (.setLineWidth gc 2.0)
    (when widening? (.setLineDashes gc (double-array [6.0 4.0])))
    (stroke-rect! gc limit)
    (.setLineDashes gc nil)
    (doseq [[i r] (map-indexed vector blocked)]
      (.setFill gc cc/safety-blocked-fill)
      (fill-rect! gc r)
      (.setStroke gc cc/safety-blocked-hatch)
      (.setLineWidth gc 1.0)
      (hatch! gc r)
      (.setStroke gc cc/safety-blocked)
      (.setLineWidth gc (if (= i (second (:hover-id drag))) 2.5 1.5))
      (when widening? (.setLineDashes gc (double-array [6.0 4.0])))
      (stroke-rect! gc r)
      (.setLineDashes gc nil)
      (.setFill gc cc/safety-blocked-label)
      (.fillText gc (str (inc i)) (+ (->px (r 0)) 3.0) (- (->py (r 1)) 3.0)))
    (when widening?
      (.setStroke gc cc/safety-stored)
      (.setLineWidth gc 1.0)
      (stroke-rect! gc (:limit stored)))))

(defn- fmt [v] (format "%.2f" (double v)))

(defn- parse-coord [text]
  (try (let [v (Double/parseDouble (str/trim (str/replace text "," ".")))]
         (when (<= -1.0 v 1.0) v))
       (catch NumberFormatException _ nil)))

(defn- coord-field
  [{:keys [projector-id path value row-version id disable]}]
  {:fx/type commit-field/commit-field
   :id id
   :text (fmt value)
   :pref-width 50
   :disable disable
   :on-commit (fn [typed]
                (when-let [v (parse-coord typed)]
                  (cond-> {:event/type :projectors/set-safety-coordinate
                           :projector-id projector-id
                           :path path
                           :value v}
                    row-version (assoc :row-version row-version))))})

(defn- rect-row
  [{:keys [projector-id rect label base row-version editable? asking? id-prefix removable-index]}]
  (let [field (fn [k idx]
                (let [path (conj base idx)
                      value (nth rect idx)]
                  {:fx/type coord-field :fx/key [path row-version value editable? asking?]
                   :projector-id projector-id :path path :value value :row-version row-version
                   :disable (not editable?) :id (str id-prefix "-" k)}))
        text (fn [t] {:fx/type :label :text t :min-width :use-pref-size :style-class ["label-secondary"]})
        axis (fn [axis-name lo hi]
               {:fx/type :h-box
                :spacing 4
                :alignment :center-left
                :children [(text axis-name) lo (text "–") hi]})]
    {:fx/type :h-box
     :spacing 4
     :children (cond-> [{:fx/type :label :text label :min-width 54 :min-height 21 :style-class ["label-secondary"]}
                        {:fx/type :v-box
                         :spacing 4
                         :children [(axis "x" (field "x0" 0) (field "x1" 2))
                                    (axis "y" (field "y0" 1) (field "y1" 3))]}]
                 removable-index
                 (conj {:fx/type :button
                        :id (str "safety-remove-blocked-" removable-index)
                        :text "✕"
                        :min-width :use-pref-size
                        :style-class ["button" "compact"]
                        :tooltip {:fx/type :tooltip :text "Remove this blocked area"}
                        :on-action {:event/type :projectors/remove-blocked-area
                                    :projector-id projector-id
                                    :index removable-index
                                    :row-version row-version}}))}))

(defn- copy-menu
  [{:keys [id text projector-id others mirror? never-set?]}]
  {:fx/type :menu-button
   :id id
   :focus-traversable false
   :text text
   :min-width :use-pref-size
   :disable never-set?
   :tooltip {:fx/type :tooltip :text (if never-set? "Set this laser's zone first" text)}
   :style-class ["menu-button" "compact"]
   :items (u/concatv
                (for [{other :id other-name :name :as o} others
                      :let [audience? (rig/audience? o)]]
                  (cond-> {:fx/type :menu-item
                           :id (str id "-" (name other))
                           :text (cond-> (or other-name (name other)) audience? (str " · audience"))
                           :on-action {:event/type :projectors/copy-safety :from projector-id :to [other] :mirror? mirror?}}
                    audience? (assoc :style-class ["menu-item" "target-menu-audience"])))
                (when (< 1 (count others))
                  [{:fx/type :separator-menu-item}
                   {:fx/type :menu-item
                    :text "Every other projector"
                    :on-action {:event/type :projectors/copy-safety :from projector-id
                                :to (mapv :id others) :mirror? mirror?}}]))})

(defn safety-section
  "The SAFETY ZONE section for projector-id. Its numbers can be edited, and
   its zone dragged, only for a projector there is, with a zone that can be
   read; Reset replaces one that can't."
  [{:keys [fx/context projector-id]}]
  (let [projector (fx/sub-val context get-in [:projectors projector-id])
        stored (safety/readable (:safety projector))
        zone (or stored safety/default-safety)
        editable? (boolean (and projector stored))
        rows (fx/sub-val context get-in [:projector-ui :safety-versions :by-id projector-id :rows] 0)
        streaming? (fx/sub-val context get-in [:backend :streaming :running?])
        live? (guard/outputting? {:backend {:streaming {:running? streaming?}}
                                  :projectors {projector-id projector}}
                                 projector-id)
        asking? (fx/sub-ctx context subs/dialog-open? :confirm)
        others (filterv #(not= projector-id (:id %)) (fx/sub-ctx context projector-subs/projectors-list))
        full? (>= (count (:blocked zone)) 8)
        never-set? (boolean (and projector (not (rig/zone-set? projector))))]
    {:fx/type :v-box
     :id "safety-section"
     :spacing 6
     :children
     (filterv some?
              [{:fx/type :label :text "SAFETY ZONE" :style-class ["section-title"]}
               (when never-set?
                 {:fx/type :h-box
                  :spacing 8
                  :alignment :center-left
                  :children [{:fx/type :label :id "safety-never-set"
                              :text "Never set: it can draw anywhere it can reach."
                              :wrap-text true
                              :max-width 280
                              :min-height :use-pref-size
                              :style-class ["label" "text-warning"]}
                             {:fx/type :button
                              :id "safety-keep-whole-range"
                              :text "Keep the whole range"
                              :min-width :use-pref-size
                              :style-class ["button" "compact"]
                              :on-action {:event/type :projectors/accept-whole-range :projector-id projector-id}}]})
               (when-not stored
                 {:fx/type :label :id "safety-unreadable"
                  :text "This safety zone can't be read, so the projector stays dark. Reset it to draw a new one."
                  :wrap-text true :style-class ["label" "text-danger"]})
               {:fx/type :flow-pane
                :hgap 6
                :vgap 6
                :children (filterv some?
                                   [{:fx/type :button
                                     :id "safety-add-blocked-button"
                                     :text "+ Add blocked area"
                                     :min-width :use-pref-size
                                     :disable (or full? (nil? stored))
                                     :style-class ["button" "compact"]
                                     :on-action {:event/type :projectors/add-blocked-area
                                                 :projector-id projector-id}}
                                    (when full?
                                      {:fx/type :label :id "safety-full-note" :text "Up to 8 blocked areas"
                                       :style-class ["hint"]})
                                    {:fx/type :button
                                     :id "safety-reset-button"
                                     :text "Reset"
                                     :min-width :use-pref-size
                                     :disable (nil? projector)
                                     :style-class ["button" "compact"]
                                     :tooltip {:fx/type :tooltip :text "The whole range, nothing blocked"}
                                     :on-action {:event/type :projectors/reset-safety
                                                 :projector-id projector-id}}
                                    (when (and stored (seq others))
                                      {:fx/type copy-menu :id "safety-copy-menu" :text "Copy to…"
                                       :projector-id projector-id :others others :mirror? false :never-set? never-set?})
                                    (when (and stored (seq others))
                                      {:fx/type copy-menu :id "safety-mirror-menu" :text "Mirror to…"
                                       :projector-id projector-id :others others :mirror? true :never-set? never-set?})])}
               {:fx/type :flow-pane
                :hgap 12
                :vgap 8
                :children [{:fx/type ci/interactive-canvas
                            :id "safety-canvas"
                            :width canvas-size
                            :height canvas-size
                            :value zone
                            :cursor "default"
                            :focus-traversable? true
                            :render! (partial render! zone)
                            :on-hover (fn [x y value _]
                                        (let [h (hit value x y)]
                                          {:hover-id h
                                           :cursor (cond
                                                     (nil? h) "default"
                                                     (= :move (peek h)) "move"
                                                     :else "crosshair")}))
                            :on-press (fn [x y _ value _]
                                        (when-let [grabbed (and editable? (hit value x y))]
                                          {:drag-start true
                                           :drag-id grabbed
                                           :transaction-label "Change Safety Zone"
                                           :drag-updates {:grabbed grabbed :start [(<-px x) (<-py y)] :from value :rows rows}}))
                            :on-drag (fn [x y _ drag]
                                       (drag-step zone drag projector-id live? [(<-px x) (<-py y)]))
                            :on-release (fn [_ {:keys [widening? last]}]
                                          (when (and widening? last)
                                            {:dispatch last}))
                            :on-key (fn [^KeyCode key-code _ _ drag]
                                      (when (and (= KeyCode/ESCAPE key-code) (:dragging? drag))
                                        {:cancel-drag? true :consumed? true :drag-updates {:widening? false}}))}
                           {:fx/type :v-box
                            :spacing 12
                            :children [{:fx/type rect-row :projector-id projector-id :rect (:limit zone) :label "Limit"
                                        :base [:limit] :id-prefix "safety-limit" :editable? editable? :asking? asking?}
                                       {:fx/type :v-box
                                        :spacing 12
                                        :children (u/mapv-indexed (fn [i rect]
                                                                    {:fx/type rect-row :fx/key [:blocked i]
                                                                     :projector-id projector-id :rect rect
                                                                     :label (str "Blocked " (inc i))
                                                                     :base [:blocked i] :row-version rows :id-prefix (str "safety-blocked-" i)
                                                                     :editable? editable? :asking? asking? :removable-index i})
                                                                  (:blocked zone))}]}]}])}))
