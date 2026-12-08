(ns laser-show.views.components.drag-drop-cell-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.drag-drop-cell :as dd]))

(def ^:private preset-payload {:kind :preset :id :square :category :geometric})

(defn- bank-item? [m] (keyword? (:id m)))

(defn- content-string
  [content]
  (let [[[fmt s]] (seq content)]
    (is (= ["application/x-laser-show-drag+bank-item"] (vec (.getIdentifiers ^javafx.scene.input.DataFormat fmt))))
    s))

(deftest bank-payload-round-trips-test
  (is (= (assoc preset-payload :laser-show/drag :bank-item)
         (dd/parse-drag-payload (content-string (dd/drag-content :bank-item preset-payload))
                                :bank-item bank-item?)))
  (testing "sets and namespaced keywords survive"
    (let [p {:kind :effect :id :scale :category #{:shape :color}}]
      (is (= p (dissoc (dd/parse-drag-payload (dd/encode-drag-payload :bank-item p) :bank-item bank-item?)
                       :laser-show/drag))))))

(deftest bank-payload-rejects-foreign-input-test
  (testing "another drag type"
    (is (nil? (dd/parse-drag-payload (dd/encode-drag-payload :grid-cell preset-payload) :bank-item bank-item?)))
    (is (nil? (dd/parse-drag-payload (dd/encode-drag-payload :bank-item {:col 0 :row 0}) :bank-item bank-item?))
        "a cell payload under the bank type fails the validator"))
  (testing "untagged maps, plain text and non-strings"
    (doseq [s [(pr-str preset-payload) "square" "" "{" nil 42 "[:preset :square]"]]
      (is (nil? (dd/parse-drag-payload s :bank-item bank-item?)) (pr-str s))))
  (testing "a validator that throws rejects instead of throwing"
    (is (nil? (dd/parse-drag-payload (dd/encode-drag-payload :bank-item preset-payload)
                                     :bank-item #(throw (ex-info "boom" %))))))
  (testing "reader eval, tagged literals and oversized input"
    (is (nil? (dd/parse-drag-payload "#=(java.lang.System/exit 1)" :bank-item bank-item?)))
    (is (nil? (dd/parse-drag-payload "#foo/bar {:id :x}" :bank-item bank-item?)))
    (is (nil? (dd/parse-drag-payload (dd/encode-drag-payload :bank-item (assoc preset-payload :pad (apply str (repeat 1100 "x"))))
                                     :bank-item bank-item?)))))

(deftest cell-payload-takes-only-whole-coordinates-test
  (let [cell-coords? @#'dd/cell-coords?
        parse #(dd/parse-drag-payload (dd/encode-drag-payload :grid-cell %) :grid-cell cell-coords?)]
    (is (= {:col 2 :row 3} (dissoc (parse {:col 2 :row 3}) :laser-show/drag)))
    (doseq [bad [{:col -1 :row 0} {:col "0" :row 0} {:col 0} {:col 1.5 :row 0}]]
      (is (nil? (parse bad)) (pr-str bad)))))
