(ns laser-show.views.dialogs.zone-pattern-editor-test
  "The pattern window's and the step grid window's titles, for a grid cue
   and for a show (plans/2026-11-25-timeline-shows/05@f4086ea1 §4.11)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.dialogs.step-grid-editor :as step-grid-editor]
            [laser-show.views.dialogs.zone-pattern-editor :as zone-pattern-dialog]))

(def u #uuid "6f1c0000-0000-0000-0000-000000000001")

(deftest window-title-test
  (is (= "Zone Pattern — Cue A1 \"Beams\"" (zone-pattern-dialog/window-title "Zone Pattern" [:cue u] [0 0] "Beams")))
  (is (= "Zone Pattern — Cue B3" (zone-pattern-dialog/window-title "Zone Pattern" [:cue u] [2 1] nil)))
  (is (= "Zone Pattern — Show \"Intro\"" (zone-pattern-dialog/window-title "Zone Pattern" [:show u] nil "Intro")))
  (is (= "Zone Pattern — Show \"Untitled\"" (zone-pattern-dialog/window-title "Zone Pattern" [:show u] nil nil)))
  (is (= "Reroute — Cue A1 \"Beams\"" (zone-pattern-dialog/window-title "Reroute" [:cue u] [0 0] "Beams"))))

(deftest step-grid-window-title-test
  (is (= "Step Grid — Cue A1 \"Beams\" · Zone pattern"
         (step-grid-editor/window-title {:domain :cue-zone-patterns :entity-key [:cue u]} [0 0] "Beams")))
  (is (= "Step Grid — Effects B3 · Zone pattern"
         (step-grid-editor/window-title {:domain :effect-chains :entity-key (tg/fid 2 1)} [2 1] "")))
  (is (= "Step Grid — Show \"Intro\" · Zone pattern"
         (step-grid-editor/window-title {:domain :cue-zone-patterns :entity-key [:show u]} nil "Intro")))
  (is (= "Step Grid — Show \"Untitled\" · Zone pattern"
         (step-grid-editor/window-title {:domain :cue-zone-patterns :entity-key [:show u]} nil nil))))
