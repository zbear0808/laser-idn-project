(ns laser-show.views.chain-editor-subscriptions-test
  "An open chain editor follows its own cell, so another cell's edit runs no body in it,
   and a list renders only the rows whose item or own state changed; mounted with
   views.harness, which counts the bodies run."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.state.domains :as domains]
            [laser-show.subs :as subs]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.list :as list-view]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]
            [laser-show.views.dialogs.effect-chain-editor :as effect-editor]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control Label]))

(defn- ran
  [step]
  {:bodies (count (:ran step))
   :lists (frequencies (map :component-id (harness/ran-of step list-view/list-editor)))
   :sidebars (frequencies (map :component-id (harness/ran-of step @#'list-view/list-sidebar)))
   :rows (set (map (comp :id :item) (harness/ran-of step @#'list-view/render-list-item)))
   :cards (set (map (comp :id :item) (harness/ran-of step @#'list-view/list-item-card)))
   :headers (set (map (comp :id :group) (harness/ran-of step @#'list-view/group-header)))})

(defn- fx-item
  [id effect-id name]
  {:id id :type :effect :effect-id effect-id :enabled? true :name name
   :params (effects/get-default-params effect-id)})

(defn- group [id name items]
  {:id id :type :group :name name :collapsed? false :enabled? true :items items})

(defn- effects-editor-state
  [items]
  (-> (domains/build-initial-state)
      (assoc-in [:ui :dialogs :effect-chain-editor] {:open? true :cell-key (tg/fk 0 0) :active-bank-tab :shape :editing-name? false})
      (tg/with-fx [0 0] {:items items})
      (tg/with-fx [1 0] {:items [(fx-item (random-uuid) :intensity "Other")]})))

(defn- preset [preset-id name]
  (assoc (cue-chains/create-preset-instance preset-id) :name name))

(defn- cue-editor-state
  [items]
  (-> (domains/build-initial-state)
      (assoc-in [:ui :dialogs :cue-chain-editor] {:open? true :cue-key (tg/ck 0 0) :editing-name? false
                                                   :active-preset-tab :geometric :active-effect-tab :shape})
      (tg/with-cue [0 0] {:items items})
      (tg/with-cue [1 0] {:items [(preset :circle "Other")]})))

(def ^:private effects-editor {:fx/type @#'effect-editor/effect-chain-editor-content})

(def ^:private cue-editor {:fx/type @#'cue-editor/cue-chain-editor-content})

(defn- cell-list
  [{:keys [fx/context]}]
  {:fx/type list-view/list-editor
   :items (:items (fx/sub-ctx context subs/effect-cell-chain 0 0) [])
   :component-id [:effect-chain 0 0]
   :items-path [:chains :effect-chains (tg/fid 0 0) :items]
   :item-id-key :effect-id
   :item-registry-fn effects/get-effect
   :fallback-label "Unknown Effect"
   :on-change-event :chain/set-items
   :on-change-params {:domain :effect-chains :entity-key (tg/fid 0 0)}
   :header-label "CHAIN"
   :empty-text "No effects"})

(defn- row-nodes
  [root]
  (into {}
        (for [^Node n (harness/nodes root)
              :let [classes (set (.getStyleClass n))]
              :when (or (classes "chain-item") (classes "group-header"))
              :let [label (some #(when (and (instance? Label %)
                                            (some #{"chain-item-name" "group-name-label"} (.getStyleClass ^Label %)))
                                   (.getText ^Label %))
                                (.getChildrenUnmodifiable ^Parent n))]]
          [label {:node n :classes classes}])))

(deftest another-cells-edit-runs-nothing-in-the-open-editors-test
  (testing "the Effects editor on [0 0]"
    (let [[a b g c d] (repeatedly 5 random-uuid)
          steps (harness/each-render (effects-editor-state [(fx-item a :intensity "A") (fx-item b :scale "B")
                                                            (group g "G" [(fx-item c :rotation "C") (fx-item d :hue-shift "D")])])
                                     harness/lru-512 effects-editor
                                     [#(tg/assoc-fx-in % [1 0] [:name] "Another")
                                      #(tg/update-fx-in % [1 0] [:items] conj (fx-item (random-uuid) :scale "More"))
                                      #(tg/assoc-fx-in % [0 0] [:items 1 :enabled?] false)]
                                     ran)]
      (is (= #{a b g c d} (:rows (first steps))) "every row rendered once")
      (testing ": [1 0]'s name, then a new effect in it, run no body in it"
        (is (= [0 0] (map :bodies (subvec steps 1 3)))))
      (testing "; [0 0]'s second effect turned off runs its list and that row, no other"
        (is (= {:lists {[:effect-chain 0 0] 1} :sidebars {[:effect-chain 0 0] 1} :rows #{b} :cards #{b} :headers #{}}
               (dissoc (nth steps 3) :bodies)))
        (is (= 7 (:bodies (nth steps 3))) "the editor, its side panel's two, its list editor and sidebar, and B's row and card"))))
  (testing "the Cue Chain Editor on [0 0]"
    (let [[p1 p2 p3] [(preset :circle "P1") (preset :square "P2") (preset :triangle "P3")]
          g (group (random-uuid) "G" [p3])
          steps (harness/each-render (cue-editor-state [p1 p2 g]) harness/lru-512 cue-editor
                                     [#(tg/assoc-cue-in % [1 0] [:name] "Another")
                                      #(tg/update-cue-in % [1 0] [:items] conj (preset :star "More"))
                                      #(tg/assoc-cue-in % [0 0] [:items 1 :enabled?] false)]
                                     ran)]
      (is (= #{(:id p1) (:id p2) (:id g) (:id p3)} (:rows (first steps))) "every row rendered once")
      (testing ": [1 0]'s name, then a new preset in it, run no body in it"
        (is (= [0 0] (map :bodies (subvec steps 1 3)))))
      (testing "; [0 0]'s second preset turned off runs its list and that row, no other"
        (is (= {:lists {[:cue-chain 0 0] 1} :sidebars {[:cue-chain 0 0] 1} :rows #{(:id p2)} :cards #{(:id p2)} :headers #{}}
               (dissoc (nth steps 3) :bodies)))
        (is (= 9 (:bodies (nth steps 3)))
            "the editor, its two side panels' four, its list editor and sidebar, and P2's row and card: no row's Target menu either")))))

(deftest the-editors-lists-take-equal-descriptions-test
  (testing "the Cue Chain Editor renders for its preset tab: its list doesn't"
    (let [[p1 p2] [(preset :circle "P1") (preset :square "P2")]
          [_ tab] (harness/each-render (cue-editor-state [p1 p2]) harness/lru-512 cue-editor
                                       [#(assoc-in % [:ui :dialogs :cue-chain-editor :active-preset-tab] :organic)]
                                       ran)]
      (is (pos? (:bodies tab)) "the editor renders")
      (is (= {:lists {} :sidebars {} :rows #{} :cards #{} :headers #{}} (dissoc tab :bodies)))))
  (testing "a preset selected in the Cue Chain Editor: the editor renders for it, its cue list's
            description stays the same, and the sidebar runs that row"
    (let [[p1 p2] [(preset :circle "P1") (preset :square "P2")]
          [_ sel] (harness/each-render (cue-editor-state [p1 p2]) harness/lru-512 cue-editor
                                       [#(harness/selected % [:cue-chain 0 0] #{(:id p2)})]
                                       ran)]
      (is (= {:lists {[:item-effects 0 0] 1}
              :sidebars {[:cue-chain 0 0] 1 [:item-effects 0 0] 1}
              :rows #{(:id p2)} :cards #{(:id p2)} :headers #{}}
             (dissoc sel :bodies))
          "the preset's effects list is new"))))

(deftest a-parameter-editor-runs-for-its-effects-editor-state-alone-test
  (let [ran-for (fn [step] (count (harness/ran-of step param-editor/effect-parameter-editor)))
        [a b] (repeatedly 2 random-uuid)
        steps (fn [state desc dialog-id list-id]
                (harness/each-render (harness/selected state list-id #{a}) harness/lru-512 desc
                                     [#(assoc-in % [:ui :dialogs dialog-id :editing-name?] true)
                                      #(-> %
                                           (assoc-in [:ui :dialogs dialog-id :active-bank-tab] :color)
                                           (assoc-in [:ui :dialogs dialog-id :active-effect-tab] :color))
                                      #(assoc-in % [:ui :dialogs dialog-id :ui-modes a] :numeric)]
                                     ran-for))]
    (testing "the name's edit and the bank's tab: no; its Numeric mode: once"
      (is (= [1 0 0 1]
             (steps (effects-editor-state [(fx-item a :scale "A")]) effects-editor :effect-chain-editor [:effect-chain 0 0])))
      (is (= [1 0 0 1]
             (steps (-> (cue-editor-state [(assoc (preset :circle "P") :id b :effects [(fx-item a :scale "A")])])
                        (harness/selected [:cue-chain 0 0] #{b}))
                    cue-editor :cue-chain-editor [:item-effects 0 0]))))))

(deftest a-reorder-runs-no-target-menu-test
  (let [[p1 p2 p3] [(preset :circle "P1") (preset :square "P2") (preset :triangle "P3")]
        ran-for (fn [step]
                  {:menus (set (map :item-id (harness/ran-of step @#'cue-editor/item-target-menu)))
                   :fields (set (map :id (harness/ran-of step target-control/target-field)))})
        [first-render reorder] (harness/each-render (harness/selected (cue-editor-state [p1 p2 p3]) [:cue-chain 0 0] #{(:id p1)})
                                                    harness/lru-512 cue-editor
                                                    [#(tg/assoc-cue-in % [0 0] [:items] [p3 p1 p2])]
                                                    ran-for)]
    (is (= {:menus (set (map :id [p1 p2 p3])) :fields #{"target-chip-item" "target-chip-cue"}} first-render)
        "every row's menu, the item's field and the cue's")
    (is (= {:menus #{} :fields #{}} reorder) "a reorder: no menu, no field")))

(deftest rows-run-for-their-own-changes-test
  (let [[a b g c d x] (repeatedly 6 random-uuid)
        items [(fx-item a :intensity "A") (fx-item b :scale "B") (group g "G" [(fx-item c :rotation "C") (fx-item d :hue-shift "D")])]
        at [:chains :effect-chains (tg/fid 0 0) :items]
        ui #(update-in %1 [:list-ui [:effect-chain 0 0]] merge %2)
        steps (harness/each-render (effects-editor-state items) harness/lru-512 {:fx/type cell-list}
                                   [#(harness/selected % [:effect-chain 0 0] #{a})
                                    #(harness/selected % [:effect-chain 0 0] #{c})
                                    #(update-in % at (fn [[i & more]] (into [i (fx-item x :translate "X")] more)))
                                    #(update-in % at (fn [[i j k l]] [k i j l]))
                                    #(update-in % at (fn [v] (assoc-in v [0 :name] "B2")))
                                    #(ui % {:dragging-ids #{a} :drop-target-id d :drop-position :after})
                                    #(ui % {:dragging-ids nil :drop-target-id nil :drop-position nil :renaming-id x})]
                                   (fn [step]
                                     (assoc (ran step)
                                            :renames (count (harness/ran-of step @#'list-view/rename-text-field))
                                            :nodes (row-nodes (:root step)))))
        [first-render select-a select-c insert reorder rename drag start-rename] steps
        nodes (fn [step label] (get-in step [:nodes label :node]))]
    (is (= #{a b g c d} (:rows first-render)))
    (testing "a selection runs the rows whose selection changed: the row, and the group holding it"
      (is (= [#{a} #{a}] ((juxt :rows :cards) select-a)))
      (is (= [#{g c} #{c} #{}] ((juxt :rows :cards :headers) select-c))))
    (testing "an insert runs the new row alone, and the rows below keep their nodes"
      (is (= [#{x} #{x}] ((juxt :rows :cards) insert)))
      (is (every? #(identical? (nodes select-c %) (nodes insert %)) ["A" "B" "G" "C" "D"])))
    (testing "a reorder runs no row; every row keeps its node"
      (is (= [{[:effect-chain 0 0] 1} #{} #{} #{}] ((juxt :sidebars :rows :cards :headers) reorder)))
      (is (every? #(identical? (nodes insert %) (nodes reorder %)) ["A" "X" "B" "G" "C" "D"])))
    (testing "a rename, a drag over a row and a rename field run those rows"
      (is (= [#{b} #{b}] ((juxt :rows :cards) rename)))
      (is (= [#{a g d} #{a d}] ((juxt :rows :cards) drag)))
      (is (= [#{x} #{x} 1] ((juxt :rows :cards :renames) start-rename))
          "and those back to a description they had before run nothing"))))

(deftest a-disabled-groups-items-look-disabled-test
  (let [[a g c d] (repeatedly 4 random-uuid)
        rows (harness/mounted (effects-editor-state [(fx-item a :intensity "A")
                                                     (assoc (group g "G" [(fx-item c :rotation "C") (fx-item d :hue-shift "D")])
                                                            :enabled? false)])
                              harness/lru-512 {:fx/type cell-list} []
                              (fn [{:keys [root]}] (update-vals (row-nodes root) :classes)))]
    (is (contains? (rows "G") "group-header-disabled"))
    (is (every? #(contains? (rows %) "chain-item-disabled") ["C" "D"]) "the group's items look off too")
    (is (not (contains? (rows "A") "chain-item-disabled")))))
