(ns laser-show.state.builtin-show-test
  "The timeline show the default show ships (resources/default-show/): one named show,
   on the automatic groups and Graphics (rerouted to the Center), whose every clip draws, dark only before each drop and
   after its end, on one laser as on four."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.multi-engine :as me]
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
    (is (every? (comp seq :name) (:items show)) "each clip is named")
    (is (= (set (map :id (:tracks show))) (set (map :track-id (:items show)))) "no track is empty")
    (is (not-any? #{:crowd} (tree-seq coll? seq show)) "no track, clip or Reroute sends it to the audience")))

(def ^:private middle-of-ring 80.0)

(defn- lit-at
  [state beat]
  (set (lit-lasers state (get (ticks state [beat]) beat))))

(deftest each-track-is-one-place-test
  (let [{:keys [tracks items] :as show} (the-show)]
    (is (= [["Graphics" :graphics] ["Everywhere" :all] ["Left" :auto/left] ["Right" :auto/right] ["Odd" :auto/odd] ["Even" :auto/even]]
           (mapv (juxt :name :target) tracks))
        "never Crowd Scanning")
    (is (= (set (map :id tracks)) (set (map :track-id items))) "no track is empty")
    (is (every? #(nil? (:target %)) items) "a clip draws where its track says")
    (is (nil? (targets/cue-steps show)))
    (is (= {:graphics :auto/center} (get-in show [:reroutes 0 :params :table])))))

(deftest one-split-of-the-rig-at-a-time-test
  (let [{:keys [tracks items]} (the-show)
        target-of (into {} (map (juxt :id :target)) tracks)
        playing (fn [beat] (into #{} (comp (filter #(model/active-at? % beat)) (map (comp target-of :track-id))) items))]
    (doseq [beat (range 0.5 256.0)
            :let [on (playing beat)]]
      (is (not (and (some #{:auto/left :auto/right} on) (some #{:auto/odd :auto/even} on))) (str "beat " beat)))))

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
