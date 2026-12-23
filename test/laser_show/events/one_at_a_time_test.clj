(ns laser-show.events.one-at-a-time-test
  "A grid column's cues by every way a press comes in: a plain column layers
   them, each press adding its cue to what plays."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]))

(def ^:private oat-circle {:type :preset :preset-id :circle :enabled? true})

(def ^:private oat-device "Pads")

(def ^:private oat-bindings
  {:a {:key {:source :keyboard :id :a} :keyboard :a}
   :b {:key {:source :keyboard :id :b} :keyboard :b}
   :n36 {:key {:source :midi :device oat-device :channel 0 :note 36} :note 36}
   :n37 {:key {:source :midi :device oat-device :channel 0 :note 37} :note 37}
   :osc-a {:key {:source :osc :id "/oat/a"} :osc "/oat/a"}
   :osc-b {:key {:source :osc :id "/oat/b"} :osc "/oat/b"}})

(defn- oat-world
  [trigger-map]
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (tg/set-cues {[2 0] {:items [oat-circle] :trigger-mode :toggle}
                    [2 1] {:items [oat-circle] :trigger-mode :toggle}
                    [2 2] {:items [oat-circle] :trigger-mode :retrigger}
                    [5 0] {:items [oat-circle] :trigger-mode :toggle}
                    [5 1] {:items [oat-circle] :trigger-mode :toggle}})
      (assoc-in [:config :input :trigger-map]
                (into {} (map (fn [[k target]] [(get-in oat-bindings [k :key]) {:type :trigger-cue :target target}]))
                      trigger-map))
      (history/mark-clean)))

(defn- oat-lit
  []
  (let [s (state/get-raw-state)]
    (if (true? (get-in s [:playback :playing?]))
      (into #{} (map #(or (grid/slot-of s %) %)) (keys (get-in s [:playback :active-cues])))
      #{})))

(defn- oat-with-inputs
  [world f]
  (state/init-state! (domains/build-initial-state))
  (events/write-state! (constantly world))
  (input-mapper/set-dispatch-fn! events/dispatch!)
  (input-mapper/start-mapper!)
  (try
    (f)
    (finally
      (input-mapper/stop-mapper!)
      (input-mapper/set-dispatch-fn! nil))))

(defn- oat-press!
  [binding]
  (let [{:keys [keyboard note osc]} (get oat-bindings binding)]
    (cond
      keyboard (do (router/dispatch! (input-events/trigger :keyboard keyboard :pressed))
                   (router/dispatch! (input-events/trigger :keyboard keyboard :released)))
      note (let [handler (midi/create-midi-handler oat-device router/dispatch!
                                                   (constantly {:enabled? true :connected-devices #{oat-device}}))]
             (handler (input-fixtures/note-on 0 note 100))
             (handler (input-fixtures/note-off 0 note)))
      osc ((osc/create-osc-handler router/dispatch! (constantly {:enabled? true :address-mappings {}}))
           (input-fixtures/osc-msg osc)))
    (events/flush!)))

(defn- oat-click!
  [col row]
  (events/dispatch! {:event/type :grid/trigger-cell :col col :row row})
  (events/flush!))

(deftest a-plain-column-layers-test
  (testing "two clicks in one column: both play"
    (oat-with-inputs (oat-world {})
                     (fn []
                       (oat-click! 2 0)
                       (oat-click! 2 1)
                       (is (= #{[2 0] [2 1]} (oat-lit))))))
  (doseq [[way a b] [["a key" :a :b] ["a MIDI note" :n36 :n37] ["an OSC message" :osc-a :osc-b]]]
    (testing (str way " on A3, then on B3: both play")
      (oat-with-inputs (oat-world {a (tg/ck 2 0) b (tg/ck 2 1)})
                       (fn []
                         (oat-press! a)
                         (is (= #{[2 0]} (oat-lit)))
                         (oat-press! b)
                         (is (= #{[2 0] [2 1]} (oat-lit))))))))
