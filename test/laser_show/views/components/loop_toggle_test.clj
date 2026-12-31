(ns laser-show.views.components.loop-toggle-test
  "What Loop's tooltip says for where the show plays."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.loop-toggle :as loop-toggle]))

(deftest loop-tip-test
  (let [bars-9-12 {:on? false :playing? true :range [32.0 48.0]}]
    (doseq [[loop-state beat tip] [[bars-9-12 80.0 "Loop bars 9–12: jumps back now"]
                                   [bars-9-12 48.0 "Loop bars 9–12: jumps back now"]
                                   [bars-9-12 47.9 "Loop bars 9–12 (off)"]
                                   [bars-9-12 8.0 "Loop bars 9–12 (off)"]
                                   [bars-9-12 nil "Loop bars 9–12 (off)"]
                                   [(assoc bars-9-12 :playing? false) 80.0 "Loop bars 9–12 (off)"]
                                   [(assoc bars-9-12 :on? true) 80.0 "Loop bars 9–12 (on)"]
                                   [(assoc bars-9-12 :range nil) 80.0 "Nothing to loop yet"]]]
      (is (= tip (loop-toggle/loop-tip loop-state beat)) (pr-str loop-state beat)))))
