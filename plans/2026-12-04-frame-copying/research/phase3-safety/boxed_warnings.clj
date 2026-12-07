;; How many boxed-math and reflection warnings today's safety.clj gives
;; under :warn-on-boxed (what fit_guard.clj and types.clj set).
(binding [*unchecked-math* :warn-on-boxed *warn-on-reflection* true]
  (load-file "src/laser_show/animation/safety.clj"))
(shutdown-agents)
(System/exit 0)
