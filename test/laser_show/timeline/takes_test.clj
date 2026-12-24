(ns laser-show.timeline.takes-test
  "laser-show.timeline.takes against its tables."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.takes :as takes]))

(deftest merge-spans-test
  (is (= [] (takes/merge-spans [])))
  (is (= [] (takes/merge-spans [[8.0 4.0]])) "an empty span goes")
  (is (= [[0 6]] (takes/merge-spans [[0 4] [3 6]])) "overlapping")
  (is (= [[0 6]] (takes/merge-spans [[0 4] [4 6]])) "touching")
  (is (= [[0 2] [3 6]] (takes/merge-spans [[3 6] [0 2]])) "sorted")
  (is (= [[0 8]] (takes/merge-spans [[0 8] [2 3]])) "inside")
  (let [spans [[0.0 4.0] [5.0 6.0]]]
    (is (identical? spans (takes/merge-spans spans)) "in normal form already: itself"))
  (testing "intersect, overlaps?"
    (is (= [[2.0 4.0] [5.0 6.0]] (takes/intersect [[0 4] [5 8]] [2 6])))
    (is (= [] (takes/intersect [[0 4]] [4 6])))
    (is (takes/overlaps? [[0 8]] [2 4]))
    (is (not (takes/overlaps? [[0 8]] [8 10])) "a point isn't a meeting")
    (is (not (takes/overlaps? [] [0 1])))))

(deftest normalize-spans-test
  (doseq [[spans expected why]
          [[nil [] "none"]
           [5 [] "not a list"]
           [{0.0 4.0} [] "a map"]
           [[[##NaN 4.0] [0.0 ##Inf] ["0" 4.0] [nil 4.0] [1.0] [1.0 2.0 3.0] nil 7 [4.0 8.0]] [[4.0 8.0]] "each bad span goes, the good one stays"]
           [[[-2.0 4.0]] [[0.0 4.0]] "cut at the show's start"]
           [[[-4.0 -2.0]] [] "wholly before it"]
           [[[4.0 2.0] [5.0 5.0]] [] "backwards, and empty"]
           [[[3.0 6.0] [0.0 4.0]] [[0.0 6.0]] "out of order and overlapping"]
           [[[0.0 4.0] [4.0 6.0] [7.0 8.0]] [[0.0 6.0] [7.0 8.0]] "touching"]
           [[[-1.0 1.0] [0.5 2.0]] [[0.0 2.0]] "cut, then merged"]
           [[[0.0 0.0625] [1.0 1.0624]] [[0.0 0.0625]] "min-clip-length long stays, a hair shorter goes"]
           [[[0.0 0.04] [0.04 0.08]] [[0.0 0.08]] "two slivers that touch are one long enough"]
           [['(0.0 4.0)] [[0.0 4.0]] "a span read as a list"]]]
    (is (= expected (#'takes/normalize-spans spans)) why))
  (let [spans [[0.0 4.0] [5.0 6.0]]]
    (is (identical? spans (#'takes/normalize-spans spans)) "in normal form already: itself")))

(def ^:private main-t1 {:id :a :track-id :t1})
(def ^:private lane-t1-k1 {:id :b :track-id :t1 :take-id :k1})
(def ^:private main-t2 {:id :c :track-id :t2})
(def ^:private lane-t1-k2 {:id :d :track-id :t1 :take-id :k2})

(deftest plays?-examples-test
  (testing "what plays: the main lane, or the audition, muted tracks and a pass's tracks quiet"
    (is (takes/plays? main-t1 #{} {} nil))
    (is (not (takes/plays? lane-t1-k1 #{} {} nil)))
    (is (= [true false true false]
           (mapv #(takes/plays? % #{} {:t1 :k1} nil) [lane-t1-k1 main-t1 main-t2 lane-t1-k2])))
    (is (= [false false] (mapv #(takes/plays? % #{:t1} {:t1 :k1} nil) [main-t1 lane-t1-k1])) "muted")
    (let [pass {:tracks #{:t1} :fx? true :slots #{:slider-1} :bed? true :blackout? true}]
      (is (= [false false true false false false]
             (mapv #(takes/plays? % #{} {} pass)
                   [{:type :fx :track-id :t9}
                    {:type :automation :slot :slider-1 :track-id :t9}
                    {:type :automation :slot :slider-2 :track-id :t9}
                    {:type :preset :track-id :t1}
                    {:type :group :track-id :t2 :recorded {:voice :bed}}
                    {:type :blackout :track-id :t3}]))))
    (is (not (takes/plays? lane-t1-k1 #{} {:t1 :k1} {:tracks #{:t1}}))
        "a pass quiets its tracks' auditioned lanes too")
    (is (takes/plays? {:type :fx :track-id :t2} #{} {} {:tracks #{:t1}}) "an FX item plays while :fx? isn't set")))

(deftest audible-test
  (let [by-track {:t1 [{:id :k1} {:id :k2}] :t2 [{:id :k5}]}]
    (is (= {:t1 :k1} (takes/audible by-track {:t1 :k1})))
    (is (= {} (takes/audible by-track {:t1 :k9})) "no such take: dropped")
    (is (= {} (takes/audible by-track {:t3 :k1})) "no such track")
    (is (= {:t2 :k5} (takes/audible by-track {:t1 :k5 :t2 :k5})) "a take of another track isn't this one's")
    (is (= {} (takes/audible by-track nil)))
    (is (takes/plays? {:track-id :t1} #{} (takes/audible by-track {:t1 :k9}) nil)
        "main t1 plays when the audition names no take")))

(defn- item [id take-id start len & kvs]
  (merge (cond-> {:id id :track-id :t :timeline/start start :timeline/duration len}
           take-id (assoc :take-id take-id))
         (apply hash-map kvs)))

(def ^:private a1 (item :a1 :k1 1.0 1.0))

(defn- a1c [& kvs]
  (apply item :a1c nil 1.0 1.0 :take/source {:take-id :k1 :item-id :a1} kvs))

(deftest comp-regions-examples-test
  (testing "the regions of a take still comped on the main lane"
    (is (= {:k1 [[1.0 2.0]]} (takes/comp-regions [a1 (a1c)] :t)))
    (is (= {:k1 [[1.5 2.0]]} (takes/comp-regions [a1 (a1c :timeline/start 1.5 :timeline/duration 0.5 :timeline/offset 0.5)] :t))
        "cut")
    (is (= {} (takes/comp-regions [a1 (a1c :timeline/start 1.5)] :t)) "moved")
    (is (= {:k1 [[1.0 2.0]]} (takes/comp-regions [a1 (a1c :timeline/duration 2.0)] :t)) "extended")
    (is (= {:k1 [[1.0 2.0]]} (takes/comp-regions [a1 (a1c :timeline/start 0.5 :timeline/duration 1.5 :timeline/offset -0.5)] :t))
        "dragged earlier: its origin is still 1")
    (is (= {} (takes/comp-regions [(a1c)] :t)) "a1 deleted")
    (is (= {} (takes/comp-regions [(assoc a1 :take-id :k2) (a1c)] :t)) "a1 no longer on k1")
    (is (= {} (takes/comp-regions [a1 (a1c)] :u)) "another track")
    (is (= {:k1 [[1.0 2.0]]} (takes/comp-regions [a1 (a1c :timeline/offset 1e-12)] :t)) "within 1e-9")))

(deftest used-take-ids-test
  (is (= #{:k1} (takes/used-take-ids [a1 (a1c) (item :x nil 0.0 1.0)] :t)))
  (is (= #{} (takes/used-take-ids [a1 (a1c)] :u)))
  (is (= #{} (takes/used-take-ids [(assoc (a1c) :take-id :k2)] :t)) "a lane item's source isn't a use"))

(def ^:private which-takes
  [{:id :k1 :spans [[0.0 8.0]]} {:id :k2 :spans [[0.0 8.0]]}
   {:id :k3 :spans [[16.0 24.0]]} {:id :k4 :spans [[0.0 8.0]]}])

(deftest swap-take-id-examples-test
  (testing "the next and previous take with a span in range [2 4)"
    (let [swap (fn [range-take items dir]
                 (takes/swap-take-id which-takes items :t {:take-id range-take :start 2.0 :end 4.0} dir))]
      (is (= :k2 (swap :k1 [] :next)))
      (is (= :k4 (swap :k2 [] :next)) "no span of k3 meets [2 4)")
      (is (nil? (swap :k4 [] :next)) "no wrap")
      (is (nil? (swap :k1 [] :prev)))
      (is (= :k2 (swap :k4 [] :prev)))
      (is (nil? (swap :k9 [] :next)) "a take that's gone")
      (testing "from the main lane"
        (let [b (item :b :k2 2.0 1.5)
              bc (item :bc nil 2.0 1.5 :take/source {:take-id :k2 :item-id :b})
              a (item :a :k1 3.5 0.5)
              ac (item :ac nil 3.5 0.5 :take/source {:take-id :k1 :item-id :a})]
          (is (= :k4 (swap nil [b bc a ac] :next)) "most of it from k2")
          (is (= :k1 (swap nil [b bc a ac] :prev))))
        (let [b (item :b :k2 2.0 1.0)
              bc (item :bc nil 2.0 1.0 :take/source {:take-id :k2 :item-id :b})
              a (item :a :k4 3.0 1.0)
              ac (item :ac nil 3.0 1.0 :take/source {:take-id :k4 :item-id :a})]
          (is (= :k4 (swap nil [b bc a ac] :next)) "a tie: the upper, k2"))
        (is (= :k1 (swap nil [] :next)) "no sources: the first")
        (is (= :k4 (swap nil [] :prev)) "no sources: the last")))))

(deftest reusable-take-examples-test
  (let [k1 {:id :k1 :name "Take 1" :spans [[0.0 8.0]] :recorded {:pass 1}}
        k2 {:id :k2 :name "Take 2" :spans [[16.0 24.0]] :recorded {:pass 2}}
        kept {:id :kept :name "Kept 1" :spans [[0.0 8.0]]}
        empty-lane {:id :e :name "Take 3" :spans []}]
    (is (= k1 (takes/reusable-take [k1] [] :t 16.0)))
    (is (nil? (takes/reusable-take [k1] [] :t 4.0)))
    (is (= k1 (takes/reusable-take [k1 k2] [] :t 12.0)))
    (is (= empty-lane (takes/reusable-take [empty-lane k1] [] :t 4.0)) "an empty lane at the top, at any start")
    (is (= empty-lane (takes/reusable-take [empty-lane k1] [] :t 0.0)))
    (is (= k1 (takes/reusable-take [kept k1] [] :t 16.0)) "a Kept take is never picked")
    (is (nil? (takes/reusable-take [kept] [] :t 16.0)))
    (is (nil? (takes/reusable-take [(assoc k1 :spans [])] [(item :x :k1 17.0 1.0)] :t 16.0))
        "an item ending after the start")
    (is (nil? (takes/reusable-take [empty-lane] [(item :x :e 1.0 1.0)] :t 16.0))
        "a lane with an item isn't empty, and has no :recorded")))

(deftest next-take-name-test
  (let [named #(mapv (fn [n] {:name n}) %)]
    (is (= "Take 3" (takes/next-take-name (named ["Take 1" "Take 2"]) "Take")))
    (is (= "Take 2" (takes/next-take-name (named ["Take 1" "Chorus"]) "Take")))
    (is (= "Take 4" (takes/next-take-name (named ["Take 1" "Take 3"]) "Take")) "after deleting Take 2 of three")
    (is (= "Kept 2" (takes/next-take-name (named ["Kept 1" "Take 1"]) "Kept")))
    (is (= "Take 1" (takes/next-take-name [] "Take")))
    (is (= "Take 1" (takes/next-take-name [{:id :k}] "Take")) "an unnamed take")))
