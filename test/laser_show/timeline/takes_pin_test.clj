(ns laser-show.timeline.takes-pin-test
  "A show with no takes, pre_takes/show.edn opened on rig-shows' rig, comes
   out of normalize-timeline-cue identical."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.timeline.model :as model]))

(def ^:private show-id #uuid "00000000-0000-4000-8000-00000000a001")

(defn- opened
  []
  (persistent/apply-loaded-project
   (rig-shows/rig-state)
   (-> (io/resource "laser_show/timeline/pre_takes/show.edn")
       slurp
       edn/read-string
       (update "hardware.edn" #(merge {:projectors rig-shows/rig-projectors :virtual-projectors {}} %)))
   "pre-takes.zip"))

(deftest pre-takes-show-normalizes-identical-test
  (let [show (get-in (opened) [:chains :shows show-id])]
    (is (some? show))
    (is (identical? show (model/normalize-timeline-cue show)))))
