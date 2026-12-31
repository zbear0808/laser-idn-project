(ns laser-show.state.panels
  "The side panels a user resizes and hides: each one's default size and limits, where it
   sits in its window, its layout, and what a drag of its edge does; and the parts that only
   fold, which have no size. What the user changed is {panel-id {:size n :hidden? bool}}, at [:config :window :panels]. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(def ^:const edge-px
  "The room a panel's edge takes between it and its neighbour, px."
  2.0)

(def ^:const grab-px
  "How wide the edge is to the mouse, px: it lies over both sides."
  8.0)

(def specs
  "Each panel's :title (none: can't be hidden), size, limits and the :leave its neighbour
   keeps, px or with :unit :fraction shares (no :unit: it only folds); the panel it is
   :inside; and whether its slow neighbour gets its final size as a slide starts."
  {:main/preview {:title "preview" :unit :fraction :default 0.35 :min 160.0 :max 4000.0 :leave 560.0}
   :main/files {:title "file browser" :unit :px :default 230.0 :min 180.0 :max 520.0 :leave 320.0 :hidden? true}
   :projectors/inspector {:title "inspector" :unit :px :default 430.0 :min 120.0 :max 2000.0 :leave 0.0}
   :projectors/settings {:title "laser settings" :unit :px :default 346.0 :min 280.0 :max 520.0 :leave 540.0
                         :inside :projectors/inspector}
   :projectors/calibration {:unit :px :default 294.0 :min 240.0 :max 480.0 :leave 290.0}
   :zones/groups {:title "groups" :unit :px :default 230.0 :min 160.0 :max 420.0 :leave 400.0}
   :zones/details {:title "details" :unit :px :default 260.0 :min 200.0 :max 480.0 :leave 200.0}
   :vibes/list {:title "vibe list" :unit :px :default 310.0 :min 220.0 :max 480.0 :leave 420.0}
   :cue-chain/chain {:title "cue chain" :unit :px :default 280.0 :min 220.0 :max 480.0 :leave 560.0}
   :cue-chain/items {:unit :px :default 300.0 :min 140.0 :max 900.0 :leave 140.0}
   :effect-chain/chain {:title "chain" :unit :px :default 320.0 :min 220.0 :max 520.0 :leave 360.0}
   :timeline/browser {:title "browser" :unit :px :default 280.0 :min 200.0 :max 520.0 :leave 480.0 :hidden? true
                      :rest-jumps? true}
   :timeline/detail {:title "detail panel" :unit :px :default 300.0 :min 160.0 :max 600.0 :leave 150.0
                     :rest-jumps? true}
   :timeline/inspector {:unit :px :default 300.0 :min 240.0 :max 520.0 :leave 300.0}
   :timeline/preset {:title "preset settings" :hidden? true}
   :timeline/preview {:title "preview" :unit :px :default 300.0 :min 180.0 :max 900.0 :leave 320.0
                      :inside :timeline/detail}})

(def places
  "The panels a shortcut or button hides, by the side they are on: each main tab's, by its
   tab id, and each editor window's, by its dialog id."
  {:grid {:left :main/files :right :main/preview}
   :perform {:right :main/preview}
   :shows {:right :main/preview}
   :effects {:left :main/files :right :main/preview}
   :vibes {:left :vibes/list}
   :projectors {:left :projectors/settings :bottom :projectors/inspector}
   :zones {:left :zones/groups :right :zones/details}
   :cue-chain-editor {:left :cue-chain/chain}
   :effect-chain-editor {:left :effect-chain/chain}
   :timeline-cue-editor {:left :timeline/browser :bottom :timeline/detail :right :timeline/preview}})

(defn key-slot
  "The side of place whose panel a key press shows or hides, or nil. A press is {:code
   :shortcut? :alt? :shift?}. The timeline editor's own keys come first: Shortcut+J there
   consolidates, and Shortcut+Alt+B is the browser, Shortcut+Alt+V the preview."
  [place {:keys [code shortcut? alt? shift?]}]
  (when (and shortcut? (not shift?))
    (if (= :timeline-cue-editor place)
      (cond (= :b code) :left
            (and alt? (= :digit3 code)) :bottom
            (and alt? (= :v code)) :right)
      (cond (= :b code) (if alt? :right :left)
            (and (= :j code) (not alt?)) :bottom))))

(defn panel
  "Panel id as panels has it: {:size n-or-nil :hidden? bool}, no :size while it has its
   default one."
  [panels id]
  (let [{:keys [size hidden?]} (get panels id)]
    {:size size
     :hidden? (if (some? hidden?) hidden? (true? (get-in specs [id :hidden?])))}))

(defn shown?
  "Whether panel id shows: it isn't hidden, nor is the panel it is in."
  [panels id]
  (let [{:keys [inside]} (specs id)]
    (and (not (:hidden? (panel panels id)))
         (or (nil? inside) (shown? panels inside)))))

(defn saved-size
  "n as a :size panel id can have, inside its limits; nil when it isn't one."
  [id n]
  (let [{:keys [unit] lo :min hi :max} (specs id)]
    (when-let [n (and unit (cue-timing/finite n))]
      (case unit
        :fraction (when (< 0.0 (double n) 1.0) (double n))
        :px (when (pos? (double n)) (Math/clamp (double n) (double lo) (double hi)))))))

(defn with-size
  "panels with panel id sized n, or as they were when n is no size."
  [panels id n]
  (if-let [size (saved-size id n)]
    (assoc-in panels [id :size] size)
    panels))

(defn with-default-size
  "panels with panel id back at its default size."
  [panels id]
  (let [more (dissoc (get panels id) :size)]
    (if (seq more) (assoc panels id more) (dissoc panels id))))

(defn with-shown
  "panels with panel id shown, and the panel it is in; or, with show? false, id hidden.
   One that can't be hidden never is."
  [panels id show?]
  (let [{:keys [title inside]} (specs id)]
    (cond-> panels
      (and title (= show? (:hidden? (panel panels id)))) (assoc-in [id :hidden?] (not show?))
      (and inside show?) (with-shown inside true))))

(defn from-saved
  "The panels a settings file holds: only the known ones, each with the size and the
   :hidden? that are ones."
  [saved]
  (when (map? saved)
    (reduce (fn [panels id]
              (let [{:keys [size hidden?] :as entry} (get saved id)]
                (cond-> panels
                  (map? entry) (with-size id size)
                  (and (map? entry) (boolean? hidden?)) (with-shown id (not hidden?)))))
            {}
            (keys specs))))

(defn- limits
  [{:keys [leave] lo :min hi :max} total {:keys [rest-min rest-max]}]
  (let [room (- (double total) edge-px)
        lo (double lo)
        hi (max lo (min (double hi) (- room (max (double leave) (double rest-min)))))
        lo (max lo (- room (double rest-max)))]
    [lo (max lo hi) (max 0.0 room)]))

(def unbounded
  "The neighbour's own limits, for one that has none."
  {:rest-min 0.0 :rest-max Double/POSITIVE_INFINITY})

(defn panel-px
  "How big a panel of spec is in total px, with its :size stored (nil: its :default)
   and its neighbour's own limits, px."
  ^double [{:keys [unit default] :as spec} size total neighbour]
  (let [[lo hi room] (limits spec total neighbour)
        wanted (double (if (some? size) size default))
        wanted (if (= :fraction unit) (* wanted (double total)) wanted)]
    (min (double room) (Math/clamp wanted (double lo) (double hi)))))

(defn layout
  "Where a panel px big sits on side of total px, shown of it (0 hidden to 1) slid in,
   its neighbour making room for given of it: the start and size of :panel, :handle and
   :rest along the way it slides."
  [side px total shown given]
  (let [handle (fn [line] [(- (double line) (/ (- grab-px edge-px) 2.0)) grab-px])
        whole (+ (double px) edge-px)
        total (double total)
        in (* (double shown) whole)
        room (* (double given) whole)
        rest-size (max 0.0 (- total room))]
    (if (contains? #{:left :top} side)
      {:panel [(- in whole) px] :handle (handle (- in edge-px)) :rest [room rest-size]}
      {:panel [(+ (- total in) edge-px) px] :handle (handle (- total in)) :rest [0.0 rest-size]})))

(defn drag
  "The px a panel start px big gets when its edge is dragged by delta px, towards its
   neighbour positive; nil when that hides it, under half its smallest size."
  [{:keys [title] lo :min :as spec} start delta total neighbour]
  (let [wanted (+ (double start) (double delta))
        [low high] (limits spec total neighbour)]
    (when-not (and title (< wanted (/ (double lo) 2.0)))
      (Math/clamp wanted (double low) (double high)))))

(defn stored-size
  "px of total as panel id's :size counts it."
  [id px total]
  (saved-size id (if (= :fraction (:unit (specs id))) (/ (double px) (double total)) px)))
