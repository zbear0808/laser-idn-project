(ns laser-show.events.connection-handlers-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.events.handlers.connection :as connection]
            [laser-show.state.domains :as domains]))

(deftest stream-on-checks-each-on-idn-laser-test
  (let [idn (fn [host on?] {:name host :host host :port 7255 :service-id 1 :enabled? on?})
        projectors {:a (idn "10.0.0.5" true) :b (idn "10.0.0.6" true) :c (idn "10.0.0.7" false)
                    :d {:name "Bridge" :driver :lsps :driver-config {:host "127.0.0.1"} :enabled? true}}
        state (assoc (domains/build-initial-state) :projectors projectors)
        result (connection/handle {:event/type :idn/start-multi-streaming :state state})
        checks (:projectors/check result)
        batches (set (map #(get-in result [:state :rig-ui :reach % :batch]) [:a :b]))]
    (is (= #{:a :b} (set (map :projector-id checks))) "the On IDN lasers only: not the Off one, not LSPS")
    (is (= 1 (count batches)) "one batch")
    (is (uuid? (first batches)))
    (is (= {:projectors projectors} (:multi-engine/start result)) "Stream starts as before")
    (is (true? (get-in result [:state :backend :streaming :running?])))))
