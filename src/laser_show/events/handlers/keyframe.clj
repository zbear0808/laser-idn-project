(ns laser-show.events.handlers.keyframe
  "Keyframe modulator events. An effect's :keyframe-modulator {:enabled?
   :driver :period … :keyframes [{:position :params}]} drives all its params at once.
   Events find the chain by :domain :entity-key and the effect by :effect-path (a colour
   edit by instance). UI state at the editor's (chain-paths :ui-path), never the show's:
   :selected-keyframes {effect-id index}, :marked-keyframes {effect-id #{position}} (more
   selected with it), :keyframe-params {effect-id the lane's param}."
  (:require
   [clojure.tools.logging :as log]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.keyframes :as kf]
   [laser-show.common.util :as u]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.modulator-registry :as reg]
   [laser-show.events.helpers :as h]
   [laser-show.common.text :as phrases]
   [laser-show.events.handlers.chain.core :as chain]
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

(defn- effect-ui-path
  [state config effect-path k]
  (let [id (get-in state (conj (into (:items-path config) effect-path) :id))]
    (conj (:ui-path config) k
          (chain-paths/ui-key {:effect-instance-id id :effect-path effect-path}))))

(defn- selection-path
  [state config effect-path]
  (effect-ui-path state config effect-path :selected-keyframes))

(defn- select-keyframe
  [state config effect-path keyframe-idx]
  (let [marks (effect-ui-path state config effect-path :marked-keyframes)]
    (-> (assoc-in state (selection-path state config effect-path) keyframe-idx)
        (update-in (pop marks) dissoc (peek marks)))))

(defn- marked
  [state config effect-path]
  (let [keyframes (:keyframes (get-keyframe-modulator state config effect-path) [])]
    (kf/marked-indices keyframes
                       (get-in state (effect-ui-path state config effect-path :marked-keyframes))
                       (kf/selected-index keyframes (get-in state (selection-path state config effect-path))))))

(defn- mark
  [state config effect-path idxs selected]
  (let [keyframes (:keyframes (get-keyframe-modulator state config effect-path))
        positions (into #{} (map #(:position (nth keyframes %))) idxs)]
    (cond-> (select-keyframe state config effect-path selected)
      (next idxs) (assoc-in (effect-ui-path state config effect-path :marked-keyframes) positions))))

(defn- get-effect-params
  [state config effect-path]
  (let [items-path (:items-path config)
        effect (get-in state (into items-path (vec effect-path)))]
    (:params effect {})))

(defn- create-default-keyframes
  [params]
  [{:position 0.0 :params params :interpolation :linear}
   {:position 1.0 :params params :interpolation :linear}])

(defn- clamp-position
  ^double [^double pos]
  (Math/clamp pos 0.0 1.0))

(defn- keyframe-index?
  [keyframe-mod idx]
  (and (int? idx) (< -1 idx (count (:keyframes keyframe-mod [])))))

(defn- normalize-param-value
  [value default]
  (cond
    (reg/modulated? value) (reg/get-static-value value default)
    (nil? value) default
    :else value))

(defn- normalize-params-for-keyframes
  [params]
  (update-vals params #(normalize-param-value % 0.0)))

(defn- deactivate-all-modulators
  [params]
  (update-vals params #(if (reg/modulated? %) (assoc % :active? false) %)))

(defn- get-effect-path-for-params
  [config effect-path]
  (into (:items-path config) (conj (vec effect-path) :params)))

(defn- update-effect-params
  [state config effect-path f & args]
  (apply update-in state (get-effect-path-for-params config effect-path) f args))

(defn handle-toggle-enabled
  "Toggles the keyframe modulator, made with defaults when enabling none;
   enabling normalizes the params and turns off every per-param modulator
   (the two are exclusive)."
  [state config effect-path enabled?]
  (let [current-mod (get-keyframe-modulator state config effect-path)]
    (if (and enabled? (nil? current-mod))
      (let [params (get-effect-params state config effect-path)
            normalized-params (normalize-params-for-keyframes params)
            new-mod (assoc kf/default-config
                           :enabled? true
                           :keyframes (create-default-keyframes normalized-params))]
        (-> state
            (update-effect-params config effect-path deactivate-all-modulators)
            (set-keyframe-modulator config effect-path new-mod)
            (select-keyframe config effect-path 0)))
      (if enabled?
        (-> state
            (update-effect-params config effect-path deactivate-all-modulators)
            (update-keyframe-modulator config effect-path assoc :enabled? enabled?))
        (-> state
            (update-keyframe-modulator config effect-path assoc :enabled? enabled?))))))

(defn handle-update-setting
  "Sets one keyframe modulator setting (:period, :time-unit, :loop-mode,
   :restart-on, :repeats, :scroll, :moves); state as it is for a value
   keyframes/valid-setting? refuses."
  [state config effect-path setting-key value]
  (if (kf/valid-setting? setting-key value)
    (update-keyframe-modulator state config effect-path assoc setting-key value)
    state))

(defn handle-select-keyframe
  "Selects a keyframe for editing, in the editor's UI state; state as it is
   when keyframe-idx is no keyframe's."
  [state config effect-path keyframe-idx]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (select-keyframe state config effect-path keyframe-idx)
    state))

(defn- handle-toggle-marked
  [state config effect-path keyframe-idx]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (let [now (marked state config effect-path)]
      (if-not (contains? now keyframe-idx)
        (mark state config effect-path (conj now keyframe-idx) keyframe-idx)
        (if-let [left (seq (disj now keyframe-idx))]
          (mark state config effect-path left (first left))
          state)))
    state))

(defn- handle-select-many
  [state config effect-path positions]
  (let [keyframes (:keyframes (get-keyframe-modulator state config effect-path))
        idxs (keep-indexed (fn [i kf] (when (contains? positions (:position kf)) i)) keyframes)
        selected (kf/selected-index keyframes (get-in state (selection-path state config effect-path)))]
    (if (seq idxs)
      (mark state config effect-path idxs (if (some #{selected} idxs) selected (first idxs)))
      state)))

(defn- with-keyframes
  [state config effect-path {:keys [keyframes idx]}]
  (-> state
      (update-keyframe-modulator config effect-path assoc :keyframes keyframes)
      (select-keyframe config effect-path idx)))

(defn- effect-specs
  [state config effect-path]
  (:parameters (effects/get-effect (:effect-id (get-in state (into (:items-path config) effect-path))))))

(defn handle-add-keyframe
  "Adds a keyframe at position (0..1) and selects it: what plays there
   (keyframes/added), with values ({param value}, or nil) over it; the
   effect's own params when there is none yet."
  [state config effect-path position values]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)]
    (with-keyframes state config effect-path
      (if (seq (:keyframes keyframe-mod))
        (kf/added keyframe-mod (effect-specs state config effect-path) position values)
        {:keyframes [{:position (clamp-position position)
                      :params (merge (get-effect-params state config effect-path) values)
                      :interpolation :linear}]
         :idx 0}))))

(defn handle-move-keyframe
  "Moves a keyframe to a new position and selects it.
   new-position is 0.0-1.0; an invalid index changes nothing."
  [state config effect-path keyframe-idx new-position]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)]
    (if (keyframe-index? keyframe-mod keyframe-idx)
      (with-keyframes state config effect-path (kf/moved (:keyframes keyframe-mod) keyframe-idx new-position nil))
      state)))

(defn- moved-keyframe-idx
  [state config effect-path {:keys [keyframe keyframe-idx] :as event}]
  (if (contains? event :keyframe)
    (u/index-where #(= keyframe %) (:keyframes (get-keyframe-modulator state config effect-path)))
    keyframe-idx))

(defn handle-delete-keyframe
  "Deletes a keyframe, but not the only one. The selection stays on its
   keyframe; when that is the one deleted, it goes to the one before."
  [state config effect-path keyframe-idx]
  (let [keyframe-mod (get-keyframe-modulator state config effect-path)
        keyframes (:keyframes keyframe-mod [])]
    (if (and (> (count keyframes) 1)
             (>= keyframe-idx 0)
             (< keyframe-idx (count keyframes)))
      (let [new-keyframes (u/remove-at keyframes keyframe-idx)
            selected (kf/selected-index keyframes (get-in state (selection-path state config effect-path)))
            new-selected (if (< selected keyframe-idx) selected (max 0 (dec selected)))]
        (-> state
            (update-keyframe-modulator config effect-path assoc :keyframes new-keyframes)
            (select-keyframe config effect-path new-selected)))
      state)))

(defn- handle-delete-marked
  [state config effect-path]
  (let [keyframes (:keyframes (get-keyframe-modulator state config effect-path))
        gone (marked state config effect-path)
        kept (if (= (count gone) (count keyframes)) #{(first gone)} (into #{} (remove gone) (range (count keyframes))))]
    (-> state
        (update-keyframe-modulator config effect-path assoc :keyframes
                                   (into [] (keep-indexed (fn [i kf] (when (contains? kept i) kf))) keyframes))
        (select-keyframe config effect-path (max 0 (dec (count (filter #(<= % (first gone)) kept))))))))

(defn handle-update-keyframe-param
  "Update a specific parameter in the selected keyframe.
   Unchanged when keyframe-idx is no keyframe's."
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
    (some-> (phrases/parse-number-text (:text event) (:min event) (:max event) (:is-int? event)) vector)
    (let [value (h/first-some (:value event) (:fx/event event))]
      (when-not (or (instance? javafx.event.Event value)
                    (and (numeric-param? state config effect-path keyframe-idx param-key)
                         (nil? (cue-timing/finite value))))
        [(params/param-value (params/param-spec state config effect-path param-key) value)]))))

(defn- edited-value
  [state config {:keys [param-key] :as event}]
  (when (and (some? param-key) (contains? event :value))
    (when-let [[v] (update-param-value state config (assoc event :keyframe-idx 0))]
      {param-key v})))

(defn- handle-show-param
  [state config effect-path param-key]
  (assoc-in state (effect-ui-path state config effect-path :keyframe-params) param-key))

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

(defn- handle-update-spatial-params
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

(defn- handle-reset-params
  [state config effect-path keyframe-idx defaults-map]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (update-keyframe-modulator state config effect-path
                               update-in [:keyframes keyframe-idx :params] merge defaults-map)
    state))

(defn handle-set-interpolation
  "Sets a keyframe's interpolation to the next one (:linear :exp-decay
   :exp-grow :ease-in-out :step); unchanged for an invalid index."
  [state config effect-path keyframe-idx interpolation]
  (if (keyframe-index? (get-keyframe-modulator state config effect-path) keyframe-idx)
    (-> state
        (update-keyframe-modulator config effect-path
                                   assoc-in [:keyframes keyframe-idx :interpolation] interpolation))
    state))

(defn- handle-set-driver
  [state config effect-path driver]
  (-> state
      (update-keyframe-modulator config effect-path assoc :driver driver)))

(defn- handle-set-edge-behavior
  [state config effect-path edge-behavior]
  (-> state
      (update-keyframe-modulator config effect-path assoc :edge-behavior edge-behavior)))

(defn- handle-set-normalize
  [state config effect-path normalize?]
  (-> state
      (update-keyframe-modulator config effect-path assoc :normalize? normalize?)))

(defn- handle-update-keyframe-color-param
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
      {:state ((if (:toggle? event) handle-toggle-marked handle-select-keyframe) state config effect-path (:keyframe-idx event))}

      :keyframe/select-many
      {:state (handle-select-many state config effect-path (:positions event))}

      :keyframe/add
      {:state (handle-add-keyframe state config effect-path (:position event) (edited-value state config event))}

      :keyframe/move
      {:state (if-let [idx (moved-keyframe-idx state config effect-path event)]
                (handle-move-keyframe state config effect-path idx (:new-position event))
                state)}

      :keyframe/show-param
      {:state (handle-show-param state config effect-path (:fx/event event))}

      :keyframe/delete
      {:state (if (:marked? event)
                (handle-delete-marked state config effect-path)
                (handle-delete-keyframe state config effect-path (:keyframe-idx event)))}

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
                                            
      :keyframe/reset-params
      {:state (handle-reset-params state config effect-path (:keyframe-idx event) (:defaults-map event))}

      :keyframe/set-interpolation
      (if-let [mode (interpolation-mode event)]
        (keyframe-edit state
                       (reduce #(handle-set-interpolation %1 config effect-path %2 mode)
                               state
                               (if (:marked? event) (marked state config effect-path) [(:keyframe-idx event)]))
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

(def ^:private value-edits
  #{:keyframe/update-param :keyframe/update-spatial-params :keyframe/update-color-param
    :keyframe/reset-params})

(defn- handle-edit
  [event]
  (let [result (chain-helpers/for-owner handle-keyframe-event event)]
    (if (contains? value-edits (:event/type event))
      (chain/with-automation-override event result)
      result)))

(defn- handle-move-and-value
  [{:keys [state domain entity-key effect-path] :as event}]
  (if-let [idx (moved-keyframe-idx state (chain-paths/chain-config domain entity-key) effect-path event)]
    (let [at (-> event (dissoc :keyframe) (assoc :keyframe-idx idx))
          valued (handle-edit (assoc at :event/type :keyframe/update-param))]
      (merge valued (handle-edit (-> at (dissoc :param-key :value) (assoc :state (:state valued state))))))
    {:state state}))

(defn handle
  "Handles a :keyframe/* event while its owner is there (for-owner). In a
   show a keyframe value edit overrides its automated param. A shape or a delete with
   :marked? is of every keyframe selected; a :keyframe/move
   with a :value sets it before it moves, so only that param is overridden."
  [event]
  (if (and (= :keyframe/move (:event/type event)) (contains? event :value))
    (handle-move-and-value event)
    (handle-edit event)))
