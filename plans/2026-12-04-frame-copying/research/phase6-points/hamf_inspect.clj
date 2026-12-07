(require '[ham-fisted.api :as hamf])
(doseq [s '[dvec double-array double-array-list ->random-access vec ivec reduce sum mapv]]
  (when-let [v (ns-resolve 'ham-fisted.api s)]
    (println "==" s (:arglists (meta v)))
    (println (:doc (meta v)))))
(println (type (hamf/dvec [1 2 3 4 5])) (supers (type (hamf/dvec [1 2 3 4 5]))))
(println (type (hamf/double-array [1 2 3 4 5])))
(println (type (hamf/->random-access (double-array 5))) (supers (type (hamf/->random-access (double-array 5)))))
(shutdown-agents) (System/exit 0)
