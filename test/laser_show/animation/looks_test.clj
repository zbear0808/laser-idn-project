(ns laser-show.animation.looks-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t]))

(deftest every-look-draws-in-range-test
  (doseq [{preset-id :id :keys [looks parameters]} (filter :looks presets/all-presets)
          :let [specs (into {} (map (juxt :key identity)) parameters)]]
    (is (apply distinct? (map :id looks)))
    (doseq [{:keys [id params]} looks]
      (testing (str preset-id " " id)
        (doseq [[k v] params
                :let [{:keys [min max choices]} (specs k)]]
          (is (cond min (<= (double min) (double v) (double max))
                    choices (some #{v} choices)
                    :else (boolean? v))
              (str k " " v)))
        (let [full (presets/look-params preset-id id)]
          (is (= (set (keys full)) (disj (set (keys specs)) :red :green :blue)) "every param but the colour")
          (is (some (complement t/blanked?)
                    (frame/->vectors (presets/generate-frame-with-params preset-id full {:time-ms 500.0 :effective-beats 1.0})))))))))

(deftest no-look-without-a-preset-or-a-look-test
  (is (nil? (presets/look-params :abstract :nope)))
  (is (nil? (presets/look-params :circle :star)))
  (is (nil? (presets/look-params :gone :star))))
