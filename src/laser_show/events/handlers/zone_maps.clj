(ns laser-show.events.handlers.zone-maps
  "The zones, the show default and the zone maps (zones plan Z4, 06 §6):
   :zones/* (the show's default target, the zones' labels), :zone-maps/*
   (your maps: made, edited, deleted, selected, used now) and :zone-map/*
   (a switch: a pad's press, its timing, its key). Routed for \"zones\",
   \"zone-maps\" and \"zone-map\" (events/handlers.clj).

   A switch is a performer's: a pad's press or a learned key's reads the
   show clock (the :show-clock/read effect hands it the beats), then lands
   at once or waits for the beat or the bar (routing.zone-maps/schedule).
   It is live: never an undo step, never unsaved (06 §5). Nothing here reads
   the clock itself, and the clock writes no app state: a due switch comes
   back as :show-clock/zone-map-due (handlers/timing.clj)."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.vibes :as vibes]
            [laser-show.events.helpers :as h]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-maps :as zone-maps])
  (:import [javafx.scene.input MouseEvent]))

(defn- chosen-target
  [{:keys [fx/event] :as e}]
  (let [t (if (contains? e :target) (:target e) (:id event))]
    (when-not (= :inherit t)
      (targets/normalize-target t))))

(defn- handle-set-default-target
  [{:keys [state] :as event}]
  {:state (assoc-in state [:config :default-target] (chosen-target event))})

(defn- shown-zones
  [state]
  (let [named (into #{:zone/a :zone/b}
                    (filter targets/zone-ref?)
                    (tree-seq coll? seq [(get-in state [:chains :cue-chains]) (get-in state [:chains :shows])
                                         (get-in state [:chains :effect-chains]) (get-in state [:grid :column-targets])
                                         (get-in state [:config :default-target]) (:zone-maps state)]))
        all (into named (keys (get-in state [:zones :labels])))]
    (conj all (targets/next-zone all))))

(defn- name-taken
  [state zone text]
  (let [k (str/lower-case text)
        labels (get-in state [:zones :labels])
        other (some (fn [[z l]] (when (and (not= z zone) (string? l) (= k (str/lower-case (str/trim l)))) z)) labels)
        as-zone (keyword "zone" k)]
    (cond
      other (str "Zone " (targets/zone-letter other) " is already called " (str/trim (get labels other)))
      (and (targets/zone-ref? as-zone) (not= as-zone zone) (contains? (shown-zones state) as-zone))
      (str (targets/zone-letter as-zone) " is already a zone"))))

(defn- handle-set-label
  [{:keys [zone label state]}]
  (if (targets/zone-ref? zone)
    (let [text (str/trim (str label))
          taken (when-not (str/blank? text) (name-taken state zone text))]
      (cond
        (str/blank? text) {:state (update-in state [:zones :labels] dissoc zone)}
        taken (h/show-notice state taken :warning)
        :else {:state (assoc-in state [:zones :labels zone] text)}))
    {:state state}))

(defn- custom-map
  [state id]
  (when-not (zone-maps/built-in? id)
    (get-in state [:zone-maps id])))

(defn- unique-name
  [state base]
  (let [taken (set (keep :name (zone-maps/all-maps state)))]
    (first (remove taken (cons base (for [i (iterate inc 2)] (str base " " i)))))))

(defn- select-map [state id]
  (assoc-in state [:ui :zone-maps :selected] id))

(defn- add-map
  [state m]
  (let [id (zone-maps/next-custom-id state)]
    (-> state
        (assoc-in [:zone-maps id] m)
        (select-map id))))

(defn- handle-create
  [{:keys [state]}]
  {:state (add-map state {:name (unique-name state "New map") :lanes [:auto/left :auto/right] :overrides {}})})

(defn- handle-duplicate
  [{:keys [state] id :map}]
  (if-let [m (rig/rig-map state (zone-maps/map-by-id state id))]
    {:state (add-map state (cond-> {:name (unique-name state (str (:name m) " copy"))
                                    :lanes (vec (:lanes m))
                                    :overrides (into {} (:overrides m))}
                             (some? (:past-lanes m)) (assoc :past-lanes (:past-lanes m))))}
    {:state state}))

(defn- edit-map
  [state id f & args]
  (if (custom-map state id)
    (apply update-in state [:zone-maps id] f args)
    state))

(defn- handle-rename
  [{:keys [name state] id :map}]
  (let [text (str/trim (str name))]
    {:state (if (str/blank? text) state (edit-map state id assoc :name text))}))

(defn- lane-ref
  [t]
  (let [t (targets/normalize-target t)]
    (when (and (keyword? t) (not (targets/zone-ref? t)))
      t)))

(defn- event-ref
  [event]
  (if (contains? event :ref) (:ref event) (:target event)))

(defn- lane-index? [state id index]
  (and (integer? index) (< -1 index (count (get-in state [:zone-maps id :lanes])))))

(defn- handle-set-lane
  [{:keys [index state] id :map :as event}]
  (let [ref (lane-ref (event-ref event))]
    {:state (if (and ref (lane-index? state id index))
              (edit-map state id update :lanes #(assoc (vec %) index ref))
              state)}))

(defn- handle-add-lane
  [{:keys [state] id :map}]
  {:state (edit-map state id update :lanes #(conj (vec %) :all))})

(defn- handle-remove-lane
  [{:keys [index state] id :map}]
  {:state (if (lane-index? state id index)
            (edit-map state id update :lanes (fn [lanes] (u/remove-at (vec lanes) index)))
            state)})

(defn- handle-set-override
  [{:keys [zone from state] id :map :as event}]
  (let [given (targets/normalize-target (event-ref event))
        ref (lane-ref given)]
    {:state (if (and (targets/zone-ref? zone)
                     (or (nil? from) (targets/zone-ref? from))
                     (or ref (nil? given)))
              (edit-map state id update :overrides
                        (fn [overrides]
                          (cond-> (dissoc (or overrides {}) from zone)
                            ref (assoc zone ref))))
              state)}))

(defn- handle-set-past-lanes
  [{:keys [state] id :map :as event}]
  (let [given (targets/normalize-target (if (or (contains? event :ref) (contains? event :target))
                                          (event-ref event)
                                          (chosen-target event)))
        ref (lane-ref given)]
    {:state (cond
              ref (edit-map state id assoc :past-lanes ref)
              (nil? given) (edit-map state id dissoc :past-lanes)
              :else state)}))

(defn- map-keys
  [state id]
  (keep (fn [[k action]] (when (and (= :zone-map (:type action)) (= id (:target action))) k))
        (get-in state [:config :input :trigger-map])))

(defn- delete-message
  [state id]
  (let [n (count (map-keys state id))
        setting? (some? (get-in state [:config :zone-map-pads id]))
        parts (cond-> []
                (= id (get-in state [:zone-map :active]))
                (conj "If this is still the manual map, deleting it selects Left / Right and pauses a running Map cycle.")
                (or (pos? n) setting?)
                (conj (str "Its "
                           (str/join " and its " (cond-> []
                                                   (pos? n) (conj (if (= 1 n) "learned key" (str n " learned keys")))
                                                   setting? (conj "pad setting")))
                           (if (or (> n 1) (and (pos? n) setting?)) " go too." " goes too."))))]
    (if (seq parts) (str/join " " parts) "Delete this map from the show?")))

(defn- handle-request-delete
  [{:keys [state] id :map}]
  (if-let [m (custom-map state id)]
    {:state (assoc-in state [:ui :dialogs :confirm]
                      {:open? true
                       :title (str "Delete \"" (:name m) "\"?")
                       :message (delete-message state id)
                       :confirm-label "Delete map"
                       :danger? true
                       :confirm-event {:event/type :zone-maps/delete :map id}})}
    {:state state}))

(defn- handle-delete
  [{:keys [state] id :map}]
  (if (custom-map state id)
    {:state (cond-> (-> state
                        (update :zone-maps dissoc id)
                        (update-in [:config :input :trigger-map] #(apply dissoc % (map-keys state id))))
              (contains? (get-in state [:config :zone-map-pads]) id) (update-in [:config :zone-map-pads] dissoc id)
              (= id (get-in state [:zone-map :pending :map])) (assoc-in [:zone-map :pending] nil)
              (= id (get-in state [:zone-map :active])) (zone-maps/commit zone-maps/default-map-id)
              (= id (get-in state [:ui :zone-maps :selected])) (select-map nil))}
    {:state state}))

(defn- handle-select
  [{:keys [state] id :map}]
  {:state (select-map state id)})

(defn- handle-pointer
  [{:keys [map fx/event state]}]
  (if (= :press (vibes/pointer-action event))
    {:dispatch {:event/type :zone-map/press :map map
                :bar? (boolean (and (instance? MouseEvent event) (.isShiftDown ^MouseEvent event)))
                :src :pad}}
    {:state state}))

(defn- pad-map?
  [state id]
  (or (= :cycle id) (some? (zone-maps/map-by-id state id))))

(defn- handle-press
  [{:keys [map bar? input-time state]}]
  (if (pad-map? state map)
    {:show-clock/read {:on-read {:event/type :zone-map/schedule :map map :bar? (boolean bar?) :input-time input-time}}}
    {:state state}))

(defn- handle-schedule
  [{:keys [map bar? input-time clock state]}]
  (if (pad-map? state map)
    {:state (zone-maps/schedule state map
                                (or (boolean bar?) (true? (get-in state [:config :zone-map-pads map :bar?])))
                                (assoc clock :input-time input-time))}
    {:state state}))

(defn- handle-use-now
  [{:keys [map state]}]
  {:state (if (zone-maps/map-by-id state map) (zone-maps/commit state map) state)})

(defn- handle-set-pad-bar
  [{:keys [map bar? state]}]
  (if map
    {:state (if bar?
              (assoc-in state [:config :zone-map-pads map :bar?] true)
              (update-in state [:config :zone-map-pads] dissoc map))}
    {:state state}))

(defn- handle-clear-control
  [{:keys [map state]}]
  {:state (update-in state [:config :input :trigger-map]
                     (fnil u/remove-vals {})
                     (fn [action] (and (= :zone-map (:type action)) (= map (:target action)))))})

(defn handle
  "Dispatch :zones/*, :zone-maps/* and :zone-map/* events."
  [{:keys [event/type] :as event}]
  (case type
    :zones/set-default-target (handle-set-default-target event)
    :zones/set-label (handle-set-label event)
    :zone-maps/create (handle-create event)
    :zone-maps/duplicate (handle-duplicate event)
    :zone-maps/rename (handle-rename event)
    :zone-maps/set-lane (handle-set-lane event)
    :zone-maps/add-lane (handle-add-lane event)
    :zone-maps/remove-lane (handle-remove-lane event)
    :zone-maps/set-override (handle-set-override event)
    :zone-maps/set-past-lanes (handle-set-past-lanes event)
    :zone-maps/request-delete (handle-request-delete event)
    :zone-maps/delete (handle-delete event)
    :zone-maps/select (handle-select event)
    :zone-maps/use-now (handle-use-now event)
    :zone-map/pointer (handle-pointer event)
    :zone-map/press (handle-press event)
    :zone-map/schedule (handle-schedule event)
    :zone-map/set-pad-bar (handle-set-pad-bar event)
    :zone-map/clear-control (handle-clear-control event)
    {}))
