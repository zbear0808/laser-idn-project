;; PR-Q probe (plans/2026-12-02-performance-recording/01-quantize.md@e842569c).
;; Run: clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/pr-q_facts.clj
;; Checks four facts the plan relies on, at 426648c2:
;;  1. :timeline/apply-op's undo label: the op's (op-label), or the event's
;;     own :history/description?
;;  2. model/snap's rounding: ties go to the later line; a triplet grid works.
;;  3. a + (q - a) is not always q: why amount 1.0 must return the grid line itself.
;;  4. nothing reads [:timing :quantization] or [:playback :cue-queue] at run time
;;     (only their defaults exist).
(require '[laser-show.events.core :as events]
         '[laser-show.state.domains :refer [build-initial-state]]
         '[laser-show.state.history :as history]
         '[laser-show.timeline.model :as model])

(def u #uuid "00000000-0000-0000-0000-00000000e001")

(def s0
  (-> (build-initial-state)
      (assoc-in [:chains :shows u]
                {:editor-type :timeline
                 :tracks [{:id :t1 :type :track}]
                 :items [{:id :a :type :preset :preset-id :circle :track-id :t1
                          :timeline/start 1.1 :timeline/duration 4.0}]})
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})))

(let [out (events/handle-event-pipeline {:event/type :timeline/apply-op :show-id u
                                         :op {:op :move-clips :clip-ids #{:a} :delta 1.0}
                                         :history/description "Custom Label"
                                         :state s0})]
  (println "1. undo label with an event :history/description:"
           (pr-str (history/undo-label (:history (:state out))))))

(println "2. snap 12.125 @0.25 ->" (model/snap 12.125 {:enabled? true :value 0.25})
         "| 0.4 @1/3 ->" (model/snap 0.4 {:enabled? true :value (/ 1.0 3.0)})
         "| 0.7 @1/3 ->" (model/snap 0.7 {:enabled? true :value (/ 1.0 3.0)})
         "| 2/3 @1/3 again ->" (model/snap (model/snap 0.7 {:enabled? true :value (/ 1.0 3.0)})
                                           {:enabled? true :value (/ 1.0 3.0)}))

(let [rnd (java.util.Random. 42)
      misses (count (for [_ (range 100000)
                          :let [a (* 64.0 (.nextDouble rnd))
                                g ([0.25 0.5 1.0 (/ 1.0 3.0) (/ 1.0 6.0) 0.125] (.nextInt rnd 6))
                                q (model/snap a {:enabled? true :value g})]
                          :when (not= q (+ a (- q a)))]
                      1))]
  (println "3. a + (q - a) != q in" misses "of 100000 random (beat, grid) pairs"))

(let [init (build-initial-state)]
  (println "4. defaults:" (get-in init [:timing :quantization]) (get-in init [:playback :cue-queue])))

(shutdown-agents)
(System/exit 0)
