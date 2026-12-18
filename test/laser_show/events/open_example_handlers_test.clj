(ns laser-show.events.open-example-handlers-test
  "File > Open Example: an example show opens as File > New opens the
   default show, asking first about unsaved changes."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.examples :as examples]
            [laser-show.test-support.grid :as tg]))

(use-fixtures :each (fn [f]
                      (state/init-state! (domains/build-initial-state))
                      (f)))

(def ^:private dirty-state
  (-> (domains/build-initial-state)
      (tg/with-cue [5 1] {:items [{:type :preset :preset-id :unsaved}]})
      (assoc-in [:project :dirty?] true)))

(def ^:private load-sheets
  {:example/load {:example :sheets-1
                  :on-loaded {:event/type :file/example-loaded}
                  :on-failed {:event/type :file/example-load-failed}}})

(deftest clean-open-example-loads-it-test
  (is (= load-sheets
         (menu/handle {:event/type :file/open-example :example :sheets-1 :state (domains/build-initial-state)}))))

(deftest dirty-open-example-asks-first-test
  (let [result (menu/handle {:event/type :file/open-example :example :sheets-1 :state dirty-state})
        confirm (get-in result [:state :ui :dialogs :unsaved-confirm])]
    (is (true? (:open? confirm)))
    (is (= {:event/type :file/open-example :example :sheets-1} (:pending confirm)) "which example is parked with it")
    (is (not (contains? result :example/load)))
    (testing "Don't Save opens it"
      (is (= {:event/type :file/open-example :example :sheets-1 :force? true}
             (:dispatch (menu/handle {:event/type :file/confirm-discard :state (:state result)})))))
    (testing "and the forced one loads"
      (is (= load-sheets (menu/handle {:event/type :file/open-example :example :sheets-1 :force? true
                                       :state dirty-state}))))))

(deftest open-example-waits-for-a-recording-test
  (let [result (menu/handle {:event/type :file/open-example :example :sheets-1
                             :state (assoc-in (domains/build-initial-state) [:recording :session] {:id 1})})]
    (is (= "Stop recording first: the take isn't written yet." (get-in result [:state :ui :notice :text])))
    (is (not (contains? result :example/load)))))

(deftest an-unlisted-example-does-nothing-test
  (is (= {} (menu/handle {:event/type :file/open-example :example :nope :state dirty-state}))))

(deftest a-failed-read-says-so-test
  (is (= "Could not open the example Cones 1"
         (get-in (menu/handle {:event/type :file/example-load-failed :example :cones-1 :state (domains/build-initial-state)})
                 [:state :ui :notice :text]))))

(deftest open-example-through-the-pipeline-test
  (events/write-state! assoc-in [:project :current-file] "/shows/friday.zip")
  (events/event-handler {:event/type :file/open-example :example :classic-statics})
  (let [s (state/get-raw-state)]
    (is (= (get-in (examples/read-example :classic-statics) ["content.edn" :chains :cue-chains])
           (get-in s [:chains :cue-chains]))
        "the example's cues")
    (is (= [8 9] (ex/grid-size s)) "its 60 BEYOND slots in eight columns, and the empty row under them")
    (is (nil? (get-in s [:project :current-file])) "no file: Save asks where")
    (is (false? (get-in s [:project :dirty?])))
    (is (empty? (get-in s [:history :undo-stack])) "no Undo back to the show it replaced, as after New")))

(deftest file-events-that-replace-the-show-agree-test
  (doseq [type [:file/new-project :file/open :file/open-result :file/project-loaded :file/open-recent
                :file/open-example :file/example-loaded]]
    (is (contains? history-handlers/history-excluded-events type) (str type " leaves no Undo step"))
    (is (contains? show-lock/blocked-events type) (str type " is refused while the show is locked"))))
