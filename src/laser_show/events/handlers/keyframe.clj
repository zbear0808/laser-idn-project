(ns laser-show.events.handlers.keyframe
  "Event handlers for keyframe modulator operations.
   
   Keyframe modulators allow users to define parameter values at specific
   positions within a period, with automatic linear interpolation between
   keyframes. Unlike per-parameter modulators, keyframe modulators control
   all parameters of an effect at once.
   
   Data Model:
   Effect instances can have an optional :keyframe-modulator property:
   {:id #uuid \"...\"
    :effect-id :translate
    :params {:x 0.5 :y 0.3}  ;; Static base values
    :keyframe-modulator {:enabled? true
                         :period 4.0
                         :time-unit :beats
                         :loop-mode :loop
                         :selected-keyframe 0
                         :keyframes [{:position 0.0 :params {...}}
                                     {:position 0.5 :params {...}}
                                     {:position 1.0 :params {...}}]}}
   
   Events use :domain and :entity-key to locate the chain, and :effect-path
   to locate the effect within that chain; a keyframe's colour edit names
   its effect by its instance instead (:effect-instance-id, and :owner-id
   for an effect a cue item, a clip or a track owns:
   chain-helpers/resolve-effect-instance-path).
   
   DEBUG: Set log level to DEBUG for this namespace to see keyframe operations."
  (:require
   [clojure.tools.logging :as log]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.modulator-registry :as reg]
   [laser-show.events.helpers :as h]
   [laser-show.events.handlers.chain.helpers :as chain-helpers]
   [laser-show.events.handlers.chain.params :as params]))

(defn- get-keyframe-modulator-path
  [config effect-path]
  (into (:items-path config) (conj (vec effect-path) :keyframe-modulator)))

(defn- get-keyframe-modulator
  [state config effect-path]
  (get-in state (get-keyframe-modulator-path config effect-path)))

(defn- set-keyframe-modulator
  [state config effect-path keyframe-mod]
  (assoc-in state (get-keyframe-modulator-path config effect-path) keyframe-mod))

(defn- update-keyframe-modulator
  [state config effect-path f & args]
  (apply update-in state (get-keyframe-modulator-path config effect-path) f args))

(defn- get-effect-params
  [state config effect-path]
  (let [items-path (:items-path config)
        effect (get-in state (into items-path (vec effect-path)))]
    (:params effect {})))

(defn- sort-keyframes
  [keyframes]
  (vec (sort-by :position keyframes)))

(defn- create-default-keyframes
  [params]
  (let [interp (if (contains? params :target-zone) :step :linear)]
    [{:position 0.0 :params params :interpolation interp}
     {:position 1.0 :params params :interpolation interp}]))

(defn- clamp-position
  ^double [^double pos]
  (max 0.0 (min 1.0 pos)))

(defn- keyframe-index?
  [keyframe-mod idx]
  (and (int? idx) (< -1 idx (count (:keyframes keyframe-mod [])))))

(defn- normalize-param-value
  [value default]
  (if (reg/modulated? value)
    (reg/get-static-value value default)
    (or value default)))

(defn- normalize-params-for-keyframes
  [params]
  (into {}
        (map (fn [[k v]]
               [k (normalize-param-value v 0.0)]))
        params))

(defn- deactivate-all-modulators
  [params]
  (into {}
        (map (fn [[k v]]
               (if (reg/modulated? v)
                 [k (assoc v :active? false)]
                 [k v])))
        params))

(defn- get-effect-path-for-params
  [config effect-path]
  (into (:items-path config) (conj (vec effect-path) :params)))

(defn- update-effect-params
  [state config effect-path f & args]
  (apply update-in state (get-effect-path-for-params config effect-path) f args))

(defn handle-toggle-enabled
  "Toggle the enabled state of the keyframe modulator.
   If enabling and no keyframe modulator exists, initializes one with defaults.
   
   When enabling keyframes:
   - Normalizes params (extracts static values from any modulator configs)
   - Deactivates all per-param modulators (keyframes and modulators are mutually exclusive)
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - enabled?: New enabled state
   
   Returns: Updated state"
  [state config effect-path enabled?]
  (let [current-mod (get-keyframe-modulator state config effect-path)]
    (if (and enabled? (nil? current-mod))
      (let [params (get-effect-params state config effect-path)
            normalized-params (normalize-params-for-keyframes params)
            new-mod {:enabled? true
                     :driver :time
                     :period 4.0
                     :time-unit :beats
                     :loop-mode :loop
                     :edge-behavior :clamp
                     :selected-keyframe 0
                     :keyframes (create-default-keyframes normalized-params)}]
        (-> state
            (update-effect-params config effect-path deactivate-all-modulators)
            (set-keyframe-modulator config effect-path new-mod)))
      (if enabled?
        (-> state
            (update-effect-params config effect-path deactivate-all-modulators)
            (update-keyframe-modulator config effect-path assoc :enabled? enabled?))
        (-> state
            (update-keyframe-modulator config effect-path assoc :enabled? enabled?))))))

(defn handle-update-setting
  "Update a single keyframe modulator setting.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - setting-key: One of :period, :time-unit, :loop-mode
   - value: New value for the setting
   
   Returns: Updated state"
  [state config effect-path setting-key value]
  (-> state
      (update-keyframe-modulator config effect-path assoc setting-key value)))

(defn handle-select-keyframe
  "Select a keyframe for editing.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to select
   
   Returns: Updated state"
  [state config effect-path keyframe-idx]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)
        keyframes (:keyframes keyframe-mod [])
        selected-kf-params (when (and keyframe-idx (< keyframe-idx (count keyframes)))
                             (get-in keyframes [keyframe-idx :params]))]
    (log/info "KEYFRAME SELECT - idx:" keyframe-idx
              "total-keyframes:" (count keyframes)
              "selected-kf-params:" selected-kf-params)
    (update-keyframe-modulator state config effect-path
                               assoc :selected-keyframe keyframe-idx)))

(defn handle-add-keyframe
  "Add a new keyframe at the specified position.
   Interpolates params from surrounding keyframes, or uses provided params.
   New keyframes are created with :interpolation :linear by default.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - position: Position (0.0-1.0) for the new keyframe
   - params: Optional params map (if nil, interpolates from neighbors)
   
   Returns: Updated state"
  [state config effect-path position params]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)
        keyframes (:keyframes keyframe-mod [])
        clamped-pos (clamp-position position)
        nearest-kf (when (seq keyframes) (first (sort-by #(Math/abs (- (:position %) clamped-pos)) keyframes)))
        kf-params (or params
                      (if nearest-kf
                        (:params nearest-kf)
                        (get-effect-params state config effect-path)))
        new-keyframe {:position clamped-pos :params kf-params :interpolation (:interpolation nearest-kf :linear)}
        new-keyframes (sort-keyframes (conj keyframes new-keyframe))
        new-idx (.indexOf new-keyframes new-keyframe)]
    (-> state
        (update-keyframe-modulator config effect-path
                                   assoc
                                   :keyframes new-keyframes
                                   :selected-keyframe new-idx))))

(defn handle-move-keyframe
  "Move a keyframe to a new position.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to move
   - new-position: New position (0.0-1.0)
   
   Returns: Updated state (unchanged if index invalid)"
  [state config effect-path keyframe-idx new-position]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)
        keyframes (:keyframes keyframe-mod [])
        clamped-pos (clamp-position new-position)]
    (if (and (>= keyframe-idx 0) (< keyframe-idx (count keyframes)))
      (let [updated-keyframe (assoc (nth keyframes keyframe-idx) :position clamped-pos)
            updated-keyframes (sort-keyframes
                               (assoc keyframes keyframe-idx updated-keyframe))
            new-idx (.indexOf updated-keyframes updated-keyframe)]
        (-> state
            (update-keyframe-modulator config effect-path
                                       assoc
                                       :keyframes updated-keyframes
                                       :selected-keyframe new-idx)))
      state)))

(defn handle-delete-keyframe
  "Delete a keyframe. Cannot delete if only one keyframe remains.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to delete
   
   Returns: Updated state"
  [state config effect-path keyframe-idx]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)
        keyframes (:keyframes keyframe-mod [])]
    (if (and (> (count keyframes) 1)
             (>= keyframe-idx 0)
             (< keyframe-idx (count keyframes)))
      (let [new-keyframes (vec (concat (subvec keyframes 0 keyframe-idx)
                                       (subvec keyframes (inc keyframe-idx))))
            selected (:selected-keyframe keyframe-mod 0)
            new-selected (cond
                           (< selected keyframe-idx) selected
                           (>= selected (count new-keyframes)) (dec (count new-keyframes))
                           :else (max 0 (dec selected)))]
        (-> state
            (update-keyframe-modulator config effect-path
                                       assoc
                                       :keyframes new-keyframes
                                       :selected-keyframe new-selected)))
      state)))

(defn handle-update-keyframe-param
  "Update a specific parameter in the selected keyframe.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to update
   - param-key: Parameter key to update
   - value: New value
   
   Returns: Updated state (unchanged when keyframe-idx is no keyframe's)"
  [state config effect-path keyframe-idx param-key value]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (-> state
        (update-keyframe-modulator config effect-path
                                   assoc-in [:keyframes keyframe-idx :params param-key] value))
    state))

(defn- numeric-param?
  [state config effect-path keyframe-idx param-key]
  (if-let [spec (params/param-spec state config effect-path param-key)]
    (params/numeric-spec? spec)
    (number? (get-in (get-keyframe-modulator state config effect-path)
                     [:keyframes keyframe-idx :params param-key]))))

(defn- update-param-value
  [state config {:keys [effect-path keyframe-idx param-key] :as event}]
  (if (contains? event :text)
    (some-> (h/parse-number-text (:text event) (:min event) (:max event) (:is-int? event)) vector)
    (let [value (h/first-some (:value event) (:fx/event event))]
      (when-not (or (instance? javafx.event.Event value)
                    (and (numeric-param? state config effect-path keyframe-idx param-key)
                         (not (h/finite-number? value))))
        [(params/param-number (params/param-spec state config effect-path param-key) value)]))))

(defn- zone-value
  [event]
  (let [value (h/first-some (:value event) (:fx/event event))
        id (if (map? value) (:id value) value)]
    (when (keyword? id) id)))

(defn- interpolation-mode
  [{:keys [interpolation]}]
  (when (contains? interp/interpolation-fns interpolation)
    interpolation))

(defn- keyframe-edit
  [state new-state config effect-path]
  (if (= (get-keyframe-modulator state config effect-path)
         (get-keyframe-modulator new-state config effect-path))
    {}
    {:state new-state}))

(defn handle-update-spatial-params
  "Update keyframe params from spatial drag operation (translate, corner-pin).
   Converts point-id/x/y coordinates to params using param-map.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to update
   - point-id: ID of dragged point (e.g., :center, :tl, :tr, :br, :bl)
   - x, y: New coordinates in world space
   - param-map: Map from point IDs to param key pairs
                Example: {:center {:x :x :y :y}
                         :tl {:x :tl-x :y :tl-y}}
   
   Returns: Updated state with both x and y params set, or unchanged if point-id not found"
  [state config effect-path keyframe-idx point-id x y param-map]
  (let [point-params (get param-map point-id)]
    (if point-params
      (let [x-key (:x point-params)
            y-key (:y point-params)
            params {x-key x y-key y}
            keyframe-mod (get-keyframe-modulator state config effect-path)
            keyframes (:keyframes keyframe-mod [])]
        (if (and (>= keyframe-idx 0) (< keyframe-idx (count keyframes)))
          (-> state
              (update-keyframe-modulator config effect-path
                                         update-in [:keyframes keyframe-idx :params] merge params))
          state))
      state)))

(defn handle-set-interpolation
  "Set the interpolation mode for a keyframe.
   
   The interpolation mode determines the curve used when interpolating
   FROM this keyframe TO the next keyframe.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to update
   - interpolation: Interpolation mode keyword (:linear, :exp-decay, :exp-grow, :step)
   
   Returns: Updated state, or unchanged state if index is invalid"
  [state config effect-path keyframe-idx interpolation]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (-> state
        (update-keyframe-modulator config effect-path
                                   assoc-in [:keyframes keyframe-idx :interpolation] interpolation))
    state))

(defn handle-set-driver
  "Set the driver type for keyframe modulator.
   
   The driver determines what drives the keyframe position:
   - :time (default) - uses time/beats
   - :point-index - uses point index within shape
   - :pos-x - uses point X position
   - :pos-y - uses point Y position
   - :radial - uses distance from center
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - driver: Driver type keyword
   
   Returns: Updated state"
  [state config effect-path driver]
  (-> state
      (update-keyframe-modulator config effect-path assoc :driver driver)))

(defn handle-set-edge-behavior
  "Set edge behavior (clamp/wrap) for keyframe modulator.
   
   Edge behavior determines what happens when driver value is outside [0, 1]:
   - :clamp - clamps to 0 or 1
   - :wrap - wraps around (useful for cyclic patterns)
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - edge-behavior: Edge behavior keyword (:clamp or :wrap)
   
   Returns: Updated state"
  [state config effect-path edge-behavior]
  (-> state
      (update-keyframe-modulator config effect-path assoc :edge-behavior edge-behavior)))

(defn handle-set-normalize
  "Set normalize flag for radial driver.
   
   When normalize? is true, the radial distance is normalized by the
   maximum distance found in the shape, giving values in [0, 1].
   When false, raw distance values are used.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - normalize?: Boolean flag
   
   Returns: Updated state"
  [state config effect-path normalize?]
  (-> state
      (update-keyframe-modulator config effect-path assoc :normalize? normalize?)))

(defn handle-update-keyframe-color-param
  "Update color parameters (red, green, blue) in the selected keyframe.
   
   Parameters:
   - state: Application state
   - config: Chain config
   - effect-path: Path to effect
   - keyframe-idx: Index of keyframe to update
   - rgb: [red green blue], normalized (0.0-1.0): the picked colour as
     plain data (params/color-value)
   
   Returns: Updated state (unchanged when keyframe-idx is no keyframe's)"
  [state config effect-path keyframe-idx [red green blue]]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (update-keyframe-modulator state config effect-path
                               update-in [:keyframes keyframe-idx :params]
                               merge {:red red :green green :blue blue})
    state))

(defn- handle-keyframe-event
  [{:keys [event/type domain entity-key effect-path state] :as event}]
  (log/trace "keyframe/handle - type:" type "domain:" domain "entity-key:" entity-key
             "effect-path:" effect-path)
  (let [config (chain-paths/chain-config domain entity-key)]
    (case type
      :keyframe/toggle-enabled
      {:state (handle-toggle-enabled state config effect-path (:enabled? event))}

      :keyframe/update-setting
      {:state (handle-update-setting state config effect-path
                                     (:setting-key event)
                                     (:fx/event event))}

      :keyframe/select
      {:state (handle-select-keyframe state config effect-path (:keyframe-idx event))}

      :keyframe/add
      {:state (handle-add-keyframe state config effect-path (:position event) (:params event))}

      :keyframe/move
      {:state (handle-move-keyframe state config effect-path
                                    (:keyframe-idx event) (:new-position event))}

      :keyframe/delete
      {:state (handle-delete-keyframe state config effect-path (:keyframe-idx event))}

      :keyframe/update-param
      (if-let [[value] (update-param-value state config event)]
        (keyframe-edit state
                       (handle-update-keyframe-param state config effect-path
                                                     (:keyframe-idx event)
                                                     (:param-key event)
                                                     value)
                       config effect-path)
        {})

      :keyframe/update-spatial-params
      {:state (handle-update-spatial-params state config effect-path
                                            (:keyframe-idx event)
                                            (:point-id event)
                                            (:x event)
                                            (:y event)
                                            (:param-map event))}
                                            
      :keyframe/set-zone-value
      (if-let [zone (zone-value event)]
        (keyframe-edit state
                       (handle-update-keyframe-param state config effect-path
                                                     (:keyframe-idx event)
                                                     (:param-key event)
                                                     zone)
                       config effect-path)
        {})

      :keyframe/set-interpolation
      (if-let [mode (interpolation-mode event)]
        (keyframe-edit state
                       (handle-set-interpolation state config effect-path (:keyframe-idx event) mode)
                       config effect-path)
        {})

      :keyframe/set-driver
      {:state (handle-set-driver state config effect-path (or (:driver event) (:fx/event event)))}

      :keyframe/set-edge-behavior
      {:state (handle-set-edge-behavior state config effect-path (or (:edge-behavior event) (:fx/event event)))}

      :keyframe/set-normalize
      {:state (handle-set-normalize state config effect-path (h/first-some (:normalize? event) (:fx/event event)))}

      :keyframe/update-color-param
      (let [path (chain-helpers/resolve-effect-instance-path state event)
            rgb (params/color-value event)]
        (if (and path rgb)
          (keyframe-edit state
                         (handle-update-keyframe-color-param state config path (:keyframe-idx event) rgb)
                         config path)
          {}))

      (do
        (log/warn "Unknown keyframe event type:" type)
        {}))))

(defn handle
  "Handle keyframe modulator events (handle-keyframe-event). One for a
   projector's calibration whose projector is gone
   (chain-helpers/missing-owner?), a late one, does nothing ({}), so it
   never makes its chain again (follow-up N7)."
  [{:keys [event/type domain entity-key state] :as event}]
  (if (chain-helpers/missing-owner? state domain entity-key)
    (do (log/debug "Ignoring" type "for a projector that is gone:" entity-key)
        {})
    (handle-keyframe-event event)))
