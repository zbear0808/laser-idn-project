(ns laser-show.state.grid-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers.grid :as grid]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid-layout]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]))

(def ^:private circle {:items [{:type :preset :preset-id :circle}]})

(def ^:private wave {:items [{:type :preset :preset-id :wave}]})

(def ^:private pad {:source :midi :channel 0 :note 36})

(defn- show []
  (-> (domains/build-initial-state)
      (tg/with-cues {[0 0] circle [1 0] wave})
      (assoc-in [:config :input :trigger-map] {pad {:type :trigger-cue :target (tg/ck 0 0)}
                                               (assoc pad :note 37) {:type :trigger-cue :target (tg/ck 1 0)}})
      (assoc-in [:config :vibes :library :v1] {:id :v1 :hit {:cells [(tg/ck 0 0) (tg/ck 1 0)]}})))

(defn- placed-once?
  [state]
  (let [layout (grid-layout/layout state :cues)
        chains (get-in state [:chains :cue-chains])]
    (and (every? #(contains? chains %) (vals layout))
         (= (count (vals layout)) (count (set (vals layout))))
         (every? (set (vals layout)) (keys (into {} (filter (comp seq :items val)) chains))))))

(defn- move [state [fc fr] [tc tr]]
  (:state (grid/handle {:event/type :grid/move-cell :from-col fc :from-row fr :to-col tc :to-row tr :state state})))

(deftest keys-test
  (let [id (random-uuid)]
    (is (= [:cue id] (grid-layout/cue-key id)))
    (is (grid-layout/cue-key? [:cue id]))
    (is (not (grid-layout/cue-key? [:fx id])))
    (is (not (grid-layout/cue-key? [0 0])))
    (is (= id (grid-layout/key-id [:cue id])))
    (is (nil? (grid-layout/key-id [0 0])))
    (is (= [:chains :cue-chains id :items] (grid-layout/path [:cue id] :items)))
    (is (nil? (grid-layout/path [0 0])))))

(deftest one-at-a-time-columns-test
  (let [s (-> (show)
              (tg/with-cue [0 1] circle)
              (assoc-in [:grid :one-at-a-time] #{0})
              (assoc-in [:playback :active-cues] {(tg/ck 0 0) {:run :r1} (tg/ck 0 1) {:run :r2} (tg/ck 1 0) {:run :r3}
                                                  [:show #uuid "00000000-0000-0000-0000-00000000005e"] {:run :r4}
                                                  (tg/fk 0 3) {:run :r5}}))]
    (testing "one-at-a-time? reads the column set"
      (is (grid-layout/one-at-a-time? s 0))
      (is (not (grid-layout/one-at-a-time? s 1)))
      (is (not (grid-layout/one-at-a-time? s nil))))
    (testing "column-cues: the cue keys active in a column, lit or held; no show, no effect cell"
      (is (= #{(tg/ck 0 0) (tg/ck 0 1)} (set (grid-layout/column-cues s 0))))
      (is (= [(tg/ck 1 0)] (grid-layout/column-cues s 1)))
      (is (= [] (grid-layout/column-cues s 5)))
      (is (= [] (grid-layout/column-cues s nil))))))

(deftest slots-test
  (is (grid-layout/slot? [0 0]))
  (is (grid-layout/slot? [7 25]) "8 columns, rows A to Z")
  (doseq [bad [[-1 0] [0.5 0] [8 0] [0 26] [0] "A1" nil [0 0 0]]]
    (is (not (grid-layout/slot? bad)) (pr-str bad))))

(deftest a-move-edits-only-the-layout-test
  (let [s0 (show)
        s1 (move s0 [0 0] [3 1])]
    (is (= {[3 1] (tg/cid 0 0) [1 0] (tg/cid 1 0)} (grid-layout/layout s1 :cues)))
    (is (identical? (get-in s0 [:config :input :trigger-map]) (get-in s1 [:config :input :trigger-map])))
    (is (identical? (get-in s0 [:config :vibes]) (get-in s1 [:config :vibes])))
    (is (identical? (get-in s0 [:chains :cue-chains]) (get-in s1 [:chains :cue-chains])))
    (is (= [3 1] (grid-layout/slot-of s1 (tg/ck 0 0))))
    (is (= "B4" (grid-layout/label s1 (tg/ck 0 0))))
    (is (placed-once? s1))))

(deftest a-move-onto-a-filled-slot-deletes-the-cue-there-test
  (let [s1 (move (show) [0 0] [1 0])]
    (is (= {[1 0] (tg/cid 0 0)} (grid-layout/layout s1 :cues)))
    (is (nil? (get-in s1 [:chains :cue-chains (tg/cid 1 0)])) "the cue that was there is gone")
    (is (= {pad {:type :trigger-cue :target (tg/ck 0 0)}} (get-in s1 [:config :input :trigger-map]))
        "the binding to it goes; the other's follows its cue")
    (is (= [(tg/ck 0 0)] (get-in s1 [:config :vibes :library :v1 :hit :cells])))
    (is (placed-once? s1))))

(deftest a-playing-cue-moves-without-a-rewrite-test
  (let [run (random-uuid)
        s0 (assoc-in (show) [:playback :active-cues] {(tg/ck 0 0) {:run run}})
        s1 (move s0 [0 0] [3 1])]
    (is (identical? (:playback s0) (:playback s1)))))

(deftest an-empty-move-or-a-move-in-place-changes-nothing-test
  (let [s0 (show)]
    (is (identical? s0 (move s0 [5 3] [6 3])))
    (is (identical? s0 (move s0 [0 0] [0 0])))))

(deftest delete-lets-go-of-every-name-test
  (let [s0 (assoc-in (show) [:playback :active-cues] {(tg/ck 0 0) {:run (random-uuid)}})
        s1 (grid-layout/delete s0 :cues [0 0])]
    (is (= {[1 0] (tg/cid 1 0)} (grid-layout/layout s1 :cues)))
    (is (= #{(tg/cid 1 0)} (set (keys (get-in s1 [:chains :cue-chains])))))
    (is (= [(tg/ck 1 0)] (get-in s1 [:config :vibes :library :v1 :hit :cells])))
    (is (= [(assoc pad :note 37)] (keys (get-in s1 [:config :input :trigger-map]))))
    (is (= {} (get-in s1 [:playback :active-cues])))))

(deftest put-and-ensure-at-test
  (let [[s k] (grid-layout/ensure-at (domains/build-initial-state) :cues [2 2])]
    (is (grid-layout/cue-key? k))
    (is (= {:items []} (grid-layout/chain s k)))
    (is (= [2 2] (grid-layout/slot-of s k)))
    (is (= [s k] (grid-layout/ensure-at s :cues [2 2])) "a slot with a cue keeps it")
    (let [[s' k'] (grid-layout/put s :cues [2 2] circle)]
      (is (= k k') "put keeps the id of the cue there")
      (is (= circle (grid-layout/chain s' k))))))

(deftest an-empty-cue-an-editor-made-is-no-edit-test
  (let [s0 (history/mark-clean (show))
        [s1 k] (grid-layout/ensure-at s0 :cues [2 2])]
    (is (some? (grid-layout/chain s1 k)))
    (is (false? (history/derive-dirty s0 s1)) "not unsaved")
    (is (not (history/undoable-changed? (history/extract-document-state s0) (history/extract-document-state s1))))
    (testing "a restore keeps it while its slot is free"
      (let [restored (history/restore-document s1 (history/extract-document-state s0))]
        (is (= k (grid-layout/key-at restored :cues [2 2])))))
    (testing "one a binding names is kept"
      (let [bound (assoc-in s1 [:config :input :trigger-map {:source :keyboard :id :q}] {:type :trigger-cue :target k})]
        (is (= (grid-layout/layout bound :cues) (grid-layout/layout (grid-layout/prune-empty bound) :cues)))))
    (testing "a named or set cue is kept"
      (is (= k (grid-layout/key-at (grid-layout/prune-empty (assoc-in s1 (grid-layout/path k :name) "Intro")) :cues [2 2])))
      (is (= k (grid-layout/key-at (grid-layout/prune-empty (assoc-in s1 (grid-layout/path k :trigger-mode) :retrigger)) :cues [2 2]))))))

(deftest reading-order-and-size-test
  (let [s (tg/with-cues (domains/build-initial-state) {[3 0] circle [0 1] wave [1 0] circle})]
    (is (= [(tg/ck 1 0) (tg/ck 3 0) (tg/ck 0 1)] (grid-layout/reading-order s :cues)))
    (is (= [8 4] (ex/grid-size s)) "the grid grows from its layout, at least 4 rows")
    (is (= [8 7] (ex/grid-size (tg/with-cue s [0 5] wave))) "one empty row under the last cue")))
