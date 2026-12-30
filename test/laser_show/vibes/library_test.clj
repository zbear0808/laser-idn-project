(ns laser-show.vibes.library-test
  "The vibes library: who plays what, the audience rule, the lint.
   audience-rule-matches-what-the-routing-reaches-test is seeded:
   ZONES_FUZZ_SEED=<n> runs one seed, ZONES_FUZZ_SEEDS=<n> seeds 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.rig :as rig]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.test-support.walk :as walk]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.groups :as groups]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]))

(def ^:private shape {:items [{:type :preset :preset-id :circle}]})

(deftest playable-cells-skips-empty-test
  (let [state (-> (vibe-starter/state)
                  (tg/with-cue [1 0] {:items []})
                  (update-in [:chains :cue-chains] dissoc (tg/cid 2 0)))
        vibe (library/vibe state :vibe-1)]
    (is (= [(tg/ck 0 0)] (library/playable-cells state vibe [(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0)]))
        "no items and no cue are left out")
    (is (= [(tg/ck 0 0) (tg/ck 4 0)] (library/playable-cells state vibe [(tg/ck 0 0) (tg/ck 4 0) (tg/ck 0 0)])) "in order, each once")
    (is (= [] (library/playable-cells state vibe nil)))))

(deftest current-vibe-falls-back-to-first-test
  (let [state (vibe-starter/state)]
    (is (= :vibe-1 (library/current-id state)) "nothing current yet: the first of :order")
    (is (= :vibe-2 (library/current-id (assoc-in state [:vibe-runtime :current] :vibe-2))))
    (is (= :vibe-1 (library/current-id (assoc-in state [:vibe-runtime :current] :gone)))
        "a vibe that was undone or deleted: the first")
    (is (= "Shapes" (:name (library/current-vibe (assoc-in state [:vibe-runtime :current] :gone)))))
    (is (nil? (library/current-id (assoc-in state [:config :vibes] library/empty-library))))
    (testing "next wraps"
      (is (= :vibe-2 (library/next-id state :vibe-1)))
      (is (= :vibe-1 (library/next-id state :vibe-2)))
      (is (= :vibe-1 (library/next-id state :gone))))
    (testing "settings missing from a file get their defaults"
      (is (= 150 (:quick-tap-ms (library/settings (assoc-in state [:config :vibes :settings] {:lock-hold-ms 500})))))
      (is (= 500 (:lock-hold-ms (library/settings (assoc-in state [:config :vibes :settings] {:lock-hold-ms 500}))))))))

(defn- with-projector [state id projector]
  (assoc-in state [:projectors id] (merge {:name (name id) :host "10.0.0.3" :tags #{}}
                                          projector)))

(deftest audience-cell-test
  (let [state (tg/with-cue (vibe-starter/state) [0 1] shape)
        cell? #(library/audience-cell? %1 (tg/ck 0 1))]
    (testing "destination :all, no item rerouted, no projector tagged"
      (is (false? (cell? (with-projector state :p3 {:zone-groups [:front] :exclude-from-all? true})))))
    (testing "destination :crowd"
      (is (true? (cell? (tg/assoc-cue-in state [0 1] [:target] :crowd)))))
    (testing "an item's target names a group a crowd-scanning projector is in"
      (let [rerouted (tg/assoc-cue-in state [0 1] [:items 0 :target] :front)]
        (is (true? (cell? (with-projector rerouted :p3 {:zone-groups [:front] :tags #{:crowd-scanning}
                                                        :exclude-from-all? true}))))
        (is (false? (cell? (with-projector rerouted :p3 {:zone-groups [:front] :exclude-from-all? true}))) "untagged")))
    (testing "a Reroute to a group only a crowd projector's membership names: the stage moves it, so it counts"
      (let [rerouted (tg/assoc-cue-in state [0 1] [:reroutes] [{:id :rr :effect-id :reroute :enabled? true :params {:table {:all :front}}}])]
        (is (true? (cell? (with-projector rerouted :p3 {:zone-groups [:front] :tags #{:crowd-scanning} :exclude-from-all? true}))))))
    (testing "destination :all, and the crowd-scanning projector is in :all: it does reach the crowd"
      (is (true? (cell? (with-projector state :p3 {:tags #{:crowd-scanning}})))))
    (testing "a cue with no target routes to :all, so it reaches it too"
      (let [unset (tg/assoc-cue-in state [0 1] [:target] nil)]
        (is (true? (cell? (with-projector unset :p3 {:tags #{:crowd-scanning}}))))
        (is (false? (cell? unset)) "no crowd-scanning projector")
        (is (true? (cell? (-> (update-in state [:chains :cue-chains (tg/cid 0 1)] dissoc :target)
                              (with-projector :p3 {:tags #{:crowd-scanning}}))))
            "no target at all")))
    (testing "an item's, a track's or a folder's own target, inside groups and folders: where its content goes"
      (let [on-track (fn [tracks] (-> state
                                      (tg/assoc-cue-in [0 1] [:tracks] tracks)
                                      (tg/assoc-cue-in [0 1] [:items 0 :track-id] :t)))]
        (is (true? (cell? (tg/assoc-cue-in state [0 1] [:items] [{:type :group :items [{:type :preset :target :crowd}]}]))))
        (is (true? (cell? (on-track [{:type :group :items [{:type :track :id :t :target :crowd}]}]))))
        (is (true? (cell? (on-track [{:type :group :id :f :target [:crowd :graphics] :items [{:type :track :id :t}]}])))
            "a union's every ref")
        (is (false? (cell? (tg/assoc-cue-in state [0 1] [:tracks] [{:type :group :items [{:type :track :id :t :target :crowd}]}])))
            "a track with no clip on it sends nothing there")
        (is (false? (cell? (-> state
                               (tg/assoc-cue-in [0 1] [:target] :crowd)
                               (tg/assoc-cue-in [0 1] [:items 0 :target] :graphics))))
            "the cue's own target, which every item overrides, sends nothing there")))
    (testing "a virtual projector tagged, or whose projector is"
      (is (true? (cell? (assoc-in state [:virtual-projectors :v1]
                                  {:parent-projector-id :p9 :tags #{:crowd-scanning}}))))
      (is (true? (cell? (-> (with-projector state :p9 {:zone-groups [:left] :tags #{:crowd-scanning}})
                            (assoc-in [:virtual-projectors :v1] {:parent-projector-id :p9}))))))
    (is (= #{:crowd :front :auto.laser/p3}
           (library/audience-groups (with-projector state :p3 {:zone-groups [:front] :tags [:crowd-scanning]
                                                               :exclude-from-all? true})))
        "its groups and its own; not All, nor the automatic groups, which it is out of")))

(deftest crowd-laser-in-all-makes-all-audience-test
  (let [state (-> (vibe-starter/state)
                  (with-projector :aud {:host "10.0.0.1" :zone-groups [] :tags #{:crowd-scanning}})
                  (tg/with-cue [0 1] shape))]
    (is (contains? (library/audience-groups state) :all) "with nothing ticked, it plays All")
    (is (true? (library/audience-cell? state (tg/ck 0 1))) "so every cue on All is an audience cue")))

(deftest excluded-crowd-laser-leaves-all-alone-test
  (let [state (-> (vibe-starter/state)
                  (with-projector :aud {:host "10.0.0.1" :zone-groups [:crowd] :tags #{:crowd-scanning}
                                        :exclude-from-all? true})
                  (with-projector :main {:host "10.0.0.2" :zone-groups []})
                  (tg/with-cue [0 1] shape))]
    (is (= #{:crowd :auto.laser/aud} (library/audience-groups state)))
    (is (false? (library/audience-cell? state (tg/ck 0 1))) "a cue on All isn't an audience cue")
    (is (true? (library/audience-cell? (tg/assoc-cue-in state [0 1] [:target] :auto.laser/aud)
                                       (tg/ck 0 1)))
        "one aimed at the scanner itself is")))

(deftest crowd-laser-at-the-left-end-makes-left-audience-test
  (let [state (-> (vibe-starter/state)
                  (with-projector :aud {:host "10.0.0.1" :zone-groups [] :tags #{:crowd-scanning}})
                  (with-projector :main {:host "10.0.0.2" :zone-groups []}))]
    (is (contains? (library/audience-groups state) :auto/left))
    (is (not (contains? (library/audience-groups state) :auto/right)))
    (testing "moved to the right end, Right reaches the audience instead"
      (let [moved (assoc-in state [:rig :order] [:main :aud])]
        (is (contains? (library/audience-groups moved) :auto/right))
        (is (not (contains? (library/audience-groups moved) :auto/left)))))))

(deftest audience-cells-never-play-unless-allowed-test
  (let [state (-> (vibe-starter/state)
                  (tg/assoc-cue-in [1 0] [:target] :crowd)
                  (tg/assoc-cue-in [3 0] [:target] :crowd)
                  (assoc-in [:config :vibes :settings :hit-taps-tempo?] false))
        hits (fn [state]
               (loop [s state t 1000 acc #{}]
                 (if (> t 41000)
                   acc
                   (let [s (:state (engine/press s {:role :hit :time t}))
                         acc (conj acc (get-in s [:vibe-runtime :voices :hit :cell]))]
                     (recur (:state (engine/release s {:role :hit :time (+ t 50)})) (+ t 500) acc)))))]
    (is (= [(tg/ck 0 0) (tg/ck 2 0)] (library/playable-cells state (library/vibe state :vibe-1) [(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0) (tg/ck 3 0)])))
    (is (= #{(tg/ck 0 0) (tg/ck 2 0)} (hits state)) "81 presses never pick the two crowd cues")
    (is (= #{(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0) (tg/ck 3 0)} (hits (assoc-in state [:config :vibes :library :vibe-1 :allow-audience?] true)))
        "unless the vibe allows them")))

(defn- sweep-rig
  []
  (-> (reduce (fn [s [id n]] (with-projector s id {:host (str "10.0.0." n) :zone-groups []}))
              (vibe-starter/state)
              [[:p1 1] [:p2 2] [:p3 3] [:p4 4]])
      (with-projector :p5 {:host "10.0.0.5" :zone-groups [:crowd] :tags #{:crowd-scanning} :exclude-from-all? true})))

(defn- on
  ([state t] (on state (tg/ck 0 1) t))
  ([state cell t] (tg/with-cue state cell {:items [{:type :preset :preset-id :circle :target t}]})))

(deftest a-crowd-ref-reaches-the-crowd-test
  (let [s (sweep-rig)
        cell? #(library/audience-cell? % (tg/ck 0 1))]
    (is (false? (cell? (on s :auto/left))) "Left: p5 is out of All, so out of Left")
    (is (true? (cell? (on s :crowd))) "the scanner's group")
    (is (true? (cell? (on s :auto.laser/p5))) "the scanner's own")
    (is (true? (cell? (on (assoc-in s [:projectors :p5 :exclude-from-all?] false) :all))) "p5 in All: All reaches it")
    (testing "its column's default and the show's count"
      (let [inherits (tg/with-cue s [0 1] {:items [{:type :preset :preset-id :circle}]})]
        (is (true? (cell? (assoc-in inherits [:grid :column-targets 0] :crowd))))
        (is (true? (cell? (assoc-in inherits [:config :default-target] :crowd))))
        (is (false? (cell? (assoc-in inherits [:grid :column-targets 1] :crowd))) "another column's doesn't")))
    (testing "a vibe leaves it out of its pool unless it allows the audience"
      (let [state (on s :crowd)
            vibe (library/vibe state :vibe-1)]
        (is (= [] (library/playable-cells state vibe [(tg/ck 0 1)])))
        (is (= [(tg/ck 0 1)] (library/playable-cells state (assoc vibe :allow-audience? true) [(tg/ck 0 1)])))))))

(defn- reroute-cell
  [table & {:as more}]
  {:active? false :items [(merge {:id :rr :effect-id :reroute :enabled? true :params {:table table}} more)]})

(deftest audience-fx-test
  (let [s (sweep-rig)
        fx? (fn [state cell] (library/audience-fx? (tg/with-fx state [2 1] cell) (tg/fk 2 1)
                                                   (library/audience-groups state)))]
    (is (false? (fx? s (reroute-cell {:auto/left :all}))) "All; p5 is out of All")
    (is (true? (fx? (assoc-in s [:projectors :p5 :exclude-from-all?] false) (reroute-cell {:auto/left :all})))
        "p5 in All: All reaches it")
    (is (true? (fx? s (reroute-cell {:auto/left :auto.laser/p5}))) "the scanner's own group")
    (is (true? (fx? s (reroute-cell {:auto/left :crowd}))) "Crowd is a to")
    (is (false? (fx? s (reroute-cell {:crowd :auto/left :auto/right :auto/left})))
        "a from doesn't count, and neither Left nor Right reaches p5")
    (is (false? (fx? s (reroute-cell {:auto/left :crowd} :enabled? false)))
        "a disabled Reroute moves nothing")
    (is (false? (fx? s {:active? true :items [{:effect-id :scale :params {}}]})) "a point effect")
    (is (false? (library/audience-fx? s (tg/fk 7 2) (library/audience-groups s))) "no cell")
    (testing "a vibe never switches one on unless it allows the audience"
      (let [state (-> s
                      (tg/with-fx [2 1] (reroute-cell {:auto/left :crowd}))
                      (tg/with-fx [1 1] {:active? false :items [{:effect-id :scale :params {}}]}))
            vibe (library/vibe state :vibe-1)]
        (is (= [(tg/fk 1 1)] (library/playable-fx state vibe [(tg/fk 1 1) (tg/fk 2 1) (tg/fk 1 1)])) "in order, each once")
        (is (= [(tg/fk 1 1) (tg/fk 2 1)] (library/playable-fx state (assoc vibe :allow-audience? true) [(tg/fk 1 1) (tg/fk 2 1)])))))))

(deftest cue-steps-reach-is-audience-test
  (let [s (sweep-rig)
        cue (fn [rows steps & {:as more}] (merge {:items [{:type :preset :preset-id :circle}]
                                                   :target-steps {:rows rows :steps steps :rate 2.0}}
                                                  more))
        cell? (fn [c] (library/audience-cell? (tg/with-cue s [0 1] c) (tg/ck 0 1)))]
    (is (true? (cell? (cue [:auto/left :crowd] [[:auto/left] [] [] [:crowd]])))
        "one step onto Crowd: an audience cue on every step")
    (is (false? (cell? (cue [:auto/left :auto/right] [[:auto/left] [:auto/right]]))) "Left and Right reach no crowd")
    (is (false? (cell? (cue [:auto/left :crowd] [[:auto/left] []]))) "a row no step lights reaches nothing")
    (is (true? (cell? (cue [:auto/left :crowd] [[:auto/left] [:crowd]] :items [{:type :preset :preset-id :circle :target :auto/left}])))
        "an item with its own target doesn't step, but the cue still counts its steps' reach")
    (is (true? (cell? (cue [:auto/left] [[:auto/left]] :target :crowd)))
        "a stale :target beside steps still counts toward the audience")
    (testing "a vibe leaves the cue out of its pool unless it allows the audience"
      (let [state (tg/with-cue s [0 1] (cue [:auto/left :crowd] [[:auto/left] [:crowd]]))
            vibe (library/vibe state :vibe-1)]
        (is (= [] (library/playable-cells state vibe [(tg/ck 0 1)])))
        (is (= [(tg/ck 0 1)] (library/playable-cells state (assoc vibe :allow-audience? true) [(tg/ck 0 1)])))))))

(defn- reroute-fx
  [table & {:as more}]
  (merge {:id :rr :effect-id :reroute :enabled? true :params {:table table}} more))

(deftest reroute-to-the-crowd-is-audience-test
  (let [s (vibe-starter/learned-all (sweep-rig))
        left-cue (fn [& fxs] {:items [{:type :preset :preset-id :circle :target :auto/left}] :reroutes (vec fxs)})
        cell? (fn [cue] (library/audience-cell? (tg/with-cue s [0 1] cue) (tg/ck 0 1)))
        fx? (fn [items] (library/audience-fx? (tg/with-fx s [2 1] {:active? false :items items}) (tg/fk 2 1)
                                              (library/audience-groups s)))]
    (testing "on a cue"
      (is (true? (cell? (left-cue (reroute-fx {:auto/left :crowd})))) "Left rerouted to Crowd")
      (is (true? (cell? (left-cue (reroute-fx {:auto/right :auto.laser/p5})))) "every to counts, even one whose from the cue doesn't draw")
      (is (false? (cell? (left-cue (reroute-fx {:auto/left :auto/right})))) "Right has no crowd laser")
      (is (false? (cell? (left-cue (reroute-fx {:auto/left :crowd} :enabled? false)))) "one that is off moves nothing")
      (is (false? (cell? (left-cue (reroute-fx {:crowd :auto/left})))) "a from is where a picture comes from")
      (is (false? (cell? (left-cue (reroute-fx {:auto/left :group/gone})))) "a ref the rig doesn't know sends nothing")
      (is (true? (cell? (left-cue (reroute-fx {:auto/left :auto/right}) (reroute-fx {:auto/right :crowd}))))
          "a second Reroute on it counts too"))
    (testing "an effect id nobody registered reaches nothing, on a cue or in a cell"
      (let [unknown (reroute-fx {:auto/left :crowd} :effect-id :not-registered)]
        (is (false? (cell? (left-cue unknown))))
        (is (false? (fx? [unknown])))))
    (testing "in an effects cell"
      (is (true? (fx? [(reroute-fx {:auto/left :crowd})])))
      (is (true? (fx? [{:type :group :enabled? true :items [(reroute-fx {:auto/odd :auto.laser/p5})]}])) "inside a group")
      (is (false? (fx? [(reroute-fx {:auto/left :crowd} :enabled? false)])))
      (is (false? (fx? [(reroute-fx {:auto/left :auto/right})]))))
    (testing "the lint names it"
      (let [state (-> s
                      (tg/with-fx [2 1] {:active? false :items [(reroute-fx {:auto/left :crowd})]})
                      (update-in [:config :vibes :library :vibe-1] #(update % :fx (fnil conj []) (tg/fk 2 1))))]
        (is (contains? (set (mapv (juxt :level :text) (library/lint state)))
                       [:warn "Shapes: B3 (Reroute) can send pictures to the crowd (Crowd Scanning), so this vibe never switches it on. Allow audience cues, or take Crowd Scanning out of its table"]))
        (is (not-any? #(re-find #"\(Reroute\) needs" (:text %)) (library/lint state)) "a Reroute needs no places")))
    (testing "a cue the lint can't play says the Reroute"
      (let [state (-> s
                      (tg/with-cue [0 1] (left-cue (reroute-fx {:auto/left :crowd})))
                      (update-in [:config :vibes :library :vibe-1 :hit :cells] (fnil conj []) (tg/ck 0 1)))]
        (is (some #(re-find #"B1 reaches the audience through its Reroute \(Crowd Scanning\)" (:text %)) (library/lint state)))))))

(defn- vibes [state] (get-in state [:config :vibes]))

(deftest add-vibe-makes-a-unique-id-test
  (let [v0 (vibes (vibe-starter/state))
        v1 (library/add-vibe v0)]
    (is (= [:vibe-1 :vibe-2 :vibe-3] (:order v1)) "last in the order")
    (is (= 4 (:next-id v1)))
    (is (= (library/new-vibe :vibe-3 3 "Vibe 3") (get-in v1 [:library :vibe-3])))
    (is (= {:name "Vibe 3" :color "#E67E22" :allow-audience? false}
           (select-keys (get-in v1 [:library :vibe-3]) [:name :color :energy :allow-audience?]))
        "the palette's third colour, as the starter vibes have the first two; no energy")
    (is (= (dissoc v0 :order :next-id :library) (dissoc v1 :order :next-id :library)) "the settings stay")
    (testing "an id a hand-edited file already uses is skipped"
      (let [v (-> v0 (assoc-in [:library :vibe-3] {:id :vibe-3}) (update :order conj :vibe-3))]
        (is (= :vibe-4 (peek (:order (library/add-vibe v)))))))
    (testing "a library without :next-id starts at 1"
      (is (= [:vibe-1] (:order (library/add-vibe (dissoc library/empty-library :next-id))))))))

(deftest ids-come-from-next-id-test
  (let [v (-> (vibes (vibe-starter/state)) library/add-vibe (library/remove-vibe :vibe-3) library/add-vibe)]
    (is (= [:vibe-1 :vibe-2 :vibe-4] (:order v)) "deleting the newest vibe and adding one: a new id")
    (is (nil? (get-in v [:library :vibe-3])))
    (is (= 5 (:next-id v)))))

(deftest remove-vibe-drops-it-from-order-test
  (let [v0 (vibes (vibe-starter/state))
        v1 (library/remove-vibe v0 :vibe-1)]
    (is (= [:vibe-2] (:order v1)))
    (is (= #{:vibe-2} (set (keys (:library v1)))))
    (is (= 3 (:next-id v1)) ":next-id stays")
    (is (= v0 (library/remove-vibe v0 :gone)))
    (is (= [:vibe-1] (:order (library/remove-vibe (update v0 :library dissoc :vibe-2) :vibe-2)))
        "an id in :order whose vibe is gone goes too")))

(deftest duplicate-vibe-test
  (let [v0 (library/add-vibe (vibes (vibe-starter/state)))
        v1 (library/duplicate-vibe v0 :vibe-1)]
    (is (= [:vibe-1 :vibe-4 :vibe-2 :vibe-3] (:order v1)) "right after the original")
    (is (= (assoc (get-in v0 [:library :vibe-1]) :id :vibe-4 :name "Shapes copy") (get-in v1 [:library :vibe-4])))
    (is (= v0 (library/duplicate-vibe v0 :gone)))))

(deftest reorder-test
  (let [v0 (library/add-vibe (vibes (vibe-starter/state)))
        order #(:order (library/move-vibe v0 %1 %2))]
    (is (= [:vibe-2 :vibe-1 :vibe-3] (order :vibe-1 1)))
    (is (= [:vibe-3 :vibe-1 :vibe-2] (order :vibe-3 0)))
    (is (= [:vibe-2 :vibe-3 :vibe-1] (order :vibe-1 99)) "clamped")
    (is (= [:vibe-3 :vibe-1 :vibe-2] (order :vibe-3 -1)))
    (is (= (:order v0) (order :gone 0)))
    (is (= (:order v0) (order :vibe-1 nil)))))

(deftest toggle-cell-test
  (let [v0 (library/add-vibe (vibes (vibe-starter/state)))
        in (fn [v slot] (library/slot-cells (get-in v [:library :vibe-3]) slot))
        clicks (fn [slot & cells] (reduce #(library/toggle-cell %1 :vibe-3 slot %2) v0 cells))]
    (doseq [slot [:hit :accent]]
      (testing (str slot ": a click adds at the end, so the pool's order is the clicks'; a click on a cell in it takes it out")
        (is (= [(tg/ck 5 0) (tg/ck 2 0) (tg/ck 7 0)] (in (clicks slot (tg/ck 5 0) (tg/ck 2 0) (tg/ck 7 0)) slot)))
        (is (= [(tg/ck 5 0) (tg/ck 7 0)] (in (clicks slot (tg/ck 5 0) (tg/ck 2 0) (tg/ck 7 0) (tg/ck 2 0)) slot)))))
    (doseq [slot [:flash-cue :bed]]
      (testing (str slot ": one cell, replaced, and cleared by a click on it")
        (is (= [(tg/ck 5 0)] (in (clicks slot (tg/ck 5 0)) slot)))
        (is (= [(tg/ck 2 0)] (in (clicks slot (tg/ck 5 0) (tg/ck 2 0)) slot)))
        (is (= [] (in (clicks slot (tg/ck 5 0) (tg/ck 5 0)) slot)))))
    (is (nil? (get-in (clicks :flash-cue (tg/ck 5 0) (tg/ck 5 0)) [:library :vibe-3 :flash :cue])))
    (is (= {:cue nil :fx [] :solo? true} (get-in (library/toggle-cell v0 :vibe-1 :flash-cue (tg/ck 6 0)) [:library :vibe-1 :flash]))
        "a click on the FLASH cue clears the cue only")
    (doseq [slot [:fx :flash-fx]]
      (testing (str slot ": effect cells, added at the end or taken out")
        (let [v (reduce #(library/toggle-fx %1 :vibe-3 slot %2) v0 [[0 3] [1 3] [0 3] [2 3]])]
          (is (= [[1 3] [2 3]] (in v slot))))))
    (testing "a cell may be in several roles and several vibes"
      (let [v (-> v0 (library/toggle-cell :vibe-1 :accent (tg/ck 0 0)) (library/toggle-cell :vibe-3 :hit (tg/ck 0 0)))]
        (is (library/in-slot? v :vibe-1 :hit (tg/ck 0 0)))
        (is (library/in-slot? v :vibe-1 :accent (tg/ck 0 0)))
        (is (library/in-slot? v :vibe-3 :hit (tg/ck 0 0)))))
    (testing "an unknown vibe, a slot of the other grid, or no cell change nothing"
      (is (= v0 (library/toggle-cell v0 :gone :hit (tg/ck 0 0))))
      (is (= v0 (library/toggle-cell v0 :vibe-3 :fx [0 0])))
      (is (= v0 (library/toggle-fx v0 :vibe-3 :hit [0 3])))
      (is (= v0 (library/toggle-cell v0 :vibe-3 :hit nil))))))

(deftest set-single-replaces-test
  (let [v0 (vibes (vibe-starter/state))]
    (is (= (tg/ck 1 1) (get-in (library/set-single v0 :vibe-1 :flash-cue (tg/ck 1 1)) [:library :vibe-1 :flash :cue])))
    (is (= (tg/ck 1 1) (get-in (library/set-single v0 :vibe-1 :bed (tg/ck 1 1)) [:library :vibe-1 :bed])))
    (is (nil? (get-in (library/set-single v0 :vibe-1 :flash-cue nil) [:library :vibe-1 :flash :cue])) "nil clears it")
    (is (= v0 (library/set-single v0 :vibe-1 :hit (tg/ck 1 1))) "a pool isn't one cell")
    (is (= v0 (library/set-single v0 :gone :bed (tg/ck 1 1))))))

(deftest editing-a-vibe-takes-only-good-values-test
  (let [v0 (vibes (vibe-starter/state))
        vibe-1 #(get-in % [:library :vibe-1])]
    (is (= "Groove" (:name (vibe-1 (library/rename-vibe v0 :vibe-1 "  Groove ")))) "trimmed")
    (is (= v0 (library/rename-vibe v0 :vibe-1 "   ")) "a blank name changes nothing")
    (is (= "#123ABC" (:color (vibe-1 (library/set-color v0 :vibe-1 "#123ABC")))))
    (is (= v0 (library/set-color v0 :vibe-1 "blue")))
    (testing "options"
      (is (= :gate (get-in (vibe-1 (library/set-role-option v0 :vibe-1 :hit :mode :gate)) [:hit :mode])))
      (is (= :sequence (get-in (vibe-1 (library/set-role-option v0 :vibe-1 :accent :select :sequence)) [:accent :select])))
      (is (= 0.5 (get-in (vibe-1 (library/set-role-option v0 :vibe-1 :hit :beats 1/2)) [:hit :beats])))
      (is (false? (get-in (vibe-1 (library/set-role-option v0 :vibe-1 :flash :solo? false)) [:flash :solo?])))
      (is (true? (:allow-audience? (vibe-1 (library/set-role-option v0 :vibe-1 nil :allow-audience? true)))))
      (doseq [[role k v] [[:hit :mode :loud] [:hit :beats 0] [:hit :beats "2"] [:flash :mode :gate]
                          [:flash :solo? nil] [nil :allow-audience? "yes"] [:bed :mode :decay]]]
        (is (= v0 (library/set-role-option v0 :vibe-1 role k v)) (pr-str [role k v]))))
    (is (= v0 (library/rename-vibe v0 :gone "Groove")))))

(deftest set-length-test
  (let [v0 (vibes (vibe-starter/state))
        hit #(get-in % [:library :vibe-1 :hit])]
    (is (= {:mode :decay :beats 2.0} (select-keys (hit (library/set-length v0 :vibe-1 :hit :decay 2.0)) [:mode :beats])))
    (is (= {:mode :decay :beats 0.5} (select-keys (hit (library/set-length v0 :vibe-1 :hit :decay 1/2)) [:mode :beats])))
    (let [gated (library/set-length (library/set-length v0 :vibe-1 :hit :decay 4.0) :vibe-1 :hit :gate nil)]
      (is (= {:mode :gate :beats 4.0} (select-keys (hit gated) [:mode :beats])) ":beats unchanged")
      (is (= {:mode :decay :beats 1.0} (select-keys (hit (library/set-length gated :vibe-1 :hit :decay 1.0)) [:mode :beats]))))
    (is (= :sustain (get-in (library/set-length v0 :vibe-1 :accent :sustain nil) [:library :vibe-1 :accent :mode])))
    (doseq [[role mode beats] [[:hit :decay 0.1] [:hit :decay nil] [:hit :decay 65] [:hit :loud nil]
                               [:flash :gate nil] [nil :gate nil]]]
      (is (= v0 (library/set-length v0 :vibe-1 role mode beats)) (pr-str [role mode beats])))
    (is (= v0 (library/set-length v0 :gone :hit :gate nil)))))

(def ^:private default-show
  (delay (persistent/default-show-state (domains/build-initial-state))))

(defn- grouped
  [state & group-ks]
  (assoc-in state [:config :vibes]
            {:order (vec group-ks) :next-id 9 :settings {}
             :library (into {} (map-indexed (fn [i g] [g (library/new-group-vibe g (inc i) g)])) group-ks)}))

(defn- picks
  [state vibe]
  (let [names (fn [ks] (mapv #(:name (grid/chain state %)) ks))]
    {:hit (names (library/slot-cells vibe :hit)) :accent (names (library/slot-cells vibe :accent))
     :flash [(first (names (library/slot-cells vibe :flash-cue))) (names (library/slot-cells vibe :flash-fx)) (get-in vibe [:flash :solo?])]
     :bed (:bed vibe) :fx (names (:fx vibe))}))

(deftest fill-default-show-test
  (let [s (grouped @default-show :blank :shapes :rings :lines :graphics)]
    (is (= {:blank {:hit ["Box" "Diamond" "Triangle" "Hexagon" "Cone" "Bullseye" "X" "Diagonal"]
                    :accent [] :flash [nil ["Strobe"] false] :bed nil :fx ["Red" "Rock"]}
            :shapes {:hit ["Spinning Triangle" "Turning Square" "Tumbling Triangle" "Little Triangle" "Wobbling Square"
                           "Square and Triangle" "RGB Triangles" "Triangle and Rainbow"]
                     :accent ["Box" "Diamond" "Triangle" "Hexagon"] :flash ["Box" ["Strobe"] true] :bed nil :fx ["Hue Scroll" "Throb"]}
            :rings {:hit ["Ring in Ring" "Twirling Rings" "Circling Ring" "Orange Ring" "Pink Ring" "Pink and Purple" "Three Rings" "Rings in a Ring"]
                    :accent ["Cone" "Bullseye"] :flash ["Bullseye" ["Strobe"] true] :bed nil :fx ["Hue Scroll" "Throb"]}
            :lines {:hit ["Sweeping Line" "Green Sweep" "Half Sweep" "Growing Line" "Bend" "Colour Bars" "Ember Lines" "Flip"]
                    :accent ["X" "Diagonal"] :flash ["X" ["Strobe"] true] :bed nil :fx ["Hue Scroll" "Throb"]}
            :graphics {:hit [] :accent [] :flash [nil ["Strobe"] false] :bed nil :fx []}}
           (into {} (map (fn [g] [g (picks s (library/vibe s g))])) groups/groups)))
    (testing "the pools keep the vibe's own options"
      (is (= {:select :shuffle :mode :gate :beats 1.0}
             (dissoc (:hit (library/vibe (update-in s [:config :vibes] library/set-role-option :rings :hit :mode :gate) :rings)) :cells))))
    (testing "the same state gives the same vibe, and filling twice changes nothing"
      (let [v (library/vibe s :rings)]
        (is (= v (library/vibe s :rings)))
        (is (identical? v (groups/fill s v)))))
    (testing "its effects spoil none of its cues, and hold one colour and one motion at most"
      (doseq [g groups/groups
              :let [v (library/vibe s g)
                    kinds (map #(groups/fx-kinds (grid/chain s %)) (:fx v))]]
        (is (not-any? #{:spoils} (for [k (mapcat #(library/slot-cells v %) [:hit :accent :flash-cue]) kind (mapcat identity kinds)]
                                   (groups/fit kind (groups/cue-traits (grid/chain s k)))))
            (str g))
        (is (>= 1 (count (filter #(some #{:solid :chase :hue} %) kinds))))
        (is (>= 1 (count (filter #(some #{:move :turn :zoom} %) kinds))))))))

(deftest fill-picks-one-cell-for-colour-and-motion-test
  (let [zoom {:effect-id :scale :params {:x-scale {:type :sine :min 0.5 :max 1.0}}}
        strobe (fn [unit period] {:items [{:effect-id :intensity :params {:amount {:type :square :period period :time-unit unit}}}]})
        s (-> (domains/build-initial-state)
              (tg/set-cues {[0 0] shape})
              (tg/set-fxs {[0 0] {:items [{:effect-id :set-color} zoom]}
                           [1 0] {:items [{:effect-id :hue-shift}]}
                           [2 0] {:items [zoom]}
                           [3 0] {:items [{:effect-id :intensity :params {:amount {:type :envelope :source :vibe}}}]}
                           [4 0] (strobe :beats 1.0)
                           [5 0] (strobe :seconds 0.25)})
              (grouped :blank))
        v (library/vibe s :blank)]
    (is (= [(tg/fk 0 0)] (:fx v)) "a cell that does both is both picks")
    (is (= [(tg/fk 5 0)] (get-in v [:flash :fx])) "the shortest period, a second as two beats; never one with no period")
    (is (= [(tg/fk 2 0)] (:fx (library/vibe (tg/assoc-fx-in s [0 0] [:items] []) :blank)))
        "white, so the hue shift does nothing: only the zoom")))

(deftest fill-is-identical-without-group-test
  (let [s (vibe-starter/state)]
    (doseq [id [:vibe-1 :vibe-2]
            :let [saved (get-in s [:config :vibes :library id])]]
      (is (identical? saved (library/vibe s id)))
      (is (= (assoc saved :group :gone) (library/vibe (assoc-in s [:config :vibes :library id :group] :gone) id)) "no such group"))))

(deftest fill-respects-audience-test
  (let [s (-> (grouped @default-show :rings)
              (tg/assoc-cue-in [0 2] [:target] :crowd))
        ring (tg/ck 0 2)
        plays (fn [s] (let [v (library/vibe s :rings)] (set (library/playable-cells s v (library/slot-cells v :hit)))))]
    (is (= 7 (count (plays s))))
    (is (not (contains? (plays s) ring)))
    (is (contains? (plays (update-in s [:config :vibes] library/set-role-option :rings nil :allow-audience? true)) ring))
    (is (some #{"Rings: C1 reaches the audience through Crowd Scanning, so this vibe never plays it. Allow audience cues, or file it in another group"}
              (map :text (library/lint s))))))

(deftest make-from-groups-test
  (let [v0 (vibes (vibe-starter/state))
        v1 (library/make-from-groups v0 @default-show)]
    (is (= [:vibe-1 :vibe-2 :vibe-3 :vibe-4 :vibe-5 :vibe-6] (:order v1)))
    (is (= 7 (:next-id v1)))
    (is (= [["Blank" :blank] ["Shapes" :shapes] ["Rings" :rings] ["Lines" :lines]]
           (map #((juxt :name :group) (get-in v1 [:library %])) (drop 2 (:order v1))))
        "one for each group with cues, so no Graphics")
    (is (= {:id :vibe-5 :name "Rings" :color "#D94A4A" :allow-audience? false :group :rings
            :hit {:select :shuffle :mode :decay :beats 1.0}
            :accent {:select :shuffle :mode :decay :beats 2.0}}
           (get-in v1 [:library :vibe-5]))
        "no picks saved")
    (is (= (:library v0) (select-keys (:library v1) [:vibe-1 :vibe-2])) "no vibe changes")
    (is (= v1 (library/make-from-groups v1 @default-show)) "every group has its vibe already")
    (is (= v0 (library/make-from-groups v0 (domains/build-initial-state))) "an empty grid makes nothing")))

(deftest group-vibe-refuses-slot-edits-test
  (let [s (grouped @default-show :rings)
        v (vibes s)]
    (doseq [[why v'] {"a pool" (library/toggle-cell v :rings :hit (tg/ck 0 0))
                      "the bed" (library/toggle-cell v :rings :bed (tg/ck 0 0))
                      "the flash cue" (library/set-single v :rings :flash-cue (tg/ck 0 0))
                      "effects" (library/toggle-fx v :rings :fx (tg/fk 0 0))
                      "solo" (library/set-role-option v :rings :flash :solo? false)}]
      (is (= v v') why))
    (is (= s (reactions/add-to-vibe s :rings :punch-size)) "a tap reaction")
    (is (= s (faders/add-morph s :rings :size)) "a morph")
    (is (not= v (library/rename-vibe v :rings "Big")) "its name is its own")))

(deftest make-editable-test
  (let [s (grouped @default-show :rings)
        v (library/make-editable (vibes s) s :rings)
        s' (assoc-in s [:config :vibes] v)]
    (is (= (picks s (library/vibe s :rings)) (picks s' (get-in v [:library :rings]))) "today's picks, saved")
    (is (= #{:id :name :color :allow-audience? :hit :accent :flash :bed :fx} (set (keys (get-in v [:library :rings])))))
    (is (not= v (library/toggle-cell v :rings :hit (tg/ck 0 0))) "an ordinary vibe now")
    (is (= v (library/make-editable v s' :rings)) "it is one already")
    (is (= v (library/make-editable v s' :gone)))))

(deftest lint-empty-group-test
  (let [s (grouped @default-show :rings :graphics)]
    (is (= [[:graphics :error "Graphics: no cues are in Graphics"]] (map (juxt :vibe :level :text) (library/lint s))))
    (is (= [] (library/lint (grouped @default-show :blank :shapes :rings :lines))))
    (is (true? (:done? (first (filter #(= :hit (:step %)) (library/checklist (grouped @default-show :rings)))))))))

(defn- lint-texts [state] (mapv (juxt :level :text) (library/lint state)))

(defn- has-row? [state level text]
  (some #{[level text]} (lint-texts state)))

(deftest lint-test
  (let [s0 (vibe-starter/learned-all (vibe-starter/state))
        with-vibe (fn [state id m] (update-in state [:config :vibes :library id] merge m))]
    (is (= [] (library/lint s0)) "the starter show with its five controls: nothing to fix")
    (testing "error: HIT has no playable cell, and no tap reaction"
      (is (has-row? (with-vibe s0 :vibe-1 {:hit {:cells []}}) :error "Shapes: HIT does nothing (no cues, no tap reactions)")))
    (testing "error: a pool cell with no cue"
      (is (has-row? (update-in s0 [:chains :cue-chains] dissoc (tg/cid 2 0)) :error "Shapes: A3 can't be played (empty)")))
    (testing "error: the flash cue can't be played"
      (is (has-row? (update-in s0 [:chains :cue-chains] dissoc (tg/cid 6 0)) :error "Shapes: FLASH cue A7 can't be played (empty)")))
    (testing "error: the BACKGROUND cue can't be played, named as its tab is"
      (is (has-row? (-> (with-vibe s0 :vibe-1 {:bed (tg/ck 0 2)}) (tg/with-cue [0 2] {:items []}) (update-in [:chains :cue-chains] dissoc (tg/cid 0 2)))
                    :error "Shapes: BACKGROUND cue C1 can't be played (empty)")))
    (testing "warn: neither a flash cue nor flash effects"
      (is (has-row? (with-vibe s0 :vibe-1 {:flash {:cue nil :fx [] :solo? true}}) :warn "Shapes: FLASH does nothing in this vibe"))
      (is (not (has-row? (with-vibe s0 :vibe-1 {:flash {:cue nil :fx [(tg/fk 0 3)] :solo? true}})
                         :warn "Shapes: FLASH does nothing in this vibe"))
          "flash effects are something"))
    (testing "error: :order and the library disagree"
      (is (has-row? (update-in s0 [:config :vibes :order] conj :gone) :error "Order and library disagree"))
      (is (has-row? (update-in s0 [:config :vibes :order] pop) :error "Order and library disagree")))
    (testing "warn: a HIT pool of one"
      (is (has-row? (with-vibe s0 :vibe-2 {:hit {:cells [(tg/ck 5 0)]}}) :warn "Lines: one cue in HIT repeats on every press")))
    (testing "warn: an audience cell in a vibe that doesn't allow them, naming the zone group and the projector"
      (let [crowd (tg/assoc-cue-in s0 [1 0] [:target] :crowd)
            text "Shapes: A2 reaches the audience through Crowd Scanning, so this vibe never plays it. Allow audience cues, or take it out"]
        (is (has-row? crowd :warn text))
        (is (not (has-row? (with-vibe crowd :vibe-1 {:allow-audience? true}) :warn text)) "unless it allows them"))
      (is (has-row? (assoc-in s0 [:projectors :p3] {:name "P3" :tags #{:crowd-scanning}})
                    :warn "Lines: A6 reaches the audience through All (P3), so this vibe never plays it. Allow audience cues, or take it out")))
    (testing "warn: the same cell in HIT and ACCENT"
      (is (has-row? (with-vibe s0 :vibe-1 {:accent {:cells [(tg/ck 1 0)]}}) :warn "Shapes: A2 is in both HIT and ACCENT")))
    (testing "warn: two vibes with the same name"
      (is (has-row? (with-vibe s0 :vibe-2 {:name "Shapes"}) :warn "Two vibes are called Shapes")))
    (testing "no row for the controls: the checklist says how many are learned"
      (is (= [] (lint-texts (vibe-starter/state))))
      (is (= [] (lint-texts (update-in s0 [:config :input :trigger-map] dissoc {:source :midi :channel 0 :note 36})))))
    (testing "worst first, and each row says which vibe"
      (let [rows (library/lint (-> (vibe-starter/state)
                                   (with-vibe :vibe-2 {:hit {:cells []}})
                                   (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0)]} :accent {:cells []}})
                                   (reactions/add-to-vibe :vibe-1 :scatter)))]
        (is (= [:error :warn :info] (mapv :level rows)))
        (is (= [:vibe-2 :vibe-1 :vibe-1] (mapv :vibe rows)))))))

(deftest lint-names-the-automatic-group-and-its-scanner-test
  (let [state (-> (vibe-starter/learned-all (vibe-starter/state))
                  (assoc-in [:projectors :aud] {:name "Aud" :host "10.0.0.1" :zone-groups [] :tags #{:crowd-scanning}})
                  (assoc-in [:projectors :main] {:name "Main" :host "10.0.0.2" :zone-groups []})
                  (tg/assoc-cue-in [1 0] [:target] :auto/left))]
    (is (has-row? state :warn "Shapes: A2 reaches the audience through Left (Aud), so this vibe never plays it. Allow audience cues, or take it out")
        "Aud is the left laser, though it lists no group: the derived groups count, named as the pickers name them")
    (is (has-row? (tg/assoc-cue-in state [1 0] [:target] :auto.laser/aud)
                  :warn "Shapes: A2 reaches the audience through Aud, so this vibe never plays it. Allow audience cues, or take it out")
        "a cue aimed at the scanner's own group names it once")
    (is (not-any? #(re-find #"A2 reaches" (:text %)) (library/lint (assoc-in state [:rig :order] [:main :aud])))
        "with Main on the left, Left doesn't reach the audience")))

(defn- react
  [state id & kinds]
  (reduce #(reactions/add-to-vibe %1 id %2) state kinds))

(defn- rows-about [state id]
  (into [] (comp (filter #(= id (:vibe %))) (map (juxt :level :text))) (library/lint state)))

(defn- unbind
  [state & roles]
  (update-in state [:config :input :trigger-map]
             #(into {} (remove (fn [[_ action]] (some (partial library/binds-role? action) roles))) %)))

(deftest lint-effects-only-role-is-info-test
  (let [s0 (vibe-starter/learned-all (vibe-starter/state))
        with-vibe (fn [state id m] (update-in state [:config :vibes :library id] merge m))
        no-hits (with-vibe s0 :vibe-1 {:hit {:cells []}})
        does-nothing [:error "Shapes: HIT does nothing (no cues, no tap reactions)"]]
    (testing "HIT with no cue to play but reactions: it moves effects only, an info row instead of the error"
      (is (= [does-nothing] (rows-about no-hits :vibe-1)))
      (is (= [[:info "Shapes: HIT moves effects only (Punch size)"]] (rows-about (react no-hits :vibe-1 :punch-size) :vibe-1)))
      (is (= [[:info "Shapes: HIT moves effects only (Punch size, Step colour)"]]
             (rows-about (react no-hits :vibe-1 :punch-size :step-colour) :vibe-1)))
      (is (= [[:info "Shapes: HIT moves effects only (Energy size)"]] (rows-about (react no-hits :vibe-1 :energy-size) :vibe-1))
          "one that follows HIT, ACCENT or FLASH")
      (is (= [does-nothing] (rows-about (react no-hits :vibe-2 :punch-size) :vibe-1)) "Lines' reaction isn't Shapes'")
      (is (= [does-nothing] (rows-about (tg/with-fx no-hits [7 3] (assoc (reactions/reaction-cell :punch-size nil) :active? true))
                                        :vibe-1))
          "nor is a cell switched on on the Effects tab: it is in no vibe, and can be switched off"))
    (testing "ACCENT: an info row when only reactions follow it; nothing at all is no row, as before"
      (let [no-accents (with-vibe s0 :vibe-1 {:accent {:cells []}})]
        (is (= [] (rows-about no-accents :vibe-1)))
        (is (= [[:info "Shapes: ACCENT moves effects only (Flip)"]] (rows-about (react no-accents :vibe-1 :flip) :vibe-1)))))
    (testing "FLASH with no cue and no effects does nothing, unless a reaction follows it"
      (let [no-flash (with-vibe s0 :vibe-1 {:flash {:cue nil :fx [] :solo? true}})]
        (is (= [[:warn "Shapes: FLASH does nothing in this vibe"]] (rows-about no-flash :vibe-1)))
        (is (= [[:info "Shapes: FLASH moves effects only (Swell)"]] (rows-about (react no-flash :vibe-1 :swell) :vibe-1)))
        (is (= [[:info "Shapes: FLASH moves effects only (Strobe)"]] (rows-about (react no-flash :vibe-1 :strobe) :vibe-1))
            "the Strobe, in its flash effects")
        (is (= [] (rows-about (with-vibe no-flash :vibe-1 {:flash {:cue nil :fx [(tg/fk 0 3)] :solo? true}}) :vibe-1))
            "flash effects that follow no press: no row, as before")))
    (is (= [] (rows-about (react s0 :vibe-1 :punch-size :flip :swell) :vibe-1)) "roles that play cues: no row")))

(deftest lint-reaction-on-an-unbound-role-test
  (let [s0 (vibe-starter/learned-all (vibe-starter/state))
        warns (fn [state] (into [] (comp (filter #(= :warn (:level %))) (map (juxt :vibe :text))) (library/lint state)))]
    (is (= [[:vibe-1 "Shapes · Scatter listens to ACCENT, which has no key yet"]]
           (warns (-> s0 (unbind :accent) (react :vibe-1 :scatter)))))
    (is (= [] (warns (react s0 :vibe-1 :scatter))) "ACCENT has its key")
    (is (= [[:vibe-2 "Lines · Fade in listens to VIBE, which has no key yet"]]
           (warns (-> s0 (unbind :vibe) (react :vibe-2 :fade-in)))))
    (testing "one that follows HIT, ACCENT or FLASH is heard while one of them has a key"
      (is (= [] (warns (-> s0 (unbind :accent :flash) (react :vibe-1 :energy-size)))))
      (is (= [[:vibe-1 "Shapes · Energy size listens to HIT, ACCENT or FLASH, none of which has a key yet"]]
             (warns (-> s0 (unbind :hit :accent :flash) (react :vibe-1 :energy-size))))))
    (testing "a cue of its pools whose effect follows a role"
      (is (= [[:vibe-1 "Shapes · Square listens to ACCENT, which has no key yet"]]
             (warns (-> (unbind s0 :accent)
                        (tg/assoc-cue-in [1 0] [:items 0 :effects] [{:effect-id :rotation :enabled? true
                                    :params {:angle {:type :step :source :accent :min 0.0 :max 90.0}}}]))))))
    (testing "a cell switched on on the Effects tab is no vibe's reaction"
      (is (= [] (warns (-> (unbind s0 :accent)
                           (tg/with-fx [7 3] (assoc (reactions/reaction-cell :scatter nil) :active? true)))))))
    (testing "while no key is bound at all, the checklist says so, not one row a reaction"
      (let [s (react (vibe-starter/state) :vibe-1 :scatter :punch-size)]
        (is (= [] (warns s)))
        (is (= "Learn the five controls on Perform (0 of 5)" (:text (peek (library/checklist s)))))))))

(defn- four-lasers
  []
  (vibe-starter/learned-all (reduce (fn [s [id n]] (with-projector s id {:host (str "10.0.0." n) :zone-groups []}))
                       (vibe-starter/state)
                       [[:p1 1] [:p2 2] [:p3 3] [:p4 4]])))

(defn- with-fx
  [state cell value & {:keys [flash?]}]
  (-> state
      (tg/with-fx cell value)
      (update-in [:config :vibes :library :vibe-1]
                 #(if flash? (assoc-in % [:flash :fx] [(tg/fxk cell)]) (update % :fx (fnil conj []) (tg/fxk cell))))))

(deftest lint-reroute-rows-test
  (let [crowd (vibe-starter/learned-all (sweep-rig))
        s0 (four-lasers)
        rows #(set (rows-about % :vibe-1))]
    (testing "warn: an audience-capable Reroute, in a vibe that doesn't allow the audience"
      (let [text "Shapes: B3 (Reroute) can send pictures to the crowd (Crowd Scanning), so this vibe never switches it on. Allow audience cues, or take Crowd Scanning out of its table"
            s (with-fx crowd [2 1] (reroute-cell {:auto/left :crowd}))]
        (is (contains? (rows s) [:warn text]))
        (is (not (contains? (rows (assoc-in s [:config :vibes :library :vibe-1 :allow-audience?] true)) [:warn text]))
            "unless it allows the audience")
        (is (contains? (rows (with-fx crowd [2 1] (reroute-cell {:auto/left :crowd}) :flash? true)) [:warn text])
            "in its flash FX too")))
    (testing "nothing to say of a good one"
      (is (= #{} (rows (with-fx s0 [2 1] (reroute-cell {:auto/left :auto/right}))))))))

(defn- aud-fuzz-state
  [steps]
  (let [lasers (filter #(= :laser (:op %)) steps)
        excluded? (boolean (some #(when (= :scanner (:op %)) (:excluded? %)) steps))]
    (-> (domains/build-initial-state)
        (assoc :projectors (into {:pc {:name "Scanner" :host "10.0.2.99" :service-id 1 :enabled? true :zone-groups [:crowd]
                                       :tags #{:crowd-scanning} :exclude-from-all? excluded?}}
                                 (map-indexed (fn [i {:keys [id enabled? excluded? groups]}]
                                                [id {:name (name id) :host (str "10.0.2." (inc i)) :service-id 1
                                                     :enabled? enabled? :exclude-from-all? excluded? :zone-groups groups :tags #{}}])
                                              lasers))
               :virtual-projectors {}
               :rig {:order (conj (mapv :id lasers) :pc) :middle (or (some #(when (= :middle (:op %)) (:middle %)) steps) :split)}
               :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd Scanning"}}))))

(defn- aud-fuzz-steps [^java.util.Random rng]
  (let [pick #(nth % (.nextInt rng (count %)))
        n (.nextInt rng 8)]
    (vec (concat
          (for [k (range 1 (inc n))]
            {:op :laser :id (keyword (str "q" k)) :enabled? (< (.nextDouble rng) 0.8) :excluded? (< (.nextDouble rng) 0.2)
             :groups (vec (distinct (repeatedly (.nextInt rng 3) #(pick [:graphics :crowd]))))})
          [{:op :scanner :excluded? (< (.nextDouble rng) 0.4)}
           {:op :middle :middle (pick [:split :both :left :right :none])}]))))

(defn- aud-fuzz-problem
  [steps]
  (let [state (aud-fuzz-state steps)
        groups (library/audience-groups state)
        routing (rig/routing (rig/routing-inputs state))
        refs (into [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :graphics :crowd]
                   (map :id (rig/target-groups state)))
        audience (into #{} (keep (fn [[id p]] (when (rig/audience? p) id))) (:projectors state))
        off-reach (into #{} (comp (remove #(rig/enabled? (get-in state [:projectors %])))
                                  (mapcat #(rig/reaching state %)))
                        audience)]
    (some (fn [ref]
            (let [rule (contains? groups ref)
                  routed (boolean (or (contains? off-reach ref)
                                      (some #(contains? audience (first %)) (rig/resolve-ref routing ref))))]
              (when (not= rule routed)
                {:problem (str (pr-str ref) ": the audience rule says " rule ", the routing " routed)})))
          (distinct refs))))

(deftest audience-rule-matches-what-the-routing-reaches-test
  (testing "a ref counts as reaching the crowd exactly when the routing draws it on an audience laser (either switch), or it reaches one that is off"
    (doseq [seed (walk/seeds "ZONES_FUZZ" [20261203])]
      (let [rng (java.util.Random. (long seed))
            failure (some (fn [_] (let [steps (aud-fuzz-steps rng)]
                                    (when (aud-fuzz-problem steps) steps)))
                          (range 300))]
        (is (nil? failure)
            (when failure
              (let [{:keys [steps] {:keys [problem]} :failure} (walk/shrink failure aud-fuzz-problem)]
                (println (str "ZONES FUZZ FAILURE (audience), seed " seed " (ZONES_FUZZ_SEED=" seed "): " problem
                              "\nInput: " (pr-str failure) "\nShrunk: " (pr-str steps)))
                (str "seed " seed ": " problem))))))))

(deftest heard-roles-test
  (let [trigger-map #(get-in % [:config :input :trigger-map])]
    (is (= #{} (library/heard-roles (trigger-map (vibe-starter/state)))))
    (is (= (set library/roles) (library/heard-roles (trigger-map (vibe-starter/learned-all (vibe-starter/state))))))
    (is (= #{:hit} (library/heard-roles {{:source :midi :channel 0 :note 36} {:type :vibe :role :hit}
                                         {:source :midi :channel 0 :note 40} {:type :trigger-cue :target [0 0]}}))
        "a cell's binding is no role's")))

(deftest role-names-test
  (is (= {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT" :any "HIT, ACCENT or FLASH"}
         library/role-names))
  (is (every? library/role-names library/roles) "every role has a name"))

(deftest checklist-says-each-step-test
  (is (= [[:cues "Make cues on the Grid tab"]
          [:vibes "Add a vibe"]
          [:hit "Put HIT cues in every vibe"]
          [:controls "Learn the five controls on Perform (0 of 5)"]]
         (mapv (juxt :step :text) (library/checklist (vibe-starter/state))))))

(deftest vibe-role-defaults-fill-what-is-missing-test
  (let [state {:config {:vibes {:library {:v {:id :v :hit {:cells [(tg/ck 0 0)] :mode :sustain}
                                              :accent {:cells [] :beats 4.0}}
                                          :w {:id :w :hit {:cells [] :mode :gate :beats 3.0}
                                              :accent {:cells [] :mode :decay :beats 2.0}}}}}}
        filled (library/vibe-role-defaults state)]
    (is (= {:cells [(tg/ck 0 0)] :mode :sustain :beats 1.0} (get-in filled [:config :vibes :library :v :hit])))
    (is (= {:cells [] :mode :decay :beats 4.0} (get-in filled [:config :vibes :library :v :accent])))
    (is (identical? (get-in state [:config :vibes :library :w]) (get-in filled [:config :vibes :library :w]))
        "a vibe that misses nothing is left as it is")
    (is (identical? filled (library/vibe-role-defaults filled)) "safe to run twice")
    (testing "a setting saved as a value no edit can make is filled like a missing one"
      (doseq [[bad want] [[{:cells [] :mode :gate :beats nil} {:cells [] :mode :gate :beats 1.0}]
                          [{:cells [] :mode :gate :beats ##NaN} {:cells [] :mode :gate :beats 1.0}]
                          [{:cells [] :mode :gate :beats "2"} {:cells [] :mode :gate :beats 1.0}]
                          [{:cells [] :mode nil :beats 3.0} {:cells [] :mode :decay :beats 3.0}]
                          [{:cells [] :mode "gate" :beats 3.0} {:cells [] :mode :decay :beats 3.0}]]]
        (is (= want (get-in (library/vibe-role-defaults (assoc-in state [:config :vibes :library :v :hit] bad))
                            [:config :vibes :library :v :hit]))
            (pr-str bad))))
    (testing "no vibes, or vibes that aren't a map: left as they are"
      (doseq [s [{} {:config {}} {:config {:vibes "x"}} {:config {:vibes {:library 5}}} {:config 7}]]
        (is (= s (library/vibe-role-defaults s)) (pr-str s))))))

(defn- steps-case-answers
  [state rows]
  (let [cue {:items [{:type :preset :preset-id :circle}]
             :target-steps {:rows rows :steps (mapv vector rows) :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own}}
        s (-> state
              (tg/with-cue [0 1] cue)
              (update-in [:config :vibes :library :vibe-1 :hit :cells] (fnil conj []) (tg/ck 0 1)))]
    {:cue? (library/audience-cell? s (tg/ck 0 1))
     :rows (into (sorted-set)
                 (comp (map :text) (filter #(re-find #"B1 reaches" %)))
                 (library/lint s))}))

(defn- reach-case-answers
  [state fx-of]
  (let [cue {:items [{:type :preset :preset-id :circle :target :auto.laser/p1}] :reroutes [(fx-of :cue)]}
        s (-> state
              (tg/with-cue [0 1] cue)
              (update-in [:config :vibes :library :vibe-1 :hit :cells] (fnil conj []) (tg/ck 0 1))
              (tg/with-fx [2 1] {:active? false :items [(fx-of :cell)]})
              (update-in [:config :vibes :library :vibe-1 :fx] (fnil conj []) (tg/fk 2 1)))
        groups (library/audience-groups s)]
    {:cue? (library/audience-cell? s (tg/ck 0 1))
     :fx? (library/audience-fx? s (tg/fk 2 1) groups)
     :rows (into (sorted-set)
                 (comp (map :text) (filter #(re-find #"B1 reaches|B3 .*crowd" %)))
                 (library/lint s))}))

(deftest zone-stage-reach-answers-test
  (let [s (vibe-starter/learned-all (sweep-rig))
        in-all (assoc-in s [:projectors :p5 :exclude-from-all?] false)
        reroute (fn [table & more] (fn [_] (apply reroute-fx table more)))
        none {:cue? false :fx? false :rows #{}}]
    (is (= {:cue? true
            :rows #{"Shapes: B1 reaches the audience through Crowd Scanning, so this vibe never plays it. Allow audience cues, or take it out"}}
           (steps-case-answers s [:auto.laser/p1 :crowd]))
        "steps onto Crowd")
    (is (= {:cue? false :rows #{}} (steps-case-answers s [:auto.laser/p1 :auto.laser/p2])) "steps over lasers no crowd scanner is")
    (is (= {:cue? false :rows #{}} (steps-case-answers s [:all])) "steps onto All, with the scanner out of All")
    (is (= {:cue? true
            :rows #{"Shapes: B1 reaches the audience through All (p5), so this vibe never plays it. Allow audience cues, or take it out"}}
           (steps-case-answers in-all [:all]))
        "steps onto All, with the scanner in All")
    (is (= {:cue? true :fx? true
            :rows #{"Shapes: B1 reaches the audience through its Reroute (Crowd Scanning), so this vibe never plays it. Allow audience cues, or take it out"
                    "Shapes: B3 (Reroute) can send pictures to the crowd (Crowd Scanning), so this vibe never switches it on. Allow audience cues, or take Crowd Scanning out of its table"}}
           (reach-case-answers s (reroute {:auto.laser/p1 :crowd})))
        "a Reroute to Crowd")
    (is (= none (reach-case-answers s (reroute {:auto.laser/p1 :auto.laser/p2}))) "a Reroute between lasers no crowd scanner is")
    (is (= none (reach-case-answers s (reroute {:crowd :auto.laser/p1}))) "a Reroute from Crowd")
    (is (= none (reach-case-answers s (reroute {:auto.laser/p1 :crowd} :enabled? false))) "a Reroute that is off")
    (is (= none (reach-case-answers s (fn [_] {:id :x :effect-id :not-registered :enabled? true
                                                  :params {:zones [:crowd] :table {:auto.laser/p1 :crowd}}})))
        "an effect id nobody registered reaches nothing")))

(deftest one-laser-left-and-right-reach-through-its-halves-test
  (let [s (assoc (vibe-starter/learned-all (vibe-starter/state))
                 :projectors {:p5 {:name "Scan" :host "10.0.0.5" :zone-groups [] :tags #{:crowd-scanning}}})]
    (is (= {:cue? true
            :rows #{"Shapes: B1 reaches the audience through Left (Scan), so this vibe never plays it. Allow audience cues, or take it out"}}
           (steps-case-answers s [:auto/left :auto/right])))))

(deftest group-only-laser-is-an-audience-laser-test
  (let [state (-> (vibe-starter/learned-all (vibe-starter/state))
                  (assoc :projectors {:p1 {:name "P1" :host "10.0.0.1" :enabled? true :zone-groups [] :tags #{}}
                                      :aud {:name "aud" :host "10.0.0.2" :enabled? true :zone-groups [:crowd] :tags #{}}})
                  (assoc :virtual-projectors {})
                  (assoc-in [:rig :order] [:p1 :aud])
                  (tg/with-cue [1 0] {:target :all :items [{:type :preset :preset-id :circle}]}))
        vibe (library/vibe state :vibe-1)]
    (testing "a laser only in Crowd Scanning makes every ref reaching it an audience ref"
      (is (= #{:crowd :all :auto/right :auto/center :auto/even :auto.laser/aud}
             (library/audience-groups state))))
    (testing "so the All cue is unplayable in a vibe that doesn't allow the audience"
      (is (= :crowd (library/unplayable state (tg/ck 1 0) (get-in state (tg/cue-path state [1 0])) (library/audience-groups state))))
      (is (not (some #{(tg/ck 1 0)} (library/playable-cells state vibe (get-in vibe [:hit :cells]))))))
    (testing "and the lint names the scanner"
      (is (some #(re-find #"A2 reaches the audience through All \(aud\)" (:text %)) (library/lint state))))
    (testing "a virtual projector only in Crowd Scanning counts too"
      (let [vp (-> state
                   (assoc-in [:projectors :aud :zone-groups] [])
                   (assoc :virtual-projectors {:v {:name "V" :parent-projector-id :p1 :zone-groups [:crowd]}}))]
        (is (contains? (library/audience-groups vp) :all))))))
