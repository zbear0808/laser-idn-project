(ns laser-show.input.djlink-sim-test
  "The simulated CDJs (laser-show.input.djlink-sim):
   the same events and position entries as the real owner's, for any
   capabilities, and never alongside the real connection."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.djlink.decks :as decks]
            [laser-show.events.handlers.djlink :as djlink-handlers]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.djlink-fixtures :as fx]
            [laser-show.input.djlink-sim :as sim]
            [laser-show.state.domains :as domains]))

(def ^:private sent (atom []))

(use-fixtures :each
  (fn [t]
    (reset! sent [])
    (sim/stop!)
    (djlink/set-simulated! false)
    (fx/reset-positions!)
    (try (t) (finally (sim/stop!) (fx/reset-positions!)))))

(defn- start! [& {:as opts}]
  (sim/start! (merge {:dispatch #(swap! sent conj %)} opts)))

(defn- app-state
  []
  (reduce (fn [state e] (or (:state (djlink-handlers/handle (assoc e :state state))) state))
          (domains/build-initial-state)
          @sent))

(deftest sends-what-the-owner-sends-test
  (start!)
  (sim/add-deck! 1 {:track fx/strobe :bpm 128.0})
  (sim/add-deck! 2 {:model "CDJ-2000NXS2" :caps {:precise? false :metadata? true :beats? true}
                    :track {:title "Other" :artist "x" :duration-ms 1000}})
  (sim/add-deck! 3 {:model "CDJ-3000X" :caps {:precise? false :metadata? false :beats? false}
                    :track {:title "Hidden" :artist "y" :duration-ms 1000}})
  (is (= :djlink/simulate (:event/type (first @sent))))
  (is (every? #{:djlink/simulate :djlink/status :djlink/decks} (map :event/type @sent)))
  (let [state (app-state)
        ds (get-in state [:backend :djlink :decks])]
    (is (true? (get-in state [:backend :djlink :simulated?])))
    (is (= :online (get-in state [:backend :djlink :state])))
    (is (= [1 2 3] (keys ds)))
    (is (= fx/strobe (get-in ds [1 :track])))
    (is (= 128.0 (get-in ds [1 :bpm])))
    (is (= :exact (decks/quality (get-in ds [1 :caps]))))
    (is (= :beat-estimated (decks/quality (get-in ds [2 :caps]))))
    (is (nil? (get-in ds [3 :track])) "no metadata: not identified")
    (is (= [{:number 1 :name "CDJ-3000"} {:number 2 :name "CDJ-2000NXS2"} {:number 3 :name "CDJ-3000X"}]
           (get-in state [:backend :djlink :devices])))
    (testing "positions only where the deck gives them"
      (is (= #{1 2} (set (keys (djlink/positions))))))))

(deftest play-pitch-seek-move-the-position-test
  (start!)
  (sim/add-deck! 1 {:track fx/strobe})
  (sim/seek! 1 60000)
  (sim/set-pitch! 1 1.06)
  (sim/play! 1)
  (Thread/sleep 50)
  (let [entry (get (djlink/positions) 1)
        ms (decks/position-at entry (System/nanoTime))]
    (is (:playing? entry))
    (is (= 1.06 (:pitch entry)))
    (is (< 60050 ms 61000)))
  (sim/pause! 1)
  (let [held (:ms (get (djlink/positions) 1))]
    (Thread/sleep 20)
    (is (= held (decks/position-at (get (djlink/positions) 1) (System/nanoTime))) "paused: held"))
  (is (some? (get-in (app-state) [:backend :djlink :decks 1 :started-at])) "it started playing"))

(deftest pitch-changes-the-deck-bpm-test
  (start!)
  (sim/add-deck! 1 {:track fx/strobe :bpm 128.0})
  (sim/add-deck! 2 {:track fx/strobe})
  (sim/set-pitch! 1 1.06)
  (sim/set-pitch! 2 1.06)
  (let [bpms #(mapv :bpm (vals (get-in (app-state) [:backend :djlink :decks])))]
    (is (= [135.7 nil] (bpms)) "a deck added without a BPM has none")
    (is (= 1.06 (:pitch (get (djlink/positions) 1))) "and the position moves at the pitch")
    (sim/play! 1)
    (is (= [135.7 nil] (bpms)))))

(deftest master-and-driving-test
  (start!)
  (sim/add-deck! 1 {:track fx/strobe})
  (sim/add-deck! 2 {:track {:title "Other" :artist "x" :duration-ms 1000}})
  (sim/play! 1)
  (sim/play! 2)
  (sim/set-master! 2)
  (with-redefs [djlink-handlers/deck-show (constantly :a-show)]
    (let [djl (get-in (app-state) [:backend :djlink])]
      (is (= 2 (:driving djl)))
      (is (= [false true] (map :master? (vals (:decks djl))))))
    (sim/set-master! nil)
    (sim/set-mixer! true)
    (sim/set-on-air! 1 true)
    (is (= 1 (get-in (app-state) [:backend :djlink :driving])) "with a mixer, the on-air deck")))

(deftest never-alongside-the-real-connection-test
  (testing "the real owner refuses a start while simulating"
    (start!)
    (is @@#'djlink/!simulated)
    (let [got (atom nil)]
      (is (false? (djlink/submit! {:op :start :session :real} #(reset! got %))))
      (is (= djlink/simulation-running (:error @got)))))
  (testing "stopping lets it start again, and says so"
    (sim/stop!)
    (is (not @@#'djlink/!simulated))
    (is (= {:event/type :djlink/simulate :simulated? false} (peek @sent)))))
