(load-file "scratch/site_summary.clj")
(doseq [f (rest *command-line-args*)]
  (perf.site-summary/site-summary f (Long/parseLong (first *command-line-args*)))
  (println))
(shutdown-agents)
(System/exit 0)
