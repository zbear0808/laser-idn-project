(ns laser-show.dmx.merge
  "One universe's bytes from all its sources, and when a universe is lost.
   Pure: the node folds each decoded packet in with step, and calls expire
   when no packet comes. What differs between the protocols is one policy
   each (policies); the rest is shared.

   - sACN (ANSI E1.31-2018 §6.2.3): the highest priority's data is
     definitive; sources at that priority merge slot by slot, the highest
     level taking precedence (HTP, the app's choice: §6.2.3.2 leaves it
     open). Up to max-sacn-sources per universe. A new source is refused,
     and the universe flagged :exceeded?, only when that many sources at
     or above its priority are there; else the lowest priority's oldest
     source (then the smallest CID) is let go to make room, so a higher
     priority is never refused. A packet out of sequence (§6.7.2, per
     source and universe) is discarded first, Stream_Terminated with it;
     one with Preview_Data (§6.2.6) is not used. A source is lost after
     E131_NETWORK_DATA_LOSS_TIMEOUT without a packet, or at once on
     Stream_Terminated, Preview_Data set or not (§6.7.1).
   - Art-Net (Art-Net 4, Data Merging): a source is an address and a
     Physical port (:from, which the node adds, and :physical); the first
     two merge HTP and any more are refused, the universe flagged
     :exceeded?. A source silent for artnet-loss-timeout-ms has failed: it
     stays in the merge for 10 s after its last packet while the other
     still sends. Sequence numbers aren't used to re-order.

   A universe is lost when none of its sources has sent within its
   protocol's loss timeout, or its last sACN source terminated: it comes
   back in :lost and leaves the state. Its last bytes are not held: the
   app goes dark (Q-PR-3-g).

   The state:

     {:universes {[:sacn 1] {:sources {cid {:data <bytes> :priority 100
                                            :seq 7 :source-name \"Desk\"
                                            :last-ms 1000}}
                             :exceeded? false}
                  [:artnet 1] {:sources {[\"10.0.0.1\" 0] {:data <bytes>
                                                           :last-ms 1000}}
                               :exceeded? false}}}

   step and expire give {:state :universe-bytes {[:sacn 1] <512 bytes>}
   :lost [[:sacn 2]]}: the merged bytes of each universe whose sources
   changed, slot 1 at index 0, a slot no source sent at 0."
  (:require [laser-show.dmx.bytes :as dmx-bytes]
            [laser-show.dmx.sacn :as sacn]))

(def empty-state
  "A merge that has seen no packet."
  {:universes {}})

(def max-sacn-sources
  "How many sACN sources one universe merges."
  16)

(def artnet-loss-timeout-ms
  "How long an Art-Net source may be silent before it has failed, and a
   universe with no other source is lost: sACN's
   E131_NETWORK_DATA_LOSS_TIMEOUT, as Art-Net 4 names none."
  2500)

(def ^:private ^:const artnet-max-sources 2) ; Art-Net 4 Data Merging: merging is limited to two sources

(def ^:private ^:const artnet-hold-ms 10000) ; Art-Net 4 Data Merging: the failed source is held in the merge buffer for 10 seconds

(def ^:private ^:const universe-slots 512) ; ANSI E1.31-2018 §3.2: a universe is a set of up to 512 data slots

(def ^:private policies
  {:sacn {:universe :universe
          :source-key :cid
          :entry #(select-keys % [:data :priority :seq :source-name])
          :rank :priority
          :sequenced? true
          :max-sources max-sacn-sources
          :loss-ms sacn/network-data-loss-timeout-ms
          :drop-ms sacn/network-data-loss-timeout-ms}
   :artnet {:universe :port-address
            :source-key (juxt :from :physical)
            :entry #(select-keys % [:data])
            :rank (constantly 0)
            :sequenced? false
            :max-sources artnet-max-sources
            :loss-ms artnet-loss-timeout-ms
            :drop-ms artnet-hold-ms}})

(defn- policy
  [[protocol]]
  (get policies protocol))

(defn- htp
  ^bytes [datas]
  (let [out (byte-array universe-slots)]
    (doseq [^bytes d datas]
      (dotimes [i (alength d)]
        (when (> (dmx-bytes/u8 d i) (dmx-bytes/u8 out i))
          (aset out i (aget d i)))))
    out))

(defn- merged
  ^bytes [k {:keys [sources]}]
  (let [rank (:rank (policy k))
        sources (vals sources)
        top (apply max (map rank sources))]
    (htp (map :data (filter #(= top (rank %)) sources)))))

(defn- age
  ^long [source ^long now-ms]
  (- now-ms (long (:last-ms source))))

(defn- result
  [state]
  {:state state :universe-bytes {} :lost []})

(defn- put-universe
  [r k universe]
  (-> r (assoc-in [:state :universes k] universe) (assoc-in [:universe-bytes k] (merged k universe))))

(defn- lose-universe
  [r k]
  (-> r (update-in [:state :universes] dissoc k) (update :lost conj k)))

(defn- with-sources
  [universe sources]
  (assoc universe :sources sources :exceeded? false))

(defn- expire-universe
  [r k universe now-ms]
  (let [{:keys [loss-ms drop-ms]} (policy k)
        sources (:sources universe)
        kept (into {} (filter #(< (age (val %) now-ms) (long drop-ms))) sources)]
    (cond
      (not-any? #(< (age % now-ms) (long loss-ms)) (vals sources)) (lose-universe r k)
      (= (count kept) (count sources)) r
      :else (put-universe r k (with-sources universe kept)))))

(defn expire
  "Drops the sources gone silent by now-ms: their universes' bytes are
   merged again, or come back :lost when none is left."
  [state now-ms]
  (reduce-kv (fn [r k universe] (expire-universe r k universe now-ms))
             (result state)
             (:universes state)))

(defn- terminate
  [r k universe sk]
  (let [sources (dissoc (:sources universe) sk)]
    (cond
      (= sources (:sources universe)) r
      (empty? sources) (lose-universe r k)
      :else (put-universe r k (with-sources universe sources)))))

(defn- room-for
  [k universe packet]
  (let [{:keys [rank max-sources]} (policy k)
        sources (:sources universe)
        at-or-above (count (filter #(>= (long (rank (val %))) (long (rank packet))) sources))]
    (cond
      (< (count sources) (long max-sources)) universe
      (>= at-or-above (long max-sources)) nil
      :else (let [lowest (first (sort-by (juxt (comp rank val) (comp :last-ms val) key) sources))]
              (update universe :sources dissoc (key lowest))))))

(defn- accept
  [r k universe sk packet now-ms]
  (let [universe (if (contains? (:sources universe) sk) universe (room-for k universe packet))]
    (if universe
      (put-universe r k (assoc-in universe [:sources sk] (assoc ((:entry (policy k)) packet) :last-ms now-ms)))
      (assoc-in r [:state :universes k :exceeded?] true))))

(defn- out-of-sequence?
  [k universe sk packet]
  (and (:sequenced? (policy k))
       (contains? (:sources universe) sk)
       (not (sacn/in-sequence? (get-in universe [:sources sk :seq]) (:seq packet)))))

(defn- back-from-lost
  [r]
  (update r :lost (fn [lost] (filterv #(not (contains? (:universe-bytes r) %)) lost))))

(defn step
  "Expires the state to now-ms, then folds in one decoded packet: a :dmx
   map from laser-show.dmx.sacn or laser-show.dmx.artnet, an Art-Net one
   with the sender's address as :from. Any other packet only expires.
   Expiry comes first: a universe it loses that the packet brings back is
   in :universe-bytes and not in :lost."
  [state packet now-ms]
  (let [r (expire state now-ms)]
    (if (not= :dmx (:op packet))
      r
      (let [{:keys [universe source-key]} (get policies (:protocol packet))
            k [(:protocol packet) (universe packet)]
            sk (source-key packet)
            universe (get-in r [:state :universes k] {:sources {} :exceeded? false})]
        (cond
          (out-of-sequence? k universe sk packet) r
          (:terminated? packet) (terminate r k universe sk)
          (:preview? packet) r
          :else (back-from-lost (accept r k universe sk packet now-ms)))))))
