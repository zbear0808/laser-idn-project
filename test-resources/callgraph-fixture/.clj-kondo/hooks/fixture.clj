(ns hooks.fixture
  (:require [clj-kondo.hooks-api :as api]))

(defn- initial-def [node]
  (let [[_ slot-name v] (:children node)]
    (api/list-node [(api/token-node 'def)
                    (api/token-node (symbol (str (api/sexpr slot-name) "-initial")))
                    v])))

(defn defslot [{:keys [node]}]
  {:node (initial-def node)})

(defn defslot-named [{:keys [node]}]
  {:node (initial-def node)
   :defined-by 'fixture.macros/defslot-named})
