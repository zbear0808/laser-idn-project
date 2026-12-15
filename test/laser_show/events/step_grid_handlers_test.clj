(ns laser-show.events.step-grid-handlers-test
  "A cue's steps and the steps window's events through the real pipeline: each
   edit is one undo step (a drag too), an edit of a cue the window doesn't show,
   or one without steps, does nothing, and nothing of an ended press reaches a
   later one. Steps… adds steps from the cue's target, Remove steps takes them
   away, and a target set takes their place."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.pipeline :as pipeline]))

(defn- fresh
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-effects)
      (assoc-in [:timing :bpm] 120.0)
      (history/mark-clean)))

(def ^:private A :group/a)
(def ^:private B :group/b)
(def ^:private C :group/c)

(def ^:private a1 [0 0])
(def ^:private b1 [1 0])

(defn- steps-of
  [steps & {:as more}]
  (merge {:rows [A B C] :steps steps :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own} more))

(defn- with-steps
  ([] (with-steps [[] [] [] []]))
  ([steps]
   (-> (fresh)
       (assoc-in [:chains :cue-chains a1 :target-steps] (steps-of steps))
       (assoc-in [:chains :cue-chains b1 :target-steps] (steps-of steps))
       (history/mark-clean))))

(def ^:private session
  #uuid "00000000-0000-0000-0000-0000000016f0")

(defn- open
  ([state k] (open state k session))
  ([state k editor-id]
   (pipeline/run-event state {:event/type :step-grid/open :cue-key k :editor-id editor-id})))

(def ^:private g1 #uuid "00000000-0000-0000-0000-0000000016f1")
(def ^:private g2 #uuid "00000000-0000-0000-0000-0000000016f2")
(def ^:private g3 #uuid "00000000-0000-0000-0000-0000000016f3")

(defn- stroke
  ([type k id] {:event/type type :editor-id session :cue-key k :history/gesture-id id})
  ([type k id [row step]] (assoc (stroke type k id) :row row :step step)))

(defn- press [state k id cell] (pipeline/run-event state (stroke :step-grid/paint-start k id cell)))
(defn- drag-to [state k id cell] (pipeline/run-event state (stroke :step-grid/paint k id cell)))
(defn- release [state k id] (pipeline/run-event state (stroke :step-grid/paint-end k id)))

(defn- cue-path [k] (if (= :show (first k)) [:chains :shows (second k)] [:chains :cue-chains k]))

(defn- ts-at [state k] (get-in state (conj (cue-path k) :target-steps)))

(defn- steps-at [state k] (:steps (ts-at state k)))

(defn- undo-label [state] (history/undo-label (:history state)))

(defn- dialog [state] (get-in state [:ui :dialogs :step-grid-editor]))

(deftest toggle-is-one-undo-step-test
  (let [s0 (open (with-steps) a1)
        s (pipeline/run-event s0 {:event/type :step-grid/toggle :cue-key a1 :row A :step 1})]
    (is (= [[] [A] [] []] (steps-at s a1)))
    (is (= 1 (pipeline/undo-depth s)))
    (is (= "Edit Step Grid" (undo-label s)))
    (is (true? (get-in s [:project :dirty?])) "unsaved")
    (is (= [[] [] [] []] (steps-at (pipeline/run-event s {:event/type :edit/undo}) a1)) "undo puts it back")
    (testing "a row by its index, as the cursor names it"
      (is (= [[] [] [C] []] (steps-at (pipeline/run-event s0 {:event/type :step-grid/toggle :cue-key a1 :row 2 :step 2}) a1))))
    (testing "Space or Enter: the cell under the cursor"
      (let [s (-> s0
                  (pipeline/run-event {:event/type :step-grid/cursor :cue-key a1 :row 1 :step 3})
                  (pipeline/run-event {:event/type :step-grid/toggle :cue-key a1}))]
        (is (= [[] [] [] [B]] (steps-at s a1)))
        (is (= 1 (pipeline/undo-depth s)) "opening the window and moving the cursor are no undo steps")))
    (testing "outside the grid: nothing, and no undo step"
      (let [s (pipeline/run-event s0 {:event/type :step-grid/toggle :cue-key a1 :row A :step 9})]
        (is (= (steps-at s0 a1) (steps-at s a1)))
        (is (= 0 (pipeline/undo-depth s)))))))

(deftest drag-paint-is-one-undo-step-test
  (let [s0 (open (with-steps (vec (repeat 8 []))) a1)
        pressed (press s0 a1 g1 [0 1])
        dragged (-> pressed
                    (drag-to a1 g1 [0 4])
                    (drag-to a1 g1 [0 5]))]
    (testing "pressing an unlit cell lights it, and every cell the drag crosses (Z6-Q3 A)"
      (is (= [[] [A] [A] [A] [A] [A] [] []] (steps-at dragged a1)) "steps 1 to 5 of row A, the jump from 1 to 4 too")
      (is (= g1 (history/gesture-id (:history dragged))) "one transaction, the press's, while the button is down"))
    (testing "the press's cell again, or its start again: no effect at all (a queued duplicate)"
      (is (= {} (pipeline/event-effects dragged (stroke :step-grid/paint a1 g1 [0 5]))))
      (is (= {} (pipeline/event-effects pressed (stroke :step-grid/paint-start a1 g1 [0 1])))))
    (let [released (release dragged a1 g1)]
      (is (nil? (get-in released [:history :transaction])))
      (is (= 1 (pipeline/undo-depth released)) "one drag, one undo step")
      (is (= "Edit Step Grid" (undo-label released)))
      (is (true? (get-in released [:project :dirty?])))
      (is (= (vec (repeat 8 [])) (steps-at (pipeline/run-event released {:event/type :edit/undo}) a1)) "undo reverts the whole drag")
      (is (= released (release released a1 g1)) "a second end does nothing")
      (testing "pressing a lit cell clears it, and every cell crossed"
        (let [cleared (-> released
                          (press a1 g2 [0 2])
                          (drag-to a1 g2 [0 4])
                          (release a1 g2))]
          (is (= [[] [A] [] [] [] [A] [] []] (steps-at cleared a1)))
          (is (= 2 (pipeline/undo-depth cleared))))))
    (testing "a press outside the grid paints nothing (the body sends none: it only presses a cell)"
      (is (= {} (pipeline/event-effects s0 (stroke :step-grid/paint-start a1 g1 [0 8]))) "past step 8")
      (is (= {} (pipeline/event-effects s0 (stroke :step-grid/paint-start a1 g1 [3 1]))) "below the rows"))
    (testing "a drag or an end with no press before it does nothing"
      (is (= {} (pipeline/event-effects s0 (stroke :step-grid/paint a1 g1 [0 2]))))
      (is (= {} (pipeline/event-effects s0 (stroke :step-grid/paint-end a1 g1)))))
    (testing "nor a press without its id, or from another session of the window"
      (is (= {} (pipeline/event-effects s0 (dissoc (stroke :step-grid/paint-start a1 g1 [0 1]) :history/gesture-id))))
      (is (= {} (pipeline/event-effects s0 (assoc (stroke :step-grid/paint-start a1 g1 [0 1]) :editor-id (random-uuid))))))))

(deftest edits-reach-only-the-shown-cue-test
  (let [s0 (open (with-steps [[A] [] [B] []]) a1)
        step (fn [event] (pipeline/run-event s0 (assoc event :cue-key a1)))]
    (is (= [[A] [A] [B] []] (steps-at (step {:event/type :step-grid/toggle :row A :step 1}) a1)))
    (is (= [[A] [] [B] [] [] [] [] []] (steps-at (step {:event/type :step-grid/set-length :n 8}) a1)))
    (is (= [A B C :auto/left] (:rows (ts-at (step {:event/type :step-grid/add-row}) a1))) "+ Row: Left, the first of Left, Right and the lasers not a row")
    (is (= [[] [] [] []] (steps-at (step {:event/type :step-grid/clear}) a1)))
    (is (= [[] [A] [] [B]] (steps-at (step {:event/type :step-grid/rotate :by 1}) a1)))
    (is (= (steps-at s0 b1) (steps-at (step {:event/type :step-grid/clear}) b1)) "the other cue's steps stay")
    (testing "an edit of a cue the window doesn't show: nothing"
      (doseq [event [{:event/type :step-grid/toggle :cue-key b1 :row A :step 1}
                     {:event/type :step-grid/clear :cue-key b1}
                     {:event/type :step-grid/set-setting :cue-key b1 :param-key :rate :value 4.0}
                     {:event/type :step-grid/cursor :cue-key b1 :move [0 1]}]]
        (let [s (pipeline/run-event s0 event)]
          (is (= (:chains s0) (:chains s)) (str (:event/type event)))
          (is (= (dialog s0) (dialog s)) (str (:event/type event)))
          (is (= 0 (pipeline/undo-depth s))))))))

(deftest row-and-step-menus-test
  (let [s0 (open (with-steps [[A B] [B] [A C] []]) a1)
        edit #(pipeline/run-event s0 (assoc % :cue-key a1))]
    (is (= [A B C :graphics] (:rows (ts-at (edit {:event/type :step-grid/add-row :ref :graphics}) a1))))
    (is (= [A B C] (:rows (ts-at (edit {:event/type :step-grid/add-row :ref A}) a1))) "a row twice: refused")
    (is (= [[B] [B] [C] []] (steps-at (edit {:event/type :step-grid/remove-row :row A}) a1)))
    (is (= [[:group/d B] [B] [:group/d C] []] (steps-at (edit {:event/type :step-grid/set-row :row 0 :ref :group/d}) a1)) "Change ▸")
    (is (= [B A C] (:rows (ts-at (edit {:event/type :step-grid/move-row :row A :delta 1}) a1))) "Move down")
    (is (= [[A B] [A B] [A C] [A]] (steps-at (edit {:event/type :step-grid/fill-row :row A :every 1}) a1)) "Fill every step")
    (is (= [[A B] [B] [A C] []] (steps-at (edit {:event/type :step-grid/fill-row :row A :every 2}) a1)) "Every 2nd")
    (is (= [[B] [B] [C] []] (steps-at (edit {:event/type :step-grid/clear-row :row A}) a1)) "Clear row")
    (is (= [[A B] [] [A C] []] (steps-at (edit {:event/type :step-grid/clear-step :step 1}) a1)) "Clear step")
    (is (= [[A B] [A B C] [A C] []] (steps-at (edit {:event/type :step-grid/fill-step :step 1}) a1)) "Light every row")
    (doseq [s [(edit {:event/type :step-grid/remove-row :row A}) (edit {:event/type :step-grid/fill-step :step 1})]]
      (is (= "Edit Step Grid" (undo-label s))))))

(deftest open-shows-the-cues-steps-test
  (let [s0 (with-steps [[A] [] [B] []])
        s (open s0 a1)]
    (is (= {:open? true :cue-key a1 :editor-id session :cursor [0 0]} (dialog s)))
    (is (= (:chains s0) (:chains s)) "opening edits nothing")
    (is (= 0 (pipeline/undo-depth s)))
    (testing "a cue without steps, or no cue: the window doesn't open"
      (doseq [[why k] [["no steps" [2 0]] ["no cue" [7 7]] ["no show" [:show #uuid "6f1c0000-0000-0000-0000-000000000009"]] ["nil" nil]]]
        (let [s (pipeline/run-event (fresh) {:event/type :step-grid/open :cue-key k})]
          (is (not (:open? (dialog s))) why))))
    (testing "opening the same cue again keeps the cursor, another starts at the top-left"
      (let [moved (pipeline/run-event s {:event/type :step-grid/cursor :cue-key a1 :move [1 2]})]
        (is (= [1 2] (:cursor (dialog (open moved a1)))))
        (is (= [0 0] (:cursor (dialog (open moved b1)))))))))

(def ^:private show-id #uuid "6f1c0000-0000-0000-0000-000000000001")
(def ^:private show-key [:show show-id])

(deftest add-steps-seeds-from-the-target-test
  (let [alternate (fn [rows] (vec (take 8 (cycle (if (= 3 (count rows))
                                                   [[(first rows) (nth rows 2)] [(second rows)]]
                                                   [[(first rows)] [(second rows)]])))))]
    (testing "a cue whose target names 2 or more refs: they are the rows"
      (let [s0 (-> (fresh) (assoc-in [:chains :cue-chains a1 :target] [:auto/left :auto/right :graphics]) (history/mark-clean))
            s (pipeline/run-event s0 {:event/type :target-steps/add :cue-key a1})
            ts (ts-at s a1)]
        (is (= [:graphics :auto/left :auto/right] (:rows ts)) "in the target's normal order")
        (is (= (alternate [:graphics :auto/left :auto/right]) (:steps ts)) "8 steps of Alternate")
        (is (= 2.0 (:rate ts)))
        (is (= [0.0 :clock :cue :own] ((juxt :offset :step-on :clock :restart-on) ts)))
        (is (not (contains? (get-in s [:chains :cue-chains a1]) :target)) ":target gone (invariant 1)")
        (is (= "Add Steps" (undo-label s)))
        (is (= 1 (pipeline/undo-depth s)))
        (is (= {:open? true :cue-key a1 :cursor [0 0]} (select-keys (dialog s) [:open? :cue-key :cursor])) "the window opens on them")
        (is (uuid? (:editor-id (dialog s))))
        (let [undone (pipeline/run-event s {:event/type :edit/undo})]
          (is (nil? (ts-at undone a1)) "undo takes them away")
          (is (= [:auto/left :auto/right :graphics] (get-in undone [:chains :cue-chains a1 :target])) "and gives the target back")
          (is (false? (get-in undone [:project :dirty?]))))))
    (doseq [[why t] [["no target" nil] ["one ref" :graphics]]]
      (testing (str why ": Left and Right (target-steps/defaults)")
        (let [s0 (cond-> (fresh) t (assoc-in [:chains :cue-chains a1 :target] t))
              s (pipeline/run-event s0 {:event/type :target-steps/add :cue-key a1})
              ts (ts-at s a1)]
          (is (= [:auto/left :auto/right] (:rows ts)))
          (is (= (alternate [:auto/left :auto/right]) (:steps ts)))
          (is (= 2.0 (:rate ts)))
          (is (not (contains? (get-in s [:chains :cue-chains a1]) :target))))))
    (testing "a show: the same, on the show"
      (let [s0 (-> (fresh) (assoc-in [:chains :shows show-id] {:editor-type :timeline :items [] :target [:auto/left :auto/right]}))
            s (pipeline/run-event s0 {:event/type :target-steps/add :cue-key show-key})]
        (is (= [:auto/left :auto/right] (:rows (ts-at s show-key))))
        (is (not (contains? (get-in s [:chains :shows show-id]) :target)))
        (is (= show-key (:cue-key (dialog s))))
        (is (= (:cue-chains (:chains s0)) (:cue-chains (:chains s))) "only the show changes")))
    (testing "a cue with steps already: they stay, and the window opens on them"
      (let [s0 (with-steps [[A] [B]])
            s (pipeline/run-event s0 {:event/type :target-steps/add :cue-key a1})]
        (is (= (:chains s0) (:chains s)))
        (is (= a1 (:cue-key (dialog s))))
        (is (= 0 (pipeline/undo-depth s)))))
    (testing "no cue there, or the show lock on: nothing"
      (doseq [[why state k] [["no cue" (fresh) [7 7]]
                             ["no show" (fresh) [:show #uuid "6f1c0000-0000-0000-0000-000000000002"]]
                             ["locked" (assoc-in (fresh) [:ui :show-lock?] true) a1]]]
        (let [s (pipeline/run-event state {:event/type :target-steps/add :cue-key k})]
          (is (= (:chains state) (:chains s)) why)
          (is (not (:open? (dialog s))) why))))))

(deftest remove-steps-goes-back-to-inherit-test
  (let [s0 (open (with-steps [[A] [B]]) a1)
        s (pipeline/run-event s0 {:event/type :target-steps/remove :cue-key a1})]
    (is (nil? (ts-at s a1)))
    (is (not (contains? (get-in s [:chains :cue-chains a1]) :target)) "it inherits")
    (is (= "Remove Steps" (undo-label s)))
    (is (false? (:open? (dialog s))) "the window on them closes")
    (is (= (ts-at s0 b1) (ts-at s b1)) "another cue's steps stay")
    (is (= (steps-at s0 a1) (steps-at (pipeline/run-event s {:event/type :edit/undo}) a1)) "undo brings them back")
    (testing "the window on another cue stays open"
      (let [s (pipeline/run-event (open s0 b1) {:event/type :target-steps/remove :cue-key a1})]
        (is (= b1 (:cue-key (dialog s))))
        (is (true? (:open? (dialog s))))))
    (testing "a cue without steps: nothing"
      (let [s (pipeline/run-event s0 {:event/type :target-steps/remove :cue-key [2 0]})]
        (is (= (:chains s0) (:chains s)))
        (is (= 0 (pipeline/undo-depth s)))))))

(deftest setting-a-target-removes-steps-test
  (testing "a grid cue's Target menu pick"
    (doseq [t [:inherit :all :auto/left [:auto/left :graphics]]]
      (let [s (pipeline/run-event (open (with-steps [[A] [B]]) a1) {:event/type :cue-chain/set-target :col 0 :row 0 :target t})]
        (is (nil? (ts-at s a1)) (str t))
        (is (= "Change Cue Target" (undo-label s)) (str t)))))
  (testing "a show's"
    (let [s0 (-> (fresh) (assoc-in [:chains :shows show-id] {:editor-type :timeline :items [] :target-steps (steps-of [[A] [B]])}))
          s (pipeline/run-event s0 {:event/type :timeline/set-cue-target :show-id show-id :target :auto/left})]
      (is (nil? (ts-at s show-key)))
      (is (= :auto/left (get-in s [:chains :shows show-id :target])))))
  (testing "and the window's edits then do nothing"
    (let [s (pipeline/run-event (open (with-steps [[A] [B]]) a1) {:event/type :cue-chain/set-target :col 0 :row 0 :target :all})
          toggled (pipeline/run-event s {:event/type :step-grid/toggle :cue-key a1 :row A :step 1})]
      (is (= (:chains s) (:chains toggled)))
      (is (nil? (ts-at toggled a1)) "no steps made"))))

(deftest set-setting-reads-finite-test
  (let [s0 (open (with-steps [[A] [B]]) a1)
        put! (fn [k v] (pipeline/run-event s0 {:event/type :step-grid/set-setting :cue-key a1 :param-key k :value v}))
        setting (fn [s k] (get (ts-at s a1) k))]
    (testing "Rate and Offset: finite, clamped to −8..8 and −64..64"
      (is (= 4.0 (setting (put! :rate 4.0) :rate)))
      (is (= -1.5 (setting (put! :rate -1.5) :rate)))
      (is (= 8.0 (setting (put! :rate 99) :rate)))
      (is (= -8.0 (setting (put! :rate -20.0) :rate)))
      (is (= 3.0 (setting (put! :offset 3) :offset)))
      (is (= 64.0 (setting (put! :offset 1000.0) :offset)))
      (is (= -64.0 (setting (put! :offset -65.0) :offset))))
    (testing "not a finite number: nothing, and no undo step"
      (doseq [[k v] [[:rate ##NaN] [:rate ##Inf] [:rate "x"] [:rate nil] [:offset ##-Inf] [:offset "1"] [:offset :fast]]]
        (let [s (put! k v)]
          (is (= (:chains s0) (:chains s)) (pr-str k v))
          (is (= 0 (pipeline/undo-depth s)) (pr-str k v)))))
    (testing "the choices: one of theirs, else nothing"
      (is (= :hit (setting (put! :step-on :hit) :step-on)))
      (is (= :global (setting (put! :clock :global) :clock)))
      (is (= :accent (setting (put! :restart-on :accent) :restart-on)))
      (doseq [[k v] [[:step-on :sometimes] [:clock :cue-ish] [:restart-on "hit"] [:step-on nil]]]
        (is (= (:chains s0) (:chains (put! k v))) (pr-str k v))))
    (testing "no other key"
      (is (= (:chains s0) (:chains (put! :rows [A]))))
      (is (= (:chains s0) (:chains (put! :steps [])))))
    (testing "a control's value comes as :fx/event (a slider, a choice) or :text (the number field)"
      (is (= 3.0 (setting (pipeline/run-event s0 {:event/type :step-grid/set-setting :cue-key a1 :param-key :rate :fx/event 3.0}) :rate)))
      (is (= -2.5 (setting (pipeline/run-event s0 {:event/type :step-grid/set-setting :cue-key a1 :param-key :offset :text " -2.5 "}) :offset)))
      (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :step-grid/set-setting :cue-key a1 :param-key :offset :text "NaN"})))))
    (testing "each is one undo step"
      (let [s (put! :rate 4.0)]
        (is (= "Edit Step Grid" (undo-label s)))
        (is (= 2.0 (setting (pipeline/run-event s {:event/type :edit/undo}) :rate)))))
    (testing "the show lock refuses it"
      (let [locked (assoc-in s0 [:ui :show-lock?] true)
            s (pipeline/run-event locked {:event/type :step-grid/set-setting :cue-key a1 :param-key :rate :value 4.0})]
        (is (= (:chains locked) (:chains s)))
        (is (= "Edit Step Grid refused" (get-in s [:ui :show-lock-notice :text])))))))

(deftest step-grid-on-a-show-test
  (let [s0 (-> (fresh)
               (assoc-in [:chains :shows show-id] {:editor-type :timeline :items [] :target-steps (steps-of [[] [] []])})
               (history/mark-clean))
        s (open s0 show-key)
        toggled (pipeline/run-event s {:event/type :step-grid/toggle :cue-key show-key :row 0 :step 1})]
    (is (= show-key (:cue-key (dialog s))))
    (is (= [[] [A] []] (steps-at toggled show-key)) "an edit reaches the show's steps")
    (is (= "Edit Step Grid" (undo-label toggled)))
    (is (= (:cue-chains (:chains s0)) (:cue-chains (:chains toggled))) "only the show changes")))

(deftest start-from-is-one-undo-step-test
  (let [opened #(open (with-steps) a1)
        s0 (pipeline/run-event (opened) {:event/type :step-grid/set-length :cue-key a1 :n 16})
        s (pipeline/run-event s0 {:event/type :step-grid/start-from :cue-key a1 :style :chase})]
    (is (= (vec (take 16 (cycle [[A] [B] [C]]))) (steps-at s a1)) "the grid's length of Chase over its rows")
    (is (= (inc (pipeline/undo-depth s0)) (pipeline/undo-depth s)))
    (is (= "Edit Step Grid" (undo-label s)))
    (is (= (steps-at s0 a1) (steps-at (pipeline/run-event s {:event/type :edit/undo}) a1)))
    (is (= [[B] [A C] [B] [A C]] (steps-at (pipeline/run-event (opened) {:event/type :step-grid/start-from :cue-key a1 :style :center-out}) a1)))
    (is (= (vec (repeat 4 [A B C])) (steps-at (pipeline/run-event (opened) {:event/type :step-grid/start-from :cue-key a1 :style :all-on}) a1)))
    (is (= [[] [] [] []] (steps-at (pipeline/run-event (opened) {:event/type :step-grid/start-from :cue-key a1 :style :swap}) a1))
        "not a starting point: nothing")))

(deftest paste-from-another-cue-test
  (let [s0 (-> (with-steps)
               (assoc-in [:chains :cue-chains b1 :target-steps] (steps-of [[C] [A C] [] [B] [A]] :rows [C A :graphics]))
               (history/mark-clean)
               (open b1))
        copy-effects (pipeline/event-effects s0 {:event/type :step-grid/copy :cue-key b1})
        copied (pipeline/run-event s0 {:event/type :step-grid/copy :cue-key b1})]
    (is (= {:type :step-grid :grid {:rows [C A :graphics] :steps [[C] [C A] [] [] [A]]} :copied-at 1000}
           (get-in copied [:ui :clipboard]))
        "Copy: the rows and the steps, in the one clipboard (keyboard plan Step 4a)")
    (is (= (get-in copied [:ui :clipboard]) (:clipboard/write copy-effects)) "and on the OS clipboard")
    (is (= 0 (pipeline/undo-depth copied)) "copying is no edit")
    (is (= (:chains s0) (:chains copied)))
    (let [pasted (-> copied (open a1) (pipeline/run-event {:event/type :step-grid/paste :cue-key a1}))
          ts (ts-at pasted a1)]
      (is (= [A B C :graphics] (:rows ts)) "its rows, then the ones it lacked")
      (is (= [[C] [A C] [] [] [A]] (:steps ts)) "each ref where it was: rows matched by ref")
      (is (= 2.0 (:rate ts)) "the rest of the steps stay")
      (is (= 1 (pipeline/undo-depth pasted)))
      (is (= "Edit Step Grid" (undo-label pasted))))
    (is (= (ts-at s0 a1) (ts-at (-> s0 (open a1) (pipeline/run-event {:event/type :step-grid/paste :cue-key a1})) a1))
        "nothing copied: nothing pasted")))

(deftest step-grid-paste-with-an-empty-slot-asks-for-the-system-clipboard-test
  (let [s0 (-> (with-steps) (assoc-in [:ui :clipboard] nil) (open a1))
        effects (pipeline/event-effects s0 {:event/type :step-grid/paste :cue-key a1})]
    (is (= {:clipboard/read {:then {:event/type :step-grid/paste :cue-key a1}}}
           (select-keys effects [:clipboard/read])))
    (is (= s0 (or (:state effects) s0)) "nothing pasted yet")
    (let [clip {:type :step-grid :grid {:rows [C] :steps [[C] [] [C]]} :copied-at 5}
          pasted (pipeline/run-event s0 {:event/type :step-grid/paste :cue-key a1 :clipboard/system clip})]
      (is (= [[C] [] [C]] (steps-at pasted a1)))
      (is (= clip (get-in pasted [:ui :clipboard])) "the slot keeps the grid it read")
      (is (= "Edit Step Grid" (undo-label pasted))))
    (let [nothing (pipeline/run-event s0 {:event/type :step-grid/paste :cue-key a1 :clipboard/system nil})]
      (is (= (ts-at s0 a1) (ts-at nothing a1)))
      (is (= "Nothing to paste here" (get-in nothing [:ui :notice :text]))))))

(deftest step-grid-paste-ignores-a-cue-clip-test
  (let [s0 (-> (with-steps)
               (assoc-in [:ui :clipboard] {:type :cue-chain-items :copied-at 1
                                           :items [{:type :preset :preset-id :circle}]})
               (open a1))
        s (pipeline/run-event s0 {:event/type :step-grid/paste :cue-key a1})]
    (is (= (ts-at s0 a1) (ts-at s a1)))
    (is (= 0 (pipeline/undo-depth s)))
    (is (nil? (get-in s [:ui :notice])) "the Paste button was off: no notice")))

(deftest cursor-moves-and-stays-in-the-grid-test
  (let [s0 (open (with-steps) a1)
        at #(:cursor (dialog %))
        move (fn [s m] (pipeline/run-event s {:event/type :step-grid/cursor :cue-key a1 :move m}))]
    (is (= [0 0] (at s0)))
    (is (= [0 1] (at (move s0 [0 1]))) "→")
    (is (= [1 1] (at (-> s0 (move [0 1]) (move [1 0])))) "↓")
    (is (= [0 0] (at (move s0 [-1 -1]))) "it stops at the top-left")
    (is (= [2 3] (at (reduce move s0 (repeat 9 [1 1])))) "and at the bottom-right")
    (is (= [0 3] (at (pipeline/run-event s0 {:event/type :step-grid/cursor :cue-key a1 :to :last}))) "End")
    (is (= [0 0] (at (pipeline/run-event (move s0 [0 2]) {:event/type :step-grid/cursor :cue-key a1 :to :first}))) "Home")
    (is (= [2 1] (at (pipeline/run-event s0 {:event/type :step-grid/cursor :cue-key a1 :row 2 :step 1}))) "a click")
    (is (= 0 (pipeline/undo-depth (move s0 [0 1]))) "UI only")
    (testing "only the window's cue's keys move it: none without a cue key, or with another"
      (is (= [0 0] (at (pipeline/run-event s0 {:event/type :step-grid/cursor :move [0 1]}))))
      (is (= [0 0] (at (pipeline/run-event s0 {:event/type :step-grid/cursor :cue-key b1 :move [0 1]})))))
    (testing "a shorter grid takes the cursor with it"
      (let [s (-> s0 (move [0 3]) (pipeline/run-event {:event/type :step-grid/set-length :cue-key a1 :n 2}))]
        (is (= [0 1] (at s)))))))

(deftest steps-gone-mid-press-test
  (let [s0 (open (with-steps [[] [] []]) a1)
        pressed (press s0 a1 g1 [0 0])
        removed (pipeline/run-event pressed {:event/type :target-steps/remove :cue-key a1})]
    (is (= [[A] [] []] (steps-at pressed a1)) "the press painted")
    (is (nil? (get-in removed [:history :transaction])) "Remove steps ended the press")
    (is (= ["Edit Step Grid" "Remove Steps"] (pipeline/undo-labels removed)))
    (testing "the press's late drag and release, and the window's edits, do nothing"
      (doseq [event [(stroke :step-grid/paint a1 g1 [0 2])
                     (stroke :step-grid/paint-end a1 g1)
                     {:event/type :step-grid/toggle :cue-key a1 :row A :step 1}
                     {:event/type :step-grid/copy :cue-key a1}]]
        (let [s (pipeline/run-event removed event)]
          (is (= (:chains removed) (:chains s)) (str (:event/type event)))
          (is (= (:history removed) (:history s)) (str (:event/type event))))))
    (testing "the show lock on: the grid's edits are refused"
      (let [locked (assoc-in s0 [:ui :show-lock?] true)
            s (pipeline/run-event locked {:event/type :step-grid/toggle :cue-key a1 :row A :step 0})]
        (is (= (:chains locked) (:chains s)))
        (is (= "Edit Step Grid refused" (get-in s [:ui :show-lock-notice :text])))))))

(deftest parked-paste-rechecks-the-window-test
  (let [clip {:type :step-grid :grid {:rows [A] :steps [[A]]} :copied-at 5}
        s0 (-> (with-steps [[] [] []]) (assoc-in [:ui :clipboard] nil) (open a1))
        then (get-in (pipeline/event-effects s0 {:event/type :step-grid/paste :cue-key a1}) [:clipboard/read :then])
        reply (assoc then :clipboard/system clip)
        unchanged? (fn [why before]
                     (let [effects (pipeline/event-effects before reply)
                           after (pipeline/run-event before reply)]
                       (is (= (:chains before) (:chains after)) why)
                       (is (nil? (get-in after [:ui :clipboard])) (str why ": the clip isn't kept"))
                       (is (= (pipeline/undo-depth before) (pipeline/undo-depth after)) (str why ": no undo step"))
                       (is (nil? (get-in after [:ui :notice])) (str why ": no notice"))
                       (is (not-any? #{:clipboard/read :clipboard/write} (keys effects)) (str why ": no clipboard effect"))))]
    (is (= {:event/type :step-grid/paste :cue-key a1} then) "the read resumes the paste on the window's cue")
    (testing "the reply lands on the cue"
      (let [s (pipeline/run-event s0 reply)]
        (is (= [[A]] (steps-at s a1)))
        (is (= clip (get-in s [:ui :clipboard])))))
    (testing "the window shows another cue by the time the reply comes: neither changes"
      (unchanged? "retargeted" (open s0 b1)))
    (testing "its steps removed before the reply: nothing"
      (unchanged? "removed" (pipeline/run-event s0 {:event/type :target-steps/remove :cue-key a1})))
    (testing "a Paste for a cue the window doesn't show doesn't ask the OS clipboard"
      (let [effects (pipeline/event-effects (open s0 b1) {:event/type :step-grid/paste :cue-key a1})]
        (is (not (contains? effects :clipboard/read)))))))

(def ^:private modulated-id #uuid "00000000-0000-0000-0000-0000000016f9")

(defn- with-keyframed-amount
  [state]
  (assoc-in state [:chains :effect-chains [5 3]]
            {:active? false
             :items [{:id modulated-id :effect-id :intensity :enabled? true
                      :params {:amount {:type :triangle :period 7.0 :min 0.2 :max 0.8 :value 0.6 :active? false}}
                      :keyframe-modulator {:enabled? true :keyframes [{:position 0.0 :params {:amount 0.3}}
                                                                      {:position 1.0 :params {:amount 0.9}}]}}]}))

(defn- labels [state] (mapv :description (get-in state [:history :undo-stack])))

(def ^:private rename {:event/type :cue-chain/set-name :col 1 :row 0 :name "After"})

(def ^:private modulate
  {:event/type :modulator/toggle :domain :effect-chains :entity-key [5 3] :effect-instance-id modulated-id
   :param-key :amount :param-spec {:min 0.0 :max 1.0} :fx/event true})

(deftest close-or-interrupt-paint-preserves-undo-order-test
  (let [rests (vec (repeat 5 []))
        painted [[] [A] [A] [A] []]
        s0 (-> (with-steps rests) (with-keyframed-amount) (history/mark-clean) (open a1))
        name-of #(get-in % [:chains :cue-chains [1 0] :name])
        modulating? #(true? (get-in % [:chains :effect-chains [5 3] :items 0 :params :amount :active?]))
        stroke! #(-> % (press a1 g1 [0 1]) (drag-to a1 g1 [0 3]))
        close {:event/type :ui/close-dialog :dialog-id :step-grid-editor :editor-id session}]
    (doseq [[why act label value-of]
            [["released, then a rename"
              #(-> % stroke! (release a1 g1) (pipeline/run-event rename)) "Rename Cue" name-of]
             ["closed before the release, then a rename"
              #(-> % stroke! (pipeline/run-event close) (pipeline/run-event rename)) "Rename Cue" name-of]
             ["renamed while still held, before the deadline; then the press's late drag and release"
              #(-> % stroke! (pipeline/run-event (assoc rename :time 30000)) (drag-to a1 g1 [0 4]) (release a1 g1))
              "Rename Cue" name-of]
             ["Modulate (one edit since 7b320b3) while still held"
              #(-> % stroke! (pipeline/run-event modulate) (release a1 g1)) "Toggle Modulation" modulating?]]]
      (testing why
        (let [s (act s0)
              u1 (pipeline/run-event s {:event/type :edit/undo})
              u2 (pipeline/run-event u1 {:event/type :edit/undo})
              r1 (pipeline/run-event u2 {:event/type :edit/redo})
              r2 (pipeline/run-event r1 {:event/type :edit/redo})
              before (value-of s0)
              after (value-of s)]
          (is (not= before after) "the second edit applied")
          (is (= ["Edit Step Grid" label] (labels s)) "the paint, then the other edit: two steps")
          (is (= painted (steps-at s a1)))
          (is (nil? (get-in s [:history :transaction])))
          (testing "the first Undo takes back only the second edit; the paint stays"
            (is (= [painted before] [(steps-at u1 a1) (value-of u1)])))
          (testing "the second takes back the paint: the saved show"
            (is (= [rests before] [(steps-at u2 a1) (value-of u2)]))
            (is (false? (get-in u2 [:project :dirty?]))))
          (testing "Redo paints, then makes the second edit"
            (is (= [painted before] [(steps-at r1 a1) (value-of r1)]))
            (is (= [painted after] [(steps-at r2 a1) (value-of r2)]))))))
    (testing "the close hid the window and ended its session in the same state"
      (let [closed (-> s0 stroke! (pipeline/run-event close))]
        (is (false? (:open? (dialog closed))))
        (is (nil? (:editor-id (dialog closed))))
        (is (= a1 (:cue-key (dialog closed))) "its cue stays for a reopen")
        (is (= ["Edit Step Grid"] (labels closed)))))
    (testing "Undo while the first stroke is held restores the steps and leaves one Redo"
      (let [undone (pipeline/run-event (stroke! s0) {:event/type :edit/undo})]
        (is (= rests (steps-at undone a1)))
        (is (= 1 (count (get-in undone [:history :redo-stack]))))
        (is (nil? (get-in undone [:history :transaction])))
        (is (= undone (-> undone (drag-to a1 g1 [0 4]) (release a1 g1))) "the press's later events do nothing")
        (is (= painted (steps-at (pipeline/run-event undone {:event/type :edit/redo}) a1)))))
    (testing "a rename in a run of its own after the deadline has its own step too"
      (let [later (pipeline/run-event (stroke! s0) (assoc rename :time (+ 1000 history/stale-transaction-ms)))]
        (is (= ["Edit Step Grid" "Rename Cue"] (labels later)))
        (is (nil? (get-in later [:history :transaction])))))))

(deftest retired-paint-cannot-end-or-edit-successor-test
  (let [s0 (open (with-steps (vec (repeat 5 []))) a1)
        session-2 #uuid "00000000-0000-0000-0000-0000000016fa"
        first-press (-> s0 (press a1 g1 [0 1]) (drag-to a1 g1 [0 2]))
        closed (pipeline/run-event first-press {:event/type :ui/close-dialog :dialog-id :step-grid-editor :editor-id session})
        reopened (open closed a1 session-2)
        second-press (pipeline/run-event reopened (assoc (stroke :step-grid/paint-start a1 g2 [1 0]) :editor-id session-2))
        unchanged? (fn [state event]
                     (let [effects (pipeline/event-effects state event)]
                       (and (= state (or (:state effects) state))
                            (not (contains? effects :history/gesture-alarm)))))]
    (testing "two presses on one cue's steps across a reopen: each its own step"
      (is (= ["Edit Step Grid"] (labels second-press)) "the first press's, sealed by the close")
      (is (= g2 (history/gesture-id (:history second-press))))
      (is (= [[B] [A] [A] [] []] (steps-at second-press a1))))
    (testing "the first press's late paint, end, abort, commit and wake-up, and the old session's close, do nothing"
      (doseq [event [(stroke :step-grid/paint a1 g1 [0 4])
                     (stroke :step-grid/paint-end a1 g1)
                     (assoc (stroke :step-grid/paint a1 g1 [0 4]) :editor-id session-2)
                     (assoc (stroke :step-grid/paint-end a1 g2) :editor-id session)
                     {:event/type :history/abort-transaction :history/gesture-id g1}
                     {:event/type :history/commit-transaction :history/gesture-id g1}
                     {:event/type :history/gesture-timeout :history/gesture-id g1 :time 5000}
                     {:event/type :ui/close-dialog :dialog-id :step-grid-editor :editor-id session}]]
        (is (unchanged? second-press event) (pr-str (dissoc event :cue-key)))))
    (testing "closing a different window leaves the press alone"
      (is (= g2 (history/gesture-id (:history (pipeline/run-event second-press {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor}))))))
    (testing "a slider's press after it seals it; the grid press's events then do nothing"
      (let [slider (pipeline/run-event second-press {:event/type :history/begin-transaction :label "Adjust Rate"
                                                     :source-id [:slider :rate] :history/gesture-id g3})]
        (is (= g3 (history/gesture-id (:history slider))))
        (is (= ["Edit Step Grid" "Edit Step Grid"] (labels slider)))
        (doseq [event [(assoc (stroke :step-grid/paint a1 g2 [1 3]) :editor-id session-2)
                       (assoc (stroke :step-grid/paint-end a1 g2) :editor-id session-2)]]
          (is (unchanged? slider event) (str (:event/type event))))))))

(deftest paint-and-another-cues-edit-undo-apart-test
  (let [s0 (open (with-steps [[] [] []]) a1)
        stroke! #(-> % (press a1 g1 [0 0]) (drag-to a1 g1 [0 2]))
        beats (fn [s from to]
                (reduce (fn [s t] (pipeline/run-event s {:event/type :show-clock/status :time t
                                                         :status {:timecode {:state :running :fps 25 :text (str "00:00:0" (mod (quot t 500) 4) ":00")}
                                                                  :cue-warnings nil}}))
                        s (range from to 500)))
        edit-b1 #(-> % (open b1 #uuid "00000000-0000-0000-0000-0000000016fb")
                     (pipeline/run-event {:event/type :step-grid/toggle :cue-key b1 :row A :step 1 :time 126000}))]
    (doseq [[why paint!] [["closed before the mouse-up"
                           #(pipeline/run-event (stroke! %) {:event/type :ui/close-dialog :dialog-id :step-grid-editor :editor-id session})]
                          ["never released nor closed: its deadline seals it" stroke!]]]
      (testing why
        (let [painted (paint! s0)
              beaten (beats painted 1500 126000)
              edited (edit-b1 beaten)
              u1 (pipeline/run-event edited {:event/type :edit/undo})
              u2 (pipeline/run-event u1 {:event/type :edit/undo})]
          (is (nil? (get-in beaten [:history :transaction])) "125 s of beats kept no press open")
          (is (= [[A] [A] [A]] (steps-at edited a1)) "only A1 was painted")
          (is (= [[] [A] []] (steps-at edited b1)) "B1 has only its own edit")
          (is (= ["Edit Step Grid" "Edit Step Grid"] (labels edited)))
          (is (= [[[A] [A] [A]] [[] [] []]] [(steps-at u1 a1) (steps-at u1 b1)]) "undoing B1's edit keeps A1's paint")
          (is (= [[[] [] []] [[] [] []]] [(steps-at u2 a1) (steps-at u2 b1)]) "the next Undo takes the paint back"))))))
