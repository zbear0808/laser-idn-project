(ns laser-show.views.dialogs.confirm-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.dialogs.confirm :as confirm]))

(defn- confirm-lane-keys
  [desc]
  (select-keys desc [:id :text :cancel-button :default-button :style-class]))

(deftest safety-questions-default-to-cancel-test
  (testing "a plain question: Enter is OK, Esc is Cancel"
    (let [[cancel ok] (confirm/buttons {:title "Rename A1?"})]
      (is (= {:id "confirm-cancel" :text "Cancel" :cancel-button true :style-class ["button-secondary"]}
             (confirm-lane-keys cancel)))
      (is (= {:id "confirm-ok" :text "OK" :default-button true :style-class ["button-primary"]}
             (confirm-lane-keys ok)))))
  (testing "a safety question: Enter and Esc are both Cancel, and Allow is no key's"
    (let [[cancel ok] (confirm/buttons {:safety? true :confirm-label "Allow"})]
      (is (= {:id "confirm-cancel" :text "Cancel" :cancel-button true :default-button true
              :style-class ["button-secondary"]}
             (confirm-lane-keys cancel)))
      (is (= {:id "confirm-ok" :text "Allow" :style-class ["button-primary"]}
             (confirm-lane-keys ok)))))
  (testing "a dangerous question keeps Enter on its button"
    (let [[cancel ok] (confirm/buttons {:danger? true :confirm-label "Remove"})]
      (is (not (:default-button cancel)))
      (is (= {:id "confirm-ok" :text "Remove" :default-button true :style-class ["button-danger"]}
             (confirm-lane-keys ok)))))
  (testing "a dangerous safety question: Cancel is the default, and Allow keeps the danger colour"
    (let [[cancel ok] (confirm/buttons {:safety? true :danger? true :confirm-label "Allow"})]
      (is (true? (:default-button cancel)))
      (is (not (:default-button ok)))
      (is (= ["button-danger"] (:style-class ok)))))
  (testing "a safety question's buttons answer it only"
    (let [[cancel ok] (confirm/buttons {:safety? true :safety-review {:id 7}})]
      (is (= {:event/type :ui/close-dialog :dialog-id :confirm :review-id 7} (:on-action cancel)))
      (is (= {:event/type :ui/confirm :review-id 7} (:on-action ok))))))
