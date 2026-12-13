(ns laser-show.dmx.merge-test
  "Merging a universe's sources: sACN by ANSI E1.31-2018 §6.2.3 (highest
   priority, then HTP, the app's choice, which §6.2.3.2 leaves open) and
   §6.7.1 (data loss), Art-Net by Art-Net 4's Data Merging (HTP of the first
   two sources, a failed one held 10 seconds). Packets are decoded maps, as
   laser-show.dmx.sacn and laser-show.dmx.artnet return them; an Art-Net one
   carries the sender's address the node adds as :from."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.dmx.merge :as merge]))

(def ^:private cid-a #uuid "00000000-0000-4000-8000-00000000000a")
(def ^:private cid-b #uuid "00000000-0000-4000-8000-00000000000b")

(defn- slots
  [& vs]
  (byte-array (map unchecked-byte vs)))

(defn- sacn
  [cid priority seq & vs]
  {:op :dmx :protocol :sacn :cid cid :source-name (str cid) :priority priority
   :sync-address 0 :seq seq :preview? false :terminated? false :force-sync? false
   :universe 1 :data (apply slots vs)})

(defn- artnet
  [from & vs]
  {:op :dmx :protocol :artnet :port-address 1 :seq 0 :physical 0 :data (apply slots vs) :from from})

(defn- run
  [steps]
  (reduce (fn [{:keys [state]} [packet now]]
            (if packet (merge/step state packet now) (merge/expire state now)))
          {:state merge/empty-state}
          steps))

(defn- ch
  [result k n]
  (some-> (get-in result [:universe-bytes k]) (aget (dec n)) (bit-and 0xFF)))

(deftest sacn-highest-priority-wins-test
  (testing "§6.2.3: the highest priority's data is definitive"
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(sacn cid-b 150 0 10) 10]])]
      (is (= 10 (ch r [:sacn 1] 1)))
      (is (= 512 (alength ^bytes (get-in r [:universe-bytes [:sacn 1]]))))))
  (testing "a lower priority's packet gives the higher one's data"
    (is (= 10 (ch (run [[(sacn cid-b 150 0 10) 0] [(sacn cid-a 100 0 200) 10]]) [:sacn 1] 1))))
  (testing "when the higher priority's source is lost, the lower one's data is definitive"
    (let [r (run [[(sacn cid-b 150 0 10) 0] [(sacn cid-a 100 0 200) 10]
                  [(sacn cid-a 100 1 200) 2000] [nil 2500]])]
      (is (= 200 (ch r [:sacn 1] 1)))
      (is (= [] (:lost r))))))

(deftest equal-priority-htp-test
  (testing "at equal priority each slot takes the highest level (HTP)"
    (let [r (run [[(sacn cid-a 100 0 200 0) 0] [(sacn cid-b 100 0 10 50) 10]])]
      (is (= [200 50 0] [(ch r [:sacn 1] 1) (ch r [:sacn 1] 2) (ch r [:sacn 1] 3)]))))
  (testing "slots past a source's last are 0"
    (is (= 0 (ch (run [[(sacn cid-a 100 0 200) 0]]) [:sacn 1] 512)))))

(deftest sacn-sequence-test
  (testing "§6.7.2: an out-of-sequence packet from a source is discarded"
    (let [r (run [[(sacn cid-a 100 10 200) 0] [(sacn cid-a 100 9 5) 10]])]
      (is (= {} (:universe-bytes r)))
      (is (= 7 (ch (run [[(sacn cid-a 100 10 200) 0] [(sacn cid-a 100 9 5) 10] [(sacn cid-a 100 11 7) 20]])
                   [:sacn 1] 1))
          "the next in-sequence packet")))
  (testing "§6.7.2: sequences are evaluated separately for each universe"
    (let [r (run [[(sacn cid-a 100 10 200) 0] [(assoc (sacn cid-a 100 9 5) :universe 2) 10]])]
      (is (= 5 (ch r [:sacn 2] 1)))))
  (testing "sequences are kept per source"
    (is (= 10 (ch (run [[(sacn cid-a 100 10 200) 0] [(sacn cid-b 150 9 10) 10]]) [:sacn 1] 1)))))

(deftest preview-data-ignored-test
  (testing "§6.2.6: Preview_Data shall not be used to generate live output"
    (let [r (run [[(assoc (sacn cid-a 100 0 200) :preview? true) 0]])]
      (is (= {} (:universe-bytes r)))
      (is (= merge/empty-state (:state r))))
    (is (= 10 (ch (run [[(sacn cid-a 100 0 10) 0] [(assoc (sacn cid-b 150 0 200) :preview? true) 10]
                        [(sacn cid-a 100 1 10) 20]])
                  [:sacn 1] 1)))))

(deftest artnet-two-sources-third-ignored-test
  (testing "Data Merging: two sources merge HTP"
    (let [r (run [[(artnet "10.0.0.1" 200 0) 0] [(artnet "10.0.0.2" 10 50) 10]])]
      (is (= [200 50] [(ch r [:artnet 1] 1) (ch r [:artnet 1] 2)]))))
  (testing "Data Merging: any additional source is ignored"
    (let [r (run [[(artnet "10.0.0.1" 200) 0] [(artnet "10.0.0.2" 10) 10] [(artnet "10.0.0.3" 255) 20]])]
      (is (= {} (:universe-bytes r)))
      (is (true? (get-in r [:state :universes [:artnet 1] :exceeded?])) "and the universe is flagged, as sACN's is")
      (is (= 200 (ch (merge/step (:state r) (artnet "10.0.0.1" 200) 30) [:artnet 1] 1)))))
  (testing "Data Merging: the same address with another Physical is another source"
    (let [r (run [[(artnet "10.0.0.1" 200) 0] [(assoc (artnet "10.0.0.1" 10) :physical 1) 10]
                  [(artnet "10.0.0.3" 255) 20]])]
      (is (= {} (:universe-bytes r)))))
  (testing "universes merge apart"
    (let [r (run [[(artnet "10.0.0.1" 200) 0] [(artnet "10.0.0.2" 10) 10]
                  [(assoc (artnet "10.0.0.3" 255) :port-address 2) 20]])]
      (is (= 255 (ch r [:artnet 2] 1))))))

(deftest artnet-failed-source-held-10s-test
  (let [a (artnet "10.0.0.1" 200)
        b (artnet "10.0.0.2" 10)
        steps [[a 0] [b 0] [b 2000] [b 4000] [b 6000] [b 8000]]]
    (testing "Data Merging: a failed source is held in the merge for 10 seconds"
      (is (= 200 (ch (run (conj steps [b 9999])) [:artnet 1] 1))))
    (testing "and leaves it after"
      (let [r (run (conj steps [b 9000] [nil 10000]))]
        (is (= 10 (ch r [:artnet 1] 1)))
        (is (= [] (:lost r)))))
    (testing "a third source joins once the failed one has left"
      (is (= 255 (ch (run (conj steps [b 9000] [b 10000] [(artnet "10.0.0.3" 255) 10001])) [:artnet 1] 1))))
    (testing "a source that comes back within the 10 seconds stays in the merge"
      (is (= 200 (ch (run (conj steps [a 9000] [b 10500])) [:artnet 1] 1))))))

(deftest data-loss-after-2500ms-test
  (testing "§6.7.1: no packet from the only source for E131_NETWORK_DATA_LOSS_TIMEOUT: the universe is lost"
    (let [steps [[(sacn cid-a 100 0 200) 1000]]]
      (is (= [] (:lost (run (conj steps [nil 3499])))))
      (let [r (run (conj steps [nil 3500]))]
        (is (= [[:sacn 1]] (:lost r)))
        (is (= {} (:universe-bytes r)))
        (is (= merge/empty-state (:state r))))))
  (testing "§6.7.1: loss is per source: a second source keeps the universe, with its own data"
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(sacn cid-b 100 0 10) 0] [(sacn cid-b 100 1 10) 2000] [nil 2500]])]
      (is (= [] (:lost r)))
      (is (= 10 (ch r [:sacn 1] 1)))))
  (testing "a packet for another universe expires this one too"
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(assoc (sacn cid-a 100 0 7) :universe 2) 2500]])]
      (is (= [[:sacn 1]] (:lost r)))
      (is (= 7 (ch r [:sacn 2] 1)))))
  (testing "Art-Net: a source re-sending every 4 s, as Art-Net 4's ArtDmx allows, stays live (Q-PR-3-j)"
    (let [a (artnet "10.0.0.1" 200)
          r (run [[a 0] [nil 4000] [a 4000] [nil 8000] [a 8000] [nil 9999]])]
      (is (= [] (:lost r)))
      (is (= 1 (count (get-in r [:state :universes [:artnet 1] :sources]))) "still merged"))
    (is (= [] (:lost (run [[(artnet "10.0.0.1" 200) 0] [nil 9999]])))))
  (testing "Art-Net: with no source sending for 10 s, the universe is lost"
    (is (= [[:artnet 1]] (:lost (run [[(artnet "10.0.0.1" 200) 0] [nil 10000]]))))
    (is (= [[:artnet 1]] (:lost (run [[(artnet "10.0.0.1" 200) 0] [(artnet "10.0.0.2" 10) 1000] [nil 11000]]))))
    (is (= [] (:lost (run [[(artnet "10.0.0.1" 200) 0] [(artnet "10.0.0.2" 10) 1000] [nil 10999]])))))
  (testing "Port-Address 0 merges like any other universe (Q-PR-3-k)"
    (is (= 200 (ch (run [[(assoc (artnet "10.0.0.1" 200) :port-address 0) 0]]) [:artnet 0] 1))))
  (testing "a packet that brings a universe back in the step that lost it: in :universe-bytes, not :lost"
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(sacn cid-a 100 1 5) 3000]])]
      (is (= [] (:lost r)))
      (is (= 5 (ch r [:sacn 1] 1))))
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(assoc (sacn cid-a 100 0 7) :universe 2) 0]
                  [(sacn cid-a 100 1 5) 3000]])]
      (is (= [[:sacn 2]] (:lost r)) "another universe lost in the same step still is")))
  (testing "a lost universe starts again with its next packet"
    (is (= 5 (ch (run [[(sacn cid-a 100 0 200) 0] [nil 2500] [(sacn cid-a 100 0 5) 2600]]) [:sacn 1] 1)))))

(deftest stream-terminated-is-loss-test
  (testing "§6.2.6: Stream_Terminated puts the source's universe in data loss at once; its slots are ignored"
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(assoc (sacn cid-a 100 1 255) :terminated? true) 10]])]
      (is (= [[:sacn 1]] (:lost r)))
      (is (= {} (:universe-bytes r)))
      (is (= merge/empty-state (:state r)))))
  (testing "with another source left, the universe stays, on its data"
    (let [r (run [[(sacn cid-a 100 0 200) 0] [(sacn cid-b 100 0 10) 0]
                  [(assoc (sacn cid-a 100 1 255) :terminated? true) 10]])]
      (is (= [] (:lost r)))
      (is (= 10 (ch r [:sacn 1] 1)))))
  (testing "§6.7.2: an out-of-sequence Stream_Terminated packet is discarded like any other"
    (let [r (run [[(sacn cid-a 100 10 200) 0] [(assoc (sacn cid-a 100 9 255) :terminated? true) 10]])]
      (is (= [] (:lost r)))
      (is (= 200 (ch (merge/step (:state r) (sacn cid-a 100 11 200) 20) [:sacn 1] 1)))))
  (testing "§6.2.6: a packet with Stream_Terminated is data loss even with Preview_Data set"
    (is (= [[:sacn 1]] (:lost (run [[(sacn cid-a 100 0 200) 0]
                                    [(assoc (sacn cid-a 100 1 255) :terminated? true :preview? true) 10]])))))
  (testing "a terminated stream the merge never saw changes nothing"
    (let [r (run [[(assoc (sacn cid-a 100 1 255) :terminated? true) 10]])]
      (is (= [] (:lost r)))
      (is (= merge/empty-state (:state r))))))

(deftest sources-exceeded-test
  (testing "§6.2.3.4: at most max-sacn-sources per universe; one more is refused and flagged"
    (let [cids (map #(java.util.UUID. 0 (long %)) (range (inc merge/max-sacn-sources)))
          r (reduce (fn [{:keys [state]} c] (merge/step state (sacn c 100 0 1) 0)) {:state merge/empty-state} cids)]
      (is (= {} (:universe-bytes r)))
      (is (= merge/max-sacn-sources (count (get-in r [:state :universes [:sacn 1] :sources]))))
      (is (true? (get-in r [:state :universes [:sacn 1] :exceeded?])))
      (testing "until a source leaves"
        (let [r2 (merge/step (:state r) (assoc (sacn (first cids) 100 1 1) :terminated? true) 1)]
          (is (false? (get-in r2 [:state :universes [:sacn 1] :exceeded?])))))))
  (testing "§6.2.3: a higher priority is never refused because lower priorities fill the universe"
    (let [cids (map #(java.util.UUID. 0 (long %)) (range merge/max-sacn-sources))
          full (reduce (fn [{:keys [state]} c] (merge/step state (sacn c 50 0 1) 0)) {:state merge/empty-state} cids)
          r (merge/step (:state full) (sacn cid-b 200 0 9) 10)
          sources (get-in r [:state :universes [:sacn 1] :sources])]
      (is (= 9 (ch r [:sacn 1] 1)))
      (is (= merge/max-sacn-sources (count sources)) "a lower priority's source is let go to make room")
      (is (contains? sources cid-b))
      (is (not (contains? sources (java.util.UUID. 0 0))) "the one let go is the lowest priority's oldest, then its smallest CID")
      (testing "and a source at that lower priority, now untracked, is refused"
        (let [r2 (merge/step (:state r) (sacn (java.util.UUID. 0 0) 50 1 1) 20)]
          (is (= {} (:universe-bytes r2)))
          (is (true? (get-in r2 [:state :universes [:sacn 1] :exceeded?])))))))
  (testing "sources at or above the new priority fill the universe: it is refused"
    (let [cids (map #(java.util.UUID. 0 (long %)) (range merge/max-sacn-sources))
          full (reduce (fn [{:keys [state]} c] (merge/step state (sacn c 200 0 1) 0)) {:state merge/empty-state} cids)
          r (merge/step (:state full) (sacn cid-b 100 0 9) 10)]
      (is (= {} (:universe-bytes r)))
      (is (not (contains? (get-in r [:state :universes [:sacn 1] :sources]) cid-b))))))

(deftest other-ops-pass-through-test
  (testing "a packet that isn't universe data only expires"
    (let [s (:state (run [[(sacn cid-a 100 0 200) 0]]))]
      (is (= {:state s :universe-bytes {} :lost []} (merge/step s {:op :poll} 10)))
      (is (= [[:sacn 1]] (:lost (merge/step s {:op :timecode} 2500)))))))
