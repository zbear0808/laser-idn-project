(ns laser-show.common.app-dirs-test
  "The folders per OS (plans/2026-12-13-machine-settings/01-contract.md §1)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.isolation :as isolation]))

(def ^:private dirs-win-home "C:\\Users\\Zoë Smith")

(deftest dirs-per-os-test
  (doseq [[row input expected]
          [[1 {:os :macos :home "/Users/zoë" :env {} :documents? true}
            {:app "/Users/zoë/Library/Application Support/LaserShow"
             :logs "/Users/zoë/Library/Logs/LaserShow"
             :shows "/Users/zoë/Documents/LaserShow"}]
           [2 {:os :windows :home dirs-win-home :env {"LOCALAPPDATA" "C:\\Users\\Zoë Smith\\AppData\\Local"} :documents? true}
            {:app "C:\\Users\\Zoë Smith\\AppData\\Local\\LaserShow"
             :logs "C:\\Users\\Zoë Smith\\AppData\\Local\\LaserShow\\logs"
             :shows "C:\\Users\\Zoë Smith\\Documents\\LaserShow"}]
           [3 {:os :windows :home dirs-win-home :env {} :documents? true}
            {:app "C:\\Users\\Zoë Smith\\AppData\\Local\\LaserShow"
             :logs "C:\\Users\\Zoë Smith\\AppData\\Local\\LaserShow\\logs"
             :shows "C:\\Users\\Zoë Smith\\Documents\\LaserShow"}]
           [4 {:os :linux :home "/home/zoë" :env {} :documents? true}
            {:app "/home/zoë/.config/lasershow"
             :logs "/home/zoë/.local/state/lasershow/logs"
             :shows "/home/zoë/Documents/LaserShow"}]
           [5 {:os :linux :home "/home/zoë" :env {"XDG_CONFIG_HOME" "/x/cfg" "XDG_STATE_HOME" "/x/st"} :documents? true}
            {:app "/x/cfg/lasershow"
             :logs "/x/st/lasershow/logs"
             :shows "/home/zoë/Documents/LaserShow"}]
           [6 {:os :linux :home "/home/zoë" :env {"XDG_CONFIG_HOME" "cfg"} :documents? true}
            {:app "/home/zoë/.config/lasershow"
             :logs "/home/zoë/.local/state/lasershow/logs"
             :shows "/home/zoë/Documents/LaserShow"}]
           [7 {:os :macos :home "/Users/zoë" :env {} :documents? false}
            {:app "/Users/zoë/Library/Application Support/LaserShow"
             :logs "/Users/zoë/Library/Logs/LaserShow"
             :shows "/Users/zoë/LaserShow"}]
           [8 {:os :other :home "/home/zoë" :env {} :documents? true}
            {:app "/home/zoë/.lasershow"
             :logs "/home/zoë/.lasershow/logs"
             :shows "/home/zoë/Documents/LaserShow"}]]]
    (is (= expected (app-dirs/dirs input)) (str "row " row))))

(deftest shows-never-share-the-app-folder-test
  (doseq [os [:macos :windows :linux :other]
          documents? [true false]
          :let [{:keys [app shows]} (app-dirs/dirs {:os os :home "/h" :env {} :documents? documents?})]]
    (is (not (str/starts-with? app shows)) (str os " " documents?))
    (is (not (str/starts-with? shows app)) (str os " " documents?))))

(deftest xdg-must-be-absolute-test
  (is (= {:app "/home/zoë/.config/lasershow" :logs "/home/zoë/.local/state/lasershow/logs"}
         (select-keys (app-dirs/dirs {:os :linux :home "/home/zoë" :documents? true
                                      :env {"XDG_CONFIG_HOME" "cfg" "XDG_STATE_HOME" "./st"}})
                      [:app :logs])))
  (is (= "/home/zoë/.config/lasershow"
         (:app (app-dirs/dirs {:os :linux :home "/home/zoë" :documents? true :env {"XDG_CONFIG_HOME" ""}})))))

(deftest no-documents-folder-falls-back-to-home-test
  (is (= "C:\\Users\\Zoë Smith\\LaserShow"
         (:shows (app-dirs/dirs {:os :windows :home dirs-win-home :env {} :documents? false}))))
  (is (= "/home/zoë/LaserShow" (:shows (app-dirs/dirs {:os :linux :home "/home/zoë" :env {} :documents? false}))))
  (let [home (test-files/temp-dir! "app-dirs-home")]
    (isolation/with-system-properties {"user.home" (.getAbsolutePath home)}
      (fn []
        (is (= (str (io/file home "LaserShow")) (app-dirs/shows-dir)) "no Documents folder")
        (.mkdirs (io/file home "Documents"))
        (is (= (str (io/file home "Documents" "LaserShow")) (app-dirs/shows-dir)) "Documents is a folder")
        (is (not (.exists (io/file home "Documents" "LaserShow"))) "only a path: nothing is made")))))

(deftest app-dir-property-overrides-test
  (is (= {:app "/portable/ls" :logs "/portable/ls/logs" :shows "/Users/zoë/Documents/LaserShow"}
         (app-dirs/dirs {:os :macos :home "/Users/zoë" :env {} :documents? true :app-dir "/portable/ls"})))
  (is (= "/Users/zoë/Library/Application Support/LaserShow"
         (:app (app-dirs/dirs {:os :macos :home "/Users/zoë" :env {} :documents? true :app-dir ""})))
      "a blank property is no property")
  (let [dir (test-files/temp-dir! "app-dirs-own")]
    (isolation/with-system-properties {"laser-show.app-dir" (.getAbsolutePath dir)}
      (fn []
        (is (= (.getAbsolutePath dir) (app-dirs/app-dir)))
        (is (= (str (io/file dir "logs")) (app-dirs/logs-dir)))
        (is (= (str (io/file dir "rig.edn")) (app-dirs/app-file "rig.edn")))))))

(deftest platform-test
  (is (= {:os :macos :arch :aarch64} (app-dirs/platform "Mac OS X" "aarch64")))
  (is (= {:os :macos :arch :x86-64} (app-dirs/platform "Mac OS X" "x86_64")))
  (is (= {:os :windows :arch :x86-64} (app-dirs/platform "Windows 11" "amd64")))
  (is (= {:os :windows :arch :aarch64} (app-dirs/platform "Windows Server 2025" "arm64")))
  (is (= {:os :linux :arch :x86-64} (app-dirs/platform "Linux" "amd64")))
  (is (= {:os :other :arch :other} (app-dirs/platform "FreeBSD" "riscv64")))
  (is (= {:os :other :arch :other} (app-dirs/platform nil nil)))
  (testing "this machine"
    (let [{:keys [os arch]} (app-dirs/platform)]
      (is (contains? #{:macos :windows :linux :other} os))
      (is (contains? #{:aarch64 :x86-64 :other} arch)))))
