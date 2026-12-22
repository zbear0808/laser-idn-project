(ns hooks.laser-show.animation.frame
  (:require [clj-kondo.hooks-api :as api]))

(defn do-points [{:keys [node]}]
  (let [[_ bindings & body] (:children node)
        [i at from to] (:children bindings)]
    {:node (api/list-node
            (list* (api/token-node 'let)
                   (api/vector-node [i from at to])
                   body))}))
