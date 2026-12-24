(ns laser-show.routing.rig-check
  "Check rig: what to look at before a show, one row per laser and problem
   (one per output that lasers share), with a fix on each. Pure: problems reads the
   projectors, the rig order, the test pattern, which lasers were looked at
   this session, the last scan and address checks, and whether Stream is on."
  (:require [clojure.string :as str]
            [laser-show.animation.safety :as safety]
            [laser-show.common.util :as u]
            [laser-show.idn.host :as idn-host]
            [laser-show.idn.stream :as stream]
            [laser-show.routing.rig :as rig]
            [laser-show.state.extractors :as ex]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def kinds
  "The kinds of row, in the order a laser's rows come."
  [:audience-in-all :zone-unreadable :zone-never-set :audience-whole-range :shared-address
   :shared-output :shared-default-output :test-pattern
   :audience-not-looked-at :audience-split :graphics-split])

(defn- reveal [id]
  {:event/type :ui/reveal-projector :projector-id id})

(defn- set-zone [id]
  {:label "Set its zone" :event (reveal id)})

(defn- tagged? [p tag]
  (boolean (some #{tag} (:tags p))))

(defn- listed? [p group]
  (boolean (some #{group} (:zone-groups p))))

(defn- turn-off [id laser]
  {:label (str "Turn " laser " off")
   :event {:event/type :projectors/set-enabled :projector-id id :enabled? false}})

(defn- shared-address-text
  [laser {:keys [host] :as p} reach interfaces]
  (when (and (rig/enabled? p) (rig/idn? p) (rig/idn-host? host))
    (let [host (str/trim host)
          found (when (= host (some-> (:host reach) str/trim)) (:address reach))]
      (when-let [{:keys [kind address]} (idn-host/typed-shared (or found host) interfaces)]
        (str laser " sends to " (if (= host address) host (str host " (" address ")")) ", a " (name kind)
             " address: every unit that takes its packets draws " laser "'s picture, whatever that unit's own zone says.")))))

(defn- laser-rows
  [{:keys [running? calibrating looked-at reach interfaces]} id p]
  (let [n (rig/display-name p id)
        audience? (rig/audience? p)
        zone-set? (rig/zone-set? p)
        zone (when zone-set? (safety/readable (:safety p)))
        on? (rig/enabled? p)
        shared-address (shared-address-text n p (get reach id) interfaces)]
    (cond-> []
      (and audience? (not (true? (:exclude-from-all? p))))
      (conj {:kind :audience-in-all :level :warning
             :text (str n " scans the audience and is in All: every cue on All, Left, Right, Odd and Even reaches it.")
             :actions [{:label "Exclude from All"
                        :event {:event/type :projectors/set-exclude-from-all :projector-id id :exclude? true}}]})

      (and zone-set? (nil? zone))
      (conj {:kind :zone-unreadable :level :warning
             :text (str n "'s safety zone can't be read, so it stays dark.")
             :actions [(set-zone id)]})

      (not zone-set?)
      (conj {:kind :zone-never-set :level (if on? :warning :info)
             :text (str n "'s safety zone was never set: it can draw anywhere it can reach.")
             :actions [(set-zone id)
                       {:label "Keep the whole range"
                        :event {:event/type :projectors/accept-whole-range :projector-id id}}]})

      (and audience? zone (= safety/default-safety zone))
      (conj {:kind :audience-whole-range :level :warning
             :text (str n " scans the audience and its safety zone is the whole range.")
             :actions [(set-zone id)]})

      shared-address
      (conj {:kind :shared-address :level :warning
             :text shared-address
             :actions [(turn-off id n)]})

      (and running? on? (= calibrating id))
      (conj {:kind :test-pattern :level :warning
             :text (str n " is showing the test pattern.")
             :actions [{:label "Hide it" :event {:event/type :projectors/toggle-calibration :projector-id id}}]})

      (and audience? (not (contains? looked-at id)))
      (conj {:kind :audience-not-looked-at :level :info
             :text (str n " scans the audience and nobody has looked at its zone since the app started.")
             :actions [{:label "Go there" :event (reveal id)}]})

      (and (tagged? p :crowd-scanning) (not (listed? p :crowd)))
      (conj {:kind :audience-split :level :info
             :text (str n " is set to Scans the audience but isn't in Crowd Scanning: cues sent to Crowd Scanning skip it.")
             :actions [{:label "Put it in"
                        :event {:event/type :projectors/toggle-zone-group :projector-id id :zone-group-id :crowd}}]})

      (and (listed? p :crowd) (not (tagged? p :crowd-scanning)))
      (conj {:kind :audience-split :level :info
             :text (str n " is in Crowd Scanning but isn't set to Scans the audience.")
             :actions [{:label "Set it"
                        :event {:event/type :projectors/set-tag :projector-id id :tag :crowd-scanning :on? true}}]})

      (and (tagged? p :graphics) (not (listed? p :graphics)))
      (conj {:kind :graphics-split :level :info
             :text (str n " is marked Graphics but isn't in the Graphics group: cues sent to Graphics skip it.")
             :actions [{:label "Put it in"
                        :event {:event/type :projectors/toggle-zone-group :projector-id id :zone-group-id :graphics}}]}))))

(defn- address-text [host port]
  (cond
    (= stream/IDN_PORT port) host
    (and (str/includes? host ":") (not (str/starts-with? host "["))) (str "[" host "]:" port)
    :else (str host ":" port)))

(defn- idn-output
  [id {:keys [host port service-id] :as p}]
  (when (and (rig/enabled? p) (rig/idn? p) (rig/idn-host? host))
    (let [host (str/trim host)
          port (or port stream/IDN_PORT)]
      {:id id
       :laser (rig/display-name p id)
       :unit [(str/lower-case host) port]
       :address (address-text host port)
       :service (rig/output-number service-id)})))

(defn- shared-row
  [kind text outputs]
  {:kind kind :level :warning
   :text (str text ": each one's safety zone limits only its own picture.")
   :actions (mapv (fn [{:keys [id laser]}] (turn-off id laser)) outputs)})

(defn- lasers-text [outputs]
  (u/and-list (map :laser outputs)))

(defn- shared-output-row
  [[{:keys [address service]} :as outputs]]
  (shared-row :shared-output
              (str (lasers-text outputs) (if (= 2 (count outputs)) " both drive " " all drive ")
                   address (if (= 0 service) "'s default output" (str " output " service)))
              outputs))

(defn- shared-default-row
  [defaults numbered]
  (shared-row :shared-default-output
              (str (lasers-text defaults) (if (= 1 (count defaults)) " drives " " drive ")
                   (:address (first defaults)) "'s default output, which may be the one "
                   (lasers-text numbered) (if (= 1 (count numbered)) " drives" " drive"))
              (into defaults numbered)))

(defn- told-apart
  [outputs order]
  (let [named (frequencies (map :laser outputs))
        place (zipmap order (iterate inc 1))]
    (map (fn [{:keys [id laser] :as output}]
           (cond-> output
             (< 1 (long (named laser))) (assoc :laser (str laser " (no. " (place id) " from the left)"))))
         outputs)))

(defn- shared-output-rows
  [order projectors]
  (let [outputs (told-apart (keep #(idn-output % (get projectors %)) order) order)
        row-of (fn [row [{:keys [id]}]] [id row])]
    (concat
     (for [[_ shared] (group-by (juxt :unit :service) outputs)
           :when (< 1 (count shared))]
       (row-of (shared-output-row shared) shared))
     (for [[_ of-unit] (group-by :unit outputs)
           :let [{defaults true numbered false} (group-by #(= 0 (:service %)) of-unit)]
           :when (and defaults numbered)]
       (row-of (shared-default-row defaults numbered) defaults)))))

(defn problems
  "The rig's rows, warnings first, then in rig order (a shared output's on its first
   laser), each {:id [:rig kind projector-id] :kind :level (:warning or :info) :projector-id
   :text :go :actions [{:label :event}]}. state: :projectors, :rig and the session keys."
  [state]
  (let [projectors (:projectors state)
        order (rig/effective-order (get-in state [:rig :order]) projectors)
        place (zipmap order (range))
        kind-place (zipmap kinds (range))
        session {:running? (boolean (get-in state [:backend :streaming :running?]))
                 :calibrating (get-in state [:projector-ui :calibrating-projector-id])
                 :looked-at (set (get-in state [:rig-ui :looked-at]))
                 :reach (get-in state [:rig-ui :reach])
                 :interfaces (ex/known-interfaces state)}]
    (->> (concat (for [id order, row (laser-rows session id (get projectors id))] [id row])
                 (shared-output-rows order projectors))
         (map (fn [[id row]] (assoc row :id [:rig (:kind row) id] :projector-id id :go (reveal id))))
         (sort-by (fn [{:keys [level projector-id kind]}]
                    [(if (= :warning level) 0 1) (place projector-id) (kind-place kind)]))
         vec)))
