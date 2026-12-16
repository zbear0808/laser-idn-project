(ns laser-show.animation.fonts-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fonts :as fonts]
            [laser-show.animation.fonts.newstroke :as newstroke]))

(deftest every-font-has-printable-ascii-test
  (doseq [id fonts/font-ids]
    (let [glyphs (fonts/glyphs id)]
      (testing (name id)
        (is (every? #(contains? glyphs (char %)) (range 32 127)))
        (is (empty? (:strokes (glyphs \space))))
        (doseq [c "AZaz09!?"]
          (is (seq (:strokes (glyphs c))) (str c " draws")))))))

(deftest strokes-are-finite-test
  (doseq [id fonts/font-ids
          [c {:keys [advance strokes]}] (fonts/glyphs id)]
    (testing (str (name id) " " c)
      (is (nat-int? advance))
      (doseq [stroke strokes]
        (is (seq stroke))
        (is (every? (fn [[x y]] (and (int? x) (int? y) (<= -32 x 64) (<= -32 y 64))) stroke))))))

(deftest capitals-are-cap-height-tall-test
  (doseq [id [:newstroke :simplex :duplex]
          c "HI"]
    (let [ys (mapcat #(map second %) (:strokes ((fonts/glyphs id) c)))]
      (is (= [0 (fonts/cap-height id)] [(apply min ys) (apply max ys)]) (str (name id) " " c))))
  (testing "Script's capitals sit on the baseline and reach about the cap height"
    (doseq [c "HI"]
      (let [ys (mapcat #(map second %) (:strokes ((fonts/glyphs :script) c)))]
        (is (<= -1 (apply min ys) 1) (str c))
        (is (<= 19 (apply max ys) 23) (str c))))))

(deftest newstroke-covers-latin-greek-cyrillic-test
  (let [glyphs (fonts/glyphs :newstroke)
        has? #(contains? glyphs (char %))
        letters (fn [lo hi] (filter #(Character/isLetter (int %)) (range lo (inc hi))))]
    (is (every? has? (letters 0x00C0 0x00FF)) "Latin-1's letters")
    (is (every? has? (letters 0x0100 0x017F)) "Latin Extended-A")
    (is (every? has? (remove #{0x03A2} (letters 0x0391 0x03C9))) "Greek")
    (is (every? has? (letters 0x0410 0x044F)) "Cyrillic")
    (is (has? 0x1EDF) "ở, for Vietnamese")))

(deftest unknown-font-reads-as-default-test
  (is (= :newstroke fonts/default-font))
  (doseq [bad [nil :comic "simplex" 42 ##NaN]]
    (is (= (fonts/font-of :newstroke) (fonts/font-of bad)) (pr-str bad)))
  (is (= "Simplex" (:name (fonts/font-of :simplex)))))

(deftest newstroke-is-decoded-as-it-loads-test
  (is (map? newstroke/glyphs) "decoded with its namespace, never inside the show clock's first Text tick")
  (doseq [id fonts/font-ids]
    (is (map? (:glyphs (fonts/font-of id))) (name id))))
