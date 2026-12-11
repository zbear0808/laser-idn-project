(ns laser-show.events.save-state-debug-test
  "Help > Save State Debug…: the state written under ~/LaserShowProjects,
   and a notice with its path, or with why it couldn't be written."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(use-fixtures :each (fn [f]
                      (state/init-state! (domains/build-initial-state))
                      (f)))

(deftest the-item-asks-for-a-write-under-the-projects-folder-test
  (is (= {:debug/save-state {:dir (str persistent/default-projects-dir "/debug-output")
                             :on-result {:event/type :help/state-debug-saved}}}
         (menu/handle {:event/type :help/save-state-debug :state (domains/build-initial-state)}))))

(deftest the-notice-names-the-file-or-the-error-test
  (let [s (domains/build-initial-state)]
    (is (= {:text "State saved to /home/me/LaserShowProjects/debug-output/state-debug.edn" :level :info}
           (dissoc (get-in (:state (menu/handle {:event/type :help/state-debug-saved
                                                 :path "/home/me/LaserShowProjects/debug-output/state-debug.edn"
                                                 :state s}))
                           [:ui :notice])
                   :id)))
    (is (= {:text "Could not save the state: Read-only file system" :level :error}
           (dissoc (get-in (:state (menu/handle {:event/type :help/state-debug-saved
                                                 :error "Read-only file system"
                                                 :state s}))
                           [:ui :notice])
                   :id)))))

(defn- save! [dir]
  (let [got (promise)]
    ((get events/effects :debug/save-state) {:dir dir :on-result {:event/type :help/state-debug-saved}}
                                            #(deliver got %))
    (deref got 10000 ::timed-out)))

(deftest the-effect-writes-the-state-test
  (test-files/with-temp-dir "save-state-debug"
    (fn [^File dir]
      (state/swap-state! assoc-in [:timing :bpm] 141.0)
      (testing "a folder that isn't there yet is made"
        (let [{:keys [path] :as result} (save! (str (io/file dir "debug-output")))]
          (is (= :help/state-debug-saved (:event/type result)))
          (is (str/starts-with? path (str (io/file dir "debug-output") File/separator "state-debug-")))
          (is (str/includes? (slurp path) "141.0") "the state as it is now")))
      (testing "a folder that can't be made: the error, and no path"
        (let [blocker (io/file dir "a-file")]
          (spit blocker "x")
          (let [result (save! (str (io/file blocker "debug-output")))]
            (is (string? (:error result)))
            (is (not (contains? result :path)))))))))
