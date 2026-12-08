(ns hooks.laser-show.state.core
  (:require [clj-kondo.hooks-api :as api]))

(defn defstate [{:keys [node]}]
  (let [[_ domain-name docstring field-specs] (:children node)
        domain-name-str (api/sexpr domain-name)
        initial-var-name (symbol (str domain-name-str "-initial"))
        
        initial-def-node
        (api/list-node
          [(api/token-node 'def)
           (api/token-node initial-var-name)
           docstring
           field-specs])
        
        new-node (api/list-node
                   [(api/token-node 'do)
                    initial-def-node])]
    {:node new-node
     :defined-by 'laser-show.state.core/defstate}))
