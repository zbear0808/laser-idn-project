(ns laser-show.test-support.desc-test
  "What desc/render expands and what it leaves: function components on the
   context, through each prop that holds descriptions; an ext's callbacks,
   a cell factory's :describe and an ext-get-env never."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]))

(defn- greeting [{:keys [fx/context id]}]
  {:fx/type :label :id id :text (str "Hello " (fx/sub-val context :who))})

(defn- outer [{:keys [id]}]
  {:fx/type greeting :id id})

(deftest function-components-run-on-the-context-test
  (let [ctx (desc/context {:who "Ada"})]
    (testing "nested function components, to the native description"
      (let [tree (desc/render ctx {:fx/type outer :id "hi"})]
        (is (= {:fx/type :label :id "hi" :text "Hello Ada"} tree))
        (is (= [{:fx/type greeting :id "hi"}] (desc/components tree greeting))
            "each carries the description it was made from, without its context")
        (is (= [{:fx/type outer :id "hi"}] (desc/components tree outer)))))
    (testing "through each prop that holds descriptions"
      (doseq [[k wrap] [[:children vector] [:content identity] [:graphic identity] [:tooltip identity]
                        [:context-menu identity] [:items vector] [:top identity] [:center identity]
                        [:root identity] [:tabs vector] [:menus vector]]]
        (is (= "Hello Ada" (:text (desc/by-id (desc/render ctx {:fx/type :v-box k (wrap {:fx/type greeting :id "g"})}) "g")))
            (name k))))
    (testing "a prop that is no description stays"
      (is (= {:fx/type :combo-box :items [:a :b]} (desc/render ctx {:fx/type :combo-box :items [:a :b]}))))))

(deftest exts-stay-and-their-descriptions-render-test
  (let [ctx (desc/context {:who "Ada"})
        created (atom 0)
        described (atom 0)
        made (atom 0)]
    (testing "an ext stays, its :desc rendered, its callbacks not run"
      (let [tree (desc/render ctx {:fx/type fx/ext-on-instance-lifecycle
                                   :on-created (fn [_] (swap! created inc))
                                   :desc {:fx/type greeting :id "g"}})]
        (is (identical? fx/ext-on-instance-lifecycle (:fx/type tree)))
        (is (= "Hello Ada" (:text (desc/by-id tree "g"))))
        (is (zero? @created))))
    (testing "ext-let-refs: its refs and its desc"
      (let [tree (desc/render ctx {:fx/type fx/ext-let-refs
                                   :refs {:r {:fx/type greeting :id "r"}}
                                   :desc {:fx/type greeting :id "d"}})]
        (is (= ["Hello Ada" "Hello Ada"] [(:text (desc/by-id tree "r")) (:text (desc/by-id tree "d"))]))))
    (testing "an ext-instance-factory's :create, a cell factory's :describe: never called"
      (let [tree (desc/render ctx {:fx/type :v-box
                                   :children [{:fx/type fx/ext-instance-factory
                                               :create #(do (swap! made inc) nil)}
                                              {:fx/type :list-view
                                               :id "list"
                                               :cell-factory {:fx/cell-type :list-cell
                                                              :describe (fn [x] (swap! described inc) {:text (str x)})}
                                               :items [1 2]}]})]
        (is (zero? @made))
        (is (zero? @described))
        (is (= [1 2] (:items (desc/by-id tree "list"))))))
    (testing "an ext-get-env stays as it is, its :desc unrendered: the environment is the mounted tree's"
      (let [called (atom 0)
            d {:fx/type fx/ext-get-env :env [:k] :desc {:fx/type (fn [_] (swap! called inc) {:fx/type :label})}}]
        (is (= d (desc/render ctx d)))
        (is (zero? @called) "a function component under it isn't called without the env")))
    (testing "an ext-state's :desc renders as it first does: its :state the :initial-state"
      (let [tree (desc/render ctx {:fx/type fx/ext-state
                                   :initial-state {:n 2}
                                   :desc {:fx/type (fn [{:keys [state swap-state]}]
                                                     {:fx/type :label :id "s" :text (str (:n state))
                                                      :user-data (fn? swap-state)})}})]
        (is (identical? fx/ext-state (:fx/type tree)))
        (is (= {:text "2" :user-data true} (select-keys (desc/by-id tree "s") [:text :user-data])))))))

(deftest readers-test
  (let [tree (desc/render (desc/context {:who "Ada"})
                          {:fx/type :v-box
                           :children [{:fx/type :button :id "b" :text "Go" :style-class ["button-primary" "small"]
                                       :tooltip {:fx/type :tooltip :text "Start"}}
                                      {:fx/type :label :id "l" :text "Ready" :style-class "label-dim"}]})]
    (is (= ["Go" "Start" "Ready"] (desc/texts tree)))
    (is (= "Start" (desc/tooltip tree "b")))
    (is (= #{"button-primary" "small"} (desc/style-classes tree "b")))
    (is (= #{"label-dim"} (desc/style-classes tree "l")))
    (is (nil? (desc/by-id tree "nope")))))

(deftest visible-test
  (let [tree {:fx/type :v-box
              :children [{:fx/type :label :id "shown" :text "a"}
                         {:fx/type :label :id "hidden" :visible false}
                         {:fx/type :h-box :visible false :children [{:fx/type :label :id "inside"}]}]}]
    (is (desc/visible? tree "shown"))
    (is (not (desc/visible? tree "hidden")))
    (is (not (desc/visible? tree "inside")) "a description around it doesn't show")
    (is (not (desc/visible? tree "absent")))))

(deftest main-window-test
  (let [s (desc/starter-state)]
    (is (desc/visible? (desc/main-window s :vibes) "vibes-tab") "the tab bar")
    (is (some? (desc/by-id (desc/main-window s :projectors) "projectors-scan-button")) "the tab asked for")
    (is (nil? (desc/by-id (desc/main-window s :grid) "projectors-scan-button")) "and not another")))
