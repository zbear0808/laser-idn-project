(ns laser-show.animation.fonts.hershey-simplex-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fonts.hershey-simplex :as font]))

(deftest every-printable-ascii-has-a-glyph-test
  (is (= (set (map char (range 32 127))) (set (keys font/glyphs))))
  (is (empty? (:strokes (font/glyphs \space))))
  (doseq [c "AZaz09!?"]
    (is (seq (:strokes (font/glyphs c))) (str c " draws"))))

(deftest strokes-are-finite-test
  (doseq [[c {:keys [advance strokes]}] font/glyphs]
    (testing (str c)
      (is (pos? advance))
      (doseq [stroke strokes]
        (is (seq stroke))
        (is (every? (fn [[x y]] (and (int? x) (int? y) (<= 0 x advance) (<= -16 y 32))) stroke))))))

(deftest capitals-are-cap-height-tall-test
  (doseq [c "AHI"]
    (let [ys (mapcat #(map second %) (:strokes (font/glyphs c)))]
      (is (= [0 font/cap-height] [(apply min ys) (apply max ys)]) (str c)))))
