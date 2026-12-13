(ns laser-show.dmx.merge
  "One universe's bytes from all its sources, and when a universe is lost.
   Pure: the node folds each decoded packet in with step, and calls expire
   when no packet comes.

   - sACN (ANSI E1.31-2018 §6.2.3): the highest priority's data is
     definitive; sources at that priority merge slot by slot, the highest
     level taking precedence (HTP, the app's choice: §6.2.3.2 leaves it
     open). Up to max-sacn-sources per universe; a source past them is
     refused and the universe flagged :exceeded?, until one leaves
     (§6.2.3.4: the limit and this resolution are declared to the user).
     A packet out of sequence (§6.7.2) or with Preview_Data (§6.2.6) is
     not used. A source is lost after E131_NETWORK_DATA_LOSS_TIMEOUT
     without a packet, or at once on Stream_Terminated (§6.7.1).
   - Art-Net (Art-Net 4, Data Merging): a source is an address and a
     Physical port (:from, which the node adds, and :physical); the first
     two merge HTP and any more are ignored. A source silent for 2.5 s,
     sACN's timeout, has failed: it stays in the merge for 10 s after its
     last packet while the other still sends.

   A universe is lost when no source is left (sACN) or none has sent for
   2.5 s (Art-Net): it comes back in :lost and leaves the state. A lost
   universe's last bytes are not held: the app goes dark (Q-PR-3-g).

   The state:

     {:universes {[:sacn 1] {:sources {cid {:data <bytes> :priority 100
                                            :seq 7 :name \"Desk\"
                                            :last-ms 1000}}
                             :exceeded? false}
                  [:artnet 1] {:sources {[\"10.0.0.1\" 0] {:data <bytes>
                                                           :last-ms 1000}}}}}

   step and expire give {:state :universe-bytes {[:sacn 1] <512 bytes>}
   :lost [[:sacn 2]]}: the merged bytes of each universe whose sources
   changed, slot 1 at index 0, a slot no source sent at 0."
  (:require [laser-show.dmx.sacn :as sacn]))

(def empty-state
  "A merge that has seen no packet."
  {:universes {}})

(def max-sacn-sources
  "How many sACN sources one universe merges."
  16)

(def ^:private ^:const artnet-max-sources 2) ; Art-Net 4 Data Merging: merging is limited to two sources

(def ^:private ^:const artnet-hold-ms 10000) ; Art-Net 4 Data Merging: the failed source is held in the merge buffer for 10 seconds

(def ^:private ^:const universe-slots 512)

(defn- htp
  ^bytes [datas]
  (let [out (byte-array universe-slots)]
    (doseq [^bytes d datas]
      (dotimes [i (alength d)]
        (let [v (aget d i)]
          (when (> (bit-and (long v) 0xFF) (bit-and (long (aget out i)) 0xFF))
            (aset out i v)))))
    out))

(defn- merged
  ^bytes [[protocol] {:keys [sources]}]
  (let [sources (vals sources)]
    (htp (map :data (if (= protocol :sacn)
                      (let [top (apply max (map :priority sources))]
                        (filter #(= top (:priority %)) sources))
                      sources)))))

(defn- age
  ^long [source ^long now-ms]
  (- now-ms (long (:last-ms source))))

(defn- live?
  [source now-ms]
  (< (age source now-ms) (long sacn/network-data-loss-timeout-ms)))

(defn- expire-universe
  [[protocol] universe now-ms]
  (let [sources (:sources universe)]
    (if (= protocol :sacn)
      (let [kept (into {} (filter #(live? (val %) now-ms)) sources)]
        (cond
          (empty? kept) :lost
          (= (count kept) (count sources)) :same
          :else (assoc universe :sources kept :exceeded? false)))
      (if (not-any? #(live? % now-ms) (vals sources))
        :lost
        (let [kept (into {} (filter #(< (age (val %) now-ms) artnet-hold-ms)) sources)]
          (if (= (count kept) (count sources)) :same (assoc universe :sources kept)))))))

(defn- result
  [state]
  {:state state :universe-bytes {} :lost []})

(defn expire
  "Drops the sources gone silent by now-ms: their universes' bytes are
   merged again, or come back :lost when none is left."
  [state now-ms]
  (reduce-kv (fn [r k universe]
               (let [u (expire-universe k universe now-ms)]
                 (case u
                   :same r
                   :lost (-> r (update-in [:state :universes] dissoc k) (update :lost conj k))
                   (-> r (assoc-in [:state :universes k] u) (assoc-in [:universe-bytes k] (merged k u))))))
             (result state)
             (:universes state)))

(defn- new-universe
  [[protocol]]
  (if (= protocol :sacn) {:sources {} :exceeded? false} {:sources {}}))

(defn- universe-key
  [{:keys [protocol universe port-address]}]
  (if (= protocol :sacn) [:sacn universe] [:artnet port-address]))

(defn- source-key
  [{:keys [protocol cid from physical]}]
  (if (= protocol :sacn) cid [from physical]))

(defn- source-entry
  [{:keys [protocol data priority seq source-name]} now-ms]
  (if (= protocol :sacn)
    {:data data :priority priority :seq seq :name source-name :last-ms now-ms}
    {:data data :last-ms now-ms}))

(defn- terminate
  [r k universe sk]
  (let [sources (dissoc (:sources universe) sk)]
    (cond
      (= sources (:sources universe)) r
      (empty? sources) (-> r (update-in [:state :universes] dissoc k) (update :lost conj k))
      :else (let [u (assoc universe :sources sources :exceeded? false)]
              (-> r (assoc-in [:state :universes k] u) (assoc-in [:universe-bytes k] (merged k u)))))))

(defn- room-for
  [universe packet]
  (let [sources (:sources universe)
        p (long (:priority packet))
        at-or-above (count (filter #(>= (long (:priority (val %))) p) sources))]
    (cond
      (< (count sources) max-sacn-sources) universe
      (>= at-or-above max-sacn-sources) nil
      :else (let [lowest (first (sort-by (juxt (comp :priority val) (comp :last-ms val) key) sources))]
              (update universe :sources dissoc (key lowest))))))

(defn- accept
  [r k universe sk packet now-ms]
  (let [sources (:sources universe)
        known (get sources sk)
        sacn? (= (first k) :sacn)
        universe (cond
                   known universe
                   sacn? (room-for universe packet)
                   (< (count sources) artnet-max-sources) universe)]
    (if (nil? universe)
      (if sacn? (assoc-in r [:state :universes k :exceeded?] true) r)
      (let [u (assoc-in universe [:sources sk] (source-entry packet now-ms))]
        (-> r (assoc-in [:state :universes k] u) (assoc-in [:universe-bytes k] (merged k u)))))))

(defn- out-of-sequence?
  [universe sk packet]
  (when-let [known (get-in universe [:sources sk])]
    (and (= :sacn (:protocol packet)) (not (sacn/in-sequence? (:seq known) (:seq packet))))))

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
      (let [k (universe-key packet)
            universe (get-in r [:state :universes k] (new-universe k))
            sk (source-key packet)]
        (cond
          (out-of-sequence? universe sk packet) r
          (:terminated? packet) (terminate r k universe sk)
          (:preview? packet) r
          :else (back-from-lost (accept r k universe sk packet now-ms)))))))
