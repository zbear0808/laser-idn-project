(ns laser-show.common.process-priority-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority :as process-priority]))

(deftest raise-asks-windows-and-leaves-other-systems-alone-test
  (is (= (when (= :windows (:os (app-dirs/platform)))
           {:raised? true :unthrottled? true})
         (process-priority/raise!))))

(deftest raise-that-cannot-reach-windows-starts-the-app-anyway-test
  (when-not (= :windows (:os (app-dirs/platform)))
    (with-redefs [app-dirs/platform (constantly {:os :windows :arch :x86-64})]
      (is (nil? (process-priority/raise!))))))
