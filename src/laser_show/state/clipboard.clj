(ns laser-show.state.clipboard
  "The clipboard's rules, pure. A clip {:type :copied-at …} is one of
   clipboard-types: cue items, item effects, a cue cell, an effects cell, a
   step grid. It lives at [:ui :clipboard]; only :clipboard/write and
   :clipboard/read touch the OS clipboard (->system-text, <-system-text). A
   timeline cell pastes onto no cell."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.keyframes :as kf]
            [laser-show.common.util :as u]
            [laser-show.state.serialization :as ser]
            [laser-show.animation.modulation :as mod]))

(def clipboard-types
  "The types copy writes; a clip of any other type is read as nothing."
  #{:cue-chain-items :item-effects :cue-chain :effects-cell :step-grid :timeline-region :automation-points :poses})

(defn- valid-clipboard-type?
  [type]
  (contains? clipboard-types type))

(defn- serialize-effect-params
  [params]
  (when params
    (update-vals params
                 (fn [v]
                   (cond
                     (mod/modulator-config? v) v
                     (fn? v) 1.0
                     (instance? clojure.lang.IDeref v) @v
                     :else v)))))

(defn- serialize-effect-chain
  [effects]
  (when effects
    (mapv (fn [effect]
            (cond-> effect
              (contains? effect :params) (update :params serialize-effect-params)
              (vector? (:items effect)) (update :items serialize-effect-chain)))
          effects)))

(def max-system-text-length
  "The longest OS clipboard text read as a clip. A 300-clip timeline cell is
   about 197,000 characters."
  5000000)

(defn list-type
  "The clipboard type of the list an address names (a :list/* event's :list):
   a cue's items :cue-chain-items, a list of effects :item-effects; nil for any
   other."
  [{:keys [domain] :as address}]
  (case domain
    :cue-chains (if (contains? address :owner-id) :item-effects :cue-chain-items)
    (:effect-chains :projector-effects) :item-effects
    nil))

(defn list-clip
  "The clip a list copy of items makes at now (ms): effects for
   :item-effects, cue items for :cue-chain-items (list-type). nil when there
   are no items, or for any other type."
  [type items now]
  (when (seq items)
    (case type
      :item-effects {:type :item-effects :effects (serialize-effect-chain items) :copied-at now}
      :cue-chain-items {:type :cue-chain-items :items (vec items) :copied-at now}
      nil)))

(defn- empty-cell?
  [cell]
  (and (empty? (:items cell)) (empty? (:tracks cell))))

(defn cell-clip
  "The clip a grid or effects cell's copy makes: {:type :data :copied-at};
   nil for an empty cell (empty-cell?)."
  [type cell now]
  (when-not (empty-cell? cell)
    {:type type :data cell :copied-at now}))

(defn grid-clip
  "The clip a step grid's Copy makes: grid is routing.step-grid/copy's
   {:rows :steps}."
  [grid now]
  {:type :step-grid :grid grid :copied-at now})

(defn region-clip
  "The clip a timeline region copy makes: region is timeline.region/copy's
   {:length :rows}."
  [region now]
  (when (seq (:rows region))
    {:type :timeline-region :region region :copied-at now}))

(defn automation-clip
  "The clip an automation lane copy makes: points relative to 0, finite length in beats."
  [points length now]
  (when (seq points)
    (let [l (cue-timing/finite length)]
      {:type :automation-points
       :points (vec points)
       :length (if (and l (>= (double l) 0.0)) (double l) 0.0)
       :copied-at now})))

(defn poses-clip
  "The clip a copy of a pose lane's poses makes (timeline.poses/copied); nil for none."
  [poses now]
  (when (seq poses)
    {:type :poses :poses (vec poses) :copied-at now}))

(defn ->system-text
  "clip as the OS clipboard's text: one line of EDN."
  [clip]
  (ser/serialize clip))

(defn- valid-region-data?
  [region]
  (boolean
   (and (map? region)
        (when-let [l (cue-timing/finite (:length region))] (>= (double l) 0.0))
        (vector? (:rows region))
        (every? (fn [row]
                  (and (map? row)
                       (integer? (:row row))
                       (u/maps-or-nil? (:items row))))
                (:rows region)))))

(defn- valid-automation-clip?
  [{:keys [points length]}]
  (boolean
   (and (vector? points)
        (when-let [l (cue-timing/finite length)] (>= (double l) 0.0))
        (every? (fn [p]
                  (and (sequential? p)
                       (>= (count p) 2)
                       (cue-timing/finite (nth p 0))
                       (cue-timing/finite (nth p 1))))
                points))))

(defn- pose-value?
  [v]
  (or (boolean? v) (keyword? v) (some? (cue-timing/finite v))))

(defn- valid-poses?
  [{:keys [poses]}]
  (boolean (and (vector? poses) (seq poses)
                (every? #(and (map? %) (map? (:params %)) (every? pose-value? (vals (:params %))) (some-> (cue-timing/finite (:beat %)) double (>= 0.0))) poses))))

(defn- parts-hold?
  [{:keys [type data region] :as clip}]
  (case type
    :cue-chain (and (map? data) (u/maps-or-nil? (:items data)) (u/maps-or-nil? (:tracks data)))
    :effects-cell (and (map? data) (u/maps-or-nil? (:items data)))
    :cue-chain-items (u/maps-or-nil? (:items clip))
    :item-effects (u/maps-or-nil? (:effects clip))
    :timeline-region (valid-region-data? region)
    :automation-points (valid-automation-clip? clip)
    :poses (valid-poses? clip)
    true))

(defn <-system-text
  "The clip an OS clipboard text holds, keyframes filled, or nil: not EDN,
   not a known :type or its parts, or longer than max-system-text-length."
  [text]
  (when (and (string? text)
             (<= (count text) max-system-text-length)
             (str/starts-with? (str/triml text) "{"))
    (let [data (try (ser/deserialize text)
                    (catch StackOverflowError _ nil)
                    (catch Exception _ nil))]
      (when (and (map? data) (valid-clipboard-type? (:type data)) (parts-hold? data))
        (kf/filled data)))))

(def ^:private list-targets #{:cue-chain-items :item-effects})

(defn timeline-clip?
  "Is clip a copied grid cell that holds a timeline (cue-chains/timeline-cue?,
   inferred ones too)? The grid never holds one, so
   no cell takes it: it goes to the Shows tab, with New Show from Cue."
  [clip]
  (and (= :cue-chain (:type clip))
       (cue-chains/timeline-cue? (:data clip))))

(defn- untimed
  [items]
  (mapv #(dissoc % :timeline/start :timeline/duration :track-id) items))

(defn payload
  "What target takes from clip, or nil: a list its own type (cue items
   untimed), or a copied cell's items or effects (D9 A); a cell its own type,
   never a timeline onto a cue cell; a step grid a grid."
  [clip target]
  (cond
    (= :cue-chain-items target) (case (:type clip)
                                  :cue-chain-items (some-> (:items clip) untimed)
                                  :cue-chain (let [cell (:data clip)]
                                               (when-not (cue-chains/timeline-cue? cell) (:items cell)))
                                  nil)
    (= :item-effects target) (case (:type clip)
                               :item-effects (:effects clip)
                               :effects-cell (:items (:data clip))
                               nil)
    (contains? #{:cue-chain :effects-cell} target) (when (and (= target (:type clip))
                                                              (not (empty-cell? (:data clip)))
                                                              (not (timeline-clip? clip)))
                                                     (:data clip))
    (= :step-grid target) (when (= :step-grid (:type clip)) (:grid clip))
    (= :timeline-region target) (when (= :timeline-region (:type clip)) (:region clip))
    (= :automation-points target) (when (= :automation-points (:type clip)) (select-keys clip [:points :length]))
    (= :poses target) (when (= :poses (:type clip)) (:poses clip))
    :else nil))

(defn accepts?
  "Does target take clip? A list when it has something to paste; a cell or
   a step grid when the clip is of its type, a cue cell never a timeline
   (timeline-clip?)."
  [clip target]
  (boolean
   (if (contains? list-targets target)
     (seq (payload clip target))
     (and (some? clip) (some? target) (= target (:type clip))
          (if (contains? #{:cue-chain :effects-cell} target)
            (and (not (empty-cell? (:data clip)))
                 (not (timeline-clip? clip)))
            true)))))

(defn adopt
  "state with clip, read from the OS clipboard, as [:ui :clipboard], but
   only while the slot is still empty: a copy made meanwhile wins."
  [state clip]
  (if (and (some? clip) (nil? (get-in state [:ui :clipboard])))
    (assoc-in state [:ui :clipboard] clip)
    state))
