(ns laser-show.views.components.pattern-pads-test
  "The pattern pads' tooltips as data, and their menus' learn items,
   mounted with views.harness."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.views.components.pattern-pads :as pattern-pads]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene.control Control MenuItem]))

(deftest tooltip-says-what-the-style-does-then-its-controls-test
  (is (= "Every pattern plays the style it was made with" (pattern-pads/tooltip :as-set [])))
  (is (= "One zone after another" (pattern-pads/tooltip :chase nil)))
  (is (= "Steps the patterns that step on the Zone step key · MIDI Ch 2 Note 40"
         (pattern-pads/tooltip :step [{:source :midi :channel 1 :note 40}]))))

(defn- pp-menu-items
  [state desc]
  (harness/mounted state harness/unbounded desc []
                   (fn [{:keys [root]}]
                     (mapv (fn [^MenuItem item] [(.getId item) (.getText item) (.isDisable item)])
                           (.getItems (.getContextMenu ^Control root))))))

(deftest pattern-pad-menus-learn-with-the-shared-items-test
  (let [state (assoc-in (domains/build-initial-state) [:config :input :trigger-map {:source :midi :channel 0 :note 36}]
                        {:type :pattern-pad :target :chase})]
    (is (= [["pattern-pad-chase-learn" "Learn Control…" false]
            ["pattern-pad-chase-cancel-learn" "Cancel Learning" true]
            ["pattern-pad-chase-clear" "Clear Control (MIDI Ch 1 Note 36)" false]]
           (take-last 3 (pp-menu-items state {:fx/type pattern-pads/pattern-pad :pad :chase :size :large}))))
    (is (= [["pattern-chip-step-learn" "Learn Control…" false]
            ["pattern-chip-step-cancel-learn" "Cancel Learning" true]
            ["pattern-chip-step-clear" "Clear Control" true]]
           (pp-menu-items state {:fx/type pattern-pads/step-pad :size :small})))))
