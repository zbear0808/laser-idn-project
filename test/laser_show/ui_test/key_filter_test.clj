(ns ^:os-specific laser-show.ui-test.key-filter-test
  "The key filter goes with its scene."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.router :as router]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.key-triggers :as key-triggers])
  (:import [javafx.event Event]
           [javafx.scene Scene]
           [javafx.scene.input KeyCode KeyEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(deftest disposing-or-replacing-a-scene-removes-its-filter-test
  (events/write-state! assoc-in [:config :input :trigger-map {:source :keyboard :id :j}]
                       {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
  (let [heard (atom [])
        desc (fn [k] (key-triggers/wrap-scene {:fx/type fx/ext-recreate-on-key-changed :key k
                                               :desc {:fx/type :scene :root {:fx/type :pane}}} {}))
        fire! (fn [^Scene scene type]
                (Event/fireEvent scene (KeyEvent. type "" "" KeyCode/J false false false false)))]
    (router/register-global-handler! ::record
                                     #(when (= :keyboard (:source %)) (swap! heard conj (:state %))))
    (try
      (ui/on-fx-thread
       (fn []
         (let [component (fx/create-component (desc :one))
               old (fx/instance component)]
           (fire! old KeyEvent/KEY_PRESSED)
           (let [updated (fx/advance-component component (desc :two))
                 new (fx/instance updated)]
             (try
               (is (not (identical? old new)) "the keyed scene was replaced")
               (fire! old KeyEvent/KEY_PRESSED)
               (fire! new KeyEvent/KEY_PRESSED)
               (finally (fx/delete-component updated)))
             (fire! new KeyEvent/KEY_PRESSED)))))
      (is (= [:pressed :released :pressed :released] @heard))
      (finally (router/unregister-handler! ::record)))))
