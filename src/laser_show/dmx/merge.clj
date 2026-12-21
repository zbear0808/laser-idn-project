(ns laser-show.dmx.merge
  "One universe's bytes from all its sources, and when it is lost. Pure:
   step folds in a decoded packet, expire runs when none comes. sACN merges
   HTP at the highest priority, Art-Net its first two sources HTP.
   Both give {:state :universe-bytes {univ
   <512 bytes>} :lost [univ …]}; a lost universe goes dark."
  (:require [laser-show.dmx.bytes :as dmx-bytes]
            [laser-show.dmx.sacn :as sacn]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def empty-state
  "A merge that has seen no packet."
  {:universes {}})

(def max-sacn-sources
  "How many sACN sources one universe merges."
  16)

(def artnet-loss-timeout-ms
  "How long an Art-Net source may be silent before it has failed and
   leaves the merge, and a universe with no source left is lost
  : an unchanging input may re-send only every 4 seconds."
  10000) ; Art-Net 4 Data Merging: the failed source is held in the merge buffer for 10 seconds

(def ^:private ^:const artnet-max-sources 2) ; Art-Net 4 Data Merging: merging is limited to two sources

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
            :drop-ms artnet-loss-timeout-ms}})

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
  "Expire the state to now-ms, then fold in one decoded :dmx packet (an
   Art-Net one with :from); any other only expires. A universe the packet
   brings back is in :universe-bytes, not :lost."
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
