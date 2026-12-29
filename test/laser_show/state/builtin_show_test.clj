(ns laser-show.state.builtin-show-test
  "The timeline show the default show ships (resources/default-show/): one named show,
   on the automatic groups and Graphics (rerouted to the Center), whose every clip draws, dark only before each drop and
   after its end, on one laser as on four."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.multi-engine :as me]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(defn- shipped []
  (get-in @persistent/default-show ["content.edn" :chains :shows]))

(defn- the-show []
  (val (first (shipped))))

(defn- on-lasers
  [n]
  (let [ids (mapv #(keyword (str "p" (inc (long %)))) (range n))]
    (assoc (persistent/default-show-state (domains/build-initial-state))
           :projectors (into {} (for [id ids]
                                  [id {:name (name id) :host "10.0.0.1" :service-id 0 :enabled? true
                                       :zone-groups [] :exclude-from-all? false}]))
           :rig {:order ids :middle :split :split-width 0.75})))

(defn- ticks
  [state beats]
  (offline-render/cue-ticks state (shows/play-key (key (first (shipped)))) beats {}))

(defn- lit-lasers
  [state tick]
  (filterv #(offline-render/lit? (offline-render/sent-frame % tick)) (keys (:projectors state))))

(deftest ships-one-named-show-test
  (is (= ["First Light"] (mapv :name (vals (shipped)))))
  (let [show (the-show)]
    (is (= 256.0 (model/effective-length show)))
    (is (= show (model/normalize-timeline-cue show)))
    (is (nil? (:timeline/tempo-bpm show)) "it plays at the app's BPM, so TAP fits it to the music")
    (is (nil? (:timeline/chase show)) "Sync is Off: it plays by hand")
    (is (every? (comp seq :name) (:items show)) "each clip is named")))

(def ^:private middle-of-ring 80.0)

(defn- lit-at
  [state beat]
  (set (lit-lasers state (get (ticks state [beat]) beat))))

(deftest uses-the-groups-any-rig-has-test
  (let [show (the-show)
        targets (into #{} (mapcat targets/target-refs) (keep :target (tree-seq coll? seq show)))
        lit-by-steps (set (targets/steps-reach (targets/cue-steps show)))]
    (is (= #{:all :graphics :auto/left :auto/right :auto/odd :auto/even} targets))
    (is (= (set rig/auto-refs) lit-by-steps) "the steps go through every automatic group")
    (is (= {:graphics :auto/center} (get-in show [:reroutes 0 :params :table])))
    (is (every? (conj (set rig/auto-refs) :all) (disj targets :graphics))
        "Graphics is rerouted, and nothing goes to Crowd Scanning")))

(deftest reroute-sends-graphics-to-the-center-test
  (let [path (shows/show-path (key (first (shipped))))
        ring (some #(when (= "Breathing ring" (:name %)) %) (:items (the-show)))
        alone (assoc-in (on-lasers 4) (conj path :items) [ring])]
    (is (= #{:p2 :p3} (lit-at alone middle-of-ring)))
    (is (= #{} (lit-at (update-in alone path dissoc :reroutes) middle-of-ring)) "no laser is in Graphics")
    (is (= #{:p4} (lit-at (-> alone
                              (update-in path dissoc :reroutes)
                              (assoc-in [:projectors :p4 :zone-groups] [:graphics]))
                          middle-of-ring))
        "with the Reroute off it draws on a rig's own Graphics laser")))

(deftest the-chase-steps-through-the-groups-test
  (let [path (shows/show-path (key (first (shipped))))
        chase (some #(when (= "Chasing spiral" (:name %)) %) (:items (the-show)))
        alone (assoc-in (on-lasers 4) (conj path :items) [chase])]
    (is (= [#{:p1 :p2} #{:p2 :p3} #{:p3 :p4} #{:p2 :p3} #{:p1 :p3} #{:p2 :p4} #{:p1 :p3} #{:p2 :p4}]
           (mapv #(lit-at alone (+ 97.0 (* 2.0 (double %)))) (range 8))))))

(deftest dark-only-where-meant-test
  (let [beats (mapv #(+ 0.5 (double %)) (range 258))]
    (doseq [n [1 2 4]
            :let [state (on-lasers n)]]
      (is (= [63.5 191.5 256.5 257.5]
             (vec (for [[beat tick] (ticks state beats)
                        :when (empty? (lit-lasers state tick))]
                    beat)))
          (str n " lasers: a beat of dark before each drop, and dark once it ends")))))

(deftest every-clip-draws-test
  (let [state (on-lasers 4)
        path (shows/show-path (key (first (shipped))))]
    (doseq [{:keys [id name] :timeline/keys [start duration] :as clip} (:items (the-show))
            :let [alone (assoc-in state (conj path :items) [clip])
                  middle (+ (double start) (* 0.5 (double duration)))]]
      (is (seq (lit-lasers alone (get (ticks alone [middle]) middle)))
          (str name " " id " at " middle)))))

(deftest fits-the-point-budget-test
  (testing "no laser has to thin a frame at the default scan rate"
    (let [budget (fit-guard/budget 30000 (:min-fps fit-guard/defaults))]
      (doseq [n [1 4]
              :let [state (on-lasers n)]
              [beat tick] (ticks state (mapv #(+ 0.5 (* 4.0 (double %))) (range 64)))
              pid (keys (:projectors state))
              :let [points (:points-in (:fit (meta (me/projector-frame pid tick))))]
              :when points]
        (is (<= (long points) budget) (str n " lasers, " pid " at beat " beat))))))
