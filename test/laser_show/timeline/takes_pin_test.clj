(ns laser-show.timeline.takes-pin-test
  "A show saved before takes plays and normalizes as it did (performance
   recording PR-T, R-6; plans/2026-12-02-performance-recording/03-takes-and-comping.md
   §9, T1 step 1). pre_takes/show.edn, opened as File > Open opens it on
   legacy-shows-test's rig, played alone from its top as the show clock
   plays it (contact-sheet/cue-ticks): what each cue's render gives by
   target and what each laser draws at beats 0, 1.5, 7.25 and 12.5, hashed
   as legacy-shows-test hashes them (its digest), must be what
   pre_takes/golden.edn holds. record-golden! wrote it before T1 changed
   anything; never write it again to make this test pass."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is]]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.legacy-shows-test :as legacy]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.contact-sheet :as contact-sheet]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def show-id #uuid "00000000-0000-4000-8000-00000000a001")

(def beats [0.0 1.5 7.25 12.5])

(defn opened
  "The state after File > Open of pre_takes/show.edn on the rig."
  []
  (persistent/apply-loaded-project
   (legacy/rig-state)
   (-> (io/resource "laser_show/timeline/pre_takes/show.edn")
       slurp
       edn/read-string
       (update "hardware.edn" #(merge {:projectors @#'legacy/rig-projectors :virtual-projectors {}} %)))
   "pre-takes.zip"))

(defn- frames
  "{beat {:cues [{target digest} …] :lasers {pid digest}}} of the show
   played alone in state."
  [state]
  (into (sorted-map)
        (map (fn [[b snapshot]]
               [b {:cues (mapv #(into (sorted-map) (update-vals (:zone-frames %) legacy/digest)) (:cues snapshot))
                   :lasers (into (sorted-map)
                                 (map (fn [pid]
                                        [pid (legacy/digest (:frame (compose/projector-frame (:cues snapshot) (:routing snapshot) pid)))]))
                                 (sort (keys (get-in snapshot [:routing :outputs]))))}]))
        (contact-sheet/cue-ticks state (shows/play-key show-id) beats)))

(def ^:private golden-file "test/laser_show/timeline/pre_takes/golden.edn")

(defn record-golden!
  "Write golden.edn from today's render. Run once, before T1 changed
   anything."
  []
  (with-open [w (io/writer golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What pre_takes/show.edn rendered and every laser drew before takes")
      (println ";; (laser-show.timeline.takes-pin-test/record-golden!), each frame hashed")
      (println ";; as legacy-shows-test's digest hashes it.")
      (pprint/pprint (frames (opened))))))

(deftest pre-takes-show-plays-as-recorded-test
  (let [expected (edn/read-string (slurp (io/resource "laser_show/timeline/pre_takes/golden.edn")))
        got (frames (opened))]
    (is (= (set beats) (set (keys expected))) "every beat was recorded")
    (is (some (fn [[_ {:keys [lasers]}]] (some some? (vals lasers))) expected) "and something reached a laser")
    (doseq [b beats]
      (is (= (get expected b) (get got b)) (str "beat " b)))))

(deftest pre-takes-show-normalizes-identical-test
  (let [show (get-in (opened) [:chains :shows show-id])]
    (is (some? show))
    (is (identical? show (model/normalize-timeline-cue show)))))
