(ns laser-show.views.components.target-control-test
  "The Target menu's rows, as data: what each scope
   offers, which row is ticked, and what each sets."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.targets :as targets]
            [laser-show.views.components.target-control :as target-control]))

(def ^:private groups
  [{:id :all :name "All" :kind :all}
   {:id :auto/left :name "Left" :kind :auto}
   {:id :auto/right :name "Right" :kind :auto}
   {:id :auto/center :name "Center" :kind :auto}
   {:id :auto/odd :name "Odd" :kind :auto}
   {:id :auto/even :name "Even" :kind :auto}
   {:id :auto.laser/p1 :name "Laser 1" :kind :laser}
   {:id :auto.laser/p2 :name "Laser 2" :kind :laser}
   {:id :crowd :name "Crowd Scanning" :kind :custom}
   {:id :graphics :name "Graphics" :kind :custom}])

(def ^:private ctx
  {:scope :item
   :own nil
   :inherited {:target :auto/left :from :column :via 2}
   :names (targets/names groups)
   :audience #{:crowd}})

(defn- kinds [rows] (mapv :kind rows))

(defn- row [rows kind ref] (some #(when (and (= kind (:kind %)) (= ref (:ref %))) %) rows))

(deftest menu-model-sections-test
  (let [rows (target-control/menu-model ctx)]
    (is (= [:inherit :ref :header
            :group :group :group :group :group :group :group :group :group
            :separator :combine]
           (kinds rows))
        "Inherit, All, GROUPS, then Combine (zone maps removal Q7: no zones, no Pin)")
    (testing "Inherit says what it inherits and from where, ticked while the level sets nothing"
      (is (= {:kind :inherit :text "Inherit (Left · from column 3)" :checked? true :target nil}
             (first rows))))
    (testing "the groups in the rig's order, the audience marked; All on its own row"
      (is (= {:kind :ref :ref :all :text "All" :checked? false :target :all} (second rows)))
      (is (= "GROUPS" (:text (nth rows 2))))
      (is (= ["Left" "Right" "Center" "Odd" "Even" "Laser 1" "Laser 2" "Crowd Scanning" "Graphics"]
             (mapv :text (filter #(= :group (:kind %)) rows))))
      (is (:audience? (row rows :group :crowd)))
      (is (not (:audience? (row rows :group :graphics))))))
  (testing "the level's own target is ticked"
    (let [rows (target-control/menu-model (assoc ctx :own :auto/right))]
      (is (false? (:checked? (first rows))))
      (is (:checked? (row rows :group :auto/right)))))
  (testing "clips whose targets differ: nothing ticked, not even Inherit"
    (let [rows (target-control/menu-model (assoc ctx :mixed? true :own :auto/right))]
      (is (= {:kind :inherit :text "Inherit" :checked? false :target nil} (first rows)))
      (is (not-any? :checked? (concat rows (:rows (last rows)))))))
  (testing "a group the target names that the show no longer has comes first, ticked"
    (let [rows (target-control/menu-model (assoc ctx :own :front))
          groups (filter #(= :group (:kind %)) rows)]
      (is (= {:kind :group :ref :front :text "⚠ Front (missing)" :missing? true :checked? true :target :front}
             (select-keys (first groups) [:kind :ref :text :missing? :checked? :target]))))))

(deftest menu-model-scopes-test
  (testing "every row for an item, a group, a track, a clip, the cue and a column"
    (doseq [scope [:item :group :track :clip :cue :column]]
      (is (= [:inherit :ref :header] (take 3 (kinds (target-control/menu-model (assoc ctx :scope scope))))) (name scope))
      (is (some #{:combine} (kinds (target-control/menu-model (assoc ctx :scope scope)))))))
  (testing "the show: no Inherit, and nothing set is All"
    (let [rows (target-control/menu-model (assoc ctx :scope :show :inherited nil))]
      (is (= :ref (:kind (first rows))))
      (is (:checked? (first rows)) "All, ticked")
      (is (some #{:combine} (kinds rows)))))
  (testing "a preview cell: Master instead of Inherit, the groups, nothing to combine"
    (let [rows (target-control/menu-model (assoc ctx :scope :preview :inherited nil))]
      (is (= {:kind :master :text "Master (everything)" :checked? true :target nil} (first rows)))
      (is (some #{:group} (kinds rows)))
      (is (not-any? #{:combine :inherit} (kinds rows)))))
  (testing "places (the steps window's Change ▸ and + Row, a Reroute's table): All and the groups, ticked by the rows"
    (let [rows (target-control/menu-model (assoc ctx :scope :places :lane [:auto/left :graphics]))]
      (is (= :all (:ref (first rows))))
      (is (not-any? #{:combine :inherit :action} (kinds rows)))
      (is (:checked? (row rows :group :auto/left)))
      (is (not (:checked? (row rows :group :auto/odd))))
      (is (:checked? (row rows :group :graphics)))
      (is (:audience? (row rows :group :crowd)) "the audience still marked"))))

(deftest cue-menu-has-steps-rows-test
  (let [actions (fn [rows] (mapv #(select-keys % [:id :text :checked? :event]) (filter #(= :action (:kind %)) rows)))]
    (testing "a cue without steps ends in Steps…, which adds them"
      (let [rows (target-control/menu-model (assoc ctx :scope :cue :cue-key [0 0]))]
        (is (= [:separator :combine :separator :action] (take-last 4 (kinds rows))))
        (is (= [{:id "target-steps-add" :text "Steps…" :event {:event/type :target-steps/add :cue-key [0 0]}}]
               (actions rows)))))
    (testing "with steps: Edit steps… (ticked) and Remove steps; no other row ticked"
      (let [rows (target-control/menu-model (assoc ctx :scope :cue :cue-key [:show :u] :own :auto/left :steps? true))]
        (is (= [{:id "target-steps-edit" :text "Edit steps…" :checked? true :event {:event/type :step-grid/open :cue-key [:show :u]}}
                {:id "target-steps-remove" :text "Remove steps" :event {:event/type :target-steps/remove :cue-key [:show :u]}}]
               (actions rows)))
        (is (not-any? :checked? (remove #(= :action (:kind %)) rows)) "Inherit and the groups unticked: the steps set it")))
    (testing "only a cue's menu: not a column's, an item's or the show default's, nor a cue's with no key"
      (doseq [scope [:column :item :group :track :clip :show :preview]]
        (is (empty? (actions (target-control/menu-model (assoc ctx :scope scope :cue-key [0 0])))) (name scope)))
      (is (empty? (actions (target-control/menu-model (assoc ctx :scope :cue))))))
    (testing "the rows' items: each action sends its event, with its id"
      (let [items (target-control/menu-items (target-control/menu-model (assoc ctx :scope :cue :cue-key [0 0])) {:event/type :cue-chain/set-target})]
        (is (= {:fx/type :menu-item :id "target-steps-add" :text "   Steps…" :on-action {:event/type :target-steps/add :cue-key [0 0]}}
               (last items)))))))

(deftest combine-rows-toggle-test
  (let [combine (fn [own] (:rows (some #(when (= :combine (:kind %)) %) (target-control/menu-model (assoc ctx :own own)))))]
    (testing "each row adds or takes out its ref"
      (let [rows (combine :auto/left)]
        (is (= [[:auto/left true nil] [:auto/right false [:auto/left :auto/right]]]
               (mapv (juxt :ref :checked? :target) (take 2 rows))))
        (is (= [:graphics :auto/left] (:target (some #(when (= :graphics (:ref %)) %) rows))))
        (is (= "Left" (:text (first rows))))))
    (testing "a union is ticked ref by ref"
      (let [rows (combine [:auto/left :auto/right])]
        (is (= [true true] (mapv :checked? (take 2 rows))))
        (is (= :auto/right (:target (first rows))) "unticking Left leaves Right")))
    (testing "from nothing, a row sets its ref"
      (is (= :auto/right (:target (second (combine nil))))))
    (testing "the groups, no All"
      (is (= [:auto/left :auto/right :auto/center :auto/odd :auto/even :auto.laser/p1 :auto.laser/p2 :crowd :graphics]
             (mapv :ref (combine nil)))))))

(deftest chip-text-test
  (let [{:keys [names]} ctx]
    (testing "the full chip: the target's text, an inherited one in brackets"
      (is (= "Left + Graphics" (target-control/chip-text names [:auto/left :graphics] nil false nil)))
      (is (= "(Left)" (target-control/chip-text names nil {:target :auto/left} false nil)))
      (is (= "(All)" (target-control/chip-text names nil nil false nil)) "nothing inherited: All"))
    (testing "the timeline's compact chip: just the names"
      (is (= "Graphics + Left" (target-control/chip-text names [:auto/left :graphics] nil true nil))
          "in the target's own order (normal form)")
      (is (= "Graphics" (target-control/chip-text names :graphics nil true nil)))
      (let [stepped {:target [:auto/left :auto/right] :from :steps}]
        (is (= "(Steps)" (target-control/chip-text names nil stepped true nil))
            "a track the show's steps move isn't on all their groups at once")
        (is (= "Left" (target-control/chip-text names :auto/left stepped true nil)) "one with its own target is")))
    (testing "a cue with steps: what they are (target-steps/describe)"
      (is (= "Steps · 4 · Left Graphics · 2 a beat"
             (target-control/chip-text names nil {:target :auto/left} false
                                       {:rows [:auto/left :graphics] :steps [[:auto/left] [] [:graphics] []] :rate 2.0}))))))
