(ns laser-show.views.vibes-desc-test
  "The Vibes tab's label for a state, as descriptions (test-support.desc):
   it counts the vibes' lint errors, and the lint row names each. Editing
   vibes is laser-show.ui-test.vibes-test's."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.root :as root]))

(defn- main
  [state tab]
  (desc/render (desc/context (assoc-in state [:ui :active-tab] tab)) {:fx/type root/main-layout}))

(deftest vibes-tab-label-counts-lint-errors-test
  (let [s0 (desc/starter-state)
        empty-hit (assoc-in s0 [:config :vibes :library :vibe-1 :hit :cells] [])]
    (is (= "Vibes" (:text (desc/by-id (main s0 :grid) "vibes-tab"))))
    (is (= "Vibes ⚠ 1" (:text (desc/by-id (main empty-hit :grid) "vibes-tab"))))
    (is (some #(re-find #"HIT does nothing" (str (:text %))) (desc/with-class (main empty-hit :vibes) "vibe-lint-row"))
        "the error the badge counts")
    (is (= "Vibes" (:text (desc/by-id (main (desc/run empty-hit {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :hit :cell [0 0]})
                                             :grid)
                                       "vibes-tab"))))))
