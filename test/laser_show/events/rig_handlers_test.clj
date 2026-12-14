(ns laser-show.events.rig-handlers-test
  "The rig strip's events (plans/2026-11-19-zones/04@e842569c §6): moving a card,
   the middle laser and the split width. Undoable, never an unsaved change
   (the rig file saves itself, 09), and never an engine restart. And where
   the divider below the strip is left (13): UI state, for the session."
  (:require [laser-show.test-support.grid :as tg] [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers :as handlers]
            [laser-show.routing.rig :as rig]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.test-support.pipeline :as pipeline]))

(defn- rig-state []
  (assoc (domains/build-initial-state)
         :projectors {:a {:name "A" :host "10.0.0.1" :enabled? true :zone-groups []}
                      :b {:name "B" :host "10.0.0.2" :enabled? true :zone-groups []}
                      :c {:name "C" :host "10.0.0.3" :enabled? true :zone-groups []}}))

(defn- handle [state event]
  (:state (handlers/handle-event (assoc event :state state))))

(defn- order [state] (get-in state [:rig :order]))

(deftest move-before-and-after-a-card-test
  (let [s (rig-state)
        move #(order (handle s {:event/type :rig/move-projector :projector-id %1 :target %2 :side %3}))]
    (is (= [:c :a :b] (move :c :a :before)) "dropped on a card's left half: before it")
    (is (= [:b :a :c] (move :a :b :after)) "on its right half: after it")
    (is (= [:b :c :a] (move :a :c :after)))
    (is (= [:a :c :b] (move :b :c :after)))
    (testing "nothing to do: an unknown card or target, a card on itself, a bad side, or the place it has"
      (doseq [[id target side] [[:x :a :before] [:a :x :before] [:a :a :after] [:a :b :up] [:a :b :before] [:b :a :after]]]
        (is (= [] (move id target side)) (pr-str [id target side]))))))

(deftest first-move-writes-the-whole-order-test
  (let [s (handle (rig-state) {:event/type :rig/move-projector :projector-id :c :target :b :side :before})]
    (is (= [:a :c :b] (order s)) "every card's place is fixed, not only the moved one's")
    (is (= [:a :c :b :z] (rig/effective-order (order s) (assoc (:projectors s) :z {:host "10.0.0.0"})))
        "so a laser found later lands after the placed ones, though its IP comes first")))

(deftest nudge-at-the-ends-does-nothing-test
  (let [s (rig-state)
        nudge #(handle s {:event/type :rig/nudge-projector :projector-id %1 :delta %2})]
    (is (= [:b :a :c] (order (nudge :a 1))))
    (is (= [:a :c :b] (order (nudge :c -1))))
    (is (identical? s (nudge :a -1)) "at the left end")
    (is (identical? s (nudge :c 1)) "at the right end")
    (is (identical? s (nudge :x 1)) "an unknown card")
    (is (identical? s (nudge :a 0)))
    (is (identical? s (handle s {:event/type :rig/nudge-projector})) "called bare")))

(deftest set-middle-ignores-unknown-values-test
  (let [s (rig-state)]
    (doseq [m [:split :both :left :right :none]]
      (is (= m (get-in (handle s {:event/type :rig/set-middle :middle m}) [:rig :middle]))))
    (doseq [m [:sideways nil "both"]]
      (is (identical? s (handle s {:event/type :rig/set-middle :middle m})) (pr-str m)))))

(deftest split-width-is-clamped-test
  (let [s (rig-state)
        width #(get-in (handle s {:event/type :rig/set-split-width :split-width %}) [:rig :split-width])]
    (is (= 0.6 (width 0.6)))
    (is (= 0.5 (width 0.2)) "0.5 at least")
    (is (= 1.0 (width 1.4)) "1.0 at most")
    (is (= 0.75 (width 3/4)))
    (doseq [bad ["wide" ##NaN ##Inf ##-Inf nil]]
      (is (identical? s (handle s {:event/type :rig/set-split-width :split-width bad})) (pr-str bad)))))

(deftest split-width-drag-is-one-undo-step-test
  (let [dragged (reduce (fn [s [w t]] (:state (pipeline/event-effects s {:event/type :rig/set-split-width :split-width w :time t})))
                        (history/mark-clean (rig-state))
                        [[0.7 1000] [0.65 1100] [0.6 1200] [0.55 1300]])]
    (is (= 0.55 (get-in dragged [:rig :split-width])))
    (is (= ["Change Split Width"] (mapv :description (get-in dragged [:history :undo-stack])))
        "a drag of the slider is one step")
    (is (= 0.75 (get-in (:state (pipeline/event-effects dragged {:event/type :edit/undo})) [:rig :split-width])))))

(deftest reorder-is-undoable-and-saves-itself-test
  (let [clean (history/mark-clean (rig-state))
        moved (:state (pipeline/event-effects clean {:event/type :rig/move-projector :projector-id :c :target :a :side :before}))
        nudged (:state (pipeline/event-effects moved {:event/type :rig/nudge-projector :projector-id :c :delta 1}))
        undone (:state (pipeline/event-effects nudged {:event/type :edit/undo}))
        undone-twice (:state (pipeline/event-effects undone {:event/type :edit/undo}))]
    (is (false? (get-in moved [:project :dirty?])) "not an unsaved change: the rig file saves itself (zones plan ZR)")
    (is (= [:a :c :b] (order nudged)))
    (is (= ["Move Projector" "Move Projector"] (mapv :description (get-in nudged [:history :undo-stack]))))
    (is (= [:c :a :b] (order undone)))
    (is (= [] (order undone-twice)))
    (is (false? (get-in undone-twice [:project :dirty?])))
    (testing "the middle laser too"
      (is (= ["Change Middle Laser"]
             (mapv :description (get-in (:state (pipeline/event-effects clean {:event/type :rig/set-middle :middle :both}))
                                        [:history :undo-stack])))))))

(deftest reorder-requests-no-engine-refresh-test
  (let [streaming (assoc-in (rig-state) [:backend :streaming :running?] true)]
    (doseq [event [{:event/type :rig/move-projector :projector-id :c :target :a :side :before}
                   {:event/type :rig/nudge-projector :projector-id :a :delta 1}
                   {:event/type :rig/set-middle :middle :both}
                   {:event/type :rig/set-split-width :split-width 0.6}]]
      (let [effects (pipeline/event-effects streaming event)]
        (is (not= (:rig streaming) (get-in effects [:state :rig])) (str (:event/type event)))
        (is (nil? (:multi-engine/refresh effects))
            (str (:event/type event) ": the engines read the rig live, no restart"))))))

(deftest drop-marker-test
  (let [s (rig-state)
        over (handle s {:event/type :rig/drag-over :projector-id :b :side :after})]
    (is (= {:projector-id :b :side :after} (get-in over [:rig-ui :drop])) "the bar shows where the card would go")
    (is (nil? (get-in (handle over {:event/type :rig/drag-exit}) [:rig-ui :drop])))
    (is (nil? (get-in (handle over {:event/type :rig/move-projector :projector-id :a :target :b :side :after})
                      [:rig-ui :drop]))
        "a drop clears it")
    (is (identical? over (handle over {:event/type :rig/drag-over :projector-id :b :side :after})) "the same: no change")
    (is (empty? (get-in (pipeline/event-effects (history/mark-clean s) {:event/type :rig/drag-over :projector-id :b :side :after})
                        [:state :history :undo-stack]))
        "never an undo step")))

(deftest divider-is-kept-for-the-session-test
  (let [s (history/mark-clean (rig-state))
        effects (pipeline/event-effects s {:event/type :rig/set-divider :position 0.42})
        moved (:state effects)]
    (is (= 0.42 (get-in moved [:rig-ui :divider])) "where the divider between the strip and the inspector was left")
    (testing "a position outside 0-1, or none, changes nothing"
      (doseq [p [-0.1 1.5 nil "0.4"]]
        (is (nil? (get-in (handle s {:event/type :rig/set-divider :position p}) [:rig-ui :divider])) (pr-str p))))
    (testing "UI state: nothing to undo, nothing unsaved, not in a show's files or the rig file"
      (is (empty? (get-in moved [:history :undo-stack])))
      (is (false? (get-in moved [:project :dirty?])))
      (is (not-any? #(contains? % :rig-ui) (vals (persistent/project-files moved))))
      (is (not (contains? (rig-file/rig-document moved) :rig-ui)))
      (is (false? (rig-file/rig-changed? s moved)) "so the rig file isn't written"))
    (testing "for the session: opening a show keeps it"
      (is (= 0.42 (get-in (persistent/apply-loaded-project moved (persistent/project-files s) "/tmp/show.zip")
                          [:rig-ui :divider]))))))

(def ^:private show-hardware
  {:projectors {:a {:name "Laser A (show)" :host "10.0.0.1" :enabled? true :zone-groups [:graphics]
                    :stable-id [:host "10.0.0.1" 0] :safety {:limit [-0.8 -0.8 0.8 0.8] :blocked []}}
                :d {:name "Laser D" :host "10.0.0.4" :enabled? true :zone-groups [] :stable-id [:host "10.0.0.4" 0]}}
   :rig {:order [:d :a] :middle :both :split-width 0.75}})

(defn- asking-to-set-up
  [hardware]
  (-> (rig-state)
      (update :projectors update-vals #(assoc % :enabled? false))
      (assoc-in [:ui :dialogs :rig-report] {:open? true :mode :set-up :file "friday.zip"
                                            :hardware hardware :chains {} :pins {:a :a :d :d}})
      (history/mark-clean)))

(deftest set-up-is-one-undo-step-test
  (let [asked (assoc-in (asking-to-set-up show-hardware) [:rig-file :path] "/tmp/never-written/rig.edn")
        effects (pipeline/event-effects asked {:event/type :rig/set-up-from-show})
        s (:state effects)]
    (is (= "Laser A (show)" (get-in s [:projectors :a :name])))
    (is (contains? (:projectors s) :d) "Laser D comes into the rig")
    (is (= [:d :a] (get-in s [:rig :order])))
    (is (false? (get-in s [:ui :dialogs :rig-report :open?])) "the question closes")
    (is (= :report (get-in s [:ui :dialogs :rig-report :mode])) "and what doesn't fit is the report's from now on")
    (is (= ["Set Up Rig From Show"] (mapv :description (get-in s [:history :undo-stack]))) "one undo step")
    (is (false? (get-in s [:project :dirty?])) "the rig's: not an unsaved change")
    (is (some? (:rig/write effects)) "the rig file follows")
    (let [undone (:state (pipeline/event-effects s {:event/type :edit/undo}))]
      (is (= (:projectors asked) (:projectors undone)) "Undo takes it all back")))
  (testing "called bare, or with the question gone: nothing"
    (let [s (rig-state)]
      (is (identical? s (handle s {:event/type :rig/set-up-from-show}))))))

(deftest set-up-asks-before-widening-a-live-laser-test
  (let [live (-> (asking-to-set-up (assoc-in show-hardware [:projectors :a :safety] {:limit [-1.0 -1.0 1.0 1.0] :blocked []}))
                 (assoc-in [:projectors :a :enabled?] true)
                 (assoc-in [:projectors :a :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
                 (assoc-in [:backend :streaming :running?] true))
        asked (handle live {:event/type :rig/set-up-from-show})
        allow (get-in asked [:ui :dialogs :confirm :confirm-event])]
    (is (= (:projectors live) (:projectors asked)) "nothing changes yet")
    (is (= "Allow light in a larger area?" (get-in asked [:ui :dialogs :confirm :title])))
    (is (= {:event/type :rig/set-up-from-show :confirmed? true} (dissoc allow :review-id)))
    (is (some? (:review-id allow)) "a question of its own (follow-up N8)")
    (is (= [-1.0 -1.0 1.0 1.0] (get-in (handle asked allow) [:projectors :a :safety :limit]))
        "allowed, it applies")))

(deftest set-up-asks-before-unmarking-an-audience-laser-test
  (let [here (-> (asking-to-set-up (assoc-in show-hardware [:projectors :a :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []}))
                 (assoc-in [:projectors :a :enabled?] true)
                 (assoc-in [:projectors :a :tags] #{:crowd-scanning})
                 (assoc-in [:projectors :a :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []}))
        asked (handle here {:event/type :rig/set-up-from-show})]
    (is (= (:projectors here) (:projectors asked)) "nothing changes yet, streaming or not")
    (is (= "Set up rig from the show?" (get-in asked [:ui :dialogs :confirm :title])))
    (is (= "A no longer scans the audience, so vibes may send it All, Left, Right, Odd and Even cues."
           (get-in asked [:ui :dialogs :confirm :message])))
    (let [allowed (handle asked (get-in asked [:ui :dialogs :confirm :confirm-event]))]
      (is (= "Laser A (show)" (get-in allowed [:projectors :a :name])) "its Set up rig applies"))))

(deftest set-up-allows-only-the-zones-it-asked-about-test
  (let [live (-> (asking-to-set-up (assoc-in show-hardware [:projectors :a :safety] {:limit [-1.0 -1.0 1.0 1.0] :blocked []}))
                 (assoc-in [:projectors :a :enabled?] true)
                 (assoc-in [:projectors :a :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
                 (assoc-in [:backend :streaming :running?] true))
        run #(:state (pipeline/event-effects %1 %2))
        asked (run live {:event/type :rig/set-up-from-show})
        allow (get-in asked [:ui :dialogs :confirm :confirm-event])
        limit #(get-in % [:projectors :a :safety :limit])
        steps #(mapv :description (get-in % [:history :undo-stack]))]
    (testing "unchanged: the Allow applies, once"
      (let [allowed (run asked allow)]
        (is (= [-1.0 -1.0 1.0 1.0] (limit allowed)))
        (is (false? (get-in allowed [:ui :dialogs :confirm :open?])))
        (is (= ["Set Up Rig From Show"] (steps allowed)) "one undo step")
        (let [again (run allowed allow)]
          (is (= [(:projectors allowed) (steps allowed)] [(:projectors again) (steps again)]) "the same Allow again: nothing"))))
    (testing "Laser A's zone changed while it asks: refused, with its notice"
      (let [changed (run asked {:event/type :projectors/add-blocked-area :projector-id :a})
            refused (run changed allow)]
        (is (= 1 (count (get-in changed [:projectors :a :safety :blocked]))) "a smaller area, at once")
        (is (= (:projectors changed) (:projectors refused)) "nothing written")
        (is (false? (get-in refused [:ui :dialogs :confirm :open?])) "the question closes")
        (is (= "Safety zone changed; review the edit again" (get-in refused [:ui :notice :text])))))
    (testing "the show's zone for it changed while it asks: refused too"
      (let [changed (assoc-in asked [:ui :dialogs :rig-report :hardware :projectors :a :safety :limit] [-0.9 -0.9 0.9 0.9])
            refused (run changed allow)]
        (is (= [-0.5 -0.5 0.5 0.5] (limit refused)))
        (is (= "Safety zone changed; review the edit again" (get-in refused [:ui :notice :text])))))
    (testing ":confirmed? true alone is no permission: it asks"
      (let [again (run live {:event/type :rig/set-up-from-show :confirmed? true})]
        (is (= [-0.5 -0.5 0.5 0.5] (limit again)))
        (is (true? (get-in again [:ui :dialogs :confirm :open?])))))))

(defn- reporting
  []
  (-> (rig-state)
      (assoc-in [:projectors :a :zone-groups] [:group-gfx])
      (assoc-in [:projectors :a :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
      (assoc-in [:rig-file :group-copy] {:group-gfx {:id :group-gfx :name "Graphics" :color "#000000"}})
      (tg/set-cues {[0 0] {:items [] :target :graphics}
                                       [1 0] {:items [] :target :auto.laser/d}})
      (assoc-in [:ui :dialogs :rig-report] {:open? true :mode :report :file "friday.zip"
                                            :hardware show-hardware :chains {} :pins {:a :a :d :d}})
      (history/mark-clean)))

(deftest use-show-setup-asks-before-widening-a-live-laser-test
  (let [s (reporting)
        asked (handle s {:event/type :rig/request-use-show-setup :projector-id :a})]
    (is (= {:open? true :title "Replace A's safety zone with the show's?" :message "This changes where A can draw."
            :confirm-label "Replace" :confirm-event {:event/type :rig/use-show-setup :projector-id :a}}
           (select-keys (get-in asked [:ui :dialogs :confirm]) [:open? :title :message :confirm-label :confirm-event]))
        "Use the show's… asks first")
    (is (true? (get-in asked [:ui :dialogs :confirm :safety?])) "a question that lets light out: Enter cancels it")
    (testing "off the air, Replace applies: one undo step, never unsaved"
      (let [effects (pipeline/event-effects s {:event/type :rig/use-show-setup :projector-id :a})
            used (:state effects)]
        (is (= [-0.8 -0.8 0.8 0.8] (get-in used [:projectors :a :safety :limit])))
        (is (= ["Use Show's Setup"] (mapv :description (get-in used [:history :undo-stack]))))
        (is (false? (get-in used [:project :dirty?])))))
    (testing "while A outputs, the larger area asks again (Z1's rule, D-28), in a question of its own, and only
              its Allow applies"
      (let [live (assoc-in s [:backend :streaming :running?] true)
            again (handle live {:event/type :rig/use-show-setup :projector-id :a})
            allow (get-in again [:ui :dialogs :confirm :confirm-event])]
        (is (= [-0.5 -0.5 0.5 0.5] (get-in again [:projectors :a :safety :limit])) "nothing yet")
        (is (= "Allow light in a larger area?" (get-in again [:ui :dialogs :confirm :title])))
        (is (= {:event/type :rig/use-show-setup :confirmed? true} (dissoc allow :review-id)))
        (is (= [-0.8 -0.8 0.8 0.8] (get-in (handle again allow) [:projectors :a :safety :limit])))
        (is (= [-0.5 -0.5 0.5 0.5] (get-in (handle live {:event/type :rig/use-show-setup :projector-id :a :confirmed? true})
                                           [:projectors :a :safety :limit]))
            ":confirmed? true alone: no permission, it asks")
        (testing "; A's zone changed while it asks: refused, with its notice"
          (let [changed (:state (pipeline/event-effects again {:event/type :projectors/add-blocked-area :projector-id :a}))
                refused (:state (pipeline/event-effects changed allow))]
            (is (= (get-in changed [:projectors :a :safety]) (get-in refused [:projectors :a :safety])))
            (is (false? (get-in refused [:ui :dialogs :confirm :open?])))
            (is (= "Safety zone changed; review the edit again" (get-in refused [:ui :notice :text])))))))
    (testing "a shrinking zone on a live laser applies at once"
      (let [live (-> s
                     (assoc-in [:backend :streaming :running?] true)
                     (assoc-in [:projectors :a :safety] {:limit [-1.0 -1.0 1.0 1.0] :blocked []}))]
        (is (= [-0.8 -0.8 0.8 0.8] (get-in (handle live {:event/type :rig/use-show-setup :projector-id :a})
                                           [:projectors :a :safety :limit])))))
    (testing "a show's zone that can't be read is refused, and not even asked about"
      (let [bad (assoc-in s [:ui :dialogs :rig-report :hardware :projectors :a :safety] {:limit "x"})]
        (is (identical? bad (handle bad {:event/type :rig/request-use-show-setup :projector-id :a})))
        (is (identical? bad (handle bad {:event/type :rig/use-show-setup :projector-id :a :confirmed? true})))))))

(deftest report-buttons-test
  (let [s (reporting)
        run (fn [state event] (:state (pipeline/event-effects state event)))
        last-label #(:description (peek (get-in % [:history :undo-stack])))]
    (testing "Use this rig's \"Graphics\": the show's group on its lasers; the rig's"
      (let [adopted (run s {:event/type :rig/adopt-group :group-id :graphics :from :group-gfx})]
        (is (= [:group-gfx :graphics] (get-in adopted [:projectors :a :zone-groups])))
        (is (= "Use Rig's Group" (last-label adopted)))
        (is (false? (get-in adopted [:project :dirty?])))))
    (testing "Pin them to… and Send them to All: the show's, unsaved"
      (let [repinned (run s {:event/type :rig/repin :from :auto.laser/d :to :auto.laser/b})]
        (is (= :auto.laser/b (get-in repinned (tg/cue-path repinned [1 0] :target))))
        (is (= "Re-pin References" (last-label repinned)))
        (is (true? (get-in repinned [:project :dirty?]))))
      (is (= :all (get-in (run s {:event/type :rig/repin :from :auto.laser/d :to :all}) (tg/cue-path (run s {:event/type :rig/repin :from :auto.laser/d :to :all}) [1 0] :target)))))
    (testing "Add them to this show"
      (let [added (run s {:event/type :rig/add-groups-to-show :group-ids [:group-gfx]})]
        (is (= "Graphics" (get-in added [:zone-groups :group-gfx :name])))
        (is (= "Add Rig's Groups" (last-label added)))
        (is (true? (get-in added [:project :dirty?])))))
    (testing "Import 1 new laser…: Laser D comes in, and its cue reaches it"
      (let [imported (run s {:event/type :rig/import-new-lasers})]
        (is (= "Laser D" (get-in imported [:projectors :d :name])))
        (is (= (get-in s [:projectors :a]) (get-in imported [:projectors :a])) "Laser A is left as it is")
        (is (= "Import Lasers" (last-label imported)))))
    (testing "Choose lasers…: the report closes and the group opens in its tab"
      (let [chosen (run s {:event/type :rig/choose-lasers :group-id :graphics})]
        (is (false? (get-in chosen [:ui :dialogs :rig-report :open?])))
        (is (= [:zones :graphics] [(get-in chosen [:ui :active-tab]) (get-in chosen [:zone-group-ui :selected-group])]))))
    (testing "What doesn't fit (n) reopens it"
      (let [closed (assoc-in s [:ui :dialogs :rig-report :open?] false)]
        (is (= {:open? true :mode :report} (select-keys (get-in (run closed {:event/type :rig/open-report}) [:ui :dialogs :rig-report]) [:open? :mode])))
        (is (= :set-up (get-in (run (update closed :projectors update-vals #(assoc % :enabled? false)) {:event/type :rig/open-report})
                               [:ui :dialogs :rig-report :mode]))
            "on a rig with no laser on, as the set-up question")))
    (testing "called bare, every button does nothing"
      (let [bare (rig-state)]
        (doseq [type [:rig/adopt-group :rig/repin :rig/add-groups-to-show :rig/import-new-lasers :rig/use-show-setup
                      :rig/request-use-show-setup :rig/open-report :rig/choose-lasers]]
          (is (identical? bare (handle bare {:event/type type})) (str type)))))))

(deftest repin-patterns-is-one-show-edit-test
  (let [hardware {:projectors {:gone {:name "Balcony" :host "10.0.0.66" :enabled? true :zone-groups []
                                      :stable-id [:host "10.0.0.66" 0]}}
                  :rig {:order [:gone]}}
        pattern {:id "zp" :effect-id :zone-pattern :enabled? true
                 :params {:zones [:auto/even :auto.laser/gone]}
                 :keyframe-modulator {:enabled? true :keyframes [{:position 0.0 :params {:steps [[:auto/center] [:auto.laser/gone] []]}}]}}
        s (-> (rig-state)
              (assoc-in [:chains :effect-chains [2 1]] {:active? false :items [pattern]})
              (assoc-in [:rig-file :path] "/tmp/never-written/rig.edn")
              (assoc-in [:ui :dialogs :rig-report] {:open? true :mode :report :file "friday.zip"
                                                    :hardware hardware :chains {} :pins {:gone :gone}})
              (history/mark-clean))
        missing #(:missing-pins (rig-file/match-report % hardware {}))
        fields (fn [st] [(get-in st [:chains :effect-chains [2 1] :items 0 :params])
                         (get-in st [:chains :effect-chains [2 1] :items 0 :keyframe-modulator :keyframes 0 :params])])
        effects (pipeline/event-effects s {:event/type :rig/repin :from :auto.laser/gone :to :auto.laser/b})
        repinned (:state effects)
        undone (:state (pipeline/event-effects repinned {:event/type :edit/undo}))
        redone (:state (pipeline/event-effects undone {:event/type :edit/redo}))]
    (is (= [{:ref :auto.laser/gone :name "Balcony" :cues 0 :effect-cells 1}] (missing s)))
    (testing "Pin it to… B: the lane and the keyframe, in one undo step, an unsaved show edit and no rig write"
      (is (= [{:zones [:auto/even :auto.laser/b]} {:steps [[:auto/center] [:auto.laser/b] []]}] (fields repinned)))
      (is (empty? (missing repinned)) "the row goes")
      (is (= ["Re-pin References"] (mapv :description (get-in repinned [:history :undo-stack]))))
      (is (true? (get-in repinned [:project :dirty?])))
      (is (nil? (:rig/write effects)))
      (is (false? (get-in repinned [:chains :effect-chains [2 1] :active?])) "the cell stays off"))
    (testing "Undo: the fields and the row as they were, and clean"
      (is (= (fields s) (fields undone)))
      (is (= (missing s) (missing undone)))
      (is (false? (get-in undone [:project :dirty?]))))
    (testing "Redo: repaired again"
      (is (= (fields repinned) (fields redone)))
      (is (empty? (missing redone)))
      (is (true? (get-in redone [:project :dirty?]))))))

(defn- run-through
  [state event]
  (let [effects (pipeline/event-effects state event)]
    (if-let [next-event (:dispatch effects)]
      (run-through (or (:state effects) state) next-event)
      effects)))

(deftest forget-is-z0s-remove-test
  (let [s (-> (rig-state)
              (assoc-in [:projectors :c :enabled?] false)
              (assoc-in [:projectors :c :name] "10.0.0.3 #1")
              (assoc-in [:chains :projector-effects :c] {:items [{:effect-id :rgb-curves}]})
              (assoc-in [:rig :order] [:a :c :b])
              (assoc-in [:rig-file :path] "/tmp/never-written/rig.edn")
              (history/mark-clean))
        asked (handle s {:event/type :rig/request-forget :projector-id :c})
        forgotten (run-through s {:event/type :rig/forget-projector :projector-id :c})
        removed (run-through s {:event/type :projectors/remove :projector-id :c})
        without-history #(dissoc % :history)]
    (is (= {:open? true :title "Forget 10.0.0.3 #1?"
            :message "Its calibration and safety zone leave the rig. A scan that finds it again adds it as a new laser."
            :confirm-label "Forget" :danger? true :confirm-event {:event/type :rig/forget-projector :projector-id :c}}
           (get-in asked [:ui :dialogs :confirm]))
        "a disabled card's menu asks first, in the rig's words")
    (is (= (without-history (:state removed)) (without-history (:state forgotten))) "the same state as Z0's remove")
    (is (not (contains? (get-in forgotten [:state :projectors]) :c)))
    (is (= [:a :b] (get-in forgotten [:state :rig :order])) "its place in the order goes too")
    (is (= ["Forget Laser"] (mapv :description (get-in forgotten [:state :history :undo-stack]))) "one undo step")
    (is (false? (get-in forgotten [:state :project :dirty?])) "the rig's: not unsaved")
    (is (some? (:rig/write forgotten)) "and the rig file follows")
    (testing "with cues pinned to it, the same choice Z2's remove gives (04 S-13)"
      (let [pinned (tg/with-cue s [0 0] {:items [] :target :auto.laser/c})
            asked (get-in (handle pinned {:event/type :rig/request-forget :projector-id :c}) [:ui :dialogs :confirm])]
        (is (= {:key :retarget-to :label "Replace references with:"} (select-keys (:choice asked) [:key :label])))
        (is (= :keep (:choice-value asked)))
        (is (= "Its calibration and safety zone leave the rig. A scan that finds it again adds it as a new laser. 1 cue is pinned to it."
               (:message asked)))
        (is (= :auto.laser/b (get-in (:state (run-through pinned {:event/type :rig/forget-projector :projector-id :c :retarget-to :auto.laser/b})) (tg/cue-path (:state (run-through pinned {:event/type :rig/forget-projector :projector-id :c :retarget-to :auto.laser/b})) [0 0] :target))))))
    (testing "called bare, or for a laser that isn't there: nothing"
      (let [bare (rig-state)]
        (is (identical? bare (handle bare {:event/type :rig/request-forget})))
        (is (= {:state bare} (handlers/handle-event {:event/type :rig/forget-projector :state bare})))))))

(deftest import-says-what-came-in-off-test
  (let [imported (:state (pipeline/event-effects (reporting) {:event/type :rig/import-new-lasers}))]
    (is (false? (get-in imported [:projectors :d :enabled?])) "it comes in off")
    (is (= "Imported Laser D from friday.zip, off." (get-in imported [:ui :notice :text])))
    (is (= :info (get-in imported [:ui :notice :level])))))

(deftest toggle-check-opens-and-closes-the-list-test
  (let [opened (pipeline/run-event (rig-state) {:event/type :rig/toggle-check})]
    (is (true? (get-in opened [:rig-ui :check-open?])))
    (is (false? (get-in (pipeline/run-event opened {:event/type :rig/toggle-check}) [:rig-ui :check-open?])))
    (is (= 0 (pipeline/undo-depth opened)) "UI state: no undo step")
    (is (false? (get-in opened [:project :dirty?])))))
