(ns hooks.laser-show.animation.generators
  (:require [clj-kondo.hooks-api :as api]))

(defn trace [{:keys [node]}]
  (let [[_ bindings body] (:children node)
        [s params n] (:children bindings)]
    {:node (api/list-node
            [(api/token-node 'let)
             (api/vector-node [s (api/token-node 0.0)
                               (api/token-node '_) params
                               (api/token-node '_) n])
             body])}))
