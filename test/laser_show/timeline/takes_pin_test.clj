(ns laser-show.timeline.takes-pin-test
  "A show with no takes plays and normalizes as its golden records (performance
   recording PR-T, R-6; plans/2026-12-02-performance-recording/03-takes-and-comping.md@e842569c
   §9, T1 step 1). pre_takes/show.edn, opened as File > Open opens it on
   rig-shows' rig, played alone from its top as the show clock
   plays it (offline-render/cue-ticks): what each cue's render gives by
   target and what each laser draws at beats 0, 1.5, 7.25 and 12.5, hashed
   as test-support.rig-shows hashes them (its digest), must be what
   pre_takes/golden.edn holds. record-golden! wrote it once; never write it
   again to make this test pass."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is]]
            [laser-show.routing.compose :as compose]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def show-id #uuid "00000000-0000-4000-8000-00000000a001")

(def beats [0.0 1.5 7.25 12.5])

(defn opened
  "The state after File > Open of pre_takes/show.edn on the rig."
  []
  (persistent/apply-loaded-project
   (rig-shows/rig-state)
   (-> (io/resource "laser_show/timeline/pre_takes/show.edn")
       slurp
       edn/read-string
       (update "hardware.edn" #(merge {:projectors rig-shows/rig-projectors :virtual-projectors {}} %)))
   "pre-takes.zip"))

(defn- frames
  [state]
  (into (sorted-map)
        (map (fn [[b snapshot]]
               [b {:cues (mapv #(into (sorted-map) (update-vals (:zone-frames %) rig-shows/digest)) (:cues snapshot))
                   :lasers (into (sorted-map)
                                 (map (fn [pid]
                                        [pid (rig-shows/digest (:frame (compose/projector-frame (:cues snapshot) (:routing snapshot) pid)))]))
                                 (sort (keys (get-in snapshot [:routing :outputs]))))}]))
        (offline-render/cue-ticks state (shows/play-key show-id) beats (offline-render/input-values state))))

(def ^:private golden-file "test/laser_show/timeline/pre_takes/golden.edn")

(defn record-golden!
  "Write golden.edn from today's render. Run once, when the pin is made."
  []
  (with-open [w (io/writer golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What pre_takes/show.edn, a show with no takes, rendered and every laser drew")
      (println ";; (laser-show.timeline.takes-pin-test/record-golden!), each frame hashed")
      (println ";; as test-support.rig-shows' digest hashes it.")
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
