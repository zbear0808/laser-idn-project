(ns laser-show.views.components.load-warning-test
  "What the cards, the toolbar chip and the cue warnings say of a laser's
   load (plans/2026-11-19-zones/05@e842569c §7)."
  (:refer-clojure :exclude [load])
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.load-warning :as load-warning]))

(defn- load [& {:as m}]
  (merge {:points-in 3000 :points 1800 :budget 1250 :min-fps 20 :scan-rate 25000
          :est-fps 8 :guard-fps 14 :reduced-pct 40 :dim-pct 0 :regions 0}
         m))

(deftest low-fps-text-test
  (let [r {:id :p3 :name "Laser R" :fps 14 :min-fps 20 :reduced-pct 40}
        l {:id :p1 :name "Laser L" :fps 16 :min-fps 20 :reduced-pct 0}
        c {:id :p2 :name "Laser C" :fps 18 :min-fps 25 :reduced-pct 12}]
    (is (= "LOW FPS · Laser R 14 fps" (load-warning/low-fps-text [r])) "the lowest")
    (is (= "LOW FPS · Laser R 14 fps +2" (load-warning/low-fps-text [r l c])) "+1 for each other low laser")
    (is (nil? (load-warning/low-fps-text [])) "none low: no chip")
    (is (= "Laser R: 14 fps (minimum 20) · −40% pts\nLaser L: 16 fps (minimum 20)\nLaser C: 18 fps (minimum 25) · −12% pts\nClick to see it."
           (load-warning/low-fps-tooltip [r l c]))
        "one line per laser, its cut when it has one")))

(deftest load-note-text-test
  (is (= "" (load-warning/load-note-text {:load (load :reduced-pct 0 :points 3000) :low? false})) "nothing to say")
  (is (= "split · 2 regions" (load-warning/load-note-text {:load (load :regions 2 :reduced-pct 0) :low? false})))
  (is (= "split · 1 region" (load-warning/load-note-text {:load (load :regions 1 :reduced-pct 0) :low? false})))
  (is (= "min 20 fps · −40% pts" (load-warning/load-note-text {:load (load) :low? true})) "low: it starts with the minimum")
  (is (= "−28% pts" (load-warning/load-note-text {:load (load :reduced-pct 28) :low? false}))
      "thinned back up to its minimum: the cut, and no chip (Q-Z3-5 A)")
  (is (= "min 20 fps · split · 2 regions · −40% pts · −31% bright"
         (load-warning/load-note-text {:load (load :regions 2 :dim-pct 31) :low? true})))
  (is (= "Safe area too small to split" (load-warning/load-note-text {:load (load :no-room? true :reduced-pct 0) :low? false})) "S-9")
  (is (nil? (load-warning/load-note-text nil)) "not streaming"))

(deftest load-meter-test
  (testing "100% is the points that still reach the minimum: its budget (Q-Z3-4 A)"
    (is (= 240 (load-warning/load-percent (load))))
    (is (= 31 (load-warning/load-percent (load :points-in 390))))
    (is (nil? (load-warning/load-percent (load :budget 0)))))
  (testing "with Decimate in its calibration chain: the count it left, what the laser draws (Q-D-1 B)"
    (let [decimated (load :points 830 :effect-points 833 :guard-fps 30 :reduced-pct 72)]
      (is (= 67 (load-warning/load-percent decimated)) "833 of the 1,250, not the 3,000 it was asked for")
      (is (= "833 points a frame. 1,250 fit 20 fps at 25,000 pts/s" (load-warning/meter-tooltip decimated)))))
  (is (= [:ok :near :near :over] (mapv load-warning/meter-level [79 80 100 101])) "green under 80%, amber to 100%, red past it")
  (is (= "3,000 points a frame. 1,250 fit 20 fps at 25,000 pts/s" (load-warning/meter-tooltip (load))))
  (is (= "1,234,560" (load-warning/grouped 1234560)) "thousands, whatever the machine's locale"))

(deftest cue-warning-text-test
  (let [w {:laser "Laser C" :projector :p2 :points 2010 :fps 12 :min-fps 20 :scan-rate 25000}]
    (is (= "Too heavy for Laser C: about 12 fps (minimum 20)" (load-warning/cue-warning-text w)) "the cell's tooltip")
    (is (= "⚠ ~2,010 points: about 12 fps on Laser C (25 kpps). Simplify it, or lower Laser C's minimum."
           (load-warning/cue-line-text w))
        "the editor's line, until the item counts arrive")
    (is (= "⚠ ~2,010 points: about 12 fps on Laser C (25 kpps). Most points: Circle (2,000). Simplify it, or lower Laser C's minimum."
           (load-warning/cue-line-text (assoc w :item {:id :x :points 2000} :item-name "Circle"))))
    (is (= "⚠ ~2,010 points: about 12 fps on Laser C (27.5 kpps). Simplify it, or lower Laser C's minimum."
           (load-warning/cue-line-text (assoc w :scan-rate 27500))))
    (is (nil? (load-warning/cue-warning-text nil)))
    (is (nil? (load-warning/cue-line-text nil))))
  (testing "Q-D-4 B: when the laser's Decimate keeps the cue's count, the advice names it, in both places"
    (let [w {:laser "Laser C" :projector :p2 :points 830 :fps 14 :min-fps 20 :scan-rate 12000 :decimate {:kpps 12}
             :item {:id :x :points 2000} :item-name "Circle"}
          advice "Laser C's Decimate keeps ~830 points: set its scan rate to Laser C's 12 kpps, or lower Laser C's minimum."]
      (is (= (str "Too heavy for Laser C: about 14 fps (minimum 20)\n" advice) (load-warning/cue-warning-text w)) "the cell's tooltip")
      (is (= (str "⚠ ~830 points: about 14 fps on Laser C (12 kpps). " advice) (load-warning/cue-line-text w))
          "the editor's line, without Most points: the cue's items aren't what to change")
      (is (= "⚠ ~1,670 points: about 15 fps on Laser C (25 kpps). Laser C's Decimate keeps ~1,670 points: raise its target fps to 20, or lower Laser C's minimum."
             (load-warning/cue-line-text (assoc w :points 1670 :fps 15 :scan-rate 25000 :decimate {:fps 20})))
          "its target under the laser's minimum")
      (is (= "⚠ ~1,670 points: about 7 fps on Laser C (12 kpps). Laser C's Decimate keeps ~1,670 points: set its scan rate to Laser C's 12 kpps and raise its target fps to 20, or lower Laser C's minimum."
             (load-warning/cue-line-text (assoc w :points 1670 :fps 7 :decimate {:kpps 12 :fps 20})))
          "both")
      (is (= "Too heavy for Laser C: about 14 fps (minimum 20)" (load-warning/cue-warning-text (dissoc w :decimate)))
          "without :decimate, as before")
      (testing "the settings it suggests are whole numbers that work: the scan rate rounded down, the target rounded up"
        (is (= "⚠ ~930 points: about 30 fps on Laser C (27.5 kpps). Laser C's Decimate keeps ~930 points: set its scan rate to 27 kpps, or lower Laser C's minimum."
               (load-warning/cue-line-text (assoc w :points 930 :fps 30 :min-fps 30 :scan-rate 27500 :decimate {:kpps 27})))
            "a 27.5 kpps laser: 27, which is no longer Laser C's own")
        (is (= "Too heavy for Laser C: about 15 fps (minimum 22)\nLaser C's Decimate keeps ~1,670 points: raise its target fps to 23, or lower Laser C's minimum."
               (load-warning/cue-warning-text (assoc w :points 1670 :fps 15 :min-fps 22 :scan-rate 25000 :decimate {:fps 23})))
            "a minimum of 22.4, which the tooltip rounds to 22 as before: 23")
        (is (= "⚠ ~830 points: about 14 fps on Laser C (27.5 kpps). Laser C's Decimate keeps ~830 points: set its scan rate to 27 kpps and raise its target fps to 23, or lower Laser C's minimum."
               (load-warning/cue-line-text (assoc w :scan-rate 27500 :min-fps 22 :decimate {:kpps 27 :fps 23})))
            "both")))))

(deftest kpps-text-test
  (is (= "25" (#'load-warning/kpps 25000)))
  (is (= "27.5" (#'load-warning/kpps 27500)))
  (is (= "?" (#'load-warning/kpps ##Inf)) "a scan rate that isn't finite is unknown, no throw")
  (is (= "1.0E22" (#'load-warning/kpps 1e25)) "one a long can't hold reads as a fraction"))

(deftest a-number-the-status-left-out-reads-as-a-question-mark-test
  (testing "fit-guard/whole and tens give nil for a nil, NaN or infinite count: ? in its place, no throw"
    (is (= "?" (load-warning/grouped nil)))
    (is (= "?" (load-warning/grouped ##NaN)))
    (is (= "? points a frame. ? fit 20 fps at ? pts/s"
           (load-warning/meter-tooltip (load :points-in nil :budget nil :scan-rate nil))))
    (is (= "⚠ ~? points: about 12 fps on Laser C (? kpps). Most points: Circle (?). Simplify it, or lower Laser C's minimum."
           (load-warning/cue-line-text {:laser "Laser C" :points nil :fps 12 :min-fps 20 :scan-rate nil
                                        :item {:id :x :points nil} :item-name "Circle"})))
    (is (= "Too heavy for Laser C: about 14 fps (minimum 20)\nLaser C's Decimate keeps ~? points: set its scan rate to 12 kpps, or lower Laser C's minimum."
           (load-warning/cue-warning-text {:laser "Laser C" :points nil :fps 14 :min-fps 20 :scan-rate nil :decimate {:kpps 12}})))))
