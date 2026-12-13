(ns laser-show.events.handlers.chain.params
  "Parameter-related handlers for chain operations.
   
   Contains:
   - Effect parameter operations (curve, spatial, scale, rotation, zones)
   - Parameter update handlers (update-param, update-param-from-text, update-color-param,
     edit-ref-table)
   - UI mode operations (set-ui-mode)"
  (:require
   [clojure.tools.logging :as log]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.curves :as curves]
   [laser-show.animation.presets :as presets]
   [laser-show.animation.text :as text]
   [laser-show.common.util :as u]
   [laser-show.events.helpers :as h]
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
  "Update an effect parameter value.
   Extracts value from :value or :fx/event; a number for an :int parameter
   is stored as a whole one (param-value, by its definition: param-spec),
   so a slider's mid-drag 25.6 is 26, and a Text item's text as the font
   draws it; a value param-value refuses (nil) changes nothing.
   The event has :effect-path, :param-key, and :value or :fx/event; config
   has :items-path."
  [state config {:keys [effect-path param-key] :as event}]
  (let [spec (param-spec state config effect-path param-key)
        value (param-value spec (h/first-some (:fx/event event) (:value event)))
        items-path (:items-path config)
        items-vec (vec (get-in state items-path []))]
    (if (and (nil? value) (text-spec? spec))
      state
      (assoc-in state items-path (assoc-in items-vec (conj (vec effect-path) :params param-key) value)))))

(defn handle-edit-ref-table
  "A Reroute table's edit (routing.zone-patterns/edit-table), applied to
   the table the item at :effect-path has now under :param-key, so two
   edits sent from one render both land. The event has :effect-path,
   :param-key and :edit; config has :items-path."
  [state config {:keys [effect-path param-key edit]}]
  (let [items-path (:items-path config)
        items-vec (vec (get-in state items-path []))]
    (if (map? (get-in items-vec (vec effect-path)))
      (assoc-in state items-path (update-in items-vec (conj (vec effect-path) :params param-key) zone-patterns/edit-table edit))
      state)))

(defn handle-update-param-from-text
  "Update a parameter from its text field: the typed :text as a number
   (h/parse-number-text, with :min, :max and :is-int?).
   The event has :effect-path, :param-key, :min, :max, :is-int? and :text
   (the field reads it on the FX thread). Unchanged if the text isn't a
   number."
  [state config {:keys [effect-path param-key min max is-int? text]}]
  (if-some [number (h/parse-number-text text min max is-int?)]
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
  "value as a parameter of spec holds it: for an :int parameter a finite
   number rounded to a whole number, a long, as h/parse-number-text reads
   a typed one; for a Text item's text (text-spec?) a string as the font
   draws it (text/fold-text, at most its :max-length), and nil for
   anything else; any other value, or another parameter's, as it is.
   
   Examples: (param-value {:key :kpps :type :int} 25.6) => 26
             (param-value {:key :text :type :text :max-length 64} \"café\") => \"cafe\""
  [spec value]
  (cond
    (and (= :int (:type spec)) (h/finite-number? value)) (Math/round (double value))
    (text-spec? spec) (text/fold-text value (:max-length spec))
    :else value))

(defn numeric-spec?
  "Does a parameter of spec hold a number: :float or :int, or no :type (a
   slider, as the editors show it)?"
  [spec]
  (contains? #{:float :int} (:type spec :float)))

(defn color-value
  "The colour a colour edit sets: its :color, [red green blue] as the
   colour picker reads it on the FX thread (parameter-controls/color-picker),
   each a finite number, clamped to 0.0-1.0; nil for anything else, such
   as the picker's ActionEvent, which is never read here.
   
   Example: (color-value {:color [1.0 0.5 0.0]}) => [1.0 0.5 0.0]"
  [event]
  (let [c (:color event)]
    (when (and (vector? c) (= 3 (count c)) (every? h/finite-number? c))
      (mapv #(Math/clamp (double %) 0.0 1.0) c))))

(defn write-color
  "state with the item at path (a path under config's :items-path) given
   rgb, [red green blue] (color-value), as its :red, :green and :blue
   parameters: separate parameters for modulator support.
   
   NOTE: Uses NORMALIZED values (0.0-1.0), not 8-bit (0-255).
   All color effects in laser-show use normalized color values internally.
   Unchanged without rgb, or without an item at path."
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
  "Update the color parameters of the effect the event names by its
   instance (and owner), where that effect is now
   (chain-helpers/resolve-effect-instance-path), to the event's :color
   (color-value): write-color. A cue item's own colour, the preset
   editor's, is :cue-chain/update-preset-color (follow-up N10).
   The event has :domain, :entity-key, :effect-instance-id (and :owner-id
   for an owned effect) and :color [red green blue]. Unchanged without a
   colour, or once the effect is gone."
  [state config event]
  (if-let [path (chain-helpers/resolve-effect-instance-path state event)]
    (write-color state config path (color-value event))
    state))

(defn ui-mode-key
  "The key an effect's UI modes are kept under in its editor's :ui-modes
   (its visual or numeric mode, the RGB curves' channel): its instance's
   id, :effect-instance-id, which a reorder doesn't change, so a mode stays
   with its effect (follow-up N15); else, for an event that names none,
   its :effect-path. The editors read them by the same key.
   
   Example: (ui-mode-key {:effect-path [1] :effect-instance-id a}) => a"
  [{:keys [effect-instance-id effect-path]}]
  (if (some? effect-instance-id) effect-instance-id effect-path))

(defn handle-set-ui-mode
  "Set visual/numeric mode for effect parameter UI.
   k is the key the effect's modes are kept under (ui-mode-key), mode
   :visual or :numeric."
  [state config k mode]
  (assoc-in state (conj (:ui-path config) :ui-modes k) mode))
