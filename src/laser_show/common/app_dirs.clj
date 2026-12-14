(ns laser-show.common.app-dirs
  "Every folder the app keeps files in, per OS: the app folder (the rig,
   recent shows, settings, add-ons, Save State Debug), the logs and the
   shows' first folder. dirs is the pure table; app-dir, logs-dir and
   shows-dir read this machine's properties and environment at each call.
   The JVM property laser-show.app-dir puts the app folder anywhere, with
   the logs in its logs folder (the test runner, portable installs)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(defn platform
  "{:os :arch} of this machine, from os.name and os.arch, or of the ones
   given: :os is :macos, :windows, :linux or :other, :arch :aarch64,
   :x86-64 or :other."
  ([] (platform (System/getProperty "os.name") (System/getProperty "os.arch")))
  ([os-name os-arch]
   (let [os-name (str os-name)]
     {:os (cond (str/starts-with? os-name "Mac") :macos
                (str/starts-with? os-name "Windows") :windows
                (= "Linux" os-name) :linux
                :else :other)
      :arch (case (str os-arch)
              ("aarch64" "arm64") :aarch64
              ("amd64" "x86_64") :x86-64
              :other)})))

(defn- join
  [os & parts]
  (str/join (if (= :windows os) "\\" "/") parts))

(defn- xdg-dir
  [env var-name fallback]
  (let [v (get env var-name)]
    (if (and (string? v) (str/starts-with? v "/"))
      v
      fallback)))

(defn- os-app-and-logs
  [os home env]
  (case os
    :macos {:app (join os home "Library" "Application Support" "LaserShow")
            :logs (join os home "Library" "Logs" "LaserShow")}
    :windows (let [local (get env "LOCALAPPDATA")
                   app (join os (if (str/blank? local) (join os home "AppData" "Local") local) "LaserShow")]
               {:app app :logs (join os app "logs")})
    :linux {:app (join os (xdg-dir env "XDG_CONFIG_HOME" (join os home ".config")) "lasershow")
            :logs (join os (xdg-dir env "XDG_STATE_HOME" (join os home ".local" "state")) "lasershow" "logs")}
    (let [app (join os home ".lasershow")]
      {:app app :logs (join os app "logs")})))

(defn dirs
  "{:app :logs :shows} for os (platform's :os), the user's home, env
   ({name value} of the environment), documents? (whether <home>/Documents
   is a folder) and app-dir (the laser-show.app-dir property, or nil):
   plans/2026-12-13-machine-settings/01-contract.md §1."
  [{:keys [os home env documents? app-dir]}]
  (merge (if (str/blank? app-dir)
           (os-app-and-logs os home env)
           {:app app-dir :logs (join os app-dir "logs")})
         {:shows (if documents?
                   (join os home "Documents" "LaserShow")
                   (join os home "LaserShow"))}))

(defn- this-machine
  []
  (let [home (System/getProperty "user.home")]
    {:os (:os (platform))
     :home home
     :env (System/getenv)
     :documents? (.isDirectory (io/file home "Documents"))
     :app-dir (System/getProperty "laser-show.app-dir")}))

(defn app-dir
  "This machine's app folder (dirs' :app), as a path. Nothing is made."
  []
  (:app (dirs (this-machine))))

(defn logs-dir
  "This machine's log folder (dirs' :logs), as a path. Nothing is made."
  []
  (:logs (dirs (this-machine))))

(defn shows-dir
  "The folder shows are saved in by default (dirs' :shows), as a path.
   Nothing is made."
  []
  (:shows (dirs (this-machine))))

(defn app-file
  "The path of name in the app folder."
  [file-name]
  (str (io/file (app-dir) file-name)))
