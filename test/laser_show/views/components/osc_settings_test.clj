(ns laser-show.views.components.osc-settings-test
  "The OSC card's controls, as its description says:
   the port field applies its text on Enter or when it loses focus, and
   Start Server asks for the port that is set when it is handled."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.views.components.osc-settings :as osc-settings]))

(defn- card
  [osc]
  (osc-settings/osc-settings-section
   {:fx/context (fx/create-context (-> (domains/build-initial-state)
                                       (update-in [:config :osc] merge (select-keys osc [:enabled? :port]))
                                       (update-in [:backend :input :osc] merge (dissoc osc :enabled? :port))))}))

(defn- node
  [desc id]
  (first (filter #(and (map? %) (= id (:id %))) (tree-seq coll? seq desc))))

(deftest start-server-asks-for-no-port-of-its-own-test
  (is (= {:event/type :input/osc-start-server} (:on-action (node (card {:port 9100}) "osc-server-button")))
      "the handler reads the port set when Start is handled, not the one the button was drawn with")
  (is (= {:event/type :input/osc-stop-server}
         (:on-action (node (card {:port 9100 :server-running? true :enabled? true}) "osc-server-button")))))

(deftest port-field-commits-a-port-test
  (let [field (node (card {:port 9100}) "osc-port-field")
        commit (:on-commit field)]
    (is (= "9100" (:text field)) "it shows the port that is set")
    (is (false? (boolean (:disable field))))
    (is (= {:event/type :input/osc-set-port :port 9200} (commit "9200")) "on Enter or when it loses focus")
    (is (= {:event/type :input/osc-set-port :port 9300} (commit " 9300 ")))
    (is (nil? (commit "70000")) "text that is no port commits nothing: the field shows the port that is set again")
    (is (true? (:disable (node (card {:port 9100 :server-running? true :enabled? true}) "osc-port-field")))
        "listening: the port is the server's, so it can't be edited")))

(deftest the-status-says-where-the-server-listens-test
  (let [status #(:text (node (card %) "osc-server-status"))]
    (is (= "Listening on port 9000" (status {:port 9100 :server-running? true :enabled? true :listening-port 9000}))
        "the device worker's answer, not the port set since")
    (is (= "9100" (:text (node (card {:port 9100 :server-running? true :enabled? true :listening-port 9000}) "osc-port-field")))
        "the field shows the port the next Start listens on")
    (is (= ["Waiting for port 9100" "Stop Server" false]
           (let [waiting (card {:port 9100 :enabled? true :server-running? false :listening-port nil})]
             [(:text (node waiting "osc-server-status")) (:text (node waiting "osc-server-button")) (:disable (node waiting "osc-port-field"))]))
        "on, but its port is busy: another can be typed")
    (is (= "Server stopped" (status {:port 9100 :server-running? false :listening-port nil})))))
