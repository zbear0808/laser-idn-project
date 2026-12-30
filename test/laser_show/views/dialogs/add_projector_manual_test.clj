(ns laser-show.views.dialogs.add-projector-manual-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.output.driver :as driver]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.dialogs.add-projector-manual :as add-projector-manual]))

(deftest a-field-says-its-error-once-it-is-typed-in-test
  (let [errors (fn [typed]
                 (let [tree (-> (desc/starter-state)
                                (assoc-in [:backend :output :drivers] (driver/descriptors))
                                (assoc-in [:ui :dialogs :add-projector-manual] {:open? true :driver :lsps :driver-config typed})
                                desc/context
                                (desc/render {:fx/type add-projector-manual/add-projector-manual-dialog}))]
                   (is (some? (desc/by-id tree "driver-field-host")))
                   (mapv :text (desc/with-class tree "label-error"))))]
    (is (= [] (errors {})) "Add is off, but nothing is said before anything is typed")
    (is (= ["Port must be 1–65535"] (errors {:port "99999"})) "the port's only, not the host's")))
