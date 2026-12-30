(ns hooks.laser-show.animation.effects
  (:require [clj-kondo.hooks-api :as api]))

(defn with-params [{:keys [node]}]
  (let [[_ args syms & body] (:children node)]
    {:node (api/list-node
            (list* (api/token-node 'let)
                   (api/vector-node
                    (mapcat (fn [sym] [sym (api/list-node (list* (api/token-node 'do) (:children args)))])
                            (:children syms)))
                   body))}))

(defn- option [opts k]
  (some (fn [[kn v]] (when (= k (api/sexpr kn)) v))
        (partition 2 (:children opts))))

(defn kernel [{:keys [node]}]
  (let [[_ run-args opts & body] (:children node)
        [_ _ idx] (:children run-args)
        points (concat (some-> (option opts :xy) :children)
                       (some-> (option opts :rgb) :children))
        ats (some-> (option opts :at) :children)]
    {:node (api/list-node
            [(api/token-node 'fn)
             run-args
             (api/list-node
              (list* (api/token-node 'let)
                     (api/vector-node
                      (concat (mapcat (fn [sym] [sym (api/token-node 0.0)]) points)
                              (mapcat (fn [sym] [sym (api/list-node [(api/token-node 'do) idx sym])]) ats)))
                     body))])}))

(defn xy-kernel [{:keys [node]}]
  (let [[_ point opts body] (:children node)
        idx (api/token-node 0)]
    {:node (api/list-node
            [(api/token-node 'let)
             (api/vector-node
              (concat (mapcat (fn [sym] [sym (api/token-node 0.0)]) (:children point))
                      (mapcat (fn [sym] [sym (api/list-node [(api/token-node 'do) idx sym])])
                              (some-> (option opts :at) :children))))
             (option opts :clamp?)
             body])}))
