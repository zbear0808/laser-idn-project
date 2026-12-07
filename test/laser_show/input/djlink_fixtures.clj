(ns laser-show.input.djlink-fixtures
  "Data shaped like what the CDJ network owner (laser-show.input.djlink)
   makes of beat-link's reports, for tests without CDJs (rekordbox plan R4,
   RK-15): a player's status map, a track's metadata, an !positions entry,
   a deck as the app keeps it, and the events the owner sends."
  (:require [laser-show.djlink.decks :as decks]
            [laser-show.input.djlink :as djlink]))

(def strobe-metadata
  "A track's metadata as djlink's metadata->map makes it."
  {:title "Strobe" :artist "deadmau5" :duration-ms 637000 :bpm 128.0})

(def strobe
  "Strobe's identity, as a deck's :track."
  {:title "Strobe" :artist "deadmau5" :duration-ms 637000})

(defn status
  "A player's status map (djlink's status->map of a CdjStatus): a
   CDJ-3000 with a track loaded, paused, kvs over it."
  [player & {:as kvs}]
  (merge {:player player :model "CDJ-3000" :loaded? true :source [player "USB_SLOT" 41]
          :playing? false :on-air? false :master? false}
         kvs))

(defn position
  "An !positions entry (djlink's position->map of a TrackPositionUpdate):
   paused at 0 ms, kvs over it."
  [& {:as kvs}]
  (merge {:ms 0 :at-ns 0 :pitch 1.0 :playing? false :reverse? false :precise? true} kvs))

(defn deck
  "A deck as [:backend :djlink :decks n] holds it: player's CDJ-3000 with
   Strobe identified, exact positions, paused; kvs over it."
  [player & {:as kvs}]
  (merge (decks/deck-from-status (assoc (status player) :beats? true :precise? true)
                                 strobe-metadata nil nil)
         kvs))

(defn decks-event
  "The :djlink/decks event the owner sends for session."
  [session decks & {:keys [mixer?] :or {mixer? false}}]
  {:event/type :djlink/decks :session session
   :decks (into (sorted-map) (map (juxt :player identity)) decks)
   :mixer? mixer?})

(defn status-event
  "The :djlink/status event the owner sends for session."
  [session & {:as kvs}]
  (merge {:event/type :djlink/status :session session} kvs))

(defn reset-positions!
  "Forget every !positions entry."
  []
  (djlink/reset-positions!))

(defn with-clean-positions
  "Each fixture: no !positions entries before or after."
  [t]
  (reset-positions!)
  (try (t) (finally (reset-positions!))))
