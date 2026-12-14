(ns laser-show.views.zone-patterns-desc-test
  "Zone patterns as the views describe them for a state (test-support.desc):
   the cue editor's Pattern chip names the places in its styles, and the
   pattern pads show for a pattern stored anywhere. Choosing, playing and learning them is
   laser-show.ui-test.zone-patterns-test's."
  (:require [laser-show.test-support.grid :as tg] [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]))

(deftest footer-chip-menu-names-the-places-test
  (testing "the styles' lanes say Left and Right (zone maps removal Q1)"
    (let [state (desc/run (desc/starter-state) {:event/type :cue-chain/open-editor :col 0 :row 0})
          tree (desc/render (desc/context state) {:fx/type cue-editor/cue-chain-editor-dialog})]
      (is (= ["None" "Alternate   Left ⇄ Right" "Chase   across every laser" "Ping-pong   across every laser"
              "Random   across every laser" "Shift   Left → Right" "Swap   Left ⇄ Right (what's in them)" ""
              "Step grid…" "Edit pattern…"]
             (mapv #(str/trim (str/replace (str (:text %)) #"^✓ " "")) (:items (desc/by-id tree "pattern-chip-cue"))))))))

(deftest stored-pattern-shows-pads-without-running-test
  (let [s0 (desc/starter-state)
        nested {:active? true
                :items [{:id #uuid "00000000-0000-0000-0000-0000000000e1" :type :group :name "Outer"
                         :items [{:id #uuid "00000000-0000-0000-0000-0000000000e2" :type :group :name "Off" :enabled? false
                                  :items [(assoc (zone-patterns/preset-instance :chase :cell)
                                                 :id #uuid "00000000-0000-0000-0000-0000000000e3")
                                          {:id #uuid "00000000-0000-0000-0000-0000000000e4" :effect-id :scale :params {}}]}]}]}]
    (is (not (desc/visible? (desc/main-window s0 :grid) "pattern-strip")) "a new show: no pads")
    (testing "a pattern in a disabled group: the pattern pads"
      (let [s (assoc-in s0 [:chains :effect-chains [2 1]] nested)]
        (is (desc/visible? (desc/main-window s :grid) "pattern-strip"))
        (is (desc/visible? (desc/main-window s :perform) "pattern-row"))))
    (testing "removed: none"
      (is (not (desc/visible? (desc/main-window s0 :perform) "pattern-row"))))))

(deftest reroute-chip-says-what-it-moves-test
  (let [open (fn [state] (desc/by-id (desc/render (desc/context (desc/run state {:event/type :cue-chain/open-editor :col 0 :row 0}))
                                                  {:fx/type cue-editor/cue-chain-editor-dialog})
                                     "cue-reroute-chip"))
        s0 (desc/starter-state)
        with (fn [fx] (tg/assoc-cue-in s0 [0 0] [:zone-patterns] [fx]))
        rr {:id #uuid "00000000-0000-0000-0000-0000000000e5" :effect-id :reroute :enabled? true
            :params {:table {:auto/right :auto/even :auto/left :auto/odd}}}]
    (is (= "None" (:text (open s0))))
    (is (= {:event/type :zone-patterns/add-cue-reroute :cue-key (tg/ck 0 0)} (:on-action (open s0))) "none: a click adds one")
    (is (= "Left → Odd, Right → Even" (:text (open (with rr)))))
    (is (= {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key (tg/ck 0 0) :effect-id :reroute}}
           (:on-action (open (with rr))))
        "one: a click opens it")
    (is (= "None" (:text (open (with (assoc rr :enabled? false))))) "one that is off says None")
    (is (= "The cue's Reroute is off: its pictures stay in the places they're drawn into. Click to edit it."
           (get-in (open (with (assoc rr :enabled? false))) [:tooltip :text]))
        "and its tooltip says it is off")
    (is (= "Left → Odd" (:text (open (with (assoc-in rr [:params :table] {:group/gone :auto/right :auto/left :auto/odd})))))
        "an entry the stage drops isn't said")
    (is (= "nothing" (:text (open (with (assoc-in rr [:params :table] {:auto/left :auto/left}))))) "a table that moves nothing")))
