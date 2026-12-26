(ns laser-show.routing.zone-remap-test
  "The zone stage: a Reroute's table moving
   frames between keys, the join's order, the editor's points following the
   keys, and the invariants on generated frames."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.test-support.walk :as walk]))

(defn- pic
  [n x]
  (frame/from-vectors (map (fn [i] [(double x) (/ (double i) 100.0) 1.0 0.5 0.0]) (range n))))

(def ^:private P (pic 33 0.1))
(def ^:private X (pic 33 0.2))
(def ^:private Y (pic 10 0.3))
(def ^:private Z (pic 21 0.4))

(defn- pictures-in
  [f]
  (->> (frame/->vectors f)
       (remove (fn [[_ _ r g b]] (and (zero? (double r)) (zero? (double g)) (zero? (double b)))))
       (partition-by first)
       (mapv (fn [run] [(ffirst run) (count run)]))))

(defn- reroute
  ([frames table] (reroute frames table (constantly true)))
  ([frames table known?]
   (:frames (zone-remap/run-reroute frames {:table table} {:known? known?}))))

(deftest join-order-is-key-order-test
  (testing "frames that land on one key join in the order of their old keys, whatever the map's order"
    (let [table {:auto/right :auto/left}
          a (reroute (array-map [:auto/left :auto/right] Y :auto/left X) table)
          b (reroute (array-map :auto/left X [:auto/left :auto/right] Y) table)]
      (is (= {:auto/left (frames/concatenate-frames [X Y])} a) "A before [A B]")
      (is (= a b))))
  (testing "single refs by namespace (none first) and name, then unions"
    (is (= (frames/concatenate-frames [Y X Z P])
           (:group/c (reroute {:graphics Y :auto/right Z :auto/left X [:graphics :auto/left] P}
                              {:graphics :group/c :auto/left :group/c :auto/right :group/c}))))))

(deftest join-never-holds-a-frame-twice-test
  (let [out (reroute {:auto/left X :auto/right X :group/c Y} {:auto/left :group/d :auto/right :group/d :group/c :group/d})]
    (is (= {:group/d (frames/concatenate-frames [X Y])} out) "one object under two keys joins once")
    (is (= (+ 33 2 10) (count (:group/d out)))))
  (is (identical? X (:group/c (reroute {:auto/left X :auto/right X} {:auto/left :group/c :auto/right :group/c})))
      "two keys of one object land as that object"))

(deftest item-points-follow-the-keys-test
  (let [{:keys [frames f]} (zone-remap/run-reroute {:all P :auto/left X} {:table {:all :auto/right}} {:known? any?})
        item-points [[:i1 {:all 33}] [:i2 {:auto/left 33}] [:i3 {:graphics 9}]]]
    (is (= {:auto/left X :auto/right P} frames))
    (is (= [[:i1 {:auto/right 33}] [:i2 {:auto/left 33}] [:i3 {:graphics 9}]]
           (zone-remap/rekey-item-points item-points f)))
    (is (nil? (zone-remap/rekey-item-points nil f)))))

(deftest reroute-table-test
  (let [Q X R Y
        left-right->odd-even {:auto/left :auto/odd :auto/right :auto/even}]
    (is (= {:auto/odd P :auto/even Q} (reroute {:auto/left P :auto/right Q} left-right->odd-even))
        "Left and Right to Odd and Even")
    (is (= {:all P :auto/odd Q} (reroute {:all P :auto/left Q} left-right->odd-even))
        "All isn't named, so it stays (literal keys)")
    (is (= {:all (frames/concatenate-frames [R P Q])}
           (reroute {:auto/left P :auto/right Q :all R} {:auto/left :all :auto/right :all}))
        "frames that land on All join in key order, All, Left, Right")
    (is (= {[:auto/right :group/beams] P}
           (reroute {[:auto/left :group/beams] P} {:auto/left :auto/right :auto/right :auto/left}))
        "a union key maps ref by ref")
    (let [frames {:group/gone P}]
      (is (identical? frames (reroute frames {:group/gone :auto/left} #(not= :group/gone %)))
          "an entry naming a ref the rig doesn't know is dropped: the identity"))))

(deftest reroute-key-fn-test
  (let [frames {:auto/left P}
        {f :f out :frames} (zone-remap/run-reroute frames {:table {:auto/left :auto/right}} {:known? any?})]
    (is (= {:auto/right P} out))
    (is (= :auto/right (f :auto/left)) "its key fn re-keys the editor's points too"))
  (let [frames {:auto/left P}]
    (doseq [table [{} nil "text" {:auto/right :auto/left} {:auto/left :auto/left} {"a" :auto/left} {:auto/left [:all]}]]
      (let [{f :f out :frames} (zone-remap/run-reroute frames {:table table} {:known? any?})]
        (is (identical? frames out) (pr-str table))
        (is (nil? f) (pr-str table))))))

(def ^:private reroute-pool
  [:all :auto/left :auto/right :auto/odd :auto/even :group/c :group/gone :auto.laser/p2])

(defn- reroute-case
  [^java.util.Random rnd]
  (let [pick (fn [xs] (nth xs (.nextInt rnd (count xs))))
        k (fn [] (if (zero? (.nextInt rnd 4)) (vec (sort (distinct [(pick reroute-pool) (pick reroute-pool)]))) (pick reroute-pool)))
        ks (distinct (repeatedly (inc (.nextInt rnd 5)) k))]
    {:frames (into {} (map-indexed (fn [j key] [key (pic (inc (.nextInt rnd 30)) (/ (inc j) 10.0))])) ks)
     :entries (vec (repeatedly (.nextInt rnd 6) (fn [] [(pick reroute-pool) (pick (conj reroute-pool [:all :auto/left] "text"))])))}))

(defn- reroute-failure
  [frames entries]
  (let [known? #(not= :group/gone %)
        table (into {} entries)
        out (reroute frames table known?)
        in-pictures (into #{} (map #(frame/x (val %) 0)) frames)
        out-pictures (mapcat (comp pictures-in val) out)
        moves? (some (fn [[from to]] (and (keyword? to) (known? from) (known? to) (not= from to)
                                          (some #(some #{from} (if (vector? %) % [%])) (keys frames))))
                     table)]
    (cond
      (not= in-pictures (set (map first out-pictures))) {:why "a picture went missing" :out (keys out)}
      (not (apply distinct? (cons ::none (map first out-pictures)))) {:why "a picture came out twice" :out (keys out)}
      (and (not moves?) (not (identical? frames out))) {:why "nothing to move, yet not the same map" :out (keys out)}
      :else nil)))

(deftest reroute-drops-no-picture-test
  (doseq [seed (walk/seeds "REROUTE_FUZZ" [20261211])
          :let [rnd (java.util.Random. seed)]
          trial (range 300)]
    (let [{:keys [frames entries]} (reroute-case rnd)]
      (when-let [failure (reroute-failure frames entries)]
        (let [{shrunk :steps} (walk/shrink entries #(reroute-failure frames %))]
          (is false (str "seed " seed " trial " trial ": " (:why failure) "\nframes " (pr-str (keys frames))
                         "\ntable " (pr-str entries) "\nshrunk " (pr-str shrunk))))))))
