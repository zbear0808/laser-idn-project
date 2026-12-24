(ns laser-show.output.networks-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.tools.logging :as log]
            [laser-show.output.networks :as networks])
  (:import [java.net SocketException]))

(deftest an-unreadable-list-is-logged-once-until-it-reads-again-test
  (let [readable? (atom true)
        warned (atom 0)
        read! (fn [ok?]
                (reset! readable? ok?)
                [(networks/interfaces) @warned])]
    (with-redefs-fn {#'networks/read-interfaces (fn [] (if @readable? [{:name "en0"}] (throw (SocketException. "odd"))))
                     #'log/log* (fn [_ level _ _] (when (= :warn level) (swap! warned inc)))}
      #(is (= [[[{:name "en0"}] 0] [[] 1] [[] 1] [[] 1] [[{:name "en0"}] 1] [[] 2] [[{:name "en0"}] 2]]
              (mapv read! [true false false false true false true]))))))
