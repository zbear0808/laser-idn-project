(ns laser-show.events.open-recent-handlers-test
  "File > Open Recent: the list it shows (recent.edn, read when the File menu
   opens) and opening one of its shows through Open's path."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg])
  (:import [java.io File]))

(use-fixtures :each (fn [f]
                      (state/init-state! (domains/build-initial-state))
                      (f)))

(def ^:private show-state
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 133.0)
      (tg/with-cue [0 0] {:items [{:type :preset :preset-id :circle}]})))

(def ^:private dirty-state
  (-> (domains/build-initial-state)
      (tg/with-cue [5 1] {:items [{:type :preset :preset-id :unsaved}]})
      (assoc-in [:project :dirty?] true)))

(deftest refresh-reads-recent-edn-test
  (is (= {} (menu/handle {:event/type :file/recent-refresh :state (domains/build-initial-state)}))
      "no recent.edn (start-test!, unit tests): nothing read")
  (let [s (assoc-in (domains/build-initial-state) [:recent :path] "/tmp/recent.edn")]
    (is (= {:recent/read {:path "/tmp/recent.edn" :on-result {:event/type :file/recent-loaded}}}
           (menu/handle {:event/type :file/recent-refresh :state s})))))

(deftest loaded-keeps-the-list-test
  (let [shows [{:file-path "/a.zip" :there? true} {:file-path "/b.zip" :there? false}]]
    (is (= shows (get-in (:state (menu/handle {:event/type :file/recent-loaded :shows shows
                                               :state (domains/build-initial-state)}))
                         [:recent :shows])))))

(deftest read-effect-lists-the-shows-test
  (test-files/with-temp-dir "open-recent"
    (fn [^File dir]
      (let [path (str (io/file dir "recent.edn"))
            here (str (io/file dir "here.zip"))
            gone (str (io/file dir "gone.zip"))
            got (promise)]
        (spit here "zip")
        (recent-file/write! path [gone here])
        ((get events/effects :recent/read) {:path path :on-result {:event/type :file/recent-loaded}} #(deliver got %))
        (is (= {:event/type :file/recent-loaded
                :shows [{:file-path gone :there? false} {:file-path here :there? true}]}
               (deref got 5000 ::timed-out)))))))

(deftest clean-open-recent-loads-the-show-test
  (is (= {:project/load {:file-path "/shows/a.zip"
                         :on-loaded {:event/type :file/project-loaded}
                         :on-failed {:event/type :file/project-load-failed}}}
         (menu/handle {:event/type :file/open-recent :file-path "/shows/a.zip"
                       :state (domains/build-initial-state)}))
      "Open's load, with no chooser"))

(deftest dirty-open-recent-asks-first-test
  (let [result (menu/handle {:event/type :file/open-recent :file-path "/shows/a.zip" :state dirty-state})
        confirm (get-in result [:state :ui :dialogs :unsaved-confirm])]
    (is (true? (:open? confirm)))
    (is (= {:event/type :file/open-recent :file-path "/shows/a.zip"} (:pending confirm)))
    (is (not (contains? result :project/load)))
    (testing "Don't Save opens it"
      (is (= {:event/type :file/open-recent :file-path "/shows/a.zip" :force? true}
             (:dispatch (menu/handle {:event/type :file/confirm-discard :state (:state result)})))))
    (testing "and the forced one loads"
      (is (contains? (menu/handle {:event/type :file/open-recent :file-path "/shows/a.zip" :force? true
                                   :state dirty-state})
                     :project/load)))))

(deftest open-recent-waits-for-a-recording-test
  (let [result (menu/handle {:event/type :file/open-recent :file-path "/shows/a.zip"
                             :state (assoc-in (domains/build-initial-state) [:recording :session] {:id 1})})]
    (is (= "Stop recording first: the take isn't written yet." (get-in result [:state :ui :notice :text])))
    (is (not (contains? result :project/load)))))

(deftest open-recent-through-the-pipeline-test
  (test-files/with-temp-dir "open-recent"
    (fn [^File dir]
      (let [path (str (io/file dir "friday.zip"))]
        (persistent/write-project! path (persistent/project-files show-state))
        (testing "a show that is there opens, as Open opens it"
          (events/event-handler {:event/type :file/open-recent :file-path path})
          (is (= path (get-in (state/get-raw-state) [:project :current-file])))
          (is (= 133.0 (get-in (state/get-raw-state) [:timing :bpm])))
          (is (empty? (get-in (state/get-raw-state) [:history :undo-stack])) "no Undo back to the show it replaced"))
        (testing "one gone since the menu showed it: Open's notice, and the show stays"
          (let [gone (str (io/file dir "gone.zip"))]
            (events/event-handler {:event/type :file/open-recent :file-path gone})
            (is (= "Could not open gone.zip: it isn't there" (get-in (state/get-raw-state) [:ui :notice :text])))
            (is (= path (get-in (state/get-raw-state) [:project :current-file])))))))))
