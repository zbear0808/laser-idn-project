(ns laser-show.routing.rig-check
  "Check rig: what to look at before a show, one row per laser and problem,
   with a fix on each. Pure: problems reads the
   projectors, the rig order, the test pattern, which lasers were looked at
   this session and whether Stream is on."
  (:require [laser-show.animation.safety :as safety]
            [laser-show.routing.rig :as rig]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def kinds
  "The kinds of row, in the order a laser's rows come."
  [:audience-in-all :zone-unreadable :zone-never-set :audience-whole-range :test-pattern
   :audience-not-looked-at :audience-split :graphics-split])

(defn- reveal [id]
  {:event/type :ui/reveal-projector :projector-id id})

(defn- set-zone [id]
  {:label "Set its zone" :event (reveal id)})

(defn- tagged? [p tag]
  (boolean (some #{tag} (:tags p))))

(defn- listed? [p group]
  (boolean (some #{group} (:zone-groups p))))

(defn- laser-rows
  [{:keys [running? calibrating looked-at]} id p]
  (let [n (rig/display-name p id)
        audience? (rig/audience? p)
        zone-set? (rig/zone-set? p)
        zone (when zone-set? (safety/readable (:safety p)))
        on? (rig/enabled? p)]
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

(defn problems
  "The rig's rows, warnings first, then in rig order, each {:id [:rig kind
   projector-id] :kind :level (:warning or :info) :projector-id :text :go
   :actions [{:label :event}]}. state: :projectors, :rig and the session keys."
  [state]
  (let [projectors (:projectors state)
        order (rig/effective-order (get-in state [:rig :order]) projectors)
        place (zipmap order (range))
        kind-place (zipmap kinds (range))
        session {:running? (boolean (get-in state [:backend :streaming :running?]))
                 :calibrating (get-in state [:projector-ui :calibrating-projector-id])
                 :looked-at (set (get-in state [:rig-ui :looked-at]))}]
    (->> order
         (mapcat (fn [id]
                   (map #(assoc % :id [:rig (:kind %) id] :projector-id id :go (reveal id))
                        (laser-rows session id (get projectors id)))))
         (sort-by (fn [{:keys [level projector-id kind]}]
                    [(if (= :warning level) 0 1) (place projector-id) (kind-place kind)]))
         vec)))
