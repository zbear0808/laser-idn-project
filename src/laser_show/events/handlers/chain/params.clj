(ns laser-show.events.handlers.chain.params
  "The chain events' parameter handlers: curves, spatial, scale, a Grid
   Warp's mesh, a param's value, text and colour, a place list's and a
   Reroute table's edits, and an effect's UI mode."
  (:require
   [clojure.tools.logging :as log]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.curves :as curves]
   [laser-show.animation.presets :as presets]
   [laser-show.animation.text :as text]
   [laser-show.animation.warp :as warp]
   [laser-show.common.util :as u]
   [laser-show.events.helpers :as h]
   [laser-show.common.text :as phrases]
   [laser-show.events.handlers.chain.helpers :as chain-helpers]
   [laser-show.routing.zone-patterns :as zone-patterns]))

(defn- params-path [config effect-path]
  (u/concatv (:items-path config) effect-path [:params]))

(defn- curve-path [config effect-path channel]
  (conj (params-path config effect-path) (keyword (str (name channel) "-curve-points"))))

(defn- corner? [points idx]
  (or (= idx 0) (= idx (dec (count points)))))

(defn handle-add-curve-point
  "Adds [x y] (0..1) to channel's curve of the effect at effect-path in
   config's items, kept sorted by x."
  [state config {:keys [effect-path channel x y]}]
  (let [path (curve-path config effect-path channel)]
    (assoc-in state path (->> (conj (get-in state path curves/identity-points) [(double x) (double y)])
                              (sort-by first)
                              vec))))

(defn handle-update-curve-point
  "Moves the curve point at :point-idx, or with :point the first point equal
   to it ([x y]; none: no change), re-sorted by x. A corner point (first or
   last) moves only in y."
  [state config {:keys [effect-path channel point-idx point x y] :as event}]
  (let [path (curve-path config effect-path channel)
        points (get-in state path curves/identity-points)
        idx (if (contains? event :point)
              (u/index-where #(= point %) points)
              point-idx)]
    (if idx
      (let [moved (if (corner? points idx)
                    [(first (nth points idx [0.0 0.0])) (double y)]
                    [(double x) (double y)])]
        (assoc-in state path (vec (sort-by first (assoc points idx moved)))))
      state)))

(defn handle-remove-curve-point
  "Removes the curve point at point-idx; a corner point (first or last)
   stays."
  [state config {:keys [effect-path channel point-idx]}]
  (let [path (curve-path config effect-path channel)
        points (get-in state path curves/identity-points)]
    (if (corner? points point-idx)
      state
      (assoc-in state path (u/remove-at points point-idx)))))

(declare ui-mode-key)

(defn handle-set-active-curve-channel
  "Sets the curve editor's active channel (:tab-id, :r :g or :b) in config's
   UI state, under the effect's ui-mode-key."
  [state config {:keys [tab-id] :as event}]
  (assoc-in state (conj (:ui-path config) :ui-modes (ui-mode-key event) :active-curve-channel) tab-id))

(defn handle-update-spatial-params
  "Sets the x and y params param-map names for point-id ({point-id {:x k :y
   k}}) on the effect at effect-path; unchanged when point-id isn't in it."
  [state config {:keys [effect-path point-id x y param-map]}]
  (if-let [{x-key :x y-key :y} (get param-map point-id)]
    (let [path (params-path config effect-path)]
      (-> state
          (assoc-in (conj path x-key) x)
          (assoc-in (conj path y-key) y)))
    state))

(defn handle-update-scale-params
  "Sets :x-scale and :y-scale on the effect at effect-path."
  [state config {:keys [effect-path x-scale y-scale]}]
  (let [path (params-path config effect-path)]
    (-> state
        (assoc-in (conj path :x-scale) x-scale)
        (assoc-in (conj path :y-scale) y-scale))))

(defn- mesh-path
  [state config effect-path param-key]
  (when (map? (get-in state (u/concatv (:items-path config) effect-path)))
    (conj (params-path config effect-path) param-key)))

(defn handle-update-mesh-node
  "Moves node point-id, [i j] (column i of row j, from the bottom), of the
   mesh param-key of the effect at effect-path to x, y, each held to -1..1; the
   saved mesh is read as warp/read-mesh reads it. Unchanged for a coordinate
   that isn't finite or a node not in the mesh."
  [state config {:keys [effect-path param-key point-id x y]}]
  (let [path (mesh-path state config effect-path param-key)
        {:keys [cols rows] :as mesh} (warp/read-mesh (some->> path (get-in state)))
        [i j] (when (and (vector? point-id) (= 2 (count point-id))) point-id)
        x (cue-timing/finite x)
        y (cue-timing/finite y)]
    (if (and path x y (int? i) (int? j) (< -1 (long i) (long cols)) (< -1 (long j) (long rows)))
      (assoc-in state path (assoc-in mesh [:points (+ (* (long j) (long cols)) (long i))]
                                     [(Math/clamp (double x) -1.0 1.0) (Math/clamp (double y) -1.0 1.0)]))
      state)))

(defn handle-set-mesh-size
  "Sets the :axis (:cols or :rows) of the mesh param-key of the effect at
   effect-path to its spinner's :fx/event, rounded and held to
   2..9, resampled so it warps as before (warp/resample-mesh). Unchanged
   for the same size, another axis or a size that isn't a finite number."
  [state config {:keys [effect-path param-key axis] :as event}]
  (let [path (mesh-path state config effect-path param-key)
        mesh (warp/read-mesh (some->> path (get-in state)))
        size (when-let [d (cue-timing/finite (:fx/event event))]
               (Math/clamp (Math/round (double d)) (long warp/mesh-min-size) (long warp/mesh-max-size)))
        resized (when (and size (contains? #{:cols :rows} axis)) (assoc mesh axis size))]
    (if (and path resized (not= resized mesh))
      (assoc-in state path (warp/resample-mesh mesh (:cols resized) (:rows resized)))
      state)))

(defn handle-reset-params
  "Sets each param of defaults-map ({param-key default}) on the effect at
   effect-path."
  [state config {:keys [effect-path defaults-map]}]
  (let [path (params-path config effect-path)]
    (reduce (fn [s [k v]] (assoc-in s (conj path k) v)) state defaults-map)))

(defn set-clamp-after [state {:keys [items-path]} {:keys [effect-path effect-instance-id value]}]
  (let [path (into items-path effect-path)
        effect (get-in state path)]
    (if (and (boolean? value) (= effect-instance-id (:id effect))
             (:transforms-xy? (effects/get-effect (:effect-id effect))))
      (assoc-in state (conj path :clamp-after?) value)
      state)))

(declare param-spec param-value text-spec?)

(defn handle-update-param
  "Sets :param-key of the effect at :effect-path from :value or :fx/event,
   as param-value holds it (an :int's 25.6 is 26, a Text item's text folded);
   a value it refuses changes nothing."
  [state config {:keys [effect-path param-key] :as event}]
  (let [spec (param-spec state config effect-path param-key)
        value (param-value spec (h/first-some (:fx/event event) (:value event)))
        items-path (:items-path config)
        items-vec (vec (get-in state items-path []))]
    (if (and (nil? value) (text-spec? spec))
      state
      (assoc-in state items-path (assoc-in items-vec (conj (vec effect-path) :params param-key) value)))))

(defn handle-edit-ref-table
  "A Reroute table's :edit (zone-patterns/edit-table) applied to the table
   the effect at :effect-path has now, so two edits of one render both land."
  [state config {:keys [effect-path param-key edit]}]
  (let [items-path (:items-path config)
        items-vec (vec (get-in state items-path []))]
    (if (map? (get-in items-vec (vec effect-path)))
      (assoc-in state items-path (update-in items-vec (conj (vec effect-path) :params param-key) zone-patterns/edit-table edit))
      state)))

(defn handle-edit-ref-list
  "A place list's :edit (zone-patterns/edit-place-list) on the list the effect has now,
   so two edits of one render both land."
  [state config {:keys [effect-path param-key edit]}]
  (let [items-path (:items-path config)
        items-vec (vec (get-in state items-path []))
        path (conj (vec effect-path) :params param-key)]
    (if (map? (get-in items-vec (vec effect-path)))
      (let [refs (zone-patterns/place-list (get-in items-vec path) (:default (param-spec state config effect-path param-key)))]
        (assoc-in state items-path (assoc-in items-vec path (zone-patterns/edit-place-list refs edit))))
      state)))

(defn handle-update-param-from-text
  "Sets :param-key from its text field's :text (phrases/parse-number-text with
   :min, :max, :is-int?); unchanged when it isn't a number."
  [state config {:keys [effect-path param-key min max is-int? text]}]
  (if-some [number (phrases/parse-number-text text min max is-int?)]
    (let [items-path (:items-path config)
          items-vec (vec (get-in state items-path []))
          updated-items (assoc-in items-vec (conj (vec effect-path) :params param-key) number)]
      (assoc-in state items-path updated-items))
    state))

(defn- item-parameters
  [item]
  (cond
    (:effect-id item) (:parameters (effects/get-effect (:effect-id item)))
    (:preset-id item) (:parameters (presets/presets-by-id (:preset-id item)))))

(defn item-param-spec
  "The definition of item's param-key: an effect's from the effect
   registry, a cue item's or a clip's from its preset; nil when there is no
   such definition or parameter."
  [item param-key]
  (u/seek #(= param-key (:key %)) (item-parameters item)))

(defn param-spec
  "The definition of param-key for the item at effect-path (a path under
   config's :items-path, item-param-spec); nil when there is no such item,
   definition or parameter."
  [state config effect-path param-key]
  (item-param-spec (get-in state (into (:items-path config) effect-path)) param-key))

(defn- text-spec?
  [spec]
  (and (= :text (:type spec)) (some? (:max-length spec))))

(defn param-value
  "value as spec's param holds it: an :int's finite number rounded to a
   long, a Text item's text folded as the font draws it (nil for a non-string),
   else as it is."
  [spec value]
  (cond
    (and (= :int (:type spec)) (cue-timing/finite value)) (Math/round (double value))
    (text-spec? spec) (text/fold-text value (:max-length spec))
    :else value))

(defn numeric-spec?
  "Does a parameter of spec hold a number: :float or :int, or no :type (a
   slider, as the editors show it)?"
  [spec]
  (contains? #{:float :int} (:type spec :float)))

(defn color-value
  "The colour a colour edit sets: its :color [r g b], each finite, clamped to
   0..1; nil for anything else (the picker's ActionEvent)."
  [event]
  (let [c (:color event)]
    (when (and (vector? c) (= 3 (count c)) (every? cue-timing/finite c))
      (mapv #(Math/clamp (double %) 0.0 1.0) c))))

(defn write-color
  "state with the item at path given rgb (0..1) as its :red, :green and :blue
   params; unchanged without rgb or an item there."
  [state config path rgb]
  (let [items-path (:items-path config)
        items-vec (vec (get-in state items-path []))
        path (vec path)
        params-path (conj path :params)]
    (if-let [[red green blue] (when (and (seq path) (map? (get-in items-vec path))) rgb)]
      (do (log/debug "write-color: path=" path "rgb=" [red green blue])
          (assoc-in state items-path (-> items-vec
                                         (assoc-in (conj params-path :red) red)
                                         (assoc-in (conj params-path :green) green)
                                         (assoc-in (conj params-path :blue) blue))))
      state)))

(defn handle-update-color-param
  "Writes the event's :color (color-value) to the effect it names by
   instance, where it is now; unchanged without a colour or once it is gone.
   A cue item's own colour is :cue-chain/update-preset-color."
  [state config event]
  (if-let [path (chain-helpers/resolve-effect-instance-path state event)]
    (write-color state config path (color-value event))
    state))

(defn ui-mode-key
  "The key an effect's UI modes are kept under: its :effect-instance-id, so
   a mode follows its effect through a reorder; else its :effect-path."
  [{:keys [effect-instance-id effect-path]}]
  (if (some? effect-instance-id) effect-instance-id effect-path))

(defn handle-set-ui-mode
  "Set visual/numeric mode for effect parameter UI.
   k is the key the effect's modes are kept under (ui-mode-key), mode
   :visual or :numeric."
  [state config k mode]
  (assoc-in state (conj (:ui-path config) :ui-modes k) mode))
