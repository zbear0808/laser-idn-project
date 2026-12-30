(ns laser-show.views.components.number-spinner-test
  "What typing into a number-spinner makes of its value."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.number-spinner :as number-spinner])
  (:import [javafx.scene.control SpinnerValueFactory$DoubleSpinnerValueFactory
            SpinnerValueFactory$IntegerSpinnerValueFactory]))

(deftest typed-value-test
  (doseq [[shown typed value] [[4.0 "0.5" 0.5]
                               [4.0 "100" 64.0]
                               [4.0 "0" 0.25]
                               [4.0 "abc" 4.0]
                               [4.0 "NaN" 4.0]
                               [4.0 "" 4.0]
                               [4.0 "4.00" 4.0]
                               [1.3333 "1.33" 1.3333]
                               [1.3333 "1.334" 1.334]]]
    (is (= value (#'number-spinner/typed-value typed (SpinnerValueFactory$DoubleSpinnerValueFactory. 0.25 64.0 shown)))
        (str (pr-str typed) " over " shown)))
  (doseq [[typed value] [["7.6" 8] ["3.2" 3] ["99" 10] ["x" 3]]
          :let [n (#'number-spinner/typed-value typed (SpinnerValueFactory$IntegerSpinnerValueFactory. 0 10 3))]]
    (is (= [value Integer] [n (class n)]) (str (pr-str typed) " over 3, whole"))))
