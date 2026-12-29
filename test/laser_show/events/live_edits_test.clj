(ns laser-show.events.live-edits-test
  "A drag's live edits: render-state gives the laser exactly what the release
   writes, refuses what the show lock refuses, and stops once the press isn't
   the open one (sealed, interrupted, another document)."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]))

(use-fixtures :each (fn [f] (live-edits/clear!) (try (f) (finally (live-edits/clear!)))))

(def ^:private fx-id #uuid "00000000-0000-0000-0000-0000000000b4")
(def ^:private press #uuid "00000000-0000-0000-0000-0000000004a1")
(def ^:private other-press #uuid "00000000-0000-0000-0000-0000000004a2")
(def ^:private doc #uuid "00000000-0000-0000-0000-0000000004d0")

(def ^:private kfs
  (mapv (fn [p] {:position p :params {:amount p}}) [0.0 0.4 0.6 1.0]))

(defn- base-state
  []
  (-> (domains/build-initial-state)
      (tg/with-fx [0 0] {:active? true
                 :items [{:id fx-id :effect-id :rotation :enabled? true :params {:angle 0.0}}
                         {:id #uuid "00000000-0000-0000-0000-0000000000b5" :effect-id :scale :enabled? true
                          :params {:x-scale 1.0 :y-scale 1.0}}
                         {:id #uuid "00000000-0000-0000-0000-0000000000b6" :effect-id :intensity :enabled? true
                          :params {:amount 1.0}
                          :keyframe-modulator {:enabled? true :period 4.0 :time-unit :beats :loop-mode :loop
                                               :keyframes kfs}}
                         {:id #uuid "00000000-0000-0000-0000-0000000000b7" :effect-id :translate :enabled? true
                          :params {:x 0.0 :y 0.0}}]})
      (tg/with-fx [0 1] {:active? true :items [{:id #uuid "00000000-0000-0000-0000-0000000000b8" :effect-id :reroute
                                        :enabled? true :params {:table {} :rate 1.0}}]})
      (assoc-in [:project :document-id] doc)
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
      (history/mark-clean)))

(defn- pressed
  ([] (pressed (base-state)))
  ([state]
   (pipeline/run-event state {:event/type :history/begin-transaction :label "Canvas Edit" :source-id [:canvas :c1]
                          :history/gesture-id press :time 1000})))

(defn- tagged [event] (assoc event :history/gesture-id press :interaction/type :drag))

(defn- address [i id]
  {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [i] :effect-instance-id id})

(def ^:private drag-events
  [(tagged (assoc (address 0 fx-id) :event/type :chain/update-param :param-key :angle :value 42.0))
   (tagged (assoc (address 1 #uuid "00000000-0000-0000-0000-0000000000b5")
                  :event/type :chain/update-spatial-params :point-id :scale :x 1.5 :y 0.5
                  :param-map {:scale {:x :x-scale :y :y-scale}}))
   (tagged (assoc (address 2 #uuid "00000000-0000-0000-0000-0000000000b6")
                  :event/type :keyframe/move :keyframe (nth kfs 1) :new-position 0.7))
   (tagged (assoc (address 2 #uuid "00000000-0000-0000-0000-0000000000b6")
                  :event/type :keyframe/move :keyframe (nth kfs 1) :new-position 0.7 :param-key :amount :value 1.5))
   (tagged (assoc (address 3 #uuid "00000000-0000-0000-0000-0000000000b7")
                  :event/type :chain/update-spatial-params :point-id :center :x 0.25 :y -0.5
                  :param-map {:center {:x :x :y :y}}))])

(defn- entry [events seq-n]
  {:events events :seq seq-n :document-id doc})

(defn- doc-of [state] (dissoc (:chains state) :shows))

(deftest render-state-equals-the-commit-test
  (let [s (pressed)]
    (doseq [event drag-events]
      (testing (str (:event/type event) ": the laser sees what the release will write")
        (let [{rendered :state} (live-edits/render-state s {[:canvas :c1] (entry [event] 1)} 1000)
              committed (pipeline/run-event s event)]
          (is (not= (doc-of s) (doc-of rendered)) "it changes what renders")
          (is (= (doc-of committed) (doc-of rendered))))))
    (testing "a drag that sets points at the marker of a show"
      (let [show-id #uuid "00000000-0000-0000-0000-0000000000c0"
            fx-id #uuid "00000000-0000-0000-0000-0000000000c1"
            s (-> s
                  (assoc-in [:chains :shows show-id] {:editor-type :timeline :tracks [{:id :t1 :type :track}]
                                                      :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :timeline/start 0.0 :timeline/duration 8.0
                                                               :effects [{:id fx-id :effect-id :rotation :enabled? true :params {:angle 0.0}}]}]})
                  (assoc-in [:ui :timeline-editor show-id] {:cursor-beat 2.0 :write-curves #{fx-id}}))
            event (tagged {:event/type :chain/update-param :domain :timeline-items :entity-key [:show show-id] :effect-path [0 :effects 0]
                           :effect-instance-id fx-id :owner-id :c1 :param-key :angle :value 90.0})
            {rendered :state} (live-edits/render-state s {[:canvas :c1] (entry [event] 1)} 1000)]
        (is (= [2.0] (mapv first (get-in rendered [:chains :shows show-id :items 0 :effects 0 :automation :angle]))))
        (is (= (doc-of (pipeline/run-event s event)) (doc-of rendered)))))
    (testing "a spatial polygon drag's four events, in order"
      (let [events (mapv #(tagged (assoc (address 3 #uuid "00000000-0000-0000-0000-0000000000b7")
                                         :event/type :chain/update-spatial-params :point-id :center
                                         :x % :y % :param-map {:center {:x :x :y :y}}))
                         [0.1 0.2 0.3 0.4])
            {rendered :state} (live-edits/render-state s {[:canvas :c1] (entry events 1)} 1000)]
        (is (= (doc-of (reduce pipeline/run-event s events)) (doc-of rendered)))))))

(deftest no-entries-is-identity-test
  (let [s (pressed)]
    (is (identical? s (:state (live-edits/render-state s {} 1000))))))

(deftest show-lock-refuses-a-live-edit-test
  (let [reroute-edit (tagged {:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 1)
                              :effect-path [0] :effect-instance-id #uuid "00000000-0000-0000-0000-0000000000b8"
                              :param-key :rate :value 2.0})
        rate #(get-in % (tg/fx-path % [0 1] :items 0 :params :rate))
        render #(:state (live-edits/render-state % {[:canvas :c1] (entry [reroute-edit] 1)} 1000))]
    (testing "without the lock a Reroute's edit renders"
      (is (= 2.0 (rate (render (pressed))))))
    (testing "with it, the edit the lock refuses renders as app state holds it, as its release would leave it"
      (let [s (assoc-in (pressed) [:ui :show-lock?] true)]
        (is (= 1.0 (rate (render s))))
        (is (= 1.0 (rate (pipeline/run-event s reroute-edit))))))
    (testing "an effect edit the lock lets through renders"
      (let [s (assoc-in (pressed) [:ui :show-lock?] true)
            {rendered :state} (live-edits/render-state s {[:canvas :c1] (entry [(first drag-events)] 1)} 1000)]
        (is (= 42.0 (get-in rendered (tg/fx-path rendered [0 0] :items 0 :params :angle))))))))

(deftest sealed-press-is-not-live-test
  (let [s (pressed)
        e {[:canvas :c1] (entry [(first drag-events)] 1)}]
    (testing "its deadline passed: not live"
      (is (not (live-edits/live? s (get e [:canvas :c1]) (+ 1000 history/stale-transaction-ms))))
      (is (= (doc-of s) (doc-of (:state (live-edits/render-state s e (+ 1000 history/stale-transaction-ms)))))))
    (testing "sealed by the gesture alarm: not live"
      (let [sealed (pipeline/run-event s {:event/type :history/gesture-timeout :history/gesture-id press
                                      :time (+ 1000 history/stale-transaction-ms)})]
        (is (nil? (history/gesture-id (:history sealed))))
        (is (= (doc-of sealed) (doc-of (:state (live-edits/render-state sealed e 2000)))))))))

(deftest interrupted-press-is-not-live-test
  (testing "another undoable edit seals the press: from then on the live edit renders nothing"
    (let [s (pressed)
          interrupted (pipeline/run-event s {:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 0)
                                         :effect-path [3] :param-key :x :value 0.9})
          e {[:canvas :c1] (entry [(first drag-events)] 1)}]
      (is (not (live-edits/live? interrupted (get e [:canvas :c1]) 2000)))
      (is (= 0.0 (get-in (:state (live-edits/render-state interrupted e 2000)) (tg/fx-path (:state (live-edits/render-state interrupted e 2000)) [0 0] :items 0 :params :angle))))))
  (testing "a press that isn't the open one: not live"
    (let [s (pressed)
          theirs (assoc-in (first drag-events) [:history/gesture-id] other-press)]
      (is (not (live-edits/live? s (entry [theirs] 1) 1000))))))

(deftest other-document-is-skipped-test
  (let [s (pressed)
        e {[:canvas :c1] (assoc (entry [(first drag-events)] 1) :document-id #uuid "00000000-0000-0000-0000-0000000004d9")}]
    (is (= (doc-of s) (doc-of (:state (live-edits/render-state s e 1000)))))))

(deftest projector-effects-are-not-live-test
  (is (live-edits/live-event? (first drag-events)))
  (is (not (live-edits/live-event? (assoc (first drag-events) :domain :projector-effects))) "calibration")
  (is (not (live-edits/live-event? {:event/type :projectors/drag-safety :projector-id :p1})) "the safety zone")
  (is (not (live-edits/live-event? {:event/type :chain/reset-params :domain :effect-chains}))))

(deftest seq-order-test
  (let [s (pressed)
        at (fn [v] (assoc (first drag-events) :value v))
        {rendered :state} (live-edits/render-state s {[:canvas :b] (entry [(at 20.0)] 2)
                                                      [:canvas :a] (entry [(at 10.0)] 1)}
                                                   1000)]
    (is (= 20.0 (get-in rendered (tg/fx-path rendered [0 0] :items 0 :params :angle))) "the later put wins")))

(deftest a-throw-drops-only-that-entry-test
  (let [s (pressed)
        bad (tagged (assoc (address 0 fx-id) :event/type :chain/update-param :param-key :angle :value 7.0))
        {rendered :state failed :failed}
        (with-redefs [events/inner-pipeline
                      (let [inner events/inner-pipeline]
                        (fn [event] (if (= 7.0 (:value event)) (throw (ex-info "boom" {})) (inner event))))]
          (live-edits/render-state s {[:canvas :bad] (entry [bad] 1)
                                      [:canvas :good] (entry [(nth drag-events 1)] 2)}
                                   1000))]
    (is (= #{[:canvas :bad]} (set (keys failed))))
    (is (= 1.5 (get-in rendered (tg/fx-path rendered [0 0] :items 1 :params :x-scale))) "the other entry still renders")
    (is (= 0.0 (get-in rendered (tg/fx-path rendered [0 0] :items 0 :params :angle))))))

(deftest the-store-test
  (with-redefs [state/get-raw-state (constantly (pressed))]
    (live-edits/put! [:canvas :c1] [(first drag-events)])
    (live-edits/put! [:canvas :c2] [(nth drag-events 1)])
    (let [es (live-edits/entries)]
      (is (= doc (get-in es [[:canvas :c1] :document-id])) "stamped with the document it was made in")
      (is (< (get-in es [[:canvas :c1] :seq]) (get-in es [[:canvas :c2] :seq]))))
    (live-edits/release! [:canvas :c1])
    (is (= #{[:canvas :c2]} (set (keys (live-edits/entries)))))
    (live-edits/clear!)
    (is (= {} (live-edits/entries)))))

(deftest release-never-shows-the-old-value-test
  (let [s (pressed)
        turn (first drag-events)
        e {[:canvas :c1] (entry [turn] 1)}
        released (pipeline/run-event s turn)
        committed (pipeline/run-event released {:event/type :history/commit-transaction :source-id [:canvas :c1]
                                            :history/gesture-id press})
        angle #(get-in % (tg/fx-path % [0 0] :items 0 :params :angle))]
    (testing "a tick after the release's edit lands, before its commit: the entry still applies, and changes nothing"
      (is (= 42.0 (angle (:state (live-edits/render-state released e 1000))))))
    (testing "a tick after the commit: not live any more, and app state holds the value"
      (is (not (live-edits/live? committed (get e [:canvas :c1]) 1000)))
      (is (= 42.0 (angle (:state (live-edits/render-state committed e 1000))))))
    (testing "a tick before the release's edit lands: the live value"
      (is (= 42.0 (angle (:state (live-edits/render-state s e 1000))))))))

(deftest render-state-applies-only-live-events-test
  (testing "a calibration edit in an entry renders nothing: render-state itself keeps to live-event?"
    (let [s (pressed)
          calibration (tagged {:event/type :chain/update-param :domain :projector-effects :entity-key :p1
                               :effect-path [0] :param-key :kpps :value 40})
          {rendered :state} (live-edits/render-state s {[:canvas :c1] (entry [calibration] 1)} 1000)]
      (is (= (:chains s) (:chains rendered))))))

(deftest tick-state-test
  (let [s (pressed)
        calls (atom 0)
        render-state live-edits/render-state]
    (with-redefs [state/get-raw-state (constantly s)
                  live-edits/render-state (fn [& args] (swap! calls inc) (apply render-state args))]
      (testing "an empty store: the state itself, nothing computed"
        (is (identical? s (:state (live-edits/tick-state s 1000))))
        (is (= 0 @calls)))
      (live-edits/put! [:canvas :c1] [(first drag-events)])
      (testing "computed once per change of the state or the store"
        (let [{live :state applied :applied} (live-edits/tick-state s 1000)]
          (is (= 42.0 (get-in live (tg/fx-path live [0 0] :items 0 :params :angle))))
          (is (= [[:canvas :c1]] applied)))
        (is (= 42.0 (get-in (:state (live-edits/tick-state s 1000)) (tg/fx-path (:state (live-edits/tick-state s 1000)) [0 0] :items 0 :params :angle))))
        (is (= 1 @calls)))
      (testing "once the store empties, the last states are let go"
        (live-edits/clear!)
        (live-edits/tick-state s 1000)
        (is (nil? @@#'live-edits/!memo))))))

(deftest tick-state-releases-and-returns-a-failure-test
  (let [s (pressed)]
    (with-redefs [state/get-raw-state (constantly s)
                  events/inner-pipeline (fn [_] (throw (ex-info "boom" {})))]
      (live-edits/put! [:canvas :bad] [(first drag-events)])
      (let [{rendered :state failed :failed} (live-edits/tick-state s 1000)]
        (is (= #{[:canvas :bad]} (set (keys failed))))
        (is (instance? Throwable (get failed [:canvas :bad])))
        (is (= (:chains s) (:chains rendered)))
        (is (empty? (live-edits/entries)) "the failed source is released from the store")))))
