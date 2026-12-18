(ns laser-show.views.reroute-desc-test
  "A cue's Reroute as the views describe it for a state (test-support.desc):
   the cue editor's footer has no Pattern chip, and its Reroute chip says what
   it moves."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]))

(deftest footer-has-no-pattern-chip-test
  (testing "a cue's steps are its Target menu's: the footer has no Pattern chip"
    (let [state (desc/run (desc/starter-state) {:event/type :cue-chain/open-editor :col 0 :row 0})
          tree (desc/render (desc/context state) {:fx/type cue-editor/cue-chain-editor-dialog})]
      (is (nil? (desc/by-id tree "pattern-chip-cue")))
      (is (= {:event/type :target-steps/add :cue-key (tg/ck 0 0)}
             (:on-action (last (:items (desc/by-id tree "target-chip-cue")))))
          "the Target menu ends in Steps…"))))

(deftest reroute-chip-says-what-it-moves-test
  (let [open (fn [state] (desc/by-id (desc/render (desc/context (desc/run state {:event/type :cue-chain/open-editor :col 0 :row 0}))
                                                  {:fx/type cue-editor/cue-chain-editor-dialog})
                                     "cue-reroute-chip"))
        s0 (desc/starter-state)
        with (fn [fx] (tg/assoc-cue-in s0 [0 0] [:reroutes] [fx]))
        rr {:id #uuid "00000000-0000-0000-0000-0000000000e5" :effect-id :reroute :enabled? true
            :params {:table {:auto/right :auto/even :auto/left :auto/odd}}}]
    (is (= "None" (:text (open s0))))
    (is (= {:event/type :reroute/add-to-cue :cue-key (tg/ck 0 0)} (:on-action (open s0))) "none: a click adds one")
    (is (= "Left → Odd, Right → Even" (:text (open (with rr)))))
    (is (= {:event/type :ui/open-dialog :dialog-id :reroute-editor :data {:cue-key (tg/ck 0 0)}}
           (:on-action (open (with rr))))
        "one: a click opens it")
    (is (= "None" (:text (open (with (assoc rr :enabled? false))))) "one that is off says None")
    (is (= "The cue's Reroute is off: its pictures stay in the places they're drawn into. Click to edit it."
           (get-in (open (with (assoc rr :enabled? false))) [:tooltip :text]))
        "and its tooltip says it is off")
    (is (= "Left → Odd" (:text (open (with (assoc-in rr [:params :table] {:group/gone :auto/right :auto/left :auto/odd})))))
        "an entry the stage drops isn't said")
    (is (= "nothing" (:text (open (with (assoc-in rr [:params :table] {:auto/left :auto/left}))))) "a table that moves nothing")))
