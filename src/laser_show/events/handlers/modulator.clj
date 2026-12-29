(ns laser-show.events.handlers.modulator
  "Modulator events. toggle, set-type, update-param and update-static-value name
   their effect by instance (:domain :entity-key :param-key, :mod-field a knob or
   wave inside it) and change their own field only, so two edits of one render both
   stay; a gone effect, keyframes on or bad input do nothing ({}). retrigger
   restarts the cue or show being edited, or all where there is none."
  (:require
   [clojure.string :as str]
   [clojure.tools.logging :as log]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.animation.modulation :as mod]
   [laser-show.animation.modulator-defs :as mod-defs]
   [laser-show.animation.modulator-registry :as reg]
   [laser-show.common.util :as u]
   [laser-show.events.helpers :as h]
   [laser-show.common.text :as phrases]
   [laser-show.events.handlers.chain.core :as chain]
   [laser-show.events.handlers.chain.helpers :as chain-helpers]
   [laser-show.events.handlers.chain.params :as params]
   [laser-show.events.handlers.keyframe :as keyframe]))

(declare field-target write-param knob-range)

(defn- handle-toggle-knob
  [{:keys [param-key param-spec mod-field] on? :fx/event :as event}]
  (if-let [{knob :value :as target} (field-target event)]
    (let [new-value (cond
                      (and on? (mod/setting-source? knob)) (when-not (reg/active-modulator? knob) (assoc knob :active? true))
                      on? (mod-defs/build-default-modulator :midi (knob-range target mod-field param-spec))
                      (map? knob) (reg/get-static-value knob (get (reg/get-defaults (:type (:outer target))) mod-field))
                      :else nil)]
      (if (and (some? new-value) (not= knob new-value))
        (write-param (:state event) target param-key new-value)
        {}))
    {}))

(defn- handle-toggle
  [{:keys [state domain entity-key param-key param-spec mod-field] enabled? :fx/event :as event}]
  (if-let [effect-path (when-not mod-field (chain-helpers/resolve-effect-instance-path state event))]
    (let [config (chain-paths/chain-config domain entity-key)
          effect (get-in state (into (:items-path config) effect-path))
          value (get-in effect [:params param-key])
          configured? (mod/modulator-config? value)
          new-value (cond
                      (and enabled? configured?) (assoc value :active? true)
                      enabled? (mod-defs/build-default-modulator :sine param-spec)
                      configured? (assoc value :active? false
                                         :value (reg/get-static-value (assoc value :min (:min value 0.0) :max (:max value 1.0)) nil))
                      :else value)
          keyframes-off? (boolean (and enabled? (get-in effect [:keyframe-modulator :enabled?])))
          param-changed? (not= value new-value)]
      (if (or keyframes-off? param-changed?)
        {:state (cond-> state
                  keyframes-off? (keyframe/handle-toggle-enabled config effect-path false)
                  param-changed? (params/handle-update-param config {:effect-path effect-path :param-key param-key :value new-value}))}
        {}))
    (if mod-field (handle-toggle-knob event) {})))

(defn- active-config?
  [v]
  (and (mod/modulator-config? v) (reg/active-modulator? v)))

(defn- inactive-config?
  [v]
  (and (mod/modulator-config? v) (not (reg/active-modulator? v))))

(defn- knob-field?
  [outer mod-field]
  (and (mod/modulator-config? outer)
       (reg/active-modulator? outer)
       (some #{mod-field} (reg/knob-fields (:type outer)))))

(defn- field-target
  [{:keys [state domain entity-key param-key mod-field] :as event}]
  (when-let [effect-path (chain-helpers/resolve-effect-instance-path state event)]
    (let [config (chain-paths/chain-config domain entity-key)
          effect (get-in state (into (:items-path config) effect-path))
          params (:params effect)]
      (when (and (map? params)
                 (contains? params param-key)
                 (not (get-in effect [:keyframe-modulator :enabled?])))
        (let [value (get params param-key)]
          (cond
            (nil? mod-field) {:config config :effect-path effect-path :value value}
            (knob-field? value mod-field) {:config config :effect-path effect-path :outer value
                                           :mod-field mod-field :value (get value mod-field)}))))))

(defn- knob-range
  [{:keys [outer]} mod-field param-spec]
  (cond-> (select-keys (u/seek #(= mod-field (:key %)) (reg/get-params (:type outer))) [:min :max])
    (contains? #{:min :max} mod-field) (merge (select-keys param-spec [:min :max]))))

(defn- same?
  [old new]
  (if (and (number? old) (number? new)) (== old new) (= old new)))

(defn- write-param
  [state {:keys [config effect-path outer mod-field]} param-key value]
  {:state (params/handle-update-param state config {:effect-path effect-path :param-key param-key
                                                    :value (if mod-field (assoc outer mod-field value) value)})})

(defn- selectable-type?
  [domain mod-type setting?]
  (let [category (:category (reg/get-modulator mod-type))]
    (and (some? category)
         (not= :internal category)
         (not (and (= :projector-effects domain) (= :pulse category)))
         (or (not setting?) (contains? mod/setting-categories category)))))

(defn- handle-set-type
  [{:keys [state domain param-key param-spec] :as event}]
  (let [fx-event (:fx/event event)
        mod-type (or (:mod-type event)
                     (when (keyword? fx-event) fx-event)
                     (when (map? fx-event) (:id fx-event)))
        {stored :value :as target} (field-target event)]
    (log/trace "modulator/set-type - param-key:" param-key "new type:" mod-type)
    (if (and (active-config? stored)
             (selectable-type? domain mod-type (some? (:mod-field event)))
             (not= mod-type (:type stored)))
      (let [fields (set (map :key (reg/get-params mod-type)))
            carry (fn [config k]
                    (cond-> config
                      (and (contains? stored k) (contains? fields k)) (assoc k (get stored k))))]
        (write-param state target param-key
                     (reduce carry (mod-defs/build-default-modulator mod-type param-spec) [:min :max])))
      {})))

(defn- parse-text-value
  [text-value min-val max-val int?]
  (phrases/parse-number-text (str text-value) min-val max-val int?))

(defn- parse-number-list
  [text]
  (into []
        (keep #(cue-timing/finite (parse-double %)))
        (remove str/blank? (str/split (str text) #"[\s,]+"))))

(defn- field-def
  [mod-type key]
  (u/seek #(= key (:key %)) (reg/get-params mod-type)))

(defn field-value
  "The value event sets a modulator's field-def to: a typed :text parsed to
   its type (the number clamped to :mod-param-min and :mod-param-max), or
   :value or :fx/event when it is that type's; nil when it sets nothing."
  [{:keys [type choices]} event]
  (if (or (:mod-text-field? event) (:text-field? event))
    (let [text (:text event)]
      (when (string? text)
        (case type
          :text text
          :number-list (parse-number-list text)
          (:float :int nil) (parse-text-value text (or (:mod-param-min event) -10.0) (or (:mod-param-max event) 10.0)
                                              (= :int type))
          nil)))
    (let [v (h/first-some (:value event) (:fx/event event))]
      (case type
        (:float nil) (when (cue-timing/finite v) v)
        :int (when (cue-timing/finite v) (Math/round (double v)))
        :choice (when (some #(= v %) choices) v)
        :boolean (when (boolean? v) v)
        nil))))

(defn- handle-update-mod-param
  [{:keys [state param-key mod-param-key] :as event}]
  (let [{stored :value :as target} (field-target event)
        field (when (active-config? stored) (field-def (:type stored) mod-param-key))
        new-val (when field (field-value field event))]
    (log/trace "modulator/update-param - param-key:" param-key "mod-param-key:" mod-param-key "new-val:" new-val)
    (if (and (some? new-val)
             (not (and (contains? stored mod-param-key) (same? (get stored mod-param-key) new-val))))
      (write-param state target param-key (assoc stored mod-param-key new-val))
      {})))

(defn- handle-retrigger
  [{:keys [state domain entity-key param-key]}]
  (log/trace "modulator/retrigger - param-key:" param-key)
  (if-let [k (chain-paths/play-key-of-edit domain entity-key)]
    (if (get-in state [:playback :active-cues k :run])
      {:state (update-in state [:playback :active-cues k] cue-timing/request-restart (random-uuid))}
      {})
    {:dispatch {:event/type :transport/retrigger}}))

(defn- static-value
  [state {:keys [config effect-path]} {:keys [param-key] :as event}]
  (if (contains? event :text)
    (phrases/parse-number-text (:text event) (:min event) (:max event) (:is-int? event))
    (let [value (h/first-some (:value event) (:fx/event event))]
      (when (cue-timing/finite value)
        (params/param-value (params/param-spec state config effect-path param-key) value)))))

(defn- handle-update-static-value
  [{:keys [state param-key] :as event}]
  (let [{stored :value :as target} (field-target event)
        new-static (when (inactive-config? stored) (static-value state target event))]
    (log/trace "modulator/update-static-value - param-key:" param-key "new-value:" new-static)
    (if (and (some? new-static) (not (same? (:value stored) new-static)))
      (write-param state target param-key (assoc stored :value new-static))
      {})))

(defn- handle-modulator-event
  [{:keys [event/type] :as event}]
  (log/trace "modulator/handle - type:" type)
  (case type
    :modulator/toggle (handle-toggle event)
    :modulator/set-type (handle-set-type event)
    :modulator/update-param (handle-update-mod-param event)
    :modulator/update-static-value (handle-update-static-value event)
    :modulator/retrigger (handle-retrigger event)
    (do
      (log/warn "Unknown modulator event type:" type)
      {})))

(defn handle
  "Handles a :modulator/* event while its owner is there (for-owner); in a show, the param it changes is
   overridden when automated, but a switched-off modulator's static value is any value's edit
   (chain/value-edit)."
  [event]
  (let [handler (partial chain-helpers/for-owner handle-modulator-event)]
    (if (= :modulator/update-static-value (:event/type event))
      (chain/value-edit event handler)
      (chain/with-automation-override event (handler event)))))
