(ns laser-show.app-startup-test
  "What start opens (app/startup-show): the show recent.edn names first, as
   File > Open opens it, else the default show, with a notice when the
   remembered show couldn't be opened (plans/2026-12-04-default-project.md
   phase 2). No app is mounted."
  (:require [laser-show.test-support.grid :as tg] [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.app :as app]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(defn- default-show []
  (persistent/default-show-state (domains/build-initial-state)))

(defn- saved-show
  [path]
  (let [s (-> (domains/build-initial-state)
              (assoc-in [:timing :bpm] 97.0)
              (tg/with-cue [5 5] {:items [{:type :preset :id (random-uuid) :preset-id :star}]}))]
    (is (:saved? (persistent/write-project! path (persistent/project-files s))))
    s))

(deftest no-recent-file-starts-on-default-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            {:keys [state reopened? notice]} (app/startup-show (default-show) recent)]
        (is (false? reopened?))
        (is (nil? notice))
        (is (= recent (get-in state [:recent :path])) "what is opened or saved next is remembered")
        (is (nil? (get-in state [:project :current-file])))
        (is (= (get-in (default-show) [:chains :cue-chains]) (get-in state [:chains :cue-chains])))))))

(deftest reopens-the-last-show-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            settings (str (io/file dir "settings.edn"))
            show (str (io/file dir "club set.zip"))
            other (str (io/file dir "older.zip"))
            saved (saved-show show)]
        (saved-show other)
        (recent-file/write! recent [show other])
        (settings-file/write! settings {:osc {:port 9123} :window {:width 1440.0 :height 900.0}})
        (let [{settings-state :state} (app/load-settings (default-show) settings)
              {:keys [state reopened? notice]} (app/startup-show settings-state recent)]
          (is (true? reopened?))
          (is (nil? notice))
          (is (= 9123 (get-in state [:config :osc :port])) "this computer's settings, the show's own ignored")
          (is (= {:width 1440.0 :height 900.0} (select-keys (get-in state [:config :window]) [:width :height]))
              "and its window")
          (is (= show (get-in state [:project :current-file])) "the newest: Save writes it again")
          (is (= 97.0 (get-in state [:timing :bpm])))
          (is (= (get-in saved [:chains :cue-chains]) (get-in state [:chains :cue-chains])))
          (is (= recent (get-in state [:recent :path])))
          (testing "the rig report, as Open sets it up"
            (is (= "club set.zip" (get-in state [:ui :dialogs :rig-report :file])))
            (is (map? (get-in state [:ui :dialogs :rig-report :hardware])))))))))

(deftest reopened-show-is-clean-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            show (str (io/file dir "show.zip"))]
        (saved-show show)
        (recent-file/write! recent [show])
        (let [{:keys [state]} (app/startup-show (default-show) recent)]
          (is (false? (get-in state [:project :dirty?])))
          (is (= [] (get-in state [:history :undo-stack])))
          (is (uuid? (get-in state [:project :document-id])) "a document of its own"))))))

(deftest reopened-show-names-unknown-effects-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            show (str (io/file dir "newer.zip"))
            s (assoc-in (domains/build-initial-state) [:chains :cue-chains [0 0]]
                        {:items [{:type :preset :id (random-uuid) :preset-id :star
                                  :effects [{:id "m" :effect-id :acme/mask :enabled? true :params {}}]}]})]
        (is (:saved? (persistent/write-project! show (persistent/project-files s))))
        (recent-file/write! recent [show])
        (let [{:keys [reopened? notice]} (app/startup-show (default-show) recent)]
          (is (true? reopened?))
          (is (= "This show uses effects this version doesn't have: :acme/mask. Cues with them stay dark; a zone pattern this version doesn't have is left out of its cue." notice)))))))

(deftest missing-show-starts-on-default-with-notice-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            gone (str (io/file dir "usb" "festival.zip"))]
        (recent-file/write! recent [gone])
        (let [{:keys [state reopened? notice]} (app/startup-show (default-show) recent)]
          (is (false? reopened?))
          (is (= "Couldn't reopen festival.zip: it isn't there. Started on the default show." notice))
          (is (nil? (get-in state [:project :current-file])))
          (is (= [gone] (:projects (recent-file/read-file recent)))
              "kept: the drive may be back next time"))))))

(deftest unreadable-show-starts-on-default-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            broken (str (io/file dir "broken.zip"))]
        (spit broken "not a zip")
        (recent-file/write! recent [broken])
        (let [{:keys [state reopened? notice]} (app/startup-show (default-show) recent)]
          (is (false? reopened?))
          (is (= "Couldn't reopen broken.zip: it isn't a show file (not a zip). Started on the default show." notice))
          (testing "the default show, as it was"
            (is (= (get-in (default-show) [:chains :cue-chains]) (get-in state [:chains :cue-chains])))))))))

(defn- ro-seed-copy!
  [^File dir source written-at]
  (let [rec (io/file dir "recovery")]
    (.mkdirs rec)
    (saved-show (str (io/file rec "show.zip")))
    (.setLastModified (io/file rec "show.zip") written-at)
    (spit (io/file rec "show.edn") (pr-str {:source source}))))

(defn- ro-rigged
  [^File dir]
  (assoc-in (default-show) [:rig-file :path] (str (io/file dir "rig.edn"))))

(deftest a-newer-recovery-is-offered-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [source (str (io/file dir "friday.zip"))]
        (saved-show source)
        (.setLastModified (io/file source) 900000)
        (ro-seed-copy! dir source 1000000)
        (is (= {:open? true :zip (str (io/file dir "recovery" "show.zip")) :source source :written-at 1000000}
               (get-in (app/startup-offer (ro-rigged dir)) [:ui :dialogs :recovery-offer])))))))

(deftest an-older-recovery-is-not-offered-and-is-removed-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (let [source (str (io/file dir "friday.zip"))]
        (saved-show source)
        (ro-seed-copy! dir source 1000000)
        (.setLastModified (io/file source) 1200000)
        (is (false? (get-in (app/startup-offer (ro-rigged dir)) [:ui :dialogs :recovery-offer :open?])))
        (is (empty? (.list (io/file dir "recovery"))) "saved since: both files removed")))))

(deftest a-recovery-without-its-zip-is-not-offered-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (ro-seed-copy! dir nil 1000000)
      (.delete (io/file dir "recovery" "show.zip"))
      (is (false? (get-in (app/startup-offer (ro-rigged dir)) [:ui :dialogs :recovery-offer :open?]))))))

(deftest a-read-only-rig-is-offered-nothing-test
  (test-files/with-temp-dir "app-startup-test"
    (fn [^File dir]
      (ro-seed-copy! dir nil 1000000)
      (is (false? (get-in (app/startup-offer (assoc-in (ro-rigged dir) [:rig-file :read-only?] true))
                          [:ui :dialogs :recovery-offer :open?])))
      (is (false? (get-in (app/startup-offer (default-show)) [:ui :dialogs :recovery-offer :open?])) "no rig file")
      (is (.exists (io/file dir "recovery" "show.zip")) "left for the window that has the rig"))))
